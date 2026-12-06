package fr.auxfilsdesidees.vigie.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.notify.AccountPlace
import fr.auxfilsdesidees.vigie.notify.AccountSession
import fr.auxfilsdesidees.vigie.notify.AccountState
import fr.auxfilsdesidees.vigie.notify.AndroidCredentials
import fr.auxfilsdesidees.vigie.notify.AuthConfig
import fr.auxfilsdesidees.vigie.notify.CredentialOutcome
import fr.auxfilsdesidees.vigie.notify.EmailCodeStart
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Short feedback notes shown inside the Account card after an action. */
enum class AccountNote {
  SIGNED_IN,
  ACCOUNT_CREATED,
  SIGNED_OUT,
  REVOKED,
  PASSKEY_ADDED,
  CODE_REDEEMED,
  TEST_SENT,
  TEST_NONE,
  CREDENTIAL_UNAVAILABLE,
  PLACES_SYNCED,
  PLACES_LIMIT_REACHED,
}

/** UI state of the "Compte Vigie" section inside Settings. */
data class AccountUi(
  val state: AccountState = AccountState.SignedOut,
  val config: AuthConfig? = null,
  val emailStep: EmailCodeStart? = null,
  val busy: Boolean = false,
  val note: AccountNote? = null,
  val error: String? = null,
)

/**
 * Manages Vigie account sign-in (Google, passkey via Credential Manager, or 6-digit e-mail code), subscription gift
 * code redemption, passkey addition, and sign-out on the Settings screen.
 */
class AccountViewModel(
  private val session: AccountSession,
  private val describe: (Exception) -> String,
  private val localPlaces: () -> List<FollowedPlace> = { emptyList() },
  private val onRemotePlaces: (List<AccountPlace>) -> Unit = {},
  private val deviceSecret: () -> String? = { null },
  private val onRemoteRoutes: (List<SavedRoute>) -> Unit = {},
) : ViewModel() {
  private val _ui = MutableStateFlow(AccountUi(state = session.state()))
  val ui: StateFlow<AccountUi> = _ui.asStateFlow()

  private val talk = Mutex()
  private var opened = false

  /** Loads server sign-in capabilities (when signed out) or refreshes the account snapshot (when signed in). */
  fun open() {
    if (opened) return
    opened = true
    viewModelScope.launch {
      try {
        talk.withLock {
          val cfg = runCatching { session.authConfig() }.getOrNull()
          val before = _ui.value.state
          val after = if (before is AccountState.SignedIn) session.refresh() else before
          if (after is AccountState.SignedIn) {
            after.account?.places?.let(onRemotePlaces)
          }
          val note = if (before is AccountState.SignedIn && after is AccountState.SignedOut) AccountNote.REVOKED else null
          _ui.update { it.copy(state = after, config = cfg ?: it.config, note = note ?: it.note) }
        }
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // Offline open keeps cached state silently.
      }
    }
  }

  /** Opens Android Credential Manager with Google and passkeys (API 28+) in one system sheet. */
  fun signInWithCredentialManager(activityContext: Context) {
    if (_ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        talk.withLock {
          val cfg = _ui.value.config ?: session.authConfig().also { c -> _ui.update { it.copy(config = c) } }
          val pkChallenge =
            if (AndroidCredentials.supportsPasskeys && cfg.passkey) {
              runCatching { session.passkeyLoginOptions() }.getOrNull()
            } else {
              null
            }
          when (
            val outcome =
              AndroidCredentials.signIn(
                activityContext = activityContext,
                googleClientId = cfg.googleClientId,
                passkeyOptionsJson = pkChallenge?.optionsJson,
              )
          ) {
            is CredentialOutcome.Google -> {
              val (signedIn, created) = session.signInWithGoogle(outcome.idToken, outcome.nonce)
              val afterMerge = mergeAfterSignIn(signedIn)
              _ui.update {
                it.copy(
                  state = afterMerge.first,
                  emailStep = null,
                  busy = false,
                  note =
                    if (afterMerge.second) AccountNote.PLACES_LIMIT_REACHED
                    else if (created) AccountNote.ACCOUNT_CREATED
                    else AccountNote.SIGNED_IN,
                  error = null,
                )
              }
            }
            is CredentialOutcome.Passkey -> {
              val id = pkChallenge?.id ?: throw IllegalStateException("Missing passkey challenge")
              val signedIn = session.signInWithPasskey(id, outcome.responseJson)
              val afterMerge = mergeAfterSignIn(signedIn)
              _ui.update {
                it.copy(
                  state = afterMerge.first,
                  emailStep = null,
                  busy = false,
                  note = if (afterMerge.second) AccountNote.PLACES_LIMIT_REACHED else AccountNote.SIGNED_IN,
                  error = null,
                )
              }
            }
            CredentialOutcome.Cancelled -> _ui.update { it.copy(busy = false) }
            CredentialOutcome.Unavailable ->
              _ui.update { it.copy(busy = false, note = AccountNote.CREDENTIAL_UNAVAILABLE) }
          }
        }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Step 1 of e-mail sign-in: requests a 6-digit code sent to [email]. */
  fun startEmailCode(email: String) {
    val trimmed = email.trim()
    if (trimmed.isEmpty() || _ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        val started = talk.withLock { session.startEmailCode(trimmed) }
        _ui.update { it.copy(emailStep = started, busy = false, error = null) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Step 2 of e-mail sign-in: verifies the 6-digit [code] and opens the phone session. */
  fun verifyEmailCode(code: String) {
    val step = _ui.value.emailStep ?: return
    val digits = code.trim()
    if (digits.isEmpty() || _ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        val (signedIn, created) = talk.withLock { session.verifyEmailCode(step.id, digits) }
        val afterMerge = talk.withLock { mergeAfterSignIn(signedIn) }
        _ui.update {
          it.copy(
            state = afterMerge.first,
            emailStep = null,
            busy = false,
            note =
              if (afterMerge.second) AccountNote.PLACES_LIMIT_REACHED
              else if (created) AccountNote.ACCOUNT_CREATED
              else AccountNote.SIGNED_IN,
            error = null,
          )
        }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  fun cancelEmailStep() {
    _ui.update { it.copy(emailStep = null, error = null, note = null) }
  }

  /** Adds a passkey to the signed-in account via Android Credential Manager (API 28+). */
  fun addPasskey(activityContext: Context) {
    if (_ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        talk.withLock {
          val challenge = session.passkeyRegisterOptions()
          if (challenge == null) {
            _ui.update { it.copy(state = AccountState.SignedOut, busy = false, note = AccountNote.REVOKED) }
            return@withLock
          }
          val responseJson = AndroidCredentials.createPasskey(activityContext, challenge.optionsJson)
          if (responseJson == null) {
            _ui.update { it.copy(busy = false) }
            return@withLock
          }
          val after = session.finishAddPasskey(challenge.id, responseJson)
          val note = if (after is AccountState.SignedIn) AccountNote.PASSKEY_ADDED else AccountNote.REVOKED
          _ui.update { it.copy(state = after, busy = false, note = note, error = null) }
        }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Redeems a 12-character gift subscription code for the signed-in account. */
  fun redeemCode(code: String) {
    val trimmed = code.trim()
    if (trimmed.isEmpty() || _ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        val after = talk.withLock { session.redeemCode(trimmed) }
        val note = if (after is AccountState.SignedIn) AccountNote.CODE_REDEEMED else AccountNote.REVOKED
        _ui.update { it.copy(state = after, busy = false, note = note, error = null) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Sends a test push notification to this phone. */
  fun testPush() {
    if (_ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        val sent = talk.withLock { session.testPush() }
        val note =
          when (sent) {
            null -> AccountNote.REVOKED
            0 -> AccountNote.TEST_NONE
            else -> AccountNote.TEST_SENT
          }
        _ui.update { it.copy(state = session.state(), busy = false, note = note) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Signs out this phone session on the server and clears local state. */
  fun signOut() {
    if (_ui.value.busy) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        val after = talk.withLock { session.signOut() }
        _ui.update { it.copy(state = after, emailStep = null, busy = false, note = AccountNote.SIGNED_OUT, error = null) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Manually merges local places and pulls account places now. */
  fun syncPlacesNow() {
    if (_ui.value.busy || _ui.value.state !is AccountState.SignedIn) return
    _ui.update { it.copy(busy = true, note = null, error = null) }
    viewModelScope.launch {
      try {
        val (after, skipped) =
          talk.withLock {
            val current = _ui.value.state as? AccountState.SignedIn ?: return@withLock _ui.value.state to false
            mergeAfterSignIn(current)
          }
        _ui.update {
          it.copy(
            state = after,
            busy = false,
            note = if (skipped) AccountNote.PLACES_LIMIT_REACHED else AccountNote.PLACES_SYNCED,
            error = null,
          )
        }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        _ui.update { it.copy(busy = false, error = describe(err)) }
      }
    }
  }

  /** Pushes a newly added local place to the signed-in account in the background (offline-tolerant). */
  fun syncPlaceAdded(place: Place) {
    if (place.here || session.token == null) return
    viewModelScope.launch {
      runCatching {
        talk.withLock {
          val ok = session.pushAddPlace(place)
          if (ok == false) {
            _ui.update { it.copy(note = AccountNote.PLACES_LIMIT_REACHED) }
          } else if (ok == true) {
            val refreshed = session.refresh()
            _ui.update { it.copy(state = refreshed) }
          }
        }
      }
    }
  }

  /** Removes a deleted local place from the signed-in account in the background. */
  fun syncPlaceRemoved(place: Place) {
    if (place.here || session.token == null) return
    viewModelScope.launch {
      runCatching {
        talk.withLock {
          session.pushRemovePlace(place)
          val refreshed = session.refresh()
          _ui.update { it.copy(state = refreshed) }
        }
      }
    }
  }

  private suspend fun mergeAfterSignIn(signedIn: AccountState.SignedIn): Pair<AccountState, Boolean> {
    val secret = deviceSecret()?.takeIf { it.isNotBlank() }
    if (secret != null) {
      runCatching { session.mergeDeviceRoutes(secret) }.getOrNull()?.let(onRemoteRoutes)
    }
    val merged = runCatching { session.mergeLocalPlaces(localPlaces()) }.getOrNull()
    if (merged != null) {
      onRemotePlaces(merged.places)
      val refreshed = runCatching { session.refresh() }.getOrDefault(signedIn)
      return refreshed to (merged.skippedFull > 0)
    }
    signedIn.account?.places?.let(onRemotePlaces)
    return signedIn to false
  }
}

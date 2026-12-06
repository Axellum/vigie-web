package fr.auxfilsdesidees.vigie.notify

import android.content.Context
import android.os.Build
import android.util.Base64
import androidx.credentials.CreatePublicKeyCredentialRequest
import androidx.credentials.CreatePublicKeyCredentialResponse
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.GetPublicKeyCredentialOption
import androidx.credentials.PublicKeyCredential
import androidx.credentials.exceptions.CreateCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.security.SecureRandom

/** Outcome of the Android system Credential Manager sheet. */
sealed interface CredentialOutcome {
  data class Google(val idToken: String, val nonce: String) : CredentialOutcome

  data class Passkey(val responseJson: String) : CredentialOutcome

  data object Cancelled : CredentialOutcome

  data object Unavailable : CredentialOutcome
}

/**
 * Android Credential Manager bridge: presents passkeys (Android 9 / API 28+) and Sign in with Google in one system
 * bottom sheet, falling back cleanly to the explicit Google button flow when no saved credential is found.
 */
object AndroidCredentials {
  /** Passkeys in Credential Manager require Android 9 (API 28) or newer. */
  val supportsPasskeys: Boolean
    get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

  private fun randomNonce(): String {
    val bytes = ByteArray(32)
    SecureRandom().nextBytes(bytes)
    return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
  }

  /**
   * Opens the unified Android Credential Manager sheet offering passkeys (API 28+ when [passkeyOptionsJson] is given)
   * and Google accounts (when [googleClientId] is given).
   */
  suspend fun signIn(
    activityContext: Context,
    googleClientId: String?,
    passkeyOptionsJson: String?,
  ): CredentialOutcome {
    val manager = CredentialManager.create(activityContext)
    val nonce = randomNonce()
    val builder = GetCredentialRequest.Builder()
    var count = 0
    if (supportsPasskeys && !passkeyOptionsJson.isNullOrBlank()) {
      builder.addCredentialOption(GetPublicKeyCredentialOption(requestJson = passkeyOptionsJson))
      count++
    }
    if (!googleClientId.isNullOrBlank()) {
      builder.addCredentialOption(
        GetGoogleIdOption.Builder()
          .setFilterByAuthorizedAccounts(false)
          .setServerClientId(googleClientId)
          .setAutoSelectEnabled(false)
          .setNonce(nonce)
          .build()
      )
      count++
    }
    if (count == 0) return CredentialOutcome.Unavailable

    return try {
      val response = manager.getCredential(activityContext, builder.build())
      extractOutcome(response.credential, nonce)
    } catch (_: GetCredentialCancellationException) {
      CredentialOutcome.Cancelled
    } catch (_: NoCredentialException) {
      // Fallback: explicit Sign in with Google sheet when no saved passkey/Google account matched.
      if (!googleClientId.isNullOrBlank()) signInWithGoogleExplicit(activityContext, googleClientId)
      else CredentialOutcome.Unavailable
    }
  }

  /** Explicit "Continue with Google" flow (works on Android 7+ even without saved credentials). */
  suspend fun signInWithGoogleExplicit(activityContext: Context, googleClientId: String): CredentialOutcome {
    val manager = CredentialManager.create(activityContext)
    val nonce = randomNonce()
    val option = GetSignInWithGoogleOption.Builder(googleClientId).setNonce(nonce).build()
    val request = GetCredentialRequest.Builder().addCredentialOption(option).build()
    return try {
      val response = manager.getCredential(activityContext, request)
      extractOutcome(response.credential, nonce)
    } catch (_: GetCredentialCancellationException) {
      CredentialOutcome.Cancelled
    } catch (_: NoCredentialException) {
      CredentialOutcome.Unavailable
    }
  }

  /** Creates a passkey on this phone (Android 9+); returns the WebAuthn JSON response, or null if cancelled. */
  suspend fun createPasskey(activityContext: Context, creationOptionsJson: String): String? {
    if (!supportsPasskeys) return null
    val manager = CredentialManager.create(activityContext)
    val request = CreatePublicKeyCredentialRequest(requestJson = creationOptionsJson)
    return try {
      val response = manager.createCredential(activityContext, request) as? CreatePublicKeyCredentialResponse
      response?.registrationResponseJson
    } catch (_: CreateCredentialCancellationException) {
      null
    }
  }

  private fun extractOutcome(credential: androidx.credentials.Credential, nonce: String): CredentialOutcome =
    when (credential) {
      is PublicKeyCredential -> CredentialOutcome.Passkey(credential.authenticationResponseJson)
      is CustomCredential ->
        if (credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
          val google = GoogleIdTokenCredential.createFrom(credential.data)
          CredentialOutcome.Google(google.idToken, nonce)
        } else {
          CredentialOutcome.Unavailable
        }
      else -> CredentialOutcome.Unavailable
    }
}

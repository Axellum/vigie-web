package fr.auxfilsdesidees.vigie.notify

import android.content.Context
import android.os.Build
import androidx.credentials.exceptions.CreateCredentialException
import androidx.credentials.exceptions.GetCredentialException
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.auxfilsdesidees.vigie.R
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

/**
 * The Vigie account session on the phone ([AccountSession] over the app's private preferences): read by the Settings
 * page and refreshed in the background by WorkManager when Firebase rotates the push token.
 */
object PhoneAccount {
  private const val NOW = "vigie-account"

  private fun deviceLabel(): String? {
    val model = Build.MODEL?.trim().orEmpty()
    val brand = Build.MANUFACTURER?.trim().orEmpty()
    if (model.isEmpty()) return null
    val label =
      if (brand.isNotEmpty() && !model.startsWith(brand, ignoreCase = true)) "$brand $model" else model
    return label.take(80)
  }

  private fun appLang(): String = if (Locale.getDefault().language == "en") "en" else "fr"

  fun session(context: Context): AccountSession {
    val app = context.applicationContext
    return AccountSession(
      prefs = PhoneBells.prefs(app),
      server = AccountServer(PhoneBells.siteUrl(app)),
      fcmToken = {
        if (VigieNotifications.available(app) && VigieNotifications.allowed(app)) {
          runCatching { VigieNotifications.token(app) }.getOrNull()
        } else {
          null
        }
      },
      deviceLabel = ::deviceLabel,
      lang = ::appLang,
    )
  }

  /** Whether the phone holds an active Vigie account session token. */
  fun signedIn(context: Context): Boolean = session(context).token != null

  /** The web account page URL (for full management: zones, passkeys, connected devices, data export). */
  fun pageUrl(context: Context): String = "${PhoneBells.siteUrl(context).trimEnd('/')}/account"

  /** Refreshes the account and syncs a rotated FCM token in the background as soon as the network is available. */
  fun later(context: Context) {
    val request =
      OneTimeWorkRequestBuilder<AccountWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
  }

  fun describe(context: Context, err: Exception): String =
    when (err) {
      is AccountServerException ->
        when (err.code) {
          "address" -> context.getString(R.string.account_err_address)
          "slow" -> context.getString(R.string.account_err_slow)
          "busy" -> context.getString(R.string.account_err_busy)
          "sending" -> context.getString(R.string.account_err_sending)
          "expired" -> context.getString(R.string.account_err_expired)
          "wrong" ->
            if ((err.left ?: 0) > 0) context.getString(R.string.account_err_wrong, err.left)
            else context.getString(R.string.account_err_wrong_last)
          "closed" -> context.getString(R.string.account_err_closed)
          "full" -> context.getString(R.string.account_err_full)
          "unverified" -> context.getString(R.string.account_err_unverified)
          "google" -> context.getString(R.string.account_err_google)
          "refused", "unknown" -> context.getString(R.string.account_err_passkey)
          "invalid" -> context.getString(R.string.account_sub_err_invalid)
          "used" -> context.getString(R.string.account_sub_err_used)
          "provider" -> context.getString(R.string.account_sub_err_provider)
          "other_plan" -> context.getString(R.string.account_sub_err_other_plan)
          "rate" -> context.getString(R.string.account_sub_err_rate)
          else ->
            when (err.status) {
              404 -> context.getString(R.string.account_err_off)
              429 -> context.getString(R.string.account_err_slow)
              else -> context.getString(R.string.account_err_http, err.status)
            }
        }
      // Credential Manager failures other than "cancelled" or "nothing saved": typically the phone has no Google
      // account, or the app's signing certificate is not registered for Google sign-in. The e-mail code always works.
      is GetCredentialException -> context.getString(R.string.account_err_credential)
      is CreateCredentialException -> context.getString(R.string.account_err_passkey)
      is IOException -> context.getString(R.string.account_err_network)
      else -> context.getString(R.string.account_err_generic)
    }
}

/** Background account refresh (syncs rotated FCM token and reloads account snapshot). */
class AccountWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result =
    try {
      PhoneAccount.session(applicationContext).refresh()
      Result.success()
    } catch (err: CancellationException) {
      throw err
    } catch (err: IOException) {
      if (runAttemptCount < MAX_TRIES) Result.retry() else Result.failure()
    } catch (_: Exception) {
      Result.failure()
    }

  private companion object {
    const val MAX_TRIES = 6
  }
}

package fr.auxfilsdesidees.vigie.notify

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.VigieRepository
import java.io.IOException
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * A failure of the bells' server already said in the app's words ([PhoneBells.describe]): « Mes alertes » shows its
 * message as it is, and says any other error in its own words, never « HTTP 503 » nor Java's English.
 */
class BellFailure(message: String) : IOException(message)

/**
 * The bells and the rain alerts on the phone: the sync with the server ([BellSync]) over the app's preferences, run at
 * once by the page of the places or « Mes alertes » and again by WorkManager when it failed, when Firebase gives a new
 * token, and once a day while a bell or an alert is on (the server forgets a phone it has not heard of for 60 days).
 */
object PhoneBells {
  private const val PREFS = "notifications"
  private const val KEY_SITE = "debug_site_url"
  private const val NOW = "vigie-bells"
  private const val DAILY = "vigie-bells-daily"
  private const val FIRST_DAILY_H = 2L
  private val FULL = setOf(429, 503)

  /** Firebase puts no limit of its own to the wait of its token, and the others wait behind [telling]. */
  private const val TOKEN_MS = 30_000L

  /**
   * One telling at a time: the page, the background and a route being saved, together, registered the phone twice, and one
   * secret was lost.
   */
  private val telling = Mutex()

  internal fun prefs(context: Context): KeyValue {
    val p = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    return object : KeyValue {
      override fun read(key: String): String? = p.getString(key, null)

      override fun write(key: String, value: String) = p.edit { putString(key, value) }
    }
  }

  /** The site that keeps the bells: the public one, or a local one a debug build was started with (loopback only). */
  internal fun siteUrl(context: Context): String {
    val debug = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    return prefs(context).read(KEY_SITE)?.takeIf { debug && it.isNotEmpty() } ?: VigieRepository.BASE_URL
  }

  /** A debug build only (see `MainActivity.localApi`): the bells go to this local site until the next start without it. */
  fun useLocalSite(context: Context, url: String?) = prefs(context).write(KEY_SITE, url.orEmpty())

  private fun sync(context: Context): BellSync =
    BellSync(
      prefs(context),
      BellServer(siteUrl(context)),
      hasSavedRoutes = { RouteStore(AppData.settings(context)).hasRoutes() },
    ) { withTimeoutOrNull(TOKEN_MS) { VigieNotifications.token(context) } ?: error("no token from Firebase") }

  /** The point of « Ici » the server keeps, noted once after the update ([BellSync.noteHere]), before « Ici » moves. */
  fun noteHere(context: Context) = sync(context).noteHere(AppData.places(context).load())

  fun secret(context: Context): String? = prefs(context).read(BellSync.KEY_SECRET)?.takeIf { it.isNotEmpty() }

  /**
   * Provisions an anonymous `device_secret` (`POST /account/app/device` with `places = []`) before saving a route
   * while signed out. The daily work waits for [routeSaved]: its first run comes at once, and with no route and no bell yet
   * it made the server forget the phone just registered, before the route reached it.
   */
  suspend fun ensureRouteDevice(context: Context): String? {
    if (!VigieNotifications.available(context)) return null
    VigieNotifications.makeChannels(context)
    return telling.withLock { sync(context).ensureSecret(TimeZone.getDefault().id) }
  }

  /** A route saved while signed out is in the phone's store: the daily work tells the server the phone is alive (60 days). */
  fun routeSaved(context: Context) {
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, daily())
  }

  /**
   * The server refused the secret of [ensureRouteDevice]: it forgot this phone (60 days without news).
   * The phone registers again ([BellSync.renewSecret]); its alerts, forgotten with it, are told again in the background.
   */
  suspend fun renewRouteDevice(context: Context): String? {
    if (!VigieNotifications.available(context)) return null
    val s = telling.withLock { sync(context).renewSecret(AppData.places(context).load(), TimeZone.getDefault().id) }
    if (AppData.places(context).load().needsServer) later(context)
    return s
  }

  /** Tells the server the bells of now; a failure is tried again in the background ([retry], the page's call). */
  suspend fun run(context: Context, retry: Boolean = true): BellState {
    val choices = AppData.places(context).load()
    val hasRoutes = RouteStore(AppData.settings(context)).hasRoutes()
    val noFirebase = choices.needsServer && !VigieNotifications.available(context)
    // The categories exist before the first message: Android files a message of an unknown category elsewhere.
    if ((choices.needsServer || hasRoutes) && VigieNotifications.available(context)) VigieNotifications.makeChannels(context)
    val state =
      try {
        if (noFirebase) BellState.Failed(noFirebase())
        else telling.withLock { sync(context).sync(AppData.places(context).load(), TimeZone.getDefault().id) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        BellState.Failed(describe(err), full = err is ApiException && err.status in FULL)
      }
    val work = WorkManager.getInstance(context)
    when (dailyFor(state, hasRoutes, noFirebase)) {
      Daily.NOW -> work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, daily())
      Daily.LATER -> work.enqueueUniquePeriodicWork(DAILY, ExistingPeriodicWorkPolicy.KEEP, dailyAfterFailure())
      Daily.STOP -> work.cancelUniqueWork(DAILY)
      Daily.AS_IT_IS -> Unit
    }
    // Rain alerts that did not go for a passing reason go again soon; a server that does not take them, tomorrow.
    val again = state is BellState.Failed && !noFirebase || ((state as? BellState.On)?.rain as? RainSync.Failed)?.later == true
    if (retry && again) later(context)
    return state
  }

  /** The rain alerts and what they told, for « Mes alertes »: null when the server keeps none of this phone. */
  suspend fun alerts(context: Context): Result<AlertList?> = alerts { sync(context).alerts() }

  /** What [read] gives, or why it could not: the failure travels as a [BellFailure], so that « Mes alertes » shows it. */
  internal suspend fun alerts(read: suspend () -> AlertList?): Result<AlertList?> =
    try {
      Result.success(read())
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      Result.failure(alertsFailure(err))
    }

  /** Why the alerts could not be read, in the app's words. */
  internal fun alertsFailure(err: Exception): BellFailure =
    BellFailure(if (err is ApiException && err.status == 404) BellSync.NOT_YET else describe(err))

  /** A test notification: how many were sent, or why not. */
  suspend fun test(context: Context): Result<Int?> = test { sync(context).test() }

  /** What [send] gives, or why it could not, as a [BellFailure] too. */
  internal suspend fun test(send: suspend () -> Int?): Result<Int?> =
    try {
      Result.success(send())
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      Result.failure(testFailure(err))
    }

  /** Why the test notification could not be asked, in the app's words. */
  internal fun testFailure(err: Exception): BellFailure = BellFailure(describe(err))

  /** Sync in the background, as soon as the network is there. */
  fun later(context: Context) {
    val request =
      OneTimeWorkRequestBuilder<BellWorker>()
        .setConstraints(online())
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
        .build()
    WorkManager.getInstance(context).enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, request)
  }

  private fun daily() = PeriodicWorkRequestBuilder<BellWorker>(1, TimeUnit.DAYS).setConstraints(online()).build()

  /** What a sync does of the daily work. */
  internal enum class Daily { NOW, LATER, STOP, AS_IT_IS }

  /**
   * The daily work goes on while the server has something to know. After a failure too: the tries of [later] give up after
   * about an hour, and a bell set while the server was away for longer stayed lit, with a server that did not know the phone.
   */
  internal fun dailyFor(state: BellState, hasRoutes: Boolean, noFirebase: Boolean): Daily =
    when (state) {
      is BellState.Failed -> if (noFirebase) Daily.AS_IT_IS else Daily.LATER
      is BellState.On -> Daily.NOW
      BellState.Off -> if (hasRoutes) Daily.NOW else Daily.STOP
    }

  /** The daily work after a sync that failed: its first run waits until the tries of [later] are over, not to run beside them. */
  internal fun dailyAfterFailure(): PeriodicWorkRequest =
    PeriodicWorkRequestBuilder<BellWorker>(1, TimeUnit.DAYS)
      .setConstraints(online())
      .setInitialDelay(FIRST_DAILY_H, TimeUnit.HOURS)
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
      .build()

  private fun online() = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

  internal fun noFirebase(): String =
    Lang.pick(
      "Cette version de l'appli ne reçoit pas de notification.",
      "This build of the app does not receive notifications.",
    )

  fun describe(err: Exception): String =
    when (err) {
      is ApiException ->
        when (err.status) {
          503 -> Lang.pick(
            "Le serveur de Vigie ne peut plus prendre de téléphone pour l'instant.",
            "The Vigie server cannot take any more phones for now.",
          )
          429 -> Lang.pick(
            "Trop d'essais d'un coup : réessayez plus tard.",
            "Too many attempts at once: try again later.",
          )
          404 -> Lang.pick(
            "Le serveur de Vigie n'envoie pas encore de notification.",
            "The Vigie server does not send notifications yet.",
          )
          else -> Lang.pick(
            "Le serveur de Vigie a répondu une erreur (${err.status}).",
            "The Vigie server answered with an error (${err.status}).",
          )
        }
      is IOException -> Lang.pick(
        "Pas de réponse du serveur de Vigie. Nouvel essai plus tard.",
        "No answer from the Vigie server. Will try again later.",
      )
      else -> Lang.pick(
        "Les notifications n'ont pas pu être réglées. Nouvel essai plus tard.",
        "Notifications could not be set up. Will try again later.",
      )
    }
}

/** The background sync of the bells: tried again (with growing pauses) while it fails. */
class BellWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    val state = PhoneBells.run(applicationContext, retry = false)
    val failed = state is BellState.Failed || ((state as? BellState.On)?.rain as? RainSync.Failed)?.later == true
    return if (!failed) Result.success() else if (runAttemptCount < MAX_TRIES) Result.retry() else Result.failure()
  }

  private companion object {
    const val MAX_TRIES = 6
  }
}

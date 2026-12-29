package fr.auxfilsdesidees.vigie.crash

import android.content.Context
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/** Firebase Crashlytics as [CrashReports] drives it, checked against the code of its version 21.1.0. */
internal class Crashlytics private constructor(private val context: Context, private val sdk: FirebaseCrashlytics) : CrashTool {
  /** On since the start of the app: Crashlytics then says it has nothing left even when it has, and deletes nothing. */
  private val startedOn = sdk.isCrashlyticsCollectionEnabled

  /** Whether reports were left on the phone. Asked once: the library answers only the first call of a process. */
  private val left: CompletableDeferred<Boolean> by lazy {
    CompletableDeferred<Boolean>().also { known -> sdk.checkForUnsentReports().addOnSuccessListener({ it.run() }) { any -> known.complete(any) } }
  }
  private var deleted = false

  override val enabled: Boolean get() = sdk.isCrashlyticsCollectionEnabled

  /** Takes effect in the running app too: Crashlytics reads it again at each crash. */
  override fun enable(on: Boolean) = sdk.setCrashlyticsCollectionEnabled(on)

  override suspend fun deleteLeft(): Boolean {
    // The next start, with the collection off, will tell and delete.
    if (startedOn) return false
    val any = withTimeoutOrNull(WAIT_MS) { left.await() } ?: return false
    if (any && !deleted) {
      sdk.deleteUnsentReports()
      deleted = true
      // The library deletes on its own thread and does not say when it is done.
      delay(SETTLE_MS)
    }
    return true
  }

  /**
   * The rows of Google's queue, which has no call to drop them: the file itself stays, the library has it open. Best effort,
   * the next start deletes the file ([dropQueue]).
   */
  override fun emptyQueue() {
    val file = context.getDatabasePath(QUEUE)
    if (!file.exists()) return
    runCatching {
      SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
        for (table in QUEUE_TABLES) runCatching { db.delete(table, null, null) }
      }
    }
  }

  companion object {
    private const val WAIT_MS = 10_000L
    private const val SETTLE_MS = 2_000L

    /** Where Google's transport library keeps what waits for the network. In this app only Crashlytics writes there. */
    private const val QUEUE = "com.google.android.datatransport.events"
    private val QUEUE_TABLES = listOf("events", "event_payloads", "event_metadata")

    /** Null where nothing can be sent: a build without the Firebase config, or not a release. */
    fun of(app: Context): Crashlytics? =
      runCatching {
          val data = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA).metaData
          if (data?.getBoolean(CrashReports.OFFERED) == true && FirebaseApp.getApps(app).isNotEmpty()) Crashlytics(app, FirebaseCrashlytics.getInstance()) else null
        }
        .getOrNull()

    /** Deletes the queue's file: only before Firebase starts in this process, since nothing has it open then. */
    fun dropQueue(context: Context) {
      if (context.getDatabasePath(QUEUE).exists()) context.deleteDatabase(QUEUE)
    }
  }
}

package fr.auxfilsdesidees.vigie.crash

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * What Crashlytics keeps in the app's private folder, deleted here file by file: its own call deletes the reports alone, on a
 * thread that does not say when, and nothing once it started on. [files] is the app's folder of files; [queue] the database
 * where Google's transport library keeps what waits for the network, and where only Crashlytics writes in this app. The names
 * are Crashlytics', compared with the version in the app by CrashFilesTest.
 */
internal class CrashFiles(private val files: File, private val queue: File, private val run: (File, List<String>) -> Unit = ::runSql) {
  constructor(context: Context) : this(context.filesDir, context.getDatabasePath(QUEUE))

  /**
   * Before Firebase starts in this process, while nothing has a file open. The copies of the memory Android 17 makes for
   * Crashlytics go at each start, a yes included: they hold the places and the account's session, and version 50 had the code
   * to upload them. Unless reports are being sent since an earlier start ([sending]), everything else goes too.
   */
  fun beforeStart(sending: Boolean) {
    File(files, MEMORY).deleteRecursively()
    for (folder in folders()) File(folder, UPLOADS).deleteRecursively()
    if (sending) return
    for (home in homes()) home.deleteRecursively()
    // The database and the files SQLite puts beside it.
    for (file in list(queue.parentFile)) if (file.name.startsWith(queue.name)) file.delete()
  }

  /** The reports of earlier crashes, while Crashlytics runs: the session it is writing stays. True once none is left. */
  fun dropReports(): Boolean = folders().flatMap { folder -> REPORTS.flatMap { list(File(folder, it)) } }.count { !it.deleteRecursively() } == 0

  /** What waits for the network, while Google's library has the file open: the rows go now, the file at the next start. */
  fun emptyQueue() {
    if (queue.exists()) run(queue, QUEUE_TABLES.map { "DELETE FROM $it" })
  }

  private fun homes() = list(files).filter { file -> HOMES.any { file.name.startsWith(it) } }

  /** Where Crashlytics writes: a folder by process, or its own folder when it does not know the process. */
  private fun folders() = homes().flatMap { listOf(it) + list(it) }

  companion object {
    /** Crashlytics' own memory of the setting, which it reads before the manifest. */
    const val PREFS = "com.google.firebase.crashlytics"
    const val ENABLED = "firebase_crashlytics_collection_enabled"

    const val QUEUE = "com.google.android.datatransport.events"
    val QUEUE_TABLES = listOf("events", "event_payloads", "event_metadata")
    val REPORTS = listOf("reports", "priority-reports", "native-reports")

    /** The folder of now, and the start of the names of the earlier ones. */
    private val HOMES = listOf(".crashlytics.v3", ".com.google.firebase.crashlytics")

    /** Where Android 17 writes the copies of the memory (its `ProfilingManager`, which nothing else in the app uses). */
    private const val MEMORY = "profiling"

    /** Those Crashlytics 21.1.0 was to upload. */
    private const val UPLOADS = "out-of-band-uploads"

    private fun list(folder: File?) = folder?.listFiles().orEmpty().toList()
  }
}

/** Best effort: a queue in use elsewhere, or whose tables changed, is deleted whole at the next start. */
private fun runSql(file: File, statements: List<String>) {
  runCatching {
    SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { db -> for (sql in statements) runCatching { db.execSQL(sql) } }
  }
}

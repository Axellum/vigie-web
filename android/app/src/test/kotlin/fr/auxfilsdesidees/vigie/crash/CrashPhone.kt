package fr.auxfilsdesidees.vigie.crash

import android.content.ContextWrapper
import android.content.SharedPreferences
import java.io.File

/** The private folder of the app on a phone, in [root]: real files, laid out as Crashlytics and Google's queue write them. */
internal class CrashPhone(private val root: File) : ContextWrapper(null) {
  private val prefs = mutableMapOf<String, Prefs>()

  /** The rows deleted from the queue, by table: the database itself needs a phone. */
  val emptied = mutableListOf<String>()

  override fun getFilesDir() = File(root, "files").apply { mkdirs() }

  override fun getDatabasePath(name: String) = File(root, "databases/$name")

  override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = prefs.getOrPut(name) { Prefs() }

  var answer: String?
    get() = getSharedPreferences("crash_reports", 0).getString("answer", null)
    set(value) = getSharedPreferences("crash_reports", 0).edit().putString("answer", value).apply()

  /** Crashlytics' own memory of the setting: null when it was never written, as with version 50. */
  var remembered: Boolean?
    get() = getSharedPreferences(CRASHLYTICS, 0).run { if (contains(ENABLED)) getBoolean(ENABLED, false) else null }
    set(value) = getSharedPreferences(CRASHLYTICS, 0).edit().putBoolean(ENABLED, requireNotNull(value)).apply()

  private fun write(file: File) = file.apply { parentFile?.mkdirs() }.writeText("x")

  val dump = File(filesDir, "profiling/profile_oom_1.perfetto-java-heap-dump")
  val uploads = listOf("$HOME/out-of-band-uploads", ".crashlytics.v3/other_process/out-of-band-uploads", "$OLD_HOME/out-of-band-uploads").map { File(filesDir, it) }
  val reports = listOf("$HOME/reports/r1", "$HOME/priority-reports/r2", "$HOME/native-reports/r3", "$OLD_HOME/reports/r4").map { File(filesDir, it) }
  val session = File(filesDir, "$HOME/open-sessions/s1/event0000000000")
  val settings = File(filesDir, "$HOME/com.crashlytics.settings.json")
  val queue = listOf("", "-journal", "-wal").map { getDatabasePath(QUEUE + it) }

  /** The app's own files, which nobody asked to delete. */
  val others = listOf(File(filesDir, "photos/ours"), getDatabasePath("androidx.work.workdb"))

  /** Everything a phone can hold: earlier crashes, one waiting for the network, a copy of the memory on its way. */
  fun fill() = apply { (uploads + reports + queue + others + listOf(dump, session, settings)).forEach(::write) }

  val files get() = CrashFiles(filesDir, getDatabasePath(QUEUE)) { _, statements -> emptied += statements }

  companion object {
    const val CRASHLYTICS = "com.google.firebase.crashlytics"
    const val ENABLED = "firebase_crashlytics_collection_enabled"
    const val QUEUE = "com.google.android.datatransport.events"
    private const val HOME = ".crashlytics.v3/fr.auxfilsdesidees.vigie"
    private const val OLD_HOME = ".com.google.firebase.crashlytics.files.v1"
  }

  private class Prefs : SharedPreferences, SharedPreferences.Editor {
    private val map = mutableMapOf<String, Any?>()

    override fun getAll(): Map<String, *> = map

    override fun getString(key: String, default: String?) = map[key] as String? ?: default

    override fun getStringSet(key: String, default: Set<String>?) = default

    override fun getInt(key: String, default: Int) = map[key] as Int? ?: default

    override fun getLong(key: String, default: Long) = map[key] as Long? ?: default

    override fun getFloat(key: String, default: Float) = map[key] as Float? ?: default

    override fun getBoolean(key: String, default: Boolean) = map[key] as Boolean? ?: default

    override fun contains(key: String) = map[key] != null

    override fun edit(): SharedPreferences.Editor = this

    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

    override fun putString(key: String, value: String?) = apply { map[key] = value }

    override fun putStringSet(key: String, value: Set<String>?) = apply { map[key] = value }

    override fun putInt(key: String, value: Int) = apply { map[key] = value }

    override fun putLong(key: String, value: Long) = apply { map[key] = value }

    override fun putFloat(key: String, value: Float) = apply { map[key] = value }

    override fun putBoolean(key: String, value: Boolean) = apply { map[key] = value }

    override fun remove(key: String) = apply { map -= key }

    override fun clear() = apply { map.clear() }

    override fun commit() = true

    override fun apply() = Unit
  }
}

package fr.auxfilsdesidees.vigie.crash

import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import fr.auxfilsdesidees.vigie.MainActivity
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** What the person said of the crash reports; [key] is how it is kept. Only [Yes] lets anything leave. */
enum class CrashAnswer(val key: String) {
  /** Never asked. */
  Unasked("unasked"),

  /** Asked, and closed without an answer. */
  Closed("closed"),
  No("no"),
  Yes("yes");

  companion object {
    fun of(key: String?): CrashAnswer = entries.firstOrNull { it.key == key } ?: Unasked
  }
}

/** What [CrashReports] asks of the library that sends the reports ([Crashlytics] on a phone). */
interface CrashTool {
  /** Whether a crash would be sent. */
  val enabled: Boolean

  /** Turning it on sends the reports it finds on the phone. */
  fun enable(on: Boolean)
}

/**
 * The consent to the crash reports (the owner's decision, 2026-12-29): nothing leaves before a yes, after a no, or without an
 * answer. The question comes once, over the Accueil, once a place is chosen, never in the way of an alert ([askOnce]); the
 * answer is changed in the settings. The answer rules, and the library follows it at each start and at each change ([follow]).
 * It reads its own memory of the setting as Firebase starts, before the app can speak to it: without a yes, that memory is put
 * right just before ([beforeFirebase]).
 *
 * [tool] is null in a build with nothing to send (no Firebase config, or not a release): neither question nor setting.
 */
class CrashReports
internal constructor(private val prefs: KeyValue, private val tool: CrashTool?, private val files: CrashFiles, private val scope: CoroutineScope) {
  private val said = MutableStateFlow(CrashAnswer.of(prefs.read(ANSWER)))
  val answer: StateFlow<CrashAnswer> = said.asStateFlow()

  private val shown = MutableStateFlow(false)

  /** Whether the question is on the screen. */
  val asking: StateFlow<Boolean> = shown.asStateFlow()

  val offered: Boolean get() = tool != null

  /** Whether the app came to the front by itself: neither a notification, a widget nor a shared route opened it. */
  private var plain = true
  private val turn = Mutex()

  fun start() = follow()

  /** The app is opened ([plain]: by its icon). An alert touched while the question is there is read first: it comes back later. */
  fun opened(plain: Boolean) {
    this.plain = plain
    if (!plain && shown.value) {
      shown.value = false
      keep(CrashAnswer.Unasked)
    }
  }

  /** The app goes: its next opening is a plain one, unless [opened] says otherwise. */
  fun left() {
    plain = true
  }

  /** Asks if it was never done. Counted as soon as it is shown: whoever leaves without an answer is not asked again. */
  fun askOnce() {
    if (tool == null || !plain || said.value != CrashAnswer.Unasked) return
    keep(CrashAnswer.Closed)
    shown.value = true
  }

  /** The question closed without an answer: nothing is sent. */
  fun close() {
    shown.value = false
  }

  fun answer(yes: Boolean) {
    shown.value = false
    keep(if (yes) CrashAnswer.Yes else CrashAnswer.No)
    follow()
  }

  private fun keep(answer: CrashAnswer) {
    said.value = answer
    prefs.write(ANSWER, answer.key)
  }

  /**
   * Puts the library where the answer is. A no after a yes: off at once, on this very call, then what waited for the network
   * and what earlier crashes left are deleted. A yes: what was left is deleted first, and only then is the library turned on.
   * A yes cut short by the end of the app is finished at the next start.
   */
  private fun follow() {
    val tool = tool ?: return
    val stopped = said.value != CrashAnswer.Yes && tool.enabled
    if (stopped) tool.enable(false)
    scope.launch {
      turn.withLock {
        if (said.value == CrashAnswer.Yes) {
          if (!tool.enabled && files.dropReports() && said.value == CrashAnswer.Yes) tool.enable(true)
        } else {
          // Again: a yes still at work may have turned it on since.
          val again = tool.enabled
          if (again) tool.enable(false)
          if (stopped || again) {
            files.emptyQueue()
            files.dropReports()
          }
        }
      }
    }
  }

  companion object {
    /** The app's own line in the manifest: whether this build has anything to send (app/build.gradle.kts). */
    const val OFFERED = "fr.auxfilsdesidees.vigie.crash_reports"

    /** A file of its own, left out of the backups: another phone asks again. */
    private const val PREFS = "crash_reports"
    private const val ANSWER = "answer"

    /** What the app's notifications and widgets, and a notification Android shows by itself, put in the intent they open. */
    private val ASKED =
      setOf(
        VigieNotifications.EXTRA_KIND,
        VigieNotifications.EXTRA_POINT,
        VigieNotifications.EXTRA_TARGET,
        VigieNotifications.EXTRA_TAG,
        VigieNotifications.EXTRA_URL,
        MainActivity.EXTRA_PLACE,
        MainActivity.EXTRA_WIDGET_DEST,
      )

    /** True for the launcher's own intent: the app opened for itself, not for an alert, a widget or a shared route. */
    fun plainOpening(action: String?, data: String?, extras: Set<String>): Boolean =
      action == Intent.ACTION_MAIN && data == null && extras.none { it in ASKED || it.startsWith("google.") }

    fun plainOpening(intent: Intent?): Boolean =
      // The extras of another app may not be readable here: then it is not the launcher.
      runCatching { plainOpening(intent?.action, intent?.dataString, intent?.extras?.keySet().orEmpty()) }.getOrDefault(false)

    @Volatile private var shared: CrashReports? = null

    fun of(context: Context): CrashReports =
      shared
        ?: synchronized(this) {
          shared
            ?: context.applicationContext
              .let { app -> CrashReports(kept(app), Crashlytics.of(app), CrashFiles(app), CoroutineScope(SupervisorJob() + Dispatchers.Default)) }
              .also { shared = it }
        }

    /**
     * Before Firebase starts in this process, since it may send at once what it finds. Up to version 50 the reports and a signal
     * at each opening were sent without asking, and what a phone without a network kept leaves at the next start, before anyone
     * could answer. Without a yes, or when the yes was cut short before the library was turned on, all of it is deleted, and
     * the library is told to stay off: it still thinks it is on when the app ended just as the no was given.
     */
    fun beforeFirebase(context: Context) {
      val sending =
        runCatching {
            val own = context.getSharedPreferences(CrashFiles.PREFS, Context.MODE_PRIVATE)
            val yes = CrashAnswer.of(kept(context).read(ANSWER)) == CrashAnswer.Yes
            val on = own.getBoolean(CrashFiles.ENABLED, false)
            if (on && !yes) own.edit { putBoolean(CrashFiles.ENABLED, false) }
            on && yes
          }
          .getOrDefault(false)
      // A start never fails for a file that would not go.
      runCatching { CrashFiles(context).beforeStart(sending) }
    }

    private fun kept(context: Context): KeyValue {
      val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
      return object : KeyValue {
        override fun read(key: String): String? = prefs.getString(key, null)

        override fun write(key: String, value: String) = prefs.edit { putString(key, value) }
      }
    }
  }
}

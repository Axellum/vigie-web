package fr.auxfilsdesidees.vigie.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.Hello
import fr.auxfilsdesidees.vigie.data.MapWarm
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.reflect.KClass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Keeps the widgets current. Every half hour the places shown by a widget are read again when their copy is older than a
 * quarter of an hour; then every widget is drawn again, network or not, so that the age of an old copy stays true. A
 * widget just placed reads its own place the same way, and only the widgets of that place are drawn again, when it was
 * read. The app calls [afterChange] after each read it keeps.
 */
object WidgetRefresh {
  private const val PERIODIC = "vigie-widgets"
  private const val NOW = "vigie-widgets-now"

  /** A copy younger than this is not read again by the refresh (the app may just have read it). */
  internal const val FRESH_S = 15 * 60L

  internal fun networkConstraints(): Constraints =
    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

  /**
   * The half-hourly work runs with or without network: without it, the reads fail at once and every widget is drawn again
   * from its copy, which then says its age. A network constraint here kept the widgets as they were, with no age, for as
   * long as the phone had no network.
   */
  internal fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES).build()

  /** The read of the place of the widget [appWidgetId], just placed or set again. */
  internal fun nowRequest(appWidgetId: Int): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<RefreshWorker>()
      .setConstraints(networkConstraints())
      .setInputData(workDataOf(RefreshWorker.PLACED to appWidgetId))
      .build()

  fun schedule(context: Context) {
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, periodicRequest())
  }

  /**
   * Whether an update of the widgets [appWidgetIds] of one kind starts the half-hourly read. Glance also calls `onUpdate` when the
   * phone's language changes (`LOCALE_CHANGED`), on a phone with no widget of that kind too, with no id then: a phone without a
   * widget must not start reading every half hour, nor be counted as a phone with a widget.
   */
  internal fun startsRefresh(appWidgetIds: IntArray): Boolean = appWidgetIds.isNotEmpty()

  /** One read per widget: two widgets placed one after the other each read their place. */
  private fun now(context: Context, appWidgetId: Int) {
    WorkManager.getInstance(context).enqueueUniqueWork("$NOW-$appWidgetId", ExistingWorkPolicy.REPLACE, nowRequest(appWidgetId))
  }

  /**
   * A widget was placed, or set again, and its state saved: it is drawn at once from the copy on the phone, then its place
   * is read when the copy is old. The other widgets keep their drawing: it used to be drawn again with them all after the
   * read, read or not, five widgets for one (Pixel 6 Pro, 2026-12-15).
   */
  suspend fun placed(context: Context, appWidgetId: Int) {
    Lang.sync(context)
    val id = GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)
    widgetOf(context, appWidgetId).update(context, id)
    schedule(context)
    now(context, appWidgetId)
  }

  /** Stop the half-hourly read once no Vigie widget of either kind is left on the home screen. */
  fun cancelIfNone(context: Context) {
    val manager = AppWidgetManager.getInstance(context)
    val left = RECEIVERS.sumOf { manager.getAppWidgetIds(ComponentName(context, it.java)).size }
    if (left == 0) WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
  }

  /** All Vigie home-screen widget kinds paired with their receiver. */
  private val ENTRIES: List<Pair<KClass<out GlanceAppWidgetReceiver>, () -> GlanceAppWidget>> =
    listOf(
      PlaceWidgetReceiver::class to { PlaceWidget() },
      FriseWidgetReceiver::class to { FriseWidget() },
      ClockWidgetReceiver::class to { ClockWidget() },
      ExpressWidgetReceiver::class to { ExpressWidget() },
    )

  private val RECEIVERS: List<KClass<out GlanceAppWidgetReceiver>> = ENTRIES.map { it.first }

  /**
   * Lists every active `(GlanceAppWidget, GlanceId)` pair resolved strictly via each receiver's own
   * [AppWidgetManager.getAppWidgetIds], so two widget types can never overwrite each other even if a
   * minifier or Glance state cache ever gets out of sync.
   */
  private fun activeWidgets(context: Context): List<Pair<GlanceAppWidget, androidx.glance.GlanceId>> {
    val appWidgetManager = AppWidgetManager.getInstance(context)
    val glanceManager = GlanceAppWidgetManager(context)
    val out = ArrayList<Pair<GlanceAppWidget, androidx.glance.GlanceId>>()
    for ((receiver, factory) in ENTRIES) {
      val ids = appWidgetManager.getAppWidgetIds(ComponentName(context, receiver.java))
      if (ids.isEmpty()) continue
      val widget = factory()
      for (appWidgetId in ids) {
        runCatching { glanceManager.getGlanceIdBy(appWidgetId) }.getOrNull()?.let { gid ->
          out += widget to gid
        }
      }
    }
    return out
  }

  /** The widget behind a home screen's widget id. */
  fun widgetOf(context: Context, appWidgetId: Int): GlanceAppWidget =
    when (AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId)?.provider?.className) {
      FriseWidgetReceiver::class.java.name -> FriseWidget()
      ClockWidgetReceiver::class.java.name -> ClockWidget()
      ExpressWidgetReceiver::class.java.name -> ExpressWidget()
      else -> PlaceWidget()
    }

  /** Identifies which widget family an [appWidgetId] belongs to (for tailored config options). */
  enum class Kind { Place, Frise, Clock, Express }

  fun kindOf(context: Context, appWidgetId: Int): Kind =
    when (AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId)?.provider?.className) {
      FriseWidgetReceiver::class.java.name -> Kind.Frise
      ClockWidgetReceiver::class.java.name -> Kind.Clock
      ExpressWidgetReceiver::class.java.name -> Kind.Express
      else -> Kind.Place
    }

  internal fun previewPrefKey(receiverName: String, langEn: Boolean): String =
    "$PREVIEW_DONE:$receiverName:${if (langEn) "en" else "fr"}"

  /**
   * Give the home screen's widget list its pictures of the widgets (Android 15 and later), once per install or update
   * of the app, per widget and per language: the system limits how often an app may do it.
   */
  suspend fun publishPreview(context: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return
    Lang.sync(context)
    val installed = context.packageManager.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0)).lastUpdateTime
    val prefs = context.getSharedPreferences(PREVIEW_PREFS, Context.MODE_PRIVATE)
    for (receiver in RECEIVERS) {
      val done = previewPrefKey(receiver.java.simpleName, Lang.en)
      if (prefs.getLong(done, 0L) == installed) continue
      val result = GlanceAppWidgetManager(context).setWidgetPreviews(receiver)
      if (result == GlanceAppWidgetManager.SET_WIDGET_PREVIEWS_RESULT_SUCCESS) prefs.edit { putLong(done, installed) }
    }
  }

  private const val PREVIEW_PREFS = "widgets"
  private const val PREVIEW_DONE = "preview_published_for"

  /**
   * Glance draws a widget on the main thread (its session's worker runs there), each picture painted by the processor: four
   * widgets took that thread for 100 to 140 ms twice or three times after each read, and the app's page stood still meanwhile
   * (Pixel 6 Pro, 2026-12-15). The home screen and its widgets are not on the screen while the app is in front, so the
   * widgets wait for the app to go, and are drawn once then however many reads it kept.
   */
  private val later = LaterWhileInFront()

  /** The drawing asked when the app goes outlives its screen: going back closes the screen at once. */
  private val drawing = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  /** The app's screen is in front ([MainActivity] resumed): the widgets wait for it to go. */
  fun cameToFront() = later.cameToFront()

  /** The app's screen goes (paused, not for a rotation): the widgets are drawn now if a read waited for it. */
  fun wentAway(context: Context) {
    if (!later.away()) return
    val app = context.applicationContext
    drawing.launch {
      try {
        redraw(app)
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // The widgets keep what they show; the next read or refresh draws them again.
      }
    }
  }

  /** The phone or per-app language changed: redraw every widget and republish picker previews in the new language. */
  fun onLanguageChanged(context: Context) {
    val app = context.applicationContext
    Lang.sync(app)
    drawing.launch {
      try {
        redraw(app)
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // The widgets keep what they show; the next read or refresh draws them again.
      }
    }
  }

  /** After the app kept a read or removed a place: the widgets are drawn now, or once the app goes when it is in front. */
  suspend fun afterChange(context: Context) {
    if (later.changed()) redraw(context)
  }

  /** After the read of one place: its widgets are drawn now, or every widget once the app goes when it is in front. */
  private suspend fun afterRead(context: Context, place: String) {
    if (later.changed()) drawings.ask(setOf(place)) { drawAll(context, it) }
  }

  /**
   * Two refreshes could meet: the half-hourly one and the one asked when a widget is placed. Each read the places on its
   * own, then drew every widget with its own stamp, 155 ms apart; Glance then composed some widgets three times, their
   * state going back to the first stamp after the second (Pixel 6 Pro, 2026-12-15). The places are now read by one
   * refresh at a time, and the drawings asked close together are made once ([OneDrawing]).
   */
  private val reading = Mutex()

  private val drawings = OneDrawing(SETTLE_MS)

  /** How long a drawing waits for the asks close behind it: the second of two refreshes asks within ~0.2 s. */
  internal const val SETTLE_MS = 400L

  /** Draw every widget again from the copies on the phone, without the network; once for the asks close together. */
  suspend fun redraw(context: Context) = drawings.ask(null) { drawAll(context, it) }

  /** Draw again the widgets that show one of the [places] (their keys), or every widget when null. */
  private suspend fun drawAll(context: Context, places: Set<String>?) {
    Lang.sync(context)
    try {
      publishPreview(context)
    } catch (err: CancellationException) {
      throw err
    } catch (_: Exception) {
      // The widget list keeps its plain picture; the widgets are drawn all the same.
    }
    val stamp = System.currentTimeMillis()
    for ((widget, id) in activeWidgets(context)) {
      if (places != null && getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE] !in places) continue
      updateAppWidgetState(context, id) { it[PlaceWidget.STAMP] = stamp }
      widget.update(context, id)
    }
  }

  /**
   * A widget set on the « Ma position » of before kept that point as its key; once it became the place « Ici »
   * ([AppData.adoptHere]) the widget follows « Ici » instead. A key still followed, or another point, is left alone.
   */
  suspend fun rekeyHere(context: Context) {
    val choices = AppData.places(context).load()
    val here = choices.herePlace ?: return
    val old = here.place.pointKey
    if (choices.places.any { it.key == old }) return
    for ((widget, id) in activeWidgets(context)) {
      if (getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE] != old) continue
      updateAppWidgetState(context, id) {
        it[PlaceWidget.PLACE] = here.key
        it[PlaceWidget.NAME] = here.place.label
      }
      widget.update(context, id)
    }
  }

  /**
   * Read the places of the widgets that need it, then draw them all again. One refresh reads at a time: the second finds
   * the copies the first one read fresh, and its drawing joins the first one's.
   */
  internal suspend fun refresh(context: Context) {
    Lang.sync(context)
    val keys =
      reading.withLock {
        AppData.adoptHere(context)
        rekeyHere(context)
        val keys =
          activeWidgets(context)
            .mapNotNull { (_, id) -> getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE] }
            .toSet()
        readPlaces(context, keys)
        keys
      }
    if (keys.isNotEmpty()) afterChange(context)
  }

  /** Read the place of the widget [appWidgetId] when its copy is old, then draw again the widgets of that place. */
  internal suspend fun refreshPlaced(context: Context, appWidgetId: Int) {
    val id = runCatching { GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
    val place = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE] ?: return
    if (reading.withLock { readPlaces(context, setOf(place)) }) afterRead(context, place)
  }

  /** Read again those of the [keys] whose copy is old; true when a read was kept. */
  private suspend fun readPlaces(context: Context, keys: Set<String>): Boolean {
    if (keys.isEmpty()) return false
    var read = false
    val repository = AppData.repository(context)
    val now = System.currentTimeMillis() / 1000
    for (followed in AppData.places(context).load().places.filter { it.key in keys }) {
      val copy = repository.saved(followed.place, followed.spots)
      if (copy != null && now - copy.point.serverUtc < FRESH_S) continue
      try {
        repository.load(followed.place, followed.spots)
        read = true
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // No network, or the API failed: the copy stays, with its age.
      }
    }
    return read
  }
}

/**
 * One drawing for the asks that come close together. An ask waits for the drawing that covers it: one that starts after
 * it, and gathers the asks that come within [settleMs] of its start. An ask that comes while a drawing is under way is
 * drawn again after it, once for all such asks. An ask names the places whose widgets it draws, or null for every widget:
 * the drawing gets the places of all the asks it gathers.
 */
internal class OneDrawing(private val settleMs: Long) {
  private val drawing = Mutex()
  private val asked = AtomicLong()

  /** The last ask a finished drawing covers. */
  @Volatile private var covered = 0L

  /** The places of the asks not drawn yet, null for every widget. */
  private var wanted: Set<String>? = emptySet()

  suspend fun ask(places: Set<String>?, draw: suspend (Set<String>?) -> Unit) {
    val mine =
      synchronized(this) {
        wanted = join(wanted, places)
        asked.incrementAndGet()
      }
    drawing.withLock {
      if (covered >= mine) return
      delay(settleMs)
      val (upTo, these) = synchronized(this) { (asked.get() to wanted).also { wanted = emptySet() } }
      try {
        draw(these)
      } catch (err: Throwable) {
        // Not drawn: the next ask draws these places too.
        synchronized(this) { wanted = join(wanted, these) }
        throw err
      }
      covered = upTo
    }
  }

  private fun join(a: Set<String>?, b: Set<String>?): Set<String>? = if (a == null || b == null) null else a + b
}

/**
 * When the widgets are drawn after a change: at once while the app's screen is not in front, else once when it goes. A
 * change that comes while the screen goes is drawn at once, or by that going, never lost.
 */
internal class LaterWhileInFront {
  @Volatile private var front = false
  private val waiting = AtomicBoolean(false)

  fun cameToFront() {
    front = true
  }

  /** A change: true when the widgets are to be drawn now; false when it waits for [away]. */
  fun changed(): Boolean {
    if (!front) return true
    waiting.set(true)
    // The screen went between the two lines above: its going may have found nothing waiting.
    return !front && waiting.getAndSet(false)
  }

  /** The screen goes: true when a change waited for it, once. */
  fun away(): Boolean {
    front = false
    return waiting.getAndSet(false)
  }
}

class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    val placed = inputData.getInt(PLACED, AppWidgetManager.INVALID_APPWIDGET_ID)
    if (placed != AppWidgetManager.INVALID_APPWIDGET_ID) {
      WidgetRefresh.refreshPlaced(applicationContext, placed)
    } else {
      WidgetRefresh.refresh(applicationContext)
    }
    // While the phone is awake for the widgets, what the sea map shows first is read too, when old.
    MapWarm.warm(applicationContext)
    // The widgets' hello of the day: one more phone with a widget in the site's count, nothing that says which.
    Hello.once(applicationContext, Hello.WIDGET)
    return Result.success()
  }

  companion object {
    /** The widget whose place this read is for (just placed); absent for the half-hourly read of every widget. */
    const val PLACED = "placed"
  }
}

/**
 * The home screen's door to a Vigie widget: it starts the half-hourly refresh with the first widget and stops it with
 * the last one, of either kind.
 */
abstract class VigieWidgetReceiver : GlanceAppWidgetReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    super.onReceive(context, intent)
    if (intent.action == Intent.ACTION_LOCALE_CHANGED) WidgetRefresh.onLanguageChanged(context)
  }

  override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
    super.onUpdate(context, appWidgetManager, appWidgetIds)
    if (WidgetRefresh.startsRefresh(appWidgetIds)) WidgetRefresh.schedule(context)
  }

  override fun onEnabled(context: Context) {
    super.onEnabled(context)
    WidgetRefresh.schedule(context)
  }

  override fun onDisabled(context: Context) {
    super.onDisabled(context)
    WidgetRefresh.cancelIfNone(context)
  }
}

class PlaceWidgetReceiver : VigieWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = PlaceWidget()
}

class FriseWidgetReceiver : VigieWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = FriseWidget()
}

class ClockWidgetReceiver : VigieWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = ClockWidget()
}

class ExpressWidgetReceiver : VigieWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = ExpressWidget()
}

package fr.auxfilsdesidees.vigie.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.content.edit
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequest
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.Hello
import fr.auxfilsdesidees.vigie.data.MapWarm
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.IOException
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
 * Keeps the widgets current. Every half hour every widget is drawn again from the copies on the phone, network or not, so
 * that the age of an old copy stays true; then, on a network that reaches the Internet, the places shown by a widget are
 * read again when their copy is older than a quarter of an hour, and drawn again when a read was kept. When a copy drawn
 * without its age turns old, its places are read then on such a network, and every widget drawn again ([scheduleAgeing]):
 * without network, it says its age from then on. A widget just placed reads its own place the same way, and only the
 * widgets of that place are drawn again, when it was read. The app calls [afterChange] after each read it keeps.
 */
object WidgetRefresh {
  private const val PERIODIC = "vigie-widgets"
  private const val NOW = "vigie-widgets-now"
  private const val AGEING = "vigie-widgets-ageing"
  private const val WAITING = "vigie-widgets-network"

  /** A copy younger than this is not read again by the refresh (the app may just have read it), but for its rain ([rainPace]). */
  internal const val FRESH_S = 15 * 60L

  internal fun networkConstraints(): Constraints =
    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

  /**
   * The half-hourly work runs with or without network: without it, nothing is read and every widget is drawn again from
   * its copy, which then says its age. A network constraint here kept the widgets as they were, with no age, for as long as
   * the phone had no network.
   */
  internal fun periodicRequest(): PeriodicWorkRequest = PeriodicWorkRequestBuilder<RefreshWorker>(30, TimeUnit.MINUTES).build()

  /** The read of the place of the widget [appWidgetId], just placed or set again. */
  internal fun nowRequest(appWidgetId: Int): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<RefreshWorker>()
      .setConstraints(networkConstraints())
      .setInputData(workDataOf(RefreshWorker.PLACED to appWidgetId))
      .build()

  /**
   * The work of [delayMs] later, when a copy turns old: no constraint, for without network it draws every widget from its
   * copy, with its age; on a network that reaches the Internet it reads the places first ([readThenDraw]).
   */
  internal fun ageingRequest(delayMs: Long): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<RefreshWorker>()
      .setInitialDelay(delayMs.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
      .setInputData(workDataOf(RefreshWorker.AGEING to true))
      .build()

  /**
   * The read that waits for the network, asked by a refresh that had none. The system lets a sleeping phone (Doze) run the widgets'
   * work, without network: they said the age of their copy, and went on saying it for up to half an hour once the phone was awake.
   */
  internal fun waitingRequest(): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<RefreshWorker>()
      .setConstraints(networkConstraints())
      .setBackoffCriteria(BackoffPolicy.LINEAR, 30, TimeUnit.SECONDS)
      .setInputData(workDataOf(RefreshWorker.WAITING to true))
      .build()

  /**
   * The read asked again after one that failed on a network that reaches the Internet (the API too busy, 429, or starting again): a
   * minute later, then after one, two and four minutes more ([RefreshWorker.TRIES] tries), to spare the battery and the server. Left to the half-hourly work, one failed read
   * kept every widget on an old copy for up to half an hour.
   */
  internal fun againRequest(): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<RefreshWorker>()
      .setConstraints(networkConstraints())
      .setInitialDelay(60, TimeUnit.SECONDS)
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60, TimeUnit.SECONDS)
      .setInputData(workDataOf(RefreshWorker.WAITING to true))
      .build()

  /** One at a time, with the read that waits for the network: whichever was asked first reads for both. */
  internal fun readAgain(context: Context) {
    WorkManager.getInstance(context).enqueueUniqueWork(WAITING, ExistingWorkPolicy.KEEP, againRequest())
  }

  /** Whether a read that failed may pass a minute later: no answer, too many asks, the server in trouble; not a place it refuses. */
  internal fun worthAgain(err: Exception): Boolean =
    when (err) {
      is ApiException -> err.status == 408 || err.status == 425 || err.status == 429 || err.status >= 500
      else -> err is IOException
    }

  /** One at a time: the refreshes of a night without network leave a single read for the morning. */
  internal fun waitForNetwork(context: Context) {
    WorkManager.getInstance(context).enqueueUniqueWork(WAITING, ExistingWorkPolicy.KEEP, waitingRequest())
  }

  /**
   * When the first of the copies read at [readsUtc] (the server's times, in seconds) turns old after [nowMs], in epoch
   * milliseconds: from then on a widget says its age, and its rain as the copy still knows it ([Words.OLD_READ_S], read here,
   * not changed). Null when none will.
   */
  internal fun nextAgeingMs(readsUtc: Collection<Long>, nowMs: Long): Long? =
    readsUtc.filter { it > 0L }.map { (it + Words.OLD_READ_S) * 1000L }.filter { it > nowMs }.minOrNull()

  /** How old a copy may get while the radar has rain in the hour to come, and how far ahead a forecast rain is watched. */
  internal const val RAIN_S = 10 * 60L
  internal const val AHEAD_S = 2 * 3600L

  /**
   * How often (s) a place is read for its rain: every [RAIN_S] when it rains or will within the hour, every [FRESH_S] when the
   * forecast has rain within [AHEAD_S], for the radar may see it come sooner. Null, the half-hourly work is enough: a dry
   * spell, a place without a radar (the forecast does not change by the minute), a read too old to say anything.
   */
  internal fun rainPace(p: PointNow, now: Long): Long? {
    if (HomeBoard.nowcastStale(p, now)) return null
    val first = HomeBoard.nowcastFirst(p, now) ?: return null
    if (first >= 0) return RAIN_S
    return FRESH_S.takeIf { HomeBoard.rainSlots(p, now).any { it.wet && it.to > now && it.from < now + AHEAD_S } }
  }

  /**
   * When a place is read again for its rain (epoch s): [rainPace] after its read. A read that failed leaves that instant gone
   * by: the next try is a whole pace later, not at once.
   */
  internal fun nextRainRead(p: PointNow, now: Long): Long? = rainPace(p, now)?.let { pace -> (p.serverUtc + pace).takeIf { it > now } ?: (now + pace) }

  /** Whether the copy [p] is too young to be read again: the app may just have read it, and its rain asks nothing sooner. */
  internal fun fresh(p: PointNow, now: Long): Boolean = now - p.serverUtc < (rainPace(p, now) ?: FRESH_S)

  /** The least wait (s) before a drawing asked by an hour written large: one over in ten seconds is redrawn in a minute. */
  internal const val TURN_MIN_S = 60L

  /**
   * When the widgets are to be drawn again after [nowMs]: when a copy turns old ([ageingMs]), or before when an hour written
   * large is over ([turnsUtc], in epoch seconds: « Pluie à 15 h 55 » is false from 15:55 on). Null when nothing waits.
   */
  internal fun nextDrawingMs(ageingMs: Long?, turnsUtc: Collection<Long>, nowMs: Long): Long? =
    (turnsUtc.map { it * 1000L }.filter { it > nowMs }.map { maxOf(it, nowMs + TURN_MIN_S * 1000L) } + listOfNotNull(ageingMs)).minOrNull()

  /**
   * Whether the phone's network reaches the Internet, as the system found it (validated). The half-hourly work runs without
   * network now: on a Wi-Fi without Internet (a sign-in page), each read would keep the phone awake up to 25 s for nothing.
   */
  internal fun online(context: Context): Boolean =
    validated {
      val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return@validated null
      val network = connectivity.activeNetwork ?: return@validated null
      connectivity.getNetworkCapabilities(network)?.let { capabilities -> capabilities::hasCapability }
    }

  /**
   * Whether the active network is validated: [capabilities] gives what it has (a capability of [NetworkCapabilities] in,
   * whether it has it out), null without a network. A failure to ask reads as no network: the widgets are drawn all the
   * same, from their copies.
   */
  internal fun validated(capabilities: () -> ((capability: Int) -> Boolean)?): Boolean =
    runCatching { capabilities()?.invoke(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true }.getOrDefault(false)

  /**
   * The order of a refresh: every widget is drawn first from the copies on the phone, so that each says its age at once,
   * network or not; the places are read only on a network that reaches the Internet ([online]), and drawn again when a
   * read was kept.
   */
  internal suspend fun drawThenRead(online: Boolean, draw: suspend () -> Unit, read: suspend () -> Boolean) {
    draw()
    if (online && read()) draw()
  }

  /**
   * The order when a copy turns old: on a network that reaches the Internet the places are read first, so that a phone
   * online does not show, until the next half-hourly work, the age of a copy it can read again; then every widget is drawn,
   * read or not (a read that failed leaves the copy, which says its age). Without network, drawn from the copies.
   */
  internal suspend fun readThenDraw(online: Boolean, draw: suspend () -> Unit, read: suspend () -> Boolean) {
    if (online) read()
    draw()
  }

  fun schedule(context: Context) {
    WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, periodicRequest())
  }

  /**
   * A copy younger than [Words.OLD_READ_S] is drawn without its age, and with the rain of its hour. When the first of those
   * the widgets show ([keys]) turns old, its places are read on a network that reaches the Internet, and every widget is
   * drawn again ([readThenDraw]), so that it says its age then, without network, rather than at the next half-hourly work,
   * up to half an hour later. The same work comes earlier when the rain a widget announces begins or ends ([RainFirst.turns]:
   * « Pluie à 15 h 55 » is false from 15:55 on) and, while there is rain, to read it again and move its bars
   * ([nextRainRead]). A phone in deep sleep (Doze) is not woken: the system holds the work until it wakes, or lets it run without
   * network ([waitingRequest]).
   * Each drawing replaces the time asked before.
   */
  private suspend fun scheduleAgeing(context: Context, keys: Set<String>) {
    if (keys.isEmpty()) return
    val repository = AppData.repository(context)
    val copies = AppData.places(context).load().places.filter { it.key in keys }.mapNotNull { f -> repository.saved(f.place, f.spots) }
    val now = System.currentTimeMillis()
    val route = RouteStore(AppData.settings(context)).activePreDeparture(now / 1000)
    val turns = copies.flatMap { RainFirst.turns(BoardWidget.view("", it, now / 1000), route) + listOfNotNull(nextRainRead(it.point, now / 1000)) }
    val at = nextDrawingMs(nextAgeingMs(copies.map { it.point.serverUtc }, now), turns, now) ?: return
    // REPLACE also stops this very work when it is the one drawing: it has drawn already, this is its last step.
    WorkManager.getInstance(context).enqueueUniqueWork(AGEING, ExistingWorkPolicy.REPLACE, ageingRequest(at - now))
  }

  /** The places shown by the widgets on the home screen (their keys). */
  private suspend fun shownPlaces(context: Context): Set<String> =
    activeWidgets(context).mapNotNull { (_, id) -> getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE] }.toSet()

  /** A step after the drawing that may fail without undoing it. */
  private suspend fun quietly(step: suspend () -> Unit) {
    try {
      step()
    } catch (err: CancellationException) {
      throw err
    } catch (_: Exception) {
      // The next drawing tries again.
    }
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
    quietly { scheduleAgeing(context, shownPlaces(context)) }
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
    Lang.sync(context.applicationContext)
    onUnitsChanged(context)
  }

  /** The figures are written in other units: redraw every widget. */
  fun onUnitsChanged(context: Context) {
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
    val shown = mutableSetOf<String>()
    for ((widget, id) in activeWidgets(context)) {
      val place = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE]
      place?.let(shown::add)
      if (places != null && place !in places) continue
      updateAppWidgetState(context, id) { it[PlaceWidget.STAMP] = stamp }
      widget.update(context, id)
    }
    quietly { scheduleAgeing(context, shown) }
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
   * Draw every widget from the copies on the phone, then, [online], read the places of the widgets that need it and draw
   * them all again ([drawThenRead]). When a copy turned old ([aged]), read first, [online], then draw ([readThenDraw]). One
   * refresh reads at a time: the second finds the copies the first one read fresh, and its drawing joins the first one's.
   * [failed] is told before the drawing when a read failed that may pass later: the drawing may stop this very work
   * ([scheduleAgeing]).
   */
  internal suspend fun refresh(context: Context, online: Boolean, aged: Boolean = false, failed: () -> Unit = {}) {
    Lang.sync(context)
    val keys =
      reading.withLock {
        AppData.adoptHere(context)
        rekeyHere(context)
        shownPlaces(context)
      }
    if (keys.isEmpty()) return
    val draw: suspend () -> Unit = { afterChange(context) }
    val read: suspend () -> Boolean = { reading.withLock { readPlaces(context, keys, failed) } }
    if (aged) readThenDraw(online, draw, read) else drawThenRead(online, draw, read)
  }

  /**
   * Read the place of the widget [appWidgetId] when its copy is old, then draw again the widgets of that place. Not
   * [online], nothing: the widget was drawn from its copy when it was placed.
   */
  internal suspend fun refreshPlaced(context: Context, appWidgetId: Int, online: Boolean, failed: () -> Unit = {}) {
    if (!online) return
    val id = runCatching { GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId) }.getOrNull() ?: return
    val place = getAppWidgetState(context, PreferencesGlanceStateDefinition, id)[PlaceWidget.PLACE] ?: return
    if (reading.withLock { readPlaces(context, setOf(place), failed) }) afterRead(context, place)
  }

  /** Read again those of the [keys] whose copy is old; true when a read was kept; [failed] is told once when one failed that may pass later. */
  private suspend fun readPlaces(context: Context, keys: Set<String>, failed: () -> Unit): Boolean {
    if (keys.isEmpty()) return false
    var read = false
    var again = false
    val repository = AppData.repository(context)
    val now = System.currentTimeMillis() / 1000
    for (followed in AppData.places(context).load().places.filter { it.key in keys }) {
      val copy = repository.saved(followed.place, followed.spots)
      if (copy != null && fresh(copy.point, now)) continue
      try {
        // The warnings are kept, and the widgets drawn again, even when the weather then fails.
        repository.load(followed.place, followed.spots, onWarnings = { read = true })
        read = true
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        // No network, or the API failed: the copy stays, with its age.
        if (worthAgain(err)) again = true
      }
    }
    if (again) failed()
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
    val app = applicationContext
    val placed = inputData.getInt(PLACED, AppWidgetManager.INVALID_APPWIDGET_ID)
    val waiting = inputData.getBoolean(WAITING, false)
    return work(
      ageing = waiting || inputData.getBoolean(AGEING, false),
      waiting = waiting,
      attempt = runAttemptCount,
      online = WidgetRefresh.online(app),
      refresh = { online, aged, failed ->
        if (placed != AppWidgetManager.INVALID_APPWIDGET_ID) WidgetRefresh.refreshPlaced(app, placed, online, failed)
        else WidgetRefresh.refresh(app, online, aged, failed)
      },
      // While the phone is awake for the widgets, what the sea map shows first is read too, when old.
      warm = { MapWarm.warm(app) },
      // The widgets' hello of the day: one more phone with a widget in the site's count, nothing that says which.
      hello = { Hello.once(app, Hello.WIDGET) },
      waitForNetwork = { WidgetRefresh.waitForNetwork(app) },
      readAgain = { WidgetRefresh.readAgain(app) },
    )
  }

  companion object {
    /** The widget whose place this read is for (just placed); absent for the half-hourly read of every widget. */
    const val PLACED = "placed"

    /** A copy turned old: its places are read first when online, then every widget is drawn ([WidgetRefresh.ageingRequest]). */
    const val AGEING = "ageing"

    /** The read that waited for the network ([WidgetRefresh.waitingRequest]). */
    const val WAITING = "waiting"

    /** How many times the read that waited is tried while the network does not reach the Internet or the read fails. */
    internal const val TRIES = 4

    /**
     * What a run does, apart from Android (tested on the JVM). The widgets are refreshed: when a copy turned old ([ageing]),
     * read first on a network that reaches the Internet ([online]) and then drawn, else drawn first and then read; and on
     * such a network the half-hourly work also reads the sea map and says the hello of the day. Not online, a read is left
     * waiting for the network ([waitForNetwork]). That one ([waiting]) leaves no other: it is tried again while the network
     * settles, [TRIES] times. A read that failed online keeps its copy, with its age, and is asked again a minute later
     * ([readAgain]), [TRIES] times too; then the next half hour tries again.
     */
    internal suspend fun work(
      ageing: Boolean,
      online: Boolean,
      refresh: suspend (online: Boolean, aged: Boolean, failed: () -> Unit) -> Unit,
      warm: suspend () -> Unit,
      hello: suspend () -> Unit,
      waiting: Boolean = false,
      attempt: Int = 0,
      waitForNetwork: () -> Unit = {},
      readAgain: () -> Unit = {},
    ): ListenableWorker.Result {
      val next = if (attempt + 1 < TRIES) ListenableWorker.Result.retry() else ListenableWorker.Result.success()
      if (waiting && !online) return next
      var failed = false
      refresh(online, ageing) {
        failed = true
        if (!waiting) readAgain()
      }
      if (waiting && failed) return next
      if (!online) waitForNetwork()
      if (online && !ageing) {
        warm()
        hello()
      }
      return ListenableWorker.Result.success()
    }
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

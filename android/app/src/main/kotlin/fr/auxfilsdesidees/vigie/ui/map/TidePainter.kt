package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.DisplayMetrics
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.PortNow
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TideSea
import fr.auxfilsdesidees.vigie.data.TideView
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/** A label of a port to put on the map: its picture ([image], drawn once by [draw]), and the side of the point it is on. */
internal class TidePin(val place: PinPlace, val image: String?, val draw: () -> Bitmap)

/**
 * Puts the map of the tides on the map: one picture of the stretch in view ([TidePicture]), under the names of the base map, and the
 * labels of the ports over it. The picture is made again when the map has moved, when its shores have loaded, and at each instant
 * asked: it runs from one to the next, so that the wave is seen to travel. The site's `src/lib/tideFieldPainter.ts`, and the run
 * of its `tideFieldLayer.svelte.ts`.
 *
 * It lives as long as the map; [run] draws on one style of it, one image at a time: what comes meanwhile (another hour, a port just
 * read, a move) waits for the image under way and never stops the run.
 */
internal class TidePainter(
  private val mapView: MapView,
  private val map: MapLibreMap,
  private val metrics: DisplayMetrics,
  /** The phone's animations are off: the picture jumps from one instant to the next. */
  private val still: Boolean,
  /** The parts of the screen over the map, in pixels: no label goes under them. */
  private val covers: () -> List<TownPicker.Cover>,
) {
  private val density = metrics.density
  private val wake = Channel<Unit>(Channel.CONFLATED)

  /** The instant on screen, on its way to the one chosen. */
  private var shown: Long? = null
  private var sea: TideSea? = null
  private var sharp: Bitmap? = null
  private var quick: Bitmap? = null
  private var pinsMoved = true

  /**
   * A stretch of the map, cut and ready to be painted; [fromTiles]: along the base map's own coast; [under]: the parts of it the
   * search and the bars were over, where a word would not be read.
   */
  private class Cut(val picture: TidePicture, val grid: TideFieldGrid, val scale: Float, val fromTiles: Boolean, val close: Boolean, val under: List<DpBox>)

  /** What a picture was painted with: the same is not painted twice. */
  private data class Painted(val cut: Cut, val view: TideView, val t: Long, val present: Boolean, val taken: List<DpBox>, val en: Boolean, val zone: String)

  /** The labels are to be placed again: something over the map has moved. */
  fun placeAgain() {
    pinsMoved = true
    wake.trySend(Unit)
  }

  suspend fun run(style: Style, light: Boolean, states: StateFlow<TideFieldModel.State>) = one.withLock { draw(style, light, states) }

  /** On one style at a time: the one before may still be painting the picture they share. */
  private val one = Mutex()

  private suspend fun draw(style: Style, light: Boolean, states: StateFlow<TideFieldModel.State>) = coroutineScope {
    val palette = TidePalette.of(light)
    var cut: Cut? = null
    // A stretch is to be cut, once the base map has its coast there.
    var wanted = true
    var loaded = false
    var late = false
    var lateJob: Job? = null
    var painted: Painted? = null
    var taken = emptyList<DpBox>()
    var goal = 0L
    var from = 0L
    var started = 0L
    var running = false
    var held = false

    fun want() {
      wanted = true
      loaded = false
      late = false
      lateJob?.cancel()
      // The base map's coast is waited for this long; after it, the grid's own stands in until it comes.
      lateJob = launch {
        delay(COAST_WAIT_MS)
        late = true
        wake.trySend(Unit)
      }
      // The map may be at rest already: drawn once more, it says when it has every tile.
      map.triggerRepaint()
    }

    val moved = MapLibreMap.OnCameraIdleListener {
      pinsMoved = true
      want()
      wake.trySend(Unit)
    }
    val idle = MapView.OnDidBecomeIdleListener {
      if (wanted) {
        loaded = true
        wake.trySend(Unit)
      }
    }
    map.addOnCameraIdleListener(moved)
    mapView.addOnDidBecomeIdleListener(idle)
    launch { states.collect { wake.trySend(Unit) } }
    try {
      pinsMoved = true
      want()
      while (true) {
        val s = states.value
        val meta = s.meta
        val grid = s.grid
        if (s.on != held && style.isFullyLoaded) {
          held = s.on
          MapLayers.holdSea(style, held)
          if (held) want()
        }
        // Past the instants the map reaches, nothing is drawn rather than another time's tide.
        if (!s.on || meta == null || grid == null || s.t > s.last || !style.isFullyLoaded) {
          MapLayers.hideTide(style)
          noPorts()
          if (!s.on) {
            sharp = null
            quick = null
            sea = null
          }
          cut = null
          shown = null
          painted = null
          running = false
          pinsMoved = true
          wake.receive()
          if (!wanted) want()
          continue
        }
        val portsNow = labels(s)
        MapLayers.showTidePins(style, portsNow, metrics)

        if (s.ready && cut != null && cut.grid !== grid && !wanted) want()
        if (wanted && s.ready && (loaded || late)) {
          val next = cut(style, s, grid, fromTiles = loaded)
          if (loaded) {
            wanted = false
            lateJob?.cancel()
          }
          late = false
          if (next != null) cut = next
          else {
            cut = null
            MapLayers.hideTidePicture(style)
          }
        }
        val at = cut
        if (at == null) {
          wake.receive()
          continue
        }

        // The minute of the clock is enough for « now ».
        val target = s.chosen ?: (s.nowS / 60 * 60)
        val last = shown
        if (last == null || still || last == target || abs(target - last) > RUN_MAX_S || (s.chosen == null && abs(target - last) < MINUTES_S)) {
          shown = target
          running = false
        } else {
          val now = SystemClock.uptimeMillis()
          if (!running || goal != target) {
            running = true
            goal = target
            from = last
            started = now
          }
          val x = min(1f, (now - started) / TideFieldModel.HOUR_MS.toFloat())
          shown = from + ((target - from) * x).toLong()
          if (x >= 1f) running = false
        }
        val t = shown ?: target
        // Played, the sharp picture and its words wait for the end.
        val quickly = running || s.playing
        val pinsTaken =
          portsNow.map { pin ->
            val port = pin.place.port
            // A little wider than the labels: a word does not touch them.
            pin.place.box.moved(at.picture.frame.x(port.lon), at.picture.frame.y(port.lat)).grown(6f)
          } + at.under
        if (!quickly) taken = pinsTaken
        val paint = Painted(at, s.view, t, s.chosen == null, if (quickly) emptyList() else taken, Lang.en, TimeZone.getDefault().id)
        if (quickly || paint != painted) {
          val bitmap = bitmap(at, quickly)
          val zone = TimeZone.getDefault()
          val o =
            TidePaint(
              view = s.view,
              t = t,
              palette = palette,
              running = quickly,
              words =
                TideMapWords(
                  crest =
                    if (s.chosen == null) Lang.pick("pleine mer maintenant", "high water now")
                    else TideWords.clock(t, zone).let { Lang.pick("pleine mer à $it", "high water at $it") },
                  hour = { TideWords.hour(it, zone) },
                  pivot = Lang.pick("la marée tourne ici, sans monter", "the tide turns here, without rising"),
                ),
              taken = pinsTaken,
              close = at.close,
            )
          withContext(Dispatchers.Default) { at.picture.paint(bitmap, o) }
          // Another background may have been chosen meanwhile.
          if (!style.isFullyLoaded) return@coroutineScope
          MapLayers.showTidePicture(style, bitmap, at.picture.frame)
          painted = paint.takeIf { !quickly }
        }
        if (running) continue
        wake.receive()
      }
    } finally {
      map.removeOnCameraIdleListener(moved)
      mapView.removeOnDidBecomeIdleListener(idle)
    }
  }

  /** The stretch in view, cut along the coast; null when the grid has nothing there. */
  private suspend fun cut(style: Style, s: TideFieldModel.State, grid: TideFieldGrid, fromTiles: Boolean): Cut? {
    val b = map.projection.visibleRegion.latLngBounds
    val zoom = map.cameraPosition.zoom
    val centre = map.cameraPosition.target?.longitude ?: 0.0
    val place = TideFrame.of(GeoBox(b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth), centre, zoom, grid) ?: return null
    val meta = s.meta ?: return null
    val features = if (fromTiles) MapLayers.seaOf(style) else null
    val scale = scale(place.frame, PIXELS_REST)
    val known = sea?.takeIf { it.grid === grid }
    // The map may be turned: the stretch is wider than the screen then, and nothing says where the bars are over it.
    val straight = map.cameraPosition.let { it.bearing == 0.0 && it.tilt == 0.0 }
    val under = if (straight) overlays().map { it.moved(place.seen.left, place.seen.top) } else emptyList()
    return withContext(Dispatchers.Default) {
      val whole = known ?: TideSea.of(meta, grid)
      val shore = if (features != null) TideShore.ofTiles(features, place.frame, place.seen, scale) else TideShore.ofGrid(grid, place.frame, scale)
      Cut(TidePicture(meta, whole, place.frame, place.seen, shore), grid, scale, features != null, zoom >= CLOSE_FROM_ZOOM, under) to whole
    }.let { (cut, whole) ->
      sea = whole
      cut
    }
  }

  /** The pixels of a picture per dp: the screen's own, fewer when the picture would be too large. */
  private fun scale(frame: TideFrame, most: Float): Float =
    minOf(density, sqrt(most / (frame.w * frame.h)), MAX_SIDE / max(frame.w, frame.h))

  /** The picture to paint on: one at rest, a smaller one while the time runs; MapLibre keeps its own copy of what it is given. */
  private fun bitmap(cut: Cut, quickly: Boolean): Bitmap {
    val frame = cut.picture.frame
    val scale = if (quickly) min(cut.scale, scale(frame, PIXELS_RUN)) else cut.scale
    val w = max(2, (frame.w * scale).toInt())
    val h = max(2, (frame.h * scale).toInt())
    val known = if (quickly) quick else sharp
    if (known != null && known.width == w && known.height == h) return known
    // The one it replaces is let go first: Android 7 holds both in the app's own memory.
    if (quickly) quick = null else sharp = null
    return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { if (quickly) quick = it else sharp = it }
  }

  // ----------------------------------------------------------------------------------------------------- the labels of the ports

  private val _taken = MutableStateFlow<List<SpotLayout.Taken>>(emptyList())
  /** The room of the ports on the map and of their labels, which the beaches leave them. */
  val taken: StateFlow<List<SpotLayout.Taken>> = _taken.asStateFlow()

  private var places = emptyList<PinPlace>()
  private var placedFor: Any? = null

  /** No port is on the map: the beaches have their room back, and the labels are placed again when they return. */
  private fun noPorts() {
    placedFor = null
    _taken.value = emptyList()
  }

  /** The labels of the ports at the instant chosen, their sides chosen again when the map has moved or the view changed. */
  private fun labels(s: TideFieldModel.State): List<TidePin> {
    val data =
      s.portsNear
        ?: return emptyList<TidePin>().also { noPorts() }
    val zone = TimeZone.getDefault()
    val tides =
      TidePorts.ALL.mapNotNull { port -> data.ports.firstOrNull { it.id == port.id }?.let { port to TidePorts.now(it.extremes, s.t) } }
    val said = tides.associate { (port, now) -> port.id to TideWords.pin(s.view, now, zone) }
    val key = listOf(s.view, data, Lang.en)
    if (pinsMoved || key != placedFor) {
      pinsMoved = false
      placedFor = key
      val at =
        tides.map { (port, _) ->
          val px = map.projection.toScreenLocation(LatLng(port.lat, port.lon))
          val words = said[port.id]
          // As wide as the widest hour, so that a label keeps its side while the time runs.
          val w = if (words == null) 0f else max(TidePinArt.width(port.name, words, s.view), if (s.view == TideView.Range) 0f else TidePinArt.width(port.name, widest(), s.view))
          PinAt(port, px.x / density, px.y / density, w)
        }
      places =
        TidePins.place(
          at.filter { it.w > 0 },
          mapView.width / density,
          mapView.height / density,
          overlays(),
        )
      _taken.value =
        places.map { (port, _, box) -> SpotLayout.Taken(port.lat, port.lon, PillRoom(box.right - box.left, -box.top, box.bottom), dx = (box.left + box.right) / 2) }
    }
    val now: Map<String, PortNow?> = tides.associate { (port, n) -> port.id to n }
    return places.map { place ->
      val port = place.port
      val words = said[port.id]
      if (place.side == null || words == null) return@map TidePin(place.copy(side = null), null) { error("no label") }
      val state = now[port.id]
      val full = if (state == null || state.rangeM < TidePorts.HARDLY_ANY_M) 0.5f else state.full.toFloat()
      // A step in twenty is as fine as the drawing shows.
      val step = if (s.view == TideView.Now) (full * 20).toInt() else 0
      TidePin(place, "$IMAGE${port.id}|${s.view.id}|$words|$step") {
        TidePinArt.draw(port.name, words, s.view, step / 20f, density, metrics.densityDpi)
      }
    }
  }

  /** The parts of the screen over the map, in dp. */
  private fun overlays() = covers().map { DpBox(it.left / density, it.top / density, it.right / density, it.bottom / density) }

  private fun widest() = Lang.pick("↓ basse à 00\u00a0h\u00a000", "↓ high at 00:00")

  companion object {
    const val IMAGE = "vigie-tide-port:"

    /** The most pixels of a picture: at rest, and while the time runs. */
    private const val PIXELS_REST = 4.2e6f
    private const val PIXELS_RUN = 1.3e6f

    /** The longest side of a texture every phone takes. */
    private const val MAX_SIDE = 4096f
    private const val COAST_WAIT_MS = 4000L

    /** Past this gap (seconds) the picture jumps: running through several tides in under a second says nothing. */
    private const val RUN_MAX_S = 13 * 3600

    /** The minutes that pass by themselves are not run through. */
    private const val MINUTES_S = 900

    /** The closest zoom at which the map only shows the colours and the line of high water. */
    private const val CLOSE_FROM_ZOOM = 3.4
  }
}

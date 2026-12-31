package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.PointF
import android.os.SystemClock
import fr.auxfilsdesidees.vigie.data.TownWeather
import kotlin.math.floor
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Keeps the towns' pills of a [style] of the [map] up to date while it moves: the towns are read from the tiles as they come, not
 * only once everything is drawn, and laid out from those known ([TownPool]) several times a second. Everything runs on the main
 * thread but the work on the whole list ([TownPool.rank]). One for each style: another base map has other tiles.
 */
internal class TownsOnMap(private val view: MapView, private val map: MapLibreMap, private val style: Style, private val density: Float, private val model: TownWeatherModel) {
  private val pool = TownPool()
  /** Tiles to read; the towns to rank again. */
  private val tiles = Channel<Unit>(Channel.CONFLATED)
  private val ranks = Channel<Unit>(Channel.CONFLATED)
  private var moving = false
  private var laidAt = 0L
  /** Whether the tiles, the view or the lists changed since the map was last at rest. */
  private var changed = true
  /** At rest, drawn with every tile, and to be laid out so once the towns read last are ranked. */
  private var rested = false
  /** Whether the towns of this style are known: the pills of the style before stay until then. */
  private var ready = false
  /** The closest zoom since the map was last drawn with every tile: some tiles of it may still be there. */
  private var closest = map.cameraPosition.zoom

  private val onSource =
    MapView.OnSourceChangedListener { id ->
      if (!id.startsWith(MapLayers.OWN)) {
        changed = true
        tiles.trySend(Unit)
      }
    }
  // Drawn with every tile. It comes after each drawing (a radar that plays, a pill that changes): the tiles are read again for something new only.
  private val onRest =
    MapView.OnDidBecomeIdleListener {
      if (changed) {
        changed = false
        closest = map.cameraPosition.zoom
        read()
        places()
        if (pool.size == 0) {
          ready = true
          if (model.followed.value.isNotEmpty()) ranks.trySend(Unit)
        }
      }
      lay(whole = true)
    }
  private val onMove =
    MapLibreMap.OnCameraMoveListener {
      moving = true
      changed = true
      rested = false
      closest = max(closest, map.cameraPosition.zoom)
      if (SystemClock.uptimeMillis() - laidAt >= LAY_MS) lay()
    }
  private val onStill =
    MapLibreMap.OnCameraIdleListener {
      moving = false
      lay()
      tiles.trySend(Unit)
    }

  /** Until it is cancelled. */
  suspend fun run() {
    view.addOnSourceChangedListener(onSource)
    view.addOnDidBecomeIdleListener(onRest)
    map.addOnCameraMoveListener(onMove)
    map.addOnCameraIdleListener(onStill)
    try {
      coroutineScope {
        tiles.trySend(Unit)
        launch {
          for (x in tiles) {
            read()
            delay(READ_MS)
          }
        }
        launch {
          for (x in ranks) {
            rank()
            delay(READ_MS)
          }
        }
        // What the pills show changes their width, and so the room they leave.
        launch {
          model.state.distinctUntilChanged { a, b -> a.summary === b.summary && a.cells === b.cells && a.moment == b.moment }.collect { if (pool.size > 0 || ready) ranks.trySend(Unit) }
        }
        // The layer turned on, the lists of the beaches and of the ski areas read: at the rest of the map that follows a drawing.
        launch {
          combine(model.state.map { it.on }.distinctUntilChanged(), model.extraPlaces) { on, _ -> on }.collect {
            changed = true
            map.triggerRepaint()
            // What a followed place stands for may be in them.
            if (ready && model.followed.value.isNotEmpty()) ranks.trySend(Unit)
          }
        }
        launch { model.followed.collect { if (ready) ranks.trySend(Unit) } }
        launch { model.slopes.collect { if (ready) ranks.trySend(Unit) } }
        launch { model.sea.collect { if (ready) ranks.trySend(Unit) } }
      }
    } finally {
      view.removeOnSourceChangedListener(onSource)
      view.removeOnDidBecomeIdleListener(onRest)
      map.removeOnCameraMoveListener(onMove)
      map.removeOnCameraIdleListener(onStill)
    }
  }

  private val width get() = view.width / density
  private val height get() = view.height / density

  /** The towns the tiles there name now. */
  private fun read() {
    if (!model.state.value.on || map.cameraPosition.zoom < TownWeather.MIN_ZOOM) return
    val tile = floor(closest)
    var more = false
    for (c in TownPicker.read(style)) more = pool.add(c, tile) || more
    if (more) ranks.trySend(Unit)
  }

  /** The beaches and the ski areas there, once every town is known: they take the room the towns leave. */
  private fun places() {
    val at = middle()
    if (model.state.value.on && pool.add(model.extraPlaces.value, at.latitude, at.longitude, map.cameraPosition.zoom, width, height)) ranks.trySend(Unit)
  }

  /**
   * The towns laid out again. [whole]: the map is drawn with every tile; the weather of those not known is then asked for, in one
   * request, once those read last are ranked.
   */
  private fun lay(whole: Boolean = rested) {
    rested = whole
    if (!ready) return
    val at = middle()
    val zoom = map.cameraPosition.zoom
    laidAt = SystemClock.uptimeMillis()
    if (zoom < TownWeather.MIN_ZOOM) return model.towns(emptyList(), still = whole)
    val pills = pool.view(at.latitude, at.longitude, zoom, width, height, still = !moving, read = whole)
    model.towns(pills.drawn, pills.seen, still = pills.whole)
  }

  private suspend fun rank() {
    val at = middle()
    val known = pool.known(at.latitude, at.longitude, map.cameraPosition.zoom, width, height)
    val version = pool.version
    val now = model.state.value
    val followed = model.followed.value
    val places = model.extraPlaces.value
    val slopes = model.slopes.value
    val sea = model.sea.value
    val list =
      withContext(Dispatchers.Default) {
        TownPool.rank(KeptPills.merge(known, followed, places, slopes), sea) { t -> TownPicker.roomWidth(now.readingOf(t), t.name, t.kind) + if (t.star) KeptPills.STAR_ROOM else 0f }
      }
    pool.rankedAs(list, version)
    ready = true
    // Changed while they were ranked: ranked again with them.
    if (followed != model.followed.value || slopes != model.slopes.value || sea !== model.sea.value || (followed.isNotEmpty() && places !== model.extraPlaces.value)) ranks.trySend(Unit)
    lay()
  }

  /** The point under the middle of the screen: that of the camera is the middle of what a sheet left free, also once it is closed. */
  private fun middle(): LatLng = map.projection.fromScreenLocation(PointF(view.width / 2f, view.height / 2f)).wrap()

  private companion object {
    /** Between two readings of the tiles, which takes the main thread; between two layouts while the map moves. */
    const val READ_MS = 250L
    const val LAY_MS = 80L
  }
}

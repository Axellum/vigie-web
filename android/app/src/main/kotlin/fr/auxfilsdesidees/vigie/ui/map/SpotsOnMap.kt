package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.PointF
import android.os.SystemClock
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import kotlin.math.abs
import kotlin.math.pow
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.maplibre.android.maps.MapLibreMap

/**
 * Keeps the pills of the beaches of the sea ([SpotLayout]) up to date while the map moves: which are drawn hangs on the zoom, and on the
 * pills of the cities, which come before them; those far from the view are left out. Everything runs on the main thread; the list is
 * given again only when it changes.
 */
internal class SpotsOnMap(private val density: Float) {
  private val _shown = MutableStateFlow<List<SpotShown>>(emptyList())
  val shown: StateFlow<List<SpotShown>> = _shown.asStateFlow()
  private val _freed = MutableStateFlow<Set<String>>(emptySet())
  /** The followed places without a pill among the towns' whose label has its room, the pill that had it being one of the sea now. */
  val freed: StateFlow<Set<String>> = _freed.asStateFlow()

  /**
   * Until it is cancelled: the [pills] of the coast, the places [followed] that are marked on the map, the beach whose sheet is open
   * ([chosen]), the labels of the [ports] of the tides.
   */
  suspend fun run(map: MapLibreMap, pills: List<SpotPill>, followed: List<FollowedPlace>, chosen: String?, towns: TownWeatherModel, ports: StateFlow<List<SpotLayout.Taken>>?) {
    if (pills.isEmpty()) {
      _shown.value = emptyList()
      _freed.value = emptySet()
      return
    }
    fun lay() {
      val s = towns.state.value
      val drawn = if (s.on && s.near) s.towns else emptyList()
      fun width(t: TownInView) = TownPicker.roomWidth(s.readingOf(t), t.name, t.kind) + TownPicker.PILL_EDGE
      val byKey = drawn.filter { it.kept != null }.associateBy { it.kept }
      val cities = drawn.filter { it.city && it.kept == null }.map { SpotLayout.Taken(it.lat, it.lon, TownPillArt.townRoom(width(it), kept = false)) }
      fun labelRoom(f: FollowedPlace) = Marks.placeRoom(KeptPills.pillName(f.place.label), density)
      // A followed place is a pill among the towns', or a label with its name while none of them is; beside the pill of another, nothing.
      fun roomOf(f: FollowedPlace) = byKey[f.key]?.let { TownPillArt.townRoom(width(it) + KeptPills.STAR_ROOM, kept = true) } ?: labelRoom(f).takeIf { byKey.isEmpty() }
      val zoom = map.cameraPosition.zoom
      val all = SpotLayout.shown(pills, zoom, followed, ::roomOf, cities, chosen, ports?.value.orEmpty())
      val free =
        if (byKey.isEmpty()) emptySet()
        else {
          val left = byKey.values.filterNot { SpotLayout.hides(it.kept!!, all) }.map { SpotLayout.Taken(it.lat, it.lon, TownPillArt.townRoom(width(it) + KeptPills.STAR_ROOM, kept = true)) }
          followed
            .filter { f -> f.key !in byKey }
            .filter { f ->
              val label = SpotLayout.Taken(f.place.lat, f.place.lon, labelRoom(f))
              SpotLayout.free(label, all, zoom) && left.none { SpotLayout.meet(label, it, zoom) }
            }
            .mapTo(HashSet()) { it.key }
        }
      val middle = map.projection.fromScreenLocation(PointF(map.width / 2, map.height / 2))
      val (x, y) = TownPool.worldX(middle.longitude) to TownPool.worldY(middle.latitude)
      val px = 2.0.pow(zoom) * density
      val now = all.filter { it.own || (abs(it.pill.x - x) * px <= map.width * AROUND && abs(it.pill.y - y) * px <= map.height * AROUND) }
      if (now != _shown.value) _shown.value = now
      if (free != _freed.value) _freed.value = free
    }
    var laidAt = 0L
    val onMove =
      MapLibreMap.OnCameraMoveListener {
        val at = SystemClock.uptimeMillis()
        if (at - laidAt >= LAY_MS) {
          laidAt = at
          lay()
        }
      }
    val onStill = MapLibreMap.OnCameraIdleListener { lay() }
    map.addOnCameraMoveListener(onMove)
    map.addOnCameraIdleListener(onStill)
    try {
      coroutineScope {
        lay()
        ports?.let { launch { it.collect { lay() } } }
        launch { towns.state.map { Triple(it.on && it.near, it.towns, it.moment) to (it.cells to it.summary) }.distinctUntilChanged().collect { lay() } }
        awaitCancellation()
      }
    } finally {
      map.removeOnCameraMoveListener(onMove)
      map.removeOnCameraIdleListener(onStill)
    }
  }

  private companion object {
    /** Between two layouts while the map moves. */
    const val LAY_MS = 80L
    /** Of the view, from its middle: half of it is seen, the rest is drawn before it comes in. */
    const val AROUND = 1.0
  }
}

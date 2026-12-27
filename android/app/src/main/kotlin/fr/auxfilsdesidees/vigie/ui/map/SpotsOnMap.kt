package fr.auxfilsdesidees.vigie.ui.map

import android.os.SystemClock
import fr.auxfilsdesidees.vigie.data.FollowedPlace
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
 * pills of the cities, which come before them. Everything runs on the main thread; the list is given again only when it changes.
 */
internal class SpotsOnMap(private val density: Float) {
  private val _shown = MutableStateFlow<List<SpotShown>>(emptyList())
  val shown: StateFlow<List<SpotShown>> = _shown.asStateFlow()

  /** Until it is cancelled: the [pills] of the coast, the places [followed] that are marked on the map, the beach whose sheet is open ([chosen]). */
  suspend fun run(map: MapLibreMap, pills: List<SpotPill>, followed: List<FollowedPlace>, chosen: String?, towns: TownWeatherModel) {
    if (pills.isEmpty()) {
      _shown.value = emptyList()
      return
    }
    fun lay() {
      val s = towns.state.value
      val drawn = if (s.on && s.near) s.towns else emptyList()
      fun width(t: TownInView) = TownPicker.roomWidth(s.readingOf(t), t.name, t.kind) + TownPicker.PILL_EDGE
      val byKey = drawn.filter { it.kept != null }.associateBy { it.kept }
      val cities = drawn.filter { it.city && it.kept == null }.map { SpotLayout.Taken(it.lat, it.lon, TownPillArt.townRoom(width(it), kept = false)) }
      // A followed place is a pill among the towns', or a label with its name (KeptPills).
      fun roomOf(f: FollowedPlace) =
        byKey[f.key]?.let { TownPillArt.townRoom(width(it) + KeptPills.STAR_ROOM, kept = true) } ?: Marks.placeRoom(KeptPills.pillName(f.place.label), density)
      val now = SpotLayout.shown(pills, map.cameraPosition.zoom, followed, ::roomOf, cities, chosen)
      if (now != _shown.value) _shown.value = now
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
  }
}

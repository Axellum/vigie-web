package fr.auxfilsdesidees.vigie.data

import kotlin.math.hypot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.doubleOrNull

/**
 * Pure point-in-polygon and flat-plane degree distance helpers ported from the site (`src/lib/avalancheRegions.ts`,
 * matching the API's shapely `distance`). No network, no Android dependency.
 *
 * Positions are `[lon, lat]` pairs (`DoubleArray` of size >= 2), matching GeoJSON.
 */
object GeoGeometry {
  /** Ray casting on one ring (first and last positions may or may not repeat). */
  fun ringHolds(ring: List<DoubleArray>, lon: Double, lat: Double): Boolean {
    var inside = false
    var j = ring.size - 1
    for (i in ring.indices) {
      val pi = ring[i]
      val pj = ring[j]
      val xi = pi[0]
      val yi = pi[1]
      val xj = pj[0]
      val yj = pj[1]
      if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
      j = i
    }
    return inside
  }

  /** Whether a polygon (outer ring first, then optional holes) holds `(lon, lat)`. */
  fun polygonHolds(rings: List<List<DoubleArray>>, lon: Double, lat: Double): Boolean {
    if (rings.isEmpty() || !ringHolds(rings[0], lon, lat)) return false
    for (k in 1 until rings.size) {
      if (ringHolds(rings[k], lon, lat)) return false
    }
    return true
  }

  /** Shortest distance from `(lon, lat)` to polygon edges in degrees on a flat plane, matching shapely's `distance`. */
  fun polygonsDistanceDeg(polygons: List<List<List<DoubleArray>>>, lat: Double, lon: Double): Double {
    var best = Double.POSITIVE_INFINITY
    for (rings in polygons) {
      for (ring in rings) {
        for (i in 1 until ring.size) {
          val a = ring[i - 1]
          val b = ring[i]
          val ax = a[0]
          val ay = a[1]
          val dx = b[0] - ax
          val dy = b[1] - ay
          val len = dx * dx + dy * dy
          val t = if (len == 0.0) 0.0 else (((lon - ax) * dx + (lat - ay) * dy) / len).coerceIn(0.0, 1.0)
          val d = hypot(lon - (ax + t * dx), lat - (ay + t * dy))
          if (d < best) best = d
        }
      }
    }
    return best
  }

  internal fun parsePositions(array: JsonArray): List<DoubleArray> =
    array.mapNotNull { item ->
      val p = item as? JsonArray ?: return@mapNotNull null
      if (p.size < 2) return@mapNotNull null
      val lon = (p[0] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
      val lat = (p[1] as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
      doubleArrayOf(lon, lat)
    }

  internal fun parseRings(array: JsonArray): List<List<DoubleArray>> =
    array.mapNotNull { ring -> (ring as? JsonArray)?.let(::parsePositions) }
}

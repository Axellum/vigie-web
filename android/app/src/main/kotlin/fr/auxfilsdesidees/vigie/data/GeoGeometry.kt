package fr.auxfilsdesidees.vigie.data

import kotlin.math.cos
import kotlin.math.hypot
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Pure point-in-polygon and distance helpers ported from the site (`src/lib/near.ts`, plus the flat-plane degree distance
 * used by `src/lib/avalancheRegions.ts` to match the API's shapely `distance`). No network, no Android dependency.
 *
 * Positions are `[lon, lat]` pairs (`DoubleArray` of size >= 2), matching GeoJSON.
 */
object GeoGeometry {
  const val EARTH_RADIUS_KM = 6371.0088
  private const val RAD = Math.PI / 180.0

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

  /** Whether a GeoJSON area (`Polygon`, `MultiPolygon`, or `GeometryCollection`) holds `(lat, lon)`. */
  fun geometryHolds(geometry: JsonObject, lat: Double, lon: Double): Boolean {
    val type = geometry["type"].str() ?: return false
    return when (type) {
      "Polygon" -> {
        val coords = geometry["coordinates"] as? JsonArray ?: return false
        polygonHolds(parseRings(coords), lon, lat)
      }
      "MultiPolygon" -> {
        val coords = geometry["coordinates"] as? JsonArray ?: return false
        coords.any { poly ->
          val rings = poly as? JsonArray ?: return@any false
          polygonHolds(parseRings(rings), lon, lat)
        }
      }
      "GeometryCollection" -> {
        val geoms = geometry["geometries"] as? JsonArray ?: return false
        geoms.any { g ->
          val obj = g as? JsonObject ?: return@any false
          geometryHolds(obj, lat, lon)
        }
      }
      else -> false
    }
  }

  /** Shortest distance from `(lat, lon)` to segment `a -> b`, in km, on a flat projection around the point. */
  private fun segmentKm(lat: Double, lon: Double, a: DoubleArray, b: DoubleArray): Double {
    val kx = cos(lat * RAD) * RAD * EARTH_RADIUS_KM
    val ky = RAD * EARTH_RADIUS_KM
    val ax = (a[0] - lon) * kx
    val ay = (a[1] - lat) * ky
    val bx = (b[0] - lon) * kx
    val by = (b[1] - lat) * ky
    val dx = bx - ax
    val dy = by - ay
    val len = dx * dx + dy * dy
    val t = if (len == 0.0) 0.0 else (-(ax * dx + ay * dy) / len).coerceIn(0.0, 1.0)
    return hypot(ax + t * dx, ay + t * dy)
  }

  /** Shortest distance from `(lat, lon)` to the edge of an area (`Polygon`, `MultiPolygon`, `GeometryCollection`), in km. */
  fun edgeDistanceKm(geometry: JsonObject, lat: Double, lon: Double): Double? {
    val type = geometry["type"].str() ?: return null
    val polygons: List<List<List<DoubleArray>>> =
      when (type) {
        "Polygon" -> {
          val coords = geometry["coordinates"] as? JsonArray ?: return null
          listOf(parseRings(coords))
        }
        "MultiPolygon" -> {
          val coords = geometry["coordinates"] as? JsonArray ?: return null
          coords.mapNotNull { (it as? JsonArray)?.let(::parseRings) }
        }
        "GeometryCollection" -> {
          val geoms = geometry["geometries"] as? JsonArray ?: return null
          var best = Double.POSITIVE_INFINITY
          for (g in geoms) {
            val obj = g as? JsonObject ?: continue
            val d = edgeDistanceKm(obj, lat, lon) ?: continue
            if (d < best) best = d
          }
          return if (best.isFinite()) best else null
        }
        else -> return null
      }
    var best = Double.POSITIVE_INFINITY
    for (rings in polygons) {
      for (ring in rings) {
        for (i in 1 until ring.size) {
          val d = segmentKm(lat, lon, ring[i - 1], ring[i])
          if (d < best) best = d
        }
      }
    }
    return if (best.isFinite()) best else null
  }

  /** Shortest distance from `(lat, lon)` to a line (`LineString` or `MultiLineString`), in km; null for other shapes. */
  fun lineDistanceKm(geometry: JsonObject, lat: Double, lon: Double): Double? {
    val type = geometry["type"].str() ?: return null
    val lines: List<List<DoubleArray>> =
      when (type) {
        "LineString" -> {
          val coords = geometry["coordinates"] as? JsonArray ?: return null
          listOf(parsePositions(coords))
        }
        "MultiLineString" -> {
          val coords = geometry["coordinates"] as? JsonArray ?: return null
          coords.mapNotNull { (it as? JsonArray)?.let(::parsePositions) }
        }
        else -> return null
      }
    var best = Double.POSITIVE_INFINITY
    for (line in lines) {
      for (i in 1 until line.size) {
        val d = segmentKm(lat, lon, line[i - 1], line[i])
        if (d < best) best = d
      }
      if (line.size == 1) {
        val d = Geo.km(lat, lon, line[0][1], line[0][0])
        if (d < best) best = d
      }
    }
    return if (best.isFinite()) best else null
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

  private fun kotlinx.serialization.json.JsonElement?.str(): String? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
}

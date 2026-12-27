package fr.auxfilsdesidees.vigie.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances on the Earth and the rounding of a position: what the place and spot choices need, nothing more. */
object Geo {
  private const val EARTH_KM = 6371.0

  /** Great-circle distance in km (haversine). */
  fun km(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dp = p2 - p1
    val dl = Math.toRadians(lon2 - lon1)
    val a = sin(dp / 2).pow(2) + cos(p1) * cos(p2) * sin(dl / 2).pow(2)
    return 2 * EARTH_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
  }

  /** The catalogue's spots sorted by distance to the point, nearest first, each with its distance in km. */
  fun nearest(spots: List<CatalogueSpot>, lat: Double, lon: Double): List<Pair<CatalogueSpot, Double>> =
    spots.map { it to km(lat, lon, it.lat, it.lon) }.sortedBy { it.second }

  /** The spots followed by default for a new place: the nearest ones within [SUGGEST_KM], [SUGGEST_COUNT] at most. */
  fun suggested(spots: List<CatalogueSpot>, lat: Double, lon: Double): List<String> =
    nearest(spots, lat, lon).takeWhile { it.second <= SUGGEST_KM }.take(SUGGEST_COUNT).map { it.first.id }

  /** The distance of the nearest spot when it is over [SUGGEST_KM]: no spot is then « near » the point. Null otherwise. */
  fun farKm(spots: List<CatalogueSpot>, lat: Double, lon: Double): Double? =
    nearest(spots, lat, lon).firstOrNull()?.second?.takeIf { it > SUGGEST_KM }

  /**
   * How many of the spots to add, [kms] away and nearest first, are listed: those within [SUGGEST_KM], [step] at first and [step]
   * more at each touch of « Plus loin » ([steps]); farther ones only once it was touched. None: there is no spot « near » the place.
   */
  fun listed(kms: List<Double>, steps: Int, step: Int): Int =
    minOf(kms.size, minOf(step, kms.count { it <= SUGGEST_KM }) + steps * step)

  const val SUGGEST_KM = 60.0
  const val SUGGEST_COUNT = 3

  /**
   * A position rounded to two decimals, about 1 km: the phone's own position never leaves it more precise than that (the
   * site rounds the home the same way).
   */
  fun roundKm(value: Double): Double = (value * 100).roundToLong() / 100.0

  /**
   * The node of the API's grid of [stepDeg] degrees (0.05 for the forecast, 0.01 for the rain of the next hour) whose weather
   * the API answers for a point, worked out as the API's `snap_to_grid` (`app/collectors/grid.py`) and the site's
   * `snapToGrid` (`src/lib/near.ts`) do, in the same order: the quotient rounded half to even, as Python's `round` (39.5 goes
   * to 40, 38.5 to 38; `Math.round` and `roundToLong` send a half up, so San Sebastian went to the node east of the API's),
   * the latitude kept within -90 and 90, the longitude brought back within -180 and 180, then 4 decimals and never a
   * negative zero. Every node of the API's grids the app works out comes from here; GridNodesTest checks it against the
   * nodes the API's own code gave.
   */
  fun gridNode(lat: Double, lon: Double, stepDeg: Double): Pair<Double, Double> {
    val nodeLat = (Math.rint(lat / stepDeg) * stepDeg).coerceIn(-90.0, 90.0)
    var nodeLon = Math.rint(lon / stepDeg) * stepDeg
    if (nodeLon > 180.0) nodeLon -= 360.0 else if (nodeLon < -180.0) nodeLon += 360.0
    return decimals4(nodeLat) to decimals4(nodeLon)
  }

  /**
   * Python's `round(v, 4) + 0.0` on a node: a whole number of steps of whole ten-thousandths lies a few ulps from its
   * decimal, so `v * 1e4` lies a few ulps from a whole number, never near a half, and dividing it back gives the float
   * nearest the decimal, as Python's does. Adding 0.0 turns a negative zero into 0.0.
   */
  private fun decimals4(v: Double): Double = Math.rint(v * 1e4) / 1e4 + 0.0

  /** The 0.01° (about 1 km) grid node rounded to two decimals, never producing negative zero. */
  fun gridNode2(lat: Double, lon: Double, stepDeg: Double = 0.01): Pair<Double, Double> {
    val (nLat, nLon) = gridNode(lat, lon, stepDeg)
    return (Math.rint(nLat * 1e2) / 1e2 + 0.0) to (Math.rint(nLon * 1e2) / 1e2 + 0.0)
  }

  /** Query fragment snapped to the 0.01° grid node with two decimals (e.g. `lat=47.75&lon=-3.37`). */
  fun nodeQuery(
    lat: Double,
    lon: Double,
    latKey: String = "lat",
    lonKey: String = "lon",
    stepDeg: Double = 0.01,
  ): String {
    val (nLat, nLon) = gridNode2(lat, lon, stepDeg)
    return String.format(java.util.Locale.ROOT, "%s=%.2f&%s=%.2f", latKey, nLat, lonKey, nLon)
  }
}

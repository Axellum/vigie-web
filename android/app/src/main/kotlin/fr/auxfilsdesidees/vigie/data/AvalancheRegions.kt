package fr.auxfilsdesidees.vigie.data

import android.content.Context
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/**
 * Resolves a kept place's own avalanche massif locally on the phone from the site's bundled outlines
 * (`assets/avalanche-regions.json`, copied by `tools/avalanche_regions_asset.py`), mirroring `src/lib/avalancheRegions.ts`
 * and `avalancheOfPlace` in `src/lib/avalanches.ts`.
 *
 * When a place lies in another massif than its `0.01°` grid node, `/v1/point` returns the node's massif (or none), whereas
 * `/v1/avalanches?...&cell=0.01` lists every massif the cell touches (`cell_regions`, vigie-api ADR 0092).
 */
object AvalancheRegions {
  const val ASSET_NAME = "avalanche-regions.json"

  /** The API's `_BOUNDARY_TOLERANCE_DEG`: a point this close to an outline whose polygon misses it still matches. */
  const val REGION_TOLERANCE_DEG = 0.005

  /** Half a 0.05° cell to the node, half to the edge, plus the tolerance (matches `src/lib/avalancheRegions.ts`). */
  const val CELL_REACH_DEG = 0.05 + REGION_TOLERANCE_DEG

  /**
   * Reach around a 0.01° grid node within which a massif outline can still affect a place inside its cell:
   * half-diagonal of a 0.01° cell (`0.005 * sqrt(2) ≈ 0.007071°`) + [REGION_TOLERANCE_DEG] (`0.005°`) = `0.012071°`,
   * rounded up to `0.0121°`.
   */
  const val NODE_BORDER_REACH_DEG = 0.0121

  /** Euregio, French Alps, Corsica and Pyrenees boxes (`[west, south, east, north]`), matching `AVALANCHE_REGION_BOXES`. */
  val BOXES: List<DoubleArray> =
    listOf(
      doubleArrayOf(10.04, 45.61, 13.02, 47.8),
      doubleArrayOf(5.19, 43.88, 7.78, 46.46),
      doubleArrayOf(8.72, 41.64, 9.34, 42.61),
      doubleArrayOf(-1.37, 42.27, 2.74, 43.22),
    )

  data class Outline(
    val id: String,
    val name: String?,
    val area: Double,
    val polygons: List<List<List<DoubleArray>>>,
    val minLon: Double = Double.NEGATIVE_INFINITY,
    val minLat: Double = Double.NEGATIVE_INFINITY,
    val maxLon: Double = Double.POSITIVE_INFINITY,
    val maxLat: Double = Double.POSITIVE_INFINITY,
  )

  data class Outlines(val euregio: List<Outline>, val bra: List<Outline>)

  data class CellRegion(
    val regionId: String,
    val regionName: String?,
    val coveredBy: String?,
    val status: String,
    val maxLevel: Int?,
    val validUntilUtc: Long?,
  )

  data class AvalanchesAnswer(
    val status: String,
    val coveredBy: String?,
    val regionName: String?,
    val maxLevel: Int?,
    val validUntilUtc: Long?,
    val cellRegions: List<CellRegion>,
  )

  private val SHOWN_STATUSES = setOf("active", "confirmed_none")
  private val REGION_STATUSES = setOf("active", "confirmed_none", "unavailable")

  fun inBoxes(lat: Double, lon: Double): Boolean =
    BOXES.any { b -> lon >= b[0] && lon <= b[2] && lat >= b[1] && lat <= b[3] }

  fun parse(text: String): Outlines {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return Outlines(emptyList(), emptyList())
    return Outlines(
      euregio = parseList(root["euregio"] as? JsonArray),
      bra = parseList(root["bra"] as? JsonArray),
    )
  }

  private fun parseList(array: JsonArray?): List<Outline> =
    array
      ?.mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = o["id"].str() ?: return@mapNotNull null
        val area = o["area"].dbl() ?: return@mapNotNull null
        val polys = (o["polygons"] as? JsonArray)?.mapNotNull { p -> (p as? JsonArray)?.let(GeoGeometry::parseRings) }.orEmpty()
        var minLon = Double.POSITIVE_INFINITY
        var minLat = Double.POSITIVE_INFINITY
        var maxLon = Double.NEGATIVE_INFINITY
        var maxLat = Double.NEGATIVE_INFINITY
        for (rings in polys) {
          for (ring in rings) {
            for (pt in ring) {
              if (pt[0] < minLon) minLon = pt[0]
              if (pt[0] > maxLon) maxLon = pt[0]
              if (pt[1] < minLat) minLat = pt[1]
              if (pt[1] > maxLat) maxLat = pt[1]
            }
          }
        }
        Outline(id = id, name = o["name"].str(), area = area, polygons = polys, minLon = minLon, minLat = minLat, maxLon = maxLon, maxLat = maxLat)
      }
      .orEmpty()

  private fun holds(r: Outline, lat: Double, lon: Double): Boolean =
    r.polygons.any { rings -> GeoGeometry.polygonHolds(rings, lon, lat) }

  private fun matchIn(regions: List<Outline>, lat: Double, lon: Double): Outline? {
    var inside: Outline? = null
    for (r in regions) {
      if (holds(r, lat, lon) && (inside == null || r.area < inside.area)) inside = r
    }
    if (inside != null) return inside
    var near: Outline? = null
    var nearDeg = Double.POSITIVE_INFINITY
    for (r in regions) {
      val d = GeoGeometry.polygonsDistanceDeg(r.polygons, lat, lon)
      if (d <= REGION_TOLERANCE_DEG && (d < nearDeg || (d == nearDeg && near != null && r.area < near.area))) {
        near = r
        nearDeg = d
      }
    }
    return near
  }

  /** Euregio micro-region before BRA massif; smallest area holding the point, else nearest within [REGION_TOLERANCE_DEG]. */
  fun regionAt(outlines: Outlines, lat: Double, lon: Double): String? =
    (matchIn(outlines.euregio, lat, lon) ?: matchIn(outlines.bra, lat, lon))?.id

  /**
   * Whether the `0.01°` grid node `(nodeLat, nodeLon)` lies within [NODE_BORDER_REACH_DEG] of any massif border
   * (including nodes sitting right on an edge, distance 0). Decided on the node alone so the presence of
   * `/v1/avalanches?...&cell=0.01` never reveals which side of a border the place is on (ADR 0092).
   */
  fun nodeNearBorder(outlines: Outlines, nodeLat: Double, nodeLon: Double): Boolean =
    anyBorderWithin(outlines.euregio, nodeLat, nodeLon) || anyBorderWithin(outlines.bra, nodeLat, nodeLon)

  private fun anyBorderWithin(regions: List<Outline>, lat: Double, lon: Double): Boolean {
    for (r in regions) {
      if (
        lon < r.minLon - NODE_BORDER_REACH_DEG ||
        lon > r.maxLon + NODE_BORDER_REACH_DEG ||
        lat < r.minLat - NODE_BORDER_REACH_DEG ||
        lat > r.maxLat + NODE_BORDER_REACH_DEG
      ) {
        continue
      }
      if (GeoGeometry.polygonsDistanceDeg(r.polygons, lat, lon) <= NODE_BORDER_REACH_DEG) return true
    }
    return false
  }

  /** Parses `GET /v1/avalanches` (only the fields needed for the kept place's summary + `cell_regions`). */
  fun parseAvalanches(text: String): AvalanchesAnswer? {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
    val status = root["status"].str() ?: return null
    val cellRegions =
      (root["cell_regions"] as? JsonArray)
        ?.mapNotNull { el ->
          val c = el as? JsonObject ?: return@mapNotNull null
          val id = c["region_id"].str() ?: return@mapNotNull null
          val st = c["status"].str()?.takeIf { it in REGION_STATUSES } ?: return@mapNotNull null
          CellRegion(
            regionId = id,
            regionName = c["region_name"].str(),
            coveredBy = c["covered_by"].str(),
            status = st,
            maxLevel = c["max_danger_level"].lvl(),
            validUntilUtc = firstValidUntil(c["bulletins"] as? JsonArray),
          )
        }
        .orEmpty()
    return AvalanchesAnswer(
      status = status,
      coveredBy = root["covered_by"].str(),
      regionName = root["region_name"].str(),
      maxLevel = root["max_danger_level"].lvl(),
      validUntilUtc = firstValidUntil(root["bulletins"] as? JsonArray),
      cellRegions = cellRegions,
    )
  }

  /**
   * The end of the bulletin in force: the first one not expired; when all have expired, the latest end among them, kept
   * as `/v1/point` keeps it (`VigieParser`), so that the home page sees a past date and hides the pill rather than taking
   * a missing date for an open one.
   */
  private fun firstValidUntil(bulletins: JsonArray?): Long? {
    if (bulletins == null) return null
    var expiredUntil: Long? = null
    for (el in bulletins) {
      val b = el as? JsonObject ?: continue
      val id = b["bulletin_id"].str() ?: continue
      if (id.isEmpty()) continue
      val until = b["valid_until"].str()?.let(VigieParser::isoSeconds) ?: continue
      if (b["is_expired"].bool() != true) return until
      if (expiredUntil == null || until > expiredUntil) expiredUntil = until
    }
    return expiredUntil
  }

  /**
   * Picks the place's own avalanche summary from [answer] and [region] (`avalancheOfPlace` in `src/lib/avalanches.ts`):
   * - If `cellRegions` is empty (SLF, NVE, or older API): keeps the node's answer.
   * - If `region == null`: returns null unless `coveredBy` is `slf_avalanche` or `nve_avalanche`.
   * - Otherwise returns the matching entry in `cellRegions` (even `unavailable` -> null, never a neighbour's massif),
   *   falling back to the node's answer only when the region is not listed at all.
   */
  fun avalancheOfPlace(answer: AvalanchesAnswer, region: String?): Avalanche? {
    if (answer.cellRegions.isEmpty()) return answer.toAvalancheOrNull()
    if (region == null) {
      return if (answer.coveredBy == "slf_avalanche" || answer.coveredBy == "nve_avalanche") {
        answer.toAvalancheOrNull()
      } else {
        null
      }
    }
    val own = answer.cellRegions.firstOrNull { it.regionId == region } ?: return answer.toAvalancheOrNull()
    return own.toAvalancheOrNull()
  }

  private fun AvalanchesAnswer.toAvalancheOrNull(): Avalanche? =
    if (status in SHOWN_STATUSES) Avalanche(status, maxLevel, validUntilUtc, regionName) else null

  private fun CellRegion.toAvalancheOrNull(): Avalanche? =
    if (status in SHOWN_STATUSES) Avalanche(status, maxLevel, validUntilUtc, regionName) else null

  private val cacheLock = Any()
  @Volatile private var cachedLoaded = false
  @Volatile private var cachedOutlines: Outlines? = null

  internal var assetStream: (Context, String) -> java.io.InputStream = { c, name -> c.assets.open(name) }

  internal fun resetCacheForTest() {
    synchronized(cacheLock) {
      cachedLoaded = false
      cachedOutlines = null
    }
  }

  /** Lazy in-memory loader backed by the app's bundled `assets/avalanche-regions.json`. */
  fun loader(context: Context): () -> Outlines? {
    val app = context.applicationContext
    return {
      if (!cachedLoaded) {
        synchronized(cacheLock) {
          if (!cachedLoaded) {
            cachedOutlines =
              runCatching {
                assetStream(app, ASSET_NAME).bufferedReader(Charsets.UTF_8).use { parse(it.readText()) }
              }.getOrNull()
            cachedLoaded = true
          }
        }
      }
      cachedOutlines
    }
  }

  private fun kotlinx.serialization.json.JsonElement?.str(): String? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

  private fun kotlinx.serialization.json.JsonElement?.dbl(): Double? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.doubleOrNull

  private fun kotlinx.serialization.json.JsonElement?.bool(): Boolean? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.booleanOrNull

  private fun kotlinx.serialization.json.JsonElement?.lvl(): Int? =
    (this as? kotlinx.serialization.json.JsonPrimitive)?.intOrNull?.takeIf { it in 1..5 }
}

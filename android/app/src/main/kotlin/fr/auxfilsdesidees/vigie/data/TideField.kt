package fr.auxfilsdesidees.vigie.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** What the map of the tides answers: where the sea is high or low now, when high water comes, how far the water rises. */
enum class TideView(val id: String) {
  Now("now"),
  When("when"),
  Range("range");

  companion object {
    /** The view kept on the phone; [Now] without one, or with one this version does not know. */
    fun of(raw: String?): TideView = entries.firstOrNull { it.id == raw } ?: Now
  }
}

/**
 * Astronomical arguments and metadata returned by `/data/tide-field.json` (`vtid-1`). [model] is the tide model of the grid
 * as the API names it (« EOT20 », « FES2022b »), null when it names none: never a model by default.
 */
data class TideFieldMeta(
  val model: String?,
  val version: String,
  val format: String,
  val gridUrl: String,
  val nativeStepDeg: Double,
  val latBounds: Pair<Double, Double>,
  val constituents: List<String>,
  val referenceUtc: Long,
  val omegaRadS: List<Double>,
  val phaseRad: List<Double>,
  val factor: List<Double>,
  val validWindowDays: Int,
  val limits: String,
  val disclaimer: String,
  val attribution: String,
  val stale: Boolean = false,
)

/**
 * Decoded little-endian `vtid-1` binary grid slice returned by `/data/tide-field/grid.bin`.
 * [mask]: 0 = land/artefact, 1 = open ocean, 2 = coastal (north-to-south rows, west-to-east columns).
 * [constants]: shape `(constituents, 2, height, width)`, real then imaginary in units of [unitM].
 */
class TideFieldGrid(
  val version: String,
  val constituents: Int,
  val width: Int,
  val height: Int,
  val west: Double,
  val south: Double,
  val east: Double,
  val north: Double,
  val unitM: Double,
  val mask: ByteArray,
  val constants: ShortArray,
)

/**
 * The open-ocean grid of the tide as the site serves it (`/data/tide-field.json`, `/data/tide-field/grid.bin`; vigie-api ADR
 * 0104 and 0105): its metadata, its little-endian `vtid-1` slices and the boxes they are asked by. A port of
 * `src/lib/tideField.ts`; [TideSea] and [tideWave] work the tide out of it, on the phone. `Long` epoch seconds only (no
 * `java.time`), as the rest of the map.
 */
object TideField {
  const val ON_KEY = "map_tide_field"
  const val VIEW_KEY = "map_tide_view"
  const val OTHERS_KEY = "map_tide_others"
  const val META_REFRESH_MS = 3_600_000L
  const val RETRY_MS = 60_000L

  /** A port farther than this is not the coast of a place. */
  private const val COAST_KM = 1000.0

  private const val VTID_HEADER_BYTES = 32
  private const val VTID_MAGIC = "VTID"
  private const val VTID_VERSION = 1
  private const val BOX_SNAP_DEG = 10.0
  private const val LAT_LIMIT = 66.0
  private val VERSION_RE = Regex("^[0-9a-f]{6,32}$")

  /** Parses metadata from `/data/tide-field.json` (camelCase site proxy, with snake_case fallback). */
  fun parseMeta(raw: String): TideFieldMeta {
    val root = Json.parseToJsonElement(raw) as? JsonObject ?: throw IllegalArgumentException("invalid tide field payload")
    val version = root["version"].str() ?: ""
    require(VERSION_RE.matches(version)) { "invalid tide field version" }
    val format = root["format"].str()
    require(format == "vtid-1") { "unsupported tide field format: $format" }
    val constituents = root["constituents"].arr().mapNotNull { it.str() }
    val omega = (root["omegaRadS"] ?: root["omega_rad_s"]).arr().mapNotNull { it.dbl() }
    val phase = (root["phaseRad"] ?: root["phase_rad"]).arr().mapNotNull { it.dbl() }
    val factor = root["factor"].arr().mapNotNull { it.dbl() }
    require(
      constituents.isNotEmpty() &&
        omega.size == constituents.size &&
        phase.size == constituents.size &&
        factor.size == constituents.size
    ) { "mismatched tide field astronomical arrays" }
    val boundsArr = (root["latBounds"] ?: root["lat_bounds"]).arr().mapNotNull { it.dbl() }
    val latBounds = if (boundsArr.size == 2) boundsArr[0] to boundsArr[1] else -LAT_LIMIT to LAT_LIMIT
    val refUtc = (root["referenceUtc"] ?: root["reference_utc"]).lng()
      ?: throw IllegalArgumentException("missing tide field referenceUtc")
    return TideFieldMeta(
      model = root["model"].str()?.trim()?.takeIf { it.isNotEmpty() },
      version = version,
      format = "vtid-1",
      gridUrl = "/data/tide-field/grid.bin?v=$version",
      nativeStepDeg = (root["nativeStepDeg"] ?: root["native_step_deg"]).dbl()?.takeIf { it > 0 } ?: 0.25,
      latBounds = latBounds,
      constituents = constituents,
      referenceUtc = refUtc,
      omegaRadS = omega,
      phaseRad = phase,
      factor = factor,
      validWindowDays = (root["validWindowDays"] ?: root["valid_window_days"]).int()?.takeIf { it > 0 } ?: 7,
      limits = root["limits"].str() ?: "",
      disclaimer = root["disclaimer"].str() ?: "",
      attribution = root["attribution"].str() ?: "",
      stale = root["stale"].bool() == true,
    )
  }

  /** Decodes a little-endian `vtid-1` binary grid slice, handling the odd-length mask padding byte. */
  fun parseVtid(bytes: ByteArray, version: String = ""): TideFieldGrid {
    require(bytes.size >= VTID_HEADER_BYTES) { "vtid payload too short" }
    val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val magic =
      buildString(4) {
        for (i in 0 until 4) append((bytes[i].toInt() and 0xFF).toChar())
      }
    require(magic == VTID_MAGIC) { "unexpected vtid magic: $magic" }
    buf.position(4)
    val formatVersion = buf.short.toInt() and 0xFFFF
    require(formatVersion == VTID_VERSION) { "unsupported vtid version: $formatVersion" }
    val constituents = buf.short.toInt() and 0xFFFF
    val width = buf.short.toInt() and 0xFFFF
    val height = buf.short.toInt() and 0xFFFF
    val west = buf.float.toDouble()
    val south = buf.float.toDouble()
    val east = buf.float.toDouble()
    val north = buf.float.toDouble()
    val unitM = buf.float.toDouble()
    require(constituents >= 1 && width >= 2 && height >= 2) { "invalid vtid dimensions" }
    require(west.isFinite() && south.isFinite() && east.isFinite() && north.isFinite() && unitM.isFinite()) {
      "invalid vtid bounds"
    }

    val cells = width.toLong() * height.toLong()
    val pad = cells % 2L
    val constOffset = VTID_HEADER_BYTES.toLong() + cells + pad
    val constCount = constituents.toLong() * 2L * cells
    val expectedBytes = constOffset + constCount * 2L
    require(bytes.size.toLong() == expectedBytes) {
      "vtid length mismatch: got ${bytes.size}, expected $expectedBytes"
    }

    val mask = bytes.copyOfRange(VTID_HEADER_BYTES, VTID_HEADER_BYTES + cells.toInt())
    buf.position(constOffset.toInt())
    val constants = ShortArray(constCount.toInt())
    for (i in constants.indices) {
      constants[i] = buf.short
    }
    return TideFieldGrid(version, constituents, width, height, west, south, east, north, unitM, mask, constants)
  }

  /** Snaps a map viewport box onto a 10° grid, respecting [latBounds] and falling back to a world box for wide/polar views. */
  fun snapBox(box: GeoBox?, latBounds: Pair<Double, Double> = -LAT_LIMIT to LAT_LIMIT): String {
    val minLat = max(-85.0, min(0.0, latBounds.first))
    val maxLat = min(85.0, max(0.0, latBounds.second))
    val world = "-180,${fmtCoord(minLat)},180,${fmtCoord(maxLat)}"
    if (box == null) return world
    if (!box.west.isFinite() || !box.south.isFinite() || !box.east.isFinite() || !box.north.isFinite()) return world
    if (box.north < minLat || box.south > maxLat) return world
    val south = max(minLat, floor(box.south / BOX_SNAP_DEG) * BOX_SNAP_DEG)
    val north = min(maxLat, ceil(box.north / BOX_SNAP_DEG) * BOX_SNAP_DEG)
    if (north <= south) return world
    if (box.east <= box.west || box.east - box.west > 120.0) return world
    val west = max(-180.0, floor(box.west / BOX_SNAP_DEG) * BOX_SNAP_DEG)
    val east = min(180.0, ceil(box.east / BOX_SNAP_DEG) * BOX_SNAP_DEG)
    if (east - west > 120.0) return world
    return "${fmtCoord(west)},${fmtCoord(south)},${fmtCoord(east)},${fmtCoord(north)}"
  }

  /**
   * Whether the [grid] has sea in [view], or within two cells of it (half a degree at most): a bay, an estuary or a beach is narrower
   * than a cell, and a town a little inland is taken for the coast rather than a harbour for the land. True when that cannot be said (no
   * view, one across the antimeridian, a grid of elsewhere).
   */
  fun seaIn(grid: TideFieldGrid, view: GeoBox?): Boolean {
    if (view == null || view.east <= view.west) return true
    val dx = (grid.east - grid.west) / (grid.width - 1)
    val dy = (grid.north - grid.south) / (grid.height - 1)
    val cols = max(0, floor((view.west - grid.west) / dx).toInt() - 1)..min(grid.width - 1, ceil((view.east - grid.west) / dx).toInt() + 1)
    val rows = max(0, floor((grid.north - view.north) / dy).toInt() - 1)..min(grid.height - 1, ceil((grid.north - view.south) / dy).toInt() + 1)
    if (cols.isEmpty() || rows.isEmpty()) return true
    return rows.any { r -> cols.any { c -> grid.mask[r * grid.width + c].toInt() != 0 } }
  }

  /**
   * The coast to show the tides at from a point inland, latitude and longitude: the nearest sea with a tide, of the [grid] or by a port
   * (the grid is that of the view, of ten degrees at least: from Toulouse it stops short of the Atlantic); failing that a sea with hardly
   * any, as the Mediterranean, if the grid has one. Null: there is none to go to.
   */
  fun coast(grid: TideFieldGrid, lat: Double, lon: Double): Pair<Double, Double>? =
    listOfNotNull(nearestSea(grid, lat, lon, tidal = true), TidePorts.nearestTidal(lat, lon, COAST_KM)?.let { it.lat to it.lon })
      .minByOrNull { (y, x) -> Geo.km(lat, lon, y, x) } ?: nearestSea(grid, lat, lon, tidal = false)

  /** The sea of the [grid] nearest to a point; [tidal]: of those with a tide to show, by that of the Moon alone, the first of its waves. */
  private fun nearestSea(grid: TideFieldGrid, lat: Double, lon: Double, tidal: Boolean): Pair<Double, Double>? {
    val dx = (grid.east - grid.west) / (grid.width - 1)
    val dy = (grid.north - grid.south) / (grid.height - 1)
    val cells = grid.width * grid.height
    fun rangeM(i: Int): Double =
      if (grid.constants.size < 2 * cells) 0.0 else 2 * grid.unitM * hypot(grid.constants[i].toDouble(), grid.constants[cells + i].toDouble())
    return grid.mask.indices
      .filter { grid.mask[it].toInt() != 0 && (!tidal || rangeM(it) >= TidePorts.HARDLY_ANY_M) }
      .map { grid.north - (it / grid.width) * dy to grid.west + (it % grid.width) * dx }
      .minByOrNull { (y, x) -> Geo.km(lat, lon, y, x) }
  }

  private fun fmtCoord(v: Double): String {
    val asInt = v.toInt()
    return if (v == asInt.toDouble()) asInt.toString() else v.toString()
  }
  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  private fun JsonElement?.lng(): Long? = prim()?.takeUnless { it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

  private fun JsonElement?.int(): Int? = prim()?.takeUnless { it.isString }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }

  private fun JsonElement?.bool(): Boolean? = prim()?.booleanOrNull
}

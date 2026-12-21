package fr.auxfilsdesidees.vigie.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan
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

/** The three open-ocean tide map styles (`vigie-api` ADR 0104, `vigie-web#459`). */
enum class TideFieldStyle(val id: String) {
  Shaded("shaded"),
  Isolines("isolines"),
  Prisms("prisms");

  companion object {
    /** Parses a stored style string (bare id, JSON string, or `{"style": ...}` object), defaulting to [Shaded]. */
    fun of(raw: String?): TideFieldStyle {
      if (raw.isNullOrBlank()) return Shaded
      val candidate =
        runCatching {
          when (val el = Json.parseToJsonElement(raw)) {
            is JsonPrimitive -> if (el.isString) el.content else null
            is JsonObject -> el["style"]?.let { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content }
            else -> null
          }
        }.getOrNull() ?: raw.trim()
      return entries.firstOrNull { it.id == candidate } ?: Shaded
    }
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
  val scaleM: Double,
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

/** Sea surface height relative to model MSL ([h], m) and time derivative ([dh], m/h), length `width * height`. */
class TideEval(val h: FloatArray, val dh: FloatArray)

/** Serialized RFC 7946 FeatureCollection JSON strings for the vector overlay and 3D coastal prisms. */
data class TideVectors(val vectors: String, val prisms: String)

/**
 * Pure Kotlin open-ocean tide field decoder, harmonic evaluator, vector builder and hillshade painter.
 * Faithful port of `src/lib/tideField.ts` (`vigie-api` ADR 0104, `vigie-web#459`).
 * Uses `Long` epoch seconds only (no `java.time`) for Android 7 (`minSdk 24`) compatibility.
 */
object TideField {
  const val ON_KEY = "map_tide_field"
  const val STYLE_KEY = "map_tide_style"
  const val EMPTY_FC = """{"type":"FeatureCollection","features":[]}"""
  const val WORLD_BOX = "-180,-66,180,66"
  const val META_REFRESH_MS = 3_600_000L
  const val RETRY_MS = 60_000L
  const val PRISM_PITCH = 38.0
  const val MAX_RASTER_DIM = 256
  const val MIN_PM_HEIGHT_M = 0.2
  const val MAX_BM_HEIGHT_M = -0.2

  private const val VTID_HEADER_BYTES = 32
  private const val VTID_MAGIC = "VTID"
  private const val VTID_VERSION = 1
  private const val BOX_SNAP_DEG = 10.0
  private const val LAT_LIMIT = 66.0
  private val VERSION_RE = Regex("^[0-9a-f]{6,32}$")
  private val CONTOUR_LEVELS = doubleArrayOf(-4.0, -3.0, -2.0, -1.0, 0.0, 1.0, 2.0, 3.0, 4.0)
  private const val MIN_CHAIN_SPAN_DEG = 0.45
  private const val MIN_CONTOUR_SPAN_DEG = 0.55

  // Marching Squares edge lookup (edge 0: top, 1: right, 2: bottom, 3: left).
  private val MS_TABLE: Array<IntArray> =
    arrayOf(
      intArrayOf(),
      intArrayOf(3, 0),
      intArrayOf(0, 1),
      intArrayOf(3, 1),
      intArrayOf(1, 2),
      intArrayOf(3, 0, 1, 2),
      intArrayOf(0, 2),
      intArrayOf(3, 2),
      intArrayOf(2, 3),
      intArrayOf(0, 2),
      intArrayOf(0, 1, 2, 3),
      intArrayOf(1, 2),
      intArrayOf(1, 3),
      intArrayOf(0, 1),
      intArrayOf(3, 0),
      intArrayOf(),
    )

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
      scaleM = (root["scaleM"] ?: root["scale_m"]).dbl()?.takeIf { it > 0 } ?: 5.0,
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

  /** Evaluates harmonic sea surface height (m) and time derivative (m/h) at [timeUtc] (epoch seconds). */
  fun evaluate(meta: TideFieldMeta, grid: TideFieldGrid, timeUtc: Long): TideEval {
    val cells = grid.width * grid.height
    val h = FloatArray(cells)
    val dh = FloatArray(cells)
    val dt = (timeUtc - meta.referenceUtc).toDouble()
    val kCount = min(grid.constituents, meta.constituents.size)

    val cosT = DoubleArray(kCount)
    val sinT = DoubleArray(kCount)
    val fArr = DoubleArray(kCount)
    val wArr = DoubleArray(kCount)
    for (k in 0 until kCount) {
      val theta = meta.phaseRad[k] + meta.omegaRadS[k] * dt
      cosT[k] = cos(theta)
      sinT[k] = sin(theta)
      fArr[k] = meta.factor[k] * grid.unitM
      wArr[k] = meta.omegaRadS[k] * 3600.0
    }

    val mask = grid.mask
    val constants = grid.constants
    for (i in 0 until cells) {
      if ((mask[i].toInt() and 0xFF) == 0) continue
      var sumH = 0.0
      var sumDh = 0.0
      for (k in 0 until kCount) {
        val base = k * 2 * cells
        val re = constants[base + i].toDouble()
        val im = constants[base + cells + i].toDouble()
        val f = fArr[k]
        val c = cosT[k]
        val s = sinT[k]
        sumH += f * (re * c - im * s)
        sumDh += f * wArr[k] * (-re * s - im * c)
      }
      h[i] = sumH.toFloat()
      dh[i] = sumDh.toFloat()
    }
    return TideEval(h, dh)
  }

  /**
   * Extracts isoline segments `[lon1, lat1, lon2, lat2, ...]` via Marching Squares, optionally gated
   * so that the midpoint value of [aux] lies in `[minAux, maxAux]` (e.g. 0.20 m weak-tide threshold).
   */
  fun extractIsoSegments(
    field: FloatArray,
    mask: ByteArray,
    width: Int,
    height: Int,
    west: Double,
    south: Double,
    east: Double,
    north: Double,
    level: Double,
    aux: FloatArray? = null,
    minAux: Double = Double.NEGATIVE_INFINITY,
    maxAux: Double = Double.POSITIVE_INFINITY,
  ): DoubleArray {
    var segs = DoubleArray(128)
    var len = 0
    val dx = (east - west) / (width - 1)
    val dy = (north - south) / (height - 1)

    for (r in 0 until height - 1) {
      val row = r * width
      for (c in 0 until width - 1) {
        val k0 = row + c
        val k1 = k0 + 1
        val k2 = k0 + width + 1
        val k3 = k0 + width
        val oceanCorners =
          (if ((mask[k0].toInt() and 0xFF) > 0) 1 else 0) +
            (if ((mask[k1].toInt() and 0xFF) > 0) 1 else 0) +
            (if ((mask[k2].toInt() and 0xFF) > 0) 1 else 0) +
            (if ((mask[k3].toInt() and 0xFF) > 0) 1 else 0)
        // Strict ocean-only quads so contours and fronts never bend toward zeroed land corners.
        if (oceanCorners < 4) continue

        val v0 = field[k0] - level
        val v1 = field[k1] - level
        val v2 = field[k2] - level
        val v3 = field[k3] - level
        var bits = 0
        if (v0 > 0.0) bits = bits or 1
        if (v1 > 0.0) bits = bits or 2
        if (v2 > 0.0) bits = bits or 4
        if (v3 > 0.0) bits = bits or 8
        if (bits == 0 || bits == 15) continue

        val pairs = MS_TABLE[bits]
        var p = 0
        while (p < pairs.size) {
          val eA = pairs[p]
          val eB = pairs[p + 1]
          val ax: Double
          val ay: Double
          val aa: Double
          when (eA) {
            0 -> {
              val t = interp(v0, v1)
              ax = west + (c + t) * dx
              ay = north - r * dy
              aa = if (aux != null) aux[k0] * (1.0 - t) + aux[k1] * t else 0.0
            }
            1 -> {
              val t = interp(v1, v2)
              ax = west + (c + 1) * dx
              ay = north - (r + t) * dy
              aa = if (aux != null) aux[k1] * (1.0 - t) + aux[k2] * t else 0.0
            }
            2 -> {
              val t = interp(v3, v2)
              ax = west + (c + t) * dx
              ay = north - (r + 1) * dy
              aa = if (aux != null) aux[k3] * (1.0 - t) + aux[k2] * t else 0.0
            }
            else -> {
              val t = interp(v0, v3)
              ax = west + c * dx
              ay = north - (r + t) * dy
              aa = if (aux != null) aux[k0] * (1.0 - t) + aux[k3] * t else 0.0
            }
          }
          val bx: Double
          val by: Double
          val ba: Double
          when (eB) {
            0 -> {
              val t = interp(v0, v1)
              bx = west + (c + t) * dx
              by = north - r * dy
              ba = if (aux != null) aux[k0] * (1.0 - t) + aux[k1] * t else 0.0
            }
            1 -> {
              val t = interp(v1, v2)
              bx = west + (c + 1) * dx
              by = north - (r + t) * dy
              ba = if (aux != null) aux[k1] * (1.0 - t) + aux[k2] * t else 0.0
            }
            2 -> {
              val t = interp(v3, v2)
              bx = west + (c + t) * dx
              by = north - (r + 1) * dy
              ba = if (aux != null) aux[k3] * (1.0 - t) + aux[k2] * t else 0.0
            }
            else -> {
              val t = interp(v0, v3)
              bx = west + c * dx
              by = north - (r + t) * dy
              ba = if (aux != null) aux[k0] * (1.0 - t) + aux[k3] * t else 0.0
            }
          }
          if (aux != null) {
            val av = 0.5 * (aa + ba)
            if (av < minAux || av > maxAux) {
              p += 2
              continue
            }
          }
          if (len + 4 > segs.size) segs = segs.copyOf(segs.size * 2)
          segs[len++] = ax
          segs[len++] = ay
          segs[len++] = bx
          segs[len++] = by
          p += 2
        }
      }
    }
    return segs.copyOf(len)
  }

  /** Builds RFC 7946 FeatureCollection JSON strings for vectors and 3D prisms for [style]. */
  fun buildGeoJson(
    meta: TideFieldMeta,
    grid: TideFieldGrid,
    timeUtc: Long,
    style: TideFieldStyle,
    evalNow: TideEval = evaluate(meta, grid, timeUtc),
  ): TideVectors {
    if (style == TideFieldStyle.Prisms) {
      return TideVectors(vectors = EMPTY_FC, prisms = buildPrismsJson(grid, evalNow))
    }

    val sb = StringBuilder(2048)
    sb.append("""{"type":"FeatureCollection","features":[""")
    var count = 0

    fun addSegs(segs: DoubleArray, kind: String, minSpan: Double = MIN_CHAIN_SPAN_DEG, extraProps: String = "") {
      val chains = chainSegments(segs, minSpan).map { smoothPolyline(it, 2) }
      if (chains.isEmpty()) return
      if (count++ > 0) sb.append(',')
      appendChainsFeature(sb, chains, kind, extraProps)
    }

    val pm =
      extractIsoSegments(
        evalNow.dh,
        grid.mask,
        grid.width,
        grid.height,
        grid.west,
        grid.south,
        grid.east,
        grid.north,
        0.0,
        evalNow.h,
        MIN_PM_HEIGHT_M,
        Double.POSITIVE_INFINITY,
      )
    addSegs(pm, "pm")

    for ((offsetH, kind) in listOf(1 to "iso1", 2 to "iso2")) {
      val future = evaluate(meta, grid, timeUtc + offsetH * 3600L)
      val segs =
        extractIsoSegments(
          future.dh,
          grid.mask,
          grid.width,
          grid.height,
          grid.west,
          grid.south,
          grid.east,
          grid.north,
          0.0,
          future.h,
          MIN_PM_HEIGHT_M,
          Double.POSITIVE_INFINITY,
        )
      addSegs(segs, kind)
    }

    if (style == TideFieldStyle.Isolines) {
      val bm =
        extractIsoSegments(
          evalNow.dh,
          grid.mask,
          grid.width,
          grid.height,
          grid.west,
          grid.south,
          grid.east,
          grid.north,
          0.0,
          evalNow.h,
          Double.NEGATIVE_INFINITY,
          MAX_BM_HEIGHT_M,
        )
      addSegs(bm, "bm")

      for (lvl in CONTOUR_LEVELS) {
        val segs =
          extractIsoSegments(
            evalNow.h,
            grid.mask,
            grid.width,
            grid.height,
            grid.west,
            grid.south,
            grid.east,
            grid.north,
            lvl,
          )
        val intLvl = lvl.roundToInt()
        val sign = when {
          intLvl > 0 -> "pos"
          intLvl < 0 -> "neg"
          else -> "zero"
        }
        val label = when {
          intLvl > 0 -> "+$intLvl m"
          intLvl < 0 -> "−${-intLvl} m"
          else -> "0 m"
        }
        addSegs(segs, "contour", MIN_CONTOUR_SPAN_DEG, ""","level":$intLvl,"sign":"$sign","label":"$label"""")
      }
    }

    sb.append("]}")
    return TideVectors(vectors = sb.toString(), prisms = EMPTY_FC)
  }

  private fun buildPrismsJson(grid: TideFieldGrid, evalNow: TideEval): String {
    val dx = (grid.east - grid.west) / (grid.width - 1)
    val dy = (grid.north - grid.south) / (grid.height - 1)
    val hw = min(dx * 0.38, 0.22)
    val hh = min(dy * 0.38, 0.22)
    val sb = StringBuilder(2048)
    sb.append("""{"type":"FeatureCollection","features":[""")
    var count = 0
    for (r in 0 until grid.height) {
      val lat = grid.north - r * dy
      for (c in 0 until grid.width) {
        val i = r * grid.width + c
        if ((grid.mask[i].toInt() and 0xFF) != 2) continue
        val lon = grid.west + c * dx
        val height = evalNow.h[i].toDouble()
        val pm = if (kotlin.math.abs(evalNow.dh[i]) < 0.22f && height > 0.25) 1 else 0
        val topM = max(250, ((height + 4.5) * 4200.0).roundToInt())
        val hRound = kotlin.math.round(height * 100.0) / 100.0
        val up = if (evalNow.dh[i] >= 0f) 1 else 0
        if (count++ > 0) sb.append(',')
        sb.append("""{"type":"Feature","properties":{"h":""")
        sb.append(hRound)
        sb.append(""","top_m":""")
        sb.append(topM)
        sb.append(""","up":""")
        sb.append(up)
        sb.append(""","pm":""")
        sb.append(pm)
        sb.append("""},"geometry":{"type":"Polygon","coordinates":[[[""")
        appendNum(sb, lon - hw); sb.append(','); appendNum(sb, lat - hh); sb.append("],[")
        appendNum(sb, lon + hw); sb.append(','); appendNum(sb, lat - hh); sb.append("],[")
        appendNum(sb, lon + hw); sb.append(','); appendNum(sb, lat + hh); sb.append("],[")
        appendNum(sb, lon - hw); sb.append(','); appendNum(sb, lat + hh); sb.append("],[")
        appendNum(sb, lon - hw); sb.append(','); appendNum(sb, lat - hh); sb.append("]]]}}")
      }
    }
    sb.append("]}")
    return sb.toString()
  }

  /** Mobile-friendly raster dimensions capped at [MAX_RASTER_DIM]x[MAX_RASTER_DIM]. */
  fun rasterSize(grid: TideFieldGrid): Pair<Int, Int> {
    val maxDim = max(grid.width, grid.height)
    val factor = max(1, min(4, MAX_RASTER_DIM / max(1, maxDim)))
    return min(MAX_RASTER_DIM, grid.width * factor) to min(MAX_RASTER_DIM, grid.height * factor)
  }

  /** Raster placement box `[west, south, east, north]` clamped for MapLibre `ImageSource`. */
  fun rasterQuad(grid: TideFieldGrid): List<Double> {
    val west = grid.west
    val east = if (grid.east - grid.west >= 359.0) 179.99 else grid.east
    val north = min(85.0, grid.north)
    val south = max(-85.0, grid.south)
    return listOf(west, south, east, north)
  }

  /**
   * Renders a bilinearly upscaled, softly feathered ocean hillshade into non-premultiplied ARGB ints
   * (`outW * outH`). Uses 2-ring coastal dilation and **exact Web Mercator Y row mapping** so the
   * shaded dome aligns pixel-for-pixel with MapLibre `ImageSource` and vector coastlines.
   */
  fun paintShadedArgb(
    grid: TideFieldGrid,
    h: FloatArray,
    isLight: Boolean,
    outW: Int,
    outH: Int,
    scaleM: Double = 4.2,
  ): IntArray {
    val width = grid.width
    val height = grid.height
    val mask = grid.mask
    val cells = width * height
    val mFill = FloatArray(cells) { if ((mask[it].toInt() and 0xFF) > 0) 1f else 0f }

    // Two-pass dilation of `h` into land neighbours so bilinear taps near coasts read real water heights.
    var src = h.copyOf()
    var has = mFill.copyOf()
    for (pass in 0 until 2) {
      val next = src.copyOf()
      val nextHas = has.copyOf()
      for (r in 0 until height) {
        for (c in 0 until width) {
          val i = r * width + c
          if (has[i] > 0.5f) continue
          var sum = 0.0
          var n = 0
          for (dr in -1..1) {
            val rr = r + dr
            if (rr < 0 || rr >= height) continue
            for (dc in -1..1) {
              val cc = c + dc
              if (cc < 0 || cc >= width) continue
              val j = rr * width + cc
              if (has[j] > 0.5f) {
                sum += src[j]
                n++
              }
            }
          }
          if (n > 0) {
            next[i] = (sum / n).toFloat()
            nextHas[i] = 1f
          }
        }
      }
      src = next
      has = nextHas
    }

    val hUp = FloatArray(outW * outH)
    val aUp = FloatArray(outW * outH)
    val mNorth = mercY(grid.north)
    val mSouth = mercY(grid.south)
    val latSpan = max(1e-6, grid.north - grid.south)
    val denomY = max(1, outH - 1).toDouble()
    val denomX = max(1, outW - 1).toDouble()
    for (oy in 0 until outH) {
      val yM = mNorth - (oy / denomY) * (mNorth - mSouth)
      val lat = invMercLat(yM)
      val gy = max(0.0, min((height - 1).toDouble(), ((grid.north - lat) / latSpan) * (height - 1)))
      val r0 = min(height - 2, floor(gy).toInt())
      val ty = gy - r0
      for (ox in 0 until outW) {
        val gx = (ox / denomX) * (width - 1)
        val c0 = min(width - 2, floor(gx).toInt())
        val tx = gx - c0
        val k00 = r0 * width + c0
        val k10 = k00 + 1
        val k01 = k00 + width
        val k11 = k01 + 1
        val hv = (src[k00] * (1 - tx) + src[k10] * tx) * (1 - ty) + (src[k01] * (1 - tx) + src[k11] * tx) * ty
        val mv = (mFill[k00] * (1 - tx) + mFill[k10] * tx) * (1 - ty) + (mFill[k01] * (1 - tx) + mFill[k11] * tx) * ty
        val idx = oy * outW + ox
        hUp[idx] = hv.toFloat()
        // Smooth feather across coastal cells (removes 0.25° blocky notches).
        val t = max(0.0, min(1.0, (mv - 0.18) / 0.56))
        aUp[idx] = (t * t * (3.0 - 2.0 * t)).toFloat()
      }
    }

    val deepR: Double; val deepG: Double; val deepB: Double
    val midR: Double; val midG: Double; val midB: Double
    val highR: Double; val highG: Double; val highB: Double
    val baseAlpha: Int
    if (isLight) {
      deepR = 18.0; deepG = 62.0; deepB = 112.0
      midR = 182.0; midG = 210.0; midB = 228.0
      highR = 0.0; highG = 158.0; highB = 186.0
      baseAlpha = 162
    } else {
      deepR = 9.0; deepG = 30.0; deepB = 58.0
      midR = 20.0; midG = 48.0; midB = 72.0
      highR = 26.0; highG = 212.0; highB = 224.0
      baseAlpha = 184
    }

    val lx = -0.62
    val ly = -0.58
    val lz = 0.53
    val gradScale = 2.4 * ((outW.toDouble() / max(1, width) + outH.toDouble() / max(1, height)) * 0.5)
    val out = IntArray(outW * outH)
    for (oy in 0 until outH) {
      val row = oy * outW
      for (ox in 0 until outW) {
        val i = row + ox
        val cov = aUp[i]
        if (cov <= 0.01f) {
          out[i] = 0
          continue
        }
        val value = hUp[i].toDouble()
        val u = max(-1.0, min(1.0, value / scaleM))
        val t = kotlin.math.abs(u).pow(0.85)
        val endR = if (u >= 0.0) highR else deepR
        val endG = if (u >= 0.0) highG else deepG
        val endB = if (u >= 0.0) highB else deepB
        val br = midR + (endR - midR) * t
        val bg = midG + (endG - midG) * t
        val bb = midB + (endB - midB) * t

        val hl = if (ox > 0) hUp[i - 1].toDouble() else value
        val hr = if (ox < outW - 1) hUp[i + 1].toDouble() else value
        val hu = if (oy > 0) hUp[i - outW].toDouble() else value
        val hd = if (oy < outH - 1) hUp[i + outW].toDouble() else value
        val gx = (hr - hl) * gradScale
        val gy = (hd - hu) * gradScale
        val invN = 1.0 / hypot(hypot(gx, gy), 1.0)
        val ndl = (-gx * lx - gy * ly + lz) * invN
        val shade = max(0.56, min(1.36, 0.52 + ndl * 0.88))
        val spec = max(0.0, ndl).pow(14.0) * (if (value > 0.5) 52.0 else 16.0)

        val r = max(0, min(255, (br * shade + spec).roundToInt()))
        val g = max(0, min(255, (bg * shade + spec).roundToInt()))
        val b = max(0, min(255, (bb * shade + spec).roundToInt()))
        val alpha = min(222, baseAlpha + (kotlin.math.abs(u) * 32.0).roundToInt())
        val a = max(0, min(255, (alpha * cov).roundToInt()))
        out[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
      }
    }
    return out
  }

  /** Forward Web Mercator Y projection used to align raster rows with MapLibre `ImageSource`. */
  internal fun mercY(latDeg: Double): Double {
    val rad = max(-85.0, min(85.0, latDeg)) * PI / 180.0
    return ln(tan(PI / 4.0 + rad / 2.0))
  }

  /** Inverse Web Mercator latitude in degrees. */
  internal fun invMercLat(y: Double): Double = (2.0 * atan(exp(y)) - PI / 2.0) * 180.0 / PI

  private fun interp(va: Double, vb: Double): Double = max(0.0, min(1.0, va / (va - vb + 1e-12)))

  private fun fmtCoord(v: Double): String {
    val asInt = v.toInt()
    return if (v == asInt.toDouble()) asInt.toString() else v.toString()
  }

  private fun ptKey(lon: Double, lat: Double): String =
    "${(lon * 10_000.0).roundToInt()},${(lat * 10_000.0).roundToInt()}"

  private fun chainLengthDeg(pts: List<Pair<Double, Double>>): Double {
    var total = 0.0
    for (i in 1 until pts.size) {
      val midLat = 0.5 * (pts[i - 1].second + pts[i].second)
      val cosLat = max(0.15, cos(midLat * PI / 180.0))
      total += hypot((pts[i].first - pts[i - 1].first) * cosLat, pts[i].second - pts[i - 1].second)
    }
    return total
  }

  /** Stitches loose Marching Squares 2-point segments into continuous polylines and drops micro-stubs. */
  internal fun chainSegments(segs: DoubleArray, minSpanDeg: Double = MIN_CHAIN_SPAN_DEG): List<List<Pair<Double, Double>>> {
    val segCount = segs.size / 4
    if (segCount == 0) return emptyList()
    val adj = HashMap<String, MutableList<Int>>()
    for (i in 0 until segCount) {
      val b = i * 4
      adj.getOrPut(ptKey(segs[b], segs[b + 1])) { ArrayList() }.add(i)
      adj.getOrPut(ptKey(segs[b + 2], segs[b + 3])) { ArrayList() }.add(i)
    }
    val used = BooleanArray(segCount)
    val chains = ArrayList<List<Pair<Double, Double>>>()

    fun takeNext(key: String): Pair<Pair<Double, Double>, String>? {
      val list = adj[key] ?: return null
      for (idx in list) {
        if (used[idx]) continue
        used[idx] = true
        val b = idx * 4
        val ka = ptKey(segs[b], segs[b + 1])
        return if (ka == key) {
          val pt = segs[b + 2] to segs[b + 3]
          pt to ptKey(pt.first, pt.second)
        } else {
          val pt = segs[b] to segs[b + 1]
          pt to ka
        }
      }
      return null
    }

    for (i in 0 until segCount) {
      if (used[i]) continue
      used[i] = true
      val b = i * 4
      val start = segs[b] to segs[b + 1]
      val end = segs[b + 2] to segs[b + 3]
      val chain = ArrayList<Pair<Double, Double>>()
      chain.add(start)
      chain.add(end)
      var fwd = ptKey(end.first, end.second)
      while (true) {
        val step = takeNext(fwd) ?: break
        chain.add(step.first)
        fwd = step.second
      }
      var bwd = ptKey(start.first, start.second)
      val prefix = ArrayList<Pair<Double, Double>>()
      while (true) {
        val step = takeNext(bwd) ?: break
        prefix.add(step.first)
        bwd = step.second
      }
      if (prefix.isNotEmpty()) {
        prefix.reverse()
        chain.addAll(0, prefix)
      }
      if (chain.size >= 2 && chainLengthDeg(chain) >= minSpanDeg) {
        chains.add(chain)
      }
    }
    return chains
  }

  /** Smooths a polyline via Chaikin corner cutting while keeping open endpoints anchored. */
  internal fun smoothPolyline(pts: List<Pair<Double, Double>>, passes: Int = 2): List<Pair<Double, Double>> {
    if (pts.size < 3 || passes <= 0) return pts
    val closed = hypot(pts.first().first - pts.last().first, pts.first().second - pts.last().second) < 1e-4
    var cur = if (closed) pts.dropLast(1) else pts
    repeat(passes) {
      if (cur.size < 3) return@repeat
      val next = ArrayList<Pair<Double, Double>>(cur.size * 2)
      if (closed) {
        val n = cur.size
        for (i in 0 until n) {
          val a = cur[i]
          val b = cur[(i + 1) % n]
          next.add((0.75 * a.first + 0.25 * b.first) to (0.75 * a.second + 0.25 * b.second))
          next.add((0.25 * a.first + 0.75 * b.first) to (0.25 * a.second + 0.75 * b.second))
        }
      } else {
        next.add(cur.first())
        for (i in 0 until cur.size - 1) {
          val a = cur[i]
          val b = cur[i + 1]
          next.add((0.75 * a.first + 0.25 * b.first) to (0.75 * a.second + 0.25 * b.second))
          next.add((0.25 * a.first + 0.75 * b.first) to (0.25 * a.second + 0.75 * b.second))
        }
        next.add(cur.last())
      }
      cur = next
    }
    return if (closed && cur.isNotEmpty()) cur + cur.first() else cur
  }

  private fun appendChainsFeature(sb: StringBuilder, chains: List<List<Pair<Double, Double>>>, kind: String, extraProps: String) {
    sb.append("""{"type":"Feature","properties":{"kind":"""")
    sb.append(kind)
    sb.append('"')
    sb.append(extraProps)
    sb.append("""},"geometry":{"type":""")
    if (chains.size == 1) {
      sb.append(""""LineString","coordinates":[""")
      appendCoordList(sb, chains[0])
      sb.append("]}}")
    } else {
      sb.append(""""MultiLineString","coordinates":[""")
      for ((ci, chain) in chains.withIndex()) {
        if (ci > 0) sb.append(',')
        sb.append('[')
        appendCoordList(sb, chain)
        sb.append(']')
      }
      sb.append("]}}")
    }
  }

  private fun appendCoordList(sb: StringBuilder, pts: List<Pair<Double, Double>>) {
    for ((i, pt) in pts.withIndex()) {
      if (i > 0) sb.append(',')
      sb.append('[')
      appendNum(sb, pt.first)
      sb.append(',')
      appendNum(sb, pt.second)
      sb.append(']')
    }
  }

  private fun appendNum(sb: StringBuilder, value: Double) {
    if (!value.isFinite()) {
      sb.append('0')
      return
    }
    val rounded = kotlin.math.round(value * 10_000.0) / 10_000.0
    val clean = if (rounded == 0.0) 0.0 else rounded
    sb.append(clean)
  }

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  private fun JsonElement?.lng(): Long? = prim()?.takeUnless { it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

  private fun JsonElement?.int(): Int? = prim()?.takeUnless { it.isString }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }

  private fun JsonElement?.bool(): Boolean? = prim()?.booleanOrNull
}

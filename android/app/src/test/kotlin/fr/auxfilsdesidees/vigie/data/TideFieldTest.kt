package fr.auxfilsdesidees.vigie.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class TideFieldTest {
  companion object {
    internal const val META_JSON = """
      {
        "model": "EOT20",
        "version": "abc123def456",
        "format": "vtid-1",
        "gridUrl": "/data/tide-field/grid.bin?v=abc123def456",
        "nativeStepDeg": 0.25,
        "latBounds": [-66, 66],
        "constituents": ["m2", "s2"],
        "referenceUtc": 1700000000,
        "omegaRadS": [0.0001405189, 0.0001454441],
        "phaseRad": [0, 0],
        "factor": [1, 1],
        "validWindowDays": 7,
        "scaleM": 5,
        "limits": "test limits",
        "disclaimer": "Not for navigation.",
        "attribution": "EOT20"
      }
    """

    internal fun makeVtid(width: Int, height: Int, count: Int = 2): ByteArray {
      val cells = width * height
      val pad = cells % 2
      val constOffset = 32 + cells + pad
      val buf = ByteBuffer.allocate(constOffset + count * 2 * cells * 2).order(ByteOrder.LITTLE_ENDIAN)
      buf.put(0, 'V'.code.toByte())
      buf.put(1, 'T'.code.toByte())
      buf.put(2, 'I'.code.toByte())
      buf.put(3, 'D'.code.toByte())
      buf.putShort(4, 1)
      buf.putShort(6, count.toShort())
      buf.putShort(8, width.toShort())
      buf.putShort(10, height.toShort())
      buf.putFloat(12, -6f)
      buf.putFloat(16, 47f)
      buf.putFloat(20, 3f)
      buf.putFloat(24, 52f)
      buf.putFloat(28, 0.005f)
      for (r in 0 until height) {
        for (c in 0 until width) {
          val i = r * width + c
          buf.put(32 + i, if (r == 0 && c == 0) 0 else if (r == height - 1) 2 else 1)
          val phase = (c.toDouble() / maxOf(1, width - 1)) * 2.5
          buf.putShort(constOffset + i * 2, (500.0 * cos(phase)).roundToInt().toShort())
          buf.putShort(constOffset + (cells + i) * 2, (-500.0 * sin(phase)).roundToInt().toShort())
        }
      }
      return buf.array()
    }
  }

  private val meta = TideField.parseMeta(META_JSON)

  @Test
  fun `parses metadata in camelCase and snake_case and rewrites gridUrl`() {
    assertEquals("/data/tide-field/grid.bin?v=abc123def456", meta.gridUrl)
    assertEquals(listOf("m2", "s2"), meta.constituents)
    assertEquals(1_700_000_000L, meta.referenceUtc)
    assertEquals(-66.0 to 66.0, meta.latBounds)

    val snake =
      TideField.parseMeta(
        """{"model":"EOT20","version":"abcdef12","format":"vtid-1","native_step_deg":0.25,"lat_bounds":[-60,60],"constituents":["m2"],"reference_utc":1700000000,"omega_rad_s":[0.0001405],"phase_rad":[0],"factor":[1],"valid_window_days":7,"scale_m":4.5}"""
      )
    assertEquals("/data/tide-field/grid.bin?v=abcdef12", snake.gridUrl)
    assertEquals(4.5, snake.scaleM, 1e-6)
    assertEquals(-60.0 to 60.0, snake.latBounds)
  }

  @Test
  fun `the model is the one the grid names, never one by default`() {
    assertEquals("EOT20", TideField.parseMeta(META_JSON).model)
    assertEquals("FES2022b", TideField.parseMeta(META_JSON.replace("\"EOT20\"", "\" FES2022b \"")).model)
    // No model said, or an empty one: none named (it was « EOT20 » by default).
    assertEquals(null, TideField.parseMeta(META_JSON.replace("\"model\": \"EOT20\",", "")).model)
    assertEquals(null, TideField.parseMeta(META_JSON.replace("\"model\": \"EOT20\"", "\"model\": \" \"")).model)
  }

  @Test
  fun `parses even and odd sized vtid-1 buffers safely`() {
    val even = TideField.parseVtid(makeVtid(4, 4), "abc123")
    assertEquals(4, even.width)
    assertEquals(4, even.height)
    assertEquals(0, even.mask[0].toInt() and 0xFF)
    assertEquals(2, even.mask[15].toInt() and 0xFF)

    val odd = TideField.parseVtid(makeVtid(5, 3), "abc123")
    assertEquals(5, odd.width)
    assertEquals(3, odd.height)
    assertEquals(2 * 2 * 15, odd.constants.size)
  }

  @Test
  fun `rejects malformed vtid buffers`() {
    assertThrowsMsg("short") { TideField.parseVtid(ByteArray(10)) }
    val badMagic = makeVtid(4, 4).also { it[0] = 'X'.code.toByte() }
    assertThrowsMsg("magic") { TideField.parseVtid(badMagic) }
    val badVer = makeVtid(4, 4).also { it[4] = 9 }
    assertThrowsMsg("version") { TideField.parseVtid(badVer) }
    val truncated = makeVtid(4, 4).copyOf(50)
    assertThrowsMsg("mismatch") { TideField.parseVtid(truncated) }
  }

  @Test
  fun `parses stored style safely with Shaded default`() {
    assertEquals(TideFieldStyle.Shaded, TideFieldStyle.of(null))
    assertEquals(TideFieldStyle.Prisms, TideFieldStyle.of("""{"style":"prisms"}"""))
    assertEquals(TideFieldStyle.Isolines, TideFieldStyle.of("isolines"))
    assertEquals(TideFieldStyle.Isolines, TideFieldStyle.of("\"isolines\""))
    assertEquals(TideFieldStyle.Shaded, TideFieldStyle.of("""{"style":"unknown"}"""))
    assertEquals(TideFieldStyle.Shaded, TideFieldStyle.of("not-json"))
  }

  @Test
  fun `snapBox snaps to 10-degree grid and falls back to world`() {
    assertEquals("-180,-66,180,66", TideField.snapBox(null))
    assertEquals("-10,40,10,60", TideField.snapBox(GeoBox(-5.6, 47.2, 2.9, 51.5)))
    assertEquals("-180,-66,180,66", TideField.snapBox(GeoBox(-100.0, -10.0, 80.0, 30.0)))
    assertEquals("-180,-66,180,66", TideField.snapBox(GeoBox(170.0, -20.0, -170.0, 0.0)))
    assertEquals("-180,-66,180,66", TideField.snapBox(GeoBox(-10.0, 70.0, 10.0, 80.0)))
    assertEquals("-10,70,10,80", TideField.snapBox(GeoBox(-10.0, 70.0, 10.0, 80.0), -80.0 to 80.0))
    assertEquals("-180,-80,180,80", TideField.snapBox(null, -80.0 to 80.0))
    assertEquals("-180,-66,180,66", TideField.snapBox(GeoBox(Double.NaN, 0.0, 10.0, 10.0)))
  }

  @Test
  fun `evaluates harmonic heights and respects weak-tide threshold`() {
    val grid = TideField.parseVtid(makeVtid(9, 5))
    val eval = TideField.evaluate(meta, grid, meta.referenceUtc)
    assertEquals(0f, eval.h[0], 0f)
    assertEquals(0f, eval.dh[0], 0f)
    assertEquals(2.5f, eval.h[9], 0.1f)

    val segs =
      TideField.extractIsoSegments(
        eval.dh,
        grid.mask,
        grid.width,
        grid.height,
        grid.west,
        grid.south,
        grid.east,
        grid.north,
        0.0,
        eval.h,
        TideField.MIN_PM_HEIGHT_M,
        Double.POSITIVE_INFINITY,
      )
    assertTrue(segs.isNotEmpty())

    val weak = FloatArray(eval.h.size) { 0.05f }
    val none =
      TideField.extractIsoSegments(
        eval.dh,
        grid.mask,
        grid.width,
        grid.height,
        grid.west,
        grid.south,
        grid.east,
        grid.north,
        0.0,
        weak,
        TideField.MIN_PM_HEIGHT_M,
        Double.POSITIVE_INFINITY,
      )
    assertEquals(0, none.size)
  }

  @Test
  fun `buildGeoJson produces valid FeatureCollections for all three styles`() {
    val grid = TideField.parseVtid(makeVtid(17, 9))
    val t = meta.referenceUtc + 2 * 3600L

    val shaded = TideField.buildGeoJson(meta, grid, t, TideFieldStyle.Shaded)
    val shadedPrisms = Json.parseToJsonElement(shaded.prisms).jsonObject["features"]!!.jsonArray
    val shadedVectors = Json.parseToJsonElement(shaded.vectors).jsonObject["features"]!!.jsonArray
    assertEquals(0, shadedPrisms.size)
    assertTrue(shadedVectors.any { it.jsonObject["properties"]!!.jsonObject["kind"]!!.jsonPrimitive.content == "pm" })

    val iso = TideField.buildGeoJson(meta, grid, t, TideFieldStyle.Isolines)
    val isoVectors = Json.parseToJsonElement(iso.vectors).jsonObject["features"]!!.jsonArray
    assertTrue(isoVectors.none { it.jsonObject["properties"]!!.jsonObject["kind"]!!.jsonPrimitive.content == "ribbon" })
    assertTrue(isoVectors.any { it.jsonObject["properties"]!!.jsonObject["kind"]!!.jsonPrimitive.content == "contour" })

    val prisms = TideField.buildGeoJson(meta, grid, t, TideFieldStyle.Prisms)
    val pVectors = Json.parseToJsonElement(prisms.vectors).jsonObject["features"]!!.jsonArray
    val pFeatures = Json.parseToJsonElement(prisms.prisms).jsonObject["features"]!!.jsonArray
    assertEquals(0, pVectors.size)
    assertEquals(17, pFeatures.size)
  }

  @Test
  fun `paintShadedArgb maps Web Mercator Y accurately with transparent land in both themes`() {
    val grid = TideField.parseVtid(makeVtid(6, 4))
    val eval = TideField.evaluate(meta, grid, meta.referenceUtc)
    val (outW, outH) = 24 to 16
    val dark = TideField.paintShadedArgb(grid, eval.h, isLight = false, outW = outW, outH = outH, scaleM = meta.scaleM)
    val light = TideField.paintShadedArgb(grid, eval.h, isLight = true, outW = outW, outH = outH, scaleM = meta.scaleM)

    val darkLandAlpha = (dark[0] ushr 24) and 0xFF
    val lightLandAlpha = (light[0] ushr 24) and 0xFF
    val center = (outH / 2) * outW + (outW / 2)
    val darkSeaAlpha = (dark[center] ushr 24) and 0xFF
    val lightSeaAlpha = (light[center] ushr 24) and 0xFF

    assertEquals(0, darkLandAlpha)
    assertEquals(0, lightLandAlpha)
    assertTrue(darkSeaAlpha > 150)
    assertTrue(lightSeaAlpha > 140)
    assertTrue("dark and light palettes must differ", dark[center] != light[center])

    // Mercator round-trip sanity check across mid-latitudes.
    for (lat in listOf(-60.0, -30.0, 0.0, 45.0, 66.0)) {
      val round = TideField.invMercLat(TideField.mercY(lat))
      assertTrue("lat=$lat got=$round", abs(round - lat) < 1e-9)
    }

    // Caps raster dimensions for mobile performance.
    val big = TideField.parseVtid(makeVtid(180, 120))
    val (bw, bh) = TideField.rasterSize(big)
    assertTrue(bw <= TideField.MAX_RASTER_DIM && bh <= TideField.MAX_RASTER_DIM)
  }

  private fun assertThrowsMsg(substring: String, block: () -> Unit) {
    try {
      block()
      fail("Expected IllegalArgumentException containing '$substring'")
    } catch (e: IllegalArgumentException) {
      assertTrue("Expected '$substring' in '${e.message}'", e.message?.contains(substring) == true)
    }
  }
}

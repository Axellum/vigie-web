package fr.auxfilsdesidees.vigie.data

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
  fun `reads the view kept on the phone, now without a known one`() {
    assertEquals(TideView.Now, TideView.of(null))
    assertEquals(TideView.When, TideView.of("when"))
    assertEquals(TideView.Range, TideView.of("range"))
    // A style of the map before its three views.
    assertEquals(TideView.Now, TideView.of("prisms"))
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
  fun `knows whether there is sea on the part of the map shown`() {
    // Cells of a quarter of a degree, the sea west of 1.5° W: the coast of the Landes.
    val (w, h) = 81 to 41
    val grid = TideFieldGrid("v", 0, w, h, -10.0, 40.0, 10.0, 50.0, 0.005, ByteArray(w * h) { if (-10 + (it % w) * 0.25 < -1.5) 1 else 0 }, ShortArray(0))
    assertTrue(TideField.seaIn(grid, GeoBox(-2.4, 43.0, -0.4, 44.2)))
    // A beach whose map holds in a cell of land, next to the sea.
    assertTrue(TideField.seaIn(grid, GeoBox(-1.45, 43.62, -1.40, 43.68)))
    assertFalse(TideField.seaIn(grid, GeoBox(2.6, 45.0, 3.0, 45.4)))
    // Not said: no view, one across the antimeridian, a grid of elsewhere.
    assertTrue(TideField.seaIn(grid, null))
    assertTrue(TideField.seaIn(grid, GeoBox(170.0, 45.0, -170.0, 46.0)))
    assertTrue(TideField.seaIn(grid, GeoBox(100.0, 45.0, 101.0, 46.0)))

    // The way to the coast: due west of a place inland, its nearest sea.
    val (lat, lon) = TideField.nearestSea(grid, 45.0, 3.0)!!
    assertEquals(45.0, lat, 0.26)
    assertEquals(-1.75, lon, 1e-9)
    val none = TideFieldGrid("v", 0, w, h, -10.0, 40.0, 10.0, 50.0, 0.005, ByteArray(w * h), ShortArray(0))
    assertNull(TideField.nearestSea(none, 45.0, 3.0))
    // A sea with hardly any tide, nearer in the east, is passed over; alone, it is still the coast.
    val mask = ByteArray(w * h) { val x = -10 + (it % w) * 0.25; if (x < -1.5 || x > 5) 1 else 0 }
    fun tides(west: Int, east: Int) = ShortArray(2 * w * h) { if (it >= w * h) 0 else if (-10 + (it % w) * 0.25 < 0) west.toShort() else east.toShort() }
    fun sea(constants: ShortArray) = TideFieldGrid("v", 1, w, h, -10.0, 40.0, 10.0, 50.0, 0.005, mask, constants)
    assertEquals(-1.75, TideField.nearestSea(sea(tides(200, 10)), 45.0, 3.0)!!.second, 1e-9)
    assertEquals(5.25, TideField.nearestSea(sea(tides(10, 10)), 45.0, 3.0)!!.second, 1e-9)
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

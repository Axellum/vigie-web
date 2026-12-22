package fr.auxfilsdesidees.vigie.data

import kotlin.math.hypot
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The wave of the tide worked out from the grid, as the site's `tideField.test.ts`. */
class TideWaveTest {
  private val meta = TideField.parseMeta(TideFieldTest.META_JSON)
  private val grid = TideField.parseVtid(TideFieldTest.makeVtid(17, 9), "abc123def456")

  private fun at(r: Int, c: Int) = r * grid.width + c

  @Test
  fun `gives the height of the harmonics and the reach of the wave`() {
    val wave = tideWave(meta, TideSea.of(meta, grid), meta.referenceUtc)
    // The first column of the sea: 2.5 m of M2, high at the reference time.
    assertEquals(2.5f, wave.sr[at(3, 0)], 0.005f)
    assertEquals(0f, wave.si[at(3, 0)], 0.005f)
    assertEquals(2.5f, hypot(wave.sr[at(3, 9)], wave.si[at(3, 9)]), 0.05f)
    // No wave with one tide a day in this grid.
    assertEquals(0f, wave.dr[at(3, 9)], 0f)
  }

  @Test
  fun `carries the sea on under the land beside it, and leaves the grid itself alone`() {
    val sea = TideSea.of(meta, grid)
    assertEquals(500, grid.constants[0].toInt())
    assertEquals(0, grid.mask[0].toInt())
    assertTrue(sea.known[0])
    val around = listOf(1, at(1, 0), at(1, 1)).map { sea.constants[it] }
    assertEquals(around.sum() / 3, sea.constants[0], 1e-4f)
  }

  @Test
  fun `carries it ten cells under the land, no more`() {
    // A sea in the first column only.
    val w = 16
    val land = TideFieldGrid("v", 2, w, 5, 0.0, 40.0, 15.0, 44.0, 0.005, ByteArray(w * 5) { if (it % w == 0) 1 else 0 }, ShortArray(w * 5 * 4) { 200 })
    val sea = TideSea.of(meta, land)
    assertTrue(sea.known[2 * w + 10])
    assertFalse(sea.known[2 * w + 11])
    assertEquals(1f, sea.constants[2 * w + 10], 1e-4f)
  }

  @Test
  fun `works out a block of the grid as it does the whole`() {
    val sea = TideSea.of(meta, grid)
    val t = meta.referenceUtc + 5000
    val whole = tideWave(meta, sea, t)
    val block = tideWave(meta, sea, t, CellBlock(4, 2, 5, 4))
    for (r in 0 until 4) for (c in 0 until 5) assertEquals(whole.sr[at(r + 2, c + 4)], block.sr[r * 5 + c], 0f)
    assertEquals(CellBlock(0, 0, 17, 9), sea.whole)
  }

  @Test
  fun `says how soon high water comes, as a share of the lunar half-day`() {
    assertEquals(0.0, untilHighWater(1f, 0f), 1e-6)
    assertEquals(0.5, untilHighWater(-1f, 0f), 1e-6)
    val sea = TideSea.of(meta, grid)
    val now = tideWave(meta, sea, meta.referenceUtc)
    val cell = at(4, 10)
    val wait = (untilHighWater(now.sr[cell], now.si[cell]) * TIDE_PERIOD_H * 3600).toLong()
    // Once that time has passed, the sea is at its highest there.
    val then = tideWave(meta, sea, meta.referenceUtc + wait)
    assertEquals(hypot(now.sr[cell], now.si[cell]), then.sr[cell], 0.005f)
  }

  @Test
  fun `gives no hour where the tide comes once a day`() {
    assertEquals(1.0, twiceADay(2.0, 0.2), 0.0)
    assertEquals(0.0, twiceADay(0.3, 0.6), 0.0)
    assertEquals(0.0, twiceADay(0.0, 0.0), 0.0)
  }

  @Test
  fun `finds the point a tide turns around, and none in a wave that only travels`() {
    val travelling = TideSea.of(meta, grid)
    assertEquals(emptyList<TidePivot>(), tidePivots(travelling, tideWave(meta, travelling, meta.referenceUtc), travelling.whole))
    // A range growing with the distance to a point of the open sea, the hour of high water going round it.
    val n = 21
    val cells = n * n
    val constants = ShortArray(cells * 2)
    for (r in 0 until n) for (c in 0 until n) {
      constants[r * n + c] = ((c - 10.5) * 40).roundToInt().toShort()
      constants[cells + r * n + c] = ((r - 7.5) * 40).roundToInt().toShort()
    }
    val turning = TideFieldGrid("v", 1, n, n, west = 0.0, south = 40.0, east = 20.0, north = 60.0, unitM = 0.005, mask = ByteArray(cells) { 1 }, constants = constants)
    val m2 = meta.copy(constituents = listOf("m2"))
    val sea = TideSea.of(m2, turning)
    assertEquals(listOf(TidePivot(10.5, 52.5)), tidePivots(sea, tideWave(m2, sea, m2.referenceUtc), sea.whole))
  }
}

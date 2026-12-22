package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TideSea
import fr.auxfilsdesidees.vigie.data.TideView
import fr.auxfilsdesidees.vigie.data.TideWave
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the picture of the tide is made of, as the site's `tideDraw.test.ts`. */
class TideDrawTest {
  private val frame = TideFrame(west = 0.0, east = 10.0, south = 40.0, north = 50.0, w = 400f, h = 560f)

  /** A sea of cells of one degree around the frame. */
  private fun sea(west: Double = -5.0, east: Double = 15.0, south: Double = 35.0, north: Double = 55.0): TideSea {
    val w = (east - west).toInt() + 1
    val h = (north - south).toInt() + 1
    val grid = TideFieldGrid("x", 1, w, h, west, south, east, north, 0.005, ByteArray(w * h) { 1 }, ShortArray(0))
    return TideSea(grid, FloatArray(0), BooleanArray(w * h) { true }, listOf(0), emptyList())
  }

  /** A wave high at [x0] dp, that travels to the right: a turn every [turn] dp. */
  private fun wave(w: Int, h: Int, step: Int, x0: Float, turn: Float, reach: Float = 3f): TideWave {
    fun angle(i: Int) = -2 * PI * (i % w * step - x0) / turn
    return TideWave(FloatArray(w * h) { (reach * cos(angle(it))).toFloat() }, FloatArray(w * h) { (reach * sin(angle(it))).toFloat() }, FloatArray(w * h), FloatArray(w * h))
  }

  @Test
  fun `places a point in the projection of the tiles, and back`() {
    assertEquals(200f, frame.x(5.0), 1e-3f)
    assertEquals(0f, frame.y(50.0), 1e-3f)
    assertEquals(560f, frame.y(40.0), 1e-3f)
    // Degrees are taller to the north: the middle latitude is under the middle of the frame.
    assertTrue(frame.y(45.0) > 280)
    assertEquals(47.3, frame.lat(frame.y(47.3)), 1e-4)
    assertEquals(3.2, frame.lon(frame.x(3.2)), 1e-4)
  }

  @Test
  fun `takes the stretch in view and a margin, inside the grid`() {
    val grid = sea(-10.0, 10.0, 40.0, 60.0).grid
    val (f, seen) = TideFrame.of(GeoBox(-5.0, 45.0, 5.0, 51.0), 0.0, 5.0, grid)!!.let { it.frame to it.seen }
    assertEquals(-7.0, f.west, 1e-9)
    assertEquals(7.0, f.east, 1e-9)
    assertEquals(43.8, f.south, 1e-9)
    assertEquals(52.2, f.north, 1e-9)
    // At zoom 5 the world is 16 384 dp around.
    assertEquals(14 * 16_384 / 360f, f.w, 0.5f)
    assertEquals(f.x(-5.0), seen.left, 1e-3f)
    assertEquals(f.y(51.0), seen.top, 1e-3f)
    // The grid stops at 40 degrees north, and no picture is made where it has nothing.
    assertEquals(40.0, TideFrame.of(GeoBox(-5.0, 38.0, 5.0, 51.0), 0.0, 5.0, grid)!!.frame.south, 1e-9)
    assertNull(TideFrame.of(GeoBox(60.0, 45.0, 70.0, 51.0), 65.0, 5.0, grid))
  }

  @Test
  fun `keeps to the side of the antimeridian the middle of the view is on`() {
    val world = sea(-180.0, 180.0, -80.0, 80.0).grid
    // The phone gives a view across the antimeridian as a west above its east.
    val east = TideFrame.of(GeoBox(170.0, -30.0, -170.0, -10.0), 178.0, 4.0, world)!!.frame
    assertEquals(180.0, east.east, 1e-9)
    // 10 degrees in view on that side, and a fifth of them past the edge.
    assertEquals(168.0, east.west, 1e-9)
    val west = TideFrame.of(GeoBox(170.0, -30.0, -170.0, -10.0), -178.0, 4.0, world)!!.frame
    assertEquals(-180.0, west.west, 1e-9)
    assertEquals(-168.0, west.east, 1e-9)
  }

  @Test
  fun `reads the grid at the points of the frame, only the cells under it`() {
    val s = TideSampler(frame, sea(), 4)
    val b = s.block
    assertTrue(b.col > 0 && b.col + b.w < 21)
    val x = s.read(FloatArray(b.w * b.h) { -5f + b.col + it % b.w })
    val y = s.read(FloatArray(b.w * b.h) { 55f - (b.row + it / b.w) })
    // Point 200 of 400 is 5 degrees east, point 280 of 560 its own latitude.
    val k = 280 / 4 * s.w + 200 / 4
    assertEquals(5f, x[k], 1e-3f)
    assertEquals(280f, frame.y(y[k].toDouble()), 0.5f)
  }

  @Test
  fun `reads a grid of three cells across without leaving it`() {
    val s = TideSampler(TideFrame(0.2, 1.8, 40.2, 41.8, 100f, 140f), sea(0.0, 2.0, 40.0, 42.0), 5)
    assertEquals(3, s.block.w)
    val out = s.read(FloatArray(9) { 2f })
    assertTrue(out.all { abs(it - 2f) < 1e-4f })
  }

  @Test
  fun `draws the line of high water where the sea is highest, and the way it goes`() {
    val field = wave(100, 60, 4, 200f, 800f)
    val lines = TideDraw.crestLines(field, 100, 60, 4)
    assertEquals(1, lines.size)
    for (i in lines[0].indices step 2) assertEquals(200f, lines[0][i], 0.5f)
    // The places still waiting for high water are on the right.
    assertEquals(0f, TideDraw.waveWay(field, 100, 60, 4, lines[0][10], lines[0][11])!!, 1e-3f)
  }

  @Test
  fun `draws no line where the tide is small or comes once a day`() {
    val field = wave(100, 60, 4, 200f, 800f)
    assertEquals(0, TideDraw.crestLines(wave(100, 60, 4, 200f, 800f, reach = 0.1f), 100, 60, 4).size)
    assertEquals(0, TideDraw.crestLines(TideWave(field.sr, field.si, FloatArray(6000) { 4f }, field.di), 100, 60, 4).size)
  }

  @Test
  fun `is vivid for a great tide and dull for a small one`() {
    assertEquals(1f, TideDraw.nowAt(3f, 0f, 0f, 0f), 1e-6f)
    assertEquals(0f, TideDraw.nowAt(-3f, 0f, 0f, 0f), 1e-6f)
    assertEquals(0.5f, TideDraw.nowAt(0f, 3f, 0f, 0f), 1e-6f)
    val small = TideDraw.nowAt(0.2f, 0f, 0f, 0f)
    assertTrue(small > 0.5f && small < 0.7f)
    assertEquals(10f, TideDraw.rangeAt(3f, 4f, 0f, 0f), 1e-5f)
  }

  @Test
  fun `colours each view`() {
    val c = TidePalette.DARK
    val out = IntArray(4)
    TideDraw.paintColours(wave(4, 1, 100, 0f, 400f), 4, 1, TideView.Now, c, out)
    // High on the left, low half a wave further.
    assertEquals(c.now.last().argb, out[0])
    assertEquals(c.now.first().argb, out[2])
    TideDraw.paintColours(wave(4, 1, 100, 0f, 400f), 4, 1, TideView.When, c, out)
    assertEquals(c.until.first().argb, out[0])
    // 6.6 m from low to high water: the step from 6 to 8.
    TideDraw.paintColours(wave(4, 1, 100, 0f, 400f, reach = 3.3f), 4, 1, TideView.Range, c, out)
    assertEquals(c.range[4], out[0])
    // Hardly any tide: no hour is given.
    TideDraw.paintColours(TideWave(FloatArray(4) { 0.01f }, FloatArray(4), FloatArray(4), FloatArray(4)), 4, 1, TideView.When, c, out)
    assertEquals(c.still, out[0])
  }

  @Test
  fun `the way of the wave is told only where the angles say it`() {
    val field = wave(100, 60, 4, 200f, 800f)
    assertNotNull(TideDraw.waveWay(field, 100, 60, 4, 10f, 10f))
    assertNull(TideDraw.waveWay(TideWave(FloatArray(6000) { 1f }, FloatArray(6000), FloatArray(6000), FloatArray(6000)), 100, 60, 4, 200f, 100f))
    assertNull(TideDraw.waveWay(field, 6, 6, 4, 10f, 10f))
  }
}

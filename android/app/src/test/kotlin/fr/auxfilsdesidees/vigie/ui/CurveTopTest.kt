package fr.auxfilsdesidees.vigie.ui

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The highest point of the monotone curve under a label ([curveTop]): the temperatures of the hours stand over it, not only
 * over their own point. On the Pixel (2026-12-12, Carnac, columns of 34 dp), the first hour at 10° before three at 13°: the
 * curve climbed through the bottom of « 10° ».
 */
class CurveTopTest {
  private val cw = 34f

  private fun pts(vararg y: Float) = y.mapIndexed { i, v -> Offset(cw * (i + 0.5f), v) }

  @Test
  fun `a flat curve is as high as its points everywhere`() {
    val p = pts(60f, 60f, 60f)
    assertEquals(60f, curveTop(p, 0f, 102f)!!, 1e-3f)
    assertEquals(60f, curveTop(p, 40f, 50f)!!, 1e-3f)
  }

  @Test
  fun `beside a low point the climb to the next one is higher than the point`() {
    // 10° then 13°: y 100 at the first hour, 60 at the next ones (y grows downwards).
    val p = pts(100f, 60f, 60f, 60f)
    val x = p[0].x
    val top = curveTop(p, x - 12f, x + 12f)!!
    assertTrue("the curve 12 dp right of the low point is well above it, not $top", top < 100f - 8f)
    assertTrue("never above the highest point, not $top", top >= 60f)
  }

  @Test
  fun `at a point alone the top is the point`() {
    val p = pts(100f, 60f, 80f)
    for (q in p) assertEquals(q.y, curveTop(p, q.x, q.x)!!, 1e-3f)
  }

  @Test
  fun `the range is clamped to the ends of the curve`() {
    val p = pts(100f, 60f)
    // Left of the first point there is no curve: only the part from the first point counts.
    assertEquals(curveTop(p, p[0].x, p[0].x + 5f)!!, curveTop(p, p[0].x - 30f, p[0].x + 5f)!!, 1e-3f)
    assertNull(curveTop(p, -50f, -10f))
  }

  @Test
  fun `the curve never overshoots its points`() {
    // A zigzag: the monotone cubic stays between the two points of each segment.
    val p = pts(80f, 40f, 90f, 30f, 70f)
    val top = curveTop(p, p.first().x, p.last().x)!!
    assertEquals(30f, top, 1e-3f)
  }

  @Test
  fun `fewer than two points have no curve`() {
    assertNull(curveTop(emptyList(), 0f, 10f))
    assertNull(curveTop(pts(50f), 0f, 10f))
  }
}

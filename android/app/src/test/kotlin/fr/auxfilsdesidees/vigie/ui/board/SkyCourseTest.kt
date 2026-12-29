package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.PointNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The band of the sky keeps its words inside its frame and off the curve of the sun. The widths of the words are those of a phone, in dp. */
class SkyCourseTest {
  /** The band of a phone 360 dp wide, and of a tablet. */
  private val narrow = 216f
  private val large = 600f
  private val sh = 52f

  /** « ↓ 21 h 45 ». */
  private val hourWidth = 46f

  private fun day(date: String, lat: Double = 43.66, lon: Double = -1.44, offsetS: Int = 7200): HomeBoard.SunDay {
    val noon = HomeBoard.dayOf(date)!! * 86_400 + 12 * 3600 - offsetS
    val p = PointNow(noon, offsetS, null, null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), emptyList(), null, lat = lat, lon = lon)
    return HomeBoard.sunDay(p, noon)!!
  }

  private fun course(d: HomeBoard.SunDay, gw: Float, lat: Double = 43.66, lon: Double = -1.44) = SkyCourse(lat, lon, d, gw, sh)

  /** The line of words at the top, from the left. */
  private fun words(width: Float) = DayCurve.Box(2f, 4f, width, 12f)

  @Test
  fun `the hour of a summer sunset goes under the line on a phone, and stays beside its point in winter and on a tablet`() {
    val d = day("2026-08-10")
    assertTrue(course(d, narrow).sinks(d.set!!, rising = false, hourWidth))
    assertFalse(course(d, narrow).sinks(d.rise!!, rising = true, hourWidth))
    assertFalse(course(d, large).sinks(d.set!!, rising = false, hourWidth))
    val winter = day("2026-12-29", offsetS = 3600)
    assertFalse(course(winter, narrow).sinks(winter.set!!, rising = false, hourWidth))
    assertFalse(course(winter, narrow).sinks(winter.rise!!, rising = true, hourWidth))
  }

  @Test
  fun `an early sunrise goes under the line too`() {
    // Oslo at the solstice: the sun rises before 4 h.
    val d = day("2026-06-21", lat = 59.91, lon = 10.75)
    assertTrue(course(d, narrow, 59.91, 10.75).sinks(d.rise!!, rising = true, hourWidth))
  }

  @Test
  fun `an hour beside its point never leaves the frame, all year and at every width`() {
    for (n in 0 until 365) {
      val date = HomeBoard.dayOf("2026-01-01")!! + n
      val d = HomeBoard.sunDay(PointNow(date * 86_400 + 36_000, 7200, null, null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), emptyList(), null, lat = 43.66, lon = -1.44), date * 86_400 + 36_000)!!
      for (gw in 160..340 step 20) {
        val c = course(d, gw.toFloat())
        if (!c.sinks(d.set!!, rising = false, hourWidth)) assertTrue("$n at $gw", c.x(d.set!!) + SkyCourse.BESIDE + hourWidth <= gw)
        if (!c.sinks(d.rise!!, rising = true, hourWidth)) assertTrue("$n at $gw", c.x(d.rise!!) - SkyCourse.BESIDE - hourWidth >= 0)
      }
    }
  }

  @Test
  fun `what the day gained goes when the summer curve would pass through it, and stays in winter`() {
    val widths = listOf(115f, 73f, 36f) // « 15 h 08 de jour · −2 min », « 15 h 08 de jour », « 15 h 08 »
    assertEquals(73f, course(day("2026-08-10"), narrow).longest(widths, ::words))
    assertEquals(115f, course(day("2026-12-29", offsetS = 3600), narrow).longest(widths, ::words))
    assertEquals(115f, course(day("2026-08-10"), large).longest(widths, ::words))
  }

  @Test
  fun `the shortest words are written even when the curve leaves room for none`() {
    assertEquals(200f, course(day("2026-06-21"), narrow).longest(listOf(210f, 200f), ::words))
  }

  @Test
  fun `the curve touches a box it passes through, not one under it nor one beside it`() {
    val c = course(day("2026-08-10"), narrow)
    val noon = c.points.minBy { it.y }
    assertTrue(c.crosses(DayCurve.Box(noon.x - 5, noon.y - 3, 10f, 6f)))
    assertFalse(c.crosses(DayCurve.Box(noon.x - 5, c.base - 10, 10f, 6f)))
    assertFalse(c.crosses(DayCurve.Box(2f, 4f, 20f, 12f)))
  }
}

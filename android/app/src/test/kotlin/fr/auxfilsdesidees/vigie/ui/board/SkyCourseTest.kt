package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.PointNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The band of the sky keeps its words inside its frame and off the curve of the sun. The widths of the words are those of a phone, in dp. */
class SkyCourseTest {
  /** The band of a phone 360 dp wide, of one 412 dp wide, and of a tablet. */
  private val narrow = 216f
  private val phone = 268f
  private val large = 600f
  private val sh = 52f

  /** « ↓ 21 h 17 ». */
  private val hourWidth = 46f

  /** « 14 h 12 de jour · −2 min », « 14 h 12 de jour », « 14 h 12 ». */
  private val lengths = listOf(115f, 73f, 36f)

  /** Hossegor, on French time. */
  private fun day(date: String, lat: Double = 43.66, lon: Double = -1.44): HomeBoard.SunDay {
    val offsetS = if (date.substring(5, 7).toInt() in 4..10) 7200 else 3600
    val noon = HomeBoard.dayOf(date)!! * 86_400 + 12 * 3600 - offsetS
    val p = PointNow(noon, offsetS, null, null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), emptyList(), null, lat = lat, lon = lon)
    return HomeBoard.sunDay(p, noon)!!
  }

  private fun course(date: String, gw: Float) = SkyCourse(43.66, -1.44, day(date), gw, sh)

  private fun sunsetSinks(date: String, gw: Float) = course(date, gw).sinks(day(date).set!!, rising = false, hourWidth)

  private fun said(date: String, gw: Float) = course(date, gw).run { longest(lengths) { topLine(2f, it) } }

  @Test
  fun `the hour of the sunset goes under the line when the sun sets late for the width of the band`() {
    val dates = listOf("2026-01-15", "2026-03-10", "2026-04-15", "2026-06-21", "2026-08-10", "2026-11-20")
    assertEquals(listOf(false, true, true, true, true, false), dates.map { sunsetSinks(it, narrow) })
    assertEquals(listOf(false, false, true, true, true, false), dates.map { sunsetSinks(it, phone) })
    assertEquals(List(6) { false }, dates.map { sunsetSinks(it, large) })
  }

  @Test
  fun `the hour of the sunrise goes under the line when the sun rises early for the width of the band`() {
    assertFalse(course("2026-06-21", narrow).sinks(day("2026-06-21").rise!!, rising = true, hourWidth))
    // Oslo at the solstice: before 4 h.
    val oslo = day("2026-06-21", 59.91, 10.75)
    assertTrue(SkyCourse(59.91, 10.75, oslo, narrow, sh).sinks(oslo.rise!!, rising = true, hourWidth))
    assertFalse(SkyCourse(59.91, 10.75, oslo, large, sh).sinks(oslo.rise!!, rising = true, hourWidth))
  }

  @Test
  fun `an hour stays beside its point as long as 5 dp and its width fit before the edge`() {
    val d = day("2026-08-10")
    val c = course("2026-08-10", narrow)
    val right = narrow - c.x(d.set!!)
    assertFalse(c.sinks(d.set!!, rising = false, right - 5.1f))
    assertTrue(c.sinks(d.set!!, rising = false, right - 4.9f))
    val left = c.x(d.rise!!)
    assertFalse(c.sinks(d.rise!!, rising = true, left - 5.1f))
    assertTrue(c.sinks(d.rise!!, rising = true, left - 4.9f))
  }

  @Test
  fun `what the day gained goes where the curve passes through it, and only there`() {
    assertEquals(73f, said("2026-08-10", narrow))
    assertEquals(73f, said("2026-04-15", narrow))
    assertEquals(73f, said("2026-02-16", narrow))
    assertEquals(115f, said("2026-12-29", narrow))
    // On a phone 412 dp wide the curve of August passes under the words without touching them.
    assertEquals(115f, said("2026-08-10", phone))
    assertEquals(115f, said("2026-08-10", large))
  }

  @Test
  fun `the shortest words are written even when the curve leaves room for none`() {
    assertEquals(200f, course("2026-06-21", narrow).run { longest(listOf(210f, 200f)) { topLine(2f, it) } })
  }

  @Test
  fun `the curve touches a box it passes through or comes within 2 dp of`() {
    val c = course("2026-08-10", narrow)
    val noon = c.points.minBy { it.y }
    fun above(gap: Float) = DayCurve.Box(noon.x - 5, noon.y - gap - 4, 10f, 4f)
    assertTrue(c.crosses(DayCurve.Box(noon.x - 5, noon.y - 3, 10f, 6f)))
    assertTrue(c.crosses(above(1.9f)))
    assertFalse(c.crosses(above(2.1f)))
    assertFalse(c.crosses(DayCurve.Box(noon.x - 5, c.base - 10, 10f, 6f)))
  }

  @Test
  fun `the hour of a tick goes when the hour of the sunset written under the line would cover it`() {
    fun at18(gw: Float) = day("2026-08-10").let { course("2026-08-10", gw).fits(it.start + 18 * 3600L, 17f, 0f, gw - 45f) }
    assertFalse(at18(196f))
    assertTrue(at18(narrow))
    // The same on the left, for a sunrise under the line.
    fun at6(gw: Float) = day("2026-08-10").let { course("2026-08-10", gw).fits(it.start + 6 * 3600L, 17f, 45f, gw) }
    assertFalse(at6(196f))
    assertTrue(at6(narrow))
  }
}

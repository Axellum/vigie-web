package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.RainHourly
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The rain the veils of « Nuages » draw (the card's `stripVeil` of vigie-api #404), as the plans hand it to the drawing: the hours
 * slice by slice at the finest step of the answer, each at the rate the drawn sky shows, cut at the ends of the strip; the days
 * hour by hour from now, each at its rate in mm/h, at its place in its day's column in the time of the place. A real answer
 * (Brest, its clock 69 s past the hour), its rain made up.
 */
class StripVeilTest {
  private val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
  private val now = p.serverUtc
  private val hour = now - Math.floorMod(now, 3600L)
  private val w = 360f

  /**
   * The hours: no radar; a quarter hour of AROME-PI that rains with 0.01 mm (0.04 mm/h) at the start of the second hour of the
   * strip, a dry one after it; then 2 mm in the hour across the end of the strip.
   */
  @Test
  fun `the veil of the hours takes the rate the drawn sky shows, cut at the ends of the strip`() {
    val strip0 = HomeBoard.homeHours(p, now, w)!!
    val t0 = strip0.slots[0].ts
    val t1 = t0 + strip0.slots.size * strip0.step * 3600L
    val q = p.copy(
      rainSoon = null,
      shortTerm = ShortTerm(15, listOf(ShortStep(t0 + 3600, null, "rain", 0.01), ShortStep(t0 + 4500, null, "none", 0.0))),
      rainHourly = RainHourly(t1 - 1800, 60, listOf(2.0)),
    )
    val strip = HomeBoard.homeHours(q, now, w)!!
    val cw = w / strip.shown
    val h = AiryHourPlan(q, now, strip, cw)
    assertEquals(t0, h.t0)
    assertEquals(t1, h.t1)
    // A wet quarter hour of AROME-PI under the first class is drawn at it (0.1 mm/h), as the drawn sky's.
    assertTrue("${h.slices}", RainSpan(t0 + 3600, t0 + 4500, 0.1) in h.slices)
    // The hour across the end of the strip is cut there.
    assertEquals(RainSpan(t1 - 1800, t1, 2.0), h.slices.last())
    for (s in h.slices) assertTrue("$s", s.from >= t0 && s.to <= t1 && s.to > s.from)
    // A time falls across the strip column by column.
    assertEquals(0f, h.xOf(t0), 1e-3f)
    assertEquals(cw, h.xOf(t0 + h.span), 1e-3f)
    assertEquals(cw * 2.5f, h.xOf(t0 + h.span * 5 / 2), 1e-3f)
    assertEquals(h.wa, h.xOf(t1), 1e-3f)
  }

  /** The days: `rain_hourly` by 3 hours from the hour under way, 3 mm, a dry step, then 6 mm. */
  @Test
  fun `the veil of the days takes the rate of each step from now, at its place in the time of the place`() {
    val q = p.copy(rainHourly = RainHourly(hour, 180, listOf(3.0, 0.0, 6.0)))
    val days = HomeBoard.days(q, now, 14)
    val cw = 90f
    val h = AiryDayPlan(q, now, days, cw)
    // From now, not from the start of the step under way; in mm/h, not in mm a step.
    assertEquals(RainSpan(now, hour + 10_800, 1.0), h.hourly[0])
    assertEquals(RainSpan(hour + 10_800, hour + 21_600, 0.0), h.hourly[1])
    assertEquals(RainSpan(hour + 21_600, hour + 32_400, 2.0), h.hourly[2])
    assertEquals(3, h.hourly.size)
    // Midnight and noon at the place (UTC+1 in December), 6 px off the sides of the column of their day.
    val start0 = HomeBoard.dayOf(days[0].date)!! * 86_400 - p.utcOffsetS
    assertEquals(6f, h.xDay(start0), 1e-3f)
    assertEquals(6 + (cw - 12) / 2, h.xDay(start0 + 12 * 3600), 1e-3f)
    assertEquals(cw + 6, h.xDay(start0 + 86_400), 1e-3f)
    assertEquals(cw * 2 + 6 + (cw - 12) * 18 / 24, h.xDay(start0 + 2 * 86_400 + 18 * 3600), 1e-3f)
  }
}

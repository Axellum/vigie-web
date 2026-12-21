package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.CodeHourly
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.StormHour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The storm, one rule for the three styles of the Accueil, as the card's `stormByHour` (vigie-api, 2026-12-20): over the hours
 * AROME covers (`storms`, France), its level; past them, or where the answer has no `storms` (outside France), the hour's weather
 * code, 95 to 99, as « probable » (the owner, 2026-12-20: « oui, probable hors de France »). No bolt when neither says one.
 * The read is of Friday 27/11/2026 at 12 h 20 at the place (UTC+1, 11 h 20 UTC).
 */
class StormRuleTest {
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val now = midnight + 11 * 3600 + 20 * 60
  private val hour = midnight + 11 * 3600 // the start of the hour under way
  private val offset = 3600

  /** The weather codes of 48 hours from the hour before the one under way: 3 (overcast) but at the hours given. */
  private fun codes(vararg at: Pair<Long, Int>): CodeHourly {
    val start = hour - 3600
    val list = MutableList<Int?>(48) { 3 }
    for ((t, c) in at) list[((t - start) / 3600).toInt()] = c
    return CodeHourly(start, 60, list)
  }

  private fun point(storms: List<StormHour>? = null, codes: CodeHourly? = codes(), hours: List<HourWeather> = emptyList()) =
    PointNow(now, offset, "Météo-France", null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), hours, storms = storms, codeHourly = codes)

  private fun byHour(p: PointNow) = HomeBoard.stormByHour(p, now)

  @Test
  fun `AROME's likely hours give a bolt, with no weather code of a storm`() {
    val storms = listOf(StormHour(hour + 3 * 3600, 1.5, "likely"), StormHour(hour + 4 * 3600, 0.3, "possible"), StormHour(hour + 5 * 3600, 0.0, "none"))
    val m = byHour(point(storms))
    assertEquals(mapOf(hour + 2 * 3600 to 2, hour + 3 * 3600 to 1), m)
    assertEquals(2, HomeBoard.stormLevel(m, hour + 2 * 3600, hour + 3 * 3600))
    assertEquals(1, HomeBoard.stormLevel(m, hour + 3 * 3600, hour + 4 * 3600))
    assertEquals(0, HomeBoard.stormLevel(m, hour + 4 * 3600, hour + 5 * 3600))
    assertEquals(2, HomeBoard.stormLevel(m, hour, hour + 6 * 3600)) // a slot of several hours: its strongest
  }

  @Test
  fun `without storms, a code of 95 to 99 counts as likely`() {
    val p = point(storms = null, codes = codes(hour + 5 * 3600 to 95, hour + 6 * 3600 to 99, hour + 7 * 3600 to 94, hour + 8 * 3600 to 82))
    assertEquals(mapOf(hour + 5 * 3600 to 2, hour + 6 * 3600 to 2), byHour(p))
    // The block served with no hour in it says nothing of those hours either.
    assertEquals(byHour(p), byHour(p.copy(storms = emptyList())))
  }

  @Test
  fun `without the codes of the hours, those of the hours of the answer`() {
    val hours = (0 until 6).map { HourWeather(hour + it * 3600L, 12.0, 0.0, 20.0, 30.0, 270.0, if (it == 4) 96 else 3, true) }
    assertEquals(mapOf(hour + 4 * 3600 to 2), byHour(point(storms = null, codes = null, hours = hours)))
  }

  @Test
  fun `AROME's say wins over its hours, the code past them`() {
    // AROME covers the hour under way and the next two, with no lightning; the code says a storm in the second and in the tenth.
    val storms = (1..3).map { StormHour(hour + it * 3600L, 0.0, "none") }
    val m = byHour(point(storms, codes(hour + 3600 to 95, hour + 10 * 3600 to 97)))
    assertEquals(mapOf(hour + 10 * 3600 to 2), m)
    assertEquals(0, HomeBoard.stormLevel(m, hour + 3600, hour + 2 * 3600))
  }

  @Test
  fun `neither source, no bolt anywhere`() {
    val m = byHour(point(storms = null))
    assertTrue(m.isEmpty())
    assertEquals(0, HomeBoard.stormLevel(m, hour, hour + 48 * 3600))
    assertEquals(0, HomeBoard.stormOfDay(m, HomeBoard.localDay(now, offset), offset))
    assertNull(HomeBoard.stormPeakIn(m, hour, hour + 48 * 3600))
    assertTrue(byHour(point(storms = (1..40).map { StormHour(hour + it * 3600L, 0.0, "none") })).isEmpty())
  }

  @Test
  fun `the hours past give none`() {
    val storms = listOf(StormHour(hour, 4.0, "likely"), StormHour(hour + 3600, 6.0, "strong"))
    val m = byHour(point(storms, codes(hour - 3600 to 95)))
    // The hour that ended at the start of this one is past; the one under way is not; the code before it neither counts.
    assertEquals(mapOf(hour to 3), m)
  }

  @Test
  fun `a day takes its strongest hour, at the place's midnight`() {
    val today = HomeBoard.localDay(now, offset)
    val storms = listOf(StormHour(hour + 6 * 3600, 6.0, "strong"), StormHour(hour + 7 * 3600, 0.4, "possible"))
    // 23 h UTC is midnight at the place: tomorrow. The code is past AROME's hours.
    val m = byHour(point(storms, codes(midnight + 23 * 3600 to 95)))
    assertEquals(3, HomeBoard.stormOfDay(m, today, offset))
    assertEquals(2, HomeBoard.stormOfDay(m, today + 1, offset))
    assertEquals(0, HomeBoard.stormOfDay(m, today + 2, offset))
  }

  @Test
  fun `the bolt of a day goes to its strongest hour, the first of equal ones, in its middle`() {
    val storms = listOf(StormHour(hour + 2 * 3600, 2.0, "likely"), StormHour(hour + 3 * 3600, 9.0, "strong"), StormHour(hour + 5 * 3600, 7.0, "strong"))
    val m = byHour(point(storms))
    assertEquals(HomeBoard.StormPeak(hour + 2 * 3600 + 1800, 3), HomeBoard.stormPeakIn(m, hour, hour + 24 * 3600))
    // Over a span that starts in the middle of an hour, its bolt is not drawn before the span.
    assertEquals(HomeBoard.StormPeak(hour + 3600 + 1800 + 1800, 2), HomeBoard.stormPeakIn(m, hour + 3600 + 1800, hour + 2 * 3600))
  }
}

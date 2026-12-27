package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.TempHourly
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FriseTest {
  // 22/11/2026 at 14:18 in Lorient (UTC+1); the current hour starts at 14 h local.
  private val now = 1795353506L
  private val off = 3600
  private val hourNow = 1795352400L

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val today = 20_779L // 22/11/2026
  private val monday0 = 1795388400L // 23/11 at 0 h local

  @Test
  fun `today starts at the hour under way, the other days at midnight of the place`() {
    assertEquals(today, Words.dayKey(now, off))
    assertEquals(hourNow, Frise.start(today, now, off))
    assertEquals(monday0, Frise.start(today + 1, now, off))
    assertEquals(monday0 + 12 * 86_400, Frise.start(today + 13, now, off))
    // Tokyo (UTC+9): it is already the 22nd at 22:18, its 23rd starts at 15:00 UTC.
    assertEquals("0\u00a0h", Words.hour(Frise.start(today + 1, now, 32_400), 32_400))
  }

  @Test
  fun `the days go from today to the first day missing`() {
    val p = VigieParser.point(fixture("point_paris_temp_hourly.json"))
    assertEquals((20_798L..20_811L).toList(), Frise.days(p, p.serverUtc))
    // A copy read the day before: its first day is gone.
    assertEquals((20_799L..20_811L).toList(), Frise.days(p, p.serverUtc + 86_400))
    // A place whose days start tomorrow (AROME overseas) keeps today.
    assertEquals(14, Frise.days(p.copy(days = p.days.drop(1)), p.serverUtc).size)
    assertEquals(3, Frise.days(p.copy(days = p.days.filterIndexed { i, _ -> i != 3 }), p.serverUtc).size)
    assertEquals(listOf(20_798L), Frise.days(p.copy(days = emptyList()), p.serverUtc))
  }

  @Test
  fun `the cursor opens on the hour asked, else on now or on noon`() {
    assertEquals(hourNow, Frise.cursor(today, null, now, off))
    assertEquals(monday0 + 12 * 3600, Frise.cursor(today + 1, null, now, off))
    assertEquals(monday0 + 8 * 3600, Frise.cursor(today + 1, monday0 + 8 * 3600, now, off))
    // An hour of today gone by since: now.
    assertEquals(hourNow, Frise.cursor(today, hourNow - 3600, now, off))
    // An hour within a column (the half hours of an offset) is that column's.
    assertEquals(monday0 + 8 * 3600, Frise.cursor(today + 1, monday0 + 8 * 3600 + 1800, now, off))
  }

  @Test
  fun `another day opens on the hour read on the one before`() {
    val at8 = monday0 + 8 * 3600
    assertEquals(at8 + 86_400, Frise.sameHour(today + 2, at8, now, off))
    // Back to today, where 8 h is gone by: now. Where it is still to come: that hour.
    assertEquals(hourNow, Frise.sameHour(today, at8, now, off))
    assertEquals(monday0 - 4 * 3600, Frise.sameHour(today, monday0 + 20 * 3600, now, off))
  }

  @Test
  fun `past the 72 hours the long series give the temperature and never a wind`() {
    val p = VigieParser.point(fixture("point_paris_temp_hourly.json"))
    val w = Frise.window(Frise.start(20_808L, p.serverUtc, p.utcOffsetS), p, null)
    assertEquals(24, w.count { it.weather?.tempC != null })
    assertTrue(w.all { it.weather!!.windKmh == null && it.weather.gustKmh == null && it.weather.rainProbabilityPct == null })
    // Not in the answer: unknown, never dry.
    assertTrue(w.all { it.weather!!.rainMm == null })
    // The night of Paris in December, by the sun.
    assertTrue(w[3].night)
    assertFalse(w[12].night)
    assertTrue(w[20].night)
    // The series ends on the 25th at 7 h: the hours after it are unknown, the curve stops there.
    val last = Frise.window(Frise.start(20_812L, p.serverUtc, p.utcOffsetS), p, null)
    assertEquals((0..7).toList(), last.indices.filter { last[it].weather != null })
  }

  @Test
  fun `the hours of hourly win over the long series`() {
    val p = VigieParser.point(fixture("point_hourly.json"))
    val first = p.hours.first()
    val long = p.copy(tempHourly = TempHourly(first.timeUtc, 60, List(48) { 40.0 }))
    val byHour = Frise.hourly(long)
    assertEquals(first, byHour[first.timeUtc])
    val after = p.hours.last().timeUtc + 3600
    assertEquals(if (after < first.timeUtc + 48 * 3600) 40.0 else null, byHour[after]?.tempC)
    // Steps of 3 hours are not hours: they are left out rather than stretched.
    assertEquals(p.hours.size, Frise.hourly(p.copy(tempHourly = TempHourly(first.timeUtc, 180, List(48) { 40.0 }))).size)
  }

  @Test
  fun `the band says the figures of the curve where the day is whole`() {
    val p = VigieParser.point(fixture("point_paris_temp_hourly.json"))
    val byHour = Frise.hourly(p)
    val temps = Frise.window(Frise.start(20_800L, p.serverUtc, p.utcOffsetS), p, null).map { it.weather!!.tempC!! }
    assertEquals(temps.min() to temps.max(), Frise.extremes(20_800L, byHour, p.serverUtc, p.utcOffsetS))
    assertNull(Frise.extremes(20_798L, byHour, p.serverUtc, p.utcOffsetS)) // today, begun
    assertNull(Frise.extremes(20_812L, byHour, p.serverUtc, p.utcOffsetS)) // served in part
  }

  @Test
  fun `the hours of a place at half past are found`() {
    // Delhi, UTC+5:30: the API serves its hours at half past in UTC, round at the place.
    val p = VigieParser.point(fixture("point_delhi_half_hour.json"))
    val o = p.utcOffsetS
    val day = Words.dayKey(p.serverUtc, o)
    for (d in day..day + 12) {
      val w = Frise.window(Frise.start(d, p.serverUtc, o), p, null)
      assertTrue("day ${d - day}", w.all { it.weather?.tempC != null })
      if (d > day) assertEquals(0L, Math.floorMod(w[0].timeUtc + o, 86_400L))
    }
    assertEquals(p.hours.first().timeUtc, Frise.start(day, p.serverUtc, o))
    assertEquals(p.hours[5].timeUtc, Frise.cursor(day + 1, p.hours[5].timeUtc, p.serverUtc, o))
  }

  @Test
  fun `a day whose hours stop does not have its wind whole`() {
    // Fort-de-France: 36 hours served, 14 days of daily.
    val p = VigieParser.point(fixture("point_fort_de_france_36h.json"))
    val day = Words.dayKey(p.serverUtc, p.utcOffsetS)
    fun w(d: Long) = Frise.window(Frise.start(d, p.serverUtc, p.utcOffsetS), p, null)
    assertTrue(w(day + 2).all { it.weather == null })
    assertFalse(Frise.windWhole(w(day + 2)))
    assertTrue(day + 2 in Frise.days(p, p.serverUtc))
    val delhi = VigieParser.point(fixture("point_delhi_half_hour.json"))
    val first = Words.dayKey(delhi.serverUtc, delhi.utcOffsetS)
    fun x(d: Long) = Frise.window(Frise.start(d, delhi.serverUtc, delhi.utcOffsetS), delhi, null)
    assertTrue(Frise.windWhole(x(first + 1)))
    // The day the 72 hours end in.
    assertTrue(x(first + 3).any { it.weather?.windKmh != null })
    assertFalse(Frise.windWhole(x(first + 3)))
  }

  @Test
  fun `the sea covers the days it was worked out for`() {
    val s = VigieParser.spotHours(fixture("activities_plouharnel.json"))
    assertTrue(Frise.seaCovers(1795363200L, s))
    assertFalse(Frise.seaCovers(monday0 + 10 * 86_400, s))
  }

  @Test
  fun `a window has 24 hours, invents nothing and shows no verdict at night`() {
    val p = VigieParser.point(fixture("point_hourly.json"))
    val s = VigieParser.spotHours(fixture("activities_plouharnel.json"))
    val w = Frise.window(1795363200L, p, s)
    assertEquals(24, w.size)
    assertEquals(13.1, w[0].weather!!.tempC!!, 0.0)
    assertFalse(w[0].night)
    assertEquals("possible", w[0].verdicts["surf"])
    assertEquals("poor", w[0].verdicts["boat"])
    assertNull(w[0].verdicts["shore_fishing"]) // not in the fixture: unknown, not guessed
    assertTrue(w[1].night)
    assertNull(w[1].verdicts["surf"]) // the API computes it, the frise does not show it at night
    assertNull(w[5].weather) // beyond the served hours
  }

  @Test
  fun `without the hourly weather, the night comes from the spot's daylight`() {
    val p = VigieParser.point(fixture("point_lorient.json"))
    val s = VigieParser.spotHours(fixture("activities_plouharnel.json"))
    val w = Frise.window(1795363200L, p, s)
    assertNull(w[0].weather)
    assertFalse(w[0].night)
    assertTrue(w[1].night)
  }

  @Test
  fun `the day on screen stays while its frise has the instant of the bar`() {
    val off = 3600
    val now = 1_798_365_360L // 27/12/2026, 10 h 56 at the place
    val today = Words.dayKey(now, off)
    val h = 3600L
    val tomorrow3 = (today + 1) * 86_400L - off + 3 * h
    assertEquals(today, Frise.dayOf(null, null, now, off))
    assertEquals(today, Frise.dayOf(null, today + 2, now, off)) // « Maintenant »
    // A finger past midnight on the frise of today, which goes to 10 h tomorrow, then further than it.
    assertEquals(today, Frise.dayOf(tomorrow3, today, now, off))
    assertEquals(today + 1, Frise.dayOf(tomorrow3, today + 1, now, off))
    assertEquals(today + 1, Frise.dayOf(tomorrow3, null, now, off))
    assertEquals(today + 1, Frise.dayOf(tomorrow3 + 9 * h, today, now, off))
    // Back before midnight, from the frise of tomorrow.
    assertEquals(today, Frise.dayOf(tomorrow3 - 4 * h, today + 1, now, off))
    // A day held since yesterday.
    assertEquals(today + 1, Frise.dayOf(tomorrow3, today - 1, now, off))
  }

  @Test
  fun `the tide follows a half cosine between the API's extremes`() {
    val ex = listOf(TideExtreme(0, false, -1.0), TideExtreme(1000, true, 1.0))
    assertEquals(-1.0, Frise.tideHeight(ex, 0)!!, 1e-9)
    assertEquals(0.0, Frise.tideHeight(ex, 500)!!, 1e-9)
    assertEquals(1.0, Frise.tideHeight(ex, 1000)!!, 1e-9)
    assertNull(Frise.tideHeight(ex, 1001))
    assertEquals(ex[1], Frise.nextExtreme(ex, 0))
    assertNull(Frise.nextExtreme(ex, 1000))
  }

  @Test
  fun `the reading counts whole hours from the current hour`() {
    assertEquals(0L, Frise.hoursFromNow(hourNow, now, off))
    assertEquals(7L, Frise.hoursFromNow(hourNow + 7 * 3600, now, off))
  }
}

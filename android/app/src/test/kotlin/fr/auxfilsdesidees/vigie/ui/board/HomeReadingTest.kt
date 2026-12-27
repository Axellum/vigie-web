package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Accueil says at an instant of its bar of time, on the answer of [TimeBarTest]. */
class HomeReadingTest {
  private val nb = '\u00A0'
  private val hour = 3600L
  private val day = 86_400L
  private val paris = VigieParser.point(fixture("point_paris_time_bar.json"))
  private val now = 1_798_365_361L // 10 h 56 at Paris
  private val eleven = 1_798_365_600L
  private val reading = HomeReading(paris, now)

  private fun fixture(name: String) = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  /** The same place under a shower from 11 h 05 to 11 h 20, by 5 minutes. */
  private fun shower(): PointNow {
    val rates = List(12) { if (it in 2..4) 2.4 else 0.0 }
    return paris.copy(rainSoon = RainNowcast(5, List(4) { 0.0 }, rates, 1_798_365_300L, null, 60, false))
  }

  @Test
  fun `the answer the app asks for has the steps of 3 hours, the pressure and the air to come`() {
    assertEquals(33, paris.mediumHours.size)
    assertTrue(paris.mediumHours.zipWithNext().all { (a, b) -> b.timeUtc - a.timeUtc == 3 * hour })
    assertTrue(paris.mediumHours.first().timeUtc > paris.hours.last().timeUtc)
    assertTrue(paris.hours.all { it.pressureHpa != null && it.dewPointC != null })
    assertEquals(32.0, paris.airHours[eleven]!!, 0.0)
  }

  @Test
  fun `every value is the forecast of the instant, none the one measured now`() {
    val t = 1_798_372_800L // 13 h
    val h = paris.hours.first { it.timeUtc == t }
    val p = reading.pointAt(t)
    assertEquals(h.tempC, p.tempC)
    assertEquals(h.windKmh, p.windKmh)
    assertEquals(h.gustKmh, p.gustKmh)
    assertEquals(h.pressureHpa, p.pressureHpa)
    assertEquals(h.uvIndex, p.uvIndex)
    assertEquals(h.weatherCode, p.weatherCode)
    assertNull(p.rainSoon)
    assertNull(p.shortTerm)
    assertNull(p.measuredFog)
    // The trend of the pressure is that of the forecast up to 13 h: 3 hours before it, 10 h, was read.
    assertTrue(p.pressureHistory.all { it.timeUtc <= t } && p.pressureHistory.last().timeUtc == t)
    // Between two hours, between their temperatures.
    val next = paris.hours.first { it.timeUtc == t + hour }
    assertEquals((h.tempC!! + next.tempC!!) / 2, reading.pointAt(t + 1800).tempC!!, 1e-9)
  }

  @Test
  fun `the humidity to come is that of its dew point`() {
    assertEquals(100.0, HomeReading.humidity(12.0, 12.0), 1e-9)
    assertEquals(49.7, HomeReading.humidity(20.0, 9.2), 0.5)
  }

  @Test
  fun `the icon and the rain of the next hour agree by 5 minutes`() {
    val r = HomeReading(shower(), now)
    val wet = eleven + 600
    assertTrue(r.rain(wet).wet == true)
    assertEquals(2.4, r.rain(wet).rate!!, 1e-9)
    assertEquals(63, r.pointAt(wet).weatherCode)
    assertTrue(r.rain(eleven + 1800).wet == false)
    assertEquals(3, r.pointAt(eleven + 1800).weatherCode)
    val tile = r.rainTile(wet)
    assertEquals(wet, tile.tile.bars[tile.chosen].at)
    assertEquals(2.4, tile.tile.bars[tile.chosen].r, 1e-9)
    assertEquals("Pluie modérée à 11${nb}h${nb}10", tile.tile.head)
    assertEquals("2,4${nb}mm/h", tile.tile.sub)
  }

  @Test
  fun `the snow of the next hour is snow with the bar as it is now`() {
    // 11 h to 12 h, PIAF wet, which has no kind: AROME-PI says snow, the hour's code a grey sky.
    val steps = paris.shortTerm!!.steps.map { if (it.timeUtc < eleven + hour) it.copy(precipitation = "snow", rainMm = 0.3) else it }
    val snow = shower().let { it.copy(shortTerm = it.shortTerm!!.copy(steps = steps)) }
    assertTrue(HomeBoard.kindAt(snow, now, eleven + 600) == "snow")
    val r = HomeReading(snow, now)
    assertTrue(r.rain(eleven + 600).snow)
    assertEquals("Neige modérée à 11${nb}h${nb}10", r.rainTile(eleven + 600).tile.head)
    assertEquals(73, r.pointAt(eleven + 600).weatherCode)
    // Also under a code of rain.
    val hours = snow.hours.map { if (it.timeUtc == eleven) it.copy(weatherCode = 61) else it }
    assertEquals(73, HomeReading(snow.copy(hours = hours), now).pointAt(eleven + 600).weatherCode)
  }

  @Test
  fun `the icon of a column is that of the top of the page for the same instant`() {
    // A shower now, the hour under way grey: the top of the page rains, so does the first column.
    val wet = shower().copy(weatherCode = 63)
    val r = HomeReading(wet, now)
    val strip = HomeBoard.homeHours(wet, now, 360f)!!
    assertTrue(strip.slots[0].kind != HomeBoard.now(wet, now).kind)
    fun icon(i: Int, t: Long?) = HomeBoard.iconsOfMoment(strip, wet, now, t, r)[i] ?: strip.slots[i].kind
    assertEquals(HomeBoard.now(wet, now).kind, icon(0, null))
    for (t in TimeBar.notches(wet, now).drop(1).map { it.t }.filter { it < strip.slots.last().ts + hour }) {
      val i = strip.slots.indexOfLast { it.ts <= t }
      assertEquals("at $t", HomeBoard.now(r.pointAt(t), t).kind, icon(i, t))
    }
    // The other columns keep the icon of their hour.
    assertTrue(HomeBoard.iconsOfMoment(strip, wet, now, eleven + 600, r).keys.all { it <= 1 })
  }

  @Test
  fun `the trend of the pressure to come is said in words, never as a weather`() {
    val t = 1_798_372_800L
    fun word(change: Double): String {
      val hours = paris.hours.map { it.copy(pressureHpa = 1030 + (it.timeUtc - t) / 3600 * change) }
      val p = paris.copy(hours = hours, pressureHistory = emptyList())
      return HomeReading(p, now).let { r -> r.gauges(r.pointAt(t + 5 * hour), t + 5 * hour) }.first { it.kind == HomeBoard.GaugeKind.Pressure }.sub
    }
    assertEquals("en hausse", word(0.5))
    assertEquals("en baisse", word(-0.5))
    assertEquals("stable", word(0.1))
  }

  @Test
  fun `after 72 hours the trend of the pressure is that of the pressures said, 3 hours apart`() {
    val said = { t: Long -> reading.pointAt(t).pressureHpa!! }
    val wednesday = 1_798_628_400L // Wednesday 30 at 12 h, between two steps of 3 hours
    assertTrue(paris.hours.last().timeUtc < wednesday)
    assertTrue(said(wednesday) - said(wednesday - 3 * hour) <= -1)
    fun word(t: Long) = reading.gauges(reading.pointAt(t), t).first { it.kind == HomeBoard.GaugeKind.Pressure }.sub
    assertEquals("en baisse", word(wednesday))
    // Every instant with a pressure has its trend, in the words of the change it shows.
    for (t in TimeBar.notches(paris, now).drop(1).map { it.t }.filter { it < paris.mediumHours.last().timeUtc && it > now + 4 * hour }) {
      val change = said(t) - said(t - 3 * hour)
      assertEquals("at $t", if (change >= 1) "en hausse" else if (change <= -1) "en baisse" else "stable", word(t))
    }
  }

  @Test
  fun `a reading kept without network leaves the columns the icon of their hour`() {
    val later = now + 5 * hour
    val strip = HomeBoard.homeHours(paris, later, 360f)!!
    assertTrue(HomeBoard.now(paris, later).kind != strip.slots[0].kind)
    assertEquals(emptyMap<Int, String?>(), HomeBoard.iconsOfMoment(strip, paris, later, null, null))
  }

  @Test
  fun `at Delhi every value is that of the hour of the place`() {
    val delhi = VigieParser.point(fixture("point_delhi_half_hour.json"))
    val at = 1_797_947_691L
    val r = HomeReading(delhi, at)
    for (h in delhi.hours.filter { it.timeUtc > at }) {
      val p = r.pointAt(h.timeUtc)
      assertEquals(h.tempC, p.tempC)
      assertEquals(h.windKmh, p.windKmh)
      assertEquals(h.weatherCode, p.weatherCode)
      assertEquals(h.pressureHpa, p.pressureHpa)
      assertTrue(HomeBoard.now(p, h.timeUtc).kind != null)
      assertTrue(!r.windOfDay(h.timeUtc))
      val tile = r.rainTile(h.timeUtc)
      assertTrue(tile.tile.head, !tile.tile.head.contains("pas de prévision"))
      assertEquals(h.timeUtc, tile.tile.bars[tile.chosen].at)
    }
  }

  @Test
  fun `a bar of an hour is the rain of its whole hour`() {
    // AROME-PI: 4 mm from 14 h 15 to 14 h 30 alone, seen from 17 h.
    val two = 1_798_376_400L // 14 h
    val steps = paris.shortTerm!!.steps.map { it.copy(precipitation = if (it.timeUtc == two + 900) "rain" else "none", rainMm = if (it.timeUtc == two + 900) 4.0 else 0.0) }
    val r = HomeReading(paris.copy(shortTerm = paris.shortTerm!!.copy(steps = steps)), now)
    val bar = r.rainTile(two + 3 * hour).tile.bars.first { it.at == two }
    assertEquals(60, bar.minutes)
    assertEquals(4.0, bar.r, 1e-6)
  }

  @Test
  fun `a light rain of AROME-PI within a dry hour shows on the icon as on the tile`() {
    // 14 h: 0,05 mm in its first quarter hour, while the hour has the code of a grey sky.
    val t = 1_798_376_400L
    assertTrue(reading.rain(t).wet == true)
    assertEquals(61, reading.pointAt(t).weatherCode)
    assertEquals("Pluie faible à 14${nb}h", reading.rainTile(t).tile.head)
  }

  @Test
  fun `the rain of a later hour is said in words, never as a lone per cent`() {
    val far = paris.hours.last().timeUtc // 0 mm, its chance of rain
    assertTrue(reading.rainTile(far).tile.sub, reading.rainTile(far).tile.sub.startsWith("risque de pluie "))
    val wet = 1_798_466_400L // tomorrow at 15 h
    val tile = reading.rainTile(wet)
    assertTrue(tile.tile.head, tile.tile.head.endsWith("à 15${nb}h"))
    assertEquals(wet, tile.tile.bars[tile.chosen].at)
    assertEquals(60, tile.tile.bars[0].minutes)
  }

  @Test
  fun `after 3 days the wind and the chance of rain come from the steps of 3 hours, then the day's strongest wind`() {
    val step = paris.mediumHours[4]
    val p = reading.pointAt(step.timeUtc)
    assertEquals(step.windKmh, p.windKmh)
    assertTrue(!reading.windOfDay(step.timeUtc))
    assertTrue(reading.rainTile(step.timeUtc).tile.sub, reading.rainTile(step.timeUtc).tile.sub.let { it.endsWith("sur 3${nb}h") || it.endsWith("dans l’heure") })
    // Between two steps, between their winds.
    val next = paris.mediumHours[5]
    assertEquals((2 * step.windKmh!! + next.windKmh!!) / 3, reading.pointAt(step.timeUtc + hour).windKmh!!, 1e-9)
    val far = now + 10 * day
    assertTrue(reading.windOfDay(far))
    val d = reading.pointAt(far)
    assertEquals(paris.days[10].windMaxKmh, d.windKmh)
    assertTrue(d.tempC != null)
  }

  @Test
  fun `a gauge without a forecast keeps its place and says so`() {
    val t = now + 10 * day
    val g = reading.gauges(reading.pointAt(t), t)
    assertEquals(HomeBoard.gauges(paris, now).map { it.kind }, g.map { it.kind })
    assertEquals("max du jour", g.first { it.kind == HomeBoard.GaugeKind.Wind }.sub)
    val humidity = g.first { it.kind == HomeBoard.GaugeKind.Humidity }
    assertEquals("–", humidity.value)
    assertEquals("pas de prévision", humidity.sub)
    assertTrue(humidity.level.isNaN())
  }

  @Test
  fun `the board of the instant is drawn whole for every notch`() {
    for (p in listOf(paris, shower(), paris.copy(storms = null, shortTerm = null, rainSoon = null, codeHourly = null), paris.copy(hours = emptyList()))) {
      val r = HomeReading(p, now)
      for (n in TimeBar.notches(p, now).drop(1)) {
        val at = r.pointAt(n.t)
        assertTrue("no temperature at ${n.t}", at.tempC != null)
        HomeBoard.now(at, n.t)
        assertEquals(HomeBoard.gauges(p, now).size, r.gauges(at, n.t).size)
        val tile = r.rainTile(n.t)
        assertTrue(tile.tile.bars.isEmpty() || tile.chosen in tile.tile.bars.indices)
      }
    }
  }

  @Test
  fun `the columns of the strips and the instant choose each other`() {
    val m = HomeMoment()
    val starts = (0 until 72).map { 1_798_362_000L + it * hour }
    val hours = StripLink.hours(m, now, starts, { it * 50f }, { 50f })
    assertEquals(0, hours.at())
    assertTrue(!hours.picks(0))
    hours.pick(4)
    assertEquals(starts[4], m.at(now))
    assertEquals(4, hours.at())
    hours.pick(0)
    assertNull(m.at(now))
    for (i in starts.indices) assertEquals(i, hours.columnAt(hours.scrollOf(i, 3300), 3300))
    val today = HomeBoard.localDay(now, 3600)
    val days = StripLink.days(m, now, 3600, TimeBar.end(paris)!!, (0L until 14).map { today + it }, 60f)
    days.pick(3)
    assertEquals(3, days.at())
    assertEquals(12, ((m.at(now)!! + 3600) % day / hour).toInt())
    days.pick(13)
    assertEquals(13, days.at())
    assertNull(hours.at())
    assertTrue(hours.beyond())
    days.pick(0)
    assertNull(m.at(now))
  }

  @Test
  fun `a day the hours do not reach opens at the first touch and leaves the bar alone`() {
    // Fort-de-France: hours up to the day after tomorrow, 14 days.
    val p = VigieParser.point(fixture("point_fort_de_france_36h.json"))
    val at = 1_797_947_691L
    val end = TimeBar.end(p)!!
    val m = HomeMoment()
    val today = HomeBoard.localDay(at, p.utcOffsetS)
    val days = StripLink.days(m, at, p.utcOffsetS, end, (0L until 14).map { today + it }, 60f)
    val last = (HomeBoard.localDay(end, p.utcOffsetS) - today).toInt()
    assertTrue("$last", last in 1..2)
    for (i in 1..last) {
      assertTrue(days.picks(i))
      days.pick(i)
      assertEquals(i, days.at())
      assertTrue(!days.picks(i))
    }
    val there = m.at(at)
    for (i in last + 1 until 14) {
      assertTrue(!days.picks(i))
      days.pick(i)
      assertEquals(there, m.at(at))
    }
  }
}

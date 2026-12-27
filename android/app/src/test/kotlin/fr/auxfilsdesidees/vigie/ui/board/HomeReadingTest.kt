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
    assertTrue(p.pressureHistory.isEmpty())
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
    assertEquals("pluie 2,4${nb}mm/h", r.rainWords(wet))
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
    val dry = 1_798_372_800L // 13 h: 0 mm, 7 %
    assertEquals("risque de pluie 7$nb%", reading.rainWords(dry))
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
    assertTrue(reading.rainWords(step.timeUtc), reading.rainWords(step.timeUtc).let { it.endsWith("sur 3${nb}h") || it.startsWith("pluie") })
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
        assertTrue(r.rainWords(n.t).isNotEmpty())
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
}

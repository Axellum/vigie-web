package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.PressureReading
import fr.auxfilsdesidees.vigie.data.RainHourly
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.data.SkyHourly
import fr.auxfilsdesidees.vigie.data.StormHour
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The home page of the card since 2026-12-01 (vigie-api #237, #244, #246, #247): the clock, the gauges, the band of the sky, the
 * storm tile, the rain of the tile after a dry hour, and the strips of 72 hours and 14 days with their rain in small columns and
 * their sky. The read is of Friday 27/11/2026 at 12 h 20 at the place (UTC+1, 11 h 20 UTC), at Bordeaux. The values of the sun
 * and the moon are the card's own functions run on the same date (node, 2026-12-01).
 */
class HomeBoardPageTest {
  private val nb = '\u00A0'
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val now = midnight + 11 * 3600 + 20 * 60
  private val hour = midnight + 11 * 3600

  private fun point(
    hours: List<HourWeather> = emptyList(),
    rain: RainNowcast? = null,
    shortTerm: ShortTerm? = null,
    rainHourly: RainHourly? = null,
    skyHourly: SkyHourly? = null,
    storms: List<StormHour>? = null,
    humidity: Double? = null,
    pressure: Double? = null,
    aqi: Double? = null,
    history: List<PressureReading> = emptyList(),
  ) =
    PointNow(
      now,
      3600,
      "Météo-France (AROME, ARPEGE)",
      null,
      12.0,
      10.0,
      20.0,
      40.0,
      270.0,
      0.0,
      3,
      emptyList(),
      hours,
      rain,
      humidityPct = humidity,
      pressureHpa = pressure,
      aqiEu = aqi,
      lat = 44.84,
      lon = -0.58,
      pressureHistory = history,
      shortTerm = shortTerm,
      rainHourly = rainHourly,
      skyHourly = skyHourly,
      storms = storms,
    )

  /** [n] hours from the hour before the one under way, their clouds by level and their light when given. */
  private fun hours(n: Int, rain: (Int) -> Double = { 0.0 }, sky: Boolean = false) =
    (-1 until n - 1).map { i ->
      HourWeather(
        hour + i * 3600L,
        12.0,
        rain(i),
        20.0,
        30.0,
        270.0,
        3,
        i in 0..5,
        cloudLowPct = if (sky) 10.0 * (i + 1) else null,
        cloudMidPct = if (sky) 50.0 else null,
        cloudHighPct = null,
        shortwaveWm2 = if (sky) 100.0 + i else null,
      )
    }

  /** PIAF: twelve rates of 5 minutes from 11 h 15 UTC (the first one is over at 11 h 20). */
  private fun piaf(vararg rates: Double) = RainNowcast(5, List(4) { 0.0 }, rates.toList() + List(12 - rates.size) { 0.0 }, hour + 15 * 60)

  /** AROME-PI by quarter hour from 11 h 15 UTC: [mm] the rain of each, wet from 0.05 mm. */
  private fun arome(vararg mm: Double) =
    ShortTerm(15, mm.mapIndexed { i, v -> ShortStep(hour + 15 * 60 + i * 900L, null, if (v >= 0.05) "rain" else "none", v) })

  // -------------------------------------------------------------------------------------------------------------- clock

  @Test
  fun `the clock says the time of the place and its day, the first of the month as « 1er »`() {
    assertEquals(HomeBoard.Clock("12:20", "Vendredi", 27, "novembre"), HomeBoard.clock(now, 3600))
    assertEquals(HomeBoard.Clock("15:06", "Mardi", 1, "décembre"), HomeBoard.clock(midnight + 4 * 86_400 + 14 * 3600 + 6 * 60, 3600))
    // At 23 h 30 UTC it is already the next day at the place.
    assertEquals(HomeBoard.Clock("00:30", "Samedi", 28, "novembre"), HomeBoard.clock(midnight + 23 * 3600 + 30 * 60, 3600))
  }

  // ------------------------------------------------------------------------------------------------------------- gauges

  @Test
  fun `the bands of the gauges are the card's`() {
    assertEquals("t2", HomeBoard.windTone(19.9))
    assertEquals("wind1", HomeBoard.windTone(20.0))
    assertEquals("wind4", HomeBoard.windTone(61.9))
    assertEquals("wind6", HomeBoard.windTone(80.0))
    assertEquals("vert", HomeBoard.uvTone(2.9))
    assertEquals("élevé", HomeBoard.uvWord(6.0))
    assertEquals("violet", HomeBoard.uvTone(11.0))
    assertEquals("SO", HomeBoard.sector(225.0))
    assertEquals("N", HomeBoard.sector(350.0))
    assertEquals("O", HomeBoard.sector(-90.0))
  }

  @Test
  fun `the four gauges say the wind, the pressure and its trend, the humidity and the air`() {
    val history = listOf(PressureReading(now - 3 * 3600, 1015.0), PressureReading(now - 600, 1018.0))
    val g = HomeBoard.gauges(point(humidity = 78.0, pressure = 1018.0, aqi = 35.0, history = history), now)
    assertEquals(listOf(HomeBoard.GaugeKind.Wind, HomeBoard.GaugeKind.Pressure, HomeBoard.GaugeKind.Humidity, HomeBoard.GaugeKind.Air), g.map { it.kind })
    assertEquals(HomeBoard.Gauge(HomeBoard.GaugeKind.Wind, "20", " km/h", "O · raf. 40", "wind1", 20.0, 270.0), g[0])
    assertEquals(HomeBoard.Gauge(HomeBoard.GaugeKind.Pressure, "1018$nb↗", "", "variable", "t2", 1018.0), g[1])
    assertEquals(HomeBoard.Gauge(HomeBoard.GaugeKind.Humidity, "78$nb%", "", "humide", "vent", 78.0), g[2])
    assertEquals(HomeBoard.Gauge(HomeBoard.GaugeKind.Air, "Assez bon", "", "air", "vert", 1.0), g[3])
  }

  @Test
  fun `a gauge the answer does not give is left out`() {
    assertEquals(listOf(HomeBoard.GaugeKind.Wind), HomeBoard.gauges(point(), now).map { it.kind })
  }

  // ------------------------------------------------------------------------------------------------------------ the sky

  @Test
  fun `the day of the sky is the card's, sunrise, sunset, length and what it lost on yesterday`() {
    val d = HomeBoard.sunDay(point(), now)!!
    assertEquals(1_795_734_000L, d.start)
    assertEquals(1_795_763_700L, d.rise)
    assertEquals(1_795_796_681L, d.set)
    assertEquals(32_981L, d.len)
    assertEquals(23.989, d.top, 0.001)
    val y = HomeBoard.sunDay(point(), now, 1)!!
    assertEquals(33_094L, y.len)
    assertEquals("9${nb}h${nb}10", HomeBoard.dayLength(d.len!!))
    assertEquals("−2${nb}min", HomeBoard.dayGain(d, y))
    assertEquals("", HomeBoard.dayGain(d, null))
  }

  @Test
  fun `the moon is the card's`() {
    val m = HomeBoard.moonPhase(now)
    assertEquals(0.88576, m.lit, 0.00001)
    assertFalse(m.waxing)
    assertEquals(0.77152, m.cos, 0.00001)
    assertEquals("lune 89$nb%" to "décroissante", HomeBoard.moonWords(m))
  }

  @Test
  fun `the light of a clear sky is the card's`() {
    assertEquals(383.357, HomeBoard.clearSky(point(), hour, hour + 3600), 0.001)
    assertEquals(0.0, HomeBoard.clearSky(point(), midnight, midnight + 3600), 0.0)
  }

  // ------------------------------------------------------------------------------------------------------- rain columns

  @Test
  fun `the radar's classes and the logarithmic height of a column`() {
    assertEquals(-1, HomeBoard.radarClass(0.05))
    assertEquals(0, HomeBoard.radarClass(0.1))
    assertEquals(2, HomeBoard.radarClass(1.5))
    assertEquals(7, HomeBoard.radarClass(40.0))
    assertEquals(0f, HomeBoard.rainHeight(0.05, 30f), 0f)
    assertEquals(3.22f, HomeBoard.rainHeight(0.1, 30f), 0.01f)
    assertEquals(30f, HomeBoard.rainHeight(32.0, 30f), 0f)
    assertEquals(30f, HomeBoard.rainHeight(100.0, 30f), 0f)
    assertEquals(15f, HomeBoard.rainHeight(0.05 * Math.sqrt(640.0), 30f), 0.01f)
  }

  @Test
  fun `the steps of the rain gather the nowcast by quarter hour, then go on with the hours`() {
    val p = point(hours = hours(4, rain = { if (it == 1) 2.0 else 0.0 }), rain = piaf(9.0, 2.0, 4.0, 1.0, 1.0, 1.0))
    val s = HomeBoard.rainSteps(p, now)
    // The quarter hour under way starts its column at 11 h 15 but covers 11 h 20 to 11 h 30: (2 + 4) / 2.
    assertEquals(HomeBoard.RainStep(hour + 900, now, hour + 1800, 3.0), s[0])
    assertEquals(HomeBoard.RainStep(hour + 1800, hour + 1800, hour + 2700, 1.0), s[1])
    // The nowcast ends at 12 h 15 UTC; the hour of 12 h goes on from there.
    assertEquals(HomeBoard.RainStep(hour + 4500, hour + 4500, hour + 7200, 2.0), s.first { it.from == hour + 4500 })
  }

  @Test
  fun `after a dry hour the tile tells the next rain of AROME-PI, its amount and its quarter hours`() {
    // Dry nowcast to 12 h 15 UTC; AROME-PI: rain from 12 h 30 to 13 h 15 UTC, 1 mm in all.
    val p = point(rain = piaf(0.0), shortTerm = arome(0.0, 0.0, 0.0, 0.0, 0.0, 0.3, 0.6, 0.1, 0.0))
    val sh = HomeBoard.nextShower(p, now, now)!!
    assertEquals(hour + 5400, sh.from)
    assertEquals(hour + 8100, sh.to)
    assertEquals(1.0, sh.mm, 1e-9)
    val t = HomeBoard.rainTile(p, now)!!
    assertEquals("Pluie à 13${nb}h${nb}30", t.head)
    assertEquals("1${nb}mm jusqu’à 14${nb}h${nb}15", t.sub)
    assertEquals(9, t.bars.size)
    assertEquals(2.4, t.bars[6].r, 1e-9)
    assertEquals(listOf("12${nb}h${nb}15", "13${nb}h${nb}15", "14${nb}h${nb}15"), t.marks)
  }

  @Test
  fun `rain under way says its amount where AROME-PI gives it, and until when`() {
    val p = point(rain = piaf(0.0, 2.0, 2.0), shortTerm = arome(0.4, 0.2, 0.0))
    val t = HomeBoard.rainTile(p, now)!!
    assertEquals("Il pleut", t.head)
    assertEquals("modérée · 0,6${nb}mm jusqu’à 12${nb}h${nb}45", t.sub)
    // A widget has no room for the end: it has the amount of a shower that ends with its bars.
    assertEquals("modérée · 0,6${nb}mm", HomeBoard.rainTile(p, now, clock = true)!!.sub)
  }

  @Test
  fun `the amount of a long rain is never read as that of the hour beside it`() {
    // 14 mm over the hours to come, beside the bars of the next one: « modérée · 14 mm » read as the hour's.
    val p = point(rain = piaf(*DoubleArray(12) { 3.0 }), shortTerm = ShortTerm(15, List(24) { ShortStep(hour + it * 900L, null, if (it < 20) "rain" else "none", if (it < 20) 0.75 else 0.0) }))
    assertEquals("modérée · 14${nb}mm jusqu’à 17${nb}h", HomeBoard.rainTile(p, now)!!.sub)
    assertEquals("modérée", HomeBoard.rainTile(p, now, clock = true)!!.sub)
  }

  @Test
  fun `rain under way never has the amount of another rain, hours later`() {
    // The radar sees rain now, AROME-PI none for three hours: the amount and the end of that one are not of the rain under way.
    val p = point(rain = piaf(0.3, 0.3), shortTerm = ShortTerm(15, List(24) { ShortStep(hour + it * 900L, null, if (it in 12..19) "rain" else "none", if (it in 12..19) 0.75 else 0.0) }))
    assertEquals(hour + 12 * 900L, HomeBoard.nextShower(p, now, now)!!.from)
    assertEquals("faible", HomeBoard.rainTile(p, now)!!.sub)
  }

  @Test
  fun `without the amounts of AROME-PI the tile says what it said before`() {
    val old = ShortTerm(15, listOf(ShortStep(hour + 5400, null, "rain")))
    assertNull(HomeBoard.nextShower(point(rain = piaf(0.0), shortTerm = old), now, now))
  }

  // ------------------------------------------------------------------------------------------------------------- storms

  @Test
  fun `a storm to come within the day takes the place of a dry hour, with its peak`() {
    val storms = listOf(StormHour(hour + 3 * 3600, 0.4, "likely"), StormHour(hour + 4 * 3600, 3.2, "strong"), StormHour(hour + 5 * 3600, 0.0, "none"))
    val t = HomeBoard.stormTile(point(rain = piaf(0.0), storms = storms), now)!!
    assertEquals("Orage probable de 14${nb}h à 16${nb}h", t.head)
    assertEquals("Le plus fort vers 15${nb}h · 3 éclairs / 100${nb}km²", t.sub)
    assertEquals(3, t.rank)
    // Rain within the hour keeps the rain tile while the storm is still to come.
    assertNull(HomeBoard.stormTile(point(rain = piaf(0.0, 0.0, 1.0), storms = storms), now))
  }

  @Test
  fun `a storm under way says until when`() {
    val t = HomeBoard.stormTile(point(rain = piaf(0.0, 0.0, 1.0), storms = listOf(StormHour(hour + 3600, 0.5, "possible"))), now)!!
    assertEquals("Orage possible jusqu’à 13${nb}h", t.head)
    assertEquals("Le plus fort maintenant · 0,5 éclair / 100${nb}km²", t.sub)
    assertEquals(1, t.rank)
    assertNull(HomeBoard.stormTile(point(storms = listOf(StormHour(hour + 3600, 0.5, "none"))), now))
  }

  @Test
  fun `the rain is said under the storm that takes its place`() {
    val storms = listOf(StormHour(hour + 3600, 0.5, "possible"))
    val p = point(rain = piaf(0.0, 0.0, 1.0), storms = storms)
    val rain = HomeBoard.rainTile(p, now)!!
    assertEquals("${rain.head} · ${rain.sub}", HomeBoard.stormRain(p, now))
    assertTrue(HomeBoard.stormRain(p, now)!!.startsWith("Pluie dans "))
    // Without a nowcast nothing is said of it.
    assertNull(HomeBoard.stormRain(point(storms = storms), now))
  }

  @Test
  fun `a number of strikes under 2 is singular in French, 1 only in English`() {
    fun sub(v: Double) = HomeBoard.stormTile(point(rain = piaf(0.0, 0.0, 1.0), storms = listOf(StormHour(hour + 3600, v, "possible"))), now)!!.sub
    assertEquals("Le plus fort maintenant · 1 éclair / 100${nb}km²", sub(1.0))
    assertEquals("Le plus fort maintenant · 1 éclair / 100${nb}km²", sub(1.4))
    assertEquals("Le plus fort maintenant · 2 éclairs / 100${nb}km²", sub(1.6))
    assertEquals("Le plus fort maintenant · 0 éclair / 100${nb}km²", sub(0.0))
    LangRes.english()
    try {
      assertEquals("Strongest now · 0 strikes / 100${nb}km²", sub(0.0))
      assertEquals("Strongest now · 1 strike / 100${nb}km²", sub(1.0))
      assertEquals("Strongest now · 0.5 strikes / 100${nb}km²", sub(0.5))
      assertEquals("Strongest now · 2 strikes / 100${nb}km²", sub(1.6))
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `a column of hours shows the strongest bolt of its hours`() {
    val list = listOf(StormHour(hour + 3600, 0.5, "possible"), StormHour(hour + 2 * 3600, 2.0, "likely"))
    assertEquals(2, HomeBoard.stormRankIn(list, hour, hour + 7200))
    assertEquals(1, HomeBoard.stormRankIn(list, hour, hour + 3600))
    assertEquals(0, HomeBoard.stormRankIn(list, hour + 7200, hour + 10_800))
  }

  // ------------------------------------------------------------------------------------------------------------- strips

  @Test
  fun `the hours go as far as the answer, 24 hours of them in view`() {
    val p = point(hours = hours(73))
    val phone = HomeBoard.hourStrip(p, now, 355f)!!
    assertEquals(2, phone.step)
    assertEquals(36, phone.slots.size)
    assertEquals(12, phone.shown)
    val wide = HomeBoard.hourStrip(p, now, 900f)!!
    assertEquals(1, wide.step)
    assertEquals(72, wide.slots.size)
    assertEquals(24, wide.shown)
    assertNull(HomeBoard.hourStrip(point(hours = hours(5)), now, 355f))
  }

  @Test
  fun `the sky of an hour comes from sky_hourly, else from the hours with the light of the next one`() {
    val sh = SkyHourly(hour - 3600, 60, listOf(0.0, 20.0, 30.0), listOf(null, 40.0, 50.0), listOf(100.0, 0.0, 10.0), listOf(0.0, 150.0, -5.0))
    val sky = HomeBoard.skyHours(point(skyHourly = sh), now)
    assertEquals(listOf(hour, hour + 3600), sky.keys.toList())
    assertEquals(HomeBoard.Sky(0.0, 0.4, 0.2, 150.0), sky[hour])
    assertEquals(HomeBoard.Sky(0.1, 0.5, 0.3, 0.0), sky[hour + 3600])
    val fallback = HomeBoard.skyHours(point(hours = hours(4, sky = true)), now)
    assertEquals(HomeBoard.Sky(null, 0.5, 0.1, 101.0), fallback[hour])
    assertEquals(HomeBoard.Sky(null, 0.5, 0.3, null), fallback[hour + 2 * 3600])
    assertFalse(fallback.containsKey(hour - 3600))
    assertTrue(fallback[hour]!!.clouds)
  }

  @Test
  fun `the peak of the light is written once a day, not for a day already lit when the strip starts`() {
    val d2 = midnight + 86_400
    val lit =
      listOf(
        HomeBoard.Light(hour, 0.0),
        HomeBoard.Light(hour + 3600, 50.0),
        HomeBoard.Light(hour + 7200, 300.0),
        HomeBoard.Light(hour + 10_800, 120.0),
        HomeBoard.Light(d2 + 9 * 3600, 0.0),
        HomeBoard.Light(d2 + 11 * 3600, 400.0),
        HomeBoard.Light(d2 + 13 * 3600, 20.0),
      )
    assertEquals(listOf(2, 5), HomeBoard.lightPeaks(lit, 3600))
    val lit2 = listOf(HomeBoard.Light(hour, 200.0)) + lit.drop(1)
    assertEquals(listOf(5), HomeBoard.lightPeaks(lit2, 3600))
    assertEquals(emptyList<Int>(), HomeBoard.lightPeaks(lit.take(2).map { it.copy(v = 20.0) }, 3600))
  }

  @Test
  fun `the rain of the days comes from rain_hourly by 3 hours, at its place in the day`() {
    val rh = RainHourly(hour - 3600, 60, listOf(0.5, 1.0, null, 2.0))
    val steps = HomeBoard.rainAhead(point(rainHourly = rh), now)
    assertEquals(listOf(HomeBoard.RainAhead(hour, 3600, 1.0), HomeBoard.RainAhead(hour + 7200, 3600, 2.0)), steps)
    // 12 h and 14 h at the place: the bin of 12 h to 15 h, over the two hours it knows.
    val day = HomeBoard.dayRainBins(point(), "2026-11-27", steps)!!
    assertEquals(HomeBoard.DayRain(12.0, 15.0, listOf(HomeBoard.RainBin(12.0, 15.0, 1.5))), day)
    assertNull(HomeBoard.dayRainBins(point(), "2026-11-28", steps))
    // Without rain_hourly, the hours of `hourly`.
    val fromHours = HomeBoard.rainAhead(point(hours = hours(3, rain = { 0.2 * it })), now)
    assertEquals(listOf(hour, hour + 3600), fromHours.map { it.at })
  }

  @Test
  fun `the sky of the days is the mean of the hours of each 3 hours from the current hour`() {
    val sh = SkyHourly(hour, 60, listOf(0.0, 50.0, 100.0), listOf(null, null, null), listOf(0.0, 0.0, 0.0), listOf(100.0, 200.0, 300.0))
    val p = point(skyHourly = sh)
    val bins = HomeBoard.daySky(p, now, "2026-11-27", HomeBoard.skyHours(p, now))
    assertEquals(listOf(HomeBoard.DayBin(4, hour, HomeBoard.Sky(0.0, null, 0.5, 200.0))), bins)
  }

  @Test
  fun `a day whose hours are not known writes its rain`() {
    assertEquals("3${nb}mm", HomeBoard.dayRainText(3.2, null))
    assertEquals("0,6${nb}mm", HomeBoard.dayRainText(0.6, null))
    assertEquals("sec", HomeBoard.dayRainText(0.3, null))
    assertNull(HomeBoard.dayRainText(null, null))
  }
}

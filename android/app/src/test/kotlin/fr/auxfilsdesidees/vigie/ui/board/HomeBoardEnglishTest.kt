package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Avalanche
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.Drought
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.MeasuredFog
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.Pollen
import fr.auxfilsdesidees.vigie.data.PollenDay
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.SeasonData
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The home page on a phone in English says what the Home Assistant card says in English (`TEXT.en`, `WMO`): a decimal
 * point, a 24-hour clock, the day names and the words of the tiles. Same read as [HomeBoardTest]: Friday 27/11/2026 at
 * 12:20 at the place (UTC+1), Bordeaux. The language is the one of the app's strings ([LangRes]), English then French in each
 * test: a test fails when the app tells one from the other no more.
 */
class HomeBoardEnglishTest {
  private val nb = '\u00A0'
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val now = midnight + 11 * 3600 + 20 * 60
  private val hour = midnight + 11 * 3600
  private val today = "2026-11-27"

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  private fun point(
    hours: List<HourWeather> = emptyList(),
    days: List<Day> = emptyList(),
    rain: RainNowcast? = null,
    shortTerm: ShortTerm? = null,
    season: SeasonData = SeasonData(),
    code: Int? = 3,
  ) =
    PointNow(now, 3600, "Météo-France (AROME, ARPEGE)", null, 12.0, 10.0, 20.0, 40.0, 225.0, 0.0, code, days, hours, rain, humidityPct = 25.0, lat = 44.84, lon = -0.58, shortTerm = shortTerm, season = season)

  private fun hours(rain: (Int) -> Double = { 0.0 }, isDay: (Int) -> Boolean? = { it in 0..5 }, code: (Int) -> Int = { 3 }) =
    (-1 until 29).map { i ->
      HourWeather(hour + i * 3600L, 12.0 - i * 0.2, rain(i), 20.0 + i, 30.0 + i, 270.0, code(i), isDay(i), rainProbabilityPct = 10.0 * (i % 5), cloudCoverPct = 50.0)
    }

  private fun days() =
    listOf("2026-11-26", today, "2026-11-28", "2026-11-29", "2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04").map {
      Day(it, 3, 4.0, 13.0, 0.0, 20.0, 30.0)
    }

  private fun piaf(vararg rates: Double) = RainNowcast(5, listOf(0.0, 0.0, 0.0, 0.0), rates.toList() + List(12 - rates.size) { 0.0 }, now - 60)

  @Test
  fun `numbers, hours and days are written as the card writes them in English`() {
    assertEquals("12.5", HomeBoard.fmt(12.46, 1))
    assertEquals("15:42", HomeBoard.hm(midnight + 14 * 3600 + 42 * 60, 3600))
    assertEquals("15:00", HomeBoard.hm(midnight + 14 * 3600, 3600))
    assertEquals("15:00", HomeBoard.hourOnly(midnight + 14 * 3600 + 42 * 60, 3600))
    assertEquals("Fri", HomeBoard.dayName(midnight / 86_400))
    assertEquals("tomorrow 12:20", HomeBoard.dayWord(now + 86_400, now, 3600, true))
    assertEquals("Mon", HomeBoard.dayWord(now + 3 * 86_400, now, 3600, false))
    assertEquals("8h${nb}32m", HomeBoard.dayLength(8 * 3600 + 32 * 60))
    LangRes.french()
    assertEquals("12,5", HomeBoard.fmt(12.46, 1))
    assertEquals("15${nb}h${nb}42", HomeBoard.hm(midnight + 14 * 3600 + 42 * 60, 3600))
  }

  @Test
  fun `the clock over the tabs names the day and the month in English`() {
    val c = HomeBoard.clock(now, 3600)
    assertEquals("12:20", c.time)
    assertEquals("Friday", c.weekday)
    assertEquals(27, c.day)
    assertEquals("November", c.month)
    LangRes.french()
    assertEquals(HomeBoard.Clock("12:20", "Vendredi", 27, "novembre"), HomeBoard.clock(now, 3600))
  }

  @Test
  fun `now has the card's English words`() {
    assertEquals("Clear night", HomeBoard.now(point(hours(isDay = { false }), code = 0), now).label)
    assertEquals("Clear sky", HomeBoard.now(point(hours(isDay = { true }), code = 0), now).label)
    assertEquals("Overcast", HomeBoard.now(point(hours(isDay = { true }), code = 3), now).label)
    LangRes.french()
    assertEquals("Nuit claire", HomeBoard.now(point(hours(isDay = { false }), code = 0), now).label)
  }

  @Test
  fun `a measured fog speaks English`() {
    val p = point().copy(measuredFog = MeasuredFog(49.322, 4.05, now - 14 * 60, 30))
    assertEquals("Fog measured 8\u00A0km away, at 12:06", HomeBoard.fogLine(p, Place("Reims", 49.25, 4.05), now))
    assertEquals("Fog measured less than 1\u00A0km away, at 12:06", HomeBoard.fogLine(p, Place("Station", 49.32, 4.05), now))
  }

  @Test
  fun `the rain tile speaks English`() {
    val coming = HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 0.5, 2.0, 8.0)), now)!!
    assertEquals("Rain in about 15${nb}min", coming.head)
    assertEquals("likely by 12:49 · moderate, then heavy", coming.sub)
    assertEquals(listOf("12:19", "12:44", "13:14"), coming.marks)
    val snow = ShortTerm(15, listOf(ShortStep(hour + 900, null, "snow")))
    assertEquals("Snow in about 10${nb}min", HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 1.5), shortTerm = snow), now)!!.head)
    val raining = HomeBoard.rainTile(point(hours(), rain = piaf(2.5, 2.5)), now)!!
    assertEquals("Raining", raining.head)
    assertEquals("moderate", raining.sub)
    assertEquals(listOf("light", "moderate", "moderate", "heavy"), listOf(1.9, 2.0, 7.9, 8.0).map { HomeBoard.intensity(it) })
    val later = HomeBoard.rainTile(point(hours(rain = { if (it == 4) 0.8 else 0.0 }), rain = piaf()), now)!!
    assertEquals("No rain in the next hour", later.head)
    assertEquals("Next rain around 16:00", later.sub)
    assertEquals("Dry until tomorrow 12:00", HomeBoard.rainTile(point(hours().take(25), rain = piaf()), now)!!.sub)
    LangRes.french()
    assertEquals("Pluie dans environ 15${nb}min", HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 0.5, 2.0, 4.0)), now)!!.head)
  }

  @Test
  fun `the season pill speaks English`() {
    val season =
      SeasonData(
        drought = Drought("available", "alerte", true),
        pollen = Pollen(mapOf("grass" to 3.0), listOf(PollenDay(today, mapOf("grass" to 12.46)))),
      )
    assertEquals("Drought · alert", HomeBoard.seasonPill(point(season = season), now)!!.text)
    val pollen = HomeBoard.seasonPill(point(season = SeasonData(pollen = season.pollen)), now)!!
    assertEquals("Pollen · grass", pollen.text)
    assertEquals("up to 12.5${nb}grains/m³", pollen.detail)
    val av = Avalanche("active", 3, now + 3600, "Haute-Bigorre")
    assertEquals("Avalanches · danger 3 (considerable)", HomeBoard.seasonPill(point(season = SeasonData(avalanche = av)), now)!!.text)
    LangRes.french()
    assertEquals("Sécheresse · alerte", HomeBoard.seasonPill(point(season = season), now)!!.text)
  }

  @Test
  fun `the days and the titles of the strips speak English`() {
    val d = HomeBoard.days(point(hours(), days()), now, 7)
    assertEquals("Today", d[0].name)
    assertEquals("Sat 28", d[1].name)
    assertEquals("24${nb}h · hour by hour", HomeBoard.hoursTitle(24))
    assertEquals("72 h · every 2 h", HomeBoard.hoursTitle(72, 2, ' '))
    assertEquals("7${nb}days · high and low", HomeBoard.daysTitle(7, true))
    assertEquals("7${nb}days", HomeBoard.daysTitle(7, false))
    assertEquals("dry", HomeBoard.dryWord())
    LangRes.french()
    assertEquals("Auj.", HomeBoard.days(point(hours(), days()), now, 7)[0].name)
  }

  @Test
  fun `the gauges speak English`() {
    val g = HomeBoard.gauges(point(), now)
    val wind = g.first { it.kind == HomeBoard.GaugeKind.Wind }
    assertEquals("SW · gusts 40", wind.sub)
    assertEquals("dry", g.first { it.kind == HomeBoard.GaugeKind.Humidity }.sub)
    assertEquals("moon 75${nb}%" to "waning", HomeBoard.moonWords(HomeBoard.Moon(0.75, false, 0.0)))
    LangRes.french()
    assertEquals("SO · raf. 40", HomeBoard.gauges(point(), now).first { it.kind == HomeBoard.GaugeKind.Wind }.sub)
  }

  @Test
  fun `the words drawn around the clock and the sun speak English`() {
    assertEquals(HomeBoard.ClockDate("November${nb}27", "", ""), HomeBoard.clockDate(HomeBoard.clock(now, 3600)))
    assertEquals("feels like 10°", HomeBoard.feelsLike(10.2))
    assertEquals("06:00", HomeBoard.sunTick(6))
    assertEquals("of daylight", HomeBoard.ofDaylight())
    assertEquals("night" to "sun", HomeBoard.glowEnds())
    LangRes.french()
    assertEquals(HomeBoard.ClockDate("27", "", "${nb}novembre"), HomeBoard.clockDate(HomeBoard.clock(now, 3600)))
    assertEquals(HomeBoard.ClockDate("1", "er", "${nb}décembre"), HomeBoard.clockDate(HomeBoard.clock(now + 4 * 86_400, 3600)))
    assertEquals("ressenti 10°", HomeBoard.feelsLike(10.2))
    assertEquals("6\u202Fh", HomeBoard.sunTick(6))
    assertEquals("de jour", HomeBoard.ofDaylight())
    assertEquals("nuit" to "soleil", HomeBoard.glowEnds())
  }

  @Test
  fun `a heavy rain of a night is said in English`() {
    fun line(vararg mm: Pair<String, Double>) =
      HomeBoard.heavyNightLine(point().copy(days = mm.map { (date, v) -> Day(date, 3, 4.0, 13.0, 0.0, heavyNightMm = v) }), now)
    assertEquals("Heavy rain on the night of Tuesday to Wednesday, about 11${nb}mm", line("2026-12-01" to 11.2))
    assertEquals(
      "Heavy rain on the nights of Friday to Saturday (about 3${nb}mm) and Tuesday to Wednesday (about 11${nb}mm)",
      line(today to 2.5, "2026-12-01" to 11.2),
    )
  }
}

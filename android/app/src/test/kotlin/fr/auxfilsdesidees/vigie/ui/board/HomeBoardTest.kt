package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.Avalanche
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.Drought
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.MeasuredFog
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.Pollen
import fr.auxfilsdesidees.vigie.data.PollenDay
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.PressureReading
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.SeasonData
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The home page says what the Home Assistant card says. The read is of Friday 27/11/2026 at 12 h 20 at the place (UTC+1,
 * 11 h 20 UTC); the hour under way starts at 11 h UTC. The place is Bordeaux, for the sun.
 */
class HomeBoardTest {
  private val nb = '\u00A0'
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val now = midnight + 11 * 3600 + 20 * 60
  private val hour = midnight + 11 * 3600

  private fun point(
    hours: List<HourWeather> = emptyList(),
    days: List<Day> = emptyList(),
    rain: RainNowcast? = null,
    shortTerm: ShortTerm? = null,
    season: SeasonData = SeasonData(),
    pressure: List<PressureReading> = emptyList(),
    code: Int? = 3,
    serverUtc: Long = now,
    provider: String? = "Météo-France (AROME, ARPEGE)",
  ) =
    PointNow(
      serverUtc,
      3600,
      provider,
      null,
      12.0,
      10.0,
      20.0,
      40.0,
      270.0,
      0.0,
      code,
      days,
      hours,
      rain,
      lat = 44.84,
      lon = -0.58,
      pressureHistory = pressure,
      shortTerm = shortTerm,
      season = season,
    )

  /** 30 hours from the hour before the one under way; [rain] gives the rain of an hour (index 0 = the hour under way). */
  private fun hours(rain: (Int) -> Double = { 0.0 }, isDay: (Int) -> Boolean? = { it in 0..5 }, code: (Int) -> Int = { 3 }) =
    (-1 until 29).map { i ->
      HourWeather(hour + i * 3600L, 12.0 - i * 0.2, rain(i), 20.0 + i, 30.0 + i, 270.0, code(i), isDay(i), rainProbabilityPct = 10.0 * (i % 5), cloudCoverPct = 50.0)
    }

  // ------------------------------------------------------------------------------------------------------- numbers, clock

  @Test
  fun `numbers are written as the card writes them`() {
    assertEquals("12,5", HomeBoard.fmt(12.46, 1))
    assertEquals("3", HomeBoard.fmt(3.0, 1))
    assertEquals("13", HomeBoard.fmt(12.6))
    assertEquals("–", HomeBoard.fmt(null))
    assertEquals("15${nb}h${nb}42", HomeBoard.hm(midnight + 14 * 3600 + 42 * 60, 3600))
    assertEquals("15${nb}h", HomeBoard.hm(midnight + 14 * 3600, 3600))
  }

  @Test
  fun `days are counted and named without java time`() {
    assertEquals(0L, HomeBoard.dayOf("1970-01-01"))
    assertEquals(midnight / 86_400, HomeBoard.dayOf("2026-11-27"))
    assertNull(HomeBoard.dayOf("27/11"))
    assertEquals("Ven", HomeBoard.dayName(midnight / 86_400))
    assertEquals(27, HomeBoard.dayOfMonth(midnight / 86_400))
    assertEquals(1, HomeBoard.dayOfMonth(HomeBoard.dayOf("2026-12-01")!!))
    assertEquals("demain 12${nb}h${nb}20", HomeBoard.dayWord(now + 86_400, now, 3600, true))
    assertEquals("lun", HomeBoard.dayWord(now + 3 * 86_400, now, 3600, false))
    assertEquals("", HomeBoard.dayWord(now + 3600, now, 3600, false))
  }

  // ------------------------------------------------------------------------------------------------------------- now

  @Test
  fun `a clear sky at night is a moon and « Nuit claire »`() {
    val night = HomeBoard.now(point(hours(isDay = { false }), code = 0), now)
    assertEquals("lune", night.kind)
    assertEquals("Nuit claire", night.label)
    val day = HomeBoard.now(point(hours(isDay = { true }), code = 0), now)
    assertEquals("soleil", day.kind)
    assertEquals("Ciel clair", day.label)
  }

  @Test
  fun `a measured fog says its distance from the place itself and its hour, while its measure is recent`() {
    val reims = Place("Reims", 49.25, 4.05)
    // The weather is read at a node of the grid, further from the station than the place: the distance is not counted from it.
    fun line(ageS: Long, fog: MeasuredFog = MeasuredFog(49.322, 4.05, now - ageS, 30), place: Place = reims) =
      HomeBoard.fogLine(point().copy(lat = 49.23, lon = 4.05, measuredFog = fog), place, now)
    assertEquals("Brouillard mesuré à 8${nb}km, à 12${nb}h${nb}06", line(14 * 60))
    assertEquals("Brouillard mesuré à moins de 1${nb}km, à 12${nb}h${nb}06", line(14 * 60, place = Place("Station", 49.32, 4.05)))
    assertTrue(line(1800) != null)
    assertNull(line(1801))
    assertTrue(line(-300) != null)
    assertNull(line(-301))
    assertNull(HomeBoard.fogLine(point(), reims, now))
  }

  @Test
  fun `a measured fog changes neither the icon nor the words of now`() {
    val p = point(hours(), code = 0)
    assertEquals(HomeBoard.now(p, now), HomeBoard.now(p.copy(measuredFog = MeasuredFog(44.9, -0.58, now - 60, 30)), now))
  }

  @Test
  fun `the gust peak comes from AROME-PI when it is there, else the next twelve hours`() {
    val st = ShortTerm(15, listOf(ShortStep(hour + 900, 50.0, "none"), ShortStep(hour + 1800, 70.0, "none"), ShortStep(hour + 2700, 60.0, "none")))
    assertEquals(70.0 to hour + 1800, HomeBoard.gustPeak(point(hours(), shortTerm = st), now))
    // Without AROME-PI: the gust of the hours rises by 1 km/h an hour, the twelfth from the hour under way is the highest.
    assertEquals(41.0 to hour + 11 * 3600, HomeBoard.gustPeak(point(hours()), now))
  }

  @Test
  fun `the wind gauge says a much stronger gust to come, else the gust of now`() {
    fun sub(gustNow: Double, vararg ahead: Double): String {
      val st = ShortTerm(15, ahead.mapIndexed { i, g -> ShortStep(hour + 3600 + i * 900L, g, "none") })
      return HomeBoard.gauges(point(hours().map { it.copy(gustKmh = 15.0) }, shortTerm = st).copy(windKmh = 20.0, gustKmh = gustNow, windDeg = 180.0), now).first().sub
    }
    // 12 h now, the peak at 13 h 15: said by the hour it falls in.
    assertEquals("raf. 80 à 13\u00a0h", sub(39.0, 50.0, 80.0, 60.0))
    // Not strong, or hardly above the gust of now: the one of now.
    assertEquals("S · raf. 16", sub(16.0, 30.0, 35.0))
    assertEquals("S · raf. 45", sub(45.0, 50.0, 54.0))
    // Within the hour under way (12 h 20): at its own time, which does not move with the clock; the step under way hides nothing.
    fun at(vararg steps: Pair<Long, Double>) =
      HomeBoard.gauges(
        point(hours().map { it.copy(gustKmh = 15.0) }, shortTerm = ShortTerm(15, steps.map { (t, g) -> ShortStep(hour + t, g, "none") })).copy(windKmh = 20.0, gustKmh = 35.0),
        now,
      ).first().sub
    assertEquals("raf. 80 à 12\u00a0h\u00a045", at(900L to 30.0, 2700L to 80.0))
    assertEquals("raf. 68 à 13\u00a0h", at(900L to 70.0, 3600L to 68.0))
    // The quarter hours end before the strong gust of the hours: it is said all the same.
    val hrs = hours().map { if (it.timeUtc == hour + 6 * 3600) it.copy(gustKmh = 90.0) else it }
    val calm = ShortTerm(15, List(16) { ShortStep(hour + it * 900L, 20.0, "none") })
    assertEquals("raf. 90 à 18\u00a0h", HomeBoard.gauges(point(hrs, shortTerm = calm).copy(windKmh = 20.0, gustKmh = 25.0), now).first().sub)
  }

  @Test
  fun `the pressure trend is the site's rule of one hPa in three hours`() {
    fun trend(old: Double, last: Double, age: Long = 0) =
      HomeBoard.pressureTrend(point(pressure = listOf(PressureReading(now - age - 3 * 3600, old), PressureReading(now - age, last))), now)
    assertEquals("↗", trend(1010.0, 1012.5))
    assertEquals("↘", trend(1012.5, 1010.0))
    assertEquals("→", trend(1010.0, 1010.4))
    assertEquals("", trend(1010.0, 1012.5, age = 4 * 3600))
    assertEquals("", HomeBoard.pressureTrend(point(), now))
  }

  @Test
  fun `the sun sets and rises at Bordeaux when it does at the end of November`() {
    val s = HomeBoard.sunTimes(point(), now)!!
    assertTrue(s.up)
    val set = s.set!!
    val rise = s.rise!!
    assertTrue("sunset ${HomeBoard.hm(set, 0)} UTC", set in midnight + 16 * 3600 + 5 * 60..midnight + 16 * 3600 + 45 * 60)
    assertTrue("sunrise ${HomeBoard.hm(rise, 0)} UTC", rise in midnight + 86_400 + 6 * 3600 + 55 * 60..midnight + 86_400 + 7 * 3600 + 35 * 60)
    assertFalse(HomeBoard.sunUp(44.84, -0.58, set))
    assertTrue(HomeBoard.sunUp(44.84, -0.58, set - 120))
  }

  @Test
  fun `the air quality index reads in the bands of the site`() {
    assertEquals("bon" to "vert", HomeBoard.air(10.0))
    assertEquals("dégradé" to "orange", HomeBoard.air(65.0))
    assertEquals("très mauvais" to "rouge", HomeBoard.air(120.0))
  }

  // ------------------------------------------------------------------------------------------------------------- rain

  /** PIAF: twelve 5-minute rates from a minute ago. */
  private fun piaf(vararg rates: Double) = RainNowcast(5, listOf(0.0, 0.0, 0.0, 0.0), rates.toList() + List(12 - rates.size) { 0.0 }, now - 60)

  @Test
  fun `rain coming in the hour is counted from now, with its strength`() {
    val p = point(hours(), rain = piaf(0.0, 0.0, 0.5, 2.0, 8.0))
    assertEquals(9, HomeBoard.nowcastFirst(p, now))
    val t = HomeBoard.rainTile(p, now)!!
    // 0.5 mm/h in 9 minutes, then 2 in 14: the rain announced is the second, its strength with it, 15 minutes either way.
    assertEquals("Pluie dans environ 15${nb}min", t.head)
    assertEquals("probable d’ici 12${nb}h${nb}49 · modérée, puis forte", t.sub)
    assertEquals(0.02f, t.window!!.first, 0.01f)
    assertEquals(0.5f, t.window!!.second, 0.01f)
    assertEquals(12, t.bars.size)
    assertEquals(listOf("12${nb}h${nb}19", "12${nb}h${nb}44", "13${nb}h${nb}14"), t.marks)
  }

  @Test
  fun `snow coming is called snow when AROME-PI says so`() {
    val st = ShortTerm(15, listOf(ShortStep(hour + 900, null, "snow")))
    assertEquals("Neige dans environ 10${nb}min", HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 1.5), shortTerm = st), now)!!.head)
  }

  @Test
  fun `a few drops are said possible, with no time, no strength and no window`() {
    val t = HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 0.3, 0.7)), now)!!
    assertEquals("Quelques gouttes possibles dans l’heure" to "", t.head to t.sub)
    assertNull(t.window)
    // Shorter on a widget, as the site's.
    assertEquals("Quelques gouttes possibles", HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 0.3, 0.7)), now, clock = true)!!.head)
    val st = ShortTerm(15, listOf(ShortStep(hour + 900, null, "snow")))
    assertEquals("Quelques flocons possibles dans l’heure", HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 0.5), shortTerm = st), now)!!.head)
  }

  @Test
  fun `the margin widens with the time ahead, and the window has two hours once it is away from now`() {
    fun at(i: Int) = HomeBoard.rainSaid(point(hours(), rain = piaf(*DoubleArray(i + 1) { if (it == i) 1.0 else 0.0 })), now)!!
    assertEquals(listOf(15, 15, 20, 20, 30, 30), listOf(1, 3, 4, 7, 8, 11).map { at(it).marginMin })
    assertEquals(listOf(5, 15, 20, 35, 40, 55), listOf(1, 3, 4, 7, 8, 11).map { at(it).minutes })
    assertEquals("probable de 12${nb}h${nb}29 à 13${nb}h${nb}29", at(8).window(now, 3600))
  }

  @Test
  fun `the margins change after 16 and 36 minutes`() {
    fun margin(min: Int) = HomeBoard.rainSaid(point(hours(), rain = RainNowcast(5, List(4) { 0.0 }, listOf(0.0, 1.0), now + min * 60L - 300)), now)!!.marginMin
    assertEquals(listOf(15, 20, 20, 30), listOf(16, 17, 36, 37).map(::margin))
  }

  @Test
  fun `the amount beside a rain announced is that of a shower in its window, not of another rain`() {
    fun sub(quarter: Int) = HomeBoard.rainTile(point(hours(), rain = piaf(0.0, 0.0, 0.0, 0.8), shortTerm = ShortTerm(15, List(24) { ShortStep(hour + it * 900L, null, if (it == quarter) "rain" else "none", if (it == quarter) 6.0 else 0.0) })), now)!!.sub
    assertEquals("probable d’ici 12${nb}h${nb}49 · faible · 6${nb}mm jusqu’à 12${nb}h${nb}45", sub(2))
    assertEquals("probable d’ici 12${nb}h${nb}49 · faible", sub(18))
  }

  @Test
  fun `rain under way says it rains`() {
    val t = HomeBoard.rainTile(point(hours(), rain = piaf(2.5, 2.5)), now)!!
    assertEquals("Il pleut", t.head)
    assertEquals("modérée", t.sub)
  }

  @Test
  fun `the words of a rate are the API's, light under 2 mm per hour, moderate under 8, heavy from 8`() {
    assertEquals(listOf("faible", "modérée", "modérée", "forte"), listOf(1.9, 2.0, 7.9, 8.0).map { HomeBoard.intensity(it) })
    assertEquals("faible", HomeBoard.rainTile(point(hours(), rain = piaf(1.9, 1.9)), now)!!.sub)
    assertEquals("faible, puis modérée", HomeBoard.rainTile(point(hours(), rain = piaf(1.9, 2.0)), now)!!.sub)
    assertEquals("modérée, puis forte", HomeBoard.rainTile(point(hours(), rain = piaf(7.9, 8.0)), now)!!.sub)
  }

  /** The radar read [ago] seconds before now, as the API gives it (`wet_now` from the `radar`). */
  private fun RainNowcast.radar(wet: Boolean, mmH: Double, ago: Long = 120) = copy(wetNow = wet, radarMmH = mmH, wetNowSource = "radar", radarUtc = now - ago)

  @Test
  fun `the radar measuring rain now says it rains, though the late steps are dry`() {
    val p = point(hours(), rain = piaf().radar(true, 1.2))
    assertEquals(0, HomeBoard.nowcastFirst(p, now))
    val t = HomeBoard.rainTile(p, now)!!
    assertEquals("Il pleut", t.head)
    assertEquals("faible", t.sub)
    assertEquals(1.2, HomeBoard.nowcastBars(p, now)[0].r, 1e-9)
  }

  @Test
  fun `the radar's rain of now is the strongest of the place and of 1 km around it, as the API reads it`() {
    val p = point(hours(), rain = piaf().radar(true, 0.1).copy(radarNearMmH = 16.0))
    assertEquals(16.0, HomeBoard.nowcastBars(p, now)[0].r, 1e-9)
    assertEquals("forte", HomeBoard.rainTile(p, now)!!.sub)
    assertEquals(3.0, piaf().radar(true, 3.0).copy(radarNearMmH = 1.0).radarRate, 1e-9)
    assertEquals(2.0, piaf().radar(true, 0.0).copy(radarNearMmH = 2.0).radarRate, 1e-9)
    assertEquals(0.1, piaf().radar(true, 0.0).radarRate, 1e-9)
  }

  @Test
  fun `the radar measuring it dry now leaves the step under way, the rain comes with the next`() {
    val p = point(hours(), rain = piaf(1.5, 1.5).radar(false, 0.0))
    assertEquals(4, HomeBoard.nowcastFirst(p, now))
    assertEquals("Pluie dans environ 5${nb}min", HomeBoard.rainTile(p, now)!!.head)
    assertEquals(0.0, HomeBoard.nowcastBars(p, now)[0].r, 0.0)
  }

  @Test
  fun `an old radar image, or a wet now from the forecast, leaves the steps to say it`() {
    assertEquals(-1, HomeBoard.nowcastFirst(point(hours(), rain = piaf().radar(true, 1.2, ago = 1500)), now))
    assertEquals(-1, HomeBoard.nowcastFirst(point(hours(), rain = piaf().radar(true, 1.2).copy(wetNowSource = "forecast")), now))
  }

  @Test
  fun `the snow the radar sees under an overcast hour is said and drawn as snow`() {
    fun seen(code: Int, forecast: Int = 3) =
      point(hours(code = { if (it == 0) forecast else 3 }, rain = { if (it > 1) 0.5 else 0.0 }), code = code, rain = piaf(1.5, 1.5).radar(true, 1.5))
    val snow = HomeBoard.rainSlices(seen(73), now)
    assertEquals("Il neige", HomeBoard.rainTile(seen(73), now)!!.head)
    assertTrue(snow.take(2).all { it.wet && it.kind == "snow" })
    assertTrue(snow.any { it.wet && it.from >= hour + 7200 } && snow.filter { it.from >= hour + 7200 }.all { it.kind == null }) // the hours after: not said snow
    assertEquals("Il pleut", HomeBoard.rainTile(seen(61), now)!!.head)
    assertTrue(HomeBoard.rainSlices(seen(61), now).all { it.kind == null })
    assertEquals("Il pleut", HomeBoard.rainTile(seen(73, forecast = 61), now)!!.head) // the hour has its own kind
  }

  @Test
  fun `the slices of the rain go by 5 minutes, then by AROME-PI's quarter hours, then by the hour`() {
    val st = ShortTerm(15, listOf(ShortStep(now + 3540, null, "drizzle", 0.1), ShortStep(now + 4440, null, "none", 0.0), ShortStep(now + 5340, null, "snow")))
    val s = HomeBoard.rainSlices(point(hours(), rain = piaf(0.0, 2.0), shortTerm = st), now)
    assertEquals(now, s[0].from)
    assertEquals(now + 240, s[0].to)
    assertEquals(2.0, s[1].r, 0.0)
    assertEquals(12, s.indexOfFirst { it.kind == "drizzle" })
    assertEquals(now + 3540, s[12].from)
    assertEquals(0.4, s[12].r, 1e-9) // 0,1 mm in 15 minutes
    assertEquals(0.0, s[13].r, 0.0)
    assertEquals(0.1, s[14].r, 0.0) // snow without an amount: the bottom of the scale
    assertEquals("snow", s[14].kind)
    assertEquals(listOf(true, false, true), listOf(s[12].wet, s[13].wet, s[14].wet))
    assertTrue(s.zipWithNext().all { (a, b) -> b.from >= a.to })
  }

  /**
   * The card's one rule of where it rains (vigie-api #288, the owner on 2026-12-13: "why don't we have the same thing on the
   * detection of the rain?"): a quarter of 0,01 mm that AROME-PI calls dry shows nowhere (no drops, a white bar, no veil, no
   * amount); a quarter of light rain (0,02 mm) that the rain tile counts shows at the first class in the bar and the veil, with
   * its drops; its amount, under 0,05 mm, is not written.
   */
  @Test
  fun `one rule says where it rains, for the bar, the drops, the veil and the amount`() {
    val h13 = hour + 2 * 3600
    val st = ShortTerm(15, listOf(ShortStep(h13, null, "none", 0.01), ShortStep(h13 + 900, null, "none", 0.0), ShortStep(h13 + 1800, null, "rain", 0.02), ShortStep(h13 + 2700, null, "none", 0.0)))
    val s = HomeBoard.rainSlices(point(hours(), rain = piaf(), shortTerm = st), now).filter { it.from >= h13 && it.to <= h13 + 3600 }
    assertEquals(listOf(false, false, true, false), s.map { it.wet })
    assertEquals(listOf(0.0, 0.0, 0.1, 0.0), s.map { it.shown })
    assertEquals(0.04, s[0].r, 1e-9) // the rate is kept, but a dry slice shows none of it
    val mm = s.sumOf { it.mmIn(h13, h13 + 3600) }
    assertEquals(0.02, mm, 1e-9)
    assertTrue(mm < 0.05)
    assertEquals(0.0, s[2].mmIn(h13, h13 + 1800), 0.0)
    assertTrue(HomeBoard.rainsAt(ShortStep(h13, null, "none", 0.05)))
    assertFalse(HomeBoard.rainsAt(ShortStep(h13, null, "none", 0.04)))
    assertTrue(HomeBoard.rainsAt(ShortStep(h13, null, "drizzle")))
    // A radar step from any rate, an hour of `rain_hourly` from 0,1 mm.
    val wet = HomeBoard.rainSlices(point(hours(rain = { if (it == 6) 0.1 else if (it == 7) 0.09 else 0.0 }), rain = piaf(0.05)), now)
    assertTrue(wet.first { it.r > 0 && it.to - it.from <= 300 }.wet)
    assertTrue(wet.first { it.from == hour + 6 * 3600 }.wet)
    assertFalse(wet.first { it.from == hour + 7 * 3600 }.wet)
  }

  /**
   * The amount under an hour of the drawn sky adds its quarter hours, as the card writes it: the answer the card read on
   * 2026-12-13 at 19 h 17 (here from 12 h, the hour under way), 0,2 mm in the hour of 15 h and 1,7 mm in that of 16 h.
   */
  @Test
  fun `the amount of an hour adds its quarter hours, as the card writes it`() {
    val q = mapOf(4 to ("drizzle" to 0.06), 5 to ("rain" to 0.02), 12 to ("rain" to 0.06), 13 to ("rain" to 0.04), 14 to ("drizzle" to 0.05), 15 to ("drizzle" to 0.05), 16 to ("drizzle" to 0.24), 17 to ("rain" to 1.17), 18 to ("rain" to 0.3))
    val st = ShortTerm(15, (1..19).map { k -> (q[k] ?: ("none" to 0.0)).let { (kind, mm) -> ShortStep(hour + 900L * k, null, kind, mm) } })
    val s = HomeBoard.rainSlices(point(hours(rain = { if (it == 3) 0.1 else if (it == 4) 1.7 else 0.0 }), rain = piaf(), shortTerm = st), now)
    assertEquals(0.2, s.sumOf { it.mmIn(hour + 3 * 3600, hour + 4 * 3600) }, 1e-9)
    assertEquals(1.71, s.sumOf { it.mmIn(hour + 4 * 3600, hour + 5 * 3600) }, 1e-9)
    assertEquals(4, s.count { it.wet && it.from >= hour + 3 * 3600 && it.to <= hour + 4 * 3600 })
  }

  /**
   * The bars of the tile after a dry hour light the quarter hours that rain only, by the one rule of the card (vigie-api #289,
   * the owner on 2026-12-13: the bars lit at 0,01 mm while the hours stayed dry): a quarter of 0,01 mm that AROME-PI calls dry
   * stays dark, a quarter of light rain (0,02 mm) or of drizzle without an amount lights at the first class (0,1 mm/h). The
   * radar's hour here ends at 12 h 19 UTC: the quarters that end before it are dark, as the head skips them, even 0,4 mm of rain;
   * the one across its end (12 h 15 to 12 h 30) keeps its rain, and the head says it.
   */
  @Test
  fun `the bars of the rain tile light the quarter hours that rain only`() {
    val kinds = listOf<Pair<String, Double?>>("rain" to 0.05, "none" to 0.01, "rain" to 0.4, "none" to 0.0, "rain" to 0.03, "rain" to 0.02, "rain" to 0.5, "drizzle" to null)
    val st = ShortTerm(15, kinds.mapIndexed { i, (k, mm) -> ShortStep(hour + 900L * (i + 1), null, k, mm) })
    val tile = HomeBoard.rainTile(point(hours(), rain = piaf(), shortTerm = st), now)!!
    assertEquals("Pluie à 13${nb}h${nb}15", tile.head)
    assertEquals(listOf(0.0, 0.0, 0.0, 0.0, 0.12, 0.1, 2.0, 0.1), tile.bars.map { it.r })
    assertEquals(listOf(true, false, true, false, true, true, true, true), HomeBoard.rainSlots(point(hours(), shortTerm = st), now).take(8).map { it.wet })
  }

  @Test
  fun `a dry hour tells when the next rain comes, or until when it stays dry`() {
    val wet = HomeBoard.rainTile(point(hours(rain = { if (it == 4) 0.8 else 0.0 }), rain = piaf()), now)!!
    assertEquals("Pas de pluie dans l’heure", wet.head)
    assertEquals("Prochaine pluie vers 16${nb}h", wet.sub)
    val dry = HomeBoard.rainTile(point(hours().take(25), rain = piaf()), now)!!
    assertEquals("Sec jusqu’à demain 12${nb}h", dry.sub)
  }

  @Test
  fun `an old or stale reading gives the rain it still knows of, and when it was read`() {
    val old = HomeBoard.rainTile(point(hours(), rain = piaf(2.0), serverUtc = now - 2000), now)!!
    assertEquals("Pluie prévue", old.head)
    assertTrue(old.sub, old.sub.startsWith("relevé de "))
    val stale = HomeBoard.rainTile(point(hours(), rain = piaf(2.0), provider = "Météo-France (stale copy)"), now)!!
    assertEquals("Pluie prévue", stale.head)
    assertTrue(stale.sub, stale.sub.startsWith("relevé ancien"))
    assertTrue(stale.bars.any { it.r > 0 })
    assertNull(HomeBoard.rainTile(point(hours()), now))
  }

  @Test
  fun `an older API without the start of its steps counts from now, and writes no hour under the bars`() {
    val p = point(hours(), rain = RainNowcast(15, listOf(0.0, 0.3, 0.0, 0.0)))
    assertEquals(15, HomeBoard.nowcastFirst(p, now))
    val t = HomeBoard.rainTile(p, now)!!
    assertEquals("Pluie dans environ 15${nb}min", t.head)
    assertNull(t.window)
    assertEquals("faible", t.sub) // 0.3 mm in 15 minutes = 1.2 mm/h, under 2
    assertTrue(t.marks.isEmpty())
  }

  /** Martinique, Guadeloupe: Météo-France's radar extended by Vigie gives the next half hour only, six rates of 5 minutes. */
  private fun halfHour(vararg rates: Double) =
    RainNowcast(15, listOf(0.0, 0.0), rates.toList() + List(6 - rates.size) { 0.0 }, now - 60, horizonMinutes = 30)

  @Test
  fun `a dry half hour says half hour, and the next rain is looked for from its end`() {
    val wetHour = hours(rain = { if (it == 0) 0.8 else 0.0 })
    val t = HomeBoard.rainTile(point(wetHour, rain = halfHour()), now)!!
    assertEquals("Pas de pluie dans la demi-heure", t.head)
    assertEquals(6, t.bars.size)
    // The model's rain of the hour under way, after the half hour: told, from the end of the half hour.
    assertEquals("Prochaine pluie vers 12${nb}h${nb}49", t.sub)
    assertEquals(now - 60 + 1800, HomeBoard.nowcastEnd(point(wetHour, rain = halfHour())))
    // Over an hour of dry steps that rain is past before the hour ends: it says dry, as before.
    val hour = HomeBoard.rainTile(point(wetHour, rain = piaf()), now)!!
    assertEquals("Pas de pluie dans l’heure", hour.head)
    assertTrue(hour.sub.startsWith("Sec jusqu’à"))
    assertNull(HomeBoard.nowcastEnd(point(wetHour, rain = piaf())))
  }

  @Test
  fun `rain within the half hour is counted from now, as within the hour`() {
    val t = HomeBoard.rainTile(point(hours(), rain = halfHour(0.0, 0.0, 2.0)), now)!!
    assertEquals("Pluie dans environ 10${nb}min", t.head)
    assertEquals("modérée", t.sub) // no window: the margins were not measured there
  }

  // ----------------------------------------------------------------------------------------------------------- season

  private val today = "2026-11-27"

  @Test
  fun `the season pill shows the strongest line and counts the others`() {
    val season =
      SeasonData(
        drought = Drought("available", "alerte", true),
        pollen = Pollen(mapOf("grass" to 3.0), listOf(PollenDay(today, mapOf("grass" to 12.46)))),
      )
    val pill = HomeBoard.seasonPill(point(season = season), now)!!
    assertEquals("secheresse", pill.glyph)
    assertEquals("orange", pill.tone)
    assertEquals("Sécheresse · alerte", pill.text)
    assertEquals(1, pill.more)
    assertEquals("", pill.detail)
  }

  @Test
  fun `pollen alone gives its species and its peak from today on`() {
    val pollen = Pollen(mapOf("grass" to 3.0), listOf(PollenDay("2026-11-26", mapOf("birch" to 80.0)), PollenDay(today, mapOf("grass" to 12.46))))
    val pill = HomeBoard.seasonPill(point(season = SeasonData(pollen = pollen)), now)!!
    assertEquals("fleur", pill.glyph)
    assertEquals("Pollens · graminées", pill.text)
    assertEquals("jusqu’à 12,5${nb}grains/m³", pill.detail)
    assertEquals(0, pill.more)
  }

  @Test
  fun `avalanches show while their bulletin runs, a drought under alert says nothing`() {
    val av = Avalanche("active", 3, now + 3600, "Haute-Bigorre")
    val pill = HomeBoard.seasonPill(point(season = SeasonData(avalanche = av)), now)!!
    assertEquals("Avalanches · risque 3 (marqué)", pill.text)
    assertEquals("orange", pill.tone)
    assertEquals("Haute-Bigorre", pill.detail)
    assertNull(HomeBoard.seasonPill(point(season = SeasonData(avalanche = av.copy(validUntilUtc = now - 1))), now))
    assertNull(HomeBoard.seasonPill(point(season = SeasonData(drought = Drought("available", "vigilance", false))), now))
    assertNull(HomeBoard.seasonPill(point(), now))
  }

  // ------------------------------------------------------------------------------------------------------------ hours

  @Test
  fun `the hours go by 1, 2 or 3 as the width allows`() {
    val p = point(hours())
    assertEquals(1, HomeBoard.hours(p, now, 900f)!!.step)
    assertEquals(24, HomeBoard.hours(p, now, 900f)!!.slots.size)
    val two = HomeBoard.hours(p, now, 388f)!!
    assertEquals(2, two.step)
    assertEquals(12, two.slots.size)
    assertEquals(hour, two.slots[0].ts) // the hour before the one under way is left out
    val three = HomeBoard.hours(p, now, 300f)!!
    assertEquals(3, three.step)
    assertEquals(8, three.slots.size)
    assertNull(HomeBoard.hours(point(hours().take(7)), now, 388f)) // 6 hours from now: 3 columns of 2 hours
  }

  @Test
  fun `a slot sums its rain, keeps its highest chance and its most significant weather`() {
    val p = point(hours(rain = { if (it == 0) 0.4 else if (it == 1) 1.1 else 0.0 }, code = { if (it == 1) 61 else 3 }))
    val s = HomeBoard.hours(p, now, 388f)!!.slots[0]
    assertEquals(1.5, s.mm!!, 1e-9)
    assertEquals(10.0, s.chance!!, 0.0)
    assertEquals("pluie", s.kind)
    assertEquals(31.0, s.gust!!, 0.0)
    assertEquals(20.5, s.wind!!, 1e-9)
    assertEquals(270.0, s.deg!!, 1e-6)
  }

  @Test
  fun `the hour under way is drawn with the rain the radar sees, the next ones are not`() {
    fun kinds(rain: (Int) -> Double = { 0.0 }, wet: Boolean = true, code: Int? = 61, read: Long = now - 300, forecast: (Int) -> Int = { 3 }) =
      HomeBoard.hours(
        point(hours(rain = rain, code = forecast), code = code, rain = RainNowcast(15, listOf(0.0), wetNow = wet, radarMmH = 0.8, wetNowSource = "radar", radarUtc = read)),
        now,
        900f,
      )!!.slots.take(2).map { it.kind }
    assertEquals(listOf("pluie", "couvert"), kinds())
    assertEquals(listOf("pluie", "couvert"), kinds(rain = { if (it == 0) 0.4 else 0.0 }))
    assertEquals(listOf("couvert", "couvert"), kinds(wet = false))
    assertEquals(listOf("couvert", "couvert"), kinds(code = 3))
    assertEquals(listOf("couvert", "couvert"), kinds(read = now - 1201))
    assertEquals(listOf("orage", "couvert"), kinds(forecast = { if (it == 0) 95 else 3 }))
    assertEquals(listOf("neige", "couvert"), kinds(code = 73))
    // A screen reader hears what is drawn.
    val p = point(hours(isDay = { true }), code = 61, rain = RainNowcast(15, listOf(0.0), wetNow = true, radarMmH = 0.8, wetNowSource = "radar", radarUtc = now - 300))
    val cells = hourCells(p, now, listOf(hour, hour + 3600), { 0f }, { 1f }) { _, _ -> }
    assertEquals(listOf("pluie faible", "couvert"), (0..1).map { cells.label(it).split(", ")[1] })
  }

  @Test
  fun `a night slot has the night icon and no sun`() {
    val s = HomeBoard.hours(point(hours(isDay = { false }, code = { 0 })), now, 388f)!!.slots[0]
    assertEquals("lune", s.kind)
    assertFalse(s.day)
    assertNull(s.sun)
  }

  // ------------------------------------------------------------------------------------------------------------- days

  private fun days(windMax: Double) =
    listOf("2026-11-26", today, "2026-11-28", "2026-11-29", "2026-11-30", "2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04").map {
      Day(it, 3, 4.0, 13.0, 0.0, 20.0, windMax)
    }

  @Test
  fun `a day the hours do not cover takes its own gust and direction, a gust no stronger than its wind left out`() {
    // The hours cover today (from the hour under way) but not tomorrow: tomorrow and after read `gust_max` and `wind_deg`.
    val list =
      listOf(
        Day(today, 3, 4.0, 13.0, 0.0, 20.0, 30.0, windDeg = 90.0, gustMax = 70.0),
        Day("2026-11-28", 3, 4.0, 13.0, 0.0, 20.0, 30.0, windDeg = 200.0, gustMax = 45.0),
        Day("2026-11-29", 3, 4.0, 13.0, 0.0, 20.0, 30.0, windDeg = 310.0, gustMax = 25.0),
        Day("2026-11-30", 3, 4.0, 13.0, 0.0, 20.0, 30.0),
      )
    val d = HomeBoard.days(point(hours(), list), now, 7)
    assertEquals(270.0, d[0].deg!!, 0.5) // today: from its hours, not from the day
    assertEquals(45.0, d[1].gust!!, 0.0)
    assertEquals(200.0, d[1].deg!!, 0.0)
    assertNull(d[2].gust) // 25 km/h of gusts under 30 of wind: none
    assertEquals(310.0, d[2].deg!!, 0.0)
    assertNull(d[3].gust)
    assertNull(d[3].deg)
  }

  @Test
  fun `a heavy rain of a night names its two days and about how much`() {
    // Friday 27/11/2026 at the place; the night of the 26th is gone.
    fun line(vararg mm: Pair<String, Double>, shown: Int = 14) =
      HomeBoard.heavyNightLine(point(days = days(30.0).map { d -> d.copy(heavyNightMm = mm.toMap()[d.date]) }), now, shown)
    assertEquals("Nuit pluvieuse de mardi à mercredi, environ 11${nb}mm", line("2026-12-01" to 11.2))
    assertEquals(
      "Nuits pluvieuses de vendredi à samedi (environ 3${nb}mm), de dimanche à lundi (environ 14${nb}mm) et de mardi à mercredi (environ 11${nb}mm)",
      line(today to 2.5, "2026-11-29" to 14.0, "2026-12-01" to 11.2),
    )
    assertNull(line())
    assertNull(line("2026-11-26" to 20.0))
    assertNull(line("2026-12-01" to 11.2, shown = 4)) // a day the strip does not show
  }

  @Test
  fun `the days start today and name themselves as the card does`() {
    val d = HomeBoard.days(point(hours(), days(30.0)), now, 7)
    assertEquals(7, d.size)
    assertEquals("Auj.", d[0].name)
    assertEquals("Sam 28", d[1].name)
    assertEquals("Sam", d[1].nameShort)
    assertEquals("Mar 1", d[4].name)
  }

  @Test
  fun `a forecast without today names its first day by its date, not Auj`() {
    // AROME Outre-mer drops today in the afternoon at the place: the days start tomorrow, which is not « Auj. ».
    val d = HomeBoard.days(point(hours(), days(30.0).drop(2)), now, 7)
    assertEquals("Sam 28", d[0].name)
    assertEquals("Sam", d[0].nameShort)
    assertFalse(d.any { it.name == "Auj." || it.nameShort == "Auj." })
  }

  @Test
  fun `a gust shows only over a whole day and above the wind of the day`() {
    // Today from the hour under way to midnight at the place: the twelve hours are there, the gust is 41 km/h.
    val d = HomeBoard.days(point(hours(), days(30.0)), now, 7)
    assertEquals(41.0, d[0].gust!!, 0.0)
    assertEquals(270.0, d[0].deg!!, 1e-6)
    // Tomorrow is cut by the end of the hours: no gust, no direction rather than a part of the day.
    assertNull(d[1].gust)
    assertNull(d[1].deg)
    // A gust no stronger than the wind of the day is left out.
    assertNull(HomeBoard.days(point(hours(), days(45.0)), now, 7)[0].gust)
    assertTrue(HomeBoard.days(point(hours(), days(30.0).take(2)), now, 7).isEmpty())
  }

  @Test
  fun `the hours of sunshine are written as the card writes them`() {
    assertEquals("0 h", HomeBoard.sunHoursText(0.0, false))
    assertEquals("8 h", HomeBoard.sunHoursText(7.8, false))
    assertEquals("1 h", HomeBoard.sunHoursText(0.95, true))
    assertEquals("30 min", HomeBoard.sunHoursText(0.5, false))
    assertEquals("10 min", HomeBoard.sunHoursText(0.04, false))
    assertEquals("0,5 h", HomeBoard.sunHoursText(0.5, true))
    assertEquals("0,1 h", HomeBoard.sunHoursText(0.04, true))
  }

  @Test
  fun `a day's sunshine is its share of the daylight, which tints its column`() {
    // Bordeaux on 27/11: the sun rises near 8 h 20 and sets near 17 h 20 at the place, about 9 hours of daylight.
    val light = HomeBoard.daylightHours(point(), midnight / 86_400)!!
    assertEquals(9.0, light, 0.34)
    assertNull(HomeBoard.daylightHours(point().copy(lat = null), midnight / 86_400))
    val sunny = listOf(8.0, 2.0, 0.5, null)
    val list =
      listOf(today, "2026-11-28", "2026-11-29", "2026-11-30").mapIndexed { i, date -> Day(date, 3, 4.0, 13.0, 0.0, 20.0, 30.0, sunshineH = sunny[i]) }
    val d = HomeBoard.days(point(hours(), list), now, 7)
    assertEquals(8.0 / light, d[0].share!!, 0.03)
    assertEquals(d[0].share!!, d[0].sun, 0.0)
    assertEquals(listOf(2, 1, 0), d.take(3).map { HomeBoard.sunTone(it) })
    // Without the hours of sunshine, the cloud cover of its hours, then its code, as before.
    assertNull(d[3].share)
    assertNull(d[3].sunshineH)
    assertEquals(HomeBoard.sunOfCode(3), d[3].sun, 0.0)
  }

  @Test
  fun `bars and the scale of the days follow the card`() {
    assertEquals(0f, HomeBoard.hourBar(0.0, 1))
    assertEquals(4f, HomeBoard.hourBar(0.01, 1))
    assertEquals(22f, HomeBoard.hourBar(10.0, 1))
    assertEquals(2f, HomeBoard.dayBar(null))
    assertEquals(24f, HomeBoard.dayBar(30.0))
    assertEquals(3f, HomeBoard.tileBar(0.0))
    assertEquals(30f, HomeBoard.tileBar(4.0))
    val cols = HomeBoard.days(point(hours(), days(30.0)), now, 7)
    assertEquals(3.0 to 14.0, HomeBoard.dayScale(cols))
  }
}

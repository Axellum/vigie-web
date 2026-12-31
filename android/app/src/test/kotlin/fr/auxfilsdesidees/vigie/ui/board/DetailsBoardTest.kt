package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.ChanceWindow
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Probabilities
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RainRate
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.data.StormHour
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Details page says what the Home Assistant card says on its Details page. The read is of Friday 27/11/2026 at 12 h 20
 * at the place (UTC+1, 11 h 20 UTC), as in `HomeBoardTest`; the place is Bordeaux, the page 355 dp wide (a Pixel 6 Pro).
 */
class DetailsBoardTest {
  private val nb = '\u00A0'
  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val now = midnight + 11 * 3600 + 20 * 60
  private val hour = midnight + 11 * 3600
  private val w = 355f

  private fun point(
    hours: List<HourWeather> = emptyList(),
    rain: RainNowcast? = null,
    shortTerm: ShortTerm? = null,
    probabilities: Probabilities? = null,
    provider: String? = "Météo-France (AROME, ARPEGE)",
    serverUtc: Long = now,
    weatherAttribution: String? = null,
  ) =
    PointNow(
      serverUtc, 3600, provider, null, 12.0, 10.0, 20.0, 40.0, 270.0, 0.0, 3, emptyList(), hours, rain,
      lat = 44.84, lon = -0.58, shortTerm = shortTerm, probabilities = probabilities, weatherAttribution = weatherAttribution,
    )

  /** 30 hours from the hour before the one under way; [rain] gives the rain of an hour (index 0 = the hour under way). */
  private fun hours(rain: (Int) -> Double = { 0.0 }) =
    (-1 until 29).map { i -> HourWeather(hour + i * 3600L, 12.0, rain(i), 20.0 + i, 30.0, 270.0, 3, i in 0..5, rainProbabilityPct = 10.0, cloudCoverPct = 50.0) }

  /** AROME-PI by quarter hour from 11 h 15 UTC. */
  private fun steps(vararg s: Pair<Double?, String>) = ShortTerm(15, s.mapIndexed { i, (g, p) -> ShortStep(hour + 900 + i * 900L, g, p) })

  // -------------------------------------------------------------------------------------------------------- the page

  @Test
  fun `the page shows where there is something to show, as the card's bar of pages`() {
    assertTrue(DetailsBoard.available(point(hours = hours()), now)) // Météo-France and 12 hours or more
    assertFalse(DetailsBoard.available(point(hours = hours(), provider = "Open-Meteo"), now))
    assertTrue(DetailsBoard.available(point(provider = "Open-Meteo", shortTerm = steps(20.0 to "none")), now))
    assertFalse(DetailsBoard.available(point(), now))
  }

  @Test
  fun `the chips go to the first noon at least 12 hours ahead`() {
    val tomorrowNoon = midnight + 86_400 + 11 * 3600 // 12 h at the place
    assertEquals(tomorrowNoon, DetailsBoard.nextNoon(point(), now)) // 12 h 20: today's noon is past
    assertEquals(tomorrowNoon, DetailsBoard.nextNoon(point(), midnight + 22 * 3600)) // 23 h: 13 hours ahead
    assertEquals(tomorrowNoon, DetailsBoard.nextNoon(point(), midnight)) // 1 h: today's noon is 11 hours ahead only
    assertEquals(midnight + 11 * 3600, DetailsBoard.nextNoon(point(), midnight - 2 * 3600)) // 23 h the day before
  }

  // ------------------------------------------------------------------------------------------------------- the chips

  @Test
  fun `an hour without an amount is not said dry when its chance of rain is high`() {
    // 12 h 20 at the place; 77 % at 15 h (index 3) and 55 % at 16 h, no amount anywhere.
    fun chances(vararg c: Pair<Int, Double>) = hours().mapIndexed { i, x -> x.copy(rainProbabilityPct = c.toMap()[i - 1] ?: 10.0) }
    val p = point(hours = chances(3 to 77.0, 4 to 55.0))
    assertEquals("Sec jusqu'à 15${nb}h, puis pluie possible (77${nb}% au plus).", DetailsBoard.sentence(p, now))
    assertEquals(
      listOf(DetailsBoard.Chip(false, "Sec", "15${nb}h"), DetailsBoard.Chip(true, "Pluie possible", "17${nb}h"), DetailsBoard.Chip(false, "Sec", "12${nb}h")),
      DetailsBoard.chips(p, now)!!.chips,
    )
    assertEquals("Sec jusqu’à 15${nb}h", HomeBoard.nextRain(p, now, now + 3600))
    // Already in the likely hours once the hour is over: nothing is said of what follows it.
    assertEquals("", HomeBoard.nextRain(p, now, hour + 3 * 3600 + 600))
    // Under one chance in two: dry, as before.
    assertEquals("Sec ces 12 prochaines heures.", DetailsBoard.sentence(point(hours = chances(3 to 49.0)), now))
    // The hour under way at 90 %: the radar that sees nothing until 13 h 20 is believed, without it rain is likely from now.
    val radar = RainNowcast(5, emptyList(), List(12) { 0.0 }, startUtc = now, attribution = "Source: Météo-France, PIAF")
    assertEquals("Sec ces 12 prochaines heures.", DetailsBoard.sentence(point(hours = chances(0 to 90.0), rain = radar), now))
    assertEquals("Pluie possible (90${nb}%) jusqu'à 13${nb}h.", DetailsBoard.sentence(point(hours = chances(0 to 90.0)), now))
    assertEquals("Sec jusqu'à 13${nb}h, puis pluie possible (90${nb}%).", DetailsBoard.sentence(point(hours = chances(1 to 90.0)), now))
  }

  @Test
  fun `a likely hour hides no rain that has an amount`() {
    fun at(chances: Map<Int, Double>, rain: Map<Int, Double>) =
      point(hours = hours { rain[it] ?: 0.0 }.mapIndexed { i, x -> x.copy(rainProbabilityPct = chances[i - 1] ?: 10.0) })
    // 55 % at 17 h (index 5), then 8 mm from 18 h to 20 h: the rain is said, at its hour, on the tile and on the page.
    val before = at(mapOf(5 to 55.0), mapOf(6 to 4.0, 7 to 4.0))
    assertEquals("Prochaine pluie vers 18${nb}h", HomeBoard.nextRain(before, now, now + 3600))
    assertEquals("Sec jusqu'à 17${nb}h, puis pluie possible (55${nb}%), pluie vers 18${nb}h.", DetailsBoard.sentence(before, now))
    // Snow is said snow, and a rain that follows hours likely from now on keeps its hour too.
    val snow = before.copy(hours = before.hours.map { if ((it.rainMm ?: 0.0) > 0) it.copy(weatherCode = 73) else it })
    assertEquals("Sec jusqu'à 17${nb}h, puis pluie possible (55${nb}%), neige vers 18${nb}h.", DetailsBoard.sentence(snow, now))
    assertEquals("Pluie possible (90${nb}%), pluie vers 13${nb}h.", DetailsBoard.sentence(at(mapOf(0 to 90.0), mapOf(1 to 4.0)), now))
    // Likely from the end of the hour on: the tile keeps the rain.
    assertEquals("Prochaine pluie vers 16${nb}h", HomeBoard.nextRain(at(mapOf(1 to 60.0, 2 to 60.0, 3 to 60.0), mapOf(4 to 2.0)), now, now + 3600))
    // Likely hours right after a rain, and hours away from it.
    val after = at(mapOf(3 to 60.0, 7 to 80.0), mapOf(2 to 2.0))
    assertEquals(listOf("Sec", "Pluie", "Pluie possible", "Sec", "Pluie possible", "Sec"), DetailsBoard.chips(after, now)!!.chips.map { it.what })
  }

  @Test
  fun `a lull by quarter hour stays a lull where its hours have an amount and a high chance`() {
    // Rain by quarter hour until 14 h 15, then from 15 h 30.
    val rain = ShortTerm(15, List(20) { i -> (i !in 8..12).let { ShortStep(hour + 900 + i * 900L, 20.0, if (it) "rain" else "none", rainMm = if (it) 0.5 else 0.0) } })
    val p = point(hours = hours { 1.0 }.map { it.copy(rainProbabilityPct = 80.0) }, shortTerm = rain)
    assertEquals(DetailsBoard.Chip(false, "Accalmie", "15${nb}h${nb}30"), DetailsBoard.chips(p, now)!!.chips[1])
  }

  @Test
  fun `a short lull at a high chance stays part of the rain`() {
    // Showers by quarter hour from 12 h 15 to 16 h 15, dry from 14 h 45 to 15 h 15: 45 % in the first hour, 60 % in the second.
    val kinds = List(16) { if (it in 10..11) 0.0 to "none" else 0.5 to "rain" }
    val showers = ShortTerm(15, kinds.mapIndexed { i, (mm, k) -> ShortStep(hour + 900 + i * 900L, 20.0, k, rainMm = mm) })
    val p = point(hours = hours().mapIndexed { i, x -> x.copy(rainProbabilityPct = if (i == 3) 45.0 else if (i == 4) 60.0 else 10.0) }, shortTerm = showers)
    assertEquals("Pluie jusqu'à 16${nb}h${nb}15.", DetailsBoard.sentence(p, now))
  }

  @Test
  fun `the rain until noon in periods, light, lull and dry`() {
    // Dry, then a light rain 2 hours, dry 1 hour, rain 1 hour, then dry until tomorrow noon.
    val p = point(hours = hours { i -> when (i) { 2, 3 -> 0.5; 5 -> 2.0; else -> 0.0 } })
    val c = DetailsBoard.chips(p, now)!!
    assertEquals("La pluie d’ici demain midi", c.title)
    assertEquals(
      listOf(
        DetailsBoard.Chip(false, "Sec", "14${nb}h"),
        DetailsBoard.Chip(true, "Pluie faible", "16${nb}h"),
        DetailsBoard.Chip(false, "Accalmie", "17${nb}h"),
        DetailsBoard.Chip(true, "Pluie", "18${nb}h"),
        DetailsBoard.Chip(false, "Sec", "12${nb}h"),
      ),
      c.chips,
    )
  }

  @Test
  fun `a rain is light while its hours stay under 2 mm`() {
    fun wet(mm: Double) = DetailsBoard.chips(point(hours = hours { i -> if (i == 2) mm else 0.0 }), now)!!.chips.first { it.wet }.what
    assertEquals("Pluie faible", wet(1.9))
    assertEquals("Pluie", wet(2.0))
  }

  @Test
  fun `a dry quarter hour between two rains is part of the rain`() {
    val st = steps(10.0 to "rain", 10.0 to "rain", 10.0 to "none", 10.0 to "rain", 10.0 to "rain", 10.0 to "none", 10.0 to "none", 10.0 to "none")
    val c = DetailsBoard.chips(point(hours = hours(), shortTerm = st), now)!!
    assertEquals(listOf(DetailsBoard.Chip(true, "Pluie", "13${nb}h${nb}30"), DetailsBoard.Chip(false, "Sec", "12${nb}h")), c.chips)
    // Snow is said as snow, an unknown kind as precipitation.
    val snow = DetailsBoard.chips(point(hours = hours(), shortTerm = steps(10.0 to "snow", 10.0 to "none")), now)!!
    assertEquals("Neige", snow.chips[0].what)
    assertEquals("Précipitations", DetailsBoard.kindWord("graupel"))
  }

  // ------------------------------------------------------------------------------------------------ within the hour

  @Test
  fun `the hour to come, its bars and the hours under them`() {
    val rates = listOf(0.0, 0.0, 0.5, 1.2, 3.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    val rn = RainNowcast(15, listOf(0.0, 0.4, 0.2, 0.0), rates, startUtc = now, attribution = "Source: Météo-France, PIAF")
    val m = DetailsBoard.minutes(point(rain = rn), now)!!
    assertEquals("Dans l’heure · toutes les 5${nb}min", m.title)
    assertEquals("radar PIAF · mm/h", m.source)
    assertEquals(12, m.bars.size)
    // Now, the first rain, then one in two away from it.
    assertEquals(listOf("maint.", "", "12${nb}h${nb}30", "", "12${nb}h${nb}40", "", "12${nb}h${nb}50", "", "13${nb}h", "", "13${nb}h${nb}10", ""), m.labels.map { it.text })
    assertEquals(listOf("accent", "plain", "first"), m.labels.take(3).map { it.role })
    // A rain from the second bar: its hour would lie over « now ».
    val soon = DetailsBoard.minutes(point(rain = rn.copy(rate5mMmH = listOf(0.0, 0.5) + List(10) { 0.0 })), now)!!
    assertEquals(listOf("maint.", "", "12${nb}h${nb}30", "", "12${nb}h${nb}40"), soon.labels.take(5).map { it.text })
    assertEquals("Open-Meteo · mm/h", DetailsBoard.minutes(point(rain = rn.copy(attribution = "Open-Meteo")), now)!!.source)
    // An old copy keeps its bars, and says when it was read in place of its source; nothing without the hours after them.
    val old = DetailsBoard.minutes(point(rain = rn, hours = hours(), serverUtc = now - 3600), now)!!
    assertEquals(rates, old.bars.map { it.r })
    assertEquals("relevé de 11${nb}h${nb}20 · mm/h", old.source)
    assertNull(DetailsBoard.minutes(point(rain = rn, hours = emptyList(), serverUtc = now - 7200), now + 1800))
    assertEquals(3f, DetailsBoard.minuteBar(0.0))
    assertEquals(5f, DetailsBoard.minuteBar(0.05))
    assertEquals(9f, DetailsBoard.minuteBar(0.5))
    assertEquals(18f, DetailsBoard.minuteBar(2.0))
    assertEquals(36f, DetailsBoard.minuteBar(8.0))
    assertEquals(48f, DetailsBoard.minuteBar(20.0))
    // The levels of a heavy and a moderate rain stand where the bars of 8 and 2 mm/h end, the words of the tile's.
    assertEquals(listOf(14f, 32f), DetailsBoard.rainMarks().map { it.first })
    assertEquals(listOf("forte", "modérée"), listOf(RainRate.HEAVY, RainRate.MODERATE).map { HomeBoard.intensity(it) })
  }

  @Test
  fun `the half hour of Martinique and Guadeloupe is called a half hour, with whose radar it is`() {
    val credit = "Source: Météo-France, mosaïque radar lame d'eau; the rain of the next 30 minutes is calculated by Vigie"
    val rn = RainNowcast(15, listOf(0.0, 0.4), listOf(0.0, 0.0, 0.0, 0.6, 1.2, 3.0), startUtc = now, attribution = credit, horizonMinutes = 30)
    val m = DetailsBoard.minutes(point(rain = rn), now)!!
    assertEquals("Dans la demi-heure · toutes les 5${nb}min", m.title)
    assertEquals("radar prolongé par Vigie · mm/h", m.source)
    assertEquals(6, m.bars.size)
    assertEquals("Données$nb: Météo-France (radar prolongé par Vigie) · relayées par Vigie", DetailsBoard.credits(point(rain = rn)))
  }

  // ------------------------------------------------------------------------------------------------ by quarter hour

  @Test
  fun `the quarter hours, their gusts and peak, their rain and their hours`() {
    val st = steps(20.0 to "none", 25.0 to "none", 40.0 to "rain", 55.0 to "rain", 30.0 to "none", 20.0 to "none", 18.0 to "none", 15.0 to "none")
    val q = DetailsBoard.quarter(point(shortTerm = st), now, w)!!
    assertEquals("Jusqu’à 14${nb}h${nb}15 · par quart d’heure", q.title)
    assertEquals("", q.right) // nothing to say of the hail and the visibility under 420
    val g = q.gusts!!
    assertNull(g.yTop) // a scale of 10 to 60 km/h
    assertEquals(55.0, g.peak.v, 0.0)
    assertEquals("55 à 13${nb}h", g.peakText)
    assertEquals(13.6f, g.peak.y, 0.01f)
    assertEquals(20.6f, g.peakTop, 0.01f)
    assertFalse(g.unitOnLeft)
    assertEquals(listOf(Triple(false, 0, "sec"), Triple(true, 2, "pluie"), Triple(false, 4, "sec")), q.runs.map { Triple(it.wet, it.i0, it.text) })
    assertEquals(listOf(0 to "12${nb}h${nb}15", 3 to "13${nb}h", 7 to "14${nb}h"), q.marks)
    // Strong gusts: the line of 75 km/h; hail and visibility said when not « none ».
    val strong = st.copy(steps = st.steps.mapIndexed { i, s -> s.copy(gustKmh = if (i == 6) 72.0 else s.gustKmh) }, hailLevel = "small_hail", visibilityLevel = "none")
    val q2 = DetailsBoard.quarter(point(shortTerm = strong), now, w)!!
    // The scale goes from 10 to 80 km/h: 75 is a fourteenth of its height under the top, 80 would be on it, with no line.
    val top = q2.gusts!!.points.let { p -> p[0].y + (75.0 - p[0].v) * (p[6].y - p[0].y) / (p[6].v - p[0].v) }
    assertEquals(top, q2.gusts.yTop!!.toDouble(), 0.01)
    assertTrue(q2.gusts.unitOnLeft)
    assertEquals("grêle$nb: petite grêle", q2.right)
    // The app's line of the hail (G2): its word always, in orange when the model has hail; the visibility after it.
    assertEquals("petite grêle", q2.hail)
    assertTrue(q2.hailSeen)
    assertEquals("bonne", q2.visibility)
    assertEquals("non", DetailsBoard.quarter(point(shortTerm = st.copy(hailLevel = "none")), now, w)!!.hail)
    assertFalse(DetailsBoard.quarter(point(shortTerm = st.copy(hailLevel = "none")), now, w)!!.hailSeen)
    assertNull(q.hail)
    assertFalse(q.hailSeen)
    assertEquals("grêle$nb: non · visibilité$nb: bonne", DetailsBoard.quarter(point(shortTerm = st.copy(hailLevel = "none", visibilityLevel = "none")), now, 480f)!!.right)
    // Past steps go; one step left is not a curve.
    assertNull(DetailsBoard.quarter(point(shortTerm = steps(20.0 to "none")), now, w))
  }

  // ------------------------------------------------------------------------------------------------------- 48 hours

  @Test
  fun `the hours hour by hour, the days apart, the wind every few hours`() {
    val h = DetailsBoard.hours48(point(hours = hours { if (it == 3) 1.0 else 0.05 }), now, w)!!
    assertEquals(29, h.hours.size)
    assertEquals("29${nb}h · heure par heure", h.title)
    assertEquals("mm · chance de pluie · vent", h.legend)
    assertEquals(listOf(12 to "Sam"), h.days) // local midnight, 12 hours on
    assertEquals(3, h.windEvery)
    assertEquals(listOf("12${nb}h", "18${nb}h", "0${nb}h", "6${nb}h", "12${nb}h"), h.hourLabels.map { it.second })
    assertEquals(0.0, h.hours[0].mm, 0.0) // under 0.1 mm: dry
    assertEquals(1.0, h.hours[3].mm, 0.0)
    assertTrue(h.hours[0].day && h.hours[0].sun != null)
    assertFalse(h.hours[8].day)
    assertEquals(6, DetailsBoard.hours48(point(hours = hours()), now, 200f)!!.windEvery)
    assertNull(DetailsBoard.hours48(point(hours = hours().take(10)), now, w))
    assertEquals(0f, DetailsBoard.hour48Bar(0.0))
    assertEquals(3f, DetailsBoard.hour48Bar(0.1))
    assertEquals(22f, DetailsBoard.hour48Bar(1.0))
    assertEquals(44f, DetailsBoard.hour48Bar(5.0))
  }

  // -------------------------------------------------------------------------------------------------------- chances

  @Test
  fun `the chances by window, the rows that have something to say`() {
    val windows =
      listOf(ChanceWindow(now - 600, mapOf("rain_1mm_pct" to 90.0))) + // past: left out
        (1..15).map { i ->
          ChanceWindow(
            hour + i * 3 * 3600L,
            mapOf("rain_1mm_pct" to 10.0 * i, "gust_30kt_pct" to 5.0, "gust_50kt_pct" to 0.0, "storm_pct" to 0.0, "snow_1mm_pct" to if (i == 2) 3.0 else 0.0),
          )
        }
    val c = DetailsBoard.chances(point(probabilities = Probabilities(35, 3, windows, null)), now, w)!!
    // the title says it is the risk around, not that of the place, whose own chance is the curve of the 48 hours
    assertEquals("Risque à 25${nb}km · par 3${nb}h", c.title)
    assertEquals("fin du créneau · %", c.source)
    // Météo-France spreads them over some 25 km: at Gourette, 80 % of gusts of 56 from the ridges, over a curve at 38.
    assertEquals("Chances dans un rayon de 25${nb}km, pas pour ce lieu seul.", c.area)
    assertEquals(7, c.hours.size) // (355 − 84) / 34
    assertEquals("15${nb}h", c.hours[0])
    assertEquals(listOf("Pluie ≥${nb}1${nb}mm", "Rafales ≥${nb}56", "Orage", "Neige ≥${nb}1${nb}mm"), c.rows.map { it.label })
    assertEquals(10.0, c.rows[0].values[0]!!, 0.0)
    assertEquals(4, DetailsBoard.chances(point(probabilities = Probabilities(null, null, windows, null)), now, 200f)!!.hours.size)
    assertNull(DetailsBoard.chances(point(probabilities = Probabilities(35, 3, windows.take(1), null)), now, w))
    assertEquals(0.08f, DetailsBoard.chanceAlpha(0.0), 1e-6f)
    assertEquals(0.9f, DetailsBoard.chanceAlpha(100.0), 1e-6f)
  }

  // --------------------------------------------------------------------------------------------------- a calm place

  /** A dry place without wind: the radar, 20 quarter hours of AROME-PI and 30 hours, dry but for the hours of [rain]. */
  private fun calmPoint(rain: (Int) -> Double = { 0.0 }) =
    point(
      hours = hours(rain).map { it.copy(gustKmh = 15.0) },
      rain = RainNowcast(5, List(12) { 0.0 }, rate5mMmH = List(12) { 0.0 }, startUtc = now),
      shortTerm = ShortTerm(15, (0 until 20).map { ShortStep(hour + 900 + it * 900L, 9.0, "none") }, hailLevel = "none", visibilityLevel = "reduced"),
    ).copy(gustKmh = 12.0, storms = emptyList())

  private fun ShortTerm.with(i: Int, change: (ShortStep) -> ShortStep) = copy(steps = steps.mapIndexed { k, s -> if (k == i) change(s) else s })

  @Test
  fun `a calm place has one card, until when no rain is expected and what the wind, the hail and the sight are`() {
    LangRes.french()
    // rain in the hour that starts at 19 h at the place, more than 6 hours away; at 18 h, the whole page is back
    val c = DetailsBoard.calm(calmPoint { if (it == 7) 1.0 else 0.0 }, now)!!
    assertEquals("Pas de pluie prévue avant 19${nb}h", c.title)
    // the strongest gust until then by any source: here the 15 of the hours, over the 9 of the quarter hours and the 12 of now
    assertEquals("Jusqu’à 17${nb}h${nb}15, rafales calmes (15${nb}km/h) · grêle$nb: non · visibilité réduite", c.line)
    assertNull(DetailsBoard.calm(calmPoint { if (it == 6) 1.0 else 0.0 }, now))
    // the hour it says is that of the first change of the periods the whole page would show
    assertEquals(DetailsBoard.chips(calmPoint { if (it == 7) 1.0 else 0.0 }, now)!!.chips[0], DetailsBoard.Chip(false, "Sec", "19${nb}h"))
    assertEquals("Pas de pluie prévue avant demain 3${nb}h", DetailsBoard.calm(calmPoint { if (it == 15) 1.0 else 0.0 }, now)!!.title)
    // the end of what is known is no rain: « jusqu'à », and nothing said of the 48 hours without them
    assertEquals("Pas de pluie prévue jusqu’à demain 17${nb}h", DetailsBoard.calm(calmPoint(), now)!!.title)
    val long = calmPoint().let { p -> p.copy(hours = (-1 until 60).map { i -> p.hours[1].copy(timeUtc = hour + i * 3600L) }) }
    assertEquals("Pas de pluie prévue d’ici 48${nb}h", DetailsBoard.calm(long, now)!!.title)
    // snow is no rain: it is said to come too
    val snow = calmPoint { if (it == 8) 1.0 else 0.0 }.let { p -> p.copy(hours = p.hours.map { if ((it.rainMm ?: 0.0) > 0) it.copy(weatherCode = 73) else it }) }
    assertEquals("Ni pluie ni neige avant 20${nb}h", DetailsBoard.calm(snow, now)!!.title)
    // rain likely without an amount ends the calm too, at its hour
    val likely = calmPoint().let { p -> p.copy(hours = p.hours.map { if (it.timeUtc == hour + 9 * 3600) it.copy(rainProbabilityPct = 80.0) else it }) }
    assertEquals("Pas de pluie prévue avant 21${nb}h", DetailsBoard.calm(likely, now)!!.title)
    // an hour whose sky has snow without an amount too, and snow only likely: the title does not promise more than the hours drawn under it
    val sky = calmPoint().let { p -> p.copy(hours = p.hours.map { if (it.timeUtc == hour + 9 * 3600) it.copy(weatherCode = 73) else it }) }
    assertEquals("Ni pluie ni neige avant 21${nb}h", DetailsBoard.calm(sky, now)!!.title)
    assertEquals("Ni pluie ni neige avant 21${nb}h", DetailsBoard.calm(sky.copy(hours = sky.hours.map { if (it.weatherCode == 73) it.copy(rainProbabilityPct = 80.0) else it }), now)!!.title)
    // strong gusts further on: the card says them, as the sentence it replaces did
    val windy = calmPoint().let { p -> p.copy(hours = p.hours.map { if (it.timeUtc == hour + 9 * 3600) it.copy(gustKmh = 70.0) else it }) }
    assertEquals("Pas de pluie prévue jusqu’à demain 17${nb}h, rafales fortes vers 21${nb}h", DetailsBoard.calm(windy, now)!!.title)
    // to the end of the wind, though it is past the 12 hours
    val night = calmPoint().let { p -> p.copy(hours = p.hours.map { if (it.timeUtc in hour + 9 * 3600..hour + 14 * 3600) it.copy(gustKmh = 70.0) else it }) }
    assertEquals("Pas de pluie prévue jusqu’à demain 17${nb}h, rafales fortes de 21${nb}h à 3${nb}h", DetailsBoard.calm(night, now)!!.title)
    // a wind that is no longer light, but not strong
    val breeze = calmPoint().let { p -> p.copy(shortTerm = p.shortTerm!!.with(4) { it.copy(gustKmh = 35.0) }) }
    assertTrue(DetailsBoard.calm(breeze, now)!!.line.startsWith("Jusqu’à 17${nb}h${nb}15, rafales de 35${nb}km/h au plus · "))
    LangRes.english()
    assertEquals(
      DetailsBoard.Calm("No rain expected before 19:00", "Until 17:15, light gusts (15${nb}km/h) · hail: none · reduced visibility"),
      DetailsBoard.calm(calmPoint { if (it == 7) 1.0 else 0.0 }, now),
    )
    LangRes.french()
  }

  @Test
  fun `a rain that comes brings back the whole page, by the radar, by the quarter hours or by the hours`() {
    val calm = calmPoint()
    assertNotNull(DetailsBoard.calm(calm, now))
    // the radar sees it in 40 minutes, or over the place now
    val radar = calm.rainSoon!!
    assertNull(DetailsBoard.calm(calm.copy(rainSoon = radar.copy(rate5mMmH = List(12) { if (it >= 8) 1.2 else 0.0 })), now))
    assertNull(DetailsBoard.calm(calm.copy(rainSoon = radar.copy(wetNow = true, radarMmH = 0.6, wetNowSource = "radar", radarUtc = now - 120)), now))
    // AROME-PI has it in 4 hours, rain, drizzle or snow
    for (kind in listOf("rain", "drizzle", "snow")) assertNull(kind, DetailsBoard.calm(calm.copy(shortTerm = calm.shortTerm!!.with(16) { it.copy(precipitation = kind) }), now))
    // the hours have it, once AROME-PI is over but within 6 hours
    assertNull(DetailsBoard.calm(calm.copy(shortTerm = null, hours = hours { if (it == 5) 0.4 else 0.0 }.map { it.copy(gustKmh = 15.0) }), now))
    // likely, without an amount
    assertNull(DetailsBoard.calm(calm.copy(hours = calm.hours.map { if (it.timeUtc == hour + 3 * 3600) it.copy(rainProbabilityPct = 80.0) else it }), now))
    // it snows now, which the radar misses, or a storm is over the place in an hour that has some rain
    assertNull(DetailsBoard.calm(calm.copy(weatherCode = 73), now))
    assertNull(DetailsBoard.calm(calm.copy(weatherCode = 95, hours = calm.hours.map { if (it.timeUtc == hour) it.copy(rainMm = 0.3) else it }), now))
    // the hours have it while AROME-PI is dry over them: no « pas de pluie » above 48 hours that draw some
    assertNull(DetailsBoard.calm(calm.copy(hours = hours { if (it in 2..3) 1.5 else 0.0 }.map { it.copy(gustKmh = 15.0) }), now))
    // what the hour under way had before the radar was read is over
    assertNotNull(DetailsBoard.calm(calm.copy(hours = calm.hours.map { if (it.timeUtc == hour) it.copy(rainMm = 0.3) else it }), now))
    // the sky of an hour to come has it without an amount: drizzle, snow
    for (code in listOf(53, 73)) assertNull("$code", DetailsBoard.calm(calm.copy(hours = calm.hours.map { if (it.timeUtc == hour + 2 * 3600) it.copy(weatherCode = code) else it }), now))
    // and what then comes back has something to show
    val back = calm.copy(rainSoon = radar.copy(rate5mMmH = List(12) { if (it >= 8) 1.2 else 0.0 }))
    assertTrue(DetailsBoard.minutes(back, now)!!.bars.any { it.r > 0 })
    assertTrue(DetailsBoard.chips(back, now)!!.chips.any { it.wet })
    assertNotNull(DetailsBoard.quarter(back, now, w))
  }

  @Test
  fun `hail or lightning that comes brings back the whole page`() {
    val calm = calmPoint()
    for (level in listOf("small_hail", "hail")) {
      val p = calm.copy(shortTerm = calm.shortTerm!!.copy(hailLevel = level))
      assertNull(level, DetailsBoard.calm(p, now))
      assertTrue(DetailsBoard.quarter(p, now, w)!!.hailSeen)
    }
    assertNull(DetailsBoard.calm(calm.copy(storms = listOf(StormHour(hour + 4 * 3600, 1.0, "possible"))), now))
    // outside France, a storm is the weather code of its hour
    for (code in listOf(95, 99)) assertNull("$code", DetailsBoard.calm(calm.copy(storms = null, hours = calm.hours.map { if (it.timeUtc == hour + 2 * 3600) it.copy(weatherCode = code) else it }), now))
    // over, or further than 6 hours: not yet
    assertNotNull(DetailsBoard.calm(calm.copy(storms = listOf(StormHour(hour, 1.0, "strong"), StormHour(hour + 9 * 3600, 1.0, "strong"))), now))
  }

  @Test
  fun `a strong gust that comes brings back the whole page, by the quarter hours, by the hours or now`() {
    val calm = calmPoint()
    val steps = calm.shortTerm!!
    assertNotNull(DetailsBoard.calm(calm.copy(shortTerm = steps.with(10) { it.copy(gustKmh = 49.9) }), now))
    val blown = calm.copy(shortTerm = steps.with(10) { it.copy(gustKmh = 50.0) })
    assertNull(DetailsBoard.calm(blown, now))
    assertEquals(50.0, DetailsBoard.quarter(blown, now, w)!!.gusts!!.peak.v, 0.0)
    assertNull(DetailsBoard.calm(calm.copy(hours = calm.hours.map { if (it.timeUtc == hour + 5 * 3600) it.copy(gustKmh = 62.0) else it }), now))
    assertNull(DetailsBoard.calm(calm.copy(gustKmh = 55.0), now))
    // the last quarter hours before the 6 hours count too, past the 20 of the curve
    val far = calm.copy(shortTerm = steps.copy(steps = (0 until 24).map { ShortStep(hour + 900 + it * 900L, if (it == 23) 70.0 else 9.0, "none") }))
    assertNull(DetailsBoard.calm(far, now))
    // a wind of now or of the hours stronger than the quarter hours is the one said
    assertTrue(DetailsBoard.calm(calm.copy(gustKmh = 48.0), now)!!.line.startsWith("Jusqu’à 17${nb}h${nb}15, rafales de 48${nb}km/h au plus · "))
  }

  @Test
  fun `the line of a calm place never goes past a strong gust, nor gives the gust of an hour after its end`() {
    LangRes.french()
    // 12 h at the place, the quarter hours go to 18 h 15, a quarter of an hour past the 6 hours looked at
    val noon = calmPoint().let { it.copy(serverUtc = hour, rainSoon = it.rainSoon!!.copy(startUtc = hour), shortTerm = it.shortTerm!!.copy(steps = (0 until 24).map { i -> ShortStep(hour + 900 + i * 900L, 9.0, "none") })) }
    assertEquals("Jusqu’à 18${nb}h${nb}15, rafales calmes (15${nb}km/h) · grêle$nb: non · visibilité réduite", DetailsBoard.calm(noon, hour)!!.line)
    val last = noon.copy(shortTerm = noon.shortTerm!!.with(23) { it.copy(gustKmh = 70.0) })
    val evening = noon.copy(hours = noon.hours.map { if (it.timeUtc == hour + 6 * 3600) it.copy(gustKmh = 70.0) else it })
    assertNull("the last quarter hour", DetailsBoard.calm(last, hour))
    assertNull("the hour it is in", DetailsBoard.calm(evening, hour))
    assertNull("both", DetailsBoard.calm(evening.copy(shortTerm = last.shortTerm), hour))
    // « grêle : non » until 18 h 15 is not said over a storm of 18 h
    assertNull("a storm", DetailsBoard.calm(noon.copy(storms = listOf(StormHour(hour + 7 * 3600, 1.0, "likely"))), hour))
    // quarter hours that end at 17 h 15: a gust of 18 h, 45 km/h, is not one of « jusqu’à 17 h 15 »
    val later = calmPoint().let { p -> p.copy(hours = p.hours.map { if (it.timeUtc == hour + 6 * 3600) it.copy(gustKmh = 45.0) else it }) }
    assertEquals("Jusqu’à 17${nb}h${nb}15, rafales calmes (15${nb}km/h) · grêle$nb: non · visibilité réduite", DetailsBoard.calm(later, now)!!.line)
    // quarter hours whose last ones give no gust, past the hours read: the line stops where the gusts are known
    val short = noon.copy(shortTerm = noon.shortTerm!!.with(23) { it.copy(gustKmh = null) }, hours = noon.hours.map { if (it.timeUtc >= hour + 6 * 3600) it.copy(gustKmh = null) else it })
    assertTrue(DetailsBoard.calm(short, hour)!!.line.startsWith("Jusqu’à 18${nb}h, rafales calmes"))
  }

  @Test
  fun `a snow or a rain AROME-PI has within the hour is not hidden by a radar that is dry`() {
    val calm = calmPoint()
    for (kind in listOf("snow", "freezing", "rain")) {
      val p = calm.copy(shortTerm = calm.shortTerm!!.with(1) { it.copy(precipitation = kind) })
      assertFalse(kind, HomeBoard.rainSlots(p, now).any { it.wet })
      assertNull(kind, DetailsBoard.calm(p, now))
    }
    assertNull(DetailsBoard.calm(calm.copy(shortTerm = calm.shortTerm!!.with(1) { it.copy(rainMm = 0.4) }), now))
  }

  @Test
  fun `what is not known is never said calm`() {
    val calm = calmPoint()
    // a copy of 31 minutes, a page without network
    assertNotNull(DetailsBoard.calm(calm, now + 1700))
    assertNull(DetailsBoard.calm(calm, now + 1900))
    // no rain given from the third hour on, or none at all
    assertNull(DetailsBoard.calm(calm.copy(shortTerm = null, hours = calm.hours.map { if (it.timeUtc >= hour + 3 * 3600) it.copy(rainMm = null) else it }), now))
    assertNull(DetailsBoard.calm(calm.copy(shortTerm = null, rainSoon = null, hours = emptyList()), now))
    // no gust given for the hours to come
    val still = calm.copy(shortTerm = calm.shortTerm!!.copy(steps = calm.shortTerm!!.steps.map { it.copy(gustKmh = null) }), hours = calm.hours.map { it.copy(gustKmh = null) })
    assertNull(DetailsBoard.calm(still, now))
    // a single quarter hour with a gust, or a single hour: the 6 hours are not known
    assertNull(DetailsBoard.calm(still.copy(shortTerm = still.shortTerm!!.with(3) { it.copy(gustKmh = 9.0) }), now))
    assertNull(DetailsBoard.calm(still.copy(shortTerm = null, hours = calm.hours.map { if (it.timeUtc > hour) it.copy(gustKmh = null) else it }), now))
    // quarter hours that are all over say nothing of the hail to come
    val over = calm.copy(shortTerm = calm.shortTerm!!.copy(steps = calm.shortTerm!!.steps.map { it.copy(timeUtc = it.timeUtc - 6 * 3600) }))
    assertEquals("Jusqu’à 19${nb}h, rafales calmes (15${nb}km/h) · grêle$nb: pas de donnée", DetailsBoard.calm(over, now)!!.line)
    // without AROME-PI, the hail is said without data and the gusts are those of the hours of the next 6 hours; without a visibility, nothing of it
    assertEquals("Jusqu’à 19${nb}h, rafales calmes (15${nb}km/h) · grêle$nb: pas de donnée", DetailsBoard.calm(calm.copy(shortTerm = null), now)!!.line)
  }

  // -------------------------------------------------------------------------------------------------------- credits

  @Test
  fun `the clouds seen by Meteosat are credited in the words of EUMETSAT, where the image counted`() {
    // From the answer of the API at Nantes on 2026-12-27, the credit of Météo-France cut short.
    val image =
      "Source: Météo-France, modèles AROME et ARPEGE (https://portail-api.meteofrance.fr) | Contains modified EUMETSAT Meteosat Cloud " +
        "Mask 2026 (https://view.eumetsat.int, CC BY 4.0). The cloud cover of now and of the next hours is worked out by Vigie from " +
        "this image and the forecast"
    assertEquals(
      "Nuages$nb: «${nb}Contains modified EUMETSAT Meteosat Cloud Mask 2026$nb» (view.eumetsat.int, CC BY 4.0)",
      DetailsBoard.cloudCredit(image),
    )
    assertNull(DetailsBoard.cloudCredit("Source: Météo-France, modèles AROME et ARPEGE"))
    assertNull(DetailsBoard.cloudCredit(null))
  }

  @Test
  fun `the credits name the providers and the models`() {
    val p =
      point(
        rain = RainNowcast(15, listOf(0.0), attribution = "Source: Météo-France, PIAF | Weather data by Open-Meteo.com"),
        shortTerm = steps(20.0 to "none"),
        probabilities = Probabilities(35, 3, listOf(ChanceWindow(now + 3600, emptyMap())), "Source: Météo-France"),
        weatherAttribution = "Air quality: CAMS (Copernicus Atmosphere Monitoring Service)",
      )
    assertEquals("Données$nb: Météo-France, Open-Meteo, Copernicus (PIAF, AROME-PI, 35 scénarios PE-AROME, éclairs AROME) · relayées par Vigie", DetailsBoard.credits(p.copy(storms = listOf(StormHour(hour + 3600, 0.0, "none")))))
    assertEquals("Données$nb: Météo-France, Open-Meteo, Copernicus (PIAF, AROME-PI, 35 scénarios PE-AROME) · relayées par Vigie", DetailsBoard.credits(p))
    assertNull(DetailsBoard.credits(point()))
    // the line of the foot, folded: every provider by its name, the models once it is open
    assertEquals("Données$nb: Météo-France, Open-Meteo, Copernicus", DetailsBoard.providers(p))
    assertNull(DetailsBoard.providers(point()))
    // The run of AROME-PI, when the API gives it: the licence asks for the date of the data.
    val dated = point(shortTerm = steps(20.0 to "none").copy(runUtc = hour))
    assertEquals("(AROME-PI de ${HomeBoard.hm(hour, dated.utcOffsetS)})", DetailsBoard.credits(dated))
    assertEquals(1796126400L, brest.shortTerm?.runUtc)
  }

  // ----------------------------------------------------------------------------- since 01/12/2026 (vigie-api#166, #189, #237)

  /** AROME-PI by quarter hour from 11 h 15 UTC with the amounts: (gust, precipitation, mm). */
  private fun amounts(vararg s: Triple<Double?, String, Double?>) = ShortTerm(15, s.mapIndexed { i, (g, p, mm) -> ShortStep(hour + 900 + i * 900L, g, p, mm) })

  /** A real answer of the public API: Brest on 01/12/2026 at 14 h at the place, trimmed. */
  private val brest by lazy { VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText()) }

  @Test
  fun `with the amounts, a bar per quarter hour and the amount of each rain over them`() {
    val st =
      amounts(
        Triple(20.0, "none", 0.0), Triple(25.0, "none", 0.0), Triple(40.0, "rain", 0.4), Triple(55.0, "rain", 1.2),
        Triple(30.0, "none", 0.0), Triple(20.0, "none", 0.0), Triple(18.0, "snow", 0.3), Triple(15.0, "none", 0.1),
      )
    val q = DetailsBoard.quarter(point(shortTerm = st), now, w)!!
    // The curve leaves the amounts room under it: down to 44, on 34 px.
    val g = q.gusts!!
    assertEquals(44f, g.base, 0f)
    assertEquals(11.4f, g.peak.y, 0.01f)
    assertTrue(q.runs.isEmpty())
    assertEquals(8, q.bars.size)
    val cw = w / 8
    // A dry quarter hour: 2 px, hollow; a wet one: 3 + its root up to 2 mm, coloured by its rate (mm in 15 min × 4).
    assertEquals(2f, q.bars[0].height, 0f)
    assertNull(q.bars[0].rate)
    assertEquals(8.8f, q.bars[2].height, 0f)
    assertEquals(1.6, q.bars[2].rate!!, 1e-9)
    assertEquals(2 * cw + 1.5f, q.bars[2].left, 0.001f)
    assertEquals(cw - 3, q.bars[2].width, 0.001f)
    assertEquals(74f - 8.8f, q.bars[2].top, 0.001f)
    assertEquals(13.1f, q.bars[3].height, 0f)
    assertEquals(4.8, q.bars[3].rate!!, 1e-9)
    // 0.1 mm while the model says « none »: it rains by the one rule of the card (0,05 mm at least), so it joins the snow before it.
    assertEquals(5.9f, q.bars[7].height, 0f)
    assertEquals(0.4, q.bars[7].rate!!, 1e-9)
    assertEquals(listOf(2 * cw + 1.5f to "1,6 mm", 6 * cw + 1.5f to "neige · 0,4 mm"), q.amounts.map { it.x to it.text })
    // Two rains too close: the second amount is left out, never written over the first.
    val close = amounts(*Array(20) { i -> Triple(20.0, if (i == 2 || i == 4) "rain" else "none", if (i == 2 || i == 4) 0.4 else 0.0) })
    assertEquals(listOf("0,4 mm"), DetailsBoard.quarter(point(shortTerm = close), now, w)!!.amounts.map { it.text })
    // Without the amounts (an older API or run): the periods, as before.
    assertTrue(DetailsBoard.quarter(point(shortTerm = steps(20.0 to "none", 30.0 to "rain")), now, w)!!.bars.isEmpty())
  }

  @Test
  fun `the sky by level over the 48 hours, and the lightning of AROME under it`() {
    val sky = hours().map { it.copy(cloudHighPct = 100.0, cloudMidPct = 50.0, cloudLowPct = null) }
    val h = DetailsBoard.hours48(point(hours = sky), now, w)!!
    assertEquals("ciel · mm · vent", h.legend)
    val rows = h.sky!!
    assertEquals(3, rows.size) // high, middle, low
    assertEquals(0.86f, rows[0][0], 1e-6f)
    assertEquals(0.46f, rows[1][0], 1e-6f)
    assertEquals(0.06f, rows[2][0], 1e-6f) // unknown: a clear cell
    assertNull(h.bolts) // no `storms` in the answer
    // AROME's hours end at `to_utc`: the hour under way strong, the one of 13 h UTC likely, a past one left out.
    val storms = listOf(StormHour(hour, 9.0, "strong"), StormHour(hour + 3600, 6.0, "strong"), StormHour(hour + 3 * 3600, 2.0, "likely"))
    val withBolts = DetailsBoard.hours48(point(hours = sky).copy(storms = storms), now, w)!!
    assertEquals(listOf(3, 0, 2, 0), withBolts.bolts!!.take(4))
    // Without the clouds by level, no sky and no bolts, the legend of before.
    val plain = DetailsBoard.hours48(point(hours = hours()).copy(storms = storms), now, w)!!
    assertNull(plain.sky)
    assertNull(plain.bolts)
    assertEquals("mm · chance de pluie · vent", plain.legend)
  }

  @Test
  fun `the hours of sunshine of the days, golden for a day of sun`() {
    val sun = DetailsBoard.sunDays(brest, brest.serverUtc, w)!!
    assertEquals(listOf("Auj.", "Mer", "Jeu", "Ven", "Sam", "Dim", "Lun"), sun.map { it.name })
    assertEquals(listOf(true, false, false, false, false, false, false), sun.map { it.today })
    assertEquals(listOf("0 h", "0 h", "1 h", "0 h", "8 h", "7 h", "8 h"), sun.map { it.text })
    // 8 hours of a day of about 8 h 40 of daylight in December: golden; 1.3 hours: grey.
    assertEquals(listOf(0, 0, 0, 0, 2, 2, 2), sun.map { it.tone })
    // Half an hour: « 30 min », « 0,5 h » in a column under 52 px.
    val half = brest.copy(days = brest.days.take(2).map { it.copy(sunshineH = 0.5) })
    assertEquals("30 min", DetailsBoard.sunDays(half, brest.serverUtc, w)!![0].text)
    assertEquals("0,5 h", DetailsBoard.sunDays(half, brest.serverUtc, 100f)!![0].text)
    assertNull(DetailsBoard.sunDays(brest.copy(days = brest.days.take(1)), brest.serverUtc, w))
  }

  @Test
  fun `a real answer with the amounts, the clouds by level and the lightning`() {
    val q = DetailsBoard.quarter(brest, brest.serverUtc, w)!!
    assertEquals(20, q.bars.size)
    assertTrue(q.amounts.isEmpty()) // a dry evening
    val h = DetailsBoard.hours48(brest, brest.serverUtc, w)!!
    assertEquals("ciel · mm · vent", h.legend)
    assertEquals(48, h.sky!![0].size)
    assertTrue(h.bolts!!.all { it == 0 }) // `storms` served, no lightning
  }

  @Test
  fun `a wide page has the card's two columns`() {
    assertFalse(DetailsBoard.wide(355f)) // a Pixel 6 Pro upright
    assertFalse(DetailsBoard.wide(595f))
    assertTrue(DetailsBoard.wide(596f)) // a card of 640 px
    assertEquals(403f, DetailsBoard.half(835f), 0f)
    val windows = (1..8).map { ChanceWindow(hour + it * 3 * 3600L, mapOf("rain_1mm_pct" to 10.0, "gust_30kt_pct" to 0.0, "storm_pct" to 0.0)) }
    val c = DetailsBoard.chances(point(probabilities = Probabilities(35, 3, windows, null)), now, 403f, wide = true)!!
    assertEquals(104f, c.labelWidth, 0f)
    assertEquals(8, c.hours.size)
  }

  @Test
  fun the_sentence_starts_with_the_first_step_of_arome_pi_without_a_nowcast() {
    val p = brest.copy(rainSoon = null)
    val first = p.shortTerm!!.steps.first { it.precipitation != null }.timeUtc
    // The API gives the quarter hour under way: it starts before the answer.
    assertTrue(first <= p.serverUtc)
    assertNotNull(DetailsBoard.sentence(p, p.serverUtc))
    assertNotNull(DetailsBoard.sentence(p, first - 59)) // the clock of the screen moves by the minute
    // Known only from later on: nothing is said of the time before it.
    assertNull(DetailsBoard.sentence(p, first - 61))
  }
}

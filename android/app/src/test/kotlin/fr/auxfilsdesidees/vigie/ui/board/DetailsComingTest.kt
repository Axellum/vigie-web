package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.data.StormHour
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The Détails of a place that is not calm: its one card and its one drawing. Friday 27/11/2026, 12 h 20 at the place (UTC+1). */
class DetailsComingTest {
  private val nb = '\u00A0'
  private val hour = 1_795_737_600L + 11 * 3600
  private val now = hour + 20 * 60
  private val w = 384f
  private val kmh = "$nb" + "km/\u2060h"

  @Before fun french() = LangRes.french()

  @After fun back() = LangRes.french()

  private fun hours(gust: (Int) -> Double? = { 30.0 }, rain: (Int) -> Double = { 0.0 }) =
    (0 until 30).map { i -> HourWeather(hour + i * 3600L, 12.0, rain(i), 20.0, gust(i), 270.0, 3, i in 0..5, rainProbabilityPct = 10.0) }

  /** Twenty quarter hours from 12 h 15 at the place: [mm] of each, 40 km/h of gusts. */
  private fun quarters(hail: String? = "none", kind: (Int) -> String = { "rain" }, mm: (Int) -> Double) =
    ShortTerm(15, (0 until 20).map { i -> ShortStep(hour + 900 + i * 900L, 40.0, if (mm(i) > 0) kind(i) else "none", mm(i)) }, hailLevel = hail, visibilityLevel = "none")

  private fun radar(rates: (Int) -> Double) =
    RainNowcast(5, List(12) { rates(it) / 12 }, rate5mMmH = List(12, rates), startUtc = now, attribution = "Météo-France PIAF")

  private fun point(rain: RainNowcast? = radar { 0.0 }, short: ShortTerm? = quarters { 0.0 }, hours: List<HourWeather> = hours(), gust: Double? = 20.0, storms: List<StormHour> = emptyList(), read: Long = now) =
    PointNow(read, 3600, "Météo-France (AROME)", null, 12.0, 10.0, 20.0, gust, 270.0, 0.0, 3, emptyList(), hours, rain, lat = 44.84, lon = -0.58, shortTerm = short, storms = storms)

  /** It rains now and until 14 h, 1,2 mm of it by the quarter hours. */
  private val wet = point(radar { 3.0 }, quarters { if (it < 7) 0.6 else 0.0 })

  @Test
  fun `one card says the rain, how strong and until when, then the strongest gust and its hour`() {
    val c = DetailsBoard.coming(wet.copy(hours = hours(gust = { if (it == 6) 78.0 else 30.0 })), now)!!
    assertEquals("Il pleut", c.title)
    assertEquals(2, c.lines.size)
    assertTrue(c.lines[0], c.lines[0].startsWith("Modérée") && c.lines[0].endsWith("jusqu’à 14${nb}h"))
    assertEquals("Rafales de 78$nb" + "km/\u2060h vers 18${nb}h", c.lines[1])
    assertTrue(c.warn.isEmpty())
  }

  @Test
  fun `the end is said once, with the amount or alone, and not at all where it is not known`() {
    for (p in listOf(wet, wet.copy(shortTerm = null, hours = hours(rain = { if (it < 3) 1.0 else 0.0 })))) {
      val line = DetailsBoard.coming(p, now)!!.lines[0]
      assertEquals(line, 1, Regex("jusqu’à").findAll(line).count())
    }
    // It rains to the end of what is known.
    val on = wet.copy(shortTerm = null, hours = hours(rain = { 1.0 }).take(4))
    assertTrue(DetailsBoard.coming(on, now)!!.lines.none { "jusqu’à" in it })
    // A few drops possible have no end.
    val drops = wet.copy(rainSoon = radar { if (it == 6) 0.3 else 0.0 }, shortTerm = quarters { 0.0 })
    val c = DetailsBoard.coming(drops, now)!!
    assertTrue(c.title, c.title.startsWith("Quelques gouttes"))
    assertTrue(c.lines.none { "jusqu’à" in it })
  }

  @Test
  fun `a storm is never hidden by the rain before it`() {
    // Over the place now: the storm first, the rain on a line.
    val now1 = DetailsBoard.coming(wet.copy(storms = listOf(StormHour(hour + 3600, 4.0, "likely"))), now)!!
    assertTrue(now1.title, now1.title.startsWith("Orage probable jusqu’à"))
    assertTrue(now1.lines.any { it.startsWith("Il pleut · ") })
    // In four hours, while it rains: the rain first, the storm on a line.
    val later = DetailsBoard.coming(wet.copy(storms = listOf(StormHour(hour + 5 * 3600, 4.0, "possible"))), now)!!
    assertEquals("Il pleut", later.title)
    assertTrue(later.lines.toString(), "Orage possible de 16${nb}h${nb}00 à 17${nb}h${nb}00" in later.lines || later.lines.any { it.startsWith("Orage possible de 16${nb}h") })
  }

  @Test
  fun `the hail and the freezing rain are said apart, whichever source has them`() {
    assertEquals(listOf("Petite grêle possible"), DetailsBoard.coming(wet.copy(shortTerm = quarters("small_hail") { 0.6 }), now)!!.warn)
    assertEquals(listOf("Grêle possible"), DetailsBoard.coming(wet.copy(shortTerm = quarters("hail") { 0.6 }), now)!!.warn)
    assertEquals(listOf("Grêle possible"), DetailsBoard.coming(wet.copy(shortTerm = quarters(null, { if (it == 9) "hail" else "rain" }) { 0.6 }), now)!!.warn)
    val ice = DetailsBoard.coming(wet.copy(shortTerm = quarters(kind = { if (it >= 12) "freezing" else "rain" }) { 0.6 }), now)!!
    assertEquals(listOf("Pluie verglaçante possible vers 15${nb}h${nb}15"), ice.warn)
    val far = DetailsBoard.coming(wet.copy(hours = hours(rain = { if (it == 9) 1.0 else 0.0 }).map { if (it.timeUtc == hour + 9 * 3600) it.copy(weatherCode = 66) else it }), now)!!
    assertEquals(listOf("Pluie verglaçante possible vers 21${nb}h"), far.warn)
    // Quarter hours all over: their hail is that of before.
    assertTrue(DetailsBoard.coming(wet.copy(shortTerm = quarters("hail") { 0.6 }.let { s -> s.copy(steps = s.steps.map { it.copy(timeUtc = it.timeUtc - 86_400) }) }), now)!!.warn.isEmpty())
  }

  @Test
  fun `a strong gust alone has its card too, now or later, and none is said where none is known`() {
    val blown = DetailsBoard.coming(point(gust = 71.0), now)!!
    assertEquals("Rafales de 71$kmh maintenant", blown.title)
    assertTrue(blown.lines.toString(), blown.lines[0].startsWith("Pas de pluie dans l’heure"))
    val still = point(gust = null, hours = hours(gust = { null }), short = quarters { 0.6 }.let { s -> s.copy(steps = s.steps.map { it.copy(gustKmh = null) }) })
    assertTrue(DetailsBoard.coming(still, now)!!.lines.none { "afales" in it })
  }

  @Test
  fun `without a radar the sentence of the hours is the title, and an old copy says when it was read`() {
    val none = DetailsBoard.coming(point(rain = null, short = null, hours = hours(rain = { if (it < 2) 1.0 else 0.0 })), now)!!
    assertTrue(none.title, none.title.startsWith("Pluie") && !none.title.endsWith("."))
    val old = wet.copy(serverUtc = now - 3 * 3600)
    val c = DetailsBoard.coming(old, now)!!
    assertEquals("Pluie prévue", c.title)
    assertTrue(c.toString(), c.lines[0].startsWith("Relevé de 9${nb}h${nb}20"))
    assertNull(DetailsBoard.near(old, now, w)!!.radarTo)
    assertEquals("relevé de 9${nb}h${nb}20", DetailsBoard.near(old, now, w)!!.source)
    assertNull(DetailsBoard.coming(point(rain = null, short = null, hours = emptyList(), gust = null), now))
  }

  @Test
  fun `one drawing has the radar, then the quarter hours, side by side and never over each other`() {
    val n = DetailsBoard.near(wet, now, w)!!
    assertEquals("radar jusqu’à 13${nb}h${nb}20, puis prévision", n.source)
    // An hour of radar from 12 h 20, in quarter hours from 12 h 15: it ends a third into the fifth.
    val cw = w / 20
    assertEquals(4.333f * cw, n.radarTo!!, 0.01f)
    assertEquals(12 + 16, n.bars.size)
    n.bars.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", a.left + a.width <= b.left) }
    assertTrue(n.bars.all { it.left >= 0f && it.left + it.width <= w && it.width >= 1f })
    assertEquals(3.0, n.bars[0].rate, 1e-9)
    // 0,6 mm in a quarter hour: 2,4 mm/h, by the same height as the radar's; until 14 h.
    assertEquals(2.4, n.bars[12].rate, 1e-9)
    assertTrue(n.bars[14].wet)
    assertTrue(!n.bars[15].wet)
    // The amount of the rain under way is in the card, that of the next one is over its bars.
    assertTrue(n.amounts.isEmpty())
    val two = DetailsBoard.near(wet.copy(shortTerm = quarters { if (it < 7 || it in 12..14) 0.6 else 0.0 }), now, w)!!
    assertEquals(listOf("1,8 mm"), two.amounts.map { it.text })
  }

  @Test
  fun `a quarter hour missing in the answer shifts nothing in the drawing`() {
    val holed = wet.shortTerm!!.let { s -> s.copy(steps = s.steps.filterIndexed { i, _ -> i != 8 }) }
    val n = DetailsBoard.near(wet.copy(shortTerm = holed), now, w)!!
    val g = n.quarter.gusts!!
    val cw = w / 19
    assertEquals(g.points.last().x, n.bars.last().left + n.bars.last().width / 2, 0.01f)
    assertEquals(18 * cw + 1.5f, n.bars.last().left, 0.01f)
    n.bars.zipWithNext().forEach { (a, b) -> assertTrue("$a $b", a.left + a.width <= b.left) }
  }

  @Test
  fun `no radar is told where there is none, and no drawing where the amounts are not given`() {
    val none = DetailsBoard.near(wet.copy(rainSoon = null), now, w)!!
    assertNull(none.radarTo)
    assertEquals("", none.source)
    assertEquals(20, none.bars.size)
    val model = DetailsBoard.near(wet.copy(rainSoon = radar { 3.0 }.copy(attribution = "Open-Meteo")), now, w)!!
    assertNull(model.radarTo)
    assertEquals("", model.source)
    assertNull(DetailsBoard.near(wet.copy(shortTerm = quarters { 0.6 }.let { s -> s.copy(steps = s.steps.map { it.copy(rainMm = null) }) }), now, w))
    assertNull(DetailsBoard.near(wet.copy(shortTerm = null), now, w))
  }

  @Test
  fun `the strongest gust of either source is said, and is now only where it is the wind of now`() {
    fun gusts(p: PointNow) = DetailsBoard.coming(p, now)!!.let { listOf(it.title) + it.lines }.single { "afales" in it }
    // The hours have a strong gust within the quarter hours, which have 40: it is what keeps the place from being calm.
    assertEquals("Rafales de 85$kmh vers 15${nb}h", gusts(wet.copy(hours = hours(gust = { if (it == 3) 85.0 else 20.0 }))))
    assertEquals("Rafales de 60$kmh vers 15${nb}h", gusts(point(hours = hours(gust = { if (it == 3) 60.0 else 20.0 }))))
    // A few km/h more than the curve of the quarter hours, just under the card: one gust, theirs. An hour later, it is the same wind that lasts.
    fun close(at: Int) = wet.copy(hours = hours(gust = { if (it == at) 62.0 else 20.0 }), shortTerm = wet.shortTerm!!.let { st -> st.copy(steps = st.steps.mapIndexed { i, x -> if (i == 8) x.copy(gustKmh = 58.0) else x }) })
    assertEquals("Rafales de 58$kmh vers 14${nb}h${nb}15", gusts(close(2)))
    assertEquals("Rafales fortes de 14${nb}h${nb}15 à 16${nb}h · 62$kmh${nb}vers${nb}15${nb}h", gusts(close(3)))
    // 20 now, 40 forecast for the quarter hour under way: nobody measured the 40.
    assertEquals("Rafales de 40$kmh prévues", gusts(wet.copy(hours = hours(gust = { 20.0 }))))
    assertEquals("Rafales de 45$kmh maintenant", gusts(wet.copy(gustKmh = 45.0)))
    // An old copy knows no wind of now.
    assertTrue(gusts(wet.copy(gustKmh = 70.0, serverUtc = now - 7200)).let { "maintenant" !in it && "70" !in it })
  }

  @Test
  fun `a snow or a drizzle the radar misses is never no rain`() {
    val snow = DetailsBoard.coming(point(gust = 71.0).copy(weatherCode = 73), now)!!
    assertEquals("Neige", snow.title)
    assertTrue(snow.toString(), snow.lines.none { "Pas de pluie" in it || "Sec " in it })
    assertTrue(DetailsBoard.coming(point(gust = 71.0).copy(weatherCode = 53), now)!!.title.startsWith("Bruine"))
    // A shower that comes after it is still said.
    val then = DetailsBoard.coming(point(short = quarters { if (it in 12..14) 0.6 else 0.0 }).copy(weatherCode = 73), now)!!
    assertEquals("Neige", then.title)
    assertEquals("Pluie à 15${nb}h${nb}15 · 1,8${nb}mm jusqu’à 16${nb}h", then.lines[0])
  }

  @Test
  fun `a rain has one end, that of the radar first, and an amount only when it ends with it`() {
    // The radar rains its whole hour, the quarter hours until 13 h.
    val longer = DetailsBoard.coming(point(radar { 3.0 }, quarters { if (it < 3) 0.6 else 0.0 }), now)!!
    assertEquals("Modérée jusqu’à 13${nb}h${nb}20", longer.lines[0])
    // The radar is dry in ten minutes, the quarter hours rain until 14 h 30.
    val p = point(radar { if (it < 2) 3.0 else 0.0 }, quarters { if (it < 9) 0.6 else 0.0 })
    assertEquals("Modérée jusqu’à 12${nb}h${nb}30", DetailsBoard.coming(p, now)!!.lines[0])
    // Over the bars, the amount of the quarter hours past the radar alone: 13 h 20 to 14 h 30, two thirds of the first and four more.
    assertEquals(listOf("2,8 mm"), DetailsBoard.near(p, now, w)!!.amounts.map { it.text })
    // Twelve hours of it.
    val on = wet.copy(shortTerm = null, hours = hours(rain = { 1.0 }))
    assertEquals("Modérée ces 12 prochaines heures", DetailsBoard.coming(on, now)!!.lines[0])
  }

  @Test
  fun `a rain announced never ends before it starts`() {
    // A few drops in five minutes, the rain in forty-five.
    val c = DetailsBoard.coming(point(radar { if (it == 1) 0.3 else if (it >= 9) 3.0 else 0.0 }, quarters { if (it in 3..6) 0.6 else 0.0 }), now)!!
    assertEquals("Pluie dans environ 45${nb}min", c.title)
    assertTrue(c.lines[0], c.lines[0].startsWith("Probable de") && c.lines[0].endsWith("jusqu’à 14${nb}h"))
  }

  @Test
  fun `no amount stands over dry bars`() {
    // The radar is dry for its hour, the quarter hours rain in it only: nothing past it.
    val dry = DetailsBoard.near(point(short = quarters { if (it < 3) 0.3 else 0.0 }), now, w)!!
    assertTrue(dry.bars.none { it.wet })
    assertTrue(dry.amounts.toString(), dry.amounts.isEmpty())
    // Over its first bar, past the radar.
    val n = DetailsBoard.near(point(radar { if (it < 3) 3.0 else 0.0 }, quarters { if (it < 9) 0.6 else 0.0 }), now, w)!!
    assertEquals(n.radarTo!! + 1.5f, n.amounts.single().x, 0.01f)
  }

  @Test
  fun `a short rain announced has no end before the time it may start by`() {
    val c = DetailsBoard.coming(point(radar { if (it in 9..10) 3.0 else 0.0 }), now)!!
    assertTrue(c.title, c.title.startsWith("Pluie dans environ"))
    assertTrue(c.lines[0], c.lines[0].startsWith("Probable de") && "jusqu" !in c.lines[0])
  }

  @Test
  fun `a rain only likely that leads to the one announced says when it may start, not until when`() {
    // The radar is dry to 13 h 20, the quarter hours rain from 14 h; 61 % between the two.
    val p = point(short = quarters { if (it in 7..10) 0.2 else 0.0 }, hours = hours().map { if (it.timeUtc == hour + 3600) it.copy(rainProbabilityPct = 61.0) else it }).copy(weatherCode = 51)
    val lines = DetailsBoard.coming(p, now)!!.lines
    assertEquals(lines.toString(), "Pluie possible (61$nb%) dès 13${nb}h${nb}20", lines.singleOrNull { "possible" in it })
  }

  @Test
  fun `the hail under the drawing is not named twice`() {
    fun word(level: String) = DetailsBoard.near(wet.copy(shortTerm = quarters(level) { if (it < 7) 0.6 else 0.0 }), now, w)!!.quarter.hail
    assertEquals(listOf("possible", "petite, possible", "non"), listOf("hail", "small_hail", "none").map(::word))
  }

  @Test
  fun `strong gusts that last say from when to when, then the strongest one`() {
    // From 14 h to 23 h, 84 km/h at 18 h: « vers 18 h » alone would read as a single gust.
    val long = hours(gust = { if (it == 6) 84.0 else if (it in 2..10) 60.0 else 30.0 })
    val rain = DetailsBoard.coming(wet.copy(hours = long), now)!!
    assertEquals("Rafales fortes de 14${nb}h à 23${nb}h · 84$kmh${nb}vers${nb}18${nb}h", rain.lines.last())
    // Alone, they are the title, and the strongest one the line under it.
    val dry = DetailsBoard.coming(point(hours = long), now)!!
    assertEquals("Rafales fortes de 14${nb}h à 23${nb}h", dry.title)
    assertEquals("Au plus fort$nb: 84$kmh vers 18${nb}h", dry.lines.last())
    // The wind of now, which the hours do not have, starts it.
    val blows = DetailsBoard.coming(point(gust = 95.0, hours = long), now)!!
    assertEquals("Rafales fortes jusqu'à 23${nb}h", blows.title)
    assertEquals("Au plus fort$nb: 95$kmh maintenant", blows.lines.last())
    // And those of the quarter hours, drawn just under the card: a lull after them.
    val early = quarters { 0.0 }.let { s -> s.copy(steps = s.steps.map { it.copy(gustKmh = if (it.timeUtc < hour + 3 * 3600) 60.0 else 30.0) }) }
    val two = DetailsBoard.coming(point(short = early, hours = hours(gust = { if (it in 8..10) 70.0 else 20.0 })), now)!!
    assertEquals("Rafales fortes par moments jusqu'à 23${nb}h", two.title)
    assertEquals("Au plus fort$nb: 70$kmh vers 20${nb}h", two.lines.last())
  }

  @Test
  fun `the strongest gust of a span is that of the hours it is made of, and a gust to come does not blow yet`() {
    fun with(quarter: Map<Int, Double>, gust: (Int) -> Double) =
      DetailsBoard.coming(point(short = quarters { 0.0 }.let { s -> s.copy(steps = s.steps.mapIndexed { i, x -> x.copy(gustKmh = quarter[i] ?: 30.0) }) }, hours = hours(gust = gust)), now)!!
    fun said(c: DetailsBoard.Coming) = listOf(c.title, c.lines.last())
    // 58 km/h at 14 h 15 by the quarter hours, 62 at 15 h by the hours, strong to 17 h: never « 58 » for the strongest.
    assertEquals(listOf("Rafales fortes de 14${nb}h${nb}15 à 17${nb}h", "Au plus fort$nb: 62$kmh vers 15${nb}h"), said(with(mapOf(8 to 58.0)) { if (it == 3) 62.0 else if (it == 4) 60.0 else 20.0 }))
    // The quarter hours start it or end it at their own time, with their strongest gust.
    val two = { i: Int -> if (i in 3..4) 62.0 else 20.0 }
    assertEquals(listOf("Rafales fortes de 14${nb}h${nb}45 à 17${nb}h", "Au plus fort$nb: 70$kmh vers 14${nb}h${nb}45"), said(with(mapOf(10 to 70.0), two)))
    assertEquals(listOf("Rafales fortes de 15${nb}h à 17${nb}h${nb}15", "Au plus fort$nb: 75$kmh vers 17${nb}h"), said(with(mapOf(19 to 75.0), two)))
    // Half an hour of it, from 12 h 45: neither « jusqu'à 14 h », as if it blew now, nor the whole hour.
    assertEquals("Rafales de 52$kmh vers 12${nb}h${nb}45", with(mapOf(2 to 52.0, 3 to 52.0)) { 30.0 }.title)
    // The wind measured in the last minutes of the hour gives no end of its own, « jusqu'à 13 h 07 ».
    val late = hour + 52 * 60
    val calm = point(short = null, hours = hours(gust = { if (it == 0) 62.0 else 20.0 }), gust = 55.0, read = late)
    assertEquals("Rafales fortes jusqu'à 13${nb}h", DetailsBoard.coming(calm.copy(rainSoon = calm.rainSoon!!.copy(startUtc = late)), late)!!.title)
    // A gust alone hides nothing of the storm of the night after it.
    val night = with(mapOf(1 to 52.0)) { if (it == 10) 84.0 else if (it == 17) 110.0 else if (it in 8..21) 60.0 else 20.0 }
    assertEquals(listOf("Rafales fortes entre 12${nb}h${nb}30 et demain 10${nb}h", "Au plus fort$nb: 110$kmh demain vers 5${nb}h"), said(night))
  }

  @Test
  fun `whatever the wind, the card gives its strongest gust`() {
    val random = java.util.Random(31)
    repeat(2000) {
      // Winds that rise and fall, by two sources that do not agree.
      fun wave(): (Int) -> Double { val base = random.nextInt(40); val top = random.nextInt(80); val at = random.nextInt(24); val wide = 1 + random.nextInt(8); return { i -> (base + maxOf(0, top - top * kotlin.math.abs(i - at) / wide)).toDouble() } }
      val byHour = wave()
      val byQuarter = wave()
      val measured = random.nextInt(90).toDouble()
      val p = point(short = quarters { 0.0 }.let { s -> s.copy(steps = s.steps.mapIndexed { i, x -> x.copy(gustKmh = byQuarter(i)) }) }, hours = hours(gust = byHour), gust = measured)
      val c = DetailsBoard.coming(p, now)
      val all = listOf(measured) + (0 until 20).map(byQuarter) + (0..11).map(byHour)
      if (all.max() >= 50) {
        val said = (listOf(c!!.title) + c.lines).filter { "afales" in it || "plus fort" in it }
        val figure = said.firstNotNullOf { Regex("(\\d+)${nb}km").find(it) }.groupValues[1].toDouble()
        // Two figures for the same hour, a few km/h apart: that of the curve under the card.
        assertTrue("$said $all", if (said.any { "fortes" in it }) figure >= all.max() else figure > all.max() - 10)
      }
    }
  }

  @Test
  fun `a wind that lasts past the 12 hours has its strongest gust, even the day after`() {
    // From 15 h to 8 h the day after: 84 km/h at 18 h, 110 at 3 h.
    val storm = hours(gust = { if (it == 6) 84.0 else if (it == 15) 110.0 else if (it in 3..19) 60.0 else 30.0 })
    val c = DetailsBoard.coming(point(hours = storm), now)!!
    assertEquals("Rafales fortes de 15${nb}h à demain 8${nb}h", c.title)
    assertEquals("Au plus fort$nb: 110$kmh demain vers 3${nb}h", c.lines.last())
    // Forecast for the hour under way, stronger than the wind measured: no hour to say.
    val on = DetailsBoard.coming(point(hours = hours(gust = { if (it == 0) 70.0 else if (it < 4) 60.0 else 30.0 }), short = null), now)!!
    assertEquals("Au plus fort$nb: 70$kmh", on.lines.last())
  }

  @Test
  fun `a storm that ends the day after says so, but in the night`() {
    fun head(from: Int, to: Int) = HomeBoard.stormHead(wet, now, 2, hour + from * 3600L, hour + to * 3600L)
    assertEquals("Orage probable de 14${nb}h à demain 14${nb}h", head(2, 26))
    assertEquals("Orage probable de 20${nb}h à 2${nb}h", head(8, 14))
    assertEquals("Orage probable demain de 14${nb}h à 16${nb}h", head(26, 28))
  }

  @Test
  fun `the shower the card announces has one amount, that of the card`() {
    // The radar is dry to 13 h 20, in the middle of a quarter hour; the quarter hours rain from 13 h 15 to 14 h 15.
    val p = point(short = quarters { if (it in 4..7) 0.6 else 0.0 })
    val c = DetailsBoard.coming(p, now)!!
    assertTrue(c.toString(), (listOf(c.title) + c.lines).any { "2,4${nb}mm" in it })
    assertEquals(emptyList<String>(), DetailsBoard.near(p, now, w)!!.amounts.map { it.text })
  }

  @Test
  fun `the wind of now hides no stronger gust to come`() {
    val p = point(gust = 55.0, short = quarters { 0.0 }.let { s -> s.copy(steps = s.steps.map { it.copy(gustKmh = 30.0) }) }, hours = hours(gust = { if (it == 3) 62.0 else 20.0 }))
    val c = DetailsBoard.coming(p, now)!!
    assertEquals("Rafales fortes par moments jusqu'à 16${nb}h", c.title)
    assertEquals("Au plus fort$nb: 62$kmh vers 15${nb}h", c.lines.last())
  }

  @Test
  fun `two storms of the weather codes are not one, and a kind without a word is not said`() {
    val codes = wet.copy(hours = hours().map { if (it.timeUtc == hour + 5 * 3600 || it.timeUtc == hour + 22 * 3600) it.copy(weatherCode = 95) else it })
    assertTrue(DetailsBoard.coming(codes, now)!!.lines.any { it == "Orage probable de 17${nb}h à 18${nb}h" })
    val unknown = DetailsBoard.coming(wet.copy(shortTerm = quarters(kind = { "unknown" }) { if (it < 7) 0.6 else 0.0 }), now)!!
    assertTrue(unknown.lines[0], unknown.lines[0].startsWith("Modérée"))
    // A shower without an amount after a snow the radar misses: no point left alone.
    val then = DetailsBoard.coming(point(short = quarters { 0.0 }.let { s -> s.copy(steps = s.steps.mapIndexed { i, x -> if (i in 12..14) x.copy(precipitation = "rain") else x }) }).copy(weatherCode = 73), now)!!
    assertEquals("Pluie à 15${nb}h${nb}15", then.lines[0])
  }

  @Test
  fun `a heavy rain after the one under way keeps its amount in the drawing`() {
    val p = point(radar { if (it < 6) 1.0 else 0.0 }, quarters { if (it < 2) 0.3 else if (it in 6..14) 1.0 else 0.0 })
    val c = DetailsBoard.coming(p, now)!!
    assertTrue(c.toString(), c.lines[0].startsWith("Faible"))
    assertTrue(DetailsBoard.near(p, now, w)!!.amounts.any { it.text == "9,0 mm" || it.text == "9 mm" })
  }

  @Test
  fun `a rain only likely is said with its chance`() {
    fun chances(from: Int, pct: Double = 77.0, rain: (Int) -> Double = { 0.0 }) = hours(rain = rain).mapIndexed { i, h -> if (i in from..from + 2) h.copy(rainProbabilityPct = pct) else h }
    val c = DetailsBoard.coming(point(gust = 71.0, hours = chances(7)), now)!!
    assertEquals("Pas de pluie dans l’heure", c.title)
    assertEquals("Sec jusqu'à 19${nb}h, puis pluie possible (77$nb% au plus)", c.lines[0])
    // Before a shower that has an amount, on a line of its own.
    val both = DetailsBoard.coming(point(hours = chances(6, rain = { if (it == 10) 2.0 else 0.0 }), short = quarters { if (it in 12..14) 0.6 else 0.0 }), now)!!
    assertTrue(both.toString(), both.title.startsWith("Pluie à 15"))
  }

  @Test
  fun `without a radar nothing is said twice`() {
    val c = DetailsBoard.coming(point(rain = null, short = null, hours = hours(gust = { if (it == 6) 90.0 else 30.0 }, rain = { if (it < 4) 1.0 else 0.0 })), now)!!
    assertTrue(c.title, c.title.startsWith("Pluie") && "afales" !in c.title)
    assertEquals(listOf("Rafales de 90$kmh vers 18${nb}h"), c.lines)
    val ice = DetailsBoard.coming(point(rain = null, short = null, hours = hours(rain = { if (it < 4) 1.0 else 0.0 }).map { it.copy(weatherCode = if (it.timeUtc < hour + 4 * 3600) 66 else 3) }), now)!!
    assertTrue(ice.title, ice.title.startsWith("Pluie verglaçante"))
    assertTrue(ice.warn.toString(), ice.warn.isEmpty())
  }

  @Test
  fun `a storm of the weather codes and a sleet are said too`() {
    val codes = wet.copy(hours = hours().map { if (it.timeUtc == hour + 5 * 3600) it.copy(weatherCode = 95) else it })
    assertTrue(DetailsBoard.coming(codes, now)!!.lines.any { it == "Orage probable de 17${nb}h à 18${nb}h" })
    val sleet = DetailsBoard.coming(wet.copy(shortTerm = quarters(kind = { "rain_snow" }) { if (it < 7) 0.6 else 0.0 }), now)!!
    assertTrue(sleet.lines[0], sleet.lines[0].startsWith("Pluie et neige · modérée"))
  }

  @Test
  fun `a source of last resort keeps its credit`() {
    assertTrue(DetailsBoard.namesWeather(wet))
    assertTrue(!DetailsBoard.namesWeather(wet.copy(provider = "MET Norway (fallback)")))
  }

  @Test
  fun `a place that is not calm always has its card`() {
    val places = listOf(wet, point(gust = 71.0), wet.copy(rainSoon = null), wet.copy(shortTerm = null), wet.copy(serverUtc = now - 7200), point(hours = hours(gust = { if (it == 3) 60.0 else 20.0 })))
    for (p in places) {
      assertNull(DetailsBoard.calm(p, now))
      assertNotNull(DetailsBoard.coming(p, now))
    }
  }

  @Test
  fun `the same in English`() {
    LangRes.english()
    val c = DetailsBoard.coming(wet.copy(shortTerm = quarters("hail") { if (it < 7) 0.6 else 0.0 }, hours = hours(gust = { if (it == 6) 78.0 else 30.0 })), now)!!
    assertEquals("Raining", c.title)
    assertTrue(c.lines[0], c.lines[0].startsWith("Moderate") && c.lines[0].endsWith("until 14:00"))
    assertEquals("Gusts of 78${nb}km/\u2060h around 18:00", c.lines[1])
    assertEquals(listOf("Hail possible"), c.warn)
    assertEquals("radar until 13:20, then forecast", DetailsBoard.near(wet, now, w)!!.source)
  }
}

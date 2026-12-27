package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sin

/**
 * The figures of the curves of temperatures as the plans lay them out for the drawing: the line of 0 °C only where the curves go
 * through it, dashed, giving way to the figures written across it, in « Nuages » and in the drawn sky, hours and days; what lies
 * under a figure of the days and so its colour; the first figure of the drawn sky with its tenth; the feels-like of a tile of
 * « Autour » in the colour of its degree. Real answers (Brest, Paris), their temperatures moved around 0 °C.
 */
class BoardFiguresTest {
  private fun fixture(name: String) = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture" }.readText())

  private val brest = fixture("point_brest_details.json")
  private val paris = fixture("point_paris_temp_hourly.json")
  private val w = 360f

  @Before
  fun french() = LangRes.french()

  /** Brest, its hours on a wave from [a] - 6 to [a] + 6 °C, its days from [a] - 5 to [a] + 6. */
  private fun wave(a: Double): PointNow {
    fun v(i: Int) = a + 6 * sin(i * 0.45)
    return brest.copy(
      tempC = v(0),
      hours = brest.hours.mapIndexed { i, h -> h.copy(tempC = v(i)) },
      days = brest.days.mapIndexed { i, d -> d.copy(tminC = a - 5 + i % 3, tmaxC = a + 3 + i % 4) },
    )
  }

  /** Paris, every temperature [s] °C more (the series of its hours too). */
  private fun paris(s: Double): PointNow {
    val th = requireNotNull(paris.tempHourly)
    return paris.copy(
      tempC = paris.tempC?.plus(s),
      days = paris.days.map { it.copy(tminC = it.tminC?.plus(s), tmaxC = it.tmaxC?.plus(s)) },
      tempHourly = th.copy(tempC = th.tempC.map { it?.plus(s) }),
    )
  }

  /**
   * The line [f] of curves through [vals], under figures in [boxes]: none where the curves do not go through 0 °C; else dashes of
   * 5 px at most, none within 2 px of a figure across the line. The number of figures across it.
   */
  private fun checkLine(what: String, f: FreezeLayout?, vals: List<Double>, boxes: List<DayCurve.Box>): Int {
    if (!crosses0(vals)) {
      assertNull(what, f)
      return 0
    }
    assertNotNull(what, f)
    val line = f!!
    assertTrue(what, line.dashes.size > 3)
    assertTrue(what, line.dashes.all { (a, b) -> b > a && b - a <= 5f + 1e-4f })
    val across = boxes.filter { it.y <= line.y + 1 && line.y - 1 <= it.y + it.h }
    for (b in across) assertTrue("$what: a dash through ${b.x}", line.dashes.none { (a, e) -> a < b.x + b.w + 2 - 1e-3f && e > b.x - 2 + 1e-3f })
    return across.size
  }

  @Test
  fun `the line of the hours is drawn where they go through 0 °C and gives way to their figures`() {
    var across = 0
    for (a in (-12..12).map { it * 0.5 }) {
      val p = wave(a)
      val now = p.serverUtc
      val strip = HomeBoard.homeHours(p, now, w)!!
      val c = AiryHourPlan(p, now, strip, w / strip.shown).curve(BoardPalette.Dark) { figureWidth(it, 15f) }
      across += checkLine("Nuages $a", c.freeze, c.temps, c.figures.map { it.box })
      val sky = SkyHoursPlan.of(p, now, w, HomeLook.DEFAULT)!!
      across += checkLine("sky $a", sky.freeze, sky.temps, sky.labels.map { figureBox(it.text, it.size, it.x, it.top) })
    }
    assertTrue("no figure across the line", across > 0)
  }

  @Test
  fun `the figures of the hours are written in the ink of their columns`() {
    // A case at least where that ink is not the colour of the table: the glow is not read for nothing.
    var apart = 0
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) for (a in listOf(-12.0, 0.0, 15.0, 30.0)) {
      val p = wave(a)
      val now = p.serverUtc
      val strip = HomeBoard.homeHours(p, now, w)!!
      val plan = AiryHourPlan(p, now, strip, w / strip.shown)
      val c = plan.curve(pal) { figureWidth(it, 15f) }
      assertEquals(strip.slots.size, c.figures.size)
      for ((i, f) in c.figures.withIndex()) {
        val x = strip.slots[i]
        assertEquals("${f.text} at ${f.x}", pal.columnInk(x.temp, x.sun, x.day, f.top + 15 * 0.6f, plan.body), f.ink)
        if (f.ink != pal.temperature(x.temp)) apart++
      }
      // The strip of the widgets: its figures 13 px, 19 px over its curve.
      val pts = c.pts
      for ((i, f) in hourFigures(pal, strip.slots, pts, 192f, 13f, 19f) { figureWidth(it, 13f) }.withIndex()) {
        val x = strip.slots[i]
        assertEquals(pal.columnInk(x.temp, x.sun, x.day, f.top + 13 * 0.6f, 192f), f.ink)
      }
    }
    assertTrue("no figure where the glow matters", apart > 0)
  }

  @Test
  fun `no line where the hours only touch 0 °C or stay above it`() {
    val now = brest.serverUtc
    for (p in listOf(brest, brest.copy(tempC = 0.0, hours = brest.hours.mapIndexed { i, h -> h.copy(tempC = (i % 5).toDouble()) }))) {
      val strip = HomeBoard.homeHours(p, now, w)!!
      assertNull(AiryHourPlan(p, now, strip, w / strip.shown).curve(BoardPalette.Dark) { figureWidth(it, 15f) }.freeze)
      assertNull(SkyHoursPlan.of(p, now, w, HomeLook.DEFAULT)!!.freeze)
    }
  }

  @Test
  fun `the line of the days gives way to their figures, on the curve and beside it`() {
    var across = 0
    var curves = 0
    var under = 0
    for (s in (-24..-12).map { it * 0.5 }) {
      val p = paris(s)
      val now = p.serverUtc
      val days = HomeBoard.days(p, now, 14)
      val plan = AiryDayPlan(p, now, days, w / minOf(days.size, HomeBoard.dayCols(w)))
      val f = plan.frame ?: continue
      curves++
      val figs = plan.figures(BoardPalette.Dark) { t, peak -> figureWidth(t, if (peak) 16f else 14f) }
      under += checkLows("Nuages $s", figs.freeze, figs.figures.filter { !it.bold }.map { it.value to it.box })
      // No figure is lost for being moved.
      assertEquals(placeTurnsOf(f, plan.wa, 16f, 14f, 27f) { t, peak -> figureWidth(t, if (peak) 16f else 14f) }.size, figs.placed.size)
      across += checkLine("Nuages $s", figs.freeze, f.hours.map { it.c } + days.drop(f.cols).flatMap { listOf(it.tmax, it.tmin) }, figs.figures.map { it.box })
    }
    assertTrue(curves > 0)
    for (a in (-8..8).map { it * 0.5 }) {
      val p = wave(a)
      val sky = SkyDaysPlan.of(p, p.serverUtc, w, HomeLook.DEFAULT)!!
      val boxes = dayFigureBoxes(sky.list, 0, sky.cw, sky::yOf, 15f, 13f, 23f, 6f, sky.zero)
      under += checkLows("sky $a", sky.freezeWith(emptyList()), sky.list.mapIndexed { i, d -> d.tmin to boxes[2 * i + 1] })
      across += checkLine("sky $a", sky.freezeWith(emptyList()), sky.list.flatMap { listOf(it.tmax, it.tmin) }, boxes)
    }
    assertTrue("no figure across the line", across > 0)
    assertTrue("no low under the line", under > 0)
  }

  /** Of the [lows] (their degrees and their box), none from 0 °C up is across the line [f]. The number of those just under it. */
  private fun checkLows(what: String, f: FreezeLayout?, lows: List<Pair<Double, DayCurve.Box>>): Int {
    val y = f?.y ?: return 0
    for ((t, b) in lows) if (t >= 0) assertFalse("$what: $t at ${b.y}, the line at $y", b.y <= y + 1 && y - 1 <= b.y + b.h)
    return lows.count { (t, b) -> t >= 0 && abs(b.y - y - 2) < 1e-3f }
  }

  @Test
  fun `a bottom of the curve of the days reads through its veil, a top over it does not`() {
    val pal = BoardPalette.Dark
    val p = paris(-9.0)
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14)
    val plan = AiryDayPlan(p, now, days, w / minOf(days.size, HomeBoard.dayCols(w)))
    val seen = ArrayList<List<List<Pair<Color, Float>>>>()
    val width: (String, Boolean) -> Float = { t, peak -> figureWidth(t, if (peak) 16f else 14f) }
    val figs = dayFigures(pal, plan.days, plan.cw, plan.wa, plan::yOf, plan.frame, 16f, 14f, 27f, true, { _, _, _, sets -> seen += listOf(sets); Color.Red }, width)
    assertTrue(figs.figures.all { it.ink == Color.Red })
    val first = figs.figures.size - figs.placed.size
    assertTrue(figs.placed.any { !it.peak } && figs.placed.any { it.peak })
    figs.placed.forEachIndexed { j, t ->
      val sets = seen[first + j]
      val veiled = sets.any { set -> set.any { it.first == pal.temperature(t.value) && it.second > 0f } }
      assertEquals("${t.text} at ${t.at}", !t.peak, veiled)
    }
    // The plan writes them in the ink of the days, on their columns.
    assertEquals(dayFigures(pal, plan.days, plan.cw, plan.wa, plan::yOf, plan.frame, 16f, 14f, 27f, true, daysInk(pal, days, plan.cw, plan.body, plan.paints(pal)), width).figures.map { it.ink }, plan.figures(pal, width).figures.map { it.ink })
  }

  /**
   * The plan writes the figures of the days on its tiles as it paints them, not on the bare glow of their sun: in « Ciel Vigie »,
   * a sunny day without a line of sunshine keeps its gold under what white reads on from the top of its tile ([dayTile]), and the
   * figures there take their colour on that (the review of 2026-12-20).
   */
  @Test
  fun `the figures of the days take their colour on the tiles as the plan paints them`() {
    VigieColors.palette = AppPalette.Sky
    try {
      val pal = BoardPalette.current
      val p = paris(-9.0)
      val now = p.serverUtc
      val days = HomeBoard.days(p, now, 14).map { it.copy(sun = 1.0, share = 1.0, sunshineH = null) }
      val plan = AiryDayPlan(p, now, days, w / minOf(days.size, HomeBoard.dayCols(w)))
      assertEquals(0f, plan.sh)
      val width: (String, Boolean) -> Float = { t, peak -> figureWidth(t, if (peak) 16f else 14f) }
      fun inks(ink: (Double, Float, Float, List<List<Pair<Color, Float>>>) -> Color) =
        dayFigures(pal, plan.days, plan.cw, plan.wa, plan::yOf, plan.frame, 16f, 14f, 27f, true, ink, width).figures.map { it.ink }
      val tiles = inks(daysInk(pal, days, plan.cw, plan.body, plan.paints(pal)))
      assertEquals(tiles, plan.figures(pal, width).figures.map { it.ink })
      assertTrue("the case tells the tiles from the bare glow", tiles != inks(daysInk(pal, days, plan.cw, plan.body)))
    } finally {
      VigieColors.palette = AppPalette.Sky
    }
  }

  @Test
  fun `the drawn sky writes now in the colour of what it writes`() {
    val pal = BoardPalette.Dark
    val p = brest.copy(tempC = 0.4)
    val sky = SkyHoursPlan.of(p, p.serverUtc, w, HomeLook.DEFAULT)!!
    // It writes « 0° », the colour of frost, not the one of 0,4°.
    assertEquals("0°", sky.labels[0].text)
    assertEquals(pal.temperature(0.4, 0), sky.labels[0].ink(pal))
    assertTrue(pal.temperature(0.4, 1) != pal.temperature(0.4, 0))
    assertTrue(sky.labels.drop(1).all { it.ink(pal) == pal.temperature(it.value) })
  }

  @Test
  fun `the days strip writes its figures in the ink of their columns`() {
    val pal = BoardPalette.Dark
    val p = paris(-9.0)
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14).map { it.copy(sun = 1.0) }
    val plan = DayPlan(p, now, days, w / minOf(days.size, HomeBoard.dayCols(w)))
    val width: (String, Boolean) -> Float = { t, peak -> figureWidth(t, if (peak) 15f else 13f) }
    val figs = plan.figures(pal, width).figures
    assertEquals(dayFigures(pal, plan.days, plan.cw, plan.wa, plan::yOf, plan.frame, 15f, 13f, 26f, false, daysInk(pal, days, plan.cw, plan.height), width).figures.map { it.ink }, figs.map { it.ink })
    // On the gold of sunny columns, some figures are not in the colour of their temperature.
    assertTrue(figs.any { it.ink != pal.temperature(it.value) })
  }

  @Test
  fun `the frise of the widgets writes its figures in the ink of their columns`() {
    val pal = BoardPalette.Dark
    var apart = 0
    for (t in -20..38) for (base in listOf(40f, 60f, 80f)) {
      val ink = pal.baselineInk(t.toDouble(), 1.0, true, base, 14f, 120f)
      assertEquals(pal.columnInk(t.toDouble(), 1.0, true, base - 14f * 0.36f, 120f), ink)
      if (ink != pal.temperature(t.toDouble())) apart++
    }
    assertTrue("no figure the gold changes", apart > 0)
  }

  @Test
  fun `the drawn sky writes now as the hours, larger`() {
    val p = brest.copy(tempC = 3.4)
    val sky = SkyHoursPlan.of(p, p.serverUtc, w, HomeLook.DEFAULT)!!
    val now = sky.labels[0]
    assertEquals("3°", now.text)
    assertEquals(0, now.digits)
    assertEquals(18f, now.size, 0f)
    assertTrue(sky.labels.drop(1).all { it.digits == 0 && it.size == 15f && it.text == "${HomeBoard.fmt(it.value)}°" })
  }

  @Test
  fun `the feels-like of the air of a beach is written in the colour of its degree`() {
    val pal = BoardPalette.Dark
    val t = NearbyBoard.Tile("Air", "29°", detail = "ressenti 31°", tempC = 29.0, detailTempC = 31.0)
    val d = tileDetail(t, pal)
    assertEquals("ressenti 31°", d.text)
    assertEquals(1, d.spanStyles.size)
    val span = d.spanStyles[0]
    assertEquals("31°", d.text.substring(span.start, span.end))
    assertEquals(pal.temperature(31.0), span.item.color)
    assertEquals(AnnotatedString("vers l’ouest"), tileDetail(NearbyBoard.Tile("Courant", "0,4", detail = "vers l’ouest"), pal))
    // The tile of the air carries its feels-like when no humidity is given.
    val air = NearbyBoard.beachTiles(brest.copy(tempC = 29.0, feelsLikeC = 31.0, humidityPct = null), brest.serverUtc, null, null).first { it.key == "Air" }
    assertEquals(31.0, air.detailTempC!!, 0.0)
  }

  @Test
  fun `the gust under the wind of a tile is written in the colour of its step`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      fun line(kmh: Double) = tileDetail(NearbyBoard.beachTiles(brest.copy(windKmh = 12.0, windDeg = 45.0, gustKmh = kmh), brest.serverUtc, null, null).first { it.key == "Vent" }, pal)
      for (kmh in listOf(21.0, 45.0, 79.0)) {
        val d = line(kmh)
        val span = d.spanStyles.single()
        assertEquals(HomeBoard.fmt(kmh), d.text.substring(span.start, span.end))
        assertEquals(pal.stripTone(Step.Gust, kmh), span.item.color)
      }
      // 19.9 km/h, written 20, has no step: the ink of the line.
      assertTrue(line(19.9).spanStyles.isEmpty())
    }
  }

  /**
   * The width of a figure is measured once for its measurer: the same text, size, weight and density again is not measured again;
   * another of them, or another measurer (made again with the density or the fonts), is.
   */
  @Test
  fun `a text is measured once for its measurer`() {
    var measured = 0
    val one = Any()
    val other = Any()
    fun width(m: Any, text: String, size: Float = 15f, weight: FontWeight = FontWeight.Bold, density: Float = 3f) =
      TextWidths.of(m, AnnotatedString(text), size, weight, density) {
        measured++
        text.length * size / 2
      }
    assertEquals(22.5f, width(one, "12°"), 0f)
    assertEquals(22.5f, width(one, "12°"), 0f)
    assertEquals(1, measured)
    width(one, "13°")
    width(one, "12°", size = 13f)
    width(one, "12°", weight = FontWeight.Medium)
    width(one, "12°", density = 2.625f)
    width(other, "12°")
    assertEquals(6, measured)
    width(one, "13°")
    width(other, "12°")
    assertEquals(6, measured)
  }
}

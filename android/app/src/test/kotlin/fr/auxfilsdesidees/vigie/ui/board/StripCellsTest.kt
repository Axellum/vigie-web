package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.RainHourly
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the columns of the strips of the Accueil write, as the plans lay it out for the drawing (the card's of vigie-api #403):
 * each figure in the colour of its step in « Classique » and « Nuages », the rain of a day in the class of its wettest hour, an
 * unknown wind left out, the line of sunshine of the days of « Nuages » readable on its column, the rain of the drawn sky in the
 * classes of the radar. A real answer (Brest), some of its figures made up.
 */
class StripCellsTest {
  @After
  fun reset() {
    VigieColors.palette = AppPalette.Sky
  }

  private val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
  private val now = p.serverUtc
  private val w = 360f
  private val dark = BoardPalette.Dark

  private fun hex(c: androidx.compose.ui.graphics.Color) = "#%06x".format(c.toArgb() and 0xFFFFFF)

  /** The hours of Brest, made up: the third 2.5 mm, the fifth dry with a chance of 70 %, the second wind 45 km/h and gusts 65, the fourth no wind. */
  private fun hours(): HomeBoard.HourStrip {
    val strip = HomeBoard.homeHours(p, now, w)!!
    return strip.copy(
      slots =
        strip.slots.mapIndexed { i, s ->
          when (i) {
            1 -> s.copy(wind = 45.0, gust = 65.0)
            2 -> s.copy(mm = 2.5, chance = 70.0)
            3 -> s.copy(wind = null, gust = 55.0, chance = 20.0)
            4 -> s.copy(mm = 0.0, chance = 70.0)
            else -> s
          }
        }
    )
  }

  /** The days of Brest, made up: the second 6 cm of snow, 6.6 h of sunshine, wind 45 and gusts 65; the third 3 mm, a chance of 70 %; the fourth no wind. */
  private fun days(): List<HomeBoard.DayColumn> =
    HomeBoard.days(p, now, 14).mapIndexed { i, d ->
      when (i) {
        1 -> d.copy(snowCm = 6.0, sunshineH = 6.6, windMax = 45.0, gust = 65.0)
        2 -> d.copy(rainMm = 3.0, chance = 70.0, snowCm = 0.0, sunshineH = 0.0)
        3 -> d.copy(windMax = null, gust = 25.0, rainMm = 0.2, sunshineH = 0.5)
        else -> d
      }
    }

  /** The height of the sun or of a moon, the graduations and the highest of a day: none is written over another, at any hour. */
  @Test
  fun `the degrees of the drawn sky never lie one over the other`() {
    var gone = 0
    for (h in 0..23) for (lat in listOf(48.85, 43.7, 36.0)) for (lon in listOf(-6.0, -3.0, 0.0, 3.0, 6.0)) {
      val t = now + h * 3600L
      val sky = SkyHoursPlan.of(p.copy(serverUtc = t, lat = lat, lon = lon), t, w, HomeLook.DEFAULT) ?: continue
      fun box(l: SkyLabel, left: Float) = DayCurve.Box(left, l.baseline - l.size, 0.55f * l.size * l.text.length, l.size)
      val heights = sky.peaks.map { box(it, it.x - 0.275f * it.size * it.text.length) } + sky.moonDegrees.map { box(it, it.x) }
      for (g in sky.graduations.map { box(it, it.x) }) for (o in heights) assertTrue("$h h, $lat, $lon", g.x + g.w <= o.x || o.x + o.w <= g.x || g.y + g.h <= o.y || o.y + o.h <= g.y)
      val noons = sky.peaks.map { it.x }.sorted()
      assertTrue("$h h, $lat, $lon: a noon twice", noons.zipWithNext().all { (a, b) -> b - a > 60 })
      gone += sky.first.graduations.size - sky.graduations.size
    }
    assertTrue("no graduation gives way", gone > 0)
  }

  /**
   * The bounds of the card at work in the cells (the review of 2026-12-20: they were held by no test): at each bound a figure takes
   * the colour of its step, just under it the colour of the step under; the gust of the classic hours from 5 km/h above its wind
   * (from 40 km/h before vigie-api #404), the fresh snow of the classic days from 1 cm, the rain of an hour from 0.1 mm.
   */
  @Test
  fun `the cells of Classique change their colour at each bound of the card and not just under it`() {
    val base = HomeBoard.homeHours(p, now, w)!!
    for (pal in listOf(dark, BoardPalette.Light)) {
      fun hourCells(set: (Int, HomeBoard.HourSlot) -> HomeBoard.HourSlot): List<StripCell> {
        val strip = base.copy(slots = base.slots.mapIndexed { i, s -> set(i, s.copy(gust = 45.0)) })
        return ClassicHourPlan(p, now, strip, w / strip.shown).cells(pal)
      }
      for (b in Step.Wind.from) {
        val c = hourCells { i, s -> when (i) { 1 -> s.copy(wind = b); 2 -> s.copy(wind = b - 0.01); else -> s } }
        assertEquals("${pal.theme} wind $b", pal.stripTone(Step.Wind, b), c[1].wind!!.colour)
        assertTrue("${pal.theme} wind under $b", c[1].wind!!.colour != c[2].wind!!.colour)
      }
      for (b in Step.Rain.from) {
        val c = hourCells { i, s -> when (i) { 1 -> s.copy(mm = b, chance = 0.0); 2 -> s.copy(mm = b - 0.01, chance = 0.0); else -> s } }
        assertEquals("${pal.theme} rain $b", pal.stripTone(Step.Rain, b), c[1].rain!!.colour)
        if (b == Step.Rain.from[0]) assertNull("${pal.theme} rain under $b", c[2].rain) else assertTrue("${pal.theme} rain under $b", c[1].rain!!.colour != c[2].rain!!.colour)
      }
      for (b in Step.Chance.from) {
        val c = hourCells { i, s -> when (i) { 1 -> s.copy(mm = 0.0, chance = b); 2 -> s.copy(mm = 0.0, chance = b - 0.01); else -> s } }
        assertEquals("${pal.theme} chance $b", pal.stripTone(Step.Chance, b), c[1].chance!!.colour)
        assertTrue("${pal.theme} chance under $b", c[1].chance!!.colour != c[2].chance!!.colour)
      }
      // The gust of a classic hour from 5 km/h above its wind (vigie-api #404).
      val g = hourCells { i, s -> when (i) { 1 -> s.copy(wind = 30.0, gust = 35.0); 2 -> s.copy(wind = 30.0, gust = 34.99); else -> s } }
      assertTrue(g[1].gust != null)
      assertNull(g[2].gust)
      val ds = HomeBoard.days(p, now, 14)
      fun dayCells(set: (Int, HomeBoard.DayColumn) -> HomeBoard.DayColumn): List<StripCell> = ClassicDayPlan(ds.mapIndexed { i, d -> set(i, d.copy(gust = 25.0)) }, 90f).cells(pal)
      for (b in Step.Gust.from) {
        val c = dayCells { i, d -> when (i) { 1 -> d.copy(gust = b); 2 -> d.copy(gust = b - 0.01); else -> d } }
        assertEquals("${pal.theme} gust $b", pal.stripTone(Step.Gust, b), c[1].gust!!.colour)
        assertTrue("${pal.theme} gust under $b", c[1].gust!!.colour != c[2].gust!!.colour)
      }
      for (b in Step.Sun.from) {
        val c = dayCells { i, d -> when (i) { 1 -> d.copy(sunshineH = b); 2 -> d.copy(sunshineH = b - 0.01); else -> d } }
        assertEquals("${pal.theme} sun $b", pal.stripTone(Step.Sun, b), c[1].sun!!.colour)
        assertTrue("${pal.theme} sun under $b", c[1].sun!!.colour != c[2].sun!!.colour)
      }
      for (b in Step.Snow.from) {
        val c = dayCells { i, d -> when (i) { 1 -> d.copy(snowCm = b); 2 -> d.copy(snowCm = b - 0.01); else -> d } }
        assertEquals("${pal.theme} snow $b", pal.stripTone(Step.Snow, b), c[1].snow!!.colour)
        if (b == Step.Snow.from[0]) assertNull("${pal.theme} snow under $b", c[2].snow) else assertTrue("${pal.theme} snow under $b", c[1].snow!!.colour != c[2].snow!!.colour)
      }
    }
  }

  @Test
  fun `the classic hours write each figure in the colour of its step and leave an unknown wind out`() {
    val strip = hours()
    val h = ClassicHourPlan(p, now, strip, w / strip.shown)
    val c = h.cells(dark)
    assertEquals("2,5", c[2].rain!!.text)
    assertEquals("#9bc4ff", hex(c[2].rain!!.colour)) // 2 mm/h: the fourth class
    assertNull(c[2].chance) // the amount, not the chance
    assertEquals("#a0ccff", hex(c[4].chance!!.colour)) // 70 %: the second step
    assertEquals("#f5af5c", hex(c[1].wind!!.colour)) // 45 km/h: the third step
    assertEquals(c[1].wind!!.colour, c[1].wind!!.arrow)
    assertEquals("${HomeBoard.gustsAbbr()}\u00A065", c[1].gust!!.text)
    assertEquals("#f8acbd", hex(c[1].gust!!.colour)) // 65 km/h: the fifth step
    assertTrue(c[1].gust!!.bold)
    assertNull(c[3].wind)
    assertNull(c[3].gust) // 55 km/h with no wind to be 5 km/h above (the card's since vigie-api #404)
    assertEquals(dark.t3, c[3].chance!!.colour) // 20 %: under the first step, grey
    // A gust has its line from 5 km/h above its wind only.
    strip.slots.forEachIndexed { i, x -> if (!gusty(x.wind, x.gust)) assertNull("hour $i", c[i].gust) else assertTrue("hour $i", c[i].gust != null) }
    // An hour without rain nor a chance of 10 % writes neither.
    val dry = strip.slots.indices.filter { i -> strip.slots[i].mm.let { it == null || it < 0.1 } && (strip.slots[i].chance ?: 0.0) < 10 }
    for (i in dry) assertTrue(c[i].rain == null && c[i].chance == null)
  }

  @Test
  fun `the classic days write each figure in the colour of its step, without a pill nor a bar`() {
    val ds = days()
    val peaks = ds.map { null as Double? }.toMutableList().also { it[2] = 10.0 }
    for ((cw, roomy) in listOf(90f to false, 100f to true)) {
      val h = ClassicDayPlan(ds, cw, ds.map { 0 }, peaks)
      val c = h.cells(dark)
      assertEquals("6\u00A0cm", c[1].snow!!.text)
      assertEquals("#c6b4fc", hex(c[1].snow!!.colour)) // 6 cm: the second step
      assertNull(c[1].rain)
      assertEquals("7 h", c[1].sun!!.text)
      assertEquals("#ffb020", hex(c[1].sun!!.colour)) // 6.6 h: the third step (from 6 h)
      assertEquals("#f5af5c", hex(c[1].wind!!.colour))
      assertEquals("#f8acbd", hex(c[1].gust!!.colour))
      assertEquals("3\u00A0mm", c[2].rain!!.text)
      assertEquals("#b0bdf1", hex(c[2].rain!!.colour)) // its wettest hour 10 mm/h: the sixth class, not the third of 3 mm
      assertEquals(dark.t4, c[2].sun!!.colour) // no sunshine: the faintest
      if (roomy) assertEquals("#a0ccff", hex(c[2].chance!!.colour)) else assertNull(c[2].chance)
      assertNull(c[3].wind)
      assertEquals("#a6c8c4", hex(c[3].gust!!.colour)) // 25 km/h: the first step
      assertEquals(HomeBoard.dryWord(), c[3].rain!!.text)
      assertEquals(dark.t3, c[3].rain!!.colour)
      assertEquals(dark.t3, c[3].sun!!.colour) // 0.5 h: under the first step, the text's
    }
  }

  @Test
  fun `the hours of Nuages write their amount or else their chance, the wind and its gust in the colours of their steps`() {
    val strip = hours()
    val h = AiryHourPlan(p, now, strip, w / strip.shown)
    val c = h.cells(dark)
    // The amount of each hour is the rain of the slices of its veil, else its chance from 10 %, else nothing (vigie-api #404).
    var amounts = 0
    var chances = 0
    strip.slots.forEachIndexed { i, x ->
      val mm = hourMm(h.slices, x.ts, x.ts + h.span)
      when {
        mm >= 0.05 -> { amounts++; assertEquals(HomeBoard.mmText(mm), c[i].rain!!.text); assertTrue(c[i].rain!!.bold) }
        (x.chance ?: 0.0) >= 10 -> { chances++; assertEquals("${HomeBoard.fmt(x.chance!!)}\u00A0%", c[i].rain!!.text); assertFalse(c[i].rain!!.bold) }
        else -> assertNull("hour $i", c[i].rain)
      }
    }
    assertTrue(chances > 0)
    assertEquals(h.hasA, amounts + chances > 0)
    if (hourMm(h.slices, strip.slots[4].ts, strip.slots[4].ts + h.span) < 0.05) assertEquals("#a0ccff", hex(c[4].rain!!.colour))
    if (hourMm(h.slices, strip.slots[3].ts, strip.slots[3].ts + h.span) < 0.05) assertEquals(dark.t3, c[3].rain!!.colour)
    assertEquals("#f5af5c", hex(c[1].wind!!.colour))
    assertEquals("${HomeBoard.gustsAbbr()}\u00A065", c[1].gust!!.text)
    assertEquals("#f8acbd", hex(c[1].gust!!.colour))
    assertNull(c[3].wind)
    assertNull(c[3].gust) // no wind for it to be 5 km/h above
  }

  @Test
  fun `the days of Nuages write their rain in the class of its wettest hour and leave an unknown wind out`() {
    val ds = days()
    val h = AiryDayPlan(p, now, ds, 90f)
    val c = h.cells(dark)
    for (i in ds.indices) {
      val mm = ds[i].rainMm
      if (mm == null) assertNull(c[i].rain) else if (mm >= 0.5) assertEquals(dayRainTone(dark, h.rainPeaks[i]), c[i].rain!!.colour) else assertEquals(dark.t3, c[i].rain!!.colour)
    }
    assertEquals(HomeBoard.dayRainPeaks(p, now, ds), h.rainPeaks)
    assertEquals("#f5af5c", hex(c[1].wind!!.colour))
    assertEquals("#f8acbd", hex(c[1].gust!!.colour))
    assertNull(c[3].wind)
  }

  /**
   * The line of sunshine of the days of « Nuages », under the icon of each day where the gold of a sunny column is strongest: it
   * reads on its column there, from 2 px above to 2 px under it, on each ground of the page, in the five themes and on the card's
   * grounds, whatever the sun of the day: at 4.5:1 (before, in the colour of the share of its daylight, gold over a gold column,
   * it could not; in the dark themes of the app, on a sunny column, it read at 4.1:1 at worst, neither white nor black reading at
   * 4.5 on both ends of the sky of the page, until the gold of the tile was kept under [BoardPalette.whiteCap]). From 1 hour, in
   * the golds of its steps.
   */
  @Test
  fun `the line of sunshine of the days of Nuages reads on its column`() {
    val themes =
      listOf(
        AppPalette.Sky,
        AppPalette.Night,
        AppPalette.Light,
        AppPalette.you(darkColorScheme(), light = false),
        AppPalette.you(lightColorScheme(), light = true),
      )
    val base = HomeBoard.days(p, now, 14)
    val boards = themes.map { VigieColors.palette = it; BoardPalette.current } + listOf(BoardPalette.Dark, BoardPalette.Light)
    for ((t, pal) in boards.withIndex()) {
      for (share in (0..10).map { it / 10.0 }) {
        val ds = base.mapIndexed { i, d -> d.copy(sun = share, share = share, sunshineH = listOf(0.0, 0.5, 2.0, 4.5, 8.2, 11.0)[i % 6]) }
        val h = AiryDayPlan(p, now, ds, 90f)
        val cells = h.cells(pal)
        ds.forEachIndexed { i, d ->
          val ink = h.sunInk(pal, i)
          assertEquals(ink, cells[i].sun!!.colour)
          // On the paint of its tile under its header, the gold of its top down to the line (vigie-api #404).
          val paint = h.paints(pal)[i]
          // « 0 h » in the faintest grey, any sunshine under 1 hour in the grey of the text (the card's).
          val tone = when { d.sunshineH!! < 0.05 -> pal.t4; d.sunshineH!! < 1 -> pal.t3; else -> pal.stripTone(Step.Sun, d.sunshineH!!)!! }
          assertEquals("$t ${pal.theme} sun $share, ${d.sunshineH} h", pal.inkOnGlow(tone, listOf(paint), h.sunMid - 9, h.sunMid + 9, h.body), ink)
          val grounds = pal.grounds.flatMap { g -> listOf(h.sunMid - 9, h.sunMid, h.sunMid + 9).map { y -> TempScale.mix(g, paint.colour, paint.at(y, h.body).toDouble()) } }
          fun worst(c: androidx.compose.ui.graphics.Color) = grounds.minOf { TempScale.contrast(c, it) }
          val got = worst(ink)
          val best = maxOf(worst(androidx.compose.ui.graphics.Color.White), worst(androidx.compose.ui.graphics.Color.Black))
          val what = "$t ${pal.theme} sun $share, ${d.sunshineH} h: ${"%.2f".format(got)} (best ${"%.2f".format(best)})"
          assertTrue(what, best >= 4.5)
          assertTrue(what, got >= 4.5)
          // From 1 hour, a gold (its hue from 30 to 55°), never the grey of the text: always on the card's grounds, as the card's;
          // on the page of a dark theme, where the gold top of a sunny tile leaves only white or black to read, the one of the two
          // that reads better there (the card's rule since vigie-api #404: on the page of « Ciel Vigie », black at 4.5:1 where
          // white reads at 4.2:1 under a full sun).
          val gold = hue(ink) in 30.0..55.0
          val end = hue(ink) < 0 && (minOf(ink.red, ink.green, ink.blue) > 0.97f || maxOf(ink.red, ink.green, ink.blue) < 0.03f)
          if (d.sunshineH!! >= 1) assertTrue("$what: hue ${hue(ink)}", gold || (t < themes.size && end))
        }
      }
    }
  }

  /**
   * The hours of « Nuages » (the card's of vigie-api #404): a gust written from 5 km/h above its wind, whatever its strength, in
   * the grey of the text under the first step; the line of the amounts under the veil only where an hour writes one (its rain from
   * 0.05 mm, else its chance from 10 %), else 1 px; the strip its header and its body. The days: their body 20 px higher than when
   * the name of the day stood in it, right under their header. Made-up values, dry hours.
   */
  @Test
  fun `the strips of Nuages write a gust from 5 km h above its wind and keep the room of the amounts for them`() {
    val strip = hours()
    val dry = p.copy(rainSoon = null, shortTerm = null, rainHourly = RainHourly(now - Math.floorMod(now, 3600L), 60, List(72) { 0.0 }))
    fun plan(chance: Double?) =
      AiryHourPlan(dry, now, strip.copy(slots = strip.slots.mapIndexed { i, x ->
        when (i) {
          0 -> x.copy(wind = 40.0, gust = 50.0, chance = chance)
          1 -> x.copy(wind = 5.0, gust = 15.0, chance = 5.0)
          2 -> x.copy(wind = 20.0, gust = 24.0, chance = null)
          else -> x.copy(chance = null)
        }
      }), w / strip.shown)
    val calm = plan(null)
    assertTrue(calm.slices.none { it.r > 0 })
    val c = calm.cells(dark)
    assertEquals("${HomeBoard.gustsAbbr()}\u00A050", c[0].gust!!.text)
    assertEquals(dark.stripTone(Step.Gust, 50.0), c[0].gust!!.colour)
    assertNull(dark.stripTone(Step.Gust, 15.0))
    assertEquals(dark.t3, c[1].gust!!.colour)
    assertNull(c[2].gust)
    // No amount and no chance from 10 %: the line is 1 px.
    assertFalse(calm.hasA)
    assertEquals(calm.yA + 1f, calm.yWind)
    assertEquals(HOUR_HEAD + calm.body, calm.height)
    val likely = plan(20.0)
    assertTrue(likely.hasA)
    assertEquals(likely.yA + 16f, likely.yWind)
    assertEquals(calm.body + 15f, likely.body)
    val h = AiryDayPlan(p, now, days(), 90f)
    assertEquals(241f - 20 + h.sh + h.am + (if (h.hasG) 16f else 0f) + h.d, h.body)
    assertEquals(DAY_HEAD + h.body, h.height)
  }

  @Test
  fun `a gust 5 km h above its wind is written in Nuages and in Classique, at 19 over 14 and not at 18,9`() {
    val strip = hours()
    val edge = strip.copy(slots = strip.slots.mapIndexed { i, x ->
      when (i) {
        0 -> x.copy(wind = 14.0, gust = 19.0)
        1 -> x.copy(wind = 14.0, gust = 18.9)
        else -> x
      }
    })
    val airy = AiryHourPlan(p, now, edge, w / edge.shown).cells(dark)
    assertEquals("${HomeBoard.gustsAbbr()}\u00A019", airy[0].gust!!.text)
    assertNull(airy[1].gust)
    val classic = ClassicHourPlan(p, now, edge, w / edge.shown).cells(dark)
    assertEquals("${HomeBoard.gustsAbbr()}\u00A019", classic[0].gust!!.text)
    assertNull(classic[1].gust)
  }

  /**
   * The tile of a day of « Nuages » as the plan paints it ([dayTile]), with a line of sunshine and without: in a dark theme, white
   * reads on it at 4.5:1 from the line down (from its top without a line), on each ground of the page, whatever its sun: the
   * figures of the temperatures, 20 px higher than under the name of the day, read at 4.1:1 at worst before (the review of
   * 2026-12-20). Behind the line the paint is flat, from 2 px above to 2 px under it, where [AiryDayPlan.sunInk] reads it; above
   * it, the card's. In a light theme, and on the card's dark grounds with a line of sunshine, the tile is the card's.
   */
  @Test
  fun `the tiles of the days of Nuages leave white readable in a dark theme`() {
    val themes = listOf(AppPalette.Sky, AppPalette.Night, AppPalette.Light, AppPalette.you(darkColorScheme(), light = false), AppPalette.you(lightColorScheme(), light = true))
    val boards = themes.map { VigieColors.palette = it; BoardPalette.current } + listOf(BoardPalette.Dark, BoardPalette.Light)
    val base = HomeBoard.days(p, now, 14)
    var capped = 0
    for ((t, pal) in boards.withIndex()) {
      for (share in (0..20).map { it / 20.0 }) for (line in listOf(true, false)) {
        val h = AiryDayPlan(p, now, base.map { it.copy(sun = share, share = share, sunshineH = if (line) 6.0 else null) }, 90f)
        assertEquals(line, h.sh > 0)
        val paint = h.paints(pal)[0]
        val raw = pal.glowPaint(share, true)
        val card = if (line) dayTilePaint(raw, DAY_HEAD, h.body, h.sunTop, h.sunFoot) else raw
        val what = "$t ${pal.theme} sun $share, line $line"
        val cap = pal.whiteCap(raw.colour)
        assertEquals(what, pal.theme == TempScale.Theme.Dark, cap != null)
        if (line) {
          // The window sunInk reads the line on, from the plan: the tile flat over all of it, under its cap in a dark theme.
          assertEquals(what, h.sunMid - 9, h.sunTop)
          assertEquals(what, h.sunMid + 9, h.sunFoot)
          var y = h.sunTop
          while (y <= h.sunFoot) {
            assertEquals("$what, $y px", card.at(h.sunTop, h.body), card.at(y, h.body))
            assertEquals("$what, $y px", paint.at(h.sunTop, h.body), paint.at(y, h.body))
            if (cap != null) assertTrue("$what, $y px", paint.at(y, h.body) <= Math.round(cap * 255) / 255f)
            y += 0.25f
          }
          assertEquals(what, paint.at(h.sunTop, h.body), paint.at(h.sunFoot, h.body))
          assertEquals(what, card.stops[0], paint.stops[0])
        }
        if (cap == null || (line && t == themes.size)) {
          assertEquals(what, card.stops, paint.stops)
          continue
        }
        if (paint.stops != card.stops) capped++
        var y = if (line) h.sunTop else 0f
        while (y <= h.body) {
          for (g in pal.grounds) {
            val c = TempScale.contrast(androidx.compose.ui.graphics.Color.White, TempScale.mix(g, paint.colour, paint.at(y, h.body).toDouble()))
            assertTrue("$what, $y px: ${"%.2f".format(c)}", c >= 4.5)
          }
          y += 1f
        }
      }
    }
    assertTrue("the gold of sunny tiles kept under the cap", capped > 0)
    // Whatever the height of the tile (the lines of the amounts, of the gusts and of the chance): flat over the plan's window.
    val h = AiryDayPlan(p, now, base.map { it.copy(sun = 1.0, share = 1.0, sunshineH = 6.0) }, 90f)
    for (pal in boards) for (body in 180..340) {
      val paint = dayTilePaint(pal.glowPaint(1.0, true), DAY_HEAD, body.toFloat(), h.sunTop, h.sunFoot)
      var y = h.sunTop
      while (y <= h.sunFoot) {
        assertEquals("${pal.theme}, $body px, $y px", paint.at(h.sunTop, body.toFloat()), paint.at(y, body.toFloat()))
        y += 0.25f
      }
    }
  }

  /**
   * A plan works out its headers, the paints of its tiles and what its columns write once for a palette ([ByPalette]), again for
   * another: a strip is drawn again at each frame, and the paints of the days were worked out three times a frame.
   */
  @Test
  fun `a plan works out what it draws once for a palette`() {
    val strip = hours()
    val ds = days()
    val ah = AiryHourPlan(p, now, strip, w / strip.shown)
    val ad = AiryDayPlan(p, now, ds, 90f)
    val ch = ClassicHourPlan(p, now, strip, w / strip.shown)
    val cd = ClassicDayPlan(ds, 90f)
    for (pal in listOf(dark, BoardPalette.Light, dark)) {
      assertSame(ah.heads(pal), ah.heads(pal))
      assertSame(ah.cells(pal), ah.cells(pal))
      assertSame(ad.heads(pal), ad.heads(pal))
      assertSame(ad.paints(pal), ad.paints(pal))
      assertSame(ad.cells(pal), ad.cells(pal))
      assertSame(ch.heads(pal), ch.heads(pal))
      assertSame(ch.cells(pal), ch.cells(pal))
      assertSame(cd.heads(pal), cd.heads(pal))
      assertSame(cd.cells(pal), cd.cells(pal))
    }
    val light = ad.cells(BoardPalette.Light)
    assertNotSame(light, ad.cells(dark))
    assertEquals(light.map { it.wind?.colour }, ad.cells(BoardPalette.Light).map { it.wind?.colour })
  }

  private fun hue(c: androidx.compose.ui.graphics.Color): Double {
    val r = c.red.toDouble()
    val g = c.green.toDouble()
    val b = c.blue.toDouble()
    val mx = maxOf(r, g, b)
    val mn = minOf(r, g, b)
    if (mx - mn < 1e-6) return -1.0
    val h = when (mx) {
      r -> 60 * (((g - b) / (mx - mn)) % 6)
      g -> 60 * ((b - r) / (mx - mn) + 2)
      else -> 60 * ((r - g) / (mx - mn) + 4)
    }
    return (h + 360) % 360
  }

  @Test
  fun `the drawn sky writes its rain in the classes of the radar`() {
    val sky = SkyHoursPlan.of(p, now, w, HomeLook.DEFAULT)!!
    assertEquals(dark.stripTone(Step.Rain, 0.1), sky.rainInk(dark, 0.07)) // « 0,1 mm » written: the first class
    assertEquals(dark.stripTone(Step.Rain, 2.4), sky.rainInk(dark, 2.4))
    assertNotNull(sky.rainInk0(dark))
    // The rain to come in the first case by its strongest rate, not by its amount: 5 minutes at 12 mm/h are 1 mm (vigie-api #403).
    val start = now - now % 300
    val shower = p.copy(rainSoon = RainNowcast(5, List(12) { 0.0 }, rate5mMmH = listOf(12.0) + List(11) { 0.0 }, startUtc = start), shortTerm = null)
    val wet = SkyHoursPlan.of(shower, now, w, HomeLook.DEFAULT)!!
    assertEquals(dark.stripTone(Step.Rain, 12.0), wet.rainInk0(dark))
    assertTrue("${wet.mm0}", dark.stripTone(Step.Rain, maxOf(0.1, wet.mm0)) != wet.rainInk0(dark))
    val d = SkyDaysPlan.of(p.copy(days = p.days.mapIndexed { i, x -> if (i == 3) x.copy(rainMm = 3.0) else x }), now, w, HomeLook.DEFAULT)!!
    d.list.indices.forEach { i ->
      val mm = d.list[i].rainMm
      val t = d.rainText(dark, i)
      if (mm == null) assertNull(t) else assertEquals(if (mm >= 0.5) dayRainTone(dark, d.rainPeaks[i]) else dark.t3, t!!.colour)
    }
  }
}

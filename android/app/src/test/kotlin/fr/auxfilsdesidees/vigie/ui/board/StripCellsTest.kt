package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.toArgb
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

  @Test
  fun `the classic hours write each figure in the colour of its step and leave an unknown wind out`() {
    val strip = hours()
    val h = ClassicHourPlan(p, now, strip, w / strip.shown)
    val c = h.cells(dark)
    assertEquals("2,5", c[2].rain!!.text)
    assertEquals("#59d486", hex(c[2].rain!!.colour)) // 2 mm/h: the fourth class of the radar
    assertNull(c[2].chance) // the amount, not the chance
    assertEquals("#98c5fc", hex(c[4].chance!!.colour)) // 70 %: the second step
    assertEquals("#ccb7e9", hex(c[1].wind!!.colour)) // 45 km/h: the third step
    assertEquals(c[1].wind!!.colour, c[1].wind!!.arrow)
    assertEquals("${HomeBoard.gustsAbbr()}\u00A065", c[1].gust!!.text)
    assertEquals("#eaaecb", hex(c[1].gust!!.colour)) // 65 km/h: the fourth step
    assertTrue(c[1].gust!!.bold)
    assertNull(c[3].wind)
    assertEquals("#ccb7e9", hex(c[3].gust!!.colour)) // 55 km/h, written from 40
    assertEquals(dark.t3, c[3].chance!!.colour) // 20 %: under the first step, grey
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
      assertEquals("#ccb7e9", hex(c[1].wind!!.colour))
      assertEquals("#eaaecb", hex(c[1].gust!!.colour))
      assertEquals("3\u00A0mm", c[2].rain!!.text)
      assertEquals("#fbab73", hex(c[2].rain!!.colour)) // its wettest hour 10 mm/h: the sixth class, not the third of 3 mm
      assertEquals(dark.t4, c[2].sun!!.colour) // no sunshine: the faintest
      if (roomy) assertEquals("#98c5fc", hex(c[2].chance!!.colour)) else assertNull(c[2].chance)
      assertNull(c[3].wind)
      assertEquals("#93c8d6", hex(c[3].gust!!.colour)) // 25 km/h: the first step
      assertEquals(HomeBoard.dryWord(), c[3].rain!!.text)
      assertEquals(dark.t3, c[3].rain!!.colour)
      assertEquals(dark.t3, c[3].sun!!.colour) // 0.5 h: under the first step, the text's
    }
  }

  @Test
  fun `the hours of Nuages write the chance, the wind and the strong gusts in the colours of their steps`() {
    val strip = hours()
    val c = AiryHourPlan(p, now, strip, w / strip.shown).cells(dark)
    assertEquals("#98c5fc", hex(c[4].chance!!.colour))
    assertFalse(c[4].chance!!.bold)
    assertEquals("70\u00A0%", c[4].chance!!.text)
    assertEquals(dark.t3, c[3].chance!!.colour)
    assertEquals("#ccb7e9", hex(c[1].wind!!.colour))
    assertEquals("65", c[1].gust!!.text)
    assertEquals("#eaaecb", hex(c[1].gust!!.colour))
    assertNull(c[3].wind)
    assertNull(c[3].gust) // 55 km/h: the hours of Nuages write a gust from 60 only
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
    assertEquals("#ccb7e9", hex(c[1].wind!!.colour))
    assertEquals("#eaaecb", hex(c[1].gust!!.colour))
    assertNull(c[3].wind)
  }

  /**
   * The line of sunshine of the days of « Nuages », under the icon of each day where the gold of a sunny column is strongest: it
   * reads on its column there, from 2 px above to 2 px under it, on each ground of the page, in the five themes and on the card's
   * grounds, whatever the sun of the day: at 4.5:1 wherever white or black can (before, in the colour of the share of its
   * daylight, gold over a gold column, it could not). In the dark themes of
   * the app, on a sunny column, no colour reads at 4.5:1 on both ends of the sky of the page at once (the gold over the lighter
   * end, the darker end): there, the best either way, never under 4.1. From 1 hour, in the golds of its steps.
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
    var short = 0
    for ((t, pal) in boards.withIndex()) {
      for (share in (0..10).map { it / 10.0 }) {
        val ds = base.mapIndexed { i, d -> d.copy(sun = share, share = share, sunshineH = listOf(0.0, 0.5, 2.0, 4.5, 8.2, 11.0)[i % 6]) }
        val h = AiryDayPlan(p, now, ds, 90f)
        val cells = h.cells(pal)
        ds.forEachIndexed { i, d ->
          val ink = h.sunInk(pal, i)
          assertEquals(ink, cells[i].sun!!.colour)
          val paint = pal.glowPaint(d.sun, true)
          val grounds = pal.grounds.flatMap { g -> listOf(h.sunMid - 9, h.sunMid, h.sunMid + 9).map { y -> TempScale.mix(g, paint.colour, paint.at(y, h.height).toDouble()) } }
          fun worst(c: androidx.compose.ui.graphics.Color) = grounds.minOf { TempScale.contrast(c, it) }
          val got = worst(ink)
          val best = maxOf(worst(androidx.compose.ui.graphics.Color.White), worst(androidx.compose.ui.graphics.Color.Black))
          val what = "$t ${pal.theme} sun $share, ${d.sunshineH} h: ${"%.2f".format(got)} (best ${"%.2f".format(best)})"
          if (best >= 4.5) assertTrue(what, got >= 4.5) else {
            short++
            assertTrue(what, pal.theme == TempScale.Theme.Dark && t < themes.size && got >= best - 0.06 && got >= 4.1)
          }
          // From 1 hour, a gold (its hue from 30 to 55°), never the grey of the text: always on the card's grounds, as the card's;
          // on the page of a dark theme, where the gold top of a sunny column leaves only white to read, white.
          val gold = hue(ink) in 30.0..55.0
          if (d.sunshineH!! >= 1) assertTrue("$what: hue ${hue(ink)}", gold || (t < themes.size && ink == androidx.compose.ui.graphics.Color(1f, 1f, 1f)))
        }
      }
    }
    assertTrue("the dark themes of the app, sunny columns", short > 0)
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
    val d = SkyDaysPlan.of(p.copy(days = p.days.mapIndexed { i, x -> if (i == 3) x.copy(rainMm = 3.0) else x }), now, w, HomeLook.DEFAULT)!!
    d.list.indices.forEach { i ->
      val mm = d.list[i].rainMm
      val t = d.rainText(dark, i)
      if (mm == null) assertNull(t) else assertEquals(if (mm >= 0.5) dayRainTone(dark, d.rainPeaks[i]) else dark.t3, t!!.colour)
    }
  }
}

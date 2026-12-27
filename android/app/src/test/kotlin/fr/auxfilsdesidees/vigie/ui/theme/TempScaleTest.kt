package fr.auxfilsdesidees.vigie.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.widget.WidgetAppearance
import fr.auxfilsdesidees.vigie.widget.WidgetColors
import fr.auxfilsdesidees.vigie.widget.WidgetStyle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The colours of the temperature: one scale for the whole app, the Home Assistant card's table B (the owner, 2026-12-20: « Gel
 * B »), read by the boards of the Accueil, the other pages and the widgets. The frost has its own colours from 0 °C down, a
 * value written « 0° » or below is frost, and every degree reads at 4.5:1 on the grounds it is drawn on in the app, never worse
 * than before.
 */
class TempScaleTest {
  @After
  fun backToTheSky() {
    VigieColors.palette = AppPalette.Sky
  }

  private val degrees = -40..45

  private fun hex(c: Color) = "#%02X%02X%02X".format(Math.round(c.red * 255), Math.round(c.green * 255), Math.round(c.blue * 255))

  /** The card's own table (vigie-api, `tempTable` of `vigie-card.js`), written by Node into the fixture. */
  private val card =
    Json.parseToJsonElement(requireNotNull(javaClass.classLoader?.getResource("card_temperature_scale.json")).readText()).jsonObject

  @Test
  fun `the scale is the card's, degree by degree, on the card's grounds`() {
    for ((theme, board) in listOf("dark" to BoardPalette.Dark, "light" to BoardPalette.Light)) {
      val expected = card.getValue(theme).jsonArray.map { it.jsonPrimitive.content }
      val ours = (TempScale.FROM..TempScale.TO).map { hex(board.temperature(it.toDouble())) }
      assertEquals(theme, expected, ours)
    }
  }

  @Test
  fun `the marks are those of the reference shared with the site, the card and Meridien`() {
    // The tests run in `android/app`: the reference is the site's, in the same repository.
    val reference = Json.parseToJsonElement(java.io.File("../../src/lib/widget/temperature-scale.json").readText()).jsonObject
    for ((name, theme) in listOf("dark" to TempScale.Theme.Dark, "light" to TempScale.Theme.Light)) {
      fun marks(part: String) =
        reference.getValue(name).jsonObject.getValue(part).jsonArray.map { m ->
          m.jsonArray[0].jsonPrimitive.content.toInt() to m.jsonArray[1].jsonPrimitive.content.drop(1).toInt(16)
        }
      assertEquals(name, marks("frost") to marks("above"), TempScale.marksOf(theme))
    }
  }

  @Test
  fun `frost is what is written 0 or below`() {
    assertEquals(0, TempScale.degree(-0.5))
    assertEquals(0, TempScale.degree(-0.4))
    assertEquals(0, TempScale.degree(0.0))
    assertEquals(0, TempScale.degree(0.4)) // written « 0° »
    assertEquals(1, TempScale.degree(0.5)) // written « 1° »
    assertEquals(-1, TempScale.degree(-0.6))
  }

  @Test
  fun `a figure with a decimal is frost only when written 0 or below`() {
    assertEquals(1, TempScale.degree(0.4, 1)) // « 0,4° »
    assertEquals(0, TempScale.degree(0.04, 1)) // « 0,0° »
    assertEquals(0, TempScale.degree(-0.04, 1)) // « -0,0° »
    assertEquals(0, TempScale.degree(-0.5, 1)) // « -0,5° », the card's Math.round: the colour of 0 °C
    assertEquals(-1, TempScale.degree(-0.6, 1)) // « -0,6° »
    val b = BoardPalette.Dark
    assertEquals(b.temperature(1.0), b.temperature(0.4, 1))
    assertEquals(b.temperature(0.0), b.temperature(0.04, 1))
    assertNotEquals(b.temperature(0.0), b.temperature(1.0))
  }

  @Test
  fun `the frost tells its degrees apart, from the freezing point to the coldest`() {
    for (theme in TempScale.Theme.entries) {
      val frost = listOf(0, -5, -10, -20, -30).map { TempScale.raw(theme, it) }
      assertEquals(theme.name, frost.size, frost.toSet().size)
      assertNotEquals(theme.name, TempScale.raw(theme, 0), TempScale.raw(theme, 1))
    }
  }

  // --------------------------------------------------------------------------------- readable where it is drawn, never worse

  // The ramps of before (2026-12-20, the five-colour tables of the boards, the pages and the widgets) and their function.
  private val marks = doubleArrayOf(-10.0, 0.0, 12.0, 24.0, 36.0)

  private fun ramp(vararg argb: Long) = argb.map { Color(it) }

  private val cardDark = ramp(0xFF7FB2FF, 0xFF5CD6FF, 0xFF7BE495, 0xFFFFC94A, 0xFFFF6B4A)
  private val cardLight = ramp(0xFF2F6FDB, 0xFF0A88B8, 0xFF2E9E55, 0xFFC77A00, 0xFFD0391E)
  private val sky = ramp(0xFF8FC4FF, 0xFF62D8FF, 0xFF84E8A0, 0xFFFFCB52, 0xFFFF7555)
  private val widgetLight = ramp(0xFF1D5FA8, 0xFF0E7490, 0xFF0E7A4E, 0xFFB4690E, 0xFFC23B22)

  private fun before(t: Double, ramp: List<Color>): Color {
    if (t <= marks[0]) return ramp[0]
    for (i in 1 until marks.size) if (t <= marks[i]) return lerp(ramp[i - 1], ramp[i], ((t - marks[i - 1]) / (marks[i] - marks[i - 1])).toFloat())
    return ramp.last()
  }

  /** Each degree reads at 4.5:1 on each ground, or at least as well as before where 4.5 could not be reached. */
  private fun readable(what: String, grounds: List<Color>, now: (Double) -> Color, was: (Double) -> Color) {
    for (d in degrees) for (g in grounds) {
      val t = d.toDouble()
      val c = TempScale.contrast(now(t), g)
      val old = TempScale.contrast(was(t), g)
      assertTrue("$what, $d °C on ${hex(g)}: ${"%.2f".format(c)} under 4.5", c >= 4.5)
      assertTrue("$what, $d °C on ${hex(g)}: ${"%.2f".format(c)}, before ${"%.2f".format(old)}", c >= minOf(4.5, old))
    }
  }

  private val themes =
    listOf(
      "Ciel Vigie" to AppPalette.Sky,
      "Nuit" to AppPalette.Night,
      "Clair" to AppPalette.Light,
      "Material You sombre" to AppPalette.you(darkColorScheme(), light = false),
      "Material You clair" to AppPalette.you(lightColorScheme(), light = true),
    )

  @Test
  fun `the boards of the Accueil read on their glass, their tiles, in every theme`() {
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val b = BoardPalette.current
      val was = if (palette.light) cardLight else cardDark
      readable(name, TempScale.withTiles(b.grounds, b.text, b.glowNight), { b.temperature(it) }, { before(it, was) })
    }
  }

  @Test
  fun `the other pages read on their glass, in every theme`() {
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val was = if (palette.light) cardLight else sky
      readable(name, palette.grounds, { VigieColors.temperature(it) }, { before(it, was) })
    }
  }

  @Test
  fun `the widgets read on their surfaces, in every style`() {
    for (style in WidgetStyle.entries) for (pct in listOf(30, 50, 95)) {
      val w = WidgetColors.resolve(WidgetAppearance(style = style, opacityPct = pct))
      val was = if (w.isLight) widgetLight else cardDark
      readable("$style $pct %", w.grounds, { w.temperature(it) }, { before(it, was) })
      readable("$style $pct %, the card's art", w.grounds, { w.boardPalette().temperature(it) }, { before(it, was) })
    }
  }

  /**
   * Where the figures of the widgets stand on their columns (the middle of a figure, the height of its column, dp): the strips of
   * the hours (192 or 206 tall, their figures 19 px over a curve from 48 to 92), of the days (236 to 264, 15 and 13 px around a
   * curve from 74 to 150), the frise (its figure under the icon, from the small one to the tall one).
   */
  private val widgetPlaces =
    listOf(192f to 37f, 192f to 60f, 206f to 81f, 206f to 100f, 236f to 57f, 236f to 110f, 264f to 133f, 264f to 165f) +
      listOf(40f to 33.4f, 52f to 33.4f, 60f to 43.8f, 110f to 43.8f, 120f to 56.9f, 200f to 56.9f, 120f to 73.8f)

  /** [g] under the glow [p] of a column [h] tall at [y] (its stops as drawn, at x/255). */
  private fun underGlow(g: Color, p: BoardPalette.GlowPaint, y: Float, h: Float): Color {
    val st = p.stops.map { (o, a) -> o to Math.round(a * 255) / 255f }
    val f = (y / h).coerceIn(0f, 1f)
    var a = st.last().second
    for (i in 1 until st.size) if (f <= st[i].first) {
      a = st[i - 1].second + (st[i].second - st[i - 1].second) * (f - st[i - 1].first) / (st[i].first - st[i - 1].first)
      break
    }
    return TempScale.mix(g, p.colour, a.toDouble())
  }

  /**
   * The figures of the widgets on the glow of their columns: at 4.5:1 on each ground wherever a colour can be (white or black
   * does); where none can (the glow of a sunny column brings the blue of « Sky », the grey of « System », to the middle grey: 1.5 %
   * of these cases), the best that can be, as white or black would; and never worse than the colour of the table, which fell
   * under 4.5 there (the review of 2026-12-20: -10° on a column of sun 0.6 at 2.8:1 in dark glass).
   */
  @Test
  fun `the figures of the widgets read on the glow of their columns, in every style`() {
    var bare = 0
    for (style in WidgetStyle.entries) for (pct in listOf(30, 50, 95)) {
      val w = WidgetColors.resolve(WidgetAppearance(style = style, opacityPct = pct))
      val pal = w.boardPalette()
      for (s in 0..10) for (day in listOf(true, false)) for ((h, y) in widgetPlaces) {
        val paint = pal.glowPaint(s / 10.0, day)
        val gs = w.grounds.flatMap { g -> listOf(y - 7, y + 7).map { underGlow(g, paint, it, h) } }
        for (d in -25..40) {
          val ink = pal.columnInk(d.toDouble(), s / 10.0, day, y, h)
          val worst = gs.minOf { TempScale.contrast(ink, it) }
          val table = gs.minOf { TempScale.contrast(pal.temperature(d.toDouble()), it) }
          val ends = maxOf(gs.minOf { TempScale.contrast(Color.White, it) }, gs.minOf { TempScale.contrast(Color.Black, it) })
          val what = "$style $pct % sun $s day $day $d °C at $y of $h: ${"%.2f".format(worst)}"
          if (ends >= 4.5) assertTrue(what, worst >= 4.5) else assertTrue("$what, ${"%.2f".format(ends)} at best", worst >= ends - 0.06)
          assertTrue("$what, the table ${"%.2f".format(table)}", worst >= minOf(4.5, table))
          if (table < 4.5 && ends >= 4.5) bare++
        }
      }
    }
    assertTrue(bare > 0)
  }

  @Test
  fun `a colour is made to read on grounds astride the middle grey, from either side`() {
    // The first ground just darker than the middle (white would read on it), the second light: only black reads on both.
    val grounds = listOf(Color(117, 117, 117), Color(170, 170, 170))
    assertTrue(TempScale.luminance(grounds[0]) < 0.18)
    val c = Color(0xFF8A6BFF)
    val out = TempScale.readableOn(c, grounds)
    assertTrue(grounds.all { TempScale.contrast(out, it) >= 4.5 })
    // Neither end reads on both: the best of the two, never the worse.
    val hard = listOf(Color(100, 100, 100), Color(170, 170, 170))
    val best = TempScale.readableOn(c, hard)
    val worst = hard.minOf { TempScale.contrast(best, it) }
    assertTrue(worst >= hard.minOf { TempScale.contrast(Color.Black, it) } - 0.01)
    assertTrue(worst > hard.minOf { TempScale.contrast(Color.White, it) })
  }

  @Test
  fun `the three read the one scale`() {
    for ((_, palette) in themes) {
      VigieColors.palette = palette
      val b = BoardPalette.current
      val table = TempScale.table(palette.tempTheme, palette.grounds)
      for (d in degrees) assertEquals(table.of(d.toDouble()), VigieColors.temperature(d.toDouble()))
      val boards = TempScale.table(palette.tempTheme, TempScale.withTiles(palette.grounds, b.text, b.glowNight))
      for (d in degrees) assertEquals(boards.of(d.toDouble()), b.temperature(d.toDouble()))
    }
  }
}

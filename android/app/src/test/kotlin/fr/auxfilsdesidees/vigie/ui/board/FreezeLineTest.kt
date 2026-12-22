package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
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
 * The line of 0 °C and the figures around it, as the card draws them since vigie-api #401 (merged 2026-12-20): the line gives way
 * to the figures written across it, and a figure of « Nuages » standing on two grounds (two columns, the edge of a night) reads on
 * each.
 */
class FreezeLineTest {
  @After
  fun backToTheSky() {
    VigieColors.palette = AppPalette.Sky
  }

  /** The palettes of the boards in the five themes of the app (as [BoardPalette.current] gives them). */
  private val boards: List<Pair<String, BoardPalette>>
    get() =
      listOf(
        "Ciel Vigie" to AppPalette.Sky,
        "Nuit" to AppPalette.Night,
        "Clair" to AppPalette.Light,
        "Material You sombre" to AppPalette.you(darkColorScheme(), light = false),
        "Material You clair" to AppPalette.you(lightColorScheme(), light = true),
      ).map { (name, palette) ->
        VigieColors.palette = palette
        name to BoardPalette.current
      }

  @Test
  fun `the line is drawn only where the curves go through 0 °C`() {
    assertTrue(crosses0(listOf(-1.0, 2.0)))
    assertTrue(crosses0(listOf(3.0, -0.1, 5.0)))
    // Touching 0 without going through it, or all on one side: no line.
    assertFalse(crosses0(listOf(0.0, 2.0, 5.0)))
    assertFalse(crosses0(listOf(-3.0, 0.0, -1.0)))
    assertFalse(crosses0(listOf(4.0, 8.0)))
    assertFalse(crosses0(listOf(-4.0, -8.0)))
    assertFalse(crosses0(emptyList()))
    assertNull(freezeLayout(listOf(0.0, 2.0, 5.0), 50f, 300f, emptyList()))
    assertNull(freezeLayout(listOf(-2.0, 0.0), 50f, 300f, emptyList()))
    val f = assertNotNullOf(freezeLayout(listOf(-2.0, 3.0), 50f, 300f, listOf(DayCurve.Box(100f, 40f, 30f, 18f))))
    assertEquals(50f, f.y, 0f)
    // Its dashes: 5 px each, 9 px apart, none in the figure across it (2 px off each side).
    assertEquals(freezeDashes(freezePieces(50f, 300f, listOf(DayCurve.Box(100f, 40f, 30f, 18f)))), f.dashes)
    assertTrue(f.dashes.all { (a, b) -> b - a <= 5f && b > a })
    assertTrue(f.dashes.none { (a, b) -> a < 132f && b > 98f })
    assertTrue(f.dashes.size > 25)
  }

  private fun <T> assertNotNullOf(v: T?): T {
    assertNotNull(v)
    return v!!
  }
  @Test
  fun `the box of a figure is as wide as its characters`() {
    // « -18° » at 16 px: two digits, the minus, the degree, and 2 px.
    val b = figureBox("-18°", 16f, 100f, 40f)
    assertEquals(16 * (0.56f * 2 + 0.55f + 0.38f) + 2, b.w, 1e-4f)
    assertEquals(100f - b.w / 2, b.x, 1e-4f)
    assertEquals(40f, b.y, 0f)
    assertEquals(19.2f, b.h, 1e-4f)
    assertTrue(figureBox("4°", 15f, 0f, 0f).w < figureBox("-4°", 15f, 0f, 0f).w)
    // The minus the app writes counts as the one of the keyboard.
    assertEquals(figureBox("-4°", 15f, 0f, 0f).w, figureBox("${HomeBoard.fmt(-4.0)}°", 15f, 0f, 0f).w, 0f)
  }

  @Test
  fun `the line gives way to the figures across it, 2 px off each side`() {
    // None: the line whole.
    assertEquals(listOf(0f to 300f), freezePieces(50f, 300f, emptyList()))
    // One across it: two pieces.
    assertEquals(listOf(0f to 98f, 132f to 300f), freezePieces(50f, 300f, listOf(DayCurve.Box(100f, 40f, 30f, 18f))))
    // One above it, one under it: the line whole.
    assertEquals(listOf(0f to 300f), freezePieces(50f, 300f, listOf(DayCurve.Box(100f, 20f, 30f, 18f), DayCurve.Box(150f, 60f, 30f, 18f))))
    // Two that overlap, out of order, and one at the left end: no piece of nothing.
    assertEquals(
      listOf(32f to 98f, 152f to 300f),
      freezePieces(50f, 300f, listOf(DayCurve.Box(120f, 45f, 30f, 18f), DayCurve.Box(100f, 40f, 30f, 18f), DayCurve.Box(0f, 45f, 30f, 10f))),
    )
  }

  @Test
  fun `the line is dashed, 5 px drawn and 4 left out, afresh after each figure`() {
    assertEquals(listOf(0f to 5f, 9f to 14f, 18f to 20f), freezeDashes(listOf(0f to 20f)))
    // The line between two days: 3 px drawn, 3 left out, drawn one by one (a plain line on Android 8 with a dash effect).
    assertEquals(listOf(0f to 3f, 6f to 9f, 12f to 15f, 18f to 20f), dashes(0f, 20f, 3f, 3f))
    assertEquals(listOf(4f to 7f, 10f to 11f), dashes(4f, 11f, 3f, 3f))
    assertTrue(dashes(5f, 5f, 3f, 3f).isEmpty())
    assertEquals(listOf(0f to 5f, 9f to 10f, 30f to 35f), freezeDashes(listOf(0f to 10f, 30f to 36f)))
    assertTrue(freezeDashes(emptyList()).isEmpty())
  }

  /**
   * The grounds under a figure of the days of « Nuages » whose middle is at [y] in a strip [h] tall: the paint [p] of its column
   * at the top and at the foot of the figure, then the layers [over], on each ground of the palette (as `tempOnGlow` reads them).
   */
  private fun grounds(pal: BoardPalette, p: BoardPalette.GlowPaint, y: Float, h: Float, over: List<Pair<Color, Float>>): List<Color> {
    val st = p.stops.map { (o, a) -> o to Math.round(a * 255) / 255f }
    fun at(yy: Float): Float {
      val f = (yy / h).coerceIn(0f, 1f)
      for (i in 1 until st.size) if (f <= st[i].first) return st[i - 1].second + (st[i].second - st[i - 1].second) * (f - st[i - 1].first) / (st[i].first - st[i - 1].first)
      return st.last().second
    }
    return pal.grounds.flatMap { g -> listOf(y - 7, y + 7).map { yy -> (listOf(p.colour to at(yy)) + over).fold(g) { u, (k, o) -> TempScale.mix(u, k, o.toDouble()) } } }
  }

  /**
   * Where the figures of the days of « Nuages » stand (`drawAiryDays`): the curve from y = 80 to 156 (plus the row of the hours
   * of sunshine), the peaks 27 px over it, 16 px tall, the dips 7 px under it, 14 px tall; the middle of a figure 0.6 of its size
   * down. The strip is 241 px tall, 288 with the sunshine, the rain and the gusts.
   */
  private val places = listOf(241f to 0f, 288f to 15f).flatMap { (h, sh) -> listOf(80 - 27 + 16 * 0.6f, 100f, 130f, 156 + 7 + 14 * 0.6f).map { h to it + sh } }

  @Test
  fun `a figure astride two columns reads on the glow of both, in every theme`() {
    // The ink of one column alone fails on the other somewhere: the second column is not read for nothing.
    var apart = 0
    for ((name, pal) in boards) {
      val paints = listOf(pal.glowPaint(1.0, true), pal.glowPaint(0.0, true), pal.glowPaint(0.5, true), pal.glowPaint(0.3, false))
      for (a in paints) for (b in paints) if (a !== b) for ((h, y) in places) for (d in -25..40) {
        val ink = pal.tempOnGlow(d.toDouble(), listOf(a, b), y, h, listOf(emptyList()))
        for (p in listOf(a, b)) for (g in grounds(pal, p, y, h, emptyList())) assertTrue("$name $d °C at $y", TempScale.contrast(ink, g) >= 4.5)
        val alone = pal.tempOnGlow(d.toDouble(), listOf(a), y, h, listOf(emptyList()))
        if (grounds(pal, b, y, h, emptyList()).any { TempScale.contrast(alone, it) < 4.5 }) apart++
      }
    }
    assertTrue("no case where the second column matters", apart > 0)
  }

  @Test
  fun `a figure astride the edge of a night reads with and without its band, in every theme`() {
    var apart = 0
    for ((name, pal) in boards) {
      val band = listOf(pal.night.copy(alpha = 1f) to pal.night.alpha)
      for (sun in listOf(1.0, 0.5, 0.0)) {
        val glow = pal.glowPaint(sun, true)
        for ((h, y) in places) for (d in -25..40) {
          val ink = pal.tempOnGlow(d.toDouble(), listOf(glow), y, h, listOf(band, emptyList()))
          for (over in listOf(band, emptyList())) for (g in grounds(pal, glow, y, h, over)) assertTrue("$name $d °C at $y", TempScale.contrast(ink, g) >= 4.5)
          val night = pal.tempOnGlow(d.toDouble(), listOf(glow), y, h, listOf(band))
          if (grounds(pal, glow, y, h, emptyList()).any { TempScale.contrast(night, it) < 4.5 }) apart++
        }
      }
    }
    assertTrue("no case where the edge of the night matters", apart > 0)
  }

  @Test
  fun `what lies under a figure of the days, the night and the veil`() {
    val pal = BoardPalette.Dark
    // Two days 100 px wide, 2 °C then -3 °C; the night of the first from noon (50 px), of the second until 6 h.
    val t0 = 1_000_000L
    val s =
      DayCurve.Series(
        (0 until 48).map { DayCurve.Hour(t0 + it * 3600L, if (it < 24) 20 else -30) },
        LongArray(3) { t0 + it * 86_400L },
        2,
        listOf(DayCurve.Extremes(2.0, 2.0), DayCurve.Extremes(-3.0, -3.0)),
        listOf(listOf(DayCurve.Span(t0 + 12 * 3600L, t0 + 24 * 3600L)), listOf(DayCurve.Span(t0 + 24 * 3600L, t0 + 30 * 3600L))),
        emptyList(),
      )
    val f = CurveFrame(s, 0, 2, 100f, { (100 - it * 10).toFloat() }, 50f, 200f)
    val g = FigureGrounds(pal, f)
    val band = pal.night.copy(alpha = 1f) to pal.night.alpha
    // Inside a band, 13 px each side and 7 px up and down: on it only.
    assertEquals(listOf(band), g.nightsAt(75f, 100f))
    // Astride its edge (at 50 px): on it and beside it.
    assertEquals(listOf(band, null), g.nightsAt(45f, 100f))
    // Far from it, or over the top of the zone: none.
    assertEquals(listOf(null), g.nightsAt(20f, 100f))
    assertEquals(listOf(null), g.nightsAt(75f, 30f))
    // A figure under the curve reads through its veil, at its top and at its foot: a set each, in the colour of its degree.
    val under = g.sets(-3.0, 20f, 150f, true)
    assertEquals(2, under.size)
    assertTrue(under.all { set -> set.any { it.first == pal.temperature(-3.0) && it.second > 0f } })
    assertTrue(under[0].last().second > under[1].last().second)
    // Over it, no veil.
    assertEquals(listOf(emptyList<Pair<Color, Float>>()), g.sets(-3.0, 20f, 150f, false))
    // Astride the edge of a night and under the curve: the four grounds.
    assertEquals(4, g.sets(-3.0, 45f, 150f, true).size)
  }

  @Test
  fun `a figure across the edge of two days reads on both, the ink of the days`() {
    // A case at least where the ink of the first day alone is not the one of both: the second is not read for nothing.
    var apart = 0
    for ((name, pal) in boards) for ((a, b) in listOf(1.0 to 0.0, 0.0 to 1.0, 0.5 to 0.0, 0.0 to 0.5, 1.0 to 0.3)) {
      val ink = daysInk(pal, listOf(day(a), day(b), day(0.5)), 100f, 241f)
      val left = pal.glowPaint(a, true)
      val right = pal.glowPaint(b, true)
      for (d in -25..40) for (y in listOf(70f, 100f, 130f, 170f)) {
        val t = d.toDouble()
        // 5 px left of the edge: both columns; in the middle of the first: that one alone.
        val both = pal.tempOnGlow(t, listOf(left, right), y, 241f, listOf(emptyList()))
        assertEquals("$name $a $b $d °C at $y", both, ink(t, 95f, y, listOf(emptyList())))
        assertEquals("$name $a $b $d °C at $y", pal.tempOnGlow(t, listOf(left), y, 241f, listOf(emptyList())), ink(t, 50f, y, listOf(emptyList())))
        if (both != pal.tempOnGlow(t, listOf(left), y, 241f, listOf(emptyList()))) apart++
      }
    }
    assertTrue("no case where the second day matters", apart > 0)
  }

  private fun day(sun: Double) = HomeBoard.DayColumn("lun.", "lun.", null, 4.0, 0.0, null, null, null, null, null, sun)

  @Test
  fun `the inks worked out are kept by their grounds too`() {
    val a = BoardPalette.Dark
    VigieColors.palette = AppPalette.Sky
    val b = a.copy(grounds = BoardPalette.current.grounds)
    assertTrue(a.grounds != b.grounds)
    var apart = 0
    for (t in -20..38) for (sun in listOf(0.6, 1.0)) for (y in listOf(30f, 60f, 120f)) {
      val v = t.toDouble()
      if (a.temperature(v) != b.temperature(v)) continue
      if (a.tempOnGlow(v, a.glowPaint(sun, true), y, 241f) != b.tempOnGlow(v, b.glowPaint(sun, true), y, 241f)) apart++
    }
    assertTrue("no case where the grounds change the ink", apart > 0)
  }

  @Test
  fun `the inks worked out are kept within bounds`() {
    val pal = BoardPalette.Dark
    for (i in 0 until 3000) pal.tempOnGlow(-25 + i % 66 * 1.0, pal.glowPaint(i / 3000.0, true), 30f + i % 97, 241f)
    assertTrue(BoardPalette.glowInksKept() <= 1024)
  }
}

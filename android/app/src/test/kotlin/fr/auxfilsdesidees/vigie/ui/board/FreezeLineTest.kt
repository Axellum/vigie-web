package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The line of 0 °C and the figures around it, as the card draws them since vigie-api #401 (merged 2026-12-20): the line gives way
 * to the figures written across it, and a figure of « Nuages » standing on two grounds (two columns, the edge of a night) reads on
 * each.
 */
class FreezeLineTest {
  @Test
  fun `the box of a figure is as wide as its characters`() {
    // « -18° » at 16 px: two digits, the minus, the degree, and 2 px.
    val b = figureBox("-18°", 16f, 100f, 40f)
    assertEquals(16 * (0.56f * 2 + 0.55f + 0.38f) + 2, b.w, 1e-4f)
    assertEquals(100f - b.w / 2, b.x, 1e-4f)
    assertEquals(40f, b.y, 0f)
    assertEquals(19.2f, b.h, 1e-4f)
    assertTrue(figureBox("4°", 15f, 0f, 0f).w < figureBox("-4°", 15f, 0f, 0f).w)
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
  fun `a figure astride two columns reads on the glow of both`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      val sunny = pal.glowPaint(1.0, true)
      val cloudy = pal.glowPaint(0.0, true)
      for ((h, y) in places) for (d in -25..40) {
        val ink = pal.tempOnGlow(d.toDouble(), listOf(sunny, cloudy), y, h, listOf(emptyList()))
        for (p in listOf(sunny, cloudy)) for (g in grounds(pal, p, y, h, emptyList())) assertTrue("${pal.theme} $d °C at $y", TempScale.contrast(ink, g) >= 4.5)
      }
    }
  }

  @Test
  fun `a figure astride the edge of a night reads with and without its band`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      val sunny = pal.glowPaint(1.0, true)
      val band = listOf(pal.night.copy(alpha = 1f) to pal.night.alpha)
      for ((h, y) in places) for (d in -25..40) {
        val ink = pal.tempOnGlow(d.toDouble(), listOf(sunny), y, h, listOf(band, emptyList()))
        for (over in listOf(band, emptyList())) for (g in grounds(pal, sunny, y, h, over)) assertTrue("${pal.theme} $d °C at $y", TempScale.contrast(ink, g) >= 4.5)
      }
    }
  }
}

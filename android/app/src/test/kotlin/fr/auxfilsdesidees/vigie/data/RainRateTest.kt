package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.dayBarColour
import fr.auxfilsdesidees.vigie.ui.board.RainSpan
import fr.auxfilsdesidees.vigie.ui.board.rainBars
import fr.auxfilsdesidees.vigie.ui.board.rainVeils
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.widget.WidgetAppearance
import fr.auxfilsdesidees.vigie.widget.WidgetColors
import fr.auxfilsdesidees.vigie.widget.WidgetStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one scale of the words of a rain rate, the API's (vigie-api ADR 0101), and the colours drawn from it. */
class RainRateTest {
  private val limits = listOf(1.9, 2.0, 7.9, 8.0)

  @Test
  fun `light under 2 mm per hour, moderate under 8, heavy from 8`() {
    assertEquals(listOf(RainRate.Level.Light, RainRate.Level.Moderate, RainRate.Level.Moderate, RainRate.Level.Heavy), limits.map { RainRate.level(it) })
    assertEquals(RainRate.Level.Light, RainRate.level(0.0))
  }

  @Test
  fun `a day's rain takes the class of its wettest hour, never of its total`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      // 40 mm by 3 mm an hour at most: the blue of 3 mm/h, not the red of 40.
      assertEquals(pal.rainOf(3.0), dayBarColour(pal, 40.0, 3.0))
      assertEquals(pal.rainOf(0.1), dayBarColour(pal, 5.0, null))
      // Under 0.5 mm, or unknown, the bar is hollow.
      assertEquals(listOf(pal.hollow, pal.hollow), listOf(null, 0.4).map { dayBarColour(pal, it, 0.3) })
    }
  }

  @Test
  fun `a day whose hours miss its rain is coloured by its total over 24 hours at least`() {
    assertEquals(3.0, HomeBoard.dayRate(40.0, 3.0)!!, 0.0)
    assertEquals(2.0, HomeBoard.dayRate(48.0, null)!!, 0.0) // beyond the hours of a ski area
    assertEquals(0.5, HomeBoard.dayRate(12.0, 0.0)!!, 0.0) // today, its rain already fallen
    assertNull(HomeBoard.dayRate(null, null))
  }

  @Test
  fun `the days of the board and of the widget carry the rate of their wettest hour`() {
    val p = VigieParser.point(javaClass.getResource("/point_brest_details.json")!!.readText())
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14)
    val peaks = HomeBoard.dayRainPeaks(p, now)
    assertTrue(days.any { (it.rainPeak ?: 0.0) >= 0.5 })
    for (d in days) {
      val hour = peaks[HomeBoard.dayOf(d.date)!!] ?: 0.0
      assertTrue(d.date, (d.rainPeak ?: 0.0) >= hour)
      assertTrue(d.date, (d.rainPeak ?: 0.0) >= (d.rainMm ?: 0.0) / 24)
    }
    assertEquals(days.map { it.rainPeak }, HomeBoard.dayRainPeaks(p, now, days))
  }

  @Test
  fun `the veil of a strip is drawn in the colours its legend shows`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light))
      for (r in HomeBoard.RAIN_SCALE) {
        val veil = rainVeils(listOf(RainSpan(0, 3600, r)), { it / 100f }, 60f, 30f, pal::rainOf).single()
        assertTrue("${pal.theme} $r", veil.stops.all { it.second in rainBars(pal.theme) && it.second == pal.rainOf(r) })
      }
  }

  @Test
  fun `the boards and the widgets colour a rate on the same scale`() {
    val rates = HomeBoard.RAIN_SCALE.toList()
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      assertEquals(rainBars(pal.theme), rates.map { pal.rainOf(it) })
      assertEquals(pal.rainOf(0.1), pal.rainOf(0.04))
      assertEquals(pal.rainOf(16.0), pal.rainOf(31.9))
    }
    for (style in WidgetStyle.entries) {
      val c = WidgetColors.resolve(WidgetAppearance(style, 50), systemDark = true)
      assertEquals(style.name, rainBars(if (c.isLight) TempScale.Theme.Light else TempScale.Theme.Dark), rates.map { c.rainOf(it) })
      for (r in rates) for (g in c.grounds) assertTrue("${style.name} $r", TempScale.contrast(c.rainInk(r), g) >= 4.5)
    }
  }

  @Test
  fun `in the light theme each bar stands out from the white, the blues in order`() {
    val white = androidx.compose.ui.graphics.Color.White
    val c = rainBars(TempScale.Theme.Light).map { TempScale.contrast(it, white) }
    assertTrue("$c", c.all { it >= 1.9 })
    // The blues go from the palest to the deepest.
    assertEquals(c.take(6).sorted(), c.take(6))
    assertEquals(8, rainBars(TempScale.Theme.Light).toSet().size)
  }
}

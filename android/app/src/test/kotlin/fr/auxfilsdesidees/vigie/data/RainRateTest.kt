package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.dayBarColour
import fr.auxfilsdesidees.vigie.widget.WidgetAppearance
import fr.auxfilsdesidees.vigie.widget.WidgetColors
import fr.auxfilsdesidees.vigie.widget.WidgetStyle
import org.junit.Assert.assertEquals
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
  fun `a day's amount is coloured over 6 hours, as the card: moderate from 12 mm, heavy from 48`() {
    val days = listOf(11.9, 12.0, 47.9, 48.0)
    assertEquals(listOf(RainRate.Level.Light, RainRate.Level.Moderate, RainRate.Level.Moderate, RainRate.Level.Heavy), days.map { RainRate.level(RainRate.ofDay(it)) })
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      assertEquals(listOf(pal.rainLight, pal.rain, pal.rain, pal.rainHeavy), days.map { dayBarColour(pal, it) })
      // Under 0.5 mm, or unknown, the bar is hollow.
      assertEquals(listOf(pal.hollow, pal.hollow, pal.rainLight), listOf(null, 0.4, 0.5).map { dayBarColour(pal, it) })
    }
  }

  @Test
  fun `the boards and the widgets colour a rate by its word`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) assertEquals(listOf(pal.rainLight, pal.rain, pal.rain, pal.rainHeavy), limits.map { pal.rainOf(it) })
    for (style in WidgetStyle.entries) {
      val c = WidgetColors.resolve(WidgetAppearance(style, 50), systemDark = true)
      assertEquals(style.name, listOf(c.rainLight, c.rain, c.rain, c.rainHeavy), limits.map { c.rainOf(it) })
    }
  }
}

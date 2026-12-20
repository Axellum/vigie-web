package fr.auxfilsdesidees.vigie.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.widget.WidgetColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The colours of the temperature: one scale for the whole app ([TempScale]), read by the boards of the Accueil, the other pages
 * and the widgets. Before it, each kept its own table of five colours and its own function (the widgets two: their glass, and
 * the card's art drawn on it); those are frozen here, so that the scale is proven to give the very same colours, every quarter
 * of a degree, in every theme.
 */
class TempScaleTest {
  @After
  fun backToTheSky() {
    VigieColors.palette = AppPalette.Sky
  }

  // ----------------------------------------------------------------------------------- the tables as they were (2026-12-20)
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

  /** From −40 to +50 °C by a quarter of a degree: every mark, between them, and beyond both ends. */
  private val degrees = (-160..200).map { it / 4.0 }

  private fun widget(light: Boolean): WidgetColors {
    val c = Color.Gray
    return WidgetColors(light, c, c, c, Color.White, c, c, c, c, c, c, c, c, c, c, c, c, c, c, c, c, c, false)
  }

  @Test
  fun `the boards of the Accueil keep their colours`() {
    for (t in degrees) {
      assertEquals("dark, $t °C", before(t, cardDark), BoardPalette.Dark.temperature(t))
      assertEquals("light, $t °C", before(t, cardLight), BoardPalette.Light.temperature(t))
    }
    assertEquals(BoardPalette.Dark.t2, BoardPalette.Dark.temperature(null))
    assertEquals(BoardPalette.Light.t2, BoardPalette.Light.temperature(null))
  }

  @Test
  fun `the other pages keep theirs, in every theme`() {
    val themes =
      listOf(
        AppPalette.Sky to sky,
        AppPalette.Night to sky,
        AppPalette.you(darkColorScheme(), light = false) to sky,
        AppPalette.Light to cardLight,
        AppPalette.you(lightColorScheme(), light = true) to cardLight,
      )
    for ((palette, ramp) in themes) {
      VigieColors.palette = palette
      for (t in degrees) assertEquals("$t °C", before(t, ramp), VigieColors.temperature(t))
      assertEquals(VigieColors.Text, VigieColors.temperature(null))
    }
  }

  @Test
  fun `the widgets keep theirs, on dark glass and on light`() {
    val dark = widget(light = false)
    val light = widget(light = true)
    for (t in degrees) {
      assertEquals("dark, $t °C", before(t, cardDark), dark.temperature(t))
      assertEquals("light, $t °C", before(t, widgetLight), light.temperature(t))
      // The card's art drawn on the widget (its icon, its strips) reads the board palette of its glass.
      assertEquals("art on dark, $t °C", before(t, cardDark), dark.boardPalette().temperature(t))
      assertEquals("art on light, $t °C", before(t, widgetLight), light.boardPalette().temperature(t))
    }
    assertEquals(dark.text, dark.temperature(null))
  }

  @Test
  fun `the three read the one scale`() {
    VigieColors.palette = AppPalette.Light
    for (t in degrees) {
      assertEquals(TempScale.colour(t, TempScale.Ramp.CardDark), BoardPalette.Dark.temperature(t))
      assertEquals(TempScale.colour(t, TempScale.Ramp.CardLight), BoardPalette.Light.temperature(t))
      assertEquals(TempScale.colour(t, TempScale.Ramp.CardLight), VigieColors.temperature(t))
      assertEquals(TempScale.colour(t, TempScale.Ramp.CardDark), widget(light = false).temperature(t))
      assertEquals(TempScale.colour(t, TempScale.Ramp.WidgetLight), widget(light = true).temperature(t))
      assertEquals(TempScale.colour(t, TempScale.Ramp.WidgetLight), widget(light = true).boardPalette().temperature(t))
    }
    VigieColors.palette = AppPalette.Sky
    for (t in degrees) assertEquals(TempScale.colour(t, TempScale.Ramp.Sky), VigieColors.temperature(t))
  }
}

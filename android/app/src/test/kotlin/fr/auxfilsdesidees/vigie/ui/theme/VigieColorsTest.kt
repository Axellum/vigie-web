package fr.auxfilsdesidees.vigie.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import fr.auxfilsdesidees.vigie.data.AppTheme
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VigieColorsTest {
  @After
  fun backToTheSky() {
    VigieColors.palette = AppPalette.Sky
  }

  /** The contrast ratio of WCAG between two opaque colours. */
  private fun contrast(a: Color, b: Color): Double {
    val (l1, l2) = listOf(a.luminance() + 0.05, b.luminance() + 0.05).sortedDescending()
    return l1 / l2
  }

  @Test
  fun `the blue sky keeps the colours of the charter`() {
    assertEquals(Color(0xFF123F7D), VigieColors.SkyTop)
    assertEquals(Color(0xFFF6F8FB), VigieColors.Text)
    assertEquals(Color(0xFFFFC857), VigieColors.Accent)
    assertEquals(Color.White, VigieColors.Ink)
    assertFalse(VigieColors.light)
  }

  @Test
  fun `every page reads the theme chosen, and the boards with it`() {
    VigieColors.palette = AppPalette.Light
    assertTrue(VigieColors.light)
    assertEquals(Color(0xFF12171C), VigieColors.Text)
    assertEquals(Color(0xFF12171C), VigieColors.Ink)
    assertEquals(Color(0xFFC22F2F), VigieColors.warning("RED"))
    assertEquals(BoardPalette.Light, BoardPalette.current)
    VigieColors.palette = AppPalette.Night
    assertFalse(VigieColors.light)
    assertEquals(Color(0xFF0A1220), VigieColors.SkyTop)
    assertEquals(BoardPalette.Dark, BoardPalette.current)
  }

  @Test
  fun `the text of the new themes reads well on their pages`() {
    // « Ciel Vigie » is the charter as it was (its third text is written on the glass, darker than its sky).
    for (p in listOf(AppPalette.Night, AppPalette.Light)) {
      for (bg in listOf(p.skyTop, p.skyBottom)) {
        assertTrue("text on ${p.skyTop}", contrast(p.text, bg) >= 7.0)
        assertTrue("text2 on ${p.skyTop}", contrast(p.text2, bg) >= 4.5)
        assertTrue("text3 on ${p.skyTop}", contrast(p.text3, bg) >= 4.5)
      }
    }
    // The accent of « Clair » is written on white: a blue that reads, and a white on it.
    assertTrue(contrast(AppPalette.Light.accent, Color.White) >= 4.5)
    assertTrue(contrast(AppPalette.Light.onPill, AppPalette.Light.accent) >= 4.5)
  }

  @Test
  fun `Material You takes the colours of the wallpaper and keeps those of a meaning`() {
    val dark = darkColorScheme(primary = Color(0xFF7CD7C3), surface = Color(0xFF1A2321), onSurface = Color(0xFFDEE4E1))
    val p = paletteOf(AppTheme.You, light = false, scheme = dark)
    assertEquals(Color(0xFF7CD7C3), p.accent)
    assertEquals(Color(0xFF1A2321), p.skyTop)
    assertEquals(Color(0xFFDEE4E1), p.text)
    assertEquals(AppPalette.Night.poor, p.poor)
    VigieColors.palette = p
    assertEquals(BoardPalette.Dark.copy(accent = Color(0xFF7CD7C3)), BoardPalette.current)
    val light = paletteOf(AppTheme.You, light = true, scheme = lightColorScheme(primary = Color(0xFF006B5D)))
    assertTrue(light.light)
    assertEquals(AppPalette.Light.rain, light.rain)
    VigieColors.palette = light
    assertEquals(BoardPalette.Light.copy(accent = Color(0xFF006B5D)), BoardPalette.current)
  }

  @Test
  fun `the temperatures take the ramp of the theme`() {
    assertEquals(Color(0xFF84E8A0), VigieColors.temperature(12.0))
    VigieColors.palette = AppPalette.Light
    assertEquals(Color(0xFF2E9E55), VigieColors.temperature(12.0))
    assertEquals(Color(0xFF2F6FDB), VigieColors.temperature(-20.0))
    assertEquals(Color(0xFFD0391E), VigieColors.temperature(40.0))
    assertEquals(VigieColors.Text, VigieColors.temperature(null))
  }
}

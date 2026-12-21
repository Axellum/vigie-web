package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** The rain of an hour on the frise of the Heures tab, in the colour of its word: light under 2 mm, heavy from 8 (the API's). */
class HoursRainColourTest {
  @After
  fun reset() {
    VigieColors.palette = AppPalette.Sky
  }

  @Test
  fun `an hour's rain takes the colour of its word in each theme`() {
    for (palette in listOf(AppPalette.Sky, AppPalette.Night, AppPalette.Light)) {
      VigieColors.palette = palette
      assertEquals(3, setOf(VigieColors.RainLight, VigieColors.Rain, VigieColors.RainHeavy).size)
      assertEquals(
        listOf(VigieColors.RainLight, VigieColors.Rain, VigieColors.Rain, VigieColors.RainHeavy),
        listOf(1.9, 2.0, 7.9, 8.0).map { hourRainColour(it) },
      )
    }
  }
}

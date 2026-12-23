package fr.auxfilsdesidees.vigie.ui.map

import org.junit.Assert.assertEquals
import org.junit.Test

class TripFootTest {
  @Test
  fun `the trip's panel stops over the summary, or the buttons upright, and takes their place over a keyboard`() {
    assertEquals(900, tripFoot(summary = 900, buttons = 460, wide = false, typing = false))
    assertEquals(500, tripFoot(summary = 500, buttons = 460, wide = true, typing = false))
    assertEquals(460, tripFoot(summary = 0, buttons = 460, wide = false, typing = false))
    // Sideways the panel is left of the buttons.
    assertEquals(0, tripFoot(summary = 0, buttons = 460, wide = true, typing = false))
    assertEquals(0, tripFoot(summary = 900, buttons = 460, wide = false, typing = true))
  }
}

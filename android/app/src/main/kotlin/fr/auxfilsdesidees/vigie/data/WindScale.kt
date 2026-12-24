package fr.auxfilsdesidees.vigie.data

/**
 * The one scale of the strength of the wind, wherever the app gives it a colour (the owner, 2026-12-20: « C »): six steps on
 * Beaufort's, force 4 to 9 and more, for the mean wind and the gusts alike, the same as the Home Assistant card's. Under the first
 * step a figure keeps the colour of its text (grey where the drawing needs one). Always in km/h, whatever the unit shown. The waves
 * have colours of their own.
 */
object WindScale {
  /** From what speed each step starts, km/h. */
  val STEPS = listOf(20, 29, 39, 50, 62, 75)

  /** The colours of the steps (RGB) in a dark theme and in a light one: grey blue (the owner, 2026-12-23), yellow, orange, brick, pink, purple. */
  val DARK = listOf(0xA6C8C4, 0xE3CF63, 0xF4A64A, 0xF4795A, 0xF0587A, 0xD45FC0)
  val LIGHT = listOf(0x476B72, 0x8A6A00, 0xB45309, 0xC42B2B, 0xB3123F, 0xA21CAF)

  /** The same hues, darker under white figures: the band of the drawn sky. The first one is a wind under the first step. */
  val BAND = listOf(0x2E3A4E, 0x4C6266, 0x6D6330, 0x845A28, 0x9C4D3A, 0xA83E55, 0x99448A)

  /** A badge of the map under the first step (over the dark map). */
  const val CALM = 0xA9B8C6

  /** The step a speed reaches: 1 to 6, 0 under the first. */
  fun step(kmh: Double): Int = STEPS.count { kmh >= it }

  /** The step of a speed as the name of a tone of the boards (« wind3 »); null under the first. */
  fun tone(kmh: Double): String? = step(kmh).takeIf { it > 0 }?.let { "wind$it" }

  /** The same for the value of a tile: the ink of its text under the first step. */
  fun tileTone(kmh: Double): String = tone(kmh) ?: "text"
}

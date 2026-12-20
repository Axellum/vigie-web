package fr.auxfilsdesidees.vigie.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * The colours of the temperature, one scale for the whole app: the boards of the Accueil (`BoardPalette.temperature`), the other
 * pages ([VigieColors.temperature]) and the widgets (`WidgetColors.temperature`) all take the colour of a value here, so that a
 * colour changed here changes everywhere. A [Ramp] holds a colour at each of [MARKS]; a value between two marks takes a mix of
 * their colours, one beyond the ends the colour of the end.
 */
object TempScale {
  /** The marks of every ramp, in °C. */
  private val MARKS = doubleArrayOf(-10.0, 0.0, 12.0, 24.0, 36.0)

  /** The ramps, one colour at each of [MARKS]. */
  enum class Ramp(vararg argb: Long) {
    /** The dark theme of the Home Assistant card (`PALETTES.dark` of `vigie-card.js`): the boards in a dark theme, the widgets on dark glass. */
    CardDark(0xFF7FB2FF, 0xFF5CD6FF, 0xFF7BE495, 0xFFFFC94A, 0xFFFF6B4A),

    /** The light theme of the card (`PALETTES.light`): the boards and the other pages in a light theme. */
    CardLight(0xFF2F6FDB, 0xFF0A88B8, 0xFF2E9E55, 0xFFC77A00, 0xFFD0391E),

    /** The charter's « Ciel », a little paler: the other pages in « Ciel Vigie », « Nuit » and Material You in dark. */
    Sky(0xFF8FC4FF, 0xFF62D8FF, 0xFF84E8A0, 0xFFFFCB52, 0xFFFF7555),

    /** The widgets on light glass, deeper, to read on its translucent white. */
    WidgetLight(0xFF1D5FA8, 0xFF0E7490, 0xFF0E7A4E, 0xFFB4690E, 0xFFC23B22);

    val colours: List<Color> = argb.map { Color(it) }
  }

  /** The colour of [t] °C on [ramp]. */
  fun colour(t: Double, ramp: Ramp): Color {
    val c = ramp.colours
    if (t <= MARKS[0]) return c[0]
    for (i in 1 until MARKS.size) if (t <= MARKS[i]) return lerp(c[i - 1], c[i], ((t - MARKS[i - 1]) / (MARKS[i] - MARKS[i - 1])).toFloat())
    return c.last()
  }
}

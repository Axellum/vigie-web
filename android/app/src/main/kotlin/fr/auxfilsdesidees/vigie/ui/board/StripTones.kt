package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.theme.TempScale

/*
 * The figures of the strips of the Accueil in the colours of their steps, as the Home Assistant card's since vigie-api #403
 * (the owner, 2026-12-20: « A, the digit coloured », « steps yes, no setting »): only the figure takes the colour of its step, it
 * is still written, and under the first step it keeps the colour of its text. The steps are the card's `SCALES`: the wind and
 * the gusts on [WindScale], the rain of an hour in the blues of the drawn sky, the chance of rain from 30 and 60 % in
 * the first two of them, the sunshine of a day from 1, 3 and 6 hours in golds, the fresh snow from 1, 5 and 20 cm in
 * lavenders. Each colour is made to read at 4.5:1 on the grounds of the strips ([BoardPalette.stripTone]).
 *
 * A file with nothing of Android in it, so that the tests on the JVM read it.
 */

/** A kind of figure of the strips with steps of colour: its bounds, from the lowest, and its colours in each theme. */
internal enum class Step(val from: DoubleArray, private val dark: List<Int>, private val light: List<Int>) {
  /** The wind, on the one scale of the app ([WindScale]). */
  Wind(WIND_FROM, WindScale.DARK, WindScale.LIGHT),

  /** The gusts, on the steps of the wind. */
  Gust(WIND_FROM, WindScale.DARK, WindScale.LIGHT),

  /**
   * The rain of an hour in mm/h, on the bounds of the radar but in blues ([RAIN_RGB]); in the light theme the first one from the
   * owner's blue ([RAIN_LIGHT_RGB]).
   */
  Rain(HomeBoard.RAIN_SCALE, RAIN_RGB, RAIN_LIGHT_RGB),

  /** The chance of rain in %, from 30 and 60 % in the first two blues of the rain. */
  Chance(doubleArrayOf(30.0, 60.0), RAIN_RGB.take(2), RAIN_LIGHT_RGB.take(2)),

  /** The sunshine of a day in hours, from 1, 3 and 6 hours in three golds. */
  Sun(doubleArrayOf(1.0, 3.0, 6.0), SUN_RGB, SUN_RGB),

  /** The fresh snow of a day in cm, from 1, 5 and 20 cm in three lavenders (apart from the blues of the rain). */
  Snow(doubleArrayOf(1.0, 5.0, 20.0), SNOW_RGB, SNOW_RGB);

  /** The step [v] reaches (0 the first), -1 under the first (the card's `scaleColour`). */
  fun index(v: Double): Int = from.count { v >= it } - 1

  /** The colours of the steps in [theme], before they are made readable. */
  fun raw(theme: TempScale.Theme): List<Color> = (if (theme == TempScale.Theme.Light) light else dark).map(TempScale::rgb)
}

/**
 * The one scale of the rain outside the map (the owner, 2026-12-22: the rain in blue everywhere but on the page of the map, which
 * keeps the radar's colours and its legend): blues up to 16 mm/h, orange from there and red from 32, one per class of
 * [HomeBoard.RAIN_SCALE]. The card's `SKY_RAIN`.
 */
internal val RAIN_RGB = listOf(0xCFE6FF, 0xA0CCFF, 0x70B0FF, 0x4A94FF, 0x2F78F2, 0x3A5BDD, 0xFF8C42, 0xEF4452)

/**
 * The same as figures are coloured in the light theme: the first one from the owner's blue (2026-12-21, « A #356d8b »), the next ones
 * frank blues that deepen, the pale ones made readable there being greys. The chance of 30 % takes the first too, the same class.
 */
internal val RAIN_LIGHT_RGB = listOf(0x356D8B, 0x2C68A0, 0x2966B4, 0x2A62C4, 0x2A5CCF, 0x3A5BDD, 0xC2570F, 0xC62838)

/** The same as the bars are filled in the light theme: the palest blues deeper, or they are lost on white; the order is kept. */
internal val RAIN_BARS_LIGHT_RGB = listOf(0x8FBDF0, 0x6FA9F0, 0x5098F2, 0x3A84EE, 0x2A6CE0, 0x3A5BDD, 0xE8702A, 0xD93645)

private val RAIN_BARS_DARK = RAIN_RGB.map(TempScale::rgb)
private val RAIN_BARS_LIGHT = RAIN_BARS_LIGHT_RGB.map(TempScale::rgb)

/** The colours of the bars of the rain in [theme], one per class of [HomeBoard.RAIN_SCALE]. */
internal fun rainBars(theme: TempScale.Theme): List<Color> = if (theme == TempScale.Theme.Light) RAIN_BARS_LIGHT else RAIN_BARS_DARK

/** The colour of the bar of a rain of [mmH] mm per hour in [theme]; the first class under it. */
internal fun rainBar(theme: TempScale.Theme, mmH: Double): Color = rainBars(theme)[HomeBoard.radarClass(mmH).coerceIn(0, 7)]

private val WIND_FROM = WindScale.STEPS.map { it.toDouble() }.toDoubleArray()

/** The colours of the classes of the waves ([SeaScene.WAVE_STEPS]), their own since the wind has its scale (the card's `WAVE_TONES`). */
private val WAVE_DARK = listOf(0x3A9BB5, 0x4F7FD0, 0x8D5FCF, 0xD04A8C).map(TempScale::rgb)
private val WAVE_LIGHT = listOf(0x3F9FB8, 0x2F5FA8, 0x6B3FA0, 0xB0287A).map(TempScale::rgb)

/** The colours of the waves in [theme], before they are made readable. */
internal fun waveTones(theme: TempScale.Theme): List<Color> = if (theme == TempScale.Theme.Light) WAVE_LIGHT else WAVE_DARK

private val SUN_RGB = listOf(0xE8C873, 0xF2C14E, 0xFFB020)
private val SNOW_RGB = listOf(0xC4B5FD, 0xA78BFA, 0x8B5CF6)

/** The gold of a sunny column of « Nuages » the figures read on (the card's `stripGrounds`): #FFC94A at 25 %, 35 % in the light theme. */
internal fun sunnyGround(g: Color, theme: TempScale.Theme): Color = TempScale.mix(g, TempScale.rgb(0xFFC94A), if (theme == TempScale.Theme.Light) 0.35 else 0.25)

/**
 * The grounds a figure of the strips is read on (the card's `stripGrounds`): each of [grounds] and, on it, a day's tile and a
 * night's as they are drawn ([TempScale.withTiles]), and a sunny column of « Nuages » ([sunnyGround]).
 */
internal fun stripGrounds(grounds: List<Color>, text: Color, night: Color, theme: TempScale.Theme): List<Color> =
  grounds.flatMap { g -> TempScale.withTiles(listOf(g), text, night) + sunnyGround(g, theme) }

/** A figure of a strip as written: its text, its colour, bold or not. */
internal class Ink(val text: String, val colour: Color, val bold: Boolean = true)

/** A wind as written in a strip: its speed in the colour of its step, else the text's ([BoardPalette.t2]); its arrow in it, else grey. */
internal class WindInk(val text: String, val colour: Color, val arrow: Color)

/** The wind [v] as written in a strip (the card's of vigie-api #403); null an unknown wind, left out, never a dash. */
internal fun windInk(pal: BoardPalette, v: Double?): WindInk? {
  if (v == null || v.isNaN()) return null
  val c = pal.stripTone(Step.Wind, v)
  return WindInk(Units.windFigure(v), c ?: pal.t2, c ?: pal.t3)
}

/** A gust [g] as written in a strip ([text]): in the colour of its step and bold, else grey and not bold. */
internal fun gustInk(pal: BoardPalette, g: Double, text: String): Ink = pal.stripTone(Step.Gust, g).let { c -> Ink(text, c ?: pal.t3, c != null) }

/**
 * What a column of a strip writes besides its time, its icon and its temperatures, each figure as written and in its colour
 * (null: not written): the rain (an amount, or « sec »), the fresh snow, the chance of rain, the sunshine, the wind, the gust.
 */
internal class StripCell(
  val rain: Ink? = null,
  val snow: Ink? = null,
  val chance: Ink? = null,
  val sun: Ink? = null,
  val wind: WindInk? = null,
  val gust: Ink? = null,
)

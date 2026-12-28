package fr.auxfilsdesidees.vigie.ui.theme

import androidx.compose.ui.graphics.Color
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * The colours of the temperature, one scale for the whole app and the Home Assistant card's (`TEMP_SCALE` of `vigie-card.js`,
 * vigie-api #401): the boards of the Accueil (`BoardPalette.temperature`), the other pages ([VigieColors.temperature]) and the
 * widgets (`WidgetColors.temperature`) all take the colour of a value here. The frost has its own colours, from 0 °C down,
 * deeper as it gets colder, and a break at the freezing point: a value written « 0° » or below is frost, one written « 1° » is
 * not (the owner, 2026-12-20: « Gel B »). Change a mark here and every page follows, in both themes.
 *
 * Each whole degree from [FROM] to [TO] gets one colour ([Table]), made to read at 4.5:1 on the grounds it is drawn on: lightened
 * toward white on a dark ground, darkened toward black on a light one (the card's `readableOn`). A table is worked out once for
 * a theme and its grounds, then read.
 */
object TempScale {
  enum class Theme { Dark, Light }

  const val FROM = -60
  const val TO = 60

  /** The contrast a degree is brought to: a hair over 4.5, as the card, whose colours are written in whole steps. */
  private const val NEED = 4.52

  /** A mark of the scale: [c] °C, its colour [rgb] (0xRRGGBB). */
  private class Mark(val c: Int, val rgb: Int)

  private fun marks(vararg m: Pair<Int, Int>) = m.map { Mark(it.first, it.second) }

  /**
   * The frost, from the coldest to 0 °C, and the rest from 1 °C up: the owner's scale of 2026-12-27, blue, white at 14 °C, green
   * from 18 to 20, yellow up to 24, then red at 35. A copy of `src/lib/widget/temperature-scale.json`, held to it by a test.
   */
  private val FROST =
    mapOf(
      Theme.Dark to marks(-30 to 0xFF6FB8, -20 to 0xD86BF2, -10 to 0xA57CFF, -5 to 0xB39BFF, 0 to 0xD4C6FF),
      Theme.Light to marks(-30 to 0xB5176F, -20 to 0x9D1AA6, -10 to 0x7024B8, -5 to 0x6232C8, 0 to 0x6D4FD1),
    )
  private val ABOVE =
    mapOf(
      Theme.Dark to marks(1 to 0x2F6BFF, 5 to 0x5A7BFF, 14 to 0xFFFFFF, 18 to 0x1FE05A, 20 to 0x1FE05A, 22 to 0xFFE600, 24 to 0xFFE600, 35 to 0xFF0000),
      Theme.Light to marks(1 to 0x0074C8, 14 to 0x6A6259, 18 to 0x0B7A2E, 20 to 0x0B7A2E, 22 to 0x7A6500, 24 to 0x7A6500, 35 to 0xBE1E2D),
    )

  /**
   * The grounds of the card in each theme (its `TEMP_GROUNDS`): its own background, Home Assistant's default card and black in
   * the dark theme, white and #FAFAFA in the light one; where the scale is read when nothing closer is known (the map's pills).
   */
  val CARD_GROUNDS: Map<Theme, List<Color>> =
    mapOf(Theme.Dark to listOf(rgb(0x19232E), rgb(0x1C1C1C), rgb(0x000000)), Theme.Light to listOf(rgb(0xFFFFFF), rgb(0xFAFAFA)))

  /** The degree a value takes, as written with [digits] decimals: frost is what is written 0 or below (« 0,4° » is not). */
  fun degree(t: Double, digits: Int = 0): Int {
    val v = if (digits == 0) floor(t + 0.5) else (t * 10.0.pow(digits)).roundToLong() / 10.0.pow(digits)
    val d = floor(v + 0.5)
    return (if (v > 0) max(1.0, d) else d).toInt().coerceIn(FROM, TO)
  }

  /** The marks of [theme], for the test that holds them to the reference: °C and 0xRRGGBB, the frost then the rest. */
  internal fun marksOf(theme: Theme): Pair<List<Pair<Int, Int>>, List<Pair<Int, Int>>> =
    FROST.getValue(theme).map { it.c to it.rgb } to ABOVE.getValue(theme).map { it.c to it.rgb }

  /** The colour of whole degree [d] in [theme] before it is made readable: mixed between the two marks around it. */
  fun raw(theme: Theme, d: Int): Color {
    val m = if (d <= 0) FROST.getValue(theme) else ABOVE.getValue(theme)
    if (d <= m[0].c) return rgb(m[0].rgb)
    for (i in 1 until m.size) if (d <= m[i].c) return mix(rgb(m[i - 1].rgb), rgb(m[i].rgb), (d - m[i - 1].c).toDouble() / (m[i].c - m[i - 1].c))
    return rgb(m.last().rgb)
  }

  /** One colour a degree from [FROM] to [TO], readable on its grounds. */
  class Table internal constructor(val colours: List<Color>) {
    /** The colour of [t] °C as written with [digits] decimals. */
    fun of(t: Double, digits: Int = 0): Color = colours[degree(t, digits) - FROM]
  }

  private data class Key(val theme: Theme, val grounds: List<Color>, val need: Double)

  private val tables = ConcurrentHashMap<Key, Table>()

  /** The table of [theme] made to read at [need]:1 on each of [grounds] (opaque colours), worked out the first time. */
  fun table(theme: Theme, grounds: List<Color>, need: Double = NEED): Table =
    tables.getOrPut(Key(theme, grounds, need)) { Table((FROM..TO).map { readableOn(raw(theme, it), grounds, need) }) }

  /** The table of [theme] on the card's grounds ([CARD_GROUNDS]) and their tiles ([withTiles]), as the card's. */
  fun card(theme: Theme, text: Color, night: Color): Table = table(theme, withTiles(CARD_GROUNDS.getValue(theme), text, night))

  /**
   * [grounds] and, on each, a day's tile and a night's of the strips of the Accueil (the card's `tileBg`: the text at 6 %, the
   * glow of a night at 14 %, drawn as 15/255 and 36/255).
   */
  fun withTiles(grounds: List<Color>, text: Color, night: Color): List<Color> =
    grounds.flatMap { listOf(it, mix(it, text, 15 / 255.0), mix(it, night, 36 / 255.0)) }

  // ------------------------------------------------------------------------------------------- the card's colour helpers

  /** An opaque colour from 0xRRGGBB. */
  fun rgb(hex: Int): Color = Color(0xFF000000.toInt() or hex)

  private fun u8(v: Float) = (v * 255).roundToInt()

  /** The card's `mix`: [a] toward [b] by [t], channel by channel in sRGB, rounded to the unit as the card writes it. */
  fun mix(a: Color, b: Color, t: Double): Color {
    fun ch(x: Float, y: Float): Int = floor(u8(x) + (u8(y) - u8(x)) * t + 0.5).toInt().coerceIn(0, 255)
    return Color(ch(a.red, b.red), ch(a.green, b.green), ch(a.blue, b.blue))
  }

  /** [top], with its alpha, laid over the opaque [under] as a screen draws it. */
  fun over(top: Color, under: Color): Color = mix(under, top.copy(alpha = 1f), u8(top.alpha) / 255.0)

  /** The relative luminance of WCAG (the card's `luminance`). */
  fun luminance(c: Color): Double {
    fun lin(v: Float): Double {
      val x = u8(v) / 255.0
      return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * lin(c.red) + 0.7152 * lin(c.green) + 0.0722 * lin(c.blue)
  }

  /** The contrast ratio of WCAG between two opaque colours. */
  fun contrast(a: Color, b: Color): Double {
    val x = luminance(a)
    val y = luminance(b)
    return (max(x, y) + 0.05) / (min(x, y) + 0.05)
  }

  /**
   * [c] lightened toward white (on a dark ground) or darkened toward black (on a light one), by steps of 5 %, until it reads at
   * [need]:1 on each of [grounds] (the card's `readableOn`, its steps added up as the card adds them); white or black at most.
   * Toward white or toward black, whichever reads better on the worst of the grounds (the card's since vigie-api #404: by the
   * first ground alone, it sent the line of sunshine to black on the dark card under the gold of the top of a sunny tile). Where
   * the grounds lie on both sides of it (the gold top of a sunny column and a dark one, a figure astride both), that way may stop
   * short of [need]: then the other way is tried, and where neither gets there, the step of either way whose worst contrast is
   * the best (the review of 2026-12-20). Where the card's way gets there, the colour is the card's.
   */
  fun readableOn(c: Color, grounds: List<Color>, need: Double = 4.5): Color {
    fun worst(x: Color): Double {
      var w = Double.MAX_VALUE
      for (g in grounds) w = min(w, contrast(x, g))
      return w
    }
    val first = if (worst(Color.White) >= worst(Color.Black)) Color.White else Color.Black
    var best = c
    var bestWorst = worst(c)
    if (bestWorst >= need) return c
    for (to in listOf(first, if (first == Color.White) Color.Black else Color.White)) {
      var k = 0.0
      while (k < 1) {
        k = min(1.0, k + 0.05)
        val out = mix(c, to, k)
        val w = worst(out)
        if (w >= need) return out
        if (w > bestWorst) {
          best = out
          bestWorst = w
        }
      }
    }
    return best
  }
}

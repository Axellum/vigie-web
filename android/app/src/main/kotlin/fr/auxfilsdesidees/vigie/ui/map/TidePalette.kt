package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.TideView
import kotlin.math.roundToInt

/** A colour at a place (0 to 1) of a scale. */
internal class ColourStop(val at: Float, val argb: Int)

/**
 * The colours of the map of the tides and of its key: one table (the site's `src/lib/tideFieldPalette.ts`), so that the key is the
 * map's own colours on each background.
 *
 * - [now] says where the tide is between low and high water: two hues, sand (the beach uncovered) and blue (the sea in), and a
 *   middle with no hue. On both backgrounds the two ends stand off the middle, so that a low sea is as visible as a high one.
 * - [until] says how soon high water comes: one hue, the strongest now, fading into the ground at twelve hours.
 * - [range] says how far the sea rises: one other hue, in the steps of [RANGE_STEPS_M] and one more for what is over the last,
 *   stronger as the range grows.
 *
 * [still] is the sea where the hour of high water means nothing (hardly any tide, or one a day); [crest] the line of high water,
 * [hour] the lines of the hours to come, [casing] what is under every line and every word, [coast] the line of the shores.
 */
internal class TidePalette(
  val now: List<ColourStop>,
  val until: List<ColourStop>,
  val range: List<Int>,
  val still: Int,
  val crest: Int,
  val hour: Int,
  val casing: Int,
  val word: Int,
  val pivot: Int,
  val coast: Int,
) {
  /** 256 colours between the stops of a scale. */
  private fun ramp(stops: List<ColourStop>): IntArray =
    IntArray(256) { i ->
      val u = i / 255f
      var k = 1
      while (k < stops.size - 1 && stops[k].at < u) k++
      val from = stops[k - 1]
      val to = stops[k]
      mix(from.argb, to.argb, ((u - from.at) / (to.at - from.at)).coerceIn(0f, 1f))
    }

  val nowRamp: IntArray by lazy { ramp(now) }
  val untilRamp: IntArray by lazy { ramp(until) }

  companion object {
    /** The steps of « range », in metres from low to high water. */
    val RANGE_STEPS_M = intArrayOf(1, 2, 4, 6, 8, 10, 12)

    /** How opaque the casing under a line is. */
    const val CASING_OPACITY = 0.72f

    /** On the light plan of the IGN, or on the dark plan and the photographs. */
    fun of(light: Boolean): TidePalette = if (light) LIGHT else DARK

    /** The step of « range » a height of tide is in. */
    fun rangeStep(m: Float): Int {
      var i = 0
      while (i < RANGE_STEPS_M.size && m >= RANGE_STEPS_M[i]) i++
      return i
    }

    /** From one opaque colour to another. */
    fun mix(a: Int, b: Int, x: Float): Int {
      fun part(shift: Int): Int {
        val from = a shr shift and 0xFF
        return (from + ((b shr shift and 0xFF) - from) * x).roundToInt() shl shift
      }
      return (0xFF shl 24) or part(16) or part(8) or part(0)
    }

    private fun hex(s: String): Int = (0xFF shl 24) or s.removePrefix("#").toInt(16)

    private fun scale(vararg stops: Pair<Double, String>) = stops.map { (at, c) -> ColourStop(at.toFloat(), hex(c)) }

    val DARK =
      TidePalette(
        now = scale(0.0 to "#f3c878", 0.22 to "#c79a58", 0.42 to "#4a4f4e", 0.5 to "#26343f", 0.58 to "#27506e", 0.78 to "#2f93d6", 1.0 to "#6cc9ff"),
        until = scale(0.0 to "#d9fff4", 0.08 to "#7be8cd", 0.3 to "#36ab96", 0.6 to "#1d6a63", 1.0 to "#12333a"),
        range = listOf("#1d1c38", "#33305a", "#4f3f86", "#7050ad", "#9767cc", "#c085e2", "#e3aef2", "#fbdcff").map(::hex),
        still = hex("#24303a"),
        crest = hex("#ffffff"),
        hour = hex("#ebfffa"),
        casing = hex("#06131c"),
        word = hex("#eef5fa"),
        pivot = hex("#ffd27a"),
        coast = hex("#8ba2b4"),
      )

    val LIGHT =
      TidePalette(
        now = scale(0.0 to "#c98416", 0.22 to "#dfae5c", 0.42 to "#e6dfd0", 0.5 to "#dfe5e8", 0.58 to "#bcd8ea", 0.78 to "#4a9ed6", 1.0 to "#0b5fa8"),
        until = scale(0.0 to "#00584d", 0.08 to "#0d7f70", 0.3 to "#4fae9f", 0.6 to "#a3d4ca", 1.0 to "#dcece9"),
        range = listOf("#e4e8ec", "#dcd6ee", "#c4b5e2", "#a88fd4", "#8b68c4", "#6f45b0", "#542a94", "#371571").map(::hex),
        still = hex("#d9dfe2"),
        crest = hex("#0a2f55"),
        hour = hex("#0a4b43"),
        casing = hex("#ffffff"),
        word = hex("#10202c"),
        pivot = hex("#8a4b00"),
        coast = hex("#5b6b77"),
      )
  }

  /** The scale of the key of [view]; null for « range », drawn in steps. */
  fun key(view: TideView): List<ColourStop>? =
    when (view) {
      TideView.Now -> now
      TideView.When -> until
      TideView.Range -> null
    }
}

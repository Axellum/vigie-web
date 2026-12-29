package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt

/**
 * The course of the sun over the local day [d] at a place, in the band of the sky ([gw] by [sh] dp), and the room it leaves to the
 * words: from the end of the winter to the autumn it climbs up to the line of the length of the day, and the sun sets too near the
 * edge of a phone for its hour. Nothing of Android's here, so that unit tests cover it.
 */
internal class SkyCourse(private val lat: Double, private val lon: Double, private val d: HomeBoard.SunDay, val gw: Float, val sh: Float) {
  /** The horizon. */
  val base: Float = (sh * 0.64f).roundToInt().toFloat()
  private val up = base - 6
  private val down = sh - base - 14
  private val top = maxOf(50.0, d.top)

  fun x(ts: Long): Float = 4 + ((ts - d.start).toFloat() / 86_400f) * (gw - 8)

  fun y(ts: Long): Float = HomeBoard.sunElevation(lat, lon, ts).let { e -> if (e >= 0) base - minOf(e / top, 1.0).toFloat() * up else base + minOf(-e / 40, 1.0).toFloat() * down }

  /** A point every quarter of an hour. */
  val points: List<Offset> = (0..96).map { i -> (d.start + i * 900L).let { Offset(x(it), y(it)) } }

  /**
   * The room of the words at the top, [width] wide from [left], their baseline at 13: the height of their capitals. The few letters
   * that go under the baseline are not at the end the curve comes to first, so it is lower than them.
   */
  fun topLine(left: Float, width: Float) = DayCurve.Box(left, 5f, width, 8f)

  /** Whether the curve passes through [box] or touches it. */
  fun crosses(box: DayCurve.Box): Boolean =
    points.zipWithNext().any { (a, b) -> b.x > box.x - GAP && a.x < box.x + box.w + GAP && maxOf(a.y, b.y) > box.y - GAP && minOf(a.y, b.y) < box.y + box.h + GAP }

  /** The first of [words], from the longest to the shortest, that the curve leaves alone in its [box]; the shortest when it leaves none. */
  fun <T> longest(words: List<T>, box: (T) -> DayCurve.Box): T = words.firstOrNull { !crosses(box(it)) } ?: words.last()

  /** Whether the hour of a sunrise or a sunset, [width] wide, has no room above the horizon beside its point ([ts]): it is then written under the line, at the edge. */
  fun sinks(ts: Long, rising: Boolean, width: Float): Boolean = if (rising) x(ts) - BESIDE - width < 0 else x(ts) + BESIDE + width > gw

  /** Whether the hour written under the line at [ts], [width] wide, has its room between [from] and [to]. */
  fun fits(ts: Long, width: Float, from: Float, to: Float): Boolean = x(ts) - width / 2 >= from && x(ts) + width / 2 <= to

  companion object {
    /** From the point on the horizon to its hour. */
    const val BESIDE = 5f

    /** The least room around the words: half the line of the curve (1.25), then a little. */
    private const val GAP = 2f
  }
}

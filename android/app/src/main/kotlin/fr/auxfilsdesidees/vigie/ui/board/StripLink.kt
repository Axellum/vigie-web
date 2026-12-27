package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.ui.Motion
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest

/**
 * What ties a strip to the instant of its page ([HomeMoment]): the column that holds it, and what a touch on a column or a scroll of
 * the strip chooses. The scroll and the instant go together over the whole strip (its start is the first column, its end the last), so
 * that a finger on the strip moves the bar of time, and the bar moves the strip, without one pulling against the other.
 */
internal class StripLink(
  val count: Int,
  val left: (Int) -> Float,
  val width: (Int) -> Float,
  place: () -> Int?,
  /** Whether the forecast reaches the column [Int]; the bar of time cannot go to the others, whose touch opens them at once. */
  private val reached: (Int) -> Boolean = { true },
  private val choose: (Int) -> Unit,
) {
  // Told only when the column changes: a step of the bar inside an hour or a day leaves the drawing of the strip alone.
  private val place by derivedStateOf(place)

  /** The column of the instant; null when the strip has none for it. */
  fun at(): Int? = place?.takeIf { it in 0 until count }

  /** Whether the instant is past the end of the strip: it stops before it, and is drawn pale. */
  fun beyond(): Boolean = (place ?: 0) >= count

  /** Whether a touch on the column [i] chooses it: every one the forecast reaches but the one already chosen, which opens its day. */
  fun picks(i: Int): Boolean = at() != i && reached(i)

  fun pick(i: Int) {
    if (picks(i)) choose(i)
  }

  /** Where the strip is scrolled to for a column, [max] its furthest. */
  fun scrollOf(i: Int, max: Int): Int = if (count < 2) 0 else (i.coerceIn(0, count - 1).toFloat() / (count - 1) * max).roundToInt()

  /** The column a scroll stands on. */
  fun columnAt(scroll: Int, max: Int): Int = if (max <= 0) 0 else (scroll.toFloat() / max * (count - 1)).roundToInt()

  /** The column to scroll to: that of the instant, the last past the end, the first without one. */
  fun target(): Int = (place ?: 0).coerceIn(0, count - 1)

  companion object {
    /** The hours of a strip, each from its start in [starts] to the next; the first is the one under way. */
    fun hours(moment: HomeMoment, now: Long, starts: List<Long>, left: (Int) -> Float, width: (Int) -> Float) =
      StripLink(
        starts.size,
        left,
        width,
        { moment.at(now)?.let { t -> if (t >= starts.last() + 3600) starts.size else starts.indexOfLast { it <= t }.coerceAtLeast(0) } ?: 0 },
        choose = { i -> moment.choose(starts[i].takeIf { it > now }) },
      )

    /**
     * The days of a strip ([days], since 1970 at the place): today is now, another day its noon, or its last hour known ([end]); a day
     * after it is not reached. A strip that starts tomorrow marks nothing for today.
     */
    fun days(moment: HomeMoment, now: Long, offsetS: Int, end: Long, days: List<Long>, cw: Float) =
      StripLink(
        days.size,
        { cw * it },
        { cw },
        {
          val day = HomeBoard.localDay(moment.at(now) ?: now, offsetS)
          if (day > days.last()) days.size else days.indexOf(day).takeIf { it >= 0 }
        },
        { i -> days[i] <= HomeBoard.localDay(end, offsetS) },
        { i -> moment.choose(minOf(days[i] * 86_400 - offsetS + 12 * 3600, end).takeIf { it > now && days[i] != HomeBoard.localDay(now, offsetS) }) },
      )

    /** The title of hours that stop before the instant shown: « 72 h · s’arrête mar à 10 h ». */
    fun ended(n: Int, end: Long, now: Long, offsetS: Int): String {
      val day = HomeBoard.dayWord(end, now, offsetS, false)
      val at = HomeBoard.hm(end, offsetS)
      return "$n\u00A0h · " + Lang.pick("s’arrête ${if (day.isEmpty()) "" else "$day "}à $at", "ends ${if (day.isEmpty()) "" else "$day "}at $at")
    }
  }
}

/** Whether a strip shows on the screen, from where it was last placed: one scrolled out of the page is put in its place without the way there. */
internal class StripSight {
  var at: LayoutCoordinates? = null

  fun seen(): Boolean = at?.takeIf { it.isAttached }?.boundsInWindow()?.isEmpty == false
}

/** Moves a strip with the instant of its page, and the instant with the finger on the strip. */
@Composable
internal fun FollowMoment(state: ScrollState, link: StripLink, sight: StripSight) {
  val tied by rememberUpdatedState(link)
  // Whether the scroll under way comes from a finger, its fling included; not that of the bar.
  var byHand by remember { mutableStateOf(false) }
  // The column the strip was last put on: only a change of column moves it. A strip that comes back scrolled is put again, at once.
  val shown = remember { intArrayOf(if (state.value == 0) 0 else -1) }
  LaunchedEffect(state) { state.interactionSource.interactions.collect { if (it is DragInteraction.Start) byHand = true } }
  LaunchedEffect(state) {
    snapshotFlow { state.value to state.isScrollInProgress }
      .collect { (at, moving) ->
        if (byHand) {
          val i = tied.columnAt(at, state.maxValue)
          shown[0] = i
          tied.pick(i)
          if (!moving) byHand = false
        }
      }
  }
  LaunchedEffect(state) {
    // The furthest scroll is known once the strip is laid out.
    snapshotFlow { tied.target() to state.maxValue }
      .collectLatest { (i, max) ->
        if (i == shown[0] || max == Int.MAX_VALUE || (byHand && state.isScrollInProgress)) return@collectLatest
        byHand = false
        val first = shown[0] < 0
        shown[0] = i
        val to = tied.scrollOf(i, max)
        if (first || Motion.off || !sight.seen()) state.scrollTo(to) else state.animateScrollTo(to, tween(260))
      }
  }
}

/** The outline of the column of the instant, over the strip: read by its drawing alone, in a layer of its own, so that nothing else moves. */
@Composable
internal fun ChosenColumn(link: StripLink, pal: BoardPalette, modifier: Modifier) {
  Canvas(modifier.graphicsLayer()) {
    val i = link.at() ?: return@Canvas
    val s = 2.dp.toPx()
    drawRoundRect(pal.accent, Offset(link.left(i).dp.toPx() + s / 2, s / 2), Size(link.width(i).dp.toPx() - s, size.height - s), CornerRadius(11.dp.toPx() - s / 2), Stroke(s))
  }
}

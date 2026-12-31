package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.abs

/*
 * The frame of the pages, from one edge of the screen to the other (chosen by the author on 31/12/2026): no card stands around what is
 * read, a thin line ends each part, and what scrolls sideways goes on to the edge. The page moves under the clock of the phone, which
 * keeps a small plate behind it and never a band.
 */

/** How far a strip may go past its column, up to the edge of the screen: the margin of a page; none in a sheet, a dialog or a small preview. */
internal val LocalBleed = compositionLocalOf { 0.dp }

/** How far down the head of a page starts (dp), under a status bar [bar] dp high: the same with a picture under it and without. */
internal fun headTop(bar: Float): Float = maxOf(bar, 24f) + 2f

/** The ground of a page: the sky under the tint of the cards, the grounds the colours of the boards are made for ([fr.auxfilsdesidees.vigie.ui.board.BoardPalette.grounds]). */
internal fun Modifier.pageGround(): Modifier =
  background(Brush.verticalGradient(listOf(VigieColors.SkyTop, VigieColors.SkyBottom))).background(VigieColors.Glass)

/**
 * The scroll of a page, which passes under the clock and the buttons of the phone: their room is at its two ends, inside the scroll, and
 * what is brought into view (a field touched, the next button of a screen reader) stops clear of them. The keyboard alone stays out of the
 * scroll: a field under it would pass for one in sight. [side]: the margins; [ends]: at its two ends, [top] at the first one; [gap]: between two parts; [overFoot]: the page ends over a
 * foot, itself clear of the buttons; [cover]: whether the page has one, which takes the room of the clock and that of the margins.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun PageColumn(scroll: ScrollState, modifier: Modifier, side: Dp, ends: Dp, gap: Dp, overFoot: Boolean = false, cover: CoverSlot? = null, top: Dp = ends, content: @Composable ColumnScope.() -> Unit) {
  val density = LocalDensity.current
  val bars = WindowInsets.safeDrawing
  val keyboard = WindowInsets.ime
  val within = LocalBringIntoViewSpec.current
  val clear =
    remember(density, bars, keyboard, overFoot) {
      object : BringIntoViewSpec {
        override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
          reach(offset, size, containerSize, bars.getTop(density), if (overFoot) 0 else maxOf(0, bars.getBottom(density) - keyboard.getBottom(density)))
      }
    }
  // Read as the page is laid out: the content that has a cover says so just before.
  val room = bars.exclude(keyboard).only(if (overFoot) WindowInsetsSides.Top else WindowInsetsSides.Vertical).asPaddingValues()
  val margins = remember(cover, room, side, ends, top) { UnlessCover(cover, room, side, ends, top) }
  CompositionLocalProvider(LocalBringIntoViewSpec provides clear) {
    Column(
      modifier.windowInsetsPadding(keyboard.only(WindowInsetsSides.Bottom)).verticalScroll(scroll).padding(margins),
      verticalArrangement = Arrangement.spacedBy(gap),
    ) {
      // The strips of the page scroll sideways: they keep the phone's own way.
      CompositionLocalProvider(LocalBringIntoViewSpec provides within, LocalPageScroll provides scroll, LocalBleed provides gapSide()) { content() }
    }
  }
}

/** The room of the bars at the two ends of a page with its margins; under a [cover], that of the bar at its foot alone. */
private class UnlessCover(private val cover: CoverSlot?, private val bars: PaddingValues, private val side: Dp, private val ends: Dp, private val top: Dp) : PaddingValues {
  private val covered
    get() = cover?.on == true

  override fun calculateTopPadding() = if (covered) 0.dp else bars.calculateTopPadding() + top

  override fun calculateBottomPadding() = bars.calculateBottomPadding() + if (covered) 0.dp else ends

  override fun calculateLeftPadding(layoutDirection: LayoutDirection) = if (covered) 0.dp else side

  override fun calculateRightPadding(layoutDirection: LayoutDirection) = if (covered) 0.dp else side
}

/**
 * How far to scroll (px) for what stands at [offset], [size] tall, to be seen in a page [room] tall whose [top] and [bottom] are under the
 * clock and the buttons: nothing when it is in sight or larger than what is seen, else the shorter way.
 */
internal fun reach(offset: Float, size: Float, room: Float, top: Int, bottom: Int): Float {
  val over = offset - top
  val under = offset + size - (room - bottom)
  return if ((over >= 0f && under <= 0f) || (over < 0f && under > 0f)) 0f else if (abs(over) < abs(under)) over else under
}

/** Lays the content out [by] wider on each side than its place, without moving what stands beside it. */
internal fun Modifier.bleed(by: Dp): Modifier =
  if (by <= 0.dp) this
  else
    layout { m, c ->
      val b = by.roundToPx()
      val p = m.measure(if (c.hasBoundedWidth) c.copy(minWidth = c.minWidth + 2 * b, maxWidth = c.maxWidth + 2 * b) else c)
      layout(p.width - 2 * b, p.height) { p.place(-b, 0) }
    }

/** The thin line that ends a part of a page, from edge to edge ([by]: how far past its column). */
internal fun Modifier.endLine(by: Dp): Modifier = drawBehind {
  val thick = 1.dp.toPx()
  drawRect(VigieColors.Ink.copy(alpha = 0.12f), Offset(-by.toPx(), size.height - thick), Size(size.width + 2 * by.toPx(), thick))
}

/** Where a head held under the clock stands, and how far its ground goes up over it (px): see [held]. */
internal data class Held(val down: Int, val up: Int)

/**
 * A head whose place in the page is [top], held at the foot of the clock's room ([bar]) while the page scrolls ([scrolled]) along the
 * [whole] block it heads ([head] tall): how far it moves down in the block, and how much of the room above it its ground covers. That
 * ground grows with the move: it hides the lines of the block that go up behind the clock, never what stands before the block.
 */
internal fun held(scrolled: Int, top: Int, bar: Int, whole: Int, head: Int): Held {
  val gone = scrolled + bar - top
  val down = gone.coerceIn(0, maxOf(0, whole - head))
  return Held(down, minOf(down, bar))
}

/** The height of the plates, and how far the page moves before they are whole (dp). */
private const val PLATE = 26
private const val PLATE_IN = 24

/**
 * The small plates behind the clock, behind the icons of the phone and, where it has them, behind its three buttons: the page passes
 * under them, and its words would cross them. Android does not say where the clock ends nor how many icons there are: the plates are as
 * wide as the clock and the usual icons at the far right. Those at the top come with the first move of the page ([scroll]): before it, nothing is under them.
 * [underButtons] false: the page ends over the buttons, which need no plate. [overPicture]: those at the top are over a cover, dark as its words are white. In the phone's own size, as its clock, and clear of its camera and of the
 * buttons on the side of a phone lying down, as its clock again.
 */
@Composable
internal fun BoxScope.BarPlates(scroll: ScrollState, underButtons: Boolean = true, overPicture: Boolean = false) {
  PhoneSize { Plates(scroll, underButtons, overPicture) }
}

/** The two plates at the top (dp): how far under the top of the screen, how far from its sides, and how wide the left one and the right one are. */
internal data class TopPlates(val y: Float, val side: Float, val left: Float, val right: Float)

/**
 * The plates for a status bar [top] dp high; null when it is too low to hold a clock (hidden, or a window of its own). The low bar of a screen with
 * square corners has its clock and its icons close to the sides, all on the right on the older phones; the high one of a screen with a camera in it has them further in.
 */
internal fun topPlates(top: Float): TopPlates? {
  if (top < 20f) return null
  val y = maxOf(0f, (top - PLATE) / 2 + 1)
  return if (top <= 28f) TopPlates(y, side = 4f, left = 62f, right = 104f) else TopPlates(y, side = 14f, left = 62f, right = 88f)
}

@Composable
private fun BoxScope.Plates(scroll: ScrollState, underButtons: Boolean, overPicture: Boolean) {
  val density = LocalDensity.current
  val sides = WindowInsets.safeDrawing
  val left = with(density) { sides.getLeft(this, LayoutDirection.Ltr).toDp() }
  val right = with(density) { sides.getRight(this, LayoutDirection.Ltr).toDp() }
  val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
  val foot = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
  val ground = VigieColors.Sheet.copy(alpha = 0.88f)
  val shape = RoundedCornerShape(50)
  topPlates(top.value)?.let { at ->
    val behind = if (overPicture) CoverInk.Veil.copy(alpha = 0.6f) else ground
    val moved = Modifier.graphicsLayer { alpha = (scroll.value / PLATE_IN.dp.toPx()).coerceIn(0f, 1f) }
    Box(Modifier.align(Alignment.TopStart).absolutePadding(left = at.side.dp + left, top = at.y.dp).size(at.left.dp, PLATE.dp).then(moved).background(behind, shape))
    Box(Modifier.align(Alignment.TopEnd).absolutePadding(right = at.side.dp + right, top = at.y.dp).size(at.right.dp, PLATE.dp).then(moved).background(behind, shape))
  }
  // The thin bar of the gestures reads over anything and is at most 32 dp high; three buttons have 48.
  if (underButtons && foot > 32.dp) {
    val more = Modifier.graphicsLayer { alpha = ((scroll.maxValue - scroll.value) / PLATE_IN.dp.toPx()).coerceIn(0f, 1f) }
    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (foot - 34.dp) / 2).size(272.dp, 34.dp).then(more).background(ground, shape))
  }
}

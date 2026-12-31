package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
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
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/*
 * The frame of the pages, from one edge of the screen to the other (chosen by the author on 31/12/2026): no card stands around what is
 * read, a thin line ends each part, and what scrolls sideways goes on to the edge. The page moves under the clock of the phone, which
 * keeps a small plate behind it and never a band.
 */

/** How far a strip may go past its column, up to the edge of the screen: the margin of a page; none in a sheet, a dialog or a small preview. */
internal val LocalBleed = compositionLocalOf { 0.dp }

/** The ground of a page: the sky under the tint of the cards, the grounds the colours of the boards are made for ([fr.auxfilsdesidees.vigie.ui.board.BoardPalette.grounds]). */
internal fun Modifier.pageGround(): Modifier =
  background(Brush.verticalGradient(listOf(VigieColors.SkyTop, VigieColors.SkyBottom))).background(VigieColors.Glass)

/**
 * The scroll of a page, which passes under the clock and the buttons of the phone: their room is at its two ends, inside the scroll. The
 * keyboard alone stays out of it: a field under it would pass for one in sight.
 */
@Composable
internal fun Modifier.pageScroll(scroll: ScrollState): Modifier =
  windowInsetsPadding(WindowInsets.ime.only(WindowInsetsSides.Bottom)).verticalScroll(scroll).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))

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
  return Held(gone.coerceIn(0, maxOf(0, whole - head)), gone.coerceIn(0, bar))
}

/** The height of the plates, and how far the page moves before they are whole (dp). */
private const val PLATE = 26
private const val PLATE_IN = 24

/**
 * The small plates behind the clock, behind the icons of the phone and, where it has them, behind its three buttons: the page passes
 * under them, and its words would cross them. Android does not say where the clock ends nor how many icons there are: the plates are as
 * wide as the clock and the usual icons at the far right. Those at the top come with the first move of the page ([scroll]): before it, nothing is under them.
 * [underButtons] false: the page ends over the buttons, which need no plate.
 */
@Composable
internal fun BoxScope.BarPlates(scroll: ScrollState, underButtons: Boolean = true) {
  val density = LocalDensity.current
  val top = with(density) { WindowInsets.statusBars.getTop(this).toDp() }
  val foot = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
  val ground = VigieColors.Sheet.copy(alpha = 0.88f)
  val shape = RoundedCornerShape(50)
  if (top >= 20.dp) {
    val y = maxOf(0.dp, (top - PLATE.dp) / 2 + 1.dp)
    val moved = Modifier.graphicsLayer { alpha = (scroll.value / PLATE_IN.dp.toPx()).coerceIn(0f, 1f) }
    Box(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = y).size(62.dp, PLATE.dp).then(moved).background(ground, shape))
    Box(Modifier.align(Alignment.TopEnd).padding(end = 14.dp, top = y).size(88.dp, PLATE.dp).then(moved).background(ground, shape))
  }
  // The thin bar of the gestures reads over anything and is at most 32 dp high; three buttons have 48.
  if (underButtons && foot > 32.dp) {
    val more = Modifier.graphicsLayer { alpha = ((scroll.maxValue - scroll.value) / PLATE_IN.dp.toPx()).coerceIn(0f, 1f) }
    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = (foot - 34.dp) / 2).size(272.dp, 34.dp).then(more).background(ground, shape))
  }
}

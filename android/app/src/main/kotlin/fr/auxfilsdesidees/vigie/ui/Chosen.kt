package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette

/*
 * The one mark of what is chosen, on every page (the owner, 2026-12-22): the page in plain green (`BoardPages`); a view, a day, an hour
 * or a setting ringed in green over a veil of the same green. Green says « chosen » and « link »; the gold ([VigieColors.Accent]) is for actions.
 */

/** The veil of green under what is chosen. */
internal const val CHOSEN_VEIL = 0.14f

/** The green of the theme: the ring of what is chosen. */
internal val chosenEdge: Color get() = BoardPalette.current.accent

/** The words of what is chosen, readable on its veil. */
internal val chosenWords: Color get() = BoardPalette.current.chosenInk

/** The ring and the veil of what is chosen, or the thin border [rest] of the other choices; clipped to [shape]. */
internal fun Modifier.chosenMark(on: Boolean, shape: Shape, rest: Color = BoardPalette.current.rule): Modifier {
  val edge = chosenEdge
  return clip(shape).background(if (on) edge.copy(alpha = CHOSEN_VEIL) else Color.Transparent, shape).border(1.5.dp, if (on) edge else rest, shape)
}

/** The least width in dp of the ring of an hour on a drawing: narrower, its two sides would make one line. */
private const val RING_LEAST = 12f

/** The ring of the hour chosen on a drawing: centred on [x], [step] wide (px) but never so narrow as to look like a line, kept inside the width. */
internal fun DrawScope.hourRing(x: Float, step: Float, top: Float, bottom: Float, green: Color) {
  val w = maxOf(step, RING_LEAST * density)
  val s = 1.5f * density
  val left = (x - w / 2).coerceIn(s / 2, maxOf(s / 2, size.width - w - s / 2))
  val r = CornerRadius(4 * density)
  drawRoundRect(green.copy(alpha = CHOSEN_VEIL), Offset(left, top), Size(w, bottom - top), r)
  drawRoundRect(green, Offset(left, top + s / 2), Size(w, bottom - top - s), r, style = Stroke(s))
}

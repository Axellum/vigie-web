package fr.auxfilsdesidees.vigie.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout

/**
 * Keeps a piece of a page at least as tall as it has been while it [holds], [held] being its height so far: what is under it, or over it
 * in a drawer, does not move away from the finger when it has less to say. Two pieces side by side as tall as each other ask for their
 * height before they are laid out: what is held is in it too.
 */
internal fun Modifier.holdHeight(held: IntArray, holds: Boolean): Modifier = layout { m, c ->
  val p = m.measure(if (holds) c.copy(minHeight = held[0].coerceIn(c.minHeight, c.maxHeight)) else c)
  held[0] = if (holds) maxOf(held[0], p.height) else p.height
  layout(p.width, held[0].coerceIn(c.minHeight, c.maxHeight)) { p.place(0, 0) }
}

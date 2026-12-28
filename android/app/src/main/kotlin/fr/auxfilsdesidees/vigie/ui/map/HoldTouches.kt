package fr.auxfilsdesidees.vigie.ui.map

import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput

/**
 * A panel over the map keeps the touches it has no use for. Without it, a finger on a bare part of the panel (its title, the room
 * between two buttons) reached what is behind: a drag moved the map, a tap closed the sheet or opened the menu hidden under it.
 * It takes nothing from the buttons and the lists of the panel, which are touched first.
 */
internal fun Modifier.holdsTouches(): Modifier = pointerInput(Unit) {}

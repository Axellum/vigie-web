package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.FontScaling
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.data.Room
import fr.auxfilsdesidees.vigie.data.TextSize

/** Whether « Animations : aucune » is chosen: nothing moves by itself, as when the phone asks for less motion. */
object Motion {
  var off by mutableStateOf(false)
}

/** The room the owner left between the blocks and beside them. */
internal val LocalRoom = compositionLocalOf { Room.Normal }

/** The space between two blocks, [normal] dp in the normal density. */
@Composable internal fun gapDp(normal: Int) = (normal + LocalRoom.current.gap).dp

/** The margin beside the pages, in dp: thin, the page goes from one edge of the screen to the other; never less than 8, for the rounded corners. */
internal fun sideOf(room: Room): Int = maxOf(8, 12 + room.side)

@Composable internal fun gapSide() = sideOf(LocalRoom.current).dp

/** The density of the phone and that of the pages, larger when a larger text is chosen; null outside [Comfort]. */
private val LocalSizes = compositionLocalOf<Pair<Density, Density>?> { null }

/** The least width the content of a page keeps when its text grows, in dp (the card's own), beside its two margins. */
private const val LEAST_CONTENT = 256

internal fun leastWidth(room: Room): Int = LEAST_CONTENT + 2 * sideOf(room)

/** How much larger the pages are drawn on a screen [widthDp] wide: what is chosen, less on a narrow one. */
internal fun growth(size: TextSize, room: Room, widthDp: Int): Float = minOf(size.scale, widthDp / leastWidth(room).toFloat()).coerceAtLeast(1f)

/** The [phone]'s density [k] times larger; the size its owner gave to the text of the system still applies as the phone does it. */
private class Grown(phone: Density, k: Float) : Density, FontScaling by phone {
  override val density = phone.density * k
}

/**
 * The size of the text and the room chosen in « Apparence ». The whole page is drawn larger, as on a narrower phone, so that its drawings,
 * their words and their places to touch keep to each other: the card does the same.
 */
@Composable
internal fun Comfort(size: TextSize, room: Room, content: @Composable () -> Unit) {
  val phone = LocalDensity.current
  val k = growth(size, room, LocalConfiguration.current.screenWidthDp)
  val page = remember(phone, k) { if (k == 1f) phone else Grown(phone, k) }
  CompositionLocalProvider(LocalSizes provides (phone to page), LocalDensity provides page, LocalRoom provides room, content = content)
}

/** Inside a sheet, a dialog or a menu, whose window starts again from the phone's density: that of the pages, without their margins to go over. */
@Composable
internal fun PageSize(content: @Composable () -> Unit) {
  CompositionLocalProvider(LocalDensity provides (LocalSizes.current?.second ?: LocalDensity.current), LocalBleed provides 0.dp, content = content)
}

/** The phone's own density, for the map: its gestures and its pictures are measured in it. */
@Composable
internal fun PhoneSize(content: @Composable () -> Unit) {
  val phone = LocalSizes.current?.first ?: LocalDensity.current
  CompositionLocalProvider(LocalDensity provides phone, LocalSizes provides null, content = content)
}

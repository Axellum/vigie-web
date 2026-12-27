package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * The instant of the bar of time under the page ([TimeBarView]), for the ribbons of hours drawn in it; null where there is no bar
 * (a sheet of the sea map): a ribbon keeps its own cursor there.
 */
internal val LocalMoment = staticCompositionLocalOf<HomeMoment?> { null }

/** The cursor of a ribbon of hours: the one it stands on, whether it is that of the bar ([shared]), and how a finger moves it. */
internal class RibbonCursor(val index: Int, val shared: Boolean, val choose: (Int) -> Unit)

/**
 * The cursor of the ribbon of [hours]: the instant of the bar of the page, which then stops where they do ([HomeMoment.last]), else
 * its own, kept for [key] as a time so that it stays on its hour.
 */
@Composable
internal fun rememberRibbonCursor(key: String, hours: List<Long>, now: Long): RibbonCursor {
  var own by rememberSaveable(key) { mutableStateOf<Long?>(null) }
  val moment = LocalMoment.current?.takeIf { TimeBar.follows(hours, now) }
  if (moment == null) return RibbonCursor(SeaBoard.ribbonIndex(hours, own), false) { i -> own = if (i <= 0) null else hours.getOrNull(i) }
  val last = hours.last()
  DisposableEffect(moment, last) {
    moment.last = last
    onDispose { moment.last = null }
  }
  return RibbonCursor(TimeBar.hourOf(hours, moment.at(now)), true) { i -> moment.choose(if (i <= 0) null else hours.getOrNull(i)) }
}

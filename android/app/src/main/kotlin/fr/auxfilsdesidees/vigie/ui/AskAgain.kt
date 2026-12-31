package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay

/** How often a page left open asks again: the pace the place itself is read at. */
private const val AGAIN_MS = HomeViewModel.RAIN_REFRESH_MS

/** How old a copy may be before it is read again: its own pace ([normal] seconds), a minute once the page was [pulled] down. */
internal fun ageAsked(normal: Long, pulled: Boolean): Long = if (pulled) minOf(normal, 60L) else normal

/**
 * A page pulled down, or « Réessayer »: the place shown is read again ([place]), and with it what Plages, Pistes and Lieu read of their
 * own. The one thing a page of the app takes to be read again, so that none can be given the half of it.
 */
internal class PagePull(private val place: () -> Unit, private val nearby: NearbyViewModel) {
  fun all() {
    nearby.pulled()
    place()
  }
}

/**
 * Asks for what a page shows ([key]: which page, which beach, which area) when it opens, when the app comes back to the front, every
 * five minutes while it stays open and each time its place was read ([placeReadUtc]). Each read then keeps its own pace: a copy still
 * young is not asked for. A page pulled down ([PagePull]) asks at once, every time, with `pulled` true ([ageAsked]); not those made
 * ready beside it, which nobody pulled.
 *
 * These pages asked again when the hour of their place was not the one they had opened with: true after its first new read, and true
 * from then on. The second pull read nothing more, and the avalanche danger of the morning stayed all day under a new hour.
 */
@Composable
internal fun AskAgain(key: Any?, placeReadUtc: Long, nearby: NearbyReads, ask: (pulled: Boolean) -> Unit) {
  val latest by rememberUpdatedState(ask)
  val pulls by nearby.pulls.collectAsStateWithLifecycle()
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(key, placeReadUtc, owner) {
    owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      while (true) {
        latest(false)
        delay(AGAIN_MS)
      }
    }
  }
  // The pulls counted before this page, this beach or this area was opened are not for it.
  val before = remember(key) { pulls }
  val shown by rememberUpdatedState(LocalPageShown.current)
  LaunchedEffect(key, pulls) { if (pulls != before && shown) latest(true) }
}

/**
 * Whether the page is that of the place on show, and not one a finger is bringing in or that leaves: what a notification or an answer asked to open (a spot, a
 * beach, a ski area) is for that one alone, and two places side by side may both have it.
 */
internal val LocalPageShown = compositionLocalOf { true }

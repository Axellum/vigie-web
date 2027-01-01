package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.ViewModel
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.RouteDeparture
import fr.auxfilsdesidees.vigie.data.RouteWeatherResponse
import fr.auxfilsdesidees.vigie.data.SavedRoute
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The weather along [trip]: the last one that came ([weather]), asked at [askedUtc] by the phone's clock; [failed]: the last ask brought
 * none. [leaves]: the departure it was asked for, null when it was for a trip that leaves now.
 */
data class GoTripRead(val trip: SavedRoute, val weather: RouteWeatherResponse? = null, val askedUtc: Long = 0, val failed: Boolean = false, val leaves: RouteDeparture? = null)

/**
 * What « J'y vais ou pas ? » reads for a saved trip: the weather along it ([ask]), at the pace of the site and for as long as the
 * block is in front of the reader ([follow]). Nothing is asked without a trip saved ([routes]) nor out of an account ([signedIn]); the
 * list of the trips itself is never asked here. Nothing is kept on the phone: an answer that vouches for a trip is one just read.
 */
class GoTripViewModel(
  val routes: StateFlow<List<SavedRoute>>,
  val signedIn: () -> Boolean,
  private val clock: () -> Long = { System.currentTimeMillis() / 1000 },
  private val ask: suspend (trip: SavedRoute, departureUtc: Long) -> RouteWeatherResponse,
) : ViewModel() {
  private val _read = MutableStateFlow<GoTripRead?>(null)
  val read: StateFlow<GoTripRead?> = _read.asStateFlow()

  /** One reader at a time, however many pages show the block. */
  private val one = Mutex()
  private var triedUtc: Long? = null

  /**
   * Reads the weather along [trip], again every [EVERY_S], a minute after a read that failed, until it is cancelled (the block goes, the
   * app leaves the front). Taken up again, it waits for what is left of that time only. [leaves]: the departure of its schedule when it
   * leaves soon, for the server gives the weather and the warnings of the departure it is asked for; null, now. [aheadS]: how far the
   * server's clock is ahead of the phone's, for a phone that is not on time.
   */
  suspend fun follow(trip: SavedRoute, leaves: RouteDeparture? = null, aheadS: () -> Long = { 0 }): Unit =
    one.withLock {
      if (_read.value?.trip != trip) forget()
      // Another departure is asked for at once; meanwhile the last answer goes on being that of its own.
      if (_read.value?.leaves != leaves) triedUtc = null
      while (signedIn()) {
        val now = clock()
        val every = if (_read.value?.failed == true) RETRY_S else EVERY_S
        // A clock put back in the meantime does not hold the next read off.
        val left = triedUtc?.takeIf { now >= it }?.let { it + every - now } ?: 0
        if (left > 0) {
          delay(left * 1000)
          continue
        }
        _read.value =
          try {
            GoTripRead(trip, ask(trip, maxOf(leaves?.utc ?: 0, now + aheadS())), now, leaves = leaves)
          } catch (err: CancellationException) {
            throw err
          } catch (err: Exception) {
            // A danger read for another departure is looked for at this one; an answer that failed vouches for nothing else.
            (_read.value ?: GoTripRead(trip)).copy(failed = true, leaves = leaves)
          }
        triedUtc = now
      }
      forget()
    }

  private val others = mutableMapOf<String, GoTripViewModel>()

  /** What reads [trip] in « Sorties », which shows several: this one for the trip of the Accueil, asked for once for both, else one of its own. */
  fun of(trip: SavedRoute): GoTripViewModel = if (GoOrNot.tripOf(routes.value)?.id == trip.id) this else others.getOrPut(trip.id) { GoTripViewModel(routes, signedIn, clock, ask) }

  private fun forget() {
    _read.value = null
    triedUtc = null
  }

  companion object {
    /** The pace of the site: the rain of a trip is told by steps of 5 minutes. */
    const val EVERY_S = 300L
    const val RETRY_S = 60L
  }
}

/** What reads the saved trip for the Accueil and its preview; null in a preview without the app around it. */
internal val LocalGoTrip = staticCompositionLocalOf<GoTripViewModel?> { null }

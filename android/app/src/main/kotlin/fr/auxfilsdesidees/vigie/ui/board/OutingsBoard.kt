package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteWeatherResponse
import fr.auxfilsdesidees.vigie.data.RouteWindow
import fr.auxfilsdesidees.vigie.data.RouteWindowMode
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.ui.GoWords

/**
 * « Sorties », the tab of what one goes out for (the author, 2027-01-01): a card for the sea, one for the mountain, one a saved trip. Which page opens
 * at once, and what a card says. Pure: the view (OutingsTab) only draws it.
 */
object OutingsBoard {
  /**
   * The page the tab opens on without its cards: that of the [only] outing of the place, when nothing else would be beside it. A saved trip counts as
   * an outing, and so does a beach or an area followed elsewhere ([others]); a trip alone stays a card, its page being the map.
   */
  fun direct(own: List<Outing>, others: Int): Outing? = own.singleOrNull()?.takeIf { others == 0 }

  /** The view of the cards, and the start of that of a page a card opened: back leads from it to the cards, from any other to where one was. */
  const val CARDS = "all"

  /** The view of the page [outing] opened from its card. */
  fun fromCard(outing: Outing): String = "$CARDS/${outing.key}"

  /** The page of a [view]; null for the cards. */
  fun pageOf(view: String?): Outing? = Outing.of(view?.substringAfter('/'))

  /** Whether the catalogues of the other places are awaited: they are asked for once that of this one was read ([here]) and has nothing of its own ([own]). */
  fun awaitsOthers(here: Boolean, own: Boolean): Boolean = here && !own

  /** The beach a followed place is at, for its card and the page it opens: the nearest open one of the sea among those [around] it. */
  fun beachAt(place: Place, around: List<NearBeach>): NearBeach? = around.filter { it.sea && it.openSea != null }.minByOrNull { Geo.km(place.lat, place.lon, it.lat, it.lon) }

  /** A part of a route: how long it is (m) and the rain at its passage (mm/h); null, not read. */
  data class Part(val lengthM: Double, val rainMmH: Double?)

  /** Under this (mm/h) a part of the route is dry. */
  const val DRY_BELOW = 0.1

  /** The rain along [trip] leaving at [leaveUtc], each passage for the half of the way to its neighbours; the parts of one rain in one piece. Empty when nothing of it can be told. */
  fun rain(trip: SavedRoute, weather: RouteWeatherResponse, leaveUtc: Long): List<Part> {
    val samples = trip.samples
    if (samples.size < 2) return emptyList()
    val slot =
      RouteWindow.evaluate(samples, trip.profile, leaveUtc, leaveUtc, RouteWindowMode.SOON, weather.rainSoonByCell, weather.gustHailSoonByCell, weather.hourlyByCell, hailSmallKgM2 = weather.hailSmallKgM2)
        .slots.firstOrNull { it.deltaMin == 0 } ?: return emptyList()
    val parts = mutableListOf<Part>()
    slot.sampleWeathers.forEachIndexed { i, w ->
      val length = reach(samples, i)
      val last = parts.lastOrNull()
      if (last != null && grade(last.rainMmH) == grade(w.rainMmH)) parts[parts.lastIndex] = last.copy(lengthM = last.lengthM + length)
      else parts += Part(length, w.rainMmH)
    }
    return parts.filter { it.lengthM > 0 }
  }

  private fun reach(samples: List<RouteSample>, i: Int): Double {
    val from = if (i == 0) samples[0].distM else (samples[i - 1].distM + samples[i].distM) / 2
    val to = if (i == samples.lastIndex) samples[i].distM else (samples[i].distM + samples[i + 1].distM) / 2
    return to - from
  }

  /** The colour class of a rain: −2 not read, −1 dry. */
  private fun grade(mmH: Double?): Int = if (mmH == null) -2 else if (mmH < DRY_BELOW) -1 else HomeBoard.radarClass(mmH)

  /** « départ 8 h » or « départ maintenant », and « arrivée 9 h 20 », at the clock of the route. */
  fun ends(leavesUtc: Long?, now: Long, durationS: Int, offsetS: Int): Pair<String, String> {
    val leave = leavesUtc?.let { GoWords.time(it, offsetS) }
    val arrive = HomeBoard.hm((leavesUtc ?: now) + durationS, offsetS)
    return (if (leave != null) Lang.pick("départ $leave", "leaving at $leave") else Lang.pick("départ maintenant", "leaving now")) to Lang.pick("arrivée $arrive", "arriving at $arrive")
  }
}

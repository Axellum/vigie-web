package fr.auxfilsdesidees.vigie.data

import kotlin.math.abs

/** The card the Accueil of « Ici » shows about a journey: none, « Bienvenue » on arriving, « Vous êtes rentrés ? » back home. */
enum class TravelCard {
  NONE,
  WELCOME,
  BACK,
}

/**
 * A point where the place « Ici » was named by the site: its [territory] (« Bretagne », « Martinique », « Espagne »: a region
 * in metropolitan France, a territory overseas, a country abroad), its town [name] and its point, and [offsetS] the offset
 * from UTC read there (null until the weather of the point was read).
 */
data class Mark(val territory: String, val name: String, val lat: Double, val lon: Double, val offsetS: Int? = null) {
  fun at(lat: Double, lon: Double): Boolean = abs(this.lat - lat) < SAME && abs(this.lon - lon) < SAME

  private companion object {
    const val SAME = 1e-6
  }
}

/**
 * The journeys of the place « Ici » (sketch B of the voyage plan, chosen on 28/11/2026). The phone's position is read only when
 * the app opens, so a journey is seen from one opening to the next: [last] is where « Ici » was named last. When « Ici » is
 * named in another territory, [AWAY_KM] or more from there, a journey begins: [home] is the place left, [there] the territory
 * of the arrival, and the Accueil shows the card « Bienvenue » ([card]). Its button gives « Ici » a bell ([belled]: the
 * territory where it was given); back in the territory left, the card « Vous êtes rentrés ? » offers to take that bell away.
 * Kept on the phone only.
 */
data class Travel(
  val last: Mark? = null,
  val home: Mark? = null,
  val there: String? = null,
  val card: TravelCard = TravelCard.NONE,
  val belled: String? = null,
) {
  /**
   * « Ici » named at [to], in [territory] (null when the site gave no town: nothing changes until it does, so a journey
   * whose first opening had no network is still seen at the next one). [bell] is the bell « Ici » has now.
   */
  fun arrive(territory: String?, to: Place, bell: Bell?): Travel {
    val t = territory?.takeIf { it.isNotBlank() } ?: return this
    val kept = last?.takeIf { it.at(to.lat, to.lon) }?.offsetS
    val mark = Mark(t, to.name, to.lat, to.lon, kept)
    val left = home
    if (left == null) {
      val before = last
      // A border crossed near the last point (a town on the edge of a region) is not a journey.
      if (before == null || before.territory == t || km(before, to) < AWAY_KM) return copy(last = mark)
      return Travel(last = mark, home = before, there = t, card = TravelCard.WELCOME)
    }
    if (t == left.territory) return if (belled != null && bell != null) copy(last = mark, card = TravelCard.BACK) else Travel(last = mark)
    // Gone again before answering the way back: that card no longer applies.
    if (t == there) return copy(last = mark, card = if (card == TravelCard.BACK) TravelCard.NONE else card)
    // Near the place left but not in its territory (the airport of the way back): no welcome, the journey goes on.
    if (km(left, to) < AWAY_KM) return copy(last = mark, card = TravelCard.NONE)
    return copy(last = mark, there = t, card = TravelCard.WELCOME)
  }

  /** The weather of « Ici » was read at [lat], [lon]: the offset of that point is kept with the last mark. */
  fun read(lat: Double, lon: Double, offsetS: Int): Travel {
    val mark = last ?: return this
    return if (mark.at(lat, lon) && mark.offsetS != offsetS) copy(last = mark.copy(offsetS = offsetS)) else this
  }

  /** « Plus tard », or the card of a bell already on: the card goes, the journey stays. */
  fun later(): Travel = copy(card = TravelCard.NONE)

  /** « Recevoir les alertes »: the card goes and the bell it gave will be offered away on the way back. */
  fun belledHere(): Travel = copy(card = TravelCard.NONE, belled = there)

  /** « Arrêter » or « Garder » on the way back: the journey is over. */
  fun over(): Travel = Travel(last = last)

  private fun km(a: Mark, b: Place): Double = Geo.km(a.lat, a.lon, b.lat, b.lon)

  companion object {
    /** A move shorter than this is never a journey (the welcome would come at each border near home). */
    const val AWAY_KM = 50.0

    val NONE = Travel()
  }
}

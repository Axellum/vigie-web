package fr.auxfilsdesidees.vigie.data

/**
 * Where Vigie can watch the rain, the gusts and the hail for an alert, to say it before one is made: the server answers « outside »
 * beyond the boxes it asks Météo-France in (vigie-api, `in_piaf_box` and `island_of`), and only once the alert exists. A place inside is
 * not promised a forecast (Turin is in the box of France): the state of its alert tells it. Pure.
 */
object AlertZones {
  private class Box(val south: Double, val north: Double, val west: Double, val east: Double) {
    /** For the point the server keeps, to two decimals: London (51.51) is out of the box of France, by a kilometre. */
    fun holds(p: Place) = Geo.roundKm(p.lat) in south..north && Geo.roundKm(p.lon) in west..east
  }

  /** Mainland France and Corsica: PIAF for the rain, AROME-PI for the gusts and the hail. */
  private val FRANCE = Box(41.0, 51.5, -6.0, 10.5)

  /** The radar extended by Vigie: Martinique, then Guadeloupe, with the 0.04 degree the server takes around each. */
  private val ISLANDS = listOf(Box(14.335, 14.94, -61.29, -60.76), Box(15.785, 16.565, -61.865, -60.935))

  fun rain(p: Place): Boolean = FRANCE.holds(p) || ISLANDS.any { it.holds(p) }

  fun gustsAndHail(p: Place): Boolean = FRANCE.holds(p)
}

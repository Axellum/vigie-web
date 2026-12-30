package fr.auxfilsdesidees.vigie.data

/**
 * Where Vigie can watch the rain, the gusts and the hail for an alert, to say it before one is made: the server answers « outside »
 * beyond the boxes it asks Météo-France in (vigie-api, `in_piaf_box` and `island_of`), and only once the alert exists. A place inside is
 * not promised a forecast (Turin is in the box of France): the state of its alert tells it. Pure.
 */
object AlertZones {
  private class Box(val south: Double, val north: Double, val west: Double, val east: Double) {
    fun holds(node: Pair<Double, Double>) = node.first in south..north && node.second in west..east
  }

  /** The step of the grid the site asks the gusts and the hail on (`gustCell`), in degrees. */
  private const val GUST_STEP = 0.05

  /** Mainland France and Corsica: PIAF for the rain, AROME-PI for the gusts and the hail. */
  private val FRANCE = Box(41.0, 51.5, -6.0, 10.5)

  /** The radar extended by Vigie: Martinique, then Guadeloupe, with the 0.04 degree the server takes around each. */
  private val ISLANDS = listOf(Box(14.335, 14.94, -61.29, -60.76), Box(15.785, 16.565, -61.865, -60.935))

  /** The point the server keeps of an alert, to two decimals: the rain is asked there. */
  private fun kept(p: Place) = Geo.gridNode2(p.lat, p.lon)

  fun rain(p: Place): Boolean = kept(p).let { n -> FRANCE.holds(n) || ISLANDS.any { it.holds(n) } }

  /** Asked at the node of the wider grid: London, a kilometre out of the box for the rain (51.51), is asked at 51.50 and answered. */
  fun gustsAndHail(p: Place): Boolean = kept(p).let { (lat, lon) -> FRANCE.holds(Geo.gridNode(lat, lon, GUST_STEP)) }
}

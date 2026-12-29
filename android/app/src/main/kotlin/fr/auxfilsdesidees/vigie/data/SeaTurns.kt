package fr.auxfilsdesidees.vigie.data

import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos

/**
 * The turns of the sea along the coast, from those of its beaches ([of], by [PlaceMarks.beachId]: `/data/beach-tides.json`), for the
 * spots of the map: a spot turns with the beach nearest to it, as the pill of that beach beside it.
 */
class SeaTurns(val of: Map<String, List<TideExtreme>> = emptyMap()) {
  private class Beach(val lat: Double, val lon: Double, val turns: List<TideExtreme>)

  private val beaches = of.mapNotNull { (id, turns) -> PlaceMarks.pointOf(id)?.let { (lat, lon) -> Beach(lat, lon, turns) } }
  private val found = ConcurrentHashMap<Pair<Double, Double>, List<TideExtreme>>()

  /** The turns of the beach nearest to a point, within [NEAR_KM]; empty without one. */
  private fun near(lat: Double, lon: Double): List<TideExtreme> =
    found.getOrPut(lat to lon) {
      val east = cos(lat * PI / 180)
      fun far(b: Beach): Double = (b.lat - lat).let { it * it } + ((b.lon - lon) * east).let { it * it }
      beaches.minByOrNull(::far)?.takeIf { far(it) <= NEAR_DEG * NEAR_DEG }?.turns.orEmpty()
    }

  /**
   * The [pins] with the way of the sea and its third at [now], by its turns. The hour a pin was read for knows the way of its beginning
   * only: after a high water at 8:19 it still rises, until the next read of the map. Where the turns are not known a pin keeps the way of
   * its hour while that hour lasts, then has none.
   */
  fun follow(pins: List<MapPin>, now: Long): List<MapPin> =
    pins.map { pin ->
      val hour = pin.tideHour ?: return@map pin
      val sea = TidePorts.now(near(pin.lat, pin.lon), now)
      when {
        sea != null -> {
          val stage = if (sea.rangeM > FLAT_M) (if (sea.full < 1.0 / 3) "low" else if (sea.full > 2.0 / 3) "high" else "mid") else null
          pin.at(if (sea.rising) "rising" else "falling", stage)
        }
        now < hour + 3_600 -> pin
        else -> pin.at(null, null)
      }
    }

  /** With this way and this third, written too where the third is the figure of the pin: gone for want of turns, it comes back with them. */
  private fun MapPin.at(way: String?, third: String?): MapPin =
    copy(tide = way, stage = third, text = if (textIsThird) SeaMap.thirdWord(third) else text)

  private companion object {
    /** Every spot of the catalogue has a beach nearer than this (9.6 km at most, in the Gironde). */
    const val NEAR_KM = 12.0
    const val NEAR_DEG = NEAR_KM / 111.2
    /** The API gives no third under this range. */
    const val FLAT_M = 0.05
  }
}

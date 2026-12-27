package fr.auxfilsdesidees.vigie.data

import java.time.LocalDate
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.put

/**
 * What Vigie announced for the next day at the followed places, to be set against what a station measured (« Et hier, Vigie avait
 * raison ? »). On this phone only, never sent nor saved with its backups: for a cell of the weather grid (about 5 km) and a height,
 * the warmest of the next day as last read the day before, widgets included. The same rule as the site (`src/lib/forecastKept.ts`).
 */
class Announced(private val shelf: Shelf) {
  /** Keeps the warmest announced for the day after the one of the server's clock at the place. */
  fun keep(place: Place, point: PointNow) {
    val height = heightOf(point) ?: return
    if (point.serverUtc <= 0) return
    val today = LocalDate.ofEpochDay(Math.floorDiv(point.serverUtc + point.utcOffsetS, 86_400L))
    val next = today.plusDays(1).toString()
    val warmest = point.days.firstOrNull { it.date == next }?.tmaxC ?: return
    val oldest = today.minusDays(KEPT_DAYS).toString()
    val all = read(place).toMutableMap()
    all[height] = all[height].orEmpty() + (next to warmest)
    val recent = all.mapValues { (_, days) -> days.filterKeys { it >= oldest } }.filterValues { it.isNotEmpty() }
    val text = buildJsonObject { recent.forEach { (h, days) -> put(h, buildJsonObject { days.forEach { (date, c) -> put(date, c) } }) } }
    shelf.write(cellOf(place), text.toString())
  }

  /** The warmest announced for this place, by date. */
  fun at(place: Place, point: PointNow): Map<String, Double> = heightOf(point)?.let { read(place)[it] }.orEmpty()

  /** What was announced for the places no longer followed goes away. */
  fun keepOnly(places: List<Place>) {
    val kept = places.map(::cellOf).toSet()
    shelf.names().filter { it !in kept }.forEach(shelf::delete)
  }

  private fun read(place: Place): Map<String, Map<String, Double>> =
    try {
      (shelf.read(cellOf(place))?.let(Json::parseToJsonElement) as? JsonObject)
        .orEmpty()
        .mapValues { (_, days) -> (days as? JsonObject).orEmpty().mapNotNull { (date, c) -> (c as? JsonPrimitive)?.doubleOrNull?.let { date to it } }.toMap() }
    } catch (err: Exception) {
      emptyMap()
    }

  private companion object {
    /** The seven days shown end four days ago at the latest (`AnalysisBoard`). */
    const val KEPT_DAYS = 11L
    const val HEIGHT_STEP_M = 50

    fun heightOf(point: PointNow): String? = point.forecastElevationM?.let { "${(it / HEIGHT_STEP_M).roundToInt() * HEIGHT_STEP_M}" }

    fun cellOf(place: Place): String {
      val (lat, lon) = Geo.gridNode2(place.lat, place.lon, 0.05)
      return String.format(Locale.ROOT, "%.2f_%.2f", lat, lon)
    }
  }
}

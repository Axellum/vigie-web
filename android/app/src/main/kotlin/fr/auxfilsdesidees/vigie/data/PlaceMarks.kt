package fr.auxfilsdesidees.vigie.data

import java.util.GregorianCalendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** The sea at a beach at an instant: how [full] it is from 0 (low water) to 1 (high water), whether it is [rising], and its [next] turn. */
data class TideMark(val full: Double, val rising: Boolean, val next: Long)

/**
 * The snow of a ski area by the snow model: how far down it comes, from 0 (bare) to 1 (to the foot), and how deep it is
 * at the top, cm; each null when the model does not say.
 */
data class SnowMark(val fill: Double?, val topCm: Int?)

/** What the pill of a beach or of a ski area says of the place itself, beside its weather. */
data class PlaceMark(val tide: TideMark? = null, val snow: SnowMark? = null) {
  /** The part of a pill's picture this draws: the water by steps of a twentieth, so that a picture lasts some minutes. */
  val key: String
    get() =
      when {
        tide != null -> "t${(tide.full * 20).roundToInt()}${if (tide.rising) "u" else "d"}"
        snow?.fill != null -> "s${(snow.fill * 20).roundToInt()}${if (snow.fill > 0) "" else "-"}"
        else -> "?"
      }
}

/**
 * One answer for each kind of place: the turns of the sea at each beach, or the snow of each ski area with the [day] of its model
 * (« 2026-12-16 »), and the credit.
 */
data class PlaceStates<T>(val of: Map<String, T>, val attribution: String?, val day: String? = null)

/**
 * The tide of the beaches and the snow of the ski areas of the map's pills, as the site's home map draws them (`placeMarks.ts`):
 * `/data/beach-tides.json`, the turns of the sea at every beach of France, and `/data/ski.json`. An answer that is not usable is
 * null; a beach of a lake is not in it, and has its flag alone.
 */
object PlaceMarks {
  /** A beach by its point, as the list of the places and that of the tides both give it; the same as the id of its pill. */
  fun beachId(lat: Double, lon: Double): String = String.format(Locale.ROOT, "%s@%.4f,%.4f", TownKind.Beach.wire, lat, lon)

  /** The point of a [beachId]; null for another id. */
  fun pointOf(id: String): Pair<Double, Double>? {
    val (lat, lon) = id.substringAfter("${TownKind.Beach.wire}@", "").split(',').map { it.toDoubleOrNull() }.takeIf { it.size == 2 } ?: return null
    return (lat ?: return null) to (lon ?: return null)
  }

  fun tides(text: String): PlaceStates<List<TideExtreme>>? {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
    if ((root["usable"] as? JsonPrimitive)?.booleanOrNull != true) return null
    val start = root["startUtc"].num()?.toLong() ?: return null
    val fields = root["fields"].arr().map { it.str() }
    val (la, lo, cu) = listOf("lat", "lon", "curve").map { fields.indexOf(it) }
    if (la < 0 || lo < 0 || cu < 0) return null
    val curves =
      root["curves"].arr().map { curve ->
        curve.arr().mapNotNull { turn ->
          val (minutes, high, cm) = turn.arr().map { it.num() }.takeIf { it.size >= 3 } ?: return@mapNotNull null
          TideExtreme(start + (minutes ?: return@mapNotNull null).toLong() * 60, high == 1.0, (cm ?: return@mapNotNull null) / 100)
        }
      }
    val of = HashMap<String, List<TideExtreme>>()
    for (raw in root["beaches"].arr()) {
      val row = raw.arr()
      val lat = row.getOrNull(la).num() ?: continue
      val lon = row.getOrNull(lo).num() ?: continue
      val curve = curves.getOrNull(row.getOrNull(cu).num()?.toInt() ?: continue) ?: continue
      of[beachId(lat, lon)] = curve
    }
    return PlaceStates(of, root["attribution"].str())
  }

  fun snow(text: String): PlaceStates<SnowMark>? {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
    if (root["status"].str() != "ok") return null
    val of = HashMap<String, SnowMark>()
    for (raw in root["areas"].arr()) {
      val area = raw as? JsonObject ?: continue
      val known = area["snowModelStatus"].str() == "available"
      of[area["id"].str() ?: continue] =
        SnowMark(
          fill = area["snowFillRatio"].num()?.takeIf { known }?.coerceIn(0.0, 1.0),
          topCm = area["topDepthCm"].num()?.takeIf { known && it >= 0 }?.roundToInt(),
        )
    }
    return PlaceStates(of, root["attribution"].str(), root["modelDate"].str())
  }

  /**
   * Whether the snow of the model of [day] is still worth drawing at [now]: Météo-France writes its model every day, and it can stop
   * (nine days in December 2026). The site and the Home Assistant card draw it for as long.
   */
  fun snowIsRecent(day: String?, now: Long): Boolean {
    val (y, m, d) = day?.let { DAY.matchEntire(it) }?.destructured ?: return false
    val calendar = GregorianCalendar(TimeZone.getTimeZone("UTC"), Locale.ROOT).apply { clear() }
    calendar.set(y.toInt(), m.toInt() - 1, d.toInt())
    return Math.floorDiv(now, 86_400L) - Math.floorDiv(calendar.timeInMillis / 1000, 86_400L) <= SNOW_DRAWN_DAYS
  }

  /** The sea at [t] between two turns of [extremes]; null outside them, and where there is hardly any tide. */
  fun tideMark(extremes: List<TideExtreme>?, t: Long): TideMark? {
    val now = extremes?.let { TidePorts.now(it, t) } ?: return null
    if (now.rangeM < TidePorts.HARDLY_ANY_M) return null
    // Hundredths: two pills of the same water are the same.
    return TideMark(Math.round(now.full * 100) / 100.0, now.rising, now.next.timeUtc)
  }

  /**
   * The next high and low waters after [now] of the turns its pill is drawn from ([extremes]), for the sheet of a beach; null once
   * they are all past. Where the sea hardly moves (its pill has the flag alone), that and no hour. Of the [coefficients], the one of
   * the first of these waters. [attribution]: the credit of the list.
   */
  fun nextWaters(extremes: List<TideExtreme>, now: Long, coefficients: List<TideCoefficient>, attribution: String?): BeachTide? {
    val next = extremes.firstOrNull { it.timeUtc > now } ?: return null
    val hardly = (TidePorts.now(extremes, now)?.rangeM ?: Double.MAX_VALUE) < TidePorts.HARDLY_ANY_M
    if (hardly) return BeachTide(null, null, null, null, TideSources.modelOf(attribution), attribution, hardly = true)
    fun after(high: Boolean) = extremes.firstOrNull { it.timeUtc > now && it.high == high }?.timeUtc
    return BeachTide(next.high, after(true), after(false), TidePorts.coefficientOf(coefficients, next), TideSources.modelOf(attribution), attribution)
  }

  /**
   * Where the French coefficient means something: the Atlantic, Channel and North Sea coasts of mainland France (the site's
   * `showsFrenchCoefficient`); the API works it out for any point.
   */
  fun showsFrenchCoefficient(lat: Double, lon: Double): Boolean {
    val england = lat > 49.95 && lon < 1.45
    val spain = lat < 43.36 && lon < -1.79
    return lat in 43.2..51.2 && lon in -5.8..2.7 && !england && !spain
  }

  private const val SNOW_DRAWN_DAYS = 15
  private val DAY = Regex("(\\d{4})-(\\d{2})-(\\d{2})")

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

  private fun JsonElement?.num(): Double? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }
}

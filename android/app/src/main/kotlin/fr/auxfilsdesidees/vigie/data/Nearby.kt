package fr.auxfilsdesidees.vigie.data

import java.net.URLEncoder
import java.time.Instant
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sqrt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/*
 * What is around a place, for « Sorties »: the beaches (`/v1/beaches`, « Mer ») and the ski areas (`/v1/ski/areas`,
 * « Pistes »), the avalanche bulletin of an area (`/v1/avalanches`), and the tide and the bathing water of a beach kept
 * (`/v1/tides`, `/v1/sea/places`). The catalogues are OpenStreetMap's and the IGN's, merged by Vigie: a beach listed is not a
 * statement that it is monitored or safe, an area listed not one that it is open.
 */

/**
 * A beach of the catalogue: [sea] false = by a lake or a river; [distanceKm] from the point asked. [openSea] is whether it faces the
 * open sea (`exposure`, worked out by Vigie for France): false when it is sheltered or when that is not sure, null when the answer does
 * not judge it (an API without the field, the other countries).
 */
data class NearBeach(
  val id: String,
  val name: String,
  val lat: Double,
  val lon: Double,
  val sea: Boolean,
  val distanceKm: Double,
  val openSea: Boolean? = null,
) {
  /** The waves and the tide Vigie reads are those of the open sea: not told at a lake, a marine lake, a ria or a closed bay. */
  val tellsSea: Boolean
    get() = sea && openSea != false

  /** Whether the answer has it in France: the only country whose beaches it judges. */
  val french: Boolean
    get() = openSea != null
}

/**
 * A ski area of the catalogue: its lifts in service (French ones only, from the IGN) and the lowest and highest point of
 * them ([footM], [topM]; null when no lift gives a height).
 */
data class SkiArea(
  val id: String,
  val name: String,
  val lat: Double,
  val lon: Double,
  val distanceKm: Double,
  val footM: Int?,
  val topM: Int?,
  val lifts: Int?,
  val gondolas: Int = 0,
  val chairs: Int = 0,
  val drags: Int = 0,
  val country: String? = null,
)

/** A list the API serves (one of the two catalogues around a point, the hours of a spot), and its credit. */
data class Catalogue<T>(val items: List<T>, val attribution: String?)

/** A level of the bulletin over a band of heights ([lowerM] to [upperM], open when null) and optional part of the day (`earlier` / `later`). */
data class DangerBand(val level: Int, val lowerM: Int?, val upperM: Int?, val period: String? = null)

/** A display line of the bulletin's levels: a band, or ([peak]) the bulletin's maximum when every band stays under it. */
data class RatingBand(val level: Int, val lowerM: Int?, val upperM: Int?, val period: String? = null, val peak: Boolean = false)

/** A problem of the bulletin (`wind_slab`, `wet_snow`…) and the slopes it is on (`N`, `NE`…). */
data class AvalancheProblem(val type: String, val aspects: List<String>)

/** What the bulletin says of the days after it: from when, in a few words. */
data class AvalancheTrend(val fromUtc: Long?, val text: String)

/**
 * The avalanche bulletin of the massif of a point (`/v1/avalanches`, Météo-France's BRA in France), in its own words: the
 * level by height, the problems and their slopes, two highlights, the trend, and where to read it all.
 */
data class AvalancheBulletin(
  val region: String?,
  val maxLevel: Int?,
  val bands: List<DangerBand>,
  val problems: List<AvalancheProblem>,
  val activity: String?,
  val snowpack: String?,
  val trend: List<AvalancheTrend>,
  val publishedUtc: Long?,
  val validUntilUtc: Long?,
  val url: String?,
  val attribution: String?,
  /** The danger and the validity of every bulletin of the answer, this one first. */
  val dangers: List<Danger> = listOf(Danger(maxLevel, null, validUntilUtc)),
  /** The air of the massif every six hours (`massif_weather`, in France); empty where the bulletin does not give it. */
  val air: List<MassifHour> = emptyList(),
) {
  /** Whether it still holds at [now]; one that does not say until when is taken as it is. */
  fun inForce(now: Long): Boolean = validUntilUtc == null || now < validUntilUtc

  /**
   * The level at a height: the band that holds it, the highest level of the bulletin when none does. When the level changes
   * during the day, the band of each part of the day and the highest of them, so the level is never under what the day reaches.
   * A bulletin that does not change during the day reads as it always did, the first band that holds the height: two bands
   * split at the treeline have no height here, and the lower one comes first.
   */
  fun levelAt(heightM: Int): Int? =
    bands
      .groupBy { it.period }
      .values
      .mapNotNull { part -> part.firstOrNull { (it.lowerM ?: Int.MIN_VALUE) <= heightM && heightM < (it.upperM ?: Int.MAX_VALUE) }?.level }
      .maxOrNull() ?: maxLevel
}

/**
 * The tide of a beach (`/v1/tides`): rising or not now, the next high and low waters, the coefficient Vigie estimates of the first, and
 * what the tide is computed from as the answer names it (`model`: « FES2022b », « FES2022b + REFMAR », « EOT20 »), null when
 * the answer does not say.
 */
data class BeachTide(
  val rising: Boolean?,
  val nextHigh: Long?,
  val nextLow: Long?,
  val coefficient: Int?,
  val model: String? = null,
  /** The API's credit of the tide (`attribution` of `/v1/tides`): who made its model, its licence and its links. */
  val attribution: String? = null,
  /** Hardly any tide here ([TidePorts.HARDLY_ANY_M]): its hours mean little, and are not given. */
  val hardly: Boolean = false,
  /** Those of the answer, from the tide that falls: [coefficient] is the one of the next water. */
  val coefficients: List<TideCoefficient> = emptyList(),
  /** The height of the water hour by hour, and every high and low water of the answer: what the ribbon of the Mer page draws. */
  val heights: Map<Long, Double> = emptyMap(),
  val extremes: List<TideExtreme> = emptyList(),
)

/** Reads the answers of « Sorties », as tolerant as [VigieParser]: a missing field becomes null, never a guess. */
object NearbyParser {
  /** The ids of the ski areas begin so (« ski-avoriaz-b83a »); the beaches kept with them have none of it. */
  private const val AREA = "ski-"

  /** Whether the id kept [id] is that of a ski area, not of a beach. */
  fun isArea(id: String): Boolean = id.startsWith(AREA)

  /** The name an [id] of a ski area gives away, for one that was not read: « ski-la-clusaz-74f9 », « La clusaz ». */
  fun areaName(id: String): String =
    id.removePrefix(AREA).replace(Regex("-[0-9a-f]{4}$"), "").replace('-', ' ').replaceFirstChar { it.uppercase() }

  fun beaches(text: String): Catalogue<NearBeach> {
    val root = Json.parseToJsonElement(text).obj()
    val items =
      root["beaches"].arr().mapNotNull { it.objOrNull() }.mapNotNull { b ->
        NearBeach(
          id = b["id"].str() ?: return@mapNotNull null,
          name = b["name"].str() ?: return@mapNotNull null,
          lat = b["lat"].dbl() ?: return@mapNotNull null,
          lon = b["lon"].dbl() ?: return@mapNotNull null,
          sea = b["water"].str() == "sea",
          distanceKm = b["distance_km"].dbl() ?: return@mapNotNull null,
          openSea = if ("exposure" in b && b["country"].str() == "FR") b["exposure"].str() == "open" else null,
        )
      }
    return Catalogue(items.sortedBy { it.distanceKm }, root["attribution"].str())
  }

  fun areas(text: String): Catalogue<SkiArea> {
    val root = Json.parseToJsonElement(text).obj()
    val items =
      root["areas"].arr().mapNotNull { it.objOrNull() }.mapNotNull { a ->
        val kinds = a["lift_kinds"].objOrNull()
        SkiArea(
          id = a["id"].str() ?: return@mapNotNull null,
          name = a["name"].str() ?: return@mapNotNull null,
          lat = a["lat"].dbl() ?: return@mapNotNull null,
          lon = a["lon"].dbl() ?: return@mapNotNull null,
          distanceKm = a["distance_km"].dbl() ?: return@mapNotNull null,
          footM = a["foot_m"].int(),
          topM = a["top_m"].int(),
          lifts = a["lifts"].int(),
          gondolas = kinds?.get("gondola").int() ?: 0,
          chairs = kinds?.get("chair").int() ?: 0,
          drags = kinds?.get("drag").int() ?: 0,
          country = a["country"].str(),
        )
      }
    return Catalogue(items.sortedBy { it.distanceKm }, root["attribution"].str())
  }

  /**
   * Ski areas returned for a map bounding box (`/v1/ski/areas?bbox=...`), where `distance_km` is absent (`null`).
   * Ordered largest first (`lifts`, then `top_m`, then name) so major resorts keep their labels on the map.
   */
  fun areasByBox(text: String): Catalogue<SkiArea> {
    val root = Json.parseToJsonElement(text).obj()
    val items =
      root["areas"].arr().mapNotNull { it.objOrNull() }.mapNotNull { a ->
        val kinds = a["lift_kinds"].objOrNull()
        SkiArea(
          id = a["id"].str() ?: return@mapNotNull null,
          name = a["name"].str()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
          lat = a["lat"].dbl() ?: return@mapNotNull null,
          lon = a["lon"].dbl() ?: return@mapNotNull null,
          distanceKm = a["distance_km"].dbl() ?: 0.0,
          footM = a["foot_m"].int(),
          topM = a["top_m"].int(),
          lifts = a["lifts"].int(),
          gondolas = kinds?.get("gondola").int() ?: 0,
          chairs = kinds?.get("chair").int() ?: 0,
          drags = kinds?.get("drag").int() ?: 0,
          country = a["country"].str(),
        )
      }
        .sortedWith(
          compareByDescending<SkiArea> { it.lifts ?: -1 }
            .thenByDescending { it.topM ?: -1 }
            .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    return Catalogue(items, root["attribution"].str())
  }

  /**
   * The first bulletin of the answer; null without one (no service here, or out of the season). An answer that says the bulletin could
   * not be read is an error, asked again soon: it says nothing of the danger, and must not take the place of the last one known.
   */
  fun bulletin(text: String): AvalancheBulletin? {
    val root = Json.parseToJsonElement(text).obj()
    val b = root["bulletins"].arr().firstOrNull()?.objOrNull()
    if (b == null) {
      check(root["status"].str() != "unavailable") { "bulletin not read" }
      return null
    }
    return AvalancheBulletin(
      region = b["regions"].arr().firstOrNull()?.objOrNull()?.get("name").str() ?: root["region_name"].str(),
      maxLevel = b["max_danger_level"].int(),
      bands =
        b["danger_ratings"].arr().mapNotNull { it.objOrNull() }.mapNotNull { r ->
          val e = r["elevation"].objOrNull()
          val period = r["valid_time_period"].str()?.takeIf { it == "earlier" || it == "later" }
          DangerBand(r["level"].int() ?: return@mapNotNull null, e?.get("lower_bound").metres(), e?.get("upper_bound").metres(), period)
        },
      problems =
        b["avalanche_problems"].arr().mapNotNull { it.objOrNull() }.mapNotNull { p ->
          AvalancheProblem(p["problem_type"].str() ?: return@mapNotNull null, p["aspects"].arr().mapNotNull { it.str() })
        },
      activity = b["avalanche_activity_highlights"].str()?.takeIf { it.isNotBlank() },
      snowpack = b["snowpack_highlights"].str()?.takeIf { it.isNotBlank() },
      trend =
        b["tendency"].arr().mapNotNull { it.objOrNull() }.mapNotNull { t ->
          AvalancheTrend(t["valid_from"].str()?.let(VigieParser::isoSeconds), t["highlights"].str()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null)
        },
      publishedUtc = b["publication_time"].str()?.let(VigieParser::isoSeconds),
      validUntilUtc = b["valid_until"].str()?.let(VigieParser::isoSeconds),
      url = b["bulletin_url"].str() ?: root["bulletin_url"].str(),
      attribution = root["attribution"].str() ?: b["attribution"].str(),
      dangers =
        root["bulletins"].arr().mapNotNull { it.objOrNull() }.map { d ->
          val from = d["valid_from"].str()?.let(VigieParser::isoSeconds)
          Danger(d["max_danger_level"].int(), from, d["valid_until"].str()?.let(VigieParser::isoSeconds) ?: from?.plus(NO_END_VALID_S))
        },
      air =
        b["massif_weather"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
          val winds =
            h["winds"].arr().mapNotNull { it.objOrNull() }.mapNotNull { w -> MassifWind(w["elevation_m"].int() ?: return@mapNotNull null, w["speed_kmh"].dbl() ?: return@mapNotNull null) }
          MassifHour(h["time"].str()?.let(VigieParser::isoSeconds) ?: return@mapNotNull null, winds.sortedBy { it.elevationM }, h["freezing_level_m"].int(), h["rain_snow_limit_m"].int())
        }.sortedBy { it.ts },
    )
  }

  /** How long a bulletin without an end holds after it begins: the API's own rule (`NO_END_VALID_FOR` of vigie-api). */
  private const val NO_END_VALID_S = 26 * 3600L

  fun tide(text: String): BeachTide? {
    val root = Json.parseToJsonElement(text).obj()
    val now = root["now"].objOrNull() ?: return null
    val trend = now["trend"].str()
    val coefficients =
      root["coefficients_estimated"].arr().mapNotNull { it.objOrNull() }.mapNotNull { k ->
        TideCoefficient(k["brest_high_water_utc"].long() ?: return@mapNotNull null, k["value"].dbl() ?: return@mapNotNull null)
      }
    val nextHigh = now["next_high"].objOrNull()?.get("time_utc").long()
    val nextLow = now["next_low"].objOrNull()?.get("time_utc").long()
    val next = listOfNotNull(nextHigh?.let { TideExtreme(it, true, 0.0) }, nextLow?.let { TideExtreme(it, false, 0.0) }).minByOrNull { it.timeUtc }
    return BeachTide(
      rising = trend?.let { it == "rising" },
      nextHigh = nextHigh,
      nextLow = nextLow,
      coefficient = next?.let { TidePorts.coefficientOf(coefficients, it) },
      model = root["model"].str()?.trim()?.takeIf { it.isNotEmpty() },
      attribution = root["attribution"].str()?.trim()?.takeIf { it.isNotEmpty() },
      coefficients = coefficients,
      heights =
        root["heights"].arr().mapNotNull { it.objOrNull() }
          .mapNotNull { h -> (h["time_utc"].long() ?: return@mapNotNull null) to (h["height_m"].dbl() ?: return@mapNotNull null) }
          .toMap(),
      extremes =
        root["extremes"].arr().mapNotNull { it.objOrNull() }
          .mapNotNull { e ->
            val high = when (e["kind"].str()) { "high" -> true; "low" -> false; else -> return@mapNotNull null }
            TideExtreme(e["time_utc"].long() ?: return@mapNotNull null, high, e["height_m"].dbl() ?: return@mapNotNull null)
          }
          .sortedBy { it.timeUtc },
    )
  }

  /** South, west, north, east: the five overseas departments whose bathing sites the API lists (vigie-api `tools/build_places.py`). */
  private val OVERSEAS_BATHING = listOf(
    doubleArrayOf(15.8, -61.9, 16.6, -60.9), // Guadeloupe
    doubleArrayOf(14.35, -61.25, 14.9, -60.75), // Martinique
    doubleArrayOf(2.1, -54.6, 5.8, -51.6), // Guyane
    doubleArrayOf(-21.4, 55.2, -20.85, 55.85), // La Réunion
    doubleArrayOf(-13.05, 45.0, -12.6, 45.35), // Mayotte
  )

  /** The box of mainland France. */
  fun inMainland(lat: Double, lon: Double): Boolean = lat in 41.0..51.5 && lon in -5.5..9.8

  /** Whether Vigie lists monitored bathing sites here: mainland France and the five overseas departments. */
  fun hasBathingSites(lat: Double, lon: Double): Boolean =
    inMainland(lat, lon) ||
      OVERSEAS_BATHING.any { (s, w, n, e) -> lat in s..n && lon in w..e }

  /**
   * The class of the bathing water of a beach (`excellent`, `good`, `sufficient`, `poor`…): the monitored bathing site of
   * `/v1/sea/places?type=bathing` nearest to it within 1 km (the Sea page's rule); null without one.
   */
  fun bathingQuality(text: String, lat: Double, lon: Double): String? {
    val k = cos(Math.toRadians(lat))
    return Json.parseToJsonElement(text).obj()["places"].arr().mapNotNull { it.objOrNull() }
      .filter { it["type"].str() == "bathing" && it["quality"].str() != null }
      .mapNotNull { p ->
        val la = p["lat"].dbl() ?: return@mapNotNull null
        val lo = p["lon"].dbl() ?: return@mapNotNull null
        val km = 111.2 * sqrt((la - lat) * (la - lat) + (lo - lon) * k * (lo - lon) * k)
        if (km <= 1.0) km to p["quality"].str()!! else null
      }
      .minByOrNull { it.first }
      ?.second
  }

  private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

  private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  private fun JsonElement?.int(): Int? = prim()?.takeIf { !it.isString }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }

  private fun JsonElement?.long(): Long? = prim()?.takeIf { !it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

  private val DIGITS = Regex("""\d+""")

  /**
   * An altitude bound of a bulletin, in metres: a number, or a string of digits as the EAWS bulletins give it (`"2600"`),
   * like the card's `boundText`. The treeline (`"treeline"`) has no height: unknown here.
   */
  private fun JsonElement?.metres(): Int? = prim()?.let { p -> if (p.isString) p.content.takeIf { DIGITS.matches(it) }?.toIntOrNull() else int() }
}

/** A text of the API and when it was read (seconds since 1970). */
data class Stamped(val text: String, val readUtc: Long)

/**
 * Reads what « Sorties » shows and keeps each answer on the phone ([shelf]), to show it at once and without network.
 * Every read of `/v1/point` (the place with its sea, a beach, the top and the foot of an area) waits for its turn at [gate],
 * its own share of the ten a minute the public server allows: four, so that the Accueil, the Mer tab and the map keep theirs.
 * The top and the foot of an area are one read of `/v1/points` at their heights, one turn ([readHeights]); from a server
 * that does not take the heights, two of `/v1/point`, two turns.
 * The other routes are not limited that way. The copies older than two days go ([prune]).
 */
class NearbyReader(
  val baseUrl: String = VigieRepository.BASE_URL,
  private val shelf: Shelf? = null,
  private val gate: PointGate = PointGate(max = GATE),
  private val clock: () -> Long = System::currentTimeMillis,
  private val fetch: suspend (String) -> String = VigieRepository::httpGet,
  private val fetchAgain: suspend (String) -> String = fetch,
) {
  /** The copy of [name] on the phone; null without one. */
  suspend fun saved(name: String): Stamped? = shelf?.let { s -> onDisk { s.read(name)?.let(::unwrap) } }

  /**
   * Reads [url] (its turn at the gate for `/v1/point`) and keeps the answer under [name]; official warnings with those still known of a
   * source that gave the API nothing ([KeptWarnings]). [check] throws for an answer that tells nothing: the read fails, and the copy of
   * the last good one stays on the phone. [again]: asked of the server itself, whatever the phone's HTTP cache still holds ([fetchAgain]).
   */
  suspend fun read(name: String, url: String, again: Boolean = false, check: suspend (Stamped) -> Unit = {}): Stamped {
    if ("/v1/point?" in url) gate.take()
    val answer = Stamped((if (again) fetchAgain else fetch)(url), clock() / 1000)
    val got = if ("/v1/vigilances?" in url) answer.copy(text = KeptWarnings.joined(answer.text) { saved(name)?.text }) else answer
    check(got)
    shelf?.let { s -> onDisk { s.write(name, wrap(got)) } }
    return got
  }

  /** False once the server has said that `/v1/points` does not take an altitude: the ends of an area are then read as before. */
  @Volatile private var heightsTogether = true

  /** Whether the top and the foot of an area are asked in one read ([readHeights]): true until the server says it cannot. */
  val readsHeightsTogether: Boolean
    get() = heightsTogether

  /**
   * The top and the foot of an area in one read of `/v1/points` at their two altitudes ([together], from [Asks.heights]; vigie-api
   * #460): one turn at the gate, as one read, where the two reads of `/v1/point` took two and the second area opened within the
   * minute waited 40 to 54 s for one of its ends (seen on 22/12/2026). Each end is kept under its own name ([top], [foot], from
   * [Asks.height]), as its read of `/v1/point` keeps it, so that the copies and the screen do not change. An end the server could
   * not read is null, and its copy stays.
   *
   * Null when the server does not take the altitudes (it refuses the third number with a 422, as before vigie-api #460, or
   * answers without them or without the hour by hour temperature, as before vigie-api #466): the caller reads each end with
   * `/v1/point`, and so do the next reads while the app runs.
   */
  suspend fun readHeights(top: Pair<String, String>, foot: Pair<String, String>, topM: Int, footM: Int, together: String, again: Boolean = false): Pair<Stamped?, Stamped?>? {
    gate.take()
    val text =
      try {
        (if (again) fetchAgain else fetch)(together)
      } catch (err: ApiException) {
        if (err.status != 422) throw err
        null
      }
    val ends = text?.let { VigieParser.pointsAtHeights(it, listOf(topM, footM)) }
    if (ends == null) {
      heightsTogether = false
      return null
    }
    val now = clock() / 1000
    val got = ends.map { t -> t?.let { Stamped(it, now) } }
    shelf?.let { s ->
      onDisk {
        got[0]?.let { s.write(top.first, wrap(it)) }
        got[1]?.let { s.write(foot.first, wrap(it)) }
      }
    }
    return got[0] to got[1]
  }

  /** Removes the copies read more than [maxAgeS] seconds ago. */
  suspend fun prune(maxAgeS: Long = 2 * 86_400L) {
    val s = shelf ?: return
    val now = clock() / 1000
    onDisk { s.names().filter { n -> s.read(n)?.let(::unwrap)?.let { now - it.readUtc > maxAgeS } ?: true }.forEach(s::delete) }
  }

  private fun wrap(s: Stamped): String =
    buildJsonObject {
        put("read_utc", s.readUtc)
        put("text", s.text)
      }
      .toString()

  private fun unwrap(text: String): Stamped? =
    try {
      val o = Json.parseToJsonElement(text) as? JsonObject
      val t = (o?.get("text") as? JsonPrimitive)?.contentOrNull
      val at = (o?.get("read_utc") as? JsonPrimitive)?.longOrNull
      if (t != null && at != null) Stamped(t, at) else null
    } catch (err: Exception) {
      null
    }

  private suspend fun <T> onDisk(work: () -> T): T? =
    withContext(Dispatchers.IO) {
      try {
        work()
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        null
      }
    }

  /** The names and the addresses of the reads, one place each so that the copies and the screen agree. */
  companion object Asks {
    /**
     * Four of the server's ten reads of `/v1/point` a minute: the top and the foot of two areas opened within a minute. With
     * three, the second area waited up to a minute for one of its ends.
     */
    const val GATE = 4

    private fun p2(lat: Double, lon: Double): String {
      val (nLat, nLon) = Geo.gridNode2(lat, lon)
      return String.format(Locale.ROOT, "%.2f_%.2f", nLat, nLon)
    }

    private fun q2(lat: Double, lon: Double) = Geo.nodeQuery(lat, lon, "near_lat", "near_lon")

    /**
     * The point of a beach or of a ski area of the public lists, as the list gives it: it says which beach or which area is read
     * (their names and ids are public), not where the phone is, and the API finds the massif of an area on it. Rounded to a
     * kilometre, Aussois and La Sambuy fell in the massif next to theirs: its avalanche bulletin, not their own.
     */
    private fun listed(lat: Double, lon: Double) = String.format(Locale.ROOT, "lat=%.4f&lon=%.4f", lat, lon)

    private fun id(s: String) = s.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")

    /** The beaches within 14 km of a place, its point sent at two decimals (about 1 km), as everything that says where the phone is. */
    fun beaches(baseUrl: String, lat: Double, lon: Double) = "beaches_${p2(lat, lon)}" to "$baseUrl/v1/beaches?${q2(lat, lon)}&radius_km=14&limit=50"

    fun areas(baseUrl: String, lat: Double, lon: Double) = "areas_${p2(lat, lon)}" to "$baseUrl/v1/ski/areas?${q2(lat, lon)}&radius_km=15&limit=30"

    /** The surf spots and where they are: the list the choice of the spots of a place reads. */
    fun spots(baseUrl: String) = "spots" to "$baseUrl/v1/activities/overview"

    /** The 72 hours of a spot: the first of the reads of the Mer tab ([BeachReader]), alone. */
    fun spotHours(baseUrl: String, spotId: String) = "spot_${id(spotId)}" to "$baseUrl/v1/surf/spots/${URLEncoder.encode(spotId, "UTF-8")}?days=3"

    fun beach(baseUrl: String, b: NearBeach) = "beach_${id(b.id)}" to "$baseUrl/v1/point?${listed(b.lat, b.lon)}&compact=false&marine=true"

    /** The weather of a followed beach answered for from afar, and its official warnings, as those of a kept place: at its node of a kilometre. */
    fun followed(baseUrl: String, at: Place) = "go_${p2(at.lat, at.lon)}" to VigieRepository.pointUrl(baseUrl, at)

    fun followedWarnings(baseUrl: String, at: Place) = "gowarn_${p2(at.lat, at.lon)}" to VigieRepository.vigilancesUrl(baseUrl, at)

    /**
     * The tide of a beach over the 72 hours its page shows, asked from 18 hours before [nowS]: the answer has the coefficients of its window
     * alone, and the water that falls may come from a high water of Brest fifteen hours and a half ago (Dunkerque).
     */
    fun tide(baseUrl: String, b: NearBeach, nowS: Long): Pair<String, String> {
      val start = Instant.ofEpochSecond((nowS - Math.floorMod(nowS, 3600L)) - 18 * 3600)
      // A name of its own: a tide kept by an earlier version has one day.
      return "tide3d_${id(b.id)}" to "$baseUrl/v1/tides?${listed(b.lat, b.lon)}&start=$start&days=4&interval_minutes=60"
    }

    fun bathing(baseUrl: String, b: NearBeach) =
      "bathing_${id(b.id)}" to String.format(Locale.ROOT, "%s/v1/sea/places?type=bathing&near_lat=%.4f&near_lon=%.4f&radius_km=2&limit=20", baseUrl, b.lat, b.lon)

    /** An area at a height (its top or its foot): the weather the API works out for that height. */
    fun height(baseUrl: String, a: SkiArea, m: Int?) =
      "ski_${id(a.id)}_${m ?: "x"}" to "$baseUrl/v1/point?${listed(a.lat, a.lon)}&compact=false${if (m != null) "&elevation=$m" else ""}"

    /**
     * The top and the foot of an area in one read of `/v1/points` (vigie-api #460): the point of the public list, as [height]
     * sends it, at each altitude, with the 72 hours and the 14 days `/v1/point` gives with `compact=false`.
     */
    fun heights(baseUrl: String, a: SkiArea, topM: Int, footM: Int): String {
      val at = String.format(Locale.ROOT, "%.4f,%.4f", a.lat, a.lon)
      return "$baseUrl/v1/points?at=$at,$topM&at=$at,$footM&hours=72&days=14"
    }

    /**
     * The avalanche bulletin of an area: in France that of Météo-France alone. Beside the border the API gives that of Switzerland
     * first, which has none for Avoriaz or Balme while theirs is at 3, and one for the Jura, where no massif of France is covered.
     */
    fun avalanches(baseUrl: String, a: SkiArea): Pair<String, String> {
      val url = "$baseUrl/v1/avalanches?${listed(a.lat, a.lon)}"
      return if (a.country == "FR") "bra_${id(a.id)}" to "$url&source=meteofrance" else "avalanches_${id(a.id)}" to url
    }
  }
}

/**
 * The beaches and the areas the user keeps (the star), by their ids, in the order they were kept: a chip each on the tab
 * wherever they are within the catalogue of the place shown. Kept on the phone only.
 */
class KeptNearby(private val store: KeyValue) {
  fun load(): List<String> = store.read(KEY)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

  /** Keeps [id], or lets it go when it is kept; the new list. */
  fun toggle(id: String): List<String> {
    val now = load()
    val next = if (id in now) now - id else now + id
    store.write(KEY, next.joinToString("\n"))
    return next
  }

  /** Keeps [id] if not already kept; idempotent. */
  fun keep(id: String): List<String> {
    val now = load()
    if (id in now) return now
    val next = now + id
    store.write(KEY, next.joinToString("\n"))
    return next
  }

  /** Removes [id] if kept; idempotent. */
  fun unkeep(id: String): List<String> {
    val now = load()
    if (id !in now) return now
    val next = now - id
    store.write(KEY, next.joinToString("\n"))
    return next
  }

  private companion object {
    const val KEY = "nearby_kept"
  }
}

package fr.auxfilsdesidees.vigie.data

import java.util.Locale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToInt

/*
 * What Vigie knows of a place, for the « Lieu » tab (the Place and Normal? pages of the Home Assistant card): the normals and the
 * records of the month at the nearest Météo-France station (`/v1/climate/normals`) and what it measured yesterday
 * (`/v1/climate/recent`), the rivers and the groundwater near it (`/v1/water/levels`, Hub'Eau), its risks (`/v1/risks/place`,
 * Géorisques), the next solar eclipse it sees (`/v1/sky/eclipses`), the gases of the stranded sargassum in Martinique
 * (`/v1/sargassum/gases`, Madininair), and for the Pistes tab the snow on the ground of a ski area (`/v1/snow/depth`). Each is
 * kept as the API gives it: a value it does not give stays null, never a guess. An answer that is not `available` reads as null.
 */

/** The Météo-France station of the normals and of the readings: its name as its files write it, how far it is, whether it still measures, its number, its altitude. */
data class ClimateStation(val name: String?, val distanceKm: Double?, val active: Boolean, val id: String? = null, val altitudeM: Double? = null)

/** A record of the station: its value, its day (`2022-12-23`, or a year alone) and since when the station counts. */
data class ClimateRecord(val value: Double, val date: String?, val since: String?)

/** The normals (1991-2020) and the records of the month at the station nearest the place. The records are of the month, never of a day. */
data class ClimateNormals(
  val month: Int?,
  val station: ClimateStation?,
  val tmaxC: Double?,
  val tminC: Double?,
  val rainMm: Double?,
  val hot: ClimateRecord?,
  val cold: ClimateRecord?,
  val rainDay: ClimateRecord?,
  val gust: ClimateRecord?,
  val attribution: String?,
)

/** One day the station measured; [doubtful] when Météo-France marks some of its measures as under verification (they are left out). */
data class MeasuredDay(val date: String, val tminC: Double?, val tmaxC: Double?, val rainMm: Double?, val windMeanMs: Double?, val doubtful: Boolean)

/** The last day the station measured, the normals of that day's month there, and the last [days] it measured, from the oldest.
 * [status] is `available`, `no_recent_data` (the nearest stations have not published) or `outside_coverage` (none near enough). */
data class ClimateRecent(
  val station: ClimateStation?,
  val day: MeasuredDay?,
  val normalMonth: Int?,
  val normalTminC: Double?,
  val normalTmaxC: Double?,
  val attribution: String?,
  val days: List<MeasuredDay> = emptyList(),
  val status: String = "available",
)

/** A river station of Hub'Eau: its last height and flow, and the trend the API works out (`rising`, `falling`, `steady`). */
data class RiverStation(
  val code: String,
  val name: String?,
  val river: String?,
  val distanceKm: Double?,
  val observedUtc: Long?,
  val heightM: Double?,
  val flowM3s: Double?,
  val trend: String?,
)

/** One reading of the 48 hours of the main station. */
data class RiverReading(val timeUtc: Long, val heightM: Double)

/** The groundwater well nearest the place and where its level stands among the same season of the other years. */
data class Groundwater(
  val name: String?,
  val commune: String?,
  val observedUtc: Long?,
  val levelM: Double?,
  val depthM: Double?,
  val seasonClass: String?,
  val seasonShareBelow: Double?,
  val firstYear: String?,
)

/**
 * The water near a place: the river stations (the nearest first as the API sorts them), the 48 hours of the main one (the
 * nearest that measures a flow) with the mean flow of its month, and the groundwater.
 */
data class WaterLevels(
  val rivers: List<RiverStation>,
  val mainCode: String?,
  val series: List<RiverReading>,
  val month: Int?,
  val monthMeanFlowM3s: Double?,
  val groundwater: Groundwater?,
  val attribution: String?,
)

/** A risk Géorisques names for the place: at the position ([atStatus] `existing`, `concerned`…, its [atLevel]) and in the commune. */
data class PlaceRisk(val id: String, val atStatus: String?, val atLevel: String?, val inLevel: String?)

/** The classified installations within [radiusKm] of the place, and how many are Seveso. */
data class IndustrialSites(val total: Int, val radiusKm: Double?, val sevesoHigh: Int, val sevesoLow: Int)

/** What Géorisques knows of the place: the risks present (natural and technological), the seismic zone, the radon class, the report. */
data class PlaceRisks(
  val natural: List<PlaceRisk>,
  val technological: List<PlaceRisk>,
  val seismicZone: Int?,
  val radonClass: Int?,
  val sites: IndustrialSites?,
  val reportUrl: String?,
  val attribution: String?,
)

/** A contact of the eclipse at the place (`partial_begin`, `maximum`, `partial_end`…), and the Sun then. */
data class EclipseContact(val name: String, val timeUtc: Long, val sunAltitudeDeg: Double?, val sunUp: Boolean?)

/** The Moon on the Sun at the maximum, in the API's frame (the Sun's radius 1, east to the left, north up) and its turn to the zenith. */
data class EclipseFrame(val moonEast: Double, val moonNorth: Double, val moonRadius: Double, val zenithAngleDeg: Double?)

/** The clouds at the hour of the maximum, counted over past years or over the scenarios of an ensemble. */
data class CloudOdds(val clearShare: Double, val cloudyShare: Double, val samples: Int, val years: String?)

/**
 * The next solar eclipse the place sees: its kind along its path ([kind]) and here ([hereKind]), the share of the Sun hidden,
 * the contacts, the Sun at the maximum ([frame]), the clouds, and when it is over at the place ([endUtc]).
 */
data class Eclipse(
  val id: String,
  val kind: String?,
  val greatestUtc: Long,
  val endUtc: Long,
  val hereKind: String,
  val obscuration: Double?,
  val centralDurationS: Double?,
  val contacts: List<EclipseContact>,
  val sunriseUtc: Long?,
  val sunsetUtc: Long?,
  val frame: EclipseFrame?,
  val past: CloudOdds?,
  val ensemble: CloudOdds?,
  val coverPct: Double?,
  val attribution: String?,
) {
  fun contact(name: String): EclipseContact? = contacts.firstOrNull { it.name == name }
}

/** A site of Madininair's network: its commune (the distance is the commune's centre) and its H2S of the 24 hours (level 1 to 5). */
data class SargassumSite(
  val name: String,
  val communeKey: String,
  val communeName: String,
  val communeKm: Double?,
  val h2sPpm: Double?,
  val h2sShown: String?,
  val h2sLevel: Int?,
)

/** Madininair's bulletin of the day ([date], the 24 hours before noon there). */
data class SargassumGases(val date: String?, val sites: List<SargassumSite>, val attribution: String?)

/** A level of Météo-France's snow model: its height, its depth on flat ground, and whether Vigie interpolated it. */
data class SnowLevel(val elevationM: Int, val depthCm: Double, val interpolated: Boolean)

/** A snow station's measure, at its own height. */
data class SnowStation(val name: String?, val elevationM: Int, val depthCm: Double, val observedUtc: Long?)

/** The snow on the ground of a ski area from its top down: the model's levels for the massif, the day of the model, a station when there is one. */
data class SnowDepth(
  val massif: String?,
  val modelDate: String,
  val levels: List<SnowLevel>,
  val station: SnowStation?,
  val attribution: String?,
  /** The dated readings of Météo-France's posts, given only while its model has stopped: [levels] is then empty. */
  val measures: List<SnowStation> = emptyList(),
)

/** Reads the answers of the « Lieu » tab, as tolerant as [VigieParser]: a missing field becomes null, an answer not `available` null. */
object PlaceParser {
  fun normals(text: String): ClimateNormals? {
    val root = available(text) ?: return null
    val n = root["normals"].objOrNull()
    val r = root["records"].objOrNull()
    fun normal(key: String) = n?.get(key)?.objOrNull()?.get("value").dbl()
    fun record(key: String): ClimateRecord? {
      val o = r?.get(key).objOrNull() ?: return null
      return ClimateRecord(o["value"].dbl() ?: return null, o["date"].str(), o["since"].str())
    }
    return ClimateNormals(
      month = root["month"].int(),
      station = station(root["station"].objOrNull()),
      tmaxC = normal("tmax_mean_c"),
      tminC = normal("tmin_mean_c"),
      rainMm = normal("rain_mm"),
      hot = record("tmax_c"),
      cold = record("tmin_c"),
      rainDay = record("rain_day_mm"),
      gust = record("gust_ms"),
      attribution = root["attribution"].str(),
    )
  }

  /** An answer that says the days could not be read is an error, asked again soon: not an answer to keep until tomorrow. */
  fun recent(text: String): ClimateRecent {
    val root = Json.parseToJsonElement(text).obj()
    val status = root["status"].str()
    check(status in setOf("available", "no_recent_data", "outside_coverage")) { "recent days not read: $status" }
    val days = root["days"].arr().mapNotNull { it.objOrNull() }.mapNotNull { d ->
      val date = d["date"].str() ?: return@mapNotNull null
      MeasuredDay(date, d["tmin_c"].dbl(), d["tmax_c"].dbl(), d["rain_mm"].dbl(), d["wind_mean_ms"].dbl(), d["doubtful"].arr().isNotEmpty())
    }
    val m = root["normals_month"].objOrNull()
    return ClimateRecent(station(root["station"].objOrNull()), days.lastOrNull(), m?.get("month").int(), m?.get("tmin_mean_c").dbl(), m?.get("tmax_mean_c").dbl(), root["attribution"].str(), days, status!!)
  }

  /** As [recent], an answer that says the rivers could not be read is an error, not a place without a river. */
  fun water(text: String): WaterLevels? {
    val root = available(text, readNow = true) ?: return null
    val rivers =
      root["rivers"].arr().mapNotNull { it.objOrNull() }.mapNotNull { r ->
        RiverStation(
          code = r["code"].str() ?: return@mapNotNull null,
          name = r["name"].str(),
          river = r["river"].str(),
          distanceKm = r["distance_km"].dbl(),
          observedUtc = r["observed_utc"].long(),
          heightM = r["height_m"].dbl(),
          flowM3s = r["flow_m3s"].dbl(),
          trend = r["trend"].str(),
        )
      }
    val main = root["main"].objOrNull()
    val series = main?.get("series").arr().mapNotNull { it.objOrNull() }.mapNotNull { p -> RiverReading(p["t"].long() ?: return@mapNotNull null, p["height_m"].dbl() ?: return@mapNotNull null) }
    val g = root["groundwater"].objOrNull()?.let { o ->
      Groundwater(
        name = o["name"].str(),
        commune = o["commune"].str(),
        observedUtc = o["observed_utc"].long(),
        levelM = o["level_m"].dbl(),
        depthM = o["depth_m"].dbl(),
        seasonClass = o["season_class"].str()?.takeIf { it in SEASON_CLASSES },
        seasonShareBelow = o["season_share_below"].dbl(),
        firstYear = o["first_year"].str(),
      )
    }
    if (rivers.isEmpty() && g == null) return null
    return WaterLevels(rivers, main?.get("code").str(), series, main?.get("month").int(), main?.get("month_mean_flow_m3s").dbl(), g, root["attribution"].str())
  }

  /** As [recent], an answer that says the risks could not be read is an error, not a place without a risk. */
  fun risks(text: String): PlaceRisks? {
    val root = available(text, readNow = true) ?: return null
    // The risks Géorisques names for the place (`present`), as the Home Assistant integration keeps them.
    fun list(key: String) =
      root[key].arr().mapNotNull { it.objOrNull() }.filter { it["present"].bool() == true }.mapNotNull { r ->
        PlaceRisk(r["id"].str() ?: return@mapNotNull null, r["at_place"].objOrNull()?.get("status").str(), r["at_place"].objOrNull()?.get("level").str(), r["in_commune"].objOrNull()?.get("level").str())
      }
    val natural = list("natural")
    val technological = list("technological")
    if (natural.isEmpty() && technological.isEmpty()) return null
    val s = root["industrial_sites"].objOrNull()
    return PlaceRisks(
      natural = natural,
      technological = technological,
      seismicZone = root["seismic_zone"].objOrNull()?.get("zone").int()?.takeIf { it in 1..5 },
      radonClass = root["radon_class"].int()?.takeIf { it in 1..3 },
      sites = s?.get("total").int()?.let { IndustrialSites(it, s?.get("radius_km").dbl(), s?.get("seveso_high").int() ?: 0, s?.get("seveso_low").int() ?: 0) },
      reportUrl = root["report_url"].str()?.takeIf { it.startsWith("https://www.georisques.gouv.fr/") },
      attribution = root["attribution"].str(),
    )
  }

  /**
   * The date (its id) of the first eclipse of `/v1/sky/eclipses` the place sees, some of it with the Sun up, that is not over
   * at [nowUtc]; null when none is due in the years the answer covers. The Home Assistant integration's `next_eclipse_id`.
   */
  fun nextEclipse(text: String, nowUtc: Long): String? =
    Json.parseToJsonElement(text).obj()["eclipses"].arr().mapNotNull { it.objOrNull() }
      .filter { e -> e["id"].str() != null && e["here"].objOrNull()?.get("visible").bool() == true && (end(e)?.let { it > nowUtc } ?: false) }
      .minByOrNull { it["greatest_utc"].dbl() ?: Double.MAX_VALUE }
      ?.get("id").str()

  /** An answer of `/v1/sky/eclipses/{date}`: the eclipse and what the place sees of it; null when the place does not see it. */
  fun eclipse(text: String): Eclipse? {
    val root = Json.parseToJsonElement(text).obj()
    val h = root["here"].objOrNull() ?: return null
    if (h["visible"].bool() != true) return null
    val greatest = root["greatest_utc"].dbl()?.toLong() ?: return null
    val contacts =
      h["contacts"].arr().mapNotNull { it.objOrNull() }.mapNotNull { c ->
        EclipseContact(c["name"].str() ?: return@mapNotNull null, c["time_utc"].dbl()?.toLong() ?: return@mapNotNull null, c["sun_altitude_deg"].dbl(), c["sun_up"].bool())
      }
    // Of the disc from the first contact to the last, the frame of the maximum (the most hidden), as the integration keeps it.
    val frame =
      h["frames"].arr().mapNotNull { it.objOrNull() }.filter { it["obscuration"].dbl() != null }.maxByOrNull { it["obscuration"].dbl()!! }?.let { f ->
        val e = f["moon_east"].dbl()
        val n = f["moon_north"].dbl()
        val r = f["moon_radius"].dbl()
        if (e != null && n != null && r != null) EclipseFrame(e, n, r, f["zenith_angle_deg"].dbl()) else null
      }
    fun odds(key: String): CloudOdds? {
      val o = h[key].objOrNull() ?: return null
      val clear = o["clear_share"].dbl() ?: return null
      val cloudy = o["cloudy_share"].dbl() ?: return null
      val n = o["samples"].int()?.takeIf { it > 0 } ?: return null
      return CloudOdds(clear, cloudy, n, o["years"].str())
    }
    val kind = h["kind"].str()?.takeIf { it in listOf("total", "annular", "partial") } ?: "partial"
    return Eclipse(
      id = root["id"].str() ?: return null,
      kind = root["kind"].str(),
      greatestUtc = greatest,
      endUtc = end(root) ?: (greatest + LONGEST_ECLIPSE_S),
      hereKind = kind,
      obscuration = h["obscuration"].dbl(),
      centralDurationS = h["central_duration_s"].dbl(),
      contacts = contacts,
      sunriseUtc = h["sunrise_utc"].dbl()?.toLong(),
      sunsetUtc = h["sunset_utc"].dbl()?.toLong(),
      frame = frame,
      past = odds("clouds_past_years"),
      ensemble = odds("clouds_ensemble"),
      coverPct = h["clouds"].objOrNull()?.get("cloud_cover_pct").dbl(),
      attribution = root["attribution"].str(),
    )
  }

  fun sargassum(text: String): SargassumGases? {
    val root = available(text) ?: return null
    val sites =
      root["sites"].arr().mapNotNull { it.objOrNull() }.mapNotNull { s ->
        val name = s["name"].str() ?: return@mapNotNull null
        val c = s["commune"].objOrNull()
        val h2s = s["h2s"].objOrNull()
        SargassumSite(
          name = name,
          communeKey = c?.get("code").str() ?: c?.get("name").str() ?: name,
          communeName = c?.get("name").str() ?: "",
          communeKm = c?.get("distance_km").dbl(),
          h2sPpm = h2s?.get("ppm").dbl(),
          h2sShown = h2s?.get("shown").str(),
          h2sLevel = h2s?.get("level").int()?.takeIf { it in 1..5 },
        )
      }
    if (sites.isEmpty()) return null
    return SargassumGases(root["date"].str(), sites, root["attribution"].str())
  }

  fun snow(text: String): SnowDepth? {
    val root = Json.parseToJsonElement(text).obj()
    val available = root["status"].str() == "available"
    val measures =
      root["measures"].arr().mapNotNull { it.objOrNull() }.mapNotNull { m ->
        SnowStation(m["name"].str(), m["elevation_m"].int() ?: return@mapNotNull null, m["depth_cm"].dbl() ?: return@mapNotNull null, m["observed_utc"].long())
      }
    if (!available && measures.isEmpty()) return null
    val date = root["model_date"].str()?.takeIf { Regex("""\d{4}-\d{2}-\d{2}""").matches(it) } ?: return null
    val levels =
      root["levels"].arr().mapNotNull { it.objOrNull() }.mapNotNull { l ->
        SnowLevel(l["elevation_m"].int() ?: return@mapNotNull null, l["depth_cm"].dbl() ?: return@mapNotNull null, l["interpolated"].bool() == true)
      }
    if (levels.size < 2 && measures.isEmpty()) return null
    val st = root["station"].objOrNull()?.let { s ->
      val e = s["elevation_m"].int()
      val d = s["depth_cm"].dbl()
      if (e != null && d != null) SnowStation(s["name"].str(), e, d, s["observed_utc"].long()) else null
    }
    return SnowDepth(root["massif"].objOrNull()?.get("name").str(), date, levels, st, root["attribution"].str(), measures)
  }

  /** The depths on slopes of the same answer (`by_aspect`), when they were asked for and the server knows of them; null without. */
  fun sides(text: String): List<SnowSide>? {
    val by = Json.parseToJsonElement(text).obj()["by_aspect"].objOrNull() ?: return null
    // The order of the values is the answer's own.
    val order = by["aspects"].arr().map { it.str() }
    val at = Facing.entries.map { order.indexOf(it.wire) }
    return by["levels"].arr().mapNotNull { it.objOrNull() }.mapNotNull { l ->
      fun eight(key: String): List<Double?> = l[key].arr().let { all -> at.map { i -> all.getOrNull(i).dbl() } }
      SnowSide(l["elevation_m"].int() ?: return@mapNotNull null, eight("slope_20_cm"), eight("slope_40_cm"))
    }.takeIf { it.isNotEmpty() }
  }

  /** When an eclipse is over at the place: its last contact, or sunset during it; three hours after the greatest failing both. */
  private fun end(e: JsonObject): Long? {
    val greatest = e["greatest_utc"].dbl() ?: return null
    val h = e["here"].objOrNull()
    val times = h?.get("contacts").arr().mapNotNull { it.objOrNull()?.get("time_utc").dbl() } + listOfNotNull(h?.get("sunset_utc").dbl())
    return (times.maxOrNull() ?: (greatest + LONGEST_ECLIPSE_S)).toLong()
  }

  private const val LONGEST_ECLIPSE_S = 3 * 3600L
  private val SEASON_CLASSES = setOf("very_low", "low", "normal", "high", "very_high")

  private fun station(o: JsonObject?): ClimateStation? = o?.let { ClimateStation(it["name"].str(), it["distance_km"].dbl(), it["active"].bool() != false, it["id"].str(), it["altitude_m"].dbl()) }

  /** The answer when it is `available`, else null; with [readNow], one its source did not answer (`unavailable`) throws. */
  private fun available(text: String, readNow: Boolean = false): JsonObject? {
    val root = Json.parseToJsonElement(text).obj()
    val status = root["status"].str()
    check(!readNow || status != "unavailable") { "not read: $status" }
    return root.takeIf { status == "available" }
  }

  private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

  private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  private fun JsonElement?.int(): Int? = prim()?.takeIf { !it.isString }?.let { it.intOrNull ?: it.doubleOrNull?.toInt() }

  private fun JsonElement?.long(): Long? = prim()?.takeIf { !it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

  private fun JsonElement?.bool(): Boolean? = prim()?.takeIf { !it.isString }?.booleanOrNull
}

/**
 * The names and the addresses of the reads of the « Lieu » tab, one place each so that the copies on the phone and the screen
 * agree. The point of the place is sent as the Accueil sends it: the node of the 0.01° grid that holds it, about 1 km, and the
 * copies bear the name of that node. None of them is `/v1/point`: they do not count against its limit of the server.
 */
object PlaceAsks {
  private fun key(lat: Double, lon: Double): String {
    val (nLat, nLon) = Geo.gridNode2(lat, lon)
    return String.format(Locale.ROOT, "%.2f_%.2f", nLat, nLon)
  }

  private fun q(lat: Double, lon: Double) = Geo.nodeQuery(lat, lon)

  /** The station is chosen within 200 m of the height of the forecast ([elevationM], sent to 50 m), as on the site. */
  fun normals(baseUrl: String, lat: Double, lon: Double, elevationM: Double?): Pair<String, String> {
    val at = elevationM?.let { (it / 50).roundToInt() * 50 } ?: return "normals_${key(lat, lon)}" to "$baseUrl/v1/climate/normals?${q(lat, lon)}"
    return "normals_${key(lat, lon)}_$at" to "$baseUrl/v1/climate/normals?${q(lat, lon)}&elevation=$at"
  }

  fun recent(baseUrl: String, lat: Double, lon: Double) = "recent10_${key(lat, lon)}" to "$baseUrl/v1/climate/recent?${q(lat, lon)}&days=10"

  fun water(baseUrl: String, lat: Double, lon: Double) = "water_${key(lat, lon)}" to "$baseUrl/v1/water/levels?${q(lat, lon)}"

  fun risks(baseUrl: String, lat: Double, lon: Double) = "risks_${key(lat, lon)}" to "$baseUrl/v1/risks/place?${q(lat, lon)}"

  fun eclipses(baseUrl: String, lat: Double, lon: Double) = "eclipses_${key(lat, lon)}" to "$baseUrl/v1/sky/eclipses?${q(lat, lon)}"

  fun eclipse(baseUrl: String, id: String, lat: Double, lon: Double): Pair<String, String> {
    val safe = id.filter { it.isDigit() || it == '-' }
    return "eclipse_${safe}_${key(lat, lon)}" to "$baseUrl/v1/sky/eclipses/$safe?${q(lat, lon)}"
  }

  fun sargassum(baseUrl: String, lat: Double, lon: Double) = "sargassum_${key(lat, lon)}" to "$baseUrl/v1/sargassum/gases?${q(lat, lon)}"

  /**
   * The snow on the ground of a ski area, from its foot to its top, at the point the public list gives for the area: the API gives
   * the snow of the massif that holds it, and the node a kilometre away can lie in the massif next to it.
   */
  fun snow(baseUrl: String, a: SkiArea, footM: Int, topM: Int) =
    String.format(Locale.ROOT, "snow_%.4f_%.4f_%d_%d", a.lat, a.lon, footM, topM) to
      String.format(Locale.ROOT, "%s/v1/snow/depth?lat=%.4f&lon=%.4f&base_m=%d&top_m=%d", baseUrl, a.lat, a.lon, footM, topM)

  /** The same, with the depths on slopes: asked apart, its first answer after the server starts can take half a minute. */
  fun sides(baseUrl: String, a: SkiArea, footM: Int, topM: Int) = snow(baseUrl, a, footM, topM).let { (key, url) -> "sides_$key" to "$url&by_aspect=true" }

  /** Martinique (south, west, north, east): the only island whose sargassum gases Vigie reads (Madininair). */
  fun inMartinique(lat: Double, lon: Double): Boolean = lat in 14.35..14.9 && lon in -61.25..-60.75
}

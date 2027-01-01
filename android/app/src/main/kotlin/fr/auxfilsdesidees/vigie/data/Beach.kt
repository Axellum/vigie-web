package fr.auxfilsdesidees.vigie.data

import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** A spot of the Sea page: its name, its place, where it is, where it faces, its bottom and its lifeguards. */
data class BeachSpot(
  val id: String,
  val name: String?,
  val place: String?,
  val lat: Double?,
  val lon: Double?,
  val facingDeg: Double?,
  val bottom: String?,
  val lifeguarded: Boolean?,
)

/** One hour of the spot's forecast (`/v1/surf/spots/{spot}`): the waves, the swell, the wind and the tide. */
data class SeaHour(
  val timeUtc: Long,
  val waveM: Double?,
  val wavePeriodS: Double?,
  val waveFromDeg: Double?,
  val swellM: Double?,
  val swellPeriodS: Double?,
  val swellFromDeg: Double?,
  val windKmh: Double?,
  val gustKmh: Double?,
  val windFromDeg: Double?,
  /** `onshore`, `offshore` or `cross-shore` (along the shore), as the API says it. */
  val windRelative: String?,
  val tideM: Double?,
  /** `rising` or `falling`. */
  val tideTrend: String?,
  /** The secondary swell (`secondary_swell`): its height, period and where it comes from. */
  val secondarySwellM: Double? = null,
  val secondarySwellPeriodS: Double? = null,
  val secondarySwellFromDeg: Double? = null,
  /** The height of the sea the local wind raises (`wind_wave_height_m`). */
  val windWaveM: Double? = null,
  /** Whether the sun is up at the spot in that hour (`daylight`); null when the API does not say. */
  val daylight: Boolean? = null,
  /** The note of Vigie for the surf in that hour (`rating`): its points out of those that could be scored. */
  val points: Double? = null,
  val outOf: Double? = null,
  /** Whether a strong wind keeps the note down whatever the swell (`rating.limited_by`); false too when the API does not say. */
  val limitedByWind: Boolean = false,
  /** The power of the swell (`swell_power_kw_m`, kW per metre of crest). */
  val swellPowerKwM: Double? = null,
  /** The angle between the swell and the facing of the beach (`swell_angle_deg`, 0 = head on). */
  val swellAngleDeg: Double? = null,
)

/** One activity of the spot (`/v1/activities/{spot}`): its verdict, why, its best slot and its verdict hour by hour. */
data class BeachActivity(
  val id: String,
  val available: Boolean,
  val verdict: String?,
  val reason: String?,
  val bestStartUtc: Long?,
  val bestEndUtc: Long?,
  val hours: List<HourVerdict>,
)

/** A coefficient Vigie estimates for a high water at Brest. */
data class TideCoefficient(val brestHighWaterUtc: Long, val value: Double)

/** The sunrise and the sunset of a day at the spot. */
data class SunDay(val sunriseUtc: Long, val sunsetUtc: Long)

/** The monitored bathing site of the beach: its name, its town and the class of its water over four years. */
data class BathingSite(val name: String?, val commune: String?, val quality: String?)

/** One hour of the weather at the beach (`hourly` of `/v1/point`): the air, the rain and its chance, the sky, the wind, the UV. */
data class BeachAirHour(
  val timeUtc: Long,
  val tempC: Double?,
  val precipMm: Double?,
  val precipChancePct: Double?,
  val weatherCode: Int?,
  val isDay: Boolean?,
  val windKmh: Double?,
  val windFromDeg: Double?,
  val gustKmh: Double?,
  val uvIndex: Double?,
)

/** One day of the weather at the beach (`daily` of `/v1/point`); [date] as the API writes it (`2026-12-20`). */
data class BeachAirDay(
  val date: String,
  val weatherCode: Int?,
  val tminC: Double?,
  val tmaxC: Double?,
  val rainMm: Double?,
  val rainChancePct: Double?,
  val windMaxKmh: Double?,
  val gustMaxKmh: Double?,
  val uvMax: Double?,
  val sunshineH: Double?,
)

/**
 * The weather at the beach, read in the same answer of `/v1/point` as its water (the integration's `beach_weather`): now, the
 * next 72 hours and the next 7 days, the time zone of the beach and its credit.
 */
data class BeachWeather(
  val utcOffsetS: Int?,
  val tempC: Double?,
  val feelsLikeC: Double?,
  val weatherCode: Int?,
  val windKmh: Double?,
  val windFromDeg: Double?,
  val gustKmh: Double?,
  val uvIndex: Double?,
  val rain1hMm: Double?,
  val hours: List<BeachAirHour>,
  val days: List<BeachAirDay>,
  val credit: String?,
)

/**
 * A beach of the Sea page, as the Home Assistant card reads it with `vigie/card/beach`: the spot's forecast hour by hour,
 * its verdicts, the high and low waters with the coefficients, the sun, the water at its cell and its monitored bathing site.
 * [hasForecast] / [hasActivities] false = that part could not be read (the page draws the rest). [readUtc]: when it was read.
 */
data class Beach(
  val spot: BeachSpot,
  val hasForecast: Boolean,
  val hasActivities: Boolean,
  val hours: List<SeaHour>,
  val activities: List<BeachActivity>,
  val extremes: List<TideExtreme>,
  val coefficients: List<TideCoefficient>,
  val sun: List<SunDay>,
  val waterC: Double?,
  val bathing: BathingSite?,
  val forecastCredit: String?,
  val activitiesCredit: String?,
  val waterCredit: String?,
  val readUtc: Long,
  /** The model of the waves (`swell_model`, « MFWAM (Météo-France, Copernicus Marine)… »). */
  val swellModel: String? = null,
  /** The weather at the beach (null: not read yet, or not in the answer). */
  val weather: BeachWeather? = null,
  /** The sea floor under the spot (null: not surveyed, not read yet, or an instance without the route). */
  val seabed: Seabed? = null,
  /** For a beach of the catalogue that is no surf spot: what its page says of where its values come from; null for a spot. */
  val listed: BeachListing? = null,
)

/**
 * A beach of the catalogue (`/v1/beaches`) shown by the Mer page: the whole [credit] of its page, and whose waves it has when they are
 * those of a surf spot beside it ([waves], null without them).
 */
data class BeachListing(val credit: String, val waves: String? = null)

/**
 * What Vigie worked out of the profiles of a sea floor (`derived` of `/v1/surf/spots/{spot}/seabed`, medians over the
 * profiles): where the profile goes down through 0 m IGN69, the slope from 0 to −3 m, the bar of sand; null: not worked out.
 */
data class SeabedDerived(
  val shorelineM: Int? = null,
  val upperSlopePct: Double? = null,
  val barAmplitudeM: Double? = null,
  val barCrestM: Int? = null,
  val profilesWithBar: Int? = null,
  /** Whether the answer had a `derived` at all: without it, nothing is said of a bar of sand, found or not. */
  val given: Boolean = true,
)

/**
 * The sea floor under a spot (`/v1/surf/spots/{spot}/seabed`, the survey the API bundles, Nouvelle-Aquitaine only): profiles
 * of heights in decimetres IGN69 every [stepM] metres from [fromM] (negative is inland), each run along the beach at its offset
 * ([offsetsM], negative to the left looking at the sea); a null value is a gap of the survey, never filled in. [survey]: when it
 * was flown, as the API says it; [credit] and [licence]: its attribution and its licence, written whole under the section;
 * [notForNavigation]: the survey says so (the API's default).
 */
data class Seabed(
  val fromM: Int,
  val stepM: Int,
  val offsetsM: List<Int?>,
  val profiles: List<List<Int?>>,
  val derived: SeabedDerived,
  val survey: String?,
  val credit: String?,
  val licence: String? = null,
  val notForNavigation: Boolean = true,
)

/**
 * The answers of a beach cut down to what the Sea page draws (the rules of the integration's `weather_data.py`: `beach_forecast`
 * with the note of Vigie of `beach_outlook`, `beach_activities`, `beach_water`, `beach_weather`, `bathing_site`), kept on the phone
 * as one text, then read back into a [Beach].
 */
object BeachParser {
  // 2: three days of the forecast, the note of Vigie, the power and the angle of the swell, the weather at the beach.
  private const val VERSION = 2
  private val SPOT_KEEP = listOf("id", "name", "place", "lat", "lon", "facing_deg", "bottom", "beach_surface", "lifeguarded")
  private val HOUR_KEEP = listOf("time_utc", "daylight", "waves", "swell", "secondary_swell", "wind_wave_height_m", "wind", "tide", "rating", "swell_power_kw_m", "swell_angle_deg")
  private val FORECAST_KEEP = listOf("generated_utc", "swell_model", "stale", "attribution")
  private val ACTIVITY_KEEP = listOf("id", "available", "verdict", "reason", "best_slot")
  private val ACTIVITY_HOUR_KEEP = listOf("time_utc", "daylight", "verdict", "reason")
  private val ACTIVITIES_KEEP = listOf("generated_utc", "sun", "stale", "attribution")
  private val WATER_KEEP = listOf("sea_surface_temperature_c", "sea_state_label", "wave_height_m", "stale", "attribution")
  private val BATHING_KEEP = listOf("id", "name", "commune", "quality", "lat", "lon", "ref")
  private val WEATHER_KEEP = listOf("utc_offset_s", "server_utc", "weather_attribution")
  private val WX_CURRENT_KEEP = listOf("temp_c", "feels_like_c", "humidity_pct", "weather_code", "wind_kmh", "wind_deg", "gust_kmh", "uv_index", "rain_1h_mm")
  private val WX_HOUR_KEEP =
    listOf("time_utc", "temp_c", "precipitation_mm", "precipitation_probability_pct", "weather_code", "is_day", "wind_kmh", "wind_deg", "wind_gust_kmh", "uv_index")
  private val SEABED_KEEP = listOf("survey", "vertical_reference", "profile", "profiles", "derived", "attribution", "licence", "not_for_navigation")
  private val WX_DAY_KEEP = listOf("date", "code", "tmin", "tmax", "rain_mm", "rain_probability_pct", "wind_max", "wind_deg", "gust_max", "uv_max", "sunshine_h")

  /** The hours of the forecast and of the weather kept: those of the ribbon of the Sea page, from the hour before. */
  const val HOURS = 72
  private const val WEATHER_DAYS = 7

  /** A bathing site this close is the beach's, whatever its side; farther, only one on the sea side (the site's rule). */
  private const val NEAR_KM = 1.0
  private const val SAME_PLACE_KM = 0.2
  private const val INLAND_DEG = 135.0

  /** The water of a beach is read again after an hour, its bathing site after a day (as the integration keeps them). */
  const val WATER_MAX_AGE_S = 3600L
  const val BATHING_MAX_AGE_S = 24 * 3600L

  /** The sea floor of a spot is a survey that does not change: it is read again after a day (as the integration keeps it). */
  const val SEABED_MAX_AGE_S = 24 * 3600L

  /**
   * The four answers (null: not read) cut down and joined into the text kept on the phone; null when neither the forecast nor
   * the verdicts read (then nothing replaces the last copy). The water and the bathing site not read this time come from
   * [previous], the copy kept before, with the time they were read (`water_utc`, `bathing_utc`). The same for the sea floor
   * ([seabed], `seabed_utc`): an answer of a spot outside the survey is kept as none, so that it is not asked again for a day.
   */
  fun keep(surf: String?, activities: String?, point: String?, bathing: String?, readUtc: Long, previous: String? = null, seabed: String? = null): String? {
    val forecast = surf?.let(::objectOf)?.takeIf { it["hours"] is JsonArray }
    val acts = activities?.let(::objectOf)?.takeIf { it["activities"] is JsonArray }
    if (forecast == null && acts == null) return null
    val spot = forecast?.get("spot").objOrNull() ?: acts?.get("spot").objOrNull()
    val kept = mutableMapOf<String, JsonElement>("version" to JsonPrimitive(VERSION), "read_utc" to JsonPrimitive(readUtc))
    kept["spot"] = JsonObject(pick(spot, SPOT_KEEP))
    kept["forecast"] =
      forecast?.let { f -> JsonObject(pick(f, FORECAST_KEEP) + ("hours" to JsonArray(f["hours"].arr().mapNotNull { it.objOrNull() }.map { JsonObject(pick(it, HOUR_KEEP)) }))) }
        ?: JsonNull
    kept["activities"] = acts?.let(::keepActivities) ?: JsonNull
    val before = previous?.let(::objectOf)?.takeIf { it["version"].long() == VERSION.toLong() }
    val pointAnswer = point?.let(::objectOf)
    val water = pointAnswer?.get("marine").objOrNull()?.let { pick(it, WATER_KEEP) }?.takeIf { it.isNotEmpty() }?.let(::JsonObject)
    if (water != null) {
      kept["water"] = water
      kept["water_utc"] = JsonPrimitive(readUtc)
    } else {
      kept["water"] = before?.get("water")?.takeIf { it is JsonObject } ?: JsonNull
      kept["water_utc"] = if (kept["water"] is JsonObject) before?.get("water_utc") ?: JsonNull else JsonNull
    }
    // The weather comes in the same answer as the water, so it is asked as seldom; one not read keeps the one read before.
    kept["weather"] = pointAnswer?.let { keepWeather(it, readUtc) } ?: before?.get("weather")?.takeIf { it is JsonObject } ?: JsonNull
    // A list of the sites that reads is an answer, a site or none; one not read keeps the site read before.
    val sites = bathing?.let(::objectOf)?.takeIf { it["places"] is JsonArray }
    if (sites != null) {
      kept["bathing"] = bathingSite(sites, spot) ?: JsonNull
      kept["bathing_utc"] = JsonPrimitive(readUtc)
    } else {
      kept["bathing"] = before?.get("bathing")?.takeIf { it is JsonObject } ?: JsonNull
      kept["bathing_utc"] = before?.get("bathing_utc") ?: JsonNull
    }
    // The integration's `beach_seabed`: a floor only from an answer that is one (status ok, its profiles).
    val floor = seabed?.let(::objectOf)?.takeIf { it["status"] is JsonPrimitive }
    if (floor != null) {
      kept["seabed"] = floor.takeIf { it["status"].str() == "ok" && it["profiles"] is JsonArray }?.let { JsonObject(pick(it, SEABED_KEEP)) } ?: JsonNull
      kept["seabed_utc"] = JsonPrimitive(readUtc)
    } else {
      kept["seabed"] = before?.get("seabed")?.takeIf { it is JsonObject } ?: JsonNull
      kept["seabed_utc"] = before?.get("seabed_utc") ?: JsonNull
    }
    return JsonObject(kept).toString()
  }

  /** When the water (`water_utc`) or the bathing site (`bathing_utc`) of a kept text was read; null when it was not. */
  fun readAt(text: String?, key: String): Long? = text?.let(::objectOf)?.takeIf { it["version"].long() == VERSION.toLong() }?.get(key).long()

  /** The kept text read back; null for one that does not read (an older version, a broken file). */
  fun beach(text: String): Beach? =
    try {
      val root = Json.parseToJsonElement(text).obj()
      if (root["version"].long() != VERSION.toLong()) null else beachOf(root)
    } catch (err: Exception) {
      null
    }

  /** The hours of a spot as `/v1/surf/spots/{spot}` answers them, with the credit of their forecast. */
  fun spotHours(text: String): Catalogue<SeaHour> {
    val root = Json.parseToJsonElement(text) as JsonObject
    return Catalogue(root.getValue("hours").arr().mapNotNull { it.objOrNull() }.mapNotNull(::hourOf), root["attribution"].str())
  }

  private fun beachOf(root: JsonObject): Beach {
    val s = root["spot"].obj()
    val forecast = root["forecast"].objOrNull()
    val acts = root["activities"].objOrNull()
    val water = root["water"].objOrNull()
    val bathing = root["bathing"].objOrNull()
    val tide = acts?.get("tide").objOrNull()
    return Beach(
      spot =
        BeachSpot(
          id = s["id"].str() ?: "",
          name = s["name"].str(),
          place = s["place"].str(),
          lat = s["lat"].dbl(),
          lon = s["lon"].dbl(),
          facingDeg = s["facing_deg"].dbl(),
          bottom = s["bottom"].str(),
          lifeguarded = s["lifeguarded"].bool(),
        ),
      hasForecast = forecast != null,
      hasActivities = acts != null,
      hours = forecast?.get("hours").arr().mapNotNull { it.objOrNull() }.mapNotNull(::hourOf).sortedBy { it.timeUtc },
      activities =
        acts?.get("activities").arr().mapNotNull { it.objOrNull() }.map { a ->
          val slot = a["best_slot"].objOrNull()
          BeachActivity(
            id = a["id"].str() ?: "",
            available = a["available"].bool() ?: false,
            verdict = a["verdict"].str(),
            reason = a["reason"].str(),
            bestStartUtc = slot?.get("start_utc").long(),
            bestEndUtc = slot?.get("end_utc").long(),
            hours =
              a["hours"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
                HourVerdict(timeUtc = h["time_utc"].long() ?: return@mapNotNull null, daylight = h["daylight"].bool(), verdict = h["verdict"].str())
              },
          )
        },
      extremes =
        tide?.get("extremes").arr().mapNotNull { it.objOrNull() }.mapNotNull { e ->
          val kind = e["kind"].str()
          if (kind != "high" && kind != "low") return@mapNotNull null
          TideExtreme(timeUtc = e["time_utc"].long() ?: return@mapNotNull null, high = kind == "high", heightM = e["height_m"].dbl() ?: Double.NaN)
        }.sortedBy { it.timeUtc },
      coefficients =
        tide?.get("coefficients_estimated").arr().mapNotNull { it.objOrNull() }.mapNotNull { k ->
          TideCoefficient(k["brest_high_water_utc"].long() ?: return@mapNotNull null, k["value"].dbl() ?: return@mapNotNull null)
        },
      sun =
        acts?.get("sun").arr().mapNotNull { it.objOrNull() }.mapNotNull { d ->
          SunDay(d["sunrise_utc"].long() ?: return@mapNotNull null, d["sunset_utc"].long() ?: return@mapNotNull null)
        }.sortedBy { it.sunriseUtc },
      waterC = water?.get("sea_surface_temperature_c").dbl(),
      bathing = bathing?.let { BathingSite(it["name"].str(), it["commune"].str(), it["quality"].str()) },
      forecastCredit = forecast?.get("attribution").str(),
      activitiesCredit = acts?.get("attribution").str(),
      waterCredit = water?.get("attribution").str(),
      readUtc = root["read_utc"].long() ?: 0,
      swellModel = forecast?.get("swell_model").str(),
      weather = root["weather"].objOrNull()?.let(::weatherOf),
      seabed = root["seabed"].objOrNull()?.let(::seabedOf),
    )
  }

  /** The sea floor kept; null when its axis or its profiles do not read. */
  private fun seabedOf(o: JsonObject): Seabed? {
    val axis = o["profile"].objOrNull() ?: return null
    val from = axis["from_m"].long()?.toInt() ?: return null
    val step = axis["step_m"].long()?.toInt()?.takeIf { it > 0 } ?: return null
    val profiles = o["profiles"].arr().map { row -> (row as? JsonArray)?.map { it.long()?.toInt() } ?: emptyList() }
    if (profiles.isEmpty()) return null
    val d = o["derived"].objOrNull()
    return Seabed(
      fromM = from,
      stepM = step,
      offsetsM = axis["offsets_m"].arr().map { it.long()?.toInt() },
      profiles = profiles,
      derived =
        SeabedDerived(
          shorelineM = d?.get("shoreline_m").long()?.toInt(),
          upperSlopePct = d?.get("upper_slope_pct").dbl(),
          barAmplitudeM = d?.get("bar_amplitude_m").dbl(),
          barCrestM = d?.get("bar_crest_m").long()?.toInt(),
          profilesWithBar = d?.get("profiles_with_bar").long()?.toInt(),
          given = d != null,
        ),
      survey = o["survey"].str(),
      credit = o["attribution"].str(),
      licence = o["licence"].str(),
      notForNavigation = o["not_for_navigation"].bool() ?: true,
    )
  }

  /**
   * The weather of an answer of `/v1/point` asked at the beach (the integration's `beach_weather`): now, the hours from the one
   * before [readUtc] to [HOURS] ahead, the first [WEATHER_DAYS] days; null when the answer has no `current`.
   */
  private fun keepWeather(answer: JsonObject, readUtc: Long): JsonObject? {
    val current = answer["current"].objOrNull() ?: return null
    val hours =
      answer["hourly"].arr().mapNotNull { it.objOrNull() }.filter { h -> h["time_utc"].long()?.let { it >= readUtc - 3600 && it <= readUtc + HOURS * 3600L } == true }
    return JsonObject(
      pick(answer, WEATHER_KEEP) +
        mapOf(
          "current" to JsonObject(pick(current, WX_CURRENT_KEEP)),
          "hourly" to JsonArray(hours.map { JsonObject(pick(it, WX_HOUR_KEEP)) }),
          "daily" to JsonArray(answer["daily"].arr().mapNotNull { it.objOrNull() }.take(WEATHER_DAYS).map { JsonObject(pick(it, WX_DAY_KEEP)) }),
        )
    )
  }

  private fun weatherOf(w: JsonObject): BeachWeather {
    val c = w["current"].obj()
    return BeachWeather(
      utcOffsetS = w["utc_offset_s"].long()?.toInt(),
      tempC = c["temp_c"].dbl(),
      feelsLikeC = c["feels_like_c"].dbl(),
      weatherCode = c["weather_code"].long()?.toInt(),
      windKmh = c["wind_kmh"].dbl(),
      windFromDeg = c["wind_deg"].dbl(),
      gustKmh = c["gust_kmh"].dbl(),
      uvIndex = c["uv_index"].dbl(),
      rain1hMm = c["rain_1h_mm"].dbl(),
      hours =
        w["hourly"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
          BeachAirHour(
            timeUtc = h["time_utc"].long() ?: return@mapNotNull null,
            tempC = h["temp_c"].dbl(),
            precipMm = h["precipitation_mm"].dbl(),
            precipChancePct = h["precipitation_probability_pct"].dbl(),
            weatherCode = h["weather_code"].long()?.toInt(),
            isDay = h["is_day"].bool() ?: h["is_day"].long()?.let { it != 0L },
            windKmh = h["wind_kmh"].dbl(),
            windFromDeg = h["wind_deg"].dbl(),
            gustKmh = h["wind_gust_kmh"].dbl(),
            uvIndex = h["uv_index"].dbl(),
          )
        }.sortedBy { it.timeUtc },
      days =
        w["daily"].arr().mapNotNull { it.objOrNull() }.mapNotNull { d ->
          BeachAirDay(
            date = d["date"].str() ?: return@mapNotNull null,
            weatherCode = d["code"].long()?.toInt(),
            tminC = d["tmin"].dbl(),
            tmaxC = d["tmax"].dbl(),
            rainMm = d["rain_mm"].dbl(),
            rainChancePct = d["rain_probability_pct"].dbl(),
            windMaxKmh = d["wind_max"].dbl(),
            gustMaxKmh = d["gust_max"].dbl(),
            uvMax = d["uv_max"].dbl(),
            sunshineH = d["sunshine_h"].dbl(),
          )
        },
      credit = w["weather_attribution"].str(),
    )
  }

  private fun hourOf(h: JsonObject): SeaHour? {
    val t = h["time_utc"].long() ?: return null
    val waves = h["waves"].objOrNull()
    val swell = h["swell"].objOrNull()
    val second = h["secondary_swell"].objOrNull()
    val wind = h["wind"].objOrNull()
    val tide = h["tide"].objOrNull()
    val rating = h["rating"].objOrNull()
    return SeaHour(
      timeUtc = t,
      waveM = waves?.get("height_m").dbl(),
      wavePeriodS = waves?.get("period_s").dbl(),
      waveFromDeg = waves?.get("from_deg").dbl(),
      swellM = swell?.get("height_m").dbl(),
      swellPeriodS = swell?.get("period_s").dbl(),
      swellFromDeg = swell?.get("from_deg").dbl(),
      windKmh = wind?.get("speed_kmh").dbl(),
      gustKmh = wind?.get("gust_kmh").dbl(),
      windFromDeg = wind?.get("from_deg").dbl(),
      windRelative = wind?.get("relative").str(),
      tideM = tide?.get("height_m").dbl(),
      tideTrend = tide?.get("trend").str(),
      secondarySwellM = second?.get("height_m").dbl(),
      secondarySwellPeriodS = second?.get("period_s").dbl(),
      secondarySwellFromDeg = second?.get("from_deg").dbl(),
      windWaveM = h["wind_wave_height_m"].dbl(),
      daylight = h["daylight"].bool(),
      points = rating?.get("points").dbl(),
      outOf = rating?.get("out_of").dbl(),
      limitedByWind = rating?.get("limited_by").str() == "wind",
      swellPowerKwM = h["swell_power_kw_m"].dbl(),
      swellAngleDeg = h["swell_angle_deg"].dbl(),
    )
  }

  /** The verdicts and their hours, the high and low waters with the coefficients, the sun (`beach_activities`). */
  private fun keepActivities(a: JsonObject): JsonObject {
    val tide = a["tide"].objOrNull()
    val list =
      a["activities"].arr().mapNotNull { it.objOrNull() }.map { act ->
        JsonObject(pick(act, ACTIVITY_KEEP) + ("hours" to JsonArray(act["hours"].arr().mapNotNull { it.objOrNull() }.map { JsonObject(pick(it, ACTIVITY_HOUR_KEEP)) })))
      }
    val keptTide =
      JsonObject(
        mapOf(
          "extremes" to JsonArray(tide?.get("extremes").arr().filter { it is JsonObject }),
          "coefficients_estimated" to (tide?.get("coefficients_estimated") as? JsonArray ?: JsonNull),
        )
      )
    return JsonObject(pick(a, ACTIVITIES_KEEP) + mapOf("activities" to JsonArray(list), "tide" to keptTide))
  }

  /**
   * The monitored bathing site of the beach in an answer of `/v1/sea/places` (`bathing_site`): the nearest within 1 km of the
   * spot, leaving out one behind the beach when its facing is known (the list does not say whether its water is the sea or a
   * lake), with its credit; null when there is none.
   */
  private fun bathingSite(answer: JsonObject, spot: JsonObject?): JsonObject? {
    if (spot == null) return null
    val lat = spot["lat"].dbl() ?: return null
    val lon = spot["lon"].dbl() ?: return null
    val facing = spot["facing_deg"].dbl()
    var best: Pair<Double, JsonObject>? = null
    for (p in answer["places"].arr().mapNotNull { it.objOrNull() }) {
      if (p["type"].str() != "bathing") continue
      val pLat = p["lat"].dbl() ?: continue
      val pLon = p["lon"].dbl() ?: continue
      val km = Geo.km(lat, lon, pLat, pLon)
      if (km > NEAR_KM || (best != null && km >= best.first)) continue
      if (facing != null && km > SAME_PLACE_KM) {
        val off = abs(((bearingDeg(lat, lon, pLat, pLon) - facing + 540) % 360) - 180)
        if (off > INLAND_DEG) continue
      }
      best = km to p
    }
    val (km, site) = best ?: return null
    return JsonObject(pick(site, BATHING_KEEP) + mapOf("distance_km" to JsonPrimitive(Math.round(km * 10) / 10.0), "attribution" to (answer["attribution"] ?: JsonNull)))
  }

  /** Initial bearing from the first point to the second, in degrees from north. */
  internal fun bearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val p1 = Math.toRadians(lat1)
    val p2 = Math.toRadians(lat2)
    val dl = Math.toRadians(lon2 - lon1)
    val y = sin(dl) * cos(p2)
    val x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
    return (Math.toDegrees(atan2(y, x)) + 360) % 360
  }

  private fun objectOf(text: String): JsonObject? =
    try {
      Json.parseToJsonElement(text) as? JsonObject
    } catch (err: Exception) {
      null
    }

  private fun pick(o: JsonObject?, keys: List<String>): Map<String, JsonElement> = if (o == null) emptyMap() else keys.mapNotNull { k -> o[k]?.let { k to it } }.toMap()

  private fun JsonElement?.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

  private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.takeIf { !it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  private fun JsonElement?.long(): Long? = prim()?.takeIf { !it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

  private fun JsonElement?.bool(): Boolean? = prim()?.takeIf { !it.isString }?.booleanOrNull
}

/**
 * Reads the beaches of the Sea page from the public API, as the integration does for the card: the spot's forecast
 * (`/v1/surf/spots/{spot}?days=3`, the 72 hours of the ribbon) and its verdicts (`/v1/activities/{spot}`) together, then, at the spot's point, the water
 * (`/v1/point`) and the monitored bathing sites (`/v1/sea/places?type=bathing`), and the sea floor under the spot
 * (`/v1/surf/spots/{spot}/seabed`, once a day). The last good read of each beach is kept on
 * the phone ([shelf], a folder of its own), so the page shows at once and without network.
 */
class BeachReader(
  private val baseUrl: String = VigieRepository.BASE_URL,
  private val shelf: Shelf? = null,
  private val clock: () -> Long = System::currentTimeMillis,
  private val fetch: suspend (String) -> String = VigieRepository::httpGet,
) {
  /** Reads [spotId] again; the beach, kept; an [Exception] when neither its forecast nor its verdicts read. */
  suspend fun read(spotId: String): Beach {
    val id = URLEncoder.encode(spotId, "UTF-8")
    val now = clock() / 1000
    val previous = shelf?.let { s -> onDisk { s.read(nameOf(spotId)) } }
    // `/v1/point` is the one route the server limits to 10 a minute per address: the water and the weather of the beach (one
    // answer) are asked once an hour at most.
    val askWater = BeachParser.readAt(previous, "water_utc")?.let { now - it >= BeachParser.WATER_MAX_AGE_S } ?: true
    val askBathing = BeachParser.readAt(previous, "bathing_utc")?.let { now - it >= BeachParser.BATHING_MAX_AGE_S } ?: true
    val askSeabed = BeachParser.readAt(previous, "seabed_utc")?.let { now - it >= BeachParser.SEABED_MAX_AGE_S } ?: true
    val text = coroutineScope {
      val surf = async { orNull { fetch("$baseUrl/v1/surf/spots/$id?days=3") } }
      val activities = async { orNull { fetch("$baseUrl/v1/activities/$id") } }
      val seabed = if (askSeabed) async { orNull { fetch("$baseUrl/v1/surf/spots/$id/seabed") } } else null
      val s = surf.await()
      val at = s?.let(::spotPoint)
      val point = at?.takeIf { askWater }?.let { (lat, lon) -> async { orNull { fetch("$baseUrl/v1/point?${q(lat, lon)}&compact=false&marine=true") } } }
      val bathing =
        at?.takeIf { askBathing }?.let { (lat, lon) ->
          async { orNull { fetch(String.format(Locale.ROOT, "%s/v1/sea/places?type=bathing&near_lat=%.4f&near_lon=%.4f&radius_km=2&limit=20", baseUrl, lat, lon)) } }
        }
      BeachParser.keep(s, activities.await(), point?.await(), bathing?.await(), now, previous, seabed?.await())
    } ?: throw ApiException(0)
    val beach = BeachParser.beach(text) ?: throw ApiException(0)
    shelf?.let { onDisk { it.write(nameOf(spotId), text) } }
    return beach
  }

  /** The last good read of [spotId] kept on the phone; null without one. */
  suspend fun saved(spotId: String): Beach? = shelf?.let { s -> onDisk { s.read(nameOf(spotId))?.let(BeachParser::beach) } }

  /** Only the copies of the spots of [spotIds] stay (the spots no longer followed anywhere lose theirs). */
  suspend fun keepOnly(spotIds: Collection<String>) {
    val s = shelf ?: return
    val kept = spotIds.map(::nameOf).toSet()
    onDisk { s.names().filter { it !in kept }.forEach(s::delete) }
  }

  private fun spotPoint(surf: String): Pair<Double, Double>? =
    try {
      val spot = (Json.parseToJsonElement(surf) as? JsonObject)?.get("spot") as? JsonObject
      val lat = (spot?.get("lat") as? JsonPrimitive)?.doubleOrNull
      val lon = (spot?.get("lon") as? JsonPrimitive)?.doubleOrNull
      if (lat != null && lon != null) lat to lon else null
    } catch (err: Exception) {
      null
    }

  /** The point of the spot as the public list gives it: it says which beach is read, not where the phone is. */
  private fun q(lat: Double, lon: Double) = String.format(Locale.ROOT, "lat=%.4f&lon=%.4f", lat, lon)

  private suspend fun <T> onDisk(work: () -> T): T? =
    withContext(Dispatchers.IO) {
      try {
        work()
      } catch (err: Exception) {
        null
      }
    }

  private suspend fun <T> orNull(read: suspend () -> T): T? =
    try {
      read()
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  companion object {
    /** A spot id fit for a file name (they are slugs: letters, digits and dashes). */
    fun nameOf(spotId: String): String = spotId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("")
  }
}

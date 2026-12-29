package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.notify.Answer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

class RouteApiException(val status: Int, val code: String? = null) : Exception(code ?: "HTTP $status")

/**
 * HTTP client for Vigie's route planning, address geocoding, Lagrangian route weather,
 * and private saved routes endpoints (`/api/route/`, `/account/app/routes`).
 */
class RouteRepository(
  private val siteUrl: String = VigieRepository.BASE_URL,
  private val send: suspend (method: String, url: String, secret: String?, body: String?) -> Answer = { method, url, secret, body ->
    Http.send(method, url, secret, body)
  },
) {
  private val base = siteUrl.trimEnd('/')

  /**
   * Computes a route polyline and sampled weather points on the Vigie server proxy.
   * Never translates `bike` onto `car` or `foot`: throws [RouteApiException] (`bike_routing_unavailable`) on 422/503.
   */
  suspend fun plan(
    waypoints: List<RouteWaypoint>,
    profile: RouteProfile,
    pace: HikingPace = HikingPace.NORMAL,
    ephemeral: Boolean = true,
  ): RoutePlan {
    val body = buildJsonObject {
      put("profile", profile.wire)
      put("pace", pace.wire)
      put("ephemeral", ephemeral)
      put(
        "waypoints",
        buildJsonArray {
          waypoints.forEach { wp ->
            add(
              buildJsonObject {
                put("lat", wp.lat)
                put("lon", wp.lon)
                wp.label?.let { put("label", it) }
              }
            )
          }
        },
      )
    }.toString()
    val ans = check(send("POST", "$base/api/route/plan", null, body))
    return parsePlan(ans.body, profile)
  }

  /** Searches postal addresses and POIs through Vigie's IGN geocoding proxy (zero query logging). */
  suspend fun geocode(query: String): List<RouteGeocodeHit> {
    val q = query.trim()
    if (q.length < 2) return emptyList()
    val body = buildJsonObject { put("query", q) }.toString()
    val ans = check(send("POST", "$base/api/route/geocode", null, body))
    val root = parseObj(ans.body) ?: return emptyList()
    return (root["results"] as? JsonArray).orEmpty().mapNotNull { elem ->
      val o = elem as? JsonObject ?: return@mapNotNull null
      val label = o.str("label") ?: return@mapNotNull null
      val lat = o.dbl("lat") ?: return@mapNotNull null
      val lon = o.dbl("lon") ?: return@mapNotNull null
      RouteGeocodeHit(label = label, lat = lat, lon = lon, kind = o.str("kind"))
    }
  }

  /** Fetches Lagrangian weather, selective relief elevation points, intersected warnings, and series for ±30m scoring. */
  suspend fun weather(
    samples: List<RouteSample>,
    departureUtc: Long,
    profile: RouteProfile,
  ): RouteWeatherResponse {
    val body = buildJsonObject {
      put("departureUtc", departureUtc)
      put("profile", profile.wire)
      put(
        "samples",
        buildJsonArray {
          samples.forEach { s ->
            add(
              buildJsonObject {
                put("index", s.index)
                put("lat", s.lat)
                put("lon", s.lon)
                s.eleM?.let { put("eleM", it) }
                put("distM", s.distM)
                put("offsetS", s.offsetS)
                put("cell005", s.cell005)
                put("cell001", s.cell001)
              }
            )
          }
        },
      )
    }.toString()
    val ans = check(send("POST", "$base/api/route/weather", null, body))
    return parseWeatherResponse(ans.body, profile)
  }

  /** Lists private saved routes and schedules for the signed-in account or anonymous device secret; null on 401. */
  suspend fun listSavedRoutes(bearerSecret: String): List<SavedRoute>? {
    val ans = send("GET", "$base/account/app/routes", bearerSecret, null)
    if (ans.status == 401) return null
    val root = parseObj(check(ans).body) ?: throw RouteApiException(ans.status)
    return parseSavedRoutes(root["routes"] as? JsonArray)
  }

  /** Saves a new private regular route (`is_private = true`); null on 401. */
  suspend fun createRoute(
    bearerSecret: String,
    name: String,
    plan: RoutePlan,
    waypoints: List<RouteWaypoint>,
    schedule: RouteSchedule? = null,
  ): SavedRoute? {
    val simplified = RouteMath.simplifyDouglasPeucker(plan.points)
    val boundedSamples = plan.samples.take(RouteMath.SAMPLES_MAX)
    val body = buildJsonObject {
      put("name", name.trim().take(60))
      put("profile", plan.profile.wire)
      put(
        "waypoints",
        buildJsonArray {
          waypoints.take(7).forEach { wp ->
            add(
              buildJsonObject {
                put("lat", wp.lat)
                put("lon", wp.lon)
                wp.label?.let { put("label", it) }
              }
            )
          }
        },
      )
      put(
        "points",
        buildJsonArray {
          simplified.forEach { pt ->
            add(
              buildJsonObject {
                put("lat", pt.lat)
                put("lon", pt.lon)
                pt.eleM?.let { put("eleM", it) }
              }
            )
          }
        },
      )
      put("distanceM", plan.distanceM.coerceAtLeast(1))
      put("nominalDurationS", plan.nominalDurationS.coerceAtLeast(1))
      put(
        "samples",
        buildJsonArray {
          boundedSamples.forEach { s ->
            add(
              buildJsonObject {
                put("index", s.index)
                put("lat", s.lat)
                put("lon", s.lon)
                s.eleM?.let { put("eleM", it) }
                put("distM", s.distM)
                put("offsetS", s.offsetS)
                put("cell005", s.cell005)
                put("cell001", s.cell001)
              }
            )
          }
        },
      )
      schedule?.let { put("schedule", serializeSchedule(it)) }
    }.toString()
    val ans = send("POST", "$base/account/app/routes", bearerSecret, body)
    if (ans.status == 401) return null
    val root = parseObj(check(ans).body) ?: throw RouteApiException(ans.status)
    return parseSavedRoute(root["route"] as? JsonObject ?: root) ?: throw RouteApiException(ans.status)
  }

  /** Creates or updates a schedule on a saved route (`POST /account/app/routes` with `action = "upsertSchedule"`); null on 401. */
  suspend fun upsertSchedule(bearerSecret: String, routeId: String, schedule: RouteSchedule): SavedRoute? {
    val schedObj = serializeSchedule(schedule)
    val body = buildJsonObject {
      put("action", "upsertSchedule")
      put("routeId", routeId)
      schedObj.forEach { (k, v) -> put(k, v) }
    }.toString()
    val ans = send("POST", "$base/account/app/routes", bearerSecret, body)
    if (ans.status == 401) return null
    val root = parseObj(check(ans).body) ?: throw RouteApiException(ans.status)
    val routes = parseSavedRoutes(root["routes"] as? JsonArray)
    return routes.firstOrNull { it.id == routeId }
      ?: parseSavedRoute(root["route"] as? JsonObject)
      ?: throw RouteApiException(ans.status)
  }

  /** Updates a saved route's metadata (`PUT /account/app/routes` `{ id, name }`); null on 401. */
  suspend fun updateRoute(bearerSecret: String, routeId: String, name: String): SavedRoute? {
    val body = buildJsonObject {
      put("id", routeId)
      put("name", name.trim().take(60))
    }.toString()
    val ans = send("PUT", "$base/account/app/routes", bearerSecret, body)
    if (ans.status == 401) return null
    val root = parseObj(check(ans).body) ?: throw RouteApiException(ans.status)
    return parseSavedRoute(root["route"] as? JsonObject)
      ?: parseSavedRoutes(root["routes"] as? JsonArray).firstOrNull { it.id == routeId }
      ?: throw RouteApiException(ans.status)
  }

  /** Deletes a saved route or one schedule direction (`DELETE /account/app/routes` `{ id, direction? }`); null on 401. */
  suspend fun deleteRoute(bearerSecret: String, routeId: String, direction: RouteDirection? = null): List<SavedRoute>? {
    val body = buildJsonObject {
      put("id", routeId)
      direction?.let { put("direction", it.wire) }
    }.toString()
    val ans = send("DELETE", "$base/account/app/routes", bearerSecret, body)
    if (ans.status == 401) return null
    val root = parseObj(check(ans).body) ?: return emptyList()
    return parseSavedRoutes(root["routes"] as? JsonArray)
  }

  /** Merges anonymous `device_secret` routes into the signed-in account; null on 401. */
  suspend fun mergeDeviceRoutes(sessionToken: String, deviceSecret: String): List<SavedRoute>? {
    val body = buildJsonObject { put("mergeDeviceSecret", deviceSecret) }.toString()
    val ans = send("POST", "$base/account/app/routes", sessionToken, body)
    if (ans.status == 401) return null
    val root = parseObj(check(ans).body) ?: throw RouteApiException(ans.status)
    return parseSavedRoutes(root["routes"] as? JsonArray)
  }

  private fun check(answer: Answer): Answer {
    if (answer.status in 200..299) return answer
    val obj = parseObj(answer.body)
    throw RouteApiException(answer.status, obj?.str("error"))
  }

  companion object {
    internal fun parsePlan(body: String, fallbackProfile: RouteProfile): RoutePlan {
      val root = parseObj(body) ?: throw RouteApiException(500, "invalid_json")
      val points =
        (root["points"] as? JsonArray).orEmpty().mapNotNull { e ->
          val o = e as? JsonObject ?: return@mapNotNull null
          val lat = o.dbl("lat") ?: return@mapNotNull null
          val lon = o.dbl("lon") ?: return@mapNotNull null
          RoutePoint3D(
            lat = lat,
            lon = lon,
            eleM = o.dbl("eleM") ?: o.dbl("ele_m"),
            distM = o.dbl("distM") ?: o.dbl("dist_m") ?: 0.0,
            offsetS = o.int("offsetS") ?: o.int("offset_s") ?: 0,
          )
        }
      val samples =
        (root["samples"] as? JsonArray).orEmpty().mapNotNull { e ->
          val o = e as? JsonObject ?: return@mapNotNull null
          val lat = o.dbl("lat") ?: return@mapNotNull null
          val lon = o.dbl("lon") ?: return@mapNotNull null
          RouteSample(
            index = o.int("index") ?: 0,
            lat = lat,
            lon = lon,
            eleM = o.dbl("eleM") ?: o.dbl("ele_m"),
            distM = o.dbl("distM") ?: o.dbl("dist_m") ?: 0.0,
            offsetS = o.int("offsetS") ?: o.int("offset_s") ?: 0,
            cell005 = RouteMath.normalizeCellKey(o.str("cell005") ?: o.str("cell_005") ?: RouteMath.snapToGrid(lat, lon, 0.05)),
            cell001 = RouteMath.normalizeCellKey(o.str("cell001") ?: o.str("cell_001") ?: RouteMath.snapToGrid(lat, lon, 0.01)),
          )
        }
      return RoutePlan(
        distanceM = root.int("distanceM") ?: root.int("distance_m") ?: 0,
        nominalDurationS = root.int("nominalDurationS") ?: root.int("nominal_duration_s") ?: 0,
        points = points,
        samples = samples,
        engine = root.str("engine") ?: "unknown",
        profile = RouteProfile.of(root.str("profile") ?: fallbackProfile.wire),
        canSave = root.bool("canSave") ?: root.bool("can_save") ?: true,
        attribution = root.str("attribution") ?: "",
      )
    }

    internal fun parseWeatherResponse(body: String, profile: RouteProfile): RouteWeatherResponse {
      val root = parseObj(body) ?: throw RouteApiException(500, "invalid_json")
      val warnings = (root["warnings"] as? JsonArray).orEmpty().mapNotNull { parseWarning(it as? JsonObject) }
      val hailSmallKgM2 = root.dbl("hailSmallKgM2") ?: RouteMath.HAIL_SMALL_KG_M2
      val samples =
        (root["samples"] as? JsonArray).orEmpty().mapIndexedNotNull { idx, e ->
          val o = e as? JsonObject ?: return@mapIndexedNotNull null
          val timeUtc = o.long("t") ?: o.long("timeUtc") ?: o.long("time_utc") ?: 0L
          val rainMmH = o.dbl("rainMmH") ?: o.dbl("rain_mm_h")
          val prob = o.dbl("precipProbPct") ?: o.dbl("precipitation_probability_pct")
          val gustKmh = o.dbl("gustKmh") ?: o.dbl("gust_kmh")
          val hailKgM2 = o.dbl("hailKgM2") ?: o.dbl("hail_kg_m2")
          val wList = (o["warnings"] as? JsonArray).orEmpty().mapNotNull { parseWarning(it as? JsonObject) }
          val risk =
            o.str("risk")?.let(RouteRiskLevel::of)
              ?: RouteMath.classifySampleRisk(profile, rainMmH, prob, gustKmh, hailKgM2, wList, hailSmallKgM2)
          RouteWeatherSample(
            index = o.int("index") ?: idx,
            timeUtc = timeUtc,
            tempC = o.dbl("tempC") ?: o.dbl("temp_c"),
            rainMmH = rainMmH,
            rainSource = o.str("rainSource") ?: o.str("rain_source") ?: "none",
            precipProbPct = prob,
            gustKmh = gustKmh,
            gustSource = o.str("gustSource") ?: o.str("gust_source") ?: "none",
            hailKgM2 = hailKgM2,
            elevationCorrectedM = o.int("elevationCorrectedM") ?: o.int("elevation_corrected_m"),
            warnings = wList,
            risk = risk,
          )
        }

      val cellSeries = root["cellSeries"] as? JsonObject

      val rainSeriesMap = HashMap<String, RouteRainSeries>()
      val rainObj = (cellSeries?.get("rainSoon") ?: root["rainSoonByCell"] ?: root["rainSoon"]) as? JsonObject
      rainObj?.forEach { (cell, el) ->
        val o = el as? JsonObject ?: return@forEach
        val rates = (o["rate5mMmH"] ?: o["rate_5m_mm_h"]) as? JsonArray
        rainSeriesMap[RouteMath.normalizeCellKey(cell)] =
          RouteRainSeries(
            status = o.str("status") ?: "unknown",
            startUtc = o.long("startUtc") ?: o.long("start_utc"),
            intervalMinutes = o.int("intervalMinutes") ?: o.int("interval_minutes") ?: 5,
            rate5mMmH = rates.orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull },
            source = o.str("source"),
          )
      }

      val gustHailMap = HashMap<String, RouteGustHailSeries>()
      val ghObj = (cellSeries?.get("gustHailSoon") ?: root["gustHailSoonByCell"] ?: root["gustHailSoon"]) as? JsonObject
      ghObj?.forEach { (cell, el) ->
        val o = el as? JsonObject ?: return@forEach
        val ends = ((o["stepEndUtc"] ?: o["step_end_utc"]) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.longOrNull }
        val gusts = ((o["gustKmh"] ?: o["gust_kmh"]) as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull }
        val hails = ((o["hailKgM2"] ?: o["hail_kg_m2"]) as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull }
        val rains = ((o["rainMm"] ?: o["rain_mm"]) as? JsonArray).orEmpty().map { (it as? JsonPrimitive)?.doubleOrNull }
        gustHailMap[RouteMath.normalizeCellKey(cell)] = 
          RouteGustHailSeries(o.str("status") ?: "unknown", ends, gusts, hails, rains, o.long("hailUnreadUntilUtc"))
      }

      val hourlyMap = HashMap<String, List<RouteHourlyPoint>>()
      val hObj = (cellSeries?.get("points") ?: root["hourlyByCell"] ?: root["hourly"]) as? JsonObject
      hObj?.forEach { (cell, el) ->
        val arr =
          when (el) {
            is JsonArray -> el
            is JsonObject -> el["hourly"] as? JsonArray
            else -> null
          }
        val list =
          arr.orEmpty().mapNotNull { item ->
            val p = item as? JsonObject ?: return@mapNotNull null
            val t = p.long("t") ?: p.long("time_utc") ?: p.long("timeUtc") ?: return@mapNotNull null
            RouteHourlyPoint(
              timeUtc = t,
              tempC = p.dbl("tempC") ?: p.dbl("temp_c"),
              precipMm = p.dbl("precipMm") ?: p.dbl("precipitation_mm"),
              precipProbPct = p.dbl("precipProbPct") ?: p.dbl("precipitation_probability_pct"),
              windGustKmh = p.dbl("windGustKmh") ?: p.dbl("wind_gust_kmh"),
            )
          }
        hourlyMap[RouteMath.normalizeCellKey(cell)] = list
      }

      val attribution =
        (root["attributions"] as? JsonArray)
          ?.mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull && p.isString }?.contentOrNull?.trim() }
          ?.filter { it.isNotEmpty() }
          ?.joinToString(" · ")
          ?.takeIf { it.isNotEmpty() }
          ?: root.str("attribution")
          ?: ""

      return RouteWeatherResponse(
        samples = samples,
        warnings = warnings,
        attribution = attribution,
        disclaimer = root.str("disclaimer") ?: RouteMath.DEFAULT_DISCLAIMER,
        rainSoonByCell = rainSeriesMap,
        gustHailSoonByCell = gustHailMap,
        hourlyByCell = hourlyMap,
        hailSmallKgM2 = hailSmallKgM2,
        warningsRead = root.bool("warningsRead") == true,
      )
    }

    internal fun parseSavedRoutes(arr: JsonArray?): List<SavedRoute> =
      arr.orEmpty().mapNotNull { parseSavedRoute(it as? JsonObject) }

    internal fun parseSavedRoute(o: JsonObject?): SavedRoute? {
      o ?: return null
      val id = o.str("id") ?: return null
      val name = o.str("name") ?: return null
      val profile = RouteProfile.of(o.str("profile"))
      val waypoints =
        (o["waypoints"] as? JsonArray).orEmpty().mapNotNull { e ->
          val w = e as? JsonObject ?: return@mapNotNull null
          RouteWaypoint(w.dbl("lat") ?: return@mapNotNull null, w.dbl("lon") ?: return@mapNotNull null, w.str("label"))
        }
      val geometry =
        ((o["geomCoords"] ?: o["geometry"]) as? JsonArray).orEmpty().mapNotNull { e ->
          when (e) {
            is JsonArray -> {
              val lon = (e.getOrNull(0) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
              val lat = (e.getOrNull(1) as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
              val ele = (e.getOrNull(2) as? JsonPrimitive)?.doubleOrNull
              RoutePoint3D(lat, lon, ele)
            }
            is JsonObject -> {
              val lat = e.dbl("lat") ?: return@mapNotNull null
              val lon = e.dbl("lon") ?: return@mapNotNull null
              RoutePoint3D(lat, lon, e.dbl("eleM") ?: e.dbl("ele_m"))
            }
            else -> null
          }
        }
      val samples =
        (o["samples"] as? JsonArray).orEmpty().mapIndexedNotNull { idx, e ->
          val s = e as? JsonObject ?: return@mapIndexedNotNull null
          val lat = s.dbl("lat") ?: return@mapIndexedNotNull null
          val lon = s.dbl("lon") ?: return@mapIndexedNotNull null
          RouteSample(
            index = s.int("index") ?: idx,
            lat = lat,
            lon = lon,
            eleM = s.dbl("eleM") ?: s.dbl("ele_m"),
            distM = s.dbl("distM") ?: s.dbl("dist_m") ?: 0.0,
            offsetS = s.int("offsetS") ?: s.int("offset_s") ?: 0,
            cell005 = RouteMath.normalizeCellKey(s.str("cell005") ?: s.str("cell_005") ?: RouteMath.snapToGrid(lat, lon, 0.05)),
            cell001 = RouteMath.normalizeCellKey(s.str("cell001") ?: s.str("cell_001") ?: RouteMath.snapToGrid(lat, lon, 0.01)),
          )
        }
      val schedules =
        (o["schedules"] as? JsonArray).orEmpty().mapNotNull { e ->
          val sc = e as? JsonObject ?: return@mapNotNull null
          RouteSchedule(
            id = sc.str("id"),
            routeId = sc.str("routeId") ?: sc.str("route_id") ?: id,
            direction = RouteDirection.of(sc.str("direction")),
            enabled = sc.bool("enabled") ?: true,
            weekdays = (sc["weekdays"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.intOrNull }.ifEmpty { listOf(1, 2, 3, 4, 5) },
            skipFrHolidays = sc.bool("skipFrHolidays") ?: sc.bool("skip_fr_holidays") ?: false,
            departureLocalTime = sc.str("departureLocalTime") ?: sc.str("departure_local_time") ?: "08:00",
            timeZone = sc.str("timeZone") ?: sc.str("time_zone") ?: "Europe/Paris",
            leadMinutes = sc.int("leadMinutes") ?: sc.int("lead_minutes") ?: 45,
            rainEnabled = sc.bool("rainEnabled") ?: sc.bool("rain_enabled") ?: true,
            gustThresholdKmh = sc.int("gustThresholdKmh") ?: sc.int("gust_threshold_kmh"),
            hailEnabled = sc.bool("hailEnabled") ?: sc.bool("hail_enabled") ?: true,
            vigilanceMinLevel = sc.str("vigilanceMinLevel") ?: sc.str("vigilance_min_level"),
            suggestWindow30m = sc.bool("suggestWindow30m") ?: sc.bool("suggest_window_30m") ?: true,
            allowDuringQuietHours = sc.bool("allowDuringQuietHours") ?: sc.bool("allow_during_quiet_hours") ?: false,
          )
        }
      return SavedRoute(
        id = id,
        name = name,
        profile = profile,
        waypoints = waypoints,
        geometry = geometry,
        distanceM = o.int("distanceM") ?: o.int("distance_m") ?: 1,
        nominalDurationS = o.int("nominalDurationS") ?: o.int("nominal_duration_s") ?: 1,
        samples = samples,
        schedules = schedules,
        isPrivate = true,
      )
    }

    internal fun serializeSchedule(s: RouteSchedule): JsonObject = buildJsonObject {
      s.id?.let { put("id", it) }
      put("direction", s.direction.wire)
      put("enabled", s.enabled)
      put("weekdays", buildJsonArray { s.weekdays.forEach { add(JsonPrimitive(it)) } })
      put("skipFrHolidays", s.skipFrHolidays)
      put("departureLocalTime", s.departureLocalTime)
      put("timeZone", s.timeZone)
      put("leadMinutes", s.leadMinutes.coerceIn(15, 180))
      put("rainEnabled", s.rainEnabled)
      s.gustThresholdKmh?.let { put("gustThresholdKmh", it.coerceIn(20, 150)) }
      put("hailEnabled", s.hailEnabled)
      s.vigilanceMinLevel?.let { put("vigilanceMinLevel", it) }
      put("suggestWindow30m", s.suggestWindow30m)
      put("allowDuringQuietHours", s.allowDuringQuietHours)
    }

    internal fun serializeSavedRoute(r: SavedRoute): JsonObject = buildJsonObject {
      put("id", r.id)
      put("name", r.name)
      put("profile", r.profile.wire)
      put("distanceM", r.distanceM)
      put("nominalDurationS", r.nominalDurationS)
      put("isPrivate", r.isPrivate)
      put(
        "waypoints",
        buildJsonArray {
          r.waypoints.forEach { wp ->
            add(buildJsonObject {
              put("lat", wp.lat)
              put("lon", wp.lon)
              wp.label?.let { put("label", it) }
            })
          }
        },
      )
      put(
        "geomCoords",
        buildJsonArray {
          r.geometry.forEach { pt ->
            add(buildJsonArray {
              add(JsonPrimitive(pt.lon))
              add(JsonPrimitive(pt.lat))
            })
          }
        },
      )
      put(
        "samples",
        buildJsonArray {
          r.samples.forEach { s ->
            add(buildJsonObject {
              put("index", s.index)
              put("lat", s.lat)
              put("lon", s.lon)
              s.eleM?.let { put("eleM", it) }
              put("distM", s.distM)
              put("offsetS", s.offsetS)
              put("cell005", s.cell005)
              put("cell001", s.cell001)
            })
          }
        },
      )
      put("schedules", buildJsonArray { r.schedules.forEach { add(serializeSchedule(it)) } })
    }

    /**
     * One warning along the route, in its issuer's words: its first text in French, else in English, else its first, as
     * [VigieParser.vigilances] keeps them, with the English one beside it when the issuer published both (the app's
     * language is chosen when it is shown, [RouteWarning.inAppLanguage]). The warning's own words count only when it has no
     * text at all, so that one warning never mixes two languages.
     */
    private fun parseWarning(o: JsonObject?): RouteWarning? {
      o ?: return null
      val texts = (o["texts"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
      fun inLang(code: String) = texts.firstOrNull { (it.str("language") ?: it.str("lang"))?.startsWith(code, ignoreCase = true) == true }
      val english = inLang("en")
      val chosen = inLang("fr") ?: english ?: texts.firstOrNull()
      val words = chosen ?: o
      // The id does not follow the language: the same warning keeps it in both.
      val id = o.str("id") ?: o.str("event") ?: (inLang("fr") ?: texts.firstOrNull())?.str("event") ?: return null
      return RouteWarning(
        id = id,
        level = o.str("level"),
        phenomenon = o.str("phenomenon"),
        event = words.str("event"),
        area = o.str("area"),
        issuer = o.str("issuer") ?: o.str("source"),
        onsetUtc = o.long("onsetUtc") ?: o.long("onset_utc") ?: o.long("onset"),
        endUtc = o.long("endUtc") ?: o.long("end_utc") ?: o.long("ends") ?: o.long("expires"),
        headline = words.str("headline"),
        description = words.str("description"),
        instruction = words.str("instruction"),
        english =
          english?.takeIf { it !== chosen }?.let {
            VigilanceWords(event = it.str("event"), headline = it.str("headline"), description = it.str("description"), instruction = it.str("instruction"), web = null)
          },
      )
    }

    private fun parseObj(text: String): JsonObject? = runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()

    private fun JsonObject.str(k: String): String? =
      (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull && it.isString }?.contentOrNull

    private fun JsonObject.dbl(k: String): Double? =
      (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.doubleOrNull

    private fun JsonObject.int(k: String): Int? =
      (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.intOrNull

    private fun JsonObject.long(k: String): Long? =
      (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.longOrNull

    private fun JsonObject.bool(k: String): Boolean? =
      (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.booleanOrNull
  }
}

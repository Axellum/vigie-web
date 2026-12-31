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

/**
 * Reads the JSON of the Vigie API into the app's models. Tolerant on purpose: an unknown field is ignored, a missing or
 * null one becomes null (the screen then shows a dash or hides the block), so a new API field never breaks the app.
 */
object VigieParser {
  /** `night_low` or `day_high` of a day; null without its temperature or its hour. */
  private fun timedTemperature(x: JsonObject?): TimedTemperature? {
    val c = x?.get("temp_c").dbl() ?: return null
    val t = x?.get("time_utc").long() ?: return null
    return TimedTemperature(c, t, x?.get("whole").bool() == true)
  }

  fun point(text: String): PointNow {
    val root = Json.parseToJsonElement(text).obj()
    val current = root["current"].objOrNull()
    val days =
      root["daily"].arr().mapNotNull { it.objOrNull() }.map { d ->
        Day(
          date = d["date"].str() ?: "",
          code = d["code"].int(),
          tminC = d["tmin"].dbl(),
          tmaxC = d["tmax"].dbl(),
          rainMm = d["rain_mm"].dbl(),
          rainProbabilityPct = d["rain_probability_pct"].dbl(),
          windMaxKmh = d["wind_max"].dbl(),
          sunshineH = d["sunshine_h"].dbl(),
          uvMax = d["uv_max"].dbl(),
          snowfallCm = d["snowfall_cm"].dbl(),
          windDeg = d["wind_deg"].dbl(),
          gustMax = d["gust_max"].dbl(),
          heavyNightMm = d["night_rain"].objOrNull()?.takeIf { it["heavy"].bool() == true }?.get("rain_mm").dbl(),
          nightLow = timedTemperature(d["night_low"].objOrNull()),
          dayHigh = timedTemperature(d["day_high"].objOrNull()),
          iconUnsure = Unsure.of(d["icon_certainty"].str()),
        )
      }
    val zone = root["utc_offset_s"].int()
    val offsetS = zone ?: 0
    val tempHourly =
      root["temp_hourly"].objOrNull()?.let { r ->
        TempHourly(r["start_utc"].long() ?: return@let null, r["interval_minutes"].int()?.takeIf { it > 0 } ?: 60, r["temp_c"].arr().map { it.dbl() })
      }
    // `hourly` is absent from the compact payload and from an API older than ADR 0040: the list then stays empty.
    val hours =
      root["hourly"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
        val t = h["time_utc"].long() ?: return@mapNotNull null
        HourWeather(
          timeUtc = t,
          tempC = h["temp_c"].dbl(),
          rainMm = h["precipitation_mm"].dbl(),
          windKmh = h["wind_kmh"].dbl(),
          gustKmh = h["wind_gust_kmh"].dbl(),
          windDeg = h["wind_deg"].dbl(),
          weatherCode = h["weather_code"].int(),
          isDay = h["is_day"].bool(),
          rainProbabilityPct = h["precipitation_probability_pct"].dbl(),
          cloudCoverPct = h["cloud_cover_pct"].dbl(),
          feelsLikeC = h["feels_like_c"].dbl(),
          freezingLevelM = h["freezing_level_m"].dbl(),
          cloudLowPct = h["cloud_low_pct"].dbl(),
          cloudMidPct = h["cloud_mid_pct"].dbl(),
          cloudHighPct = h["cloud_high_pct"].dbl(),
          shortwaveWm2 = h["shortwave_wm2"].dbl(),
          pressureHpa = h["pressure_hpa"].dbl(),
          dewPointC = h["dew_point_c"].dbl(),
          uvIndex = h["uv_index"].dbl(),
        )
      }
    // A step without a number makes the whole hour unread rather than dry: nothing is claimed without data.
    val nowcast = root["rain_nowcast"].objOrNull()
    val steps = nowcast?.get("mm_per_step").arr().map { it.dbl() }
    val rates = nowcast?.get("rate_5m_mm_h").arr().map { it.dbl() }.orEmpty()
    val rainSoon =
      if (nowcast == null || steps.isEmpty() || steps.any { it == null }) null
      else
        RainNowcast(
          stepMinutes = nowcast["interval_minutes"].int()?.takeIf { it > 0 } ?: 15,
          mmPerStep = steps.map { it!! },
          rate5mMmH = rates.takeIf { r -> r.isNotEmpty() && r.all { it != null } }?.map { it!! },
          startUtc = nowcast["start_utc"].long(),
          attribution = nowcast["attribution"].str(),
          horizonMinutes = nowcast["horizon_minutes"].int()?.takeIf { it > 0 } ?: 60,
          wetNow = nowcast["wet_now"].bool(),
          radarMmH = nowcast["radar_mm_h"].dbl()?.takeIf { it.isFinite() && it >= 0 },
          wetNowSource = nowcast["wet_now_source"].str(),
          radarUtc = nowcast["radar_utc"].long(),
          radarNearMmH = nowcast["radar_near_mm_h"].dbl()?.takeIf { it.isFinite() && it >= 0 },
        )
    val coordinates = root["coordinates"].objOrNull()
    val pressureHistory =
      root["pressure_history"].arr().mapNotNull { it.objOrNull() }.mapNotNull { r ->
        val t = r["time_utc"].long() ?: return@mapNotNull null
        PressureReading(t, r["pressure_hpa"].dbl() ?: return@mapNotNull null)
      }
    val shortTerm =
      root["short_term"].objOrNull()?.let { st ->
        val interval = st["interval_minutes"].int()?.takeIf { it > 0 } ?: 15
        ShortTerm(
          intervalMinutes = interval,
          // The API dates a step by its end (from `time_utc` − the interval to `time_utc`); the app counts from its start.
          steps =
            st["steps"].arr().mapNotNull { it.objOrNull() }.mapNotNull { s ->
              val end = s["time_utc"].long() ?: return@mapNotNull null
              ShortStep(end - interval * 60L, s["wind_gust_kmh"].dbl(), s["precipitation"].str(), s["rain_mm"].dbl())
            },
          hailLevel = st["hail"].objOrNull()?.get("level").str(),
          visibilityLevel = st["visibility"].objOrNull()?.get("level").str(),
          attribution = st["attribution"].str(),
          runUtc = st["run_utc"].long(),
        )
      }
    val probabilities =
      root["probabilities"].objOrNull()?.let { pr ->
        val sr = pr["short_range"].objOrNull()
        Probabilities(
          members = sr?.get("members").int(),
          windowHours = sr?.get("window_hours").int(),
          windows =
            sr?.get("windows").arr().mapNotNull { it.objOrNull() }.mapNotNull { w ->
              val to = w["to_utc"].long() ?: return@mapNotNull null
              ChanceWindow(to, w.entries.mapNotNull { (k, v) -> if (k.endsWith("_pct")) v.dbl()?.let { k to it } else null }.toMap())
            },
          attribution = pr["attribution"].str(),
        )
      }
    return PointNow(
      serverUtc = root["server_utc"].long() ?: 0L,
      utcOffsetS = offsetS,
      zoneKnown = zone != null,
      provider = root["weather_provider"].str(),
      alertLevel = root["local_alert_level"].str(),
      tempC = current?.get("temp_c").dbl(),
      feelsLikeC = current?.get("feels_like_c").dbl(),
      windKmh = current?.get("wind_kmh").dbl(),
      gustKmh = current?.get("gust_kmh").dbl(),
      windDeg = current?.get("wind_deg").dbl(),
      rain1hMm = current?.get("rain_1h_mm").dbl(),
      weatherCode = current?.get("weather_code").int(),
      days = DayExtremes.filled(days, tempHourly, offsetS),
      hours = hours.sortedBy { it.timeUtc },
      rainSoon = rainSoon,
      humidityPct = current?.get("humidity_pct").dbl(),
      pressureHpa = current?.get("pressure_hpa").dbl(),
      uvIndex = current?.get("uv_index").dbl(),
      aqiEu = current?.get("aqi_eu").dbl(),
      lat = coordinates?.get("lat").dbl(),
      lon = coordinates?.get("lon").dbl(),
      pressureHistory = pressureHistory.sortedBy { it.timeUtc },
      shortTerm = shortTerm,
      season = season(root),
      probabilities = probabilities,
      weatherAttribution = root["weather_attribution"].str(),
      marine = root["marine"].objOrNull()?.let(::marine),
      measuredFog = root["measured_fog"].objOrNull()?.let(::measuredFog),
      airHours =
        root["air_hourly"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
          (h["time_utc"].long() ?: return@mapNotNull null) to (h["european_aqi"].dbl() ?: return@mapNotNull null)
        }.toMap(),
      elevationM = coordinates?.get("elevation_m").dbl(),
      forecastElevationM = root["forecast_elevation_m"].dbl(),
      rainHourly =
        root["rain_hourly"].objOrNull()?.let { r ->
          RainHourly(r["start_utc"].long() ?: return@let null, r["interval_minutes"].int()?.takeIf { it > 0 } ?: 60, r["mm_per_step"].arr().map { it.dbl() })
        },
      yesterday =
        root["compared_with_yesterday"].objOrNull()?.let { c ->
          TwoDays(
            untilUtc = c["until_utc"].long() ?: return@let null,
            todayMaxC = c["today_max_c"].dbl() ?: return@let null,
            yesterdayMaxC = c["yesterday_max_c"].dbl() ?: return@let null,
            differenceC = c["difference_c"].dbl() ?: return@let null,
            notable = c["notable"].bool() == true,
            todayC = c["today_hours_c"].arr().map { it.dbl() }.takeIf { it.size == 24 } ?: return@let null,
            yesterdayC = c["yesterday_hours_c"].arr().map { it.dbl() }.takeIf { it.size == 24 } ?: return@let null,
          )
        },
      tempHourly = tempHourly,
      skyHourly =
        root["sky_hourly"].objOrNull()?.let { r ->
          SkyHourly(
            startUtc = r["start_utc"].long() ?: return@let null,
            intervalMinutes = r["interval_minutes"].int()?.takeIf { it > 0 } ?: 60,
            cloudLowPct = r["cloud_low_pct"].arr().map { it.dbl() },
            cloudMidPct = r["cloud_mid_pct"].arr().map { it.dbl() },
            cloudHighPct = r["cloud_high_pct"].arr().map { it.dbl() },
            shortwaveWm2 = r["shortwave_wm2"].arr().map { it.dbl() },
          )
        },
      storms =
        root["storms"].objOrNull()?.let { st ->
          st["hours"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
            StormHour(h["to_utc"].long() ?: return@mapNotNull null, h["lightning_per_100km2"].dbl() ?: return@mapNotNull null, h["level"].str() ?: "none")
          }
        },
      stormAhead =
        root["storms"].objOrNull()?.get("next_24h").objOrNull()?.let { next ->
          next["level"].str()?.takeIf { it in STORM_LEVELS }?.let { StormAhead(it, next["peak_to_utc"].long()) }
        },
      codeHourly =
        root["code_hourly"].objOrNull()?.let { r ->
          CodeHourly(r["start_utc"].long() ?: return@let null, r["interval_minutes"].int()?.takeIf { it > 0 } ?: 60, r["code"].arr().map { it.int() })
        },
      moonPasses =
        root["moon"].objOrNull()?.get("passes").arr().mapNotNull { it.objOrNull() }.mapNotNull { m ->
          MoonPass(
            riseUtc = m["rise_utc"].long(),
            transitUtc = m["transit_utc"].long() ?: return@mapNotNull null,
            setUtc = m["set_utc"].long(),
            illuminated = m["illuminated"].dbl()?.coerceIn(0.0, 1.0) ?: return@mapNotNull null,
            waxing = m["waxing"].bool(),
            brightLimbDeg = m["bright_limb_deg"].dbl(),
            altitudeDeg = m["altitude_deg"].dbl(),
          )
        },
      hazardsCoverage = root["hazards_coverage"].str(),
      hazardsSourcesOk = root["hazards_sources_ok"].int()?.takeIf { it >= 0 },
      hazardsSourcesTotal = root["hazards_sources_total"].int()?.takeIf { it >= 0 },
    )
  }

  /**
   * The places of an answer of `/v1/points` asked at altitudes (`at=lat,lon,m`, one per height of [asked], in its order; vigie-api
   * #460), each as the text of `/v1/point?elevation=m` that the app keeps for it: the fields of the place (`current`, `hourly`,
   * `daily`, `utc_offset_s`, `weather_provider`…), its position and its `elevation_m` in `coordinates` as `/v1/point` gives them, and
   * the answer's `server_utc` and credit (`attribution`, one for all its places). A place whose weather the server could not read (`current` null) is null: that end is not read.
   *
   * Null when the server did not take the altitudes: not one place per height asked, or a place without an `elevation_m` within
   * [HEIGHT_SLACK_M] of its height. Its places would be the weather of the forecast cell, not of the heights: the caller reads each
   * end with `/v1/point` instead. Null too when a place read has no `temp_hourly` key (a server with #460 but before vigie-api
   * #466): the curve of the days at the top would lose its hours, which `/v1/point` gives. Throws on a text that is not an answer
   * at all (a failed read, tried again).
   */
  fun pointsAtHeights(text: String, asked: List<Int>): List<String?>? {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: throw IllegalArgumentException("not an answer of /v1/points")
    val places = root["places"] as? JsonArray ?: throw IllegalArgumentException("not an answer of /v1/points")
    if (places.size != asked.size) return null
    return places.zip(asked).map { (element, m) ->
      val p = element.objOrNull() ?: return null
      val used = p["elevation_m"].int() ?: return null
      if (kotlin.math.abs(used - m) > HEIGHT_SLACK_M) return null
      if (p["current"].objOrNull() == null) null
      else if ("temp_hourly" !in p) return null
      else
        JsonObject(
          p.filterKeys { it != "lat" && it != "lon" && it != "elevation_m" } +
            mapOf(
              "server_utc" to (root["server_utc"] ?: JsonNull),
              "weather_attribution" to (root["attribution"] ?: JsonNull),
              "coordinates" to JsonObject(mapOf("lat" to (p["lat"] ?: JsonNull), "lon" to (p["lon"] ?: JsonNull), "elevation_m" to JsonPrimitive(used))),
            )
        )
          .toString()
    }
  }

  private val STORM_LEVELS = setOf("possible", "likely", "strong")

  /** How far the altitude the API used may be from the one asked: it snaps it to its grid of heights (50 m by default). */
  const val HEIGHT_SLACK_M = 50

  /** `measured_fog` of `/v1/point`: only a fog with the place of its station and its time; any other status shows nothing. */
  private fun measuredFog(f: JsonObject): MeasuredFog? {
    if (f["status"].str() != "fog") return null
    return MeasuredFog(
      lat = f["station_lat"].dbl() ?: return null,
      lon = f["station_lon"].dbl() ?: return null,
      measuredUtc = f["measured_utc"].long() ?: return null,
      maxAgeMinutes = f["max_age_minutes"].int() ?: return null,
    )
  }

  /** `marine` of `/v1/point`; null when it holds neither waves nor water (a point the sea models do not reach). */
  private fun marine(m: JsonObject): Marine? {
    val sea =
      Marine(
        waveM = m["wave_height_m"].dbl(),
        waveFromDeg = m["wave_direction_deg"].dbl(),
        wavePeriodS = m["wave_period_s"].dbl(),
        swellM = m["swell_wave_height_m"].dbl(),
        swellFromDeg = m["swell_wave_direction_deg"].dbl(),
        swellPeriodS = m["swell_wave_period_s"].dbl(),
        currentKmh = m["ocean_current_velocity_kmh"].dbl(),
        currentToDeg = m["ocean_current_direction_deg"].dbl(),
        waterC = m["sea_surface_temperature_c"].dbl(),
        attribution = m["attribution"].str(),
      )
    return sea.takeIf { it.waveM != null || it.waterC != null }
  }

  /** Avalanches, drought and pollen of `/v1/point`, as the Home Assistant card reads them (`seasonItems`). */
  private fun season(root: JsonObject): SeasonData {
    val av = root["avalanche"].objOrNull()
    val dr = root["drought"].objOrNull()
    val pol = root["air_quality"].objOrNull()?.get("pollens").objOrNull()
    val species = { o: JsonObject?, suffix: String ->
      o?.entries?.mapNotNull { (k, v) -> if (k.endsWith(suffix)) v.dbl()?.let { k.removeSuffix(suffix) to it } else null }?.toMap().orEmpty()
    }
    return SeasonData(
      avalanche =
        av?.let {
          Avalanche(
            status = it["status"].str(),
            maxDangerLevel = it["max_danger_level"].int(),
            validUntilUtc = it["valid_until"].str()?.let(::isoSeconds),
            regionName = it["region_name"].str(),
          )
        },
      drought = dr?.let { Drought(it["status"].str(), it["max_level"].str(), it["restrictions_in_force"].bool()) },
      pollen =
        pol?.let { p ->
          Pollen(
            now = species(p["current"].objOrNull(), "_grains_m3"),
            days =
              p["daily"].arr().mapNotNull { it.objOrNull() }.mapNotNull { d ->
                PollenDay(d["date"].str() ?: return@mapNotNull null, species(d, "_max_grains_m3"))
              },
          )
        },
    )
  }

  private val ISO = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?(Z|[+-]\d{2}:?\d{2})?$""")

  /**
   * Seconds since 1970 of an ISO 8601 date-time (`2026-11-28T18:00:00+01:00`, `…Z`; without a zone, UTC), null when it does
   * not read. Without java.time: the app runs from Android 7.
   */
  internal fun isoSeconds(s: String): Long? {
    val m = ISO.matchEntire(s.trim()) ?: return null
    val g = m.groupValues
    val (y, mo, d) = Triple(g[1].toLong(), g[2].toLong(), g[3].toLong())
    // Days from 1970-01-01 of a civil date (H. Hinnant's algorithm).
    val yy = if (mo <= 2) y - 1 else y
    val era = Math.floorDiv(yy, 400L)
    val yoe = yy - era * 400
    val doy = (153 * (if (mo > 2) mo - 3 else mo + 9) + 2) / 5 + d - 1
    val days = era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
    val zone = g[7]
    val offset =
      if (zone.isEmpty() || zone == "Z") 0L
      else {
        val digits = zone.substring(1).replace(":", "")
        (if (zone[0] == '-') -1 else 1) * (digits.substring(0, 2).toLong() * 3600 + digits.substring(2, 4).toLong() * 60)
      }
    return days * 86_400 + g[4].toLong() * 3600 + g[5].toLong() * 60 + (g[6].ifEmpty { "0" }).toLong() - offset
  }

  /** The hours of one spot from `/v1/activities/{spot}`: verdicts hour by hour, tide extremes, coastal warnings. */
  fun spotHours(text: String): SpotHours {
    val root = Json.parseToJsonElement(text).obj()
    val spot = root["spot"].objOrNull()
    val id = spot?.get("id").str() ?: ""
    val activities =
      root["activities"].arr().mapNotNull { it.objOrNull() }.associate { a ->
        val hours =
          a["hours"].arr().mapNotNull { it.objOrNull() }.mapNotNull { h ->
            val t = h["time_utc"].long() ?: return@mapNotNull null
            HourVerdict(timeUtc = t, daylight = h["daylight"].bool(), verdict = h["verdict"].str())
          }
        (a["id"].str() ?: "") to hours
      }
    val tide =
      root["tide"].objOrNull()?.get("extremes").arr().mapNotNull { it.objOrNull() }.mapNotNull { e ->
        val t = e["time_utc"].long() ?: return@mapNotNull null
        val h = e["height_m"].dbl() ?: return@mapNotNull null
        TideExtreme(timeUtc = t, high = e["kind"].str() == "high", heightM = h)
      }
    val vigilance = root["vigilance"].objOrNull()
    val alerts =
      vigilance?.get("alerts").arr().mapNotNull { it.objOrNull() }.map { a ->
        CoastAlert(level = a["level"].str(), startUtc = a["onset_utc"].long(), endUtc = a["ends_utc"].long() ?: a["expires_utc"].long(), source = a["source"].str())
      }
    return SpotHours(
      id = id,
      name = spot?.get("name").str() ?: id,
      activities = activities,
      tide = tide.sortedBy { it.timeUtc },
      vigilanceKnown = vigilance?.get("status").str() == "ok",
      alerts = alerts,
      generatedUtc = root["generated_utc"].long() ?: 0L,
    )
  }

  /**
   * Validates that [text] is a JSON object with a `"spots"` JSON array (as `/v1/activities/overview` returns).
   * Rejects empty objects, arrays, `null`, or error payloads so malformed HTTP 200 bodies are never cached or treated
   * as an empty spot list (`spotsLoaded = true`).
   */
  internal fun overviewRoot(text: String): Pair<JsonObject, JsonArray> {
    val root =
      Json.parseToJsonElement(text) as? JsonObject
        ?: throw IllegalArgumentException("overview payload is not a JSON object")
    val spots =
      root["spots"] as? JsonArray
        ?: throw IllegalArgumentException("overview payload is missing a spots array")
    return root to spots
  }

  /** The spots of `/v1/activities/overview` whose id is in [ids], in the order of [ids]; and whether the API flags them stale. */
  fun overview(text: String, ids: List<String>): Pair<List<Spot>, Boolean> {
    val (root, spotsArray) = overviewRoot(text)
    val byId =
      spotsArray.mapNotNull { it.objOrNull() }.associateBy { it["id"].str() ?: "" }
    val spots =
      ids.mapNotNull { id ->
        val s = byId[id] ?: return@mapNotNull null
        Spot(
          id = id,
          name = s["name"].str() ?: id,
          place = s["place"].str(),
          activities =
            s["activities"].arr().mapNotNull { it.objOrNull() }.map { a ->
              val slot = a["best_slot"].objOrNull()
              ActivityVerdict(
                id = a["id"].str() ?: "",
                available = a["available"].bool() ?: false,
                verdict = a["verdict"].str(),
                now = a["now"].str(),
                reason = a["reason"].str(),
                bestStartUtc = slot?.get("start_utc").long(),
                bestEndUtc = slot?.get("end_utc").long(),
              )
            },
        )
      }
    return spots to (root["stale"].bool() ?: false)
  }

  /** The overview cut down to the spots [ids] and its `stale` flag: what the copy of a place keeps of it. */
  fun cutOverview(text: String, ids: List<String>): String {
    val (root, spotsArray) = overviewRoot(text)
    val wanted = ids.toSet()
    val kept = spotsArray.filter { it.objOrNull()?.get("id").str() in wanted }
    return JsonObject(mapOf("stale" to (root["stale"] ?: JsonNull), "spots" to JsonArray(kept))).toString()
  }

  /**
   * A place's whole read from the texts the API served ([RawRead]): the point is needed, the rest is a bonus that reads as
   * null when its text is missing or unreadable. The favourite's hours count only for the spot that is still first.
   *
   * When [avalancheRegions] is given and [place]'s `0.01°` grid node falls in an avalanche region box, the place's own massif is
   * resolved locally from `raw.avalanches` (`cell_regions`) whenever that response is present — covering border cells and nodes
   * sitting right on an outline edge. When `raw.avalanches` is absent or unreadable and the place lies in a different massif than
   * its `0.01°` node, the node's `avalanche` summary is cleared (null) rather than showing a neighbour's massif.
   */
  fun snapshot(
    place: Place,
    spotIds: List<String>,
    raw: RawRead,
    avalancheRegions: AvalancheRegions.Outlines? = null,
  ): Snapshot {
    val parsedPoint = point(requireNotNull(raw.point) { "no weather read" })
    val (nodeLat, nodeLon) = Geo.gridNode2(place.lat, place.lon, VigieRepository.RAIN_GRID_DEG)
    val point =
      if (avalancheRegions != null && AvalancheRegions.inBoxes(nodeLat, nodeLon)) {
        val placeRegion = AvalancheRegions.regionAt(avalancheRegions, place.lat, place.lon)
        when {
          raw.avalanches != null -> {
            val own =
              orNull { AvalancheRegions.parseAvalanches(raw.avalanches) }?.let {
                AvalancheRegions.avalancheOfPlace(it, placeRegion)
              }
            parsedPoint.copy(season = parsedPoint.season.copy(avalanche = own))
          }
          placeRegion != AvalancheRegions.regionAt(avalancheRegions, nodeLat, nodeLon) ->
            parsedPoint.copy(season = parsedPoint.season.copy(avalanche = null))
          else -> parsedPoint
        }
      } else {
        parsedPoint
      }
    val parsedOverview = raw.overview?.takeIf { spotIds.isNotEmpty() }?.let { orNull { overview(it, spotIds) } }
    val (spots, stale) = parsedOverview ?: (emptyList<Spot>() to false)
    val favourite = raw.favourite?.let { orNull { spotHours(it) } }?.takeIf { it.id == spotIds.firstOrNull() }
    val vigilances =
      raw.vigilances
        ?.let { orNull { vigilances(it) } }
        ?.copy(fetchedAtUtc = raw.vigilancesFetchedAtUtc)
        ?.let { if (raw.vigilancesKept) it.lastKnown() else it }
    return Snapshot(
      place = place,
      point = point,
      spots = spots,
      spotsStale = stale,
      favourite = favourite,
      vigilances = vigilances,
      fetchedAtUtc = raw.fetchedAtUtc,
      spotsLoaded = spotIds.isEmpty() || parsedOverview != null,
    )
  }

  private inline fun <T> orNull(read: () -> T): T? =
    try {
      read()
    } catch (err: Exception) {
      null
    }

  /** Every spot of `/v1/activities/overview` that has coordinates (a spot without them cannot be offered by distance). */
  fun catalogue(text: String): List<CatalogueSpot> {
    val (_, spotsArray) = overviewRoot(text)
    return spotsArray.mapNotNull { it.objOrNull() }.mapNotNull { s ->
      val id = s["id"].str() ?: return@mapNotNull null
      val lat = s["lat"].dbl() ?: return@mapNotNull null
      val lon = s["lon"].dbl() ?: return@mapNotNull null
      CatalogueSpot(id = id, name = s["name"].str() ?: id, place = s["place"].str(), lat = lat, lon = lon)
    }
  }

  /**
   * The official warnings of a point (`/v1/vigilances?lat&lon&lang=fr,en`). The text kept is the first in French, else
   * the first in English, else the first one; the first in English is kept beside it when the issuer published both, for an
   * app in English ([Vigilance.inAppLanguage]). A link that points at a data file (a feed) is not offered to read.
   */
  fun vigilances(text: String): Vigilances {
    val root = Json.parseToJsonElement(text).obj()
    val sources = warningSources(root)
    val items =
      root["vigilances"].arr().mapNotNull { it.objOrNull() }.map { v ->
        val texts = v["texts"].arr().mapNotNull { it.objOrNull() }
        val lang = { t: JsonObject -> t["language"].str().orEmpty().lowercase(Locale.ROOT) }
        val english = texts.firstOrNull { lang(it).startsWith("en") }
        val chosen = texts.firstOrNull { lang(it).startsWith("fr") } ?: english ?: texts.firstOrNull()
        val area = v["area"].objOrNull()
        val link = v["link"].str()?.takeUnless { DATA_FILE.containsMatchIn(it) }
        fun words(t: JsonObject) =
          VigilanceWords(
            // The warning's own event is in the language of the issuer's listing: not a fallback for its English words.
            event = t["event"].str(),
            headline = t["headline"].str(),
            description = t["description"].str(),
            instruction = t["instruction"].str(),
            web = t["web"].str() ?: link,
          )
        Vigilance(
          id = v["id"].str() ?: "",
          source = v["source"].str(),
          issuer = v["issuer"].str() ?: chosen?.get("sender_name").str(),
          level = v["level"].str(),
          phenomenon = v["phenomenon"].str(),
          event = chosen?.get("event").str() ?: v["event"].str(),
          area = area?.get("description").str(),
          river = area?.get("localization").str() == "line",
          distanceKm = v["distance_km"].dbl(),
          onsetUtc = v["onset_utc"].long(),
          endUtc = v["ends_utc"].long() ?: v["expires_utc"].long(),
          sentUtc = v["sent_utc"].long(),
          headline = chosen?.get("headline").str(),
          description = chosen?.get("description").str(),
          instruction = chosen?.get("instruction").str(),
          web = chosen?.get("web").str() ?: link,
          attribution = v["attribution"].str(),
          english = english?.takeIf { it !== chosen }?.let(::words),
          keptUtc = v[KeptWarnings.KEPT_UTC].long(),
        )
      }
    // The country the place is in comes first; one across a border within 2 km after it, as on the site it says nothing here.
    val country = root["countries"].arr().firstOrNull()?.str()
    return Vigilances(
      covered = root["countries"].arr().isNotEmpty(),
      unavailable = !WarningsRead.read(sources),
      items = items,
      disclaimer = root["disclaimer"].str(),
      serverUtc = root["server_utc"].long() ?: 0L,
      riversRead = WarningsRead.riversRead(sources),
      copyAgeS = WarningsRead.copyAgeS(sources),
      unplaced =
        root["coverage"].arr().mapNotNull { it.objOrNull() }
          .filter { it["status"].str() != "unavailable" && (country == null || it["country"].str() == country) }
          .sumOf { (it["warnings_not_matchable"].long() ?: 0L).coerceAtLeast(0L).toInt() },
    )
  }

  /** What an answer of `/v1/vigilances` ([root]) says of each of its sources. */
  internal fun warningSources(root: JsonObject): List<WarningsRead.Source> =
    root["coverage"].arr().mapNotNull { it.objOrNull() }.map {
      WarningsRead.Source(it["source"].str(), it["source_id"].str(), it["country"].str(), it["status"].str(), it["fetched_age_s"].long())
    }

  private val DATA_FILE = Regex("""\.(geo)?json(\?|$)|\.xml(\?|$)""", RegexOption.IGNORE_CASE)

  /** The answers of the site's place search, and the credit to show with them (GeoNames, CC BY 4.0). */
  fun places(text: String): Pair<List<PlaceHit>, String?> {
    val root = Json.parseToJsonElement(text).obj()
    val hits =
      root["places"].arr().mapNotNull { it.objOrNull() }.mapNotNull { p ->
        // The app speaks French: « Genève » rather than GeoNames' « Geneva », « Bretagne » rather than « Brittany », when the
        // site gives a French name.
        val name = p["nameFr"].str() ?: p["name"].str() ?: return@mapNotNull null
        val lat = p["lat"].dbl() ?: return@mapNotNull null
        val lon = p["lon"].dbl() ?: return@mapNotNull null
        PlaceHit(name = name, region = p["regionFr"].str() ?: p["region"].str(), country = p["cc"].str(), lat = lat, lon = lon, population = p["population"].long(), commune = p["commune"].str())
      }
    return hits to root["attribution"].str()
  }

  /**
   * Ski areas returned by `/v1/ski/areas?q=...` as place-search hits, ranked France first, then by lift count and summit
   * height so major resorts appear first.
   */
  fun skiAreaHits(text: String): Pair<List<PlaceHit>, String?> {
    val root = Json.parseToJsonElement(text).obj()
    val hits =
      root["areas"].arr().mapNotNull { it.objOrNull() }.mapNotNull { a ->
        val id = a["id"].str() ?: return@mapNotNull null
        val name = a["name"].str()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val lat = a["lat"].dbl() ?: return@mapNotNull null
        val lon = a["lon"].dbl() ?: return@mapNotNull null
        val kinds = a["lift_kinds"].objOrNull()
        PlaceHit(
          name = name,
          region = null,
          country = a["country"].str(),
          lat = lat,
          lon = lon,
          population = null,
          skiAreaId = id,
          footM = a["foot_m"].int(),
          topM = a["top_m"].int(),
          lifts = a["lifts"].int(),
          gondolas = kinds?.get("gondola").int() ?: 0,
          chairs = kinds?.get("chair").int() ?: 0,
          drags = kinds?.get("drag").int() ?: 0,
        )
      }
        .sortedWith(
          compareBy<PlaceHit> { if (it.country == "FR") 0 else 1 }
            .thenByDescending { it.lifts ?: -1 }
            .thenByDescending { it.topM ?: -1 }
            .thenBy { it.name.lowercase(Locale.ROOT) }
        )
    return hits to root["attribution"].str()
  }

  private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

  private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.doubleOrNull

  private fun JsonElement?.int(): Int? = prim()?.intOrNull ?: prim()?.doubleOrNull?.toInt()

  private fun JsonElement?.long(): Long? = prim()?.longOrNull ?: prim()?.doubleOrNull?.toLong()

  private fun JsonElement?.bool(): Boolean? = prim()?.booleanOrNull
}

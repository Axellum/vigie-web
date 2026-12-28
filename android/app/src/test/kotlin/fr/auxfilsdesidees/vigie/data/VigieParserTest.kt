package fr.auxfilsdesidees.vigie.data

import java.util.Locale
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fixtures: real answers of the public API (22/11/2026, Lorient and two spots), trimmed; no network in tests. */
class VigieParserTest {
  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Test
  fun `point reads the current weather and the days, ignoring unknown fields`() {
    val p = VigieParser.point(fixture("point_lorient.json"))
    assertEquals(1795353506L, p.serverUtc)
    assertEquals(3600, p.utcOffsetS)
    assertEquals("GREEN", p.alertLevel)
    assertEquals(14.0, p.tempC!!, 0.0)
    assertEquals(8.8, p.feelsLikeC!!, 0.0)
    assertEquals(59.4, p.gustKmh!!, 0.0)
    assertEquals(287.0, p.windDeg!!, 0.0)
    assertEquals(0, p.weatherCode)
    assertEquals(3, p.days.size)
    assertEquals("2026-11-22", p.days[0].date)
    assertEquals(61, p.days[0].code)
    assertEquals(5.0, p.days[0].rainMm!!, 0.0)
  }

  @Test
  fun `point keeps a missing block as null instead of inventing it`() {
    val p = VigieParser.point("""{"server_utc": 10, "utc_offset_s": 0, "current": null}""")
    assertNull(p.tempC)
    assertNull(p.weatherCode)
    assertNull(p.alertLevel)
    assertTrue(p.days.isEmpty())
  }

  @Test
  fun `point reads a measured fog, and nothing for any other status or without the place or the hour of the measure`() {
    // Made up for the test: no station measured this fog.
    fun fog(status: String = "fog", lat: String = "49.322", at: String = "1795353000", age: String = "30") =
      VigieParser.point("""{"server_utc":1795353506,"measured_fog":{"status":"$status","station_lat":$lat,"station_lon":4.05,"distance_km":9.9,"visibility_m":300,"measured_utc":$at,"max_age_minutes":$age}}""").measuredFog
    assertEquals(MeasuredFog(49.322, 4.05, 1_795_353_000L, 30), fog())
    for (status in listOf("no_fog", "precipitation", "no_measure", "unavailable")) assertNull(status, fog(status = status))
    assertNull(fog(lat = "null"))
    assertNull(fog(at = "null"))
    assertNull(fog(age = "null"))
    assertNull(VigieParser.point("""{"server_utc":10,"measured_fog":null}""").measuredFog)
    assertNull(VigieParser.point("""{"server_utc":10}""").measuredFog)
  }

  @Test
  fun `point reads the low of the night and the high of the day, null without one or the other of their parts`() {
    fun day(more: String) = VigieParser.point("""{"server_utc":1,"utc_offset_s":3600,"daily":[{"date":"2026-12-08","tmin":1,"tmax":9$more}]}""").days.single()
    val whole = day(""","night_low":{"temp_c":0.4,"time_utc":1796695200,"whole":true},"day_high":{"temp_c":8.5,"time_utc":1796734800}""")
    assertEquals(TimedTemperature(0.4, 1_796_695_200, true), whole.nightLow)
    assertEquals(TimedTemperature(8.5, 1_796_734_800, false), whole.dayHigh)
    assertEquals(0.4 to 9.0, whole.lowC to whole.highC) // the high is not that of a whole day
    val partial = day(""","night_low":{"temp_c":0.4},"day_high":null""")
    assertEquals(null to null, partial.nightLow to partial.dayHigh)
  }

  @Test
  fun `an answer that tells no low nor high of a day has those of its own hours`() {
    // Midnight at Paris on 2026-12-08, then 24 hours: the coldest at 23:00, 5:00 the coldest before noon, 14:00 the warmest.
    val midnight = 1_796_684_400L
    val hours = (0 until 24).map { if (it == 23) 0 else if (it == 5) 1 else if (it == 14) 9 else 5 }
    fun day(from: Int = 0, unknown: Int? = null, more: String = "") =
      VigieParser.point(
        """{"server_utc":1,"utc_offset_s":3600,"daily":[{"date":"2026-12-08","tmin":0,"tmax":9.5$more}],
          "temp_hourly":{"start_utc":${midnight + from * 3600},"interval_minutes":60,"temp_c":${hours.mapIndexed { h, c -> c.takeIf { h != unknown } }.drop(from)}}}"""
      ).days.single()
    val whole = day()
    assertEquals(TimedTemperature(1.0, midnight + 5 * 3600, true) to TimedTemperature(9.0, midnight + 14 * 3600, true), whole.nightLow to whole.dayHigh)
    assertEquals(1.0 to 9.0, whole.lowC to whole.highC)
    // Begun, or with an unknown hour: what is known is told, the list keeps the figures of the 24 hours.
    assertEquals(TimedTemperature(5.0, midnight + 9 * 3600, false), day(from = 9).nightLow)
    assertEquals(null to 9.5, day(from = 12).let { it.nightLow to it.highC })
    assertEquals(false to 0.0, day(unknown = 3).let { it.nightLow!!.whole to it.lowC })
    // Told by the API: as it says.
    assertNull(day(more = ""","day_high":{"temp_c":8,"time_utc":${midnight + 13 * 3600},"whole":true}""").nightLow)
  }

  @Test
  fun `overview keeps only the followed spots, in the followed order`() {
    val ids = listOf("plouharnel-la-grande-plage", "missing-spot", "le-pouldu-plage-du-kerou")
    val (spots, stale) = VigieParser.overview(fixture("overview_three_spots.json"), ids)
    assertFalse(stale)
    assertEquals(listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou"), spots.map { it.id })
    val surf = spots[0].activities.first { it.id == "surf" }
    assertEquals("good", surf.verdict)
    assertEquals("possible", surf.now)
    assertEquals(1795420800L, surf.bestStartUtc)
    assertEquals(1795438800L, surf.bestEndUtc)
    val fishing = spots[1].activities.first { it.id == "shore_fishing" }
    assertEquals("poor", fishing.verdict)
    assertEquals("low_water.outside_window", fishing.reason)
    assertNull(fishing.bestStartUtc)
  }

  @Test
  fun `point reads the hourly forecast when the API serves it, and stays empty otherwise`() {
    // point_hourly.json: vigie-api main run locally (ADR 0040), not yet the public API.
    val p = VigieParser.point(fixture("point_hourly.json"))
    assertEquals(3, p.hours.size)
    val h = p.hours[2]
    assertEquals(1795370400L, h.timeUtc)
    assertEquals(11.8, h.tempC!!, 0.0)
    assertEquals(0.1, h.rainMm!!, 0.0)
    assertEquals(286.0, h.windDeg!!, 0.0)
    assertEquals(51, h.weatherCode)
    assertEquals(false, h.isDay)
    assertTrue(VigieParser.point(fixture("point_lorient.json")).hours.isEmpty())
  }

  @Test
  fun `spot hours read the verdicts hour by hour, the tide and the warnings`() {
    val s = VigieParser.spotHours(fixture("activities_plouharnel.json"))
    assertEquals("plouharnel-la-grande-plage", s.id)
    assertEquals("La Grande Plage", s.name)
    assertEquals(setOf("surf", "boat"), s.activities.keys)
    val surf = s.activities.getValue("surf")
    assertEquals(4, surf.size)
    assertEquals(HourVerdict(1795363200L, true, "possible"), surf[0])
    assertEquals(false, surf[1].daylight)
    assertEquals(3, s.tide.size)
    assertTrue(s.tide[0].high)
    assertEquals(-1.84, s.tide[1].heightM, 0.0)
    assertTrue(s.vigilanceKnown)
    assertTrue(s.alerts.isEmpty())
    assertEquals(1795363659L, s.generatedUtc)
  }

  @Test
  fun `unread warnings are not taken for no warning`() {
    val unread = VigieParser.spotHours("""{"spot": {"id": "x"}, "activities": [], "vigilance": {"status": "unknown", "alerts": []}}""")
    assertFalse(unread.vigilanceKnown)
    assertTrue(unread.tide.isEmpty())
    val alert =
      VigieParser.spotHours(
        """{"spot": {"id": "x"}, "vigilance": {"status": "ok", "alerts": [{"id": "a", "source": "s", "attribution": "c",
        "level": "ORANGE", "onset_utc": 10, "expires_utc": 20, "ends_utc": null}]}}"""
      )
    assertEquals(CoastAlert("ORANGE", 10L, 20L, "s"), alert.alerts.single())
  }

  @Test
  fun `repository asks the point, the warnings, the overview and the favourite's hours and puts them together`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository(baseUrl = "https://example.test") { url ->
        asked += url
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/vigilances" in url -> fixture("vigilances_ajaccio.json")
          "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
          else -> fixture("activities_plouharnel.json")
        }
      }
    val snap = repo.load(LORIENT, SPOTS)
    assertEquals("Lorient", snap.place.name)
    assertEquals(14.0, snap.point.tempC!!, 0.0)
    assertEquals(2, snap.spots.size)
    assertEquals("La Grande Plage", snap.favourite?.name)
    assertEquals(2, snap.vigilances?.items?.size)
    assertTrue(asked.contains("https://example.test/v1/point?lat=47.75&lon=-3.37&cell=0.01&compact=false"))
    assertTrue(asked.contains("https://example.test/v1/vigilances?lat=47.75&lon=-3.37&lang=fr,en"))
    assertTrue(asked.contains("https://example.test/v1/activities/overview"))
    assertTrue(asked.contains("https://example.test/v1/activities/plouharnel-la-grande-plage?days=3"))
  }

  @Test
  fun `the favourite's hours or the warnings failing do not hide the rest`() = runTest {
    val repo =
      VigieRepository(baseUrl = "https://example.test") { url ->
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
          else -> throw ApiException(503)
        }
      }
    val snap = repo.load(LORIENT, SPOTS)
    assertNull(snap.favourite)
    assertNull(snap.vigilances)
    assertEquals(2, snap.spots.size)
  }

  @Test
  fun `a place without spots asks the point and its warnings only`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository(baseUrl = "https://example.test") { url ->
        asked += url
        if ("/v1/vigilances" in url) fixture("vigilances_rabat.json") else fixture("point_lorient.json")
      }
    val snap = repo.load(LORIENT, emptyList())
    assertTrue(snap.spots.isEmpty())
    assertNull(snap.favourite)
    assertEquals(2, asked.size)
    assertTrue(asked.any { "/v1/vigilances?" in it })
  }

  @Test
  fun `the warnings of a point keep the French text, the times, the area and the credit`() {
    // Ajaccio, 22/11/2026 at 19 h 45: orange wind and yellow waves-flooding of Météo-France, one bulletin in French.
    val v = VigieParser.vigilances(fixture("vigilances_ajaccio.json"))
    assertEquals(1795373156L, v.serverUtc)
    assertTrue(v.covered)
    assertFalse(v.unavailable)
    assertEquals(0L, VigieParser.vigilances("""{"countries":["FR"],"vigilances":[]}""").serverUtc)
    assertEquals(listOf("ORANGE", "YELLOW"), v.items.map { it.level })
    val wind = v.items[0]
    assertEquals("wind", wind.phenomenon)
    assertEquals("Météo-France", wind.issuer)
    assertEquals("Vigilance orange vent", wind.event)
    assertEquals("Corse-du-Sud", wind.area)
    assertFalse(wind.river)
    assertEquals(1795363200L, wind.onsetUtc)
    assertEquals(1795446000L, wind.endUtc) // no `ends_utc`: the end of the bulletin, as the site's widget reads it
    assertTrue(wind.description!!.startsWith("Faits nouveaux"))
    assertEquals("https://vigilance.meteofrance.fr/fr", wind.web)
    assertTrue(wind.attribution!!.contains("Licence Ouverte 2.0"))
  }

  @Test
  fun `a river section has its distance and no hours, and a data feed is not offered as a link`() {
    // Montreuil-sur-Mer, 22/11/2026: the Canche in orange (Vigicrues), 0.56 km away; its link is the GeoJSON feed.
    val w = VigieParser.vigilances(fixture("vigilances_montreuil.json")).items.single()
    assertEquals("flood", w.phenomenon)
    assertTrue(w.river)
    assertEquals("Canche", w.area)
    assertEquals(0.56, w.distanceKm!!, 0.0)
    assertNull(w.onsetUtc)
    assertNull(w.endUtc)
    assertNull(w.web)
  }

  @Test
  fun `a country without a source reads as not covered`() {
    val v = VigieParser.vigilances(fixture("vigilances_rabat.json"))
    assertFalse(v.covered)
    assertTrue(v.items.isEmpty())
    val down = VigieParser.vigilances("""{"countries":["FR"],"vigilances":[],"coverage":[{"status":"unavailable"},{"status":"unavailable"}]}""")
    assertTrue(down.covered)
    assertTrue(down.unavailable)
  }

  @Test
  fun `the warnings are read only when a general source of the place answered, or not long ago`() {
    fun v(vararg sources: String) = VigieParser.vigilances("""{"countries":["FR"],"vigilances":[],"coverage":[${sources.joinToString(",")}]}""")
    fun source(name: String, status: String, age: Long? = null, country: String = "FR") =
      """{"source":"$name","country":"$country","status":"$status","fetched_age_s":$age}"""

    // The rivers alone say nothing of the wind; and their silence does not hide what Météo-France says.
    val riversOnly = v(source("meteofrance", "unavailable"), source("vigicrues", "ok", 30))
    assertTrue(riversOnly.unavailable)
    assertTrue(riversOnly.riversRead)
    val noRivers = v(source("meteofrance", "ok", 30), source("vigicrues", "unavailable"))
    assertFalse(noRivers.unavailable)
    assertFalse(noRivers.riversRead)
    // The European relay stands in for the national source.
    assertFalse(v(source("meteofrance", "unavailable"), source("meteoalarm", "ok", 30)).unavailable)
    // An old copy, up to three hours; of unknown age, never.
    assertFalse(v(source("meteofrance", "stale", 3 * 3600L)).unavailable)
    assertTrue(v(source("meteofrance", "stale", 3 * 3600L + 1)).unavailable)
    assertTrue(v(source("meteofrance", "stale")).unavailable)
    // At a border, each country counts.
    assertTrue(v(source("meteofrance", "ok", 30), source("meteoalarm", "unavailable", country = "ES")).unavailable)
    // Norway's two services share a source name: the one of the floods and avalanches says nothing of the wind.
    val norway = { id: String, status: String -> """{"source":"swic","source_id":"$id","country":"NO","status":"$status","fetched_age_s":30}""" }
    assertTrue(v(norway("no-met-en", "unavailable"), norway("no-nve-xx", "ok")).unavailable)
    assertFalse(v(norway("no-met-en", "ok"), norway("no-nve-xx", "unavailable")).unavailable)
    // An answer without coverage says nothing of a failure.
    assertFalse(v().unavailable)
    assertTrue(v().riversRead)
  }

  @Test
  fun `the catalogue keeps every spot with its point`() {
    val spots = VigieParser.catalogue(fixture("overview_three_spots.json"))
    assertEquals(3, spots.size)
    val kerou = spots.single { it.id == "le-pouldu-plage-du-kerou" }
    assertEquals("Plage du Kerou", kerou.name)
    assertEquals("Le Pouldu", kerou.place)
    assertEquals(47.7678, kerou.lat, 0.0)
  }

  @Test
  fun `the place search reads the site's answer and its credit`() {
    val (hits, credit) = VigieParser.places(fixture("places_quiber.json"))
    assertEquals(listOf("Quiberon", "Saint-Pierre-Quiberon"), hits.map { it.name })
    assertEquals("Brittany", hits[0].region)
    assertEquals("FR", hits[0].country)
    assertEquals(5430L, hits[0].population)
    assertTrue(credit!!.contains("GeoNames"))
  }

  @Test
  fun `a place and its region with a French name are named in French`() {
    val text =
      """{"places":[{"name":"Geneva","nameFr":"Genève","region":"Geneva","regionFr":"Genève","cc":"CH","lat":46.2022,"lon":6.1457,"population":201741},""" +
        """{"name":"Corte","region":"Corsica","regionFr":"Corse","cc":"FR","lat":42.3063,"lon":9.1499,"population":7000},""" +
        """{"name":"Quiberon","region":"Brittany","cc":"FR","lat":47.4838,"lon":-3.1191,"population":5000}],"attribution":"GeoNames"}"""
    val hits = VigieParser.places(text).first
    assertEquals(listOf("Genève", "Corte", "Quiberon"), hits.map { it.name })
    // The region in French when the site gives it, GeoNames' own name otherwise.
    assertEquals(listOf("Genève", "Corse", "Brittany"), hits.map { it.region })
  }

  @Test
  fun `the place search waits for two letters and uses the site, whatever the API`() = runTest {
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository(baseUrl = "http://127.0.0.1:8080", siteUrl = "https://site.test") { url ->
        asked += url
        fixture("places_quiber.json")
      }
    assertTrue(repo.searchPlaces(" q ").first.isEmpty())
    assertTrue(asked.isEmpty())
    assertEquals(2, repo.searchPlaces("Saint Pierre").first.size)
    assertEquals(
      setOf(
        "https://site.test/data/places.json?q=Saint+Pierre&first=fr",
        "http://127.0.0.1:8080/v1/ski/areas?q=Saint+Pierre&limit=20",
      ),
      asked.toSet(),
    )
  }

  @Test
  fun `the place search asks the site for France first and keeps its order, a capital before the hamlets of its name`() = runTest {
    // The site's answers on 27/12/2026. « Londres »: the capital, a town of Argentina, Saint-Martin-de-Londres, then the hamlets.
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository(baseUrl = "https://example.test") { url ->
        asked += url
        if ("Londres" in url) fixture("places_londres_first_fr.json") else fixture("places_brest_first_fr.json")
      }
    val london = repo.searchPlaces("Londres").first
    assertEquals(listOf("GB", "AR", "FR", "PY", "FR", "FR", "FR", "FR"), london.map { it.country })
    assertEquals("Londres", london[0].name)
    assertEquals(listOf(null, null, null, null, "Puymiclan", "Péguilhan", "Colognac", "Saint-Thois"), london.map { it.commune })
    // « Brest »: Brittany before Belarus, more populated.
    val brest = repo.searchPlaces("Brest").first
    assertEquals(listOf("FR", "BY"), brest.take(2).map { it.country })
    assertTrue(asked.filter { "/data/places.json" in it }.let { l -> l.size == 2 && l.all { it.endsWith("&first=fr") } })
  }

  @Test
  fun `the overview read by a refresh serves the spot choices for a while`() = runTest {
    var now = 0L
    val asked = mutableListOf<String>()
    val repo =
      VigieRepository(baseUrl = "https://example.test", clock = { now }) { url ->
        asked += url
        when {
          "/v1/point" in url -> fixture("point_lorient.json")
          "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
          else -> fixture("activities_plouharnel.json")
        }
      }
    repo.load(LORIENT, SPOTS)
    repo.catalogue()
    assertEquals(1, asked.count { it.endsWith("/v1/activities/overview") })
    now += 11 * 60_000L
    repo.catalogue()
    assertEquals(2, asked.count { it.endsWith("/v1/activities/overview") })
  }

  @Test
  fun `point reads what the home page shows`() {
    val p =
      VigieParser.point(
        """
        {"server_utc": 1795778400, "utc_offset_s": 3600,
         "coordinates": {"lat": 44.84, "lon": -0.58},
         "current": {"temp_c": 9.2, "humidity_pct": 81, "pressure_hpa": 1018.4, "uv_index": 1.2, "aqi_eu": 24},
         "daily": [{"date": "2026-11-27", "tmin": 4.0, "tmax": 12.0, "rain_mm": 1.2, "rain_probability_pct": 60, "wind_max": 24.5}],
         "hourly": [{"time_utc": 1795777200, "temp_c": 9.0, "precipitation_probability_pct": 35, "cloud_cover_pct": 72}],
         "rain_nowcast": {"interval_minutes": 15, "mm_per_step": [0, 0.1, 0, 0],
                          "rate_5m_mm_h": [0, 0, 0, 0.4, 0.4, 0, 0, 0, 0, 0, 0, 0], "start_utc": 1795778100},
         "pressure_history": [{"time_utc": 1795774800, "pressure_hpa": 1017.2}, {"time_utc": 1795764000, "pressure_hpa": 1016.0}],
         "short_term": {"interval_minutes": 15, "steps": [{"time_utc": 1795778100, "wind_gust_kmh": 38.0, "precipitation": "rain"}]},
         "avalanche": {"status": "active", "max_danger_level": 2, "valid_until": "2026-11-28T16:00:00+01:00", "region_name": "Aspe-Ossau"},
         "drought": {"status": "available", "max_level": "alerte", "restrictions_in_force": true},
         "air_quality": {"pollens": {"current": {"grass_grains_m3": 3.5, "status": "ok"},
                                     "daily": [{"date": "2026-11-27", "grass_max_grains_m3": 12.0, "birch_max_grains_m3": 0.5}]}}}
        """
      )
    assertEquals(44.84, p.lat!!, 0.0)
    assertEquals(81.0, p.humidityPct!!, 0.0)
    assertEquals(1018.4, p.pressureHpa!!, 0.0)
    assertEquals(24.0, p.aqiEu!!, 0.0)
    assertEquals(60.0, p.days[0].rainProbabilityPct!!, 0.0)
    assertEquals(24.5, p.days[0].windMaxKmh!!, 0.0)
    assertEquals(35.0, p.hours[0].rainProbabilityPct!!, 0.0)
    assertEquals(72.0, p.hours[0].cloudCoverPct!!, 0.0)
    assertEquals(12, p.rainSoon!!.rate5mMmH!!.size)
    assertEquals(1795778100L, p.rainSoon!!.startUtc)
    assertEquals(listOf(1795764000L, 1795774800L), p.pressureHistory.map { it.timeUtc }) // oldest first
    // The API dates the quarter hour by its end: the app keeps its start.
    assertEquals(ShortStep(1795778100L - 900, 38.0, "rain"), p.shortTerm!!.steps.single())
    assertEquals(Avalanche("active", 2, 1795878000L, "Aspe-Ossau"), p.season.avalanche)
    assertEquals(Drought("available", "alerte", true), p.season.drought)
    assertEquals(mapOf("grass" to 3.5), p.season.pollen!!.now)
    assertEquals(mapOf("grass" to 12.0, "birch" to 0.5), p.season.pollen!!.days.single().peaks)
  }

  @Test
  fun `point reads the direction of the wind and the strongest gust of each day`() {
    val p =
      VigieParser.point(
        """
        {"server_utc": 1795778400, "utc_offset_s": 3600,
         "daily": [{"date": "2026-11-27", "tmin": 4.0, "tmax": 12.0, "wind_max": 24.5, "wind_deg": 225, "gust_max": 61.2},
                   {"date": "2026-11-28", "tmin": 5.0, "tmax": 11.0, "wind_max": 20.0}]}
        """
      )
    assertEquals(225.0, p.days[0].windDeg!!, 0.0)
    assertEquals(61.2, p.days[0].gustMax!!, 0.0)
    assertNull(p.days[1].windDeg)
    assertNull(p.days[1].gustMax)
  }

  @Test
  fun `point keeps the rain of a night only when the API calls it heavy`() {
    val p =
      VigieParser.point(
        """
        {"server_utc": 1795778400, "utc_offset_s": 3600,
         "daily": [{"date": "2026-11-27", "night_rain": {"rain_mm": 11.2, "peak_mm_h": 3.1, "heavy": true}},
                   {"date": "2026-11-28", "night_rain": {"rain_mm": 6.0, "peak_mm_h": 1.2, "heavy": false}},
                   {"date": "2026-11-29"}, {"date": "2026-11-30", "night_rain": null}]}
        """
      )
    assertEquals(listOf(11.2, null, null, null), p.days.map { it.heavyNightMm })
  }

  @Test
  fun `point reads the weather code of each hour and the passes of the moon`() {
    val p =
      VigieParser.point(
        """
        {"server_utc": 1795778400, "utc_offset_s": 3600,
         "code_hourly": {"start_utc": 1795777200, "interval_minutes": 60, "code": [61, null, 95]},
         "moon": {"illuminated": 0.4, "waxing": true,
                  "passes": [{"rise_utc": 1795750000, "transit_utc": 1795772000, "set_utc": 1795800000, "altitude_deg": 16.2, "illuminated": 0.41, "waxing": true, "bright_limb_deg": 250.5},
                             {"rise_utc": null, "transit_utc": 1795860000, "set_utc": 1795890000, "illuminated": 1.2},
                             {"rise_utc": 1795900000, "set_utc": 1795950000, "illuminated": 0.5}]}}
        """
      )
    assertEquals(CodeHourly(1795777200L, 60, listOf(61, null, 95)), p.codeHourly)
    assertEquals(2, p.moonPasses.size) // a pass without its transit is left out
    assertEquals(MoonPass(1795750000L, 1795772000L, 1795800000L, 0.41, true, 250.5, 16.2), p.moonPasses[0])
    assertNull(p.moonPasses[1].altitudeDeg) // an answer without its height
    assertNull(p.moonPasses[1].riseUtc)
    assertEquals(1.0, p.moonPasses[1].illuminated, 0.0) // kept between 0 and 1
    assertNull(p.moonPasses[1].waxing)
    val old = VigieParser.point("""{"server_utc": 10}""")
    assertNull(old.codeHourly)
    assertTrue(old.moonPasses.isEmpty())
  }

  @Test
  fun `point reads what the Details page shows`() {
    val p =
      VigieParser.point(
        """
        {"server_utc": 1795778400, "weather_attribution": "Source: Météo-France | Air quality: Copernicus",
         "rain_nowcast": {"interval_minutes": 15, "mm_per_step": [0, 0, 0, 0], "attribution": "Source: Météo-France, PIAF"},
         "short_term": {"interval_minutes": 15, "steps": [], "hail": {"level": "small_hail", "max_kg_m2": 0.4},
                        "visibility": {"level": "reduced", "min_m": 800}, "attribution": "Source: Météo-France, AROME-PI"},
         "probabilities": {"short_range": {"members": 35, "window_hours": 3,
                                           "windows": [{"to_utc": 1795780800, "rain_1mm_pct": 20, "gust_30kt_pct": 5, "storm_pct": 0},
                                                       {"rain_1mm_pct": 40}]},
                           "attribution": "Source: Météo-France, PE-AROME"}}
        """
      )
    assertEquals("Source: Météo-France, PIAF", p.rainSoon!!.attribution)
    // Without `horizon_minutes` (an older API) the steps cover the hour.
    assertEquals(60, p.rainSoon.horizonMinutes)
    assertFalse(p.rainSoon.halfHour)
    assertEquals("small_hail", p.shortTerm!!.hailLevel)
    assertEquals("reduced", p.shortTerm.visibilityLevel)
    assertEquals("Source: Météo-France, AROME-PI", p.shortTerm.attribution)
    val pr = p.probabilities!!
    assertEquals(35, pr.members)
    assertEquals(3, pr.windowHours)
    assertEquals("Source: Météo-France, PE-AROME", pr.attribution)
    // A window without its end is left out; a chance the API does not give is absent.
    assertEquals(listOf(ChanceWindow(1795780800L, mapOf("rain_1mm_pct" to 20.0, "gust_30kt_pct" to 5.0, "storm_pct" to 0.0))), pr.windows)
    assertEquals("Source: Météo-France | Air quality: Copernicus", p.weatherAttribution)
    assertNull(VigieParser.point("""{"server_utc": 10}""").probabilities)
  }

  @Test
  fun `point reads the rain and the sky of each hour up to the days, the storms and the rain of each quarter hour`() {
    val p =
      VigieParser.point(
        """
        {"server_utc": 1796126400,
         "hourly": [{"time_utc": 1796126400, "temp_c": 9, "cloud_low_pct": 80, "cloud_mid_pct": 20, "cloud_high_pct": null, "shortwave_wm2": 112}],
         "short_term": {"interval_minutes": 15, "steps": [{"time_utc": 1796126400, "wind_gust_kmh": 40, "precipitation": "rain", "rain_mm": 0.3},
                                                          {"time_utc": 1796127300, "precipitation": "none"}]},
         "rain_hourly": {"start_utc": 1796126400, "interval_minutes": 60, "mm_per_step": [0.4, 0, null]},
         "sky_hourly": {"start_utc": 1796126400, "cloud_low_pct": [80, null], "cloud_mid_pct": [20, 0], "cloud_high_pct": [0, 0],
                        "shortwave_wm2": [112, 0]},
         "storms": {"run_utc": 1796115600, "hours": [{"to_utc": 1796130000, "lightning_per_100km2": 1.4, "level": "likely"},
                                                     {"to_utc": 1796133600, "level": "none"}]}}
        """
      )
    val h = p.hours.single()
    assertEquals(80.0, h.cloudLowPct!!, 0.0)
    assertEquals(20.0, h.cloudMidPct!!, 0.0)
    assertNull(h.cloudHighPct)
    assertEquals(112.0, h.shortwaveWm2!!, 0.0)
    assertEquals(0.3, p.shortTerm!!.steps[0].rainMm!!, 0.0)
    assertNull(p.shortTerm.steps[1].rainMm)
    // An hour no source gives stays unknown, never dry.
    assertEquals(RainHourly(1796126400L, 60, listOf(0.4, 0.0, null)), p.rainHourly)
    val sky = p.skyHourly!!
    assertEquals(60, sky.intervalMinutes)
    assertEquals(listOf(80.0, null), sky.cloudLowPct)
    assertEquals(listOf(112.0, 0.0), sky.shortwaveWm2)
    // An hour without its number of strikes is left out.
    assertEquals(listOf(StormHour(1796130000L, 1.4, "likely")), p.storms)
    val bare = VigieParser.point("""{"server_utc": 10}""")
    assertNull(bare.rainHourly)
    assertNull(bare.skyHourly)
    assertNull(bare.storms)
  }

  @Test
  fun `a day reads its hours of sunshine, absent when the API does not give them`() {
    val p =
      VigieParser.point(
        """{"server_utc": 10, "daily": [{"date": "2026-11-27", "tmin": 4, "tmax": 13, "sunshine_h": 7.8, "snowfall_cm": 0},
                                         {"date": "2026-11-28", "tmin": 5, "tmax": 12}]}"""
      )
    assertEquals(7.8, p.days[0].sunshineH!!, 0.0)
    assertNull(p.days[1].sunshineH)
  }

  @Test
  fun `the radar's rain now is read, and an older API says nothing of it`() {
    val p =
      VigieParser.point(
        """{"server_utc": 10, "rain_nowcast": {"mm_per_step": [0, 0, 0, 0], "wet_now": true, "wet_now_source": "radar",
            "radar_utc": 5, "radar_mm_h": 1.8, "radar_near_mm_h": 2.1}}"""
      )
    assertEquals(true, p.rainSoon!!.wetNow)
    assertEquals(1.8, p.rainSoon!!.radarMmH!!, 0.0)
    assertEquals("radar", p.rainSoon!!.wetNowSource)
    assertEquals(5L, p.rainSoon!!.radarUtc)
    assertEquals(2.1, p.rainSoon!!.radarNearMmH!!, 0.0)
    assertEquals(true, p.rainSoon!!.measuredNow(10))
    assertNull(p.rainSoon!!.measuredNow(5 + 1201))
    val old = VigieParser.point("""{"server_utc": 10, "rain_nowcast": {"mm_per_step": [0, 0, 0, 0]}}""")
    assertNull(old.rainSoon!!.wetNow)
    assertNull(old.rainSoon!!.radarMmH)
  }

  @Test
  fun `a rate without a number leaves the 5-minute rates out, the steps stay`() {
    val p = VigieParser.point("""{"server_utc": 10, "rain_nowcast": {"mm_per_step": [0, 0, 0, 0], "rate_5m_mm_h": [0, null, 0]}}""")
    assertNull(p.rainSoon!!.rate5mMmH)
    assertEquals(4, p.rainSoon!!.mmPerStep.size)
    // Martinique, Guadeloupe (ADR 0050 of the API): two quarter hours, six rates, the next half hour only.
    val half =
      VigieParser.point(
        """{"server_utc": 10, "rain_nowcast": {"interval_minutes": 15, "horizon_minutes": 30, "mm_per_step": [0, 0.1],
            "rate_5m_mm_h": [0, 0, 0, 0.5, 0.5, 0.6]}}"""
      )
    assertEquals(30, half.rainSoon!!.horizonMinutes)
    assertTrue(half.rainSoon.halfHour)
    assertEquals(6, half.rainSoon.rate5mMmH!!.size)
    // A nonsense horizon is the hour.
    assertEquals(60, VigieParser.point("""{"server_utc": 10, "rain_nowcast": {"horizon_minutes": 0, "mm_per_step": [0, 0, 0, 0]}}""").rainSoon!!.horizonMinutes)
    assertNull(p.rainSoon!!.startUtc)
    assertNull(p.shortTerm)
    assertEquals(SeasonData(), p.season)
  }

  @Test
  fun `ISO dates read with their zone, without java time`() {
    assertEquals(1795737600L, VigieParser.isoSeconds("2026-11-27T00:00:00Z"))
    assertEquals(1795885200L, VigieParser.isoSeconds("2026-11-28T18:00:00+01:00"))
    assertEquals(1795782600L, VigieParser.isoSeconds("2026-11-27T12:30"))
    assertEquals(1795746600L, VigieParser.isoSeconds("2026-11-27T00:00:00.123-0230"))
    assertNull(VigieParser.isoSeconds("27/11/2026"))
  }

  @Test
  fun `vigilances language selection handles uppercase I codes under Turkish locale`() {
    val previous = Locale.getDefault()
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"))
      val json =
        """{"countries":["IT"],"coverage":[],"vigilances":[{"id":"v1","level":"YELLOW","phenomenon":"rain","texts":[
          {"language":"IT","headline":"Allerta IT"},
          {"language":"IE","headline":"Warning IE"},
          {"language":"FR","headline":"Alerte FR"}
        ]}]}"""
      assertEquals("Alerte FR", VigieParser.vigilances(json).items.single().headline)
    } finally {
      Locale.setDefault(previous)
    }
  }

  @Test
  fun `point parses hazards_coverage, sources counts, and null or elevated local_alert_level`() {
    val complete =
      VigieParser.point(
        """{"server_utc":10,"local_alert_level":"GREEN","hazards_coverage":"complete","hazards_sources_ok":9,"hazards_sources_total":9}""",
      )
    assertEquals("GREEN", complete.alertLevel)
    assertEquals("complete", complete.hazardsCoverage)
    assertEquals(9, complete.hazardsSourcesOk)
    assertEquals(9, complete.hazardsSourcesTotal)

    val partial =
      VigieParser.point(
        """{"server_utc":10,"local_alert_level":"ORANGE","hazards_coverage":"partial","hazards_sources_ok":7,"hazards_sources_total":9}""",
      )
    assertEquals("ORANGE", partial.alertLevel)
    assertEquals("partial", partial.hazardsCoverage)
    assertEquals(7, partial.hazardsSourcesOk)
    assertEquals(9, partial.hazardsSourcesTotal)

    val unavailable =
      VigieParser.point(
        """{"server_utc":10,"local_alert_level":null,"hazards_coverage":"unavailable","hazards_sources_ok":0,"hazards_sources_total":9}""",
      )
    assertNull(unavailable.alertLevel)
    assertEquals("unavailable", unavailable.hazardsCoverage)
    assertEquals(0, unavailable.hazardsSourcesOk)
    assertEquals(9, unavailable.hazardsSourcesTotal)

    // Negative counts are clamped to null rather than leaking invalid values.
    val invalid =
      VigieParser.point(
        """{"server_utc":10,"hazards_coverage":null,"hazards_sources_ok":-1,"hazards_sources_total":-3}""",
      )
    assertNull(invalid.hazardsCoverage)
    assertNull(invalid.hazardsSourcesOk)
    assertNull(invalid.hazardsSourcesTotal)
  }

  @Test
  fun `overview and cutOverview reject malformed JSON shapes instead of treating them as empty spots`() {
    val badBodies = listOf("{}", "[]", "null", """{"error":"upstream"}""", """{"stale":false,"spots":"oops"}""", """{"spots":null}""")
    for (body in badBodies) {
      assertTrue("overview should reject $body", runCatching { VigieParser.overview(body, SPOTS) }.isFailure)
      assertTrue("cutOverview should reject $body", runCatching { VigieParser.cutOverview(body, SPOTS) }.isFailure)
      assertTrue("catalogue should reject $body", runCatching { VigieParser.catalogue(body) }.isFailure)
    }
  }

  private companion object {
    val LORIENT = Place("Lorient", 47.75, -3.37)
    val SPOTS = listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou", "portivy-plage-de-l-isthme", "beuzec-plage-de-la-torche")
  }

  @Test
  fun `temp_hourly reads the temperature of each hour, absent on an older answer`() {
    // A trimmed real answer (Paris, 2026-12-11): 336 hours from the one under way.
    val p = VigieParser.point(fixture("point_paris_temp_hourly.json"))
    val t = p.tempHourly!!
    assertEquals(1796972400L, t.startUtc)
    assertEquals(60, t.intervalMinutes)
    assertEquals(336, t.tempC.size)
    assertEquals(listOf(10.2, 9.5, 9.5, 9.6), t.tempC.take(4))
    // An hour no source gives stays unknown, never 0; a block without a start is left out.
    val q = VigieParser.point("""{"server_utc": 10, "temp_hourly": {"start_utc": 3600, "interval_minutes": 60, "temp_c": [1.5, null, -2]}}""")
    assertEquals(TempHourly(3600L, 60, listOf(1.5, null, -2.0)), q.tempHourly)
    assertNull(VigieParser.point("""{"server_utc": 10, "temp_hourly": {"temp_c": [1]}}""").tempHourly)
    assertNull(VigieParser.point("""{"server_utc": 10}""").tempHourly)
  }
}

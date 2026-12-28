package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.notify.AccountServer
import fr.auxfilsdesidees.vigie.notify.AccountSession
import fr.auxfilsdesidees.vigie.notify.Answer
import fr.auxfilsdesidees.vigie.notify.BellServer
import fr.auxfilsdesidees.vigie.notify.BellState
import fr.auxfilsdesidees.vigie.notify.BellSync
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RouteRepositoryTest {
  private class MemoryPrefs : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  @Test
  fun `plan and weather via MockWebServer and bike never falls back on 422`() = runTest {
    val server = MockWebServer()
    server.start()
    try {
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """{"distanceM":12000,"nominalDurationS":900,"engine":"ign:car","profile":"car","canSave":true,"attribution":"IGN BD TOPO","points":[{"lat":48.85,"lon":2.35,"eleM":35.0,"distM":0.0,"offsetS":0},{"lat":48.90,"lon":2.40,"eleM":40.0,"distM":12000.0,"offsetS":900}],"samples":[{"index":0,"lat":48.85,"lon":2.35,"eleM":35.0,"distM":0.0,"offsetS":0,"cell005":"48.85,2.35","cell001":"48.85,2.35"},{"index":1,"lat":48.90,"lon":2.40,"eleM":40.0,"distM":12000.0,"offsetS":900,"cell005":"48.90,2.40","cell001":"48.90,2.40"}]}"""
          )
      )
      server.enqueue(
        MockResponse()
          .setResponseCode(200)
          .setBody(
            """{"samples":[{"index":0,"timeUtc":1800000000,"tempC":12.0,"rainMmH":0.0,"rainSource":"piaf","precipProbPct":null,"gustKmh":22.0,"gustSource":"arome_pi","hailKgM2":0.0,"warnings":[],"risk":"calm"},{"index":1,"timeUtc":1800000900,"tempC":11.5,"rainMmH":1.4,"rainSource":"piaf","precipProbPct":null,"gustKmh":38.0,"gustSource":"arome_pi","hailKgM2":0.0,"warnings":[],"risk":"moderate"}],"warnings":[],"attribution":"Météo-France","disclaimer":"Calculated by Vigie"}"""
          )
      )
      server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error":"bike_routing_unavailable"}"""))

      val repo = RouteRepository(server.url("/").toString())
      val wps = listOf(RouteWaypoint(48.85, 2.35, "Paris"), RouteWaypoint(48.90, 2.40, "Bobigny"))
      val plan = repo.plan(wps, RouteProfile.CAR)
      assertEquals(12000, plan.distanceM)
      assertEquals(RouteProfile.CAR, plan.profile)

      val weather = repo.weather(plan.samples, 1_800_000_000L, RouteProfile.CAR)
      assertEquals(2, weather.samples.size)
      assertEquals(RouteRiskLevel.MODERATE, weather.samples[1].risk)

      try {
        repo.plan(wps, RouteProfile.BIKE)
        fail("bike routing unavailable must throw 422 without falling back to car/foot")
      } catch (err: RouteApiException) {
        assertEquals(422, err.status)
        assertEquals("bike_routing_unavailable", err.code)
      }
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `BellSync provisions anonymous device_secret and does not DELETE device while saved routes exist`() = runTest {
    val prefs = MemoryPrefs()
    val calls = mutableListOf<String>()
    var hasRoutes = true
    val server =
      BellServer("https://vigie.test") { method, url, _, body ->
        calls += "$method ${url.removePrefix("https://vigie.test")}"
        when {
          method == "POST" && url.endsWith("/account/app/device") -> {
            assertTrue(body?.contains("\"places\":[]") == true)
            Answer(201, """{"secret":"anon-secret-1"}""")
          }
          method == "PUT" && url.endsWith("/account/app/device") -> Answer(200, """{"ok":true}""")
          method == "DELETE" && url.endsWith("/account/app/device") -> Answer(200, """{"ok":true}""")
          else -> Answer(404, "{}")
        }
      }

    val sync = BellSync(prefs, server, hasSavedRoutes = { hasRoutes }) { "fcm-tok-1" }
    val secret = sync.ensureSecret("Europe/Paris")
    assertEquals("anon-secret-1", secret)
    assertEquals(listOf("POST /account/app/device"), calls)

    // Syncing empty places/alerts MUST NOT call DELETE while saved routes exist.
    val state = sync.sync(Choices.EMPTY, "Europe/Paris")
    assertEquals(BellState.Off, state)
    assertFalse(calls.any { it.startsWith("DELETE") })
    assertEquals("anon-secret-1", sync.secret)

    // Once saved routes are deleted, sync(Choices.EMPTY) can forget the device.
    hasRoutes = false
    sync.sync(Choices.EMPTY, "Europe/Paris")
    assertTrue(calls.last().startsWith("DELETE"))
    assertNull(sync.secret)
  }

  @Test
  fun `AccountSession merges anonymous device routes on sign-in and RouteStore caches & detects pre-departure`() = runTest {
    val prefs = MemoryPrefs()
    val server =
      AccountServer("https://vigie.test") { method, url, secret, body ->
        when {
          method == "POST" && url.endsWith("/auth/google") ->
            Answer(
              200,
              """{"token":"sess-1","created":false,"account":{"name":"Axel","quietHours":false,"zones":[],"subscription":{"plan":"member","enforced":false,"limits":{"routes":5},"modules":["route_alerts"]},"passkeysCount":0,"places":[]}}""",
            )
          method == "PUT" && url.endsWith("/account") -> Answer(200, """{"ok":true}""")
          method == "POST" && url.endsWith("/routes") && secret == "sess-1" -> {
            assertTrue(body?.contains("anon-secret-1") == true)
            Answer(
              200,
              """{"routes":[{"id":"r-1","name":"Maison → Travail","profile":"car","waypoints":[{"lat":48.85,"lon":2.35},{"lat":48.90,"lon":2.40}],"geomCoords":[[2.35,48.85],[2.40,48.90]],"distanceM":8000,"nominalDurationS":900,"samples":[{"index":0,"lat":48.85,"lon":2.35,"distM":0.0,"offsetS":0,"cell005":"48.85,2.35","cell001":"48.85,2.35"},{"index":1,"lat":48.90,"lon":2.40,"distM":8000.0,"offsetS":900,"cell005":"48.90,2.40","cell001":"48.90,2.40"}],"schedules":[{"id":"s-1","direction":"outbound","enabled":true,"weekdays":[1,2,3,4,5],"departureLocalTime":"08:00:00","timeZone":"UTC","leadMinutes":45}]}]}""",
            )
          }
          else -> Answer(404, "{}")
        }
      }
    val session = AccountSession(prefs, server)
    val (signedIn, _) = session.signInWithGoogle("id", "nonce")
    assertEquals(5, signedIn.account?.subscription?.routesLimit)
    assertEquals(listOf("route_alerts"), signedIn.account?.subscription?.modules)

    val merged = session.mergeDeviceRoutes("anon-secret-1")
    assertNotNull(merged)
    assertEquals(1, merged!!.size)

    val storePrefs = MemoryPrefs()
    val store = RouteStore(storePrefs)
    store.replaceAll(merged)
    // Verify persistence across new RouteStore instance
    val reloaded = RouteStore(storePrefs)
    assertEquals("Maison → Travail", reloaded.findById("r-1")?.name)
    // 2026-12-07 is a Monday (ISO weekday 1); 07:30 UTC is within [07:15, 08:00] for 08:00 UTC departure!
    val active = reloaded.activePreDeparture(1_796_628_600L) // 2026-12-07T07:30:00Z
    assertNotNull(active)
    assertEquals("r-1", active!!.first.id)
  }

  @Test
  fun `routes CRUD aligns with M3 endpoints and DTO shapes`() = runTest {
    val calls = mutableListOf<Triple<String, String, String?>>()
    val sampleRouteJson =
      """{"id":"r-2","name":"Velo","profile":"bike","waypoints":[{"lat":48.85,"lon":2.35},{"lat":48.87,"lon":2.38}],"geomCoords":[[2.35,48.85],[2.38,48.87]],"distanceM":4200,"nominalDurationS":900,"samples":[{"index":0,"lat":48.85,"lon":2.35,"distM":0.0,"offsetS":0,"cell005":"48.85,2.35","cell001":"48.85,2.35"},{"index":1,"lat":48.87,"lon":2.38,"distM":4200.0,"offsetS":900,"cell005":"48.85,2.40","cell001":"48.87,2.38"}],"isPrivate":true,"schedules":[{"id":"sc-1","routeId":"r-2","direction":"outbound","enabled":true,"weekdays":[1,2,3,4,5],"skipFrHolidays":false,"departureLocalTime":"08:15:00","timeZone":"Europe/Paris","leadMinutes":45,"rainEnabled":true,"gustThresholdKmh":40,"hailEnabled":true,"vigilanceMinLevel":"YELLOW","suggestWindow30m":true,"allowDuringQuietHours":false}]}"""
    val repo =
      RouteRepository("https://vigie.test") { method, url, secret, body ->
        assertEquals("tok-1", secret)
        calls += Triple(method, url.removePrefix("https://vigie.test"), body)
        when {
          method == "POST" && body?.contains("\"upsertSchedule\"") == true ->
            Answer(200, """{"schedule":{},"routes":[$sampleRouteJson]}""")
          method == "POST" ->
            Answer(201, """{"route":$sampleRouteJson,"routes":[$sampleRouteJson],"maxRoutes":20,"enforced":false}""")
          method == "PUT" ->
            Answer(200, """{"route":$sampleRouteJson,"routes":[$sampleRouteJson]}""")
          method == "DELETE" ->
            Answer(200, """{"routes":[]}""")
          else -> Answer(404, "{}")
        }
      }

    val plan =
      RoutePlan(
        distanceM = 4200,
        nominalDurationS = 900,
        points = listOf(RoutePoint3D(48.85, 2.35, 35.0, 0.0, 0), RoutePoint3D(48.87, 2.38, 42.0, 4200.0, 900)),
        samples = listOf(
          RouteSample(0, 48.85, 2.35, 35.0, 0.0, 0, "48.85,2.35", "48.85,2.35"),
          RouteSample(1, 48.87, 2.38, 42.0, 4200.0, 900, "48.85,2.40", "48.87,2.38"),
        ),
        engine = "brouter",
        profile = RouteProfile.BIKE,
        canSave = true,
        attribution = "BRouter",
      )
    val created = repo.createRoute("tok-1", "Velo", plan, listOf(RouteWaypoint(48.85, 2.35), RouteWaypoint(48.87, 2.38)))!!
    assertEquals("r-2", created.id)
    assertEquals(2, created.geometry.size)
    assertTrue(calls[0].third!!.contains("\"points\""))

    val schedUpdated = repo.upsertSchedule("tok-1", "r-2", RouteSchedule(direction = RouteDirection.OUTBOUND, departureLocalTime = "08:15"))!!
    assertEquals("08:15:00", schedUpdated.schedules.single().departureLocalTime)
    assertEquals("POST", calls[1].first)
    assertTrue(calls[1].third!!.contains("\"upsertSchedule\""))

    repo.updateRoute("tok-1", "r-2", "Velo matin")
    assertEquals("PUT", calls[2].first)
    assertTrue(calls[2].third!!.contains("\"id\":\"r-2\""))

    val remaining = repo.deleteRoute("tok-1", "r-2", RouteDirection.OUTBOUND)!!
    assertTrue(remaining.isEmpty())
    assertEquals("DELETE", calls[3].first)
    assertTrue(calls[3].third!!.contains("\"id\":\"r-2\""))
    assertTrue(calls[3].third!!.contains("\"direction\":\"outbound\""))
  }

  @Test
  fun `snapToGrid drops trailing zeros like JS and parseWeatherResponse reads verbatim server schema`() = runTest {
    assertEquals("48.8,2.3", RouteMath.snapToGrid(48.801, 2.301, 0.05))
    assertEquals("48,2", RouteMath.snapToGrid(48.0, 2.0, 0.05))
    assertEquals("48.85,2.35", RouteMath.snapToGrid(48.849, 2.351, 0.05))
    assertEquals("48.8,2.3", RouteMath.normalizeCellKey("48.80, 2.30"))

    val server = MockWebServer()
    server.start()
    try {
      val verbatimWeatherJson =
        """
        {
          "samples": [
            {
              "index": 0,
              "t": 1800000000,
              "tempC": 13.4,
              "rainMmH": 0.6,
              "rainSource": "piaf",
              "precipProbPct": null,
              "gustKmh": 32.0,
              "gustSource": "arome_pi",
              "hailKgM2": 0.0,
              "elevationCorrectedM": null,
              "warnings": [],
              "risk": "moderate"
            }
          ],
          "warnings": [
            {
              "id": "mf-75-wind",
              "apiId": "w-1",
              "cc": "FR",
              "source": "meteofrance",
              "level": "YELLOW",
              "phenomenon": "wind",
              "area": "Paris",
              "sent": 1799990000,
              "onset": 1799999000,
              "expires": 1800010000,
              "ends": 1800007200,
              "shape": null,
              "texts": [
                { "language": "en", "event": "Strong wind", "headline": "Yellow wind warning" },
                { "language": "fr", "event": "Vent violent", "headline": "Vigilance jaune vent" }
              ]
            }
          ],
          "cellSeries": {
            "points": {
              "48.80,2.30": {
                "lat": 48.8,
                "lon": 2.3,
                "utcOffsetS": 3600,
                "provider": "meteofrance",
                "current": null,
                "rain": null,
                "daily": [],
                "hourly": [
                  { "t": 1800000000, "tempC": 13.4, "feelsLikeC": 12.0, "precipMm": 0.4, "precipProbPct": null, "windKmh": 18.0, "windGustKmh": 30.0, "windDeg": 240, "cloudCoverPct": 70, "weatherCode": 61, "isDay": true }
                ]
              }
            },
            "rainSoon": {
              "48.80,2.30": {
                "status": "ok",
                "source": "meteofrance_piaf",
                "horizonMinutes": 60,
                "wetNow": true,
                "rainStartsUtc": 1800000000,
                "rainEndsUtc": 1800001800,
                "maxMmH": 1.8,
                "startUtc": 1800000000,
                "intervalMinutes": 5,
                "rate5mMmH": [0.6, 1.2, 1.8]
              }
            },
            "gustHailSoon": {
              "48.80,2.30": {
                "status": "ok",
                "source": "meteofrance_shortterm",
                "runUtc": 1799996400,
                "stepEndUtc": [1800000900],
                "gustKmh": [32.0],
                "hailKgM2": [0.0],
                "rainMm": [0.15],
                "hailUnreadUntilUtc": 1800021600
              }
            }
          },
          "hailSmallKgM2": 9,
          "attributions": ["Météo-France", "Open-Meteo"],
          "disclaimer": "Calculated by Vigie — does not replace official warnings."
        }
        """.trimIndent()

      server.enqueue(MockResponse().setResponseCode(200).setBody(verbatimWeatherJson))
      val repo = RouteRepository(server.url("/").toString())
      val sample = RouteSample(0, 48.801, 2.301, null, 0.0, 0, "48.8,2.3", "48.8,2.3")
      val weather = repo.weather(listOf(sample), 1_800_000_000L, RouteProfile.BIKE)

      assertEquals(1, weather.samples.size)
      assertEquals(1_800_000_000L, weather.samples[0].timeUtc)
      assertEquals("Météo-France · Open-Meteo", weather.attribution)
      assertEquals(9.0, weather.hailSmallKgM2, 1e-6)
      assertEquals(1, weather.warnings.size)
      assertEquals("meteofrance", weather.warnings[0].issuer)
      assertEquals(1_799_999_000L, weather.warnings[0].onsetUtc)
      assertEquals(1_800_007_200L, weather.warnings[0].endUtc)
      assertEquals("Vent violent", weather.warnings[0].event)
      assertEquals("Vigilance jaune vent", weather.warnings[0].headline)

      assertNotNull(weather.rainSoonByCell["48.8,2.3"])
      assertEquals(listOf(0.6, 1.2, 1.8), weather.rainSoonByCell["48.8,2.3"]!!.rate5mMmH)
      assertEquals("meteofrance_piaf", weather.rainSoonByCell["48.8,2.3"]!!.source)
      assertNotNull(weather.gustHailSoonByCell["48.8,2.3"])
      assertEquals(listOf(32.0), weather.gustHailSoonByCell["48.8,2.3"]!!.gustKmh)
      assertEquals(1_800_021_600L, weather.gustHailSoonByCell["48.8,2.3"]!!.hailUnreadUntilUtc)
      val hourly = weather.hourlyByCell["48.8,2.3"]
      assertNotNull(hourly)
      assertEquals(1, hourly!!.size)
      assertEquals(13.4, hourly[0].tempC!!, 1e-6)
      assertEquals(0.4, hourly[0].precipMm!!, 1e-6)
      assertEquals(30.0, hourly[0].windGustKmh!!, 1e-6)
    } finally {
      server.shutdown()
    }
  }
}

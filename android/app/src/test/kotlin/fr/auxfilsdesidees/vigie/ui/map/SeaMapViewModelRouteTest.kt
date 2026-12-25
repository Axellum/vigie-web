package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.GoogleMapsResolver
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.RouteApiException
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RoutePoint3D
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.RouteWarning
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.notify.Answer
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SeaMapViewModelRouteTest {
  private val testDispatcher = UnconfinedTestDispatcher()

  private class MemoryPrefs : KeyValue {
    private val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `calculateRoute persists resolved Here coordinates and saveCurrentRoute sends real coords`() = runTest {
    var savedBody: String? = null
    val repo =
      RouteRepository("https://vigie.test") { method, url, _, body ->
        when {
          method == "POST" && url.endsWith("/api/route/plan") ->
            Answer(
              200,
              """{"distanceM":5000,"nominalDurationS":600,"engine":"ign:car","profile":"car","canSave":true,"attribution":"IGN","points":[{"lat":48.85,"lon":2.35,"distM":0.0,"offsetS":0},{"lat":48.88,"lon":2.39,"distM":5000.0,"offsetS":600}],"samples":[{"index":0,"lat":48.85,"lon":2.35,"distM":0.0,"offsetS":0,"cell005":"48.85,2.35","cell001":"48.85,2.35"},{"index":1,"lat":48.88,"lon":2.39,"distM":5000.0,"offsetS":600,"cell005":"48.9,2.4","cell001":"48.88,2.39"}]}""",
            )
          method == "POST" && url.endsWith("/api/route/weather") ->
            Answer(
              200,
              """{"samples":[{"index":0,"t":1800000000,"tempC":12.0,"rainMmH":0.0,"rainSource":"piaf","gustKmh":20.0,"gustSource":"arome_pi","warnings":[],"risk":"calm"},{"index":1,"t":1800000600,"tempC":12.0,"rainMmH":0.0,"rainSource":"piaf","gustKmh":20.0,"gustSource":"arome_pi","warnings":[],"risk":"calm"}],"warnings":[],"attributions":["Météo-France"]}""",
            )
          method == "POST" && url.endsWith("/account/app/routes") -> {
            savedBody = body
            Answer(
              201,
              """{"route":{"id":"r-1","name":"Home Work","profile":"car","waypoints":[{"lat":48.85,"lon":2.35},{"lat":48.88,"lon":2.39}],"distanceM":5000,"nominalDurationS":600,"samples":[],"geomCoords":[[2.35,48.85],[2.39,48.88]],"schedules":[]},"routes":[]}""",
            )
          }
          else -> Answer(404, "{}")
        }
      }

    val store = RouteStore(MemoryPrefs())
    val vm =
      SeaMapViewModel(
        reader = SeaMapReader("https://api.test", "https://vigie.test") { "{}" },
        searchPlaces = { emptyList() },
        clock = { 1_800_000_000_000L },
        work = testDispatcher,
        routeRepository = repo,
        mapsResolver = GoogleMapsResolver.forTest(),
        routeStore = store,
      )

    vm.setWaypoint(0, RouteWaypoint(0.0, 0.0, label = null, isHere = true))
    vm.setWaypoint(1, RouteWaypoint(48.88, 2.39, label = "Work", isHere = false))
    vm.calculateRoute(hereCoords = 48.85 to 2.35)
    advanceUntilIdle()

    val wp0 = vm.route.value.waypoints[0]
    assertTrue(wp0.isHere)
    assertEquals(48.85, wp0.lat, 1e-6)
    assertEquals(2.35, wp0.lon, 1e-6)

    val savedResult = vm.saveCurrentRoute(name = "Home Work", schedule = null, bearerSecret = "tok-1")
    assertTrue(savedResult.isSuccess)
    assertNotNull(savedBody)
    assertTrue(savedBody!!.contains("48.85"))
    assertTrue(!savedBody!!.contains("\"lat\":0.0,\"lon\":0.0"))
  }

  @Test
  fun `a route refused for a secret the server forgot is saved with the renewed one`() = runTest {
    val secrets = mutableListOf<String?>()
    val repo =
      RouteRepository("https://vigie.test") { method, url, secret, _ ->
        when {
          method == "POST" && url.endsWith("/api/route/plan") ->
            Answer(
              200,
              """{"distanceM":5000,"nominalDurationS":600,"engine":"ign:car","profile":"car","canSave":true,"attribution":"IGN","points":[{"lat":48.85,"lon":2.35,"distM":0.0,"offsetS":0},{"lat":48.88,"lon":2.39,"distM":5000.0,"offsetS":600}],"samples":[{"index":0,"lat":48.85,"lon":2.35,"distM":0.0,"offsetS":0,"cell005":"48.85,2.35","cell001":"48.85,2.35"},{"index":1,"lat":48.88,"lon":2.39,"distM":5000.0,"offsetS":600,"cell005":"48.9,2.4","cell001":"48.88,2.39"}]}""",
            )
          method == "POST" && url.endsWith("/api/route/weather") ->
            Answer(
              200,
              """{"samples":[{"index":0,"t":1800000000,"tempC":12.0,"rainMmH":0.0,"rainSource":"piaf","gustKmh":20.0,"gustSource":"arome_pi","warnings":[],"risk":"calm"},{"index":1,"t":1800000600,"tempC":12.0,"rainMmH":0.0,"rainSource":"piaf","gustKmh":20.0,"gustSource":"arome_pi","warnings":[],"risk":"calm"}],"warnings":[],"attributions":["Météo-France"]}""",
            )
          method == "POST" && url.endsWith("/account/app/routes") -> {
            secrets += secret
            if (secret != "new") Answer(401, """{"error":"unauthorized"}""")
            else Answer(
              201,
              """{"route":{"id":"r-1","name":"Home Work","profile":"car","waypoints":[{"lat":48.85,"lon":2.35},{"lat":48.88,"lon":2.39}],"distanceM":5000,"nominalDurationS":600,"samples":[],"geomCoords":[[2.35,48.85],[2.39,48.88]],"schedules":[]},"routes":[]}""",
            )
          }
          else -> Answer(404, "{}")
        }
      }

    val store = RouteStore(MemoryPrefs())
    val vm =
      SeaMapViewModel(
        reader = SeaMapReader("https://api.test", "https://vigie.test") { "{}" },
        searchPlaces = { emptyList() },
        clock = { 1_800_000_000_000L },
        work = testDispatcher,
        routeRepository = repo,
        mapsResolver = GoogleMapsResolver.forTest(),
        routeStore = store,
      )

    vm.setWaypoint(0, RouteWaypoint(48.85, 2.35, label = "Home"))
    vm.setWaypoint(1, RouteWaypoint(48.88, 2.39, label = "Work"))
    vm.calculateRoute()
    advanceUntilIdle()

    // Nothing to renew (a session of the account): the refusal is given, and the window can be used again.
    val refused = vm.saveCurrentRoute("Home Work", null, "old")
    assertEquals(401, (refused.exceptionOrNull() as RouteApiException).status)
    assertFalse(vm.route.value.savingRoute)
    assertFalse(store.hasRoutes())

    val saved = vm.saveCurrentRoute("Home Work", null, "old") { "new" }
    assertTrue(saved.isSuccess)
    assertEquals(listOf<String?>("old", "old", "new"), secrets)
    assertTrue(store.hasRoutes())
    assertFalse(vm.route.value.savingRoute)
  }

  @Test
  fun `the name proposed for a route has the towns without their regions`() {
    assertEquals("Gap", RouteFormat.townOf("Gap (Provence-Alpes-Côte d'Azur)"))
    assertEquals("12 rue de la Gare, Gap", RouteFormat.townOf("12 rue de la Gare, Gap"))
  }

  @Test
  fun `each reason a route is not saved has its own words`() {
    assertEquals(R.string.route_save_ephemeral, RouteFormat.saveErrorRes(RouteApiException(422, "ephemeral_route"), false))
    assertEquals(R.string.route_save_full, RouteFormat.saveErrorRes(RouteApiException(400, "full"), false))
    assertEquals(R.string.route_save_invalid, RouteFormat.saveErrorRes(RouteApiException(400, "invalid"), false))
    assertEquals(R.string.route_save_signed_out, RouteFormat.saveErrorRes(RouteApiException(401, "unauthorized"), true))
    assertEquals(R.string.route_save_failed, RouteFormat.saveErrorRes(RouteApiException(401, "unauthorized"), false))
    assertEquals(R.string.route_save_offline, RouteFormat.saveErrorRes(IOException(), false))
  }

  @Test
  fun `openSavedRoute with route_alert atUtc and offsetMin recovers base departure without double shift`() = runTest {
    val baseDep = 1_800_000_000L
    val shiftedAlertAt = baseDep + 15 * 60L
    val weatherJson =
      """
      {
        "samples": [
          {"index":0,"t":$shiftedAlertAt,"tempC":14.0,"rainMmH":0.0,"rainSource":"piaf","gustKmh":20.0,"gustSource":"arome_pi","warnings":[],"risk":"calm"}
        ],
        "warnings": [],
        "cellSeries": {
          "points": {
            "48.85,2.35": {
              "lat": 48.85,
              "lon": 2.35,
              "hourly": [
                {"t": $baseDep, "tempC": 14.0, "precipMm": 0.0, "precipProbPct": null, "windGustKmh": 20.0}
              ]
            }
          },
          "rainSoon": {
            "48.85,2.35": {
              "status": "ok",
              "startUtc": ${baseDep - 900},
              "intervalMinutes": 5,
              "rate5mMmH": [3.0, 3.0, 3.0, 2.5, 2.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0]
            }
          },
          "gustHailSoon": {
            "48.85,2.35": {
              "status": "ok",
              "stepEndUtc": [$baseDep, ${baseDep + 900}, ${baseDep + 1800}],
              "gustKmh": [20.0, 20.0, 20.0],
              "hailKgM2": [0.0, 0.0, 0.0],
              "rainMm": [null, null, null]
            }
          }
        },
        "attributions": ["Météo-France"]
      }
      """.trimIndent()

    val repo =
      RouteRepository("https://vigie.test") { method, url, _, _ ->
        if (method == "POST" && url.endsWith("/api/route/weather")) Answer(200, weatherJson)
        else Answer(404, "{}")
      }

    val vm =
      SeaMapViewModel(
        reader = SeaMapReader("https://api.test", "https://vigie.test") { "{}" },
        searchPlaces = { emptyList() },
        clock = { (baseDep - 1200) * 1000L },
        work = testDispatcher,
        routeRepository = repo,
        mapsResolver = GoogleMapsResolver.forTest(),
        routeStore = RouteStore(MemoryPrefs()),
      )

    val saved =
      SavedRoute(
        id = "r-commute",
        name = "Commute",
        profile = RouteProfile.BIKE,
        waypoints = listOf(RouteWaypoint(48.85, 2.35), RouteWaypoint(48.86, 2.36)),
        geometry = listOf(RoutePoint3D(48.85, 2.35, null, 0.0, 0), RoutePoint3D(48.86, 2.36, null, 2000.0, 300)),
        distanceM = 2000,
        nominalDurationS = 300,
        samples = listOf(RouteSample(0, 48.85, 2.35, null, 0.0, 0, "48.85,2.35", "48.85,2.35")),
      )

    vm.openSavedRoute(saved, RouteDirection.OUTBOUND, atUtc = shiftedAlertAt, preferredOffsetMin = 15)
    advanceUntilIdle()

    val state = vm.route.value
    assertEquals(baseDep, state.departureUtc)
    assertEquals(15, state.selectedDeltaMin)
    val activeSlot = state.window?.slots?.firstOrNull { it.deltaMin == state.selectedDeltaMin }
    assertNotNull(activeSlot)
    assertEquals(shiftedAlertAt, activeSlot!!.departureUtc)
  }

  @Test
  fun `computeRouteCameraPadding keeps top and bottom overlay clearances on portrait screens`() {
    val pad =
      computeRouteCameraPadding(
        mapWidthPx = 1440,
        mapHeightPx = 3120,
        topOverlayPx = 440,
        bottomOverlayPx = 860,
        sideMarginPx = 126,
        verticalGapPx = 84,
      )
    assertEquals(126, pad.left)
    assertEquals(126, pad.right)
    assertEquals(524, pad.top)
    assertEquals(944, pad.bottom)
  }

  @Test
  fun `computeRouteCameraPadding scales down proportionally on short screens to preserve viewport`() {
    val pad =
      computeRouteCameraPadding(
        mapWidthPx = 800,
        mapHeightPx = 900,
        topOverlayPx = 350,
        bottomOverlayPx = 500,
        sideMarginPx = 300,
        verticalGapPx = 50,
      )
    assertEquals(200, pad.left)
    assertEquals(200, pad.right)
    // maxVertical = 900 * 0.72 = 648; desiredTop=400, desiredBottom=550 -> scaled down proportionally
    assertEquals(true, pad.top + pad.bottom <= 648)
    assertEquals(true, pad.bottom > pad.top)
  }

  @Test
  fun `a route out of France says where the routes are planned`() {
    assertEquals(R.string.route_err_france_only, RouteFormat.planErrorRes("routing_unavailable"))
    assertEquals(R.string.route_err_upstream, RouteFormat.planErrorRes("upstream"))
    assertEquals(R.string.route_err_here, RouteFormat.planErrorRes("here_unavailable"))
    assertEquals(R.string.route_err_plan, RouteFormat.planErrorRes("network"))
  }

  @Test
  fun `a warning without a title is said by its hazard and its level`() {
    val bare = RouteWarning("1", "YELLOW", "flood", null, null, null, null, null, null, null, null)
    assertEquals("Vigilance jaune · Crues, inondations", warningWords(bare))
    assertEquals("Vigilance jaune", warningWords(bare.copy(phenomenon = "unheard")))
    assertEquals("Vigilance jaune avalanches", warningWords(bare.copy(headline = "Vigilance jaune avalanches")))
  }
}

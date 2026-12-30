package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.GoogleMapsResolver
import fr.auxfilsdesidees.vigie.data.HikingPace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.RouteApiException
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteGpxParser
import fr.auxfilsdesidees.vigie.data.RoutePoint3D
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteStopSearch
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.RouteWarning
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.notify.Answer
import fr.auxfilsdesidees.vigie.ui.ErrorWords
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

  /**
   * A model whose server plans a path through the stops it is sent, and keeps in [saved] each route it is asked to save. Each
   * other parameter runs before one of its answers, to hold it back, to make it fail or to read what was asked.
   */
  private fun planningModel(
    saved: MutableList<String> = mutableListOf(),
    beforeWeather: suspend (JsonObject) -> Unit = {},
    beforeGeocode: suspend () -> Unit = {},
    beforePlan: suspend () -> Unit = {},
  ): SeaMapViewModel {
    val repo =
      RouteRepository("https://vigie.test") { method, url, _, body ->
        when {
          method == "POST" && url.endsWith("/api/route/plan") -> {
            beforePlan()
            val asked = Json.parseToJsonElement(body!!).jsonObject
            val path =
              placesOf(asked["waypoints"]!!.jsonArray)
                .mapIndexed { i, (lat, lon) ->
                  """{"index":$i,"lat":$lat,"lon":$lon,"distM":${i * 1000}.0,"offsetS":${i * 60},"cell005":"$lat,$lon","cell001":"$lat,$lon"}"""
                }
                .joinToString(",", "[", "]")
            Answer(
              200,
              """{"distanceM":1000,"nominalDurationS":60,"engine":"ign:car","profile":${asked["profile"]},"canSave":true,"attribution":"IGN","points":$path,"samples":$path}""",
            )
          }
          method == "POST" && url.endsWith("/api/route/weather") -> {
            val asked = Json.parseToJsonElement(body!!).jsonObject
            beforeWeather(asked)
            // Each sample is timed for the path and the departure asked: an answer shown with another one is seen (assertWeatherShown).
            val departure = asked["departureUtc"]!!.jsonPrimitive.long
            val samples =
              asked["samples"]!!.jsonArray.joinToString(",", "[", "]") {
                val t = departure + it.jsonObject["offsetS"]!!.jsonPrimitive.long
                """{"index":${it.jsonObject["index"]},"t":$t,"tempC":12.0,"rainMmH":0.0,"rainSource":"piaf","gustKmh":20.0,"gustSource":"arome_pi","warnings":[],"risk":"calm"}"""
              }
            Answer(200, """{"samples":$samples,"warnings":[],"attributions":[]}""")
          }
          method == "POST" && url.endsWith("/api/route/geocode") -> {
            beforeGeocode()
            Answer(200, """{"results":[{"label":"Gap","lat":44.56,"lon":6.08,"kind":"city"}]}""")
          }
          method == "POST" && url.endsWith("/account/app/routes") -> {
            saved += body!!
            Answer(
              201,
              """{"route":{"id":"r-1","name":"Trip","profile":"car","waypoints":[{"lat":48.85,"lon":2.35},{"lat":48.88,"lon":2.39}],"distanceM":1000,"nominalDurationS":60,"samples":[],"geomCoords":[[2.35,48.85],[2.39,48.88]],"schedules":[]},"routes":[]}""",
            )
          }
          else -> Answer(404, "{}")
        }
      }
    return SeaMapViewModel(
      reader = SeaMapReader("https://api.test", "https://vigie.test") { "{}" },
      searchPlaces = { emptyList() },
      clock = { 1_800_000_000_000L },
      work = testDispatcher,
      routeRepository = repo,
      mapsResolver = GoogleMapsResolver.forTest(),
      routeStore = RouteStore(MemoryPrefs()),
    )
  }

  private fun placesOf(list: JsonArray): List<Pair<Double, Double>> =
    list.map { it.jsonObject["lat"]!!.jsonPrimitive.double to it.jsonObject["lon"]!!.jsonPrimitive.double }

  /** The path of the route saved goes by its own stops: its alerts read the samples, not the stops. */
  private fun assertPathOfItsStops(body: String, vararg stops: RouteWaypoint) {
    val route = Json.parseToJsonElement(body).jsonObject
    assertEquals(stops.map { it.lat to it.lon }, placesOf(route["waypoints"]!!.jsonArray))
    assertEquals(stops.map { it.lat to it.lon }, placesOf(route["samples"]!!.jsonArray))
  }

  private suspend fun assertNotSaved(vm: SeaMapViewModel, saved: List<String>, change: String) {
    val refused = vm.saveCurrentRoute("Trip", null, "tok-1")
    assertEquals(change, emptyList<String>(), saved)
    assertEquals(change, "outdated_route", (refused.exceptionOrNull() as? RouteApiException)?.code)
    assertTrue(change, vm.route.value.pathOutdated)
    assertFalse(change, vm.route.value.savingRoute)
  }

  private val home = RouteWaypoint(48.85, 2.35, label = "Home")
  private val school = RouteWaypoint(48.86, 2.37, label = "School")
  private val work = RouteWaypoint(48.88, 2.39, label = "Work")
  private val pool = RouteWaypoint(48.90, 2.30, label = "Pool")

  private val trace =
    RouteGpxParser.parse(
      """<gpx><trk><trkseg><trkpt lat="45.10" lon="6.10"/><trkpt lat="45.12" lon="6.12"/><trkpt lat="45.15" lon="6.11"/></trkseg></trk></gpx>""",
      "walk.gpx",
    )

  /** Home, work. */
  private val savedTrip =
    SavedRoute(
      id = "r-1",
      name = "Trip",
      profile = RouteProfile.BIKE,
      waypoints = listOf(home, work),
      geometry = listOf(RoutePoint3D(48.85, 2.35, null, 0.0, 0), RoutePoint3D(48.88, 2.39, null, 5000.0, 900)),
      distanceM = 5000,
      nominalDurationS = 900,
      samples = listOf(RouteSample(0, 48.85, 2.35, null, 0.0, 0, "48.85,2.35", "48.85,2.35"), RouteSample(1, 48.88, 2.39, null, 5000.0, 900, "48.9,2.4", "48.88,2.39")),
    )

  /** Shows [trace], a walk of the phone's own file. */
  private fun SeaMapViewModel.importTrace() {
    importLocalTrace(trace)
    confirmImport(trace.waypoints, RouteProfile.FOOT)
  }

  /** Computes home, school, work. */
  private fun SeaMapViewModel.computeTrip() {
    addWaypoint()
    setWaypoint(0, home)
    setWaypoint(1, school)
    setWaypoint(2, work)
    calculateRoute()
  }

  @Test
  fun `a route changed since its path was computed is not saved with that old path`() = runTest {
    val changes =
      mapOf<String, SeaMapViewModel.() -> Unit>(
        "another destination" to { setWaypoint(2, pool) },
        "the place of the phone" to { setWaypoint(0, RouteWaypoint(0.0, 0.0, isHere = true)) },
        "the other way" to { swapWaypoints() },
        "a stop left empty" to { addWaypoint() },
        "a stop less" to { removeWaypoint(1) },
        "by bike" to { setRouteProfile(RouteProfile.BIKE) },
      )
    changes.forEach { (name, change) ->
      val saved = mutableListOf<String>()
      val vm = planningModel(saved)
      vm.computeTrip()
      advanceUntilIdle()
      assertFalse(name, vm.route.value.pathOutdated)
      vm.change()
      assertNotSaved(vm, saved, name)
    }
  }

  @Test
  fun `a route changed is saved once computed again, or once put back as it was`() = runTest {
    val saved = mutableListOf<String>()
    val vm = planningModel(saved)
    vm.computeTrip()
    advanceUntilIdle()

    vm.setWaypoint(2, pool)
    vm.calculateRoute()
    advanceUntilIdle()
    assertTrue(vm.saveCurrentRoute("Trip", null, "tok-1").isSuccess)
    assertPathOfItsStops(saved.single(), home, school, pool)

    saved.clear()
    vm.addWaypoint()
    vm.removeWaypoint(2)
    assertTrue(vm.saveCurrentRoute("Trip", null, "tok-1").isSuccess)
    assertPathOfItsStops(saved.single(), home, school, pool)
  }

  @Test
  fun `a stop changed while the path is computed is not saved with the path that arrives`() = runTest {
    val saved = mutableListOf<String>()
    val answer = CompletableDeferred<Unit>()
    val vm = planningModel(saved) { answer.await() }
    vm.computeTrip()
    vm.setWaypoint(2, pool)
    answer.complete(Unit)
    advanceUntilIdle()

    assertNotNull(vm.route.value.plan)
    assertNotSaved(vm, saved, "changed while computed")
  }

  private fun assertNothingLoading(vm: SeaMapViewModel, case: String) {
    val route = vm.route.value
    assertFalse("$case: the path", route.loadingPlan)
    assertFalse("$case: the weather", route.loadingWeather)
    assertFalse("$case: the import", route.loadingImport)
  }

  /** The path shown goes to [last]. */
  private fun assertPathTo(last: RouteWaypoint, vm: SeaMapViewModel, case: String) {
    val end = vm.route.value.plan!!.samples.last()
    assertEquals(case, last.lat to last.lon, end.lat to end.lon)
  }

  /** The weather was last asked for a path that goes to [last], left at [departureUtc]. */
  private fun assertWeatherAsked(last: RouteWaypoint, departureUtc: Long, asked: List<JsonObject>, case: String) {
    assertEquals(case, departureUtc, asked.last()["departureUtc"]!!.jsonPrimitive.long)
    assertEquals(case, last.lat to last.lon, placesOf(asked.last()["samples"]!!.jsonArray).last())
  }

  /** The weather shown is the one of the path shown, for the departure shown. */
  private fun assertWeatherShown(vm: SeaMapViewModel, case: String) {
    val route = vm.route.value
    assertEquals(case, route.plan!!.samples.map { route.departureUtc + it.offsetS }, route.shownSamples.map { it.timeUtc })
  }

  private val otherDepartures =
    mapOf<String, SeaMapViewModel.() -> Unit>(
      "in a quarter of an hour" to { setDepartureOffsetMinutes(15) },
      "at an hour chosen" to { setDepartureUtc(1_800_000_900L) },
    )

  @Test
  fun `a departure changed while a path is computed waits for it and gives its weather the new time`() = runTest {
    otherDepartures.forEach { (name, change) ->
      var answer: CompletableDeferred<Unit>? = null
      val asked = mutableListOf<JsonObject>()
      val vm = planningModel(beforeWeather = { asked += it }) { answer?.await() }
      vm.computeTrip()
      advanceUntilIdle()

      answer = CompletableDeferred()
      vm.setWaypoint(2, pool)
      vm.calculateRoute()
      vm.change()
      advanceUntilIdle()
      assertTrue(name, vm.route.value.loadingPlan)
      // The path still shown has the weather of the time chosen too.
      assertPathTo(work, vm, name)
      assertWeatherAsked(work, 1_800_000_900L, asked, name)
      assertWeatherShown(vm, name)

      answer.complete(Unit)
      advanceUntilIdle()
      assertNothingLoading(vm, name)
      assertPathTo(pool, vm, name)
      assertWeatherAsked(pool, 1_800_000_900L, asked, name)
      assertWeatherShown(vm, name)
    }
  }

  @Test
  fun `a departure changed while the first path is computed is the one of its weather`() = runTest {
    otherDepartures.forEach { (name, change) ->
      val answer = CompletableDeferred<Unit>()
      val asked = mutableListOf<JsonObject>()
      val vm = planningModel(beforeWeather = { asked += it }) { answer.await() }
      vm.computeTrip()
      vm.change()
      answer.complete(Unit)
      advanceUntilIdle()
      assertNothingLoading(vm, name)
      assertWeatherAsked(work, 1_800_000_900L, asked, name)
      assertWeatherShown(vm, name)
    }
  }

  @Test
  fun `a path that cannot be computed leaves the one shown with the weather of the departure chosen`() = runTest {
    val orders =
      mapOf<String, SeaMapViewModel.() -> Unit>(
        "chosen during the calculation" to {
          calculateRoute()
          setDepartureOffsetMinutes(15)
        },
        "chosen just before it" to {
          setDepartureOffsetMinutes(15)
          calculateRoute()
        },
      )
    orders.forEach { (name, act) ->
      var answer: CompletableDeferred<Unit>? = null
      var weather: CompletableDeferred<Unit>? = null
      val vm = planningModel(beforeWeather = { weather?.await() }) { answer?.await() }
      vm.computeTrip()
      advanceUntilIdle()

      answer = CompletableDeferred()
      weather = CompletableDeferred()
      vm.setWaypoint(2, pool)
      vm.act()
      answer.completeExceptionally(IOException())
      advanceUntilIdle()
      assertFalse(name, vm.route.value.loadingPlan)
      assertEquals(name, "network", vm.route.value.errorCode)

      weather.complete(Unit)
      advanceUntilIdle()
      assertNothingLoading(vm, name)
      assertPathTo(work, vm, name)
      assertEquals(name, 1_800_000_900L, vm.route.value.departureUtc)
      assertWeatherShown(vm, name)
    }
  }

  @Test
  fun `the weather being read gives way to the one of another departure or of another path`() = runTest {
    val others =
      mapOf<String, SeaMapViewModel.() -> Unit>(
        "another departure" to { setDepartureOffsetMinutes(15) },
        "a saved route" to { openSavedRoute(savedTrip, RouteDirection.OUTBOUND) },
        "a trace" to { importTrace() },
      )
    others.forEach { (name, act) ->
      val answers = mutableListOf<CompletableDeferred<Unit>>()
      val vm = planningModel(beforeWeather = { CompletableDeferred<Unit>().also(answers::add).await() })
      vm.computeTrip()
      vm.act()
      advanceUntilIdle()
      assertEquals(name, 2, answers.size)

      // The first one asked answers last.
      answers.reversed().forEach {
        it.complete(Unit)
        advanceUntilIdle()
      }
      assertNothingLoading(vm, name)
      assertWeatherShown(vm, name)
    }
  }

  @Test
  fun `nothing comes back on a route cleared`() = runTest {
    val waits =
      mapOf<String, (suspend () -> Unit) -> SeaMapViewModel>(
        "its path" to { held -> planningModel(beforePlan = held).apply { computeTrip() } },
        "its weather" to { held -> planningModel(beforeWeather = { held() }).apply { computeTrip() } },
        "a link of Google Maps" to { held -> planningModel(beforeGeocode = held).apply { importGoogleMaps(namedStops) } },
      )
    waits.forEach { (name, waiting) ->
      val answer = CompletableDeferred<Unit>()
      val vm = waiting { answer.await() }
      advanceUntilIdle()
      vm.clearRoute()
      answer.complete(Unit)
      advanceUntilIdle()
      assertEquals(name, SeaMapViewModel.RouteUi(active = vm.route.value.active), vm.route.value)
    }
  }

  @Test
  fun `another pace for the walk shown does not stop the path being computed`() = runTest {
    var answer: CompletableDeferred<Unit>? = null
    val vm = planningModel { answer?.await() }
    vm.importTrace()
    advanceUntilIdle()

    answer = CompletableDeferred()
    vm.setWaypoint(vm.route.value.waypoints.lastIndex, pool)
    vm.calculateRoute()
    vm.setHikingPace(HikingPace.FAST)
    advanceUntilIdle()
    assertTrue(vm.route.value.loadingPlan)

    answer.complete(Unit)
    advanceUntilIdle()
    assertNothingLoading(vm, "another pace")
    assertPathTo(pool, vm, "another pace")
  }

  @Test
  fun `what replaces a path being computed stops it and says so`() = runTest {
    val replacements =
      mapOf<String, Pair<SeaMapViewModel.() -> Unit, RouteWaypoint>>(
        "a saved route" to (Pair({ openSavedRoute(savedTrip, RouteDirection.RETURN) }, home)),
        "a trace" to (Pair({ importTrace() }, trace.waypoints.last())),
        "a link of Google Maps" to (Pair({ importGoogleMaps("geo:44.56,6.08") }, work)),
        "an import from here, the phone not located" to
          (Pair({ confirmImport(listOf(RouteWaypoint(0.0, 0.0, isHere = true), pool), RouteProfile.CAR) }, work)),
      )
    replacements.forEach { (name, replacement) ->
      val (replace, last) = replacement
      var answer: CompletableDeferred<Unit>? = null
      val vm = planningModel { answer?.await() }
      vm.computeTrip()
      advanceUntilIdle()

      answer = CompletableDeferred()
      vm.setWaypoint(2, pool)
      vm.calculateRoute()
      vm.replace()
      advanceUntilIdle()
      assertNothingLoading(vm, name)
      assertPathTo(last, vm, name)

      answer.complete(Unit)
      advanceUntilIdle()
      assertNothingLoading(vm, name)
      assertPathTo(last, vm, name)
    }
  }

  /** A link whose stops have names only: their places are asked. */
  private val namedStops = "https://www.google.com/maps/dir/Gap/Gap"

  @Test
  fun `a link of Google Maps being read is stopped only by what replaces it`() = runTest {
    val others =
      mapOf<String, Pair<SeaMapViewModel.() -> Unit, Boolean>>(
        "another departure" to Pair({ setDepartureOffsetMinutes(15) }, true),
        "a saved route" to Pair({ openSavedRoute(savedTrip, RouteDirection.OUTBOUND) }, false),
        "a trace" to Pair({ importTrace() }, false),
        "a path computed" to Pair({ calculateRoute() }, false),
      )
    others.forEach { (name, other) ->
      val (act, goesOn) = other
      val place = CompletableDeferred<Unit>()
      val vm = planningModel(beforeGeocode = { place.await() })
      vm.computeTrip()
      advanceUntilIdle()

      vm.importGoogleMaps(namedStops)
      assertTrue(name, vm.route.value.loadingImport)
      vm.act()
      advanceUntilIdle()
      assertEquals(name, goesOn, vm.route.value.loadingImport)

      place.complete(Unit)
      advanceUntilIdle()
      assertNothingLoading(vm, name)
      if (goesOn) assertEquals(name, 44.56, vm.route.value.pendingImport!!.waypoints.last().lat, 1e-6)
      else assertNull(name, vm.route.value.pendingImport)
    }
  }

  @Test
  fun `a link of Google Maps leaves the weather of the path shown to arrive`() = runTest {
    val weather = CompletableDeferred<Unit>()
    val vm = planningModel(beforeWeather = { weather.await() })
    vm.computeTrip()
    advanceUntilIdle()
    assertTrue(vm.route.value.loadingWeather)

    vm.importGoogleMaps("geo:44.56,6.08")
    weather.complete(Unit)
    advanceUntilIdle()
    assertNothingLoading(vm, "a link")
    assertNotNull(vm.route.value.weather)
    assertNotNull(vm.route.value.pendingImport)
  }

  @Test
  fun `an imported trace is saved with its own stops only`() = runTest {
    val saved = mutableListOf<String>()
    val vm = planningModel(saved)
    vm.importTrace()
    advanceUntilIdle()
    assertTrue(vm.saveCurrentRoute("Trip", null, "tok-1").isSuccess)
    val sent = Json.parseToJsonElement(saved.single()).jsonObject
    assertEquals(trace.waypoints.map { it.lat to it.lon }, placesOf(sent["waypoints"]!!.jsonArray))
    val path = placesOf(sent["samples"]!!.jsonArray)
    assertEquals(listOf(45.10 to 6.10, 45.15 to 6.11), listOf(path.first(), path.last()))

    saved.clear()
    vm.setWaypoint(0, pool)
    assertNotSaved(vm, saved, "a stop of the trace")
    // Computing would replace the trace: its sentence asks to import it again.
    assertEquals(R.string.route_save_outdated_trace, RouteFormat.outdatedRes(vm.route.value.plan!!))
  }

  @Test
  fun `a saved route opened either way is saved again with its own stops only`() = runTest {
    RouteDirection.entries.forEach { way ->
      val saved = mutableListOf<String>()
      val vm = planningModel(saved)
      vm.openSavedRoute(savedTrip, way)
      advanceUntilIdle()
      assertTrue(way.wire, vm.saveCurrentRoute("Trip", null, "tok-1").isSuccess)
      assertPathOfItsStops(saved.single(), *(if (way == RouteDirection.RETURN) arrayOf(work, home) else arrayOf(home, work)))

      saved.clear()
      vm.setWaypoint(1, pool)
      assertNotSaved(vm, saved, way.wire)
      assertEquals(R.string.route_save_outdated, RouteFormat.outdatedRes(vm.route.value.plan!!))
    }

    // Saved by an app that let an empty stop through: it is not saved so once more.
    val saved = mutableListOf<String>()
    val vm = planningModel(saved)
    vm.openSavedRoute(savedTrip.copy(waypoints = listOf(home, RouteWaypoint(0.0, 0.0), work)), RouteDirection.OUTBOUND)
    advanceUntilIdle()
    assertNotSaved(vm, saved, "an empty stop")
  }

  @Test
  fun `the name proposed for a route has the towns without their regions`() {
    assertEquals("Gap", RouteFormat.townOf("Gap (Provence-Alpes-Côte d'Azur)"))
    assertEquals("12 rue de la Gare, Gap", RouteFormat.townOf("12 rue de la Gare, Gap"))
  }

  @Test
  fun `each reason a route is not saved has its own words`() {
    assertEquals(R.string.route_save_ephemeral, RouteFormat.saveErrorRes(RouteApiException(422, "ephemeral_route"), false))
    assertEquals(R.string.route_save_outdated, RouteFormat.saveErrorRes(RouteApiException(422, "outdated_route"), false))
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
    assertEquals(-1, state.departureOffsetFromNowMin)

    // From the Accueil, for a departure to come: the half hour from it, and not « Maintenant ».
    vm.openSavedRoute(saved, RouteDirection.OUTBOUND, leavesUtc = baseDep)
    advanceUntilIdle()
    assertEquals(baseDep, vm.route.value.departureUtc)
    assertEquals((0..30 step 5).map { baseDep + it * 60 }, vm.route.value.window?.slots?.map { it.departureUtc })
    assertEquals(-1, vm.route.value.departureOffsetFromNowMin)
    // Its hour gone by, or without one: now.
    for (gone in listOf(baseDep - 3600, null)) {
      vm.openSavedRoute(saved, RouteDirection.OUTBOUND, leavesUtc = gone)
      advanceUntilIdle()
      assertEquals(baseDep - 1200, vm.route.value.departureUtc)
      assertEquals(0, vm.route.value.departureOffsetFromNowMin)
    }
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

  @Test
  fun `a stop no service could look for is not said to be found nowhere`() = runTest {
    var site = true
    var routes: Answer? = Answer(200, """{"results":[]}""")
    val asked = mutableListOf<String>()
    val repo = RouteRepository("https://vigie.test") { _, _, _, body -> asked += body.orEmpty(); routes ?: throw IOException("offline") }
    val vm =
      SeaMapViewModel(
        reader = SeaMapReader("https://api.test", "https://site.test") { "" },
        searchPlaces = { q -> if (!site) throw IOException("no town") else if (q == "Limoges") listOf(PlaceHit("Limoges", "Haute-Vienne", "FR", 45.83, 1.26, null)) else emptyList() },
        routeRepository = repo,
      )
    suspend fun error(q: String) = vm.searchRouteLocations(q).error?.let(ErrorWords::of)
    val offline = ErrorWords(R.string.error_network)
    assertEquals(RouteStopSearch(emptyList()), vm.searchRouteLocations("Zzyzx"))
    // One of the two services is enough for a stop it finds, not to say that there is none.
    routes = null
    assertEquals(listOf("Limoges"), vm.searchRouteLocations("Limoges").hits.map { it.label.substringBefore(" (") })
    assertNull(error("Limoges"))
    assertEquals(offline, error("Zzyzx"))
    // An address is asked of the routes alone.
    assertEquals(offline, error("12 rue de la Paix"))
    site = false
    assertEquals(offline, error("Limoges"))
    routes = Answer(200, """{"results":[]}""")
    assertEquals(offline, error("Limoges"))
    assertNull(error("12 rue de la Paix"))
    // The server answered: its error, not the phone's connection.
    routes = Answer(502, """{"error":"upstream"}""")
    assertEquals(ErrorWords(R.string.error_server_status, 502), error("12 rue de la Paix"))
    // IGN refuses « 12 » and « #12 », which the site answers with an error: not asked, on the way to an address.
    site = true
    asked.clear()
    listOf("L", "12", "zz", "(12 rue", "#12").forEach { assertNull(it, error(it)) }
    assertEquals(emptyList<String>(), asked)
  }
}

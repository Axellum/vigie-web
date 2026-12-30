package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointGate
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.ui.ErrorWords
import fr.auxfilsdesidees.vigie.ui.Vigil
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The sheet of the sea map: what it reads, and how often, on a clock the test moves by hand. */
@OptIn(ExperimentalCoroutinesApi::class)
class SeaMapSheetTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Before
  fun main() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun reset() {
    Dispatchers.resetMain()
  }

  @Test
  fun `a sheet and its credits stop under the search, or under the panel of the trip`() {
    fun above(height: Int, trip: Int? = null, keyboard: Int = 0) = aboveSheet(height, search = 250, trip = trip, keyboard = keyboard, least = 550)
    assertEquals(250, above(2400))
    // The panel of a trip not measured yet, as it is, then grown by its suggestions.
    assertEquals(250, above(2400, trip = 0))
    assertEquals(560, above(2400, trip = 560))
    assertEquals(800, above(2400, trip = 1900))
    // A window so low that its third is above the foot of the search.
    assertEquals(250, above(600, trip = 560))
    // The keyboard out: upright there is room for both; sideways, in half a screen or under a trip on a small phone, the field comes first.
    assertEquals(250, above(2400, keyboard = 850))
    assertEquals(0, above(1080, keyboard = 550))
    assertEquals(0, above(1240, keyboard = 825))
    assertEquals(0, above(1760, trip = 580, keyboard = 770))
  }

  @Test
  fun `the sheet of a beach reads the pills again with it, when they are ten minutes old`() = runTest {
    val asked = mutableListOf<String>()
    var now = 0L
    val fetch: suspend (String) -> String = { url ->
      asked += url
      when {
        "/v1/activities/overview" in url -> fixture("overview_three_spots.json")
        "/v1/surf/overview" in url -> fixture("surf_overview_three_spots.json")
        "basemap" in url -> """{"layers":[]}"""
        else -> throw java.io.IOException("offline")
      }
    }
    val gate = PointGate(clock = { now })
    val vm =
      SeaMapViewModel(SeaMapReader("https://api.test", "https://site.test", gate, fetch = fetch), { emptyList() }, BeachReader("https://api.test", fetch = gate.gated(fetch)), clock = { now }, work = UnconfinedTestDispatcher(testScheduler))
    fun pillReads() = asked.count { "/v1/activities/overview" in it }
    vm.load()
    advanceUntilIdle()
    assertEquals(1, pillReads())
    val spot = requireNotNull(vm.spot("trevou-treguignec-plage-de-trestel"))
    now = SeaMapViewModel.FRESH_MS - 1
    vm.open(SeaMapViewModel.Sheet.Spot(spot))
    advanceUntilIdle()
    assertEquals(1, pillReads())
    // The map left open: the sheet says what its pill means, which is then of now too.
    now = SeaMapViewModel.FRESH_MS
    vm.open(SeaMapViewModel.Sheet.Spot(spot))
    advanceUntilIdle()
    assertEquals(2, pillReads())
  }

  @Test
  fun `a town's sheet reads its weather once in ten minutes, and again when asked`() = runTest {
    val asked = mutableListOf<String>()
    var now = 0L
    var fails = false
    val fetch: suspend (String) -> String = { url ->
      asked += url
      if (fails) throw java.io.IOException("offline")
      if ("/v1/vigilances" in url) fixture("vigilances_ajaccio.json") else fixture("point_lorient.json")
    }
    val gate = PointGate(clock = { now })
    val vm =
      SeaMapViewModel(SeaMapReader("https://api.test", "https://site.test", gate, fetch = fetch), { emptyList() }, BeachReader("https://api.test", fetch = gate.gated(fetch)), clock = { now }, work = UnconfinedTestDispatcher(testScheduler))
    val town = Place("Capbreton", 43.642, -1.428)
    vm.open(SeaMapViewModel.Sheet.Town(town))
    advanceUntilIdle()
    assertEquals(SeaMapViewModel.Sheet.Town(town), vm.sheet.value)
    assertNotNull(vm.towns.value[town.pointKey]?.point)
    // Closed and opened again within ten minutes: nothing more is read.
    vm.close()
    assertNull(vm.sheet.value)
    now = SeaMapViewModel.FRESH_MS - 1
    vm.open(SeaMapViewModel.Sheet.Town(town))
    advanceUntilIdle()
    assertEquals(2, asked.size)
    assertEquals(2, vm.towns.value.getValue(town.pointKey).warnings?.items?.size)
    // Ten minutes later, read again; a read that fails keeps the weather read before.
    now = SeaMapViewModel.FRESH_MS
    fails = true
    vm.open(SeaMapViewModel.Sheet.Town(town))
    advanceUntilIdle()
    assertEquals(4, asked.size)
    val state = vm.towns.value.getValue(town.pointKey)
    assertTrue(state.failed)
    assertNotNull(state.point)
    assertNotNull(state.warnings)
    // « Réessayer » reads it whatever its age.
    fails = false
    vm.retry()
    advanceUntilIdle()
    assertEquals(6, asked.size)
    assertEquals(false, vm.towns.value.getValue(town.pointKey).failed)
    // The grid node, never the place itself.
    val (weather, warnings) = asked.partition { "/v1/point" in it }
    assertEquals(3, weather.size)
    assertTrue(weather.all { it.startsWith("https://api.test/v1/point?lat=43.64&lon=-1.43&cell=0.01") })
    assertTrue(warnings.all { it.startsWith("https://api.test/v1/vigilances?lat=43.64&lon=-1.43&") })
  }

  @Test
  fun `a beach that is followed keeps the sheet of a beach, a town that is not in the list has its own`() = runTest {
    val list = """{"usable":true,"kind":"beach","fields":["lat","lon","name"],"places":[[43.664,-1.444,"Plage"]]}"""
    val vm =
      SeaMapViewModel(
        SeaMapReader("https://api.test", "https://site.test") { url -> if ("kind=beach" in url) list else throw java.io.IOException("offline") },
        { emptyList() },
        clock = { 0L },
        work = UnconfinedTestDispatcher(testScheduler),
      )
    fun followed(place: Place) = FollowedPlace(place, emptyList())
    val beach = Place("Ma plage", 43.664, -1.444)
    assertEquals("the list is not read yet", TownKind.Town, vm.followedSheet(followed(beach)).kind)
    vm.townWeather.loadExtraPlaces()
    advanceUntilIdle()
    val known = vm.townWeather.extraPlaces.value.single()
    assertEquals(SeaMapViewModel.Sheet.Town(beach, kind = TownKind.Beach, stands = known), vm.followedSheet(followed(beach)))
    // A finger is not on the metre: 200 m away it is still that beach, whose tide the sheet has; the place is the one followed.
    val beside = Place("Chez nous", 43.6655, -1.443)
    assertEquals(SeaMapViewModel.Sheet.Town(beside, kind = TownKind.Beach, stands = known), vm.followedSheet(followed(beside)))
    val town = Place("Capbreton", 43.642, -1.428)
    assertEquals(SeaMapViewModel.Sheet.Town(town), vm.followedSheet(followed(town)))
  }

  @Test
  fun `warnings that cannot be read leave the weather, and are asked again at the next opening`() = runTest {
    var fails = true
    var weather = 0
    val fetch: suspend (String) -> String = { url ->
      if ("/v1/vigilances" !in url) fixture("point_lorient.json").also { weather++ }
      else if (fails) throw java.io.IOException("offline")
      else fixture("vigilances_ajaccio.json")
    }
    val vm = SeaMapViewModel(SeaMapReader("https://api.test", "https://site.test", fetch = fetch), { emptyList() }, clock = { 0L }, work = UnconfinedTestDispatcher(testScheduler))
    val town = Place("Capbreton", 43.642, -1.428)
    vm.open(SeaMapViewModel.Sheet.Town(town))
    advanceUntilIdle()
    val unread = vm.towns.value.getValue(town.pointKey)
    assertNotNull(unread.point)
    assertNull(unread.warnings)
    // The read is over and the weather is good: the sheet says « not read », never « none ».
    assertEquals(false, unread.reading)
    assertEquals(false, unread.failed)
    assertEquals(Vigil.Status.Unread, Vigil.report(unread.warnings, 0, stale = false).status)
    fails = false
    vm.close()
    vm.open(SeaMapViewModel.Sheet.Town(town))
    advanceUntilIdle()
    assertNotNull(vm.towns.value.getValue(town.pointKey).warnings)
    // The weather, still fresh, was not read a second time.
    assertEquals(1, weather)
  }

  /** The sheets that say the official warnings of their place: a town's, and a ski area's. */
  private val sheets =
    listOf(
      SeaMapViewModel.Sheet.Town(Place("Ajaccio", 41.92, 8.74)),
      SeaMapViewModel.Sheet.Ski(SkiArea("ski-essai", "Essai", 41.92, 8.74, 0.0, null, null, null)),
    )

  private val down: suspend () -> String = { throw java.io.IOException("offline") }
  private var weather: suspend () -> String = down
  private var warnings: suspend () -> String = down
  private var nowMs = 0L

  private fun reading(work: kotlinx.coroutines.CoroutineDispatcher): SeaMapViewModel {
    val fetch: suspend (String) -> String = { url -> if ("/v1/vigilances" in url) warnings() else if ("/v1/point" in url) weather() else down() }
    return SeaMapViewModel(SeaMapReader("https://api.test", "https://site.test", PointGate(clock = { nowMs }), fetch = fetch), { emptyList() }, clock = { nowMs }, work = work)
  }

  /** What the sheet says of the warnings, ten minutes at most after they were read. */
  private fun SeaMapViewModel.TownState.said(): Vigil.Status {
    val at = warnings?.serverUtc ?: 0L
    return Vigil.report(warnings, at, Vigil.isStale(at, at, warnings?.kept == true)).status
  }

  @Test
  fun `warnings read while the weather of a sheet fails are said without it`() = runTest {
    for (sheet in sheets) {
      val place = if (sheet is SeaMapViewModel.Sheet.Ski) sheet.place else (sheet as SeaMapViewModel.Sheet.Town).place
      val vm = reading(UnconfinedTestDispatcher(testScheduler))
      fun state() = vm.towns.value.getValue(place.pointKey)
      // More towns were opened before than are kept in memory: the one on show is not the one that goes.
      nowMs = 1_000
      weather = { fixture("point_lorient.json") }
      warnings = { fixture("vigilances_ajaccio.json") }
      for (i in 1..9) {
        nowMs += 60_000
        vm.open(SeaMapViewModel.Sheet.Town(Place("Ville", 45.0 + i, 0.0)))
        advanceUntilIdle()
      }
      nowMs += 60_000
      // The failure is said at once, the warnings as soon as they are there.
      val late = CompletableDeferred<Unit>()
      weather = down
      warnings = {
        late.await()
        fixture("vigilances_ajaccio.json")
      }
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(listOf<Any?>(true, true, null), listOf(state().failed, state().reading, state().warnings))
      late.complete(Unit)
      advanceUntilIdle()
      assertEquals(listOf<Any?>(null, true, false), listOf(state().point, state().failed, state().reading))
      assertEquals(2, state().warnings?.items?.size)
      assertEquals(Vigil.Status.Warnings, state().said())
      // « Réessayer » leaves them on show while it reads, and their list once it is empty.
      val gate = CompletableDeferred<Unit>()
      weather = {
        gate.await()
        fixture("point_lorient.json")
      }
      warnings = { NONE }
      vm.retry()
      advanceUntilIdle()
      assertEquals(listOf<Any?>(null, false, true, 2), listOf(state().point, state().failed, state().reading, state().warnings?.items?.size))
      gate.complete(Unit)
      advanceUntilIdle()
      assertNotNull(state().point)
      assertEquals(Vigil.Status.None, state().said())
    }
  }

  @Test
  fun `warnings that fail stay in the sheet as the last known, never as none in force`() = runTest {
    for (sheet in sheets) for ((read, said) in listOf(fixture("vigilances_ajaccio.json") to Vigil.Status.LastKnownWarnings, NONE to Vigil.Status.Unread)) for (weatherToo in listOf(false, true)) {
      val place = if (sheet is SeaMapViewModel.Sheet.Ski) sheet.place else (sheet as SeaMapViewModel.Sheet.Town).place
      val vm = reading(UnconfinedTestDispatcher(testScheduler))
      fun state() = vm.towns.value.getValue(place.pointKey)
      nowMs = 1_000
      weather = { fixture("point_lorient.json") }
      warnings = { read }
      vm.open(sheet)
      advanceUntilIdle()
      nowMs += SeaMapViewModel.FRESH_MS
      warnings = down
      if (weatherToo) weather = down
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(listOf(weatherToo, false), listOf(state().failed, state().reading))
      assertEquals(if (weatherToo) 1_000L else nowMs, state().readAt)
      assertEquals(1_000L, state().warningsAt)
      assertEquals(said, state().said())
      // Asked again when the sheet opens again, and of now once they are read.
      warnings = { read }
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(listOf<Any?>(nowMs, false), listOf(state().warningsAt, state().warnings?.kept))
      // Closed between the weather and its warnings: they are read at the next opening, though the weather is of now.
      nowMs += SeaMapViewModel.FRESH_MS
      weather = { fixture("point_lorient.json") }
      warnings = { CompletableDeferred<String>().await() }
      vm.open(sheet)
      advanceUntilIdle()
      vm.close()
      nowMs += 60_000
      warnings = { read }
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(listOf<Any?>(nowMs - 60_000, nowMs, false), listOf(state().readAt, state().warningsAt, state().reading))
    }
  }

  @Test
  fun `a source of the warnings that is silent does not lift them in a sheet, one that answers does`() = runTest {
    for (sheet in sheets) for (weatherToo in listOf(true, false)) {
      val place = if (sheet is SeaMapViewModel.Sheet.Ski) sheet.place else (sheet as SeaMapViewModel.Sheet.Town).place
      val vm = reading(UnconfinedTestDispatcher(testScheduler))
      fun state() = vm.towns.value.getValue(place.pointKey)
      nowMs = 1_000
      weather = if (weatherToo) ({ fixture("point_lorient.json") }) else down
      warnings = { FLOOD }
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(Vigil.Status.Warnings, state().said())
      // Asked again at each opening while it is silent.
      warnings = { SILENT_RIVERS }
      nowMs += SeaMapViewModel.FRESH_MS
      repeat(2) {
        vm.open(sheet)
        advanceUntilIdle()
        assertEquals(listOf<Any?>(Vigil.Status.LastKnownWarnings, listOf("RED")), listOf(state().said(), state().warnings?.items?.map { it.level }))
        nowMs += 60_000
      }
      warnings = { NONE }
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(Vigil.Status.None, state().said())
    }
  }

  @Test
  fun `the sheet of a followed place knows what its page knows, the last read of the two`() = runTest {
    val place = Place("Ajaccio", 41.92, 8.74)
    var page: String? = FLOOD
    warnings = { SILENT_RIVERS }
    val reader =
      SeaMapReader("https://api.test", "https://site.test", knownWarnings = { page.takeIf { _ -> it == place } }) { url -> if ("/v1/vigilances" in url) warnings() else down() }
    suspend fun levels(at: Place = place) = reader.vigilances(at).items.map { it.level }
    assertEquals(listOf("RED"), levels())
    assertEquals(emptyList<String>(), levels(Place("Bastia", 42.7, 9.45)))
    // Its page read since that the river is under no warning any more; then the sheet, that it is again.
    page = NONE.replace("1795373156", "1795373200")
    assertEquals(emptyList<String>(), levels())
    warnings = { FLOOD.replace("1795373156", "1795373300") }
    assertEquals(listOf("RED"), levels())
    warnings = { SILENT_RIVERS.replace("1795373156", "1795373400") }
    assertEquals(listOf("RED"), levels())
  }

  @Test
  fun `an answer that is not the API's does not tell that a sheet has no official source`() = runTest {
    for (sheet in sheets) {
      val place = if (sheet is SeaMapViewModel.Sheet.Ski) sheet.place else (sheet as SeaMapViewModel.Sheet.Town).place
      val vm = reading(UnconfinedTestDispatcher(testScheduler))
      nowMs = 1_000
      weather = { fixture("point_lorient.json") }
      warnings = { "{}" }
      vm.open(sheet)
      advanceUntilIdle()
      assertEquals(Vigil.Status.Unread, vm.towns.value.getValue(place.pointKey).said())
    }
  }

  @Test
  fun `the warnings of a sheet have the time they were received at`() = runTest {
    val town = sheets.first() as SeaMapViewModel.Sheet.Town
    val vm = reading(UnconfinedTestDispatcher(testScheduler))
    nowMs = 1_000
    val gate = CompletableDeferred<Unit>()
    weather = {
      gate.await()
      throw java.io.IOException("timeout")
    }
    warnings = { FLOOD }
    vm.open(town)
    advanceUntilIdle()
    nowMs += 3 * 3_600_000L + 600_000
    gate.complete(Unit)
    advanceUntilIdle()
    assertEquals(1_000L, vm.towns.value.getValue(town.place.pointKey).warningsAt)
  }

  @Test
  fun `the weather shows without waiting for warnings that are late`() = runTest {
    val late = CompletableDeferred<Unit>()
    val fetch: suspend (String) -> String = { url ->
      if ("/v1/vigilances" in url) {
        late.await()
        fixture("vigilances_ajaccio.json")
      } else fixture("point_lorient.json")
    }
    val vm = SeaMapViewModel(SeaMapReader("https://api.test", "https://site.test", fetch = fetch), { emptyList() }, clock = { 0L }, work = UnconfinedTestDispatcher(testScheduler))
    val town = Place("Capbreton", 43.642, -1.428)
    vm.open(SeaMapViewModel.Sheet.Town(town))
    advanceUntilIdle()
    val waiting = vm.towns.value.getValue(town.pointKey)
    assertNotNull(waiting.point)
    assertTrue(waiting.reading)
    late.complete(Unit)
    advanceUntilIdle()
    assertNotNull(vm.towns.value.getValue(town.pointKey).warnings)
    assertEquals(false, vm.towns.value.getValue(town.pointKey).reading)
  }

  @Test
  fun `a search typed before the spots are read is run again with them, and a spot found opens its sheet`() = runTest {
    val reader =
      SeaMapReader("https://api.test", "https://site.test") { url ->
        when {
          url.endsWith("/data/basemap/dark.json") -> fixture("basemap_dark.json")
          url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
          else -> fixture("surf_overview_three_spots.json")
        }
      }
    val vm = SeaMapViewModel(reader, { emptyList() }, work = UnconfinedTestDispatcher(testScheduler))
    vm.search("plouharnel")
    advanceUntilIdle()
    assertEquals(emptyList<SeaMapViewModel.Hit>(), vm.search.value.hits)
    vm.load()
    advanceUntilIdle()
    val hit = vm.search.value.hits.single()
    assertEquals("La Grande Plage", hit.name)
    assertEquals("plouharnel-la-grande-plage", hit.id)
    assertEquals("Plouharnel", vm.spot(hit.id!!)?.place)
  }

  @Test
  fun `a search the site did not answer says so, with the spots the phone knows`() = runTest {
    val reader =
      SeaMapReader("https://api.test", "https://site.test") { url ->
        when {
          url.endsWith("/data/basemap/dark.json") -> fixture("basemap_dark.json")
          url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
          else -> fixture("surf_overview_three_spots.json")
        }
      }
    var error: Exception? = java.io.IOException("offline")
    val vm = SeaMapViewModel(reader, { error?.let { throw it }; emptyList() }, work = UnconfinedTestDispatcher(testScheduler))
    vm.load()
    advanceUntilIdle()
    // « Limoges » without a network: it said « Aucune plage, ville ni domaine trouvé » (seen on 30/12/2026).
    vm.search("limoges")
    advanceUntilIdle()
    assertEquals(SeaMapViewModel.Search("limoges", done = true, error = error), vm.search.value)
    assertEquals(ErrorWords(R.string.error_network), ErrorWords.of(vm.search.value.error!!))
    vm.search("plouharnel")
    advanceUntilIdle()
    assertEquals(listOf("La Grande Plage"), vm.search.value.hits.map { it.name })
    assertNotNull(vm.search.value.error)
    // The server answered an error: the connection of the phone has nothing to do with it.
    error = ApiException(502)
    vm.search("limoges")
    advanceUntilIdle()
    assertEquals(ErrorWords(R.string.error_server_status, 502), ErrorWords.of(vm.search.value.error!!))
    error = null
    vm.search("limoges")
    advanceUntilIdle()
    assertEquals(SeaMapViewModel.Search("limoges", done = true), vm.search.value)
  }

  @Test
  fun `the list of a place reads nothing, and a beach opened from it goes back to it`() = runTest {
    val asked = mutableListOf<String>()
    val fetch: suspend (String) -> String = { url ->
      asked += url
      throw java.io.IOException("offline")
    }
    val vm = SeaMapViewModel(SeaMapReader("https://api.test", "https://site.test", PointGate(), fetch = fetch), { emptyList() }, BeachReader("https://api.test", fetch = fetch), work = UnconfinedTestDispatcher(testScheduler))
    advanceUntilIdle()
    val before = asked.size
    val list = SeaMapViewModel.Sheet.Group("Capbreton", listOf("a", "b", "c"), kept = null)
    vm.open(list)
    advanceUntilIdle()
    assertEquals(before, asked.size)
    val town = SeaMapViewModel.Sheet.Town(Place("Capbreton", 43.642, -1.428))
    vm.open(town, from = list)
    vm.retry()
    assertEquals(list, vm.behind.value)
    vm.back()
    assertEquals(list, vm.sheet.value)
    assertNull(vm.behind.value)
    // From the map, back closes; the cross closes all, the list too.
    vm.back()
    assertNull(vm.sheet.value)
    vm.open(town, from = list)
    vm.close()
    assertNull(vm.sheet.value)
    assertNull(vm.behind.value)
    advanceUntilIdle()
  }

  private companion object {
    /** The answer of the API for a place its sources were read for, under no warning. */
    const val NONE =
      """{"version":"1.0","server_utc":1795373156,"countries":["FR"],"vigilances":[],"coverage":[{"source":"meteofrance","country":"FR","status":"ok","fetched_age_s":30,"warnings_not_matchable":0},{"source":"vigicrues","country":"FR","status":"ok","fetched_age_s":30,"warnings_not_matchable":0}],"uncovered":[]}"""

    /** A red river, then the same answer once Vigicrues gives the API none. */
    val FLOOD =
      NONE.replace(""""vigilances":[]""", """"vigilances":[{"id":"vigicrues:1","source":"vigicrues","country":"FR","level":"RED","phenomenon":"flood","area":{"description":"Gravona","localization":"line"},"texts":[]}]""")
    val SILENT_RIVERS = NONE.replace(""""source":"vigicrues","country":"FR","status":"ok"""", """"source":"vigicrues","country":"FR","status":"unavailable"""")
  }
}

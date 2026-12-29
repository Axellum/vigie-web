package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointGate
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TownKind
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
    assertEquals(3, asked.size)
    val state = vm.towns.value.getValue(town.pointKey)
    assertTrue(state.failed)
    assertNotNull(state.point)
    assertNotNull(state.warnings)
    // « Réessayer » reads it whatever its age.
    fails = false
    vm.retry()
    advanceUntilIdle()
    assertEquals(5, asked.size)
    assertEquals(false, vm.towns.value.getValue(town.pointKey).failed)
    // The grid node, never the place itself. A weather that fails at once gives up the read of its warnings.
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
}

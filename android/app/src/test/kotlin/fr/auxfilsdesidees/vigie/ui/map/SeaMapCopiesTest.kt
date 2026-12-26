package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.MapCopies
import fr.auxfilsdesidees.vigie.data.MapStyles
import fr.auxfilsdesidees.vigie.data.MapWarm
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.Shelf
import fr.auxfilsdesidees.vigie.data.TownWeather
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The last answers of the sea map kept on the phone: the pins and the towns' pills show at once at the next opening, and
 * without network with the time they were read; the warm-up reads them before the map is opened.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeaMapCopiesTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private class MemoryShelf : Shelf {
    val map = mutableMapOf<String, String>()

    override fun read(name: String): String? = map[name]

    override fun write(name: String, text: String) {
      map[name] = text
    }

    override fun delete(name: String) {
      map.remove(name)
    }

    override fun names(): List<String> = map.keys.toList()
  }

  // 28/11/2026, 16 h 10 in France: the time of the towns' fixture.
  private var now = 1795878600_000L
  private val asked = mutableListOf<String>()
  private var offline = false
  /** Holds the API's verdicts until completed, to see the map before it answers. */
  private var overviewGate: CompletableDeferred<Unit>? = null
  private val shelf = MemoryShelf()
  private val copies = MapCopies(shelf)
  private val styleShelf = MemoryShelf()

  @Before
  fun main() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun reset() {
    Dispatchers.resetMain()
  }

  private fun TestScope.reader() =
    SeaMapReader(
      "https://api.test",
      "https://site.test",
      styles = MapStyles(styleShelf) { fixture("basemap_dark.json") },
      io = UnconfinedTestDispatcher(testScheduler),
      copies = copies,
      clock = { now },
    ) { url ->
      asked += url
      if (url.endsWith("/v1/activities/overview")) overviewGate?.await()
      if (offline) throw IOException("offline")
      when {
        url.endsWith("/data/basemap/dark.json") -> fixture("basemap_dark.json")
        url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
        url.endsWith("/v1/surf/overview") -> fixture("surf_overview_three_spots.json")
        url.contains("/data/towns.json") -> fixture("towns_france.json")
        else -> error("unexpected $url")
      }
    }

  private fun TestScope.model() = SeaMapViewModel(reader(), { emptyList() }, clock = { now }, work = UnconfinedTestDispatcher(testScheduler))

  @Test
  fun `the pins read last show at once at the next opening, before the API answers, and are kept again`() = runTest {
    copies.write(MapCopies.OVERVIEW, fixture("overview_three_spots.json"), now - 3_600_000)
    copies.write(MapCopies.SURF, fixture("surf_overview_three_spots.json"), now - 3_600_000)
    overviewGate = CompletableDeferred()
    val vm = model()
    vm.load()
    advanceUntilIdle()
    assertEquals(3, vm.ui.value.pins.size)
    assertTrue(vm.ui.value.pins.any { it.text != null })

    overviewGate!!.complete(Unit)
    advanceUntilIdle()
    assertEquals(now, copies.read(MapCopies.OVERVIEW)!!.at)
    assertEquals(now, copies.read(MapCopies.SURF)!!.at)
    assertNull(vm.ui.value.pinsReadAt)
    assertFalse(vm.ui.value.pinsFailed)
  }

  @Test
  fun `without network the pins kept show with the time they were read, and an old copy is not shown`() = runTest {
    offline = true
    val readAt = now - 2 * 3_600_000
    copies.write(MapCopies.OVERVIEW, fixture("overview_three_spots.json"), readAt)
    val vm = model()
    vm.load()
    advanceUntilIdle()
    assertEquals(3, vm.ui.value.pins.size)
    assertEquals(readAt, vm.ui.value.pinsReadAt)
    assertFalse(vm.ui.value.pinsFailed)

    // A copy older than the verdicts' hours: no pin, the map says the spots could not be read.
    copies.write(MapCopies.OVERVIEW, fixture("overview_three_spots.json"), now - SeaMapViewModel.PINS_KEPT_MS - 1)
    val old = model()
    old.load()
    advanceUntilIdle()
    assertTrue(old.ui.value.pins.isEmpty())
    assertTrue(old.ui.value.pinsFailed)
  }

  @Test
  fun `pins read a few minutes before (the warm-up) are not asked again`() = runTest {
    copies.write(MapCopies.OVERVIEW, fixture("overview_three_spots.json"), now - 60_000)
    val vm = model()
    vm.load()
    advanceUntilIdle()
    assertEquals(3, vm.ui.value.pins.size)
    assertEquals(0, asked.count { it.endsWith("/v1/activities/overview") })
    assertEquals(1, asked.count { it.endsWith("/data/basemap/dark.json") })
  }

  @Test
  fun `the towns' weather read last shows at once, then is asked again as any read of its age`() = runTest {
    copies.addTowns(fixture("towns_france.json"), now - 30 * 60_000)
    offline = true
    val m = TownWeatherModel(backgroundScope, reader(), { now })
    runCurrent()
    val carnac = TownInView("Carnac@47.590,-3.060", "Carnac", 47.59, -3.06, 1.0)
    m.move(8.0)
    m.towns(listOf(carnac))
    runCurrent()
    // Drawn from the copy; asked again (older than a quarter of an hour), and kept when the network fails.
    assertEquals(listOf("Carnac"), m.state.value.pills!!.filter { it.reading != null }.map { it.town.name })
    assertEquals(1, asked.count { it.contains("/data/towns.json") })

    // A copy older than half a day is not drawn.
    shelf.map.clear()
    copies.addTowns(fixture("towns_france.json"), now - TownWeatherModel.KEPT_MS - 1)
    val old = TownWeatherModel(backgroundScope, reader(), { now })
    runCurrent()
    old.move(8.0)
    old.towns(listOf(carnac))
    runCurrent()
    assertEquals(listOf(TownPill(carnac, null)), old.state.value.pills)
  }

  @Test
  fun `the towns' answers kept are the last six, the newest first, and a paused answer is not kept`() {
    for (i in 1..8) copies.addTowns("""{"towns":[],"n":$i}""", i.toLong())
    val kept = copies.towns()
    assertEquals(MapCopies.TOWNS_KEPT, kept.size)
    assertEquals(listOf(8L, 7L, 6L, 5L, 4L, 3L), kept.map { it.at })
    shelf.map["towns"] = "not json"
    assertTrue(copies.towns().isEmpty())
    shelf.map["overview"] = """{"version":"0","at":1,"text":"x"}"""
    assertNull(copies.read(MapCopies.OVERVIEW))
  }

  @Test
  fun `the warm-up reads the style once, the pins when old, and the towns of the followed places`() = runTest {
    val choices = Choices(listOf(FollowedPlace(Place("Carnac", 47.5833, -3.0833, "Bretagne"), emptyList())), 0)
    MapWarm.warm(reader(), copies, choices, styleRead = false) { now }
    assertEquals(1, asked.count { it.endsWith("/data/basemap/dark.json") })
    assertEquals(1, asked.count { it.endsWith("/v1/activities/overview") })
    assertEquals(1, asked.count { it.endsWith("/v1/surf/overview") })
    assertEquals(listOf("https://site.test/data/towns.json?at=${TownWeather.cellOf(47.5833, -3.0833).query}"), asked.filter { it.contains("towns") })
    assertTrue(styleShelf.map.containsKey(MapStyles.DARK))
    assertEquals(now, copies.read(MapCopies.OVERVIEW)!!.at)

    // Again a little later: nothing old, nothing read.
    asked.clear()
    now += 60_000
    MapWarm.warm(reader(), copies, choices, styleRead = true) { now }
    assertTrue(asked.isEmpty())
  }
}

package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.MapStyles
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.Shelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The arrows of the tide on the pins of a map left open: they turn with the sea, without another read of the spots. */
@OptIn(ExperimentalCoroutinesApi::class)
class SeaMapTideArrowTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private object NoShelf : Shelf {
    override fun read(name: String): String? = null

    override fun write(name: String, text: String) = Unit

    override fun delete(name: String) = Unit

    override fun names(): List<String> = emptyList()
  }

  /** The hour of `surf_overview_three_spots.json`, whose three spots fall. */
  private val hour = 1_795_860_000L
  private var now = (hour + 15 * 60) * 1000
  private var tides: String? = null
  private val asked = mutableListOf<String>()

  @Before
  fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

  @After
  fun reset() = Dispatchers.resetMain()

  private fun TestScope.model(): SeaMapViewModel {
    val reader =
      SeaMapReader(
        "https://api.test",
        "https://site.test",
        styles = MapStyles(NoShelf) { fixture("basemap_dark.json") },
        io = UnconfinedTestDispatcher(testScheduler),
        clock = { now },
      ) { url ->
        asked += url
        when {
          url.endsWith("/data/basemap/dark.json") -> fixture("basemap_dark.json")
          url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
          url.endsWith("/v1/surf/overview") -> fixture("surf_overview_three_spots.json")
          url.endsWith("/data/beach-tides.json") -> tides ?: error("no tides")
          else -> error("unexpected $url")
        }
      }
    return SeaMapViewModel(reader, { emptyList() }, clock = { now }, work = UnconfinedTestDispatcher(testScheduler))
  }

  /** The way of the first spot (Trestel) once the map has gone on to [minutes] after the hour. */
  private fun TestScope.wayAt(vm: SeaMapViewModel, minutes: Int): String? {
    now = (hour + minutes * 60) * 1000
    vm.townWeather.sync()
    advanceUntilIdle()
    return vm.ui.value.pins.first { it.id == "trevou-treguignec-plage-de-trestel" }.tide
  }

  @Test
  fun `the arrow turns at the low water of the beach beside the spot, on the same read`() = runTest {
    // A beach 1 km from Trestel: low water 20 minutes after the hour.
    tides =
      """{"usable":true,"startUtc":${hour - 7 * 3_600},"curves":[[[50,1,400],[440,0,-380],[810,1,390]]],"fields":["lat","lon","curve"],"beaches":[[48.82,-3.34,0]],"attribution":"Tide: test."}"""
    val vm = model()
    vm.load()
    advanceUntilIdle()
    assertEquals(listOf("falling", "falling", "rising", "rising"), listOf(15, 19, 25, 62).map { wayAt(vm, it) })
    assertEquals(1, asked.count { it.endsWith("/v1/surf/overview") })
    assertEquals(1, asked.count { it.endsWith("/data/beach-tides.json") })
  }

  @Test
  fun `without the turns the arrow of the hour goes with its hour`() = runTest {
    val vm = model()
    vm.load()
    advanceUntilIdle()
    assertEquals(listOf("falling", "falling", null), listOf(15, 59, 62).map { wayAt(vm, it) })
  }
}

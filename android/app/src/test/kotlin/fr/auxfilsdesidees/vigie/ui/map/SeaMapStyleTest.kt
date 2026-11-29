package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.MapBackground
import fr.auxfilsdesidees.vigie.data.MapStyles
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.Shelf
import java.io.IOException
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The base map shows at once, from the style the phone has (the last read, else the app's), before the network answers and
 * without it; it is read again once, and shown again only when it changed.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeaMapStyleTest {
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

  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String): String? = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  /** The app's own copy of the dark style: the site's, with one layer less (an older one). */
  private val appDark: String = run {
    val text = fixture("basemap_dark.json")
    val root = kotlinx.serialization.json.Json.parseToJsonElement(text) as kotlinx.serialization.json.JsonObject
    val layers = root.getValue("layers") as kotlinx.serialization.json.JsonArray
    kotlinx.serialization.json.JsonObject(root + ("layers" to kotlinx.serialization.json.JsonArray(layers.dropLast(1)))).toString()
  }
  private val appPlan = """{"version":8,"sources":{},"layers":[{"id":"toponyme localite importance 3","type":"symbol","source-layer":"toponyme_localite_ponc"}]}"""
  private val newPlan = """{"version":8,"sources":{},"layers":[{"id":"toponyme localite importance 2","type":"symbol","source-layer":"toponyme_localite_ponc"}]}"""

  @Before
  fun main() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun reset() {
    Dispatchers.resetMain()
  }

  private class Net {
    var offline = false
    val asked = mutableListOf<String>()
    /** Holds the site's style until completed, to see the map before it answers. */
    var styleGate: CompletableDeferred<Unit>? = null
  }

  private fun kotlinx.coroutines.test.TestScope.reader(net: Net, shelf: Shelf, plan: String = newPlan) =
    SeaMapReader(
      "https://api.test",
      "https://site.test",
      styles = MapStyles(shelf) { name -> if (name == MapStyles.DARK) appDark else appPlan },
      io = UnconfinedTestDispatcher(testScheduler),
    ) { url ->
      net.asked += url
      if (url.endsWith("/data/basemap/dark.json")) net.styleGate?.await()
      if (net.offline) throw IOException("offline")
      when {
        url == SeaMap.PLAN_IGN_STYLE -> plan
        url.endsWith("/data/basemap/dark.json") -> fixture("basemap_dark.json")
        url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
        else -> fixture("surf_overview_three_spots.json")
      }
    }

  @Test
  fun `the first opening shows the app's style before the site answers, then the site's, kept for the next opening`() = runTest {
    val net = Net().apply { styleGate = CompletableDeferred() }
    val shelf = MemoryShelf()
    val vm = SeaMapViewModel(reader(net, shelf), { emptyList() }, work = UnconfinedTestDispatcher(testScheduler))
    vm.load()
    advanceUntilIdle()
    // The site has not answered: the map is drawn with the app's style.
    assertEquals(SeaMap.styleForApp(appDark), vm.ui.value.style)
    assertFalse(vm.ui.value.failed)

    net.styleGate!!.complete(Unit)
    advanceUntilIdle()
    assertEquals(SeaMap.styleForApp(fixture("basemap_dark.json")), vm.ui.value.style)
    assertEquals(fixture("basemap_dark.json"), shelf.map[MapStyles.DARK])
    assertEquals(3, vm.ui.value.pins.size)
  }

  @Test
  fun `without network the map shows the style kept on the phone, without its pins, and says so`() = runTest {
    val net = Net().apply { offline = true }
    val shelf = MemoryShelf().apply { map[MapStyles.DARK] = fixture("basemap_dark.json") }
    val vm = SeaMapViewModel(reader(net, shelf), { emptyList() }, work = UnconfinedTestDispatcher(testScheduler))
    vm.load()
    advanceUntilIdle()
    assertEquals(SeaMap.styleForApp(fixture("basemap_dark.json")), vm.ui.value.style)
    assertFalse(vm.ui.value.failed)
    assertTrue(vm.ui.value.pinsFailed)
    assertTrue(vm.ui.value.pins.isEmpty())

    // Back online: the pins come, the style already shown is not set again.
    net.offline = false
    vm.load()
    advanceUntilIdle()
    assertFalse(vm.ui.value.pinsFailed)
    assertEquals(3, vm.ui.value.pins.size)
    assertEquals(SeaMap.styleForApp(fixture("basemap_dark.json")), vm.ui.value.style)
  }

  @Test
  fun `the site's style is read once while the app runs`() = runTest {
    val net = Net()
    var now = 0L
    val vm = SeaMapViewModel(reader(net, MemoryShelf()), { emptyList() }, clock = { now }, work = UnconfinedTestDispatcher(testScheduler))
    vm.load()
    advanceUntilIdle()
    now += SeaMapViewModel.FRESH_MS + 1
    vm.load()
    advanceUntilIdle()
    assertEquals(1, net.asked.count { it.endsWith("/data/basemap/dark.json") })
    assertEquals(2, net.asked.count { it.endsWith("/v1/activities/overview") })
  }

  @Test
  fun `the IGN's plan shows from the phone at once, then as the IGN serves it, and without the IGN stays as kept`() = runTest {
    val net = Net()
    val kept = Memory().apply { map[SeaMapViewModel.BACKGROUND_KEY] = "plan-ign" }
    val vm = SeaMapViewModel(reader(net, MemoryShelf()), { emptyList() }, work = UnconfinedTestDispatcher(testScheduler), kept = kept)
    vm.load()
    advanceUntilIdle()
    // The app's plan first, the IGN's read behind it: the new one is shown.
    assertEquals(MapBackground.PlanIgn, vm.ui.value.background)
    assertEquals(newPlan, vm.ui.value.style)
    assertEquals(listOf("toponyme localite importance 2"), vm.ui.value.townLayers)
    assertNull(vm.ui.value.backgroundFailed)

    // Offline, a new start: the plan the app carries, not the dark plan with a note.
    val offline = Net().apply { offline = true }
    val vm2 = SeaMapViewModel(reader(offline, MemoryShelf()), { emptyList() }, work = UnconfinedTestDispatcher(testScheduler), kept = kept)
    vm2.load()
    advanceUntilIdle()
    assertEquals(MapBackground.PlanIgn, vm2.ui.value.background)
    assertEquals(appPlan, vm2.ui.value.style)
    assertNull(vm2.ui.value.backgroundFailed)
    assertFalse(vm2.ui.value.failed)
  }
}

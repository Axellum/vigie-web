package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointGate
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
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
import org.w3c.dom.Element

/**
 * Tests for PR B (map long-press aligned with vigie-web#369): holding a point sends no /v1/point request until the user
 * chooses Open, and the FR/EN sheet titles and buttons match "Ce point" / "This point", "Garder" / "Keep", "Ouvrir" / "Open".
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MapLongPressTest {
  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private fun stringsOf(dir: String): Map<String, String> {
    val resDir = File(System.getProperty("vigie.res") ?: "src/main/res")
    val file = File(resDir, "$dir/strings.xml")
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
    val nodes = doc.getElementsByTagName("string")
    return (0 until nodes.length).associate { i ->
      val el = nodes.item(i) as Element
      el.getAttribute("name") to el.textContent
    }
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `long press opens a light point sheet without fetching weather until Open is chosen`() = runTest {
    val asked = mutableListOf<String>()
    var now = 0L
    val fetch: suspend (String) -> String = { url ->
      asked += url
      fixture("point_lorient.json")
    }
    val gate = PointGate(clock = { now })
    val vm =
      SeaMapViewModel(
        SeaMapReader("https://api.test", "https://site.test", gate, fetch = fetch),
        { emptyList() },
        BeachReader("https://api.test", fetch = gate.gated(fetch)),
        clock = { now },
        work = UnconfinedTestDispatcher(testScheduler),
      )

    val place = Place("", 45.1885, 5.7245)
    vm.open(SeaMapViewModel.Sheet.Point(place))
    advanceUntilIdle()
    val pending = vm.sheet.value as SeaMapViewModel.Sheet.Point
    assertFalse("Long press must not fetch weather before user chooses Open", pending.opened)
    assertEquals(0, asked.size)

    vm.openPickedPoint()
    advanceUntilIdle()
    val opened = vm.sheet.value as SeaMapViewModel.Sheet.Point
    assertTrue(opened.opened)
    assertEquals(1, asked.count { "/v1/point" in it })
    assertNotNull(vm.towns.value[place.pointKey]?.point)
  }

  @Test
  fun `the first point held ends the hint, and another point held after one was opened waits for Open again`() = runTest {
    val asked = mutableListOf<String>()
    var now = 0L
    val fetch: suspend (String) -> String = { url ->
      asked += url
      fixture("point_lorient.json")
    }
    val gate = PointGate(clock = { now })
    val vm =
      SeaMapViewModel(
        SeaMapReader("https://api.test", "https://site.test", gate, fetch = fetch),
        { emptyList() },
        BeachReader("https://api.test", fetch = gate.gated(fetch)),
        clock = { now },
        work = UnconfinedTestDispatcher(testScheduler),
      )

    assertTrue(vm.pickHint.value)
    vm.open(SeaMapViewModel.Sheet.Point(Place("", 45.1885, 5.7245)))
    advanceUntilIdle()
    assertFalse("the hint ends at the first point held, before Open", vm.pickHint.value)

    vm.openPickedPoint()
    advanceUntilIdle()
    vm.openPickedPoint()
    advanceUntilIdle()
    assertEquals("Open touched again reads nothing more", 1, asked.count { "/v1/point" in it })

    val second = Place("", 44.9, 6.64)
    vm.open(SeaMapViewModel.Sheet.Point(second))
    advanceUntilIdle()
    assertEquals(SeaMapViewModel.Sheet.Point(second, opened = false), vm.sheet.value)
    assertEquals(1, asked.count { "/v1/point" in it })
  }

  @Test
  fun `long press sheet strings match French and English site wording`() {
    val fr = stringsOf("values")
    assertEquals("Ce point", fr["map_point"])
    assertEquals("Garder", fr["map_point_keep"])
    assertEquals("Ouvrir", fr["map_point_open"])

    val en = stringsOf("values-en")
    assertEquals("This point", en["map_point"])
    assertEquals("Keep", en["map_point_keep"])
    assertEquals("Open", en["map_point_open"])
  }
}

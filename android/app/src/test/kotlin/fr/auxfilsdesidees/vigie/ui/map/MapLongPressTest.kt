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
      el.getAttribute("name") to el.textContent.replace("\\'", "'")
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
  fun `a point held starts a short sheet, even after Open or a pull made the sheet tall`() = runTest {
    val fetch: suspend (String) -> String = { fixture("point_lorient.json") }
    val gate = PointGate(clock = { 0L })
    val vm =
      SeaMapViewModel(
        SeaMapReader("https://api.test", "https://site.test", gate, fetch = fetch),
        { emptyList() },
        BeachReader("https://api.test", fetch = gate.gated(fetch)),
        clock = { 0L },
        work = UnconfinedTestDispatcher(testScheduler),
      )

    assertFalse("a sheet starts short", vm.tall.value)
    vm.open(SeaMapViewModel.Sheet.Point(Place("", 45.1885, 5.7245)))
    assertFalse("the light sheet of a point held is short", vm.tall.value)
    vm.openPickedPoint()
    advanceUntilIdle()
    assertTrue("Open raises the sheet over the weather of the point", vm.tall.value)

    // A second point held after one was opened: a title and two buttons, never most of the screen.
    vm.open(SeaMapViewModel.Sheet.Point(Place("", 44.9, 6.64)))
    assertFalse("a second point held starts short again", vm.tall.value)

    // The sheet of a town pulled up by hand, then a point held: short as well.
    vm.open(SeaMapViewModel.Sheet.Town(Place("Lorient", 47.75, -3.37)))
    vm.setTall(true)
    vm.open(SeaMapViewModel.Sheet.Point(Place("", 44.9, 6.64)))
    assertFalse("a point held after a sheet pulled up starts short", vm.tall.value)
  }

  @Test
  fun `the height chosen for the sheet of a town is kept for the next one, and Open twice keeps the sheet tall`() = runTest {
    val fetch: suspend (String) -> String = { fixture("point_lorient.json") }
    val gate = PointGate(clock = { 0L })
    val vm =
      SeaMapViewModel(
        SeaMapReader("https://api.test", "https://site.test", gate, fetch = fetch),
        { emptyList() },
        BeachReader("https://api.test", fetch = gate.gated(fetch)),
        clock = { 0L },
        work = UnconfinedTestDispatcher(testScheduler),
      )

    vm.open(SeaMapViewModel.Sheet.Town(Place("Lorient", 47.75, -3.37)))
    vm.setTall(true)
    vm.close()
    vm.open(SeaMapViewModel.Sheet.Town(Place("Vannes", 47.66, -2.76)))
    advanceUntilIdle()
    assertTrue("only a point held brings the sheet back down", vm.tall.value)
    vm.setTall(false)
    assertFalse(vm.tall.value)

    vm.open(SeaMapViewModel.Sheet.Point(Place("", 45.1885, 5.7245)))
    vm.openPickedPoint()
    vm.openPickedPoint()
    advanceUntilIdle()
    assertTrue("the point opened stays tall when Open is touched again", vm.tall.value)
    vm.close()
    vm.setTall(false)
    vm.openPickedPoint()
    assertEquals("Open without a point held opens nothing", null, vm.sheet.value)
    assertFalse("and does not raise the next sheet", vm.tall.value)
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

  @Test
  fun `unopened point sheet is compact regardless of prior tall state and all-home button hides when already tall`() {
    val place = Place("", 45.1885, 5.7245)
    val unopened = SeaMapViewModel.Sheet.Point(place, opened = false)
    val opened = SeaMapViewModel.Sheet.Point(place, opened = true)
    val town = SeaMapViewModel.Sheet.Town(Place("Grenoble", 45.18, 5.72))

    // Unopened point sheet stays compact even if the previous sheet was tall or naming form is open.
    assertEquals(SheetSize.Compact, sheetSize(unopened, tall = false))
    assertEquals(SheetSize.Compact, sheetSize(unopened, tall = true))

    // Opened point sheet and regular town sheets honor tall vs short.
    assertEquals(SheetSize.Tall, sheetSize(opened, tall = true))
    assertEquals(SheetSize.Short, sheetSize(opened, tall = false))
    assertEquals(SheetSize.Tall, sheetSize(town, tall = true))
    assertEquals(SheetSize.Short, sheetSize(town, tall = false))

    // "All its home page" button is hidden before Open and when already tall, shown only when opened and lowered.
    assertFalse(showAllHomeButton(unopened, tall = false))
    assertFalse(showAllHomeButton(unopened, tall = true))
    assertFalse(showAllHomeButton(opened, tall = true))
    assertTrue(showAllHomeButton(opened, tall = false))
  }

  @Test
  fun `map pick hint and point hint read as written in French and English`() {
    val fr = stringsOf("values")
    assertEquals("Appui long : garder ou ouvrir ce point", fr["map_pick_hint"])
    assertEquals(
      "Un point gardé est lu à environ 1 km, sa pluie de l'heure par pas de 5 minutes là où Météo-France les donne.",
      fr["map_point_hint"],
    )

    val en = stringsOf("values-en")
    assertEquals("Long press: keep or open this point", en["map_pick_hint"])
    assertEquals(
      "A kept point is read at about 1 km, its rain of the hour in steps of 5 minutes where Météo-France gives them.",
      en["map_point_hint"],
    )
  }
}

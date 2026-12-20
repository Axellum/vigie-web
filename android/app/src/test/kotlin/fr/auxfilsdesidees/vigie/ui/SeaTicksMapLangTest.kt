package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.MapBackground
import fr.auxfilsdesidees.vigie.data.MapStyles
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.Shelf
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.map.SeaMapViewModel
import fr.auxfilsdesidees.vigie.ui.map.TownPicker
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Tests for the three follow-ups from the Claude review of vigie-web#364:
 * 1. SeaBoard activity header ticks collapse to first and last when 4 labels would overlap at 360 dp.
 * 2. TownPicker picks the name matching the app language instead of always reading `name:fr`.
 * 3. SeaMapViewModel rebuilds the translated basemap style when the app language changes at runtime.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SeaTicksMapLangTest {
  private class MemoryShelf : Shelf {
    val map = mutableMapOf<String, String>()

    override fun read(name: String) = map[name]

    override fun write(name: String, text: String) {
      map[name] = text
    }

    override fun delete(name: String) {
      map.remove(name)
    }

    override fun names() = map.keys.toList()
  }

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  @Before
  fun setUp() {
    Dispatchers.setMain(UnconfinedTestDispatcher())
    LangRes.french()
  }

  @After
  fun tearDown() {
    LangRes.french()
    Dispatchers.resetMain()
  }

  @Test
  fun `sea board ticks keep all four when wide and collapse to first and last when overlapping`() {
    assertEquals(
      listOf(0 to 0, 1 to 100, 2 to 200, 3 to 300),
      SeaBoard.placeTicks(widths = listOf(72, 54, 54, 72), totalWidth = 400, minGap = 9),
    )
    assertEquals(
      listOf(0 to 0, 3 to 128),
      SeaBoard.placeTicks(widths = listOf(72, 54, 54, 72), totalWidth = 200, minGap = 9),
    )
    assertEquals(
      listOf(0 to 0, 3 to 105),
      SeaBoard.placeTicks(widths = listOf(45, 45, 45, 45), totalWidth = 150, minGap = 9),
    )
    // The gap counts: hours that would only touch are not kept side by side.
    assertEquals(
      listOf(0 to 0, 3 to 136),
      SeaBoard.placeTicks(widths = listOf(40, 40, 40, 40), totalWidth = 176, minGap = 9),
    )
    assertEquals(
      listOf(0 to 0, 1 to 44, 2 to 88, 3 to 132),
      SeaBoard.placeTicks(widths = listOf(40, 40, 40, 40), totalWidth = 176, minGap = 0),
    )
  }

  @Test
  fun `town picker uses English name in English and French name in French`() {
    val withBoth =
      mapOf<String, Any?>(
        "class" to "city",
        "rank" to 1,
        "name" to "London",
        "name:fr" to "Londres",
        "name:en" to "London",
      )
    val withoutEn =
      mapOf<String, Any?>(
        "class" to "city",
        "rank" to 1,
        "name" to "London",
        "name:fr" to "Londres",
      )

    LangRes.english()
    assertEquals("London", TownPicker.candidate({ withBoth[it] }, 51.5, -0.1, zoom = 6.0)!!.name)
    assertEquals("London", TownPicker.candidate({ withoutEn[it] }, 51.5, -0.1, zoom = 6.0)!!.name)

    LangRes.french()
    assertEquals("Londres", TownPicker.candidate({ withBoth[it] }, 51.5, -0.1, zoom = 6.0)!!.name)
  }

  @Test
  fun `sea map view model recomputes dark and photo styles when app language changes without re-fetching`() = runTest {
    val darkJson = fixture("basemap_dark.json")
    val shelf = MemoryShelf()
    val asked = mutableListOf<String>()
    val reader =
      SeaMapReader(
        "https://api.test",
        "https://site.test",
        styles = MapStyles(shelf) { darkJson },
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url ->
        asked += url
        when {
          url.endsWith("/data/basemap/dark.json") -> darkJson
          url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
          else -> fixture("surf_overview_three_spots.json")
        }
      }

    LangRes.french()
    val vm = SeaMapViewModel(reader, { emptyList() }, work = UnconfinedTestDispatcher(testScheduler))
    vm.load()
    advanceUntilIdle()
    assertTrue("French style must prefer name:fr", vm.ui.value.style!!.contains("\"name:fr\""))
    assertEquals(1, asked.count { it.endsWith("/data/basemap/dark.json") })

    // Switch to English within FRESH_MS: style must rebuild without name:fr and without a second network fetch.
    LangRes.english()
    vm.load()
    advanceUntilIdle()
    assertFalse("English style must not force name:fr", vm.ui.value.style!!.contains("\"name:fr\""))
    assertEquals(1, asked.count { it.endsWith("/data/basemap/dark.json") })

    // PhotoIgn also rebuilds in the active language.
    vm.chooseBackground(MapBackground.PhotoIgn)
    advanceUntilIdle()
    assertFalse("English photo style must not force name:fr", vm.ui.value.style!!.contains("\"name:fr\""))

    LangRes.french()
    vm.load()
    advanceUntilIdle()
    assertTrue("French photo style must prefer name:fr", vm.ui.value.style!!.contains("\"name:fr\""))
    assertEquals(1, asked.count { it.endsWith("/data/basemap/dark.json") })
    assertEquals(SeaMap.styleWithPhotos(SeaMap.styleForApp(darkJson, "https://site.test")), vm.ui.value.style)
  }

  @Test
  fun `sea map pins are written again in the new language when it changes at runtime`() = runTest {
    val reader =
      SeaMapReader(
        "https://api.test",
        "https://site.test",
        styles = MapStyles(MemoryShelf()) { fixture("basemap_dark.json") },
        io = UnconfinedTestDispatcher(testScheduler),
      ) { url ->
        when {
          url.endsWith("/data/basemap/dark.json") -> fixture("basemap_dark.json")
          url.endsWith("/v1/activities/overview") -> fixture("overview_three_spots.json")
          else -> fixture("surf_overview_three_spots.json")
        }
      }

    LangRes.french()
    val vm = SeaMapViewModel(reader, { emptyList() }, work = UnconfinedTestDispatcher(testScheduler))
    vm.load()
    advanceUntilIdle()
    val french = vm.ui.value.pins.mapNotNull { it.text }
    assertTrue("a French pin writes its decimals with a comma: $french", french.any { ',' in it })

    // Within FRESH_MS nothing is read again: the pins the map holds are the ones written in French.
    LangRes.english()
    vm.load()
    advanceUntilIdle()
    assertEquals(french.map { it.replace(',', '.') }, vm.ui.value.pins.mapNotNull { it.text })
  }
}

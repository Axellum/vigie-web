package fr.auxfilsdesidees.vigie.data

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The warm-up of the sea map runs after the widgets' half-hourly work, which now runs without network too: there every read
 * fails at once, and the warm-up must end quietly (the widgets' worker goes on to its hello of the day), after one try of
 * each read, keeping nothing.
 */
class MapWarmOfflineTest {
  private class InMemoryShelf : Shelf {
    val files = mutableMapOf<String, String>()

    override fun read(name: String) = files[name]

    override fun write(name: String, text: String) {
      files[name] = text
    }

    override fun delete(name: String) {
      files.remove(name)
    }

    override fun names() = files.keys.toList()
  }

  private val choices = Choices(listOf(FollowedPlace(Place("Brest", 48.39, -4.49), emptyList())), 0)

  private fun warmFailing(shelf: InMemoryShelf = InMemoryShelf(), failure: () -> Exception): Pair<List<String>, InMemoryShelf> {
    val asked = mutableListOf<String>()
    val copies = MapCopies(shelf)
    val reader =
      SeaMapReader(
        baseUrl = "https://api.test",
        siteUrl = "https://site.test",
        copies = copies,
        clock = { NOW_MS },
        fetch = { url ->
          asked += url
          throw failure()
        },
      )
    runTest { MapWarm.warm(reader, copies, choices, styleRead = false, clock = { NOW_MS }) }
    return asked to shelf
  }

  @Test
  fun `without network the warm-up of the map ends quietly after one try of each read`() {
    val (asked, shelf) = warmFailing { IOException("Unable to resolve host \"api.test\": No address associated with hostname") }
    assertEquals(4, asked.size)
    assertTrue(asked[0], asked[0].endsWith("/data/basemap/dark.json"))
    assertTrue(asked[1], asked[1].endsWith("/v1/activities/overview"))
    assertTrue(asked[2], asked[2].endsWith("/v1/surf/overview"))
    assertTrue(asked[3], asked[3].startsWith("https://site.test/"))
    assertTrue(shelf.files.isEmpty())
  }

  @Test
  fun `a server that fails every read leaves the warm-up quiet too`() {
    val (asked, shelf) = warmFailing { ApiException(503) }
    assertEquals(4, asked.size)
    assertTrue(shelf.files.isEmpty())
  }

  @Test
  fun `an old copy of the map stays as it was, to the byte, when every read fails`() {
    val shelf = InMemoryShelf()
    val copies = MapCopies(shelf)
    // Read three hours ago: old enough for the warm-up to read each of them again.
    val old = NOW_MS - 3 * 3_600_000L
    copies.write(MapCopies.OVERVIEW, """{"spots":[{"id":"brest-1"}]}""", old)
    copies.write(MapCopies.SURF, """{"spots":[{"id":"brest-1","wave_m":1.2}]}""", old)
    copies.addTowns("""{"towns":[{"name":"Brest","temp_c":9.1}]}""", old)
    val before = shelf.files.toMap()
    for (failure in listOf<() -> Exception>({ IOException("offline") }, { ApiException(503) })) {
      val (asked, after) = warmFailing(shelf, failure)
      // Each read was tried, and failed: the copies are left as they were.
      assertEquals(4, asked.size)
      assertEquals(before, after.files)
    }
  }

  private companion object {
    const val NOW_MS = 1_795_373_156_000L
  }
}

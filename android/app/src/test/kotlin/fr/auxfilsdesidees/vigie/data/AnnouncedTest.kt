package fr.auxfilsdesidees.vigie.data

import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was announced for the next day, as kept on the phone. The same cases as the site's (`src/lib/forecastKept.test.ts`). */
class AnnouncedTest {
  private class Memory : Shelf {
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

  private val shelf = Memory()
  private val kept = Announced(shelf)
  private val base = requireNotNull(javaClass.classLoader?.getResource("point_lorient.json")).readText()
  private val place = Place("Hossegor", 43.665, -1.443)

  /** The point read at noon of [today], which announces [max] from that day on. */
  private fun read(today: String, vararg max: Double?, height: Double? = 5.0): PointNow {
    val day = java.time.LocalDate.parse(today)
    val p = VigieParser.point(base)
    return p.copy(
      serverUtc = day.toEpochDay() * 86_400 + 12 * 3600,
      utcOffsetS = 3600,
      forecastElevationM = height,
      days = max.mapIndexed { i, c -> p.days.first().copy(date = day.plusDays(i.toLong()).toString(), tmaxC = c) },
    )
  }

  @Test
  fun `the last reading of the day before stays, never one of the day itself`() {
    kept.keep(place, read("2026-12-20", 11.0, 14.0))
    kept.keep(place, read("2026-12-20", 11.0, 13.0))
    kept.keep(place, read("2026-12-21", 9.0, 15.0))
    assertEquals(mapOf("2026-12-21" to 13.0, "2026-12-22" to 15.0), kept.at(place, read("2026-12-21")))
  }

  @Test
  fun `the old days go, and a day without a figure is not kept`() {
    kept.keep(place, read("2026-12-19", 9.0, 10.0))
    kept.keep(place, read("2026-12-31", 9.0, 8.0))
    assertEquals(mapOf("2026-12-20" to 10.0, "2027-01-01" to 8.0), kept.at(place, read("2026-12-31")))
    kept.keep(place, read("2027-01-01", 9.0, 7.0))
    assertEquals(mapOf("2027-01-01" to 8.0, "2027-01-02" to 7.0), kept.at(place, read("2027-01-01")))
    kept.keep(place, read("2027-01-02", 9.0, null))
    assertEquals(2, kept.at(place, read("2027-01-02")).size)
  }

  @Test
  fun `the name of the file says the cell of about 5 km, and the height is apart`() {
    kept.keep(place, read("2026-12-20", 11.0, 14.0))
    assertEquals(listOf("43.65_-1.45"), shelf.names())
    assertTrue(kept.at(place, read("2026-12-20", height = 400.0)).isEmpty())
    assertTrue(kept.at(place, read("2026-12-20", height = null)).isEmpty())
  }

  @Test
  fun `the announcements of a place let go go with it, and a broken file reads as none`() {
    kept.keep(place, read("2026-12-20", 11.0, 14.0))
    val today = LocalDate.parse("2026-12-27")
    kept.keepOnly(listOf(place.copy(lat = 43.66)), today)
    assertEquals(1, shelf.names().size)
    // A place still followed but not read again keeps nothing past some ten days.
    kept.keepOnly(listOf(place), today.plusDays(10))
    assertTrue(shelf.names().isEmpty())
    kept.keep(place, read("2026-12-20", 11.0, 14.0))
    kept.keepOnly(emptyList())
    assertTrue(shelf.names().isEmpty())
    shelf.write("43.65_-1.45", "nonsense")
    assertTrue(kept.at(place, read("2026-12-20")).isEmpty())
    kept.keep(place, read("2026-12-20", 11.0, 14.0))
    assertEquals(mapOf("2026-12-21" to 14.0), kept.at(place, read("2026-12-20")))
  }

  @Test
  fun `each good read keeps what it announces, and the copy of the phone gives it back without network`() = runTest {
    val lorient = Place("Lorient", 47.75, -3.37)
    val answer = base.replaceFirst("{", "{\"forecast_elevation_m\":20,")
    val copies = OfflineCopies(Memory(), kept)
    val online = VigieRepository(baseUrl = "https://example.test", copies = copies, fetch = { url -> if ("/v1/point" in url) answer else throw IOException("not asked") })
    val snapshot = online.load(lorient, emptyList())
    assertEquals(1, snapshot.announced.size)
    val offline = VigieRepository(baseUrl = "https://example.test", copies = copies, fetch = { throw IOException("no network") })
    assertEquals(snapshot.announced, offline.saved(lorient, emptyList())!!.announced)
    offline.keepOnly(emptyList())
    assertTrue(shelf.names().isEmpty())
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRainSeries
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteWeatherResponse
import fr.auxfilsdesidees.vigie.data.SavedRoute
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class OutingsBoardTest {
  private val leave = 1_784_001_600L
  private val nb = '\u00a0'

  @Before fun french() { Lang.sync { "fr" } }

  @After fun back() { Lang.sync { "fr" } }

  private fun trip(cells: List<String>) =
    SavedRoute("r", "Dax → Bayonne", RouteProfile.CAR, emptyList(), emptyList(), 30_000, 1200, cells.mapIndexed { i, c -> RouteSample(i, 43.7, -1.05, null, i * 10_000.0, 0, c, c) })

  private fun rain(mmH: Double) = RouteRainSeries("ok", leave, 5, List(12) { mmH })

  @Test
  fun `the only outing of a place opens at once, its cards come with anything beside it`() {
    assertEquals(Outing.Sea, OutingsBoard.direct(listOf(Outing.Sea), 0))
    assertEquals(Outing.Mountain, OutingsBoard.direct(listOf(Outing.Mountain), 0))
    assertNull(OutingsBoard.direct(listOf(Outing.Sea, Outing.Mountain), 0))
    // A saved trip, or a beach followed elsewhere.
    assertNull(OutingsBoard.direct(listOf(Outing.Sea), 1))
    // A trip alone is a card, and so is nothing at all.
    assertNull(OutingsBoard.direct(emptyList(), 1))
    assertNull(OutingsBoard.direct(emptyList(), 0))
  }

  @Test
  fun `a page knows whether a card opened it`() {
    assertEquals(Outing.Mountain, OutingsBoard.pageOf(OutingsBoard.fromCard(Outing.Mountain)))
    assertEquals(Outing.Sea, OutingsBoard.pageOf("sea"))
    assertNull(OutingsBoard.pageOf(OutingsBoard.CARDS))
    assertNull(OutingsBoard.pageOf(null))
  }

  @Test
  fun `the other places are not awaited when nothing asks for them`() {
    assertEquals(true, OutingsBoard.awaitsOthers(here = true, own = false))
    // The catalogue of this place failed, or it has its own.
    assertEquals(false, OutingsBoard.awaitsOthers(here = false, own = false))
    assertEquals(false, OutingsBoard.awaitsOthers(here = true, own = true))
  }

  @Test
  fun `a place at a beach has the nearest open one of the sea`() {
    fun beach(id: String, lat: Double, sea: Boolean = true, open: Boolean? = true) = NearBeach(id, id, lat, -1.44, sea, 0.0, open)
    val place = Place("Hossegor", 43.66, -1.44)
    assertEquals("near", OutingsBoard.beachAt(place, listOf(beach("far", 43.68), beach("lake", 43.66, sea = false), beach("abroad", 43.661, open = null), beach("near", 43.663)))?.id)
    assertNull(OutingsBoard.beachAt(place, emptyList()))
  }

  @Test
  fun `the rain along a trip is cut where it changes, each passage for half the way to its neighbours`() {
    val weather = RouteWeatherResponse(emptyList(), emptyList(), "", "", rainSoonByCell = mapOf("dry" to rain(0.0), "wet" to rain(3.0)))
    val parts = OutingsBoard.rain(trip(listOf("dry", "dry", "wet", "wet")), weather, leave)
    assertEquals(listOf(15_000.0, 15_000.0), parts.map { it.lengthM })
    assertEquals(listOf(0.0, 3.0), parts.map { it.rainMmH })
  }

  @Test
  fun `a passage that could not be read is not said dry`() {
    val weather = RouteWeatherResponse(emptyList(), emptyList(), "", "", rainSoonByCell = mapOf("dry" to rain(0.0)))
    val parts = OutingsBoard.rain(trip(listOf("dry", "unread")), weather, leave)
    assertEquals(listOf(0.0, null), parts.map { it.rainMmH })
    assertEquals(emptyList<OutingsBoard.Part>(), OutingsBoard.rain(trip(listOf("dry")), weather, leave))
  }

  @Test
  fun `a trip tells its departure and its arrival at the clock of its schedule`() {
    val eight = 1_784_008_800L - Math.floorMod(1_784_008_800L, 86_400L) + 7 * 3600
    assertEquals("départ 8${nb}h" to "arrivée 9${nb}h${nb}20", OutingsBoard.ends(eight, eight - 600, 4800, 3600))
    assertEquals("départ maintenant", OutingsBoard.ends(null, eight, 4800, 3600).first)
    Lang.sync { "en" }
    assertEquals("leaving now" to "arriving at 09:20", OutingsBoard.ends(null, eight, 4800, 3600))
  }
}

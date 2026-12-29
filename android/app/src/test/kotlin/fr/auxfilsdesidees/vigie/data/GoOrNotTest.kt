package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What « J'y vais ou pas ? » is made of; its answers are in `GoOrNotCasesTest`, shared with the site. */
class GoOrNotTest {
  private fun beach(lat: Double, lon: Double, sea: Boolean = true, openSea: Boolean? = true) = NearBeach("b", "Plage", lat, lon, sea, 0.0, openSea)

  @Test
  fun `a place is at a beach within 300 metres, one kept to a hundredth of a degree in its whole square`() {
    // 0.0025 degree of latitude: 278 m; 0.0028: 311 m.
    val town = Place("Biarritz", 43.483, -1.559)
    assertTrue(GoOrNot.atBeach(town, listOf(beach(43.4855, -1.559))))
    assertFalse(GoOrNot.atBeach(town, listOf(beach(43.4858, -1.559))))
    val here = Place("", 43.48, -1.56, here = true)
    assertTrue(GoOrNot.atBeach(here, listOf(beach(43.4849, -1.556))))
    assertFalse(GoOrNot.atBeach(here, listOf(beach(43.4851, -1.56))))
    assertFalse(GoOrNot.atBeach(town, emptyList()))
  }

  @Test
  fun `a closed bay counts, a lake and a beach out of France do not`() {
    val town = Place("Biarritz", 43.483, -1.559)
    assertTrue(GoOrNot.atBeach(town, listOf(beach(43.483, -1.559, openSea = false))))
    assertFalse(GoOrNot.atBeach(town, listOf(beach(43.483, -1.559, sea = false))))
    assertFalse(GoOrNot.atBeach(town, listOf(beach(43.483, -1.559, openSea = null))))
  }

  private fun route(id: String, profile: RouteProfile, samples: Int = 2) =
    SavedRoute(id, id, profile, emptyList(), emptyList(), 1000, 600, List(samples) { RouteSample(it, 43.7, -1.05, null, 0.0, it * 600, "43.7,-1.05", "43.7,-1.05") })

  @Test
  fun `the trip is the first one by car, else the first, and has points to read`() {
    val bike = route("bike", RouteProfile.BIKE)
    val car = route("car", RouteProfile.CAR)
    assertEquals(car, GoOrNot.tripOf(listOf(bike, car, route("second", RouteProfile.CAR))))
    assertEquals(bike, GoOrNot.tripOf(listOf(bike, route("foot", RouteProfile.FOOT))))
    assertNull(GoOrNot.tripOf(emptyList()))
    assertNull(GoOrNot.tripOf(listOf(route("empty", RouteProfile.CAR, samples = 1))))
  }

  private fun storms(next: String) = VigieParser.point("""{"server_utc":1784012400,"utc_offset_s":7200,"current":{},"daily":[],"storms":{"hours":[],"next_24h":$next}}""").stormAhead

  @Test
  fun `the storms of the next 24 hours are read with their level and their peak`() {
    assertEquals(StormAhead("likely", 1784034000), storms("""{"level":"likely","peak_per_100km2":3.1,"peak_to_utc":1784034000}"""))
    assertEquals(StormAhead("strong", null), storms("""{"level":"strong","peak_to_utc":null}"""))
    assertNull(storms("""{"level":"none"}"""))
    assertNull(storms("null"))
    assertNull(VigieParser.point("""{"server_utc":1784012400,"utc_offset_s":7200,"current":{},"daily":[]}""").stormAhead)
  }

  @Test
  fun `the warnings along a route count as read only when the server says so`() {
    fun read(more: String) = RouteRepository.parseWeatherResponse("""{"samples":[]$more}""", RouteProfile.CAR).warningsRead
    assertTrue(read(""","warningsRead":true"""))
    assertFalse(read(""","warningsRead":false"""))
    assertFalse(read(""","warningsRead":null"""))
    assertFalse(read(""))
  }
}

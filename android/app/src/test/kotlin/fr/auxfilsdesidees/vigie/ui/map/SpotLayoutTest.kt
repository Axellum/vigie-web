package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.TownKind
import kotlin.math.abs
import kotlin.math.pow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pills of the beaches of the sea by the zoom, by the rule of the site (`spotLayout.test.ts`): a few, apart, each with its name. The coast is made up. */
class SpotLayoutTest {
  private val room = PillRoom(130f, 33f, 17f)
  private val verdicts = listOf("good", "possible", "poor")

  private fun pin(id: String, place: String?, lat: Double, lon: Double = -1.2, verdict: String = "good") =
    MapPin(id, "Plage $id", place, lat, lon, verdict, verdicts.indexOf(verdict), "1,2 m · 9 s", null)

  /** A coast that runs north to south, a beach every 2 km, three of them to a place. */
  private val coast = List(60) { i -> pin("b$i", "Place ${i / 3}", 45.6 - i * 0.018, -1.2 - i * 0.004, verdicts[(i * 7) % 3]) }

  private fun of(pins: List<MapPin>, followed: Set<String> = emptySet(), beside: Boolean = false) = SpotLayout.of(pins, followed, beside = beside) { room }

  private fun List<SpotPill>.at(zoom: Double) = SpotLayout.at(this, zoom)

  private fun List<SpotPill>.ids() = map { it.id }.sorted()

  private fun followed(name: String, lat: Double, lon: Double = -1.2) = FollowedPlace(Place(name, lat, lon), emptyList())

  private fun shown(pills: List<SpotPill>, zoom: Double, vararg f: FollowedPlace, cities: List<SpotLayout.Taken> = emptyList(), chosen: String? = null) =
    SpotLayout.shown(pills, zoom, f.toList(), { PillRoom(100f, 38f, 10f) }, cities, chosen)

  @Test
  fun `the beaches go by place, the best first, a followed one before, and one without a place is alone`() {
    val pins =
      listOf(
        pin("a", "Lacanau-Océan", 45.0, verdict = "poor"),
        pin("b", "Lacanau Océan", 45.01),
        pin("c", null, 45.01),
        // The same name, far away: another place.
        pin("e", "Lacanau-Océan", 48.0, -4.5),
      )
    assertEquals(listOf(listOf("b", "a"), listOf("c"), listOf("e")), SpotLayout.byPlace(pins).map { g -> g.map { it.id } })
    assertEquals(listOf("a", "b"), SpotLayout.byPlace(pins, setOf("a")).first().map { it.id })
  }

  @Test
  fun `no pill touches another at any zoom, the free room counted`() {
    val pills = of(coast)
    var zoom = 4.0
    while (zoom <= 15) {
      val s = 2.0.pow(zoom)
      val there = pills.at(zoom)
      for ((i, a) in there.withIndex()) for (b in there.drop(i + 1)) {
        val dx = abs(b.x - a.x) * s
        val dy = abs(b.y - a.y) * s
        assertTrue("zoom $zoom: ${a.id} and ${b.id}", dx >= room.w + SpotLayout.gapX(zoom) - 1 || dy >= room.up + room.down + SpotLayout.gapY(zoom) - 1)
      }
      zoom += 0.37
    }
  }

  @Test
  fun `a few from afar and more as the map comes closer, all of them in the end`() {
    val pills = of(coast)
    val counts = listOf(5.0, 7.0, 9.0, 11.0, 13.0, 16.0).map { pills.at(it).size }
    assertEquals(counts.sorted(), counts)
    assertTrue(counts[0] <= 2)
    assertTrue(counts[1] <= 5)
    assertEquals(coast.map { it.id }.sorted(), pills.at(16.0).ids())
    assertEquals(3, pills.at(9.0).first().count)
  }

  @Test
  fun `a pill stays once it is there, until the first of its beaches takes its stead`() {
    val pills = of(coast)
    for (p in pills) {
      if (!p.place) assertEquals(Double.POSITIVE_INFINITY, p.until, 0.0)
      else assertEquals(p.name, p.until, pills.single { !it.place && it.id == p.pin.id }.from, 1e-6)
    }
  }

  @Test
  fun `the room of a place that parts does not go to a neighbour with a better verdict that waited`() {
    val pills = of(listOf(pin("phare", "Phare", 45.0), pin("entre", "Entre", 45 - 0.6 * 0.0645, verdict = "possible"), pin("loin", "Loin", 45 - 0.0645, verdict = "poor")))
    assertEquals(listOf("Loin", "Phare"), pills.at(9.5).map { it.name }.sorted())
    assertEquals(listOf("loin", "phare"), pills.at(SpotLayout.PART_FROM).ids())
    assertEquals(listOf("entre", "loin", "phare"), pills.at(12.0).ids())
  }

  @Test
  fun `a followed beach comes first, whatever its verdict`() {
    val pins = listOf(pin("good", "Ici", 45.0), pin("poor", "Là", 45.05, verdict = "poor"))
    assertEquals(listOf("Ici"), of(pins).at(6.0).map { it.name })
    val pill = of(pins, setOf("poor")).at(6.0).single()
    assertEquals("Là", pill.name)
    assertTrue(pill.starred)
    assertTrue(shown(listOf(pill), 6.0, cities = listOf(SpotLayout.Taken(45.05, -1.2, room))).single().own)
  }

  @Test
  fun `the beaches of a followed place come before those of a better verdict`() {
    val pins = listOf(pin("good", "Bonne", 45.0), pin("poor", "Soorts-Gardée", 45.05, verdict = "poor"))
    val here = followed("Gardée", 45.04)
    val pills = SpotLayout.of(pins, emptySet(), listOf(here)) { room }
    assertEquals(listOf("Soorts-Gardée"), pills.at(6.0).map { it.name })
    assertEquals("Gardée", shown(pills, 6.0, here).single().name)
  }

  private val capbreton = of(listOf(pin("nord", "Capbreton", 43.655), pin("centre", "Capbreton", 43.65), pin("sud", "Capbreton", 43.645, verdict = "poor"), pin("seule", "Labenne", 43.59)))

  @Test
  fun `a pill of the sea stands for the place followed there, with its star, and opens under its name`() {
    val here = followed("Capbreton, Landes, France", 43.64)
    val s = shown(capbreton, 9.5, here).single { it.kept != null }
    assertEquals("Capbreton" to true, s.name to s.star)
    assertEquals(3, s.pill.pins.size)
    assertTrue(SpotLayout.hides(TownInView("kept", "Capbreton", 43.64, -1.2, 0.0, kept = here.key), capbreton.map { it.pin }, shown(capbreton, 9.5, here)))
    // Its name may be longer or shorter than the one of the coast (« Hossegor », « Soorts-Hossegor »), near it only.
    assertEquals("Capbreton-Océan", shown(capbreton, 9.5, followed("Capbreton-Océan", 43.64)).single { it.kept != null }.name)
    assertTrue(shown(capbreton, 9.5, followed("Capbreton", 43.75)).none { it.kept != null })
    // Under another name beside a beach, it is that beach's; farther, it has its own pill, which the beaches leave its room.
    assertEquals("Ma plage", shown(capbreton, 14.0, followed("Ma plage", 43.6455)).single { it.kept != null }.name)
    val beside = shown(capbreton, 9.5, followed("Ailleurs", 43.66))
    assertTrue(beside.none { it.kept != null || it.pill.name == "Capbreton" })
  }

  @Test
  fun `a city keeps its room and its weather, a town leaves its own to the beaches of its name`() {
    assertEquals(listOf("Labenne"), shown(capbreton, 9.5, cities = listOf(SpotLayout.Taken(43.65, -1.2, room))).map { it.name })
    val drawn = shown(capbreton, 9.5)
    val pins = capbreton.map { it.pin }
    fun town(city: Boolean, name: String = "Capbreton") = TownInView("t", name, 43.64, -1.2, 0.0, city = city)
    assertTrue(SpotLayout.hides(town(false), pins, drawn))
    assertFalse(SpotLayout.hides(town(true), pins, drawn))
    assertFalse(SpotLayout.hides(town(false, "Tarnos"), pins, drawn))
    // The weather of a beach of the sea goes, that of another beach stays; and all stay where no beach is drawn.
    fun beach(lat: Double) = TownInView("p", "x", lat, -1.2, 0.0, TownKind.Beach)
    assertTrue(SpotLayout.hides(beach(43.651), pins, drawn))
    assertFalse(SpotLayout.hides(beach(43.7), pins, drawn))
    assertFalse(SpotLayout.hides(beach(43.651), emptyList(), emptyList()))
  }

  @Test
  fun `the great cities have their room from the first zoom, so that no pill leaves when one arrives`() {
    // Beside San Sebastián, that the tiles name from zoom 6 only: it came in before, and left when the city arrived.
    val near = listOf(pin("a", "Biarritz", 43.48, -1.56))
    assertTrue(of(near, beside = true).minOf { it.from } in 7.0..9.0)
    assertTrue(of(near, setOf("a"), beside = true).minOf { it.from } < 4)
    // The weather of the towns turned off, no city is drawn there.
    assertTrue(of(near).minOf { it.from } < 4)
    // Once there, a pill is there at every closer zoom, whenever each city comes in.
    val pills = of(coast, beside = true)
    for (arrives in listOf(3.0, 5.0, 6.0, 7.0)) {
      var before = emptySet<String>()
      var zoom = 3.0
      while (zoom < SpotLayout.PART_FROM) {
        val cities = if (zoom < arrives) emptyList() else SpotLayout.CITIES.map { (lat, lon) -> SpotLayout.Taken(lat, lon, PillRoom(130f, 38f, 10f)) }
        val now = shown(pills, zoom, cities = cities).map { it.pill.id }.toSet()
        assertEquals("zoom $zoom, cities from $arrives", emptySet<String>(), before - now)
        before = now
        zoom += 0.05
      }
    }
  }

  @Test
  fun `a followed place that is not drawn keeps no room, the label of a port does, even from a star`() {
    val far = followed("Ailleurs", 43.66)
    fun names(roomOf: (FollowedPlace) -> PillRoom?) = SpotLayout.shown(capbreton, 9.5, listOf(far), roomOf, emptyList()).map { it.name }
    assertFalse("Capbreton" in names { PillRoom(100f, 38f, 10f) })
    assertTrue("Capbreton" in names { null })
    val here = followed("Capbreton", 43.64)
    val port = SpotLayout.Taken(43.65, -1.2, PillRoom(140f, 20f, 20f), dx = 60f)
    assertTrue(SpotLayout.shown(capbreton, 9.5, listOf(here), { null }, emptyList(), ports = listOf(port)).none { it.pill.place && it.pill.name == "Capbreton" })
  }

  @Test
  fun `the beach whose sheet is open has the star of the place followed there, before its zoom too`() {
    val here = followed("Ma plage", 43.6455)
    assertTrue(SpotLayout.at(capbreton, 9.5).none { it.id == "sud" })
    val open = shown(capbreton, 9.5, here, chosen = "sud").first()
    assertEquals("Ma plage" to true, open.name to open.star)
    assertTrue(open.over.isEmpty())
  }

  @Test
  fun `a town has its room once no pill of the sea will take it`() {
    val pill = of(listOf(pin("a", "Vieux-Boucau", 43.79, -1.4))).first { it.place }
    val room = PillRoom(80f, 38f, 10f)
    fun from(zoom: Double, name: String = "Soustons", kind: TownKind = TownKind.Town) = SpotLayout.freeFrom(listOf(pill), TownInView("t", name, 43.76, -1.36, 0.0, kind), room, zoom)
    val apart = from(pill.from)
    assertTrue(apart > pill.from && apart < pill.until)
    // Before the beach comes, near or far, it waits too: it would leave then.
    for (before in listOf(0.3, 0.6, 2.0)) assertEquals(apart, from(pill.from - before), 1e-6)
    assertEquals(apart, from(apart), 1e-6)
    // The town of these beaches waits until they part: its weather does not turn into their pill. A beach of that name is not that town.
    assertEquals(pill.until, from(pill.from - 2, "Vieux-Boucau-les-Bains"), 1e-6)
    assertEquals(apart, from(pill.from - 2, "Vieux-Boucau", TownKind.Beach), 1e-6)
  }

  @Test
  fun `the beach whose sheet is open is always drawn, over those it would touch`() {
    val drawn = shown(capbreton, 9.5, chosen = "sud")
    assertEquals("Plage sud", drawn.first().name)
    assertTrue(drawn.first().own)
    assertTrue(drawn.none { it.pill.place && it.pill.name == "Capbreton" })
    assertNull(drawn.first().pill.count)
    // A followed place under it leaves it its room, and has its pill back once the sheet is closed.
    val here = followed("Ailleurs", 43.65)
    val open = shown(capbreton, 9.5, here, chosen = "sud")
    assertEquals(setOf(here.key), open.first().over)
    assertTrue(SpotLayout.hides(here.key, open))
    assertFalse(SpotLayout.hides(here.key, shown(capbreton, 9.5, here)))
  }
}

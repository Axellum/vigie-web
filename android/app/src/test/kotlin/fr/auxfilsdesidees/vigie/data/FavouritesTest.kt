package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The star of the sea map, written in the followed places the app already has. Made-up places, never a real home. */
class FavouritesTest {
  private val quiberon = Place("Quiberon", 47.4840, -3.1190, "Bretagne")
  private val biarritz = Place("Biarritz", 43.4832, -1.5586, "Nouvelle-Aquitaine")
  private val grandePlage = CatalogueSpot("plouharnel-la-grande-plage", "La Grande Plage", "Plouharnel", 47.5832, -3.1499)
  private val santocha = CatalogueSpot("capbreton-plage-santocha", "Plage Santocha", "Capbreton", 43.6466, -1.4479)
  private val capbreton = Place("Capbreton", 43.6420, -1.4280, "Nouvelle-Aquitaine")

  private fun choices(vararg places: FollowedPlace, current: Int = 0) = Choices(places.toList(), current)

  @Test
  fun `a spot joins the nearest followed place within 60 km, at the end, and the shown place stays`() {
    val c = choices(FollowedPlace(biarritz, listOf("biarritz-corsaires")), FollowedPlace(quiberon, listOf("quiberon-port-blanc")), current = 0)
    val (next, starred) = Favourites.starSpot(c, grandePlage, town = null)!!
    assertEquals(listOf("quiberon-port-blanc", grandePlage.id), next.places[1].spots)
    assertEquals(listOf("biarritz-corsaires"), next.places[0].spots)
    assertEquals(0, next.current)
    assertEquals(Starred.Joined(grandePlage.id, "La Grande Plage", quiberon.pointKey, "Quiberon"), starred)
  }

  @Test
  fun `a spot far from every followed place comes with its town, which becomes a followed place`() {
    val c = choices(FollowedPlace(quiberon, emptyList()))
    val (next, starred) = Favourites.starSpot(c, santocha, town = capbreton)!!
    assertEquals(2, next.places.size)
    assertEquals(capbreton, next.places[1].place)
    assertEquals(listOf(santocha.id), next.places[1].spots)
    assertEquals(0, next.current)
    assertEquals(Starred.WithPlace(santocha.id, "Plage Santocha", capbreton.pointKey, "Capbreton"), starred)
  }

  @Test
  fun `without a town from the site, the spot's own place and point make the new place`() {
    val (next, _) = Favourites.starSpot(Choices.EMPTY, santocha, town = null)!!
    assertEquals(Place("Capbreton", santocha.lat, santocha.lon), next.places.single().place)
    assertEquals(0, next.current)
  }

  @Test
  fun `a spot followed already, or parked by « Ici », is not starred twice`() {
    val c = choices(FollowedPlace(quiberon, listOf(grandePlage.id)))
    assertNull(Favourites.starSpot(c, grandePlage, null))
    val parked = choices(FollowedPlace(Place("", 47.0, -2.0, here = true), emptyList(), parked = listOf(grandePlage.id)))
    assertNull(Favourites.starSpot(parked, grandePlage, null))
    assertTrue(grandePlage.id in Favourites.spots(parked))
  }

  @Test
  fun `the followed beaches are those of every star, each opened where its place shows it`() {
    val beach = NearBeach("b", "Grande Plage", 43.4840, -1.5590, true, 0.1, true) // vie-privee-ok
    val lake = NearBeach("lake", "Plage du lac", 43.4850, -1.5600, false, 0.2, null) // vie-privee-ok
    val abroad = NearBeach("abroad", "Playa", 43.4860, -1.5610, true, 0.3, null) // vie-privee-ok
    val c =
      choices(
        FollowedPlace(biarritz, emptyList()),
        FollowedPlace(capbreton, listOf(santocha.id, "not-in-the-list")),
        FollowedPlace(Place("Dax", 43.71, -1.05, here = true), emptyList(), parked = listOf(grandePlage.id)),
      )
    val around = { at: Place -> if (at == biarritz) listOf(beach, lake, abroad) else emptyList() }
    val told = Favourites.beaches(c, listOf(grandePlage, santocha), listOf("b", "lake", "abroad", "ski"), around)
    assertEquals(listOf("Biarritz", "Grande Plage", "Plage Santocha", "La Grande Plage"), told.map { it.at.name })
    assertEquals(listOf(biarritz.pointKey, biarritz.pointKey, capbreton.pointKey, null), told.map { it.holder })
    assertEquals(listOf(null, "b", null, null), told.map { it.beachId })
    assertEquals(listOf(null, null, santocha, grandePlage), told.map { it.spot })
    assertEquals(listOf(null, "Biarritz", null, null), told.map { it.near })
    // Nothing read: nothing told. With its spots followed, a place has no beach of the list in Mer.
    assertEquals(emptyList<FollowedBeach>(), Favourites.beaches(c, emptyList(), listOf("b")) { emptyList() })
    val spots = choices(FollowedPlace(biarritz, listOf(santocha.id)))
    assertEquals(listOf("Biarritz"), Favourites.beaches(spots, emptyList(), listOf("b"), around).map { it.at.name })
  }

  @Test
  fun `a followed beach over 60 km away is on the Accueil only where it is asked for`() {
    fun beach(id: String, lat: Double, lon: Double) = FollowedBeach(Place(id, lat, lon), null, beachId = id)
    val dax = Place("Dax", 43.71, -1.05)
    val paris = Place("Paris", 48.86, 2.35)
    val near = beach("near", 43.65, -1.44)
    val royan = beach("royan", 45.62, -1.03)
    val nice = beach("nice", 43.69, 7.26)
    val all = listOf(nice, royan, near)
    fun shown(place: Place, vararg afar: String) = GoOrNot.followedBeach(place, false, GoOrNot.onHome(place, all, afar.toSet()))?.beachId
    // within 60 km, by itself; from Paris, none
    assertEquals("near", shown(dax))
    assertNull(shown(paris))
    // the one asked for is there from Paris, though another followed one is nearer
    assertEquals("near", shown(paris, "near"))
    assertEquals("royan", shown(paris, "near", "royan"))
    // one kept from afar does not take the place of one that is near
    assertEquals("near", shown(dax, "nice"))
    // the settings offer those that are far, once each, the nearest first
    fun offered(place: Place, vararg afar: String, here: Boolean = true) = GoOrNot.far(place, all + nice, afar.toSet(), here).map { it.first.beachId }
    assertEquals(listOf("royan", "nice"), offered(dax))
    assertEquals(listOf("royan", "near", "nice"), offered(paris))
    // one that is kept can be taken back from anywhere: near it, at a beach, or where the Accueil has no answer
    assertEquals(listOf("near", "royan", "nice"), offered(dax, "near"))
    assertEquals(listOf("near"), offered(dax, "near", here = false))
    assertEquals(emptyList<String>(), offered(paris, here = false))
    // at the edge: 60 km is near, a little more is not
    val edge = 60 / Geo.km(0.0, 0.0, 1.0, 0.0)
    assertEquals(1, GoOrNot.onHome(Place("", 0.0, 0.0), listOf(beach("in", edge - 1e-6, 0.0), beach("out", edge + 1e-4, 0.0)), emptySet()).size)
  }

  @Test
  fun `a beach is kept from afar under its own id, a followed place under its point`() {
    val at = Place("Plage", 43.4832, -1.5586) // vie-privee-ok
    assertEquals(santocha.id, FollowedBeach(at, "x", spot = santocha).key)
    assertEquals("b", FollowedBeach(at, "x", beachId = "b").key)
    assertEquals(FollowedPlace(at, emptyList()).key, FollowedBeach(at, "x").key)
  }

  @Test
  fun `the star taken away from a spot takes it from wherever it is, the places stay`() {
    val c = choices(FollowedPlace(quiberon, listOf("a", grandePlage.id)), FollowedPlace(Place("", 47.0, -2.0, here = true), listOf("b"), parked = listOf(grandePlage.id)))
    val next = Favourites.unstarSpot(c, grandePlage.id)
    assertEquals(listOf("a"), next.places[0].spots)
    assertEquals(emptyList<String>(), next.places[1].parked)
    assertEquals(2, next.places.size)
  }

  @Test
  fun `a town is followed alone, once, and « Annuler » takes it away`() {
    val c = choices(FollowedPlace(quiberon, listOf("a")))
    val (next, starred) = Favourites.starTown(c, biarritz)!!
    assertEquals(FollowedPlace(biarritz, emptyList()), next.places[1])
    assertEquals(0, next.current)
    assertEquals(Starred.Town(biarritz.pointKey, "Biarritz"), starred)
    assertNull(Favourites.starTown(next, biarritz))
    assertEquals(c, Favourites.undo(next, starred))
  }

  @Test
  fun `« Annuler » takes away the spot that joined, or the place that came with it`() {
    val c = choices(FollowedPlace(quiberon, listOf("a")))
    val (joined, j) = Favourites.starSpot(c, grandePlage, null)!!
    assertEquals(c, Favourites.undo(joined, j))
    val (withPlace, w) = Favourites.starSpot(c, santocha, capbreton)!!
    assertEquals(c, Favourites.undo(withPlace, w))
  }

  @Test
  fun `the map marks the followed places, not « Ici » nor a place without a name`() {
    val c = choices(FollowedPlace(quiberon, emptyList()), FollowedPlace(Place("Sainte-Anne", 14.4, -60.9, here = true), emptyList()), FollowedPlace(Place("", 1.0, 1.0), emptyList()))
    assertEquals(listOf("Quiberon"), Favourites.places(c).map { it.place.name })
    assertEquals(quiberon.pointKey, Favourites.placeAt(c, quiberon.copy(name = "autre"))?.key)
    assertNull(Favourites.placeAt(c, Place("Sainte-Anne", 14.4, -60.9)))
  }

  @Test
  fun `the followed ski areas are the starred ones around a followed place, else the one it is at`() {
    fun area(id: String, lat: Double, country: String = "FR") = SkiArea(id, id, lat, 6.45, 0.0, 1000, 2000, null, country = country)
    val near = area("near", 45.91)
    val star = area("star", 46.0)
    val village = FollowedPlace(Place("Village", 45.9, 6.45), emptyList())
    val here = FollowedPlace(Place("Ici", 45.9, 6.45, here = true), emptyList())
    fun told(f: FollowedPlace, vararg kept: String, areas: List<SkiArea> = listOf(near, star)) = Favourites.mountains(Choices(listOf(f), 0), kept.toList()) { areas }.map { listOf(it.area.id, it.key, it.holder) }
    assertEquals(listOf(listOf("near", village.key, village.key)), told(village))
    assertEquals(listOf(listOf("star", "star", village.key)), told(village, "star"))
    // « Ici » goes where the phone is: only a star follows from there.
    assertEquals(emptyList<List<String>>(), told(here))
    assertEquals(listOf(listOf("star", "star", here.key)), told(here, "star"))
    assertEquals(emptyList<List<String>>(), told(village, "abroad", areas = listOf(area("abroad", 45.9, "CH"))))
    val (from, afar) = Place("Paris", 48.85, 2.35) to Favourites.mountains(Choices(listOf(village), 0), listOf("star")) { listOf(star) }
    assertEquals(emptyList<FollowedArea>(), GoOrNot.onHome(from, afar, emptySet()))
    assertEquals(afar, GoOrNot.onHome(from, afar, setOf("star")))
    assertEquals(afar, GoOrNot.onHome(Place("Annecy", 45.9, 6.13), afar, emptySet()))
  }
}

package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The places kept from the map (as the Home Assistant card's, ADR 0081 of the API): a name, one of six pictures, the house
 * making a place « ma maison », first of the list and the only one; kept on the phone with the other places.
 */
class KeptPlacesTest {
  private val here = FollowedPlace(Place("Sainte-Anne", 47.7, -3.3, here = true), emptyList())
  private val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37, "Brittany"), listOf("le-pouldu-plage-du-kerou"))
  private val paris = FollowedPlace(Place("Paris", 48.8534, 2.3488), emptyList())
  private val point = Place("  Coin de pêche  ", 47.6913, -3.3561, "Morbihan")
  private val at = 1_797_000_000L

  @Test
  fun `a place kept where the phone is stays there beside « Ici », with the spots near it`() {
    val kept = Choices(listOf(here, paris), 0).keep(Place("Maison", here.place.lat, here.place.lon), PlaceIcon.Home, null, listOf("a", "b"))!!
    val home = kept.currentPlace!!
    assertEquals("Maison", home.place.name)
    assertFalse(home.place.here)
    assertTrue(home.home)
    assertNull(home.keptUtc)
    assertEquals(listOf("a", "b"), home.spots)
    assertEquals(home.key, kept.places.first().key)
    assertEquals(here, kept.herePlace)
    assertNull(kept.keep(Place("Encore", here.place.lat, here.place.lon), PlaceIcon.Pin, null))
  }

  @Test
  fun `a point kept is followed alone under its name, with its picture and its day, and shown`() {
    val c = Choices(listOf(here, lorient), 0).keep(point, PlaceIcon.Fish, at)!!
    assertEquals(3, c.places.size)
    val kept = c.places[2]
    assertEquals("Coin de pêche", kept.place.name)
    assertEquals(PlaceIcon.Fish, kept.icon)
    assertEquals(at, kept.keptUtc)
    assertTrue(kept.spots.isEmpty())
    assertEquals(2, c.current)
    // A second point at the same place is refused, as a second town.
    assertNull(c.keep(point.copy(name = "Encore"), PlaceIcon.Pin, at))
  }

  @Test
  fun `the house makes « ma maison », first of the list and the only one, the place shown staying shown`() {
    val start = Choices(listOf(here, lorient, paris), 1)
    val home = start.keep(Place("Maison", 47.72, -3.35), PlaceIcon.Home, at)!!
    assertEquals("Maison", home.places[0].place.name)
    assertTrue(home.places[0].home)
    assertEquals(listOf("Maison", "Sainte-Anne", "Lorient", "Paris"), home.places.map { it.place.name })
    // The place kept is the one shown.
    assertEquals(0, home.current)
    // Paris takes the house: the one of before goes back to the pin, Paris goes first, and the shown place (« Maison ») stays shown.
    val moved = home.mark(paris.key, "Paris", PlaceIcon.Home)
    assertEquals(listOf("Paris", "Maison", "Sainte-Anne", "Lorient"), moved.places.map { it.place.name })
    assertEquals(listOf(PlaceIcon.Home, PlaceIcon.Pin, null, null), moved.places.map { it.icon })
    assertEquals("Maison", moved.currentPlace?.place?.name)
  }

  @Test
  fun `the order the user gave stays when a name changes or a point of the map is kept`() {
    val home = Choices(listOf(here, lorient, paris), 1).keep(Place("Maison", 47.72, -3.35), PlaceIcon.Home, at)!!.move(0, 2)
    val order = listOf("Sainte-Anne", "Lorient", "Maison", "Paris")
    assertEquals(order, home.places.map { it.place.name })
    assertEquals(order.map { if (it == "Paris") "Ville" else it }, home.mark(paris.key, "Ville", PlaceIcon.Star).places.map { it.place.name })
    assertEquals(order, home.mark(home.places[2].key, "Maison", PlaceIcon.Home).places.map { it.place.name })
    assertEquals(order + "Pointe", home.keep(Place("Pointe", 46.1, -1.2), PlaceIcon.Pin, at)!!.places.map { it.place.name })
  }

  @Test
  fun `the name and the picture change, a blank name keeps the name, « Ici » takes neither`() {
    val c = Choices(listOf(here, lorient), 1)
    val named = c.mark(lorient.key, "  Chez mamie ", PlaceIcon.Star)
    assertEquals("Chez mamie", named.places[1].place.name)
    assertEquals(PlaceIcon.Star, named.places[1].icon)
    assertEquals("Lorient", c.mark(lorient.key, "   ", PlaceIcon.Waves).places[1].place.name)
    assertSame(c, c.mark(here.key, "Maison", PlaceIcon.Home))
    // Forty characters at most.
    assertEquals(Choices.NAME_MAX, c.mark(lorient.key, "x".repeat(60), PlaceIcon.Pin).places[1].place.name.length)
  }

  @Test
  fun `the picture and the day are kept on the phone, and a place of before reads without them`() {
    val kv = Memory()
    val choices = Choices(listOf(here, lorient), 0).keep(point, PlaceIcon.Mountain, at)!!.mark(lorient.key, "Lorient", PlaceIcon.Home)
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    val text = """{"current":0,"places":[{"name":"Paris","lat":48.85,"lon":2.35,"spots":[]},""" +
      """{"name":"","lat":47.7,"lon":-3.3,"spots":[],"here":true,"icon":"home","kept":5},""" +
      """{"name":"Ailleurs","lat":45.0,"lon":1.0,"spots":[],"icon":"boat"}]}"""
    val read = PlacesStore.decode(text)!!
    assertNull(read.places[0].icon)
    // « Ici » has the phone's picture; a picture this version does not know reads as none.
    assertNull(read.places[1].icon)
    assertNull(read.places[1].keptUtc)
    assertNull(read.places[2].icon)
  }

  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }
}

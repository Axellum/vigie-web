package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The user's choices: kept as they were given, changed without ever losing or doubling a place or a spot. */
class PlacesStoreTest {
  private val lorient = FollowedPlace(Place("Lorient", 47.75, -3.37, "Brittany"), listOf("le-pouldu-plage-du-kerou", "plouharnel-la-grande-plage"))
  private val quiberon = FollowedPlace(Place("Quiberon", 47.4837, -3.1199, "Brittany"), emptyList())
  private val paris = FollowedPlace(Place("Paris", 48.8534, 2.3488), emptyList())

  private class Memory : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  @Test
  fun `the choices come back as they were saved`() {
    val kv = Memory()
    val choices = Choices(listOf(lorient, quiberon, paris), 1)
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
  }

  @Test
  fun `a rain alert is kept with its place, switched off or not, and « Ici » never keeps one`() {
    val kv = Memory()
    val choices = Choices(listOf(lorient, quiberon, paris), 0).rain(0, RainAlert(10)).rain(2, RainAlert(30, on = false))
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    // A text from a version that wrote a rain alert on « Ici » (none did) reads without it, and a lead time it does not know is 15.
    val text = """{"current":0,"places":[{"name":"","lat":47.7,"lon":-3.3,"spots":[],"here":true,"rain":{"lead":10}},""" +
      """{"name":"Paris","lat":48.85,"lon":2.35,"spots":[],"rain":{"lead":7}}]}"""
    val read = PlacesStore.decode(text)!!
    assertNull(read.places[0].rain)
    assertEquals(RainAlert(15), read.places[1].rain)
    // « Ma position » of before becomes « Ici »: its rain alert goes.
    val old = Choices(listOf(FollowedPlace(Place("Ma position", 47.7, -3.3), emptyList(), rain = RainAlert())), 0)
    assertNull(old.adoptHere(setOf("Ma position")).places[0].rain)
  }

  @Test
  fun `nothing saved or an unreadable text reads as no choice`() {
    assertEquals(Choices.EMPTY, PlacesStore(Memory()).load())
    val kv = Memory().apply { map["followed_places"] = "{not json" }
    assertEquals(Choices.EMPTY, PlacesStore(kv).load())
    assertNull(PlacesStore.decode("[1, 2]"))
  }

  @Test
  fun `a saved current place beyond the list falls back inside it`() {
    val text = PlacesStore.encode(Choices(listOf(lorient), 5))
    assertEquals(0, PlacesStore.decode(text)!!.current)
  }

  @Test
  fun `adding shows the new place and refuses a second one at the same point`() {
    val one = Choices.EMPTY.add(lorient)!!
    assertEquals(0, one.current)
    val two = one.add(quiberon)!!
    assertEquals(listOf("Lorient", "Quiberon"), two.places.map { it.place.name })
    assertEquals(1, two.current)
    assertNull(two.add(FollowedPlace(Place("Lorient again", 47.75, -3.37), emptyList())))
  }

  @Test
  fun `removing keeps the same place shown when it can`() {
    val three = Choices(listOf(lorient, quiberon, paris), 2)
    assertEquals(Choices(listOf(quiberon, paris), 1), three.remove(0))
    assertEquals(Choices(listOf(lorient, quiberon), 1), three.remove(2))
    assertEquals(Choices(listOf(lorient, paris), 1), Choices(listOf(lorient, quiberon, paris), 1).remove(1))
    assertEquals(three, three.remove(7))
  }

  @Test
  fun `the star puts a spot first, following never doubles it, unfollowing removes it`() {
    val c = Choices(listOf(lorient, quiberon), 0)
    assertEquals(listOf("plouharnel-la-grande-plage", "le-pouldu-plage-du-kerou"), c.star(0, "plouharnel-la-grande-plage").places[0].spots)
    assertEquals(lorient.spots, c.follow(0, "le-pouldu-plage-du-kerou").places[0].spots)
    assertEquals(listOf("beuzec-plage-de-la-torche"), c.follow(1, "beuzec-plage-de-la-torche").places[1].spots)
    assertEquals(listOf("plouharnel-la-grande-plage"), c.unfollow(0, "le-pouldu-plage-du-kerou").places[0].spots)
    assertEquals(lorient, c.unfollow(1, "x").places[0])
  }

  @Test
  fun `a bell is kept with its place and only the places with one are told`() {
    val kv = Memory()
    val c = Choices(listOf(lorient, quiberon, paris), 0).bell(1, Bell.ORANGE).bell(2, Bell.RED)
    assertEquals(listOf("Quiberon", "Paris"), c.belled.map { it.place.name })
    PlacesStore(kv).save(c)
    assertEquals(c, PlacesStore(kv).load())
    assertEquals(listOf("Paris"), c.bell(1, null).belled.map { it.place.name })
    assertEquals(c, c.bell(9, Bell.YELLOW))
  }

  @Test
  fun `a bell the app does not know reads as none, and a text from before the bells reads the same`() {
    val text = """{"current":0,"places":[{"name":"Lorient","lat":47.75,"lon":-3.37,"spots":[],"bell":"PURPLE"}]}"""
    assertNull(PlacesStore.decode(text)!!.places[0].bell)
    val before = """{"current":0,"places":[{"name":"Lorient","lat":47.75,"lon":-3.37,"spots":[]}]}"""
    assertNull(PlacesStore.decode(before)!!.places[0].bell)
  }

  private val here = FollowedPlace(Place("Sainte-Anne", 14.44, -60.88, "Martinique", here = true), emptyList(), Bell.YELLOW)
  private val journey =
    Travel(
      last = Mark("Martinique", "Sainte-Anne", 14.44, -60.88, -14400),
      home = Mark("Bretagne", "Lorient", 47.75, -3.37, 3600),
      there = "Martinique",
      card = TravelCard.WELCOME,
      belled = "Martinique",
    )

  @Test
  fun `a journey of « Ici » comes back as it was saved, and the places of before read without one`() {
    val kv = Memory()
    val choices = Choices(listOf(lorient, here), 1, journey)
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    val before = """{"current":0,"places":[{"name":"","lat":14.44,"lon":-60.88,"spots":[],"here":true}]}"""
    assertEquals(Travel.NONE, PlacesStore.decode(before)!!.travel)
    // Without « Ici », a journey read back is dropped; a part that does not read too, never the places.
    assertEquals(Travel.NONE, PlacesStore.decode(PlacesStore.encode(Choices(listOf(lorient), 0, journey)))!!.travel)
    val broken = PlacesStore.encode(Choices(listOf(here), 0, journey)).replace("\"home\":{\"territory\":\"Bretagne\"", "\"home\":{\"territory\":null")
    val read = PlacesStore.decode(broken)!!
    assertEquals(listOf(here), read.places)
    assertEquals(Travel(last = journey.last), read.travel)
  }

  @Test
  fun `adding, starring and removing keep the journey, removing « Ici » forgets it`() {
    val choices = Choices(listOf(lorient, here), 0, journey)
    assertEquals(journey, choices.add(quiberon)!!.travel)
    assertEquals(journey, choices.remove(0).travel)
    assertEquals(Travel.NONE, choices.remove(1).travel)
    assertEquals(journey, choices.useHere(Place("", 14.6, -61.07, here = true), emptyList()).travel)
  }
}

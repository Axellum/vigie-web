package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
  fun `the aurora is kept with its place, its level and the night, and « Ici » never keeps it`() {
    val kv = Memory()
    val choices =
      Choices(listOf(lorient, quiberon, paris), 0).aurora(0, AuroraAlert()).aurora(1, AuroraAlert(AuroraAlert.LIKELY, night = true))
        .aurora(2, AuroraAlert(on = false))
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    assertEquals(listOf(lorient, quiberon, paris).map { it.place }, choices.auroras.map { it.place })
    assertEquals(listOf(lorient, quiberon).map { it.place }, choices.aurorasOn.map { it.place })
    assertEquals(2, choices.alertsOn)
    // A text with an aurora on « Ici » (none is written) reads without it; a level it does not know is « possible », the
    // night off unless it says true.
    val text = """{"current":0,"places":[{"name":"","lat":47.7,"lon":-3.3,"spots":[],"here":true,"aurora":{"level":"likely"}},""" +
      """{"name":"Paris","lat":48.85,"lon":2.35,"spots":[],"aurora":{"level":"sure","night":"yes","on":false}}]}"""
    val read = PlacesStore.decode(text)!!
    assertNull(read.places[0].aurora)
    assertEquals(AuroraAlert(AuroraAlert.POSSIBLE, night = false, on = false), read.places[1].aurora)
    // « Ma position » of before becomes « Ici »: its aurora goes.
    val old = Choices(listOf(FollowedPlace(Place("Ma position", 47.7, -3.3), emptyList(), aurora = AuroraAlert())), 0)
    assertNull(old.adoptHere(setOf("Ma position")).places[0].aurora)
  }

  @Test
  fun `the gusts and the hail are kept with their place, switched off or not, and « Ici » never keeps them`() {
    val kv = Memory()
    val choices = Choices(listOf(lorient, quiberon, paris), 0).gusts(0, GustAlert(90)).hail(0, HailAlert()).gusts(2, GustAlert(on = false))
      .hail(1, HailAlert(on = false))
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    assertEquals(listOf(lorient, paris).map { it.place }, choices.gusted.map { it.place })
    assertEquals(listOf(lorient.place), choices.gustsOn.map { it.place })
    assertEquals(listOf(lorient.place), choices.hailOn.map { it.place })
    assertEquals(2, choices.alertsOn)
    // A text with a gust alert on « Ici » (none is written) reads without it, and a threshold it does not know is 70.
    val text = """{"current":0,"places":[{"name":"","lat":47.7,"lon":-3.3,"spots":[],"here":true,"gusts":{"kmh":80},"hail":{}},""" +
      """{"name":"Paris","lat":48.85,"lon":2.35,"spots":[],"gusts":{"kmh":75,"on":false},"hail":{"on":false}}]}"""
    val read = PlacesStore.decode(text)!!
    assertNull(read.places[0].gusts)
    assertNull(read.places[0].hail)
    assertEquals(GustAlert(70, on = false), read.places[1].gusts)
    assertEquals(HailAlert(on = false), read.places[1].hail)
    // « Ma position » of before becomes « Ici »: its gusts and hail go.
    val old = Choices(listOf(FollowedPlace(Place("Ma position", 47.7, -3.3), emptyList(), gusts = GustAlert(), hail = HailAlert())), 0)
    val adopted = old.adoptHere(setOf("Ma position")).places[0]
    assertNull(adopted.gusts)
    assertNull(adopted.hail)
  }

  @Test
  fun `the alerts on a spot and on an area are kept with their settings, and one that does not read is dropped`() {
    val spot = AlertTarget("plouharnel-la-grande-plage", "La Grande Plage", 47.58, -3.13)
    val area = AlertTarget("ski-cauterets-e610", "Cauterets", 42.8897, -0.1146)
    val kv = Memory()
    val choices =
      Choices(listOf(lorient), 0)
        .slot(SlotAlert.slotKey(spot.id, "surf"), SlotAlert(spot, "surf", evening = false))
        .slot(SlotAlert.slotKey(spot.id, "boat"), SlotAlert(spot, "boat", on = false))
        .snow(SnowAlert.snowKey(area.id), SnowAlert(area, 30, topM = 2420))
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    // A text from before the alerts on spots reads with none; a slot without a target or with no round is dropped or mended.
    assertEquals(emptyList<SlotAlert>(), PlacesStore.decode("""{"current":0,"places":[]}""")!!.slots)
    val text = """{"current":0,"places":[],"slots":[{"activity":"surf"},{"target":{"id":"a","lat":1,"lon":2},"activity":"kite",""" +
      """"evening":false,"morning":false}],"snows":[{"target":{"id":"b","name":"B","lat":1,"lon":2},"cm":12}]}"""
    val read = PlacesStore.decode(text)!!
    assertEquals(listOf(SlotAlert(AlertTarget("a", "a", 1.0, 2.0), "kite", evening = true, morning = false)), read.slots)
    assertEquals(15, read.snows.single().thresholdCm)
  }

  @Test
  fun `an alert on a spot needs a round, replaces the one of the same spot and activity, and goes when removed`() {
    val spot = AlertTarget("plouharnel-la-grande-plage", "La Grande Plage", 47.58, -3.13)
    val surf = SlotAlert(spot, "surf")
    val c = Choices(listOf(lorient), 0).slot(surf.key, surf)
    assertEquals(c, c.slot(surf.key, surf.copy(evening = false, morning = false)))
    assertEquals(listOf(surf.copy(morning = false)), c.slot(surf.key, surf.copy(morning = false)).slots)
    assertEquals(2, c.slot("x", SlotAlert(spot, "kite")).slots.size)
    assertEquals(emptyList<SlotAlert>(), c.slot(surf.key, null).slots)
    assertEquals(1, c.alertsOn)
    assertEquals(0, c.slot(surf.key, surf.copy(on = false)).alertsOn)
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

  @Test
  fun `FollowedPlace told matches Choices sent across bells and all place alerts`() {
    val base = Place("Lorient", 47.75, -3.37)
    val none = FollowedPlace(base, emptyList())
    val belled = FollowedPlace(base, emptyList(), bell = Bell.YELLOW)
    val rainOn = FollowedPlace(base, emptyList(), rain = RainAlert(on = true))
    val rainOff = FollowedPlace(base, emptyList(), rain = RainAlert(on = false))
    val gustsOn = FollowedPlace(base, emptyList(), gusts = GustAlert(on = true))
    val gustsOff = FollowedPlace(base, emptyList(), gusts = GustAlert(on = false))
    val hailOn = FollowedPlace(base, emptyList(), hail = HailAlert(on = true))
    val hailOff = FollowedPlace(base, emptyList(), hail = HailAlert(on = false))
    val auroraOn = FollowedPlace(base, emptyList(), aurora = AuroraAlert(on = true))
    val auroraOff = FollowedPlace(base, emptyList(), aurora = AuroraAlert(on = false))
    val hereAlerted = FollowedPlace(Place("Ici", 47.75, -3.37, here = true), emptyList(), gusts = GustAlert(on = true))
    val hereBelled = FollowedPlace(Place("Ici", 47.75, -3.37, here = true), emptyList(), bell = Bell.ORANGE)

    assertFalse(none.told)
    assertTrue(belled.told)
    assertTrue(rainOn.told)
    assertFalse(rainOff.told)
    assertTrue(gustsOn.told)
    assertFalse(gustsOff.told)
    assertTrue(hailOn.told)
    assertFalse(hailOff.told)
    assertTrue(auroraOn.told)
    assertFalse(auroraOff.told)
    assertFalse(hereAlerted.told)
    assertTrue(hereBelled.told)

    val all = listOf(none, belled, rainOn, rainOff, gustsOn, gustsOff, hailOn, hailOff, auroraOn, auroraOff, hereAlerted, hereBelled)
    assertEquals(all.filter { it.told }, Choices(all, 0).sent)
  }

  @Test
  fun `the picture chosen for a place is kept with it, « Ici » too`() {
    val kv = Memory()
    val photo = PlacePicture.Photo("0f8fad5b-d9cb-469f-a165-70867728950e.jpg")
    val here = FollowedPlace(Place("", 47.7, -3.3, here = true), emptyList())
    val choices = Choices(listOf(here, lorient, quiberon), 0).picture(here.key, photo).picture(lorient.key, PlacePicture.Drawing("la-clusaz"))
    PlacesStore(kv).save(choices)
    assertEquals(choices, PlacesStore(kv).load())
    assertEquals(setOf(photo.file), choices.photos)
    assertNull(choices.places[2].picture)
    val named = choices.mark(lorient.key, "Maison", PlaceIcon.Pin)
    assertEquals(PlacePicture.Drawing("la-clusaz"), named.places.first { it.place.lat == lorient.place.lat }.picture)
    assertEquals(emptySet<String>(), choices.picture(here.key, null).photos)
  }

  @Test
  fun `a list written before the pictures reads as it was, and no name leads out of the folder of the photos`() {
    val read = PlacesStore.decode("""{"current":0,"places":[{"name":"Paris","lat":48.85,"lon":2.35,"spots":[]}]}""")!!
    assertNull(read.places[0].picture)
    // What cannot be read says nothing of the photos: none is let go of.
    val kv = Memory()
    assertEquals(emptySet<String>(), PlacesStore(kv).photos())
    PlacesStore(kv).save(Choices(listOf(paris), 0).picture(paris.key, PlacePicture.Photo("a.jpg")))
    assertEquals(setOf("a.jpg"), PlacesStore(kv).photos())
    kv.map.keys.toList().forEach { kv.map[it] = "{" }
    assertNull(PlacesStore(kv).photos())
    for (bad in listOf("", "photo:", "photo:../settings.jpg", "photo:a/b.jpg", "photo:a.png", "drawing:../x", "drawing:", "other:x")) assertNull(bad, PlacePicture.of(bad))
    for (p in listOf(PlacePicture.Drawing("etretat"), PlacePicture.Photo("a-1.jpg"))) assertEquals(p, PlacePicture.of(p.wire))
  }
}

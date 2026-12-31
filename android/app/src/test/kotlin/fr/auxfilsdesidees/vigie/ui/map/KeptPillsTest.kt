package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.SnowMark
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownNowRow
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The followed places among the pills of the map: one place, one pill, by the rule of the site (`keptPlaces.test.ts`). The points are those of public places, some of them moved. */
class KeptPillsTest {
  private val valloire = TownPlace("ski-valloire", "Valloire", 45.1438, 6.4309, TownKind.SkiArea, "ski-valloire", 28, 1000.0) // vie-privee-ok: a public place
  private val north = TownPlace("beach-north", "Plage Centrale", 43.6622, -1.4442, TownKind.Beach) // vie-privee-ok: a public place
  private val south = TownPlace("beach-south", "Plage Centrale", 43.6514, -1.4465, TownKind.Beach) // vie-privee-ok: a public place
  private val places = listOf(valloire, north, south)
  private val valmeinier = town("Valmeinier", 45.188, 6.334)
  private val capbreton = town("Capbreton", 43.6424, -1.4312) // vie-privee-ok: a public place
  private val all = listOf(valmeinier, capbreton) + places.map(::known)

  private fun town(name: String, lat: Double, lon: Double) = TownPool.Known(TownInView("$name@$lat,$lon", name, lat, lon, 1_010_000.0), 6.0, 9.0)

  private fun known(p: TownPlace) = TownPool.Known(TownInView(p.id, p.name, p.lat, p.lon, 2e6, p.kind, p.placeId), 9.0, 9.0)

  private fun followed(name: String, lat: Double, lon: Double) = FollowedPlace(Place(name, lat, lon), emptyList())

  private fun merged(list: List<TownPool.Known>, vararg f: FollowedPlace) = KeptPills.merge(list, f.toList(), places).map { it.town }

  private fun List<TownInView>.names() = map { (if (it.kept != null) "* " else "") + it.name }

  @Test
  fun `it stands for the ski area of its name, a kilometre and a half away, and hides the village of that name`() {
    val list = merged(all + town("Valloire", 45.1579, 6.4287), followed("Valloire", 45.158, 6.429)) // vie-privee-ok: a public place
    assertEquals(listOf("* Valloire", "Valmeinier", "Capbreton", "Plage Centrale", "Plage Centrale"), list.names())
    val own = list.first()
    assertEquals(TownKind.SkiArea, own.kind)
    assertEquals("ski-valloire", own.of)
    assertEquals("its own point", 45.158 to 6.429, own.lat to own.lon)
    assertEquals("the name of the base map", 45.1579 to 6.4287, own.hides) // vie-privee-ok: a public place
    // Close to the map, the middle of the ski area is out of view: its snow all the same.
    assertEquals("ski-valloire", merged(emptyList(), followed("Valloire", 45.158, 6.429)).single().of)
  }

  @Test
  fun `followed on the site, the region and the country go from its name, and a dash is a space`() {
    val list = merged(all, followed("Valloire, Savoie, France", 45.16, 6.43))
    assertEquals(listOf("* Valloire", "Valmeinier", "Capbreton", "Plage Centrale", "Plage Centrale"), list.names())
    assertEquals("ski-valloire", list.first().of)
    assertEquals("its label too", listOf("Valloire"), KeptPills.labelled(listOf(followed("Valloire, Savoie, France", 45.16, 6.43)), TownWeatherModel.State(zoom = 2.0)).map { it.place.name })
    val grand = TownPlace("ski-grand", "Le Grand Bornand", 45.95, 6.45, TownKind.SkiArea, "ski-grand")
    assertEquals("ski-grand", KeptPills.merge(emptyList(), listOf(followed("Le Grand-Bornand", 45.92, 6.43)), listOf(grand)).single().town.of)
    assertEquals("ski-grand", KeptPills.merge(emptyList(), listOf(followed("le grand–bornand", 45.92, 6.43)), listOf(grand)).single().town.of)
    val huez = TownPlace("ski-huez", "Alpe d'Huez", 45.12, 6.08, TownKind.SkiArea, "ski-huez")
    assertEquals("ski-huez", KeptPills.merge(emptyList(), listOf(followed("Alpe d’Huez", 45.09, 6.06)), listOf(huez)).single().town.of)
    for ((said, name) in
      listOf(
        "Capbreton, Landes, France" to "Capbreton",
        "Monaco, Monaco" to "Monaco",
        "Capbreton, maison" to "Capbreton, maison",
        ", , " to ", , ",
        "43,66° N, 1,44° O" to "43,66° N, 1,44° O",
      )) assertEquals(name, KeptPills.pillName(said))
  }

  @Test
  fun `under a name of one's own it stands for the place it was put on`() {
    val list = merged(all, followed("Notre chalet", 45.144, 6.431), followed("Notre plage", 43.6515, -1.446), followed("Maison", 43.642, -1.431))
    assertEquals(listOf("* Notre chalet", "* Notre plage", "* Maison", "Valmeinier", "Plage Centrale"), list.names())
    assertEquals(listOf(TownKind.SkiArea, TownKind.Beach, TownKind.Town), list.take(3).map { it.kind })
    assertEquals(listOf("ski-valloire", "beach-south", null), list.take(3).map { it.of })
    assertEquals("the other beach of that name stays", "beach-north", list.last().id)
  }

  @Test
  fun `on a beach under the name of its town, it is the beach, and the town has no second pill`() {
    val list = merged(all, followed("Capbreton", south.lat, south.lon))
    assertEquals(listOf("* Capbreton", "Valmeinier", "Valloire", "Plage Centrale"), list.names())
    assertEquals("beach-south", list.first().of)
  }

  @Test
  fun `in a ski area away from its middle it has its snow, and the ski area keeps its pill`() {
    val list = merged(listOf(known(valloire)), followed("Notre chalet", 45.158, 6.429))
    assertEquals(listOf("* Notre chalet", "Valloire"), list.names())
    assertEquals("ski-valloire", list.first().of)
  }

  @Test
  fun `elsewhere, or named as a town some way out of it, no other pill goes`() {
    for (f in listOf(followed("Cabane", 43.6, -1.3), followed("Capbreton", 43.606, -1.4), followed("Valloire", 43.6, -1.3))) {
      val list = merged(all, f)
      assertEquals(listOf("* ${f.place.name}") + all.map { it.town.name }, list.names())
      assertNull(list.first().of)
      assertNull(list.first().hides)
    }
    assertEquals(all, KeptPills.merge(all, emptyList(), places))
  }

  @Test
  fun `one taken from the account, kept to a hundredth of a degree, is the place of that node`() {
    val far = town("Capbreton", 43.6446, -1.4338) // 0.6 km away, the same node, vie-privee-ok: a public place
    assertEquals(listOf("* Maison"), merged(listOf(far), followed("Maison", 43.64, -1.43)).names())
    assertEquals(listOf("* Maison", "Capbreton"), merged(listOf(far), followed("Maison", 43.6401, -1.43)).names())
    assertEquals("the next node", listOf("* Maison", "Capbreton"), merged(listOf(town("Capbreton", 43.6455, -1.43)), followed("Maison", 43.64, -1.43)).names())
  }

  /** The pills of a phone of 411 x 731 dp looking at the ski area, with [f] followed. */
  private fun seen(zoom: Double, vararg f: FollowedPlace, lat: Double = 45.15): List<TownInView> {
    val pool = TownPool()
    pool.add(TownPicker.Candidate("Valloire", "Valloire", 45.1579, 6.4287, 1_020_000.0, 9.0), 0.0) // vie-privee-ok: a public place
    pool.add(places, lat, 6.43, zoom, 411f, 731f)
    pool.rankedAs(TownPool.rank(KeptPills.merge(pool.known(lat, 6.43, zoom, 411f, 731f), f.toList(), places)) { TownPicker.roomWidth(null, it.name, it.kind) })
    return pool.view(lat, 6.43, zoom, 411f, 731f, still = true, read = true).seen
  }

  @Test
  fun `on the map, one pill at every zoom, where there were two`() {
    val f = followed("Valloire", 45.158, 6.429)
    assertEquals(2, seen(14.0).size)
    for (zoom in listOf(3.0, 6.0, 9.0, 11.0, 13.0, 14.0)) assertEquals("zoom $zoom", listOf("* Valloire"), seen(zoom, f).names())
    // Two at one place: the first has the pill, the second comes in closer.
    val two = arrayOf(f, followed("Chalet", 45.158, 6.43))
    assertEquals(listOf("* Valloire"), seen(9.0, *two).names())
    assertEquals(setOf("* Valloire", "* Chalet"), seen(17.0, *two, lat = 45.158).names().toSet())
    // At the very same place or nearly, over the first rather than never.
    assertEquals(3, seen(16.5, f, followed("Chalet", 45.158, 6.43), followed("Garage", 45.158, 6.4295), lat = 45.158).count { it.kept != null })
  }

  @Test
  fun `no longer followed, the ski area it stood for goes with it, unless another followed place has it`() {
    val f = followed("Notre chalet", 45.144, 6.431)
    fun gone(vararg others: FollowedPlace, stands: TownPlace? = valloire, kept: Set<String> = setOf("ski-valloire")) = keptSkiOf(Choices.EMPTY.copy(places = listOf(f, *others)), f, stands, kept)
    assertEquals("ski-valloire", gone())
    assertEquals("too far to have it", "ski-valloire", gone(followed("Maison", 43.642, -1.431)))
    assertNull("held by the village", gone(followed("Valmeinier", 45.188, 6.334)))
    assertNull("not kept", gone(kept = emptySet()))
    assertNull("a beach", gone(stands = north))
    assertNull("no place", gone(stands = null))
  }

  @Test
  fun `its pill has the snow of the ski area, its star, and its key for a touch`() {
    val f = followed("Notre chalet", 45.144, 6.431)
    val own = merged(all, f).first()
    val snow = SnowMark(0.6, 80)
    val s = TownWeatherModel.State(zoom = 9.0, towns = listOf(own), summary = mapOf(own.cell to TownNowRow(READING, NOW)), snow = mapOf("ski-valloire" to snow), snowDay = "2026-12-27", nowS = NOW)
    assertEquals(snow, s.pills?.single()?.mark?.snow)
    assertNotEquals(TownWeather.pillKey(READING, "Valloire", TownKind.SkiArea), TownWeather.pillKey(READING, "Valloire", TownKind.SkiArea, kept = true))
    val village = merged(all + town("Valloire", 45.1579, 6.4287), followed("Valloire", 45.158, 6.429)).first() // vie-privee-ok: a public place
    val features = Json.parseToJsonElement(TownPicker.features(listOf(TownPill(village, null), TownPill(valmeinier.town, null)))).jsonObject.getValue("features").jsonArray.map { it.jsonObject }
    val said = features.map { it.getValue("properties").jsonObject.mapValues { (_, v) -> v.jsonPrimitive.content } }
    assertEquals(listOf(null, "true", "true"), said.map { it["own"] })
    assertEquals(listOf(TownPicker.NOTHING, village.kept), listOf(said[1]["image"], said[2]["key"]))
    assertEquals(listOf("6.4287", "45.1579"), features[1].getValue("geometry").jsonObject.getValue("coordinates").jsonArray.map { it.jsonPrimitive.content }) // vie-privee-ok: a public place
  }

  @Test
  fun `without its pill it has its label, but for one beside the pill of another`() {
    val f = followed("Notre chalet", 45.144, 6.431)
    val g = followed("Bureau", 45.145, 6.431)
    val own = merged(all, f).first()
    fun labels(s: TownWeatherModel.State) = KeptPills.labelled(listOf(f, g), s).map { it.place.name }
    assertEquals("the layer off", listOf("Notre chalet", "Bureau"), labels(TownWeatherModel.State(on = false, zoom = 9.0, towns = listOf(own))))
    assertEquals("far out", listOf("Notre chalet", "Bureau"), labels(TownWeatherModel.State(zoom = 2.0)))
    assertEquals("the towns not read yet", listOf("Notre chalet", "Bureau"), labels(TownWeatherModel.State(zoom = 9.0, towns = listOf(valmeinier.town))))
    val unread = TownWeatherModel.State(zoom = 9.0, towns = listOf(own))
    assertNull(unread.readingOf(own))
    assertEquals("its weather not read yet", listOf("Notre chalet"), labels(unread))
    assertEquals("read", emptyList<String>(), labels(unread.copy(summary = mapOf(own.cell to TownNowRow(READING, NOW)), nowS = NOW)))
  }

  @Test
  fun `a followed ski area has one star, on its pill or on that of the followed place of its name`() {
    val pin = MapPin("ski-valloire", "Valloire", null, 45.1438, 6.4309, "good", 0, "Valloire", null) // vie-privee-ok: a public place
    fun state(towns: List<TownInView>, on: Boolean = true, zoom: Double = 9.0) =
      TownWeatherModel.State(on = on, zoom = zoom, towns = towns, summary = towns.associate { it.cell to TownNowRow(READING, NOW) }, nowS = NOW)
    val village = followed("Valloire", 45.158, 6.429) // vie-privee-ok: a public place
    val own = merged(all, village).first()
    assertEquals("its pill", setOf("ski-valloire"), KeptPills.marked(listOf(pin), listOf(village), state(listOf(own))))
    assertEquals("its label, the layer off", setOf("ski-valloire"), KeptPills.marked(listOf(pin), listOf(village), state(emptyList(), on = false)))
    // Close to the map, the village is far from the ski area, out of the screen at times: the area has its own star.
    assertEquals("its pill apart", emptySet<String>(), KeptPills.marked(listOf(pin), listOf(village), state(listOf(own), zoom = 14.0)))
    assertEquals("its label apart", emptySet<String>(), KeptPills.marked(listOf(pin), listOf(village), state(emptyList(), on = false, zoom = 14.0)))
    // Followed with a village of another name: the star is on the pill of the ski area, at its corner, not on its name.
    val other = followed("Valmeinier", 45.188, 6.334)
    val towns = KeptPills.merge(all, listOf(other), places, setOf("ski-valloire")).map { it.town }
    val area = towns.single { it.placeId == "ski-valloire" }
    assertEquals(listOf(true, null), listOf(area.star, area.kept))
    assertEquals(setOf("ski-valloire"), KeptPills.marked(listOf(pin), listOf(other), state(towns)))
    assertEquals("without a pill, at its point", emptySet<String>(), KeptPills.marked(listOf(pin), listOf(other), state(emptyList(), on = false)))
    assertEquals("nor read yet", emptySet<String>(), KeptPills.marked(listOf(pin), listOf(other), state(towns).copy(summary = emptyMap())))
    assertEquals("not followed, no star", all.map { it.town }, KeptPills.merge(all, emptyList(), places).map { it.town })
    val features = Json.parseToJsonElement(SeaMap.features(listOf(pin), setOf(pin.id), setOf(pin.id))).jsonObject.getValue("features").jsonArray
    assertEquals("true", features.single().jsonObject.getValue("properties").jsonObject.getValue("marked").jsonPrimitive.content)
  }

  private companion object {
    /** 2026-12-27 at 12:00 UTC. */
    const val NOW = 1_798_372_800L
    val READING = TownReading("couvert", 1.0, null, 0.0, null, null, true)
  }
}

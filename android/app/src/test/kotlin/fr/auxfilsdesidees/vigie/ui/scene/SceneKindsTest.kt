package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import java.io.File
import java.util.zip.GZIPInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The places nobody drew, held to the cases of the site (`src/lib/scene/kindCases.test.ts` reads the same file). */
class SceneKindsTest {
  private val site: JsonObject = Json.parseToJsonElement(File("../../e2e/fixtures/scene-kinds.json").readText()).jsonObject

  private fun JsonObject.maybe(name: String): JsonElement? = get(name).takeIf { it !is JsonNull }

  private fun JsonObject.text(name: String) = maybe(name)?.jsonPrimitive?.content

  private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.double

  private fun JsonObject.metres(name: String) = maybe(name)?.jsonPrimitive?.int

  private fun cases(name: String) = site.getValue(name).jsonArray.map { it.jsonObject }

  private fun kind(wire: String) = MountainKind.entries.first { it.wire == wire }

  private fun asset(place: DrawnPlace) = GZIPInputStream(File("src/main/assets/${place.asset}").inputStream()).use { it.readBytes() }

  private fun beach(name: String, sea: Boolean = true, openSea: Boolean? = true, lat: Double = 49.3, lon: Double = -1.65) = NearBeach("b", name, lat, lon, sea, 0.0, openSea)

  @Test
  fun `the kinds are those of the site, with the same figures`() {
    assertEquals(site.getValue("beachKinds").jsonArray.map { it.jsonPrimitive.content }, BeachKind.entries.map { it.wire })
    val mountains = site.getValue("mountainKinds").jsonObject
    assertEquals(mountains.keys, MountainKind.entries.map { it.wire }.toSet())
    for (own in MountainKind.entries) {
      val theirs = mountains.getValue(own.wire).jsonObject
      assertEquals(own.wire, theirs.number("footM"), own.footM, 0.0)
      assertEquals(own.wire, theirs.number("topM"), own.topM, 0.0)
      val front = theirs.maybe("front")?.jsonObject
      assertEquals(own.wire, front == null, own.front == null)
      if (front == null) continue
      assertEquals(own.wire, theirs.metres("seed"), own.seed)
      assertEquals(own.wire, front.number("woods"), own.front!!.woods, 0.0)
      assertEquals(own.wire, front.getValue("firs").jsonArray.map { f -> f.jsonArray.let { it[0].jsonPrimitive.double to it[1].jsonPrimitive.double } }, own.front.firs)
      assertEquals(own.wire, front.maybe("house")?.jsonPrimitive?.double, own.front.house)
      assertEquals(own.wire, front.maybe("tree")?.jsonPrimitive?.double, own.front.tree)
      assertEquals(own.wire, front.maybe("fence")?.jsonPrimitive?.boolean == true, own.front.fence)
    }
  }

  @Test
  fun `the files are the site's, one for each kind and no other`() {
    val copies = File("src/main/assets/scene/kinds")
    val theirs = File("../../src/lib/scene/kinds").listFiles { f -> f.extension == "bin" }!!.sortedBy { it.name }
    val beaches = BeachKind.entries.filter { it.madeUp }
    val wires = beaches.map { it.wire } + MountainKind.entries.filter { it.front != null }.map { it.wire }
    assertEquals(wires.map { "$it.bin" }.sorted(), theirs.map { it.name })
    assertEquals(theirs.map { it.name }, copies.list()!!.sorted())
    for (f in theirs) assertArrayEquals(f.name, f.readBytes(), File(copies, f.name).readBytes())
    assertEquals(beaches.toSet(), BEACH_KIND_STYLES.keys)
    // The others have the view of a real place.
    val views = BeachKind.entries.map { it.wire } + MountainKind.entries.map { it.wire } - wires.toSet()
    assertEquals(emptyList<String>(), views.filter { it !in PLACES })
  }

  @Test
  fun `a beach is given the kind of the site, looking the same way`() {
    for (case in cases("beaches")) {
      val (lat, lon) = case.number("lat") to case.number("lon")
      val towns = case.getValue("towns").jsonArray.map { it.jsonObject }.map { Neighbour(it.number("lat"), it.number("lon"), it.maybe("population")?.jsonPrimitive?.long) }
      assertEquals("$case", case.text("kind"), BeachKinds.kindOf(case.text("name"), lat, lon, towns).wire)
      assertEquals("$case", case.number("facing"), BeachKinds.facing(lat, lon), 0.0)
    }
  }

  @Test
  fun `a ski area is given the kind of the site, and none outside France`() {
    for (case in cases("mountains")) assertEquals("$case", case.text("kind"), MountainKinds.of(case.text("country"), case.metres("footM"), case.metres("topM"), case.number("lat"), case.number("lon"))?.kind?.wire)
  }

  @Test
  fun `the snow of an area is brought to the altitudes of its drawing as on the site`() {
    for (case in cases("snow")) {
      val at = MountainKinds.altitudeOn(kind(case.text("kind")!!), case.metres("footM"), case.metres("topM"), case.number("fromM"))
      val expected = case.maybe("at")?.jsonPrimitive?.double
      if (expected == null) assertNull("$case", at) else assertEquals("$case", expected, at!!, 1e-6)
    }
  }

  @Test
  fun `what the mountain of a kind is asked has both its snows at its own altitudes, a drawn one what it was`() {
    val made = MountainOfKind(MountainKind.HIGH, 45.0, 6.0)
    val ask = SceneAsk(0, 0, SceneWeather.UNKNOWN.copy(snowAbove = SnowAbove(1.0, 2000.0)), snowFromM = 2500.0)
    val on = MountainKinds.onto(made, 1500, 2500, ask)
    assertEquals(2025.0, on.weather.snowAbove!!.fromM, 1e-9)
    assertEquals(2900.0, on.snowFromM!!, 1e-9)
    // An area without its altitudes: no snow is drawn at an altitude nobody knows.
    MountainKinds.onto(made, null, 2500, ask).let {
      assertNull(it.snowFromM)
      assertNull(it.weather.snowAbove)
    }
    assertEquals(ask, MountainKinds.onto(DrawnScenes.MOUNTAINS.first(), 1500, 2500, ask))
  }

  @Test
  fun `every kind is read and opened under the sky of its place`() {
    for (kind in BeachKind.entries) {
      val place = BeachOfKind(kind, 46.5, -1.8)
      val stage = place.stage(asset(place))
      assertEquals(kind.wire, kind.madeUp, stage is BeachStage)
      assertEquals(kind.wire, 46.5 to -1.8, stage.view.lat to stage.view.lon)
      assertEquals(kind.wire, if (kind.madeUp) kind.wire.sumOf { it.code } else PLACES.getValue(kind.wire).seed, stage.seed)
    }
    for (kind in MountainKind.entries) {
      val place = MountainOfKind(kind, 45.0, 6.0)
      val stage = place.stage(asset(place))
      assertEquals(kind.wire, 45.0 to 6.0, stage.view.lat to stage.view.lon)
      if (kind.front == null) {
        assertEquals(kind.wire, PLACES.getValue(kind.wire).seed, stage.seed)
        continue
      }
      assertEquals(kind.wire, kind.seed, stage.seed)
      val m = readMountain(asset(place))
      assertTrue(kind.wire, kind.footM < m.highM && kind.topM < m.highM && kind.topM > m.highM - 150)
    }
  }

  @Test
  fun `the same kind at another place is another drawing, at the same place the same one`() {
    assertEquals(BeachKinds.of("Plage", 49.3, -1.65), BeachKinds.of("Plage", 49.3, -1.65))
    assertNotEquals(BeachKinds.of("Plage", 49.3, -1.65), BeachKinds.of("Plage", 49.31, -1.65))
  }

  @Test
  fun `only a beach of France by the sea has one`() {
    assertEquals(BeachKind.COVE, BeachKinds.of(beach("La Crique"))!!.kind)
    assertEquals(BeachKind.COVE, BeachKinds.of(beach("La Crique", openSea = false))!!.kind)
    assertNull(BeachKinds.of(beach("Plage du Lac", sea = false)))
    // The answer judges the beaches of France only.
    assertNull(BeachKinds.of(beach("Playa", openSea = null)))
    // A town beside it is not known to the app: the plain beach.
    assertEquals(BeachKind.SAND, BeachKinds.of(beach("Plage du Centre"))!!.kind)
  }

  @Test
  fun `around a place it is that of the nearest beach, a kilometre away at most, none beside a lake`() {
    val sand = beach("Plage du Large", lat = 49.305)
    val cove = beach("La Crique", lat = 49.303)
    val lake = beach("Plage du Lac", sea = false, lat = 49.301)
    assertEquals(BeachKind.COVE, BeachKinds.around(listOf(sand, cove), 49.3, -1.65)!!.kind)
    assertNull(BeachKinds.around(listOf(sand, cove, lake), 49.3, -1.65))
    assertNull(BeachKinds.around(listOf(beach("Plage", lat = 49.32)), 49.3, -1.65))
    assertNull(BeachKinds.around(emptyList(), 49.3, -1.65))
  }

  @Test
  fun `the page says the drawing is made up or that of another place, in both languages`() {
    val made = listOf(BeachKinds.of("Plage", 49.3, -1.65), MountainOfKind(MountainKind.GENTLE, 45.9, 6.4))
    val others = listOf(BeachKinds.of("Plage", 43.65, -1.45), MountainOfKind(MountainKind.JURA, 46.77, 6.35))
    assertEquals(listOf("La plage", "La montagne"), others.map { it.subject })
    assertEquals(listOf("Illustration : une plage inventée, pas celle-ci.", "Illustration : une montagne inventée, pas celle-ci."), made.map(DrawnScenes::reliefCredit))
    assertEquals(listOf("Illustration : une autre plage, pas celle-ci · Relief : IGN", "Illustration : une autre montagne, pas celle-ci · Relief : IGN"), others.map(DrawnScenes::reliefCredit))
    LangRes.english()
    try {
      assertEquals(listOf("The beach", "The mountain"), others.map { it.subject })
      assertEquals(listOf("Illustration: a made-up beach, not this one.", "Illustration: a made-up mountain, not this one."), made.map(DrawnScenes::reliefCredit))
      assertEquals(listOf("Illustration: another beach, not this one · Relief: IGN", "Illustration: another mountain, not this one · Relief: IGN"), others.map(DrawnScenes::reliefCredit))
    } finally {
      LangRes.french()
    }
  }
}

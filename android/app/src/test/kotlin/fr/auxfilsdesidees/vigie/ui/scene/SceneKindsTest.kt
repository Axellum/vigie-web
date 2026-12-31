package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.BeachSpot
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.SkiArea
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

/** The made-up places, held to the cases of the site (`src/lib/scene/kindCases.test.ts` reads the same file). */
class SceneKindsTest {
  private val site: JsonObject = Json.parseToJsonElement(File("../../e2e/fixtures/scene-kinds.json").readText()).jsonObject

  private fun JsonObject.maybe(name: String): JsonElement? = get(name).takeIf { it !is JsonNull }

  private fun JsonObject.text(name: String) = maybe(name)?.jsonPrimitive?.content

  private fun JsonObject.number(name: String) = getValue(name).jsonPrimitive.double

  private fun JsonObject.metres(name: String) = maybe(name)?.jsonPrimitive?.int

  private fun cases(name: String) = site.getValue(name).jsonArray.map { it.jsonObject }

  private fun kind(wire: String) = MountainKind.entries.first { it.wire == wire }

  private fun asset(place: DrawnPlace) = GZIPInputStream(File("src/main/assets/scene/${place.file}.bin").inputStream()).use { it.readBytes() }

  private fun beach(name: String, sea: Boolean = true, openSea: Boolean? = true, lat: Double = 46.5, lon: Double = -1.8) = NearBeach("b", name, lat, lon, sea, 0.0, openSea)

  @Test
  fun `the kinds are those of the site, with the same figures`() {
    assertEquals(site.getValue("beachKinds").jsonArray.map { it.jsonPrimitive.content }, BeachKind.entries.map { it.wire })
    val mountains = site.getValue("mountainKinds").jsonObject
    assertEquals(mountains.keys, MountainKind.entries.map { it.wire }.toSet())
    for (own in MountainKind.entries) {
      val theirs = mountains.getValue(own.wire).jsonObject
      assertEquals(own.wire, theirs.metres("seed"), own.seed)
      assertEquals(own.wire, theirs.number("footM"), own.footM, 0.0)
      assertEquals(own.wire, theirs.number("topM"), own.topM, 0.0)
      val front = theirs.getValue("front").jsonObject
      assertEquals(own.wire, front.number("woods"), own.front.woods, 0.0)
      assertEquals(own.wire, front.getValue("firs").jsonArray.map { f -> f.jsonArray.let { it[0].jsonPrimitive.double to it[1].jsonPrimitive.double } }, own.front.firs)
      assertEquals(own.wire, front.maybe("house")?.jsonPrimitive?.double, own.front.house)
      assertEquals(own.wire, front.maybe("tree")?.jsonPrimitive?.double, own.front.tree)
      assertEquals(own.wire, front.maybe("fence")?.jsonPrimitive?.boolean == true, own.front.fence)
    }
  }

  @Test
  fun `the files are the site's, one for each kind and no other`() {
    val copies = File("src/main/assets/scene/$KINDS")
    val theirs = File("../../src/lib/scene/kinds").listFiles { f -> f.extension == "bin" }!!.sortedBy { it.name }
    val wires = BeachKind.entries.map { it.wire } + MountainKind.entries.map { it.wire }
    assertEquals(wires.map { "$it.bin" }.sorted(), theirs.map { it.name })
    assertEquals(theirs.map { it.name }, copies.list()!!.sorted())
    for (f in theirs) assertArrayEquals(f.name, f.readBytes(), File(copies, f.name).readBytes())
    assertEquals(BeachKind.entries.toSet(), BEACH_KIND_STYLES.keys)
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
    for (case in cases("mountains")) assertEquals("$case", case.text("kind"), MountainKinds.of(case.text("country"), case.metres("footM"), case.metres("topM"), 45.0, 6.0)?.kind?.wire)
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
  fun `what a made-up mountain is asked has both its snows at its own altitudes, a real one what it was`() {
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
      assertEquals(kind.wire.sumOf { it.code }, place.stage(asset(place)).seed)
      // Nothing one would look for on the spot.
      assertTrue(kind.wire, readCoast(asset(place), BEACH_KIND_STYLES.getValue(kind)).lights.isEmpty())
    }
    for (kind in MountainKind.entries) {
      val place = MountainOfKind(kind, 45.0, 6.0)
      assertEquals(kind.seed, place.stage(asset(place)).seed)
      val m = readMountain(asset(place))
      assertTrue(kind.wire, m.runs.isEmpty() && kind.footM < m.highM && kind.topM < m.highM && kind.topM > m.highM - 150)
    }
  }

  @Test
  fun `the same kind at another place is another drawing, at the same place the same one`() {
    assertEquals(BeachKinds.of("Plage", 46.5, -1.8), BeachKinds.of("Plage", 46.5, -1.8))
    assertNotEquals(BeachKinds.of("Plage", 46.5, -1.8), BeachKinds.of("Plage", 43.1, 3.1))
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
    val sand = beach("Plage du Large", lat = 46.505)
    val cove = beach("La Crique", lat = 46.503)
    val lake = beach("Plage du Lac", sea = false, lat = 46.501)
    assertEquals(BeachKind.COVE, BeachKinds.around(listOf(sand, cove), 46.5, -1.8)!!.kind)
    assertNull(BeachKinds.around(listOf(sand, cove, lake), 46.5, -1.8))
    assertNull(BeachKinds.around(listOf(beach("Plage", lat = 46.52)), 46.5, -1.8))
    assertNull(BeachKinds.around(emptyList(), 46.5, -1.8))
  }

  @Test
  fun `the page says the drawing is made up, in both languages`() {
    val beach = BeachKinds.of("Plage", 46.5, -1.8)
    val mountain = MountainOfKind(MountainKind.GENTLE, 45.0, 6.0)
    assertEquals("La plage", beach.subject)
    assertEquals("Illustration : une plage inventée, pas celle-ci.", DrawnScenes.reliefCredit(beach))
    assertEquals("Illustration : une montagne inventée, pas celle-ci.", DrawnScenes.reliefCredit(mountain))
    LangRes.english()
    try {
      assertEquals("The mountain", mountain.subject)
      assertEquals("Illustration: a made-up beach, not this one.", DrawnScenes.reliefCredit(beach))
      assertEquals("Illustration: a made-up mountain, not this one.", DrawnScenes.reliefCredit(mountain))
    } finally {
      LangRes.french()
    }
  }
}

package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.NearBeach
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
    fun JsonObject.at() = number("lat") to number("lon")
    val beaches = site.getValue("beachKinds").jsonObject
    assertEquals(beaches.keys.toList(), BeachKind.entries.map { it.wire })
    for (own in BeachKind.entries) assertEquals(own.wire, beaches.getValue(own.wire).jsonObject.at(), own.seen.lat to own.seen.lon)
    val mountains = site.getValue("mountainKinds").jsonObject
    assertEquals(mountains.keys.toList(), MountainKind.entries.map { it.wire })
    for (own in MountainKind.entries) {
      val theirs = mountains.getValue(own.wire).jsonObject
      assertEquals(own.wire, theirs.number("footM") to theirs.number("topM"), own.footM to own.topM)
      assertEquals(own.wire, theirs.at(), own.seen.lat to own.seen.lon)
    }
  }

  @Test
  fun `a beach is given the kind of the site`() {
    for (case in cases("beaches")) {
      val towns = case.getValue("towns").jsonArray.map { it.jsonObject }.map { Neighbour(it.number("lat"), it.number("lon"), it.maybe("population")?.jsonPrimitive?.long) }
      assertEquals("$case", case.text("kind"), BeachKinds.kindOf(case.text("name"), case.number("lat"), case.number("lon"), towns).wire)
    }
  }

  @Test
  fun `the page says that it is another place, but at the one the view was taken at`() {
    for (case in cases("beachesThemselves")) {
      val place = BeachOfKind(BeachKind.entries.first { it.wire == case.text("kind") }, case.number("lat"), case.number("lon"))
      assertEquals("$case", case.getValue("itself").jsonPrimitive.boolean, place.itself)
      assertEquals("$case", place.itself, DrawnScenes.reliefCredit(place) == "Relief : IGN")
    }
    for (case in cases("mountainsThemselves")) {
      val place = MountainOfKind(kind(case.text("kind")!!), case.number("lat"), case.number("lon"))
      assertEquals("$case", case.getValue("itself").jsonPrimitive.boolean, place.itself)
      assertEquals("$case", place.itself, DrawnScenes.reliefCredit(place) == "Relief : IGN")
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
  fun `the snow of an area is at its real altitude on a view of its own, as on the site`() {
    for (case in cases("snowOnViews")) {
      val place = MountainOfKind(kind(case.text("kind")!!), case.number("lat"), case.number("lon"))
      assertEquals("$case", case.number("at"), MountainKinds.altitudeOn(place, case.metres("footM"), case.metres("topM"), case.number("fromM"))!!, 1e-6)
    }
  }

  @Test
  fun `what the mountain of a kind is asked has both its snows at its own altitudes, a drawn one what it was`() {
    val high = MountainOfKind(MountainKind.HIGH, 45.0, 6.0)
    val ask = SceneAsk(0, 0, SceneWeather.UNKNOWN.copy(snowAbove = SnowAbove(1.0, 2000.0)), snowFromM = 2500.0)
    val on = MountainKinds.onto(high, 1500, 2500, ask)
    assertEquals(2400.0, on.weather.snowAbove!!.fromM, 1e-9)
    assertEquals(3300.0, on.snowFromM!!, 1e-9)
    // An area without its altitudes: no snow is drawn at an altitude nobody knows.
    MountainKinds.onto(high, null, 2500, ask).let {
      assertNull(it.snowFromM)
      assertNull(it.weather.snowAbove)
    }
    // At their real altitudes on a mountain drawn for the area, and on a view of the area itself.
    assertEquals(ask, MountainKinds.onto(DrawnScenes.MOUNTAINS.first(), 1500, 2500, ask))
    assertEquals(ask, MountainKinds.onto(MountainOfKind(MountainKind.HIGH, 45.377, 6.728), 1406, 2356, ask))
  }

  @Test
  fun `every kind is read and opened under the sky of its place`() {
    for (place in BeachKind.entries.map { BeachOfKind(it, 46.5, -1.8) } + MountainKind.entries.map { MountainOfKind(it, 46.5, -1.8) }) {
      val stage = place.stage(asset(place))
      assertEquals(place.file, 46.5 to -1.8, stage.view.lat to stage.view.lon)
      assertEquals(place.file, PLACES.getValue(place.file).seed, stage.seed)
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
  fun `the page says in both languages that the view is that of another place`() {
    val others = listOf(BeachKinds.of("Plage", 43.65, -1.45), MountainOfKind(MountainKind.JURA, 46.77, 6.35))
    assertEquals(listOf("La plage", "La montagne"), others.map { it.subject })
    assertEquals(listOf("Illustration : une autre plage, pas celle-ci · Relief : IGN", "Illustration : une autre montagne, pas celle-ci · Relief : IGN"), others.map(DrawnScenes::reliefCredit))
    LangRes.english()
    try {
      assertEquals(listOf("The beach", "The mountain"), others.map { it.subject })
      assertEquals(listOf("Illustration: another beach, not this one · Relief: IGN", "Illustration: another mountain, not this one · Relief: IGN"), others.map(DrawnScenes::reliefCredit))
    } finally {
      LangRes.french()
    }
  }
}

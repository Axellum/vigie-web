package fr.auxfilsdesidees.vigie.ui.scene

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a scene is worked out from, against the figures the site's own code gives (`e2e/fixtures/drawn-scenes.json`, that very file,
 * written and checked by `src/lib/scene/reference.test.ts`): the same chance, the same light, the same colours. What a place is, is
 * checked in `place/PlaceReferenceTest.kt`.
 */
class SceneReferenceTest {
  private companion object {
    /** Chance is written as a whole number out of 2³². */
    const val WHOLE = 4_294_967_296.0

    /** Angles are written to a thousandth. */
    const val NEAR = 6e-4
  }

  private val site = Json.parseToJsonElement(File("../../e2e/fixtures/drawn-scenes.json").readText(Charsets.UTF_8)).jsonObject

  private fun JsonObject.array(key: String): JsonArray = getValue(key).jsonArray

  private fun JsonElement.numbers(): DoubleArray = jsonArray.map { it.jsonPrimitive.double }.toDoubleArray()

  private fun colour(e: JsonElement): Int = ink(e.jsonPrimitive.content.removePrefix("#").toInt(16))

  private fun colours(e: JsonElement): List<String> = e.jsonArray.map { it.jsonPrimitive.content }

  private fun written(colours: IntArray): List<String> = colours.map { "#%06x".format(it and 0xffffff) }

  @Test
  fun `chance falls as on the site`() {
    for (case in site.array("chance")) case.numbers().let { (i, seed, value) -> assertEquals("chance($i, $seed)", value, chance(i, seed) * WHOLE, 0.0) }
    for (case in site.array("noise")) case.numbers().let { (x, seed, value) -> assertEquals("noise($x)", value, noise(x, seed.toInt()), 1e-11) }
    for (case in site.array("seeded")) {
      val seed = case.jsonObject.getValue("seed").jsonPrimitive.long
      val next = Seeded(seed.toInt())
      for (value in case.jsonObject.getValue("values").numbers()) assertEquals("seed $seed", value, next() * WHOLE, 0.0)
    }
  }

  @Test
  fun `colours mix as on the site`() {
    for (case in site.array("mix").map { it.jsonArray }) assertEquals(colour(case[3]), mix(colour(case[0]), colour(case[1]), case[2].jsonPrimitive.double))
  }

  /** The hours of a place: where the sun and the moon stand, the light, the colours of the sky and of the place. */
  private fun checkHours(hours: JsonArray, lat: Double, lon: Double, palette: Palette) {
    assertEquals(7, hours.size)
    for (h in hours.map { it.jsonObject }) {
      val t = h.getValue("t").jsonPrimitive.long
      val weather = weatherOf(h)
      val moment = momentOf(lat, lon, t, 3600, weather)
      val (azimuth, height) = h.getValue("sun").numbers()
      assertEquals("sun azimuth at $t", azimuth, moment.sun.azimuth, NEAR)
      assertEquals("sun height at $t", height, moment.sun.height, NEAR)
      val (moonAzimuth, moonHeight, phase) = h.getValue("moon").numbers()
      assertEquals("moon azimuth at $t", moonAzimuth, moment.moon.azimuth, NEAR)
      assertEquals("moon height at $t", moonHeight, moment.moon.height, NEAR)
      assertEquals("moon phase at $t", phase, moment.moon.phase, NEAR)
      // The two sides round sunrise and sunset to a few seconds of each other.
      val light = moment.light
      assertArrayEquals("light at $t", h.getValue("light").numbers(), doubleArrayOf(light.day, light.night, light.gold, light.grey), 2e-3)
      assertEquals("sky at $t", colours(h.getValue("sky")), written(coloursAt(SKY, moment)))
      assertEquals("place at $t", colours(h.getValue("own")), written(coloursAt(palette, moment)))
    }
  }

  private fun weatherOf(h: JsonObject) =
    SceneWeather.of(h["code"]?.jsonPrimitive?.intOrNull, h["mm"]?.jsonPrimitive?.doubleOrNull, h["windKmh"]?.jsonPrimitive?.doubleOrNull)

  @Test
  fun `the sky, the light and the colours of an hour are those of the site`() {
    checkHours(site.array("mountain"), 45.904, 6.424, MOUNTAIN)
    checkHours(site.array("coast"), 49.708, 0.203, COAST)
  }
}

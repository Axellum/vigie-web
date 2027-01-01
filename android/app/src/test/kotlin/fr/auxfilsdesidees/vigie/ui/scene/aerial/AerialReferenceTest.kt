package fr.auxfilsdesidees.vigie.ui.scene.aerial

import fr.auxfilsdesidees.vigie.ui.scene.AerialPlaces
import fr.auxfilsdesidees.vigie.ui.scene.HEIGHT
import fr.auxfilsdesidees.vigie.ui.scene.MOUNTAIN
import fr.auxfilsdesidees.vigie.ui.scene.MountainColours
import fr.auxfilsdesidees.vigie.ui.scene.SKY
import fr.auxfilsdesidees.vigie.ui.scene.SceneWeather
import fr.auxfilsdesidees.vigie.ui.scene.SkyColours
import fr.auxfilsdesidees.vigie.ui.scene.blue
import fr.auxfilsdesidees.vigie.ui.scene.coloursAt
import fr.auxfilsdesidees.vigie.ui.scene.green
import fr.auxfilsdesidees.vigie.ui.scene.ink
import fr.auxfilsdesidees.vigie.ui.scene.momentOf
import fr.auxfilsdesidees.vigie.ui.scene.place.FromAir
import fr.auxfilsdesidees.vigie.ui.scene.place.Ground
import fr.auxfilsdesidees.vigie.ui.scene.place.Shine
import fr.auxfilsdesidees.vigie.ui.scene.place.lightingOf
import fr.auxfilsdesidees.vigie.ui.scene.place.readPanorama
import fr.auxfilsdesidees.vigie.ui.scene.place.tonesOf
import fr.auxfilsdesidees.vigie.ui.scene.red
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The places seen from the air, against the figures of the engine they were made with (`aerial_places.json`): the same ground at each hour, the same
 * picture given back by the water. What is drawn with strokes is not checked here.
 */
class AerialReferenceTest {
  private val figures = Json.parseToJsonElement(javaClass.getResource("/aerial_places.json")!!.readText(Charsets.UTF_8)).jsonObject

  private fun JsonObject.int(key: String) = getValue(key).jsonPrimitive.int

  private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.double

  private fun JsonObject.objects(key: String) = getValue(key).jsonArray.map { it.jsonObject }

  private fun JsonObject.pixels() = getValue("pixels").jsonPrimitive.content.split(' ').map { it.toLong(16).toInt() }

  private val folder = File("src/main/assets/scene/aerial")

  private fun open(name: String) = readPanorama(GZIPInputStream(File(folder, "$name.bin").inputStream()).use { it.readBytes() })

  /** How far a pixel is from one written red, green, blue, opacity. */
  private fun off(argb: Int, rgba: Int): Int =
    if (argb ushr 24 == 0) rgba and 255 else maxOf(abs(red(argb) - (rgba ushr 24)), abs(green(argb) - (rgba shr 16 and 255)), abs(blue(argb) - (rgba shr 8 and 255)), abs((argb ushr 24) - (rgba and 255)))

  @Test
  fun `each place has its file, and everything that lives in it is read`() {
    assertEquals(AerialPlaces.ALL.map { it.file }.toSet(), folder.list()!!.filter { it.endsWith(".bin") }.map { it.removeSuffix(".bin") }.toSet())
    for (place in AerialPlaces.ALL) {
      val m = open(place.file)
      assertEquals(place.file, place.sea, m.sea)
      assertTrue(place.file, m.houses.size > 200 && m.monuments.size > 100 && m.things.isNotEmpty() && m.movers.isNotEmpty())
      val pieces = m.monuments.flatMap { it.pieces }
      assertTrue("${place.file}: some of what was modelled looks up, for the snow, and some does not", pieces.any { it.up > 12 } && pieces.any { it.width == 0.0 && it.up == 0 })
      assertTrue(place.file, pieces.all { p -> p.left in 0..15 && p.right in 0..15 && p.up in 0..15 && p.at.size >= 4 })
    }
  }

  @Test
  fun `a place has the picture of the town it is in, and no further`() {
    assertEquals("honfleur", AerialPlaces.at(49.42, 0.24)?.file)
    assertEquals("bonifacio", AerialPlaces.at(41.39, 9.16)?.file)
    assertEquals("versailles", AerialPlaces.at(48.80, 2.13)?.file)
    assertNull(AerialPlaces.at(48.85, 2.35))
    assertNull(AerialPlaces.at(49.36, 0.07))
  }

  @Test
  fun `the ground is that of the engine at each hour`() {
    val width = figures.int("width")
    val height = figures.int("height")
    val step = figures.int("step")
    for (place in figures.objects("places")) {
      val name = place.getValue("name").jsonPrimitive.content
      val style = styleOf(name)
      val m = open(name)
      val ground = Ground.of(m, width, height, FromAir(style.air, style.crags))
      assertEquals("$name: how much water there is", place.number("wet"), ground.water().count { it }.toDouble(), width * height * 0.002)
      for (h in place.objects("hours")) {
        val t = h.getValue("t").jsonPrimitive.long
        val moment = momentOf(m.lat, m.lon, t, figures.int("offsetS"), SceneWeather.of(h.int("code"), h.number("mm"), 8.0))
        val tones = tonesOf(MountainColours(coloursAt(MOUNTAIN, moment)), moment, SkyColours(coloursAt(SKY, moment)), style.tones)
        val pixels = ground.coloured(m, lightingOf(m, moment, tones, Shine(m, moment), h.getValue("snowFromM").jsonPrimitive.doubleOrNull))
        val sums = LongArray(4)
        for (p in pixels) if (p ushr 24 != 0) listOf(red(p), green(p), blue(p), p ushr 24).forEachIndexed { k, v -> sums[k] += v.toLong() }
        // The streets and the sand under their edge have the app's own formula, that of its beaches: there, in full sun, a pixel is up to 13 off the engine's.
        assertArrayEquals("$name at $t: the mean colour", h.getValue("mean").jsonArray.map { it.jsonPrimitive.double }.toDoubleArray(), DoubleArray(4) { sums[it].toDouble() / pixels.size }, 1.0)
        val offs = h.pixels().mapIndexed { k, rgba -> off(pixels[k * step], rgba) }
        assertTrue("$name at $t: a channel is ${offs.max()} off", offs.max() <= 13)
        assertTrue("$name at $t: ${offs.count { it > 3 }} pixels are off", offs.count { it > 3 } <= offs.size * 0.03)
      }
    }
  }

  @Test
  fun `a picture that looks to the right shows the same ground, further to the left`() {
    val (width, height, moved) = Triple(320, 200, 24)
    val m = open("bonifacio")
    val style = styleOf("bonifacio")
    val moment = momentOf(m.lat, m.lon, 1815553800, 7200, SceneWeather.of(1, 0.0, 8.0))
    val light = lightingOf(m, moment, tonesOf(MountainColours(coloursAt(MOUNTAIN, moment)), moment, SkyColours(coloursAt(SKY, moment)), style.tones), Shine(m, moment), null)
    val air = FromAir(style.air, style.crags)
    val middle = Ground.of(m, width, height, air).coloured(m, light)
    val right = Ground.of(m, width, height, air, aside = moved * HEIGHT / height).coloured(m, light)
    var others = 0
    for (y in 0 until height) for (x in 0 until width - moved) if (off(right[y * width + x], middle[y * width + x + moved].let { it shl 8 or (it ushr 24) }) > 3) others++
    assertTrue("$others pixels are not the same", others <= width * height * 0.005)
  }

  @Test
  fun `as soon as snow falls, it lies on the whole ground, by the sea too`() {
    for (place in AerialPlaces.ALL) {
      val m = open(place.file)
      val style = place.style
      val moment = momentOf(m.lat, m.lon, 1800433800, 3600, SceneWeather.of(73, 1.5, 8.0))
      val tones = tonesOf(MountainColours(coloursAt(MOUNTAIN, moment)), moment, SkyColours(coloursAt(SKY, moment)), style.tones)
      val ground = Ground.of(m, 320, 200, FromAir(style.air, style.crags))
      fun under(from: Double?) = ground.coloured(m, lightingOf(m, moment, tones, Shine(m, moment), from))
      for (asked in listOf(null, 0.0)) assertArrayEquals(place.file, under(-9000.0), under(snowLine(asked, falls = true, m.lowM)))
    }
    assertNull(snowLine(null, falls = false, 12.0))
    assertEquals(900.0, snowLine(900.0, falls = true, 12.0)!!, 0.0)
  }

  private fun styleOf(name: String) = AerialPlaces.ALL.first { it.file == name }.style

  @Test
  fun `the water gives back what stands over it, turned around its bank`() {
    val theirs = figures.getValue("water").jsonObject
    val w = theirs.int("width")
    val h = theirs.int("height")
    fun wall(x: Int, y: Int) = y in 4..9 && x > 0
    fun boat(x: Int, y: Int) = x == 4 && y in 15..17
    val scene = IntArray(w * h) { i -> (i % w to i / w).let { (x, y) -> if (wall(x, y) || boat(x, y) || y >= 10) ink((40 + 20 * y).coerceAtMost(255) shl 16 or (200 - 15 * x shl 8) or if (boat(x, y)) 250 else 90) else 0 } }
    val wet = BooleanArray(w * h) { i -> i / w >= 12 && !boat(i % w, i / w) }
    val ours = reflected(w, h, theirs.number("scale"), scene, wet, ink(0xe6dcc8), ink(0x3c6eb4), theirs.number("skyline"))
    theirs.pixels().forEachIndexed { i, rgba -> assertTrue("at ${i % w}, ${i / w}: ${Integer.toHexString(ours[i])} for ${Integer.toHexString(rgba)}", off(ours[i], rgba) <= 1) }
  }

  @Test
  fun `smeared, what the water gives back keeps its outline and its one colour`() {
    val w = 48
    val h = 40
    val plain = IntArray(w * h) { i -> if (i / w > 9) 0x8c000000.toInt() or 0x406080 else 0 }
    val out = smeared(plain, w, h, 0.5)
    for (i in plain.indices) {
      assertEquals(plain[i] ushr 24, out[i] ushr 24)
      if (i / w > 9) assertTrue(abs(red(out[i]) - 0x40) <= 2 && abs(green(out[i]) - 0x60) <= 2 && abs(blue(out[i]) - 0x80) <= 2)
    }
  }
}

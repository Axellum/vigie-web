package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.ui.scene.DrawnPlace
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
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
import fr.auxfilsdesidees.vigie.ui.scene.red
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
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
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the real places are worked out from, against the figures the site's own code gives (`e2e/fixtures/place-scenes.json`, that very file,
 * written and checked by `src/lib/scene/place/app.test.ts`): the same view, the same trees, the same shore, the same ground at each hour.
 */
class PlaceReferenceTest {
  private companion object {
    /** Figures are written to a thousandth. */
    const val NEAR = 6e-4
  }

  private val site = Json.parseToJsonElement(File("../../e2e/fixtures/place-scenes.json").readText(Charsets.UTF_8)).jsonObject
  private val hours = site.array("hours").map { it.jsonObject }
  private val sites = site.array("places").map { it.jsonObject }

  private fun JsonObject.array(key: String): JsonArray = getValue(key).jsonArray

  private fun JsonObject.block(key: String): JsonObject = getValue(key).jsonObject

  private fun JsonObject.number(key: String): Double = getValue(key).jsonPrimitive.double

  private fun JsonElement.numbers(): DoubleArray = jsonArray.map { it.jsonPrimitive.double }.toDoubleArray()

  private fun colour(e: JsonElement): Int = ink(e.jsonPrimitive.content.removePrefix("#").toInt(16))

  /** The name of a tone there: `snowLit`. */
  private fun nameOf(tone: Tone) = tone.name.replaceFirstChar(Char::lowercase)

  private fun file(name: String) = File("src/main/assets/scene/place/$name.bin")

  private fun open(name: String) = readPanorama(GZIPInputStream(file(name).inputStream()).use { it.readBytes() })

  private fun check(what: String, theirs: DoubleArray, vararg ours: Double) = assertArrayEquals(what, theirs, ours, NEAR)

  /** Sums of many numbers, whose order of adding up is not the same. */
  private fun checkSum(what: String, theirs: Double, ours: Double) = assertEquals(what, theirs, ours, 0.02 + abs(theirs) * 1e-8)

  @Test
  fun `the files are the site's, and each has its style`() {
    assertEquals(sites.map { it.getValue("name").jsonPrimitive.content }, PLACES.keys.toList())
    for (name in PLACES.keys) assertArrayEquals(name, File("../../src/lib/scene/place/views/$name.bin").readBytes(), file(name).readBytes())
    assertEquals(PLACES.keys, File("src/main/assets/scene/place").list()!!.filter { it.endsWith(".bin") }.map { it.removeSuffix(".bin") }.toSet())
  }

  @Test
  fun `the beaches and the mountains are named and found as on the site`() {
    fun subjects(places: List<DrawnPlace>) = places.map { it.file to it.subject }
    val english =
      try {
        LangRes.english()
        subjects(DrawnScenes.BEACHES) + subjects(DrawnScenes.MOUNTAINS)
      } finally {
        LangRes.french()
      }
    val (beaches, mountains) = listOf("beaches", "mountains").map { key -> site.array(key).map { it.jsonObject } }
    fun theirs(lang: String) = (beaches + mountains).map { it.getValue("file").jsonPrimitive.content to it.block("subject").getValue(lang).jsonPrimitive.content }
    assertEquals(theirs("fr"), subjects(DrawnScenes.BEACHES) + subjects(DrawnScenes.MOUNTAINS))
    assertEquals(theirs("en"), english)
    assertEquals(mountains.map { m -> m.array("areas").map { it.jsonPrimitive.content } }, DrawnScenes.MOUNTAINS.map { it.areas })
    assertEquals(mountains.map { it.getValue("villageM").jsonPrimitive.int }, DrawnScenes.MOUNTAINS.map { it.villageM })
  }

  @Test
  fun `the grain of the ground is the site's`() {
    for (case in site.array("flow")) case.numbers().let { (x, y, value) -> assertEquals("flow($x, $y)", value, flow(x, y), 1e-8) }
  }

  @Test
  fun `each place is painted in the colours of the site`() {
    for (o in sites) {
      val name = o.getValue("name").jsonPrimitive.content
      val theirs = o.block("style")
      val ours = PLACES.getValue(name)
      assertEquals(name, theirs.getValue("seed").jsonPrimitive.int, ours.seed)
      assertEquals(name, theirs.getValue("leaf").jsonPrimitive.int, ours.leaf)
      val town = theirs.block("town")
      assertEquals("$name: walls", town.array("walls").map(::colour), ours.town.walls.toList())
      assertEquals("$name: roofs", town.array("roofs").map(::colour), ours.town.roofs.toList())
      assertEquals("$name: shade", colour(town.getValue("shade")), ours.town.shade)
      assertEquals("$name: stone", town["stone"]?.let(::colour) ?: ink(0xcdbfa8), ours.town.stone)
      assertEquals("$name: tones", theirs.block("tones").mapValues { colour(it.value) }, ours.tones.mapKeys { nameOf(it.key) })
      val trees = theirs.block("trees")
      assertEquals("$name: trees", listOf("dark", "mid", "lit").map { colour(trees.getValue(it)) }, listOf(ours.trees.dark, ours.trees.mid, ours.trees.lit))
    }
  }

  @Test
  fun `each place is read as on the site`() {
    for (o in sites) {
      val name = o.getValue("name").jsonPrimitive.content
      val m = open(name)
      check(name, o.getValue("read").numbers(), m.lowM, m.highM, m.planes.size.toDouble(), m.houses.size.toDouble(), m.trees.size.toDouble(), m.shores.size.toDouble())
      assertEquals("$name: the altitude of its houses", o.number("village"), m.villageM, NEAR)
      check("$name: altitudes", o.getValue("seen").numbers(), *doubleArrayOf(0.0, 0.3, 0.6, 1.0).map { m.seenAt(m.lowM + it * (m.highM - m.lowM)) }.toDoubleArray())
      val faces = m.houses.flatMap { it.faces }
      val (count, corners, lights, shades, houses) = o.getValue("houses").numbers()
      assertEquals(name, count.toInt(), faces.size)
      checkSum("$name: corners", corners, faces.sumOf { it.at.sum() })
      checkSum("$name: walls", lights, faces.sumOf { it.kind + it.left + it.right + it.floors + it.windows }.toDouble())
      checkSum("$name: shadows", shades, m.houses.sumOf { h -> h.shades.sumOf { it.sum() } })
      checkSum("$name: houses", houses, m.houses.sumOf { it.metres + (if (it.church) 1 else 0) + (if (it.fort) 1000 else 0) }.toDouble())

      val forest = forestOf(m, PLACES.getValue(name).leaf)
      val theirs = o.block("forest")
      assertEquals("$name: trees", theirs.getValue("count").jsonPrimitive.int, forest.size)
      theirs.array("some").forEachIndexed { i, tree -> forest[i * 1997].let { check("$name: tree ${i * 1997}", tree.numbers(), it.x, it.y, it.tall, it.kind.toDouble(), it.metres) } }

      val surf = Surf(m)
      val sea = o.block("surf")
      assertEquals("$name: shores", sea.array("edges").size, surf.edges.size)
      sea.array("edges").zip(surf.edges).forEach { (edge, ours) ->
        val (steps, along) = edge.numbers()
        assertEquals(name, steps.toInt(), ours.steps)
        assertEquals("$name: metres of shore", along, ours.along.last().toDouble(), 0.01)
      }
      val (glints, sum) = sea.getValue("glints").numbers()
      assertEquals("$name: glints", glints.toInt(), surf.glints.size)
      checkSum("$name: glints", sum, surf.glints.sumOf { it.x + it.y + it.long })
    }
  }

  @Test
  fun `the ground is that of the site at each hour`() {
    val width = site.getValue("width").jsonPrimitive.int
    val height = site.getValue("height").jsonPrimitive.int
    for (o in sites) {
      val name = o.getValue("name").jsonPrimitive.content
      val m = open(name)
      val ground = Ground.of(m, width, height)
      hours.zip(o.array("hours").map { it.jsonObject }).forEachIndexed { k, (h, theirs) ->
        val weather = SceneWeather.of(h.getValue("code").jsonPrimitive.int, h.number("mm"), h.number("windKmh"))
        val moment = momentOf(m.lat, m.lon, h.getValue("t").jsonPrimitive.long, 3600, weather)
        val tones = tonesOf(MountainColours(coloursAt(MOUNTAIN, moment)), moment, SkyColours(coloursAt(SKY, moment)), PLACES.getValue(name).tones)
        val light = lightingOf(m, moment, tones, Shine(m, moment), h.getValue("snowFromM").jsonPrimitive.doubleOrNull.takeIf { !m.sea })
        val pixels = ground.coloured(m, light)
        // Nearly all are the same to a thousandth; a colour that falls on the half of a level is rounded one way or the other.
        assertArrayEquals("$name: the mean colour at hour $k", theirs.getValue("mean").numbers(), mean(pixels), 0.2)
        // The others by their mean only.
        val some = theirs["pixels"] ?: return@forEachIndexed
        assertEquals("$name: tones at hour $k", theirs.block("tones").mapValues { colour(it.value) }, Tone.entries.associate { nameOf(it) to tones[it] })
        // The two sides round sunrise and sunset to a few seconds of each other, which moves a low light a little.
        assertArrayEquals("$name: light at hour $k", theirs.getValue("light").numbers(), doubleArrayOf(light.right, light.sun, light.sunAboveM, light.haze, light.mist, light.shineX, light.shine), 0.05)
        checkPixels("$name at hour $k", some.jsonPrimitive.content.split(' '), pixels)
      }
    }
  }

  @Test
  fun `its land let go, a view still tells where an altitude is seen`() {
    for (name in PLACES.keys) {
      val whole = open(name)
      val closed = open(name).apply { close() }
      for (m in listOf(whole.lowM, (whole.lowM + whole.highM) / 2, whole.highM)) assertEquals("$name at $m m", whole.seenAt(m), closed.seenAt(m), 0.0)
      assertTrue(name, closed.planes.all { it.at(Field.Z, 0) == 0 })
    }
  }

  /** The mean red, green, blue and opacity of a picture; what is not drawn has no colour on the site. */
  private fun mean(pixels: IntArray): DoubleArray {
    val sums = LongArray(4)
    for (argb in pixels) {
      val opacity = argb ushr 24
      sums[3] += opacity.toLong()
      if (opacity == 0) continue
      sums[0] += red(argb).toLong()
      sums[1] += green(argb).toLong()
      sums[2] += blue(argb).toLong()
    }
    return DoubleArray(4) { sums[it].toDouble() / pixels.size }
  }

  /** One pixel in 211 of a picture, to a level of each channel. */
  private fun checkPixels(name: String, theirs: List<String>, pixels: IntArray) {
    assertEquals((pixels.size + 210) / 211, theirs.size)
    val worst =
      theirs.withIndex().maxOf { (k, text) ->
        val rgba = text.toLong(16).toInt()
        val argb = pixels[k * 211]
        if (argb == 0) rgba and 255
        else maxOf(abs(red(argb) - (rgba ushr 24)), abs(green(argb) - (rgba shr 16 and 255)), abs(blue(argb) - (rgba shr 8 and 255)), abs((argb ushr 24) - (rgba and 255)))
      }
    assertTrue("$name: a channel is $worst off", worst <= 1)
    assertTrue("$name: ground and sky", theirs.any { it.endsWith("ff") } && theirs.any { it.endsWith("00") })
  }
}

package fr.auxfilsdesidees.vigie.ui.scene

import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.double
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What a scene is worked out from, against the figures the site's own code gives (`e2e/fixtures/drawn-scenes.json`, that very file,
 * written and checked by `src/lib/scene/reference.test.ts`): the same chance, the same light, the same relief.
 */
class SceneReferenceTest {
  private companion object {
    /** Chance is written as a whole number out of 2³². */
    const val WHOLE = 4_294_967_296.0

    /** Angles and points are written to a thousandth. */
    const val NEAR = 6e-4

    /** What is drawn on the sand of a beach, under the names the site's code gives it. */
    val ON_SAND =
      mapOf(
        "tents" to TENTS,
        "crest" to CREST,
        "caique" to CAIQUE,
        "granite" to GRANITE,
        "parasols" to PARASOLS,
        "umbrellaPine" to UMBRELLA_PINE,
        "breakwater" to BREAKWATER,
        "deauvilleBeach" to DEAUVILLE_BEACH,
        "flobarts" to FLOBARTS,
        "palings" to PALINGS,
        "tamarisks" to TAMARISKS,
        "catalanBoats" to CATALAN_BOATS,
        "agave" to AGAVE,
        "blueChairs" to BLUE_CHAIRS,
      )
  }

  private val site = Json.parseToJsonElement(File("../../e2e/fixtures/drawn-scenes.json").readText(Charsets.UTF_8)).jsonObject

  private fun asset(name: String) = GZIPInputStream(File("src/main/assets/scene/$name.bin").inputStream()).use { it.readBytes() }

  private fun JsonObject.array(key: String): JsonArray = getValue(key).jsonArray

  private fun JsonObject.block(key: String): JsonObject = getValue(key).jsonObject

  private fun JsonElement.numbers(): DoubleArray = jsonArray.map { it.jsonPrimitive.double }.toDoubleArray()

  private fun colour(e: JsonElement): Int = ink(e.jsonPrimitive.content.removePrefix("#").toInt(16))

  private fun colours(e: JsonElement): List<String> = e.jsonArray.map { it.jsonPrimitive.content }

  private fun written(colours: IntArray): List<String> = colours.map { "#%06x".format(it and 0xffffff) }

  @Test
  fun `the files are the site's`() {
    fun copied(place: DrawnPlace, folder: String) =
      assertArrayEquals(place.file, File("../../src/lib/scene/$folder/${place.file}.bin").readBytes(), File("src/main/assets/scene/${place.file}.bin").readBytes())
    DrawnScenes.MOUNTAINS.forEach { copied(it, "data") }
    DrawnScenes.BEACHES.forEach { copied(it, "coasts") }
  }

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
  fun `the mountain is read and lit as on the site`() {
    val o = site.block("mountain")
    val m = readMountain(asset("la-clusaz"))
    assertEquals(o.getValue("steep").jsonPrimitive.double, m.steep, 1e-6)
    assertEquals(o.getValue("lowM").jsonPrimitive.double, m.lowM, 0.0)
    assertEquals(o.getValue("highM").jsonPrimitive.double, m.highM, 0.0)
    assertEquals(o.getValue("planes").jsonPrimitive.int, m.planes.size)
    assertEquals(o.getValue("runs").jsonPrimitive.int, m.runs.size)
    checkHours(o.array("hours"), m.lat, m.lon, MOUNTAIN)

    val width = o.getValue("width").jsonPrimitive.int
    val height = o.getValue("height").jsonPrimitive.int
    val shape = shapeOf(m, width, height)
    for (picture in o.array("pictures").map { it.jsonObject }) {
      val hour = o.array("hours")[picture.getValue("hour").jsonPrimitive.int].jsonObject
      val moment = momentOf(m.lat, m.lon, hour.getValue("t").jsonPrimitive.long, 3600, weatherOf(hour))
      val hills = MountainColours(coloursAt(MOUNTAIN, moment))
      val pixels = colourShape(m, shape, lightingOf(m, moment, hills, picture.getValue("snowFromM").jsonPrimitive.doubleOrNull))
      checkPixels("snow from ${picture["snowFromM"]}", picture.getValue("pixels"), pixels, 211)
    }
  }

  /** One pixel in [step] of a picture, to a level of each channel. */
  private fun checkPixels(name: String, site: JsonElement, pixels: IntArray, step: Int) {
    val theirs = site.jsonPrimitive.content.split(' ')
    assertEquals((pixels.size + step - 1) / step, theirs.size)
    val worst =
      theirs.withIndex().maxOf { (k, text) ->
        val rgba = text.toLong(16).toInt()
        val argb = pixels[k * step]
        maxOf(abs(red(argb) - (rgba ushr 24)), abs(green(argb) - (rgba shr 16 and 255)), abs(blue(argb) - (rgba shr 8 and 255)), abs((argb ushr 24) - (rgba and 255)))
      }
    assertTrue("$name: a channel is $worst off", worst <= 1)
    assertTrue("$name: rock and sky", theirs.any { it.endsWith("ff") } && theirs.any { it.endsWith("00") })
  }

  private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

  @Test
  fun `every mountain is composed and read as on the site`() {
    val noon = site.block("mountain").array("hours")[1].jsonObject
    val width = 320
    val sites = site.array("mountains").map { it.jsonObject }
    assertEquals(sites.map { it.text("name") }, DrawnScenes.MOUNTAINS.map { it.file })
    sites.zip(DrawnScenes.MOUNTAINS).forEach { (o, place) ->
      val name = place.file
      val composed = o.block("composed")
      assertEquals(composed.array("areas").map { it.jsonPrimitive.content }, place.areas)
      assertEquals(composed.block("subject").text("fr"), place.subject)
      assertEquals("$name: runs", composed.text("runs") == "true", place.runs)
      val v = composed.block("village")
      fun yes(key: String) = v[key]?.jsonPrimitive?.content == "true"
      assertEquals(v.getValue("church").jsonPrimitive.double, place.village.church, 0.0)
      assertEquals(v.text("tower"), place.village.tower.name.lowercase())
      assertEquals(v.text("houses"), place.village.houses.name.lowercase())
      assertEquals(v.getValue("count").jsonPrimitive.int, place.village.count)
      assertEquals(v.getValue("altitudeM").jsonPrimitive.int, place.village.altitudeM)
      assertEquals(v.getValue("seed").jsonPrimitive.int, place.village.seed)
      assertEquals("$name: hillock", yes("hillock"), place.village.hillock)
      assertEquals("$name: fence", yes("fence"), place.village.fence)
      assertEquals("$name: tree", v["tree"]?.jsonPrimitive?.double, place.village.tree)
      assertEquals("$name: lake", v["lake"]?.jsonPrimitive?.double, place.village.lake)
      assertEquals(v.array("firs").map { fir -> fir.numbers().let { (from, tall) -> from to tall } }, place.village.firs)

      val m = readMountain(asset(name))
      val stage = place.stage(asset(name))
      assertEquals(composed.getValue("seed").jsonPrimitive.int, stage.seed)
      assertArrayEquals(name, o.getValue("read").numbers(), doubleArrayOf(m.steep, m.lowM, m.highM, m.planes.size.toDouble(), m.runs.size.toDouble()), 1e-6)
      assertEquals("$name: runs drawn where they are credited", place.runs, m.runs.isNotEmpty())
      assertEquals(o.array("landmarks").size, m.landmarks.size)
      o.array("landmarks").zip(m.landmarks).forEach { (theirs, mark) ->
        val x = acrossOf(640.0, m, mark.azimuth)
        assertEquals(theirs.jsonArray[0].jsonPrimitive.content, mark.kind)
        assertEquals(theirs.jsonArray[1].jsonPrimitive.double, x, NEAR)
        assertEquals("$name: ridge under ${mark.kind}", theirs.jsonArray[2].jsonPrimitive.double, ridgeAt(m, 640.0, x), NEAR)
      }
      val moment = momentOf(m.lat, m.lon, noon.getValue("t").jsonPrimitive.long, 3600, weatherOf(noon))
      val hills = MountainColours(coloursAt(MOUNTAIN, moment))
      checkPixels(name, o.getValue("pixels"), colourShape(m, shapeOf(m, width, 200), lightingOf(m, moment, hills, 1500.0)), 1009)
    }
  }

  @Test
  fun `every beach is composed and read as on the site`() {
    val noon = site.block("beach").array("hours")[1].jsonObject
    val sites = site.array("beaches").map { it.jsonObject }
    assertEquals(sites.map { it.text("name") }, DrawnScenes.BEACHES.map { it.file })
    sites.zip(DrawnScenes.BEACHES).forEach { (o, place) ->
      val name = place.file
      val style = place.style
      val composed = o.block("composed")
      val coast = readCoast(asset(name), style)
      assertEquals(composed.block("subject").text("fr"), place.subject)
      assertEquals("$name: colours", composed.array("colours").map { if (it is JsonNull) null else colour(it) }, listOf(coast.sand, coast.rock, coast.water, style.ground))
      assertEquals(composed.array("landmarks").size, style.landmarks.size)
      composed.array("landmarks").zip(style.landmarks).forEach { (theirs, mark) ->
        val at =
          when (val at = mark.at) {
            is Place.Light -> listOf(at.index.toDouble())
            is Place.Toward -> listOf(at.azimuth, at.metres)
            is Place.Metres -> listOf(at.east, at.north)
          }
        assertArrayEquals("$name: a landmark", theirs.numbers(), (at + (mark.before ?: 0.0)).toDoubleArray(), 0.0)
      }
      assertEquals(composed.array("ownLights").map { it.jsonPrimitive.int }, style.ownLights)
      assertEquals("$name: houses", composed.text("bareNearby") == "true", style.bareNearby)
      assertEquals("$name: grass", composed.text("grass") == "true", style.grass)
      val (at, board) = composed.array("walker")
      assertEquals(at.jsonPrimitive.doubleOrNull, style.walker?.at)
      assertEquals("$name: board", board.jsonPrimitive.content == "true", style.walker?.board)
      assertEquals("$name: on the sand", composed["onSand"]?.jsonPrimitive?.contentOrNull, ON_SAND.entries.find { it.value === style.onSand }?.key)
      assertEquals("$name: something on the sand", style.onSand != null, composed["onSand"] !is JsonNull)
      val town = composed["town"] as? JsonObject
      assertEquals("$name: a town", town != null, style.town != null)
      town?.let {
        assertEquals("$name: walls", it.array("walls").map(::colour), style.town!!.walls.map(::ink))
        assertEquals("$name: roofs", it.array("roofs").map(::colour), style.town.roofs.map(::ink))
        assertEquals("$name: how high a roof is", it.getValue("roofM").jsonPrimitive.double, style.town.roofM, 0.0)
        assertEquals("$name: chimneys", it["chimneys"]?.jsonPrimitive?.content == "true", style.town.chimneys)
      }
      assertEquals("$name: moving", composed.text("moving") == "true", style.moving != null)

      assertArrayEquals(
        name,
        o.getValue("read").numbers(),
        doubleArrayOf(coast.eyeM, coast.azimuth, coast.bands.size.toDouble(), coast.lights.size.toDouble(), if (coast.cove) 1.0 else 0.0),
        1e-9,
      )
      val look = Look(coast, 640.0)
      assertArrayEquals("$name: shore", o.getValue("shore").numbers(), doubleArrayOf(4.0, 160.0, 320.0, 480.0, 636.0).map(look::shore).toDoubleArray(), NEAR)
      val crests = style.landmarks.mapNotNull { it.at as? Place.Toward }.map { crestAt(coast, look, it.azimuth, it.metres) }
      assertEquals("$name: crests", o.array("crests").size, crests.size)
      o.array("crests").zip(crests).forEach { (theirs, crest) ->
        if (theirs is JsonNull) assertEquals("$name: no land behind a landmark", null, crest) else assertEquals("$name: a crest", theirs.jsonPrimitive.double, crest!!, NEAR)
      }
      val towers = towersOf(coast, look, style)
      assertEquals("$name: lighthouses", o.array("towers").size, towers.size)
      o.array("towers").zip(towers).forEach { (theirs, tower) -> assertArrayEquals(name, theirs.numbers(), doubleArrayOf(tower.x, tower.foot, tower.top, tower.metres), NEAR) }
      val moment = momentOf(coast.lat, coast.lon, noon.getValue("t").jsonPrimitive.long, 3600, weatherOf(noon))
      val tones = Tones(coast, SkyColours(coloursAt(SKY, moment)), CoastColours(coloursAt(COAST, moment)), moment.light)
      assertEquals("$name: sea and sand", o.array("tones").map(::colour), listOf(tones.sea, tones.beach))
    }
  }

  @Test
  fun `the antenna of La Rhune stands on the summit the relief draws`() {
    val coast = readCoast(asset("luz"), BEACH_STYLES.getValue("luz"))
    val look = Look(coast, 640.0)
    val at = RHUNE.at as Place.Toward
    val top = crestAt(coast, look, at.azimuth, at.metres)!!
    // Nothing beside it is higher, and it is well over the houses.
    for (aside in -80..80) assertTrue("$aside", (crestAt(coast, look, at.azimuth + aside / 20.0, at.metres) ?: HORIZON) >= top)
    assertTrue("$top", top < HORIZON - 50)
    assertEquals("no relief is drawn behind the back", null, crestAt(coast, look, at.azimuth + 180, at.metres))
  }

  @Test
  fun `the lines of a silhouette are read to the tenth, and a beach may have no land of its own`() {
    fun bands(name: String) = readCoast(asset(name), BEACH_STYLES.getValue(name)).bands.flatMap { it.outlines }
    // Two beaches whose lines were redrawn have tenths, the tops as well as the rock under the grass.
    assertTrue(bands("luz").any { o -> o.top.any { it % 1 != 0.0 } })
    assertTrue(bands("nice").any { o -> o.rock.orEmpty().any { it != null && it % 1 != 0.0 } })
    // All the land of Cassis is drawn by its landmarks: its file has only what is under the horizon, 100 km away.
    assertTrue(bands("cassis").all { o -> o.metres.all { it > 100_000 } && o.top.all { it < 0 } })
  }

  @Test
  fun `the beach is read and laid out as on the site`() {
    val o = site.block("beach")
    val coast = readCoast(asset("etretat"), BEACH_STYLES.getValue("etretat"))
    assertEquals(o.getValue("bands").jsonPrimitive.int, coast.bands.size)
    checkHours(o.array("hours"), coast.lat, coast.lon, COAST)
    val look = Look(coast, 640.0)
    for (case in o.array("shore")) {
      val (x, shore, swell, wet) = case.numbers()
      assertEquals("shore at $x", shore, look.shore(x), NEAR)
      assertEquals("swell at $x", swell, look.swell(x), NEAR)
      assertEquals("wet at $x", wet == 1.0, look.wet(x))
    }
    for (case in o.array("closeness")) case.numbers().let { (metres, value) -> assertEquals(value, closeness(metres), 1e-6) }
    val towers = towersOf(coast, look, BEACH_STYLES.getValue("etretat"))
    assertEquals(o.array("towers").size, towers.size)
    o.array("towers").zip(towers).forEach { (theirs, tower) -> assertArrayEquals(theirs.numbers(), doubleArrayOf(tower.x, tower.foot, tower.top, tower.metres), NEAR) }
    val noon = o.array("hours")[1].jsonObject
    val moment = momentOf(coast.lat, coast.lon, noon.getValue("t").jsonPrimitive.long, 3600, weatherOf(noon))
    val tones = Tones(coast, SkyColours(coloursAt(SKY, moment)), CoastColours(coloursAt(COAST, moment)), moment.light)
    val theirs = o.block("tones")
    assertEquals(colour(theirs.getValue("sea")), tones.sea)
    assertEquals(colour(theirs.getValue("beach")), tones.beach)
    assertEquals(theirs.getValue("ownShare").jsonPrimitive.double, tones.ownShare, 1e-3)
  }
}

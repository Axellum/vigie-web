package fr.auxfilsdesidees.vigie.data

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The site's own base map at low zooms (`docs/basemap.md` of vigie-web), as the app asks it. */
class BaseTilesTest {
  private val then = "https://tiles.openfreemap.org/backup_planet/20261122_124456_pt/{z}/{x}/{y}.pbf"
  private val siteTiles = "vigie-base://tile/{z}/{x}/{y}?local=/data/basemap/20261122/dark&then=$then"

  @Test
  fun `the zooms and boxes are the site's own (src lib basemap-coverage json)`() {
    // Gradle runs the tests in android/app; the site's file is at the root of the repository.
    val coverage = Json.parseToJsonElement(File("../../src/lib/basemap-coverage.json").readText()).jsonObject
    assertEquals(coverage.getValue("worldMaxZoom").jsonPrimitive.int, BaseTiles.WORLD_MAX_ZOOM)
    assertEquals(coverage.getValue("maxZoom").jsonPrimitive.int, BaseTiles.MAX_ZOOM)
    val boxes = coverage.getValue("boxes").jsonObject.values.map { box -> box.jsonArray.map { it.jsonPrimitive.double } }
    assertEquals(boxes, BaseTiles.BOXES.map { it.toList() })
  }

  @Test
  fun `the copy holds the world to zoom 5, France and the overseas departments to zoom 8`() {
    assertTrue(BaseTiles.held(0, 0, 0))
    assertTrue(BaseTiles.held(5, 3, 30))
    // Brest at zoom 8 (x 124, y 88), Fort-de-France at zoom 8 (x 84, y 117).
    assertTrue(BaseTiles.held(8, 124, 88))
    assertTrue(BaseTiles.held(8, 84, 117))
    // New York at zoom 6, and anything above zoom 8.
    assertFalse(BaseTiles.held(6, 18, 24))
    assertFalse(BaseTiles.held(9, 250, 178))
  }

  @Test
  fun `the site's protocol becomes an https address the phone can ask`() {
    assertEquals("https://site.test/data/basemap/20261122/dark/{z}/{x}/{y}.pbf?then=$then", BaseTiles.tilesForApp(siteTiles, "https://site.test/"))
    // Without the site, OpenFreeMap's alone; an address of before as it is.
    assertEquals(then, BaseTiles.tilesForApp(siteTiles, null))
    assertEquals(then, BaseTiles.tilesForApp(then, "https://site.test"))
  }

  @Test
  fun `the style of the site loses its protocol, the rest of it as served`() {
    val style =
      """{"version":8,"sources":{"openmaptiles":{"type":"vector","tiles":["$siteTiles"],"maxzoom":14},"ne2_shaded":{"type":"raster","tiles":["https://tiles.openfreemap.org/natural_earth/ne2sr/{z}/{x}/{y}.png"]}},"layers":[{"id":"background","type":"background"}]}"""
    val sources = Json.parseToJsonElement(SeaMap.styleForApp(style, "https://site.test")).jsonObject.getValue("sources").jsonObject
    val tiles = sources.getValue("openmaptiles").jsonObject.getValue("tiles").jsonArray.single().jsonPrimitive.content
    assertEquals("https://site.test/data/basemap/20261122/dark/{z}/{x}/{y}.pbf?then=$then", tiles)
    assertEquals(14, sources.getValue("openmaptiles").jsonObject.getValue("maxzoom").jsonPrimitive.int)
    assertEquals(Json.parseToJsonElement(style).jsonObject.getValue("sources").jsonObject.getValue("ne2_shaded"), sources.getValue("ne2_shaded"))
    assertFalse(SeaMap.styleForApp(style).contains("vigie-base"))
  }

  @Test
  fun `a tile held is asked from the site, the others and a refused one from OpenFreeMap`() {
    val asked = mutableListOf<String>()
    var siteAnswers = 200
    val client =
      OkHttpClient.Builder()
        .addInterceptor(BaseTiles.Interceptor())
        .addInterceptor { chain ->
          val url = chain.request().url.toString()
          asked += url
          val code = if (url.startsWith("https://site.test")) siteAnswers else 200
          Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("x").body("tile".toResponseBody("application/x-protobuf".toMediaType())).build()
        }
        .build()
    fun get(z: Int, x: Int, y: Int): Int {
      val url = BaseTiles.tilesForApp(siteTiles, "https://site.test").replace("{z}", "$z").replace("{x}", "$x").replace("{y}", "$y")
      return client.newCall(Request.Builder().url(url).build()).execute().use { it.code }
    }
    assertEquals(200, get(8, 124, 88))
    assertEquals(200, get(12, 2000, 1420))
    siteAnswers = 404
    assertEquals(200, get(7, 64, 44))
    assertEquals(
      listOf(
        "https://site.test/data/basemap/20261122/dark/8/124/88.pbf",
        "https://tiles.openfreemap.org/backup_planet/20261122_124456_pt/12/2000/1420.pbf",
        "https://site.test/data/basemap/20261122/dark/7/64/44.pbf",
        "https://tiles.openfreemap.org/backup_planet/20261122_124456_pt/7/64/44.pbf",
      ),
      asked,
    )
  }

  @Test
  fun `the site's sprites and glyphs are answered with the app's copy of OpenFreeMap's`() {
    val root = File("src/main/assets/map")
    val files = File(root, "files.txt").readLines().filter { it.isNotBlank() }.toSet()
    val bundle = BundledMap(files) { path -> File(root.parentFile, path).takeIf { it.isFile }?.readBytes() }
    assertEquals("tiles.openfreemap.org/fonts/Noto Sans Regular/0-255.pbf", bundle.pathOf("https://site.test/data/basemap/20261122/fonts/Noto%20Sans%20Regular/0-255.pbf"))
    assertEquals("tiles.openfreemap.org/sprites/ofm_f384/ofm@2x.png", bundle.pathOf("https://site.test/data/basemap/20261122/sprites/ofm_f384/ofm@2x.png"))
    assertEquals(null, bundle.pathOf("https://site.test/data/basemap/20261122/dark/5/15/10.pbf"))
  }

}

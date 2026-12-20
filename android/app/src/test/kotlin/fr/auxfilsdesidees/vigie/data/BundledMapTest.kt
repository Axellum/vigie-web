package fr.auxfilsdesidees.vigie.data

import java.io.File
import java.net.URLEncoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The base maps the app carries (`assets/map/`, `tools/basemap_assets.py`): complete, and answered without the network. */
class BundledMapTest {
  // Gradle runs the tests in android/app.
  private val root = File("src/main/assets/map")
  private val files = File(root, "files.txt").readLines().filter { it.isNotBlank() }.toSet()
  private val bundle = BundledMap(files) { path -> File(root.parentFile, path).takeIf { it.isFile }?.readBytes() }

  @Test
  fun `every file listed is in the app, and every file in the app is listed`() {
    val onDisk = File(root, "files").walkTopDown().filter { it.isFile }.map { it.relativeTo(File(root, "files")).invariantSeparatorsPath }.toSet()
    assertEquals(onDisk, files)
  }

  @Test
  fun `the two styles are in the app, with their sprites, their fonts for French and the IGN's TileJSON`() {
    for (name in listOf(MapStyles.DARK, MapStyles.PLAN_IGN)) {
      val text = requireNotNull(bundle.style(name)) { "no style $name in the app" }
      assertTrue(SeaMap.isStyle(text))
      val style = Json.parseToJsonElement(text).jsonObject
      val sprite = style.getValue("sprite").jsonPrimitive.content
      for (suffix in listOf(".json", ".png", "@2x.json", "@2x.png")) assertTrue("$name: $sprite$suffix", bundle.bytes("$sprite$suffix") != null)
      val glyphs = style.getValue("glyphs").jsonPrimitive.content
      val stacks = fontStacks(style)
      assertTrue("$name has fonts", stacks.isNotEmpty())
      for (stack in stacks) for (range in listOf("0-255", "256-511", "8192-8447")) {
        val url = glyphs.replace("{fontstack}", URLEncoder.encode(stack, "UTF-8").replace("+", "%20")).replace("{range}", range)
        assertTrue("$name: $url", bundle.bytes(url) != null)
      }
      style.getValue("sources").jsonObject.values.mapNotNull { (it.jsonObject["url"] as? JsonPrimitive)?.content }.forEach { url ->
        assertTrue("$name: $url", bundle.bytes(url) != null)
      }
    }
  }

  @Test
  fun `an address is the app's only when listed, never with a query, and only in https`() {
    val font = "https://tiles.openfreemap.org/fonts/Noto%20Sans%20Regular/0-255.pbf"
    assertEquals("tiles.openfreemap.org/fonts/Noto Sans Regular/0-255.pbf", bundle.pathOf(font))
    assertNull(bundle.pathOf("$font?x=1"))
    assertNull(bundle.pathOf(font.replace("https", "http")))
    // A range the app does not carry (Cyrillic) is asked from the network.
    assertNull(bundle.pathOf("https://tiles.openfreemap.org/fonts/Noto%20Sans%20Regular/1024-1279.pbf"))
    assertNull(bundle.pathOf("not an address"))
  }

  @Test
  fun `MapLibre's client gets what the app carries without the network, with its type`() {
    val client = OkHttpClient.Builder().addInterceptor(BundledMap.Interceptor(bundle)).build()
    val url = "https://tiles.openfreemap.org/sprites/ofm_f384/ofm@2x.png"
    client.newCall(Request.Builder().url(url).build()).execute().use { answer ->
      assertEquals(200, answer.code)
      assertEquals("image/png", answer.header("Content-Type"))
      assertArrayEquals(bundle.bytes(url), answer.body!!.bytes())
    }
  }

  @Test
  fun `MapLibre shares the app's client without its cache, and answers from the app first`() {
    val client = Http.forMapLibre(bundle)
    assertNull(client.cache)
    assertEquals(Http.client.connectionPool, client.connectionPool)
    val url = "https://tiles.openfreemap.org/fonts/Noto%20Sans%20Regular/0-255.pbf"
    client.newCall(Request.Builder().url(url).build()).execute().use { answer ->
      assertEquals(200, answer.code)
      assertArrayEquals(bundle.bytes(url), answer.body!!.bytes())
    }
  }

  @Test
  fun `a style kept on the phone comes before the app's, and a copy that is not a style is not used`() {
    val shelf = MemoryShelf()
    val styles = MapStyles(shelf) { name -> if (name == "dark") APP else null }
    assertEquals(APP, styles.kept("dark"))
    styles.keep("dark", READ)
    assertEquals(READ, styles.kept("dark"))
    shelf.write("dark", "<html>maintenance</html>")
    assertEquals(APP, styles.kept("dark"))
    assertNull(styles.kept("plan-ign"))
  }

  @Test
  fun `a source the app carries as a file takes its address, the rest of the style is kept`() {
    val style = """{"version":8,"sources":{"base":{"type":"vector","tiles":["https://x.test/{z}/{x}/{y}.pbf"],"maxzoom":8},"other":{"type":"raster","tiles":["https://y.test"]}},"layers":[]}"""
    val changed = Json.parseToJsonElement(SeaMap.withLocalSources(style, mapOf("base" to "mbtiles:///data/base.mbtiles"))).jsonObject
    val base = changed.getValue("sources").jsonObject.getValue("base").jsonObject
    assertEquals("mbtiles:///data/base.mbtiles", base.getValue("url").jsonPrimitive.content)
    assertNull(base["tiles"])
    assertEquals(8, base.getValue("maxzoom").jsonPrimitive.content.toInt())
    assertEquals(Json.parseToJsonElement(style).jsonObject.getValue("sources").jsonObject.getValue("other"), changed.getValue("sources").jsonObject.getValue("other"))
    assertEquals(style, SeaMap.withLocalSources(style, emptyMap()))
    assertEquals(style, SeaMap.withLocalSources(style, mapOf("absent" to "mbtiles:///a")))
  }

  @Test
  fun `the bundled dark style matches the site's night-blue table in basemap ts`() {
    val basemapTs = File("../../src/lib/server/basemap.ts").readText(Charsets.UTF_8)
    val tableMatch = Regex("""export const DARK_LAYER_PAINT[^=]*=\s*(\{[\s\S]*?\n\});""").find(basemapTs)
    requireNotNull(tableMatch) { "DARK_LAYER_PAINT not found in src/lib/server/basemap.ts" }
    // Convert the TypeScript object literal (single quotes, unquoted keys, trailing commas) into strict JSON.
    val rawObj = tableMatch.groupValues[1]
    val asJson =
      rawObj
        .replace("'", "\"")
        .replace(Regex("""([{,]\s*)([A-Za-z0-9_]+)(\s*:)"""), "$1\"$2\"$3")
        .replace(Regex(""",(\s*[}\]])"""), "$1")
    val expected = Json.parseToJsonElement(asJson).jsonObject
    val dark = Json.parseToJsonElement(requireNotNull(bundle.style(MapStyles.DARK))).jsonObject
    val layers = dark.getValue("layers").jsonArray.associateBy { it.jsonObject.getValue("id").jsonPrimitive.content }.mapValues { it.value.jsonObject }

    for ((layerId, patchElement) in expected) {
      val layer = requireNotNull(layers[layerId]) { "missing layer $layerId in bundled dark.json" }
      val paint = layer.getValue("paint").jsonObject
      for ((prop, want) in patchElement.jsonObject) {
        assertEquals("dark.json $layerId.$prop", want, paint[prop])
      }
    }
    assertEquals(SeaMap.LAND, layers.getValue("background").getValue("paint").jsonObject.getValue("background-color").jsonPrimitive.content)
    assertEquals(SeaMap.WATER, layers.getValue("water").getValue("paint").jsonObject.getValue("fill-color").jsonPrimitive.content)
  }

  /** The font lists of a style's symbol layers, as MapLibre names them in a glyph address. */
  private fun fontStacks(style: JsonObject): Set<String> {
    val found = mutableSetOf<String>()
    fun walk(value: JsonElement) {
      when (value) {
        is JsonArray ->
          if (value.isNotEmpty() && value.all { it is JsonPrimitive && it.isString } && value.none { it.jsonPrimitive.content in setOf("step", "literal", "zoom", "get") })
            found += value.joinToString(",") { it.jsonPrimitive.content }
          else value.forEach(::walk)
        is JsonObject -> value.values.forEach(::walk)
        else -> Unit
      }
    }
    style.getValue("layers").jsonArray.forEach { layer -> layer.jsonObject["layout"]?.jsonObject?.get("text-font")?.let(::walk) }
    return found
  }

  private class MemoryShelf : Shelf {
    val map = mutableMapOf<String, String>()

    override fun read(name: String): String? = map[name]

    override fun write(name: String, text: String) {
      map[name] = text
    }

    override fun delete(name: String) {
      map.remove(name)
    }

    override fun names(): List<String> = map.keys.toList()
  }

  private companion object {
    const val APP = """{"version":8,"sources":{},"layers":[{"id":"background","type":"background"}]}"""
    const val READ = """{"version":8,"sources":{},"layers":[{"id":"background","type":"background"},{"id":"water","type":"fill"}]}"""
  }
}

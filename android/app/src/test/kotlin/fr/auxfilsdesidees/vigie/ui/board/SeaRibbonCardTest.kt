package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * The ribbon of the app against the card's own: `card_sea_ribbon.json` is what `marineRibbon` of the Home Assistant card
 * (vigie-card.js) draws, run by Node on the answers of the fixture, for each case: the language, the offset of the place, the
 * time, the width and a variant of the data (the note at its bounds, the sun unknown, a small swell, five tides, hours missing,
 * a beach off the coast of the baïnes). Every word, band, bar, dot and line must be the card's, to the 0.1 of its SVG; the only
 * difference is the one wanted: a day's name that would touch the next one at the left edge, or end past the right edge, is
 * left out (the card writes the first and cuts the second). At the hours where the sea has no wind or no gusts, the beach is read without
 * those of its weather, which the app draws where the sea has none and the card does not.
 */
class SeaRibbonCardTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val card = Json.parseToJsonElement(fixture("card_sea_ribbon.json")).jsonObject
  private val surf = Json.parseToJsonElement(fixture("beach_corsaires_surf_72h.json")).jsonObject
  private val activities = fixture("beach_corsaires_activities_72h.json")
  private val point = fixture("beach_corsaires_point_72h.json")

  /** The card's names of its colours, as the app's tones. */
  private val tones = mapOf("texte" to "text", "pluie" to "rain", "vert" to "green", "jaune" to "yellow", "rouge" to "red")

  @After
  fun french() {
    LangRes.french()
    VigieColors.palette = AppPalette.Sky
  }

  /** The surf answer with the patches of a variant, as the generator applied them. */
  private fun variant(name: String): String {
    val v = card.getValue("variants").jsonObject.getValue(name).jsonObject
    val hours = surf.getValue("hours").jsonArray.map { it.jsonObject }.toMutableList()
    for (p in v.getValue("hours").jsonArray) {
      val (i, path, value) = p.jsonArray.let { Triple(it[0].jsonPrimitive.int, it[1].jsonArray.map { k -> k.jsonPrimitive.content }, it[2]) }
      if (i >= hours.size) continue
      hours[i] = set(hours[i], path, value)
    }
    val drop = v["drop"]?.jsonArray?.map { it.jsonPrimitive.int } ?: emptyList()
    val kept = hours.filterIndexed { i, _ -> i !in drop }
    val spot = JsonObject(surf.getValue("spot").jsonObject + v.getValue("spot").jsonObject)
    return JsonObject(surf + ("hours" to JsonArray(kept)) + ("spot" to spot)).toString()
  }

  private fun set(o: JsonObject, path: List<String>, value: JsonElement): JsonObject {
    val k = path.first()
    if (path.size > 1) return JsonObject(o + (k to set((o[k] as? JsonObject) ?: JsonObject(emptyMap()), path.drop(1), value)))
    val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content
    return when {
      text == "keep" -> o
      text != null && text.startsWith("x") -> {
        val old = (o[k] as? JsonPrimitive)?.doubleOrNull ?: return o
        JsonObject(o + (k to JsonPrimitive((old * text.drop(1).toDouble() * 100).roundToLong() / 100.0)))
      }
      value is JsonNull -> JsonObject(o + (k to JsonNull))
      else -> JsonObject(o + (k to value))
    }
  }

  private fun near(a: Float, b: Double) = abs(a - b) <= 0.06

  @Test
  fun `the ribbon is the card's, word for word and bar for bar, in every case`() {
    val cases = card.getValue("cases").jsonArray.map { it.jsonObject }
    assertTrue(cases.size >= 25)
    val texts = mutableMapOf<String, String>()
    var compared = 0
    for (c in cases) {
      val name = c.getValue("variant").jsonPrimitive.content
      val lang = c.getValue("lang").jsonPrimitive.content
      val off = c.getValue("offset").jsonPrimitive.int
      val now = c.getValue("now").jsonPrimitive.long
      val w = c.getValue("w").jsonPrimitive.float
      val wide = c.getValue("wide").jsonPrimitive.boolean
      val tag = "$name, $lang, UTC${off / 3600}, ${now}, $w"
      if (lang == "en") LangRes.english() else LangRes.french()
      val surfText = texts.getOrPut(name) { variant(name) }
      // Without the wind of its weather at the hours where the sea has no wind or no gusts: the app draws those of the weather, the card nothing.
      val beach = BeachParser.beach(BeachParser.keep(surfText, activities, point, null, now)!!)!!.let { b ->
        val whole = b.hours.filter { it.windKmh != null && it.gustKmh != null }.map { it.timeUtc }.toSet()
        b.copy(weather = b.weather!!.let { a -> a.copy(hours = a.hours.map { if (it.timeUtc in whole) it else it.copy(windKmh = null, gustKmh = null) }) })
      }
      val r = SeaBoard.ribbon(beach, now, off, w, wide)!!
      assertEquals(tag, c.getValue("hours").jsonPrimitive.int, r.hours.size)
      assertEquals(tag, c.getValue("h").jsonPrimitive.float, r.h)

      // the words but the days': the same, in the same place, anchor, size and colour
      fun norm(s: String) = s.replace('\u00A0', ' ')
      val cardWords = c.getValue("words").jsonArray.map { it.jsonArray }
      val (cardDays, cardRest) = cardWords.partition { it[2].jsonPrimitive.float == 11f }
      val (appDays, appRest) = r.words.partition { it.y == 11f }
      val want = cardRest.map { listOf(norm(it[0].jsonPrimitive.content), it[3].jsonPrimitive.content, it[4].jsonPrimitive.float.toString(), it[5].jsonPrimitive.content.let { k -> tones[k] ?: k }) to (it[1].jsonPrimitive.content.toDouble() to it[2].jsonPrimitive.content.toDouble()) }
      val got = appRest.map { listOf(norm(it.text), it.anchor, it.size.toString(), it.tone) to (it.x to it.y) }
      assertEquals(tag, want.map { it.first }.sortedBy { it.toString() }, got.map { it.first }.sortedBy { it.toString() })
      for ((k, xy) in want) {
        assertTrue("$tag: « ${k[0]} » at $xy", got.any { (gk, g) -> gk == k && near(g.first, xy.first) && near(g.second, xy.second) })
      }

      // the days: the app writes the card's, less one that would touch the next at the left edge or end past the right edge
      val d = cardDays.map { norm(it[0].jsonPrimitive.content) to it[1].jsonPrimitive.content.toDouble() }
      val fs = if (wide) 12f else 11f
      fun end(text: String, x: Double) = x + text.length * fs * 0.6
      for (a in appDays) assertTrue("$tag: day « ${a.text} »", d.any { (t, x) -> t == a.text && near(a.x, x) })
      // their anchor and size too, the card's
      for (a in appDays) {
        val k = cardDays.first { norm(it[0].jsonPrimitive.content) == a.text && near(a.x, it[1].jsonPrimitive.content.toDouble()) }
        assertEquals("$tag: anchor of « ${a.text} »", k[3].jsonPrimitive.content, a.anchor)
        assertEquals("$tag: size of « ${a.text} »", k[4].jsonPrimitive.float, a.size)
      }
      d.forEachIndexed { i, (t, x) ->
        if (appDays.any { it.text == t && near(it.x, x) }) {
          assertTrue("$tag: « $t » ends past the edge", i == 0 || end(t, x) <= w - 1)
          return@forEachIndexed
        }
        val why = if (i == 0) d.size > 1 && end(t, x) + 4 > d[1].second else end(t, x) > w - 1
        assertTrue("$tag: « $t » left out", why)
      }
      assertEquals(tag, cardDays.map { it[5].jsonPrimitive.content }.filterIndexed { i, _ -> appDays.any { a -> a.text == d[i].first && near(a.x, d[i].second) } }, appDays.map { it.tone })

      // the nights, the baïnes and the bars of the swell: place, size, colour and opacity
      val rects = c.getValue("rects").jsonArray.map { it.jsonArray }
      assertEquals(tag, rects.size, r.boxes.size)
      for (q in rects) {
        val tone = q[4].jsonPrimitive.content.let { tones[it] ?: it }
        val alpha = q[5].jsonPrimitive.float
        val hit = r.boxes.any { b ->
          b.tone == tone && abs(b.alpha - alpha) < 0.001f && near(b.x, q[0].jsonPrimitive.content.toDouble()) && near(b.y, q[1].jsonPrimitive.content.toDouble()) &&
            near(b.w, q[2].jsonPrimitive.content.toDouble()) && near(b.h, q[3].jsonPrimitive.content.toDouble())
        }
        assertTrue("$tag: box $q", hit)
      }

      // the dots of the high and low waters, the runs of the tide, the wind and the gusts, the midnights
      fun pts(e: JsonElement) = e.jsonArray.map { p -> p.jsonArray[0].jsonPrimitive.content.toDouble() to p.jsonArray[1].jsonPrimitive.content.toDouble() }
      fun same(what: String, want: List<Pair<Double, Double>>, got: List<Pair<Float, Float>>) {
        assertEquals("$tag: $what", want.size, got.size)
        want.zip(got).forEach { (a, b) -> assertTrue("$tag: $what $a / $b", near(b.first, a.first) && near(b.second, a.second)) }
      }
      same("dots", pts(c.getValue("dots")), r.extremes)
      for ((what, runs) in listOf("tide" to r.tide, "wind" to r.wind, "gusts" to r.gusts)) {
        val want = c.getValue(what).jsonArray
        assertEquals("$tag: $what runs", want.size, runs.size)
        want.zip(runs).forEach { (a, b) -> same(what, pts(a), b) }
      }
      val mids = c.getValue("midnights").jsonArray.map { it.jsonPrimitive.content.toDouble() }
      assertEquals(tag, mids.size, r.midnights.size)
      mids.zip(r.midnights).forEach { (a, b) -> assertTrue("$tag: midnight $a / $b", near(b, a)) }
      compared++
    }
    assertEquals(cases.size, compared)
  }
}

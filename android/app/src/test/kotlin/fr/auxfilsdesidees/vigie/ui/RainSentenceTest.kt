package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases of the sentence of the next 12 hours shared with the site and the Home Assistant card: the same facts from the same data. */
class RainSentenceTest {
  private val doc = Json.parseToJsonElement(File("../../e2e/fixtures/rain-sentence.json").readText(Charsets.UTF_8)).jsonObject
  private val base = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
  private val offset = doc.getValue("utcOffsetS").jsonPrimitive.long.toInt()

  private fun JsonElement?.orNull(): JsonElement? = this.takeUnless { it == null || it is JsonNull }

  private fun point(c: JsonObject): PointNow {
    val first = doc.getValue("firstHour").jsonPrimitive.long
    val now = c.getValue("now").jsonPrimitive.long
    val wet = c.getValue("wetHours").jsonObject
    val unknown = c["unknownHours"]?.jsonArray?.map { it.jsonPrimitive.intOrNull }.orEmpty()
    val hours =
      (0 until doc.getValue("hours").jsonPrimitive.long.toInt()).map { i ->
        val given = wet["${i + 10}"]?.jsonArray
        val mm = if (i + 10 in unknown) null else given?.get(0)?.jsonPrimitive?.doubleOrNull ?: 0.0
        HourWeather(first + i * 3600L, 5.0, mm, 10.0, 15.0, 270.0, if (given == null) 3 else given[1].jsonPrimitive.intOrNull, true)
      }
    val quarters =
      c["quarters"]?.jsonArray?.map { it.jsonObject }?.map {
        // The app counts a step from its start (`VigieParser`).
        ShortStep(it.getValue("end").jsonPrimitive.long - 900, null, it["kind"]?.jsonPrimitive?.contentOrNull, it["mm"]?.jsonPrimitive?.doubleOrNull)
      }
    val radar = c["radar"]?.jsonArray?.map { it.jsonPrimitive.doubleOrNull ?: 0.0 }
    return base.copy(
      serverUtc = now,
      utcOffsetS = offset,
      weatherCode = if ("currentCode" in c) c["currentCode"]?.jsonPrimitive?.intOrNull else 3,
      hours = hours,
      shortTerm = quarters?.let { requireNotNull(base.shortTerm).copy(intervalMinutes = 15, steps = it) },
      rainSoon = radar?.let { requireNotNull(base.rainSoon).copy(startUtc = now, rate5mMmH = it) },
    )
  }

  private fun flat(s: String?): String? = s?.replace('\u00A0', ' ')?.replace('’', '\'')

  @Test
  fun `the app says the facts of the shared cases`() {
    val wrong =
      doc.getValue("cases").jsonArray.map { it.jsonObject }.mapNotNull { c ->
        val now = c.getValue("now").jsonPrimitive.long
        val said = flat(PageWords.nextHours(point(c), now))
        val fact = c["fact"].orNull()?.jsonObject
        val ok =
          when (fact?.get("kind")?.jsonPrimitive?.content) {
            null -> said == null
            "rain" -> said?.startsWith("Pluie") == true && " jusqu'à " in said
            "snow" -> said?.startsWith("Neige") == true && " jusqu'à " in said
            "sky" -> said == "${Words.weather(51)}."
            else -> said == flat(c.getValue("fr").jsonPrimitive.content)
          }
        if (ok) null else "${c["name"]}: $said"
      }
    assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
  }

  @Test
  fun `the rain of the hour and the sentence say the same snow`() {
    val c = doc.getValue("cases").jsonArray.map { it.jsonObject }.single { it["name"]?.jsonPrimitive?.content == "the radar sees rain now, and it snows" }
    assertEquals("Il neige", HomeBoard.rainTile(point(c), c.getValue("now").jsonPrimitive.long)?.head)
  }

  @Test
  fun `the wind of the day never says the same figure twice`() {
    for (c in doc.getValue("windOfTheDay").jsonArray.map { it.jsonObject }) {
      val d = Day("2026-11-24", 3, 5.0, 9.0, 0.0, windMaxKmh = c.getValue("windMax").jsonPrimitive.doubleOrNull, gustMax = c.getValue("gustMax").jsonPrimitive.doubleOrNull)
      assertEquals(c.getValue("fr").jsonPrimitive.content, flat(Words.dayWind(d, far = false)))
    }
  }
}

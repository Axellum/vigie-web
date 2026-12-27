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
        HourWeather(first + i * 3600L, 5.0, mm, 10.0, 15.0, 270.0, if (given == null) 3 else given[1].jsonPrimitive.intOrNull, true, rainProbabilityPct = c["chances"]?.jsonObject?.get("${i + 10}")?.jsonPrimitive?.doubleOrNull)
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
            "sky" -> said == "${Words.weather(c.getValue("currentCode").jsonPrimitive.intOrNull)}."
            else -> said == flat(c.getValue("fr").jsonPrimitive.content)
          }
        if (ok) null else "${c["name"]}: $said"
      }
    assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
  }

  private fun case(name: String): JsonObject = doc.getValue("cases").jsonArray.map { it.jsonObject }.single { it["name"]?.jsonPrimitive?.content == name }

  private val ten = doc.getValue("firstHour").jsonPrimitive.long

  @Test
  fun `an old copy says the hours to come, not the rain of the time it was read`() {
    val wasRaining = point(case("a sky of drizzle whose amount is written 0: never dry")).let { p -> p.copy(serverUtc = ten - 4 * 3600, weatherCode = 61, hours = p.hours.map { it.copy(weatherCode = 3) }) }
    assertEquals("Sec ces 12 prochaines heures.", flat(PageWords.nextHours(wasRaining, ten)))
  }

  @Test
  fun `the rain of now is said until it ends, never until where the data ends`() {
    assertEquals("Pluie faible jusqu'à 11 h.", flat(PageWords.nextHours(point(case("rain in the first hour")), ten)))
    assertEquals("Pluie jusqu'à 10 h 15.", flat(PageWords.nextHours(point(case("the radar sees rain now")), ten)))
    val p = point(case("rain in the first hour"))
    assertEquals("Pluie faible.", flat(PageWords.nextHours(p.copy(hours = p.hours.take(1)), ten)))
  }

  @Test
  fun `a heavy rain under a code of drizzle is not called drizzle`() {
    val p = point(case("the radar sees rain now")).let { p -> p.copy(rainSoon = p.rainSoon?.copy(rate5mMmH = List(6) { 10.0 } + List(6) { 0.0 }), weatherCode = 51, hours = p.hours.map { it.copy(weatherCode = 51) }) }
    assertEquals("Pluie jusqu'à 10 h 30.", flat(PageWords.nextHours(p, ten)))
    // Nor by the drizzle that comes after it.
    val then = p.copy(rainSoon = p.rainSoon?.copy(rate5mMmH = List(12) { 10.0 }), hours = p.hours.mapIndexed { i, h -> if (i == 1) h.copy(rainMm = 0.4) else h })
    assertEquals("Pluie jusqu'à 12 h.", flat(PageWords.nextHours(then, ten)))
  }

  @Test
  fun `a freezing rain under the radar keeps its word of danger`() {
    val p = point(case("the radar sees rain now")).let { p -> p.copy(weatherCode = 66, hours = p.hours.map { it.copy(weatherCode = 66) }) }
    val said = flat(PageWords.nextHours(p, ten))
    assertTrue(said, said.orEmpty().startsWith("Pluie verglaçante"))
  }

  @Test
  fun `an old copy without a radar believes the quarter hours over the hour`() {
    val p = point(case("it rains now, no radar is read and the quarter hours are dry: never dry"))
    assertEquals("Pluie faible.", flat(PageWords.nextHours(p, ten)))
    assertEquals("Sec ces 12 prochaines heures.", flat(PageWords.nextHours(p.copy(serverUtc = ten - 600), ten)))
  }

  @Test
  fun `a copy read just before the hour does not lend its rain to the dry hour that starts`() {
    val dry = point(case("the radar sees none, the hour forecast wet does not count"))
    val read = dry.copy(serverUtc = ten - 600, weatherCode = 61, hours = dry.hours.map { it.copy(rainMm = 0.0, weatherCode = 3) })
    assertEquals("Sec ces 12 prochaines heures.", flat(PageWords.nextHours(read, ten + 300)))
    // The amount of the hour not given: the dry radar is believed.
    val unknown = dry.copy(hours = dry.hours.mapIndexed { i, h -> h.copy(rainMm = if (i == 0) null else 0.0) })
    assertEquals("Sec ces 12 prochaines heures.", flat(PageWords.nextHours(unknown, ten)))
  }

  @Test
  fun `a few drops and a half hour of radar are said as the tile says them`() {
    val soon = point(case("the radar announces rain within the hour"))
    val drops = soon.copy(rainSoon = soon.rainSoon?.copy(rate5mMmH = listOf(0.0, 0.0, 0.3) + List(9) { 0.0 }))
    assertEquals("Quelques gouttes possibles dans l'heure.", flat(PageWords.nextHours(drops, ten)))
    val half = soon.copy(rainSoon = soon.rainSoon?.copy(rate5mMmH = listOf(0.0, 0.0, 0.0, 2.0, 2.0, 0.0), horizonMinutes = 30))
    assertEquals("Pluie dans environ 15 min.", flat(PageWords.nextHours(half, ten)))
  }

  @Test
  fun `the rain of the hour and the sentence say the same snow`() {
    val c = case("the radar sees rain now, and it snows")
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

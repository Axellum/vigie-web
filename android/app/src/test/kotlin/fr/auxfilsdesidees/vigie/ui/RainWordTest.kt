package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Test

/** The cases of the word of the rain shared with the API, the site and the Home Assistant card. */
class RainWordTest {
  private val doc = Json.parseToJsonElement(File("../../e2e/fixtures/rain-word.json").readText(Charsets.UTF_8)).jsonObject

  private fun JsonObject.number(key: String) = getValue(key).jsonPrimitive.doubleOrNull

  private fun check(key: String, said: (JsonObject) -> HomeBoard.RainWord?) {
    val cases = doc.getValue(key).jsonArray.map { it.jsonObject }
    assertEquals(
      cases.map { "${it["name"]} ${it.getValue("word").jsonPrimitive.contentOrNull}" },
      cases.map { "${it["name"]} ${said(it)?.name?.lowercase()}" },
    )
  }

  @Test
  fun `an hour says the word of the shared cases`() =
    check("hours") { HomeBoard.hourRain(it.number("mm"), it.number("chancePct"), it.getValue("radarWet").jsonPrimitive.boolean) }

  @Test fun `a day says the word of the shared cases`() = check("days") { HomeBoard.dayRain(it.number("mm"), it.number("chancePct")) }

  @Test
  fun `a day writes its amount, dry, or its chance alone`() {
    assertEquals("0,5\u00A0mm", HomeBoard.dayRainText(0.5, 98.0))
    assertEquals("sec", HomeBoard.dayRainText(0.4, 49.0))
    assertEquals("98\u00A0%", HomeBoard.dayRainText(0.4, 98.0))
    assertEquals(null, HomeBoard.dayRainText(null, 98.0))
  }
}

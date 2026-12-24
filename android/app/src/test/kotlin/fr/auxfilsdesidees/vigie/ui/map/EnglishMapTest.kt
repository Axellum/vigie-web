package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.MapActivity
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.TownWeather
import fr.auxfilsdesidees.vigie.data.WindPoint
import fr.auxfilsdesidees.vigie.data.WindUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Probative tests for Lot 2 map wordings ([WeatherWords] and [SeaMap.pinText]).
 * Every test reads the language from the app's real string files ([LangRes]), asserting English then verbatim French.
 */
class EnglishMapTest {
  private val nb = '\u00A0'
  private val measured = 1_795_876_560L // 28/11/2026 15:36 in France (UTC+1)
  private val off = 3600
  private val lorient = WindPoint("56185001", "Lorient-Lann Bihoue", 47.76, -3.44, 45, 29.9, 46.4, 190.0, measured, false)

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `wind badges, legends and credits follow the app language`() {
    val buoy = lorient.copy(id = "buoy-6200001", name = "Gascogne", altM = null, gustKmh = null, fromDeg = 225.0, buoy = true)
    assertEquals("Buoy Gascogne", WeatherWords.windName(buoy))
    assertEquals(
      listOf("Wind 30${nb}km/h from the south", "Gusts 46${nb}km/h", "Station at 45${nb}m · read at 15:36"),
      WeatherWords.windLines(lorient, off),
    )
    assertEquals("16${nb}knots", WeatherWords.speed(29.9, WindUnit.Kn))
    assertEquals("0.5", WeatherWords.rate(0.5))
    assertEquals("Mean wind speed in knots: under 11, 11 to 16, 16 to 21, 21 to 27, 27 to 33, 33 to 40, 40 and above.", WeatherWords.windLegend(WindUnit.Kn))
    assertEquals("Rain radar, measured wind and forecast wind", WeatherWords.meteoFranceLayers(rain = true, wind = true, flow = true))

    val now = 1_795_878_600L // 28/11/2026 16:10 in France
    assertEquals(
      listOf("Now", "19:00", "22:00", "01:00", "Tomorrow 08:00", "Tomorrow 14:00", "Mon 30", "Tue 1"),
      TownWeather.moments(now).map { WeatherWords.moment(it, now, off) },
    )

    LangRes.french()
    assertEquals("Bouée Gascogne", WeatherWords.windName(buoy))
    assertEquals(
      listOf("Vent 30${nb}km/h du sud", "Rafales 46${nb}km/h", "Station à 45${nb}m · mesure de 15${nb}h${nb}36"),
      WeatherWords.windLines(lorient, off),
    )
    assertEquals("16${nb}nœuds", WeatherWords.speed(29.9, WindUnit.Kn))
    assertEquals("0,5", WeatherWords.rate(0.5))
    assertEquals("Radar de pluie, vent mesuré et vent prévu", WeatherWords.meteoFranceLayers(rain = true, wind = true, flow = true))
  }

  @Test
  fun `sea map pin text formats numbers and tide thirds in English then French`() {
    val surf = Json.parseToJsonElement("""{"swell":{"height_m":1.4,"period_s":11}}""").jsonObject
    val shore = Json.parseToJsonElement("""{"tide":{"stage":"low"}}""").jsonObject
    assertEquals("1.4${nb}m · 11${nb}s", SeaMap.pinText(MapActivity.Surf, surf))
    assertEquals("low third", SeaMap.pinText(MapActivity.ShoreFishing, shore))

    LangRes.french()
    assertEquals("1,4${nb}m · 11${nb}s", SeaMap.pinText(MapActivity.Surf, surf))
    assertEquals("tiers bas", SeaMap.pinText(MapActivity.ShoreFishing, shore))
  }

  @Test
  fun `sea map styleForApp and TOWN_NAMES prefer English names in English and French names in French`() {
    val style =
      """{"version":8,"sources":{},"layers":[{"id":"background","type":"background"},{"id":"place_city","type":"symbol","layout":{"text-field":["coalesce",["get","name_en"],["get","name"]]}}]}"""
    val enStyle = SeaMap.styleForApp(style)
    val enField = Json.parseToJsonElement(enStyle).jsonObject["layers"]!!.jsonArray[1].jsonObject["layout"]!!.jsonObject["text-field"].toString()
    assertFalse("English style must not force name:fr: $enField", enField.contains("name:fr"))
    assertTrue(enField.contains("name_en"))
    assertEquals("name_en", SeaMap.TOWN_NAMES.first())

    LangRes.french()
    val frStyle = SeaMap.styleForApp(style)
    val frField = Json.parseToJsonElement(frStyle).jsonObject["layers"]!!.jsonArray[1].jsonObject["layout"]!!.jsonObject["text-field"].toString()
    assertTrue("French style must prefer name:fr: $frField", frField.contains("name:fr"))
    assertEquals("name:fr", SeaMap.TOWN_NAMES.first())
  }
}

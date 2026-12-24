package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import fr.auxfilsdesidees.vigie.data.MapWeather
import fr.auxfilsdesidees.vigie.data.WindField
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One scale of the wind for the whole app (the owner, 2026-12-20: « C »), the Home Assistant card's (vigie-api #493): the steps and
 * the colours the owner chose, written here in full, the card's own values (`wind_scale` of the fixture, written by Node from the
 * card), and the same steps wherever the app colours a wind.
 */
class WindScaleTest {
  private val card = Json.parseToJsonElement(requireNotNull(javaClass.classLoader?.getResource("card_strip_tones.json")).readText()).jsonObject.getValue("wind_scale").jsonObject

  private fun hex(rgb: Int) = "#%06x".format(rgb and 0xFFFFFF)

  private fun JsonObject.colours(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content.lowercase() }

  private fun JsonObject.numbers(key: String) = getValue(key).jsonArray.map { it.jsonPrimitive.content.toInt() }

  @Test
  fun `the steps and the colours are the ones chosen, and the card's`() {
    assertEquals(listOf(20, 29, 39, 50, 62, 75), WindScale.STEPS)
    assertEquals(listOf("#a6c8c4", "#e3cf63", "#f4a64a", "#f4795a", "#f0587a", "#d45fc0"), WindScale.DARK.map(::hex))
    assertEquals(listOf("#476b72", "#8a6a00", "#b45309", "#c42b2b", "#b3123f", "#a21caf"), WindScale.LIGHT.map(::hex))
    assertEquals(listOf("#2e3a4e", "#4c6266", "#6d6330", "#845a28", "#9c4d3a", "#a83e55", "#99448a"), WindScale.BAND.map(::hex))
    assertEquals(card.numbers("steps"), WindScale.STEPS)
    assertEquals(card.colours("dark"), WindScale.DARK.map(::hex))
    assertEquals(card.colours("light"), WindScale.LIGHT.map(::hex))
    assertEquals(card.colours("band"), WindScale.BAND.map(::hex))
    assertEquals(card.getValue("calm").jsonPrimitive.content.lowercase(), hex(WindScale.CALM))
    assertEquals(card.getValue("on").jsonPrimitive.content.lowercase(), MapWeather.WIND_INK)
    assertEquals(card.numbers("flow"), WindField.STRONG_KMH.toList())
  }

  @Test
  fun `a wind changes colour at the same speeds everywhere`() {
    fun turns(f: (Double) -> Any?) = (1..120).filter { f(it.toDouble()) != f(it - 1.0) }
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      assertEquals(WindScale.STEPS, turns { pal.stripTone(Step.Wind, it) })
      assertEquals(WindScale.STEPS, turns { pal.stripTone(Step.Gust, it) })
      assertEquals(WindScale.STEPS, turns { windInk(pal, it)!!.colour })
      assertEquals(WindScale.STEPS, turns { gustInk(pal, it, "").colour })
      assertEquals(WindScale.STEPS, turns { toneColour(pal, HomeBoard.windTone(it)) })
      assertEquals(WindScale.STEPS, turns { tileInk(pal, SeaBoard.gustTone(it)) })
      // The tiles of the Sea and Mountain pages, on both of their boards.
      assertEquals(WindScale.STEPS, turns { tileInk(pal, WindScale.tileTone(it)) })
      assertEquals(WindScale.STEPS, turns { pal.nearbyTone(WindScale.tileTone(it)) })
      assertEquals(pal.text, pal.nearbyTone(WindScale.tileTone(19.9)))
      assertEquals(WindScale.STEPS, turns { cellInk(pal, SeaScene.Cell("", "wind", it), false) })
      assertEquals(WindScale.STEPS, turns { cellInk(pal, SeaScene.Cell("", "gust", it), false) })
      // One colour for one speed, whatever says it.
      for (v in WindScale.STEPS.map { it.toDouble() }) assertEquals(pal.stripTone(Step.Wind, v), toneColour(pal, HomeBoard.windTone(v)))
      assertEquals(pal.t2, toneColour(pal, HomeBoard.windTone(19.9)))
    }
    assertEquals(WindScale.STEPS, turns { windForce(it) })
    assertEquals(WindScale.STEPS, turns { MapWeather.WIND_COLOURS[MapWeather.windStep(it)] })
    assertEquals(listOf(39, 62), turns { WindField.flowClass(it / 3.6 + 1e-9) })
    assertNull(windInk(BoardPalette.Dark, null))
  }

  @Test
  fun `the figures read on the band and on the badges at 4,5 to 1`() {
    for (c in WindScale.BAND.map(TempScale::rgb)) {
      assertTrue(hex(c.toArgb()), TempScale.contrast(Color.White, c) >= 4.5)
      assertTrue("gust on ${hex(c.toArgb())}", TempScale.contrast(TempScale.mix(c, Color.White, 0.9), c) >= 4.5)
    }
    val ink = TempScale.rgb(MapWeather.WIND_INK.removePrefix("#").toInt(16))
    for (c in MapWeather.WIND_COLOURS.map(TempScale::rgb)) assertTrue(hex(c.toArgb()), TempScale.contrast(ink, c) >= 4.5)
  }

  @Test
  fun `the legend of the forecast wind reads on its sheet, in a dark theme and in a light one`() {
    // Its two marks are lines of 2 dp: 3 to 1, over whatever map shows through the sheet (97 % opaque).
    for (p in listOf(AppPalette.Sky, AppPalette.Night, AppPalette.Light)) {
      val inks = WindField.legendInks(p.light)
      for (map in listOf(Color.Black, Color.White)) {
        val sheet = TempScale.over(p.bar.copy(alpha = 0.97f), map)
        for (k in 1..2) assertTrue("${hex(inks[k])} on ${hex(sheet.toArgb())}", TempScale.contrast(Color(inks[k]), sheet) >= 3.0)
      }
    }
  }

  @Test
  fun `the first step parts from the greys beside it`() {
    // Both are soft: told apart by their hue, blue green against blue, as much as a badge or a figure shows it.
    fun lead(c: Color) = c.green - c.blue
    val first = TempScale.rgb(WindScale.DARK[0])
    assertTrue(lead(first) > 0f)
    assertTrue(lead(TempScale.rgb(WindScale.CALM)) < -0.05f)
    assertTrue(lead(BoardPalette.Dark.t2) < -0.03f)
  }

  @Test
  fun `the waves keep their own colours`() {
    for ((name, theme) in listOf("dark" to TempScale.Theme.Dark, "light" to TempScale.Theme.Light)) {
      assertEquals(card.getValue("waves").jsonObject.colours(name), waveTones(theme).map { hex(it.toArgb()) })
    }
    assertEquals(listOf(0.5, 1.25, 2.5, 4.0), SeaScene.WAVE_STEPS.toList())
  }
}

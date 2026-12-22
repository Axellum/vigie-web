package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import fr.auxfilsdesidees.vigie.data.RainHourly
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The colours of the steps of the figures of the strips (the card's of vigie-api #403): the card's own in both themes, none under
 * the first step, each readable on the grounds of the strips in the five themes of the app; the class of the rain of a day by its
 * wettest hour; the wind of the drawn sky without a dash.
 */
class StripTonesTest {
  @After
  fun reset() {
    VigieColors.palette = AppPalette.Sky
  }

  private val card = Json.parseToJsonElement(requireNotNull(javaClass.classLoader?.getResource("card_strip_tones.json")).readText()).jsonObject

  private fun hex(c: Color) = "#%06x".format(c.toArgb() and 0xFFFFFF)

  private val kinds = listOf("wind" to Step.Wind, "gust" to Step.Gust, "rain" to Step.Rain, "chance" to Step.Chance, "sun" to Step.Sun, "snow" to Step.Snow)

  @Test
  fun `the bounds of the steps are the card's`() {
    val from = card.getValue("from").jsonObject
    for ((key, step) in kinds) {
      assertEquals(key, from.getValue(key).jsonArray.map { it.jsonPrimitive.content.toDouble() }, step.from.toList())
    }
    assertEquals(from.getValue("rain").jsonArray.map { it.jsonPrimitive.content.toDouble() }, HomeBoard.RAIN_SCALE.toList())
  }

  @Test
  fun `the colour of each step is the card's in both themes`() {
    for ((theme, pal) in listOf("dark" to BoardPalette.Dark, "light" to BoardPalette.Light)) {
      for ((key, step) in kinds) {
        val want = card.getValue(theme).jsonObject.getValue(key).jsonArray.map { it.jsonPrimitive.content.lowercase() }
        assertEquals("$theme $key", want.size, step.from.size)
        step.from.forEachIndexed { i, v ->
          assertEquals("$theme $key at $v", want[i], hex(pal.stripTone(step, v)!!))
          // Up to the next bound, the same step.
          val next = step.from.getOrNull(i + 1) ?: (v * 3)
          assertEquals("$theme $key under ${next}", want[i], hex(pal.stripTone(step, next - 0.01)!!))
        }
      }
    }
  }

  @Test
  fun `under the first step a figure keeps the colour of its text`() {
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      for ((_, step) in kinds) assertNull("$step", pal.stripTone(step, step.from[0] - 0.01))
      assertNull(pal.stripTone(Step.Wind, null))
      assertNull(pal.stripTone(Step.Wind, Double.NaN))
      // The text's colours where no step is reached.
      assertEquals(pal.t2, windInk(pal, 12.0)!!.colour)
      assertEquals(pal.t3, windInk(pal, 12.0)!!.arrow)
      assertEquals(pal.t3, gustInk(pal, 15.0, "15").colour)
      assertFalse(gustInk(pal, 15.0, "15").bold)
      assertTrue(gustInk(pal, 25.0, "25").bold)
    }
  }

  @Test
  fun `each colour of a step reads at 4,5 to 1 on the strips in the five themes`() {
    val themes =
      listOf(
        "Ciel Vigie" to AppPalette.Sky,
        "Nuit" to AppPalette.Night,
        "Clair" to AppPalette.Light,
        "Material You sombre" to AppPalette.you(darkColorScheme(), light = false),
        "Material You clair" to AppPalette.you(lightColorScheme(), light = true),
      )
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      val grounds = stripGrounds(pal.grounds, pal.text, pal.glowNight, pal.theme)
      // The card's grounds, the tiles and a sunny column over each ground of the theme.
      assertEquals(pal.grounds.size * 4, grounds.size)
      for ((_, step) in kinds) for (v in step.from) {
        val c = pal.stripTone(step, v)!!
        val worst = grounds.minOf { TempScale.contrast(c, it) }
        assertTrue("$name $step $v: ${"%.2f".format(worst)}", worst >= 4.5)
      }
    }
  }

  @Test
  fun `the faintest text reads at 4,5 to 1 on the card in the five themes, the grounds read on a capture of Ciel among them`() {
    // The card of « Ciel » under the Mer page, read on a capture of the app (2026-12-20): the card's t4 read 3.4 to 3.9 there.
    val read = listOf(TempScale.rgb(0x153359), TempScale.rgb(0x1A395D))
    val themes =
      listOf(
        "Ciel Vigie" to AppPalette.Sky,
        "Nuit" to AppPalette.Night,
        "Clair" to AppPalette.Light,
        "Material You sombre" to AppPalette.you(darkColorScheme(), light = false),
        "Material You clair" to AppPalette.you(lightColorScheme(), light = true),
      )
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      for (g in pal.grounds + if (palette === AppPalette.Sky) read else emptyList()) {
        val r = TempScale.contrast(pal.t4, g)
        assertTrue("$name ${hex(g)}: ${"%.2f".format(r)}", r >= 4.5)
      }
    }
    VigieColors.palette = AppPalette.Sky
    assertEquals("#9ea8b4", hex(BoardPalette.current.t4))
    assertTrue(read.all { TempScale.contrast(BoardPalette.Dark.t4, it) < 4 }) // the card's, before
    // On the card's own grounds the card's t4 reads already: kept.
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) assertEquals(pal.t4, TempScale.readableOn(pal.t4, TempScale.CARD_GROUNDS.getValue(pal.theme)))
    VigieColors.palette = AppPalette.Light
    assertEquals(BoardPalette.Light.t4, BoardPalette.current.t4)
  }

  @Test
  fun `the faintest text is worked out on the grounds of Material You, saturated ones too`() {
    // The phone's colours: dark and light schemes far from the defaults, a deep violet, a deep red, a yellow, a cyan.
    val schemes =
      listOf(
        "violet" to AppPalette.you(darkColorScheme(surface = Color(0xFF1F0033), surfaceContainer = Color(0xFF2E0A4A)), light = false),
        "rouge" to AppPalette.you(darkColorScheme(surface = Color(0xFF3B0000), surfaceContainer = Color(0xFF520808)), light = false),
        "jaune" to AppPalette.you(lightColorScheme(surface = Color(0xFFFFF1B8), surfaceContainer = Color(0xFFFFDF6B), surfaceContainerLowest = Color(0xFFFFFBE0)), light = true),
        "cyan" to AppPalette.you(lightColorScheme(surface = Color(0xFFD9F6FF), surfaceContainer = Color(0xFF9FE6FF), surfaceContainerLowest = Color(0xFFF0FCFF)), light = true),
      )
    for ((name, palette) in schemes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      for (g in pal.grounds) {
        val r = TempScale.contrast(pal.t4, g)
        assertTrue("$name ${hex(g)}: ${"%.2f".format(r)}", r >= 4.5)
      }
    }
    // The dark ones are lightened (the card's t4 reads 4.27:1 at worst on the violet), the light ones kept.
    VigieColors.palette = schemes[0].second
    assertTrue(BoardPalette.current.t4 != BoardPalette.Dark.t4)
    VigieColors.palette = schemes[2].second
    assertEquals(BoardPalette.Light.t4, BoardPalette.current.t4)
  }

  @Test
  fun `a sunny column of the strips is one of their grounds`() {
    val g = TempScale.rgb(0x19232E)
    val gold = TempScale.rgb(0xFFC94A)
    assertEquals(TempScale.mix(g, gold, 0.25), sunnyGround(g, TempScale.Theme.Dark))
    assertEquals(TempScale.mix(g, gold, 0.35), sunnyGround(g, TempScale.Theme.Light))
    assertEquals(listOf(g, TempScale.mix(g, Color.White, 15 / 255.0), TempScale.mix(g, Color.Blue, 36 / 255.0), sunnyGround(g, TempScale.Theme.Dark)), stripGrounds(listOf(g), Color.White, Color.Blue, TempScale.Theme.Dark))
  }

  @Test
  fun `the hours and the days of the Accueil stop at the number chosen, the answer itself without a choice`() {
    val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
    val now = p.serverUtc
    assertTrue(p === HomeBoard.firstHours(p, now, 72))
    assertTrue(p === HomeBoard.firstDays(p, now, 14))
    assertEquals(24, HomeBoard.currentHours(HomeBoard.firstHours(p, now, 24), now).size)
    val five = HomeBoard.days(HomeBoard.firstDays(p, now, 5), now, 14)
    assertEquals(HomeBoard.days(p, now, 14).take(5).map { it.date }, five.map { it.date })
    // The drawn sky starts tomorrow: six days read for five cases.
    val today = HomeBoard.localDay(now, p.utcOffsetS)
    assertEquals(5, HomeBoard.days(HomeBoard.firstDays(p, now, 6), now, 15).count { HomeBoard.dayOf(it.date)!! > today })
  }

  @Test
  fun `the rain of a day takes the class of its wettest hour`() {
    val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
    val now = p.serverUtc
    val days = HomeBoard.days(p, now, 14)
    val d1 = HomeBoard.dayOf(days[1].date)!!
    val start = d1 * 86_400 - p.utcOffsetS
    // Made up: the second day 12 mm, its wettest hour 3 mm; the third 0.4 mm by 15 minutes (1.6 mm/h); hours unknown left out.
    val steps = MutableList<Double?>(72) { null }
    for (h in 0 until 24) steps[h] = if (h == 10) 3.0 else if (h < 9) 1.0 else null
    val rh = RainHourly(start, 60, steps)
    val peaks = HomeBoard.dayRainPeaks(p.copy(rainHourly = rh), now, days)
    assertEquals(3.0, peaks[1]!!, 1e-9)
    // No hour known of the fourth day: the mean of its total, the least its wettest hour can be.
    assertEquals(days[3].rainMm!! / 24, peaks[3]!!, 1e-9)
    val quarter = HomeBoard.dayRainPeaks(p.copy(rainHourly = RainHourly(start + 86_400, 15, listOf(0.4, null, 0.1))), now, days)
    assertEquals(1.6, quarter[2]!!, 1e-9)
    // Without `rain_hourly`, the hours of the answer from the current hour.
    val hours = HomeBoard.dayRainPeaks(p.copy(rainHourly = null), now)
    val wettest = HomeBoard.currentHours(p, now).filter { it.rainMm != null }.groupBy { HomeBoard.localDay(it.timeUtc, p.utcOffsetS) }.mapValues { (_, l) -> l.maxOf { it.rainMm!! } }
    assertEquals(wettest, hours)
    // The colour: the class of the wettest hour (3 mm/h: the fourth), the first without one.
    assertEquals(BoardPalette.Dark.stripTone(Step.Rain, 3.0), dayRainTone(BoardPalette.Dark, 3.0))
    assertEquals(BoardPalette.Dark.stripTone(Step.Rain, 0.1), dayRainTone(BoardPalette.Dark, null))
    assertEquals(BoardPalette.Dark.stripTone(Step.Rain, 0.1), dayRainTone(BoardPalette.Dark, 0.02))
    assertEquals("#9bc4ff", hex(dayRainTone(BoardPalette.Dark, 3.0)))
  }

  @Test
  fun `the gust of the drawn sky is in a chip after the speed, never after a dash`() {
    val later = windWords(WindCase(11.0, 21.0, 270.0))!!
    assertEquals("11", later.speed)
    assertEquals("21", later.chip)
    assertNull(later.gustAfter)
    assertFalse(later.unit)
    val now = windWords(WindCase(11.0, 21.0, 270.0, first = true))!!
    assertNull(now.chip)
    assertEquals("\u00A0${HomeBoard.gustsAbbr()}\u00A021", now.gustAfter)
    assertTrue(now.unit)
    assertTrue(windWords(WindCase(11.0, 30.0, null, day = true))!!.unit)
    // Under 5 km/h above the speed, no gust; without a speed, nothing.
    assertNull(windWords(WindCase(11.0, 15.9, 0.0))!!.chip)
    assertNotNull(windWords(WindCase(11.0, 16.0, 0.0))!!.chip)
    assertNull(windWords(WindCase(null, 30.0, 0.0)))
    for (e in listOf(WindCase(11.0, 21.0, 0.0), WindCase(11.0, 21.0, 0.0, first = true), WindCase(40.0, 90.0, 0.0, day = true))) {
      val w = windWords(e)!!
      assertTrue(listOfNotNull(w.speed, w.gustAfter, w.chip).none { it.contains('\u2013') || it.contains('-') })
    }
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The layout of the strips of « Classique » and « Nuages » as the card's of vigie-api #404 and its version C: the headers (their
 * tint and their ink, computed by the card's own code in `card_strip_heads.json`), the paint of the tiles of the days under them,
 * what the hours of « Nuages » write under their veil, the gusts worth their line.
 */
class StripHeadsTest {
  @After
  fun reset() {
    VigieColors.palette = AppPalette.Sky
  }

  private val card = Json.parseToJsonElement(requireNotNull(javaClass.classLoader?.getResource("card_strip_heads.json")).readText()).jsonObject
  private val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
  private val now = p.serverUtc

  private fun hex(c: Color) = "#%06x".format(c.toArgb() and 0xFFFFFF)

  private fun boardOf(theme: String) = if (theme == "dark") BoardPalette.Dark else BoardPalette.Light

  private val themes =
    listOf(
      AppPalette.Sky,
      AppPalette.Night,
      AppPalette.Light,
      AppPalette.you(darkColorScheme(), light = false),
      AppPalette.you(lightColorScheme(), light = true),
    )

  @Test
  fun `the tint and the ink of each header are the card's of version C`() {
    for (h in card.getValue("heads").jsonArray.map { it.jsonObject }) {
      val theme = h.getValue("theme").jsonPrimitive.content
      val k = h.getValue("k").let { if (it is JsonNull) null else it.jsonPrimitive.double }
      val first = h.getValue("first").jsonPrimitive.content.toBoolean()
      val pal = boardOf(theme)
      val tint = stripHead(pal.theme, k)
      val what = "$theme k $k first $first"
      assertEquals(what, h.getValue("tint").jsonPrimitive.content.lowercase(), hex(tint))
      assertEquals(what, h.getValue("ink").jsonPrimitive.content.lowercase(), hex(stripHeadInk(pal, first, tint)))
    }
  }

  @Test
  fun `every header reads at 4,5 to 1 in the five themes of the app, white in the dark ones`() {
    val boards = themes.map { VigieColors.palette = it; BoardPalette.current } + listOf(BoardPalette.Dark, BoardPalette.Light)
    for (pal in boards) {
      for (k in listOf(null, 0.0, 0.1, 0.3, 0.5, 0.7, 0.9, 1.0)) {
        val tint = stripHead(pal.theme, k)
        for (first in listOf(true, false)) {
          val ink = stripHeadInk(pal, first, tint)
          val what = "${pal.theme} accent ${hex(pal.accent)} k $k first $first: ${hex(ink)} on ${hex(tint)}"
          assertTrue(what, TempScale.contrast(ink, tint) >= 4.5)
          if (pal.theme == TempScale.Theme.Dark) assertEquals(what, SkyColours.text, ink)
        }
      }
    }
    // On the strongest gold of the dark themes, white at 4.85:1 (the card's measure for version C).
    assertEquals(4.85, TempScale.contrast(SkyColours.text, stripHead(TempScale.Theme.Dark, 1.0)), 0.01)
  }

  @Test
  fun `in the light themes the first header is in the accent, the others in the ink of the text`() {
    val pal = BoardPalette.Light
    val tint = stripHead(pal.theme, null)
    val first = stripHeadInk(pal, true, tint)
    val other = stripHeadInk(pal, false, tint)
    assertTrue(hex(first), first.green > first.red && first.green > first.blue)
    assertEquals(pal.text, other)
  }

  @Test
  fun `a colour made to read goes toward the end that reads better on the worst of its grounds, as the card's`() {
    for (r in card.getValue("readable").jsonArray.map { it.jsonObject }) {
      val grounds = r.getValue("grounds").jsonArray.map { TempScale.rgb(it.jsonPrimitive.content.drop(1).toInt(16)) }
      val want = r.getValue("out").jsonPrimitive.content.lowercase()
      val wantColour = TempScale.rgb(want.drop(1).toInt(16))
      // Where the card's way reaches 4.5:1 the colour is the card's; elsewhere the app tries the other way too.
      if (grounds.all { TempScale.contrast(wantColour, it) >= 4.5 }) {
        assertEquals("${r.getValue("hex")} on $grounds", want, hex(TempScale.readableOn(TempScale.rgb(r.getValue("hex").jsonPrimitive.content.drop(1).toInt(16)), grounds)))
      }
    }
  }

  @Test
  fun `the tile of a day under its header keeps the gold of its top down to its line of sunshine, as the card's`() {
    for (t in card.getValue("tiles").jsonArray.map { it.jsonObject }) {
      val pal = boardOf(t.getValue("theme").jsonPrimitive.content)
      val sun = t.getValue("sun").jsonPrimitive.double
      val tile = t.getValue("tile").jsonPrimitive.double.toFloat()
      val want = t.getValue("stops").jsonArray.map { s -> s.jsonArray.let { it[0].jsonPrimitive.double / 100 to it[1].jsonPrimitive.double } }
      val got = dayTilePaint(pal.glowPaint(sun, true), DAY_HEAD, tile, 32f, 50f).stops
      assertEquals("$t", want.size, got.size)
      // The card rounds its stops to 0.1 % of the tile; where that falls inside the line, the app keeps the exact end, so that its
      // paint is flat over all of the window the line is read on. The gold behind the line moves with its foot, by 0.0005 at most.
      val lined = want.size > 2 && want[1].second == want[2].second
      val top = if (lined) minOf(want[1].first, 32.0 / tile) else null
      val foot = if (lined) maxOf(want[2].first, 50.0 / tile) else null
      want.zip(got).forEachIndexed { i, (w, g) ->
        val at = when (i) {
          1 -> top ?: w.first
          2 -> foot ?: w.first
          else -> w.first
        }
        assertEquals("$t at $i", at, g.first.toDouble(), 1e-6)
        assertEquals("$t alpha $i", w.second, g.second.toDouble(), if ((i == 1 || i == 2) && foot != w.first) 5e-4 else 1e-4)
      }
    }
  }

  @Test
  fun `an hour of Nuages writes its amount in the class of its wettest slice, else its chance from 10 percent, else nothing`() {
    val pal = BoardPalette.Dark
    val t = 1_800_000_000L
    // A shower of 12 minutes at 4 mm/h, then 3 minutes at 1 mm/h: 0.85 mm, in the class of 4 mm/h.
    val wet = listOf(RainSpan(t, t + 720, 4.0), RainSpan(t + 720, t + 900, 1.0), RainSpan(t + 900, t + 3600, 0.0))
    val said = hourSaid(pal, wet, t, t + 3600, 80.0)!!
    assertEquals(HomeBoard.mmText(0.85), said.text)
    assertEquals(pal.stripTone(Step.Rain, 4.0), said.colour)
    assertTrue(said.bold)
    // Under 0.05 mm, the chance in the colour of its step, not bold; under 10 %, nothing.
    val drizzle = listOf(RainSpan(t, t + 60, 2.0))
    val chance = hourSaid(pal, drizzle, t, t + 3600, 40.0)!!
    assertEquals("40\u00A0%", chance.text)
    assertEquals(pal.stripTone(Step.Chance, 40.0), chance.colour)
    assertFalse(chance.bold)
    assertEquals(pal.t3, hourSaid(pal, emptyList(), t, t + 3600, 20.0)!!.colour)
    assertNull(hourSaid(pal, drizzle, t, t + 3600, 9.0))
    // From 0.05 mm the amount (« 0,1 »): a minute at 4.2 mm/h, 0.07 mm.
    val light = hourSaid(pal, listOf(RainSpan(t, t + 60, 4.2)), t, t + 3600, 80.0)!!
    assertEquals(HomeBoard.mmText(0.07), light.text)
    assertTrue(light.bold)
    assertNull(hourSaid(pal, emptyList(), t, t + 3600, null))
    // A slice across the edge of the hour counts for its part in it only.
    assertEquals(1.0, hourMm(listOf(RainSpan(t - 1800, t + 1800, 2.0)), t, t + 3600), 1e-9)
  }

  @Test
  fun `the days of Classique write their UV from 3 in a chip readable on the strips, the room for it only then`() {
    val days = HomeBoard.days(p, now, 14)
    val none = ClassicDayPlan(days, 90f, uvs = days.map { 2.9 })
    assertFalse(none.hasUv)
    assertTrue(days.indices.all { none.uv(BoardPalette.Dark, it) == null })
    val uvs = days.indices.map { listOf(1.0, 3.0, 5.0, 6.5, 8.0, 11.0, null)[it % 7] }
    val plan = ClassicDayPlan(days, 90f, uvs = uvs)
    assertTrue(plan.hasUv)
    assertEquals(none.height + 16f, plan.height)
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      val grounds = stripGrounds(pal.grounds, pal.text, pal.glowNight, pal.theme)
      uvs.forEachIndexed { i, u ->
        val chip = plan.uv(pal, i)
        if (u == null || u < 3) assertNull(chip) else {
          assertEquals("UV\u00A0${HomeBoard.fmt(u)}", chip!!.text)
          assertTrue("${pal.theme} UV $u", grounds.all { TempScale.contrast(chip.colour, it) >= 4.5 })
        }
      }
      // Each band of the WHO from 3 its own colour.
      assertEquals(4, listOf(3.0, 6.5, 8.0, 11.0).map { uvInk(pal, it) }.distinct().size)
    }
  }

  @Test
  fun `a gust has its line from 5 km h above its wind`() {
    assertTrue(gusty(30.0, 35.0))
    assertFalse(gusty(30.0, 34.9))
    assertFalse(gusty(null, 80.0))
    assertFalse(gusty(30.0, null))
    // The classic hours make room for the gusts only where one is worth its line.
    val base = HomeBoard.homeHours(p, now, 360f)!!
    val calm = base.copy(slots = base.slots.map { it.copy(wind = 50.0, gust = 52.0) })
    val plan = ClassicHourPlan(p, now, calm, 360f / calm.shown)
    assertFalse(plan.hasG)
    assertEquals(142f, plan.height)
    assertTrue(plan.cells(BoardPalette.Dark).all { it.gust == null })
    val one = calm.copy(slots = calm.slots.mapIndexed { i, x -> if (i == 2) x.copy(gust = 55.0) else x })
    val windy = ClassicHourPlan(p, now, one, 360f / one.shown)
    assertTrue(windy.hasG)
    assertEquals(156f, windy.height)
  }

  @Test
  fun `the strips of Classique and Nuages start under their headers, the time of now first`() {
    val w = 360f
    val strip = HomeBoard.homeHours(p, now, w)!!
    val cw = w / strip.shown
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      for (heads in listOf(AiryHourPlan(p, now, strip, cw).heads(pal), ClassicHourPlan(p, now, strip, cw).heads(pal))) {
        assertEquals(strip.slots.size, heads.size)
        assertEquals(HomeBoard.hm(maxOf(now, strip.slots[0].ts), p.utcOffsetS), heads[0].text)
        strip.slots.forEachIndexed { i, x ->
          if (i > 0 && HomeBoard.localDay(x.ts, p.utcOffsetS) != HomeBoard.localDay(strip.slots[i - 1].ts, p.utcOffsetS)) assertEquals(HomeBoard.dayName(HomeBoard.localDay(x.ts, p.utcOffsetS)), heads[i].text)
        }
      }
    }
    val days = HomeBoard.days(p, now, 14)
    val heads = ClassicDayPlan(days, 90f).heads(BoardPalette.Dark)
    assertEquals(days[0].nameShort, heads[0].text)
    assertEquals(days[1].name, heads[1].text)
    assertEquals(days.map { stripHead(TempScale.Theme.Dark, it.share) }, heads.map { it.tint })
  }

  /**
   * Each header takes its own tint and ink (the card's `hourHeads` and `dayHeads`): an hour the sun given for it, a day its hours of
   * sunshine over its daylight (`share`, not the sun of its hours); the accent of the first in the light themes only in the first;
   * the short name of a day where its column is tight. Made-up suns, so that each way tells from another.
   */
  @Test
  fun `each header takes its own tint and ink`() {
    val slots = HomeBoard.homeHours(p, now, 360f)!!.slots
    val suns = slots.indices.map { listOf(0.0, 1.0, 0.4, null)[it % 4] }
    val days = HomeBoard.days(p, now, 14).mapIndexed { i, d -> d.copy(sun = 0.1, share = listOf(0.9, 0.0, 0.5)[i % 3]) }
    for (pal in listOf(BoardPalette.Dark, BoardPalette.Light)) {
      val hours = hourHeads(pal, slots, now, p.utcOffsetS, suns)
      hours.forEachIndexed { i, h ->
        assertEquals("hour $i", stripHead(pal.theme, suns[i]), h.tint)
        assertEquals("hour $i", stripHeadInk(pal, i == 0, h.tint), h.ink)
      }
      for (tight in listOf(false, true)) {
        val heads = dayHeads(pal, days, tight, emptyList())
        heads.forEachIndexed { i, h ->
          assertEquals("day $i", stripHead(pal.theme, days[i].share), h.tint)
          assertEquals("day $i", stripHeadInk(pal, i == 0, h.tint), h.ink)
          assertEquals("day $i", if (i == 0 || tight) days[i].nameShort else days[i].name, h.text)
        }
      }
    }
    // The cases tell one way from another.
    assertTrue(stripHead(TempScale.Theme.Dark, 1.0) != stripHead(TempScale.Theme.Dark, null))
    assertTrue(stripHead(TempScale.Theme.Dark, 0.9) != stripHead(TempScale.Theme.Dark, 0.1))
    val light = hourHeads(BoardPalette.Light, slots, now, p.utcOffsetS, suns)
    assertTrue(stripHeadInk(BoardPalette.Light, true, light[1].tint) != light[1].ink)
    assertTrue(days.any { it.name != it.nameShort })
  }

  /**
   * The sun of each hour for the tint of its header ([hourSuns]): the drawn sky's on its model where there is one, not the share
   * of sun of the slot; without a model, that share by day and none by night.
   */
  @Test
  fun `the headers of the hours take the sun of the drawn sky, none by night without it`() {
    val slots = HomeBoard.homeHours(p, now, 360f)!!.slots
    val sky = HomeBoard.skyHours(p, now)
    val m = SkyModel.of(p, sky, slots[0].ts, slots.last().ts + 3600)!!
    val suns = hourSuns(p, sky, slots)
    assertEquals(slots.map { hourSun(m, it.ts) }, suns)
    assertTrue(suns != slots.map { if (it.day) it.sun else 0.0 })
    val made = slots.mapIndexed { i, x -> x.copy(day = i % 2 == 0, sun = 0.7) }
    assertEquals(made.map { if (it.day) 0.7 else 0.0 }, hourSuns(p.copy(lat = null), sky, made))
  }

  /** The drawn sky writes its headers in white, the time of now first and in white too (the card's since vigie-api #404). */
  @Test
  fun `the drawn sky writes its headers in white, the time of now too`() {
    val sky = SkyHoursPlan.of(p, now, 360f, HomeLook.DEFAULT)!!
    assertEquals(sky.list.size, sky.headLabels.size)
    assertEquals(HomeBoard.hm(maxOf(now, sky.h0), p.utcOffsetS), sky.headLabels[0].first)
    assertTrue(sky.headLabels.all { it.second == SkyColours.text })
  }
}

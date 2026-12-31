package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The ribbon of the 72 hours of the Sea page (the card's `marineRibbon`, sketch C chosen on 2026-12-20) and the tiles at the hour
 * chosen on it. The beach is the Plage des Corsaires read on Sunday 20/12/2026 at 19 h 18 at the place (UTC+1, 18 h 18 UTC), a
 * big swell of 6 m and more: three days of its forecast with the note of Vigie, its verdicts and tide, and the weather at its point.
 */
class SeaRibbonTest {
  private val nb = '\u00A0'
  private val now = 1_797_790_711L // 20/12/2026 at 18 h 18 UTC, the server's time of the point
  private val t0 = 1_797_789_600L // the hour under way, 18 h UTC
  private val offset = 3600
  private val w = 328f // 360 dp less the margins of the card

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val text = BeachParser.keep(fixture("beach_corsaires_surf_72h.json"), fixture("beach_corsaires_activities_72h.json"), fixture("beach_corsaires_point_72h.json"), null, now)!!
  private val beach: Beach = BeachParser.beach(text)!!

  @Before
  fun french() {
    LangRes.french()
    VigieColors.palette = AppPalette.Sky
  }

  @After
  fun sky() {
    VigieColors.palette = AppPalette.Sky
  }

  @Test
  fun `the axis is the 72 hours from the one under way, hour by hour`() {
    val hours = SeaBoard.ribbonHours(beach, now)
    assertEquals(72, hours.size)
    assertEquals(t0, hours.first())
    assertTrue(hours.zipWithNext().all { (a, b) -> b - a == 3600L })
    // An hour gone is left out: an hour later, the axis starts an hour later.
    assertEquals(t0 + 3600, SeaBoard.ribbonHours(beach, now + 3600).first())
  }

  @Test
  fun `the ribbon has the days, the nights, the tide with its baïnes and coefficients, the swell and the wind`() {
    val r = assertNotNullAndGet(SeaBoard.ribbon(beach, now, offset, w))
    assertEquals(listOf(15f, 107f, 153f, 189f), listOf(r.tideTop, r.swellTop, r.windTop, r.bottom))
    assertEquals(203f, r.h)
    // Sunday 20th in the green of the hour, then Monday, Tuesday and Wednesday, each at its midnight.
    val days = r.words.filter { it.y == 11f }
    assertEquals(listOf("Dim", "Lun", "Mar", "Mer"), days.map { it.text })
    assertEquals(listOf("accent", "t2", "t2", "t2"), days.map { it.tone })
    assertEquals(3, r.midnights.size)
    // The nights: a band for each hour without the sun (the API's `daylight`).
    val nights = r.boxes.filter { it.tone == "t3" }
    assertEquals(beach.hours.count { it.timeUtc in r.hours && it.daylight == false }, nights.size)
    assertTrue(nights.size in 40..56)
    // The tide in one run, its high and low waters as dots, the baïnes of each low water in orange (the Corsaires face the
    // Atlantic on sand between Charente-Maritime and the Basque Country).
    assertEquals(1, r.tide.size)
    assertEquals(72, r.tide[0].size)
    val inAxis = beach.extremes.filter { it.timeUtc >= t0 - 1800 && it.timeUtc <= t0 + 71 * 3600 + 1800 }
    assertEquals(inAxis.size, r.extremes.size)
    assertEquals(inAxis.count { !it.high }, r.boxes.count { it.tone == "orange" })
    assertTrue(r.words.any { it.text == "baïnes en orange" && it.tone == "orange" })
    assertTrue(r.words.any { it.text == "c.58" && it.tone == "rain" })
    assertTrue(r.words.any { it.text == "BM" } && r.words.any { it.text == "PM" })
    // The swell an hour a bar, in the colour of the note of Vigie, pale at night.
    val bars = r.boxes.filter { it.round }
    assertEquals(72, bars.size)
    assertEquals("yellow", bars[0].tone) // 4 points out of 8
    assertEquals(0.38f, bars[0].alpha) // 19 h, night
    assertTrue(bars.all { it.tone in setOf("green", "yellow", "red", "t3") })
    assertTrue(bars.any { it.alpha == 0.95f })
    // The wind and its gusts, each in one run; the hours every 12 hours at 328 dp.
    assertEquals(1, r.wind.size)
    assertEquals(1, r.gusts.size)
    assertEquals(listOf("0${nb}h", "12${nb}h", "0${nb}h", "12${nb}h", "0${nb}h", "12${nb}h"), r.words.filter { it.tone == "t3" }.map { it.text })
    // Now, dotted, in the hour under way.
    assertEquals(r.xOf(now), r.nowX!!, 0.001f)
  }

  @Test
  fun `a high or low water says its minutes, on a phone as on a wide card`() {
    // « PM 22 h » was 22 h 58: an hour out, for who leaves for the beach by it.
    val written = beach.extremes.map { HomeBoard.hm(it.timeUtc, offset) }.toSet()
    for (width in listOf(296f, 328f, 380f)) {
      val r = SeaBoard.ribbon(beach, now, offset, width)!!
      val marks = r.words.filter { it.text == "PM" || it.text == "BM" }
      // None left out but under the key of the baïnes: at 296 dp the next one still has its room.
      assertTrue("$width: ${marks.size} of ${r.extremes.size}", marks.size >= r.extremes.size - 3)
      for (m in marks) {
        val time = r.words.first { it.tone == "text" && it.y == m.y + 11f && kotlin.math.abs(it.x - m.x) < 30f }
        assertTrue("$width: ${time.text}", time.text in written && time.text.matches(Regex("\\d{1,2}${nb}h${nb}\\d{2}")))
      }
    }
    val wide = SeaBoard.ribbon(beach, now, offset, 560f, wide = true)!!.words.filter { it.tone == "text" }
    assertTrue(wide.isNotEmpty() && wide.all { it.text.substring(3) in written })
  }

  @Test
  fun `a finger is on the hour under it, the pill stays before the now button`() {
    val r = SeaBoard.ribbon(beach, now, offset, w)!!
    for (i in r.hours.indices) assertEquals(i, r.indexAt(r.x(i)))
    assertEquals(0, r.indexAt(-20f))
    assertEquals(71, r.indexAt(w + 20))
    assertEquals(0f, SeaBoard.pillLeft(r, 0, false))
    assertEquals(w - 132f - SeaBoard.NOW_BUTTON, SeaBoard.pillLeft(r, 71, false))
    assertEquals(r.x(20) - 66f, SeaBoard.pillLeft(r, 20, false), 0.001f)
  }

  @Test
  fun `the hour chosen is kept as its time and the tiles read it`() {
    val hours = SeaBoard.ribbonHours(beach, now)
    assertEquals(0, SeaBoard.ribbonIndex(hours, null))
    assertEquals(5, SeaBoard.ribbonIndex(hours, hours[5]))
    assertEquals(0, SeaBoard.ribbonIndex(hours, t0 - 3600)) // gone
    assertEquals(now, SeaBoard.ribbonTime(hours, 0, now))
    assertEquals(hours[5], SeaBoard.ribbonTime(hours, 5, now))
    assertEquals("19${nb}h${nb}18", SeaBoard.ribbonLabel(hours, 0, now, offset))
    assertEquals("Lun${nb}0${nb}h", SeaBoard.ribbonLabel(hours, 5, now, offset))
    // The tiles of the hour chosen: its waves, its swell, its wind.
    val at = SeaBoard.ribbonTime(hours, 30, now)
    val h = beach.hours.first { it.timeUtc == at }
    val tiles = SeaBoard.tiles(beach, at, offset)
    assertEquals("${HomeBoard.fmt(h.waveM, 1)}${nb}m", tiles[0].value)
    assertEquals("${HomeBoard.fmt(h.swellM, 1)}${nb}m", tiles[1].value)
    assertEquals("${HomeBoard.fmt(h.windKmh)}${nb}km/h", tiles[2].value)
    assertFalse(tiles[0].value == SeaBoard.tiles(beach, now, offset)[0].value && tiles[2].value == SeaBoard.tiles(beach, now, offset)[2].value)
    // What the sea is made of, at that hour too.
    assertEquals("à ${HomeBoard.hourOnly(at, offset)}", SeaBoard.parts(beach, at, offset)!!.at)
  }

  @Test
  fun `the ribbon draws the wind and the gusts of the weather where the sea has none, as the tiles say them`() {
    val hs = SeaBoard.ribbonHours(beach, now)
    val sea = beach.hours.map { it.copy(gustKmh = null) }
    for (b in listOf(beach, beach.copy(hours = sea), beach.copy(hours = sea.map { it.copy(windKmh = null) }))) {
      val r = SeaBoard.ribbon(b, now, offset, w)!!
      // each hour at the height of what the tiles say, from the foot of its row (4 dp) to under its words (14 dp)
      val winds = hs.mapNotNull { SeaScene.windAt(b, it) }
      val gusts = hs.mapNotNull { SeaScene.gustAt(b, it) }
      val most = (winds + gusts).max()
      fun y(v: Double) = (r.bottom - 4 - v / most * (r.bottom - 4 - r.windTop - 14)).toFloat()
      for ((said, runs) in listOf(winds to r.wind, gusts to r.gusts)) {
        assertTrue(said.size > 60)
        assertEquals(said.size, runs.sumOf { it.size })
        said.zip(runs.flatten()).forEach { (v, p) -> assertEquals(y(v), p.second, 0.01f) }
      }
      // the gusts over the wind, hour by hour
      val mean = r.wind.flatten().toMap()
      assertTrue(r.gusts.flatten().all { (x, g) -> g <= mean.getValue(x) + 0.01f })
    }
    val none = SeaBoard.ribbon(beach.copy(hours = sea.map { it.copy(windKmh = null) }, weather = null), now, offset, w)!!
    assertTrue(none.wind.isEmpty() && none.gusts.isEmpty())
  }

  @Test
  fun `the ribbon names the unit of the tab it is on`() {
    fun label(unit: String) = SeaBoard.ribbon(beach, now, offset, w, windUnit = unit)!!.words.map { it.text }.single { it.startsWith("Vent et rafales") }
    assertEquals("Vent et rafales (nd)", label("nd"))
    assertEquals("Vent et rafales (km/h)", label(SeaWind.unit(false)))
  }

  @Test
  fun `a gap in the forecast that the weather does not fill is a gap in the lines, never a line drawn across it`() {
    val holed = beach.copy(weather = null, hours = beach.hours.map { if (it.timeUtc in (t0 + 10 * 3600)..(t0 + 12 * 3600)) it.copy(tideM = null, windKmh = null, gustKmh = null, swellM = null) else it })
    val r = SeaBoard.ribbon(holed, now, offset, w)!!
    assertEquals(2, r.tide.size)
    assertEquals(2, r.wind.size)
    assertEquals(2, r.gusts.size)
    assertEquals(69, r.boxes.count { it.round })
    assertNull(r.tideY[11])
    assertNotNull(r.tideY[9])
  }

  @Test
  fun `no ribbon without two hours, and none of its rows without their values`() {
    assertNull(SeaBoard.ribbon(beach.copy(hours = beach.hours.take(1), weather = null), now, offset, w))
    val calm = beach.copy(hours = beach.hours.map { it.copy(tideM = null, swellM = null) })
    val r = SeaBoard.ribbon(calm, now, offset, w)!!
    assertTrue(r.tide.isEmpty())
    assertTrue(r.boxes.none { it.round || it.tone == "orange" })
    assertEquals(r.tideTop, r.windTop)
    assertTrue(r.words.none { it.text == SeaBoard.ribbonSwellLabel() || it.text == SeaBoard.ribbonBainesKey() })
  }

  @Test
  fun `the words of the ribbon never touch each other`() {
    // From the fixture's hour to late in the evening, when midnight comes close to the left edge (« Dim » and « Lun »).
    for (later in 0..12) for (width in listOf(296f, 328f, 380f, 560f)) {
      val at = now + later * 1200L
      val r = SeaBoard.ribbon(beach, at, offset, width)!!
      val boxes = r.words.map { box(it) }
      for (i in boxes.indices) for (j in i + 1 until boxes.size) {
        val (a, b) = boxes[i] to boxes[j]
        val overlap = a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3]
        assertFalse("$width, ${later * 20} min later: « ${r.words[i].text} » and « ${r.words[j].text} »", overlap)
      }
    }
  }

  @Test
  fun `no word of the ribbon goes past its edges nor touches another, at every hour of the place`() {
    // Every hour of the place for the hour under way (the offsets of the world), in both languages: from about 1 h to 6 h in the
    // morning the fourth day's midnight is in the last hours of the axis, its name used to begin past the right edge.
    for (lang in listOf("fr", "en")) {
      if (lang == "en") LangRes.english() else LangRes.french()
      for (off in -12..14) for (width in listOf(296f, 328f, 380f, 560f, 720f)) {
        val r = SeaBoard.ribbon(beach, now, off * 3600, width, wide = width >= 560f)!!
        val boxes = r.words.map { box(it) }
        boxes.forEachIndexed { i, b ->
          assertTrue("$lang, UTC${off}, $width: « ${r.words[i].text} » at ${b[0]}..${b[2]}", b[0] >= 0f && b[2] <= width)
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size) {
          val (a, b) = boxes[i] to boxes[j]
          assertFalse("$lang, UTC$off, $width: « ${r.words[i].text} » and « ${r.words[j].text} »", a[0] < b[2] && b[0] < a[2] && a[1] < b[3] && b[1] < a[3])
        }
      }
    }
    LangRes.french()
    // At 1 h at the place (UTC+7 for the fixture's 18 h UTC), « Jeu » would begin past 328: left out, its midnight drawn.
    val r = SeaBoard.ribbon(beach, now, 7 * 3600, 328f)!!
    assertEquals(listOf("Lun", "Mar", "Mer"), r.words.filter { it.y == 11f }.map { it.text })
    assertEquals(3, r.midnights.size)
  }

  @Test
  fun `an hour missing from the forecast shows nothing of the next one`() {
    // Three hours of the sea gone (the weather keeps them on the axis): at the middle one, no tile of the sea, nothing of what
    // the sea is made of, as the card (its `H0` is the hour itself); the hours around keep their own values.
    val raw = Json.parseToJsonElement(fixture("beach_corsaires_surf_72h.json")).jsonObject
    val all = raw.getValue("hours").jsonArray
    val gone = (9..11).map { all[it].jsonObject.getValue("time_utc").jsonPrimitive.long }
    val surf = JsonObject(raw + ("hours" to JsonArray(all.filterIndexed { i, _ -> i !in 9..11 })))
    val holed = BeachParser.beach(BeachParser.keep(surf.toString(), fixture("beach_corsaires_activities_72h.json"), fixture("beach_corsaires_point_72h.json"), null, now)!!)!!
    val at = gone[1]
    assertTrue(at in SeaBoard.ribbonHours(holed, now))
    val names = SeaBoard.tiles(holed, at, offset).map { t -> t.key.joinToString("") { it.text } }
    assertTrue(names.toString(), names.none { it.startsWith("Vagues") || it.startsWith("Houle") || it.startsWith("Vent") })
    assertNull(SeaBoard.parts(holed, at, offset))
    // The hour after the gap reads its own values, as the full forecast does.
    val after = all[12].jsonObject.getValue("time_utc").jsonPrimitive.long
    assertEquals(SeaBoard.tiles(beach, after, offset), SeaBoard.tiles(holed, after, offset))
    assertEquals(SeaBoard.hourAt(beach, after), SeaBoard.hourAt(holed, after))
    assertNull(SeaBoard.hourAt(holed, at + 1200))
    // The head at the missing hour: the tide's way from the next high or low water, never from the hour after the gap (made to
    // say the opposite here).
    val next = holed.extremes.first { it.timeUtc > at }
    val liar = holed.copy(hours = holed.hours.map { if (it.timeUtc == after) it.copy(tideTrend = if (next.high) "falling" else "rising") else it })
    val line = SeaBoard.head(liar, "Plage", at, offset).line!!
    assertTrue(line, line.startsWith(if (next.high) "La mer monte" else "La mer descend"))
    // Nor from an hour that says the opposite of the next water: the way of an hour is the one of its beginning.
    val own = SeaBoard.head(liar, "Plage", after, offset).line!!
    assertTrue(own, own.startsWith(if (liar.extremes.first { it.timeUtc > after }.high) "La mer monte" else "La mer descend"))
    // Without any water to come, the hour's own way.
    val alone = SeaBoard.head(liar.copy(extremes = emptyList()), "Plage", after, offset).line!!
    assertTrue(alone, alone.startsWith(if (next.high) "La mer descend" else "La mer monte"))
  }

  @Test
  fun `the arrows of the pill are touched over 48 dp, the later one never on the now button`() {
    for (width in listOf(296f, 328f, 380f, 560f)) {
      val r = SeaBoard.ribbon(beach, now, offset, width, wide = width >= 560f)!!
      val pill = SeaBoard.pillWidth(width >= 560f)
      for (i in r.hours.indices) {
        val left = SeaBoard.pillLeft(r, i, width >= 560f)
        val (earlier, later) = SeaBoard.arrowTouches(left, pill, width)
        val a = left + SeaBoard.ARROW_W / 2
        val b = left + pill - SeaBoard.ARROW_W / 2
        assertTrue("$width, $i", a > earlier && a < earlier + SeaBoard.ARROW_TOUCH)
        assertTrue("$width, $i", b > later && b < later + SeaBoard.ARROW_TOUCH)
        assertTrue("$width, $i", later + SeaBoard.ARROW_TOUCH <= width - SeaBoard.NOW_BUTTON + 0.01f)
      }
    }
    // Upwards only: the touch ends where the ribbon begins, and stays within the title, its gap and the page's 8 dp above.
    assertEquals(SeaBoard.PILL_ROW, SeaBoard.ARROW_TOUCH_TOP + SeaBoard.ARROW_TOUCH)
    assertTrue(SeaBoard.ARROW_TOUCH_TOP >= -(16f + 6f + 8f))
    assertEquals("72\u00A0h · suite dans Heures ›", SeaBoard.ribbonMore())
  }

  @Test
  fun `late in the evening the name of the day under way gives way to the next one`() {
    // 20/12 at 23 h 18 at the place: midnight is 42 minutes in, « Dim » would touch « Lun ».
    val r = SeaBoard.ribbon(beach, now + 4 * 3600L, offset, 328f)!!
    val days = r.words.map { it.text }.filter { it in listOf("Dim", "Lun", "Mar", "Mer") }
    assertEquals(listOf("Lun", "Mar", "Mer"), days)
    // Earlier, both are written.
    assertEquals("Dim", SeaBoard.ribbon(beach, now, offset, 328f)!!.words.first { it.text in listOf("Dim", "Lun") }.text)
  }

  /** The box of a word, its letters about 0.6 of its size wide (the card's measure), from its cap height to its baseline. */
  private fun box(wd: SeaBoard.RibbonWord): FloatArray {
    val len = wd.text.length * wd.size * 0.58f
    val left = when (wd.anchor) { "start" -> wd.x; "end" -> wd.x - len; else -> wd.x - len / 2 }
    return floatArrayOf(left, wd.y - wd.size * 0.74f, left + len, wd.y + wd.size * 0.06f)
  }

  private val themes =
    listOf(
      "Ciel Vigie" to AppPalette.Sky,
      "Nuit" to AppPalette.Night,
      "Clair" to AppPalette.Light,
      "Material You sombre" to AppPalette.you(darkColorScheme(), light = false),
      "Material You clair" to AppPalette.you(lightColorScheme(), light = true),
    )

  /**
   * Every word of the ribbon reads at 4.5 to 1 on what actually lies under it, in the five themes: each box of the ribbon its
   * letters cross (a night, the baïnes) and the water of the tide where they are under its line, laid over each ground of the theme.
   */
  @Test
  fun `each word of the ribbon reads at 4,5 to 1 on what lies under it, in the five themes`() {
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      val r = SeaBoard.ribbon(beach, now, offset, w)!!
      for (wd in r.words) {
        val b = box(wd)
        val under = mutableListOf<Pair<Color, Float>>()
        r.boxes.filter { !it.round && it.x < b[2] && b[0] < it.x + it.w && it.y < b[3] && b[1] < it.y + it.h }.forEach { under += boxColour(pal, it.tone) to it.alpha }
        if (underTide(r, b)) under += pal.rain to 0.14f
        val ink = ribbonInk(pal, wd)
        // Every subset of what lies under it: the letters cross the edge of a band.
        var grounds = pal.grounds
        for ((c, a) in under.distinct()) grounds = grounds + grounds.map { TempScale.over(c.copy(alpha = a), it) }
        val worst = grounds.minOf { TempScale.contrast(ink, it) }
        assertTrue("$name « ${wd.text} »: ${"%.2f".format(worst)}", worst >= 4.5)
      }
    }
  }

  private fun boxColour(pal: BoardPalette, tone: String): Color = when (tone) { "t3" -> pal.t3; "orange" -> pal.orange; "rain" -> pal.rain; else -> error(tone) }

  /** Whether a part of [b] lies under the line of the tide (in its water), down to its floor. */
  private fun underTide(r: SeaBoard.Ribbon, b: FloatArray): Boolean {
    for (run in r.tide) for ((p, q) in run.zipWithNext()) {
      if (q.first < b[0] || p.first > b[2]) continue
      // Conservative: the highest point of the line over the word's width.
      if (b[3] > minOf(p.second, q.second) && b[1] < r.tideFloor) return true
    }
    return false
  }

  @Test
  fun `the figures of the page read at 4,5 to 1 on its grounds in the five themes, the pill too`() {
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      // The tiles at every hour of the ribbon, with the sun on the tiles left: each tone of their words, value and lines.
      val hours = SeaBoard.ribbonHours(beach, now)
      val sunny = beach.copy(spot = beach.spot.copy(lifeguarded = false), bathing = null)
      val tones =
        hours.indices.flatMap { i -> listOf(beach, sunny).flatMap { b -> SeaBoard.tiles(b, SeaBoard.ribbonTime(hours, i, now), offset) } }
          .flatMap { t -> listOf(t.tone) + (t.key + t.detail).mapNotNull { it.tone } }
          .toSet()
      assertTrue(tones.toString(), tones.containsAll(listOf("text", "orange", "sun")) && tones.any { it.matches(Regex("wind[1-6]")) } && "wind" !in tones)
      for (tone in tones + listOf("green", "red", "yellow")) {
        val worst = pal.grounds.minOf { TempScale.contrast(tileInk(pal, tone), it) }
        assertTrue("$name $tone: ${"%.2f".format(worst)}", worst >= 4.5)
      }
      // The words around them: the lines of the tiles in t2, the best slots of the activities in t3.
      for ((tone, c) in listOf("t2" to pal.t2, "t3" to pal.t3)) assertTrue("$name $tone", pal.grounds.minOf { TempScale.contrast(c, it) } >= 4.5)
      // The hour of the pill on its veil of green.
      val pill = pal.grounds.minOf { TempScale.contrast(pal.chosenInk, TempScale.mix(it, pal.accent, CHOSEN_VEIL.toDouble())) }
      assertTrue("$name pill: ${"%.2f".format(pill)}", pill >= 4.5)
    }
  }

  @Test
  fun `no dash stands for a value the API did not give`() {
    val bare =
      beach.copy(
        hours = beach.hours.map { it.copy(waveM = null, wavePeriodS = null, swellPeriodS = null, swellFromDeg = null, gustKmh = null, windFromDeg = null, secondarySwellM = 0.0, windWaveM = 0.0) },
        coefficients = emptyList(),
        waterC = null,
      )
    for (b in listOf(beach, bare)) for (i in listOf(0, 12, 40)) {
      val hours = SeaBoard.ribbonHours(b, now)
      val at = SeaBoard.ribbonTime(hours, i, now)
      val words =
        SeaBoard.tiles(b, at, offset).flatMap { t -> t.key.map { it.text } + t.value + t.detail.map { it.text } } +
          SeaBoard.ribbon(b, now, offset, w)!!.words.map { it.text } +
          (SeaBoard.parts(b, at, offset)?.let { p -> p.parts.flatMap { listOf(it.name, it.value, it.words) } + p.note(true) } ?: emptyList()) +
          listOfNotNull(SeaBoard.head(b, "Corsaires", now, offset).line, SeaBoard.head(b, "Corsaires", now, offset).water) +
          SeaBoard.ribbonLabel(hours, i, now, offset)
      words.forEach { assertFalse("« $it »", it.contains('–')) }
    }
  }

  private fun <T> assertNotNullAndGet(v: T?): T {
    assertNotNull(v)
    return v!!
  }
}

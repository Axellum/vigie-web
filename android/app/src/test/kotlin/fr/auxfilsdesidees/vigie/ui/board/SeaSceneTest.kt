package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The living scene of the Sea page and the table of its hours (sketch B chosen on 2026-12-20, its second piece), on the Plage des
 * Corsaires read on Sunday 20/12/2026 at 19 h 18 at the place (UTC+1): a low water at 19 h 06 at −1,19 m, waves of 7,64 m at
 * 13,7 s, an onshore wind of 36 km/h with gusts of 79, rain, the night.
 */
class SeaSceneTest {
  private val nb = '\u00A0'
  private val now = 1_797_790_711L // 20/12/2026 at 18 h 18 UTC
  private val t0 = 1_797_789_600L // the hour under way, 18 h UTC
  private val offset = 3600
  private val w = 328f

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val beach: Beach =
    BeachParser.beach(BeachParser.keep(fixture("beach_corsaires_surf_72h.json"), fixture("beach_corsaires_activities_72h.json"), fixture("beach_corsaires_point_72h.json"), null, now)!!)!!

  private val hours = SeaBoard.ribbonHours(beach, now)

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
  fun `the scene is the hour's, its waves, its wind toward the beach, its rain, its night, the tide between its extremes`() {
    val m = SeaScene.moment(beach, now)
    assertEquals(7.64, m.wavesM!!, 1e-9)
    assertEquals(13.7, m.periodS!!, 1e-9)
    assertTrue(m.waves)
    assertEquals(36.2, m.windKmh, 1e-9)
    assertEquals(78.8, m.gustKmh, 1e-9)
    assertEquals(1, m.windWay)
    assertEquals(0.6, m.rainMm, 1e-9)
    assertTrue(m.night)
    assertFalse(m.clear)
    // 12 minutes after the low water of 18 h 06 UTC (−1,19 m), on the half cosine to the high water of 0 h 30 (1,18 m).
    val tide = assertNotNullAndGet(m.tideM)
    assertTrue("$tide", tide > -1.19 && tide < -1.17)
    // The lowest water of the three days is lower (the coefficients rise): the gauge is near, not at, the bottom.
    assertTrue("${m.level}", m.level in 0.05f..0.2f)
    // At the high water of 0 h 30 (1,18 m), between the lowest (−1,54 m) and the highest (1,66 m) of the three days.
    assertEquals((1.18f + 1.54f) / 3.2f, SeaScene.moment(beach, 1_797_813_000L).level, 1e-3f)
    // An hour chosen later: its own data.
    val later = SeaScene.moment(beach, hours[30])
    assertEquals(beach.hours.first { it.timeUtc == hours[30] }.waveM!!, later.wavesM!!, 1e-9)
  }

  @Test
  fun `without the spot's forecast the sea has no crest and the wind no way, its speed and the rain the weather's`() {
    val dry = beach.copy(hours = emptyList(), extremes = emptyList())
    val m = SeaScene.moment(dry, now)
    // Nothing invented: no height, no period, so no crest; no way of the wind against the coast, so no streak.
    assertEquals(null, m.wavesM)
    assertEquals(null, m.periodS)
    assertFalse(m.waves)
    assertEquals(0, m.windWay)
    assertEquals(49.4, m.windKmh, 1e-9)
    assertEquals(0.5f, m.level)
    assertEquals(null, m.tideM)
    assertEquals(null, SeaScene.tideWord(m.tideM))
    // and the words say nothing of the sea they do not know
    assertTrue(SeaScene.words(dry, now, false).none { l -> l.any { it.text.startsWith("Mer") } })
  }

  @Test
  fun `an hour without its height or its period of waves draws no crest, the wind along the coast or of no way no streak`() {
    val i = beach.hours.indexOfFirst { kotlin.math.abs(it.timeUtc - hourOfNow()) < 1800 }
    assertTrue(i >= 0)
    fun at(f: (SeaHour) -> SeaHour) =
      SeaScene.moment(beach.copy(hours = beach.hours.mapIndexed { k, h -> if (k == i) f(h) else h }), now)
    assertFalse(at { it.copy(waveM = null) }.waves)
    assertFalse(at { it.copy(wavePeriodS = null) }.waves)
    assertFalse(at { it.copy(wavePeriodS = 1.0) }.waves) // a period under 2 s is no swell the scene can beat
    assertTrue(at { it }.waves)
    assertEquals(0, at { it.copy(windRelative = "cross-shore") }.windWay)
    assertEquals(0, at { it.copy(windRelative = "cross_shore") }.windWay)
    assertEquals(0, at { it.copy(windRelative = null) }.windWay)
    assertEquals(-1, at { it.copy(windRelative = "offshore") }.windWay)
    assertEquals(1, at { it.copy(windRelative = "onshore") }.windWay)
  }

  @Test
  fun `the scene moves only on the screen, in the foreground, without less motion asked nor the battery saver`() {
    for (seen in listOf(false, true)) for (still in listOf(false, true)) for (started in listOf(false, true)) for (saving in listOf(false, true)) {
      assertEquals("seen $seen, still $still, started $started, saving $saving", seen && !still && started && !saving, SeaScene.runs(seen, still, started, saving))
    }
    // Less motion asked: the animations turned off (scale 0), not merely made faster or slower.
    assertTrue(SeaScene.lessMotion(0f))
    assertFalse(SeaScene.lessMotion(1f))
    assertFalse(SeaScene.lessMotion(0.5f))
    // For 30 s after a touch or another hour, about 15 frames a second, 30 under rain (its drops would jump).
    assertEquals(30_000L, SeaScene.AWAKE_MS)
    // What wakes it is the hour it shows, not the minute: now goes on each minute without setting it moving again.
    assertEquals(SeaScene.wakeKey(t0), SeaScene.wakeKey(t0 + 59 * 60))
    assertEquals(SeaScene.wakeKey(t0), SeaScene.wakeKey(now))
    assertTrue(SeaScene.wakeKey(t0) != SeaScene.wakeKey(t0 + 3600))
    assertTrue(SeaScene.wakeKey(t0) != SeaScene.wakeKey(t0 - 1))
    assertEquals(66L, SeaScene.frameMs(0.0))
    assertEquals(66L, SeaScene.frameMs(0.09))
    assertEquals(33L, SeaScene.frameMs(0.1))
    assertEquals(33L, SeaScene.frameMs(4.0))
  }

  @Test
  fun `the wait for the next frame takes off the time the frame has taken, never below 0`() {
    val ms = 1_000_000L
    val begun = 5_000 * ms
    assertEquals(8L, SeaScene.LEAD_MS)
    assertEquals(58L, SeaScene.waitMs(66, begun, begun))
    assertEquals(25L, SeaScene.waitMs(33, begun, begun))
    assertEquals(48L, SeaScene.waitMs(66, begun, begun + 10 * ms))
    assertEquals(15L, SeaScene.waitMs(33, begun, begun + 10 * ms + ms / 2))
    assertEquals(0L, SeaScene.waitMs(66, begun, begun + 58 * ms))
    assertEquals(0L, SeaScene.waitMs(33, begun, begun + 200 * ms))
    // a clock read before the frame's time (it should not be) waits the whole time, not longer
    assertEquals(58L, SeaScene.waitMs(66, begun, begun - 3 * ms))
  }

  @Test
  fun `a moving scene reads again each second whether the phone lets it move, not at each frame`() {
    val ms = 1_000_000L
    val start = 7_000 * ms
    assertEquals(1_000L, SeaScene.CHECK_MS)
    assertFalse(SeaScene.checkDue(start, start))
    assertFalse(SeaScene.checkDue(start, start + 999 * ms))
    assertTrue(SeaScene.checkDue(start, start + 1_000 * ms))
    // at 30 frames a second, 10 s of moving read it about ten times
    var last = start
    var reads = 0
    for (f in 1..300) {
      val now = start + f * 33 * ms + f * ms / 3
      if (SeaScene.checkDue(last, now)) {
        last = now
        reads++
      }
    }
    assertTrue("$reads", reads in 9..10)
  }

  @Test
  fun `a moving scene reads the phone's settings again once a second, and asks each frame at its pace`() = runTest {
    val ms = 1_000_000L
    var n = 0
    var rechecks = 0
    val waits = mutableListOf<Long>()
    class Stop : RuntimeException()
    // 46 frames, one each 66 ms from the start (0 to 2,97 s), each asking for the next one 58 ms on (8 ms ahead).
    try {
      SeaScene.frames(0L, { if (n == 46) throw Stop(); n++ * 66L * ms }, { 66L }, { (n - 1) * 66L * ms }, { rechecks++ }) { waits += it }
    } catch (_: Stop) {
    }
    // Read again at 1,06 s and at 2,11 s: once a second, not at each frame (nor never).
    assertEquals(2, rechecks)
    assertEquals(List(46) { 58L }, waits)
  }

  @Test
  fun `a height of waves takes its step at 0,5, 1,25, 2,5 and 4 m, the card's`() {
    val steps = listOf(0.0 to 0, 0.49 to 0, 0.5 to 1, 1.2 to 1, 1.25 to 2, 2.49 to 2, 2.5 to 3, 3.99 to 3, 4.0 to 4, 7.64 to 4)
    for ((m, s) in steps) assertEquals("$m m", s, SeaScene.waveStep(m))
  }

  @Test
  fun `two extremes given at the same time make no NaN of the tide`() {
    val a = beach.extremes.sortedBy { it.timeUtc }
    val twice = beach.copy(extremes = a + a.first().copy(heightM = a.first().heightM + 0.4))
    for (k in 0 until 3 * 3600 step 600) {
      val t = a.first().timeUtc - 3600 + k
      val v = SeaScene.tideAt(twice, t)
      assertTrue("$t: $v", v == null || v.isFinite())
      val m = SeaScene.moment(twice, t)
      assertTrue("$t: ${m.level}", m.level.isFinite())
      assertFalse("$t", SeaScene.tideWord(v).orEmpty().contains("NaN"))
    }
    assertEquals(a.first().heightM, SeaScene.tideAt(twice, a.first().timeUtc)!!, 0.41)
  }

  private fun hourOfNow(): Long = now - Math.floorMod(now, 3600L)

  @Test
  fun `the crests come one a period, a third apart, and the water runs up the sand at the same beat`() {
    assertEquals(0f, SeaScene.crest(0f, 10.0, 0), 1e-6f)
    assertEquals(0.5f, SeaScene.crest(5f, 10.0, 0), 1e-6f)
    assertEquals(1 / 3f, SeaScene.crest(0f, 10.0, 1), 1e-6f)
    assertEquals(0.2f, SeaScene.crest(12f, 10.0, 0), 1e-5f)
    for (p in 0 until 400) for (i in 0 until 3) assertTrue(SeaScene.crest(p * 0.37f, 13.7, i) in 0f..1f)
    assertEquals(0.5f, SeaScene.swash(0f, 10.0), 1e-6f)
    assertEquals(1f, SeaScene.swash(2.5f, 10.0), 1e-6f)
    assertEquals(0f, SeaScene.swash(7.5f, 10.0), 1e-6f)
  }

  @Test
  fun `the words under the scene are the card's, the air now with what it feels like`() {
    val lines = SeaScene.words(beach, now, false).map { l -> l.joinToString("") { it.text } }
    assertEquals(listOf("Couvert · 13°", "ressenti 5° · 0,6${nb}mm/h", "Mer grosse · 7,6${nb}m · 13,7${nb}s", "vent de mer de 36${nb}km/h · Rafales 79${nb}km/h"), lines)
    // The temperatures carry their value for their colour.
    assertEquals(listOf(13.4, 5.0), SeaScene.words(beach, now, false).flatten().mapNotNull { it.tempC })
    // At an hour chosen later: the air of that hour, nothing felt.
    val later = SeaScene.words(beach, hours[30], true).map { l -> l.joinToString("") { it.text } }
    assertFalse(later.toString(), later.any { it.startsWith("ressenti") })
    assertTrue(later.first(), later.first().endsWith("°"))
    assertEquals("+1,2${nb}m", SeaScene.tideWord(1.18))
    assertTrue(SeaScene.tideWord(-1.18)!!.contains("1,2${nb}m"))
  }

  @Test
  fun `in English`() {
    LangRes.english()
    try {
      val lines = SeaScene.words(beach, now, false).map { l -> l.joinToString("") { it.text } }
      assertEquals("feels like 5° · 0.6${nb}mm/h", lines[1])
      assertEquals("High sea · 7.6${nb}m · 13.7${nb}s", lines[2])
      assertEquals("onshore wind of 36${nb}km/h · Gusts 79${nb}km/h", lines[3])
      assertEquals(listOf("Air", "Rain", "Wind", "Gusts", "Waves", "Tide"), SeaScene.table(beach, hours, 0, w, offset)!!.rows.map { it.first })
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `the table is centred on the hour chosen, three columns on a phone, stopped at the ends`() {
    val t = assertNotNullAndGet(SeaScene.table(beach, hours, 0, w, offset))
    assertEquals(listOf("Air" to "°C", "Pluie" to "mm", "Vent" to "km/h", "Rafales" to "km/h", "Vagues" to "m", "Marée" to "m"), t.rows)
    assertEquals(listOf(0, 1, 2), t.columns.map { it.index })
    assertEquals(0, t.chosen)
    val c0 = t.columns[0]
    assertEquals("19${nb}h", c0.hour)
    assertEquals("Dim 19${nb}h", c0.label)
    assertEquals(listOf("13", "0,6", "36", "79", "7,6"), c0.cells.take(5).map { it!!.text })
    assertTrue(c0.cells[5]!!.text, c0.cells[5]!!.text.endsWith("1,19"))
    assertEquals(listOf("temp", "rain", "wind", "gust", "waves", null), c0.cells.map { it!!.kind })
    assertNotNull(c0.kind)
    assertEquals(listOf(29, 30, 31), SeaScene.table(beach, hours, 30, w, offset)!!.columns.map { it.index })
    assertEquals(listOf(69, 70, 71), SeaScene.table(beach, hours, 71, w, offset)!!.columns.map { it.index })
    assertEquals(5, SeaScene.table(beach, hours, 30, 360f, offset)!!.columns.size)
    assertEquals(9, SeaScene.table(beach, hours, 30, 700f, offset, wide = true)!!.columns.size)
    // A row nobody gives is left out, a column without its value stays empty.
    val noTide = beach.copy(hours = beach.hours.map { it.copy(tideM = null) })
    assertFalse(SeaScene.table(noTide, hours, 0, w, offset)!!.rows.any { it.first == "Marée" })
    assertEquals(null, SeaScene.table(beach, emptyList(), 0, w, offset))
  }

  private val themes =
    listOf(
      "Ciel Vigie" to AppPalette.Sky,
      "Nuit" to AppPalette.Night,
      "Clair" to AppPalette.Light,
      "Material You sombre" to AppPalette.you(darkColorScheme(), light = false),
      "Material You clair" to AppPalette.you(lightColorScheme(), light = true),
    )

  @Test
  fun `the figures of the table and of the scene's words read at 4,5 to 1 in the five themes, the chosen hour too`() {
    // Every figure of the 72 hours, with a few more steps than the night of the fixture gives (calm, strong wind, big rain).
    val cells =
      hours.indices.flatMap { SeaScene.table(beach, hours, it, w, offset)!!.columns.flatMap { c -> c.cells.filterNotNull() } }.toSet() +
        listOf(SeaScene.Cell("5", "wind", 5.0), SeaScene.Cell("65", "gust", 65.0), SeaScene.Cell("12", "rain", 12.0), SeaScene.Cell("0,3", "waves", 0.3), SeaScene.Cell("-4", "temp", -4.0), SeaScene.Cell("31", "temp", 31.0))
    val temps = SeaScene.words(beach, now, false).flatten().mapNotNull { it.tempC } + hours.indices.flatMap { SeaScene.words(beach, hours[it], true).flatten().mapNotNull { s -> s.tempC } }
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      for (c in cells) {
        val on = cellGrounds(pal).minOf { TempScale.contrast(cellInk(pal, c, false), it) }
        assertTrue("$name ${c.kind} ${c.text}: ${"%.2f".format(on)}", on >= 4.5)
        val chosen = chosenGrounds(pal).minOf { TempScale.contrast(cellInk(pal, c, true), it) }
        assertTrue("$name ${c.kind} ${c.text} chosen: ${"%.2f".format(chosen)}", chosen >= 4.5)
      }
      // The hours on their columns, the hour chosen on its veil, the names of the rows on the board.
      assertTrue(name, cellGrounds(pal).minOf { TempScale.contrast(pal.text, it) } >= 4.5)
      assertTrue(name, chosenGrounds(pal).minOf { TempScale.contrast(chosenHour(pal), it) } >= 4.5)
      assertTrue(name, pal.grounds.minOf { TempScale.contrast(pal.t2, it) } >= 4.5)
      // The temperatures under the scene, on the board.
      for (t in temps) for (d in 0..1) {
        val c = pal.grounds.minOf { TempScale.contrast(pal.temperature(t, d), it) }
        assertTrue("$name $t°: ${"%.2f".format(c)}", c >= 4.5)
      }
    }
  }

  @Test
  fun `no dash stands for a value the API did not give`() {
    val dashes = listOf("–", "—")
    val thin = beach.copy(hours = beach.hours.mapIndexed { i, h -> if (i % 2 == 0) h.copy(waveM = null, wavePeriodS = null, windKmh = null, gustKmh = null, tideM = null) else h })
    for (b in listOf(beach, thin, beach.copy(weather = null))) {
      for (i in hours.indices) {
        val at = SeaBoard.ribbonTime(hours, i, now)
        val texts = SeaScene.words(b, at, at != now).flatten().map { it.text } +
          listOfNotNull(SeaScene.tideWord(SeaScene.tideAt(b, at))) +
          (SeaScene.table(b, hours, i, w, offset)?.columns.orEmpty().flatMap { c -> listOf(c.hour, c.label) + c.cells.filterNotNull().map { it.text } })
        texts.forEach { s -> assertTrue("« $s »", dashes.none { s.contains(it) }) }
      }
    }
  }

  private fun <T> assertNotNullAndGet(v: T?): T {
    assertNotNull(v)
    return v!!
  }

  // ---------------------------------------------------------------------------------------- from an hour to another

  private val point = fr.auxfilsdesidees.vigie.data.VigieParser.point(fixture("beach_corsaires_point_72h.json"))

  @Test
  fun `the scene passes from an hour to another through the shares of both`() {
    val a = SeaScene.drawn(SeaScene.moment(beach, now))
    val b = SeaScene.drawn(SeaScene.moment(beach, now).copy(night = false, clear = true, rainMm = 0.0, windWay = -1, wavesM = 1.0, periodS = 7.7))
    assertEquals(a, SeaScene.between(a, b, 0f))
    assertEquals(b, SeaScene.between(a, b, 1f))
    val half = SeaScene.between(a, b, 0.5f)
    assertEquals(listOf(0.5f, 0.5f, 0.5f, 0f), listOf(half.dark, half.clear, half.rain, half.way))
    assertEquals((7.64f + 1f) / 2, half.wavesM, 1e-4f)
    assertEquals(10.7f, half.periodS!!, 1e-4f)
    // Waves not given: they go away at the period they had, and do not come back from nowhere.
    val none = SeaScene.drawn(SeaScene.moment(beach, now).copy(wavesM = null, periodS = null))
    val going = SeaScene.between(a, none, 0.5f)
    assertEquals(0.5f, going.waves, 1e-6f)
    assertEquals(13.7f, going.periodS!!, 1e-4f)
    // Snow falls in the place of the rain.
    val snow = SeaScene.drawn(SeaScene.moment(beach, now).copy(snow = true))
    assertEquals(0f to 1f, snow.rain to snow.snow)
  }

  @Test
  fun `another hour changes the pace of the waves and never throws them elsewhere`() {
    val slow = SeaScene.drawn(SeaScene.moment(beach, now))
    val run = SeaScene.Run()
    for (i in 1..100) run.step(i * 0.1f, slow)
    assertEquals(10f / 13.7f, run.waves, 1e-3f)
    assertEquals(10f * (36.2f / 3.6f * 2.2f), run.clouds, 0.1f)
    val at = run.waves
    run.step(10.1f, slow.copy(periodS = 5f))
    assertEquals(at + 0.1f / 5f, run.waves, 1e-3f)
    // The same frame drawn again goes nowhere.
    run.step(10.1f, slow)
    assertEquals(at + 0.1f / 5f, run.waves, 1e-3f)
  }

  @Test
  fun `the sun goes up from its rise to its set, and the light goes down with it`() {
    val day = HomeBoard.sunDay(point, now)!!
    val rise = SeaScene.light(point, day.rise!!)!!
    val noon = SeaScene.light(point, (day.rise!! + day.set!!) / 2)!!
    val set = SeaScene.light(point, day.set!!)!!
    assertEquals(0f, rise.sun.across, 1e-3f)
    assertEquals(0.5f, noon.sun.across, 1e-3f)
    assertEquals(1f, set.sun.across, 1e-3f)
    assertEquals(0f, rise.sun.high, 0.03f)
    assertTrue("${noon.sun.high}", noon.sun.high in 0.4f..0.55f)
    assertEquals(0f, noon.dark, 1e-6f)
    assertTrue("${set.dark}", set.dark in 0.15f..0.35f)
    val night = SeaScene.light(point, day.start + 1800)!!
    assertEquals(1f to 1f, night.dark to night.deep)
    // The dusk keeps its colours: the deep of the night comes after it.
    val dusk = SeaScene.light(point, day.set!! + 1800)!!
    assertTrue("${dusk.dark} ${dusk.deep}", dusk.dark > 0.6f && dusk.deep < 0.2f)
    assertEquals(0f, set.deep, 0f)
    assertTrue(night.sun.high < 0f)
  }

  @Test
  fun `the scene has the sky of the icon beside it`() {
    val m = SeaScene.moment(beach, now)
    val dry = m.copy(rainMm = 0.0)
    assertEquals(m, m.under(null))
    assertEquals(0.0, m.copy(rainMm = 1.2).under(3).rainMm, 0.0)
    assertEquals(1.2, m.copy(rainMm = 1.2).under(61).rainMm, 0.0)
    assertEquals(1f, SeaScene.drawn(dry.under(53)).rain, 0f)
    assertEquals(1f, SeaScene.drawn(dry.under(73)).snow, 0f)
    assertEquals(listOf(true, true, false), listOf(0, 1, 2).map { m.under(it).clear })
    assertEquals(m.wavesM, m.under(0).wavesM)
  }
}

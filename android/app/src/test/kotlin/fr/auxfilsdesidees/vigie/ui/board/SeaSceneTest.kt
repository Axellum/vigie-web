package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.SeaHour
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
  fun `a rain of now without an amount in its hour is not followed by 0 mm an hour`() {
    fun second(code: Int, mm: Double): String {
      val w = beach.weather!!
      val b = beach.copy(weather = w.copy(weatherCode = code, hours = w.hours.map { it.copy(precipMm = mm) }))
      return SeaScene.words(b, now, false)[1].joinToString("") { it.text }
    }
    assertEquals("ressenti 5°", second(61, 0.0))
    assertEquals("ressenti 5° · 0,6${nb}mm/h", second(61, 0.6))
    assertEquals("ressenti 5° · 0,1${nb}mm/h", second(61, 0.07))
    assertEquals("ressenti 5° · 0${nb}mm/h", second(3, 0.0))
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

  private fun said(l: List<SeaScene.Span>): String = l.joinToString("") { it.text }

  @Test
  fun `one line under the ribbon says the air, and the water where a drawing stands in for the scene and its gauge`() {
    val l = SeaScene.line(beach, now, false, drawn = true)!!
    assertEquals("Couvert · 13°", said(l.sky))
    assertEquals("ressenti 5° · 0,6${nb}mm/h", said(l.felt))
    assertEquals("marée −1,18${nb}m", l.tide)
    assertEquals(null, l.wind)
    assertNotNull(l.kind)
    // the scene has its gauge: the water is not said twice
    assertEquals(null, SeaScene.line(beach, now, false, drawn = false)!!.tide)
    // the sea and the wind are the tiles', which say them at the same hour
    val tiles = SeaBoard.tiles(beach, now, offset).joinToString(" ") { t -> t.key.joinToString("") { it.text } + " " + t.value + " " + t.detail.joinToString("") { it.text } }
    for (v in listOf("Vagues", "7,6${nb}m", "Vent", "36${nb}km/h", "79")) assertTrue("$v in $tiles", v in tiles)
    // at an hour chosen, the air, the rain and the water of that hour, nothing felt
    val later = SeaScene.line(beach, hours[30], true, drawn = true)!!
    val air = SeaScene.airAt(beach, hours[30])!!
    assertEquals("${Words.weatherAt(air.weatherCode, air.isDay != false)} · ${Units.deg(air.tempC!!)}", said(later.sky))
    assertEquals("${HomeBoard.fmt(air.precipMm!!, 1)}${nb}mm/h", said(later.felt))
    // the same with a rain of its own at that hour: the amount written is the one of the hour, not that of now
    val wet = beach.copy(weather = beach.weather!!.let { x -> x.copy(hours = x.hours.map { if (it.timeUtc == air.timeUtc) it.copy(precipMm = 2.4) else it }) })
    assertEquals("2,4${nb}mm/h", said(SeaScene.line(wet, hours[30], true, drawn = true)!!.felt))
    assertTrue(later.tide!!.endsWith("${Units.sea(SeaScene.tideAt(beach, hours[30])!!, 2)}"))
    // a beach whose forecast has no sea, or a sea without its wind, has no tile of the wind: that of the weather is said, apart from the tide
    for (b in listOf(beach.copy(hours = emptyList()), beach.copy(hours = beach.hours.map { it.copy(windKmh = null, gustKmh = null) }))) {
      val alone = SeaScene.line(b, now, false, drawn = true)!!
      assertEquals("marée −1,18${nb}m", alone.tide)
      assertEquals("Vent de 49${nb}km/h · Rafales 90${nb}km/h", alone.wind)
    }
    // nothing known, no line
    assertEquals(null, SeaScene.line(beach.copy(hours = emptyList(), extremes = emptyList(), weather = null), now, false, drawn = true))
    LangRes.english()
    try {
      val en = SeaScene.line(beach.copy(hours = emptyList()), now, false, drawn = true)!!
      assertEquals(listOf("Overcast · 13°", "feels like 5° · 0.6${nb}mm/h", "tide −1.18${nb}m", "Wind of 49${nb}km/h · Gusts 90${nb}km/h"), listOf(said(en.sky), said(en.felt), en.tide, en.wind))
      assertEquals("72${nb}h · more in Hours ›", SeaBoard.ribbonMore())
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `the gusts of the weather are said where the forecast of the sea has the wind without them, on the tile as in the table`() {
    val b = beach.copy(hours = beach.hours.map { it.copy(gustKmh = null) })
    val hs = SeaBoard.ribbonHours(b, now)
    for (i in listOf(0, 5, 30)) {
      val at = SeaBoard.ribbonTime(hs, i, now)
      val gust = SeaScene.airAt(b, at)!!.gustKmh!!
      val tile = SeaBoard.tiles(b, at, offset).first { t -> t.key.first().text.startsWith("Vent") }.detail.joinToString("") { it.text }
      assertTrue("$i: $tile", "rafales ${Units.windFigure(gust)}" in tile)
      val c = SeaScene.table(b, hs, i, w, offset, now)!!.columns.first { it.index == i }
      assertTrue("$i", Units.windFigure(gust) in c.cells.mapNotNull { it?.text })
    }
    // a gust of the weather under the wind of the sea is not its gust: none is said
    val stronger = b.copy(hours = b.hours.map { it.copy(windKmh = 200.0) })
    assertNull(SeaScene.gustAt(stronger, now))
    // no wind from the sea: that of the weather is said, its gust not under it either, and the line gives the gust of the table
    fun said(gust: Double?, air: Double) =
      beach.copy(hours = beach.hours.map { it.copy(windKmh = null, gustKmh = gust) }, weather = beach.weather!!.let { x -> x.copy(hours = x.hours.map { it.copy(windKmh = 49.0, gustKmh = air) }) })
    fun line(x: Beach) = SeaScene.line(x, now, false, true)!!.wind
    fun cell(x: Beach) = SeaScene.table(x, hs, 0, w, offset, now)!!.let { t -> t.rows.indexOfFirst { it.first == "Rafales" }.takeIf { it >= 0 }?.let { t.columns.first().cells[it]?.text } }
    for ((x, figure) in listOf(said(null, 90.0) to "90", said(79.0, 90.0) to "79", said(30.0, 90.0) to "90", said(null, 44.0) to null)) {
      assertEquals("Vent de 49${nb}km/h" + (figure?.let { " · Rafales $it${nb}km/h" } ?: ""), line(x))
      assertEquals(figure, cell(x))
    }
  }

  @Test
  fun `the hour chosen that becomes the hour under way is not the same line, though its time is the same`() {
    // 14 h chosen at 13 h 59: the hour as forecast; at 14 h sharp, the clock ticks on the very second and the same time is now
    val at = hours[1]
    val hs = SeaBoard.ribbonHours(beach, at)
    assertEquals(at, SeaBoard.ribbonTime(SeaBoard.ribbonHours(beach, at - 60), 1, at - 60))
    assertEquals(at, SeaBoard.ribbonTime(hs, 0, at))
    assertTrue(SeaScene.line(beach, at, true, drawn = true) != SeaScene.line(beach, at, false, drawn = true))
  }

  @Test
  fun `the line and the table give the same sky, the same air, the same rain and the same water at the hour chosen, now included`() {
    val air = beach.weather!!
    // as read; the sky of now with a rain its hour has no amount of; the hour under way missing from what was read
    val rainNow = beach.copy(weather = air.copy(weatherCode = 61, hours = air.hours.map { it.copy(precipMm = 0.0, weatherCode = 3) }))
    val late = beach.copy(hours = beach.hours.filter { it.timeUtc > now }, weather = air.copy(weatherCode = 61, hours = air.hours.filter { it.timeUtc > now }))
    for ((name, b) in mapOf("as read" to beach, "rain now" to rainNow, "late" to late)) {
      val hs = SeaBoard.ribbonHours(b, now)
      assertEquals(name, if (name == "late") t0 + 3600 else t0, hs.first())
      for (i in hs.indices) {
        val at = SeaBoard.ribbonTime(hs, i, now)
        val l = SeaScene.line(b, at, at != now, drawn = true)!!
        val c = SeaScene.table(b, hs, i, w, offset, now)!!.columns.first { it.index == i }
        assertEquals("$name $i", l.kind, c.kind)
        assertEquals("$name $i", l.tide!!.removePrefix("marée ").removePrefix("+"), "${c.cells[5]!!.text}${nb}m")
        assertEquals("$name $i", l.sky.last().text, "${c.cells[0]!!.text}°")
        assertEquals("$name $i", c.cells[1]?.let { "${it.text}${nb}mm/h" }, said(l.felt).substringAfterLast(" · ").takeIf { "mm/h" in it })
      }
    }
    // the rain said by the sky alone: no 0 beside its icon, in the line nor in the table
    assertEquals(null, SeaScene.table(rainNow, hours, 0, w, offset, now)!!.columns[0].cells[1])
    assertEquals("0", SeaScene.table(rainNow, hours, 0, w, offset, now)!!.columns[1].cells[1]!!.text)
  }

  @Test
  fun `in English`() {
    LangRes.english()
    try {
      val lines = SeaScene.words(beach, now, false).map { l -> l.joinToString("") { it.text } }
      assertEquals("feels like 5° · 0.6${nb}mm/h", lines[1])
      assertEquals("High sea · 7.6${nb}m · 13.7${nb}s", lines[2])
      assertEquals("onshore wind of 36${nb}km/h · Gusts 79${nb}km/h", lines[3])
      assertEquals(listOf("Air", "Rain", "Wind", "Gusts", "Waves", "Tide"), SeaScene.table(beach, hours, 0, w, offset, now)!!.rows.map { it.first })
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `the table is centred on the hour chosen, three columns on a phone, stopped at the ends`() {
    val t = assertNotNullAndGet(SeaScene.table(beach, hours, 0, w, offset, now))
    assertEquals(listOf("Air" to "°C", "Pluie" to "mm", "Vent" to "km/h", "Rafales" to "km/h", "Vagues" to "m", "Marée" to "m"), t.rows)
    assertEquals(listOf(0, 1, 2), t.columns.map { it.index })
    assertEquals(0, t.chosen)
    val c0 = t.columns[0]
    assertEquals("19${nb}h", c0.hour)
    assertEquals("Dim 19${nb}h", c0.label)
    assertEquals(listOf("13", "0,6", "36", "79", "7,6"), c0.cells.take(5).map { it!!.text })
    assertTrue(c0.cells[5]!!.text, c0.cells[5]!!.text == "−1,18")
    assertEquals(listOf("temp", "rain", "wind", "gust", "waves", null), c0.cells.map { it!!.kind })
    assertNotNull(c0.kind)
    assertEquals(listOf(29, 30, 31), SeaScene.table(beach, hours, 30, w, offset, now)!!.columns.map { it.index })
    assertEquals(listOf(69, 70, 71), SeaScene.table(beach, hours, 71, w, offset, now)!!.columns.map { it.index })
    assertEquals(5, SeaScene.table(beach, hours, 30, 360f, offset, now)!!.columns.size)
    assertEquals(9, SeaScene.table(beach, hours, 30, 700f, offset, now, wide = true)!!.columns.size)
    // A row nobody gives is left out, a column without its value stays empty.
    val noTide = beach.copy(extremes = emptyList(), hours = beach.hours.map { it.copy(tideM = null) })
    assertFalse(SeaScene.table(noTide, hours, 0, w, offset, now)!!.rows.any { it.first == "Marée" })
    assertEquals(null, SeaScene.table(beach, emptyList(), 0, w, offset, now))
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
      hours.indices.flatMap { SeaScene.table(beach, hours, it, w, offset, now)!!.columns.flatMap { c -> c.cells.filterNotNull() } }.toSet() +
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
          (SeaScene.table(b, hours, i, w, offset, now)?.columns.orEmpty().flatMap { c -> listOf(c.hour, c.label) + c.cells.filterNotNull().map { it.text } })
        texts.forEach { s -> assertTrue("« $s »", dashes.none { s.contains(it) }) }
      }
    }
  }

  private fun <T> assertNotNullAndGet(v: T?): T {
    assertNotNull(v)
    return v!!
  }
}

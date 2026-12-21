package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The mountain in section at the top of the sheet of a ski area (sketch B of the Montagne page, its first piece), on the answers
 * of the API read on Sunday 20/12/2026 at 21 h 15 at the place (UTC+1) for Brévent/Flégère (Chamonix, 1 047 to 2 486 m) and Val
 * Thorens (886 to 3 226 m): their points at the top and at the foot, their bulletin and their snow on the ground. That evening
 * the model's 0 °C level at Chamonix (1 330 m) stood above a foot below 0 °C; two hours later it cut the mountain at 1 200 m.
 */
class MountainSectionTest {
  private val nb = '\u00A0'
  private val now = 1_797_797_721L // 20/12/2026 at 20 h 15 UTC
  private val start = 1_797_796_800L // the hour under way, 20 h UTC

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val top = VigieParser.point(fixture("mountain_chamonix_top_72h.json"))
  private val foot = VigieParser.point(fixture("mountain_chamonix_foot_72h.json"))
  private val bulletin = NearbyParser.bulletin(fixture("mountain_chamonix_avalanches.json"))!!
  private val snow = PlaceParser.snow(fixture("mountain_chamonix_snow.json"))!!
  private val vtTop = VigieParser.point(fixture("mountain_valthorens_top_72h.json"))
  private val vtFoot = VigieParser.point(fixture("mountain_valthorens_foot_72h.json"))

  @Before
  fun french() = LangRes.french()

  private fun hour(iso: NearbyBoard.Iso?, mm: Double?, topC: Double? = -5.0, footC: Double? = 1.0) =
    MountainSection.Hour(start, topC, footC, null, null, 10.0, 20.0, 45.0, mm, true, 50.0, 10.0, iso)

  @Test
  fun `the hours are the 72 of the top joined to the foot's by their time, the first reading now`() {
    val hs = MountainSection.hours(top, foot, now)
    assertEquals(72, hs.size)
    assertEquals(now, hs[0].ts)
    assertEquals(start + 3600, hs[1].ts)
    // the hour under way reads `current`: −8,3° at the top and −0,3° at the foot, not the hour's −8,2° and −0,4°
    assertEquals(-8.3, hs[0].topC!!, 1e-9)
    assertEquals(-0.3, hs[0].footC!!, 1e-9)
    assertEquals(-7.7, hs[2].topC!!, 1e-9)
    assertEquals(0.3, hs[2].footC!!, 1e-9)
    // the larger precipitation of the two points
    assertEquals(0.8, hs[0].mm!!, 1e-9)
    // without the foot, or with the foot the same point as the top, no section
    assertTrue(MountainSection.hours(top, null, now).isEmpty())
    assertTrue(MountainSection.hours(top, top, now).isEmpty())
  }

  @Test
  fun `the isotherm goes through the guard, never the model's level as it comes`() {
    val hs = MountainSection.hours(top, foot, now)
    // 21 h: the model says 1 330 m, above a foot at −0,3°: the temperatures put 0 °C under the foot
    val g0 = hs[0].iso!!
    assertEquals(NearbyBoard.IsoKind.BELOW, g0.kind)
    assertEquals("Neige jusqu’au pied", MountainSection.phase(hs[0], 1047, 2486))
    assertEquals("0${nb}°C sous le pied", MountainSection.isoLabel(g0))
    // 23 h: −7,7° at the top, +0,3° at the foot, the model's 1 200 m agrees with both and cuts the mountain
    val g2 = hs[2].iso!!
    assertEquals(NearbyBoard.IsoKind.MODEL, g2.kind)
    assertEquals(1200.0, g2.m, 1e-9)
    assertEquals("Neige en haut, pluie sous 1${nb}200${nb}m", MountainSection.phase(hs[2], 1047, 2486))
    assertEquals("0${nb}°C · 1${nb}200${nb}m", MountainSection.isoLabel(g2))
    assertEquals(1200.0, MountainSection.rainUnder(g2, 1047, 2486, MountainSection.span(1047, 2486))!!, 1e-9)
    // every hour of both areas: the isotherm is the guard's, the same as NearbyBoard.isoOf says with those temperatures
    listOf(Triple(top, foot, 1047 to 2486), Triple(vtTop, vtFoot, 886 to 3226)).forEach { (t, f, _) ->
      MountainSection.hours(t, f, now).forEach { h ->
        val level = f.hours.first { it.timeUtc == MountainSection.hourFrom(h.ts) }.freezingLevelM
        assertEquals(NearbyBoard.isoOf(level, h.topC, t.elevationM, h.footC, f.elevationM), h.iso)
      }
    }
  }

  @Test
  fun `what falls is snow above the isotherm, rain below it, dry under 0,1 mm, nothing said without a value`() {
    val derived = NearbyBoard.isoOf(2600.0, -8.0, 2500.0, 2.0, 1050.0)!!
    assertEquals(NearbyBoard.IsoKind.DERIVED, derived.kind)
    assertEquals("Neige en haut, pluie sous ≈${nb}1${nb}300${nb}m", MountainSection.phase(hour(derived, 1.2), 1047, 2486))
    assertEquals("≈${nb}0${nb}°C · 1${nb}300${nb}m", MountainSection.isoLabel(derived))
    val above = NearbyBoard.Iso(NearbyBoard.IsoKind.ABOVE, 2500.0, atTop = true)
    assertEquals("Pluie jusqu’en haut", MountainSection.phase(hour(above, 3.0), 1047, 2486))
    assertEquals(MountainSection.Limit.RainAll, MountainSection.limit(above, 1047, 2486))
    // the model's level under the foot or over the top: all snow, all rain
    assertEquals(MountainSection.Limit.SnowAll, MountainSection.limit(NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, 900.0), 1047, 2486))
    assertEquals(MountainSection.Limit.RainAll, MountainSection.limit(NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, 2600.0), 1047, 2486))
    assertEquals("Sec", MountainSection.phase(hour(above, 0.05), 1047, 2486))
    assertNull(MountainSection.phase(hour(above, null), 1047, 2486))
    assertEquals("Précipitations 1,2${nb}mm", MountainSection.phase(hour(null, 1.2), 1047, 2486))
    assertEquals(0, MountainSection.fallCount(0.05))
    assertEquals(0, MountainSection.fallCount(null))
    assertEquals(70, MountainSection.fallCount(9.0))
  }

  @Test
  fun `the line of the isotherm stays in the section, pinned to an edge with an arrow beyond it`() {
    val s = MountainSection.span(1047, 2486)
    assertEquals(1047 - 1439 * 0.22, s.lo, 1e-9)
    assertEquals(2486 + 1439 * 0.42, s.hi, 1e-9)
    // a short area keeps a span of 500 m at least, 200 m under its foot and 350 m over its top
    val short = MountainSection.span(1700, 2200)
    assertEquals(1500.0, short.lo, 1e-9)
    assertEquals(2550.0, short.hi, 1e-9)
    val inside = MountainSection.isoMark(NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, 1200.0), s)
    assertEquals(0, inside.beyond)
    assertEquals(1200.0, inside.m, 1e-9)
    val high = MountainSection.isoMark(NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, 4000.0), s)
    assertEquals(1, high.beyond)
    assertEquals("0${nb}°C · 4${nb}000${nb}m ▲", high.label)
    val below = MountainSection.isoMark(NearbyBoard.Iso(NearbyBoard.IsoKind.BELOW, 1047.0), s)
    assertEquals(-1, below.beyond)
    assertEquals("0${nb}°C sous le pied ▼", below.label)
    // the top of the section is higher on the screen
    assertTrue(s.y(2486.0, 262f) < s.y(1047.0, 262f))
  }

  @Test
  fun `the tiles are the top, the foot and the 10 m wind, never the summit's`() {
    val hs = MountainSection.hours(top, foot, now)
    val tiles = MountainSection.tiles(hs[0], 1047, 2486)
    assertEquals(listOf("Haut", "Pied", "Vent (10${nb}m)"), tiles.map { it.key })
    // the height under the value, the feels-like after it
    assertEquals("2${nb}486${nb}m\nressenti -12°", tiles[0].detail)
    assertTrue(tiles[1].detail.startsWith("1${nb}047${nb}m\nressenti "))
    assertTrue(tiles[2].detail.contains("\nrafales "))
    assertEquals("-8°", tiles[0].value)
    assertEquals(-8.3, tiles[0].tempC!!, 1e-9)
    assertEquals("0°", tiles[1].value)
    assertEquals("km/h", tiles[2].unit)
    assertEquals("wind", tiles[2].tone)
    LangRes.english()
    assertEquals("Wind (10${nb}m)", MountainSection.windKey())
    assertEquals("Snow down to the base", MountainSection.phase(hs[0], 1047, 2486))
    assertEquals("Snow up high, rain below 1,200${nb}m", MountainSection.phase(hs[2], 1047, 2486))
    // a value the API does not give takes its tile away, never a dash
    val bare = MountainSection.Hour(start, null, 1.0, null, null, null, null, null, 0.0, true, null, null, null)
    val alone = MountainSection.tiles(bare, 1047, 2486)
    assertEquals(listOf("Base"), alone.map { it.key })
    assertEquals("1,047${nb}m", alone[0].detail)
  }

  @Test
  fun `no dash for a value unknown and no summit's wind, in any word of the section of either area, in both languages`() {
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      listOf(Triple(top, foot, 1047 to 2486), Triple(vtTop, vtFoot, 886 to 3226)).forEach { (t, f, h) ->
        val (fm, tm) = h
        MountainSection.hours(t, f, now).forEach { hr ->
          val words =
            listOfNotNull(
              MountainSection.whenLabel(hr, now, 3600),
              MountainSection.phase(hr, fm, tm),
              hr.iso?.let(MountainSection::isoLabel),
              MountainSection.isoNote(hr.iso),
              MountainSection.cloudWords(hr),
              MountainSection.aria(hr, fm, tm, now, 3600),
              MountainSection.bulletinUntil(bulletin, hr.ts, now, 3600),
            ) + MountainSection.tiles(hr, fm, tm).flatMap { listOfNotNull(it.key, it.value, it.unit, it.detail) }
          words.forEach { w ->
            assertFalse("dash in « $w »", '–' in w || '—' in w)
            assertFalse("summit in « $w »", "sommet" in w.lowercase() || "summit" in w.lowercase() || "crête" in w.lowercase() || "ridge" in w.lowercase())
          }
        }
      }
    }
  }

  @Test
  fun `the ribbon has the 72 hours, a bar for each wet one in snow or rain, the nights, the days at their noon`() {
    val hs = MountainSection.hours(top, foot, now)
    val r = MountainSection.ribbon(hs, now, 3600, 1047, 2486, 328f)!!
    assertEquals(72, r.hours.size)
    assertEquals(start, r.hours[0])
    assertEquals(hs.count { (it.mm ?: 0.0) >= 0.1 }, r.bars.size)
    // at Chamonix that night it snows at the top every wet hour
    assertTrue(r.bars.all { it.snow })
    assertTrue(r.bars.all { it.h >= 3f && it.h <= r.h - 4 })
    assertEquals(hs.count { it.day == false }, r.nights.size)
    // the cursor: each hour under its own middle
    r.hours.indices.forEach { assertEquals(it, r.indexAt(r.x(it))) }
    assertEquals(0, r.indexAt(-5f))
    assertEquals(71, r.indexAt(400f))
    // three noons (Monday, Tuesday, Wednesday) and three midnights after 21 h on Sunday
    assertEquals(listOf("Lun", "Mar", "Mer"), r.days.map { it.text })
    assertEquals(3, r.midnights.size)
    // rain at the top makes a bar of rain: the model's level over the top
    val wet = hs[2].copy(iso = NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, 3000.0))
    assertFalse(MountainSection.ribbon(listOf(wet, hs[3]), now, 3600, 1047, 2486, 328f)!!.bars.first().snow)
    assertNull(MountainSection.ribbon(hs.take(1), now, 3600, 1047, 2486, 328f))
  }

  @Test
  fun `the snow on the ground is the model's levels along the slope, its depth at the top and at the foot`() {
    val g = MountainSection.ground(snow, 1047, 2486)!!
    assertEquals(130.0, g.topCm!!, 1e-9)
    assertEquals(1.0, g.footCm!!, 1e-9)
    assertEquals(listOf(1047, 1200, 1500, 1800, 2100, 2400, 2486), g.levels.map { it.first })
    assertEquals("1,3${nb}m au sol", MountainSection.groundWords(130.0))
    assertEquals("8${nb}cm au sol", MountainSection.groundWords(8.0))
    // a depth of 0 is known: no snow, never a dash
    assertEquals("pas de neige", MountainSection.groundWords(0.0))
    assertNull(MountainSection.ground(null, 1047, 2486))
  }

  @Test
  fun `the bands of the bulletin at their heights, gone past its validity`() {
    val s = MountainSection.span(1047, 2486)
    val bands = MountainSection.bands(bulletin, s)
    assertEquals(listOf(2, 3), bands.map { it.level })
    assertEquals(s.lo, bands[0].lo, 1e-9)
    assertEquals(1800.0, bands[0].hi, 1e-9)
    assertEquals(1800, bands[1].lowerM)
    assertEquals(s.hi, bands[1].hi, 1e-9)
    // valid until Monday 21 at 17 h UTC (18 h at the place): an hour after it says so, an hour before does not
    val until = 1_797_872_400L
    assertNull(MountainSection.bulletinUntil(bulletin, until - 3600, now, 3600))
    // always with its day, read from another hour
    assertEquals("Bulletin d’avalanche valable jusqu’à Lun${nb}18${nb}h : ses tranches ne sont plus dessinées.", MountainSection.bulletinUntil(bulletin, until, now, 3600))
    assertEquals("Bulletin d’avalanche valable jusqu’à Lun${nb}18${nb}h : ses tranches ne sont plus dessinées.", MountainSection.bulletinUntil(bulletin, until + 86_400, until + 3600, 3600))
    assertTrue(MountainSection.bands(null, s).isEmpty())
  }

  @Test
  fun `the words of the hour and the clouds`() {
    val hs = MountainSection.hours(top, foot, now)
    assertEquals("Maintenant · Dim${nb}21${nb}h", MountainSection.whenLabel(hs[0], now, 3600))
    assertEquals("Lun${nb}0${nb}h", MountainSection.whenLabel(hs[3], now, 3600))
    assertEquals("nuages bas 100${nb}%", MountainSection.cloudWords(hs[0]))
    assertEquals("nuages 40${nb}%", MountainSection.cloudWords(hour(null, 0.0).copy(cloudPct = 40.0, cloudLowPct = 10.0)))
    assertNotNull(MountainSection.isoNote(NearbyBoard.isoOf(2600.0, -8.0, 2500.0, 2.0, 1050.0)))
    assertNull(MountainSection.isoNote(NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, 1200.0)))
    assertTrue(MountainSection.isoNote(NearbyBoard.isoOf(1500.0, 2.0, 2500.0, -1.0, 1050.0))!!.contains("inversion"))
  }

  @Test
  fun `the fresh snow of a day under the seven days is 0 without any, never a dash`() {
    assertEquals("0", NearbyBoard.freshSnowUnder(0.0))
    assertEquals("0", NearbyBoard.freshSnowUnder(0.04))
    assertEquals("0,1", NearbyBoard.freshSnowUnder(0.1))
    assertEquals("2,5", NearbyBoard.freshSnowUnder(2.54))
    LangRes.english()
    assertEquals("2.5", NearbyBoard.freshSnowUnder(2.54))
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import kotlin.math.abs

/**
 * The mountain in section at the top of the sheet of a ski area (sketch B of the Montagne page, its first piece), on the answers
 * of the API read on Sunday 20/12/2026 at 21 h 15 at the place (UTC+1) for Brévent/Flégère (Chamonix, 1 047 to 2 486 m) and Val
 * Thorens (886 to 3 226 m): their points at the top and at the foot, their bulletin and their snow on the ground. That evening
 * the model's 0 °C level at Chamonix (1 330 m) stood above a foot below 0 °C; two hours later it cut the mountain at 1 200 m,
 * while the model still said snow at the foot (+0,3°, code 73). At Val Thorens it snowed at the top and drizzled at the foot.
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
  private val vtBulletin = NearbyParser.bulletin(fixture("mountain_valthorens_avalanches.json"))!!
  private val vtSnow = PlaceParser.snow(fixture("mountain_valthorens_snow.json"))!!

  @Before
  fun french() = LangRes.french()

  private fun hour(iso: NearbyBoard.Iso?, mm: Double?, topC: Double? = -5.0, footC: Double? = 1.0, topCode: Int? = null, footCode: Int? = null, topMm: Double? = mm, footMm: Double? = mm) =
    MountainSection.Hour(start, topC, footC, null, null, 10.0, 20.0, 45.0, mm, true, 50.0, 10.0, iso, topCode, footCode, topMm, footMm)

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
    // the codes of the weather too: `current`'s at the foot (51, drizzle) for the hour under way, the hour's after it
    assertEquals(51, hs[0].footCode)
    assertEquals(73, hs[2].topCode)
    // the larger precipitation of the two points, and each one's
    assertEquals(0.8, hs[0].mm!!, 1e-9)
    assertEquals(listOfNotNull(hs[5].topMm, hs[5].footMm).max(), hs[5].mm!!, 1e-9)
    // with the foot the same point as the top, or without either end, no section
    assertTrue(MountainSection.hours(top, top, now).isEmpty())
    assertTrue(MountainSection.hours(null, null, now).isEmpty())
  }

  @Test
  fun `the section is drawn as soon as one end is read, nothing of the other, and completed when it comes`() {
    val withTop = MountainSection.hours(top, null, now)
    val withFoot = MountainSection.hours(null, foot, now)
    val both = MountainSection.hours(top, foot, now)
    assertEquals(72, withTop.size)
    assertEquals(72, withFoot.size)
    assertTrue(MountainSection.draws(withTop, 1047, 2486))
    assertTrue(MountainSection.draws(withFoot, 1047, 2486))
    // the end read says what it says with both ends: the same hours, the same temperatures, the first one now
    assertEquals(both.map { it.ts }, withTop.map { it.ts })
    assertEquals(both.map { it.ts }, withFoot.map { it.ts })
    assertEquals(now, withFoot[0].ts)
    assertEquals(both.map { it.topC }, withTop.map { it.topC })
    assertEquals(both.map { it.topFeelsC }, withTop.map { it.topFeelsC })
    assertEquals(both.map { it.footC }, withFoot.map { it.footC })
    assertEquals(both.map { it.footCode }, withFoot.map { it.footCode })
    assertEquals(both.map { it.windKmh }, withTop.map { it.windKmh })
    // nothing of the other end, never a value of the end read put in its place
    assertTrue(withTop.all { it.footC == null && it.footFeelsC == null && it.footMm == null && it.footCode == null })
    assertTrue(withFoot.all { it.topC == null && it.topFeelsC == null && it.topMm == null && it.topCode == null })
    // the wind is the top's: none without it
    assertTrue(withFoot.all { it.windKmh == null && it.gustKmh == null && it.windDeg == null })
    // the words of the end read only, nothing of the other
    assertEquals(2, undrawn(withTop[0]).size)
    assertTrue(undrawn(withTop[0])[0].startsWith("Vent (10${nb}m) "))
    assertEquals("Ressenti −12° en haut", undrawn(withTop[0])[1])
    assertEquals(1, undrawn(withFoot[0]).size)
    assertTrue(undrawn(withFoot[0])[0].let { it.startsWith("Ressenti ") && it.endsWith("° au pied") && "en haut" !in it })
    // what falls is said of both ends together: nothing while one is not read (« Neige en haut » would say the foot dry)
    assertTrue((withTop + withFoot).all { MountainSection.phase(it) == null })
    val snowy = both.firstOrNull { MountainSection.phase(it) != null }
    assertNotNull(snowy)
    assertNull(MountainSection.phase(snowy!!, whole = false))
    val said = MountainSection.phase(snowy)!!
    assertFalse(said in MountainSection.aria(snowy, 1047, 2486, now, 3600, whole = false))
    assertTrue(said in MountainSection.aria(snowy, 1047, 2486, now, 3600))
    // the line under the section while an end is missing, gone once both are read
    assertEquals("Lecture du pied en cours…", MountainSection.waiting(true, false, false, false))
    assertEquals("Lecture du haut en cours…", MountainSection.waiting(false, true, false, false))
    assertEquals("Pied non lu pour le moment.", MountainSection.waiting(true, false, false, true))
    assertEquals("Haut non lu pour le moment.", MountainSection.waiting(false, true, true, false))
    assertNull(MountainSection.waiting(true, true, false, false))
    assertNull(MountainSection.waiting(true, true, true, true))
    LangRes.english()
    assertEquals("Reading the base…", MountainSection.waiting(true, false, false, false))
    assertEquals("Reading the top…", MountainSection.waiting(false, true, false, false))
    assertEquals("Top not read for now.", MountainSection.waiting(false, true, true, false))
    assertEquals("Base not read for now.", MountainSection.waiting(true, false, false, true))
  }

  @Test
  fun `the isotherm goes through the guard, never the model's level as it comes`() {
    val hs = MountainSection.hours(top, foot, now)
    // 21 h: the model says 1 330 m, above a foot at −0,3°: the temperatures put 0 °C under the foot
    val g0 = hs[0].iso!!
    assertEquals(NearbyBoard.IsoKind.BELOW, g0.kind)
    assertEquals("Neige jusqu’au pied", MountainSection.phase(hs[0]))
    assertEquals("0${nb}°C sous le pied", MountainSection.isoLabel(g0))
    // 23 h: −7,7° at the top, +0,3° at the foot, the model's 1 200 m agrees with both and cuts the mountain
    val g2 = hs[2].iso!!
    assertEquals(NearbyBoard.IsoKind.MODEL, g2.kind)
    assertEquals(1200.0, g2.m, 1e-9)
    assertEquals("0${nb}°C · 1${nb}200${nb}m", MountainSection.isoLabel(g2))
    // the model says snow at the foot (+0,3°, code 73): snow down to the foot, never « pluie sous 1 200 m » (the isotherm is no
    // snow line, and no height of one is given)
    assertEquals(73, hs[2].footCode)
    assertEquals("Neige jusqu’au pied", MountainSection.phase(hs[2]))
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, MountainSection.Fall.FLAKES), MountainSection.falls(hs[2]))
    // every hour of both areas: the isotherm is the guard's, the same as NearbyBoard.isoOf says with those temperatures
    listOf(Triple(top, foot, 1047 to 2486), Triple(vtTop, vtFoot, 886 to 3226)).forEach { (t, f, _) ->
      MountainSection.hours(t, f, now).forEach { h ->
        val level = f.hours.first { it.timeUtc == MountainSection.hourFrom(h.ts) }.freezingLevelM
        assertEquals(NearbyBoard.isoOf(level, h.topC, t.elevationM, h.footC, f.elevationM), h.iso)
      }
    }
  }

  @Test
  fun `what falls is the model's at the top and at the foot, in three sentences, nothing said when dry or unknown`() {
    // the card's rule (vigie-card.js `snowAt`): 1 °C or under, or a code of snow at 3 °C or under; the code alone without a temperature
    assertEquals(true, MountainSection.snowAt(1.0, null))
    assertEquals(false, MountainSection.snowAt(1.1, 61))
    assertEquals(true, MountainSection.snowAt(2.9, 73))
    assertEquals(false, MountainSection.snowAt(3.1, 73))
    assertEquals(true, MountainSection.snowAt(null, 86))
    assertEquals(false, MountainSection.snowAt(null, 61))
    assertNull(MountainSection.snowAt(null, null))
    // rain that freezes is rain, whatever the cold (not the card's rule)
    for (code in listOf(56, 57, 66, 67)) for (c in listOf(null, -9.0, 0.5, 2.0)) assertEquals(false, MountainSection.snowAt(c, code))
    // Val Thorens that evening: snow at the top (−13,3°, code 73), drizzle at the foot (+2,1°, code 53)
    val vt = MountainSection.hours(vtTop, vtFoot, now)
    assertEquals(53, vt[0].footCode)
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(vt[0]))
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, MountainSection.Fall.MIXED), MountainSection.falls(vt[0]))
    // rain at both ends
    val rain = hour(NearbyBoard.Iso(NearbyBoard.IsoKind.ABOVE, 2486.0, atTop = true), 3.0, 4.0, 8.0, 61, 61)
    assertEquals("Pluie jusqu’en haut", MountainSection.phase(rain))
    assertEquals(MountainSection.Falls(MountainSection.Fall.DROPS, MountainSection.Fall.DROPS), MountainSection.falls(rain))
    // snow at both ends
    val snowy = hour(NearbyBoard.Iso(NearbyBoard.IsoKind.BELOW, 1047.0), 1.2, -6.0, -1.0, 73, 73)
    assertEquals("Neige jusqu’au pied", MountainSection.phase(snowy))
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, MountainSection.Fall.FLAKES), MountainSection.falls(snowy))
    // dry under 0,1 mm, the precipitation unknown, or an end unknown (the foot's temperature and code both missing): nothing
    // said, nothing drawn falling at that end, and no « Sec » nor a height
    assertNull(MountainSection.phase(rain.copy(mm = 0.05, topMm = 0.05, footMm = 0.05)))
    assertNull(MountainSection.phase(rain.copy(mm = null, topMm = null, footMm = null)))
    assertNull(MountainSection.falls(rain.copy(mm = 0.05, topMm = 0.05, footMm = 0.05)))
    assertNull(MountainSection.phase(snowy.copy(footC = null, footCode = null)))
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, null), MountainSection.falls(snowy.copy(footC = null, footCode = null)))
    // the drops of a side mixed with flakes: one in two
    assertEquals(listOf(true, false, true, false), (0..3).map { MountainSection.drop(MountainSection.Fall.MIXED, it) })
    assertTrue((0..3).all { MountainSection.drop(MountainSection.Fall.DROPS, it) })
    assertTrue((0..3).none { MountainSection.drop(MountainSection.Fall.FLAKES, it) })
    assertEquals(0, MountainSection.fallCount(0.05))
    assertEquals(0, MountainSection.fallCount(null))
    assertEquals(70, MountainSection.fallCount(9.0))
    // but rain that freezes falls however little of it there is, in the section and on the ribbon
    val icy = rain.copy(mm = 0.05, topMm = 0.0, footMm = 0.05, topCode = 3, footC = -1.0, footCode = 66)
    assertEquals(MountainSection.Falls(null, MountainSection.Fall.DROPS), MountainSection.falls(icy))
    assertTrue(MountainSection.fallCount(MountainSection.drawnMm(icy)) > 0)
    assertEquals(listOf(true, false, false), listOf(icy, rain, icy.copy(footMm = null)).map(MountainSection::freezes))
    assertEquals(listOf(false), MountainSection.ribbon(listOf(icy, icy.copy(ts = icy.ts + 3600, footCode = 61, footC = 4.0)), now, 3600, 1047, 2486, 328f)!!.bars.map { it.snow })
    assertEquals("Neige ou pluie d’après le modèle en haut et au pied. La limite pluie-neige se tient en général sous l’iso 0${nb}°C.", MountainSection.phaseNote())
    LangRes.english()
    assertEquals("Snow up high, rain at the base", MountainSection.phase(vt[0]))
    assertEquals("Rain up to the top", MountainSection.phase(rain))
    assertEquals("Snow down to the base", MountainSection.phase(snowy))
  }

  @Test
  fun `in an inversion, or with the top a little above 0 degrees, what the section shows is said`() {
    // colder at the foot (−1°) than at the top (+2°): the model's level is kept, rain falls at the top and snow at the foot
    val g = NearbyBoard.isoOf(1500.0, 2.0, 2486.0, -1.0, 1047.0)!!
    assertTrue(g.inversion)
    val inv = hour(g, 1.5, 2.0, -1.0, 61, 71)
    assertEquals("Pluie en haut, neige au pied", MountainSection.phase(inv))
    assertEquals(MountainSection.Falls(MountainSection.Fall.DROPS, MountainSection.Fall.FLAKES), MountainSection.falls(inv))
    // a code of snow at the top at +2° over rain at the foot: the flakes of the section are said
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, MountainSection.Fall.MIXED), MountainSection.falls(hour(null, 1.5, 2.0, 6.0, 73, 61)))
    assertEquals("Neige en haut, pluie au pied", MountainSection.phase(hour(null, 1.5, 2.0, 6.0, 73, 61)))
    // every top above 0 °C, every foot, every code: « Neige en haut » where the section has flakes up there alone, in either language
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      for (t in listOf(0.1, 0.5, 1.0, 2.0, 3.0, 6.0)) for (f in listOf(-4.0, -1.0, 0.0, 0.8, 2.0, 5.0)) for (tc in listOf(61, 73, null)) for (fc in listOf(61, 73, null)) {
        val h = hour(null, 1.2, t, f, tc, fc)
        val falls = MountainSection.falls(h)!!
        val words = MountainSection.phase(h)!!
        val alone = falls.above == MountainSection.Fall.FLAKES && falls.under != MountainSection.Fall.FLAKES
        assertEquals("« $words » at +$t° at the top", alone, words.startsWith("Neige en haut") || words.startsWith("Snow up high"))
      }
    }
  }

  @Test
  fun `only a wet end says what falls there, never the other end's precipitation`() {
    // Chamonix, 21/12 at 11 h UTC: 0,1 mm of snow at the top (−7,3°, code 71), the foot dry (0,0 mm, +1,6°, code 3, overcast).
    // The larger of the two was 0,1 mm and the foot's +1,6° read as rain: « Neige en haut, pluie au pied » and drops drawn.
    val hs = MountainSection.hours(top, foot, now)
    val h = hs.first { it.ts == 1_797_850_800L }
    assertEquals(0.1, h.topMm!!, 1e-9)
    assertEquals(0.0, h.footMm!!, 1e-9)
    assertEquals(3, h.footCode)
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, null), MountainSection.falls(h))
    assertEquals("Neige en haut", MountainSection.phase(h))
    // every hour of both areas with one end wet: nothing on the side of the dry end, nothing said of it
    var oneEnd = 0
    listOf(top to foot, vtTop to vtFoot).forEach { (t, f) ->
      MountainSection.hours(t, f, now).forEach { hr ->
        val topWet = MountainSection.wet(hr.topMm)
        val footWet = MountainSection.wet(hr.footMm)
        if (topWet == footWet) return@forEach
        oneEnd++
        val fl = MountainSection.falls(hr)!!
        assertEquals(topWet, fl.above != null)
        assertEquals(footWet, fl.under != null)
        val words = MountainSection.phase(hr)
        if (topWet) assertFalse("« $words »", words != null && "pied" in words) else assertFalse("« $words »", words != null && "haut" in words)
      }
    }
    // 7 such hours at Chamonix (the top wet), 1 at Val Thorens (the foot wet: +2,3°, drizzle)
    assertEquals(8, oneEnd)
    val vt = MountainSection.hours(vtTop, vtFoot, now).first { it.ts == 1_797_966_000L }
    assertEquals(MountainSection.Falls(null, MountainSection.Fall.DROPS), MountainSection.falls(vt))
    assertEquals("Pluie au pied", MountainSection.phase(vt))
    // the four sentences of one end, in both languages
    val snowTop = hour(null, 0.6, -6.0, 2.0, 73, 3, topMm = 0.6, footMm = 0.0)
    val rainTop = hour(null, 0.6, 3.0, 6.0, 61, 3, topMm = 0.6, footMm = 0.0)
    val snowFoot = hour(null, 0.6, -6.0, -1.0, 3, 73, topMm = 0.0, footMm = 0.6)
    val rainFoot = hour(null, 0.6, -6.0, 4.0, 3, 61, topMm = 0.0, footMm = 0.6)
    assertEquals(listOf("Neige en haut", "Pluie en haut", "Neige au pied", "Pluie au pied"), listOf(snowTop, rainTop, snowFoot, rainFoot).map { MountainSection.phase(it) })
    assertEquals("Neige en haut", MountainSection.phase(snowTop.copy(topC = 0.5)))
    assertEquals(MountainSection.Falls(null, MountainSection.Fall.FLAKES), MountainSection.falls(snowFoot))
    // a wet end with its snow or rain unknown: nothing drawn; an end whose precipitation is unknown is not drawn
    assertNull(MountainSection.falls(rainFoot.copy(footC = null, footCode = null)))
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, null), MountainSection.falls(snowTop.copy(footMm = null)))
    assertNull(MountainSection.phase(snowTop.copy(footMm = null)))
    LangRes.english()
    assertEquals(listOf("Snow up high", "Rain up high", "Snow at the base", "Rain at the base"), listOf(snowTop, rainTop, snowFoot, rainFoot).map { MountainSection.phase(it) })
  }

  @Test
  fun `what falls turns from the top's to the foot's on the line where it cuts the mountain, else in the middle`() {
    val s = MountainSection.span(1047, 2486)
    val mid = s.y((1047 + 2486) / 2.0, 262f)
    // the line cuts the mountain at 1 200 m: there
    val cut = hour(NearbyBoard.isoOf(1200.0, -7.7, 2486.0, 0.3, 1047.0), 1.0, -7.7, 0.3, 73, 73)
    assertEquals(s.y(1200.0, 262f), MountainSection.splitY(cut, s, 1047, 2486, 262f), 1e-4f)
    // an inversion, the model's line kept above the top: rain at the top (+2°), snow at the foot (−1°). Cut at the line, the
    // flakes of the foot would cover the top at +2°; cut in the middle, drops fall at the top and flakes at the foot.
    val g = NearbyBoard.isoOf(3000.0, 2.0, 2486.0, -1.0, 1047.0)!!
    assertTrue(g.inversion)
    val inv = hour(g, 1.5, 2.0, -1.0, 61, 71)
    val split = MountainSection.splitY(inv, s, 1047, 2486, 262f)
    assertEquals(mid, split, 1e-4f)
    assertTrue(s.y(2486.0, 262f) < split)
    assertEquals(MountainSection.Fall.DROPS, MountainSection.falls(inv)!!.above)
    // in an inversion the model's line says nothing of where rain turns to snow, even between the ends: the middle too
    val g2 = NearbyBoard.isoOf(1800.0, 2.0, 2486.0, -1.0, 1047.0)!!
    assertTrue(g2.inversion)
    assertEquals(mid, MountainSection.splitY(inv.copy(iso = g2), s, 1047, 2486, 262f), 1e-4f)
    // the line beyond an end (above the top, under the foot) or a level unknown: the middle, so that each end shows its own
    val above = hour(NearbyBoard.isoOf(2600.0, 0.5, 2486.0, 6.0, 1047.0), 1.2, 0.5, 6.0, 73, 61)
    assertEquals(mid, MountainSection.splitY(above, s, 1047, 2486, 262f), 1e-4f)
    assertEquals(mid, MountainSection.splitY(hour(NearbyBoard.Iso(NearbyBoard.IsoKind.BELOW, 1047.0), 1.2, -6.0, -1.0), s, 1047, 2486, 262f), 1e-4f)
    assertEquals(mid, MountainSection.splitY(hour(null, 1.2), s, 1047, 2486, 262f), 1e-4f)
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
    assertEquals(262f - 22f, MountainSection.isoY(below, s, 262f), 1e-4f)
    // the top's temperature alone below 0 °C (the foot's unknown): 0 °C under the top is all that is known, the line stays at
    // the top, never pinned under the foot, and nothing is said of the foot
    // the model says 2 600 m, over a top at −3°: 0 °C under the top
    val underTop = NearbyBoard.isoOf(2600.0, -3.0, 2486.0, null, 1047.0)!!
    assertEquals(NearbyBoard.IsoKind.BELOW, underTop.kind)
    assertTrue(underTop.atTop)
    val mark = MountainSection.isoMark(underTop, s)
    assertFalse(mark.pinned)
    assertEquals(2486.0, mark.m, 1e-9)
    assertEquals(s.y(2486.0, 262f), MountainSection.isoY(mark, s, 262f), 1e-4f)
    assertEquals("0${nb}°C sous le haut ▼", mark.label)
    val alone = hour(underTop, 1.2, -3.0, null, 73, null)
    assertNull(MountainSection.phase(alone))
    assertEquals(MountainSection.Falls(MountainSection.Fall.FLAKES, null), MountainSection.falls(alone))
    // the top of the section is higher on the screen
    assertTrue(s.y(2486.0, 262f) < s.y(1047.0, 262f))
  }

  @Test
  fun `the words of the line of the isotherm never cover the temperature of the top, and stay by their line`() {
    val yTop = MountainSection.span(1047, 2486).y(2486.0, 262f)
    // the chip of the temperature of the top fills from 23 dp over it down to it; the words' from 12,5 dp over their baseline to
    // 4,5 dp under it
    var yIso = 14f
    while (yIso <= 248f) {
      val b = MountainSection.isoWordsBaseline(yIso, yTop)
      assertTrue("words at $b for a line at $yIso", b + 4.5f <= yTop - 23f || b - 12.5f >= yTop)
      assertTrue("words at $b far from a line at $yIso", abs(b - yIso) <= 25f)
      yIso += 0.5f
    }
    // far from the top, over their line as before
    assertEquals(200f - 5.5f, MountainSection.isoWordsBaseline(200f, yTop), 1e-4f)
  }

  @Test
  fun `the words of the line of the isotherm end before a height of the bulletin on their row`() {
    // 0 °C at 1 700 m and a level from 1 800 m: their chips lay one over the other.
    val heights = listOf(100f to 300f, 40f to 296f)
    assertEquals(294f, MountainSection.isoWordsEnd(96f, 318f, heights), 1e-4f)
    var baseline = 60f
    while (baseline <= 140f) {
      val end = MountainSection.isoWordsEnd(baseline, 318f, heights)
      val meets = heights.any { (foot, start) -> baseline - 12.5f < foot + 4f && foot - 11f < baseline + 4.5f && end + 5f > start }
      assertTrue("words at $baseline over a height", !meets)
      baseline += 0.5f
    }
    // clear of them, at the right as before
    assertEquals(318f, MountainSection.isoWordsEnd(70f, 318f, heights), 1e-4f)
    assertEquals(318f, MountainSection.isoWordsEnd(96f, 318f, emptyList()), 1e-4f)
  }

  /** The words under the ribbon at an hour, one line each. */
  private fun undrawn(h: MountainSection.Hour): List<String> = MountainSection.undrawn(h).map { line -> line.joinToString("") { it.text } }

  @Test
  fun `what the section does not draw is said under its ribbon, the 10 m wind and the feels-like, never the summit's`() {
    val hs = MountainSection.hours(top, foot, now)
    val h = hs[0]
    val said = undrawn(h)
    // every value the tiles had and the section has not: the wind, where it comes from, its gusts, the feels-like of both ends
    assertEquals("Vent (10${nb}m) ${Units.speed(h.windKmh!!)} ${SeaBoard.from(h.windDeg!!)}, rafales ${Units.windFigure(h.gustKmh)}", said[0])
    assertEquals("Ressenti −12° en haut, ${Units.deg(h.footFeelsC!!)} au pied", said[1])
    assertEquals(listOf(h.topFeelsC, h.footFeelsC), MountainSection.undrawn(h)[1].mapNotNull { it.tempC })
    // it follows the hour chosen
    assertEquals("Ressenti ${Units.deg(hs[30].topFeelsC!!)} en haut, ${Units.deg(hs[30].footFeelsC!!)} au pied", undrawn(hs[30])[1])
    // the wind and the gust each in the colour of its step, the ink of the line under the first
    fun blown(kmh: Double, gust: Double) = MountainSection.undrawn(h.copy(windKmh = kmh, gustKmh = gust))[0].mapNotNull { it.tone }
    assertEquals(emptyList<String>(), blown(6.0, 19.9))
    assertEquals(listOf("wind1"), blown(12.0, 20.0))
    assertEquals(listOf("wind4", "wind6"), blown(55.0, 90.0))
    LangRes.english()
    assertEquals("Wind (10${nb}m) ${Units.speed(h.windKmh)} ${SeaBoard.from(h.windDeg)}, gusts ${Units.windFigure(h.gustKmh)}", undrawn(h)[0])
    assertEquals("Feels like −12° at the top, ${Units.deg(h.footFeelsC)} at the base", undrawn(h)[1])
    assertEquals("Snow down to the base", MountainSection.phase(hs[0]))
    assertEquals("Snow down to the base", MountainSection.phase(hs[2]))
    // a value the API does not give is left out, never a dash
    val bare = MountainSection.Hour(start, null, 1.0, null, null, null, null, null, 0.0, true, null, null, null)
    assertTrue(undrawn(bare).isEmpty())
    assertEquals(listOf("Wind (10${nb}m) 6${nb}km/h"), undrawn(bare.copy(windKmh = 6.0)))
  }

  @Test
  fun `under a drawing, the isotherm is said beside what falls while the section is folded`() {
    val h = MountainSection.hours(top, foot, now)[0]
    val iso = MountainSection.isoLabel(h.iso!!)
    val falls = MountainSection.phase(h)!!
    assertEquals("$iso · $falls", MountainSection.underDrawing(h, false, null))
    // open, the section writes it on its line
    assertEquals(falls, MountainSection.underDrawing(h, true, null))
    // an end not read yet: which one, in place of what falls
    assertEquals("$iso · En attente du pied.", MountainSection.underDrawing(h, false, "En attente du pied."))
    // nothing falls, or no isotherm: the other alone, or nothing at all
    val dry = h.copy(topMm = 0.0, footMm = 0.0, mm = 0.0, topCode = 3, footCode = 3)
    assertEquals(iso, MountainSection.underDrawing(dry, false, null))
    assertEquals(falls, MountainSection.underDrawing(h.copy(iso = null), false, null))
    assertEquals("", MountainSection.underDrawing(dry.copy(iso = null), false, null))
  }

  @Test
  fun `the isotherm of now has its tile only where the section does not say it`() {
    // both ends read, or one: the section draws it
    val both = MountainSection.hours(top, foot, now)
    assertNotNull(both[0].iso)
    assertTrue(MountainSection.saysIso(both, 1047, 2486))
    assertNotNull(NearbyBoard.freezingNow(top, foot, now))
    // no section: an area without its heights, fewer than two hours, or no hour at all
    assertFalse(MountainSection.saysIso(both, null, 2486))
    assertFalse(MountainSection.saysIso(both, 1047, null))
    assertFalse(MountainSection.saysIso(both.take(1), 1047, 2486))
    assertFalse(MountainSection.saysIso(emptyList(), 1047, 2486))
    // a section whose hour under way has none: the tile, which looks at the hours around, says it
    val holed = foot.copy(hours = foot.hours.map { if (it.timeUtc == start) it.copy(freezingLevelM = null) else it })
    val bareTop = top.copy(hours = top.hours.map { it.copy(freezingLevelM = null) })
    assertFalse(MountainSection.saysIso(MountainSection.hours(bareTop, holed, now), 1047, 2486))
    assertNotNull(NearbyBoard.freezingNow(bareTop, holed, now))
  }

  @Test
  fun `no dash for a value unknown and no summit's wind, in any word of the section of either area, in both languages`() {
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      // both ends, and one end alone (the section drawn before the other comes)
      listOf(Triple(top, foot, 1047 to 2486), Triple(vtTop, vtFoot, 886 to 3226), Triple(top, null, 1047 to 2486), Triple(null, vtFoot, 886 to 3226)).forEach { (t, f, h) ->
        val (fm, tm) = h
        MountainSection.hours(t, f, now).forEach { hr ->
          val words =
            listOfNotNull(
              MountainSection.whenLabel(hr, now, 3600),
              MountainSection.phase(hr),
              MountainSection.groundDate(snow.modelDate, now, 3600),
              hr.iso?.let(MountainSection::isoLabel),
              MountainSection.isoNote(hr.iso),
              MountainSection.cloudWords(hr),
              MountainSection.aria(hr, fm, tm, now, 3600),
              MountainSection.bulletinUntil(bulletin, hr.ts, now, 3600),
              MountainSection.bulletinUntil(bulletin.copy(validUntilUtc = null), hr.ts, now, 3600),
              MountainSection.waiting(t != null, f != null, false, false),
              MountainSection.waiting(t != null, f != null, true, true),
            ) + undrawn(hr)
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
    // rain at the top makes a bar of rain: the top at +4° with a code of rain
    val wet = hs[2].copy(topC = 4.0, topCode = 61)
    assertFalse(MountainSection.ribbon(listOf(wet, hs[3]), now, 3600, 1047, 2486, 328f)!!.bars.first().snow)
    // the top dry and snowy (−6°), rain at the foot: a bar of rain, the foot's
    val footOnly = hs[2].copy(topC = -6.0, topCode = 3, topMm = 0.0, footC = 4.0, footCode = 61, footMm = 0.6, mm = 0.6)
    assertFalse(MountainSection.ribbon(listOf(footOnly, hs[3]), now, 3600, 1047, 2486, 328f)!!.bars.first().snow)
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
    // the model of the 16th read on the 20th: dated, never shown as fresh; today's is not
    assertEquals("2026-12-16", snow.modelDate)
    assertEquals("modèle du 16 déc.", MountainSection.groundDate(snow.modelDate, now, 3600))
    assertEquals("modèle d’hier", MountainSection.groundDate("2026-12-19", now, 3600))
    assertNull(MountainSection.groundDate("2026-12-20", now, 3600))
    assertNull(MountainSection.groundDate(null, now, 3600))
    assertNull(MountainSection.groundDate("le 16", now, 3600))
    LangRes.english()
    assertEquals("16 Dec model", MountainSection.groundDate(snow.modelDate, now, 3600))
    assertEquals("yesterday’s model", MountainSection.groundDate("2026-12-19", now, 3600))
  }

  @Test
  fun `Val Thorens, its snow on the ground from its foot to its top and its bulletin at its heights`() {
    val g = MountainSection.ground(vtSnow, 886, 3226)!!
    assertEquals(146.0, g.topCm!!, 1e-9)
    // no snow at its foot: a depth of 0 is known, never a dash
    assertEquals(0.0, g.footCm!!, 1e-9)
    assertEquals("pas de neige", MountainSection.groundWords(g.footCm!!))
    assertEquals(listOf(1500, 1800, 2100, 2400, 2700, 3000, 3226), g.levels.map { it.first })
    assertEquals("modèle du 16 déc.", MountainSection.groundDate(vtSnow.modelDate, now, 3600))
    val s = MountainSection.span(886, 3226)
    val bands = MountainSection.bandsAt(vtBulletin, s, now, now, 3600)
    assertEquals(listOf(2, 3), bands.map { it.level })
    assertEquals(1900.0, bands[0].hi, 1e-9)
    assertEquals(1900, bands[1].lowerM)
  }

  @Test
  fun `the section is drawn with two hours at least, the two blocks of now stay otherwise`() {
    val hs = MountainSection.hours(top, foot, now)
    assertTrue(MountainSection.draws(hs, 1047, 2486))
    assertFalse(MountainSection.draws(hs.take(1), 1047, 2486))
    assertFalse(MountainSection.draws(emptyList(), 1047, 2486))
    assertFalse(MountainSection.draws(hs, 2486, 1047))
    assertFalse(MountainSection.draws(hs, null, 2486))
    assertFalse(MountainSection.draws(hs, 1047, null))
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
    // the bands are drawn while the bulletin holds, never after
    assertEquals(bands, MountainSection.bandsAt(bulletin, s, until - 3600, now, 3600))
    assertTrue(MountainSection.bandsAt(bulletin, s, until, now, 3600).isEmpty())
    assertTrue(MountainSection.bandsAt(bulletin, s, until + 86_400, until + 3600, 3600).isEmpty())
    assertTrue(MountainSection.bandsAt(null, s, now, now, 3600).isEmpty())
    // without an end of validity: drawn for now only, never stretched over the 72 hours
    val open = bulletin.copy(validUntilUtc = null)
    assertEquals(bands, MountainSection.bandsAt(open, s, now, now, 3600))
    assertTrue(MountainSection.bandsAt(open, s, start + 3600, now, 3600).isEmpty())
    assertNull(MountainSection.bulletinUntil(open, now, now, 3600))
    assertEquals("Bulletin d’avalanche sans fin de validité${nb}: ses tranches ne sont dessinées que pour maintenant.", MountainSection.bulletinUntil(open, start + 3600, now, 3600))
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

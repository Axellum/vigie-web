package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.HourVerdict
import fr.auxfilsdesidees.vigie.data.Seabed
import fr.auxfilsdesidees.vigie.data.SeabedDerived
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The Surf and Wind tabs of the Sea page (the third piece of sketch B, 2026-12-20) on the Plage des Corsaires read on Sunday
 * 20/12/2026 at 19 h 18 at the place (UTC+1), with its sea floor (the survey of 2020-2022, five profiles every 5 m from −100 to
 * 500 m). The expected values of the floor were worked out apart, from the card's own rules (`seabedOf`, `breakAt`…).
 */
class SeaSurfTest {
  private val nb = '\u00A0'
  private val now = 1_797_790_711L // 20/12/2026 at 18 h 18 UTC
  private val offset = 3600
  private val w = 328f

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val beach: Beach =
    BeachParser.beach(
      BeachParser.keep(
        fixture("beach_corsaires_surf_72h.json"),
        fixture("beach_corsaires_activities_72h.json"),
        fixture("beach_corsaires_point_72h.json"),
        null,
        now,
        seabed = fixture("beach_corsaires_seabed.json"),
      )!!
    )!!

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
  fun `the verdict of the hour under way is told by day only`() {
    val hour = now - now % 3600
    val hours = listOf(HourVerdict(hour, false, "good"), HourVerdict(hour + 3600, true, "possible"), HourVerdict(hour + 7200, null, "good"), HourVerdict(hour + 10_800, true, "?"))
    val b = beach.copy(activities = listOf(beach.activities.first { it.id == "surf" }.copy(hours = hours)))
    assertEquals(listOf(null, "possible", null, null, null), List(5) { SeaSurf.dayVerdictAt(b, "surf", now + it * 3600) })
    assertEquals("possible", SeaSurf.dayVerdictAt(b, "surf", hour + 7199))
    assertEquals(null, SeaSurf.dayVerdictAt(b, "kite", now + 3600))
    // The API says which hours are of the day, and the copy kept on the phone too.
    assertEquals(emptyList<HourVerdict>(), beach.activities.flatMap { it.hours }.filter { it.daylight == null })
    assertEquals(null, SeaSurf.dayVerdictAt(beach, "surf", now))
  }

  @Test
  fun `the floor drawn is the card's, the profile in front of the spot, its heights between the steps, a gap a gap`() {
    val f = SeaSurf.floorOf(beach.seabed)!!
    assertEquals(2, f.index)
    assertEquals(-100, f.fromM)
    assertEquals(500, f.toM)
    assertEquals(5.4, f.z(0)!!, 1e-9)
    assertEquals(-5.0, f.z(300)!!, 1e-9)
    assertEquals(-6.0, f.z(500)!!, 1e-9)
    assertEquals(9.3, f.z(-90)!!, 1e-9)
    assertNull(f.z(-101))
    assertNull(f.z(501))
    // Between two steps, on the line between them.
    assertEquals((f.z(0)!! + f.z(5)!!) / 2, f.z(2.5)!!, 1e-9)
    // The profile chosen is drawn.
    assertEquals(4, SeaSurf.floorOf(beach.seabed, 4)!!.index)
    // A profile more than half empty is never drawn; a gap reads as none.
    val s = beach.seabed!!
    val holes = s.copy(profiles = s.profiles.mapIndexed { i, p -> if (i == 2) p.mapIndexed { j, z -> if (j % 3 == 0) z else null } else p })
    assertEquals(1, SeaSurf.floorOf(holes)!!.index)
    assertNull(SeaSurf.floorOf(null))
    assertNull(SeaSurf.floorOf(Seabed(-100, 5, listOf(0), listOf(listOf(1, 2, 3)), SeabedDerived(), null, null)))
  }

  @Test
  fun `the water stands and the waves break where the card says`() {
    val f = SeaSurf.floorOf(beach.seabed)!!
    val tide = SeaScene.tideAt(beach, now)!!
    assertEquals(-1.1838, tide, 1e-4)
    assertEquals(95, SeaSurf.waterlineAt(f, tide))
    assertEquals(SeaSurf.Breaking.At(220), SeaSurf.breakAt(f, tide, 1.0))
    assertEquals(SeaSurf.Breaking.At(240), SeaSurf.breakAt(f, tide, 1.5))
    assertEquals(SeaSurf.Breaking.At(255), SeaSurf.breakAt(f, tide, 2.0))
    // The water is 4.8 m deep where the profile ends: a swell of 6.26 m breaks farther out.
    assertEquals(SeaSurf.Breaking.Farther, SeaSurf.breakAt(f, tide, 6.26))
    // At the high water of 0 h 30 (1.18 m), a swell of 1.5 m breaks closer in.
    assertEquals(SeaSurf.Breaking.At(90), SeaSurf.breakAt(f, 1.18, 1.5))
    // The whole profile under water: its edge is landward of it, not at its first point. Never under water: past its last one.
    assertNull(SeaSurf.waterlineAt(f, 12.0))
    assertNull(SeaSurf.waterlineAt(f, -9.0))
    assertEquals(SeaSurf.Bar(0.5, 3), SeaSurf.barOf(f.derived))
    assertNull(SeaSurf.barOf(SeabedDerived(barAmplitudeM = 0.2, barCrestM = 100)))
  }

  /** A beach whose profile stands at [z] metres [at] metres from the spot, on a line between two points. */
  private fun shaped(vararg points: Pair<Int, Double>, derived: SeabedDerived = SeabedDerived()): Beach {
    val row =
      (-100..500 step 5).map { d ->
        val (a, b) = points.toList().zipWithNext().first { (a, b) -> d >= a.first && d <= b.first }
        Math.round((a.second + (b.second - a.second) * (d - a.first) / (b.first - a.first)) * 10).toInt()
      }
    return beach.copy(seabed = beach.seabed!!.copy(profiles = listOf(row), offsetsM = listOf(0), derived = derived))
  }

  private fun edge(b: Beach, level: Double) = SeaSurf.waterlineAt(SeaSurf.floorOf(b.seabed)!!, level)

  @Test
  fun `the edge of the water is that of the beach, not a hollow behind the dune nor a rock at sea`() {
    // As at Petit Bec (Les Portes-en-Ré): 2.2 m behind a dune of 16 m, the beach on its other side.
    val dune = shaped(-100 to 2.0, -60 to 5.0, 0 to 16.0, 60 to 3.0, 140 to -1.0, 500 to -6.0)
    assertEquals(77, edge(dune, 2.2))
    assertEquals(120, edge(dune, 0.0))
    // As at Miramar (Biarritz): a rock 17 m high 180 m from the beach, the water on both sides of it.
    val rock = shaped(-100 to 16.0, -50 to 7.0, 20 to 0.0, 160 to -2.4, 170 to 13.0, 190 to 17.0, 205 to -3.8, 500 to -8.5)
    assertEquals(20, edge(rock, 0.0))
    // The spot under water at high tide: the edge is behind it, towards the land.
    assertEquals(-10, edge(rock, 3.0))
    // As at Socoa (Ciboure): the survey starts under water behind the fort; the beach is measured all the same.
    val fort = shaped(-100 to -1.9, -80 to -1.9, -70 to 4.3, 30 to 5.0, 60 to 0.3, 65 to -0.3, 500 to -12.0)
    assertEquals(63, edge(fort, 0.0))
    // The words, the distances and the depths count from there.
    val cut = SeaSurf.page(swell(dune, 1.0), now, now, offset).cut!!.copy(tide = 2.2, shoreM = edge(dune, 2.2), breaking = SeaSurf.breakAt(SeaSurf.floorOf(dune.seabed)!!, 2.2, 1.0))
    assertEquals("Les vagues cassent à environ 25${nb}m du bord, dans 1,3${nb}m d’eau.", SeaSurf.breakWords(cut))
    assertEquals(77, SeaSurf.Section(cut, 328f, true).waterFrom)
    // Without an edge, the water does not start in the hollow behind the dune either.
    assertTrue(SeaSurf.Section(cut.copy(shoreM = null), 328f, true).waterFrom >= 77)
  }

  @Test
  fun `the shoreline of the profile drawn is on the right side of the edge, and the bar is told by its height`() {
    // As at Les Estagnots: the five profiles have their shoreline at 57 m in the middle, the one drawn has it at 120 m.
    val b = shaped(-100 to 16.0, 60 to 3.0, 140 to -1.0, 500 to -6.0, derived = SeabedDerived(shorelineM = 57, barAmplitudeM = 0.7, barCrestM = 145))
    fun lines(tide: Double) = SeaSurf.page(b.copy(hours = b.hours.map { it.copy(tideM = tide) }, extremes = emptyList()), now, now, offset).indicators.toMap()
    // The tide above 0 m: the shoreline is under water, seaward of the edge; under it, on the dry sand.
    assertEquals("à 25${nb}m du bord", lines(1.2)["Trait de côte (0 m IGN69)"])
    assertEquals("à 20${nb}m du bord, côté terre", lines(-1.0)["Trait de côte (0 m IGN69)"])
    assertEquals("0,7${nb}m", lines(1.2)["Barre de sable"])
    assertEquals(lines(1.2)["Barre de sable"], lines(-1.0)["Barre de sable"])
  }

  @Test
  fun `a calm sea has no breaking point, drawn or written, and the waves of the wind break without a swell`() {
    fun sea(swell: Double, waves: Double) = SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(swellM = swell, waveM = waves) }), now, now, offset)
    val calm = sea(0.05, 0.05)
    assertEquals("Presque pas de vagues à cette heure.", calm.cutWords)
    assertNull(calm.cut!!.breaking)
    assertNull(SeaSurf.Section(calm.cut, 328f, false).breakX)
    assertEquals(sea(1.5, 1.5).cutWords, sea(0.05, 1.5).cutWords)
    assertTrue(sea(0.05, 1.5).cutWords!!, "145${nb}m du bord" in sea(0.05, 1.5).cutWords!!)
  }

  @Test
  fun `a depth is written in the sand when it holds under the floor, else in the water, never out of the drawing`() {
    for (w in listOf(296f, 328f, 412f)) for (deep in listOf(-4.0, -6.0, -8.0, -9.0, -9.9)) {
      val s = section(swell(shaped(-100 to 9.0, 60 to 0.0, 150 to deep, 500 to deep), 1.0), w)
      for (d in s.depths) {
        val floorY = s.y(s.cut.floor.z(s.distance(d.x))!!)
        assertTrue("$w $deep", if (d.inSand) d.textY - floorY >= 7 && d.textY <= s.h - 5.9f else d.textY < floorY && d.textY > s.y(s.cut.tide))
      }
      assertTrue("$w $deep", s.depths.isNotEmpty())
    }
  }

  /** The profile in front of the spot with nothing measured strictly between [from] and [to] m. */
  private fun holed(vararg gaps: Pair<Int, Int>): Beach {
    val s = beach.seabed!!
    return beach.copy(seabed = s.copy(profiles = listOf(s.profiles[2].mapIndexed { j, z -> z.takeUnless { gaps.any { (a, b) -> -100 + 5 * j > a && -100 + 5 * j < b } } }), offsetsM = listOf(0)))
  }

  private fun swell(b: Beach, m: Double) = b.copy(hours = b.hours.map { it.copy(swellM = m) })

  @Test
  fun `a gap of 50 m is joined by a line, a wider one and the end of the survey never are`() {
    val whole = SeaSurf.floorOf(beach.seabed)!!
    assertTrue(whole.gaps.isEmpty())
    val f = SeaSurf.floorOf(holed(150 to 200, 300 to 355).seabed)!!
    assertEquals(listOf(SeaSurf.Gap(150, 200, true), SeaSurf.Gap(300, 355, false)), f.gaps)
    // On the line from −2.5 m at 150 m to −2.2 m at 200 m, whatever the survey was there.
    assertEquals(-2.5, f.z(150)!!, 1e-9)
    assertEquals(-2.2, f.z(200)!!, 1e-9)
    assertEquals(-2.35, f.z(175)!!, 1e-9)
    assertNull(f.gapAt(150.0))
    assertEquals(150, f.gapAt(175.0)!!.fromM)
    // Nothing in the wider one, its two sides measured.
    assertEquals(whole.z(300)!!, f.z(300)!!, 1e-9)
    assertEquals(whole.z(355)!!, f.z(355)!!, 1e-9)
    for (d in listOf(301, 325, 354)) assertNull("$d", f.z(d))
    // A survey that stops at 460 m, or starts at −60 m, is not made longer.
    val short = SeaSurf.floorOf(holed(460 to 505, -105 to -60).seabed)!!
    assertEquals(-60 to 460, short.firstM to short.lastM)
    assertEquals(listOf(SeaSurf.Gap(-100, -60, false), SeaSurf.Gap(460, 500, false)), short.gaps)
    for (d in listOf(-100, -61, 461, 500)) assertNull("$d", short.z(d))
    assertEquals(500, short.gapAt(500.0)!!.toM)
  }

  @Test
  fun `where the waves break is told apart from what the survey does not say`() {
    fun words(b: Beach) = SeaSurf.page(b, now, now, offset).cutWords
    // On a stretch joined, an estimate as elsewhere: 1.92 m of water on the line from −2.4 to −4.1 m, at 235 m, the edge at 95 m.
    assertEquals("Les vagues cassent à environ 140${nb}m du bord, dans 1,9${nb}m d’eau.", words(swell(holed(215 to 265), 1.5)))
    // A wider one comes first from the sea: unknown, and never « not enough depth ».
    val unknown = "Où les vagues cassent : inconnu, le fond n’est pas mesuré."
    val wide = swell(holed(200 to 270), 1.5)
    assertEquals(unknown, words(wide))
    val cut = SeaSurf.page(wide, now, now, offset).cut!!
    assertEquals(SeaSurf.Breaking.Unknown, cut.breaking)
    assertNull(cut.breakM)
    assertNull(cut.breakFromEdgeM)
    // The note does not speak of an estimate that is not made.
    assertFalse("estimation" in SeaSurf.page(wide, now, now, offset).note)
    // The end of the survey is the last point measured: the same swell breaks where it did, a bigger one past it.
    assertEquals("Les vagues cassent à environ 145${nb}m du bord, dans 1,9${nb}m d’eau.", words(swell(holed(460 to 505), 1.5)))
    assertEquals("Les vagues cassent plus au large que le fond mesuré, à plus de 360${nb}m du bord.", words(swell(holed(460 to 505), 6.0)))
    // The edge in a wide gap: the depth is said, the distance is not.
    val noEdge = SeaSurf.page(swell(holed(60 to 130), 1.0), now, now, offset)
    assertNull(noEdge.cut!!.shoreM)
    assertEquals("Les vagues cassent dans environ 1,3${nb}m d’eau. Le bord de l’eau n’est pas mesuré.", noEdge.cutWords)
    assertEquals(listOf("Pente du haut de plage" to "2,2${nb}%", "Barre de sable" to "0,5${nb}m"), noEdge.indicators)
    // Small ones on the sand.
    val atEdge = SeaSurf.page(swell(beach, 0.3), now, now, offset).cut!!.copy(breaking = SeaSurf.Breaking.At(95))
    assertEquals("Les vagues cassent tout au bord de l’eau.", SeaSurf.breakWords(atEdge))
    assertNull(SeaSurf.fromEdge(atEdge))
    // Nowhere, for any swell on any of these floors, the old sentence.
    for (b in listOf(beach, holed(200 to 270), holed(460 to 505))) for (m in listOf(0.0, 0.3, 1.0, 2.0, 4.0, 8.0)) assertFalse("assez de fond" in words(swell(b, m)).orEmpty())
    val tideless = SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(tideM = null) }, extremes = emptyList()), now, now, offset)
    assertNull(tideless.cut)
    assertEquals("Marée inconnue à cette heure : pas de coupe.", tideless.cutWords)
  }

  private fun section(b: Beach, w: Float = 328f, detail: Boolean = false) = SeaSurf.Section(SeaSurf.page(b, now, now, offset).cut!!, w, detail)

  @Test
  fun `the heights are five times the distances on every width, simple or detailed`() {
    for (w in listOf(296f, 328f, 355f, 412f, 500f)) for (detail in listOf(false, true)) {
      val s = section(swell(beach, 1.0), w, detail)
      assertEquals("$w $detail", 5f, (s.y(0.0) - s.y(1.0)) / (s.x(101) - s.x(100)), 0.01f)
      assertEquals(w, s.x(s.d1), 0.01f)
      assertEquals(0f, s.x(s.d0), 0.01f)
      assertEquals(if (detail) -90 to 500 else -90 to 400, s.d0 to s.d1)
      assertEquals(230.0, s.distance(s.x(230)), 0.01)
    }
    // The simple one moves seaward by 100 m at most, at the same scale, to keep the edge and the breaking point.
    val cut = SeaSurf.page(swell(beach, 1.0), now, now, offset).cut!!
    assertEquals(-60 to 430, SeaSurf.Section(cut.copy(breaking = SeaSurf.Breaking.At(405)), 328f, false).let { it.d0 to it.d1 })
    assertEquals(-40 to 450, SeaSurf.Section(cut.copy(shoreM = 350), 328f, false).let { it.d0 to it.d1 })
    assertEquals(10 to 500, SeaSurf.Section(cut.copy(shoreM = 480, breaking = SeaSurf.Breaking.Farther), 328f, false).let { it.d0 to it.d1 })
    assertEquals(section(swell(beach, 1.0)).h, SeaSurf.Section(cut.copy(shoreM = 480), 328f, false).h, 0f)
    // The edge at the very start of the profile: the drawing starts there.
    for ((detail, range) in listOf(false to (-100 to 390), true to (-100 to 500))) assertEquals(range, SeaSurf.Section(cut.copy(shoreM = -98), 328f, detail).let { it.d0 to it.d1 })
    // Both on it even on a very flat beach, 540 m apart: the whole profile then, still five times.
    val flat = SeaSurf.Section(cut.copy(shoreM = -60, breaking = SeaSurf.Breaking.At(480)), 328f, false)
    assertEquals(-90 to 500, flat.d0 to flat.d1)
    assertEquals(5f, (flat.y(0.0) - flat.y(1.0)) / (flat.x(101) - flat.x(100)), 0.01f)
  }

  @Test
  fun `the distances and the depths count from the edge of the water, now`() {
    val s = section(swell(beach, 1.0), detail = true)
    assertEquals(95, s.cut.shoreM)
    assertEquals(125, s.cut.breakFromEdgeM)
    assertEquals(listOf("0", "100${nb}m", "200${nb}m", "300${nb}m"), s.axis.take(4).map { it.text })
    assertEquals(s.x(95), s.axis[0].x, 0.01f)
    assertEquals(s.x(295), s.axis[2].x, 0.01f)
    // At 195 m from the spot the floor stands at −2.05 m, at 295 m at −4.95 m, at 395 m at −5.2 m; the tide at −1.18 m.
    assertEquals(listOf("1${nb}m", "4${nb}m", "4${nb}m"), s.depths.take(3).map { it.text })
    // None close to the breaking point (220 m) or beside a stretch not measured.
    assertTrue(section(swell(beach, 1.3), detail = true).let { d -> d.depths.none { kotlin.math.abs(it.x - d.breakX!!) < 13 } })
    val gap = section(swell(holed(280 to 315), 1.0), detail = true)
    assertEquals(listOf("1${nb}m", "4${nb}m"), gap.depths.take(2).map { it.text })
    assertTrue(gap.depths.none { it.x > gap.x(270) && it.x < gap.x(325) })
    // The distances stay under the drawing there.
    assertEquals(s.axis, gap.axis)
    // For a screen reader, the depths and that a part is not measured; the sentence is the text under the drawing.
    assertEquals("La plage en coupe", section(swell(beach, 1.0)).spoken())
    assertTrue(s.spoken(), s.spoken().startsWith("Le détail. 1${nb}m de fond à 100${nb}m du bord, 4${nb}m de fond à 200${nb}m du bord, "))
    assertTrue(gap.spoken(), gap.spoken().endsWith(". Une partie du fond n’est pas mesurée"))
    // Neither without an edge.
    val noEdge = section(swell(holed(60 to 130), 1.0), detail = true)
    assertTrue(noEdge.axis.isEmpty() && noEdge.depths.isEmpty())
    assertTrue(section(swell(beach, 1.0)).axis.isEmpty())
  }

  @Test
  fun `what is not measured is dashed or hatched, said in words and at a touch`() {
    val joined = section(swell(holed(150 to 200), 1.0), detail = true)
    val b = joined.blanks.single()
    assertTrue(b.joined)
    assertFalse(b.word)
    assertEquals("Les chiffres : la profondeur maintenant. Pointillé : fond non mesuré. Hauteurs grossies 5${nb}fois, la même échelle pour toutes les plages.", SeaSurf.detailWords(joined))
    assertEquals(b, joined.blankAt(joined.x(175)))
    assertEquals(b, joined.blankAt(b.x0 - 10))
    assertNull(joined.blankAt(joined.x(300)))
    // The simple drawing says nothing of the dashes, but explains the hatching.
    assertEquals("Hauteurs grossies 5${nb}fois.", SeaSurf.simpleWords(section(swell(holed(150 to 200), 1.0))))
    val hatched = section(swell(holed(250 to 390), 1.0))
    assertEquals("Hachures : fond non mesuré. Hauteurs grossies 5${nb}fois.", SeaSurf.simpleWords(hatched))
    assertTrue(hatched.blanks.single().word)
    // Under water the hatching starts under the surface; on the sand, at the higher side.
    assertEquals(hatched.y(hatched.cut.tide) + 6, hatched.blanks.single().top, 0.01f)
    val sand = section(swell(holed(0 to 60), 1.0))
    assertEquals(sand.y(sand.cut.floor.z(0)!!), sand.blanks.single().top, 0.01f)
    // The end of the survey past the drawing is not told of; on the detailed one it is.
    assertTrue(section(swell(holed(460 to 505), 1.0)).blanks.isEmpty())
    assertEquals("Hachures et pointillé : fond non mesuré.", SeaSurf.blankWords(section(swell(holed(150 to 200, 460 to 505), 1.0), detail = true)))
  }

  @Test
  fun `the two words over the drawing stay on it and apart, wherever the edge and the breaking point are`() {
    val wa = 72f
    val wb = 104f
    for (w in listOf(296f, 328f, 412f)) for (xa in 0..w.toInt() step 4) for (xb in xa..w.toInt() step 4) {
      val (a, b) = SeaSurf.headWords(xa.toFloat(), xb.toFloat(), wa, wb, w)
      assertTrue("$w $xa $xb: $a $b", a >= 4f && b + wb <= w - 3.99f && a + wa + 3.99f <= b)
    }
    // Far apart, each centred on its line; close, one on each side; alone, centred.
    assertEquals(64f to 198f, SeaSurf.headWords(100f, 250f, wa, wb, 355f))
    assertEquals(28f to 122f, SeaSurf.headWords(100f, 120f, wa, wb, 355f))
    assertEquals(64f, SeaSurf.headWords(100f, null, wa, wb, 355f).first, 0f)
  }

  @Test
  fun `the upper beach is named on the sand only where the survey stands high`() {
    assertEquals("haut de plage", section(swell(beach, 1.0)).upper!!.text)
    val s = beach.seabed!!
    val low = beach.copy(seabed = s.copy(profiles = s.profiles.map { p -> p.map { z -> z?.let { minOf(it, 35) } } }))
    assertNull(section(swell(low, 1.0)).upper)
    assertNull(section(swell(holed(-80 to 0), 1.0)).upper)
  }

  @Test
  fun `the Surf tab at now, as the card writes it`() {
    val p = SeaSurf.page(beach, now, now, offset)
    assertEquals(296.0, p.facingDeg!!, 0.0)
    assertEquals(300.0, p.swellDeg!!, 0.0)
    assertEquals(298.0, p.windDeg!!, 0.0)
    assertEquals(listOf("La plage regarde vers NO · 296°", "Houle de NO", "Vent de NO"), p.keys.map { it.text })
    assertEquals(listOf("text", "rain", "wind"), p.keys.map { it.tone })
    assertEquals(4.0, p.points!!, 0.0)
    assertEquals(8.0, p.outOf!!, 0.0)
    assertEquals(listOf("Déconseillé", "Houle de face · 4°", "Vent de mer"), p.chips.map { c -> c.parts.joinToString("") { it.text } })
    assertEquals(listOf("red", "green", "orange"), p.chips.map { it.tone })
    assertEquals(listOf("Houle", "Vent", "Marée", "Fond"), p.tiles.map { t -> t.key.joinToString("") { it.text } })
    assertEquals(listOf("6,3${nb}m · 13${nb}s", "36${nb}km/h", "−1,2${nb}m", "Sable"), p.tiles.map { it.value })
    // The wind of a tile in the colour of its step, its arrow with it: 36 km/h, the second.
    assertEquals("wind2", p.tiles[1].tone)
    assertEquals("NO · 254${nb}kW/m", p.tiles[0].detail.joinToString("") { it.text })
    assertEquals("rafales 79 · de mer", p.tiles[1].detail.joinToString("") { it.text })
    // The gust written small on the same scale, the words around in the ink of the line; that of the weather where the sea has none, as on the
    // Plage tab; without either, the side of the wind alone.
    assertEquals(listOf(null, "wind6", null), p.tiles[1].detail.map { it.tone })
    val noGust = beach.copy(hours = beach.hours.map { it.copy(gustKmh = null) })
    assertEquals("rafales 90 · de mer", SeaSurf.page(noGust, now, now, offset).tiles[1].detail.joinToString("") { it.text })
    assertEquals(listOf("de mer"), SeaSurf.page(noGust.copy(weather = null), now, now, offset).tiles[1].detail.map { it.text })
    assertTrue(p.tiles[2].detail.joinToString("") { it.text }.startsWith("montante · pleine mer 1${nb}h${nb}30"))
    assertEquals("levé 2020-2022", p.tiles[3].detail.joinToString("") { it.text })
    // The survey: its years as the API gives them, its credit whole with its licence, not for navigation, under the section.
    assertEquals("2020-2022", p.surveyYears)
    assertEquals("Levé de 2020-2022$nb: le sable bouge. Shom - IGN, 2025. https://doi.org/10.17183/LITTO3D_NAQ_2020_2022 · Licence Ouverte 2.0 (Etalab, April 2017) · pas pour la navigation", p.floorCredit)
    assertTrue(p.note, p.note.startsWith("Le fond est celui d’un levé de 2020-2022 : une barre de sable bouge"))
    val small = SeaSurf.page(swell(beach, 1.0), now, now, offset)
    assertTrue(small.note, small.note.endsWith("Le déferlement est une estimation."))
    // The swell of the day breaks past the survey: no estimate is made, none is spoken of.
    assertTrue(p.note, p.note.endsWith("après une tempête."))
    // The credit at the foot of the Surf tab names the survey's providers, that of the other tabs does not.
    assertTrue(SeaBoard.credits(beach, floor = true)!!, "IGN" in SeaBoard.credits(beach, floor = true)!!)
    assertFalse(SeaBoard.credits(beach)!!, "IGN" in SeaBoard.credits(beach)!!)
    // The floor: five profiles to choose from, the one in front drawn; the swell too big to break on it.
    assertEquals(listOf("-150${nb}m", "-75${nb}m", "0${nb}m", "+75${nb}m", "+150${nb}m"), p.profiles.map { it.label })
    assertEquals(listOf(false, false, true, false, false), p.profiles.map { it.on })
    val cut = p.cut!!
    assertNull(cut.breakM)
    assertEquals(95, cut.shoreM)
    assertEquals(6.26, cut.hs!!, 0.0)
    assertEquals("Les vagues cassent plus au large que le fond mesuré, à plus de 400${nb}m du bord.", p.cutWords)
    assertEquals(
      listOf("Pente du haut de plage" to "2,2${nb}%", "Trait de côte (0 m IGN69)" to "à 10${nb}m du bord, côté terre", "Barre de sable" to "0,5${nb}m", "Profondeur à 300${nb}m du bord" to "4${nb}m"),
      p.indicators,
    )
    // The three days.
    assertEquals(3, p.days.size)
    // One round on the tab: the one of its head, or the one of the parts of the sea when the way the beach faces is not known.
    assertFalse(p.partsRound)
    val unknown = SeaSurf.page(beach.copy(spot = beach.spot.copy(facingDeg = null)), now, now, offset)
    assertNull(unknown.facingDeg)
    assertTrue(unknown.partsRound)
    assertEquals("Auj.", p.days[0].name)
    assertTrue(p.days[0].today)
  }

  @Test
  fun `a strong wind that limits the note is said, only when the API says it`() {
    assertNull(SeaSurf.page(beach, now, now, offset).limited) // an API from before says nothing of it
    val raw = fixture("beach_corsaires_surf_72h.json")
    assertTrue(raw.contains("\"unknown\""))
    fun said(by: String): String? {
      val told = raw.replace("\"unknown\"", "\"limited_by\": $by, \"unknown\"")
      val b = BeachParser.beach(BeachParser.keep(told, fixture("beach_corsaires_activities_72h.json"), fixture("beach_corsaires_point_72h.json"), null, now)!!)!!
      return SeaSurf.page(b, now, now, offset).limited
    }
    assertEquals("Note limitée par le vent fort, quelle que soit la houle.", said("\"wind\""))
    assertNull(said("null"))
    assertNull(said("\"something new\""))
  }

  @Test
  fun `the best hour of the 72 is said once, in the box of its day or beside the title of the days`() {
    // Rated 4 out of 8 by day everywhere, 7 at the hour given.
    fun rated(at: Long) = beach.copy(hours = beach.hours.map { it.copy(points = if (it.timeUtc == at) 7.0 else 4.0, outOf = 8.0) })
    val coming = beach.hours.filter { it.timeUtc >= now && it.timeUtc < now + 71 * 3600 && it.daylight == true }
    val days = coming.groupBy { HomeBoard.localDay(it.timeUtc, offset) }
    // Sunday evening: Sunday has no daylight left, the boxes are Sunday, Monday and Tuesday, and the 72 hours reach Wednesday.
    assertEquals(listOf("Auj.", "Lun", "Mar"), SeaSurf.days(beach, now, offset).map { it.name })
    assertEquals(listOf("Lun", "Mar", "Mer"), days.keys.map { HomeBoard.dayName(it) })
    days.values.forEachIndexed { i, hours ->
      val h = hours[hours.size / 2]
      val b = rated(h.timeUtc)
      val hour = HomeBoard.hourOnly(h.timeUtc, offset)
      val p = SeaSurf.page(b, now, now, offset)
      assertEquals(h.timeUtc, SeaSurf.best(b, now)!!.timeUtc)
      if (i < 2) {
        assertNull(p.best)
        assertEquals("meilleur $hour · 7/8", p.days[i + 1].best)
      } else {
        assertEquals("Meilleur : Mer $hour", p.best)
        assertTrue(p.days.none { "7/8" in it.best.orEmpty() })
      }
    }
    // As good all along: the first hour of daylight. Never one of the night, nor one gone, nor without a rating.
    assertEquals(coming.first().timeUtc, SeaSurf.best(rated(0), now)!!.timeUtc)
    val night = beach.hours.first { it.timeUtc >= now && it.daylight == false }
    assertEquals(coming.first().timeUtc, SeaSurf.best(rated(night.timeUtc), now)!!.timeUtc)
    assertNull(SeaSurf.best(beach.copy(hours = beach.hours.map { it.copy(points = null) }), now))
    assertNull(SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(points = null) }), now, now, offset).best)
    // An hour gone and better rated, still in a copy kept on the phone, is never the best.
    val gone = coming.first().copy(timeUtc = now - 2 * 3600, points = 8.0)
    assertEquals(coming.first().timeUtc, SeaSurf.best(rated(0).let { it.copy(hours = listOf(gone) + it.hours) }, now)!!.timeUtc)
  }

  @Test
  fun `a copy with a few hours left still knows its best one, and the tile of the Accueil does not call the hour under way the best`() {
    val coming = beach.hours.filter { it.timeUtc >= now && it.daylight == true }.take(4)
    val b = beach.copy(hours = coming.mapIndexed { i, h -> h.copy(points = if (i == 2) 7.0 else 3.0, outOf = 8.0) })
    val at = coming.first().timeUtc
    assertEquals(coming[2].timeUtc, SeaSurf.best(b, at)!!.timeUtc)
    val lines = HomeTiles.surf(b, at, offset)!!.lines
    assertEquals(listOf("mieux à ${HomeBoard.hourOnly(coming[2].timeUtc, offset)}", "7 sur 8"), lines)
  }

  @Test
  fun `a beach rated without a swell of its own keeps its days and its best hour`() {
    val b = beach.copy(hours = beach.hours.map { it.copy(swellM = null, points = if (it.daylight == true) 4.0 else null, outOf = 8.0) })
    val p = SeaSurf.page(b, now, now, offset)
    val best = SeaSurf.best(b, now)!!
    assertTrue(p.days.isNotEmpty())
    assertTrue(p.best != null || p.days.any { it.best == "meilleur ${HomeBoard.hourOnly(best.timeUtc, offset)} · 4/8" })
    assertTrue(p.days.all { it.swell == null && it.wind != null })
    // neither a swell nor a rating: no day to say anything of
    assertTrue(SeaSurf.page(b.copy(hours = b.hours.map { it.copy(points = null) }), now, now, offset).days.isEmpty())
  }

  @Test
  fun `the Surf tab says the wind of the weather where the sea has none, in its tile as in its days`() {
    val calm = beach.copy(hours = beach.hours.map { it.copy(windKmh = null, gustKmh = null) })
    fun wind(b: Beach) = SeaSurf.page(b, now, now, offset).tiles.firstOrNull { t -> t.key.first().text == "Vent" }
    val t = wind(calm)!!
    assertEquals("49${nb}km/h", t.value)
    assertTrue(t.detail.joinToString("") { it.text }.startsWith("rafales 90"))
    assertTrue(SeaSurf.days(calm, now, offset).all { it.wind != null })
    // that of the spot when it has one, and nothing without either
    assertEquals("36${nb}km/h", wind(beach)!!.value)
    assertNull(wind(calm.copy(weather = null)))
    assertTrue(SeaSurf.days(calm.copy(weather = null), now, offset).all { it.wind == null })
  }

  @Test
  fun `a smaller swell breaks on the floor, a chosen profile is drawn, a beach without a survey says so`() {
    val small = beach.copy(hours = beach.hours.map { it.copy(swellM = 1.0) })
    val p = SeaSurf.page(small, now, now, offset)
    assertEquals(220, p.cut!!.breakM)
    assertEquals("Les vagues cassent à environ 125${nb}m du bord, dans 1,3${nb}m d’eau.", p.cutWords)
    assertEquals("125${nb}m du bord", SeaSurf.fromEdge(p.cut))
    val chosen = SeaSurf.page(beach, now, now, offset, profile = 4)
    assertEquals(listOf(false, false, false, false, true), chosen.profiles.map { it.on })
    val none = SeaSurf.page(beach.copy(seabed = null), now, now, offset)
    assertNull(none.cut)
    assertTrue(none.profiles.isEmpty())
    assertTrue(none.indicators.isEmpty())
    assertEquals("Pas de levé du fond pour cette plage : la houle et le vent sont donnés, pas la coupe.", none.cutWords)
    assertEquals("", none.tiles.last().detail.joinToString("") { it.text })
    // Without a survey, the note says nothing of one, nor of a breaking point it did not estimate.
    assertNull(none.surveyYears)
    assertNull(none.floorCredit)
    assertEquals("", none.note)
    assertFalse("IGN" in SeaBoard.credits(beach.copy(seabed = null), floor = true).orEmpty())
  }

  @Test
  fun `the survey says its own years and its credit, nothing it does not give`() {
    assertEquals("2020-2022", SeaSurf.surveyYears("2020-2022 (September-October 2020, August-October 2021, April-June 2022)"))
    assertEquals("2018-2019", SeaSurf.surveyYears("2018 \u2013 2019"))
    assertEquals("2016", SeaSurf.surveyYears("2016 (May)"))
    assertNull(SeaSurf.surveyYears("spring"))
    assertNull(SeaSurf.surveyYears(null))
    val s = beach.seabed!!
    val y2016 = SeaSurf.page(beach.copy(seabed = s.copy(survey = "2016 (May)")), now, now, offset)
    assertEquals("levé 2016", y2016.tiles.last().detail.joinToString("") { it.text })
    assertTrue(y2016.note, y2016.note.startsWith("Le fond est celui d’un levé de 2016 :"))
    // No year given: none written.
    val noYear = SeaSurf.page(beach.copy(seabed = s.copy(survey = null)), now, now, offset)
    assertNull(noYear.surveyYears)
    assertEquals("levé", noYear.tiles.last().detail.joinToString("") { it.text })
    assertFalse(noYear.note, noYear.note.contains("20"))
    // The credit as the API gives it: without a licence, none; « pas pour la navigation » only when the survey says so.
    assertEquals("Levé de 2020-2022$nb: le sable bouge. Shom - IGN, 2025. https://doi.org/10.17183/LITTO3D_NAQ_2020_2022", SeaSurf.floorCredit(s.copy(licence = null, notForNavigation = false)))
    assertEquals("Levé de 2020-2022$nb: le sable bouge. pas pour la navigation", SeaSurf.floorCredit(s.copy(credit = null, licence = null)))
    // On rock, no sand to move; without its years, a past survey.
    assertTrue(SeaSurf.floorCredit(s, "rock")!!.startsWith("Levé de 2020-2022. Shom"))
    assertTrue(SeaSurf.floorCredit(s.copy(survey = null))!!.startsWith("Levé passé$nb: le sable bouge. Shom"))
    assertNull(SeaSurf.floorCredit(s.copy(credit = " ", licence = null, notForNavigation = false)))
    assertNull(SeaSurf.floorCredit(null))
    // Without Vigie's working out (`derived`), no line on a bar; with it and no bar, « non repérée ».
    val noDerived = SeaSurf.page(beach.copy(seabed = s.copy(derived = SeabedDerived(given = false))), now, now, offset)
    assertFalse(noDerived.indicators.toString(), noDerived.indicators.any { it.first == "Barre de sable" })
    val noBar = SeaSurf.page(beach.copy(seabed = s.copy(derived = s.derived.copy(barAmplitudeM = null, barCrestM = null))), now, now, offset)
    assertEquals("non repérée", noBar.indicators.first { it.first == "Barre de sable" }.second)
  }

  @Test
  fun `the swell that breaks is the swell, else the waves, else none`() {
    val waves = SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(swellM = null, waveM = 2.0) }), now, now, offset)
    assertEquals(2.0, waves.cut!!.hs!!, 0.0)
    val neither = SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(swellM = null, waveM = null) }), now, now, offset)
    assertNull(neither.cut!!.hs)
    assertNull(neither.cut.breaking)
    assertEquals("Hauteur de la houle inconnue : pas de déferlement estimé.", neither.cutWords)
  }

  @Test
  fun `the Wind tab, its tiles, its keys, its table in km per hour or knots`() {
    val p = SeaWind.page(beach, now, knots = false)
    assertEquals(listOf("Vent", "Rafales", "Écart des rafales", "Mer du vent"), p.tiles.map { t -> t.key.joinToString("") { it.text } })
    assertEquals(listOf("36${nb}km/h", "79${nb}km/h", "43${nb}km/h", "4${nb}m"), p.tiles.map { it.value })
    // Each speed in the colour of its step; the gusts were orange whatever they were.
    assertEquals(listOf("wind2", "wind6", "text", "text"), p.tiles.map { it.tone })
    val light = SeaWind.page(beach.copy(hours = beach.hours.map { it.copy(windKmh = 8.0, gustKmh = 15.0) }), now, knots = false)
    assertEquals(listOf("text", "text"), light.tiles.take(2).map { it.tone })
    assertEquals(listOf("Vent de NO · 298°", "Houle de NO · 300°", "La plage regarde vers NO · 296°"), p.keys.map { it.text })
    val t = SeaWind.table(beach, hours, 0, w, offset, now, knots = false)!!
    assertEquals(listOf("Direction" to "°", "Vent" to "km/h", "Rafales" to "km/h", "Vagues" to "m", "Marée" to "m"), t.rows)
    assertEquals(4, t.columns.size)
    assertEquals(listOf("298", "36", "79", "7,6"), t.columns[0].cells.take(4).map { it!!.text })
    val kn = SeaWind.page(beach, now, knots = true)
    val inKnots = SeaWind.table(beach, hours, 0, w, offset, now, knots = true)!!
    assertEquals("20${nb}nd", kn.tiles[0].value)
    assertEquals("nd", inKnots.rows[1].second)
    assertEquals("20", inKnots.columns[0].cells[1]!!.text)
    // The colour of a speed is the one of its km/h, whatever the unit.
    assertEquals(p.tiles.map { it.tone }, kn.tiles.map { it.tone })
    assertEquals(36.2, inKnots.columns[0].cells[1]!!.v!!, 0.0)
  }

  @Test
  fun `the Vent tab says the gusts of the weather where the sea has the wind without them, but no spread between two sources`() {
    val b = beach.copy(hours = beach.hours.map { it.copy(gustKmh = null) })
    val p = SeaWind.page(b, now, knots = false)
    assertEquals(listOf("Vent" to "36${nb}km/h", "Rafales" to "90${nb}km/h"), p.tiles.take(2).map { t -> t.key.joinToString("") { it.text } to t.value })
    assertFalse(p.tiles.any { t -> t.key.any { "Écart" in it.text } })
    val hs = SeaBoard.ribbonHours(b, now)
    val t = SeaWind.table(b, hs, 0, 355f, offset, now, knots = false)!!
    assertEquals("90", t.columns.first().cells[t.rows.indexOfFirst { it.first == "Rafales" }]!!.text)
    // neither the sea nor the weather: no gust, and no row for it
    val none = b.copy(weather = null)
    assertFalse(SeaWind.page(none, now, knots = false).tiles.any { x -> x.key.any { it.text == "Rafales" } })
    assertFalse(SeaWind.table(none, hs, 0, 355f, offset, now, knots = false)!!.rows.any { it.first == "Rafales" })
    // no wind at all from the sea, then no forecast of the sea: never a gust alone, the wind of the weather with it, as the sentence and the Plage tab
    val calm = b.copy(hours = b.hours.map { it.copy(windKmh = null) })
    for (x in listOf(calm, b.copy(hours = emptyList())))
      assertEquals(listOf("Vent" to "49${nb}km/h", "Rafales" to "90${nb}km/h"), SeaWind.page(x, now, knots = false).tiles.take(2).map { t -> t.key.joinToString("") { it.text } to t.value })
    val c = SeaWind.table(calm, hs, 0, 355f, offset, now, knots = false)!!
    assertEquals(listOf("49", "90"), listOf("Vent", "Rafales").map { name -> c.columns.first().cells[c.rows.indexOfFirst { it.first == name }]!!.text })
    assertFalse(SeaWind.page(calm, now, knots = false).tiles.any { t -> t.key.any { "Écart" in it.text } })
    assertTrue(SeaWind.page(b.copy(hours = emptyList(), weather = null), now, knots = false).tiles.isEmpty())
  }

  @Test
  fun `the tables of the Plage and Vent tabs give the same figures at the same hour, the tide with them`() {
    // The hour's own tide is off by a metre: only the high and low waters are read, on both tabs and in the tile of Surf.
    val b = beach.copy(hours = beach.hours.map { it.copy(tideM = it.tideM?.plus(1.0)) })
    var compared = 0
    for (i in hours.indices step 3) {
      val wind = SeaWind.table(b, hours, i, w, offset, now, knots = false)!!
      val plage = SeaScene.table(b, hours, i, w, offset, now)!!
      fun read(t: SeaScene.Table, row: String, index: Int) = t.columns.firstOrNull { it.index == index }?.let { c -> c.cells[t.rows.indexOfFirst { it.first == row }]?.text }
      for (c in wind.columns.map { it.index }.intersect(plage.columns.map { it.index }.toSet())) for (row in listOf("Vent", "Rafales", "Vagues", "Marée")) {
        assertEquals("$row $c", read(plage, row, c), read(wind, row, c))
        compared++
      }
      val at = SeaBoard.ribbonTime(hours, i, now)
      val tide = SeaScene.tideAt(b, at)!!
      assertEquals(Units.seaFigure(tide, 2), read(wind, "Marée", i))
      assertEquals((if (tide > 0) "+" else "") + Units.tide(tide), SeaSurf.page(b, at, now, offset).tiles.first { x -> x.key.any { it.text == "Marée" } }.value)
    }
    assertTrue("$compared", compared > 200)
  }

  @Test
  fun `in English`() {
    LangRes.english()
    try {
      val p = SeaSurf.page(beach, now, now, offset)
      assertEquals(listOf("The beach faces NW · 296°", "Swell from NW", "Wind from NW"), p.keys.map { it.text })
      assertEquals(listOf("Not advised", "Swell head-on · 4°", "Wind onshore"), p.chips.map { c -> c.parts.joinToString("") { it.text } })
      assertEquals(listOf("Beach", "Surf", "Wind"), SeaSurf.tabs().map { it.second })
      assertEquals("20${nb}kn", SeaWind.page(beach, now, knots = true).tiles[0].value)
      assertEquals("Survey of 2020-2022: the sand moves. Shom - IGN, 2025. https://doi.org/10.17183/LITTO3D_NAQ_2020_2022 · Licence Ouverte 2.0 (Etalab, April 2017) · not for navigation", p.floorCredit)
      assertEquals("The waves break farther out than the floor measured, more than 400${nb}m from the edge.", p.cutWords)
      assertEquals("The waves break about 125${nb}m from the edge, in 1.3${nb}m of water.", SeaSurf.page(swell(beach, 1.0), now, now, offset).cutWords)
      assertTrue(p.note, p.note.startsWith("The sea floor is that of a survey of 2020-2022:"))
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `no dash stands for a value the API did not give, on either tab`() {
    val dashes = listOf("–", "—")
    val thin = beach.copy(hours = beach.hours.mapIndexed { i, h -> if (i % 2 == 0) h.copy(swellM = null, swellPeriodS = null, windKmh = null, gustKmh = null, tideM = null, points = null, swellFromDeg = null) else h })
    for (b in listOf(beach, thin, beach.copy(seabed = null), holed(200 to 270), swell(holed(60 to 130, 460 to 505), 1.0))) {
      for (i in hours.indices step 5) {
        val at = SeaBoard.ribbonTime(hours, i, now)
        val s = SeaSurf.page(b, at, now, offset)
        val wd = SeaWind.page(b, at, false)
        val table = SeaWind.table(b, hours, i, w, offset, now, false)
        val texts =
          s.keys.map { it.text } + s.chips.flatMap { c -> c.parts.map { it.text } } + s.tiles.flatMap { t -> listOf(t.value) + (t.key + t.detail).map { it.text } } +
            s.profiles.map { it.label } + listOfNotNull(s.cutWords, s.floorCredit, s.surveyYears, s.note) + s.indicators.flatMap { listOf(it.first, it.second) } + listOfNotNull(s.best) +
            s.days.flatMap { listOfNotNull(it.name, it.swell, it.best) } +
            s.cut?.let { c -> listOf(false, true).map { SeaSurf.Section(c, w, it) }.flatMap { d -> listOf(SeaSurf.simpleWords(d), SeaSurf.detailWords(d)) + d.depths.map { it.text } + d.axis.map { it.text } } }.orEmpty() +
            wd.tiles.flatMap { t -> listOf(t.value) + (t.key + t.detail).map { it.text } } + wd.keys.map { it.text } +
            table?.columns.orEmpty().flatMap { c -> c.cells.filterNotNull().map { it.text } }
        texts.forEach { x -> assertTrue("« $x »", dashes.none { x.contains(it) }) }
      }
    }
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
  fun `the words and figures of both tabs read at 4,5 to 1 in the five themes`() {
    for ((name, palette) in themes) {
      VigieColors.palette = palette
      val pal = BoardPalette.current
      for (tone in listOf("text", "t2", "t3", "green", "yellow", "red", "orange", "wind", "rain", "accent") + (1..6).map { "wind$it" }) {
        val c = pal.grounds.minOf { TempScale.contrast(tileInk(pal, tone), it) }
        assertTrue("$name $tone: ${"%.2f".format(c)}", c >= 4.5)
      }
      // The words over the drawings of the section, on their halo.
      val halo = pal.grounds.first()
      for (ink in listOf(pal.text, pal.orange)) assertTrue(name, TempScale.contrast(TempScale.readableOn(ink, listOf(halo)), halo) >= 4.5)
      // The arrows of the round and their keys stand out on the card (3 to 1, as a drawing).
      for (tone in listOf("rain", "night", "wind")) assertTrue("$name $tone", pal.grounds.minOf { TempScale.contrast(partInk(pal, tone), it) } >= 3)
      for (sand in listOf(SAND, SAND_JOINED)) assertTrue(name, TempScale.contrast(SAND_INK, sand) >= 4.5)
      assertTrue(name, pal.grounds.minOf { TempScale.contrast(pal.t2, it) } >= 4.5)
      // The choice made in green on its veil, over the cards, the sheets and the bars of the map.
      val veil = pal.accent.copy(alpha = CHOSEN_VEIL)
      for (g in pal.grounds + palette.sheet + TempScale.over(palette.bar, palette.skyTop) + TempScale.over(palette.bar, palette.skyBottom)) {
        val chosen = TempScale.contrast(pal.chosenInk, TempScale.over(veil, g))
        assertTrue("$name chosen: ${"%.2f".format(chosen)}", chosen >= 4.5)
      }
    }
  }
}

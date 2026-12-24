package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.Seabed
import fr.auxfilsdesidees.vigie.data.SeabedDerived
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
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
    val gap = s.copy(profiles = s.profiles.map { p -> p.mapIndexed { j, z -> if (j == 20) null else z } })
    assertNull(SeaSurf.floorOf(gap)!!.z(0))
    assertNull(SeaSurf.floorOf(null))
    assertNull(SeaSurf.floorOf(Seabed(-100, 5, listOf(0), listOf(listOf(1, 2, 3)), SeabedDerived(), null, null)))
  }

  @Test
  fun `the water stands, the dune ends and the waves break where the card says`() {
    val f = SeaSurf.floorOf(beach.seabed)!!
    val tide = SeaScene.tideAt(beach, now)!!
    assertEquals(-1.1838, tide, 1e-4)
    assertEquals(39, SeaSurf.duneFoot(f))
    assertEquals(95, SeaSurf.waterlineAt(f, tide, 39))
    assertEquals(220, SeaSurf.breakAt(f, tide, 1.0))
    assertEquals(240, SeaSurf.breakAt(f, tide, 1.5))
    assertEquals(255, SeaSurf.breakAt(f, tide, 2.0))
    // A swell of 6.26 m finds too little depth on the 500 m of the profile: it breaks farther out.
    assertNull(SeaSurf.breakAt(f, tide, 6.26))
    // At the high water of 0 h 30 (1.18 m), a swell of 1.5 m breaks closer in.
    assertEquals(90, SeaSurf.breakAt(f, 1.18, 1.5))
    assertEquals(SeaSurf.Bar(0.5, 180, 3), SeaSurf.barOf(f.derived))
    assertNull(SeaSurf.barOf(SeabedDerived(barAmplitudeM = 0.2, barCrestM = 100)))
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
    // The gust written small on the same scale, the words around in the ink of the line; without one, the side of the wind alone.
    assertEquals(listOf(null, "wind6", null), p.tiles[1].detail.map { it.tone })
    val still = SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(gustKmh = null) }), now, now, offset)
    assertEquals(listOf("de mer"), still.tiles[1].detail.map { it.text })
    assertTrue(p.tiles[2].detail.joinToString("") { it.text }.startsWith("montante · pleine mer 1${nb}h${nb}30"))
    assertEquals("levé 2020-2022", p.tiles[3].detail.joinToString("") { it.text })
    // The survey: its years as the API gives them, its credit whole with its licence, not for navigation, under the section.
    assertEquals("2020-2022", p.surveyYears)
    assertEquals("COUPE · LEVÉ 2020-2022", SeaSurf.cutLabel(p.surveyYears))
    assertEquals("Levé du fond$nb: Shom - IGN, 2025. https://doi.org/10.17183/LITTO3D_NAQ_2020_2022 · Licence Ouverte 2.0 (Etalab, April 2017) · pas pour la navigation", p.floorCredit)
    assertTrue(p.note, p.note.startsWith("Le fond est celui d’un levé de 2020-2022 : une barre de sable bouge"))
    assertTrue(p.note, p.note.endsWith("Le déferlement est une estimation, la note est calculée par Vigie : ni l’un ni l’autre ne remplacent les consignes de sécurité."))
    // The credit at the foot of the Surf tab names the survey's providers, that of the other tabs does not.
    assertTrue(SeaBoard.credits(beach, floor = true)!!, "IGN" in SeaBoard.credits(beach, floor = true)!!)
    assertFalse(SeaBoard.credits(beach)!!, "IGN" in SeaBoard.credits(beach)!!)
    // The floor: five profiles to choose from, the one in front drawn; the swell too big to break on it.
    assertEquals(listOf("-150${nb}m", "-75${nb}m", "0${nb}m", "+75${nb}m", "+150${nb}m"), p.profiles.map { it.label })
    assertEquals(listOf(false, false, true, false, false), p.profiles.map { it.on })
    val cut = p.cut!!
    assertNull(cut.breakM)
    assertEquals(95, cut.shoreM)
    assertEquals(6.26, cut.hs, 0.0)
    assertEquals(SeaSurf.breaksNone(), p.cutWords)
    assertEquals(
      listOf("Pente du haut de plage" to "2,2${nb}%", "Trait de côte (0 m IGN69)" to "à 85${nb}m", "Barre de sable" to "0,5${nb}m, crête à 180${nb}m", "Profondeur à 300${nb}m" to "5${nb}m"),
      p.indicators,
    )
    // The frieze of the 72 hours and the three days.
    val fr = p.frieze!!
    assertEquals(72, fr.hours.size)
    assertTrue(fr.bestWords!!.startsWith("Meilleur : "))
    assertEquals("Dim", fr.dayStarts.first().second)
    assertEquals(3, p.days.size)
    assertEquals("Auj.", p.days[0].name)
    assertTrue(p.days[0].today)
  }

  @Test
  fun `a smaller swell breaks on the floor, a chosen profile is drawn, a beach without a survey says so`() {
    val small = beach.copy(hours = beach.hours.map { it.copy(swellM = 1.0) })
    val p = SeaSurf.page(small, now, now, offset)
    assertEquals(220, p.cut!!.breakM)
    assertEquals("La vague casse à environ 220${nb}m du spot, par 1,3${nb}m de fond (estimation).", p.cutWords)
    assertEquals("Déferle à ≈${nb}220${nb}m", SeaSurf.breaksAt(220))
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
    assertEquals("La note est calculée par Vigie : elle ne remplace pas les consignes de sécurité.", none.note)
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
    assertEquals("COUPE · LEVÉ 2016", SeaSurf.cutLabel(y2016.surveyYears))
    assertTrue(y2016.note, y2016.note.startsWith("Le fond est celui d’un levé de 2016 :"))
    // No year given: none written.
    val noYear = SeaSurf.page(beach.copy(seabed = s.copy(survey = null)), now, now, offset)
    assertNull(noYear.surveyYears)
    assertEquals("levé", noYear.tiles.last().detail.joinToString("") { it.text })
    assertEquals("COUPE", SeaSurf.cutLabel(null))
    assertFalse(noYear.note, noYear.note.contains("20"))
    // The credit as the API gives it: without a licence, none; « pas pour la navigation » only when the survey says so.
    assertEquals("Levé du fond$nb: Shom - IGN, 2025. https://doi.org/10.17183/LITTO3D_NAQ_2020_2022", SeaSurf.floorCredit(s.copy(licence = null, notForNavigation = false)))
    assertEquals("Levé du fond$nb: pas pour la navigation", SeaSurf.floorCredit(s.copy(credit = null, licence = null)))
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
    assertEquals(2.0, waves.cut!!.hs, 0.0)
    val neither = SeaSurf.page(beach.copy(hours = beach.hours.map { it.copy(swellM = null, waveM = null) }), now, now, offset)
    assertEquals(0.0, neither.cut!!.hs, 0.0)
    assertNull(neither.cut!!.breakM)
    assertEquals("Hauteur de la houle inconnue : pas de déferlement estimé.", neither.cutWords)
  }

  @Test
  fun `the Wind tab, its tiles, its keys, 24 hours around the hour chosen, its table in km per hour or knots`() {
    val p = SeaWind.page(beach, now, hours, 0, w, offset, knots = false)
    assertEquals(listOf("Vent", "Rafales", "Écart des rafales", "Mer du vent"), p.tiles.map { t -> t.key.joinToString("") { it.text } })
    assertEquals(listOf("36${nb}km/h", "79${nb}km/h", "43${nb}km/h", "4${nb}m"), p.tiles.map { it.value })
    // Each speed in the colour of its step; the gusts were orange whatever they were.
    assertEquals(listOf("wind2", "wind6", "text", "text"), p.tiles.map { it.tone })
    val light = SeaWind.page(beach.copy(hours = beach.hours.map { it.copy(windKmh = 8.0, gustKmh = 15.0) }), now, hours, 0, w, offset, knots = false)
    assertEquals(listOf("text", "text"), light.tiles.take(2).map { it.tone })
    assertEquals(listOf("Vent de NO · 298°", "Houle de NO · 300°", "La plage regarde vers NO · 296°"), p.keys.map { it.text })
    val c = p.chart!!
    assertEquals(24, c.hours.size)
    assertEquals(0, c.chosen)
    assertEquals(24, SeaWind.chart(beach, hours, 40, w, offset)!!.hours.size)
    assertEquals(12, SeaWind.chart(beach, hours, 40, w, offset)!!.chosen)
    assertEquals(23, SeaWind.chart(beach, hours, 71, w, offset)!!.chosen)
    assertEquals(5, c.labels.size)
    val t = p.table!!
    assertEquals(listOf("Direction" to "°", "Vent" to "km/h", "Rafales" to "km/h", "Vagues" to "m", "Marée" to "m"), t.rows)
    assertEquals(4, t.columns.size)
    assertEquals(listOf("298", "36", "79", "7,6"), t.columns[0].cells.take(4).map { it!!.text })
    val kn = SeaWind.page(beach, now, hours, 0, w, offset, knots = true)
    assertEquals("20${nb}nd", kn.tiles[0].value)
    assertEquals("nd", kn.table!!.rows[1].second)
    assertEquals("20", kn.table.columns[0].cells[1]!!.text)
    // The colour of a speed is the one of its km/h, whatever the unit.
    assertEquals(p.tiles.map { it.tone }, kn.tiles.map { it.tone })
    assertEquals(36.2, kn.table.columns[0].cells[1]!!.v!!, 0.0)
  }

  @Test
  fun `late in the evening the name of the day under way gives way to the next one under the 72 hours`() {
    val hours = (0 until 72).map { SeaSurf.FriezeHour(it * 3600L, 1.0, "t2", true, 0.5) }
    // 21 h: midnight three hours on, « Dim » would touch « Lun » (seen on the emulator); at 14 h, ten hours on, both fit.
    val late = SeaSurf.Frieze(hours, null, null, listOf(0 to "Dim", 3 to "Lun", 27 to "Mar", 51 to "Mer"))
    val early = SeaSurf.Frieze(hours, null, null, listOf(0 to "Dim", 10 to "Lun", 34 to "Mar", 58 to "Mer"))
    for (w in listOf(296f, 328f, 360f, 412f)) {
      assertEquals("$w", listOf("Lun", "Mar", "Mer"), SeaSurf.friezeDays(late, w).map { it.second })
      assertEquals("$w", listOf("Dim", "Lun", "Mar", "Mer"), SeaSurf.friezeDays(early, w).map { it.second })
    }
    // On a wide page the first day has room again three hours before midnight.
    assertEquals(listOf("Dim", "Lun", "Mar", "Mer"), SeaSurf.friezeDays(late, 900f).map { it.second })
  }

  @Test
  fun `in English`() {
    LangRes.english()
    try {
      val p = SeaSurf.page(beach, now, now, offset)
      assertEquals(listOf("The beach faces NW · 296°", "Swell from NW", "Wind from NW"), p.keys.map { it.text })
      assertEquals(listOf("Not advised", "Swell head-on · 4°", "Wind onshore"), p.chips.map { c -> c.parts.joinToString("") { it.text } })
      assertEquals(listOf("Beach", "Surf", "Wind"), SeaSurf.tabs().map { it.second })
      assertEquals("20${nb}kn", SeaWind.page(beach, now, hours, 0, w, offset, knots = true).tiles[0].value)
      assertEquals("Sea floor survey: Shom - IGN, 2025. https://doi.org/10.17183/LITTO3D_NAQ_2020_2022 · Licence Ouverte 2.0 (Etalab, April 2017) · not for navigation", p.floorCredit)
      assertEquals("SECTION · SURVEY 2020-2022", SeaSurf.cutLabel(p.surveyYears))
      assertTrue(p.note, p.note.startsWith("The sea floor is that of a survey of 2020-2022:"))
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `no dash stands for a value the API did not give, on either tab`() {
    val dashes = listOf("–", "—")
    val thin = beach.copy(hours = beach.hours.mapIndexed { i, h -> if (i % 2 == 0) h.copy(swellM = null, swellPeriodS = null, windKmh = null, gustKmh = null, tideM = null, points = null, swellFromDeg = null) else h })
    for (b in listOf(beach, thin, beach.copy(seabed = null))) {
      for (i in hours.indices step 5) {
        val at = SeaBoard.ribbonTime(hours, i, now)
        val s = SeaSurf.page(b, at, now, offset)
        val wd = SeaWind.page(b, at, hours, i, w, offset, false)
        val texts =
          s.keys.map { it.text } + s.chips.flatMap { c -> c.parts.map { it.text } } + s.tiles.flatMap { t -> listOf(t.value) + (t.key + t.detail).map { it.text } } +
            s.profiles.map { it.label } + listOfNotNull(s.cutWords, s.floorCredit, s.surveyYears, s.note) + s.indicators.flatMap { listOf(it.first, it.second) } + listOfNotNull(s.frieze?.bestWords) +
            s.days.flatMap { listOfNotNull(it.name, it.swell, it.best) } +
            wd.tiles.flatMap { t -> listOf(t.value) + (t.key + t.detail).map { it.text } } + wd.keys.map { it.text } +
            wd.table?.columns.orEmpty().flatMap { c -> c.cells.filterNotNull().map { it.text } }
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
      for (ink in listOf(pal.text, pal.t2)) assertTrue(name, TempScale.contrast(TempScale.readableOn(ink, listOf(halo)), halo) >= 4.5)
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

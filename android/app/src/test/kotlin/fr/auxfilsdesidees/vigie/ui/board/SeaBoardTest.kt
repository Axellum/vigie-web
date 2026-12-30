package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AlertTarget
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.SlotAlert
import fr.auxfilsdesidees.vigie.data.TideCoefficient
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.ui.SpotAlertLink
import fr.auxfilsdesidees.vigie.ui.SpotAsk
import fr.auxfilsdesidees.vigie.ui.slotBells
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Sea page says what the Home Assistant card says. The beach is the Plage des Corsaires read on Saturday 28/11/2026 at
 * 10 h 10 at the place (UTC+1, 9 h 10 UTC); the hour under way starts at 9 h UTC.
 */
class SeaBoardTest {
  private val nb = '\u00A0'
  private val t0 = 1795856400L // 28/11/2026 at 9 h UTC
  private val now = t0 + 600
  private val offset = 3600

  private fun fixture(name: String): String =
    requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val beach: Beach =
    BeachParser.beach(
      BeachParser.keep(
        fixture("beach_corsaires_surf.json"),
        fixture("beach_corsaires_activities.json"),
        fixture("beach_corsaires_point.json"),
        fixture("beach_corsaires_bathing.json"),
        now,
      )!!
    )!!

  private fun text(parts: List<SeaBoard.Part>) = parts.joinToString("") { it.text }

  @Test
  fun `the tabs keep what names the beach`() {
    assertEquals("Corsaires", SeaBoard.shortName("Plage des Corsaires"))
    assertEquals("Côte des Basques", SeaBoard.shortName("Plage de la Côte des Basques"))
    assertEquals("Anglet", SeaBoard.shortName("plage d’Anglet"))
    assertEquals("Grande Plage", SeaBoard.shortName("Grande Plage"))
    assertEquals("Plage", SeaBoard.shortName("Plage"))
    assertNull(SeaBoard.shortName(" "))
    assertEquals("Plage 2", SeaBoard.beachN(1))
  }

  @Test
  fun `the head says the tide, the next low water, the coefficient and the water`() {
    val h = SeaBoard.head(beach, "Plage des Corsaires", now, offset)
    assertEquals("La mer descend · basse mer 13${nb}h${nb}03 · coef. 85 (estimé)", h.line)
    assertEquals("16°", h.water)
    // A minute after the low water, in the same hour: the sea rises, and the next water is a high one.
    val low = beach.extremes.first { it.timeUtc > now }
    val turned = SeaBoard.head(beach, "Plage des Corsaires", low.timeUtc + 60, offset).line!!
    assertTrue(turned, turned.startsWith("La mer monte · pleine mer "))
  }

  @Test
  fun `the coefficient is that of the water said, not of the nearest one`() {
    // Hossegor on 28/12/2026 at 13 h 55: the high water of 8 h (94) is nearer than that of 20 h (84), which is the one said.
    val at = 1798462500L
    val turns = listOf(-21_300L to true, -1_200L to false, 21_900L to true, 42_960L to false).map { (d, high) -> TideExtreme(at + d, high, 0.0) }
    val b = beach.copy(extremes = turns, coefficients = listOf(TideCoefficient(at - 19_900, 94.0), TideCoefficient(at + 23_280, 84.0), TideCoefficient(at + 67_680, 73.0)))
    assertTrue(SeaBoard.head(b, "", at, offset).line!!.endsWith(" · coef. 84 (estimé)"))
    assertEquals("coef. 84 (estimé)", HomeTiles.tide(b, at, offset)!!.lines[1])
    // Before the low water: the tide that falls, from the high water of 8 h.
    assertTrue(SeaBoard.head(b, "", at - 3_600, offset).line!!.endsWith(" · coef. 94 (estimé)"))
    // The low water of the night falls from the high water of 20 h.
    assertTrue(SeaBoard.head(b, "", at + 42_000, offset).line!!.endsWith(" · coef. 84 (estimé)"))
    // The high water before a low one is no longer given: nothing, never the next tide's.
    assertNull(SeaBoard.coefficient(b.copy(coefficients = b.coefficients.drop(1)), turns[1]))
    assertNull(SeaBoard.coefficient(b.copy(coefficients = emptyList()), turns[1]))
    assertNull(SeaBoard.coefficient(b, null))
  }

  /** The high waters of Brest on 28 and 29/12/2026 and their coefficients, as the API gave them. */
  private val brest =
    listOf(1_798_351_680L to 102.0, 1_798_396_620L to 93.0, 1_798_440_900L to 94.0, 1_798_485_780L to 84.0, 1_798_530_180L to 84.0).map { (t, c) -> TideCoefficient(t, c) }

  /** The turns of the sea at four places then, each with the coefficient of its tide. */
  private val places =
    mapOf(
      "Hossegor" to
        listOf(Triple(1_798_394_940L, true, 93), Triple(1_798_416_060L, false, 93), Triple(1_798_439_220L, true, 94), Triple(1_798_461_420L, false, 94), Triple(1_798_484_400L, true, 84), Triple(1_798_505_460L, false, 84)),
      "Saint-Malo" to
        listOf(Triple(1_798_404_540L, true, 93), Triple(1_798_429_080L, false, 93), Triple(1_798_448_580L, true, 94), Triple(1_798_473_840L, false, 94), Triple(1_798_493_460L, true, 84), Triple(1_798_518_000L, false, 84)),
      "Le Havre" to
        listOf(Triple(1_798_398_720L, false, 102), Triple(1_798_420_740L, true, 93), Triple(1_798_443_180L, false, 93), Triple(1_798_459_560L, true, 94), Triple(1_798_487_940L, false, 94), Triple(1_798_509_960L, true, 84)),
      "Dunkerque" to
        listOf(Triple(1_798_405_680L, false, 102), Triple(1_798_425_180L, true, 93), Triple(1_798_450_320L, false, 93), Triple(1_798_470_060L, true, 94), Triple(1_798_494_720L, false, 94), Triple(1_798_514_400L, true, 84)),
    )

  @Test
  fun `the head has the coefficient of its tide from Hossegor to Dunkerque, before and after each low water and over midnight`() {
    val midnight = 1_798_498_800L // in France, between the two days
    places.forEach { (name, turns) ->
      val lows = turns.filter { !it.second }.map { it.first }
      var left = 0
      (lows.flatMap { listOf(it - 60, it + 60) } + listOf(midnight - 60, midnight + 60)).forEach { at ->
        val next = turns.firstOrNull { it.first > at } ?: return@forEach
        // The answer has the coefficients from 18 hours before its first hour; without vigie-api #631, from 6.
        fun line(hoursBack: Int): String {
          val from = at - at % 3600 - hoursBack * 3600L
          return SeaBoard.head(beach.copy(extremes = turns.map { TideExtreme(it.first, it.second, 0.0) }, coefficients = brest.filter { it.brestHighWaterUtc >= from }), "", at, offset).line!!
        }
        assertTrue("$name $at ${line(18)}", line(18).endsWith(" · coef. ${next.third} (estimé)"))
        assertTrue("$name $at ${line(6)}", line(6) == line(18) || "coef." !in line(6))
        if ("coef." !in line(6)) left++
      }
      assertEquals(name, name != "Hossegor", left > 0)
    }
  }

  @Test
  fun `the ribbon writes each coefficient under the high water of its tide`() {
    // At Dunkerque the high water comes eight hours after that of Brest, nearer the one before it.
    val turns = places.getValue("Dunkerque")
    val from = 1_798_416_000L
    val b =
      beach.copy(
        hours = beach.hours.mapIndexed { i, h -> h.copy(timeUtc = from + i * 3600L) },
        extremes = turns.map { TideExtreme(it.first, it.second, if (it.second) 2.5 else -2.5) },
        coefficients = brest,
      )
    val words = SeaBoard.ribbon(b, from, offset, 380f)!!.words
    val said = words.filter { it.text.startsWith("c.") }.sortedBy { it.x }.map { it.text }
    assertEquals(listOf("c.93", "c.94", "c.84"), said)
  }

  @Test
  fun `the state of the sea is the scale of the WMO, a bound taking the lower state`() {
    // World Meteorological Organization, code table 3700; the French names of Météo-France's marine guide (October 2022, page 33).
    val scale =
      listOf(
        Triple(0.1, "calme", "calm"),
        Triple(0.5, "belle", "smooth"),
        Triple(1.25, "peu agitée", "slight"),
        Triple(2.5, "agitée", "moderate"),
        Triple(4.0, "forte", "rough"),
        Triple(6.0, "très forte", "very rough"),
        Triple(9.0, "grosse", "high"),
        Triple(14.0, "très grosse", "very high"),
        Triple(14.1, "énorme", "phenomenal"),
      )
    assertEquals(scale.map { it.second }, scale.map { SeaBoard.seaState(it.first) })
    // Just above a bound, the next state.
    assertEquals(scale.drop(1).map { it.second }, scale.dropLast(1).map { SeaBoard.seaState(it.first + 0.01) })
    try {
      LangRes.english()
      assertEquals(scale.map { it.third }, scale.map { SeaBoard.seaState(it.first) })
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `six tiles, the words shorter level by level`() {
    val t = SeaBoard.tiles(beach, now, offset)
    assertEquals(listOf("Vagues · agitée", "Houle", "Vent de terre", "Baïnes", "Qualité de l’eau", "Surveillance"), t.map { text(it.key) })
    assertEquals("2,5${nb}m", t[0].value)
    assertEquals("14${nb}s · du nord-ouest", text(t[0].detail))
    assertEquals("11${nb}km/h", t[2].value)
    assertEquals("rafales 23 · d’est", text(t[2].detail))
    // 11 km/h, under the first step: the ink of the text; its gust of 23, the first.
    assertEquals("text", t[2].tone)
    assertEquals("wind1", t[2].detail[1].tone)
    assertEquals("green", t[2].key[1].tone)
    // The baïnes run from 3 hours before the low water of 13 h 03: under way, until 16 h 03.
    assertEquals("En cours", t[3].value)
    assertEquals("orange", t[3].tone)
    assertEquals("jusqu’à 16${nb}h${nb}03", text(t[3].detail))
    assertEquals("Excellente", t[4].value)
    assertEquals("green", t[4].tone)
    // Not « En saison », which said on 27 December that it was the season: the source gives neither its dates nor the day's.
    assertEquals("Saisonnière", t[5].value)
    assertEquals("pas forcément aujourd’hui", text(t[5].detail))

    val one = SeaBoard.tiles(beach, now, offset, level = 1)
    assertEquals("14${nb}s", text(one[0].detail))
    assertEquals("rafales 23", text(one[2].detail))
    val two = SeaBoard.tiles(beach, now, offset, level = 2)
    assertEquals(listOf("Vagues", "Houle", "Vent de terre", "Baïnes", "Qualité", "Surveillance"), two.map { text(it.key) })
  }

  @Test
  fun `the wind tile says where the wind blows from, along the coast too`() {
    // The API says `cross-shore` (with a hyphen): at 12 h UTC the wind blows along the coast, at 11 h UTC the next day from the sea.
    val along = SeaBoard.tiles(beach, t0 + 3 * 3600 + 600, offset)
    assertEquals("Vent le long de la côte", text(along[2].key))
    assertEquals("t2", along[2].key[1].tone)
    // The shortest tiles drop it, as the card does.
    assertEquals("Vent", text(SeaBoard.tiles(beach, t0 + 3 * 3600 + 600, offset, level = 2)[2].key))
    assertEquals("Vent de mer", text(SeaBoard.tiles(beach, t0 + 26 * 3600 + 600, offset)[2].key))
  }

  @Test
  fun `no baïnes on rock, and the sun fills the tiles left`() {
    val rock = beach.copy(spot = beach.spot.copy(bottom = "rock", lifeguarded = false), bathing = null)
    val t = SeaBoard.tiles(rock, now, offset)
    assertEquals(listOf("Vagues · agitée", "Houle", "Vent de terre", "Coucher du soleil"), t.map { text(it.key) })
    assertFalse(SeaBoard.onBaineCoast(rock))
    assertEquals("sun", t[3].tone)
  }

  @Test
  fun `each activity has its verdict, why and its 24 hours`() {
    val rows = SeaBoard.activities(beach, now, offset)
    assertEquals(listOf("Surf", "Kite / wing", "Bateau", "Pêche à pied"), rows.map { it.name })
    assertEquals(listOf("Bon", "Déconseillé", "Possible", "Déconseillé"), rows.map { it.word })
    assertEquals("au mieux jusqu’à 18${nb}h", rows[0].why)
    assertEquals("Vent : trop faible", rows[1].why)
    assertEquals("Vagues : modérées", rows[2].why)
    assertEquals("Basse mer : loin de la basse mer", rows[3].why)
    assertTrue(rows.all { it.strip.size == 24 })
    assertEquals("green", rows[0].strip[0])
    // The night has no verdict to show.
    assertNull(rows[0].strip[12])
    assertEquals(listOf("10${nb}h", "16${nb}h", "22${nb}h", "4${nb}h"), SeaBoard.ticks(now, offset))
  }

  @Test
  fun `each activity line rings for its slot at this spot`() {
    assertEquals(listOf("surf", "kite", "boat", "shore_fishing"), SeaBoard.activities(beach, now, offset).map { it.id })
    val here = AlertTarget(beach.spot.id, "Corsaires", 47.6, -3.1)
    val choices = Choices(emptyList(), 0, slots = listOf(SlotAlert(here, "surf"), SlotAlert(here, "kite", on = false)))
    val asked = mutableListOf<SpotAsk>()
    val bells = assertNotNullAndGet(slotBells(SpotAlertLink(choices) { asked += it }, beach, "Corsaires"))
    // Gold for the slot on; the one switched off rings grey.
    assertEquals(setOf("surf"), bells.followed)
    bells.onBell("boat")
    val ask = asked.single() as SpotAsk.Slot
    assertEquals("boat", ask.activity)
    assertEquals(beach.spot.id, ask.target.id)
    assertEquals("Corsaires", ask.target.name)
    assertEquals(beach.activities.filter { it.available }.map { it.id }, ask.offered)
    // Without the point of the spot, no bell: the server needs it.
    assertNull(slotBells(SpotAlertLink(choices) {}, beach.copy(spot = beach.spot.copy(lat = null)), "Corsaires"))
  }

  @Test
  fun `the reasons are the card's short words, an unknown code is never shown`() {
    assertEquals("Houle : forte", SeaBoard.reason("swell_height.big"))
    assertNull(SeaBoard.reason("swell_height.enormous"))
    assertNull(SeaBoard.reason(null))
  }

  @Test
  fun `the credits name who the values are from`() {
    val c = SeaBoard.credits(beach)!!
    assertTrue(c.startsWith("Données${nb}: "))
    listOf("Open-Meteo", "Copernicus", "EOT20", "OpenStreetMap", "GIP Littoral", "Shom", "ministère de la Santé (data.gouv.fr)").forEach { assertTrue(it, it in c) }
    assertTrue(c.endsWith(" · relayées par Vigie"))
    val fesBeach = beach.copy(forecastCredit = "${beach.forecastCredit} | The FES2022 Tide product was funded by CNES | REFMAR, SHOM")
    val fc = SeaBoard.credits(fesBeach)!!
    assertTrue("FES2022" in fc && "REFMAR" in fc)
  }

  @Test
  fun `the folded line of the foot names the first of the credits, which keep them all`() {
    val line = SeaBoard.providers(beach)!!
    assertTrue(line, line.startsWith("Données${nb}: ") && line.endsWith("…"))
    val named = line.removePrefix("Données${nb}: ").removeSuffix("…").split(", ")
    assertEquals(3, named.size)
    assertTrue(SeaBoard.credits(beach)!!.startsWith("Données${nb}: ${named.joinToString(", ")}, "))
    assertNull(SeaBoard.providers(beach.copy(forecastCredit = null, activitiesCredit = null, waterCredit = null, bathing = null)))
    LangRes.english()
    try {
      assertEquals("Data: ${named.joinToString(", ")}…", SeaBoard.providers(beach))
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `a direction in words is the card's eighth of the compass`() {
    assertEquals(0, SeaBoard.sector(10.0))
    assertEquals(1, SeaBoard.sector(22.5))
    assertEquals(7, SeaBoard.sector(308.0))
    assertEquals(0, SeaBoard.sector(-10.0))
  }

  private fun <T> assertNotNullAndGet(v: T?): T {
    assertNotNull(v)
    return v!!
  }

  // -------------------------------------------------------------------------- since 01/12/2026 (the card's #165 and #193)

  /** The Plage du Minou read on 01/12/2026 at 14 h 01 at the place (UTC+1): its forecast alone, trimmed to 6 hours. */
  private val minouNow = 1_796_130_069L
  private val minou: Beach = BeachParser.beach(BeachParser.keep(fixture("beach_minou_surf.json"), null, null, null, minouNow)!!)!!

  @Test
  fun `where the waves come from, its three parts on the round of the Surf tab`() {
    val p = SeaBoard.parts(minou, minouNow, offset)!!
    assertEquals("D’où viennent les vagues", p.title)
    assertEquals("à 14${nb}h", p.at)
    assertEquals(208.0, p.facingDeg!!, 0.0)
    assertEquals(listOf("Houle", "Autre houle", "Vagues du vent"), p.parts.map { it.name })
    assertEquals(listOf("d’ouest, une vague toutes les 9${nb}s", "du sud, toutes les 5${nb}s", "du sud-ouest, levées par le vent d’ici"), p.parts.map { it.words })
    assertEquals(listOf("rain", "night", "wind"), p.parts.map { it.tone })
    assertEquals(listOf("2,4${nb}m", "0,1${nb}m", "1,3${nb}m"), p.parts.map { it.value })
    // Each arrow comes from where its part comes, as those of the swell and of the wind on the round of the Surf tab.
    val h = SeaBoard.hourAt(minou, minouNow)!!
    assertEquals(listOf(h.swellFromDeg, h.secondarySwellFromDeg, h.windFromDeg), p.parts.map { it.arrow!!.fromDeg })
    assertEquals(264.0, p.parts[0].arrow!!.fromDeg, 0.5)
    // Side by side, from the circle to the middle, the wind's dashed; the higher the thicker, its head with it.
    assertEquals(listOf(0f, -15f, 15f), p.parts.map { it.arrow!!.aside })
    assertEquals(listOf(12f, 14.5f, 14.5f), p.parts.map { it.arrow!!.start })
    assertEquals(listOf(54f, 51f, 51f), p.parts.map { it.arrow!!.end })
    assertEquals(listOf(false, false, true), p.parts.map { it.arrow!!.dashed })
    val width = p.parts.map { it.arrow!!.width }
    assertEquals((1.6 + 1.6 * h.swellM!!).toFloat(), width[0], 0.01f)
    assertTrue(width.toString(), width[0] > width[2] && width[2] > width[1])
    // 2.76 m of waves: 5.1 m for one wave in about a thousand.
    assertEquals("Trait blanc : la plage. Flèche épaisse : vagues hautes. Une vague isolée peut atteindre 5,1${nb}m.", p.note(true))
    assertTrue(p.note(false).startsWith("Trait noir : la plage."))
    // In words alone, on the Surf tab: nothing of a drawing that is not there, the highest wave stays, and each part says where it comes from.
    for (white in listOf(true, false)) assertEquals("Une vague isolée peut atteindre 5,1${nb}m.", p.note(white, round = false))
    assertTrue(p.parts.all { x -> x.arrow == null || x.words.startsWith("d") })
  }

  @Test
  fun `a long swell is named, arrows stay apart in a high sea, no beach line without its facing`() {
    val h = SeaBoard.hourAt(minou, minouNow)!!
    fun with(x: fr.auxfilsdesidees.vigie.data.SeaHour) = SeaBoard.parts(minou.copy(hours = listOf(x)), minouNow, offset)!!
    val long = with(h.copy(secondarySwellM = 0.7, secondarySwellPeriodS = 16.0, secondarySwellFromDeg = 307.0)).parts[1]
    assertEquals("Houle longue", long.name)
    assertEquals("du nord-ouest, toutes les 16${nb}s, venue de loin", long.words)
    // The longer of the two is the first: the other one is not « the long one ».
    val first = with(h.copy(swellPeriodS = 16.0, secondarySwellPeriodS = 11.0))
    assertEquals(listOf("Houle", "Autre houle"), first.parts.take(2).map { it.name })
    assertTrue(first.parts[0].words.endsWith("toutes les 16${nb}s, venue de loin"))
    // Nothing known of it but its height: no arrow, and nothing said of the rest.
    val bare = with(h.copy(secondarySwellPeriodS = null, secondarySwellFromDeg = null, swellPeriodS = null)).parts
    assertEquals("", bare[1].words)
    assertNull(bare[1].arrow)
    assertEquals("d’ouest", bare[0].words)
    // The thickness stops growing before an arrow reaches its neighbour, 15 away.
    val high = with(h.copy(swellM = 9.0, secondarySwellM = 5.0, windWaveM = 6.0)).parts.map { it.arrow!!.width }
    assertEquals(listOf(6.5f, 5f, 5f), high)
    assertTrue(high[0] / 2 + high[1] / 2 < 15)
    assertFalse("plage" in SeaBoard.parts(minou.copy(spot = minou.spot.copy(facingDeg = null)), minouNow, offset)!!.note(true))
  }

  @Test
  fun `the waves and the swell open it, in the place of the rows of the activities`() {
    val t = SeaBoard.tiles(minou, minouNow, offset, 0, toParts = true)
    assertEquals(listOf(true, true, false), t.take(3).map { it.opens })
    assertEquals(listOf(SeaBoard.Part("Houle "), SeaBoard.Part("›", "accent", bold = true)), t[1].key)
    assertTrue(SeaBoard.tiles(minou, minouNow, offset).none { it.opens })
    // Four activities: the parts stand in for their four rows.
    assertEquals(136f, SeaBoard.partsHeight(beach), 0f)
    assertEquals(102f, SeaBoard.partsHeight(minou), 0f)
  }

  @Test
  fun `a part next to nothing has no arrow, and without the three heights there is no round`() {
    val calm = minou.copy(hours = minou.hours.map { it.copy(secondarySwellM = 0.05) })
    val p = SeaBoard.parts(calm, minouNow, offset)!!.parts[1]
    assertEquals("presque rien", p.words)
    assertEquals("", p.value) // « presque rien » says it, no dash in place of a figure
    assertNull(p.arrow)
    // The recordings of before (the Corsaires) have neither the secondary swell nor the wind sea: the tiles stay tiles.
    assertNull(SeaBoard.parts(beach, now, offset))
    assertNull(SeaBoard.parts(minou.copy(hours = minou.hours.map { it.copy(windWaveM = null) }), minouNow, offset))
  }
}

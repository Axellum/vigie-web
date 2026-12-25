package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.AlertTarget
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.SlotAlert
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
    assertEquals(listOf("Vagues · agitée", "Houle", "Vent de terre", "Baïnes", "Qualité de l’eau", "Plage surveillée"), t.map { text(it.key) })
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
  fun `what the sea is made of, its three parts on a rose`() {
    val p = SeaBoard.parts(minou, minouNow, offset, 355f, SeaBoard.partsHeight(minou))!!
    assertEquals("La mer à 14${nb}h", p.title)
    // In the height of three rows of activities (102 px): a rose of 37 px in a square of 102.
    assertEquals(102f, p.bodyH, 0f)
    assertEquals(37f, p.r, 0f)
    assertEquals(102f, p.s, 0f)
    assertEquals(listOf("N" to (51f to 9f), "E" to (97f to 55f), "S" to (51f to 101f), "O" to (5f to 55f)), p.letters.map { it.text to (it.x to it.y) })
    assertEquals(listOf("Houle principale", "Houle secondaire", "Mer du vent"), p.parts.map { it.name })
    assertEquals(listOf("période moyenne", "période courte", "clapot local"), p.parts.map { it.kind })
    assertEquals(listOf("rain", "night", "yellow"), p.parts.map { it.tone })
    assertEquals(listOf("2,4${nb}m", "0,1${nb}m", "1,3${nb}m"), p.parts.map { it.value })
    assertEquals(listOf("9${nb}s · de O", "5${nb}s · de S", "vent de SO"), p.parts.map { it.right })
    // Each line goes where its part goes (the swell from 264° towards 84°), as long as its height on a rose of 3 m.
    assertEquals(listOf(80.9f, 50.5f, 58.3f), p.parts.map { it.x })
    assertEquals(listOf(47.9f, 49.6f, 37.3f), p.parts.map { it.y })
    // On a phone the note holds on one line; 2.76 m of waves: 5.1 m for one wave in about a thousand.
    assertEquals("Mer du vent : sens du vent · vague max probable 5,1${nb}m", p.note)
    assertEquals("Météo-France", p.model)
  }

  @Test
  fun `the waves and the swell open it, a wide page has it whole`() {
    val t = SeaBoard.tiles(minou, minouNow, offset, 0, toParts = true)
    assertEquals(listOf(true, true, false), t.take(3).map { it.opens })
    assertEquals(listOf(SeaBoard.Part("Houle "), SeaBoard.Part("›", "accent", bold = true)), t[1].key)
    assertTrue(SeaBoard.tiles(minou, minouNow, offset).none { it.opens })
    // A wide page has no height to keep: the rose from the width, the note whole.
    val wide = SeaBoard.parts(minou, minouNow, offset, 403f)!!
    assertEquals(55f, wide.r, 0f)
    assertEquals("Longueur des traits = hauteur ; la mer du vent suit le vent. Vague max probable : 5,1${nb}m (une vague sur environ mille).", wide.note)
    // Four activities: the parts stand in for their four rows.
    assertEquals(136f, SeaBoard.partsHeight(beach), 0f)
  }

  @Test
  fun `a part next to nothing has no line, and without the three heights there is no rose`() {
    val calm = minou.copy(hours = minou.hours.map { it.copy(secondarySwellM = 0.05) })
    val p = SeaBoard.parts(calm, minouNow, offset, 355f, 102f)!!.parts[1]
    assertTrue(p.none)
    assertEquals("presque rien", p.kind)
    assertEquals("", p.value) // « presque rien » says it, no dash in place of a figure
    assertEquals("", p.right)
    assertNull(p.x)
    // The recordings of before (the Corsaires) have neither the secondary swell nor the wind sea: the tiles stay tiles.
    assertNull(SeaBoard.parts(beach, now, offset, 355f, 136f))
    assertNull(SeaBoard.parts(minou.copy(hours = minou.hours.map { it.copy(windWaveM = null) }), minouNow, offset, 355f, 102f))
  }
}

package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NBSP = '\u00A0'

/** The sentences at the head of the pages: what is known, and nothing else. */
class PageWordsTest {
  @Test
  fun `the sea says its state, its waves and its wind, and leaves out what is not known`() {
    assertEquals("Mer forte, vagues de 3,8${NBSP}m, vent de 28${NBSP}km/h.", PageWords.sea(3.78, 28.2))
    assertEquals("Vent de 12${NBSP}km/h.", PageWords.sea(null, 12.0))
    assertEquals("Mer belle, vagues de 0,3${NBSP}m.", PageWords.sea(0.3, null))
    assertNull(PageWords.sea(null, null))
  }

  @Test
  fun `the wind of the sea follows the unit chosen`() {
    assertEquals("Vent de 20${NBSP}nd.", PageWords.sea(null, 36.2, knots = true))
  }

  private fun warning(level: String, onset: Long?) =
    Vigilance("w-$level-$onset", "meteofrance", "Météo-France", level, "wind", null, null, false, null, onset, null, null, null, null, null, null, null)

  @Test
  fun `the warnings say what is in force and what is to come, never a level not given`() {
    val now = 1_000_000L
    val live = warning("ORANGE", now - 60)
    val open = warning("YELLOW", null)
    val soon = warning("ORANGE", now + 3600)
    assertEquals("1 vigilance en cours, niveau orange.", PageWords.warnings(listOf(live), "ORANGE", now))
    assertEquals("2 vigilances en cours, la plus haute orange.", PageWords.warnings(listOf(live, open), "ORANGE", now))
    assertEquals("1 vigilance à venir, niveau orange.", PageWords.warnings(listOf(soon), "ORANGE", now))
    assertEquals("2 vigilances, dont 1 à venir, la plus haute orange.", PageWords.warnings(listOf(soon, open), "ORANGE", now))
    assertEquals("1 vigilance en cours.", PageWords.warnings(listOf(live), null, now))
    assertNull(PageWords.warnings(emptyList(), null, now))
    LangRes.english()
    try {
      assertEquals("2 warnings, 1 of them to come, the highest orange.", PageWords.warnings(listOf(soon, open), "ORANGE", now))
      assertEquals("Rough sea, waves of 3.8${NBSP}m, wind of 28${NBSP}km/h.", PageWords.sea(3.78, 28.2))
      assertEquals("1 natural risk is on record here.", PageWords.risks(1, 0))
    } finally {
      LangRes.french()
    }
  }

  @Test
  fun `the next hours are said as the periods of the rain under them`() {
    val p = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())
    val now = p.serverUtc
    // The radar announces rain within the hour: the words of the rain tile. Without it, those of the first period.
    assertTrue(PageWords.nextHours(p, now)!!.startsWith(HomeBoard.rainTile(p, now)!!.head))
    val model = p.copy(rainSoon = null)
    val said = PageWords.nextHours(model, now)!!
    val first = DetailsBoard.chips(model, now, now + 12 * 3600)!!.chips.first()
    assertTrue("$said / $first", said.startsWith(first.what))
    // Hours only, from here: dry for twelve hours, then with a shower, gusts, an hour not given, few hours left, none.
    val start = now - Math.floorMod(now + p.utcOffsetS, 3600L)
    val dry = (0 until 14).map { HourWeather(start + it * 3600L, 12.0, 0.0, 20.0, 30.0, 270.0, 3, true) }
    fun said(hours: List<HourWeather>) = PageWords.nextHours(p.copy(shortTerm = null, rainSoon = null, hours = hours), now)
    fun hour(i: Int) = HomeBoard.hm(start + i * 3600L, p.utcOffsetS)
    fun with(i: Int, change: (HourWeather) -> HourWeather) = dry.mapIndexed { k, h -> if (k == i) change(h) else h }
    assertEquals("Sec ces 12 prochaines heures.", said(dry))
    assertEquals("Sec jusqu'à ${hour(3)}.", said(with(3) { it.copy(rainMm = 0.4) }))
    assertEquals("Sec ces 12 prochaines heures, rafales fortes vers ${hour(5)}.", said(with(5) { it.copy(gustKmh = 62.0) }))
    assertEquals("Sec ces 12 prochaines heures, rafales fortes de ${hour(1)} à ${hour(12)}.", said(dry.mapIndexed { k, h -> if (k in 1..11) h.copy(gustKmh = 72.0) else h }))
    // Never dry until where the data ends: an hour not given, few hours left.
    assertNull(said(with(6) { it.copy(rainMm = null) }))
    assertNull(said(dry.take(4)))
    assertNull(said(with(0) { it.copy(rainMm = null) }))
    assertNull(said(emptyList()))
  }

  @Test
  fun `the risks are counted, one or several, of one kind or of two`() {
    assertEquals("5 risques naturels et 1 technologique sont recensés ici.", PageWords.risks(5, 1))
    assertEquals("1 risque naturel est recensé ici.", PageWords.risks(1, 0))
    assertEquals("2 risques technologiques sont recensés ici.", PageWords.risks(0, 2))
    assertNull(PageWords.risks(0, 0))
  }

  @Test
  fun `a day is written the same in every strip`() {
    // 2026-12-23, a Wednesday.
    assertEquals("Mer 23", Words.dayAndDate(20_810))
  }
}

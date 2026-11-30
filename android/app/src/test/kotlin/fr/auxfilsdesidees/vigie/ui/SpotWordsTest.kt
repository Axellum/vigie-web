package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import org.junit.Assert.assertEquals
import org.junit.Test

/** The words of the alerts on a spot or a ski area (sketches E and F), as « Mes alertes » and the sheets show them. */
class SpotWordsTest {
  private val nb = ' '

  // 2026-11-30 18:00 UTC, 19:00 in Paris; the phone's offset in winter.
  private val now = 1_796_061_600L
  private val paris = 3600

  private fun rule(state: String, readUtc: Long?) =
    RuleSeen("activity_slot", "Hossegor", 43.66, -1.44, 15, state, now, readUtc, null, target = "hossegor", activity = "surf")

  @Test
  fun `the title, the rule and the rounds of a slot`() {
    assertEquals("Créneau surf · Hossegor", SpotWords.slotTitle("surf", "Hossegor"))
    assertEquals("Créneau pêche à pied · Hossegor", SpotWords.slotTitle("shore_fishing", "Hossegor"))
    assertEquals("« bon » 2${nb}h de jour · la veille à 19${nb}h et le matin à 7${nb}h", SpotWords.slotRule(evening = true, morning = true))
    assertEquals("le matin à 7${nb}h", SpotWords.rounds(evening = false, morning = true))
    assertEquals("la veille à 19${nb}h", SpotWords.rounds(evening = true, morning = false))
  }

  @Test
  fun `the snow says its threshold and the height of the top`() {
    assertEquals("Neige fraîche · Cauterets", SpotWords.snowTitle("Cauterets"))
    assertEquals("15${nb}cm ou plus en 48${nb}h, en haut", SpotWords.snowRule(15))
    assertEquals(true, SpotWords.snowSummary(20, "Cauterets", 2420).contains("en haut de Cauterets (2${nb}420${nb}m)"))
    assertEquals(false, SpotWords.snowSummary(20, "Cauterets", null).contains("m)"))
  }

  @Test
  fun `the state of an alert as the server sees it`() {
    assertEquals(RainWords.State("Coupée", RainWords.Kind.Off), SpotWords.state(false, snow = false, null, now, paris))
    assertEquals(RainWords.Kind.Waiting, SpotWords.state(true, snow = false, null, now, paris).kind)
    assertEquals("Active · prévision lue à 18${nb}h${nb}55", SpotWords.state(true, snow = false, rule("on", now - 300), now, paris).text)
    assertEquals("En pause : neige non lue depuis 3${nb}h", SpotWords.state(true, snow = true, rule("paused", now - 3 * 3600), now, paris).text)
    assertEquals("Vigie ne juge pas cette activité ici", SpotWords.state(true, snow = false, rule("outside", null), now, paris).text)
  }

  @Test
  fun `what they told, with the day of a slot told the evening before`() {
    // Told at 19:00 on Monday for Tuesday 08:00 to 11:00.
    val slot = AlertTold("activity_slot", "Hossegor", now + 13 * 3600, now, "sent", "Open-Meteo", now - 300, activity = "surf", endUtc = now + 16 * 3600)
    assertEquals("surf bon mar. de 8${nb}h à 11${nb}h · envoyé", SpotWords.toldWhat(slot, paris))
    val snow = AlertTold("fresh_snow", "Cauterets", now + 3600, now, "quiet", "meteofrance", now - 300, amount = 22.4)
    assertEquals("22${nb}cm de neige en 48${nb}h · nuit calme, pas envoyée", SpotWords.toldWhat(snow, paris))
  }
}

package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of the alert of the aurora visible (sketch I2): the sheet, the line of « Mes alertes » and what it told. */
class AuroraWordsTest {
  private val nb = ' '
  // 30/11/2026 at 18:35 in Paris (UTC+1).
  private val now = 1_796_060_100L
  private val off = 3600

  private fun rule(state: String, readUtc: Long? = null) =
    RuleSeen(Bells.AURORA_VISIBLE, "Brest", 48.39, -4.49, 15, state, now, readUtc, null, auroraLevel = "possible", night = false)

  @Test
  fun `the summary says the level, the clouds, the hours it is checked and the pause`() {
    val day = AuroraWords.summary(AuroraAlert.POSSIBLE, night = false, place = "Brest")
    assertTrue(day.startsWith("Je vous préviens une fois par nuit si Vigie estime des aurores possibles cette nuit à Brest : chance de 20${nb}% ou plus"))
    assertTrue(day.contains("nuages compris quand ils sont prévus"))
    assertTrue(day.contains("Vérifié tous les quarts d'heure, de 7${nb}h à 22${nb}h."))
    assertTrue(day.contains("6 alertes au plus par jour."))
    assertTrue(day.endsWith("l'alerte se met en pause et le dit."))
    val night = AuroraWords.summary(AuroraAlert.LIKELY, night = true, place = "Brest")
    assertTrue(night.contains("des aurores probables cette nuit à Brest : chance de 50${nb}% ou plus"))
    assertTrue(night.contains("jour et nuit, même de 22${nb}h à 7${nb}h"))
  }

  @Test
  fun `the line and the chips say the level, its floor and the night`() {
    assertEquals("Aurores · Brest", AuroraWords.title("Brest"))
    assertEquals("Aurores à Brest", AuroraWords.sheetTitle("Brest"))
    assertEquals("possibles (20${nb}% et plus) · une fois par nuit", AuroraWords.rule(AuroraAlert()))
    assertEquals("probables (50${nb}% et plus) · une fois par nuit · la nuit aussi", AuroraWords.rule(AuroraAlert(AuroraAlert.LIKELY, night = true)))
    assertEquals("Aurores possibles · 20${nb}% et plus", AuroraWords.chip(AuroraAlert.POSSIBLE))
    assertEquals("Probables · 50${nb}% et plus", AuroraWords.chip(AuroraAlert.LIKELY))
    assertFalse(AuroraWords.privacy("Brest").contains("France"))
  }

  @Test
  fun `the state says when the estimate was made, or since when there is none`() {
    assertEquals("Coupée", AuroraWords.state(false, rule("on", now - 300), now, off).text)
    assertEquals("Pas encore transmise au serveur de Vigie", AuroraWords.state(true, null, now, off).text)
    // Generated at 18:30 in Paris.
    assertEquals("Active · estimation de 18${nb}h${nb}30", AuroraWords.state(true, rule("on", now - 300), now, off).text)
    assertEquals("En pause : pas d'estimation depuis 2${nb}h", AuroraWords.state(true, rule("paused", now - 7300), now, off).text)
    assertEquals("En attente : première estimation dans 15${nb}min au plus", AuroraWords.state(true, rule("waiting"), now, off).text)
  }

  @Test
  fun `what it told gives the chance and the best hours`() {
    // The best hours from 00:00 to 01:00 in Paris, 32 %.
    val e = AlertTold(Bells.AURORA_VISIBLE, "Brest", 1_796_079_600L, now, "sent", "noaa_swpc", now - 300, endUtc = 1_796_083_200L, amount = 32.0)
    assertEquals("aurores, 32${nb}% de 0${nb}h${nb}00 à 1${nb}h${nb}00 · envoyée", AuroraWords.toldWhat(e, off))
    assertEquals("aurores dès 0${nb}h${nb}00 · nuit calme, pas envoyée", AuroraWords.toldWhat(e.copy(outcome = "quiet", endUtc = null, amount = null), off))
  }
}

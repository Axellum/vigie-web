package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of the alerts of strong gusts and of hail: the sheet, the lines of « Mes alertes » and what they told. */
class GustWordsTest {
  private val nb = ' '
  // 30/11/2026 at 09:15 in Paris (UTC+1).
  private val now = 1_796_026_500L
  private val off = 3600

  private fun rule(state: String, readUtc: Long? = null) =
    RuleSeen(Bells.GUSTS_SOON, "Lorient", 47.75, -3.37, 15, state, now, readUtc, null, thresholdKmh = 70)

  @Test
  fun `the summary says what is told, when it is told again and the quiet night, for what is ticked`() {
    val both = GustWords.summary(70, true, "Lorient")!!
    assertTrue(both.startsWith("Je vous préviens une fois par épisode si AROME-PI prévoit à Lorient, dans les 6${nb}h, des rafales de plus de 70${nb}km/h ou de la grêle."))
    assertTrue(both.contains("redevenue calme (sous 60${nb}km/h, sans grêle) pendant 1${nb}h"))
    assertTrue(both.contains("Rien de 22${nb}h à 7${nb}h"))
    assertTrue(GustWords.summary(90, false, "Lorient")!!.contains("(sous 80${nb}km/h)"))
    assertTrue(GustWords.summary(null, true, "Lorient")!!.contains("de la grêle. Pas de nouvelle alerte avant que la prévision soit redevenue calme (sans grêle)"))
    assertNull(GustWords.summary(null, false, "Lorient"))
  }

  @Test
  fun `the lines and the chips say the threshold with its unit`() {
    assertEquals("Rafales · Lorient", GustWords.gustTitle("Lorient"))
    assertEquals("Grêle possible · Lorient", GustWords.hailTitle("Lorient"))
    assertEquals("Plus de 80${nb}km/h · dans les 6${nb}h", GustWords.gustRule(80))
    assertEquals("70${nb}km/h", GustWords.chip(70, chosen = true))
    assertEquals("90", GustWords.chip(90, chosen = false))
  }

  @Test
  fun `each state says what the server sees, never a forecast it did not read`() {
    assertEquals(RainWords.State("Coupée", RainWords.Kind.Off), GustWords.state(false, rule("on", now), now, off))
    assertEquals(RainWords.Kind.Waiting, GustWords.state(true, null, now, off).kind)
    assertEquals("Active · prévision lue à 9${nb}h${nb}10", GustWords.state(true, rule("on", now - 300), now, off).text)
    assertEquals("En pause : prévision non lue depuis 2${nb}h", GustWords.state(true, rule("paused", now - 7200), now, off).text)
    assertEquals(RainWords.Kind.Paused, GustWords.state(true, rule("outside"), now, off).kind)
    assertEquals("En attente : première lecture dans 5${nb}min au plus", GustWords.state(true, rule("waiting"), now, off).text)
  }

  @Test
  fun `what they told says the strongest gust or the hail, when, and whether it was sent`() {
    val gust = AlertTold(Bells.GUSTS_SOON, "Lorient", now + 6 * 3600, now, "sent", "AROME-PI", now - 300, amount = 86.4)
    assertEquals("rafales à 86${nb}km/h dès 15${nb}h${nb}15 · envoyée", GustWords.toldWhat(gust, off))
    assertEquals("rafales dès 15${nb}h${nb}15 · nuit calme, pas envoyée", GustWords.toldWhat(gust.copy(amount = null, outcome = "quiet"), off))
    val hail = gust.copy(kind = Bells.HAIL_SOON, amount = 9.0, outcome = "capped")
    assertEquals("grêle possible vers 15${nb}h${nb}15 · 6 déjà ce jour, pas envoyée", GustWords.toldWhat(hail, off))
  }
}

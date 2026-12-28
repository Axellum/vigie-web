package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.notify.AlertTold
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test

/** The words of « Mes alertes »: the state of each alert as the server sees it, and what they told. */
class RainWordsTest {
  private val nb = ' '
  // 30/11/2026 at 09:15 in Paris (UTC+1).
  private val now = 1_796_026_500L
  private val off = 3600

  private fun rule(state: String, readUtc: Long? = null) = RuleSeen("rain_soon", "Lorient", 47.75, -3.37, 15, state, now, readUtc, null)

  @Test
  fun `each state says what the server sees, never a rain it did not read`() {
    val on = RainAlert()
    assertEquals(RainWords.State("Coupée", RainWords.Kind.Off), RainWords.state(on.copy(on = false), rule("on", now), now, off))
    assertEquals(RainWords.Kind.Waiting, RainWords.state(on, null, now, off).kind)
    assertEquals("Active · pluie lue à 9${nb}h${nb}10", RainWords.state(on, rule("on", now - 300), now, off).text)
    assertEquals("En pause : pluie non lue depuis 20${nb}min", RainWords.state(on, rule("paused", now - 1200), now, off).text)
    assertEquals("En pause : pluie non lue", RainWords.state(on, rule("paused"), now, off).text)
    assertEquals("Hors zone : pas de prévision immédiate ici", RainWords.state(on, rule("outside"), now, off).text)
    assertEquals("En attente : première lecture dans 5${nb}min au plus", RainWords.state(on, rule("waiting"), now, off).text)
  }

  @Test
  fun `what they told says when, where the rain was and whether it was sent`() {
    val sent = AlertTold("rain_soon", "Lorient", now + 600, now, "sent", "meteofrance_piaf", now - 300)
    assertEquals("Auj. 9${nb}h${nb}15", RainWords.toldWhen(sent.toldUtc, now, off))
    assertEquals("pluie vers 9${nb}h${nb}25 · envoyée", RainWords.toldWhat(sent, off))
    assertEquals("Hier 22${nb}h${nb}40", RainWords.toldWhen(now - 10 * 3600 - 35 * 60, now, off))
    assertEquals("28${nb}nov. 16${nb}h${nb}05", RainWords.toldWhen(now - 41 * 3600 - 10 * 60, now, off))
    assertEquals("pluie vers 9${nb}h${nb}25 · nuit calme, pas envoyée", RainWords.toldWhat(sent.copy(outcome = "quiet"), off))
    assertEquals("pluie vers 9${nb}h${nb}25 · 6 déjà ce jour, pas envoyée", RainWords.toldWhat(sent.copy(outcome = "capped"), off))
  }

  @Test
  fun `the summary of a new alert names the place and the lead time`() {
    assertEquals(
      "Je vous préviens environ 15${nb}min avant la pluie à Lorient, une fois par averse. Pas pour une pluie faible (moins de 2${nb}mm/h). " +
        "Rien de 22${nb}h à 7${nb}h, 6 au plus par jour.",
      RainWords.summary(15, "Lorient"),
    )
    assertEquals("Prévenu · 10${nb}min", RainWords.told(10))
  }

  @Test
  fun `toldWhen keeps ASCII day digits under Arabic numeral locale`() {
    val previous = Locale.getDefault()
    try {
      Locale.setDefault(Locale.forLanguageTag("ar-EG-u-nu-arab"))
      assertEquals("28${nb}nov. 16${nb}h${nb}05", RainWords.toldWhen(now - 41 * 3600 - 10 * 60, now, off))
    } finally {
      Locale.setDefault(previous)
    }
  }
}

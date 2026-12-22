package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.PortNow
import fr.auxfilsdesidees.vigie.data.PortTide
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.TideView
import java.time.Instant
import java.util.TimeZone
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The words of the map of the tides, in French and in English, as the site's `tidePorts.test.ts` and `tidePins.test.ts`. */
class TideWordsTest {
  private val paris = TimeZone.getTimeZone("Europe/Paris")
  private val t = Instant.parse("2026-12-22T14:25:00Z").epochSecond
  private val high = TideExtreme(t, true, 3.0)

  private fun now(rising: Boolean = true, full: Double = 0.4, rangeM: Double = 6.25, nextHigh: TideExtreme? = high, slack: Boolean = false) =
    PortNow(high, rising, full, rangeM, nextHigh, slack)

  @After
  fun back() = LangRes.french()

  @Test
  fun `the label of a port says what the view asks`() {
    assertEquals("↑ haute à 15\u00a0h\u00a025", TideWords.pin(TideView.Now, now(), paris))
    assertEquals("↓ basse à 15\u00a0h\u00a025", TideWords.pin(TideView.Now, now(rising = false), paris))
    assertEquals("haute, étale", TideWords.pin(TideView.Now, now(full = 0.98, slack = true), paris))
    assertEquals("basse, étale", TideWords.pin(TideView.Now, now(full = 0.02, slack = true), paris))
    assertEquals("haute à 15\u00a0h\u00a025", TideWords.pin(TideView.When, now(), paris))
    assertEquals("6,3\u00a0m", TideWords.pin(TideView.Range, now(), paris))
    LangRes.english()
    assertEquals("↑ high at 15:25", TideWords.pin(TideView.Now, now(), paris))
    assertEquals("6.3\u00a0m", TideWords.pin(TideView.Range, now(), paris))
  }

  @Test
  fun `gives no hour where there is hardly any tide, and nothing at all outside the list`() {
    assertEquals("presque pas de marée", TideWords.pin(TideView.Now, now(rangeM = 0.2), paris))
    assertEquals("presque pas de marée", TideWords.pin(TideView.When, now(rangeM = 0.2), paris))
    assertNull(TideWords.pin(TideView.When, now(nextHigh = null), paris))
    assertNull(TideWords.pin(TideView.Now, null, paris))
  }

  @Test
  fun `says the state of a port in full on its sheet`() {
    assertEquals("marée montante, haute à 15\u00a0h\u00a025", TideWords.state(now(), paris))
    assertEquals("haute, étale", TideWords.state(now(full = 0.98, slack = true), paris))
    LangRes.english()
    assertEquals("falling tide, low at 15:25", TideWords.state(now(rising = false), paris))
  }

  @Test
  fun `writes the times and the heights as people say them`() {
    val eight = 8 * 3600L + 6 * 60
    assertEquals("8\u00a0h\u00a006", TideWords.lasting(eight))
    assertEquals("8\u00a0h\u00a000", TideWords.lasting(8 * 3600L - 20))
    assertEquals("15\u00a0h", TideWords.hour(t - 25 * 60, paris))
    // India is half an hour off the others: the hour alone would be wrong.
    assertEquals("19\u00a0h\u00a030", TideWords.hour(t - 25 * 60, TimeZone.getTimeZone("Asia/Kolkata")))
    assertEquals("8,0\u00a0m", TideWords.metres(8.0))
    assertEquals(listOf("+2,3\u00a0m", "−2,2\u00a0m", "0,0\u00a0m"), listOf(2.3, -2.22, -0.01).map(TideWords::level))
    assertEquals(listOf("+17\u00a0cm", "−4\u00a0cm", "0\u00a0cm"), listOf(17, -4, 0).map(TideWords::gap))
    assertEquals("mardi 22\u00a0déc.", TideWords.day(t, paris))
    val day = 86_400L
    assertEquals(listOf("aujourd’hui", "demain", "jeu.\u00a024"), (0..2).map { TideWords.dayOf(t + it * day, t, paris) })
    assertEquals("demain · 15\u00a0h\u00a025", TideWords.moment(t + day, t, paris))
    LangRes.english()
    assertEquals("8\u00a0h\u00a006\u00a0min", TideWords.lasting(eight))
    assertEquals("15:00", TideWords.hour(t - 25 * 60, paris))
    assertEquals("Thu\u00a024", TideWords.dayOf(t + 2 * day, t, paris))
  }

  private val t0 = 1_800_000_000L

  private fun tide(id: String, firstHigh: Double, rangeM: Double, lowFirst: Boolean = false): PortTide {
    fun at(h: Double) = t0 + (h * 3600).toLong()
    val waters = (0 until 12).map { i -> TideExtreme(at(firstHigh + i * 6.2), i % 2 == 0, if (i % 2 == 0) rangeM / 2 else -rangeM / 2) }
    return PortTide(id, if (lowFirst) listOf(TideExtreme(at(firstHigh - 6.2), false, -3.0)) + waters else waters)
  }

  private val ports = listOf(tide("brest", 0.0, 6.0), tide("le-havre", 5.9, 7.0, lowFirst = true), tide("dunkerque", 6.0, 5.0, lowFirst = true), tide("marseille", 0.0, 0.2))

  @Test
  fun `the sentence says where the sea is high and low, in the order of the ports that matter`() {
    assertEquals("La mer est *haute* à Brest, et au même moment *basse* à Dunkerque et au Havre.", TideWords.sentence(TideView.Now, t0 + 60, ports))
    assertEquals("La mer *descend* à Brest.", TideWords.sentence(TideView.Now, t0 + 11_160, ports.take(1)))
    // Two ports that say the same share their verb.
    assertEquals("La mer *monte* au Havre et à Dunkerque.", TideWords.sentence(TideView.Now, t0 + 11_160, ports.subList(1, 3)))
    assertEquals("La mer *descend* à Brest et *monte* à Dunkerque.", TideWords.sentence(TideView.Now, t0 + 11_160, ports.take(3)))
    // Marseille has hardly any tide: it is neither high nor low.
    assertTrue("dans le bleu" in TideWords.sentence(TideView.Now, t0 + 60, ports.takeLast(1)))
    LangRes.english()
    assertEquals("The sea is *high* at Brest.", TideWords.sentence(TideView.Now, t0 + 60, ports.take(1)))
  }

  @Test
  fun `the sentence says how long the wave travels and how far the water rises`() {
    assertTrue("6\u00a0h\u00a000 pour aller de Brest à Dunkerque" in TideWords.sentence(TideView.When, t0, ports))
    assertEquals("L’eau monte de *6,5\u00a0m* au Havre, et de *0,2\u00a0m* à Marseille, sous la même Lune.", TideWords.sentence(TideView.Range, t0 + 60, ports))
    LangRes.english()
    assertTrue("each line shows" in TideWords.sentence(TideView.When, t0, emptyList()))
    assertTrue("over ten metres" in TideWords.sentence(TideView.Range, t0, emptyList()))
    assertEquals("at Le Havre", TideWords.at("Le Havre"))
  }

  @Test
  fun `the sentence said without the ports holds on the two lines of the bar, in both languages`() {
    for (lang in listOf(LangRes::french, LangRes::english)) {
      lang()
      for (view in TideView.entries) {
        val said = TideWords.sentence(view, t0, emptyList()).replace("*", "")
        assertTrue("${said.length}: $said", said.length <= 85)
      }
    }
  }

  @Test
  fun `the words to stress come in pairs of stars, in both languages`() {
    for (lang in listOf(LangRes::french, LangRes::english)) {
      lang()
      for (view in TideView.entries) for (list in listOf(ports, emptyList(), ports.take(1), ports.takeLast(1))) for (h in 0..24) {
        val said = TideWords.sentence(view, t0 + h * 1800, list)
        assertEquals(said, 0, said.count { it == '*' } % 2)
      }
    }
  }

  @Test
  fun `explains the strength by the Moon and the Sun, with the delay of the coasts of France only`() {
    val full = Instant.parse("2026-12-24T01:30:00Z").epochSecond
    assertTrue("dans le même axe" in TideWords.why(full, delayed = true))
    val after = full + 224_640
    assertTrue("il y a deux jours" in TideWords.why(after, delayed = true))
    assertFalse("il y a deux jours" in TideWords.why(after, delayed = false))
    assertTrue(Regex("""\d{3}\u00a0000\u00a0km""").containsMatchIn(TideWords.why(full, true)))
    LangRes.english()
    assertTrue(Regex("""\d{3},000\u00a0km""").containsMatchIn(TideWords.why(full, true)))
  }
}

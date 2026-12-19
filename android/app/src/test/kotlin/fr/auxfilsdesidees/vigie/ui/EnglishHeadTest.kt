package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.Vigilances
import java.io.IOException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The head of the Accueil on a phone in English: the read time, the warning banner and « Here », in the words of the Home
 * Assistant card's English (`TEXT.en`, `PHENOMENON.en`). Same fixtures and times as [VigilTest] and [WordsTest]. The language
 * is the one of the app's strings ([LangRes]), English then French in each test: a test fails when the app tells one from the
 * other no more.
 */
class EnglishHeadTest {
  private val nb = '\u00A0'
  private val now = 1795373156L // 22/11/2026 19:45:56 in Paris
  private val off = 3600

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  private fun fixture(name: String): Vigilances =
    VigieParser.vigilances(requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText())

  private fun warning(level: String?, onset: Long?, end: Long?, phenomenon: String? = "wind", event: String? = null) =
    Vigilance("w-$level-$onset", "meteofrance", "Météo-France", level, phenomenon, event, null, false, null, onset, end, null, null, null, null, null, null)

  @Test
  fun `the read time is told with a 24-hour clock`() {
    val t = 1795353506L // 22/11/2026 14:18 in Lorient
    assertEquals("14:18", Words.clock(t, off))
    assertEquals("08:05", Words.clock(t - 6 * 3600 - 13 * 60, off))
    assertEquals("from 14:18", Words.readTime(t, t, off))
    assertEquals("from 13:33, 45${nb}min ago", Words.readTime(t - 45 * 60, t, off))
    assertEquals("from 08:18, 6${nb}h ago", Words.readTime(t - 6 * 3600, t, off))
    assertEquals("from yesterday 23:50", Words.readTime(t - (14 * 3600 + 28 * 60), t, off))
    assertEquals("from Fri 20 Nov, 14:18", Words.readTime(t - 2 * 86_400, t, off))
    assertEquals("4.2${nb}km", Words.km(4.2))
    LangRes.french()
    assertEquals("14${nb}h${nb}18", Words.clock(t, off))
    assertEquals("de 14${nb}h${nb}18", Words.readTime(t, t, off))
    assertEquals("4,2${nb}km", Words.km(4.2))
  }

  @Test
  fun `the banner says the card's English`() {
    val view = Vigil.view(fixture("vigilances_ajaccio.json"), now)
    assertEquals(listOf("Wind"), view.labels)
    assertEquals("Orange warning", Vigil.levelTitle(view.level))
    assertEquals("Warning", Vigil.levelTitle(null))
    assertEquals("until tomorrow 16:00", Vigil.until(view.until!!, now, off))
    assertEquals("until 22:30", Vigil.until(now + 2 * 3600 + 44 * 60 + 4, now, off))
    assertEquals("until Tue 24 Nov, 06:00", Vigil.until(1795496400L, now, off))
    assertEquals("From Tue 24 Nov 06:00 · no end time", Vigil.period(warning("YELLOW", 1795496400L, null), now, off))
    assertEquals("Waves and flooding", Vigil.label(warning("YELLOW", null, null, phenomenon = "coastal")))
    assertEquals("Snow and ice", Vigil.label(warning("YELLOW", null, null, phenomenon = "snow-ice")))
    assertEquals("Other", Vigil.label(warning("YELLOW", null, null, phenomenon = null)))
    assertEquals("yellow", Words.warningLevel("YELLOW"))
    LangRes.french()
    assertEquals(listOf("Vent"), Vigil.view(fixture("vigilances_ajaccio.json"), now).labels)
    assertEquals("Vigilance orange", Vigil.levelTitle(view.level))
  }

  @Test
  fun `the place that follows the phone is « Here »`() {
    val here = Place("Sainte-Anne", 14.44, -60.88, here = true)
    assertEquals("Here · Sainte-Anne", here.label)
    assertEquals("Here", here.copy(name = "").label)
    assertEquals("Sainte-Anne", here.copy(here = false).label)
    // The server keeps « Ici » for its bells whatever the phone's language.
    assertEquals("Ici", here.copy(name = "").sentName)
    assertEquals("Sainte-Anne", here.sentName)
    LangRes.french()
    assertEquals("Ici · Sainte-Anne", here.label)
    assertEquals("Ici", here.copy(name = "").label)
  }

  @Test
  fun `the Accueil says in English when the server did not answer`() {
    assertEquals("No answer from the Vigie server. Check the connection.", HomeViewModel.describe(IOException("down")))
    assertEquals("Unreadable answer from the Vigie server.", HomeViewModel.describe(IllegalStateException("bad")))
    LangRes.french()
    assertEquals("Pas de réponse du serveur de Vigie. Vérifiez la connexion.", HomeViewModel.describe(IOException("down")))
  }

  @Test
  fun `the rain alert pill speaks English`() {
    assertEquals("Alert on · 15${nb}min", RainWords.told(15))
    LangRes.french()
    assertEquals("Prévenu · 15${nb}min", RainWords.told(15))
  }
}

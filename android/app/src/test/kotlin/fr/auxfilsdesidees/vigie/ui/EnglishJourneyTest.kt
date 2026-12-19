package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Mark
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * The rest of the Accueil on a phone in English: the card of a journey of « Here », the place's country in the list of the
 * places, the bell read aloud. The territory stays kept in French ([Words.territory] compares it), only its name is said in
 * English. English then French in each test, the language read from the app's strings ([fr.auxfilsdesidees.vigie.LangRes]).
 */
class EnglishJourneyTest {
  private val nb = '\u00A0'
  private val now = 1_795_856_820L // 28/11/2026 10 h 07 in Paris (UTC+1)
  private val lorient = Mark("Bretagne", "Lorient", 47.75, -3.37, 3600)

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `the journey card says welcome, the button and the way back in English`() {
    assertEquals("Welcome to Martinique", Welcome.title("Martinique"))
    assertEquals("Welcome to Spain", Welcome.title("Espagne"))
    assertEquals("Welcome to the United States", Welcome.title("États-Unis"))
    assertEquals("Welcome to French Guiana", Welcome.title("Guyane"))
    assertEquals("Welcome to Brittany", Welcome.title("Bretagne"))
    assertEquals("Welcome to Occitanie", Welcome.title("Occitanie"))
    assertEquals("Get alerts for Martinique", Welcome.alerts("Martinique"))
    assertEquals("The bell of “Here” already rings for alerts in Spain.", Welcome.alreadyBelled("Espagne"))
    assertEquals("The bell set in Martinique still follows “Here”.", Welcome.backLine("Martinique"))
    assertEquals("The bell set during the journey still follows “Here”.", Welcome.backLine(null))
    LangRes.french()
    assertEquals("Bienvenue en Espagne", Welcome.title("Espagne"))
    assertEquals("La cloche mise en Martinique suit toujours « Ici ».", Welcome.backLine("Martinique"))
  }

  @Test
  fun `the time there, and how far from the time left, in English`() {
    assertEquals("05:07 here · 5h behind Paris", Welcome.clock(now, -14_400, lorient))
    assertEquals("10:07 here · same time as Paris", Welcome.clock(now, 3600, lorient))
    assertEquals("14:37 here · 4h 30m ahead of Paris", Welcome.clock(now, 19_800, lorient))
    assertEquals("05:07 here", Welcome.clock(now, -14_400, null))
    assertEquals("30${nb}min", Welcome.gap(1800))
    LangRes.french()
    assertEquals("5${nb}h${nb}07 ici · 5${nb}h de moins qu'à Paris", Welcome.clock(now, -14_400, lorient))
  }

  @Test
  fun `what there is around, in English`() {
    fun beach(km: Double) = NearBeach("b$km", "Plage", 0.0, 0.0, true, km)
    assertEquals("1 beach 4.2${nb}km away", Welcome.near(NearbyBoard.Fourth.Beaches, listOf(beach(4.2)), null))
    assertEquals("2 beaches within 14${nb}km", Welcome.near(NearbyBoard.Fourth.Beaches, listOf(beach(4.2), beach(13.6)), null))
    val area = SkiArea("a", "Station", 0.0, 0.0, 8.2, null, null, null)
    assertEquals("1 ski area 8.2${nb}km away", Welcome.near(NearbyBoard.Fourth.Ski, null, listOf(area)))
    LangRes.french()
    assertEquals("1 plage à 4,2${nb}km", Welcome.near(NearbyBoard.Fourth.Beaches, listOf(beach(4.2)), null))
  }

  @Test
  fun `the list of the places names the country in English`() {
    assertEquals("Catalonia, Spain", Words.where("Catalonia, ES"))
    assertEquals("Catalonia, Spain", Words.where("Catalonia, Espagne"))
    assertEquals("Brittany", Words.where("Bretagne"))
    assertEquals("Brittany", Words.where("Brittany"))
    assertEquals("Occitanie", Words.where("Occitanie"))
    assertEquals("Monaco", Words.where("Monaco"))
    LangRes.french()
    assertEquals("Catalonia, Espagne", Words.where("Catalonia, ES"))
    assertEquals("Bretagne", Words.where("Brittany"))
  }

  @Test
  fun `the bell says its alerts in English`() {
    assertEquals("My alerts", bellLabel(0))
    assertEquals("My alerts, 2 on", bellLabel(2))
    LangRes.french()
    assertEquals("Mes alertes, 2 allumées", bellLabel(2))
  }
}

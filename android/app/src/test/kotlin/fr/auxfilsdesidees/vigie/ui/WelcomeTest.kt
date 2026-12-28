package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Mark
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The words of the cards of a journey (sketch B of the voyage plan), and the territory that begins one. */
class WelcomeTest {
  private val nb = ' '

  @Test
  fun `the territory of a named place is the region at home, the territory overseas, the country abroad`() {
    assertEquals("Bretagne", Words.territory("Brittany", "FR"))
    assertEquals("Auvergne-Rhône-Alpes", Words.territory("Auvergne-Rhône-Alpes", "FR"))
    assertEquals("Martinique", Words.territory("Martinique", "MQ"))
    assertEquals("La Réunion", Words.territory("Reunion", "RE"))
    // GeoNames cuts Mayotte and New Caledonia in parts, and names no region at Saint-Martin: one territory each.
    assertEquals("Mayotte", Words.territory("Mamoudzou", "YT"))
    assertEquals("Nouvelle-Calédonie", Words.territory("South Province", "NC"))
    assertEquals("Saint-Martin", Words.territory(null, "MF"))
    assertEquals("Espagne", Words.territory("Catalonia", "ES"))
    assertNull(Words.territory("Brittany", null))
    assertNull(Words.territory(null, "FR"))
  }

  @Test
  fun `in and of a territory, with its article`() {
    val cases =
      listOf(
        Triple("Martinique", "en Martinique", "de Martinique"),
        Triple("La Réunion", "à La Réunion", "de La Réunion"),
        Triple("Mayotte", "à Mayotte", "de Mayotte"),
        Triple("Saint-Pierre-et-Miquelon", "à Saint-Pierre-et-Miquelon", "de Saint-Pierre-et-Miquelon"),
        Triple("Polynésie française", "en Polynésie française", "de Polynésie française"),
        Triple("Bretagne", "en Bretagne", "de Bretagne"),
        Triple("Occitanie", "en Occitanie", "d'Occitanie"),
        Triple("Île-de-France", "en Île-de-France", "d'Île-de-France"),
        Triple("Grand Est", "dans le Grand Est", "du Grand Est"),
        Triple("Hauts-de-France", "dans les Hauts-de-France", "des Hauts-de-France"),
        Triple("Pays de la Loire", "dans les Pays de la Loire", "des Pays de la Loire"),
        Triple("Bourgogne-Franche-Comté", "en Bourgogne-Franche-Comté", "de Bourgogne-Franche-Comté"),
        Triple("Provence-Alpes-Côte d'Azur", "en Provence-Alpes-Côte d'Azur", "de Provence-Alpes-Côte d'Azur"),
        Triple("Espagne", "en Espagne", "d'Espagne"),
        Triple("Suisse", "en Suisse", "de Suisse"),
        Triple("Portugal", "au Portugal", "du Portugal"),
        Triple("Mexique", "au Mexique", "du Mexique"),
        Triple("États-Unis", "aux États-Unis", "des États-Unis"),
        Triple("Malte", "à Malte", "de Malte"),
        Triple("Monaco", "à Monaco", "de Monaco"),
      )
    for ((t, within, of) in cases) {
      assertEquals(within, Words.inTerritory(t))
      assertEquals(of, Words.ofTerritory(t))
    }
  }

  @Test
  fun `the title, the button and the way back`() {
    assertEquals("Bienvenue en Martinique", Welcome.title("Martinique"))
    assertEquals("Bienvenue dans les Hauts-de-France", Welcome.title("Hauts-de-France"))
    assertEquals("Recevoir les alertes de Martinique", Welcome.alerts("Martinique"))
    assertEquals("Recevoir les alertes d'Occitanie", Welcome.alerts("Occitanie"))
    assertEquals("La cloche mise en Martinique suit toujours « Ici ».", Welcome.backLine("Martinique"))
  }

  private val lorient = Mark("Bretagne", "Lorient", 47.75, -3.37, 3600)

  @Test
  fun `the time there, and how far from the time left`() {
    // 28/11/2026 10 h 07 in Paris (UTC+1): 5 h 07 at Sainte-Anne (UTC−4), the sketch's words.
    val now = 1_795_856_820L
    assertEquals(3600, Welcome.parisOffset(now))
    assertEquals("5${nb}h${nb}07 ici · 5${nb}h de moins qu'à Paris", Welcome.clock(now, -14_400, lorient))
    // Summer time in Paris is followed (UTC+2 on 1 July 2026).
    assertEquals(7200, Welcome.parisOffset(1_782_900_000L))
    assertEquals("10${nb}h${nb}07 ici · même heure qu'à Paris", Welcome.clock(now, 3600, lorient))
    // Left from elsewhere: the clock read there, named by its town.
    val reunion = Mark("La Réunion", "Saint-Denis", -20.88, 55.45, 14_400)
    assertEquals("5${nb}h${nb}07 ici · 8${nb}h de moins qu'à Saint-Denis", Welcome.clock(now, -14_400, reunion))
    assertEquals("5${nb}h${nb}07 ici · 8${nb}h de moins qu'au Tampon", Welcome.clock(now, -14_400, reunion.copy(name = "Le Tampon")))
    assertEquals("14${nb}h${nb}37 ici · 4${nb}h${nb}30 de plus qu'à Paris", Welcome.clock(now, 19_800, lorient))
    // No clock read where it left: the time alone.
    assertEquals("5${nb}h${nb}07 ici", Welcome.clock(now, -14_400, reunion.copy(offsetS = null)))
    assertEquals("5${nb}h${nb}07 ici", Welcome.clock(now, -14_400, null))
  }

  @Test
  fun `a gap of time`() {
    assertEquals("5${nb}h", Welcome.gap(18_000))
    assertEquals("4${nb}h${nb}30", Welcome.gap(16_200))
    assertEquals("30${nb}min", Welcome.gap(1800))
  }

  private fun warning(level: String, phenomenon: String) =
    Vigilance("w", null, null, level, phenomenon, null, "Martinique", false, null, null, null, null, null, null, null, null, null)

  @Test
  fun `the official warnings in a line`() {
    val now = 1_795_856_820L
    assertEquals("Vigilance : rien à signaler", Welcome.vigil(Vigil.view(Vigilances(true, false, emptyList(), null), now)))
    assertEquals("Pas de vigilance officielle ici", Welcome.vigil(Vigil.view(Vigilances(false, false, emptyList(), null), now)))
    assertNull(Welcome.vigil(Vigil.view(null, now)))
    val two = Vigilances(true, false, listOf(warning("YELLOW", "rain"), warning("YELLOW", "thunderstorm")), null)
    assertEquals("Vigilance jaune : Pluie, Orages", Welcome.vigil(Vigil.view(two, now)))

    // Freshness-aware report overloads never return green "rien à signaler" when stale or expired.
    assertEquals("Vigilance : rien à signaler", Welcome.vigil(Vigil.report(Vigilances(true, false, emptyList(), null), now, stale = false)))
    assertEquals("Vigilances : état actuel inconnu", Welcome.vigil(Vigil.report(Vigilances(true, false, emptyList(), null), now, stale = true)))
    val ended = Vigilances(true, false, listOf(warning("ORANGE", "wind").copy(endUtc = now - 60)), null)
    assertEquals("Vigilances : état actuel inconnu (dernière connue expirée)", Welcome.vigil(Vigil.report(ended, now, stale = true)))
    assertEquals("Dernière vigilance connue · Vigilance jaune : Pluie, Orages", Welcome.vigil(Vigil.report(two, now, stale = true)))
    assertEquals("Pas de vigilance officielle ici", Welcome.vigil(Vigil.report(Vigilances(false, false, emptyList(), null), now, stale = true)))
    assertNull(Welcome.vigil(Vigil.report(null, now, stale = true)))

    // Bilingual English degraded and live summaries.
    assertEquals("Warnings: nothing to report", Welcome.vigil(Vigil.report(Vigilances(true, false, emptyList(), null), now, stale = false), english = true))
    assertEquals("No official warnings here", Welcome.vigil(Vigil.report(Vigilances(false, false, emptyList(), null), now, stale = false), english = true))
    assertEquals("Warnings: current status unknown", Welcome.vigil(Vigil.report(Vigilances(true, false, emptyList(), null), now, stale = true), english = true))
    assertEquals(
      "Warnings: current status unknown (last known expired)",
      Welcome.vigil(Vigil.report(ended, now, stale = true), english = true),
    )
    assertEquals(
      "Last known warning · Yellow warning: Pluie, Orages",
      Welcome.vigil(Vigil.report(two, now, stale = true), english = true),
    )
    assertEquals(
      "Yellow warning: Pluie, Orages",
      Welcome.vigil(Vigil.report(two, now, stale = false), english = true),
    )
    assertNull(Welcome.vigil(Vigil.report(null, now, stale = true), english = true))
  }

  private fun beach(km: Double) = NearBeach("b$km", "Plage", 0.0, 0.0, true, km)

  private fun area(km: Double) = SkiArea("a$km", "Domaine", 0.0, 0.0, km, null, null, null)

  @Test
  fun `what there is around, for the fourth tab of the place`() {
    val beaches = listOf(beach(0.4), beach(0.9), beach(13.6))
    assertEquals("3 plages à moins de 14${nb}km", Welcome.near(NearbyBoard.Fourth.Beaches, beaches, null))
    assertEquals("1 plage à 0,4${nb}km", Welcome.near(NearbyBoard.Fourth.Beaches, listOf(beach(0.4)), null))
    assertEquals("2 domaines skiables à moins de 9${nb}km", Welcome.near(NearbyBoard.Fourth.Ski, null, listOf(area(2.0), area(8.2))))
    assertNull(Welcome.near(NearbyBoard.Fourth.Sea, beaches, null))
    assertNull(Welcome.near(NearbyBoard.Fourth.Beaches, null, null))
  }
}

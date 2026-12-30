package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.GustWords
import fr.auxfilsdesidees.vigie.ui.RainWords
import org.junit.Assert.assertEquals
import org.junit.Test

class AlertZonesTest {
  private fun at(name: String, lat: Double, lon: Double) = Place(name, lat, lon)

  /** What the sheets say: is the rain watched there, then the gusts and the hail. */
  private fun watched(p: Place) = AlertZones.rain(p) to AlertZones.gustsAndHail(p)

  @Test
  fun `mainland France and Corsica are watched for all, Martinique and Guadeloupe for the rain`() {
    listOf(at("Dunkerque", 51.03, 2.38), at("Ouessant", 48.46, -5.1), at("Bonifacio", 41.39, 9.16), at("Bastia", 42.7, 9.45), at("Menton", 43.77, 7.5)).forEach {
      assertEquals(it.name, true to true, watched(it))
    }
    listOf(at("Fort-de-France", 14.6, -61.07), at("Sainte-Anne", 14.43, -60.88), at("Pointe-à-Pitre", 16.24, -61.53), at("La Désirade", 16.32, -61.05)).forEach {
      assertEquals(it.name, true to false, watched(it))
    }
  }

  @Test
  fun `a place the server answers « outside » for is not promised an alert`() {
    listOf(at("Madrid", 40.42, -3.7), at("Berlin", 52.52, 13.4), at("Saint-Denis", -20.88, 55.45), at("Cayenne", 4.92, -52.31), at("Saint-Martin", 18.07, -63.08)).forEach {
      assertEquals(it.name, false to false, watched(it))
    }
  }

  @Test
  fun `a place on the edge is where the server asks for it, on the grid of each alert`() {
    // The rain is asked at 51.51, the gusts at 51.50: on 30/12/2026 the API answered « outside » to the first, « ok » to the second.
    assertEquals(false to true, watched(at("Londres", 51.507, -0.13)))
    assertEquals(true to true, watched(at("the edge", 51.504, 0.0)))
    // Half a step goes to the even one, as the site and the server round it.
    assertEquals(true to true, watched(at("half a step", 51.505, 0.0)))
    assertEquals(false to false, watched(at("past both edges", 51.53, 0.0)))
  }

  @Test
  fun `the sheets say it in the words of « Mes alertes »`() {
    assertEquals("Hors zone : pas de prévision immédiate ici", RainWords.OUTSIDE)
    assertEquals("Hors zone : AROME-PI ne couvre que la France métropolitaine et la Corse", GustWords.OUTSIDE)
  }
}

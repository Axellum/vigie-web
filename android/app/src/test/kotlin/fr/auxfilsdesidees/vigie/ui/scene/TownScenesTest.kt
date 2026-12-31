package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.Place
import java.io.File
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which made-up landscape a place of France has, by the very list the app carries. */
class TownScenesTest {
  private val list = TownList.read(File("src/main/assets/scene/towns.bin").inputStream())

  private fun at(lat: Double, lon: Double, region: String? = null) = DrawnTowns.at(list, Place("", lat, lon, region))?.scene

  @Test
  fun `a large town is a city, up to its outskirts`() {
    assertEquals("Nantes", TownScene.CITY, at(47.22, -1.55))
    assertEquals("the north of Nantes", TownScene.CITY, at(47.255, -1.55))
    assertEquals("Paris", TownScene.CITY, at(48.85, 2.35))
    assertEquals("Strasbourg", TownScene.CITY, at(48.58, 7.75))
    assertEquals("Bayonne", TownScene.CITY, at(43.49, -1.48))
    assertEquals("Carcassonne", TownScene.CITY, at(43.21, 2.35))
    assertEquals("Ajaccio", TownScene.CITY, at(41.92, 8.74))
  }

  @Test
  fun `a small town and a village have the village`() {
    assertEquals("Gordes", TownScene.VILLAGE, at(43.91, 5.20))
    assertEquals("Riquewihr", TownScene.VILLAGE, at(48.167, 7.297))
    assertEquals("Rocamadour", TownScene.VILLAGE, at(44.80, 1.62))
  }

  @Test
  fun `far from every town it is the countryside`() {
    assertEquals(TownScene.COUNTRY, at(44.4, 3.6))
    // In the forests of the Côte-d'Or, the nearest town of the list is 27 km away.
    assertTrue(list.near(47.67, 4.81).isEmpty())
    assertEquals(TownScene.COUNTRY, at(47.67, 4.81, "Bourgogne-Franche-Comté"))
    assertNull("nothing says that it is not at sea", at(47.67, 4.81))
  }

  @Test
  fun `none abroad, overseas nor out at sea`() {
    assertNull("Geneva", at(46.2, 6.15))
    assertNull("Kehl", at(48.573, 7.815))
    assertNull("the Spanish side of the Pyrenees", at(42.675, 0.326))
    assertNull("Monaco", at(43.738, 7.424))
    assertNull("Turin", at(45.07, 7.69))
    assertNull("London", at(51.5, -0.12))
    assertNull("Fort-de-France", at(14.6, -61.07, "Martinique"))
    assertNull("the open sea", at(45.5, -4.0))
  }

  @Test
  fun `a place beside the border is in France when its region says so`() {
    // A field of the Doubs whose nearest town is in Switzerland.
    val (lat, lon) = 47.33 to 6.97
    assertTrue(list.near(lat, lon).first().abroad)
    assertNull(at(lat, lon))
    assertNotEquals(null, at(lat, lon, "Bourgogne-Franche-Comté"))
  }

  @Test
  fun `the list is the site's`() {
    val home =
      GZIPInputStream(File("../../data/places.tsv.gz").inputStream()).bufferedReader(Charsets.UTF_8).useLines { lines ->
        lines.map { it.split('\t') }.filter { it[2] == "FR" }.map { Triple(it[4].toDouble(), it[5].toDouble(), it[6].toInt()) }.filter { it.first in 41.0..51.6 && it.second in -6.0..10.2 }.toList()
      }
    assertTrue("${home.size} places", home.size > 15_000)
    // One in fifty is enough to see that it was not written again: each is there, to a few metres and a hundred people.
    for ((lat, lon, people) in home.filterIndexed { i, _ -> i % 50 == 0 })
      assertTrue("$lat, $lon", list.near(lat, lon).any { it.km < 0.03 && !it.abroad && abs(it.people - people) < 100 })
  }

  @Test
  fun `it says that it is made up, and needs no file`() {
    for (scene in TownScene.entries) {
      val town = DrawnTown(scene, 47.0, 2.0)
      assertNull(town.asset)
      assertTrue(DrawnScenes.reliefCredit(town).startsWith("Illustration : "))
      assertEquals(town, DrawnTown(scene, 47.0, 2.0))
    }
  }

  @Test
  fun `the trees follow the months`() {
    assertEquals(listOf(12, 1, 2, 3), (listOf(12) + (1..11)).filter { Season.of(it) == Season.WINTER })
    assertEquals(4..5, (1..12).filter { Season.of(it) == Season.SPRING }.let { it.first()..it.last() })
    assertEquals(6..9, (1..12).filter { Season.of(it) == Season.SUMMER }.let { it.first()..it.last() })
    assertEquals(10..11, (1..12).filter { Season.of(it) == Season.AUTUMN }.let { it.first()..it.last() })
  }

  @Test
  fun `the sun stays in the picture from its rise to its set, whatever its width`() {
    // The rise of the longest day of the year in Lille, then its set.
    for (t in listOf(1_781_840_100.0, 1_781_899_400.0))
      for (w in listOf(320.0, 412.0, 700.0))
        for (covered in listOf(false, true)) {
          val view = townView(50.63, 3.06, w, covered)
          val x = w / 2 + turnFrom(view.azimuth, sunAt(50.63, 3.06, t).azimuth) * view.pxPerDeg
          assertTrue("$x of $w", x in 0.0..w)
          // Nor is a part of the picture left that it never reaches.
          assertTrue("$x of $w", x < w * 0.06 || x > w * 0.94)
        }
  }
}

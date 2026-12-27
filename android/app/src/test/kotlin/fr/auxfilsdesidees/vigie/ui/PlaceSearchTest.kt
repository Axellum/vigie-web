package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.VigieRepository
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

/** The place search, on the real answers of 2026-12-27 for « Bron »: the town came with five hamlets and the ski lift of Kaltenbronn. */
class PlaceSearchTest {
  private val bron = requireNotNull(javaClass.classLoader?.getResource("places_bron_first_fr.json")) { "missing fixture" }.readText()
  private val lift = """{"count":1,"areas":[{"id":"ski-kaltenbronn","name":"Skilifte Kaltenbronn","lat":48.7,"lon":8.43,"foot_m":871,"top_m":954,"lifts":2,"country":"DE"}]}"""

  private fun hit(name: String, commune: String?) = PlaceHit(name, null, "FR", 44.0, 0.0, null, commune = commune)

  @Test
  fun `the hamlets of the name of a town stand on one line`() {
    val hits = VigieParser.places(bron).first
    val hamlets = namesakes(hits)
    assertEquals(listOf("Moustey", "Préchac", "Montfort-en-Chalosse", "Le Coudray-Macouard", "Belgentier"), hamlets.map { it.commune })
    assertEquals(1, (hits - hamlets.toSet()).count { it.name == "Bron" })
  }

  @Test
  fun `a single hamlet, or hamlets that no town has the name of, are all written`() {
    assertEquals(emptyList<PlaceHit>(), namesakes(listOf(hit("Brest", null), hit("Brest", "Teyssières"), hit("Brest Bihan", "Guiclan"))))
    assertEquals(emptyList<PlaceHit>(), namesakes(listOf(hit("Hossegor", "Soorts-Hossegor"), hit("Hossegor", "Geloux"))))
  }

  @Test
  fun `a ski area found in the middle of a word of its name is left out`() = runTest {
    val repo = VigieRepository.forTest(fetch = { url, _ -> if ("/v1/ski/areas" in url) lift else bron })
    assertEquals(listOf("Bron", "The Bronx"), repo.searchPlaces("Bron").first.take(2).map { it.name })
    assertEquals("Skilifte Kaltenbronn", repo.searchPlaces("kaltenb").first[1].name)
  }

  @Test
  fun `the start of any word finds a ski area, without its accents nor its apostrophe`() {
    assertTrue(VigieRepository.insideAWord("Skilifte Kaltenbronn", "Bron"))
    for ((name, query) in listOf("Alpe d'Huez Grand Domaine" to "huez", "Alpe d'Huez Grand Domaine" to "alpe d huez", "Les Deux Alpes" to "alpes", "Le Grand-Bornand" to "Bornand", "Megève" to "megev"))
      assertFalse(name, VigieRepository.insideAWord(name, query))
    // Found by something else than its name: the API knows why.
    assertFalse(VigieRepository.insideAWord("Les Trois Vallées", "Courchevel"))
  }

  @Test
  fun `the spots to add are the near ones, farther ones once asked`() {
    val coast = listOf(2.0, 5.0, 8.0, 9.0, 20.0, 40.0, 55.0, 80.0)
    assertEquals(6, Geo.listed(coast, 0, 6))
    assertEquals(8, Geo.listed(coast, 1, 6))
    assertEquals(1, Geo.listed(listOf(12.0, 300.0, 310.0), 0, 6))
    // Bron: the nearest beach is 457 km away.
    assertEquals(0, Geo.listed(listOf(457.0, 460.0), 0, 6))
    assertEquals(2, Geo.listed(listOf(457.0, 460.0), 1, 6))
  }

  @Test
  fun `every screen leaves its room to the keyboard`() {
    // Written on <application>, where Android does not read it: the whole window was pushed up, and the answers stayed under the keys.
    val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
    val activities = parser.parse(File("src/main/AndroidManifest.xml")).getElementsByTagName("activity")
    val modes = (0 until activities.length).map { activities.item(it) as Element }
      .associate { it.getAttribute("android:name") to it.getAttribute("android:windowSoftInputMode") }
    assertEquals(mapOf(".MainActivity" to "adjustResize", ".widget.WidgetConfigActivity" to "adjustResize"), modes)
  }
}

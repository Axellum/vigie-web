package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element

/**
 * Probative tests for Lot 3 widgets in English and Android 13+ per-app language config (`locales_config.xml` + manifest).
 * Every language test reads the language from the app's real string files ([LangRes]), asserting English then verbatim French.
 */
class EnglishWidgetsTest {
  private val now = 1_795_856_820L // 28/11/2026 10:07 in Paris (UTC+1)
  private val off = 3600

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  private fun sampleSnapshot(serverUtc: Long = now): Snapshot {
    val p =
      PointNow(
        serverUtc = serverUtc,
        utcOffsetS = off,
        provider = null,
        alertLevel = null,
        tempC = 13.0,
        feelsLikeC = 11.0,
        windKmh = 20.0,
        gustKmh = 42.0,
        windDeg = 270.0,
        rain1hMm = 0.0,
        weatherCode = 2,
        days = listOf(Day("2026-11-28", 2, 8.0, 15.0, 0.0, 10.0)),
        hours = listOf(HourWeather(now - 300, 13.0, 0.0, 20.0, 42.0, 270.0, 2, true)),
        rainSoon = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0), List(12) { 0.0 }, now - 300),
        humidityPct = 70.0,
        pressureHpa = 1015.0,
      )
    return Snapshot(Place("Lorient", 47.75, -3.37), p, emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null))
  }

  @Test
  fun `widget model compass, warnings, rain, wind and sample follow the app language`() {
    assertEquals("W", WidgetModel.compass(270.0))
    assertEquals("SW", WidgetModel.compass(225.0))
    assertEquals("NW", WidgetModel.compass(315.0))
    val sample = WidgetModel.sample(now, off)
    assertEquals("My place", sample.name)
    assertTrue(sample.condition.contains("feels like"))
    assertEquals("No warnings in force", sample.warnings.title)
    assertEquals("No warnings", sample.warnings.short)
    assertEquals("No rain", sample.rain.short)
    assertEquals("model forecast", sample.wind!!.note)
    val stale = WidgetModel.view("Lorient", sampleSnapshot(now - 7200), now)
    assertTrue(stale.age!!.startsWith("Data "))
    assertEquals("Rain unread", stale.rain.short)
    assertTrue(stale.condition.contains("feels like"))

    LangRes.french()
    assertEquals("O", WidgetModel.compass(270.0))
    assertEquals("SO", WidgetModel.compass(225.0))
    assertEquals("NO", WidgetModel.compass(315.0))
    val sampleFr = WidgetModel.sample(now, off)
    assertEquals("Mon lieu", sampleFr.name)
    assertTrue(sampleFr.condition.contains("ressenti"))
    assertEquals("Aucune vigilance en cours", sampleFr.warnings.title)
    assertEquals("Aucune vigilance", sampleFr.warnings.short)
    assertEquals("Pas de pluie", sampleFr.rain.short)
    assertEquals("prévision du modèle", sampleFr.wind!!.note)
    val staleFr = WidgetModel.view("Lorient", sampleSnapshot(now - 7200), now)
    assertTrue(staleFr.age!!.startsWith("Données "))
    assertEquals("Pluie non lue", staleFr.rain.short)
  }

  @Test
  fun `board widget say handles both French and English dry-hour phrasing`() {
    assertEquals("No rain" to "before tomorrow around 09:00", BoardWidget.say("No rain in the next hour", "Next rain tomorrow around 09:00"))
    assertEquals("No rain" to "until 21:00", BoardWidget.say("No rain in the next hour", "Dry until 21:00"))
    val stale = BoardWidget.view("Lorient", sampleSnapshot(now - 7200), now)
    assertEquals("Next-hour rain unread", stale.rain!!.head)
    assertEquals("My place", BoardWidget.sample(now, off).name)

    LangRes.french()
    assertEquals("Pas de pluie" to "avant demain vers 9 h", BoardWidget.say("Pas de pluie dans l’heure", "Prochaine pluie demain vers 9 h"))
    assertEquals("Pas de pluie" to "jusqu’à 21 h", BoardWidget.say("Pas de pluie dans l’heure", "Sec jusqu’à 21 h"))
    val staleFr = BoardWidget.view("Lorient", sampleSnapshot(now - 7200), now)
    assertEquals("Pluie de l’heure non lue", staleFr.rain!!.head)
    assertEquals("Mon lieu", BoardWidget.sample(now, off).name)
  }

  @Test
  fun `widget flash and layout default to the app language`() {
    val snap = sampleSnapshot()
    val view = BoardWidget.view("Lorient", snap, now)
    val flash = WidgetFlash.pick(view)
    assertEquals("No warning", flash.badge)
    val facts = WidgetLayout.factsSummary(snap.point, now)!!
    assertTrue(facts.startsWith("Feels "))
    assertTrue(facts.contains("Gusts "))
    val strip = HomeBoard.HourStrip(1, listOf(HomeBoard.HourSlot(now, 13.0, null, true, 0.0, null, null, null, null, null)), 1)
    assertTrue(WidgetLayout.hourChunkTitle(strip, off).endsWith("1h step"))

    LangRes.french()
    val viewFr = BoardWidget.view("Lorient", snap, now)
    val flashFr = WidgetFlash.pick(viewFr)
    assertEquals("Aucune vig.", flashFr.badge)
    val factsFr = WidgetLayout.factsSummary(snap.point, now)!!
    assertTrue(factsFr.startsWith("Ressenti "))
    assertTrue(factsFr.contains("Raf. "))
    assertTrue(WidgetLayout.hourChunkTitle(strip, off).endsWith("par 1 h"))
  }

  @Test
  fun `per-app language config lists fr and en and is wired in AndroidManifest`() {
    val resDir = File(System.getProperty("vigie.res") ?: "src/main/res")
    val localesFile = File(resDir, "xml/locales_config.xml")
    assertTrue("missing locales_config.xml at ${localesFile.absolutePath}", localesFile.isFile)
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(localesFile)
    val nodes = doc.getElementsByTagName("locale")
    val names = (0 until nodes.length).map { (nodes.item(it) as Element).getAttribute("android:name") }
    assertEquals(listOf("fr", "en"), names)

    val manifestFile = File(System.getProperty("vigie.manifest") ?: "src/main/AndroidManifest.xml")
    assertTrue("missing AndroidManifest.xml at ${manifestFile.absolutePath}", manifestFile.isFile)
    val manifestDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(manifestFile)
    val appEl = manifestDoc.getElementsByTagName("application").item(0) as Element
    assertEquals("@xml/locales_config", appEl.getAttribute("android:localeConfig"))
  }
}

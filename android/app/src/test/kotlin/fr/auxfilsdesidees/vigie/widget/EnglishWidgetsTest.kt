package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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

  private fun sampleSnapshot(
    serverUtc: Long = now,
    vigilances: Vigilances? = Vigilances(true, false, emptyList(), null),
    gustKmh: Double = 42.0,
  ): Snapshot {
    val p =
      PointNow(
        serverUtc = serverUtc,
        utcOffsetS = off,
        provider = null,
        alertLevel = null,
        tempC = 13.0,
        feelsLikeC = 11.0,
        windKmh = 20.0,
        gustKmh = gustKmh,
        windDeg = 270.0,
        rain1hMm = 0.0,
        weatherCode = 2,
        days = listOf(Day("2026-11-28", 2, 8.0, 15.0, 0.0, 10.0)),
        hours = listOf(HourWeather(now + 1800, 13.0, 0.0, 20.0, gustKmh, 270.0, 2, true)),
        rainSoon = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0), List(12) { 0.0 }, now - 300),
        humidityPct = 70.0,
        pressureHpa = 1015.0,
      )
    return Snapshot(Place("Lorient", 47.75, -3.37), p, emptyList(), false, vigilances = vigilances)
  }

  @Test
  fun `widget model compass, warnings, rain, wind, ageShort and sample follow the app language`() {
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
    assertEquals("Data from 21:37", stale.copy(age = "Data from 21:37, 2 h ago").ageShort)
    assertEquals("Rain unread", stale.rain.short)
    assertTrue(stale.condition.contains("feels like"))

    val noSourceEn = WidgetModel.warnings(sampleSnapshot(vigilances = Vigilances(false, false, emptyList(), null)), now)
    assertEquals("No official warnings here", noSourceEn.title)
    assertEquals("No warnings here", noSourceEn.short)
    val unreadEn = WidgetModel.warnings(sampleSnapshot(vigilances = null), now)
    assertEquals("Warnings unread", unreadEn.title)
    assertEquals("Warnings unread", unreadEn.short)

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
    assertEquals("Données de 21 h 37", staleFr.copy(age = "Données de 21 h 37, il y a 2 h").ageShort)
    assertEquals("Pluie non lue", staleFr.rain.short)

    val noSourceFr = WidgetModel.warnings(sampleSnapshot(vigilances = Vigilances(false, false, emptyList(), null)), now)
    assertEquals("Pas de vigilance officielle lue ici", noSourceFr.title)
    assertEquals("Pas de vigilance lue ici", noSourceFr.short)
    val unreadFr = WidgetModel.warnings(sampleSnapshot(vigilances = null), now)
    assertEquals("Vigilances non lues", unreadFr.title)
    assertEquals("Vigilances non lues", unreadFr.short)
  }

  @Test
  fun `board widget say, pill, describe and stale rain head follow the app language`() {
    assertEquals("No rain" to "before tomorrow around 09:00", BoardWidget.say("No rain in the next hour", "Next rain tomorrow around 09:00"))
    assertEquals("No rain" to "until 21:00", BoardWidget.say("No rain in the next hour", "Dry until 21:00"))
    val stale = BoardWidget.view("Lorient", sampleSnapshot(now - 7200), now)
    assertEquals("Rain of the hour not read", stale.rain!!.head)
    assertEquals("My place", BoardWidget.sample(now, off).name)
    assertEquals(
      "Yellow wind",
      BoardWidget.pill(WidgetModel.Warnings(Vigil.State.Warnings, "YELLOW", "Yellow warning", null, "Wind", 0)),
    )
    assertEquals(
      "Orange wind +1",
      BoardWidget.pill(WidgetModel.Warnings(Vigil.State.Warnings, "ORANGE", "Orange warning", null, "Wind · Rain", 0)),
    )
    assertEquals(
      "Yellow",
      BoardWidget.pill(WidgetModel.Warnings(Vigil.State.Warnings, "YELLOW", "Yellow warning", null, "", 0)),
    )
    val freshEn = BoardWidget.view("Lorient", sampleSnapshot(), now)
    assertTrue(BoardWidget.describe(freshEn).contains("No warnings"))

    LangRes.french()
    assertEquals("Pas de pluie" to "avant demain vers 9 h", BoardWidget.say("Pas de pluie dans l’heure", "Prochaine pluie demain vers 9 h"))
    assertEquals("Pas de pluie" to "jusqu’à 21 h", BoardWidget.say("Pas de pluie dans l’heure", "Sec jusqu’à 21 h"))
    val staleFr = BoardWidget.view("Lorient", sampleSnapshot(now - 7200), now)
    assertEquals("Pluie de l’heure non lue", staleFr.rain!!.head)
    assertEquals("Mon lieu", BoardWidget.sample(now, off).name)
    assertEquals(
      "Vent jaune",
      BoardWidget.pill(WidgetModel.Warnings(Vigil.State.Warnings, "YELLOW", "Vigilance jaune", null, "Vent", 0)),
    )
    assertEquals(
      "Vent orange +1",
      BoardWidget.pill(WidgetModel.Warnings(Vigil.State.Warnings, "ORANGE", "Vigilance orange", null, "Vent · Pluie", 0)),
    )
    assertEquals(
      "Jaune",
      BoardWidget.pill(WidgetModel.Warnings(Vigil.State.Warnings, "YELLOW", "Vigilance jaune", null, "", 0)),
    )
    val freshFr = BoardWidget.view("Lorient", sampleSnapshot(), now)
    assertTrue(BoardWidget.describe(freshFr).contains("Aucune vigilance"))
  }

  @Test
  fun `widget flash branches and layout step titles follow the app language`() {
    val snap = sampleSnapshot()
    val view = BoardWidget.view("Lorient", snap, now)
    val calmEn = WidgetFlash.pick(view)
    assertEquals(WidgetFlash.Kind.Calm, calmEn.kind)
    assertEquals("No warning", calmEn.badge)

    val redEn =
      WidgetFlash.pick(
        view.copy(warnings = WidgetModel.Warnings(Vigil.State.Warnings, "RED", "Red warning", "until 18:00", "Wind", 0))
      )
    assertEquals(WidgetFlash.Kind.WarningHigh, redEn.kind)
    assertEquals("Red wind", redEn.title)
    assertEquals("Red", redEn.badge)

    val route = SavedRoute("r1", "", RouteProfile.BIKE, emptyList(), emptyList(), 5000, 900, emptyList())
    val sched = RouteSchedule(direction = RouteDirection.OUTBOUND, departureLocalTime = "08:15")
    val routeEn = WidgetFlash.pick(view, route to sched)
    assertEquals(WidgetFlash.Kind.RouteSoon, routeEn.kind)
    assertEquals("Bike", routeEn.badge)
    assertEquals("Bike", routeEn.title)

    val yellowEn =
      WidgetFlash.pick(
        view.copy(warnings = WidgetModel.Warnings(Vigil.State.Warnings, "YELLOW", "Yellow warning", null, "Wind", 0))
      )
    assertEquals(WidgetFlash.Kind.WarningLow, yellowEn.kind)
    assertEquals("Yellow wind", yellowEn.title)
    assertEquals("Yellow", yellowEn.badge)

    val gustViewEn = BoardWidget.view("Lorient", sampleSnapshot(gustKmh = 75.0), now)
    val gustEn = WidgetFlash.pick(gustViewEn)
    assertEquals(WidgetFlash.Kind.GustsOrSeason, gustEn.kind)
    assertTrue(gustEn.title.startsWith("Gusts "))
    assertTrue(gustEn.detail!!.startsWith("around "))

    val facts = WidgetLayout.factsSummary(snap.point, now)!!
    assertTrue(facts.startsWith("Feels "))
    assertTrue(facts.contains("Gusts "))
    val strip1 = HomeBoard.HourStrip(1, listOf(HomeBoard.HourSlot(now, 13.0, null, true, 0.0, null, null, null, null, null)), 1)
    assertTrue(WidgetLayout.hourChunkTitle(strip1, off).endsWith("1h step"))
    val strip3 = HomeBoard.HourStrip(3, listOf(HomeBoard.HourSlot(now, 13.0, null, true, 0.0, null, null, null, null, null)), 1)
    assertTrue(WidgetLayout.hourChunkTitle(strip3, off).endsWith("3h step"))

    LangRes.french()
    val viewFr = BoardWidget.view("Lorient", snap, now)
    assertEquals("Aucune vig.", WidgetFlash.pick(viewFr).badge)

    val redFr =
      WidgetFlash.pick(
        viewFr.copy(warnings = WidgetModel.Warnings(Vigil.State.Warnings, "RED", "Vigilance rouge", "jusqu'à 18 h", "Vent", 0))
      )
    assertEquals("Vent rouge", redFr.title)
    assertEquals("Rouge", redFr.badge)

    val routeFr = WidgetFlash.pick(viewFr, route to sched)
    assertEquals("Vélo", routeFr.badge)
    assertEquals("Vélo", routeFr.title)

    val yellowFr =
      WidgetFlash.pick(
        viewFr.copy(warnings = WidgetModel.Warnings(Vigil.State.Warnings, "YELLOW", "Vigilance jaune", null, "Vent", 0))
      )
    assertEquals("Vent jaune", yellowFr.title)
    assertEquals("Jaune", yellowFr.badge)

    val gustViewFr = BoardWidget.view("Lorient", sampleSnapshot(gustKmh = 75.0), now)
    val gustFr = WidgetFlash.pick(gustViewFr)
    assertEquals(WidgetFlash.Kind.GustsOrSeason, gustFr.kind)
    assertTrue(gustFr.title.startsWith("Rafales "))
    assertTrue(gustFr.detail!!.startsWith("vers "))

    val factsFr = WidgetLayout.factsSummary(snap.point, now)!!
    assertTrue(factsFr.startsWith("Ressenti "))
    assertTrue(factsFr.contains("Raf. "))
    assertTrue(WidgetLayout.hourChunkTitle(strip1, off).endsWith("par 1 h"))
    assertTrue(WidgetLayout.hourChunkTitle(strip3, off).endsWith("par 3 h"))
  }

  @Test
  fun `board art pure labels follow the app language`() {
    assertEquals("dry", BoardArt.dryDayLabel())
    assertEquals("feels 11° · 70 %", BoardArt.feelsLine(11.0, 70.0, showHumidity = true))
    assertEquals("feels 11°", BoardArt.feelsLine(11.0, 70.0, showHumidity = false))
    assertEquals(" · gusts ", BoardArt.gustInlinePrefix())
    assertEquals(Triple("Gusts ", "75", " around 14:00"), BoardArt.gustPeakParts(75.0, "14:00"))

    LangRes.french()
    assertEquals("sec", BoardArt.dryDayLabel())
    assertEquals("ressenti 11° · 70 %", BoardArt.feelsLine(11.0, 70.0, showHumidity = true))
    assertEquals("ressenti 11°", BoardArt.feelsLine(11.0, 70.0, showHumidity = false))
    assertEquals(" · raf. ", BoardArt.gustInlinePrefix())
    assertEquals(Triple("Rafales ", "75", " vers 14 h"), BoardArt.gustPeakParts(75.0, "14 h"))
  }

  @Test
  fun `widget shared reloads when language changes with same key and stamp, and preview key tracks language`() = runTest {
    val shared = WidgetShared(Content.Gone("lorient", 7L, "Lorient"), initialLangEn = false)
    var reads = 0
    shared.follow("lorient", 7L, langEn = false) {
      reads++
      Content.Gone("lorient", 7L, "Lorient")
    }
    assertEquals(0, reads)

    // Language flips FR -> EN without changing key or stamp: must re-read.
    shared.follow("lorient", 7L, langEn = true) {
      reads++
      Content.Gone("lorient", 7L, "Lorient-EN")
    }
    assertEquals(1, reads)
    assertEquals("Lorient-EN", (shared.content as Content.Gone).name)

    // Same language again: cached.
    shared.follow("lorient", 7L, langEn = true) {
      reads++
      Content.Gone("lorient", 7L, "Lorient-EN-2")
    }
    assertEquals(1, reads)

    assertNotEquals(
      WidgetRefresh.previewPrefKey("PlaceWidgetReceiver", langEn = false),
      WidgetRefresh.previewPrefKey("PlaceWidgetReceiver", langEn = true),
    )
  }

  @Test
  fun `per-app language config lists fr and en and manifest listens for LOCALE_CHANGED`() {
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

    val actions = manifestDoc.getElementsByTagName("action")
    val actionNames = (0 until actions.length).map { (actions.item(it) as Element).getAttribute("android:name") }
    assertTrue("AndroidManifest must register LOCALE_CHANGED on a widget receiver", "android.intent.action.LOCALE_CHANGED" in actionNames)
  }
}

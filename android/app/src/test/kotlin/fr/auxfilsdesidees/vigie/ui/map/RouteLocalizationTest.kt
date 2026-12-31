package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.RouteGpxParser
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRiskLevel
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWindowSlot
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element

/**
 * Localization and unknown-value checks for the route screens.
 * Reads the app's real string files ([LangRes]) for English then French, matching [EnglishMapTest].
 */
class RouteLocalizationTest {
  private val nb = '\u00A0'

  /** The app's string files, as Gradle gives them to the tests. */
  private val res = File(System.getProperty("vigie.res") ?: "src/main/res")

  private fun readKey(dir: String, key: String): String? {
    val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(res, "$dir/strings.xml")).getElementsByTagName("string")
    return (0 until nodes.length).map { nodes.item(it) as Element }.firstOrNull { it.getAttribute("name") == key }?.textContent
  }

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `route distances, rain rates, stop km and hail follow the app language`() {
    assertEquals("12.4${nb}km", RouteFormat.distance(12_400))
    assertEquals("450${nb}m", RouteFormat.distance(450))
    // 1 km from 1 000 m on, whole metres below
    assertEquals("1.0${nb}km", RouteFormat.distance(1000))
    assertEquals("999${nb}m", RouteFormat.distance(999))
    assertEquals("1.2${nb}mm/h", RouteFormat.rainRate(1.2))
    assertEquals("12.4", RouteFormat.stopKm(12_400.0))
    assertEquals("0.35", RouteFormat.hail(0.35))

    LangRes.french()
    assertEquals("12,4${nb}km", RouteFormat.distance(12_400))
    assertEquals("450${nb}m", RouteFormat.distance(450))
    assertEquals("1,0${nb}km", RouteFormat.distance(1000))
    assertEquals("999${nb}m", RouteFormat.distance(999))
    assertEquals("1,2${nb}mm/h", RouteFormat.rainRate(1.2))
    assertEquals("12,4", RouteFormat.stopKm(12_400.0))
    assertEquals("0,35", RouteFormat.hail(0.35))
  }

  @Test
  fun `route duration is written the app's way, at least a minute`() {
    // English as the rest of the app writes a duration (Welcome.gap): « 4h 30m »
    assertEquals("1h 5m", RouteFormat.duration(3900))
    assertEquals("2h", RouteFormat.duration(7200))
    assertEquals("5${nb}min", RouteFormat.duration(300))
    assertEquals("1h 30m", RouteFormat.duration(5400))
    // under a minute: one minute, never « 0 min »
    assertEquals("1${nb}min", RouteFormat.duration(59))
    assertEquals("1${nb}min", RouteFormat.duration(0))
    assertEquals("1${nb}min", RouteFormat.duration(60))
    // the lead pills of the alert (30, 45, 60 and 90 min)
    assertEquals(listOf("30${nb}min", "45${nb}min", "1h", "1h 30m"), listOf(30, 45, 60, 90).map { RouteFormat.duration(it * 60) })

    LangRes.french()
    assertEquals("1${nb}h${nb}05", RouteFormat.duration(3900))
    assertEquals("2${nb}h", RouteFormat.duration(7200))
    assertEquals("5${nb}min", RouteFormat.duration(300))
    assertEquals("1${nb}min", RouteFormat.duration(59))
    assertEquals(listOf("30${nb}min", "45${nb}min", "1${nb}h", "1${nb}h${nb}30"), listOf(30, 45, 60, 90).map { RouteFormat.duration(it * 60) })
  }

  @Test
  fun `temperatures and the sources of a stop keep to the app's spacing and hide an unknown source`() {
    assertEquals("12${nb}°C", RouteFormat.temp(12.4))
    assertEquals("−3 to 12${nb}°C", RouteFormat.tempRange(-2.6, 11.5))
    assertEquals("12${nb}°C", RouteFormat.tempRange(11.6, 12.4))
    // the name of the source, never its code
    assertEquals("1.2${nb}mm/h (PIAF)", RouteFormat.withSource(RouteFormat.rainRate(1.2), "piaf"))
    assertEquals("1.2${nb}mm/h (radar)", RouteFormat.withSource(RouteFormat.rainRate(1.2), "antilles_radar"))
    assertEquals("1.2${nb}mm/h (AROME-PI)", RouteFormat.withSource(RouteFormat.rainRate(1.2), "arome_pi"))
    assertEquals("1.2${nb}mm/h (hourly forecast)", RouteFormat.withSource(RouteFormat.rainRate(1.2), "hourly"))
    // no source given: the value alone, never « (none) »
    assertEquals("Data unavailable", RouteFormat.withSource("Data unavailable", "none"))
    assertEquals("1.2${nb}mm/h", RouteFormat.withSource(RouteFormat.rainRate(1.2), null))
    assertEquals("Data unavailable", RouteFormat.withSource("Data unavailable", " "))
    LangRes.french()
    assertEquals("−3 à 12${nb}°C", RouteFormat.tempRange(-2.6, 11.5))
    assertEquals("1,2${nb}mm/h (prévision horaire)", RouteFormat.withSource(RouteFormat.rainRate(1.2), "hourly"))
    LangRes.english()
    // the strings of the stop take the value only: the parenthesis is the code's, there when the source is known
    assertEquals("Rain: %1\$s", readKey("values-en", "route_stop_rain"))
    assertEquals("Gusts: %1\$s", readKey("values-en", "route_stop_gust"))
    assertEquals("Pluie : %1\$s", readKey("values", "route_stop_rain"))
    assertEquals("Rafales : %1\$s", readKey("values", "route_stop_gust"))
  }

  @Test
  fun `the route screen writes its numbers through RouteFormat and the app's words`() {
    // RouteMapUi is drawn by Compose, which these tests do not run: its source is read instead, so that a number written
    // there by hand in French, an unknown source shown as « none » or a unit after a plain space cannot come back.
    val ui = File(res.parentFile, "kotlin/fr/auxfilsdesidees/vigie/ui/map/RouteMapUi.kt").readText()
    assertFalse("a number written in French whatever the language", ui.contains("Locale.FRANCE") || ui.contains("Locale.FRENCH"))
    assertFalse("a source not given shown as « none »", ui.contains("\"none\""))
    assertFalse("°C after a plain space", ui.contains(" °C"))
    assertFalse("the lead pills in English in both languages", ui.contains("}m\""))
    assertTrue(ui.contains("RouteFormat.rainRate(maxRain)"))
    assertTrue(ui.contains("RouteFormat.withSource(rainTxt, weather?.rainSource)"))
    assertTrue(ui.contains("RouteFormat.duration(m * 60)"))
  }

  @Test
  fun `unnamed GPX trace endpoints use localized start and end labels`() {
    val unnamedGpx =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <gpx version="1.1" creator="VigieTest">
        <trk><trkseg>
          <trkpt lat="48.8566" lon="2.3522"/>
          <trkpt lat="48.3904" lon="-4.4861"/>
        </trkseg></trk>
      </gpx>
      """.trimIndent()
    assertEquals(listOf("Start", "End"), RouteGpxParser.parse(unnamedGpx, "paris-brest.gpx").waypoints.map { it.label })

    LangRes.french()
    assertEquals(listOf("Départ", "Arrivée"), RouteGpxParser.parse(unnamedGpx, "paris-brest.gpx").waypoints.map { it.label })

    val namedGpx =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <gpx version="1.1" creator="VigieTest">
        <wpt lat="48.8566" lon="2.3522"><name>Paris</name></wpt>
        <wpt lat="45.9237" lon="6.8694"><name>Chamonix</name></wpt>
        <trk><trkseg>
          <trkpt lat="48.8566" lon="2.3522"/>
          <trkpt lat="45.9237" lon="6.8694"/>
        </trkseg></trk>
      </gpx>
      """.trimIndent()
    assertEquals(listOf("Paris", "Chamonix"), RouteGpxParser.parse(namedGpx, "paris-chamonix.gpx").waypoints.map { it.label })

    LangRes.english()
    assertEquals(listOf("Paris", "Chamonix"), RouteGpxParser.parse(namedGpx, "paris-chamonix.gpx").waypoints.map { it.label })
  }

  @Test
  fun `saved route profile label is localized without changing wire identifiers`() {
    assertEquals("car", RouteProfile.CAR.wire)
    assertEquals("bike", RouteProfile.BIKE.wire)
    assertEquals("foot", RouteProfile.FOOT.wire)
    assertEquals(RouteProfile.CAR, RouteProfile.of("car"))
    assertEquals(RouteProfile.BIKE, RouteProfile.of("bike"))
    assertEquals(RouteProfile.FOOT, RouteProfile.of("foot"))

    // one word per profile: the saved route says the word of its chip in the route screen
    assertEquals(R.string.route_profile_car, RouteFormat.profileRes(RouteProfile.CAR))
    assertEquals(R.string.route_profile_bike, RouteFormat.profileRes(RouteProfile.BIKE))
    assertEquals(R.string.route_profile_foot, RouteFormat.profileRes(RouteProfile.FOOT))
    assertEquals("Hike", readKey("values-en", "route_profile_foot"))
    assertEquals("Bike · 12${nb}km", RouteFormat.savedRouteSubtitle(readKey("values-en", "route_profile_bike")!!, 12_000))
    assertEquals("Hike · 4.2${nb}km", RouteFormat.savedRouteSubtitle(readKey("values-en", "route_profile_foot")!!, 4_200))

    LangRes.french()
    assertEquals("Rando", readKey("values", "route_profile_foot"))
    assertEquals("Vélo · 12${nb}km", RouteFormat.savedRouteSubtitle(readKey("values", "route_profile_bike")!!, 12_000))
    assertEquals("Rando · 4,2${nb}km", RouteFormat.savedRouteSubtitle(readKey("values", "route_profile_foot")!!, 4_200))
  }

  @Test
  fun `the days an alert watches a route are said, as they are kept`() {
    fun said(vararg days: Int, skip: Boolean = false) = RouteFormat.scheduleDays(RouteSchedule(weekdays = days.toList(), skipFrHolidays = skip))
    LangRes.french()
    assertEquals("du lundi au vendredi", RouteFormat.scheduleDays(RouteSchedule()))
    assertEquals("du lundi au vendredi, sauf jours fériés", said(1, 2, 3, 4, 5, skip = true))
    assertEquals("tous les jours", said(7, 1, 2, 3, 4, 5, 6))
    assertEquals("lundi, mercredi et samedi", said(6, 1, 3))
    assertEquals("samedi et dimanche", said(6, 7))
    assertEquals("mardi", said(2))
    assertEquals("aucun jour", said(skip = true))
    LangRes.english()
    assertEquals("Monday to Friday, except French public holidays", said(1, 2, 3, 4, 5, skip = true))
    assertEquals("Monday, Wednesday and Saturday", said(1, 3, 6))
    assertEquals("every day", said(1, 2, 3, 4, 5, 6, 7))
    LangRes.french()
  }

  @Test
  fun `unknown route values are hidden instead of showing dashes or ellipsis`() {
    val emptySlot =
      RouteWindowSlot(
        deltaMin = 0,
        departureUtc = 1_800_000_000L,
        score = 0.0,
        incomplete = false,
        maxRainMmH = null,
        maxGustKmh = null,
        hasHail = false,
        minTempC = null,
        maxTempC = null,
        worstRisk = RouteRiskLevel.UNKNOWN,
        sampleWeathers = emptyList(),
      )
    assertNull(RouteFormat.windowSlotMetric(emptySlot))
    assertEquals("1.2${nb}mm/h", RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 1.2)))
    assertEquals("42${nb}km/h", RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 0.0, maxGustKmh = 42.0)))
    // the rain shows from 0.2 mm/h; below, the gust, or nothing
    assertEquals("0.2${nb}mm/h", RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 0.2, maxGustKmh = 42.0)))
    assertEquals("42${nb}km/h", RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 0.19, maxGustKmh = 42.0)))
    assertNull(RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 0.19)))

    assertNull(RouteFormat.waypointTitle(null, "Here"))
    assertNull(RouteFormat.collapsedRouteTitle(emptyList(), "Here"))
    assertEquals(
      "Paris → Brest",
      RouteFormat.collapsedRouteTitle(
        listOf(RouteWaypoint(48.8566, 2.3522, "Paris"), RouteWaypoint(48.3904, -4.4861, "Brest")),
        "Here",
      ),
    )

    LangRes.french()
    assertNull(RouteFormat.windowSlotMetric(emptySlot))
    assertEquals("1,2${nb}mm/h", RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 1.2)))
    assertEquals("42${nb}km/h", RouteFormat.windowSlotMetric(emptySlot.copy(maxRainMmH = 0.0, maxGustKmh = 42.0)))
  }

  @Test
  fun `remove stop accessibility label exists in French and English resources`() {
    val fr = readKey("values", "route_remove_stop")
    val en = readKey("values-en", "route_remove_stop")
    assertEquals("Retirer l\\'étape %1\$d", fr)
    assertEquals("Remove stop %1\$d", en)
    assertTrue(fr!!.contains("%1\$d"))
    assertTrue(en!!.contains("%1\$d"))
  }

  @Test
  fun `no text starts or ends with a space, which Android would drop`() {
    for (dir in listOf("values", "values-en")) {
      val files = File(res, dir).listFiles { f -> f.name.startsWith("strings") }.orEmpty()
      assertTrue(files.size >= 2)
      val lost =
        files.flatMap { file ->
          val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
          // The plurals and the arrays have their texts in items, under the name of the whole.
          listOf("string", "item").flatMap { tag ->
            val nodes = doc.getElementsByTagName(tag)
            (0 until nodes.length).map { nodes.item(it) as Element }
          }
        }
          .filter { it.textContent.startsWith(' ') || it.textContent.endsWith(' ') }
          .map { it.getAttribute("name").ifEmpty { (it.parentNode as Element).getAttribute("name") } }
      assertEquals(emptyList<String>(), lost)
    }
  }
}

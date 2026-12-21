package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.RouteGpxParser
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRiskLevel
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWindowSlot
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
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

  @Before fun english() = LangRes.english()

  @After fun french() = LangRes.french()

  @Test
  fun `route distances, rain rates, stop km and hail follow the app language`() {
    assertEquals("12.4${nb}km", RouteFormat.distance(12_400))
    assertEquals("450${nb}m", RouteFormat.distance(450))
    assertEquals("1.2${nb}mm/h", RouteFormat.rainRate(1.2))
    assertEquals("12.4", RouteFormat.stopKm(12_400.0))
    assertEquals("0.35", RouteFormat.hail(0.35))

    LangRes.french()
    assertEquals("12,4${nb}km", RouteFormat.distance(12_400))
    assertEquals("450${nb}m", RouteFormat.distance(450))
    assertEquals("1,2${nb}mm/h", RouteFormat.rainRate(1.2))
    assertEquals("12,4", RouteFormat.stopKm(12_400.0))
    assertEquals("0,35", RouteFormat.hail(0.35))
  }

  @Test
  fun `route duration uses localized hour and minute spacing`() {
    assertEquals("1${nb}h 5${nb}min", RouteFormat.duration(3900))
    assertEquals("2${nb}h", RouteFormat.duration(7200))
    assertEquals("5${nb}min", RouteFormat.duration(300))

    LangRes.french()
    assertEquals("1${nb}h${nb}05", RouteFormat.duration(3900))
    assertEquals("2${nb}h", RouteFormat.duration(7200))
    assertEquals("5${nb}min", RouteFormat.duration(300))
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

    assertEquals("car", RouteFormat.profileLabel(RouteProfile.CAR))
    assertEquals("bike", RouteFormat.profileLabel(RouteProfile.BIKE))
    assertEquals("on foot", RouteFormat.profileLabel(RouteProfile.FOOT))
    assertEquals("bike · 12${nb}km", RouteFormat.savedRouteSubtitle(RouteProfile.BIKE, 12_000))
    assertEquals("on foot · 4.2${nb}km", RouteFormat.savedRouteSubtitle(RouteProfile.FOOT, 4_200))

    LangRes.french()
    assertEquals("voiture", RouteFormat.profileLabel(RouteProfile.CAR))
    assertEquals("vélo", RouteFormat.profileLabel(RouteProfile.BIKE))
    assertEquals("à pied", RouteFormat.profileLabel(RouteProfile.FOOT))
    assertEquals("vélo · 12${nb}km", RouteFormat.savedRouteSubtitle(RouteProfile.BIKE, 12_000))
    assertEquals("à pied · 4,2${nb}km", RouteFormat.savedRouteSubtitle(RouteProfile.FOOT, 4_200))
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
    val res = System.getProperty("vigie.res") ?: "src/main/res"
    fun readKey(dir: String, key: String): String? {
      val file = File(res, "$dir/strings.xml")
      val nodes = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
      return (0 until nodes.length)
        .map { nodes.item(it) as Element }
        .firstOrNull { it.getAttribute("name") == key }
        ?.textContent
    }
    val fr = readKey("values", "route_remove_stop")
    val en = readKey("values-en", "route_remove_stop")
    assertEquals("Retirer l\\'étape %1\$d", fr)
    assertEquals("Remove stop %1\$d", en)
    assertTrue(fr!!.contains("%1\$d"))
    assertTrue(en!!.contains("%1\$d"))
  }
}

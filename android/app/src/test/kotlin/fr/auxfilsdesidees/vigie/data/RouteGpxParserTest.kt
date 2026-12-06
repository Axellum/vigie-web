package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class RouteGpxParserTest {
  @Test
  fun `parses GPX trkpt with ele and computes Naismith hiking timing and sampling`() {
    val gpx =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <gpx version="1.1" creator="VigieTest">
        <metadata><name>Col du Galibier</name></metadata>
        <trk><trkseg>
          <trkpt lat="45.0350" lon="6.4050"><ele>2058</ele></trkpt>
          <trkpt lat="45.0500" lon="6.4070"><ele>2350</ele></trkpt>
          <trkpt lat="45.0640" lon="6.4077"><ele>2642</ele></trkpt>
          <trkpt lat="45.0780" lon="6.4100"><ele>2300</ele></trkpt>
        </trkseg></trk>
      </gpx>
      """.trimIndent()
    val parsed = RouteGpxParser.parse(gpx, "galibier.gpx")
    assertEquals(TraceFormat.GPX, parsed.format)
    assertEquals("Col du Galibier", parsed.name)
    assertEquals(4, parsed.track.size)
    assertEquals(2642.0, parsed.track[2].eleM!!, 1e-6)

    val plan = parsed.toRoutePlan(RouteProfile.FOOT, HikingPace.NORMAL)
    assertEquals("local:gpx", plan.engine)
    assertTrue(plan.canSave)
    assertTrue(plan.nominalDurationS > 3600)
    assertTrue(plan.samples.size in 2..RouteMath.SAMPLES_MAX)
    assertEquals(0, plan.samples.first().index)
    assertTrue(plan.samples.any { it.eleM == 2642.0 })
  }

  @Test
  fun `parses KML LineString and GeoJSON FeatureCollection`() {
    val kml =
      """
      <?xml version="1.0" encoding="UTF-8"?>
      <kml xmlns="http://www.opengis.net/kml/2.2">
        <Document>
          <name>Crête</name>
          <Placemark><LineString><coordinates>6.4050,45.0350,2058 6.4077,45.0640,2642</coordinates></LineString></Placemark>
        </Document>
      </kml>
      """.trimIndent()
    val kmlParsed = RouteGpxParser.parse(kml, "trace.kml")
    assertEquals(TraceFormat.KML, kmlParsed.format)
    assertEquals("Crête", kmlParsed.name)
    assertEquals(2, kmlParsed.track.size)
    assertEquals(45.0640, kmlParsed.track[1].lat, 1e-4)

    val geojson =
      """
      {
        "type": "FeatureCollection",
        "features": [{
          "type": "Feature",
          "properties": { "name": "Boucle vélo" },
          "geometry": {
            "type": "LineString",
            "coordinates": [[-3.3704, 47.7486, 15], [-3.3500, 47.7600, 22], [-3.3200, 47.7700, 10]]
          }
        }]
      }
      """.trimIndent()
    val gjParsed = RouteGpxParser.parse(geojson, "boucle.geojson")
    assertEquals(TraceFormat.GEOJSON, gjParsed.format)
    assertEquals("Boucle vélo", gjParsed.name)
    assertEquals(3, gjParsed.track.size)
    assertEquals(47.7486, gjParsed.track[0].lat, 1e-4)
  }

  @Test
  fun `rejects oversized traces and non-trace octet-stream binaries`() {
    val binary = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x01)
    try {
      RouteGpxParser.parseBytes(binary, "image.bin")
      fail("Binary payload must be rejected")
    } catch (e: RouteTraceException) {
      assertEquals("unsupported_format", e.code)
    }

    val huge = ByteArray(RouteGpxParser.MAX_BYTES + 1) { ' '.code.toByte() }
    try {
      RouteGpxParser.parseBytes(huge, "huge.gpx")
      fail("Trace > 5 MB must be rejected")
    } catch (e: RouteTraceException) {
      assertEquals("too_large", e.code)
    }
  }

  @Test
  fun `downsamples traces exceeding 50_000 points while keeping endpoints`() {
    val sb = StringBuilder("<gpx><trk><trkseg>")
    for (i in 0 until 50_100) {
      val lat = 47.0 + i * 0.00001
      sb.append("<trkpt lat=\"").append(lat).append("\" lon=\"-3.0\"/>")
    }
    sb.append("</trkseg></trk></gpx>")
    val parsed = RouteGpxParser.parse(sb.toString(), "big.gpx")
    assertEquals(RouteGpxParser.MAX_RAW_POINTS, parsed.track.size)
    assertEquals(47.0, parsed.track.first().lat, 1e-6)
    assertEquals(47.0 + 50_099 * 0.00001, parsed.track.last().lat, 1e-6)
  }

  @Test
  fun `Naismith hiking math matches SPEC formula`() {
    // 4 km flat at normal pace (4 km/h) = 3600 s
    assertEquals(3600, RouteMath.computeHikingSegmentSeconds(4000.0, 0.0, HikingPace.NORMAL))
    // 4 km + 700 m climb: tHoriz=3600, tVert=7200 -> 7200 + 0.5 * 3600 = 9000 s
    assertEquals(9000, RouteMath.computeHikingSegmentSeconds(4000.0, 700.0, HikingPace.NORMAL))
    // Sample grid snapping
    assertEquals("47.75,-3.35", RouteMath.snapToGrid(47.7486, -3.3704, 0.05))
    assertEquals("47.75,-3.37", RouteMath.snapToGrid(47.7486, -3.3704, 0.01))
    assertNull(RouteGpxParser.detectFormat("\u0000binary", "fake.gpx"))
  }
}

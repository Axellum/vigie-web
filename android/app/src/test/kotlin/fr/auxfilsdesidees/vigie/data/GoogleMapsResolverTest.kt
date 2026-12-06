package fr.auxfilsdesidees.vigie.data

import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoogleMapsResolverTest {
  @Test
  fun `host whitelist accepts only allowed Google Maps https URLs without custom ports`() {
    assertTrue(GoogleMapsResolver.isAllowedUrl("https://maps.app.goo.gl/abc123"))
    assertTrue(GoogleMapsResolver.isAllowedUrl("https://goo.gl/maps/xyz"))
    assertTrue(GoogleMapsResolver.isAllowedUrl("https://www.google.com/maps/dir/Paris/Lyon"))
    assertTrue(GoogleMapsResolver.isAllowedUrl("https://www.google.com/maps/place/Brest/@48.39,-4.49,13z"))
    assertTrue(GoogleMapsResolver.isAllowedUrl("https://maps.google.com/maps?q=48.85,2.35"))
    assertTrue(GoogleMapsResolver.isAllowedUrl("https://consent.google.com/m?continue=https://www.google.com/maps/dir//Lyon"))

    assertFalse(GoogleMapsResolver.isAllowedUrl("http://maps.app.goo.gl/abc123"))
    assertFalse(GoogleMapsResolver.isAllowedUrl("https://evil.example/maps/dir/A/B"))
    assertFalse(GoogleMapsResolver.isAllowedUrl("https://www.google.com/search?q=maps"))
    assertFalse(GoogleMapsResolver.isAllowedUrl("https://goo.gl/other"))
    assertFalse(GoogleMapsResolver.isAllowedUrl("https://maps.app.goo.gl:8443/abc"))
    assertFalse(GoogleMapsResolver.isAllowedUrl("https://user@maps.app.goo.gl/abc"))
  }

  @Test
  fun `parses Ma position, My location, empty first segment and travelmode`() {
    val emptyOrigin = GoogleMapsResolver.parseMapsUrl("https://www.google.com/maps/dir//45.7640,4.8357/@45.76,4.83,12z?travelmode=bicycling")!!
    assertFalse(emptyOrigin.singlePlace)
    assertEquals(RouteProfile.BIKE, emptyOrigin.profile)
    assertEquals(2, emptyOrigin.waypoints.size)
    assertTrue(emptyOrigin.waypoints[0].isHere)
    assertEquals(45.7640, emptyOrigin.waypoints[1].lat, 1e-4)
    assertEquals(4.8357, emptyOrigin.waypoints[1].lon, 1e-4)

    val maPos = GoogleMapsResolver.parseMapsUrl("https://www.google.com/maps/dir/Ma+position/Chamonix+Mont-Blanc/?travelmode=walking")!!
    assertEquals(RouteProfile.FOOT, maPos.profile)
    assertTrue(maPos.waypoints[0].isHere)
    assertEquals("Chamonix Mont-Blanc", maPos.waypoints[1].label)
    assertEquals(listOf("Chamonix Mont-Blanc"), maPos.unresolvedLabels)

    val api1 = GoogleMapsResolver.parseMapsUrl("https://www.google.com/maps/dir/?api=1&destination=48.8566,2.3522&waypoints=47.32,5.04&travelmode=driving")!!
    assertEquals(RouteProfile.CAR, api1.profile)
    assertEquals(3, api1.waypoints.size)
    assertTrue(api1.waypoints[0].isHere)
    assertEquals(47.32, api1.waypoints[1].lat, 1e-4)
    assertEquals(48.8566, api1.waypoints[2].lat, 1e-4)
  }

  @Test
  fun `parses single place and geo URIs as destination from Here`() {
    val place = GoogleMapsResolver.parseMapsUrl("https://www.google.com/maps/place/Col+du+Lautaret/@45.0352,6.4053,14z")!!
    assertTrue(place.singlePlace)
    assertEquals(2, place.waypoints.size)
    assertTrue(place.waypoints[0].isHere)
    assertEquals(45.0352, place.waypoints[1].lat, 1e-4)
    assertEquals(6.4053, place.waypoints[1].lon, 1e-4)
    assertEquals("Col du Lautaret", place.waypoints[1].label)

    val geo = GoogleMapsResolver.parseGeoUri("geo:45.0352,6.4053?q=45.0352,6.4053(Lautaret)")!!
    assertTrue(geo.singlePlace)
    assertTrue(geo.waypoints[0].isHere)
    assertEquals(45.0352, geo.waypoints[1].lat, 1e-4)
    assertEquals("Lautaret", geo.waypoints[1].label)

    val geoZero = GoogleMapsResolver.parseGeoUri("geo:0,0?q=12+Rue+de+Rivoli+Paris")!!
    assertTrue(geoZero.singlePlace)
    assertEquals("12 Rue de Rivoli Paris", geoZero.waypoints[1].label)
  }

  @Test
  fun `local OkHttp follows redirects without auto-redirect and unwraps consent continue`() = runTest {
    val server = MockWebServer()
    server.start()
    try {
      val finalTarget = server.url("/maps/dir//48.8566,2.3522").toString()
      val consentTarget = server.url("/m?continue=$finalTarget").toString()
      server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", consentTarget))
      server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", finalTarget))

      var fallbackCalled = false
      val resolver =
        GoogleMapsResolver.forTest(
          fallbackPost = {
            fallbackCalled = true
            "{}"
          }
        )
      val result = resolver.resolve("Check this route: ${server.url("/short")}")
      assertNotNull(result)
      assertFalse(fallbackCalled)
      assertEquals(2, result!!.waypoints.size)
      assertTrue(result.waypoints[0].isHere)
      assertEquals(48.8566, result.waypoints[1].lat, 1e-4)
      assertEquals(2.3522, result.waypoints[1].lon, 1e-4)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `stops after max 5 redirect hops and falls back to server proxy on unresolved interstitial`() = runTest {
    val server = MockWebServer()
    server.start()
    try {
      repeat(8) { idx ->
        server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", server.url("/hop${idx + 1}").toString()))
      }
      var fallbackCalls = 0
      val resolver =
        GoogleMapsResolver.forTest(
          fallbackPost = {
            fallbackCalls++
            """{"kind":"route","profile":"car","waypoints":[{"kind":"here"},{"lat":43.2965,"lon":5.3698,"label":"Marseille"}]}"""
          }
        )
      val result = resolver.resolve(server.url("/start").toString())
      assertEquals(1, fallbackCalls)
      assertEquals(6, server.requestCount) // initial + 5 hops
      assertNotNull(result)
      assertEquals(43.2965, result!!.waypoints[1].lat, 1e-4)
      assertEquals("Marseille", result.waypoints[1].label)
    } finally {
      server.shutdown()
    }
  }

  @Test
  fun `rejects non-whitelisted host even before network`() = runTest {
    var fallbackCalled = false
    val resolver =
      GoogleMapsResolver(
        siteUrl = "https://vigie.test",
        fallbackPost = {
          fallbackCalled = true
          "{}"
        },
      )
    assertNull(resolver.resolve("https://evil.example/maps/dir/Paris/Lyon"))
    assertFalse(fallbackCalled)
  }

  @Test
  fun `parseServerResponse assembles origin, intermediate waypoints, query stops and destination`() {
    val resolver = GoogleMapsResolver.forTest()
    val directionsJson =
      """
      {
        "kind": "directions",
        "origin": { "kind": "here" },
        "waypoints": [
          { "kind": "query", "query": "Orléans" },
          { "kind": "coords", "lat": 47.3220, "lon": 5.0415, "label": "Dijon" }
        ],
        "destination": { "kind": "coords", "lat": 45.7640, "lon": 4.8357, "label": "Lyon" },
        "profile": "bike"
      }
      """.trimIndent()
    val dirRes = resolver.parseServerResponse(directionsJson, "https://maps.app.goo.gl/abc")!!
    assertFalse(dirRes.singlePlace)
    assertEquals(RouteProfile.BIKE, dirRes.profile)
    assertEquals(4, dirRes.waypoints.size)
    assertTrue(dirRes.waypoints[0].isHere)
    assertEquals("Orléans", dirRes.waypoints[1].label)
    assertEquals(listOf("Orléans"), dirRes.unresolvedLabels)
    assertEquals(47.3220, dirRes.waypoints[2].lat, 1e-4)
    assertEquals("Dijon", dirRes.waypoints[2].label)
    assertEquals(45.7640, dirRes.waypoints[3].lat, 1e-4)
    assertEquals("Lyon", dirRes.waypoints[3].label)

    val singlePlaceJson =
      """
      {
        "kind": "single_place",
        "origin": { "kind": "here" },
        "destination": { "kind": "query", "query": "Col du Lautaret" },
        "waypoints": [],
        "profile": null
      }
      """.trimIndent()
    val singleRes = resolver.parseServerResponse(singlePlaceJson, "https://maps.app.goo.gl/xyz")!!
    assertTrue(singleRes.singlePlace)
    assertNull(singleRes.profile)
    assertEquals(2, singleRes.waypoints.size)
    assertTrue(singleRes.waypoints[0].isHere)
    assertEquals("Col du Lautaret", singleRes.waypoints[1].label)
    assertEquals(listOf("Col du Lautaret"), singleRes.unresolvedLabels)
  }
}

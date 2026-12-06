package fr.auxfilsdesidees.vigie

import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.notify.Bells
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class RouteIntentTest {
  @Test
  fun `parses route_alert notification extras with target, at and offset_min`() {
    val parsed =
      RouteIntentParser.parseRouteAlert(
        kind = Bells.ROUTE_ALERT,
        target = "550e8400-e29b-41d4-a716-446655440000:return",
        at = "1800000900",
        offsetMin = "15",
        id = 42L,
      )
    assertNotNull(parsed)
    assertEquals("550e8400-e29b-41d4-a716-446655440000", parsed!!.routeId)
    assertEquals(RouteDirection.RETURN, parsed.direction)
    assertEquals(1800000900L, parsed.atUtc)
    assertEquals(15, parsed.offsetMin)
    assertEquals(42L, parsed.id)

    assertNull(RouteIntentParser.parseRouteAlert("rain_soon", "47.75,-3.37", null, null))
  }

  @Test
  fun `parses ACTION_SEND Google Maps text and ACTION_VIEW URIs`() {
    val send =
      RouteIntentParser.parseRouteImport(
        action = "android.intent.action.SEND",
        mimeType = "text/plain",
        dataUriString = null,
        extraText = "Itinéraire partagé\nhttps://maps.app.goo.gl/xyz123",
        id = 1L,
      )
    assertNotNull(send)
    assertEquals(RouteImportKind.MAPS_TEXT, send!!.kind)

    val viewShort =
      RouteIntentParser.parseRouteImport(
        action = "android.intent.action.VIEW",
        mimeType = null,
        dataUriString = "https://maps.app.goo.gl/xyz123",
        extraText = null,
        id = 2L,
      )
    assertEquals(RouteImportKind.MAPS_OR_GEO_URI, viewShort?.kind)

    val viewGeo =
      RouteIntentParser.parseRouteImport(
        action = "android.intent.action.VIEW",
        mimeType = null,
        dataUriString = "geo:47.7486,-3.3704",
        extraText = null,
        id = 3L,
      )
    assertEquals(RouteImportKind.MAPS_OR_GEO_URI, viewGeo?.kind)

    val viewTrace =
      RouteIntentParser.parseRouteImport(
        action = "android.intent.action.VIEW",
        mimeType = "application/octet-stream",
        dataUriString = "content://com.android.externalstorage.documents/document/primary%3Atrace.gpx",
        extraText = null,
        id = 4L,
      )
    assertEquals(RouteImportKind.TRACE_URI, viewTrace?.kind)

    // Unrelated https host is rejected
    assertNull(
      RouteIntentParser.parseRouteImport(
        action = "android.intent.action.VIEW",
        mimeType = null,
        dataUriString = "https://evil.example/maps/dir/A/B",
        extraText = null,
      )
    )
  }
}

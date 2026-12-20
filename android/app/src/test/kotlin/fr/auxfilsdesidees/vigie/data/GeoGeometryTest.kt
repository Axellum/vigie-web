package fr.auxfilsdesidees.vigie.data

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for [GeoGeometry] on synthetic shapes and the recorded French warnings fixture (`e2e/fixtures/warnings-FR.json`). */
class GeoGeometryTest {
  private val square =
    Json.parseToJsonElement(
        """
        {
          "type": "Polygon",
          "coordinates": [
            [[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]],
            [[4, 4], [6, 4], [6, 6], [4, 6], [4, 4]]
          ]
        }
        """.trimIndent(),
      )
      .jsonObject

  private val multiSquare =
    Json.parseToJsonElement(
        """
        {
          "type": "MultiPolygon",
          "coordinates": [
            [[[0, 0], [10, 0], [10, 10], [0, 10], [0, 0]], [[4, 4], [6, 4], [6, 6], [4, 6], [4, 4]]],
            [[[20, 0], [22, 0], [22, 2], [20, 2], [20, 0]]]
          ]
        }
        """.trimIndent(),
      )
      .jsonObject

  private val line =
    Json.parseToJsonElement("""{"type":"LineString","coordinates":[[0,0],[0,1]]}""").jsonObject

  @Test(timeout = 10_000)
  fun `holds points inside a polygon, excludes its hole, and supports MultiPolygon and GeometryCollection`() {
    assertTrue(GeoGeometry.geometryHolds(square, lat = 2.0, lon = 2.0))
    assertFalse(GeoGeometry.geometryHolds(square, lat = 5.0, lon = 5.0))
    assertFalse(GeoGeometry.geometryHolds(square, lat = 11.0, lon = 2.0))

    assertTrue(GeoGeometry.geometryHolds(multiSquare, lat = 1.0, lon = 21.0))
    assertFalse(GeoGeometry.geometryHolds(multiSquare, lat = 5.0, lon = 5.0))

    val collection =
      Json.parseToJsonElement("""{"type":"GeometryCollection","geometries":[${line},${square}]}""").jsonObject
    assertTrue(GeoGeometry.geometryHolds(collection, lat = 2.0, lon = 8.0))
    assertFalse(GeoGeometry.geometryHolds(collection, lat = 5.0, lon = 5.0))
  }

  @Test(timeout = 10_000)
  fun `never holds a point in a line and computes line and edge distances in km`() {
    assertFalse(GeoGeometry.geometryHolds(line, lat = 0.5, lon = 0.0))
    assertEquals(0.0, GeoGeometry.lineDistanceKm(line, lat = 0.5, lon = 0.0)!!, 1e-4)
    assertEquals(1.11, GeoGeometry.lineDistanceKm(line, lat = 0.5, lon = 0.01)!!, 0.05)
    assertEquals(111.19, GeoGeometry.lineDistanceKm(line, lat = 2.0, lon = 0.0)!!, 0.5)
    assertNull(GeoGeometry.lineDistanceKm(square, lat = 0.0, lon = 0.0))

    assertEquals(0.0, GeoGeometry.edgeDistanceKm(square, lat = 0.0, lon = 5.0)!!, 1e-4)
    assertEquals(111.19, GeoGeometry.edgeDistanceKm(square, lat = 11.0, lon = 5.0)!!, 0.5)
    assertNull(GeoGeometry.edgeDistanceKm(line, lat = 0.5, lon = 0.0))

    val singlePointLine = Json.parseToJsonElement("""{"type":"LineString","coordinates":[[0,0]]}""").jsonObject
    assertEquals(111.19, GeoGeometry.lineDistanceKm(singlePointLine, lat = 1.0, lon = 0.0)!!, 0.5)
  }

  @Test(timeout = 10_000)
  fun `matches Bastia, Ajaccio, department border distances, and a river section on warnings-FR fixture`() {
    val file = File("../../e2e/fixtures/warnings-FR.json")
    assertTrue("Missing fixture ${file.absolutePath}", file.exists())
    val features = Json.parseToJsonElement(file.readText()).jsonObject["features"]!!.jsonArray

    fun areaFeatures(name: String) =
      features.map { it.jsonObject }.filter { f ->
        val props = f["properties"]?.jsonObject ?: return@filter false
        val desc = props["area"]?.jsonObject?.get("description")?.jsonPrimitive?.content ?: return@filter false
        val geomType = f["geometry"]?.jsonObject?.get("type")?.jsonPrimitive?.content ?: return@filter false
        desc == name && (geomType == "Polygon" || geomType == "MultiPolygon")
      }

    val hauteCorse = areaFeatures("Haute-Corse")
    val corseDuSud = areaFeatures("Corse-du-Sud")
    assertTrue(hauteCorse.isNotEmpty() && corseDuSud.isNotEmpty())

    // Interior points: Corte (42.3061, 9.1502) is in Haute-Corse (RED); Sartène (41.621, 8.974) is in Corse-du-Sud (ORANGE).
    assertTrue(hauteCorse.any { GeoGeometry.geometryHolds(it["geometry"]!!.jsonObject, 42.3061, 9.1502) && it["properties"]!!.jsonObject["level"]!!.jsonPrimitive.content == "RED" })
    assertFalse(corseDuSud.any { GeoGeometry.geometryHolds(it["geometry"]!!.jsonObject, 42.3061, 9.1502) })
    assertTrue(corseDuSud.any { GeoGeometry.geometryHolds(it["geometry"]!!.jsonObject, 41.621, 8.974) && it["properties"]!!.jsonObject["level"]!!.jsonPrimitive.content == "ORANGE" })
    assertFalse(hauteCorse.any { GeoGeometry.geometryHolds(it["geometry"]!!.jsonObject, 41.621, 8.974) })

    // Simplified coast margin (what warningsAt solves with AREA_MARGIN_KM = 2 km):
    // Bastia (42.697, 9.45) and Ajaccio (41.919, 8.738) sit just outside the polygon, within 2 km of their own department.
    val hcGeom = hauteCorse.first()["geometry"]!!.jsonObject
    val cdsGeom = corseDuSud.first()["geometry"]!!.jsonObject
    assertFalse(GeoGeometry.geometryHolds(hcGeom, 42.697, 9.45))
    assertTrue(GeoGeometry.edgeDistanceKm(hcGeom, 42.697, 9.45)!! <= 2.0)
    assertTrue(GeoGeometry.edgeDistanceKm(cdsGeom, 42.697, 9.45)!! > 10.0)
    assertFalse(GeoGeometry.geometryHolds(cdsGeom, 41.919, 8.738))
    assertTrue(GeoGeometry.edgeDistanceKm(cdsGeom, 41.919, 8.738)!! <= 2.0)
    assertTrue(GeoGeometry.edgeDistanceKm(hcGeom, 41.919, 8.738)!! > 10.0)

    // Edge distance: near the Haute-Corse / Corse-du-Sud border vs far interior.
    val nearEdge = GeoGeometry.edgeDistanceKm(hcGeom, 41.836, 9.286)
    val farEdge = GeoGeometry.edgeDistanceKm(hcGeom, 42.3061, 9.1502)
    assertNotNull(nearEdge)
    assertNotNull(farEdge)
    assertTrue("Expected nearEdge < 2 km, got $nearEdge", nearEdge!! < 2.0)
    assertTrue("Expected farEdge > 10 km, got $farEdge", farEdge!! > 10.0)

    // River section (MultiLineString): within 5 km at +0.01° lat, far away at +1.0° lat.
    val river =
      features.map { it.jsonObject }.firstOrNull { f ->
        f["geometry"]?.jsonObject?.get("type")?.jsonPrimitive?.content == "MultiLineString"
      }
    assertNotNull("Expected a MultiLineString river feature in warnings-FR.json", river)
    val rGeom = river!!["geometry"]!!.jsonObject
    val firstPos = rGeom["coordinates"]!!.jsonArray[0].jsonArray[0].jsonArray
    val rLon = firstPos[0].jsonPrimitive.double
    val rLat = firstPos[1].jsonPrimitive.double
    val dNear = GeoGeometry.lineDistanceKm(rGeom, rLat + 0.01, rLon)!!
    val dFar = GeoGeometry.lineDistanceKm(rGeom, rLat + 1.0, rLon)!!
    assertEquals(1.11, dNear, 0.15)
    assertTrue("Expected dNear <= 5 km, got $dNear", dNear <= 5.0)
    assertTrue("Expected dFar > 50 km, got $dFar", dFar > 50.0)
  }
}

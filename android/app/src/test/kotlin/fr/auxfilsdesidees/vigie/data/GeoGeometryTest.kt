package fr.auxfilsdesidees.vigie.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the point-in-polygon and flat-plane degree distance helpers kept in [GeoGeometry]. */
class GeoGeometryTest {
  private val squareWithHole: List<List<DoubleArray>> =
    listOf(
      listOf(
        doubleArrayOf(0.0, 0.0),
        doubleArrayOf(10.0, 0.0),
        doubleArrayOf(10.0, 10.0),
        doubleArrayOf(0.0, 10.0),
        doubleArrayOf(0.0, 0.0),
      ),
      listOf(
        doubleArrayOf(4.0, 4.0),
        doubleArrayOf(6.0, 4.0),
        doubleArrayOf(6.0, 6.0),
        doubleArrayOf(4.0, 6.0),
        doubleArrayOf(4.0, 4.0),
      ),
    )

  @Test(timeout = 10_000)
  fun `ringHolds handles closed and open rings`() {
    val closed = squareWithHole[0]
    val open = closed.dropLast(1)
    assertTrue(GeoGeometry.ringHolds(closed, lon = 2.0, lat = 2.0))
    assertTrue(GeoGeometry.ringHolds(open, lon = 2.0, lat = 2.0))
    assertFalse(GeoGeometry.ringHolds(closed, lon = 11.0, lat = 2.0))
    assertFalse(GeoGeometry.ringHolds(open, lon = -1.0, lat = 2.0))
  }

  @Test(timeout = 10_000)
  fun `polygonHolds includes interior, excludes hole and outside, and handles empty rings`() {
    assertTrue(GeoGeometry.polygonHolds(squareWithHole, lon = 2.0, lat = 2.0))
    assertFalse(GeoGeometry.polygonHolds(squareWithHole, lon = 5.0, lat = 5.0))
    assertFalse(GeoGeometry.polygonHolds(squareWithHole, lon = 11.0, lat = 2.0))
    assertFalse(GeoGeometry.polygonHolds(emptyList(), lon = 2.0, lat = 2.0))
  }

  @Test(timeout = 10_000)
  fun `polygonsDistanceDeg measures edge, interior, exterior and degenerate segments`() {
    val polys = listOf(squareWithHole)
    assertEquals(0.0, GeoGeometry.polygonsDistanceDeg(polys, lat = 0.0, lon = 5.0), 1e-9)
    assertEquals(1.0, GeoGeometry.polygonsDistanceDeg(polys, lat = 11.0, lon = 5.0), 1e-9)
    assertEquals(1.0, GeoGeometry.polygonsDistanceDeg(polys, lat = 1.0, lon = 2.0), 1e-9)
    // Interior point near the hole edge is 0.5 deg from x=4.
    assertEquals(0.5, GeoGeometry.polygonsDistanceDeg(polys, lat = 5.0, lon = 3.5), 1e-9)

    val degenerate = listOf(listOf(listOf(doubleArrayOf(2.0, 3.0), doubleArrayOf(2.0, 3.0))))
    assertEquals(1.0, GeoGeometry.polygonsDistanceDeg(degenerate, lat = 4.0, lon = 2.0), 1e-9)
  }

  @Test(timeout = 10_000)
  fun `parsePositions and parseRings ignore malformed entries`() {
    val array = Json.parseToJsonElement("""[[[1.5, 2.5], [3.0], "bad", [4.0, 5.0, 6.0]], "not-a-ring"]""").jsonArray
    val rings = GeoGeometry.parseRings(array)
    assertEquals(1, rings.size)
    assertEquals(2, rings[0].size)
    assertEquals(1.5, rings[0][0][0], 0.0)
    assertEquals(2.5, rings[0][0][1], 0.0)
    assertEquals(4.0, rings[0][1][0], 0.0)
    assertEquals(5.0, rings[0][1][1], 0.0)
  }
}

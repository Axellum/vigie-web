package fr.auxfilsdesidees.vigie.data

import java.io.File
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Parity tests for [AvalancheRegions] against the site's `src/lib/avalancheRegions.test.ts` and `avalanches.test.ts`. */
class AvalancheRegionsTest {
  private val assetFile = File("src/main/assets/avalanche-regions.json")
  private val siteFile = File("../../src/lib/data/avalanche-regions.json")
  private val outlines by lazy { AvalancheRegions.parse(assetFile.readText(Charsets.UTF_8)) }

  private data class MatchCase(val name: String, val lat: Double, val lon: Double, val atTown: String?, val atNode005: String?)

  // Exact same 16 towns as `API_MATCHES` in `src/lib/avalancheRegions.test.ts`.
  private val apiMatches =
    listOf(
      MatchCase("Briançon", 44.898, 6.644, "FR-BRA-17", "FR-BRA-13"),
      MatchCase("Chambéry", 45.566, 5.921, "FR-BRA-4", "FR-BRA-7"),
      MatchCase("Saint-Martin-d'Hères", 45.184, 5.755, "FR-BRA-8", "FR-BRA-7"),
      MatchCase("Fontaine", 45.192, 5.688, "FR-BRA-14", "FR-BRA-7"),
      MatchCase("Voiron", 45.363, 5.592, null, "FR-BRA-7"),
      MatchCase("Meylan", 45.21, 5.778, "FR-BRA-7", "FR-BRA-8"),
      MatchCase("Sallanches", 45.937, 6.63, "FR-BRA-2", "FR-BRA-1"),
      MatchCase("La Motte-Servolex", 45.597, 5.878, "FR-BRA-7", "FR-BRA-4"),
      MatchCase("Seyssinet-Pariset", 45.181, 5.696, "FR-BRA-14", "FR-BRA-7"),
      MatchCase("Le Pont-de-Claix", 45.123, 5.698, "FR-BRA-14", "FR-BRA-15"),
      MatchCase("Passy", 45.923, 6.685, "FR-BRA-1", "FR-BRA-3"),
      MatchCase("Trento", 46.0666, 11.1264, "IT-32-TN-03", "IT-32-TN-10"),
      MatchCase("Vif", 45.0556, 5.6689, "FR-BRA-15", "FR-BRA-14"),
      MatchCase("Saint-Étienne-de-Tinée", 44.2565, 6.9248, "FR-BRA-23", "FR-BRA-22"),
      MatchCase("Merano - Meran", 46.6716, 11.1649, "IT-32-BZ-07-02", "IT-32-BZ-15"),
      MatchCase("Prades", 42.618, 2.4232, null, "FR-BRA-73"),
    )

  @Test(timeout = 10_000)
  fun `bundled asset is byte-for-byte identical to the site outlines`() {
    assertTrue("Missing asset ${assetFile.absolutePath}", assetFile.isFile)
    assertTrue("Missing site file ${siteFile.absolutePath}", siteFile.isFile)
    assertArrayEquals(siteFile.readBytes(), assetFile.readBytes())
    assertEquals(108, outlines.euregio.size)
    assertEquals(35, outlines.bra.size)
    assertEquals("Queyras", outlines.bra.firstOrNull { it.id == "FR-BRA-17" }?.name)
  }

  @Test(timeout = 10_000)
  fun `matches all 16 API towns at exact position and at 0_05 node, plus Briancon and La Motte-Servolex at 0_01 node`() {
    for (c in apiMatches) {
      assertEquals("${c.name} (town)", c.atTown, AvalancheRegions.regionAt(outlines, c.lat, c.lon))
      val (nLat, nLon) = Geo.gridNode(c.lat, c.lon, 0.05)
      assertEquals("${c.name} (0.05 node)", c.atNode005, AvalancheRegions.regionAt(outlines, nLat, nLon))
    }

    val (bLat, bLon) = Geo.gridNode2(44.898, 6.644, 0.01)
    assertEquals(44.90 to 6.64, bLat to bLon)
    assertEquals("FR-BRA-17", AvalancheRegions.regionAt(outlines, 44.898, 6.644))
    assertEquals("FR-BRA-13", AvalancheRegions.regionAt(outlines, bLat, bLon))

    val (mLat, mLon) = Geo.gridNode2(45.597, 5.878, 0.01)
    assertEquals(45.60 to 5.88, mLat to mLon)
    assertEquals("FR-BRA-7", AvalancheRegions.regionAt(outlines, 45.597, 5.878))
    assertNull(AvalancheRegions.regionAt(outlines, mLat, mLon))

    // Interior massif commune: same massif at place and 0.01° node.
    val (cLat, cLon) = Geo.gridNode2(42.889, -0.114, 0.01)
    assertEquals("FR-BRA-66", AvalancheRegions.regionAt(outlines, 42.889, -0.114))
    assertEquals("FR-BRA-66", AvalancheRegions.regionAt(outlines, cLat, cLon))

    assertNull(AvalancheRegions.regionAt(outlines, 48.857, 2.352))
  }

  @Test(timeout = 10_000)
  fun `boxes hold every region with cell reach and exclude Paris, Lille and Bordeaux`() {
    for (r in outlines.euregio + outlines.bra) {
      for (rings in r.polygons) {
        for (p in rings[0]) {
          val lon = p[0]
          val lat = p[1]
          assertTrue("${r.id} +reach", AvalancheRegions.inBoxes(lat + AvalancheRegions.CELL_REACH_DEG, lon + AvalancheRegions.CELL_REACH_DEG))
          assertTrue("${r.id} -reach", AvalancheRegions.inBoxes(lat - AvalancheRegions.CELL_REACH_DEG, lon - AvalancheRegions.CELL_REACH_DEG))
        }
      }
    }
    assertFalse(AvalancheRegions.inBoxes(48.857, 2.352))
    assertFalse(AvalancheRegions.inBoxes(50.629, 3.057))
    assertFalse(AvalancheRegions.inBoxes(44.838, -0.579))
  }

  @Test(timeout = 10_000)
  fun `avalancheOfPlace handles cell_regions hit, null region for BRA vs SLF, unavailable, empty and unknown fallback`() {
    val braCell =
      AvalancheRegions.AvalanchesAnswer(
        status = "active",
        coveredBy = "meteofrance_bra",
        regionName = "Thabor",
        maxLevel = 3,
        validUntilUtc = 1000L,
        cellRegions =
          listOf(
            AvalancheRegions.CellRegion("FR-BRA-13", "Thabor", "meteofrance_bra", "active", 3, 1000L),
            AvalancheRegions.CellRegion("FR-BRA-17", "Queyras", "meteofrance_bra", "active", 2, 2000L),
            AvalancheRegions.CellRegion("FR-BRA-16", "Oisans", "meteofrance_bra", "unavailable", null, null),
          ),
      )

    assertEquals(Avalanche("active", 2, 2000L, "Queyras"), AvalancheRegions.avalancheOfPlace(braCell, "FR-BRA-17"))
    assertEquals(Avalanche("active", 3, 1000L, "Thabor"), AvalancheRegions.avalancheOfPlace(braCell, "FR-BRA-13"))
    assertNull(AvalancheRegions.avalancheOfPlace(braCell, "FR-BRA-16"))
    assertNull(AvalancheRegions.avalancheOfPlace(braCell, null))
    assertEquals(Avalanche("active", 3, 1000L, "Thabor"), AvalancheRegions.avalancheOfPlace(braCell, "FR-BRA-99"))

    val slfCell = braCell.copy(coveredBy = "slf_avalanche", regionName = "Davos")
    assertNotNull(AvalancheRegions.avalancheOfPlace(slfCell, null))
    assertEquals("Davos", AvalancheRegions.avalancheOfPlace(slfCell, null)!!.regionName)

    val emptyCell = braCell.copy(cellRegions = emptyList(), regionName = "Mont-Blanc")
    assertEquals("Mont-Blanc", AvalancheRegions.avalancheOfPlace(emptyCell, null)!!.regionName)
  }

  @Test(timeout = 10_000)
  fun `nodeNearBorder flags French nodes sitting on a contour and skips interior Cauterets`() {
    val edgeNodes = listOf(45.09 to 5.68, 45.23 to 5.85, 45.28 to 6.20, 45.40 to 6.35)
    for ((lat, lon) in edgeNodes) {
      assertTrue("Expected edge node ($lat, $lon) to be flagged near border", AvalancheRegions.nodeNearBorder(outlines, lat, lon))
    }
    assertTrue(AvalancheRegions.nodeNearBorder(outlines, 44.90, 6.64))
    assertTrue(AvalancheRegions.nodeNearBorder(outlines, 45.60, 5.88))
    assertFalse(AvalancheRegions.nodeNearBorder(outlines, 42.89, -0.11))
  }

  @Test(timeout = 10_000)
  fun `nodeNearBorder reaches a node 0_0096 deg from an outline, not one 0_0136 deg away`() {
    val all = outlines.euregio + outlines.bra
    fun nearest(lat: Double, lon: Double) = all.minOf { GeoGeometry.polygonsDistanceDeg(it.polygons, lat, lon) }
    // a node between half the reach and the reach: a place of its cell can still sit within the tolerance of a massif
    val near = nearest(44.90, 6.62)
    assertTrue("node 44.90/6.62 at $near deg", near > 0.008 && near < 0.012)
    assertTrue(AvalancheRegions.nodeNearBorder(outlines, 44.90, 6.62))
    // a node beyond the reach: no place of its cell can
    val far = nearest(44.88, 6.64)
    assertTrue("node 44.88/6.64 at $far deg", far > AvalancheRegions.NODE_BORDER_REACH_DEG && far < 0.014)
    assertFalse(AvalancheRegions.nodeNearBorder(outlines, 44.88, 6.64))
  }

  @Test(timeout = 10_000)
  fun `parseAvalanches takes the bulletin in force, and keeps the end of an expired one when none is`() {
    val json =
      """
      {
        "status": "active",
        "covered_by": "meteofrance_bra",
        "region_name": "Thabor",
        "max_danger_level": 3,
        "bulletins": [
          {"bulletin_id": "expired-1", "is_expired": true, "valid_until": "2026-12-19T17:00:00Z"},
          {"bulletin_id": "active-2", "is_expired": false, "valid_until": "2026-12-20T17:00:00Z"}
        ],
        "cell_regions": [
          {
            "region_id": "FR-BRA-17",
            "region_name": "Queyras",
            "covered_by": "meteofrance_bra",
            "status": "active",
            "max_danger_level": 3,
            "bulletins": [
              {"bulletin_id": "expired-q", "is_expired": true, "valid_until": "2026-12-19T17:00:00Z"},
              {"bulletin_id": "active-q", "is_expired": false, "valid_until": "2026-12-20T17:00:00Z"}
            ]
          },
          {
            "region_id": "FR-BRA-13",
            "region_name": "Thabor",
            "covered_by": "meteofrance_bra",
            "status": "active",
            "max_danger_level": 3,
            "bulletins": [
              {"bulletin_id": "expired-t", "is_expired": true, "valid_until": "2026-12-19T17:00:00Z"}
            ]
          }
        ]
      }
      """.trimIndent()

    val parsed = AvalancheRegions.parseAvalanches(json)
    assertNotNull(parsed)
    val expectedActive = VigieParser.isoSeconds("2026-12-20T17:00:00Z")
    assertEquals(expectedActive, parsed!!.validUntilUtc)
    val queyras = parsed.cellRegions.first { it.regionId == "FR-BRA-17" }
    val thabor = parsed.cellRegions.first { it.regionId == "FR-BRA-13" }
    assertEquals(expectedActive, queyras.validUntilUtc)
    // all of Thabor's bulletins have expired: their end is kept (in the past), never dropped for an open bulletin
    assertEquals(VigieParser.isoSeconds("2026-12-19T17:00:00Z"), thabor.validUntilUtc)
  }
}

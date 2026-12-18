package fr.auxfilsdesidees.vigie.data

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Wherever the app works out the node of one of the API's grids (the cell of a town of the map, the cells of a route), it
 * promises the node of the API. The API's own `snap_to_grid` gave the nodes of the site's e2e/fixtures/grid-nodes.json
 * (scripts/grid-nodes.py): the towns of its list, the decimals half a step from a node and the floats next to them, the
 * poles, the antimeridian and zero. The test reads that very file, named by the Gradle test task (app/build.gradle.kts),
 * never a copy. Not one node may differ, and a node rounded again stays where it is.
 */
class GridNodesTest {
  /** A node, compared as the site's test compares them (`Object.is`): a data class's equality tells 0.0 from -0.0. */
  private data class Node(val lat: Double, val lon: Double)

  /** A point of the file (its group, its rank there, its label), and the API's node of it on each grid. */
  private class Vector(val group: String, val index: Int, val label: String, val lat: Double, val lon: Double, val n005: Node, val n001: Node)

  private val fixture: JsonObject by lazy {
    val path = requireNotNull(System.getProperty("vigie.gridNodes")) { "vigie.gridNodes is unset: the Gradle test task names e2e/fixtures/grid-nodes.json" }
    Json.parseToJsonElement(File(path).readText()).jsonObject
  }

  /** A label (the town's id, or empty), the point, then the node of the grid of 0.05 degree and that of 0.01 degree. */
  private val vectors: List<Vector> by lazy {
    fixture.getValue("groups").jsonObject.flatMap { (group, rows) ->
      rows.jsonArray.mapIndexed { i, row ->
        val v = row.jsonArray
        fun d(k: Int) = v[k].jsonPrimitive.double
        Vector(group, i, v[0].jsonPrimitive.content, d(1), d(2), Node(d(3), d(4)), Node(d(5), d(6)))
      }
    }
  }

  /** A key `lat,lon` read back as a node, so that a key compares like a node. */
  private fun fromKey(key: String): Node = key.split(',').let { (lat, lon) -> Node(lat.toDouble(), lon.toDouble()) }

  /** No vector may be put by [work] on another node than the API's ([api]); else how many, by group, and the first 8. */
  private fun assertNone(what: String, api: (Vector) -> Node, work: (Double, Double) -> Node) {
    val off = vectors.mapNotNull { v -> work(v.lat, v.lon).takeIf { it != api(v) }?.let { v to it } }
    val byGroup = off.groupingBy { it.first.group }.eachCount()
    val first = off.take(8).joinToString("") { (v, got) -> "\n  ${v.group} #${v.index} ${v.label} ${v.lat},${v.lon}: ${got.lat},${got.lon} → API ${api(v).lat},${api(v).lon}" }
    assertEquals("$what: ${off.size} of ${vectors.size} vectors on another node than the API's $byGroup$first\n", 0, off.size)
  }

  @Test
  fun `the file holds the API's nodes of both grids, the half-step cases and San Sebastian included`() {
    assertEquals(listOf(0.05, 0.01), fixture.getValue("steps").jsonArray.map { it.jsonPrimitive.double })
    assertTrue(fixture.getValue("groups").jsonObject.getValue("towns").jsonArray.size > 2000)
    assertTrue(vectors.size > 5000)
    fun at(lat: Double, lon: Double) = vectors.first { it.lat == lat && it.lon == lon }
    assertEquals(Node(-2.0, -2.0), at(-1.975, -1.975).n005)
    assertEquals(Node(3.1, 3.1), at(3.125, 3.125).n005)
    assertEquals(Node(43.3, -2.0), at(43.3128, -1.975).n005)
  }

  @Test
  fun `the one rule gives the API's node of both grids, never a negative zero`() {
    assertNone("Geo.gridNode, 0.05", { it.n005 }) { lat, lon -> Geo.gridNode(lat, lon, 0.05).let { (a, b) -> Node(a, b) } }
    assertNone("Geo.gridNode, 0.01", { it.n001 }) { lat, lon -> Geo.gridNode(lat, lon, 0.01).let { (a, b) -> Node(a, b) } }
    // A pair's equality is Double.equals, which tells 0.0 from -0.0: the API writes 0.0, never -0.0.
    assertEquals(0.0 to 0.0, Geo.gridNode(-0.004, -0.024, 0.05))
    assertEquals(0.0 to 0.0, Geo.gridNode(-0.0, -0.0, 0.01))
  }

  @Test
  fun `the cells of a route on the forecast grid are the API's nodes`() {
    assertNone("RouteMath.snapToGrid, 0.05", { it.n005 }) { lat, lon -> fromKey(RouteMath.snapToGrid(lat, lon, 0.05)) }
  }

  @Test
  fun `the cells of a route on the grid of the rain of the next hour are the API's nodes`() {
    assertNone("RouteMath.snapToGrid, 0.01", { it.n001 }) { lat, lon -> fromKey(RouteMath.snapToGrid(lat, lon, 0.01)) }
  }

  @Test
  fun `the cell of a town of the map is asked at the API's node`() {
    assertNone("TownWeather.cellOf, query", { it.n005 }) { lat, lon -> fromKey(TownWeather.cellOf(lat, lon).query) }
  }

  @Test
  fun `the cell of a town of the map holds the API's node`() {
    assertNone("TownWeather.cellOf, lat and lon", { it.n005 }) { lat, lon -> TownWeather.cellOf(lat, lon).let { Node(it.lat, it.lon) } }
  }

  @Test
  fun `a node rounded again stays where it is`() {
    val moved =
      vectors.flatMap { v ->
        listOfNotNull(
          "snapToGrid 0.05 ${v.n005}".takeIf { fromKey(RouteMath.snapToGrid(v.n005.lat, v.n005.lon, 0.05)) != v.n005 },
          "snapToGrid 0.01 ${v.n001}".takeIf { fromKey(RouteMath.snapToGrid(v.n001.lat, v.n001.lon, 0.01)) != v.n001 },
          "cellOf ${v.n005}".takeIf { fromKey(TownWeather.cellOf(v.n005.lat, v.n005.lon).query) != v.n005 },
        ).map { "\n  ${v.group} #${v.index} $it" }
      }
    assertEquals("${moved.size} nodes moved${moved.take(8).joinToString("")}\n", 0, moved.size)
  }

  @Test
  fun `San Sebastian, found by the place search, goes to the API's node`() {
    // The API: (43.3, -2.0) and (43.31, -1.98). A position half a step from two nodes went to the other one of 0.05 degree.
    assertEquals("43.3,-2", RouteMath.snapToGrid(43.3128, -1.975, 0.05))
    assertEquals("43.31,-1.98", RouteMath.snapToGrid(43.3128, -1.975, 0.01))
    assertEquals("43.3,-2", TownWeather.cellOf(43.3128, -1.975).query)
  }
}

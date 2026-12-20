package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.notify.Bells
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * PR E — Ensures no outgoing request or notification-place payload carries more than 2 decimal places
 * (0.01° grid node, ~1 km, aligned with AGENTS.md rule 6 and ADR 0092) and verifies department-boundary
 * behaviour on recorded French warnings (`e2e/fixtures/warnings-FR.json`).
 */
class CoordinatePrivacyTest {
  private val rawLat = 47.7486
  private val rawLon = -3.3742
  private val place = Place("Home", rawLat, rawLon, "Bretagne")
  private val fineCoord = Regex("""(?:^|[?&])(?:lat|lon|near_lat|near_lon)=([-]?\d+\.\d{3,})(?:&|$)""")
  private val fineAtOrBbox = Regex("""(?:^|[?&])(?:at|bbox)=([^&]+)""")
  private val tooManyDecimals = Regex("""[-]?\d+\.\d{3,}""")

  @Test
  fun `no outgoing request URL or bell place payload carries more than 2 decimals`() = runTest {
    val asked = mutableListOf<String>()
    val stub: suspend (String) -> String = { url ->
      asked += url
      when {
        url.contains("/v1/point") -> """{"server_utc":1,"utc_offset_s":0,"current":{},"hourly":[],"daily":[]}"""
        url.contains("/v1/vigilances") -> """{"alerts":[]}"""
        url.contains("/v1/surf/spots/") -> """{"spot":{"id":"s","name":"S","lat":$rawLat,"lon":$rawLon},"hourly":[]}"""
        url.contains("/v1/activities/overview") -> """{"spots":[]}"""
        url.contains("/v1/activities/") -> """{"activities":[]}"""
        url.contains("/data/places.json") -> """{"places":[]}"""
        url.contains("/v1/ski/areas") -> """{"areas":[]}"""
        url.contains("/data/wind.json") -> """{"points":[]}"""
        else -> "{}"
      }
    }

    val repo = VigieRepository("https://api.test", "https://site.test", fetch = stub)
    repo.load(place, listOf("spot-1"))
    repo.nearestPlace(rawLat, rawLon)

    val seaMap = SeaMapReader("https://api.test", "https://site.test", fetch = stub)
    seaMap.point(place)
    seaMap.skiAreas(GeoBox(rawLon - 0.1234, rawLat - 0.1234, rawLon + 0.1234, rawLat + 0.1234))
    seaMap.wind(GeoBox(rawLon - 0.1234, rawLat - 0.1234, rawLon + 0.1234, rawLat + 0.1234))

    val beach = BeachReader("https://api.test", fetch = stub)
    beach.read("spot-1")

    val nearBeach = NearBeach("b-1", "Plage", rawLat, rawLon, sea = true, distanceKm = 1.0)
    val skiArea = SkiArea("a-1", "Station", rawLat, rawLon, 2.0, 1400, 2200, 10)
    asked += listOf(
      NearbyReader.beaches("https://api.test", rawLat, rawLon).second,
      NearbyReader.areas("https://api.test", rawLat, rawLon).second,
      NearbyReader.placeSea("https://api.test", rawLat, rawLon).second,
      NearbyReader.beach("https://api.test", nearBeach).second,
      NearbyReader.tide("https://api.test", nearBeach).second,
      NearbyReader.bathing("https://api.test", nearBeach).second,
      NearbyReader.height("https://api.test", skiArea, 2200).second,
      NearbyReader.avalanches("https://api.test", skiArea).second,
      PlaceAsks.normals("https://api.test", rawLat, rawLon).second,
      PlaceAsks.recent("https://api.test", rawLat, rawLon).second,
      PlaceAsks.water("https://api.test", rawLat, rawLon).second,
      PlaceAsks.risks("https://api.test", rawLat, rawLon).second,
      PlaceAsks.eclipses("https://api.test", rawLat, rawLon).second,
      PlaceAsks.eclipse("https://api.test", "2027-08-02", rawLat, rawLon).second,
      PlaceAsks.sargassum("https://api.test", rawLat, rawLon).second,
      PlaceAsks.snow("https://api.test", skiArea, 1400, 2200).second,
      TownWeather.url("https://site.test", listOf(TownWeather.cellOf(rawLat, rawLon))),
    )

    val offenders = mutableListOf<String>()
    for (url in asked) {
      val query = url.substringAfter('?', "")
      if (fineCoord.containsMatchIn(query)) offenders += "URL>2dec: $url"
      fineAtOrBbox.findAll(query).forEach { m ->
        if (tooManyDecimals.containsMatchIn(m.groupValues[1])) offenders += "URL(at/bbox)>2dec: $url"
      }
    }

    val choices =
      Choices(listOf(FollowedPlace(place, emptyList())), 0)
        .bell(0, Bell.ORANGE)
        .rain(0, RainAlert(15))
        .gusts(0, GustAlert(80))
        .hail(0, HailAlert())
        .aurora(0, AuroraAlert())
    val bellBody = Json.parseToJsonElement(Bells.body("tok", "Europe/Paris", choices.sent)).jsonObject
    bellBody["places"]?.jsonArray?.forEach { el ->
      val o = el.jsonObject
      checkJsonCoord(o, "Bells.body", offenders)
    }
    val bellRules = Json.parseToJsonElement(Bells.rules(choices)).jsonObject
    bellRules["rules"]?.jsonArray?.forEach { el ->
      val o = el.jsonObject
      if (o.containsKey("lat")) checkJsonCoord(o, "Bells.rules(${o["kind"]?.jsonPrimitive?.content})", offenders)
    }

    assertTrue("Found coordinates with more than 2 decimals:\n${offenders.joinToString("\n")}", offenders.isEmpty())
  }

  private fun checkJsonCoord(obj: JsonObject, label: String, offenders: MutableList<String>) {
    for (key in listOf("lat", "lon")) {
      val raw = obj[key]?.jsonPrimitive?.content ?: continue
      if (tooManyDecimals.containsMatchIn(raw)) offenders += "$label.$key=$raw"
    }
  }

  @Test
  fun `0_01 degree node keeps interior department warnings and documents border flip on warnings-FR fixture`() {
    val file = File("../../e2e/fixtures/warnings-FR.json")
    assertTrue("Missing fixture ${file.absolutePath}", file.exists())
    val root = Json.parseToJsonElement(file.readText()).jsonObject
    val features = root["features"]!!.jsonArray
    fun deptAt(lat: Double, lon: Double): Pair<String, String>? {
      for (el in features) {
        val f = el.jsonObject
        val geom = f["geometry"]?.jsonObject ?: continue
        val type = geom["type"]?.jsonPrimitive?.content ?: continue
        if (type != "Polygon" && type != "MultiPolygon") continue
        val props = f["properties"]!!.jsonObject
        val desc = props["area"]?.jsonObject?.get("description")?.jsonPrimitive?.content ?: continue
        if (desc != "Haute-Corse" && desc != "Corse-du-Sud") continue
        if (geomHolds(geom, lon, lat)) {
          val level = props["level"]?.jsonPrimitive?.content.orEmpty()
          return desc to level
        }
      }
      return null
    }

    // Interior points stay in their department after snapping to 0.01°.
    val (corteLat, corteLon) = Geo.gridNode(42.3061, 9.1502, 0.01)
    assertEquals(deptAt(42.3061, 9.1502), deptAt(corteLat, corteLon))
    assertEquals("Haute-Corse" to "RED", deptAt(corteLat, corteLon))

    val (sarteneLat, sarteneLon) = Geo.gridNode(41.621, 8.974, 0.01)
    assertEquals(deptAt(41.621, 8.974), deptAt(sarteneLat, sarteneLon))
    assertEquals("Corse-du-Sud" to "ORANGE", deptAt(sarteneLat, sarteneLon))

    // Near the Haute-Corse / Corse-du-Sud border (~550 m band), snapping to 0.01° can flip department.
    val rawBorder = deptAt(41.836, 9.286)
    val (bLat, bLon) = Geo.gridNode(41.836, 9.286, 0.01)
    val snappedBorder = deptAt(bLat, bLon)
    assertEquals("Corse-du-Sud" to "ORANGE", rawBorder)
    assertEquals("Haute-Corse" to "RED", snappedBorder)
  }

  private fun ringHolds(ring: JsonArray, lon: Double, lat: Double): Boolean {
    var inside = false
    var j = ring.size - 1
    for (i in 0 until ring.size) {
      val pi = ring[i].jsonArray
      val pj = ring[j].jsonArray
      val xi = pi[0].jsonPrimitive.double
      val yi = pi[1].jsonPrimitive.double
      val xj = pj[0].jsonPrimitive.double
      val yj = pj[1].jsonPrimitive.double
      if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
      j = i
    }
    return inside
  }

  private fun geomHolds(geom: JsonObject, lon: Double, lat: Double): Boolean {
    val type = geom["type"]!!.jsonPrimitive.content
    val coords = geom["coordinates"]!!.jsonArray
    return when (type) {
      "Polygon" ->
        ringHolds(coords[0].jsonArray, lon, lat) && (1 until coords.size).none { ringHolds(coords[it].jsonArray, lon, lat) }
      "MultiPolygon" ->
        coords.any { p ->
          val poly = p.jsonArray
          ringHolds(poly[0].jsonArray, lon, lat) && (1 until poly.size).none { ringHolds(poly[it].jsonArray, lon, lat) }
        }
      else -> false
    }
  }
}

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
 * The point of a place (where the phone is, a place kept, a point held on the map) never leaves the phone with more than two
 * decimals: the node of the 0.01° grid that holds it, about 1 km (AGENTS.md rule 6, vigie-api ADR 0092), in every request and in
 * what the bells tell the server. The point of a beach, a spot or a ski area of the public lists is not the phone's: it leaves as
 * the list gives it, because the API finds the massif of an area on it. The last test shows on recorded French warnings
 * (`e2e/fixtures/warnings-FR.json`) what the node costs next to the limit of two departments.
 */
class CoordinatePrivacyTest {
  private val rawLat = 47.7486
  private val rawLon = -3.3742
  private val place = Place("Home", rawLat, rawLon, "Bretagne")
  private val fineCoord = Regex("""(?:^|[?&])(?:lat|lon|near_lat|near_lon)=([-]?\d+\.\d{3,})(?:&|$)""")
  private val fineAtOrBbox = Regex("""(?:^|[?&])(?:at|bbox)=([^&]+)""")
  private val tooManyDecimals = Regex("""[-]?\d+\.\d{3,}""")

  // A beach and a ski area as the public lists give them (Biarritz, Aussois): their points say which one is read.
  private val listedBeach = NearBeach("b-1", "Plage", 43.5074, -1.5375, sea = true, distanceKm = 1.0)
  private val listedArea = SkiArea("aussois", "Aussois", 45.2513, 6.7391, 2.0, 1500, 2750, 10)
  private val listedPoints = setOf("43.5074", "-1.5375", "45.2513", "6.7391")

  @Test
  fun `no request and no bell carries the point of a place with more than 2 decimals`() = runTest {
    val asked = mutableListOf<String>()
    val stub: suspend (String) -> String = { url ->
      asked += url
      when {
        url.contains("/v1/point") -> """{"server_utc":1,"utc_offset_s":0,"current":{},"hourly":[],"daily":[]}"""
        url.contains("/v1/vigilances") -> """{"alerts":[]}"""
        url.contains("/v1/surf/spots/") -> """{"spot":{"id":"s","name":"S","lat":${listedBeach.lat},"lon":${listedBeach.lon}},"hourly":[]}"""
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

    val nearBeach = listedBeach
    val skiArea = listedArea
    asked += listOf(
      NearbyReader.beaches("https://api.test", rawLat, rawLon).second,
      NearbyReader.areas("https://api.test", rawLat, rawLon).second,
      NearbyReader.placeSea("https://api.test", rawLat, rawLon).second,
      NearbyReader.beach("https://api.test", nearBeach).second,
      NearbyReader.tide("https://api.test", nearBeach, 1_798_479_600).second,
      NearbyReader.bathing("https://api.test", nearBeach).second,
      NearbyReader.height("https://api.test", skiArea, 2200).second,
      NearbyReader.avalanches("https://api.test", skiArea).second,
      PlaceAsks.normals("https://api.test", rawLat, rawLon, 1037.0).second,
      PlaceAsks.recent("https://api.test", rawLat, rawLon).second,
      PlaceAsks.water("https://api.test", rawLat, rawLon).second,
      PlaceAsks.risks("https://api.test", rawLat, rawLon).second,
      PlaceAsks.eclipses("https://api.test", rawLat, rawLon).second,
      PlaceAsks.eclipse("https://api.test", "2027-08-02", rawLat, rawLon).second,
      PlaceAsks.sargassum("https://api.test", rawLat, rawLon).second,
      PlaceAsks.snow("https://api.test", skiArea, 1400, 2200).second,
      VigieRepository.avalanchesUrl("https://api.test", place),
      TownWeather.url("https://site.test", listOf(TownWeather.cellOf(rawLat, rawLon))),
    )

    val offenders = mutableListOf<String>()
    for (url in asked) {
      val query = url.substringAfter('?', "")
      // A fine coordinate is only ever that of a listed beach, spot or area, never one worked out from the place.
      fineCoord.findAll(query).forEach { m -> if (m.groupValues[1] !in listedPoints) offenders += "URL>2dec: $url" }
      fineAtOrBbox.findAll(query).forEach { m ->
        if (tooManyDecimals.containsMatchIn(m.groupValues[1])) offenders += "URL(at/bbox)>2dec: $url"
      }
      if ("47.7486" in url || "3.3742" in url) offenders += "URL with the point of the place: $url"
    }
    // The requests the place's own point goes in were all asked: the list above is not empty of them.
    assertTrue(asked.any { it.startsWith("https://api.test/v1/vigilances?lat=47.75&lon=-3.37") })
    assertTrue(asked.any { it.startsWith("https://api.test/v1/point?lat=47.75&lon=-3.37&cell=0.01") })
    assertTrue("https://api.test/v1/risks/place?lat=47.75&lon=-3.37" in asked)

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

  @Test
  fun `a beach and a ski area are read at the point the public list gives for them`() {
    // Aussois lies in the massif of the Vanoise; the node a kilometre away (45.25, 6.74) lies in the Haute-Maurienne, whose
    // avalanche bulletin and snow the API would give instead (so does La Sambuy: Bauges at its point, Aravis at its node).
    assertEquals("https://api.test/v1/avalanches?lat=45.2513&lon=6.7391", NearbyReader.avalanches("https://api.test", listedArea).second)
    // In France that of Météo-France alone: beside the border the API gives that of Switzerland first.
    assertEquals(
      "https://api.test/v1/avalanches?lat=45.2513&lon=6.7391&source=meteofrance", // vie-privee-ok: a ski area of the public list
      NearbyReader.avalanches("https://api.test", listedArea.copy(country = "FR")).second,
    )
    assertEquals(
      "https://api.test/v1/snow/depth?lat=45.2513&lon=6.7391&base_m=1500&top_m=2750",
      PlaceAsks.snow("https://api.test", listedArea, 1500, 2750).second,
    )
    assertEquals("snow_45.2513_6.7391_1500_2750", PlaceAsks.snow("https://api.test", listedArea, 1500, 2750).first)
    assertEquals("https://api.test/v1/point?lat=45.2513&lon=6.7391&compact=false&elevation=2750", NearbyReader.height("https://api.test", listedArea, 2750).second)
    assertEquals("https://api.test/v1/point?lat=43.5074&lon=-1.5375&compact=false&marine=true", NearbyReader.beach("https://api.test", listedBeach).second)
    // At 17:40 UTC on 28/12/2026: from 18 hours before the hour it is, for the coefficient of the tide that falls.
    assertEquals(
      "https://api.test/v1/tides?lat=43.5074&lon=-1.5375&start=2026-12-27T23:00:00Z&days=1.75&interval_minutes=60", // vie-privee-ok: a beach of the public list
      NearbyReader.tide("https://api.test", listedBeach, 1_798_479_600).second,
    )
    assertEquals(
      "https://api.test/v1/sea/places?type=bathing&near_lat=43.5074&near_lon=-1.5375&radius_km=2&limit=20",
      NearbyReader.bathing("https://api.test", listedBeach).second,
    )
    // What is around a place, and its sea, are asked at the node of the place.
    assertEquals("https://api.test/v1/beaches?near_lat=47.75&near_lon=-3.37&radius_km=14&limit=50", NearbyReader.beaches("https://api.test", rawLat, rawLon).second)
    assertEquals("https://api.test/v1/ski/areas?near_lat=47.75&near_lon=-3.37&radius_km=15&limit=30", NearbyReader.areas("https://api.test", rawLat, rawLon).second)
    assertEquals("https://api.test/v1/point?lat=47.75&lon=-3.37&compact=false&marine=true", NearbyReader.placeSea("https://api.test", rawLat, rawLon).second)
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

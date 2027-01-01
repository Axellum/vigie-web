package fr.auxfilsdesidees.vigie.data

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The answers of the beaches around and of Pistes, read and kept: made-up places in the shape of the API's answers. */
class NearbyTest {
  private class Memory : Shelf {
    val texts = linkedMapOf<String, String>()

    override fun read(name: String) = texts[name]

    override fun write(name: String, text: String) {
      texts[name] = text
    }

    override fun delete(name: String) {
      texts.remove(name)
    }

    override fun names() = texts.keys.toList()
  }

  private class Prefs : KeyValue {
    val map = mutableMapOf<String, String>()

    override fun read(key: String) = map[key]

    override fun write(key: String, value: String) {
      map[key] = value
    }
  }

  private val beaches =
    """{"count":3,"beaches":[
      {"id":"beach-far-1","name":"Plage du Lac","lat":10.05,"lon":-60.0,"water":"lake","distance_km":5.6,"source":"osm","ref":"way/1"},
      {"id":"beach-near-2","name":"Plage de l'Anse","lat":9.99,"lon":-60.0,"water":"sea","distance_km":1.1,"source":"ign","ref":"x"},
      {"id":"broken","name":null,"lat":10.0,"lon":-60.0,"water":"sea","distance_km":0.5}
    ],"attribution":"OSM and IGN"}"""

  private val areas =
    """{"count":1,"areas":[{"id":"ski-col-1","name":"Le Col (Bourg)","lat":45.0,"lon":6.0,"bbox":[5.9,44.9,6.1,45.1],"distance_km":2.4,
      "foot_m":1200,"top_m":2600,"lifts":9,"lift_kinds":{"drag":3,"chair":5,"gondola":1,"other":0}}],"attribution":"OSM"}"""

  private val avalanches =
    """{"status":"active","region_name":"Massif","max_danger_level":3,"attribution":"Météo-France, BRA","bulletins":[{
      "publication_time":"2026-11-28T14:56:00Z","valid_until":"2026-11-29T17:00:00Z","max_danger_level":3,
      "regions":[{"region_id":"R","name":"Massif"}],
      "danger_ratings":[{"level":2,"elevation":{"lower_bound":null,"upper_bound":3000}},{"level":3,"elevation":{"lower_bound":3000,"upper_bound":null}}],
      "avalanche_problems":[{"problem_type":"wind_slab","aspects":["N","NE"]},{"problem_type":"wet_snow","aspects":["S"]}],
      "avalanche_activity_highlights":"Above 3000 m, considerable.","snowpack_highlights":"  ",
      "tendency":[{"valid_from":"2026-11-29T23:00:00Z","highlights":"Indice de risque limité"}],
      "bulletin_url":"https://example.org/bra"}]}"""

  @Test
  fun `the beaches come nearest first, by the sea or not, a beach without a name left out`() {
    val c = NearbyParser.beaches(beaches)
    assertEquals(listOf("beach-near-2", "beach-far-1"), c.items.map { it.id })
    assertTrue(c.items[0].sea)
    assertFalse(c.items[1].sea)
    assertEquals("OSM and IGN", c.attribution)
  }

  @Test
  fun `the sea is told at a beach on the open sea, and as before where the answer does not judge the beach`() {
    fun beach(water: String, rest: String) =
      NearbyParser.beaches("""{"beaches":[{"id":"b","name":"Plage","lat":43.6,"lon":-1.4,"water":"$water","distance_km":1.0$rest}]}""").items.single()
    fun french(exposure: String) = beach("sea", ""","country":"FR","exposure":$exposure""")
    assertEquals(listOf(true, false, false), listOf("\"open\"", "\"sheltered\"", "null").map { french(it).tellsSea })
    assertTrue("an API without the field", beach("sea", ""","country":"FR"""").tellsSea)
    assertTrue("another country, not judged", beach("sea", ""","country":"ES","exposure":null""").tellsSea)
    assertFalse("a lake", beach("inland", ""","country":"FR","exposure":null""").tellsSea)
  }

  @Test
  fun `an area has its lifts by kind and its heights`() {
    val a = NearbyParser.areas(areas).items.single()
    assertEquals(1200, a.footM)
    assertEquals(2600, a.topM)
    assertEquals(9, a.lifts)
    assertEquals(listOf(1, 5, 3), listOf(a.gondolas, a.chairs, a.drags))
  }

  @Test
  fun `the bulletin gives the level at a height, its problems and its trend`() {
    val b = NearbyParser.bulletin(avalanches)!!
    assertEquals("Massif", b.region)
    assertEquals(2, b.levelAt(2600))
    assertEquals(3, b.levelAt(3000))
    assertEquals(listOf("wind_slab", "wet_snow"), b.problems.map { it.type })
    assertEquals(listOf("N", "NE"), b.problems[0].aspects)
    assertEquals("Above 3000 m, considerable.", b.activity)
    assertNull(b.snowpack) // blank: nothing to quote
    assertEquals("Indice de risque limité", b.trend.single().text)
    assertEquals(1795877760L, b.publishedUtc)
    assertEquals("https://example.org/bra", b.url)
  }

  @Test
  fun `every bulletin of the answer says its danger and when it holds, one without an end a day and two hours`() {
    val b =
      NearbyParser.bulletin(
        """{"status":"active","bulletins":[{"max_danger_level":2,"valid_from":"2027-01-14T00:00:00Z","valid_until":"2027-01-14T17:00:00Z"},
        {"max_danger_level":3,"valid_from":"2027-01-14T00:00:00Z","valid_until":null},{"max_danger_level":null,"valid_from":null,"valid_until":null}]}"""
      )!!
    val from = 1799884800L
    assertEquals(listOf(Danger(2, from, from + 17 * 3600), Danger(3, from, from + 26 * 3600), Danger(null, null, null)), b.dangers)
  }

  @Test
  fun `no bulletin where no service covers the point`() {
    assertNull(NearbyParser.bulletin("""{"status":"not_covered","bulletins":[]}"""))
  }

  @Test
  fun `the bounds of an EAWS bulletin are strings of digits, the treeline has no height`() {
    // As the API gives a bulletin of the Euregio (Tyrol) and the card reads it (`boundText`).
    val eaws =
      """{"status":"active","covered_by":"euregio_avalanche","bulletins":[{"max_danger_level":3,"regions":[{"name":"Glockturm Group"}],
        "danger_ratings":[{"main_value":"moderate","level":2,"valid_time_period":"all_day","elevation":{"lower_bound":null,"upper_bound":"2600"}},
        {"main_value":"considerable","level":3,"valid_time_period":"all_day","elevation":{"lower_bound":"2600","upper_bound":null}},
        {"main_value":"low","level":1,"valid_time_period":"all_day","elevation":{"lower_bound":null,"upper_bound":"treeline"}}],
        "avalanche_problems":[]}]}"""
    val b = NearbyParser.bulletin(eaws)!!
    assertEquals(listOf(DangerBand(2, null, 2600), DangerBand(3, 2600, null), DangerBand(1, null, null)), b.bands)
  }

  @Test
  fun `the tide says the next waters, the bathing water is the nearest site within a kilometre`() {
    val t = NearbyParser.tide("""{"now":{"time_utc":1,"height_m":0.2,"trend":"rising","next_high":{"time_utc":5000,"kind":"high","height_m":2.0},"next_low":{"time_utc":9000,"kind":"low","height_m":-2.0}},"coefficients_estimated":[{"brest_high_water_utc":4000,"value":85}]}""")!!
    assertEquals(true, t.rising)
    assertEquals(5000L, t.nextHigh)
    assertEquals(85, t.coefficient)
    assertNull(t.model) // an answer from before the field
    // Dunkerque on 28/12/2026 at 17 h: the low water of 22 h 52 falls from a high water of Brest 14 h 57 before it (94), not 2 h 29 (84).
    fun falling(coefficients: String) =
      NearbyParser.tide("""{"now":{"trend":"falling","next_high":{"time_utc":1798514400},"next_low":{"time_utc":1798494720}},"coefficients_estimated":[$coefficients]}""")!!.coefficient
    assertEquals(94, falling("""{"brest_high_water_utc":1798440900,"value":94},{"brest_high_water_utc":1798485780,"value":84}"""))
    assertNull("not in the answer: nothing said", falling("""{"brest_high_water_utc":1798485780,"value":84}"""))
    assertEquals("FES2022b + REFMAR", NearbyParser.tide("""{"model":" FES2022b + REFMAR ","now":{"trend":"falling"}}""")!!.model)
    assertEquals("FES2022b", NearbyParser.tide("""{"model":"FES2022b","now":{"trend":"rising"}}""")!!.model)
    assertNull(NearbyParser.tide("""{"model":"","now":{"trend":"rising"}}""")!!.model)
    // The answer's credit of the tide, kept for its links (`attribution` of `/v1/tides`); none when it gives none.
    assertEquals("FES2022, AVISO (https://doi.org/x)", NearbyParser.tide("""{"attribution":" FES2022, AVISO (https://doi.org/x) ","now":{"trend":"rising"}}""")!!.attribution)
    assertNull(NearbyParser.tide("""{"model":"FES2022b","now":{"trend":"rising"}}""")!!.attribution)
    assertNull(NearbyParser.tide("""{"attribution":" ","now":{"trend":"rising"}}""")!!.attribution)
    val sites =
      """{"places":[{"type":"bathing","quality":"good","lat":47.005,"lon":-3.0},{"type":"bathing","quality":"poor","lat":47.02,"lon":-3.0},{"type":"harbour","lat":47.0,"lon":-3.0}]}"""
    assertEquals("good", NearbyParser.bathingQuality(sites, 47.0, -3.0))
    assertNull(NearbyParser.bathingQuality(sites, 47.2, -3.0))
  }

  @Test
  fun `the bathing water is asked in mainland France and in the five overseas departments only`() {
    assertTrue(NearbyParser.hasBathingSites(47.0, -3.0)) // Brittany
    assertTrue(NearbyParser.hasBathingSites(14.44, -60.88)) // Sainte-Anne, Martinique
    assertTrue(NearbyParser.hasBathingSites(16.2, -61.5)) // Guadeloupe
    assertTrue(NearbyParser.hasBathingSites(-21.1, 55.5)) // La Réunion
    assertFalse(NearbyParser.hasBathingSites(-17.5, -149.5)) // Tahiti: not in the file
    assertFalse(NearbyParser.hasBathingSites(28.3, -16.5)) // Tenerife
  }

  @Test
  fun `the point reads its sea, its UV, its snow, its 0 degree and its height`() {
    val p =
      VigieParser.point(
        """{"server_utc":100,"utc_offset_s":0,"coordinates":{"lat":45.0,"lon":6.0,"elevation_m":2600},
        "current":{"temp_c":-8.0},
        "daily":[{"date":"2026-11-28","tmin":-13,"tmax":-1,"uv_max":1.5,"snowfall_cm":2.5}],
        "hourly":[{"time_utc":0,"temp_c":-8,"feels_like_c":-13.3,"freezing_level_m":3070}],
        "marine":{"wave_height_m":1.74,"wave_direction_deg":79,"wave_period_s":7.0,"swell_wave_height_m":1.48,"swell_wave_direction_deg":78,
          "swell_wave_period_s":6.3,"ocean_current_velocity_kmh":1.7,"ocean_current_direction_deg":257,"sea_surface_temperature_c":29.2,"attribution":"Open-Meteo"}}"""
      )
    assertEquals(2600.0, p.elevationM!!, 0.0)
    assertEquals(1.5, p.days[0].uvMax!!, 0.0)
    assertEquals(2.5, p.days[0].snowfallCm!!, 0.0)
    assertEquals(3070.0, p.hours[0].freezingLevelM!!, 0.0)
    assertEquals(-13.3, p.hours[0].feelsLikeC!!, 0.0)
    val m = p.marine!!
    assertEquals(1.74, m.waveM!!, 0.0)
    assertEquals(257.0, m.currentToDeg!!, 0.0)
    assertEquals(29.2, m.waterC!!, 0.0)
    // A marine block with neither waves nor water is no sea.
    assertNull(VigieParser.point("""{"server_utc":1,"marine":{"stale":true}}""").marine)
  }

  @Test
  fun `a read is kept with its time and read back, the point waits at the gate, old copies go`() = runTest {
    var now = 1_000_000L
    val shelf = Memory()
    val asked = mutableListOf<String>()
    val gate = PointGate(max = 1, clock = { now }, sleep = { ms -> now += ms })
    val reader = NearbyReader("https://api", shelf, gate, clock = { now }, fetch = { url -> asked += url; "text of $url" })
    val (name, url) = NearbyReader.beaches("https://api", 47.123456, -3.98765)
    assertEquals("https://api/v1/beaches?near_lat=47.12&near_lon=-3.99&radius_km=14&limit=50", url)
    val got = reader.read(name, url)
    assertEquals(1000L, got.readUtc)
    assertEquals(got, reader.saved(name))
    // Two reads of `/v1/point` with a share of one a minute: the second waits a minute.
    val sea = "sea" to "https://api/v1/point?lat=47.12&lon=-3.98"
    reader.read(sea.first, sea.second)
    reader.read(sea.first, sea.second)
    assertEquals(1_060_000L, now)
    now += 3 * 86_400_000L
    reader.read("fresh", "https://api/v1/ski/areas?near_lat=1&near_lon=1")
    reader.prune()
    assertEquals(listOf("fresh"), shelf.names())
  }

  @Test
  fun `the warnings of a followed beach keep those of a source that is silent`() = runTest {
    fun answer(status: String, warnings: String = "") =
      """{"server_utc":1000,"countries":["FR"],"coverage":[{"source":"meteofrance","country":"FR","status":"$status"}],"vigilances":[$warnings]}"""
    var said = answer("ok", """{"id":"w","source":"meteofrance","country":"FR","level":"ORANGE","phenomenon":"coastal","ends_utc":5000}""")
    val reader = NearbyReader("https://api", Memory(), PointGate(), clock = { 1_000_000L }, fetch = { said })
    val (name, url) = NearbyReader.followedWarnings("https://api", Place("Hossegor", 43.66, -1.44))
    suspend fun levels() = VigieParser.vigilances(reader.read(name, url).text).items.map { it.level to it.keptUtc }
    assertEquals(listOf<Pair<String?, Long?>>("ORANGE" to null), levels())
    said = answer("unavailable")
    repeat(2) { assertEquals(listOf<Pair<String?, Long?>>("ORANGE" to 1000L), levels()) }
    said = answer("ok")
    assertEquals(emptyList<Pair<String?, Long?>>(), levels())
  }

  @Test
  fun `two areas opened within a minute have both their ends at once, a third waits for the gate`() = runTest {
    var now = 1_000_000L
    val waited = mutableListOf<Long>()
    val gate = PointGate(max = NearbyReader.GATE, clock = { now }, sleep = { ms -> waited += ms; now += ms })
    val reader = NearbyReader("https://api", null, gate, clock = { now }, fetch = { url -> "text of $url" })
    val area = NearbyParser.areas(areas).items.single()
    fun ends(a: SkiArea) = listOf(NearbyReader.height("https://api", a, a.topM), NearbyReader.height("https://api", a, a.footM))
    // The first area, then a second one opened 14 seconds later, as on the phone: four reads of `/v1/point`, none waits.
    ends(area).forEach { (name, url) -> reader.read(name, url) }
    now += 14_000L
    ends(area.copy(id = "ski-col-2")).forEach { (name, url) -> reader.read(name, url) }
    assertEquals(emptyList<Long>(), waited)
    // A third area within the same minute still waits, until the first read leaves the window.
    val (name, url) = NearbyReader.height("https://api", area.copy(id = "ski-col-3"), area.topM)
    reader.read(name, url)
    assertEquals(listOf(46_000L), waited)
    assertEquals(1_060_000L, now)
  }

  @Test
  fun `a star keeps a beach in order, a second one lets it go`() {
    val kept = KeptNearby(Prefs())
    kept.toggle("a")
    kept.toggle("b")
    assertEquals(listOf("a", "b"), kept.load())
    assertEquals(listOf("b"), kept.toggle("a"))
  }
}

package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.Danger
import fr.auxfilsdesidees.vigie.data.Favourites
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.GoBeach
import fr.auxfilsdesidees.vigie.data.GoDangers
import fr.auxfilsdesidees.vigie.data.GoMountain
import fr.auxfilsdesidees.vigie.data.GoOrNot
import fr.auxfilsdesidees.vigie.data.GoWarning
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.StormAhead
import fr.auxfilsdesidees.vigie.data.TripSlot
import fr.auxfilsdesidees.vigie.data.TripWindow
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SceneWeather
import java.io.File
import java.time.Instant
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The cases of « J'y vais ou pas ? » shared with the site (`goOrNotCases.test.ts`): the same answer and the same words from the same data. */
class GoOrNotCasesTest {
  private val doc = Json.parseToJsonElement(File("../../e2e/fixtures/go-or-not.json").readText(Charsets.UTF_8)).jsonObject
  private val offset = requireNotNull(doc.num("utcOffsetS")).toInt()
  private val dayStart = requireNotNull(doc.num("dayStart")).toLong()
  private val base = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")).readText())

  @After
  fun french() = LangRes.french()

  private fun JsonObject.num(key: String): Double? = this[key]?.jsonPrimitive?.doubleOrNull

  private fun JsonObject.flag(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull

  private fun JsonObject.word(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull

  private fun JsonObject.list(key: String): List<JsonObject> = this[key]?.jsonArray?.map { it.jsonObject }.orEmpty()

  private fun at(h: Double): Long = dayStart + (h * 3600).toLong()

  private fun warnings(c: JsonObject): List<GoWarning> =
    c.list("warnings").map { GoWarning(it.word("level"), it.word("phenomenon"), null, it.num("from")?.let(::at), it.num("to")?.let(::at)) }

  private fun point(c: JsonObject): PointNow {
    val light = c["light"]?.jsonObject
    val hours =
      (0 until if (c.flag("hoursRead") == false) 0 else 48).map { h ->
        var hour = HourWeather(at(h.toDouble()), null, 0.0, null, 20.0, null, 1, light == null || (h % 24 >= requireNotNull(light.num("from")) && h % 24 < requireNotNull(light.num("to"))))
        c.list("hours").forEach { change ->
          val from = requireNotNull(change.num("from")).toInt()
          if (h >= from && h < requireNotNull(change.num("to")) && (h - from) % (change.num("every")?.toInt() ?: 1) == 0) {
            if ("precipMm" in change) hour = hour.copy(rainMm = change.num("precipMm"))
            if ("windGustKmh" in change) hour = hour.copy(gustKmh = change.num("windGustKmh"))
            if ("weatherCode" in change) hour = hour.copy(weatherCode = change.num("weatherCode")?.toInt())
            if ("feelsLikeC" in change) hour = hour.copy(feelsLikeC = change.num("feelsLikeC"))
            if ("tempC" in change) hour = hour.copy(tempC = change.num("tempC"))
          }
        }
        hour
      }
    return base.copy(
      utcOffsetS = offset,
      hours = hours,
      stormAhead = c["storms"]?.jsonObject?.let { StormAhead(requireNotNull(it.word("level")), it.num("peak")?.let(::at)) },
      rainSoon = requireNotNull(base.rainSoon).copy(wetNow = c.flag("wetNow") == true),
    )
  }

  /** The answer as the file writes it. */
  private fun told(a: GoAnswer): String {
    fun hour(t: Long) = (t - dayStart) / 3600.0
    return when (a) {
      is GoAnswer.Warned -> "warning ${a.warning.level}"
      is GoAnswer.Unknown -> "unknown ${a.what.name.lowercase()}"
      is GoAnswer.Yes -> "yes ${hour(a.fromUtc)} ${hour(a.toUtc)} ${a.rainUtc?.let(::hour)} ${a.mountain?.veryCold ?: a.cool}"
      is GoAnswer.Wait -> "wait ${a.minutes}"
      is GoAnswer.No -> "no ${a.why.name.lowercase()} ${a.level}"
      GoAnswer.Wet -> "wet"
      GoAnswer.Dry -> "dry"
    }
  }

  private fun written(a: JsonObject): String =
    when (val kind = a.word("kind")) {
      "warning" -> "warning ${a.word("level")}"
      "unknown" -> "unknown ${a.word("what")?.lowercase()}"
      "yes" -> "yes ${a.num("from")} ${a.num("to")} ${a.num("rainAt")} ${a.flag("veryCold") ?: a.flag("cool")}"
      "wait" -> "wait ${a["minutes"]?.jsonPrimitive?.intOrNull}"
      "no" -> "no ${a.word("why")} ${a["level"]?.jsonPrimitive?.intOrNull}"
      else -> "$kind"
    }

  private fun words(a: GoAnswer): List<String?> = GoWords.of(a, offset).let { listOf(it.head, it.line, it.more) }.map { it?.replace('\u00A0', ' ') }

  /** What is wrong with the answer [a] of the case [c]; null when nothing is. */
  private fun wrong(c: JsonObject, a: GoAnswer): String? {
    val said = mutableListOf(told(a) to written(c.getValue("answer").jsonObject))
    for ((lang, speak) in listOf("fr" to LangRes::french, "en" to LangRes::english)) {
      speak()
      said += "${words(a)}" to "${c.getValue(lang).jsonArray.map { it.jsonPrimitive.contentOrNull }}"
    }
    LangRes.french()
    return said.filter { it.first != it.second }.takeIf { it.isNotEmpty() }?.joinToString("; ", "${c["name"]}: ") { "${it.first}, not ${it.second}" }
  }

  private fun none(wrong: List<String>) = assertTrue(wrong.joinToString("\n"), wrong.isEmpty())

  @Test
  fun `a reading grows old at the same age as on the site`() {
    val ages = doc.getValue("ages").jsonObject
    for ((kind, max) in listOf("beach" to GoOrNot.BEACH_MAX_AGE_S, "trip" to GoOrNot.TRIP_MAX_AGE_S))
      for (age in ages.list(kind)) assertEquals("$kind $age", age.flag("old"), requireNotNull(age.num("s")) > max)
  }

  @Test
  fun `the beach answers the shared cases as the site`() {
    val cases = doc.list("beach")
    assertTrue(cases.size > 40)
    none(
      cases.mapNotNull { c ->
        val (h, min) = requireNotNull(c.word("now")).split(":").map { it.toInt() }
        val now = at(h.toDouble()) + min * 60
        val b = GoOrNot.beach(point(c), warnings(c), c.flag("warningsRead") != false, now, c.flag("old") == true)
        wrong(c, b.answer) ?: (if (b.tomorrow == (c.flag("tomorrow") == true)) null else "${c["name"]}: tomorrow ${b.tomorrow}") ?: wrongPicture(c, b, now)
      }
    )
    assertTrue(cases.count { "shown" in it } > 15)
  }

  /** What is wrong with the hour and the sky drawn beside the answer [b] of the case [c]; null when nothing is, or the case says nothing of it. */
  private fun wrongPicture(c: JsonObject, b: GoBeach, now: Long): String? {
    val shown = c["shown"]?.jsonObject ?: return null
    val p = point(c)
    val t = GoOrNot.shownAt(b, p, now)
    val said = "${(t - dayStart) / 3600.0} ${skyOf(DrawnScenes.weatherShown(b.answer, p.hours.firstOrNull { it.timeUtc == t }, GoOrNot.darkAt(warnings(c), t)))}"
    val written = "${shown.num("h")} ${shown.word("sky")}"
    return if (said == written) null else "${c["name"]}: drawn $said, not $written"
  }

  /** The hours of an end of the area of the case [c], [tempC] unless [key] says otherwise. */
  private fun end(c: JsonObject, key: String, tempC: Double): List<HourWeather> {
    val light = c["light"]?.jsonObject
    return (0 until 48).map { h ->
      var hour = HourWeather(at(h.toDouble()), tempC, 0.0, null, 20.0, null, 1, light == null || (h % 24 >= requireNotNull(light.num("from")) && h % 24 < requireNotNull(light.num("to"))), feelsLikeC = tempC)
      c.list(key).filter { h >= requireNotNull(it.num("from")) && h < requireNotNull(it.num("to")) }.forEach { change ->
        val known = setOf("from", "to", "precipMm", "windGustKmh", "weatherCode", "feelsLikeC", "tempC")
        assertTrue("${c["name"]}: ${change.keys}", known.containsAll(change.keys))
        if ("precipMm" in change) hour = hour.copy(rainMm = change.num("precipMm"))
        if ("windGustKmh" in change) hour = hour.copy(gustKmh = change.num("windGustKmh"))
        if ("weatherCode" in change) hour = hour.copy(weatherCode = change.num("weatherCode")?.toInt())
        if ("feelsLikeC" in change) hour = hour.copy(feelsLikeC = change.num("feelsLikeC"))
        if ("tempC" in change) hour = hour.copy(tempC = change.num("tempC"))
      }
      hour
    }
  }

  private fun dangers(c: JsonObject): GoDangers =
    when (val b = c["bulletins"]) {
      null -> GoDangers.Read(listOf(Danger(2, at(-8.0), at(18.0))))
      is JsonArray -> GoDangers.Read(b.map { it.jsonObject }.map { Danger(it.num("level")?.toInt(), it.num("from")?.let(::at), it.num("until")?.let(::at)) })
      else -> if (b.jsonPrimitive.content == "none") GoDangers.None else GoDangers.Unread
    }

  @Test
  fun `the mountain answers the shared cases as the site`() {
    val cases = doc.list("mountain")
    assertTrue(cases.size > 50)
    none(
      cases.mapNotNull { c ->
        val (h, min) = requireNotNull(c.word("now")).split(":").map { it.toInt() }
        val now = at(h.toDouble()) + min * 60
        val read = c.flag("endsRead") != false
        val (top, foot) = listOf("top" to -5.0, "foot" to 0.0).map { (key, tempC) -> if (read) end(c, key, tempC) else emptyList() }
        val b = GoMountain.answer(top, foot, { offset }, dangers(c), warnings(c), c.flag("warningsRead") != false, now, c.flag("old") == true)
        wrong(c, b.answer) ?: (if (b.tomorrow == (c.flag("tomorrow") == true)) null else "${c["name"]}: tomorrow ${b.tomorrow}") ?: wrongMountain(c, b, top, foot, now)
      }
    )
    assertTrue(cases.count { "shown" in it } > 8)
  }

  /** What is wrong with the hour and the sky a mountain is drawn at; null when nothing is, or the case says nothing of it. */
  private fun wrongMountain(c: JsonObject, b: GoBeach, top: List<HourWeather>, foot: List<HourWeather>, now: Long): String? {
    val shown = c["shown"]?.jsonObject ?: return null
    val t = GoMountain.shownAt(b, top, foot, now)
    fun point(hours: List<HourWeather>, m: Int) = base.copy(serverUtc = now, utcOffsetS = offset, hours = hours, elevationM = m.toDouble(), tempC = null, feelsLikeC = null, weatherCode = null, rainSoon = null)
    val w = DrawnScenes.mountainShown(b.answer, point(top, 2000), point(foot, 1000), 1000, 2000, null, t, now, GoOrNot.darkAt(warnings(c), t))
    val sky = if (w.snow > 0) "snow" else if (w.fog) "fog" else skyOf(w)
    val said = "${(t - dayStart) / 3600.0} $sky"
    val written = "${shown.num("h")} ${shown.word("sky")}"
    return if (said == written) null else "${c["name"]}: drawn $said, not $written"
  }

  @Test
  fun `the block tells of a mountain in the same months as the site`() {
    val cases = doc.getValue("snowSeason").jsonArray.map { it.jsonArray }
    assertTrue(cases.size > 5)
    for ((at, told) in cases) assertEquals("$at", told.jsonPrimitive.booleanOrNull, GoMountain.inSnowSeason(Instant.parse(at.jsonPrimitive.content).epochSecond))
  }

  @Test
  fun `the day after the clock changes is told by its own clock, as on the site`() {
    // Fine hours from 09:00 to 17:00 by the clock of the day, rain in all the others: an hour off, the answer would not be all the day.
    val cases = doc.list("clockChange")
    assertTrue(cases.size > 5)
    for (c in cases) {
      val now = Instant.parse(c.word("now")).epochSecond
      val nine = Instant.parse(c.word("nine")).epochSecond
      val hours =
        (-48L until 72).map { nine + it * 3600 }.map { HourWeather(it, 5.0, if (it in nine until nine + 8 * 3600) 0.0 else 1.0, null, 20.0, null, 1, true, feelsLikeC = 5.0) }
      val b = GoMountain.answer(hours, hours, GoMountain::offsetS, GoDangers.Read(listOf(Danger(2, null, nine + 9 * 3600))), emptyList(), true, now, false)
      val yes = b.answer as GoAnswer.Yes
      val from = maxOf(nine, now)
      assertEquals(c.word("name"), listOf(from, nine + 8 * 3600, c.flag("tomorrow")), listOf(yes.fromUtc, yes.toUtc, b.tomorrow))
      val said = GoWords.of(yes, GoMountain.offsetS(GoMountain.noonOf(b.dayStartUtc))).line?.replace('\u00A0', ' ')
      assertEquals(c.word("name"), c.word("fr"), said)
    }
  }

  @Test
  fun `the ski area answered for is that of the site`() {
    val (all, cases) = doc.getValue("areas").jsonObject.let { it.getValue("areas").jsonArray to it.getValue("cases").jsonArray.map { c -> c.jsonArray } }
    val areas = all.map { a -> a.point(from = 1).let { (lat, lon) -> SkiArea(a.jsonArray[0].jsonPrimitive.content, a.jsonArray[0].jsonPrimitive.content, lat, lon, 0.0, 1000.takeIf { a.jsonArray[3].jsonPrimitive.intOrNull != null }, 2000, null, country = "FR") } }
    assertTrue(cases.size > 5)
    none(
      cases.mapNotNull { c ->
        val place = c[1].point().let { (lat, lon) -> Place("", lat, lon) }
        val kept = c[2].jsonArray.map { it.point() }.map { (lat, lon) -> FollowedPlace(Place("", lat, lon), emptyList()) }
        val own = GoMountain.areaAt(place, areas)?.let { FollowedArea(it, "", starred = false) }
        val found = GoMountain.areaFor(place, own, Favourites.mountains(Choices(kept, 0), emptyList()) { areas })?.area?.name
        if (found == c[3].jsonPrimitive.contentOrNull) null else "${c[0]}: $found"
      }
    )
  }

  private fun skyOf(w: SceneWeather): String = if (w.storm) "storm" else if (w.rain > 0) "rain" else if (w.cloud > 0.9) "grey" else "dry"

  @Test
  fun `the sky beside a warning, on a fine day, is that of the site`() {
    val fine = HourWeather(at(14.0), 24.0, 0.0, 10.0, 20.0, null, 0, true)
    val cases = doc.getValue("skies").jsonArray.map { c -> c.jsonArray.map { it.jsonPrimitive.content } }
    assertTrue(cases.size > 5)
    for ((phenomenon, sky) in cases) assertEquals(phenomenon, sky, skyOf(DrawnScenes.weatherShown(GoAnswer.Warned(GoWarning("ORANGE", phenomenon, null, null, null)), fine)))
  }

  @Test
  fun `the block draws the beach the site draws`() {
    val cases = doc.getValue("drawn").jsonObject.getValue("cases").jsonArray.map { it.jsonArray }
    assertTrue(cases.size > 15)
    none(
      cases.mapNotNull { c ->
        val (lat, lon) = c.point(from = 1)
        val file = DrawnScenes.beachSeen(lat, lon)?.file
        if (file == c[3].jsonPrimitive.contentOrNull) null else "${c[0]}: $file"
      }
    )
  }

  @Test
  fun `a beach nothing was read of has the offset of its longitude, as on the site`() {
    val cases = doc.getValue("offsets").jsonArray.map { it.jsonArray }
    assertTrue(cases.size > 5)
    for (c in cases) assertEquals("${c[0]}", c[1].jsonPrimitive.intOrNull, GoOrNot.roughOffsetS(requireNotNull(c[0].jsonPrimitive.doubleOrNull)))
  }

  private fun JsonElement.point(from: Int = 0): Pair<Double, Double> = jsonArray.let { requireNotNull(it[from].jsonPrimitive.doubleOrNull) to requireNotNull(it[from + 1].jsonPrimitive.doubleOrNull) }

  @Test
  fun `the followed beach answered for is that of the site`() {
    val cases = doc.list("followed")
    assertTrue(cases.size > 6)
    none(
      cases.mapNotNull { c ->
        fun around(key: String, sea: Boolean) = c[key]?.jsonArray.orEmpty().mapIndexed { i, b -> b.point().let { (lat, lon) -> NearBeach("$key$i", "", lat, lon, sea, 0.0, sea) } }
        val beaches = around("beaches", sea = true) + around("lakes", sea = false)
        val kept = c.getValue("kept").jsonArray.map { k -> k.point(from = 1).let { (lat, lon) -> FollowedPlace(Place(k.jsonArray[0].jsonPrimitive.content, lat, lon), emptyList()) } }
        val (lat, lon) = c.getValue("place").point()
        val place = Place("", lat, lon)
        val found = GoOrNot.followedBeach(place, GoOrNot.atBeach(place, beaches), Favourites.beaches(Choices(kept, 0), emptyList(), emptyList()) { beaches })?.at?.name
        if (found == c.word("answer")) null else "${c["name"]}: $found"
      }
    )
  }

  @Test
  fun `a followed beach has the name it has on the site`() {
    val cases = doc.getValue("names").jsonArray.map { n -> n.jsonArray.map { it.jsonPrimitive.contentOrNull } }
    assertTrue(cases.size > 3)
    for ((name, commune, said) in cases) assertEquals(said, GoBlock.nameOf(FollowedBeach(Place(requireNotNull(name), 0.0, 0.0), null, commune = commune)))
  }

  @Test
  fun `the trip answers the shared cases as the site`() {
    val cases = doc.list("trip")
    assertTrue(cases.size > 20)
    none(
      cases.mapNotNull { c ->
        val slots =
          c.getValue("rain").jsonArray.map { it.jsonPrimitive.doubleOrNull }.mapIndexed { i, r ->
            TripSlot(
              deltaMin = i * 5,
              departureUtc = at(12.0) + i * 300,
              score = (r ?: 0.0) * 4,
              incomplete = c.flag("incomplete") ?: (r == null),
              peakRainMmH = r,
              peakGustKmh = if ("peakGustKmh" in c) c.num("peakGustKmh") else 20.0,
              hasHail = c.flag("hasHail") == true,
              hailUnread = c.flag("hailUnread") == true,
              gustUnread = c.flag("gustUnread") == true,
            )
          }
        val window = TripWindow(slots, byFiveMinutes = c.flag("byFiveMinutes") != false)
        wrong(c, GoOrNot.trip(window, warnings(c), c.flag("warningsRead") != false, RouteProfile.of(c.word("profile")), 2400, c.flag("old") == true))
      }
    )
  }

  /** [root] with [to] in the place [path] leads to. */
  private fun changed(root: JsonElement, path: List<JsonElement>, to: JsonElement): JsonElement {
    val key = path.firstOrNull()?.jsonPrimitive ?: return to
    return when (root) {
      is JsonArray -> JsonArray(root.mapIndexed { i, e -> if (i == key.intOrNull) changed(e, path.drop(1), to) else e })
      is JsonObject -> JsonObject(root + (key.content to changed(root[key.content] ?: JsonNull, path.drop(1), to)))
      else -> to
    }
  }

  @Test
  fun `the answer of the server gives the same answer as on the site`() {
    val route = doc.getValue("route").jsonObject
    val leave = requireNotNull(route["leave"]?.jsonPrimitive?.longOrNull)
    val samples =
      route.list("samples").map {
        RouteSample(requireNotNull(it.num("index")).toInt(), requireNotNull(it.num("lat")), requireNotNull(it.num("lon")), null, 0.0, requireNotNull(it.num("offsetS")).toInt(), requireNotNull(it.word("cell005")), requireNotNull(it.word("cell001")))
      }
    val cases = route.list("cases")
    assertTrue(cases.size > 15)
    none(
      cases.mapNotNull { c ->
        val profile = RouteProfile.of(c.word("profile") ?: route.word("profile"))
        val body = c.list("set").fold(route.getValue("weather")) { json, s -> changed(json, s.getValue("at").jsonArray, s.getValue("to")) }
        val weather = RouteRepository.parseWeatherResponse(body.toString(), profile)
        val window = GoOrNot.window(samples, profile, weather, leave)
        c["score"]?.jsonArray?.let { score -> assertEquals("${c["name"]}", score.map { it.jsonPrimitive.doubleOrNull }, window.slots.map { it.score }) }
        wrong(c, GoOrNot.trip(window, weather.warnings.map(::GoWarning), weather.warningsRead, profile, requireNotNull(route.num("durationS")).toInt(), old = false))
      }
    )
  }

  @Test
  fun `the whole block is one sentence for a screen reader`() {
    val yes = GoWords.of(GoAnswer.Yes(at(34.0), at(38.0), at(39.0), cool = true), offset)
    assertEquals("J’y vais ou pas ? La plage, Biarritz, demain : Plutôt oui, de 10 h à 14 h, frais. Pluie vers 15 h.", yes.spoken(GoSubject.Beach, "Biarritz", tomorrow = true).replace('\u00A0', ' '))
    assertEquals("J’y vais ou pas ? Le trajet, Dax → Bayonne : Plutôt oui, pas de pluie prévue.", GoWords.of(GoAnswer.Dry, offset).spoken(GoSubject.Trip, "Dax → Bayonne", tomorrow = false).replace('\u00A0', ' '))
    val no = GoWords.of(GoAnswer.No(GoAnswer.Why.Avalanche, 3), offset).spoken(GoSubject.Mountain, "La Clusaz", tomorrow = false)
    assertEquals("J’y vais ou pas ? La montagne, La Clusaz : Plutôt non, avalanches : 3 sur 5. Surtout hors des pistes.", no.replace('\u00A0', ' '))
    LangRes.english()
    val wet = GoWords.of(GoAnswer.Wet, offset)
    assertEquals("Shall I go or not? The trip, Dax → Bayonne: Rain on the road.", wet.spoken(GoSubject.Trip, "Dax → Bayonne", tomorrow = false))
  }

  @Test
  fun `a trip that leaves by its schedule says its hour, and a wait is told as another hour`() {
    fun words(a: GoAnswer, h: Double) = GoWords.of(a, offset, at(h)).let { listOf(it.head, it.line, it.more) }.map { it?.replace('\u00A0', ' ') }
    assertEquals(listOf("Plutôt oui", "Pas de pluie prévue", "Départ 8 h"), words(GoAnswer.Dry, 32.0))
    assertEquals(listOf("Pluie sur la route", null, "Départ 7 h 30"), words(GoAnswer.Wet, 31.5))
    assertEquals(listOf("Attendez", "Partez plutôt à 8 h 20", "Départ 8 h"), words(GoAnswer.Wait(20), 32.0))
    assertEquals(listOf("Attendez", "Partez plutôt à 8 h", "Départ 7 h 40"), words(GoAnswer.Wait(20), 31.0 + 40 / 60.0))
    val spoken = GoWords.of(GoAnswer.Dry, offset, at(32.0)).spoken(GoSubject.Trip, "Dax → Bayonne", tomorrow = false)
    assertEquals("J’y vais ou pas ? Le trajet, Dax → Bayonne : Plutôt oui, pas de pluie prévue. Départ 8 h.", spoken.replace('\u00A0', ' '))
    LangRes.english()
    assertEquals(listOf("Rather yes", "No rain forecast", "Leaving at 08:00"), words(GoAnswer.Dry, 32.0))
    assertEquals(listOf("Wait", "Better leave at 08:20", "Leaving at 08:00"), words(GoAnswer.Wait(20), 32.0))
  }
}

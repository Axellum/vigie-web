package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.widget.BoardWidget
import java.time.ZoneId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * The words the audit of the app of 2026-12-20 found in one language only, or written several ways (its points G4, G5 and
 * G6): each in French, then in English, the language read from the app's string files ([LangRes]) as a phone gives it.
 */
class LanguageLeftoversTest {
  private val nb = '\u00A0'

  @After fun french() = LangRes.french()

  // ------------------------------------------------------------------------------------------------ G4: the warnings

  /** A warning of a Swiss issuer that publishes German, French and English, its link a page (not a feed). */
  private val trilingual =
    """{"countries":["CH"],"coverage":[],"vigilances":[{"id":"v1","level":"YELLOW","phenomenon":"other","event":"Sturm",
      "link":"https://issuer.example/warnings","texts":[
        {"language":"de","event":"Sturm","headline":"Sturmwarnung","description":"Starker Wind."},
        {"language":"fr-CH","event":"Vigilance jaune Tempête","headline":"Avis de tempête","description":"Vent fort.","instruction":"Rentrez les objets.","web":"https://issuer.example/fr"},
        {"language":"en","event":"Storm","headline":"Storm warning","description":"Strong wind.","instruction":"Bring things in."}
      ]}]}"""

  @Test
  fun `a warning published in English too is shown in English in an app in English, whenever it was read`() {
    LangRes.french()
    val readInFrench = VigieParser.vigilances(trilingual).items.single()
    LangRes.english()
    val readInEnglish = VigieParser.vigilances(trilingual).items.single()
    for (w in listOf(readInFrench, readInEnglish)) {
      LangRes.french()
      val fr = w.inAppLanguage()
      assertEquals("Avis de tempête", fr.headline)
      assertEquals("Vent fort.", fr.description)
      assertEquals("Rentrez les objets.", fr.instruction)
      assertEquals("https://issuer.example/fr", fr.web)
      assertEquals("Tempête", Vigil.label(w))
      LangRes.english()
      val en = w.inAppLanguage()
      assertEquals("Storm warning", en.headline)
      assertEquals("Strong wind.", en.description)
      assertEquals("Bring things in.", en.instruction)
      // An English text without its own page keeps the warning's.
      assertEquals("https://issuer.example/warnings", en.web)
      assertEquals("Storm", Vigil.label(w))
      // Everything else is the same warning.
      assertEquals(w.copy(event = en.event, headline = en.headline, description = en.description, instruction = en.instruction, web = en.web, english = null), en)
    }
  }

  @Test
  fun `a warning in one language only is shown in it in both languages`() {
    val frenchOnly =
      """{"countries":["FR"],"coverage":[],"vigilances":[{"id":"v1","level":"ORANGE","phenomenon":"other","texts":[
        {"language":"fr","event":"Vigilance orange Crues","headline":"Crues"}]}]}"""
    val englishOnly =
      """{"countries":["IE"],"coverage":[],"vigilances":[{"id":"v2","level":"YELLOW","phenomenon":"other","texts":[
        {"language":"en-IE","event":"Wind","headline":"Wind warning"}]}]}"""
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      val fr = VigieParser.vigilances(frenchOnly).items.single()
      assertNull(fr.english)
      assertEquals("Crues", fr.inAppLanguage().headline)
      val en = VigieParser.vigilances(englishOnly).items.single()
      assertNull(en.english)
      assertEquals("Wind warning", en.inAppLanguage().headline)
    }
  }

  @Test
  fun `a warning along a route is shown in the app's language, whenever the route was read`() {
    val body =
      """{"samples":[],"warnings":[{"id":"w1","level":"YELLOW","phenomenon":"wind","texts":[
        {"language":"fr","event":"Vent violent","headline":"Vigilance jaune vent","description":"Rafales à 90 km/h."},
        {"language":"en","event":"Severe wind","headline":"Yellow wind warning","description":"Gusts to 90 km/h."}]}]}"""
    LangRes.french()
    val readInFrench = RouteRepository.parseWeatherResponse(body, RouteProfile.CAR).warnings.single()
    LangRes.english()
    val readInEnglish = RouteRepository.parseWeatherResponse(body, RouteProfile.CAR).warnings.single()
    // What is read does not depend on the language of the moment.
    assertEquals(readInFrench, readInEnglish)
    LangRes.french()
    val fr = readInFrench.inAppLanguage()
    assertEquals(Triple("Vent violent", "Vigilance jaune vent", "Rafales à 90 km/h."), Triple(fr.event, fr.headline, fr.description))
    LangRes.english()
    val en = readInFrench.inAppLanguage()
    assertEquals(Triple("Severe wind", "Yellow wind warning", "Gusts to 90 km/h."), Triple(en.event, en.headline, en.description))
    // The same warning keeps its id in both languages.
    assertEquals(fr.id, en.id)
  }

  @Test
  fun `a warning along a route never mixes two languages`() {
    fun read(json: String) = RouteRepository.parseWeatherResponse("""{"samples":[],"warnings":[$json]}""", RouteProfile.CAR).warnings.single()
    // German and English: the English words in both languages of the app (as the warnings of a place), the id from the first.
    val deEn =
      read("""{"level":"YELLOW","texts":[{"language":"de","event":"Sturm","headline":"Sturmwarnung"},{"language":"en","event":"Storm","headline":"Storm warning"}]}""")
    assertEquals("Sturm", deEn.id)
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      assertEquals("Storm" to "Storm warning", deEn.inAppLanguage().let { it.event to it.headline })
    }
    // An English text shorter than the French one is shown as the issuer wrote it, without the French description.
    val shortEnglish =
      read("""{"level":"YELLOW","texts":[{"language":"fr","event":"Vent","headline":"Vent fort","description":"Rafales."},{"language":"en","headline":"Strong wind"}]}""")
    LangRes.english()
    val en = shortEnglish.inAppLanguage()
    assertEquals(Triple(null, "Strong wind", null), Triple(en.event, en.headline, en.description))
    // The warning's own words only when it has no text at all: never beside a text.
    val withText = read("""{"level":"YELLOW","event":"Vent","headline":"Vent fort","texts":[{"language":"en","event":"Wind"}]}""")
    assertEquals("Wind" to null, withText.event to withText.headline)
    val bare = read("""{"level":"YELLOW","event":"Vent","headline":"Vent fort"}""")
    assertEquals("Vent" to "Vent fort", bare.event to bare.headline)
    assertEquals("Vent", bare.id)
  }

  @Test
  fun `an English text without its own event does not borrow the warning's`() {
    val json =
      """{"countries":["CH"],"coverage":[],"vigilances":[{"id":"v1","level":"YELLOW","phenomenon":"other","event":"Vigilance jaune Tempête","texts":[
        {"language":"fr","event":"Vigilance jaune Tempête","headline":"Avis de tempête"},{"language":"en","headline":"Storm warning"}]}]}"""
    val w = VigieParser.vigilances(json).items.single()
    LangRes.english()
    assertNull(w.inAppLanguage().event)
    assertEquals("Storm warning", w.inAppLanguage().headline)
    // Its name is then the app's word for a warning it cannot name, never a French one.
    assertEquals("Other", Vigil.label(w))
  }

  // ----------------------------------------------------------------------------------------- G5: dates and round hours

  private val now = 1_795_856_820L // Saturday 28/11/2026 10:07 in Paris (UTC+1)
  private val off = 3600

  @Test
  fun `a day and its month are written in letters, never as dd slash mm`() {
    LangRes.french()
    assertEquals("28${nb}nov.", Words.dayMonth(28, 11))
    assertEquals("3${nb}déc.", Words.dayMonth(3, 12))
    LangRes.english()
    assertEquals("28${nb}Nov", Words.dayMonth(28, 11))
    assertEquals("3${nb}Dec", Words.dayMonth(3, 12))
  }

  @Test
  fun `a rain alert told three days ago says its day in letters`() {
    val told = now - 3 * 86_400L - 2 * 3600L // Wednesday 25/11 at 08:07 in Paris
    LangRes.french()
    assertEquals("25${nb}nov. 8${nb}h${nb}07", RainWords.toldWhen(told, now, off))
    assertEquals("Hier 8${nb}h${nb}07", RainWords.toldWhen(now - 86_400L - 2 * 3600L, now, off))
    LangRes.english()
    assertEquals("25${nb}Nov 08:07", RainWords.toldWhen(told, now, off))
    assertEquals("Yesterday 08:07", RainWords.toldWhen(now - 86_400L - 2 * 3600L, now, off))
  }

  @Test
  fun `the day a place was kept is written in letters, at the phone's hour`() {
    val kept = now + 15 * 86_400L // 13/12/2026 at 10:07 in Paris
    val paris = ZoneId.of("Europe/Paris")
    LangRes.french()
    assertEquals("13${nb}déc.", dayMonth(kept, paris))
    LangRes.english()
    assertEquals("13${nb}Dec", dayMonth(kept, paris))
    // Late at night in Paris, already the next day in Tokyo: the phone's day.
    val lateEvening = 1_797_202_800L // 13/12/2026 at 23:00 UTC
    assertEquals("14${nb}Dec", dayMonth(lateEvening, ZoneId.of("Asia/Tokyo")))
    assertEquals("14${nb}Dec", dayMonth(lateEvening, paris))
    assertEquals("13${nb}Dec", dayMonth(lateEvening, ZoneId.of("America/New_York")))
  }

  @Test
  fun `a round hour is written one way in English everywhere, as in French`() {
    val ts = 1_795_860_000L // 28/11/2026 11:00 in Paris
    val hrs = (0 until 24).map { i -> HourWeather(ts + i * 3600L, 12.0, 0.0, 18.0, 25.0, 270.0, 2, true) }
    val p = point(hours = hrs, serverUtc = ts)
    for (english in listOf(false, true)) {
      if (english) LangRes.english() else LangRes.french()
      val one = if (english) "11:00" else "11${nb}h"
      assertEquals(one, HomeBoard.hourOnly(ts, off))
      assertEquals(one, Words.hour(ts, off))
      assertEquals(one, HomeBoard.hm(ts, off))
      assertEquals(one, DetailsBoard.hours48(p, ts, 320f)!!.hourLabels.first().second)
      assertEquals(one, SeaBoard.ticks(ts, off).first())
    }
    LangRes.english()
    assertEquals(listOf("11:00", "17:00", "23:00", "05:00"), DetailsBoard.hours48(p, ts, 320f)!!.hourLabels.map { it.second })
    assertEquals(listOf("11:00", "17:00", "23:00", "05:00"), SeaBoard.ticks(ts, off))
    // No word of an hour in English ends with « h » alone, as « 11h ».
    assertFalse(DetailsBoard.hours48(p, ts, 320f)!!.hourLabels.any { it.second.endsWith("h") })
  }

  // --------------------------------------------------------------------------------------------- G6: issuer, widget

  private fun eccc(issuer: String?) =
    Vigilance("w", "eccc", issuer, "YELLOW", "wind", null, "Montréal", false, null, null, null, null, null, null, null, null, null)

  @Test
  fun `Environment and Climate Change Canada is named in the app's language when the API does not name it`() {
    LangRes.french()
    assertEquals("Environnement Canada", Vigil.issuers(listOf(eccc(null))))
    LangRes.english()
    assertEquals("Environment Canada", Vigil.issuers(listOf(eccc(null))))
    // The issuer's own name, when the API gives it, is kept as it is.
    assertEquals("ECCC", Vigil.issuers(listOf(eccc("ECCC"))))
  }

  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC
  private val server = midnight + 14 * 3600 + 10 * 60 // Friday 27/11 at 15:10 in Paris

  private fun point(
    hours: List<HourWeather> = (0 until 30).map { i -> HourWeather(midnight + (14 + i) * 3600L, 12.0, 0.0, 20.0, 35.0, 250.0, 3, i < 2) },
    serverUtc: Long = server,
    horizon: Int = 60,
  ) =
    PointNow(
      serverUtc = serverUtc,
      utcOffsetS = off,
      provider = "Météo-France (AROME, ARPEGE)",
      alertLevel = null,
      tempC = 12.4,
      feelsLikeC = 10.0,
      windKmh = 22.0,
      gustKmh = 41.0,
      windDeg = 250.0,
      rain1hMm = 0.0,
      weatherCode = 3,
      days = listOf(Day("2026-11-27", 3, 7.0, 13.0, 1.2, 60.0), Day("2026-11-28", 61, 6.0, 11.0, 8.0, 90.0)),
      hours = hours,
      // The hour to come dry by the radar, by 5 minutes (half of them when the radar is extended to half an hour).
      rainSoon = RainNowcast(15, List(horizon / 15) { 0.0 }, List(horizon / 5) { 0.0 }, serverUtc, horizonMinutes = horizon),
    )

  /** The hours of [point], wet (0,8 mm) at index [wet] only: 0 is 15 h in Paris on Friday, 20 is 11 h on Saturday. */
  private fun hoursWetAt(wet: Int?) = (0 until 30).map { i -> HourWeather(midnight + (14 + i) * 3600L, 12.0, if (i == wet) 0.8 else 0.0, 20.0, 35.0, 250.0, if (i == wet) 61 else 3, i < 2) }

  private fun widget(p: PointNow) = BoardWidget.view("Bordeaux", Snapshot(Place("Bordeaux", 44.84, -0.58), p, emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), server)

  @Test
  fun `the small widget says a dry hour and the next rain in one sentence it does not read back from the tile`() {
    LangRes.french()
    // Rain at 17 h the same day: « avant 17 h », never « avant vers 17 h ».
    val today = widget(point(hoursWetAt(2)))
    assertEquals("Pas de pluie dans l’heure", today.rain!!.head)
    assertEquals("Prochaine pluie vers 17${nb}h", today.rain!!.sub)
    assertEquals("Pas de pluie" to "avant 17${nb}h", today.sayHead to today.saySub)
    val tomorrow = widget(point(hoursWetAt(20)))
    assertEquals("Prochaine pluie demain vers 11${nb}h", tomorrow.rain!!.sub)
    assertEquals("Pas de pluie" to "avant demain vers 11${nb}h", tomorrow.sayHead to tomorrow.saySub)
    val dry = widget(point(hoursWetAt(null)))
    assertEquals("Sec jusqu’à demain 21${nb}h", dry.rain!!.sub)
    assertEquals("Pas de pluie" to "jusqu’à demain 21${nb}h", dry.sayHead to dry.saySub)
    // A dry half hour is said in full, as before.
    val half = widget(point(hoursWetAt(2), horizon = 30))
    assertEquals("Pas de pluie dans la demi-heure" to "Prochaine pluie vers 17${nb}h", half.sayHead to half.saySub)

    LangRes.english()
    val todayEn = widget(point(hoursWetAt(2)))
    assertEquals("No rain in the next hour", todayEn.rain!!.head)
    assertEquals("Next rain around 17:00", todayEn.rain!!.sub)
    assertEquals("No rain" to "before 17:00", todayEn.sayHead to todayEn.saySub)
    val tomorrowEn = widget(point(hoursWetAt(20)))
    assertEquals("No rain" to "before tomorrow around 11:00", tomorrowEn.sayHead to tomorrowEn.saySub)
    val dryEn = widget(point(hoursWetAt(null)))
    assertEquals("No rain" to "until tomorrow 21:00", dryEn.sayHead to dryEn.saySub)
    val halfEn = widget(point(hoursWetAt(2), horizon = 30))
    assertEquals("No rain in the next half hour" to "Next rain around 17:00", halfEn.sayHead to halfEn.saySub)
  }

  @Test
  fun `the widget's sentence comes from the tile's structure, not from its words`() {
    // The tile's own words can change: its short sentence is written beside them, from the same hour and day.
    LangRes.french()
    val tile = HomeBoard.rainTile(point(hoursWetAt(20)), server)!!
    assertEquals(HomeBoard.NextRain(true, "demain ", "11${nb}h"), HomeBoard.nextRainAt(point(hoursWetAt(20)), server, server + 3600))
    assertEquals("Pas de pluie" to "avant demain vers 11${nb}h", tile.short)
    // An old copy says its rain in full, never the short sentence of a fresh one.
    val old = BoardWidget.view("Bordeaux", Snapshot(Place("Bordeaux", 44.84, -0.58), point(hoursWetAt(20)), emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), server + 2 * 3600)
    assertEquals("Pluie de l’heure pas à jour", old.sayHead)
  }
}

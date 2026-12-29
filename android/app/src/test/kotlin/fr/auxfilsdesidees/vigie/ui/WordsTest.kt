package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.ActivityVerdict
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PillVerdict
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.TideExtreme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class WordsTest {
  private val nb = ' '
  // 22/11/2026 at 14:18 in Lorient (UTC+1), the time of the fixtures.
  private val now = 1795353506L
  private val off = 3600

  @Test
  fun `numbers are written the French way`() {
    assertEquals("30${nb}km/h", Words.kmh(29.7))
    assertEquals("0${nb}mm", Words.mm(0.0))
    assertEquals("0,4${nb}mm", Words.mm(0.4))
    assertEquals("5${nb}mm", Words.mm(5.0))
    assertEquals("12${nb}mm", Words.mm(12.3))
    assertEquals("14°", Words.degrees(14.0))
    assertEquals("−3°", Words.degrees(-3.2)) // typographic minus
    assertEquals("0°", Words.degrees(-0.4)) // never « −0° »
    assertEquals("—", Words.degrees(null))
  }

  @Test
  fun `two hamlets of the same name are told by their commune`() {
    // The two « Hossegor » of the site's search on 27/12/2026: both read « Landes ».
    val hossegor = listOf("Soorts-Hossegor", "Geloux").map { PlaceHit("Hossegor", "Landes", "FR", 43.7, -1.4, null, commune = it) }
    assertEquals(listOf("Soorts-Hossegor, Landes", "Geloux, Landes"), hossegor.map(Words::hitWhere))
    // A town, or a hamlet with the name of its commune: as before.
    assertEquals("Bretagne", Words.hitWhere(PlaceHit("Brest", "Brittany", "FR", 48.4, -4.5, 144_899)))
    assertEquals("Charente", Words.hitWhere(PlaceHit("Valence", "Charente", "FR", 45.9, 0.3, null, commune = "Valence")))
    assertEquals("", Words.hitWhere(PlaceHit("Ici", null, null, 43.7, -1.4, null)))
  }

  @Test
  fun `distances, populations and regions of the place choices`() {
    assertEquals("15${nb}km", Words.km(14.62))
    assertEquals("4,2${nb}km", Words.km(4.21))
    assertEquals("3${nb}km", Words.km(3.04))
    assertEquals("10${nb}km", Words.km(9.96))
    assertEquals("58 112${nb}hab.", Words.population(58112))
    assertEquals("5 430${nb}hab.", Words.population(5430))
    assertEquals("812${nb}hab.", Words.population(812))
    assertEquals("Bretagne", Words.placeWhere("Brittany", "FR"))
    assertEquals("Auvergne-Rhône-Alpes", Words.placeWhere("Auvergne-Rhône-Alpes", "FR"))
    assertEquals("Texas, États-Unis", Words.placeWhere("Texas", "US"))
    assertEquals("Genève, Suisse", Words.placeWhere("Geneva", "CH"))
    assertEquals("", Words.placeWhere(null, "FR"))
    assertEquals("Martinique", Words.placeWhere("Martinique", "MQ"))
    assertEquals("La Réunion", Words.placeWhere("Reunion", "RE"))
    assertEquals("Espagne", Words.placeWhere(null, "ES"))
  }

  @Test
  fun `a place kept in English before is shown in French`() {
    assertEquals("Bretagne", Words.where("Brittany"))
    assertEquals("Catalonia, Espagne", Words.where("Catalonia, ES"))
    assertEquals("Bretagne", Words.where("Bretagne"))
    assertEquals("Province Sud", Words.where("South Province"))
    assertEquals(null, Words.where(null))
    // A code the phone does not know stays as it is.
    assertEquals("Lieu, XZ", Words.where("Lieu, XZ"))
  }

  @Test
  fun `near a place, elided before a vowel`() {
    assertEquals("près d'Ajaccio", Words.near("Ajaccio"))
    assertEquals("près d'Étaples", Words.near("Étaples"))
    assertEquals("près d'Yvetot", Words.near("Yvetot"))
    assertEquals("près de Brest", Words.near("Brest"))
    assertEquals("près de Hendaye", Words.near("Hendaye")) // « h » muet or aspiré: not guessed
    assertEquals("près du Havre", Words.near("Le Havre"))
    assertEquals("près des Sables-d'Olonne", Words.near("Les Sables-d'Olonne"))
  }

  @Test
  fun `at a place and of a place, with the article French wants`() {
    val said =
      mapOf(
        "Brest" to ("à Brest" to "de Brest"),
        "Avoriaz" to ("à Avoriaz" to "d'Avoriaz"),
        "Le Havre" to ("au Havre" to "du Havre"),
        "Les 2 Alpes" to ("aux 2 Alpes" to "des 2 Alpes"),
        "La Rochelle" to ("à La Rochelle" to "de La Rochelle"),
        "L'Alpe d'Huez" to ("à L'Alpe d'Huez" to "de L'Alpe d'Huez"),
        "Plage de la Gravière" to ("à la plage de la Gravière" to "de la plage de la Gravière"),
        "Plage" to ("à la plage" to "de la plage"),
        "plage du Lac" to ("à la plage du Lac" to "de la plage du Lac"),
        "Grande Plage" to ("à la Grande Plage" to "de la Grande Plage"),
        "Petite Anse" to ("à la Petite Anse" to "de la Petite Anse"),
        "Anse de Paulilles" to ("à l'anse de Paulilles" to "de l'anse de Paulilles"),
        "Calanque des Moines" to ("à la calanque des Moines" to "de la calanque des Moines"),
        "École de voile" to ("à l'école de voile" to "de l'école de voile"),
        "Plages du Prado" to ("aux plages du Prado" to "des plages du Prado"),
        "Domaine Skiable Chamrousse" to ("au Domaine Skiable Chamrousse" to "du Domaine Skiable Chamrousse"),
        // Not an article, nor a beach: a town keeps its name whole.
        "Anse" to ("à Anse" to "d'Anse"),
        "École" to ("à École" to "d'École"),
        "Leucate" to ("à Leucate" to "de Leucate"),
        "Lesconil" to ("à Lesconil" to "de Lesconil"),
        "Pointe-à-Pitre" to ("à Pointe-à-Pitre" to "de Pointe-à-Pitre"),
        "Grande-Synthe" to ("à Grande-Synthe" to "de Grande-Synthe"),
      )
    said.forEach { (name, words) -> assertEquals(name, words, Words.at(name) to Words.of(name)) }
  }

  @Test
  fun `the sheets of the alerts say a place as French does`() {
    assertEquals("Créneau à la plage de la Gravière", SpotSheetWords.slotTitle("Plage de la Gravière"))
    assertEquals("Neige fraîche aux 2 Alpes", SpotSheetWords.snowTitle("Les 2 Alpes"))
    assertEquals("Pluie au Havre", AlertSheetWords.rainSheetTitle("Le Havre"))
    assertEquals("Rafales et grêle aux Sables-d'Olonne", GustWords.sheetTitle("Les Sables-d'Olonne"))
    assertTrue(SpotWords.snowSummary(20, "Le Grand Bornand", null).contains("en haut du Grand Bornand."))
    assertTrue(SpotWords.slotSummary("surf", "Plage de la Gravière", evening = true, morning = true).contains("pour le surf à la plage de la Gravière."))
  }

  @Test
  fun `the wind says where it comes from`() {
    assertEquals("d'ouest", Words.windFrom(287.0))
    assertEquals("du nord", Words.windFrom(359.0))
    assertEquals("de sud-ouest", Words.windFrom(225.0))
    assertEquals("", Words.windFrom(null))
  }

  @Test
  fun `times and days are local to the place`() {
    assertEquals("14${nb}h${nb}18", Words.clock(now, off))
    assertEquals("dimanche", Words.dayName(Math.floorDiv(now + off, 86_400L)))
    assertEquals("aujourd'hui", Words.relativeDay(now, now, off))
    assertEquals("demain", Words.relativeDay(now + 86_400, now, off))
  }

  @Test
  fun `the time of a read kept on the phone says its age`() {
    assertEquals("de 14${nb}h${nb}18", Words.readTime(now, now, off))
    assertEquals("de 13${nb}h${nb}53", Words.readTime(now - 25 * 60, now, off))
    assertEquals("de 13${nb}h${nb}33, il y a 45${nb}min", Words.readTime(now - 45 * 60, now, off))
    assertEquals("de 8${nb}h${nb}18, il y a 6${nb}h", Words.readTime(now - 6 * 3600, now, off))
    assertEquals("d'hier 23${nb}h${nb}50", Words.readTime(now - (14 * 3600 + 28 * 60), now, off))
    assertEquals("du ven. 20 nov., 14${nb}h${nb}18", Words.readTime(now - 2 * 86_400, now, off))
    // A phone clock behind the server's: no negative age.
    assertEquals("de 14${nb}h${nb}18", Words.readTime(now, now - 600, off))
  }

  @Test
  fun `a verdict says when to go, or why not`() {
    val surf = ActivityVerdict("surf", true, "good", "possible", null, 1795420800L, 1795438800L)
    assertEquals("Demain de 9${nb}h à 14${nb}h", Words.verdictLine(surf, now, off))
    val fishing = ActivityVerdict("shore_fishing", true, "poor", "poor", "low_water.outside_window", null, null)
    assertEquals("Hors des 2 h avant la basse mer", Words.verdictLine(fishing, now, off))
    val off24 = ActivityVerdict("kite", false, null, null, null, null, null)
    assertEquals("Pas de calcul ici.", Words.verdictLine(off24, now, off))
    assertEquals("Bon", Words.verdict("good"))
    assertEquals("Déconseillé", Words.verdict("poor"))
    assertEquals("Inconnu", Words.verdict(null))
  }

  @Test
  fun `the frise's days, hours and reading`() {
    assertEquals("Auj.", Words.dayPill(now, now, off))
    assertEquals("Lun 23", Words.dayPill(1795410000L, now, off))
    assertEquals(22, Words.dayOfMonth(Words.dayKey(now, off)))
    assertEquals(1, Words.dayOfMonth(20_454L)) // 1 January 2026
    assertEquals(31, Words.dayOfMonth(20_453L)) // 31 December 2025
    assertEquals(29, Words.dayOfMonth(19_782L)) // 29 February 2024
    assertEquals("Dimanche · 14${nb}h", Words.readoutTitle(now, off))
    assertEquals("maintenant", Words.fromNow(0))
    assertEquals("dans 7${nb}h", Words.fromNow(7))
    // the words of the Home Assistant card and of the site's widget: « Nuit claire » at night, « Ciel clair » by day
    assertEquals("Nuit claire", Words.weatherAt(0, day = false))
    assertEquals("Ciel clair", Words.weatherAt(0, day = true))
    assertEquals("Ciel clair", Words.weatherAt(0, day = null))
    assertEquals("Couvert", Words.weatherAt(3, day = false))
    assertEquals("Pêche", Words.activityShort("shore_fishing"))
    assertEquals("orange", Words.warningLevel("ORANGE"))
    assertEquals("descend" to "basse mer 20${nb}h${nb}53", Words.tideTrend(TideExtreme(1795377180L, false, -1.84), off))
  }

  @Test
  fun `one sentence for the day`() {
    assertEquals("Éclaircies, de 8° à 12°, 4${nb}mm.", Words.daySentence(Day("2026-11-23", 2, 7.6, 12.4, 4.2)))
    assertEquals("Couvert, de 8° à 12°.", Words.daySentence(Day("2026-11-23", 3, 7.6, 12.4, 0.3)))
    // A sky that is not known is left out, never a dash nor a guess.
    for (code in listOf(null, 42)) assertEquals("De 8° à 12°, 4${nb}mm.", Words.daySentence(Day("2026-11-23", code, 7.6, 12.4, 4.2)))
  }

  @Test
  fun `an unknown reason code is not guessed`() {
    assertEquals("Période de la houle : courte", Words.reason("swell_period.short"))
    assertEquals("Rafales très marquées", Words.reason("gust_gap.very_gusty"))
    assertNull(Words.reason("swell_period.new_state"))
    assertNull(Words.reason(null))
  }

  @Test
  fun `territory uppercases ISO country codes with Locale ROOT under Turkish locale`() {
    val previous = Locale.getDefault()
    try {
      Locale.setDefault(Locale.forLanguageTag("tr-TR"))
      assertEquals(Words.country("IE"), Words.territory(null, "ie"))
      assertEquals(Words.country("IT"), Words.territory(null, "it"))
      assertEquals("Bretagne", Words.territory("Brittany", "fr"))
    } finally {
      Locale.setDefault(previous)
    }
  }

  private val midnight = 1795388400L // 23/11/2026 at 0 h local

  private fun day(rain: Map<Int, Double> = emptyMap(), code: Int = 61, gust: Pair<Int, Double>? = null): List<HourWeather> =
    (0 until 24).map { i -> HourWeather(midnight + i * 3600, 7.0 + i % 6, rain[i] ?: 0.0, 10.0, if (gust?.first == i) gust.second else 20.0, 0.0, if (i in rain) code else 3, true) }

  @Test
  fun `a whole day in one sentence, from its hours`() {
    assertEquals("Sec toute la journée, de 7° à 12°.", Words.wholeDay(day(), off))
    assertEquals("Pluie de 14${nb}h à 18${nb}h, 4${nb}mm, de 7° à 12°.", Words.wholeDay(day((14..17).associateWith { 1.0 }), off))
    assertEquals("Averses entre 9${nb}h et 18${nb}h, 3${nb}mm, de 7° à 12°.", Words.wholeDay(day(mapOf(9 to 1.0, 13 to 1.0, 17 to 1.0)), off))
    assertEquals("Quelques gouttes de 14${nb}h à 15${nb}h, de 7° à 12°.", Words.wholeDay(day(mapOf(14 to 0.2)), off))
    assertEquals("Pluie de 22${nb}h à minuit, 2${nb}mm, de 7° à 12°.", Words.wholeDay(day(mapOf(22 to 1.0, 23 to 1.0)), off))
    assertEquals("Pluie toute la journée, 24${nb}mm, de 7° à 12°.", Words.wholeDay(day((0..23).associateWith { 1.0 }), off))
    assertEquals("Neige de 6${nb}h à 9${nb}h, de 7° à 12°.", Words.wholeDay(day((6..8).associateWith { 1.0 }, code = 73), off))
    assertEquals("Sec toute la journée, de 7° à 12°, rafales à 62${nb}km/h vers 21${nb}h.", Words.wholeDay(day(gust = 21 to 62.0), off))
  }

  // The day of the forecast can have other temperatures than its hours: those of the hours are said.
  private fun daily(chance: Double?, mm: Double = 0.0, code: Int? = 3, snowCm: Double? = null) = Day("2026-11-23", code, 1.0, 20.0, mm, chance, snowfallCm = snowCm)

  @Test
  fun `a day with rain or snow that wets no hour says it, never dry`() {
    assertEquals("${Words.weather(51)}, 1${nb}mm, de 7° à 12°.", Words.wholeDay(day(), off, daily(30.0, mm = 1.0, code = 51)))
    assertEquals("${Words.weather(71)}, de 7° à 12°, rafales à 62${nb}km/h vers 21${nb}h.", Words.wholeDay(day(gust = 21 to 62.0), off, daily(30.0, mm = 1.0, code = 71)))
    assertEquals("Neige, de 7° à 12°.", Words.wholeDay(day(), off, daily(30.0, mm = 0.3, snowCm = 2.0)))
    assertEquals("${Words.weather(66)}, de 7° à 12°.", Words.wholeDay(day(), off, daily(30.0, mm = 0.3, code = 66, snowCm = 0.1)))
    assertNull(Words.wholeDay(day(), off, daily(30.0, mm = 1.0, code = null)))
    assertNull(Words.wholeDay(day(), off, daily(30.0, mm = 1.0, code = 60)))
    assertEquals("Chance de pluie 98${nb}%, de 7° à 12°.", Words.wholeDay(day(), off, daily(98.0, mm = 0.4, code = 61)))
  }

  @Test
  fun `a day without an amount but likelier wet than dry says its chance, never dry`() {
    assertEquals("Chance de pluie 98${nb}%, de 7° à 12°.", Words.wholeDay(day(), off, daily(98.0)))
    assertEquals("Chance de pluie 50${nb}%, de 7° à 12°.", Words.wholeDay(day(), off, daily(50.0)))
    assertEquals("Sec toute la journée, de 7° à 12°.", Words.wholeDay(day(), off, daily(49.0)))
    assertEquals("Pluie de 14${nb}h à 18${nb}h, 4${nb}mm, de 7° à 12°.", Words.wholeDay(day((14..17).associateWith { 1.0 }), off, daily(98.0)))
  }

  @Test
  fun `a day drawn with snow, what freezes or a storm is not said dry, however little falls`() {
    fun said(code: Int, chance: Double = 30.0) = Words.wholeDay(day(), off, fr.auxfilsdesidees.vigie.data.Day("2026-11-23", code, 7.0, 12.0, 0.2, rainProbabilityPct = chance))
    for (code in listOf(71, 85, 66, 95)) assertEquals("${Words.weather(code)}, de 7° à 12°.", said(code))
    // Nor is its frise, under the sentence.
    fun frise(code: Int) = DayRain.dry(emptyList(), fr.auxfilsdesidees.vigie.data.Day("2026-11-23", code, 7.0, 12.0, 0.2, rainProbabilityPct = 30.0), seen = false)
    assertEquals(listOf(false, false, false, false, true), listOf(71, 85, 66, 95, 51).map(::frise))
    // A drizzle is no longer drawn on a dry day.
    assertEquals("Sec toute la journée, de 7° à 12°.", said(51))
    assertEquals("Chance de pluie 60${nb}%, de 7° à 12°.", said(71, 60.0))
  }

  @Test
  fun `the strongest gust is said only when every hour has its own`() {
    val h = day(gust = 2 to 62.0).mapIndexed { i, x -> if (i > 14) x.copy(gustKmh = null) else x }
    assertEquals("Sec toute la journée, de 7° à 12°.", Words.wholeDay(h, off))
  }

  @Test
  fun `a day read in part claims nothing`() {
    assertNull(Words.wholeDay(day().dropLast(1) + null, off))
    assertNull(Words.wholeDay(day().map { if (it.timeUtc == midnight) it.copy(rainMm = null) else it }, off))
    assertNull(Words.wholeDay(emptyList(), off))
  }

  @Test
  fun `the title of a day, its wind and what a screen reader says`() {
    assertEquals("Lundi 23${nb}novembre", Words.dayTitle(20_780L))
    assertEquals("Mardi 1er${nb}décembre", Words.dayTitle(20_788L))
    val d = Day("2026-11-23", 61, 7.0, 12.0, 4.0, 40.0, 15.0, windDeg = null, gustMax = 35.0)
    assertEquals("Vent du jour : 15${nb}km/h, rafales 35. Pas d'heure par heure si loin.", Words.dayWind(d, far = true))
    assertEquals("Vent du jour : 15${nb}km/h. Pas d'heure par heure si loin.", Words.dayWind(d.copy(gustMax = 15.0), far = true))
    assertEquals("Vent du jour : 15${nb}km/h, rafales 35.", Words.dayWind(d, far = false))
    // An hour of the day blows harder than the day: the day says no less.
    assertEquals("Vent du jour : 15${nb}km/h, rafales 62.", Words.dayWind(d, far = false, hours = day(gust = 2 to 62.0)))
    assertNull(Words.dayWind(d.copy(windMaxKmh = null), far = true))
    assertNull(Words.dayWind(null, far = true))
    assertEquals("Lundi 23${nb}novembre, ${Words.weather(61)!!.replaceFirstChar { it.lowercase() }}, de 7° à 12°", Words.dayCell(20_780L, d))
    assertEquals("Lundi 23${nb}novembre", Words.dayCell(20_780L, null))
    assertEquals("Lundi · 14${nb}h, nuit claire, 9°", Words.hourCell(day()[14].copy(weatherCode = 0, isDay = false), midnight + 14 * 3600, off))
    assertEquals("Lundi · 14${nb}h", Words.hourCell(null, midnight + 14 * 3600, off))
    // A code without words is left out, with its comma.
    assertEquals("Lundi · 14${nb}h, 9°", Words.hourCell(day()[14].copy(weatherCode = 42), midnight + 14 * 3600, off))
    assertEquals("Lundi 23${nb}novembre, de 7° à 12°", Words.dayCell(20_780L, d.copy(code = 42)))
  }

  @Test
  fun `the sign of a pill says its best moment, and the verdict of the hour under way by day`() {
    // 22/11/2026 at 14:18: tomorrow from 9 to 12.
    val p = PillVerdict("surf", "good", 1795420800L, 1795431600L, madeUtc = now - 120)
    val tomorrow = "demain de 9${nb}h à 12${nb}h"
    assertEquals("Surf${nb}: bon $tomorrow, possible maintenant", Words.pillLine(p, "possible", now, off))
    assertEquals("Surf${nb}: bon $tomorrow, déconseillé maintenant", Words.pillLine(p, "poor", now, off))
    // As good now: said, else « bon demain » would read as « not now ».
    assertEquals("Surf${nb}: bon maintenant, et $tomorrow", Words.pillLine(p, "good", now, off))
    // At night, or without the hours of the beach: nothing of now.
    assertEquals("Surf${nb}: bon $tomorrow", Words.pillLine(p, null, now, off))
    // In its slot the sign is of now too, whatever an hour read before says; up to its last second, and nothing after.
    fun at(t: Long, current: String?) = Words.pillLine(p.copy(madeUtc = t - 600), current, t, off)
    assertEquals("Surf${nb}: bon jusqu'à 12${nb}h", at(1795420800L, "possible"))
    assertEquals("Surf${nb}: bon jusqu'à 12${nb}h", at(1795424400L, "good"))
    assertEquals("Surf${nb}: bon jusqu'à 12${nb}h", at(1795431599L, null))
    assertNull(at(1795431600L, "good"))
    val cross = PillVerdict("shore_fishing", "poor", null, null, madeUtc = now - 120)
    assertEquals("Pêche à pied${nb}: déconseillé aux heures de jour d'ici 24${nb}h", Words.pillLine(cross, "poor", now, off))
    // Made more than an hour ago, or nobody knows when: the 24 hours are no longer those, for a cross as for a tick.
    listOf(p, cross).forEach { v ->
      assertTrue(Words.pillLine(v.copy(madeUtc = now - 3600), null, now, off) != null)
      assertNull(Words.pillLine(v.copy(madeUtc = now - 3601), null, now, off))
      assertNull(Words.pillLine(v.copy(madeUtc = null), null, now, off))
    }
    // Nothing without a verdict, nor for a tick without its slot.
    assertNull(Words.pillLine(p.copy(verdict = null), "good", now, off))
    assertNull(Words.pillLine(p.copy(startUtc = null, endUtc = null), "good", now, off))
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.Drought
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.sinceNoonUtc
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The « Lieu » tab: the words and the rules of the Home Assistant card's Normal? and Place pages, on the answers of the API for
 * Nîmes (01/12/2026 at 14 h 03, the forecast of the day 11,1° / 4,5°, no rain) and for Sainte-Anne (Martinique).
 */
class PlaceBoardTest {
  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val nb = '\u00A0'
  private val now = 1_796_130_205L

  private fun point(tmax: Double? = 11.1, tmin: Double? = 4.5, rain: Double? = 0.0, gusts: List<Double> = emptyList(), provider: String = "Météo-France (AROME, ARPEGE)") =
    PointNow(
      serverUtc = now, utcOffsetS = 3600, provider = provider, alertLevel = null, tempC = null, feelsLikeC = null, windKmh = null,
      gustKmh = null, windDeg = null, rain1hMm = null, weatherCode = null,
      days = listOf(Day("2026-12-01", 3, tmin, tmax, rain)),
      shortTerm = if (gusts.isEmpty()) null else ShortTerm(15, gusts.mapIndexed { i, g -> ShortStep(now + i * 900L, g, "none") }),
    )

  private val normals = PlaceParser.normals(fixture("place_normals_nimes.json"))!!
  private val recent = PlaceParser.recent(fixture("place_recent_nimes.json"))!!

  @Test
  fun `the tab is there where Météo-France reads the place, overseas included`() {
    assertTrue(PlaceBoard.available(point()))
    assertTrue(PlaceBoard.available(point(provider = "Météo-France (AROME Outre-mer)")))
    assertTrue(!PlaceBoard.available(point(provider = "Open-Meteo (ECMWF)")))
  }

  @Test
  fun `the Normal page at Nîmes - close to the normals, the thermometer of December and yesterday at the station`() {
    val n = PlaceBoard.normal(normals, recent, point(), now, 330f)
    assertEquals(listOf(PlaceBoard.Answer("jauge", 11.1, false, "Proche des normales")), n.answers)
    assertNull(n.mostly)
    val t = n.thermo!!
    assertEquals("Décembre, records et normales", t.title)
    assertEquals("station à 4,3${nb}km", t.note)
    assertEquals(-12.0, t.lo, 1e-9)
    assertEquals(24.0, t.hi, 1e-9)
    assertEquals(5, t.step)
    assertEquals(listOf(21.2, 11.8, 11.1, 4.5, 3.8, -9.7), t.marks.map { it.v })
    assertEquals("21,2° record de chaleur", t.marks[0].value + t.marks[0].text)
    assertEquals("23 déc. 2022", t.marks[0].date)
    assertEquals("11,8° normale du maximum", t.marks[1].text)
    assertEquals(" maximum du jour · −0,7°", t.marks[2].text)
    assertEquals(" minimum du jour · +0,7°", t.marks[3].text)
    assertEquals("28 déc. 1962", t.marks[5].date)
    val r = n.rain!!
    assertEquals("0${nb}mm", r.today)
    assertEquals("record 103,2${nb}mm · 24 déc. 1957", r.label)
    val m = n.measured!!
    assertEquals("Hier à Nimes-Courbessac", m.title)
    assertEquals("station à 4,3${nb}km", m.note)
    assertEquals(5.4, m.tminC!!, 1e-9)
    assertEquals("sec · vent moyen 8${nb}km/h", m.said)
    assertEquals("Normale de novembre${nb}: 7° / 15°", m.notes)
    assertEquals("Données : Météo-France (fiches climatologiques, records depuis 1922, observations) · comparaison calculée par Vigie", n.credit)
  }

  @Test
  fun `a day past the heat record, milder mostly by night, and gusts near their record`() {
    val warm = PlaceBoard.normal(normals, null, point(tmax = 21.5, tmin = 9.0), now, 330f)
    assertEquals(listOf("Au-dessus du record de chaleur de décembre", "Plus doux que la normale"), warm.answers.map { it.text })
    // +9,7° by day, +5,2° by night: mostly by day.
    assertEquals("Surtout le jour${nb}: maximum 9,7° au-dessus de la normale", warm.mostly)
    // A difference has no 32 in °F.
    Units.follow(AppSettings(temp = TempUnit.F))
    val fahrenheit = PlaceBoard.normal(normals, null, point(tmax = 21.5, tmin = 9.0), now, 330f).mostly
    Units.follow(AppSettings.DEFAULT)
    assertEquals("Surtout le jour${nb}: maximum 17,5° au-dessus de la normale", fahrenheit)
    assertNull(warm.measured)
    // The record of the gusts is 26,9 m/s, 96,8 km/h: from 85 % of it the answer says so.
    val gusty = PlaceBoard.normal(normals, null, point(gusts = listOf(40.0, 84.0)), now, 330f)
    assertEquals("Rafales proches du record de décembre", gusty.answers.last().text)
    assertTrue(gusty.answers.last().wind)
    val stopped = normals.copy(station = normals.station!!.copy(active = false))
    assertEquals(listOf("Plus doux que la normale"), PlaceBoard.normal(stopped, null, point(tmax = 21.5, tmin = 9.0), now, 330f).answers.map { it.text })
  }

  @Test
  fun `without the records the thermometer compares the day with the month, without the day it has only the normals`() {
    val bare = ClimateNormals(12, null, 11.8, 3.8, null, null, null, null, null, null)
    assertEquals("Aujourd’hui, comparé à décembre", PlaceBoard.normal(bare, null, point(), now, 330f).thermo!!.title)
    val noDay = PlaceBoard.normal(normals, null, point(tmax = null, tmin = null, rain = null), now, 330f)
    assertTrue(noDay.answers.isEmpty())
    assertNull(noDay.rain)
    assertEquals(4, noDay.thermo!!.marks.size)
    assertEquals("Données : Météo-France (fiches climatologiques, observations) · comparaison calculée par Vigie", PlaceBoard.normal(bare, null, point(), now, 330f).credit)
  }

  @Test
  fun `the station's day is yesterday, the day before yesterday said so, an older one not shown`() {
    val older = recent.copy(day = recent.day!!.copy(date = "2026-11-29"))
    assertEquals("Avant-hier à Nimes-Courbessac", PlaceBoard.normal(normals, older, point(), now, 330f).measured!!.title)
    assertNull(PlaceBoard.normal(normals, recent.copy(day = recent.day.copy(date = "2026-11-28")), point(), now, 330f).measured)
    // In a narrow column the distance goes.
    assertEquals("", PlaceBoard.normal(normals, recent, point(), now, 300f).measured!!.note)
    val doubt = recent.copy(day = recent.day.copy(doubtful = true, rainMm = 12.4))
    val m = PlaceBoard.normal(normals, doubt, point(), now, 330f).measured!!
    assertEquals("12${nb}mm de pluie · vent moyen 8${nb}km/h", m.said)
    assertTrue(m.notes.endsWith("Des mesures en cours de vérification ne sont pas montrées."))
  }

  @Test
  fun `a station is named as a place`() {
    assertEquals("Les Houches", PlaceBoard.stationPlace("HOUCHES (LES) (74)"))
    assertEquals("Nimes-Courbessac", PlaceBoard.stationPlace("NIMES-COURBESSAC (30)"))
    assertEquals("L'Isle-D'Abeau", PlaceBoard.stationPlace("ISLE-D'ABEAU (L') (38)"))
    assertEquals("", PlaceBoard.stationPlace(null))
  }

  @Test
  fun `a drought VigiEau could not be read for is said, even without a river, and only then`() {
    val unread = Drought("unavailable", null, null)
    val w = PlaceParser.water(fixture("place_water_nimes.json"))!!
    assertTrue(PlaceBoard.water(w, null, now, 3600, unread).droughtUnknown)
    assertTrue(PlaceBoard.water(null, null, now, 3600, unread).droughtUnknown)
    assertEquals("", PlaceBoard.water(null, null, now, 3600, unread).credit)
    listOf(null, Drought("confirmed_none", null, false), Drought("available", "alerte", true)).forEach {
      assertFalse(PlaceBoard.water(w, null, now, 3600, it).droughtUnknown)
      assertTrue(PlaceBoard.views(null, null, null, null, null, now, it).isEmpty())
    }
    assertEquals(listOf("Eau"), PlaceBoard.views(null, null, null, null, null, now, unread).map { it.label })
    assertEquals("Inconnue", PlaceBoard.droughtUnknownWord())
  }

  @Test
  fun `a drought not known does not hide that the reads of the place are still to come`() {
    val w = PlaceParser.water(fixture("place_water_nimes.json"))
    assertTrue(PlaceBoard.stillToRead(true, null, null, null, null))
    assertFalse(PlaceBoard.stillToRead(true, null, w, null, null))
    assertFalse(PlaceBoard.stillToRead(false, null, null, null, null))
  }

  @Test
  fun `Water at Nîmes - the river falling since the day before yesterday, its flow above December's, the well high for the season`() {
    val w = PlaceParser.water(fixture("place_water_nimes.json"))!!
    val none = Vigilances(covered = true, unavailable = false, items = emptyList(), disclaimer = null)
    val p = PlaceBoard.water(w, none, now, 3600)
    val r = p.river!!
    assertEquals("Le Vieux Vistre à Bernis", r.name)
    assertEquals("9,3${nb}km", r.km)
    assertEquals("0,92${nb}m", r.height)
    assertEquals("7,68${nb}m³/s", r.flow)
    assertEquals(PlaceBoard.Trend("↘", "baisse depuis avant-hier", "vert"), r.trend)
    assertEquals("Débit au-dessus de la normale de décembre (2${nb}m³/s) · Vigicrues${nb}: pas de vigilance", r.note)
    // Vigicrues not read: no word on it, rather than « no warning ».
    assertEquals("Débit au-dessus de la normale de décembre (2${nb}m³/s)", PlaceBoard.water(w, none.copy(riversRead = false), now, 3600).river!!.note)
    assertEquals(listOf("Le Petit Vistre ou Vistre de la Fontaine à Nîmes", "Le Vieux Vistre à Caissargues", "Le Vieux Vistre à Rodilhan"), r.others.map { it.name })
    assertEquals("3,9${nb}km", r.others[0].km)
    val g = p.well!!
    assertEquals("Haute pour la saison", g.words)
    assertEquals("rain", g.tone)
    assertEquals("2,7${nb}m sous le sol", g.depth)
    assertEquals("Mas Boulbon, relevé du 3 nov. · 81${nb}% des relevés de cette saison depuis 1994 étaient plus bas", g.note)
    assertEquals("Données${nb}: Vigicrues, Hub'Eau (OFB, BRGM) · relayées par Vigie", p.credit)
  }

  @Test
  fun `the flood warning of the place is said only when the warnings were read`() {
    val w = PlaceParser.water(fixture("place_water_nimes.json"))!!
    val flood = Vigilance("v1", "vigicrues", "Vigicrues", "orange", "flood", null, "Vistre", true, 3.0, null, null, null, null, null, null, null, null)
    val read = Vigilances(true, false, listOf(flood, flood.copy(id = "v2", level = "yellow")), null)
    assertTrue(PlaceBoard.water(w, read, now, 3600).river!!.note!!.endsWith("Vigicrues${nb}: vigilance orange"))
    val unread = PlaceBoard.water(w, null, now, 3600)
    assertEquals("Débit au-dessus de la normale de décembre (2${nb}m³/s)", unread.river!!.note)
    assertEquals("Données${nb}: Hub'Eau (OFB, BRGM) · relayées par Vigie", unread.credit)
    // A reading older than three hours says its time.
    assertTrue(PlaceBoard.water(w, null, now + 4 * 3600, 3600).river!!.note!!.endsWith("relevé à 13${nb}h${nb}55"))
  }

  @Test
  fun `Risks at Nîmes - at the address first, then the commune, in the card's words`() {
    val k = PlaceBoard.risks(PlaceParser.risks(fixture("place_risks_nimes.json"))!!)
    assertEquals(
      listOf(
        "Inondation|à l’adresse|orange",
        "Remontée de nappe|à l’adresse|orange",
        "Séisme|faible (zone 2)|vert",
        "Argiles (retrait-gonflement)|moyen ici, fort dans la commune|orange",
        "Radon|faible (classe 1)|vert",
        "Mouvements de terrain|dans la commune|null",
        "Feux de forêt|dans la commune|null",
      ),
      k.natural.map { "${it.name}|${it.text}|${it.tone}" },
    )
    assertEquals(
      listOf(
        "Canalisations de matières dangereuses|à l’adresse",
        "Pollution des sols|à l’adresse",
        "Installations classées|dans la commune (92 à moins de 5${nb}km, aucune Seveso)",
        "Risques miniers|dans la commune",
      ),
      k.technological.map { "${it.name}|${it.text}" },
    )
    assertTrue(k.reportUrl!!.startsWith("https://www.georisques.gouv.fr/"))
    assertEquals("Données${nb}: Géorisques (BRGM) · relayées par Vigie", k.credit)
  }

  @Test
  fun `Sargassum at Sainte-Anne - a line per commune, the nearest first, the sites from medium named`() {
    val s = PlaceBoard.sargassum(PlaceParser.sargassum(fixture("place_sargassum_sainteanne.json"))!!)
    assertEquals("lundi 30 novembre, midi", s.day)
    assertEquals(listOf("Sainte-Anne", "Le Vauclin", "Le Diamant", "Le François", "Le Robert", "La Trinité", "Le Marigot"), s.communes.map { it.name })
    val vauclin = s.communes[1]
    assertEquals("12${nb}km", vauclin.km)
    assertEquals(listOf(3, 1), vauclin.levels)
    assertEquals(3, vauclin.top)
    assertEquals("0,83${nb}ppm", vauclin.value)
    assertEquals("Pointe Faula", vauclin.hot)
    assertEquals("<${nb}0,03${nb}ppm", s.communes[2].value)
    // A sensor without a level (Frégate EST 2) is a hollow dot; its value still counts as the highest of the commune.
    assertEquals(listOf(2, 1, 1, null), s.communes[3].levels)
    assertEquals("0,16${nb}ppm", s.communes[3].value)
    assertEquals(2, s.nearTop)
    assertEquals("Données${nb}: Madininair · relayées par Vigie", s.credit)
  }

  @Test
  fun `Eclipse at Nîmes - partial here, the times of the place's summer, the clouds of past years and the ensemble to come`() {
    val e = PlaceParser.eclipse(fixture("place_eclipse_2027_nimes.json"))!!
    val offset = PlaceBoard.eclipseOffset(e, 3600, now, TimeZone.getTimeZone("Europe/Paris"))
    assertEquals(7200, offset)
    val p = PlaceBoard.eclipse(e, now, offset)
    assertEquals("Lundi 2 août 2027", p.day)
    assertEquals("Éclipse partielle ici · 71${nb}% du Soleil caché", p.here.joinToString("") { it.text })
    assertEquals("Totale ailleurs sur sa bande", p.wider)
    assertEquals(listOf("Début|9${nb}h${nb}55|Soleil à 35°", "Maximum|11${nb}h${nb}01|Soleil à 46°", "Fin|12${nb}h${nb}12|Soleil à 57°"), p.cols.map { "${it.label}|${it.time}|${it.below}" })
    assertEquals(listOf("Années passées · 2016-2025|67${nb}% dégagé", "Prévision · scénarios ECMWF|dès le 19 juillet"), p.clouds.map { "${it.left}|${it.right}" })
    assertTrue(p.clouds[1].dashed)
    assertEquals("La prévision d’ensemble s’ajoutera 14 jours avant l’éclipse.", p.note)
    assertEquals(
      "Données${nb}: prédictions de Fred Espenak (NASA GSFC) · ΔT${nb}: IERS · nuages des années passées${nb}: ERA5 (Copernicus) · Open-Meteo",
      p.credit,
    )
    // A phone in another time zone than the place's: the times in UTC, said.
    val utc = PlaceBoard.eclipse(e, now, PlaceBoard.eclipseOffset(e, 3600, now, TimeZone.getTimeZone("America/Martinique")))
    assertEquals("9${nb}h${nb}01${nb}UTC", utc.cols[1].time)
  }

  @Test
  fun `the views in the order of the chips, an eclipse over gone`() {
    val e = PlaceParser.eclipse(fixture("place_eclipse_2027_nimes.json"))!!
    val w = PlaceParser.water(fixture("place_water_nimes.json"))
    val k = PlaceParser.risks(fixture("place_risks_nimes.json"))
    assertEquals(listOf("Normal ?", "Eau", "Risques", "Éclipse"), PlaceBoard.views(normals, w, k, null, e, now).map { it.label })
    assertEquals(listOf("Normal ?", "Eau", "Risques"), PlaceBoard.views(normals, w, k, null, e, e.endUtc).map { it.label })
    assertTrue(PlaceBoard.views(null, null, null, null, null, now).isEmpty())
  }

  @Test
  fun `the station's day is read again once a day, after noon UTC`() {
    // 13 h 03 min 25 s UTC: a copy read before noon today is old, one read since is not.
    assertEquals(3805L, sinceNoonUtc(now))
    // 10 h UTC: the last noon is yesterday's.
    assertEquals(22 * 3600L, sinceNoonUtc(1_796_083_200L + 10 * 3600))
    // Just past noon: at least a minute.
    assertEquals(60L, sinceNoonUtc(1_796_083_200L + 12 * 3600 + 5))
  }

  @Test
  fun `Snow on the ground at the Brévent - from the top down on a 2 m scale, yesterday's model`() {
    val s = PlaceParser.snow(fixture("place_snow_brevent.json"))!!
    val b = PlaceBoard.snow(s, now, 3600)!!
    assertEquals("hier", b.day)
    assertEquals(200, b.scaleCm)
    assertEquals(listOf("2${nb}514${nb}m", "2${nb}400${nb}m", "2${nb}100${nb}m", "1${nb}800${nb}m", "1${nb}500${nb}m", "1${nb}200${nb}m", "1${nb}053${nb}m"), b.rows.map { it.elevation })
    assertEquals(listOf("1,37${nb}m", "1,19${nb}m", "97${nb}cm", "64${nb}cm", "46${nb}cm", "0${nb}cm", "0${nb}cm"), b.rows.map { it.words })
    assertTrue(b.rows.none { it.measured })
    assertEquals(
      "Barres${nb}: modèle de Météo-France pour le massif Mont-Blanc, terrain plat (hier). Une barre pleine = 2${nb}m, un pointillé par mètre. " +
        "Entre deux paliers de 300${nb}m, la hauteur est interpolée.",
      b.notes,
    )
    assertEquals("neige au sol${nb}: Météo-France (modèle nivologique)", PlaceBoard.snowCredit(s))
    assertNull(PlaceBoard.snowCredit(null))
  }

  @Test
  fun `the station that measured takes its place among the heights, a deeper snow widens the scale, an older model says its day`() {
    val station = """"station": {"name": "LE TOUR", "lat": 46.0, "lon": 6.95, "elevation_m": 1850, "distance_km": 9.1, "observed_utc": ${now - 6 * 3600}, "depth_cm": 70}"""
    val s = PlaceParser.snow(fixture("place_snow_brevent.json").replace(""""station":null""", station))!!
    val b = PlaceBoard.snow(s, now, 3600)!!
    assertEquals(8, b.rows.size)
    assertEquals(PlaceBoard.SnowRow("1${nb}850${nb}m", 70.0, "mesuré${nb}: 70${nb}cm", true), b.rows[3])
    assertEquals("1${nb}800${nb}m", b.rows[4].elevation)
    assertTrue(b.notes, b.notes.endsWith("En bleu${nb}: hauteur mesurée aujourd’hui 8${nb}h${nb}03 par le poste LE TOUR."))
    // 3.1 m at the top: a full bar is the next whole metre.
    val deep = PlaceParser.snow(fixture("place_snow_brevent.json").replace(""""depth_cm":137""", """"depth_cm":310"""))!!
    val d = PlaceBoard.snow(deep, now, 3600)!!
    assertEquals(400, d.scaleCm)
    assertEquals("3,1${nb}m", d.rows.first().words)
    assertTrue(d.notes, "Une barre pleine = 4${nb}m" in d.notes)
    // The model of three days ago says its day.
    val old = PlaceParser.snow(fixture("place_snow_brevent.json").replace("2026-11-30", "2026-11-28"))!!
    assertEquals("28 nov.", PlaceBoard.snow(old, now, 3600)!!.day)
  }

  @Test
  fun `isoDay and normal formatting keep ASCII digits under Arabic and Persian locales`() {
    val previous = Locale.getDefault()
    try {
      for (tag in listOf("ar-EG-u-nu-arab", "fa-IR")) {
        Locale.setDefault(Locale.forLanguageTag(tag))
        assertEquals("2026-12-01", PlaceBoard.isoDay(now, 3600))
        val page = PlaceBoard.normal(normals, recent, point(), now, 330f)
        assertEquals(listOf(PlaceBoard.Answer("jauge", 11.1, false, "Proche des normales")), page.answers)
      }
    } finally {
      Locale.setDefault(previous)
    }
  }
}

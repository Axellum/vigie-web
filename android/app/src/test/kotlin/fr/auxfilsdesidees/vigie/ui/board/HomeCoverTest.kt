package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.CoverFigure
import fr.auxfilsdesidees.vigie.ui.GoBlock
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.DrawnTown
import fr.auxfilsdesidees.vigie.ui.scene.TownScene
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The picture over the Accueil: which landscape a place has, and the weather, the figures and the answer written on it. */
class HomeCoverTest {
  private val nb = '\u00A0'

  @Before
  fun french() = LangRes.french()

  // ------------------------------------------------------------------------------------------------------- which landscape

  private val nantes = Place("Nantes", 47.218, -1.554)
  private val city = DrawnTown(TownScene.CITY, 47.218, -1.554)

  private fun <T> read(vararg items: T) = HomeCover.Around(items.toList(), reading = false)

  private fun <T> reading() = HomeCover.Around<T>(null, reading = true)

  private fun drawing(
    place: Place,
    followed: HomeCover.Around<CatalogueSpot> = read(),
    beaches: HomeCover.Around<NearBeach> = read(),
    areas: HomeCover.Around<SkiArea> = read(),
    town: DrawnTown? = city,
    townKnown: Boolean = true,
  ) = HomeCover.drawing(place, followed, beaches, areas, emptyList(), town, townKnown)

  private fun HomeCover.Drawing.of() = this as HomeCover.Drawing.Of

  private val shore = Place("Vieux-Boucau", 43.79, -1.40)
  private val beach = NearBeach("b", "Plage des Sablères", 43.789, -1.405, true, 0.4, true)
  private val spot = CatalogueSpot("s", "Les Sablères", "Vieux-Boucau", 43.795, -1.407)
  private val village = Place("La Clusaz", 45.904, 6.424)
  private val area = SkiArea("ski-x", "La Clusaz", 45.90, 6.45, 1.0, 1050, 2450, 40, country = "FR")

  @Test
  fun `a town has the landscape of its kind, a place abroad none`() {
    assertEquals(city, drawing(nantes).of().place)
    assertNull(drawing(nantes).of().shore)
    assertEquals(HomeCover.Drawing.None, drawing(Place("Lisbonne", 38.72, -9.14)))
    assertEquals(HomeCover.Drawing.None, drawing(nantes, town = null))
  }

  @Test
  fun `a town seen from the air has its own picture, whatever is read around it`() {
    val honfleur = drawing(Place("Honfleur", 49.419, 0.233), followed = reading(), beaches = reading(), areas = reading()).of()
    assertEquals("honfleur", honfleur.place.file)
    assertNull(honfleur.shore)
    val bonifacio = drawing(Place("Bonifacio", 41.387, 9.16), followed = reading()).of()
    assertEquals("bonifacio", bonifacio.place.file)
    assertEquals(false, bonifacio.shore?.openSea)
  }

  @Test
  fun `a landscape a read may still change is waited for`() {
    assertEquals(HomeCover.Drawing.Reading, drawing(nantes, beaches = reading()))
    assertEquals(HomeCover.Drawing.Reading, drawing(nantes, areas = reading()))
    assertEquals(HomeCover.Drawing.Reading, drawing(nantes, followed = reading()))
    assertEquals(HomeCover.Drawing.Reading, drawing(nantes, town = null, townKnown = false))
    // A read that failed brings nothing: the town is drawn.
    assertEquals(city, drawing(nantes, beaches = HomeCover.Around(null, reading = false), areas = HomeCover.Around(null, reading = false)).of().place)
  }

  @Test
  fun `a place at a beach has the sea, that of the spot followed there before the nearest one`() {
    val near = drawing(shore, beaches = read(beach)).of()
    assertEquals(HomeCover.Shore(43.789, -1.405, openSea = true), near.shore)
    val followed = drawing(shore, followed = read(spot), beaches = reading()).of()
    assertEquals("s", followed.shore?.spot)
    // The beach of the place goes before a spot followed along the coast, which is that of a place inland.
    val along = spot.copy(id = "far", lat = 43.69, lon = -1.43)
    assertEquals(HomeCover.Shore(43.789, -1.405, openSea = true), drawing(shore, followed = read(along), beaches = read(beach)).of().shore)
    assertEquals(HomeCover.Drawing.Reading, drawing(shore, followed = read(along), beaches = reading()))
    assertEquals(HomeCover.Shore(43.69, -1.43, openSea = true, "far", afar = true), drawing(shore, followed = read(along)).of().shore)
    // A beach the app draws keeps its drawing, with the waves of the spot followed there.
    val drawn = DrawnScenes.BEACHES.first()
    val at = Place("Plage", drawn.sites.first().lat, drawn.sites.first().lon)
    assertEquals(drawn, drawing(at).of().place)
    assertNull(drawing(at).of().shore?.spot)
    val both = drawing(at, followed = read(spot.copy(lat = at.lat, lon = at.lon))).of()
    assertEquals(drawn, both.place)
    assertEquals("s", both.shore?.spot)
    assertEquals(drawn, drawing(at, followed = reading()).of().place)
    // A spot followed from far inland is not the landscape of the place.
    assertEquals(city, drawing(nantes, followed = read(spot)).of().place)
  }

  @Test
  fun `the bank of a lake is no shore, and a closed bay has no waves of the open sea`() {
    assertEquals(city, drawing(shore, beaches = read(beach.copy(sea = false))).of().place)
    assertEquals(false, drawing(shore, beaches = read(beach.copy(openSea = false))).of().shore?.openSea)
  }

  @Test
  fun `a village under its runs has the mountain`() {
    val d = drawing(village, areas = read(area)).of()
    assertEquals(area, d.area)
    assertNull(d.shore)
    assertFalse(HomeCover.isStation(village, area))
    assertTrue(HomeCover.isStation(Place("La Clusaz", 45.90, 6.45), area))
  }

  // ------------------------------------------------------------------------------------------------------- what is written on it

  private val midnight = 1_795_737_600L // 27/11/2026 at 0 h UTC, a Friday
  private val now = midnight + 11 * 3600 + 20 * 60

  private fun point(rain: (Int) -> Double = { 0.0 }, windKmh: Double? = 20.0) =
    PointNow(
      now,
      3600,
      "Météo-France",
      null,
      11.0,
      5.4,
      windKmh,
      40.0,
      270.0,
      0.0,
      3,
      listOf(Day("2026-11-27", 3, 9.6, 13.2, 1.0)),
      (-1 until 29).map { i -> HourWeather(midnight + (11 + i) * 3600L, 11.0, rain(i), 20.0, 30.0, 270.0, if (rain(i) > 0) 61 else 3, i in 0..5, rainProbabilityPct = 10.0, cloudCoverPct = 50.0) },
      null,
      lat = 44.84,
      lon = -0.58,
    )

  private fun said(f: List<CoverFigure>) = f.map { "${it.key} | ${it.value}" }

  @Test
  fun `the weather is that of the place, as felt and between the two ends of the day`() {
    val w = HomeCover.weather(point(), now)
    assertEquals("11°", w.temp)
    assertEquals("Couvert", w.sky)
    assertEquals("ressenti 5° · ↑${nb}13° ↓${nb}10°", w.under.joinToString("") { it.first })
    assertEquals("ressenti 5°, maximum 13°, minimum 10°", w.spoken)
    val under = HomeCover.withTop(w, "−6°")
    assertTrue(under.under.joinToString("") { it.first }.endsWith("\nen haut −6°"))
    assertEquals("ressenti 5°, maximum 13°, minimum 10°, en haut −6°", under.spoken)
  }

  @Test
  fun `a clear sky is one of the night as soon as the sun has set, in the hour it sets in too`() {
    val clear = point().copy(weatherCode = 0)
    val set = midnight + 16 * 3600 + 25 * 60 // 17 h 25 at the place, where the sun sets at 17 h 23
    assertEquals("soleil", HomeCover.weather(clear, set - 1200, now = true).kind)
    assertEquals("lune", HomeCover.weather(clear, set + 600, now = true).kind)
    assertEquals("Nuit claire", HomeCover.weather(clear, set + 600, now = true).sky)
    // An hour chosen is that of the lines under it, day or night as a whole.
    assertEquals("soleil", HomeCover.weather(clear, set + 600).kind)
  }

  @Test
  fun `the figures are the wind, the rain and the sun, and one not known leaves its room`() {
    val dry = HomeCover.figures(point(), now, null)
    assertEquals(listOf("Vent | 20${nb}km/h", "Pluie | aucune"), said(dry).take(2))
    assertEquals("Soleil", dry[2].key)
    assertEquals("coucher", dry[2].detail)
    assertEquals(listOf("Pluie", "Soleil"), HomeCover.figures(point(windKmh = null), now, null).map { it.key })
    val wet = HomeCover.figures(point(rain = { if (it in 4..6) 1.2 else 0.0 }), now, null)[1]
    assertEquals("16${nb}h", wet.value)
    assertNotNull(wet.detail)
  }

  @Test
  fun `a warning says its level then what it is for`() {
    assertEquals("Orange${nb}: pluie · vent", HomeCover.warningTitle("ORANGE", listOf("Pluie", "Vent")))
  }

  // ------------------------------------------------------------------------------------------------------- the answer

  private val no = GoAnswer.Unknown(GoAnswer.Unread.Rain)

  private fun trip() = SavedRoute("r", "Dax → Bayonne", RouteProfile.CAR, emptyList(), emptyList(), 50_000, 1200, emptyList())

  @Test
  fun `the picture says the answer of its own beach or mountain, the others keep their card`() {
    val sea = drawing(shore, followed = read(spot))
    val snow = drawing(village, areas = read(area))
    val here = FollowedBeach(Place("Les Sablères, Vieux-Boucau", 43.795, -1.407), null)
    val far = FollowedBeach(Place("La Gravière", 43.671, -1.44), null) // vie-privee-ok
    val own = GoBlock.Card("Vieux-Boucau", no)
    assertTrue(HomeCover.answers(sea, own))
    assertTrue(HomeCover.answers(sea, own.copy(followed = here)))
    assertFalse(HomeCover.answers(sea, own.copy(followed = far)))
    // A spot along the coast: its picture says its own answer, never that of the beach the place is at.
    val along = drawing(shore, followed = read(spot.copy(lat = 43.69, lon = -1.43)))
    assertFalse(HomeCover.answers(along, own))
    assertTrue(HomeCover.answers(along, own.copy(followed = FollowedBeach(Place("Le Santocha", 43.69, -1.43), null)))) // vie-privee-ok
    assertFalse(HomeCover.answers(sea, own.copy(trip = trip())))
    assertTrue(HomeCover.answers(snow, own.copy(area = FollowedArea(area, "k", starred = false))))
    assertFalse(HomeCover.answers(snow, own.copy(area = FollowedArea(area.copy(id = "other"), "k", starred = false))))
    assertFalse(HomeCover.answers(snow, own))
    listOf(HomeCover.Drawing.None, HomeCover.Drawing.Reading, drawing(nantes)).forEach { assertFalse(HomeCover.answers(it, own)) }
  }

  @Test
  fun `the answer names what it is for, a beach followed by its name without its commune`() {
    fun head(card: GoBlock.Card) = HomeCover.answer(card, 3600).words.head
    val own = GoBlock.Card("Vieux-Boucau", no)
    assertEquals("La plage${nb}: on ne sait pas", head(own))
    assertEquals("Les Sablères${nb}: on ne sait pas", head(own.copy(name = "Les Sablères, Vieux-Boucau", followed = FollowedBeach(Place("Les Sablères", 43.795, -1.407), null, commune = "Vieux-Boucau"))))
    assertEquals("La montagne${nb}: on ne sait pas", head(own.copy(area = FollowedArea(area, "k", starred = false))))
  }
}

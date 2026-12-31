package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Danger
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteDeparture
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteGustHailSeries
import fr.auxfilsdesidees.vigie.data.RouteHourlyPoint
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRainSeries
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteWarning
import fr.auxfilsdesidees.vigie.data.RouteWeatherResponse
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** « J'y vais ou pas ? » on the Accueil: an answer grows old, and never says « Plutôt oui » from what no longer counts as read. */
class GoBlockTest {
  private val day = 1783980000L // 14 July 2026, midnight in Paris

  private fun at(h: Int, min: Int = 0) = day + h * 3600L + min * 60

  private val town = Place("Biarritz", 43.483, -1.559)
  private val beaches = listOf(NearBeach("b", "Grande Plage", 43.484, -1.559, true, 0.1, true))

  private fun point(readUtc: Long) =
    PointNow(
      serverUtc = readUtc,
      utcOffsetS = 7200,
      provider = "Météo-France",
      alertLevel = null,
      tempC = 24.0,
      feelsLikeC = 24.0,
      windKmh = 10.0,
      gustKmh = 20.0,
      windDeg = 270.0,
      rain1hMm = 0.0,
      weatherCode = 1,
      days = emptyList(),
      hours = (0 until 96).map { HourWeather(at(it), 24.0, 0.0, 10.0, 20.0, 270.0, 1, it % 24 in 7..21) },
    )

  private fun warning(level: String, from: Long, to: Long, phenomenon: String = "wind") =
    Vigilance("w", "meteofrance", "Météo-France", level, phenomenon, null, null, false, null, from, to, null, null, null, null, null, null)

  private fun warnings(readUtc: Long, vararg w: Vigilance, covered: Boolean = true, unavailable: Boolean = false, unplaced: Int = 0) =
    Vigilances(covered, unavailable, w.toList(), null, serverUtc = readUtc, unplaced = unplaced)

  /** What the phone holds, read at [readUtc] by a clock that is on time. */
  private fun snapshot(readUtc: Long, vigilances: Vigilances? = warnings(readUtc)) = Snapshot(town, point(readUtc), emptyList(), false, null, vigilances, fetchedAtUtc = readUtc)

  private fun said(snap: Snapshot, nowUtc: Long, failed: Boolean = false): GoAnswer = requireNotNull(GoBlock.beach(snap, town, beaches, failed, nowUtc)).answer

  private val unread = GoAnswer.Unknown(GoAnswer.Unread.Warnings)

  @Test
  fun `no answer for a place that is at no beach`() {
    assertNull(GoBlock.beach(snapshot(at(9)), town, emptyList(), false, at(9)))
    val inland = Place("Dax", 43.71, -1.05)
    assertNull(GoBlock.beach(snapshot(at(9)).copy(place = inland), inland, beaches, false, at(9)))
  }

  @Test
  fun `a page left open minute after minute says yes for half an hour, then that it does not know`() {
    val snap = snapshot(at(9))
    val yes = (0..12 * 60).filter { said(snap, at(9, it)) is GoAnswer.Yes }
    assertEquals((0..29).toList(), yes)
    for (min in 30..12 * 60) assertEquals("$min", unread, said(snap, at(9, min)))
  }

  @Test
  fun `the app opened again hours later on its copy, or without a network, never says yes`() {
    // The copy kept on the phone counts from the time the server gave it, whether or not the read in its place has failed yet.
    val copy = snapshot(at(8))
    for (hour in 9..72) for (failed in listOf(false, true)) assertFalse("$hour $failed", said(copy, at(hour), failed) is GoAnswer.Yes)
    // The read just failed: even a copy of a few minutes no longer vouches for the warnings.
    assertEquals(unread, said(copy, at(8, 3), failed = true))
  }

  @Test
  fun `the page of the point before says nothing of the beach under the name of the next one`() {
    // « Ici » went on by 4 km: its page stays until the new point is read ([HomeViewModel.moveHere]).
    val before = Place("Anglet", 43.51, -1.53, here = true)
    val next = Place("Biarritz", 43.48, -1.56, here = true)
    val there = listOf(NearBeach("b", "Grande Plage", 43.484, -1.559, true, 0.1, true))
    val old = snapshot(at(9)).copy(place = before)
    assertNull(GoBlock.beach(old, next, there, false, at(9)))
    // The town alone was not known yet: the point is the same, so is the weather.
    assertEquals("Biarritz", GoBlock.beach(old.copy(place = next.copy(name = "")), next, there, false, at(9))?.name)
  }

  @Test
  fun `a read is new for the clock of the page, which stands at the minute, but not for a clock put back`() {
    for (late in 0..60) {
      assertTrue("$late", said(snapshot(at(9, 5) + late), at(9, 5)) is GoAnswer.Yes)
      assertEquals("$late", GoAnswer.Dry, trip(read(at(9, 5) + late), at(9, 5))?.answer)
    }
    for (late in listOf(61L, 120L, 3600L, 7200L)) {
      assertTrue("$late", said(snapshot(at(9, 5) + late), at(9, 5)) is GoAnswer.Unknown)
      assertTrue("$late", trip(read(at(9, 5) + late), at(9, 5))?.answer is GoAnswer.Unknown)
    }
    // A phone two hours late, not put back: its copy and its page have the same clock.
    assertTrue(said(snapshot(at(9)).copy(fetchedAtUtc = at(7)), at(7) - 30) is GoAnswer.Yes)
  }

  @Test
  fun `a page opened at half a minute, then read again, never doubts between the two`() {
    // The place and the trip read at 9:00:30 and every five minutes, second by second for a quarter of an hour.
    for (s in 30..900L) {
      val now = at(9) + s
      val lastRead = at(9) + 30 + (s - 30) / 300 * 300
      val page = if (s < 60) at(9) + 30 else now - now % 60
      assertTrue("$s", said(snapshot(lastRead), page) is GoAnswer.Yes)
      assertEquals("$s", GoAnswer.Dry, GoBlock.trip(read(lastRead), snapshot(lastRead), page)?.answer)
    }
  }

  @Test
  fun `a phone whose clock is wrong counts the age from the server's`() {
    // Two hours late: the copy taken at 9 is read at 9 on the server, 7 on the phone.
    val snap = snapshot(at(9)).copy(fetchedAtUtc = at(7))
    assertTrue(said(snap, at(7, 10)) is GoAnswer.Yes)
    assertEquals(unread, said(snap, at(7, 31)))
  }

  @Test
  fun `warnings read again beside a forecast an hour old do not make the forecast younger`() {
    val snap = Snapshot(town, point(at(9)), emptyList(), false, null, warnings(at(10, 5)), fetchedAtUtc = at(10, 5))
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), said(snap, at(10, 5)))
    assertTrue(said(snap.copy(point = point(at(9, 6))), at(10, 5)) is GoAnswer.Yes)
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), said(snap.copy(point = point(0)), at(10, 5)))
  }

  @Test
  fun `an hour for the forecast of a beach and a quarter of an hour for a trip, to the second`() {
    fun beach(ageS: Long) = said(Snapshot(town, point(at(9)), emptyList(), false, null, warnings(at(9) + ageS), fetchedAtUtc = at(9) + ageS), at(9) + ageS)
    for (age in listOf(0L, 3599, 3600)) assertTrue("$age", beach(age) is GoAnswer.Yes)
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), beach(3601))
    for (age in listOf(0L, 899, 900)) assertEquals("$age", GoAnswer.Dry, trip(read(at(9)), at(9) + age)?.answer)
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), trip(read(at(9)), at(9) + 901)?.answer)
  }

  @Test
  fun `warnings not read, not placed or of a place no source covers are no all-clear`() {
    val t = at(9)
    assertTrue(said(snapshot(t), t) is GoAnswer.Yes)
    assertEquals(unread, said(snapshot(t, null), t))
    assertEquals(unread, said(snapshot(t, warnings(t, covered = false)), t))
    assertEquals(unread, said(snapshot(t, warnings(t, unavailable = true)), t))
    assertEquals(unread, said(snapshot(t, warnings(t, unplaced = 1)), t))
    // A yellow one in force does not hide that the others were not read.
    assertEquals(unread, said(snapshot(t, warnings(t, warning("YELLOW", t, at(18)), unavailable = true)), t))
    assertTrue(said(snapshot(t, warnings(t, warning("YELLOW", t, at(18)))), t) is GoAnswer.Yes)
  }

  @Test
  fun `a warning known is said from an old copy too, until it ends`() {
    val snap = snapshot(at(9), warnings(at(9), warning("ORANGE", at(9), at(17))))
    for (h in 9..16) assertTrue("$h", said(snap, at(h), failed = h > 9) is GoAnswer.Warned)
    assertEquals(unread, said(snap, at(17, 1)))
  }

  @Test
  fun `the picture follows the answer, by day and by night`() {
    val yes = requireNotNull(GoBlock.beach(snapshot(at(9)), town, beaches, false, at(9)))
    assertEquals(R.drawable.go_beach_clear, yes.picture)
    assertEquals(R.drawable.go_beach_rain, yes.copy(answer = unread).picture)
    assertEquals("Biarritz" to false, yes.name to yes.tomorrow)
    val late = requireNotNull(GoBlock.beach(snapshot(at(22)), town, beaches, false, at(22)))
    assertTrue(late.tomorrow)
    // What a frieze of the hours can light later on: the day and its good hours.
    assertEquals(at(24), late.beach?.dayStartUtc)
    assertEquals(GoAnswer.Yes(at(34), at(44), null, cool = false), late.answer)
    assertEquals(R.drawable.go_road_clear, trip(read(at(9)), at(9))?.picture)
    assertEquals(R.drawable.go_road_night, trip(read(at(23)), at(23))?.picture)
    assertEquals(R.drawable.go_road_night_rain, trip(read(at(23)).copy(failed = true), at(23))?.picture)
  }

  // --------------------------------------------------------------------------------------------------- a followed beach

  private val graviere = FollowedBeach(Place("La Gravière", 43.671, -1.44), "43.7100,-1.0500", commune = "Soorts-Hossegor") // vie-privee-ok

  private fun read(value: Any?, readUtc: Long, failed: Boolean = false) = NearbyRead(value, readUtc, failed = failed, known = true)

  private fun away(point: NearbyRead?, warnings: NearbyRead?, nowUtc: Long) = GoBlock.followed(graviere, point, warnings, nowUtc)

  @Test
  fun `a followed beach is answered for from its own reads, under its own name`() {
    val t = at(9)
    val card = requireNotNull(away(read(point(t), t), read(warnings(t), t), t))
    assertEquals("La Gravière, Soorts-Hossegor", card.name)
    assertEquals(GoAnswer.Yes(at(10), at(20), null, cool = false), card.answer)
    assertEquals(graviere, card.followed)
    // The hours are those of the beach, wherever the page is.
    assertEquals(7200, card.offsetS)
    val warned = away(read(point(t), t), read(warnings(t, warning("ORANGE", t, at(17))), t), t)
    assertTrue(warned?.answer is GoAnswer.Warned)
  }

  @Test
  fun `a followed beach waits for both of its reads, and says it does not know when they bring nothing`() {
    val t = at(9)
    val failed = NearbyRead(failed = true)
    assertNull(away(null, null, t))
    assertNull(away(read(point(t), t), null, t))
    assertNull(away(NearbyRead(reading = true), read(warnings(t), t), t))
    assertEquals(unread, away(read(point(t), t), failed, t)?.answer)
    val nothing = requireNotNull(away(failed, read(warnings(t), t), t))
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), nothing.answer)
    assertEquals(R.drawable.go_beach_rain, nothing.picture)
    // Its own beach all the same, by day and never under a fine sky.
    assertEquals("hossegor", nothing.still?.place?.file)
    assertEquals(at(16, 30), nothing.still?.ask?.t)
    assertEquals(0.95, requireNotNull(nothing.still).ask.weather.cloud, 0.0)
    // A copy that could not be read again, or that is half an hour old, no longer says yes.
    assertEquals(unread, away(read(point(t), t, failed = true), read(warnings(t), t), t)?.answer)
    assertEquals(unread, away(read(point(t), t), read(warnings(t), t), at(9, 30))?.answer)
  }

  @Test
  fun `a warning read is said whatever happened to the weather of the beach`() {
    val t = at(9)
    val red = warnings(t, warning("RED", at(12), at(18), "thunderstorm"))
    val failed = NearbyRead(failed = true)
    val card = requireNotNull(away(failed, read(red, t), t))
    assertEquals("RED", (card.answer as? GoAnswer.Warned)?.warning?.level)
    assertEquals(0.95, requireNotNull(card.still).ask.weather.cloud, 0.0)
    // From a copy that could not be read again, by a phone two hours late, and beside a point that answered without its weather nor its zone.
    assertTrue(away(failed, read(red, t, failed = true), t)?.answer is GoAnswer.Warned)
    assertTrue(away(failed, read(red, at(7)), at(7))?.answer is GoAnswer.Warned)
    assertTrue(away(read(point(t).copy(hours = emptyList()), t), read(red, t), t)?.answer is GoAnswer.Warned)
    // Read again after the weather, which is an hour old: a warning that was not there is said.
    assertTrue(away(read(point(t), t), read(warnings(at(11), warning("RED", at(12), at(18))), at(11)), at(11))?.answer is GoAnswer.Warned)
    // Neither was read: the warnings come first, as on the site.
    assertEquals(unread, away(failed, failed, t)?.answer)
  }

  @Test
  fun `a beach whose zone is not known has the hours of its longitude`() {
    // 15:00 in Martinique, 19:00 UTC: by the hours of Greenwich, the day at the beach would be over and the warning forgotten.
    val salines = FollowedBeach(Place("Les Salines", 14.40, -60.87), "k")
    val now = day + 7200 + 19 * 3600
    val storms = read(warnings(now, warning("RED", now, now + 3600)), now)
    val nowhere = point(now).copy(utcOffsetS = 0, zoneKnown = false, hours = emptyList())
    for (point in listOf(NearbyRead(failed = true), read(nowhere, now))) {
      val card = requireNotNull(GoBlock.followed(salines, point, storms, now))
      assertTrue(card.answer is GoAnswer.Warned)
      assertEquals(-14_400, card.offsetS)
    }
  }

  @Test
  fun `the block has the drawing of the very beach followed`() {
    val t = at(9)
    fun drawn(b: FollowedBeach) = requireNotNull(GoBlock.followed(b, read(point(t), t), read(warnings(t), t), t)).still?.place?.file
    fun listed(name: String, lat: Double, lon: Double) = FollowedBeach(Place(name, lat, lon), "k", near = "k", beachId = "beach-$name")
    assertEquals("hossegor", drawn(listed("centrale", 43.6622, -1.4442))) // vie-privee-ok
    assertEquals("hossegor", drawn(listed("graviere", 43.6717, -1.4414))) // vie-privee-ok
    assertNull(drawn(listed("chenes-lieges", 43.6647, -1.4311))) // vie-privee-ok
    assertNull(drawn(listed("port-pin", 43.2039, 5.5107))) // vie-privee-ok
    // The cove of the fishing port, 200 m from the Grande Plage that is drawn.
    assertNull(drawn(listed("portu-zaharra", 43.4835, -1.5634))) // vie-privee-ok
    assertEquals("biarritz", drawn(listed("grande-plage", 43.4848, -1.5589))) // vie-privee-ok
    // As a surf spot, or a place kept there.
    val spot = CatalogueSpot("biarritz-plage-du-port-vieux", "Plage du Port Vieux", "Biarritz", 43.4825, -1.5679) // vie-privee-ok
    assertNull(drawn(FollowedBeach(Place(spot.name, spot.lat, spot.lon), "k", spot = spot)))
    assertEquals("hossegor", drawn(graviere))
  }

  @Test
  fun `a drawn beach shows the hour of its answer, another one the picture of all`() {
    val t = at(9)
    val drawn = requireNotNull(requireNotNull(away(read(point(t), t), read(warnings(t), t), t)).still)
    assertEquals("hossegor", drawn.place.file)
    assertEquals(at(10, 30), drawn.ask.t)
    val elsewhere = graviere.copy(at = Place("Plage de Trestel", 48.8225, -3.3552)) // vie-privee-ok
    assertNull(requireNotNull(GoBlock.followed(elsewhere, read(point(t), t), read(warnings(t), t), t)).still)
    assertEquals("biarritz", requireNotNull(GoBlock.beach(snapshot(t), town, beaches, false, t)).still?.place?.file)
  }

  @Test
  fun `a beach without its commune is told by the place it was kept from`() {
    val kept = FollowedBeach(Place("Plage Centrale", 44.0, -1.3), "k", near = "Seignosse", beachId = "b")
    assertEquals("Plage Centrale, près de Seignosse", GoBlock.nameOf(kept).replace('\u00A0', ' '))
    assertEquals("Plage de Seignosse", GoBlock.nameOf(kept.copy(at = Place("Plage de Seignosse", 44.0, -1.3))))
  }

  // --------------------------------------------------------------------------------------------------------- the trip

  private val route = SavedRoute("r", "Dax → Bayonne", RouteProfile.CAR, emptyList(), emptyList(), 50_000, 1200, List(2) { RouteSample(it, 43.7, -1.05, null, 0.0, it * 1200, "43.7,-1.05", "43.7,-1.05") })

  /** The weather along the route asked at [askedUtc]: an hour of rain by 5 minutes, dry; the gusts and the hail of six hours. */
  private fun read(askedUtc: Long, vararg w: RouteWarning, rain: Double = 0.0) =
    GoTripRead(
      route,
      RouteWeatherResponse(
        samples = emptyList(),
        warnings = w.toList(),
        attribution = "",
        disclaimer = "",
        rainSoonByCell = mapOf("43.7,-1.05" to RouteRainSeries("ok", askedUtc, 5, List(24) { rain })),
        gustHailSoonByCell = mapOf("43.7,-1.05" to RouteGustHailSeries("ok", List(24) { askedUtc + it * 900L }, List(24) { 20.0 }, List(24) { 0.0 }, List(24) { 0.0 })),
        hourlyByCell = mapOf("43.7,-1.05" to List(12) { RouteHourlyPoint(askedUtc - 3600 + it * 3600L, 20.0, 0.0, null, 20.0) }),
        warningsRead = true,
      ),
      askedUtc,
    )

  private fun trip(read: GoTripRead?, nowUtc: Long) = GoBlock.trip(read, snapshot(nowUtc), nowUtc)

  @Test
  fun `a trip says nothing before its first read, and that it does not know when that read failed`() {
    assertNull(trip(null, at(9)))
    assertNull(trip(GoTripRead(route), at(9)))
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), trip(GoTripRead(route, failed = true), at(9))?.answer)
  }

  @Test
  fun `a trip read once says yes for a quarter of an hour, then that it does not know`() {
    val r = read(at(9))
    val yes = (0..12 * 60).filter { trip(r, at(9, it))?.answer == GoAnswer.Dry }
    assertEquals((0..15).toList(), yes)
    for (min in 16..12 * 60) assertTrue("$min", trip(r, at(9, min))?.answer is GoAnswer.Unknown)
    // A clock put back does not make it young again.
    assertTrue(trip(r, at(8))?.answer is GoAnswer.Unknown)
  }

  @Test
  fun `once the read in its place has failed, a trip keeps the danger it held, not its yes`() {
    val t = at(9)
    assertEquals(GoAnswer.Dry, trip(read(t), at(9, 5))?.answer)
    assertEquals(unread, trip(read(t).copy(failed = true), at(9, 5))?.answer)
    val storm = RouteWarning("w", "RED", "thunderstorm", null, null, null, t, at(18), null, null, null)
    assertTrue(trip(read(t, storm).copy(failed = true), at(9, 5))?.answer is GoAnswer.Warned)
    assertTrue(trip(read(t, storm).copy(failed = true), at(14))?.answer is GoAnswer.Warned)
  }

  @Test
  fun `a rain read for now is not that of an hour later`() {
    assertEquals(GoAnswer.Wet, trip(read(at(9), rain = 3.0), at(9))?.answer)
    // The minutes read are over: nothing is made up from them.
    assertTrue(trip(read(at(9), rain = 3.0), at(16))?.answer is GoAnswer.Unknown)
  }

  /** Asked at 8:15 for a departure at 9:00; the rain is there until 8:55, or from then on. */
  private fun readFor(leaves: RouteDeparture, wetBefore: Double, wetFrom: Double): GoTripRead {
    val r = read(at(8, 15))
    val steps = List(24) { if (at(8, 15) + it * 300L < at(8, 55)) wetBefore else wetFrom }
    return r.copy(weather = r.weather!!.copy(rainSoonByCell = mapOf("43.7,-1.05" to RouteRainSeries("ok", at(8, 15), 5, steps))), leaves = leaves)
  }

  @Test
  fun `a trip with a departure to come is answered for that departure, not for now`() {
    val nine = RouteDeparture(at(9), 7200)
    val wetNow = trip(readFor(nine, wetBefore = 1.0, wetFrom = 0.0), at(8, 15))!!
    assertEquals(GoAnswer.Dry, wetNow.answer)
    assertEquals(at(9), wetNow.leavesUtc)
    assertEquals(7200, wetNow.offsetS)
    assertEquals(GoAnswer.Wet, trip(readFor(nine, wetBefore = 0.0, wetFrom = 1.0), at(8, 15))?.answer)
    // The same weather, for a trip that leaves now.
    assertEquals(GoAnswer.Wet, trip(readFor(nine, wetBefore = 1.0, wetFrom = 0.0).copy(leaves = null), at(8, 15))?.answer)
  }

  @Test
  fun `a warning counts when it is in force at the departure`() {
    fun storm(from: Long, to: Long) = RouteWarning("w", "ORANGE", "thunderstorm", null, null, null, from, to, null, null, null)
    fun answer(w: RouteWarning) = trip(read(at(8, 15), w).copy(leaves = RouteDeparture(at(9), 7200)), at(8, 15))?.answer
    assertEquals(GoAnswer.Dry, answer(storm(at(7), at(8, 45))))
    assertTrue(answer(storm(at(9, 5), at(12))) is GoAnswer.Warned)
  }

  @Test
  fun `a danger read before the departure was the one to tell is kept when its own read fails`() {
    val red = RouteWarning("w", "RED", "thunderstorm", null, null, null, at(7), at(18), null, null, null)
    val over = RouteWarning("w", "RED", "thunderstorm", null, null, null, at(7), at(8, 30), null, null, null)
    fun failed(w: RouteWarning) = trip(read(at(8, 14), w).copy(failed = true, leaves = RouteDeparture(at(9), 7200)), at(8, 15))!!
    assertTrue(failed(red).answer is GoAnswer.Warned)
    assertEquals(at(9), failed(red).leavesUtc)
    // Over by then; what was read vouches for nothing.
    assertEquals(unread, failed(over).answer)
  }

  @Test
  fun `the departure is told up to its minute, then the trip leaves now`() {
    val r = readFor(RouteDeparture(at(9), 7200), wetBefore = 0.0, wetFrom = 0.0).copy(askedUtc = at(8, 55))
    assertEquals(at(9), trip(r, at(9))?.leavesUtc)
    val after = trip(r, at(9, 1))!!
    assertNull(after.leavesUtc)
    assertNull(after.offsetS)
    assertEquals(GoAnswer.Dry, after.answer)
  }

  @Test
  fun `the departure is told whatever the answer is`() {
    val nine = RouteDeparture(at(9), 7200)
    val orange = RouteWarning("w", "ORANGE", "wind", null, null, null, at(8), at(18), null, null, null)
    val reads = listOf(read(at(8, 15)), read(at(8, 15), rain = 3.0), read(at(8, 15), orange), read(at(8, 15)).copy(failed = true), GoTripRead(route, failed = true)).map { it.copy(leaves = nine) }
    val cards = reads.map { trip(it, at(8, 15))!! }
    assertEquals(listOf("Dry", "Wet", "Warned", "Unknown", "Unknown"), cards.map { it.answer.javaClass.simpleName })
    for (c in cards) assertEquals("Départ 9 h", GoWords.of(c.answer, c.offsetS!!, c.leavesUtc).more?.replace('\u00A0', ' '))
  }

  @Test
  fun `the road is drawn at the hour of the departure`() {
    // 20:00, still light; the trip leaves at 23:00.
    assertEquals(R.drawable.go_road_clear, trip(read(at(20)), at(20))?.picture)
    assertEquals(R.drawable.go_road_night, trip(read(at(20)).copy(leaves = RouteDeparture(at(23), 7200)), at(20))?.picture)
  }

  // ------------------------------------------------------------------------------- the small card « Trajet à venir »

  private fun leaving(direction: RouteDirection = RouteDirection.OUTBOUND) = RouteSchedule(direction = direction, departureLocalTime = "17:30")

  /** Whether the small card of [saved] gives way to a block that tells of [told]. */
  private fun hidden(told: SavedRoute?, saved: SavedRoute = route, schedule: RouteSchedule? = null) = GoBlock.small(told, listOf(saved to schedule)) == null

  @Test
  fun `the small card gives way to the answer of the same trip, the same way, whatever it is`() {
    val t = at(9)
    val orange = RouteWarning("w", "ORANGE", "wind", null, null, null, t, at(18), null, null, null)
    val answers = listOf(read(t), read(t, rain = 3.0), read(t, orange), read(t).copy(failed = true), GoTripRead(route, failed = true)).map { trip(it, t) }
    assertEquals(listOf("Dry", "Wet", "Warned", "Unknown", "Unknown"), answers.map { it?.answer?.javaClass?.simpleName })
    for (a in answers) assertTrue("${a?.answer}", hidden(GoBlock.told(route, a, signedIn = true)))
    // It is the trip by its id: a name or a departure changed since does not make another one of it.
    assertTrue(hidden(route, route.copy(name = "Au travail")))
  }

  @Test
  fun `the small card stays for another trip and for the way back, not for a departure the answer tells`() {
    assertFalse(hidden(route, route.copy(id = "other")))
    assertFalse(hidden(route, route.copy(id = "other"), leaving()))
    assertFalse(hidden(route, schedule = leaving(RouteDirection.RETURN)))
    assertTrue(hidden(route, schedule = leaving()))
  }

  @Test
  fun `the trip the answer tells of does not hide another one that leaves soon`() {
    val other = route.copy(id = "other")
    val coming = listOf(route to leaving(), other to leaving(), route to null)
    assertEquals(other to leaving(), GoBlock.small(route, coming))
    // Without the block, the first that leaves; with nothing that leaves, the first one saved.
    assertEquals(route to leaving(), GoBlock.small(null, coming))
    assertEquals(other to null, GoBlock.small(route, listOf(other to null)))
    assertNull(GoBlock.small(route, listOf(route to leaving(), route to null)))
    assertNull(GoBlock.small(null, emptyList()))
  }

  @Test
  fun `the small card stays where the block tells of no trip`() {
    // The block taken off the page, or drawn for the beach alone.
    assertFalse(hidden(null))
    // No account: nothing is read, no answer will come.
    assertNull(GoBlock.told(route, null, signedIn = false))
    assertFalse(hidden(GoBlock.told(route, null, signedIn = false)))
    assertNull(GoBlock.told(null, null, signedIn = true))
  }

  @Test
  fun `the small card does not come up before the first answer, only to go when it is there`() {
    val opening = listOf(null, GoTripRead(route)).map { trip(it, at(9)) }
    assertEquals(listOf(null, null), opening)
    for (road in opening) assertTrue(hidden(GoBlock.told(route, road, signedIn = true)))
    // An answer still on the page once signed out: the card comes back when it goes, not before.
    assertTrue(hidden(GoBlock.told(route, trip(read(at(9)), at(9)), signedIn = false)))
  }

  @Test
  fun `warnings read without the weather answer for themselves, and leave the forecast its age`() {
    fun snap(readUtc: Long, vararg w: Vigilance) = snapshot(at(9), warnings(readUtc, *w).copy(fetchedAtUtc = readUtc))
    // The weather of 9, the warnings of 9:40: nothing in force, and a forecast under an hour old.
    assertTrue(said(snap(at(9, 40)), at(9, 41)) is GoAnswer.Yes)
    assertEquals(GoAnswer.Unknown(GoAnswer.Unread.Rain), said(snap(at(10, 5)), at(10, 5)))
    assertTrue(said(snap(at(10, 5), warning("RED", at(10), at(18))), at(10, 5)) is GoAnswer.Warned)
    // The clock put back since the last of the two reads: nothing tells the age of the weather any more.
    assertTrue(said(snap(at(9, 40)), at(9, 30)) is GoAnswer.Unknown)
  }

  @Test
  fun `warnings that the last read did not bring give no yes, and what they held is still said`() {
    fun snap(vararg w: Vigilance) = snapshot(at(9), warnings(at(8, 55), *w).copy(fetchedAtUtc = at(8, 55), kept = true))
    assertEquals(unread, said(snap(), at(9)))
    assertTrue(said(snap(warning("ORANGE", at(8), at(17))), at(9)) is GoAnswer.Warned)
  }

  // ------------------------------------------------------------------------------------------------------------ the mountain

  private val winter = 1799881200L // 14 January 2027, midnight in Paris

  private fun snowy(h: Int, min: Int = 0) = winter + h * 3600L + min * 60

  private val chalet = FollowedArea(SkiArea("ski-x", "La Clusaz", 45.9, 6.45, 1.0, 1050, 2450, 40, country = "FR"), "chalet", starred = false)

  /** What the phone holds of an end of the area, read at [readUtc]; [wallUtc]: by its own clock. */
  private fun end(readUtc: Long, tempC: Double, wallUtc: Long = readUtc, gustKmh: Double? = 20.0) =
    NearbyRead(point(readUtc).copy(utcOffsetS = 3600, tempC = tempC, hours = (0 until 96).map { HourWeather(snowy(it), tempC, 0.0, 10.0, gustKmh, 270.0, 1, it % 24 in 8..16, feelsLikeC = tempC) }), wallUtc, known = true)

  private fun bulletin(level: Int?, until: Long, from: Long = snowy(-8)) =
    NearbyRead(AvalancheBulletin("Aravis", level, emptyList(), emptyList(), null, null, emptyList(), from, until, null, null, listOf(Danger(level, from, until))), from, known = true)

  private fun allClear(readUtc: Long, vararg w: Vigilance, wallUtc: Long = readUtc) = NearbyRead(warnings(readUtc, *w), wallUtc, known = true)

  private fun mountain(readUtc: Long, nowUtc: Long, bulletin: NearbyRead? = bulletin(2, snowy(18)), warnings: NearbyRead? = allClear(readUtc), area: FollowedArea = chalet) =
    GoBlock.mountain(area, end(readUtc, -5.0), end(readUtc, 0.0), bulletin, warnings, null, nowUtc)

  private fun unknown(what: GoAnswer.Unread) = GoAnswer.Unknown(what)

  @Test
  fun `a mountain waits for all its first reads, and says it does not know when they bring nothing`() {
    val now = snowy(8)
    val failed = NearbyRead(failed = true)
    assertNull(GoBlock.mountain(chalet, null, null, null, null, null, now))
    assertNull(mountain(now, now, bulletin = null))
    assertNull(mountain(now, now, warnings = null))
    assertEquals(unread, GoBlock.mountain(chalet, failed, failed, failed, failed, null, now)?.answer)
    assertEquals(unknown(GoAnswer.Unread.Bulletin), mountain(now, now, bulletin = failed)?.answer)
    assertEquals(unknown(GoAnswer.Unread.NoBulletin), mountain(now, now, bulletin = NearbyRead(null, now, known = true))?.answer)
    assertEquals(unknown(GoAnswer.Unread.Top), GoBlock.mountain(chalet, failed, end(now, 0.0), bulletin(2, snowy(18)), allClear(now), null, now)?.answer)
    // A danger is said without the weather nor the warnings, and a red warning before it.
    assertEquals(GoAnswer.No(GoAnswer.Why.Avalanche, 3), GoBlock.mountain(chalet, failed, failed, bulletin(3, snowy(18)), failed, null, now)?.answer)
    assertTrue(mountain(now, now, bulletin(5, snowy(18)), allClear(now, warning("RED", snowy(6), snowy(30), "avalanche")))?.answer is GoAnswer.Warned)
  }

  @Test
  fun `an area that does not say both its altitudes has no weather of its own, never a yes`() {
    val flat = chalet.copy(area = chalet.area.copy(topM = null))
    assertEquals(unknown(GoAnswer.Unread.Top), mountain(snowy(8), snowy(8), area = flat)?.answer)
  }

  @Test
  fun `a page of a mountain left open minute after minute never says yes from what is old`() {
    val yes = (0..12 * 60).filter { mountain(snowy(8), snowy(8, it))?.answer is GoAnswer.Yes }
    // The warnings hold half an hour, as on the head of the page.
    assertEquals((0..29).toList(), yes)
    // Warnings read again alone do not make the weather younger: an hour, to the minute.
    fun later(min: Int) = mountain(snowy(8), snowy(8, min), warnings = allClear(snowy(8, min)))?.answer
    assertTrue(later(60) is GoAnswer.Yes)
    for (min in 61..180) assertEquals("$min", unknown(GoAnswer.Unread.Top), later(min))
  }

  @Test
  fun `a copy kept on the phone says nothing the days after, but the danger until its bulletin ends`() {
    val high = bulletin(4, snowy(18))
    for (hour in 9..72) {
      val now = snowy(hour)
      assertFalse("$hour", mountain(snowy(8), now)?.answer is GoAnswer.Yes)
      // From 14:01 on it is the day after that is told, which this bulletin is not of.
      assertEquals("$hour", hour <= 14, mountain(snowy(8), now, high)?.answer is GoAnswer.No)
    }
  }

  @Test
  fun `the bulletin ends while everything else is read again`() {
    val answers = (9..40).associateWith { mountain(snowy(it), snowy(it), bulletin(1, snowy(18)))?.answer }
    assertEquals((9..14).toList(), answers.filterValues { it is GoAnswer.Yes }.keys.toList())
    // While it holds, only that of the day after is wanting; then none is read.
    for (h in 15..40) assertEquals("$h", unknown(if (h < 18) GoAnswer.Unread.BulletinTomorrow else GoAnswer.Unread.Bulletin), answers[h])
    // That of the evening covers the day after.
    assertTrue(mountain(snowy(20), snowy(20), bulletin(2, snowy(42), from = snowy(16)))?.answer is GoAnswer.Yes)
  }

  @Test
  fun `a phone whose clock is wrong or was put back says no yes for a mountain from it`() {
    fun at(wallRead: Long, wall: Long) = GoBlock.mountain(chalet, end(snowy(9), -5.0, wallRead), end(snowy(9), 0.0, wallRead), bulletin(2, snowy(18)), allClear(snowy(9), wallUtc = wallRead), null, wall)?.answer
    assertTrue(at(snowy(7), snowy(7, 10)) is GoAnswer.Yes)
    assertEquals(unread, at(snowy(7), snowy(7, 31)))
    assertFalse(at(snowy(9), snowy(7)) is GoAnswer.Yes)
  }

  @Test
  fun `a mountain has its own picture, its name and its day, and the real one is drawn`() {
    val now = snowy(8)
    val fine = requireNotNull(mountain(now, now))
    assertEquals(listOf("La Clusaz", R.drawable.go_mountain_clear, GoSubject.Mountain, null, 3600), listOf(fine.name, fine.picture, fine.subject, fine.still, fine.offsetS))
    assertEquals(R.drawable.go_mountain_grey, mountain(now, now, bulletin(3, snowy(18)))?.picture)
    val brevent = chalet.copy(area = chalet.area.copy(id = "ski-brevent-flegere-chamonix-b29b"))
    val still = requireNotNull(GoBlock.mountain(brevent, end(now, -5.0), end(now, 0.0), bulletin(2, snowy(18)), allClear(now), 1200.0, now)?.still)
    assertEquals(listOf("chamonix", snowy(9, 30), 1200.0), listOf(still.place.file, still.ask.t, still.ask.snowFromM))
  }
}

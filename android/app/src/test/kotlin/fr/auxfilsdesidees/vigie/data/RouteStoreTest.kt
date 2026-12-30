package fr.auxfilsdesidees.vigie.data

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Which saved routes leave soon, and when. */
class RouteStoreTest {
  private fun utc(iso: String) = Instant.parse(iso).epochSecond

  private fun route(id: String, vararg s: RouteSchedule) = SavedRoute(id, id, RouteProfile.CAR, emptyList(), emptyList(), 1000, 600, emptyList(), schedules = s.toList())

  private val out = RouteSchedule(departureLocalTime = "08:00", leadMinutes = 45)

  // Monday 7 December 2026: 8:00 in Paris is 7:00 UTC.
  private val departure = utc("2026-12-07T07:00:00Z")

  private fun next(route: SavedRoute, nowUtc: Long, direction: RouteDirection = RouteDirection.OUTBOUND) = RouteStore.nextDeparture(route, direction, nowUtc)

  @Test
  fun `a departure is told from its lead time to its minute, on its days alone`() {
    val r = route("a", out)
    assertNull(next(r, departure - 45 * 60 - 1))
    assertEquals(RouteDeparture(departure, 3600), next(r, departure - 45 * 60))
    assertEquals(RouteDeparture(departure, 3600), next(r, departure))
    assertNull(next(r, departure + 1))
    // The Sunday before.
    assertNull(next(r, departure - 24 * 3600 - 600))
    assertNull(next(route("a", out.copy(enabled = false)), departure - 600))
    assertNull(next(route("a", out.copy(departureLocalTime = "tôt")), departure - 600))
  }

  @Test
  fun `a schedule that skips the holidays has no departure on one`() {
    val newYear = utc("2027-01-01T06:30:00Z")
    assertNull(next(route("a", out.copy(skipFrHolidays = true)), newYear))
    assertEquals(newYear + 1800, next(route("a", out), newYear)?.utc)
    assertEquals(departure, next(route("a", out.copy(skipFrHolidays = true)), departure - 600)?.utc)
  }

  @Test
  fun `the holidays are those of the site`() {
    fun days(year: Int) = generateSequence(LocalDate.of(year, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == year }.filter { it in FrenchHolidays }.map { it.toString().drop(5) }.toList()
    assertEquals(listOf("01-01", "04-21", "05-01", "05-08", "05-29", "06-09", "07-14", "08-15", "11-01", "11-11", "12-25"), days(2025))
    assertEquals(listOf("01-01", "04-06", "05-01", "05-08", "05-14", "05-25", "07-14", "08-15", "11-01", "11-11", "12-25"), days(2026))
    assertEquals(listOf("01-01", "03-29", "05-01", "05-06", "05-08", "05-17", "07-14", "08-15", "11-01", "11-11", "12-25"), days(2027))
  }

  @Test
  fun `each way has its own departure, and the soonest comes first`() {
    val back = out.copy(direction = RouteDirection.RETURN, departureLocalTime = "08:10")
    val r = route("a", out.copy(departureLocalTime = "08:20"), back, out)
    val now = departure - 600
    assertEquals(departure, next(r, now)?.utc)
    assertEquals(departure + 600, next(r, now, RouteDirection.RETURN)?.utc)
    assertEquals(departure + 1200, next(r, departure + 60)?.utc)
  }

  @Test
  fun `the hour of a departure is that of its own time zone, in summer too`() {
    assertEquals(7200, next(route("a", out), utc("2026-07-06T05:30:00Z"))?.offsetS)
    val island = route("a", out.copy(timeZone = "Indian/Reunion"))
    assertEquals(RouteDeparture(utc("2026-12-07T04:00:00Z"), 14_400), next(island, utc("2026-12-07T03:30:00Z")))
  }

  @Test
  fun `every route that leaves soon is told, in the order they are saved`() {
    val routes = listOf(route("a", out.copy(departureLocalTime = "18:00")), route("b", out), route("c", out.copy(departureLocalTime = "07:55")))
    assertEquals(listOf("b", "c"), RouteStore.leavingSoon(routes, departure - 600).map { it.first.id })
  }
}

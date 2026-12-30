package fr.auxfilsdesidees.vigie.data

import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/**
 * Shared reactive holder (`StateFlow<List<SavedRoute>>`) wired across `SeaMapScreen`, `SettingsScreen`,
 * and `VigieApp` via `Navigation.kt`, backed by local JSON cache in [prefs] so saved routes stay
 * available immediately and survive offline starts.
 */
class RouteStore(private val prefs: KeyValue) {
  private val _routes = MutableStateFlow(loadFromPrefs())
  val routes: StateFlow<List<SavedRoute>> = _routes.asStateFlow()

  fun hasRoutes(): Boolean = _routes.value.isNotEmpty()

  fun findById(id: String): SavedRoute? = _routes.value.firstOrNull { it.id == id }

  fun replaceAll(list: List<SavedRoute>) {
    _routes.value = list
    persist(list)
  }

  fun upsert(route: SavedRoute) {
    val current = _routes.value
    val next =
      if (current.any { it.id == route.id }) current.map { if (it.id == route.id) route else it }
      else listOf(route) + current
    replaceAll(next)
  }

  fun remove(routeId: String) {
    replaceAll(_routes.value.filterNot { it.id == routeId })
  }

  fun clear() {
    replaceAll(emptyList())
  }

  /** The first of the saved routes that leave soon ([leavingSoon]), with its schedule. */
  fun activePreDeparture(nowUtc: Long = System.currentTimeMillis() / 1000): Pair<SavedRoute, RouteSchedule>? = leavingSoon(_routes.value, nowUtc).firstOrNull()

  /** Returns the probable direction (`OUTBOUND` morning / `RETURN` afternoon) when opening a saved route manually. */
  fun guessedDirection(route: SavedRoute, nowUtc: Long = System.currentTimeMillis() / 1000): RouteDirection {
    activePreDeparture(nowUtc)?.takeIf { it.first.id == route.id }?.let { return it.second.direction }
    val localHour = Instant.ofEpochSecond(nowUtc).atZone(ZoneId.systemDefault()).hour
    return if (localHour >= 14 && route.schedules.any { it.direction == RouteDirection.RETURN }) {
      RouteDirection.RETURN
    } else {
      RouteDirection.OUTBOUND
    }
  }

  private fun loadFromPrefs(): List<SavedRoute> {
    val raw = prefs.read(KEY_ROUTES)?.takeIf { it.isNotBlank() } ?: return emptyList()
    val obj = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyList()
    return RouteRepository.parseSavedRoutes(obj["routes"] as? JsonArray)
  }

  private fun persist(list: List<SavedRoute>) {
    val json = buildJsonObject {
      put("routes", buildJsonArray { list.forEach { add(RouteRepository.serializeSavedRoute(it)) } })
    }.toString()
    prefs.write(KEY_ROUTES, json)
  }

  companion object {
    const val KEY_ROUTES = "saved_routes_cache"

    private fun zoneOf(schedule: RouteSchedule): ZoneId = runCatching { ZoneId.of(schedule.timeZone) }.getOrDefault(ZoneId.systemDefault())

    /** The departure of [schedule] on the day of [nowUtc] in its own time zone; null when its hour is not one. */
    fun departure(schedule: RouteSchedule, nowUtc: Long): RouteDeparture? {
      val time = parseLocalTime(schedule.departureLocalTime) ?: return null
      val zone = zoneOf(schedule)
      val at = ZonedDateTime.ofInstant(Instant.ofEpochSecond(nowUtc), zone).toLocalDate().atTime(time).atZone(zone)
      return RouteDeparture(at.toEpochSecond(), at.offset.totalSeconds)
    }

    fun departureUtc(schedule: RouteSchedule, nowUtc: Long): Long? = departure(schedule, nowUtc)?.utc

    /**
     * Those of [routes] that leave soon, in their order, each with the schedule that says so: its departure of today, on one of its ISO
     * weekdays and not on a holiday it skips, is within `[now, now + leadMinutes]`.
     */
    fun leavingSoon(routes: List<SavedRoute>, nowUtc: Long): List<Pair<SavedRoute, RouteSchedule>> =
      routes.flatMap { route ->
        route.schedules
          .filter { s ->
            val today = ZonedDateTime.ofInstant(Instant.ofEpochSecond(nowUtc), zoneOf(s)).toLocalDate()
            val leaves = departureUtc(s, nowUtc)
            s.enabled && today.dayOfWeek.value in s.weekdays && !(s.skipFrHolidays && today in FrenchHolidays) && leaves != null && nowUtc in leaves - s.leadMinutes * 60L..leaves
          }
          .map { route to it }
      }

    /** The next departure of [route] that way ([direction]) when it leaves soon; null when it does not. */
    fun nextDeparture(route: SavedRoute, direction: RouteDirection, nowUtc: Long): RouteDeparture? =
      leavingSoon(listOf(route), nowUtc).filter { (_, s) -> s.direction == direction }.mapNotNull { (_, s) -> departure(s, nowUtc) }.minByOrNull { it.utc }

    private fun parseLocalTime(raw: String): LocalTime? =
      runCatching {
        val parts = raw.split(':')
        LocalTime.of(parts[0].toInt(), parts[1].toInt())
      }.getOrNull()
  }
}

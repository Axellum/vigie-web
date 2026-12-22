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

  /**
   * Returns the first active pre-departure `(route, schedule)` whose local departure falls within
   * `[now, now + leadMinutes]` today (on an enabled ISO weekday), for the quick-launch Home card.
   */
  fun activePreDeparture(nowUtc: Long = System.currentTimeMillis() / 1000): Pair<SavedRoute, RouteSchedule>? {
    val nowInstant = Instant.ofEpochSecond(nowUtc)
    for (route in _routes.value) {
      for (schedule in route.schedules) {
        if (!schedule.enabled) continue
        val isoWeekday = ZonedDateTime.ofInstant(nowInstant, zoneOf(schedule)).dayOfWeek.value
        if (isoWeekday !in schedule.weekdays) continue
        val depEpoch = departureUtc(schedule, nowUtc) ?: continue
        val windowStart = depEpoch - schedule.leadMinutes * 60L
        if (nowUtc in windowStart..depEpoch) {
          return route to schedule
        }
      }
    }
    return null
  }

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

    /** The departure of [schedule] on the day of [nowUtc] in its own time zone (epoch seconds); null when its hour is not one. */
    fun departureUtc(schedule: RouteSchedule, nowUtc: Long): Long? {
      val time = parseLocalTime(schedule.departureLocalTime) ?: return null
      val zone = zoneOf(schedule)
      return ZonedDateTime.ofInstant(Instant.ofEpochSecond(nowUtc), zone).toLocalDate().atTime(time).atZone(zone).toEpochSecond()
    }

    private fun parseLocalTime(raw: String): LocalTime? =
      runCatching {
        val parts = raw.split(':')
        LocalTime.of(parts[0].toInt(), parts[1].toInt())
      }.getOrNull()
  }
}

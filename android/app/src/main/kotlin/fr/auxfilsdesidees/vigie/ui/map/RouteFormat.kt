package fr.auxfilsdesidees.vigie.ui.map

import androidx.annotation.StringRes
import fr.auxfilsdesidees.vigie.data.RouteApiException
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.RoutePlan
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWindowSlot
import fr.auxfilsdesidees.vigie.ui.Welcome
import fr.auxfilsdesidees.vigie.ui.Words
import java.io.IOException
import java.util.Locale
import kotlin.math.roundToInt

/** Display helpers for the route screens, following the app language ([Lang]) and hiding unknown values. */
internal object RouteFormat {
  private const val NBSP = '\u00A0'

  private fun decimal(value: Double, digits: Int): String {
    val raw = String.format(Locale.ROOT, "%.${digits}f", value)
    val zero = if (digits > 0) "0.${"0".repeat(digits)}" else "0"
    val clean = if (raw == "-$zero") zero else raw
    return if (Lang.en) clean else clean.replace('.', ',')
  }

  /** Route length: one decimal in km from 1 km up, whole metres below. */
  fun distance(distanceM: Int): String =
    if (distanceM >= 1000) "${decimal(distanceM / 1000.0, 1)}${NBSP}km"
    else "$distanceM${NBSP}m"

  /** Rain rate with one decimal: « 1,2 mm/h » in French, « 1.2 mm/h » in English. */
  fun rainRate(mmH: Double): String = "${decimal(mmH, 1)}${NBSP}mm/h"

  /** Distance mark along the route for `R.string.route_stop_km`. */
  fun stopKm(distM: Double): String = decimal(distM / 1000.0, 1)

  /** Hail accumulation for `R.string.route_stop_hail`. */
  fun hail(kgM2: Double): String = decimal(kgM2, 2)

  /**
   * A duration in whole minutes, the app's way ([Welcome.gap]): « 1 h 05 », « 2 h », « 5 min »; « 1h 5m », « 2h », « 5 min »
   * in English. Under a minute: « 1 min ».
   */
  fun duration(durationS: Int): String = Welcome.gap((durationS / 60).coerceAtLeast(1) * 60)

  /** A temperature, « 12 °C », the space before the unit unbreakable. */
  fun temp(c: Double): String = "${HomeBoard.fmt(Units.temp.of(c))}$NBSP${Units.tempUnit()}"

  /** The temperatures along a route, « 3 à 12 °C »; one number where they round to the same. */
  fun tempRange(min: Double, max: Double): String {
    val (low, high) = listOf(min, max).map { HomeBoard.fmt(Units.temp.of(it)) }
    return if (low == high) temp(max) else "$low ${Lang.pick("à", "to")} $high$NBSP${Units.tempUnit()}"
  }

  /** A value of a stop and where it comes from, « 1,2 mm/h (AROME-PI) »; the value alone when its source is not given. */
  fun withSource(value: String, source: String?): String = sourceName(source)?.let { "$value ($it)" } ?: value

  /** The name of a source by the code of the server or of the app (`RouteRainSource` of the site); null for « none » and one not known. */
  private fun sourceName(source: String?): String? =
    when (source) {
      "piaf" -> "PIAF"
      "antilles_radar" -> "radar"
      "arome_pi" -> "AROME-PI"
      "hourly" -> Lang.pick("prévision horaire", "hourly forecast")
      else -> null
    }

  /** The word of a [RouteProfile], the one its chip in the route screen shows (« Rando », « Hike »); never its [RouteProfile.wire]. */
  fun profileRes(profile: RouteProfile): Int =
    when (profile) {
      RouteProfile.CAR -> R.string.route_profile_car
      RouteProfile.BIKE -> R.string.route_profile_bike
      RouteProfile.FOOT -> R.string.route_profile_foot
    }

  /**
   * Why a route could not be planned or its weather read, by the code of the server or of the app. The routes are planned in
   * France only, and the server says so for a point its engines have no map of (`routing_unavailable`); a route it finds no
   * path for, or one from a server that does not tell the two apart, is `upstream`, which may also be a passing fault: both
   * words say where it works.
   */
  @StringRes
  fun planErrorRes(code: String): Int =
    when (code) {
      "bike_routing_unavailable" -> R.string.route_err_bike_unavailable
      "gmaps_unreadable" -> R.string.route_err_gmaps
      "here_unavailable" -> R.string.route_err_here
      "missing_waypoints" -> R.string.route_err_waypoints
      "weather_failed" -> R.string.route_err_weather
      "routing_unavailable" -> R.string.route_err_france_only
      "upstream" -> R.string.route_err_upstream
      else -> R.string.route_err_plan
    }

  /** Why a route could not be saved, in the words of its window; [signedIn], the refusal is of the account's session. */
  @StringRes
  fun saveErrorRes(err: Throwable, signedIn: Boolean): Int =
    when {
      err is RouteApiException && err.code == "ephemeral_route" -> R.string.route_save_ephemeral
      err is RouteApiException && err.code == "outdated_route" -> R.string.route_save_outdated
      err is RouteApiException && err.code == "full" -> R.string.route_save_full
      err is RouteApiException && err.status == 400 -> R.string.route_save_invalid
      err is RouteApiException && err.status == 401 && signedIn -> R.string.route_save_signed_out
      err is IOException -> R.string.route_save_offline
      else -> R.string.route_save_failed
    }

  /**
   * What to do before a route changed since its path was made can be saved. Computing would replace an imported trace by
   * another path, or lose it when no route is found.
   */
  @StringRes
  fun outdatedRes(plan: RoutePlan): Int =
    if (plan.engine.startsWith("local:")) R.string.route_save_outdated_trace else R.string.route_save_outdated

  /** « Gap » of « Gap (Provence-Alpes-Côte d'Azur) »: the names of two towns with their regions are cut at 60 letters. */
  fun townOf(label: String): String = label.replace(Regex(""" \([^()]*\)$"""), "").trim()

  /** Subtitle of a saved route row, its profile's word ([profileRes]) and its length: « Vélo · 12 km », « Bike · 12 km ». */
  fun savedRouteSubtitle(profileWord: String, distanceM: Int): String = "$profileWord · ${Words.km(distanceM / 1000.0)}"

  /** The days an alert watches a route: « du lundi au vendredi, sauf jours fériés », « Monday to Friday, except French public holidays ». */
  fun scheduleDays(schedule: RouteSchedule): String =
    Words.weekdays(schedule.weekdays) + if (schedule.skipFrHolidays && schedule.weekdays.isNotEmpty()) Lang.pick(", sauf jours fériés", ", except French public holidays") else ""

  /** Main metric under a departure-window chip, or null when neither rain nor gust is known. */
  fun windowSlotMetric(slot: RouteWindowSlot): String? =
    when {
      slot.maxRainMmH != null && slot.maxRainMmH >= 0.2 -> rainRate(slot.maxRainMmH)
      slot.maxGustKmh != null -> Words.kmh(slot.maxGustKmh)
      else -> null
    }

  /** Display title for a route waypoint, or null when absent (never « … »). */
  fun waypointTitle(wp: RouteWaypoint?, hereLabel: String): String? =
    when {
      wp == null -> null
      wp.isHere -> hereLabel
      !wp.label.isNullOrBlank() -> wp.label
      else -> String.format(Locale.ROOT, "%.2f, %.2f", wp.lat, wp.lon)
    }

  /** Summary title for the collapsed route header, or null when no endpoint is known. */
  fun collapsedRouteTitle(waypoints: List<RouteWaypoint>, hereLabel: String): String? {
    val first = waypointTitle(waypoints.firstOrNull(), hereLabel)
    val last = if (waypoints.size > 1) waypointTitle(waypoints.lastOrNull(), hereLabel) else null
    return listOfNotNull(first, last).takeIf { it.isNotEmpty() }?.joinToString(" → ")
  }
}

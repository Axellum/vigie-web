package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWindowSlot
import fr.auxfilsdesidees.vigie.ui.Words
import java.util.Locale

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

  /** Route duration: « 1 h 05 » / « 2 h » / « 5 min » in French, « 1 h 5 min » / « 2 h » / « 5 min » in English. */
  fun duration(durationS: Int): String {
    val totalMin = (durationS / 60).coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return when {
      h == 0 -> "$m${NBSP}min"
      m == 0 -> "$h${NBSP}h"
      Lang.en -> "$h${NBSP}h $m${NBSP}min"
      else -> "$h${NBSP}h${NBSP}${m.toString().padStart(2, '0')}"
    }
  }

  /** Localized display label for a [RouteProfile]; never alters [RouteProfile.wire]. */
  fun profileLabel(profile: RouteProfile): String =
    when (profile) {
      RouteProfile.CAR -> Lang.pick("voiture", "car")
      RouteProfile.BIKE -> Lang.pick("vélo", "bike")
      RouteProfile.FOOT -> Lang.pick("à pied", "on foot")
    }

  /** Subtitle of a saved route row: « vélo · 12 km » / « bike · 12 km ». */
  fun savedRouteSubtitle(profile: RouteProfile, distanceM: Int): String =
    "${profileLabel(profile)} · ${Words.km(distanceM / 1000.0)}"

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

package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWindowSlot
import fr.auxfilsdesidees.vigie.ui.Words
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Display helpers for the route screens (extracted as-is before localization fixes so the red tests run against the
 * current `origin/main` behaviour).
 */
internal object RouteFormat {
  fun distance(distanceM: Int): String =
    if (distanceM >= 1000) String.format(Locale.FRANCE, "%.1f km", distanceM / 1000.0)
    else "$distanceM m"

  fun rainRate(mmH: Double): String = String.format(Locale.FRANCE, "%.1f mm/h", mmH)

  fun stopKm(distM: Double): String = String.format(Locale.FRANCE, "%.1f", distM / 1000.0)

  fun hail(kgM2: Double): String = String.format(Locale.FRANCE, "%.2f", kgM2)

  fun duration(durationS: Int): String {
    val totalMin = (durationS / 60).coerceAtLeast(1)
    val h = totalMin / 60
    val m = totalMin % 60
    return if (h > 0) "${h}h${String.format(Locale.ROOT, "%02d", m)}" else "$m min"
  }

  fun profileLabel(profile: RouteProfile): String = profile.wire

  fun savedRouteSubtitle(profile: RouteProfile, distanceM: Int): String =
    "${profileLabel(profile)} · ${Words.km(distanceM / 1000.0)}"

  fun windowSlotMetric(slot: RouteWindowSlot): String? =
    when {
      slot.maxRainMmH != null && slot.maxRainMmH >= 0.2 -> String.format(Locale.FRANCE, "%.1f mm/h", slot.maxRainMmH)
      slot.maxGustKmh != null -> "${slot.maxGustKmh.roundToInt()} km/h"
      else -> "–"
    }

  fun waypointTitle(wp: RouteWaypoint?, hereLabel: String): String? =
    when {
      wp == null -> "…"
      wp.isHere -> hereLabel
      !wp.label.isNullOrBlank() -> wp.label
      else -> String.format(Locale.ROOT, "%.2f, %.2f", wp.lat, wp.lon)
    }

  fun collapsedRouteTitle(waypoints: List<RouteWaypoint>, hereLabel: String): String? =
    "${waypointTitle(waypoints.firstOrNull(), hereLabel)} → ${waypointTitle(waypoints.lastOrNull(), hereLabel)}"
}

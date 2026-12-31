package fr.auxfilsdesidees.vigie

import androidx.navigation3.runtime.NavKey
import fr.auxfilsdesidees.vigie.data.GoogleMapsResolver
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.notify.Bells
import java.net.URI
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey

/** « Réglages », opened by the gear. */
@Serializable data object Settings : NavKey

/** « Lieux », in the settings, and from the menu of the places. */
@Serializable data object PlacesPage : NavKey

/** « Ajouter un lieu », from « Lieux » and from the menu of the places. */
@Serializable data object AddPlacePage : NavKey

/** « Plages et spots », from « Lieux » and from « Choisir des spots ». */
@Serializable data object SpotsPage : NavKey

/** « Domaines skiables », from « Lieux ». */
@Serializable data object SkiAreasPage : NavKey

/** « Pages », in the settings. */
@Serializable data object PagesPage : NavKey

/** « Accueil », in the settings. */
@Serializable data object HomeLookPage : NavKey

/** « Heures » or « Jours » ([days]), from « Accueil »: how that strip is drawn. */
@Serializable data class StripPage(val days: Boolean) : NavKey

/** The lines of « Jour et heures », from « Accueil ». */
@Serializable data object LinesPage : NavKey

/** « Apparence », in the settings. */
@Serializable data object AppColorsPage : NavKey

/** « Unités », in the settings. */
@Serializable data object UnitsPage : NavKey

/** « Compte et confidentialité », in the settings. */
@Serializable data object AccountPage : NavKey

/** The official warnings of the place shown, in full (opened from the banner of the Accueil, or by a notification). */
@Serializable data object WarningsPage : NavKey

/**
 * One day of a followed place ([place], its key), hour by hour, opened by a touch on a strip of the Accueil: [day] in days since 1970 at
 * the place, on the hour [hour] (UTC seconds), on now or noon without one.
 */
@Serializable data class DayPage(val place: String, val day: Long, val hour: Long? = null) : NavKey

/** The sea map (the site's `/sea`), opened by the map button of the head of the card. */
@Serializable data object MapPage : NavKey

/** « Alertes », in the settings, opened by the bell of the head of the card too. */
@Serializable data object AlertsPage : NavKey

/** « Déjà reçues », from « Alertes »: what the alerts told in 30 days. */
@Serializable data object ToldPage : NavKey

/** « Trajets réguliers », from « Alertes ». */
@Serializable data object RoutesPage : NavKey

/**
 * A followed place to show at once ([fr.auxfilsdesidees.vigie.data.FollowedPlace.key]): a widget touched opens the tabs on
 * it, a notification of a bell touched opens its warnings ([warnings]), a rain notification its Détails ([rain]). A
 * notification of a slot opens its Mer tab on the spot [spot], one of the snow its Pistes tab on the area [area]; [key] null
 * and [alerts]: no followed place shows them, « Mes alertes » opens instead. [fromNotification] forces a refresh on tap,
 * and [id] is a monotonic sequence number so repeated taps on the same notification are never conflated by state equality.
 */
data class Asked(
  val key: String?,
  val warnings: Boolean = false,
  val rain: Boolean = false,
  val hours: Boolean = false,
  val beaches: Boolean = false,
  val mountain: Boolean = false,
  val map: Boolean = false,
  val route: Boolean = false,
  val routeId: String? = null,
  val routeDirection: RouteDirection? = null,
  val spot: String? = null,
  val area: String? = null,
  val alerts: Boolean = false,
  val fromNotification: Boolean = false,
  val id: Long = 0L,
)

/** Deep-link from a `route_alert` notification to open [MapPage] on the saved route and recommended 30-min slot. */
data class RouteAlertAsked(
  val routeId: String,
  val direction: RouteDirection,
  val atUtc: Long? = null,
  val offsetMin: Int? = null,
  val id: Long = 0L,
)

enum class RouteImportKind {
  MAPS_TEXT,
  MAPS_OR_GEO_URI,
  TRACE_URI,
}

/** Incoming share (`ACTION_SEND`) or file/link view (`ACTION_VIEW`) to inspect on [MapPage] before calculating a route. */
data class RouteImportAsked(
  val kind: RouteImportKind,
  val rawText: String? = null,
  val uriString: String? = null,
  val id: Long = 0L,
)

/** Pure JVM-testable parser for incoming route alerts and Google Maps / GPX / KML / GeoJSON intents. */
object RouteIntentParser {
  fun parseRouteAlert(
    kind: String?,
    target: String?,
    at: String?,
    offsetMin: String?,
    id: Long = 0L,
  ): RouteAlertAsked? {
    if (kind != Bells.ROUTE_ALERT || target.isNullOrBlank()) return null
    val parts = target.split(':')
    val routeId = parts.firstOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val direction = RouteDirection.of(parts.getOrNull(1))
    val parsedOffset = offsetMin?.trim()?.toIntOrNull() ?: parts.getOrNull(2)?.trim()?.toIntOrNull()
    val parsedAt = at?.trim()?.toLongOrNull()
    return RouteAlertAsked(
      routeId = routeId,
      direction = direction,
      atUtc = parsedAt,
      offsetMin = parsedOffset,
      id = id,
    )
  }

  fun parseRouteImport(
    action: String?,
    mimeType: String?,
    dataUriString: String?,
    extraText: String?,
    id: Long = 0L,
  ): RouteImportAsked? {
    if (action == "android.intent.action.SEND") {
      val text = extraText?.trim()?.takeIf { it.isNotEmpty() } ?: return null
      if (mimeType != null && !mimeType.startsWith("text/", ignoreCase = true)) return null
      if (GoogleMapsResolver.extractGeoUri(text) != null || GoogleMapsResolver.extractMapsUrl(text) != null) {
        return RouteImportAsked(RouteImportKind.MAPS_TEXT, rawText = text, id = id)
      }
      return null
    }
    if (action == "android.intent.action.VIEW" && !dataUriString.isNullOrBlank()) {
      val trimmed = dataUriString.trim()
      if (trimmed.startsWith("geo:", ignoreCase = true)) {
        return RouteImportAsked(RouteImportKind.MAPS_OR_GEO_URI, uriString = trimmed, id = id)
      }
      val scheme = runCatching { URI(trimmed).scheme?.lowercase() }.getOrNull()
      if (scheme == "https" && GoogleMapsResolver.isAllowedUrl(trimmed)) {
        return RouteImportAsked(RouteImportKind.MAPS_OR_GEO_URI, uriString = trimmed, id = id)
      }
      if (scheme == "content" || scheme == "file") {
        return RouteImportAsked(RouteImportKind.TRACE_URI, uriString = trimmed, id = id)
      }
    }
    return null
  }
}

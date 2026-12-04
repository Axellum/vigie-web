package fr.auxfilsdesidees.vigie

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable

@Serializable data object Main : NavKey

@Serializable data object Settings : NavKey

/** The official warnings of the place shown, in full (opened from the banner of the Accueil, or by a notification). */
@Serializable data object WarningsPage : NavKey

/** The sea map (the site's `/sea`), opened by the map button of the head of the card. */
@Serializable data object MapPage : NavKey

/** « Mes alertes », opened by the bell of the head of the card. */
@Serializable data object AlertsPage : NavKey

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
  val spot: String? = null,
  val area: String? = null,
  val alerts: Boolean = false,
  val fromNotification: Boolean = false,
  val id: Long = 0L,
)

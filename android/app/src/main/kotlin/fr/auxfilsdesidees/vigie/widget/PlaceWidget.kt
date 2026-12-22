package fr.auxfilsdesidees.vigie.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.ui.HereAge
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard

/**
 * « Vigie · mon lieu »: the home page of the Home Assistant card drawn smaller, as the site's medium and large widgets
 * (2026-11-27): the whole page when the widget has the room for it, else now, the rain of the hour and the next hours or
 * the next days (chosen per widget, [FORECAST]); too small for the card, the frise ([BoardWidget.look]). Its place is chosen
 * when it is placed ([WidgetConfigActivity]) and kept in its own state; it shows the last read of that place kept by the
 * app ([fr.auxfilsdesidees.vigie.data.OfflineCopies]), with its age once it is old. Touching it opens the app on that
 * place.
 */
class PlaceWidget : GlanceAppWidget() {
  override val sizeMode: SizeMode = SizeMode.Exact

  override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
    val first = load(context, getAppWidgetState(context, PreferencesGlanceStateDefinition, id))
    // One read and one painting of each block for all the widget's sizes ([WidgetShared]).
    val shared = WidgetShared(first)
    provideContent {
      // A new place or a new read changes the widget's state (its place, its stamp): the content is read again.
      val prefs = currentState<Preferences>()
      val key = prefs[PLACE]
      val stamp = prefs[STAMP] ?: 0L
      val langEn = !isFrenchLocale(context)
      LaunchedEffect(key, stamp, langEn) { shared.follow(key, stamp, langEn) { load(context, prefs) } }
      val content = shared.content
      val forecast = BoardWidget.forecast(prefs[FORECAST])
      val appearance = WidgetPrefs.appearance(prefs)
      TechnicalAdaptiveBody(content, appWidgetId, appearance, forecast, preferFullCard = true, pictures = shared.pictures)
    }
  }

  /**
   * The widget list's picture, drawn by the same code from an example (Android 15 and later; see
   * [WidgetRefresh.publishPreview]): four cells by three, the card with the next hours.
   */
  override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(300.dp, 320.dp)))

  override suspend fun providePreview(context: Context, widgetCategory: Int) {
    Lang.sync(context)
    val now = System.currentTimeMillis() / 1000
    val view = BoardWidget.sample(now, phoneOffsetS())
    val pictures = WidgetPictures()
    provideContent {
      TechnicalAdaptiveBody(
        content = Content.Ready("", 0L, view, null, now),
        appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
        appearance = WidgetAppearance(),
        forecast = BoardWidget.Forecast.Hours,
        preferFullCard = true,
        pictures = pictures,
      )
    }
  }

  companion object {
    /** The key of the followed place shown ([fr.auxfilsdesidees.vigie.data.FollowedPlace.key]) and its name, kept for « no longer followed ». */
    val PLACE = stringPreferencesKey("place")
    val NAME = stringPreferencesKey("name")

    /** Changed at every new read or new place: the widget then reads its place again. */
    val STAMP = longPreferencesKey("stamp")

    /** The next hours or the next days ([BoardWidget.forecast]: `hours` or `days`), chosen with the place. */
    val FORECAST = stringPreferencesKey("forecast")

    internal suspend fun load(context: Context, prefs: Preferences): Content {
      Lang.sync(context)
      val key = prefs[PLACE]
      val stamp = prefs[STAMP] ?: 0L
      if (key == null) return Content.NoPlace(stamp)
      val places = AppData.places(context)
      val choices = places.load()
      val followed = choices.places.firstOrNull { it.key == key } ?: return Content.Gone(key, stamp, prefs[NAME])
      val now = System.currentTimeMillis() / 1000
      // « Ici » is read while the app is open only: once its position is old, its name says of when.
      val name = HereAge.label(followed.place, places.hereReadUtc(), now)
      val town = followed.place.name.takeIf { it.isNotBlank() && name != followed.place.label }
      val snapshot = AppData.repository(context).saved(followed.place, followed.spots) ?: return Content.Waiting(key, stamp, name)
      val routeStore = RouteStore(AppData.settings(context))
      val activeRoute = routeStore.activePreDeparture(now)
      val firstRoute = routeStore.routes.value.firstOrNull()
      val nearby = AppData.nearby(context)
      val (beachesKey, _) = NearbyReader.beaches(nearby.baseUrl, followed.place.lat, followed.place.lon)
      val (areasKey, _) = NearbyReader.areas(nearby.baseUrl, followed.place.lat, followed.place.lon)
      val nearBeach =
        runCatching { nearby.saved(beachesKey)?.text?.let(NearbyParser::beaches)?.items?.any { it.sea && it.distanceKm <= NearbyBoard.BEACH_KM } == true }
          .getOrDefault(false)
      val nearSki =
        choices.snows.isNotEmpty() ||
          runCatching { nearby.saved(areasKey)?.text?.let(NearbyParser::areas)?.items?.any { it.distanceKm <= NearbyBoard.SKI_KM } == true }
            .getOrDefault(false)
      val ctx =
        WidgetContextInfo(
          hasSpots = followed.spots.isNotEmpty(),
          hasNearBeach = nearBeach,
          hasNearSki = nearSki,
          hasSavedRoutes = firstRoute != null,
          hasAlerts = choices.alertsOn > 0,
          activeRoute = activeRoute,
          firstRoute = firstRoute,
        )
      return Content.Ready(key, stamp, BoardWidget.view(name, snapshot, now, town), snapshot, now, ctx)
    }
  }
}

/** The phone's offset from UTC now, in seconds: the made-up examples of the widget list are in the phone's time. */
internal fun phoneOffsetS(): Int = java.util.TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000

/** What a widget shows; [key] and [stamp] are those of the state it was read for. */
internal sealed interface Content {
  val key: String?
  val stamp: Long

  data class NoPlace(override val stamp: Long) : Content {
    override val key: String? = null
  }

  data class Gone(override val key: String, override val stamp: Long, val name: String?) : Content

  data class Waiting(override val key: String, override val stamp: Long, val name: String) : Content

  /** [snapshot] is the read the view comes from (null for the widget list's example), read at [nowUtc]. */
  data class Ready(
    override val key: String,
    override val stamp: Long,
    val view: BoardWidget.View,
    val snapshot: Snapshot?,
    val nowUtc: Long,
    val ctx: WidgetContextInfo = WidgetContextInfo(),
  ) : Content
}

package fr.auxfilsdesidees.vigie.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.currentState
import androidx.glance.layout.ContentScale
import androidx.glance.layout.size
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.Snapshot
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
    provideContent {
      // A new place or a new read changes the widget's state (its place, its stamp): the content is read again.
      val prefs = currentState<Preferences>()
      var content by remember { mutableStateOf(first) }
      val key = prefs[PLACE]
      val stamp = prefs[STAMP] ?: 0L
      LaunchedEffect(key, stamp) { if (content.key != key || content.stamp != stamp) content = load(context, prefs) }
      val forecast = BoardWidget.forecast(prefs[FORECAST])
      val appearance = WidgetPrefs.appearance(prefs)
      Frame(content, appWidgetId, appearance) { ready, colors -> WidgetReady(ready, forecast, card = true, colors = colors) }
    }
  }

  /**
   * The widget list's picture, drawn by the same code from an example (Android 15 and later; see
   * [WidgetRefresh.publishPreview]): four cells by three, the card with the next hours.
   */
  override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(300.dp, 320.dp)))

  override suspend fun providePreview(context: Context, widgetCategory: Int) {
    val now = System.currentTimeMillis() / 1000
    val view = BoardWidget.sample(now, phoneOffsetS())
    provideContent {
      Frame(Content.Ready("", 0L, view, null, now), AppWidgetManager.INVALID_APPWIDGET_ID, WidgetAppearance()) { ready, colors ->
        WidgetReady(ready, BoardWidget.Forecast.Hours, card = true, colors = colors)
      }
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
      val key = prefs[PLACE]
      val stamp = prefs[STAMP] ?: 0L
      if (key == null) return Content.NoPlace(stamp)
      val choices = AppData.places(context).load()
      val followed = choices.places.firstOrNull { it.key == key } ?: return Content.Gone(key, stamp, prefs[NAME])
      val snapshot = AppData.repository(context).saved(followed.place, followed.spots) ?: return Content.Waiting(key, stamp, followed.place.label)
      val now = System.currentTimeMillis() / 1000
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
      return Content.Ready(key, stamp, BoardWidget.view(followed.place.label, snapshot, now), snapshot, now, ctx)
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

// ------------------------------------------------------------------------------------------------------------- the frame

/**
 * What every board/frise Vigie widget shares: the translucent card surface (5 styles + opacity), the touch
 * (the app on the place, or the choice of a place) and the messages of a widget without its read; [ready]
 * draws the read in the room left by the padding ([room]).
 */
@Composable
internal fun Frame(
  content: Content,
  appWidgetId: Int,
  appearance: WidgetAppearance = WidgetAppearance(),
  ready: @Composable (Content.Ready, WidgetColors) -> Unit,
) {
  val context = LocalContext.current
  val colors = remember(appearance, context.resources.configuration.uiMode) { WidgetColors.resolve(context, appearance) }
  val open =
    when (content) {
      is Content.Ready -> WidgetIntents.placeIntent(context, content.key)
      is Content.Waiting -> WidgetIntents.placeIntent(context, content.key)
      else -> WidgetIntents.chooseIntent(context, appWidgetId)
    }
  TranslucentShell(
    colors = colors,
    cornerDp = 24.dp,
    paddingH = PADDING_H,
    paddingV = PADDING_V,
    wholeClick = open,
  ) {
    when (content) {
      is Content.Ready -> ready(content, colors)
      is Content.Waiting -> WidgetFallbackMessage(content.name, context.getString(R.string.loading), colors)
      is Content.Gone -> WidgetFallbackMessage(content.name, context.getString(R.string.widget_gone), colors)
      is Content.NoPlace -> WidgetFallbackMessage(null, context.getString(R.string.widget_no_place), colors)
    }
  }
}

private val PADDING_H = 12.dp
private val PADDING_V = 10.dp

/** The room a widget draws its read in: what the home screen gives, less the frame's padding. */
@Composable
internal fun room(): DpSize = LocalSize.current.let { DpSize(it.width - PADDING_H * 2, it.height - PADDING_V * 2) }

/**
 * The read drawn as one picture, in the look the room asks for ([BoardWidget.look]): the card's page for the place widget
 * ([card]) when it holds, else the frise; [forecast] the next hours or the next days.
 */
@Composable
internal fun WidgetReady(r: Content.Ready, forecast: BoardWidget.Forecast, card: Boolean, colors: WidgetColors) {
  val context = LocalContext.current
  val room = room()
  val palette = remember(colors.isLight) { colors.boardPalette() }
  val picture =
    remember(r.view, room, forecast, card, colors.isLight) {
      if (room.width < 40.dp || room.height < 30.dp) null
      else BoardArt.widget(context, r.view, room.width.value, room.height.value, forecast, card, palette)
    }
  if (picture != null) {
    Image(ImageProvider(picture), contentDescription = BoardWidget.describe(r.view), modifier = GlanceModifier.size(room.width, room.height), contentScale = ContentScale.FillBounds)
  }
}

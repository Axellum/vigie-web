package fr.auxfilsdesidees.vigie.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.Preferences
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

/**
 * « Vigie · la frise »: the site's small widget (piste F of 2026-11-27, [BoardArt.frise]) at every size: the weather now,
 * the place and the warning; the next hour as its twelve steps of rain, then the next hours or the next days (chosen per
 * widget, [PlaceWidget.FORECAST]); the sentence of the rain. Taller, the frise is drawn larger in the middle of the height,
 * with the days under the hours from about four rows. Same place, same state, same refresh and same touch as the place
 * widget ([PlaceWidget]).
 */
class FriseWidget : GlanceAppWidget() {
  override val sizeMode: SizeMode = SizeMode.Exact

  override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
    val first = PlaceWidget.load(context, getAppWidgetState(context, PreferencesGlanceStateDefinition, id))
    // One read and one painting of each block for all the widget's sizes ([WidgetShared]).
    val shared = WidgetShared(first)
    provideContent {
      val prefs = currentState<Preferences>()
      val key = prefs[PlaceWidget.PLACE]
      val stamp = prefs[PlaceWidget.STAMP] ?: 0L
      val langEn = !isFrenchLocale(context)
      LaunchedEffect(key, stamp, langEn) { shared.follow(key, stamp, langEn) { PlaceWidget.load(context, prefs) } }
      val content = shared.content
      val forecast = BoardWidget.forecast(prefs[PlaceWidget.FORECAST])
      val appearance = WidgetPrefs.appearance(prefs)
      TechnicalAdaptiveBody(content, appWidgetId, appearance, forecast, preferFullCard = false, pictures = shared.pictures)
    }
  }

  /** The widget list's picture: the same code on made-up hours (Android 15 and later; see [WidgetRefresh.publishPreview]). */
  override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(300.dp, 200.dp)))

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
        preferFullCard = false,
        pictures = pictures,
      )
    }
  }
}

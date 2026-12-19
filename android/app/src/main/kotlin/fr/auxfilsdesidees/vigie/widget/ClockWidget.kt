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
 * « Vigie · Horloge & Flash »: home-screen clock replacement (4×2+) backed by [DesignAdaptiveBody]:
 * native zero-battery clock (opens phone Clock), weather + progressively richer facts at 3+/4+ rows,
 * priority Flash banner, quick shortcuts, and vertical scrolling through all upcoming hours and days.
 */
class ClockWidget : GlanceAppWidget() {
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
      val appearance = WidgetPrefs.appearance(prefs)
      val shortcutCfg = WidgetPrefs.shortcuts(prefs)
      DesignAdaptiveBody(content, appWidgetId, appearance, showClock = true, shortcutCfg = shortcutCfg)
    }
  }

  override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(320.dp, 168.dp)))

  override suspend fun providePreview(context: Context, widgetCategory: Int) {
    Lang.sync(context)
    val now = System.currentTimeMillis() / 1000
    val view = BoardWidget.sample(now, phoneOffsetS())
    provideContent {
      DesignAdaptiveBody(
        content = Content.Ready("", 0L, view, null, now, WidgetContextInfo(hasSpots = true, hasSavedRoutes = true)),
        appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
        appearance = WidgetAppearance(WidgetStyle.GlassDark, WidgetAppearance.DEFAULT_OPACITY_PCT),
        showClock = true,
        shortcutCfg = ShortcutConfig(),
      )
    }
  }
}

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
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.PreviewSizeMode
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.state.GlanceStateDefinition
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/**
 * « Vigie · Ligne Express »: clean single-row home-screen widget (4×1) designed to stay minimal and
 * readable at a glance:
 * - Optional compact native [android.widget.TextClock] + short date on the left (tapping opens system Clock).
 * - Multi-page center zone switched instantly via the discreet page dots on the right:
 *   - Page 0: current weather icon + temperature + place + priority Flash line (warnings, 5-min rain, upcoming route, or calm).
 *   - Page 1: configurable / auto quick shortcuts (Beaches, Mountain, Routes, Map, Alerts).
 *   - Page 2: next 4 forecast hours with icon and temperature.
 */
class ExpressWidget : GlanceAppWidget() {
  override val sizeMode: SizeMode = SizeMode.Exact

  override val stateDefinition: GlanceStateDefinition<*> = PreferencesGlanceStateDefinition

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(id)
    val first = PlaceWidget.load(context, getAppWidgetState(context, PreferencesGlanceStateDefinition, id))
    provideContent {
      val prefs = currentState<Preferences>()
      var content by remember { mutableStateOf(first) }
      val key = prefs[PlaceWidget.PLACE]
      val stamp = prefs[PlaceWidget.STAMP] ?: 0L
      LaunchedEffect(key, stamp) { if (content.key != key || content.stamp != stamp) content = PlaceWidget.load(context, prefs) }
      val appearance = WidgetPrefs.appearance(prefs)
      val showClock = WidgetPrefs.showClock(prefs, default = true)
      val shortcutCfg = WidgetPrefs.shortcuts(prefs)
      val page = WidgetPrefs.page(prefs, PAGE_COUNT)
      ExpressBody(content, appWidgetId, appearance, showClock, shortcutCfg, page)
    }
  }

  override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(320.dp, 68.dp)))

  override suspend fun providePreview(context: Context, widgetCategory: Int) {
    val now = System.currentTimeMillis() / 1000
    val view = BoardWidget.sample(now, phoneOffsetS())
    provideContent {
      ExpressBody(
        content = Content.Ready("", 0L, view, null, now, WidgetContextInfo(hasSpots = true, hasSavedRoutes = true)),
        appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
        appearance = WidgetAppearance(WidgetStyle.GlassDark, WidgetAppearance.DEFAULT_OPACITY_PCT),
        showClock = true,
        shortcutCfg = ShortcutConfig(),
        page = 0,
      )
    }
  }

  companion object {
    const val PAGE_COUNT = 3
  }
}

@Composable
private fun ExpressBody(
  content: Content,
  appWidgetId: Int,
  appearance: WidgetAppearance,
  showClock: Boolean,
  shortcutCfg: ShortcutConfig,
  page: Int,
) {
  val context = LocalContext.current
  val colors = remember(appearance, context.resources.configuration.uiMode) { WidgetColors.resolve(context, appearance) }
  val fallbackClick =
    when (content) {
      is Content.Ready -> null
      is Content.Waiting -> WidgetIntents.placeIntent(context, content.key)
      else -> WidgetIntents.chooseIntent(context, appWidgetId)
    }

  TranslucentShell(
    colors = colors,
    cornerDp = 20.dp,
    paddingH = 11.dp,
    paddingV = 7.dp,
    wholeClick = fallbackClick,
  ) {
    when (content) {
      is Content.Waiting -> WidgetFallbackMessage(content.name, context.getString(R.string.loading), colors)
      is Content.Gone -> WidgetFallbackMessage(content.name, context.getString(R.string.widget_gone), colors)
      is Content.NoPlace -> WidgetFallbackMessage(null, context.getString(R.string.widget_no_place), colors)
      is Content.Ready -> ExpressReady(content, colors, showClock, shortcutCfg, page)
    }
  }
}

@Composable
private fun ExpressReady(
  ready: Content.Ready,
  colors: WidgetColors,
  showClock: Boolean,
  shortcutCfg: ShortcutConfig,
  page: Int,
) {
  val context = LocalContext.current
  val widthDp = LocalSize.current.width
  val french = remember { isFrenchLocale(context) }
  val flash = remember(ready.view, ready.ctx.activeRoute, french) { WidgetFlash.pick(ready.view, ready.ctx.activeRoute, french) }
  val effectivePageCount = if (shortcutCfg.enabled) ExpressWidget.PAGE_COUNT else 2
  val safePage = Math.floorMod(page, effectivePageCount)

  Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
    if (showClock) {
      NativeClock(
        colors = colors,
        compact = true,
        onClick = WidgetIntents.clockIntent(context, ready.key),
        modifier = GlanceModifier.padding(end = 9.dp),
      )
      Box(GlanceModifier.width(1.dp).height(34.dp).background(ColorProvider(colors.divider))) {}
      Spacer(GlanceModifier.width(9.dp))
    }

    // Center switchable page area.
    Box(GlanceModifier.defaultWeight().fillMaxHeight(), contentAlignment = Alignment.CenterStart) {
      when {
        safePage == 0 -> ExpressFlashPage(ready, flash, colors)
        safePage == 1 && shortcutCfg.enabled -> ExpressShortcutsPage(ready, shortcutCfg, colors, compactLabels = showClock && widthDp < 320.dp)
        else -> ExpressHoursPage(ready, colors)
      }
    }

    Spacer(GlanceModifier.width(6.dp))
    PageDots(current = safePage, count = effectivePageCount, colors = colors, vertical = true)
  }
}

@Composable
private fun ExpressFlashPage(ready: Content.Ready, flash: WidgetFlash.Item, colors: WidgetColors) {
  val context = LocalContext.current
  val view = ready.view
  val intent = WidgetIntents.flashIntent(context, flash, ready.key)
  val accentColor = colors.tone(flash.tone)

  Row(
    GlanceModifier.fillMaxWidth().clickable(actionStartActivity(intent)),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    WeatherGlyph(view.kind, 28.dp, colors)
    Spacer(GlanceModifier.width(7.dp))
    Column(GlanceModifier.defaultWeight()) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        view.tempC?.let { temp ->
          Text(
            "${HomeBoard.fmt(temp)}°",
            style = TextStyle(color = ColorProvider(colors.temperature(temp)), fontSize = 16.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
          )
          Spacer(GlanceModifier.width(6.dp))
        }
        Text(
          view.name,
          style = TextStyle(color = ColorProvider(colors.text), fontSize = 13.sp, fontWeight = FontWeight.Bold),
          maxLines = 1,
        )
      }
      Spacer(GlanceModifier.height(1.dp))
      Row(verticalAlignment = Alignment.CenterVertically) {
        val statusIcon =
          when (flash.kind) {
            WidgetFlash.Kind.WarningHigh, WidgetFlash.Kind.WarningLow -> R.drawable.ic_warning
            WidgetFlash.Kind.RainSoon -> R.drawable.ic_umbrella
            WidgetFlash.Kind.RouteSoon -> R.drawable.ic_route
            else -> null
          }
        if (statusIcon != null) {
          Image(
            ImageProvider(statusIcon),
            contentDescription = null,
            modifier = GlanceModifier.size(12.dp),
            colorFilter = ColorFilter.tint(ColorProvider(accentColor)),
          )
          Spacer(GlanceModifier.width(4.dp))
        }
        val statusColor = if (flash.kind == WidgetFlash.Kind.Calm) colors.textSecondary else accentColor
        Text(
          flash.singleLine,
          style =
            TextStyle(
              color = ColorProvider(statusColor),
              fontSize = 11.5.sp,
              fontWeight = if (flash.kind == WidgetFlash.Kind.Calm) FontWeight.Normal else FontWeight.Medium,
            ),
          maxLines = 1,
        )
      }
    }
  }
}

@Composable
private fun ExpressShortcutsPage(
  ready: Content.Ready,
  shortcutCfg: ShortcutConfig,
  colors: WidgetColors,
  compactLabels: Boolean,
) {
  val context = LocalContext.current
  val maxItems = if (compactLabels) 3 else 4
  val list =
    remember(shortcutCfg, ready.ctx, maxItems) {
      shortcutCfg.resolve(
        limit = maxItems,
        hasSpots = ready.ctx.hasSpots,
        hasNearBeach = ready.ctx.hasNearBeach,
        hasNearSki = ready.ctx.hasNearSki,
        hasSavedRoutes = ready.ctx.hasSavedRoutes,
        hasAlerts = ready.ctx.hasAlerts,
      )
    }
  val activeRoute = ready.ctx.activeRoute
  val routeId = activeRoute?.first?.id ?: ready.ctx.firstRoute?.id
  val routeDir = activeRoute?.second?.direction

  Row(
    GlanceModifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    list.forEachIndexed { i, shortcut ->
      ShortcutPill(
        shortcut = shortcut,
        colors = colors,
        intent = WidgetIntents.shortcutIntent(context, shortcut, ready.key, routeId, routeDir),
        showLabel = !compactLabels && list.size <= 3,
        modifier = GlanceModifier.defaultWeight(),
      )
      if (i < list.lastIndex) Spacer(GlanceModifier.width(5.dp))
    }
  }
}

@Composable
private fun ExpressHoursPage(ready: Content.Ready, colors: WidgetColors) {
  val context = LocalContext.current
  val cols =
    remember(ready.view) {
      BoardWidget.friseColumns(ready.view.point, ready.view.now, BoardWidget.Forecast.Hours, 4, afterBox = false)
    }
  if (cols.isEmpty()) {
    Text(
      ready.view.name,
      style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 12.sp),
      maxLines = 1,
    )
    return
  }
  Row(
    GlanceModifier.fillMaxWidth().clickable(actionStartActivity(WidgetIntents.hoursIntent(context, ready.key))),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    cols.forEachIndexed { i, col ->
      val hour = col.ts?.let { HomeBoard.hourOnly(it, ready.view.offsetS) }.orEmpty()
      Column(
        GlanceModifier.defaultWeight()
          .cornerRadius(10.dp)
          .background(ColorProvider(colors.chipBg))
          .padding(vertical = 3.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          hour,
          style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.sp, textAlign = TextAlign.Center),
          maxLines = 1,
        )
        WeatherGlyph(col.kind, 16.dp, colors)
        Text(
          "${HomeBoard.fmt(col.high)}°",
          style = TextStyle(color = ColorProvider(colors.temperature(col.high)), fontSize = 11.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
          maxLines = 1,
        )
      }
      if (i < cols.lastIndex) Spacer(GlanceModifier.width(4.dp))
    }
  }
}

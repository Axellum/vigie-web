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
 * « Vigie · Horloge & Flash »: home-screen clock replacement (4×2) built natively with Glance + [android.widget.TextClock]:
 * - Top left: large native clock + date (tapping opens the phone's Clock/Alarms app).
 * - Top right: place name, crisp weather icon, temperature and wind (tapping opens Vigie Accueil).
 * - Bottom switchable deck (tapping page dots switches smoothly between pages):
 *   - Page 0: priority Flash banner (warnings, 5-min PIAF rain with mini bars, pre-departure route, or calm) + quick shortcuts row.
 *   - Page 1: next 5 forecast hours (tapping opens Hours tab).
 *   - Page 2: next 5 forecast days (tapping opens Vigie Accueil).
 */
class ClockWidget : GlanceAppWidget() {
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
      val shortcutCfg = WidgetPrefs.shortcuts(prefs)
      val page = WidgetPrefs.page(prefs, PAGE_COUNT)
      ClockBody(content, appWidgetId, appearance, shortcutCfg, page)
    }
  }

  override val previewSizeMode: PreviewSizeMode = SizeMode.Responsive(setOf(DpSize(320.dp, 168.dp)))

  override suspend fun providePreview(context: Context, widgetCategory: Int) {
    val now = System.currentTimeMillis() / 1000
    val view = BoardWidget.sample(now, phoneOffsetS())
    provideContent {
      ClockBody(
        content = Content.Ready("", 0L, view, null, now, WidgetContextInfo(hasSpots = true, hasSavedRoutes = true)),
        appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
        appearance = WidgetAppearance(WidgetStyle.GlassDark, WidgetAppearance.DEFAULT_OPACITY_PCT),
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
private fun ClockBody(
  content: Content,
  appWidgetId: Int,
  appearance: WidgetAppearance,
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
    cornerDp = 24.dp,
    paddingH = 14.dp,
    paddingV = 11.dp,
    wholeClick = fallbackClick,
  ) {
    when (content) {
      is Content.Waiting -> WidgetFallbackMessage(content.name, context.getString(R.string.loading), colors)
      is Content.Gone -> WidgetFallbackMessage(content.name, context.getString(R.string.widget_gone), colors)
      is Content.NoPlace -> WidgetFallbackMessage(null, context.getString(R.string.widget_no_place), colors)
      is Content.Ready -> ClockReady(content, colors, shortcutCfg, page)
    }
  }
}

@Composable
private fun ClockReady(
  ready: Content.Ready,
  colors: WidgetColors,
  shortcutCfg: ShortcutConfig,
  page: Int,
) {
  val context = LocalContext.current
  val size = LocalSize.current
  val french = remember { isFrenchLocale(context) }
  val view = ready.view
  val flash = remember(view, ready.ctx.activeRoute, french) { WidgetFlash.pick(view, ready.ctx.activeRoute, french) }
  val wind = remember(view) { WidgetFlash.windLine(view) }
  val inlineShortcuts = shortcutCfg.enabled && size.height >= 120.dp
  val separateShortcutsPage = shortcutCfg.enabled && !inlineShortcuts
  val totalPages = if (separateShortcutsPage) 4 else ClockWidget.PAGE_COUNT
  val safePage = Math.floorMod(page, totalPages)

  Column(GlanceModifier.fillMaxSize()) {
    // Top row: Clock (opens Phone Clock) + Current weather (opens Vigie).
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      NativeClock(
        colors = colors,
        compact = false,
        onClick = WidgetIntents.clockIntent(context, ready.key),
        modifier = GlanceModifier.defaultWeight(),
      )
      Row(
        GlanceModifier.clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key))),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        WeatherGlyph(view.kind, 34.dp, colors)
        Spacer(GlanceModifier.width(6.dp))
        Column(horizontalAlignment = Alignment.End) {
          view.tempC?.let { temp ->
            Text(
              "${HomeBoard.fmt(temp)}°",
              style = TextStyle(color = ColorProvider(colors.temperature(temp)), fontSize = 24.sp, fontWeight = FontWeight.Bold),
              maxLines = 1,
            )
          }
          val sub = listOfNotNull(view.name, wind).joinToString(" · ")
          Text(
            sub,
            style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 11.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
          )
        }
      }
    }

    Spacer(GlanceModifier.defaultWeight())

    // Switchable lower deck (Flash, optional Shortcuts page when compact, Hours, Days).
    when {
      safePage == 0 -> ClockFlashDeck(ready, flash, colors, shortcutCfg, showShortcutsRow = inlineShortcuts)
      separateShortcutsPage && safePage == 1 -> ClockShortcutsRow(ready, shortcutCfg, colors)
      (separateShortcutsPage && safePage == 2) || (!separateShortcutsPage && safePage == 1) ->
        ClockForecastDeck(ready, BoardWidget.Forecast.Hours, colors)
      else -> ClockForecastDeck(ready, BoardWidget.Forecast.Days, colors)
    }

    Spacer(GlanceModifier.height(4.dp))

    // Subtle footer with page label and page switch dots.
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      val pageLabel =
        context.getString(
          when {
            safePage == 0 -> R.string.widget_page_flash
            separateShortcutsPage && safePage == 1 -> R.string.widget_config_shortcuts
            (separateShortcutsPage && safePage == 2) || (!separateShortcutsPage && safePage == 1) -> R.string.widget_page_hours
            else -> R.string.widget_page_days
          },
        )
      Text(
        pageLabel,
        style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.sp, fontWeight = FontWeight.Medium),
        modifier = GlanceModifier.defaultWeight().clickable(CycleWidgetPageAction.action(totalPages)),
        maxLines = 1,
      )
      PageDots(current = safePage, count = totalPages, colors = colors, vertical = false)
    }
  }
}

@Composable
private fun ClockFlashDeck(
  ready: Content.Ready,
  flash: WidgetFlash.Item,
  colors: WidgetColors,
  shortcutCfg: ShortcutConfig,
  showShortcutsRow: Boolean,
) {
  val context = LocalContext.current
  val toneColor = colors.tone(flash.tone)
  val bannerIcon =
    when (flash.kind) {
      WidgetFlash.Kind.WarningHigh, WidgetFlash.Kind.WarningLow -> R.drawable.ic_warning
      WidgetFlash.Kind.RainSoon -> R.drawable.ic_umbrella
      WidgetFlash.Kind.RouteSoon -> R.drawable.ic_route
      else -> R.drawable.ic_umbrella
    }

  Column(GlanceModifier.fillMaxWidth()) {
    Row(
      GlanceModifier.fillMaxWidth()
        .cornerRadius(14.dp)
        .background(ColorProvider(colors.bannerBg(flash.tone)))
        .clickable(actionStartActivity(WidgetIntents.flashIntent(context, flash, ready.key)))
        .padding(horizontal = 10.dp, vertical = 7.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Image(
        ImageProvider(bannerIcon),
        contentDescription = null,
        modifier = GlanceModifier.size(15.dp),
        colorFilter = ColorFilter.tint(ColorProvider(toneColor)),
      )
      Spacer(GlanceModifier.width(7.dp))
      Column(GlanceModifier.defaultWeight()) {
        Text(
          flash.title,
          style = TextStyle(color = ColorProvider(colors.text), fontSize = 12.5.sp, fontWeight = FontWeight.Bold),
          maxLines = 1,
        )
        flash.detail?.let { detail ->
          Text(
            detail,
            style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 11.sp),
            maxLines = 1,
          )
        }
      }
      val rainBars = ready.view.rain?.bars
      if (flash.showRainBars && !rainBars.isNullOrEmpty()) {
        Spacer(GlanceModifier.width(8.dp))
        MiniRainBars(rainBars, widthDp = 56.dp, heightDp = 18.dp, colors = colors)
      } else if (!flash.badge.isNullOrBlank()) {
        Spacer(GlanceModifier.width(6.dp))
        Text(
          flash.badge,
          style = TextStyle(color = ColorProvider(toneColor), fontSize = 11.sp, fontWeight = FontWeight.Bold),
          maxLines = 1,
        )
      }
    }

    if (showShortcutsRow) {
      Spacer(GlanceModifier.height(6.dp))
      ClockShortcutsRow(ready, shortcutCfg, colors)
    }
  }
}

@Composable
private fun ClockShortcutsRow(ready: Content.Ready, shortcutCfg: ShortcutConfig, colors: WidgetColors) {
  val context = LocalContext.current
  val list =
    remember(shortcutCfg, ready.ctx) {
      shortcutCfg.resolve(
        limit = 4,
        hasSpots = ready.ctx.hasSpots,
        hasNearBeach = ready.ctx.hasNearBeach,
        hasNearSki = ready.ctx.hasNearSki,
        hasSavedRoutes = ready.ctx.hasSavedRoutes,
        hasAlerts = ready.ctx.hasAlerts,
      )
    }
  if (list.isEmpty()) return
  val activeRoute = ready.ctx.activeRoute
  val routeId = activeRoute?.first?.id ?: ready.ctx.firstRoute?.id
  val routeDir = activeRoute?.second?.direction
  Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    list.forEachIndexed { i, shortcut ->
      val iconOnly = list.size >= 4 && i == list.lastIndex
      ShortcutPill(
        shortcut = shortcut,
        colors = colors,
        intent = WidgetIntents.shortcutIntent(context, shortcut, ready.key, routeId, routeDir),
        showLabel = !iconOnly,
        modifier = if (iconOnly) GlanceModifier else GlanceModifier.defaultWeight(),
      )
      if (i < list.lastIndex) Spacer(GlanceModifier.width(5.dp))
    }
  }
}

@Composable
private fun ClockForecastDeck(
  ready: Content.Ready,
  forecast: BoardWidget.Forecast,
  colors: WidgetColors,
) {
  val context = LocalContext.current
  val cols =
    remember(ready.view, forecast) {
      BoardWidget.friseColumns(ready.view.point, ready.view.now, forecast, 5, afterBox = false)
    }
  val tapIntent =
    if (forecast == BoardWidget.Forecast.Hours) WidgetIntents.hoursIntent(context, ready.key)
    else WidgetIntents.placeIntent(context, ready.key)

  if (cols.isEmpty()) {
    Box(
      GlanceModifier.fillMaxWidth().cornerRadius(14.dp).background(ColorProvider(colors.chipBg)).padding(10.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        context.getString(R.string.widget_forecast_empty),
        style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 11.sp),
        maxLines = 1,
      )
    }
    return
  }

  Row(
    GlanceModifier.fillMaxWidth().clickable(actionStartActivity(tapIntent)),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    cols.forEachIndexed { i, col ->
      val label = col.name ?: col.ts?.let { HomeBoard.hourOnly(it, ready.view.offsetS) }.orEmpty()
      Column(
        GlanceModifier.defaultWeight()
          .cornerRadius(12.dp)
          .background(ColorProvider(colors.chipBg))
          .padding(vertical = 6.dp, horizontal = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          label,
          style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 10.5.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center),
          maxLines = 1,
        )
        Spacer(GlanceModifier.height(3.dp))
        WeatherGlyph(col.kind, 22.dp, colors)
        Spacer(GlanceModifier.height(3.dp))
        Text(
          "${HomeBoard.fmt(col.high)}°",
          style = TextStyle(color = ColorProvider(colors.temperature(col.high)), fontSize = 12.5.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
          maxLines = 1,
        )
        if (col.low != null) {
          Text(
            "${HomeBoard.fmt(col.low)}°",
            style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.5.sp, textAlign = TextAlign.Center),
            maxLines = 1,
          )
        } else if (col.mm != null && col.mm >= 0.1) {
          Text(
            "${HomeBoard.fmt(col.mm, if (col.mm < 10) 1 else 0)} mm",
            style = TextStyle(color = ColorProvider(colors.rainLight), fontSize = 9.5.sp, textAlign = TextAlign.Center),
            maxLines = 1,
          )
        }
      }
      if (i < cols.lastIndex) Spacer(GlanceModifier.width(5.dp))
    }
  }
}

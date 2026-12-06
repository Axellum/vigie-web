package fr.auxfilsdesidees.vigie.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.AlarmClock
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.AndroidRemoteViews
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import fr.auxfilsdesidees.vigie.MainActivity
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.util.Locale

/** Extra local context cached on the phone for smart widget shortcuts and pre-departure route badges. */
internal data class WidgetContextInfo(
  val hasSpots: Boolean = false,
  val hasNearBeach: Boolean = false,
  val hasNearSki: Boolean = false,
  val hasSavedRoutes: Boolean = false,
  val hasAlerts: Boolean = false,
  val activeRoute: Pair<SavedRoute, RouteSchedule>? = null,
  val firstRoute: SavedRoute? = null,
)

/** Deep-link intents and Glance callbacks shared across all Vigie home-screen widgets. */
object WidgetIntents {
  private val KNOWN_CLOCK_PACKAGES =
    listOf(
      "com.google.android.deskclock",
      "com.sec.android.app.clockpackage",
      "com.android.deskclock",
      "com.miui.clock",
      "com.oneplus.deskclock",
    )

  /**
   * Opens the phone's Clock app directly via its launcher activity (reliable across Android 12–17 where
   * DeskClock's HandleApiCalls may ignore widget PendingIntents for ACTION_SHOW_ALARMS), falling back
   * to ACTION_SHOW_ALARMS and finally to Vigie if no clock app is installed.
   */
  fun clockIntent(context: Context, fallbackPlaceKey: String?): Intent {
    val pm = context.packageManager
    val showAlarms = Intent(AlarmClock.ACTION_SHOW_ALARMS)
    val resolvedPkg = showAlarms.resolveActivity(pm)?.packageName
    if (!resolvedPkg.isNullOrBlank()) {
      pm.getLaunchIntentForPackage(resolvedPkg)?.let { launch ->
        return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      }
    }
    for (pkg in KNOWN_CLOCK_PACKAGES) {
      pm.getLaunchIntentForPackage(pkg)?.let { launch ->
        return launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
      }
    }
    if (showAlarms.resolveActivity(pm) != null) {
      return showAlarms.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    return if (fallbackPlaceKey != null) {
      placeIntent(context, fallbackPlaceKey)
    } else {
      Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
  }

  /** Opens Vigie on the given followed place's Accueil tab. */
  fun placeIntent(context: Context, key: String): Intent =
    baseAppIntent(context, "vigie-widget://place/$key")
      .putExtra(MainActivity.EXTRA_PLACE, key)

  /** Opens Vigie on the place's Détails tab (5-minute rain nowcast). */
  fun rainIntent(context: Context, key: String): Intent =
    baseAppIntent(context, "vigie-widget://rain/$key")
      .putExtra(MainActivity.EXTRA_PLACE, key)
      .putExtra(MainActivity.EXTRA_WIDGET_DEST, MainActivity.DEST_RAIN)

  /** Opens Vigie on the place's official Warnings screen. */
  fun warningsIntent(context: Context, key: String): Intent =
    baseAppIntent(context, "vigie-widget://warnings/$key")
      .putExtra(MainActivity.EXTRA_PLACE, key)
      .putExtra(MainActivity.EXTRA_WIDGET_DEST, MainActivity.DEST_WARNINGS)

  /** Opens Vigie on the place's Hours tab. */
  fun hoursIntent(context: Context, key: String): Intent =
    baseAppIntent(context, "vigie-widget://hours/$key")
      .putExtra(MainActivity.EXTRA_PLACE, key)
      .putExtra(MainActivity.EXTRA_WIDGET_DEST, MainActivity.DEST_HOURS)

  /** Opens Vigie on the destination matching a quick shortcut (Beaches, Mountain, Routes, Map, Alerts). */
  fun shortcutIntent(
    context: Context,
    shortcut: WidgetShortcut,
    placeKey: String?,
    routeId: String? = null,
    routeDirection: RouteDirection? = null,
  ): Intent {
    val dest =
      when (shortcut) {
        WidgetShortcut.Beaches -> MainActivity.DEST_BEACHES
        WidgetShortcut.Mountain -> MainActivity.DEST_MOUNTAIN
        WidgetShortcut.Routes -> MainActivity.DEST_ROUTES
        WidgetShortcut.Map -> MainActivity.DEST_MAP
        WidgetShortcut.Alerts -> MainActivity.DEST_ALERTS
      }
    return baseAppIntent(context, "vigie-widget://shortcut/${shortcut.key}/${placeKey ?: "none"}/${routeId ?: "any"}")
      .apply {
        if (!placeKey.isNullOrBlank()) putExtra(MainActivity.EXTRA_PLACE, placeKey)
        putExtra(MainActivity.EXTRA_WIDGET_DEST, dest)
        if (!routeId.isNullOrBlank()) putExtra(MainActivity.EXTRA_ROUTE_ID, routeId)
        if (routeDirection != null) putExtra(MainActivity.EXTRA_ROUTE_DIRECTION, routeDirection.wire)
      }
  }

  /** Dispatches tapping the priority Flash banner to the exact relevant Vigie screen. */
  fun flashIntent(context: Context, flash: WidgetFlash.Item, placeKey: String): Intent =
    when (flash.tap) {
      WidgetFlash.Tap.Warnings -> warningsIntent(context, placeKey)
      WidgetFlash.Tap.RainDetails -> rainIntent(context, placeKey)
      WidgetFlash.Tap.Route -> shortcutIntent(context, WidgetShortcut.Routes, placeKey, flash.routeId, flash.routeDirection)
      WidgetFlash.Tap.PlaceHome -> placeIntent(context, placeKey)
    }

  /** Opens the widget configuration screen (used when the widget has no valid place yet). */
  fun chooseIntent(context: Context, appWidgetId: Int): Intent =
    Intent(context, WidgetConfigActivity::class.java)
      .setData(Uri.parse("vigie-widget://choose/$appWidgetId"))
      .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

  private fun baseAppIntent(context: Context, uri: String): Intent =
    Intent(context, MainActivity::class.java)
      .setData(Uri.parse(uri))
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

/** Glance callback that cycles a widget's active page (e.g. Flash -> Frise -> Shortcuts -> Hours) without opening the app. */
class CycleWidgetPageAction : ActionCallback {
  override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
    val count = (parameters[KEY_COUNT] ?: 3).coerceAtLeast(1)
    val step = parameters[KEY_STEP] ?: 1
    updateAppWidgetState(context, glanceId) { prefs ->
      val current = prefs[WidgetPrefs.PAGE] ?: 0
      prefs[WidgetPrefs.PAGE] = Math.floorMod(current + step, count)
      prefs[PlaceWidget.STAMP] = System.currentTimeMillis()
    }
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
    WidgetRefresh.widgetOf(context, appWidgetId).update(context, glanceId)
  }

  companion object {
    val KEY_COUNT = ActionParameters.Key<Int>("page_count")
    val KEY_STEP = ActionParameters.Key<Int>("page_step")

    fun action(count: Int, step: Int = 1) =
      actionRunCallback<CycleWidgetPageAction>(
        actionParametersOf(KEY_COUNT to count, KEY_STEP to step),
      )
  }
}

internal fun isFrenchLocale(context: Context): Boolean {
  val locale =
    context.resources.configuration.locales.let { if (it.isEmpty) Locale.getDefault() else it[0] }
  return locale.language.equals("fr", ignoreCase = true)
}

internal fun shortcutIconRes(shortcut: WidgetShortcut): Int =
  when (shortcut) {
    WidgetShortcut.Beaches -> R.drawable.ic_waves
    WidgetShortcut.Mountain -> R.drawable.ic_mountain
    WidgetShortcut.Routes -> R.drawable.ic_route
    WidgetShortcut.Map -> R.drawable.ic_map
    WidgetShortcut.Alerts -> R.drawable.ic_bell
  }

internal fun shortcutLabel(context: Context, shortcut: WidgetShortcut): String =
  context.getString(
    when (shortcut) {
      WidgetShortcut.Beaches -> R.string.widget_shortcut_beaches
      WidgetShortcut.Mountain -> R.string.widget_shortcut_mountain
      WidgetShortcut.Routes -> R.string.widget_shortcut_routes
      WidgetShortcut.Map -> R.string.widget_shortcut_map
      WidgetShortcut.Alerts -> R.string.widget_shortcut_alerts
    },
  )

/**
 * Shared translucent card shell for all Vigie widgets.
 * Renders the chosen style + opacity gradient with 1 dp glass border (or zero background in Transparent mode),
 * then places the widget's content on top.
 */
@Composable
internal fun TranslucentShell(
  colors: WidgetColors,
  cornerDp: Dp = 24.dp,
  paddingH: Dp = 12.dp,
  paddingV: Dp = 10.dp,
  wholeClick: Intent? = null,
  body: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val size = LocalSize.current
  val surface =
    remember(colors.surfaceTop, colors.surfaceBottom, colors.border, size, cornerDp) {
      BoardArt.surfaceBitmap(context, size.width.value, size.height.value, colors, cornerDp.value)
    }
  val rootMod =
    GlanceModifier.fillMaxSize()
      .appWidgetBackground()
      .cornerRadius(cornerDp)
      .let { if (wholeClick != null) it.clickable(actionStartActivity(wholeClick)) else it }
  Box(rootMod) {
    if (surface != null) {
      Image(
        ImageProvider(surface),
        contentDescription = null,
        modifier = GlanceModifier.fillMaxSize(),
        contentScale = ContentScale.FillBounds,
      )
    }
    Box(GlanceModifier.fillMaxSize().padding(horizontal = paddingH, vertical = paddingV)) {
      body()
    }
  }
}

/** Native Android [android.widget.TextClock] embedded via [AndroidRemoteViews]: updates every minute with zero battery use. */
@Composable
internal fun NativeClock(
  colors: WidgetColors,
  compact: Boolean,
  onClick: Intent,
  modifier: GlanceModifier = GlanceModifier,
) {
  val context = LocalContext.current
  val layoutId =
    when {
      compact && colors.useShadow -> R.layout.widget_clock_compact_shadow
      compact -> R.layout.widget_clock_compact
      colors.useShadow -> R.layout.widget_clock_large_shadow
      else -> R.layout.widget_clock_large
    }
  val rv =
    remember(layoutId, colors.text, colors.textSecondary, onClick.component, onClick.action) {
      val pi =
        PendingIntent.getActivity(
          context,
          if (compact) 4101 else 4102,
          onClick,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      RemoteViews(context.packageName, layoutId).apply {
        setTextColor(R.id.widget_clock_time, colors.text.toArgb())
        setTextColor(R.id.widget_clock_date, colors.textSecondary.toArgb())
        setOnClickPendingIntent(R.id.widget_clock_root, pi)
        setOnClickPendingIntent(R.id.widget_clock_time, pi)
        setOnClickPendingIntent(R.id.widget_clock_date, pi)
      }
    }
  Box(modifier.clickable(actionStartActivity(onClick))) {
    AndroidRemoteViews(rv)
  }
}

/** Crisp Vigie weather icon rendered once via [BoardArt.weatherIconBitmap] for the active palette. */
@Composable
internal fun WeatherGlyph(kind: String?, sizeDp: Dp, colors: WidgetColors, modifier: GlanceModifier = GlanceModifier) {
  if (kind == null) return
  val context = LocalContext.current
  val bmp = remember(kind, sizeDp, colors.isLight) { BoardArt.weatherIconBitmap(context, kind, sizeDp.value, colors) }
  Image(ImageProvider(bmp), contentDescription = null, modifier = modifier.size(sizeDp))
}

/** Compact 5-minute PIAF rain bars rendered via [BoardArt.miniRainBarsBitmap]. */
@Composable
internal fun MiniRainBars(bars: List<HomeBoard.Bar>, widthDp: Dp, heightDp: Dp, colors: WidgetColors) {
  if (bars.isEmpty()) return
  val context = LocalContext.current
  val bmp =
    remember(bars, widthDp, heightDp, colors.isLight) {
      BoardArt.miniRainBarsBitmap(context, bars, widthDp.value, heightDp.value, colors)
    }
  Image(ImageProvider(bmp), contentDescription = null, modifier = GlanceModifier.size(widthDp, heightDp), contentScale = ContentScale.FillBounds)
}

/** Quick-access shortcut pill opening Beaches, Mountain, Routes, Map, or Alerts in one tap. */
@Composable
internal fun ShortcutPill(
  shortcut: WidgetShortcut,
  colors: WidgetColors,
  intent: Intent,
  showLabel: Boolean,
  modifier: GlanceModifier = GlanceModifier,
) {
  val context = LocalContext.current
  val label = shortcutLabel(context, shortcut)
  Row(
    modifier =
      modifier
        .cornerRadius(12.dp)
        .background(ColorProvider(colors.chipBg))
        .clickable(actionStartActivity(intent))
        .padding(horizontal = if (showLabel) 7.dp else 6.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Image(
      ImageProvider(shortcutIconRes(shortcut)),
      contentDescription = label,
      modifier = GlanceModifier.size(14.dp),
      colorFilter = ColorFilter.tint(ColorProvider(colors.chipText)),
    )
    if (showLabel) {
      Spacer(GlanceModifier.width(4.dp))
      Text(
        label,
        style = TextStyle(color = ColorProvider(colors.chipText), fontSize = 11.sp, fontWeight = FontWeight.Medium),
        maxLines = 1,
      )
    }
  }
}

/**
 * Horizontal page switcher (`‹ ● ○ ○ ›`) with generous touch targets for cycling previous/next pages
 * directly on the home screen without opening the app.
 */
@Composable
internal fun HorizontalPageSwitch(
  current: Int,
  count: Int,
  colors: WidgetColors,
  modifier: GlanceModifier = GlanceModifier,
) {
  if (count <= 1) return
  val pillBg = if (colors.useShadow) Color(0x5A0A1220) else colors.chipBg
  Row(
    modifier = modifier.cornerRadius(12.dp).background(ColorProvider(pillBg)),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(
      GlanceModifier.clickable(CycleWidgetPageAction.action(count = count, step = -1))
        .padding(start = 8.dp, end = 6.dp, top = 2.dp, bottom = 2.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        "‹",
        style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 13.sp, fontWeight = FontWeight.Bold),
        maxLines = 1,
      )
    }
    Row(
      GlanceModifier.clickable(CycleWidgetPageAction.action(count = count, step = 1))
        .padding(horizontal = 2.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      for (i in 0 until count) {
        val active = i == current
        Box(
          GlanceModifier.size(width = if (active) 11.dp else 5.dp, height = 5.dp)
            .cornerRadius(3.dp)
            .background(ColorProvider(if (active) colors.dotActive else colors.dotInactive)),
        ) {}
        if (i < count - 1) Spacer(GlanceModifier.width(3.dp))
      }
    }
    Box(
      GlanceModifier.clickable(CycleWidgetPageAction.action(count = count, step = 1))
        .padding(start = 6.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        "›",
        style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 13.sp, fontWeight = FontWeight.Bold),
        maxLines = 1,
      )
    }
  }
}

/** Fallback message inside [TranslucentShell] when the widget is awaiting a place or its first read. */
@Composable
internal fun WidgetFallbackMessage(name: String?, message: String, colors: WidgetColors) {
  Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
    if (!name.isNullOrBlank()) {
      Text(
        name,
        style = TextStyle(color = ColorProvider(colors.text), fontSize = 14.sp, fontWeight = FontWeight.Bold),
        maxLines = 1,
      )
      Spacer(GlanceModifier.height(3.dp))
    }
    Text(
      message,
      style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 12.sp, textAlign = TextAlign.Start),
      maxLines = 2,
    )
  }
}

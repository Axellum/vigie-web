package fr.auxfilsdesidees.vigie.widget

import android.util.TypedValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.itemsIndexed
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
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard

/**
 * Design-oriented adaptive widget engine of [ClockWidget], one row or more:
 * - Zero tiny pager arrows: users scroll vertically with a finger anywhere on the widget to browse
 *   the Flash view, 1-row Frise, quick shortcuts, all upcoming hours (up to 48h), and all days (up to 14d).
 * - Uses 100% of available width & height and progressively surfaces richer details on every added row.
 */
@Composable
internal fun DesignAdaptiveBody(
  content: Content,
  appWidgetId: Int,
  appearance: WidgetAppearance,
  shortcutCfg: ShortcutConfig,
) {
  val context = LocalContext.current
  val size = LocalSize.current
  val tier = WidgetLayout.tier(size.height.value)
  val colors = remember(appearance, context.resources.configuration.uiMode) { WidgetColors.resolve(context, appearance) }
  val fallbackClick =
    when (content) {
      is Content.Ready -> null
      is Content.Waiting -> WidgetIntents.placeIntent(context, content.key)
      else -> WidgetIntents.chooseIntent(context, appWidgetId)
    }

  val padH = if (tier == WidgetLayout.HeightTier.OneRow) 10.dp else 13.dp
  val padV = if (tier == WidgetLayout.HeightTier.OneRow) 6.dp else 10.dp
  val corner = if (tier == WidgetLayout.HeightTier.OneRow) 20.dp else 24.dp

  TranslucentShell(
    colors = colors,
    cornerDp = corner,
    paddingH = padH,
    // On one row the content goes up by 3 dp: under it, when the data was read.
    paddingV = if (tier == WidgetLayout.HeightTier.OneRow) padV - 3.dp else padV,
    // Taller, it is the margin that grows: the words stood on the edge.
    paddingBottom = padV + 3.dp,
    wholeClick = fallbackClick,
    view = (content as? Content.Ready)?.view,
  ) {
    when (content) {
      is Content.Waiting -> WidgetFallbackMessage(content.name, context.getString(R.string.loading), colors)
      is Content.Gone -> WidgetFallbackMessage(content.name, context.getString(R.string.widget_gone), colors)
      is Content.NoPlace -> WidgetFallbackMessage(null, context.getString(R.string.widget_no_place), colors)
      is Content.Ready -> DesignAdaptiveReady(content, colors, tier, shortcutCfg, size.width.value - padH.value * 2, size.height.value - padV.value * 2 - (if (tier == WidgetLayout.HeightTier.OneRow) 0f else 3f))
    }
  }
}

@Composable
private fun DesignAdaptiveReady(
  ready: Content.Ready,
  colors: WidgetColors,
  tier: WidgetLayout.HeightTier,
  shortcutCfg: ShortcutConfig,
  roomW: Float,
  roomH: Float,
) {
  val context = LocalContext.current
  val french = isFrenchLocale(context)
  val view = ready.view
  val flash = remember(view, ready.ctx.activeRoute, french) { WidgetFlash.pick(view, ready.ctx.activeRoute, french) }
  val wind = remember(view) { WidgetFlash.windLine(view) }
  val hourCols = remember(roomW) { WidgetLayout.designHourColumns(roomW) }
  val hourRows = remember(view, hourCols) { WidgetLayout.hourRows(view.point, view.now, perRow = hourCols, maxHours = 48) }
  val days = remember(view) { WidgetLayout.allDays(view.point, view.now, maxDays = 14) }
  val facts = remember(view, french) { WidgetLayout.factsSummary(view.point, view.now, french) }
  val extraFacts = remember(view, french) { WidgetLayout.extraFactsSummary(view.point, view.now, french) }
  val shortcuts =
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

  if (tier == WidgetLayout.HeightTier.OneRow) {
    val cardH = roomH.coerceAtLeast(52f)
    LazyColumn(GlanceModifier.fillMaxSize()) {
      // Card 0: Clock + Weather + Priority Flash filling 100% of the 1-row widget.
      item(itemId = 10L) {
        Box(GlanceModifier.fillMaxWidth().height(cardH.dp), contentAlignment = Alignment.CenterStart) {
          DesignCompactTopRow(ready, flash, colors, showRainBars = roomW >= 290f)
        }
      }
      // Card 1: 1-row rain & hours Frise filling the full width & height.
      item(itemId = 20L) {
        Column(GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
          val bmp =
            remember(view, roomW, cardH, colors.isLight, french) {
              BoardArt.friseFittedBitmap(context, view, roomW, cardH, oneRow = true, forecast = BoardWidget.Forecast.Hours, colors = colors)
            }
          Image(
            ImageProvider(bmp),
            contentDescription = BoardWidget.describe(view),
            modifier =
              GlanceModifier.fillMaxWidth()
                .height(cardH.dp)
                .clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key))),
            contentScale = ContentScale.FillBounds,
          )
        }
      }
      // Card 2: Quick shortcuts (if enabled).
      if (shortcuts.isNotEmpty()) {
        item(itemId = 30L) {
          Box(GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
            DesignShortcutsRow(ready, shortcuts, colors, compactLabels = roomW < 270f)
          }
        }
      }
      // Upcoming hours (scrollable down up to 36h).
      if (hourRows.isNotEmpty()) {
        item(itemId = 40L) {
          DesignSectionTitle(context.getString(R.string.widget_page_hours), colors, topPad = 8.dp)
        }
        itemsIndexed(hourRows, itemId = { idx, _ -> 100L + idx }) { _, row ->
          DesignHoursRow(ready, row, colors)
        }
      }
      // Upcoming days (scrollable down up to 14d).
      if (days.isNotEmpty()) {
        item(itemId = 50L) {
          DesignSectionTitle(context.getString(R.string.widget_page_days), colors, topPad = 8.dp)
        }
        itemsIndexed(days, itemId = { idx, _ -> 200L + idx }) { _, day ->
          DesignDayLine(ready, day, colors)
        }
      }
    }
    return
  }

  // TwoRows, ThreeRows, FourPlusRows: fixed crisp top header + progressively richer facts + vertical LazyColumn filling 100% of remaining space.
  Column(GlanceModifier.fillMaxSize()) {
    // Fixed top header: Clock (opens Phone Clock) + Current weather (opens Vigie).
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      // The clock at its own width, first: given the room left by the weather (« Ici · Saint-Vincent-de-Tyrosse ·
      // 10 km/h S » is wider than half the widget), it was cut to « 0 » and « sam. ».
      NativeClock(
        colors = colors,
        compact = false,
        onClick = WidgetIntents.clockIntent(context, ready.key),
      )
      Spacer(GlanceModifier.width(8.dp))
      Row(
        GlanceModifier.defaultWeight().clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key))),
        horizontalAlignment = Alignment.End,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Beside the whole clock, on a widget three cells wide, the glyph left the temperature cut to « 1… »: it goes.
        if (roomW >= HEADER_GLYPH_FROM) {
          WeatherGlyph(view.kind, if (tier == WidgetLayout.HeightTier.TwoRows) 34.dp else 40.dp, colors)
          Spacer(GlanceModifier.width(7.dp))
        }
        Column(horizontalAlignment = Alignment.End) {
          view.tempC?.let { temp ->
            Text(
              Units.deg(temp),
              style =
                TextStyle(
                  color = ColorProvider(colors.temperature(temp)),
                  fontSize = if (tier == WidgetLayout.HeightTier.TwoRows) 26.sp else 30.sp,
                  fontWeight = FontWeight.Bold,
                ),
              maxLines = 1,
            )
          }
          // « Ici à 14 h 05 · Biarritz » takes the line: the wind after it was cut to « 40 km/… ».
          val sub = listOfNotNull(view.name, wind.takeIf { view.town == null }).joinToString(" · ")
          Text(
            sub,
            style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 11.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
          )
        }
      }
    }

    // 3+ rows: surface weather facts immediately below the header.
    if (tier == WidgetLayout.HeightTier.ThreeRows || tier == WidgetLayout.HeightTier.FourPlusRows) {
      facts?.let { line ->
        Spacer(GlanceModifier.height(4.dp))
        Text(
          line,
          style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 11.sp),
          modifier = GlanceModifier.fillMaxWidth().clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key))),
          maxLines = 1,
        )
      }
    }
    // 4+ rows: also surface Air/UV/Sunrise-Sunset right away.
    if (tier == WidgetLayout.HeightTier.FourPlusRows) {
      extraFacts?.let { line ->
        Spacer(GlanceModifier.height(2.dp))
        Text(
          line,
          style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.5.sp),
          modifier = GlanceModifier.fillMaxWidth().clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key))),
          maxLines = 1,
        )
      }
    }

    Spacer(GlanceModifier.height(7.dp))

    // What the header, the banner and the shortcuts take of the height, from their sizes under: what is left says whether the title
    // of the hours would stand alone.
    val used =
      remember(view, flash, tier, facts, extraFacts, shortcuts) {
        val metrics = context.resources.displayMetrics
        val letters = { sp: Float -> TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, metrics) / metrics.density }
        val two = tier == WidgetLayout.HeightTier.TwoRows
        val header = WidgetLayout.linesDp(letters, if (two) 26f else 30f, 11f)
        val lines = (if (!two && facts != null) 4f + WidgetLayout.linesDp(letters, 11f) else 0f) +
          (if (tier == WidgetLayout.HeightTier.FourPlusRows && extraFacts != null) 2f + WidgetLayout.linesDp(letters, 10.5f) else 0f)
        val banner = 14f + WidgetLayout.linesDp(letters, 12.5f, if (WidgetFlash.warningBeside(flash, view) != null) 11f else 0f, if (flash.detail != null) 11f else 0f)
        header + lines + 7f + banner + (if (shortcuts.isNotEmpty()) 6f + SHORTCUTS else 0f)
      }

    // Vertically scrollable deck taking 100% of remaining height: Flash -> Shortcuts -> All Hours -> All Days.
    LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
      item(itemId = 10L) {
        DesignFlashBanner(ready, flash, colors, showBars = roomW >= BANNER_BARS_FROM)
      }
      if (shortcuts.isNotEmpty()) {
        item(itemId = 20L) {
          Box(GlanceModifier.fillMaxWidth().padding(top = 6.dp)) {
            DesignShortcutsRow(ready, shortcuts, colors, compactLabels = roomW < 270f)
          }
        }
      }
      if (hourRows.isNotEmpty()) {
        item(itemId = 30L) {
          DesignSectionTitle(context.getString(R.string.widget_page_hours), colors, topPad = (8f + WidgetLayout.underFold(roomH - used)).dp)
        }
        itemsIndexed(hourRows, itemId = { idx, _ -> 100L + idx }) { _, row ->
          DesignHoursRow(ready, row, colors)
        }
      }
      if (days.isNotEmpty()) {
        item(itemId = 40L) {
          DesignSectionTitle(context.getString(R.string.widget_page_days), colors, topPad = 8.dp)
        }
        itemsIndexed(days, itemId = { idx, _ -> 200L + idx }) { _, day ->
          DesignDayLine(ready, day, colors)
        }
      }
    }
  }
}

@Composable
private fun DesignCompactTopRow(
  ready: Content.Ready,
  flash: WidgetFlash.Item,
  colors: WidgetColors,
  showRainBars: Boolean,
) {
  val context = LocalContext.current
  val view = ready.view
  val intent = WidgetIntents.flashIntent(context, flash, ready.key)
  val accentColor = colors.tone(flash.tone)

  Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    NativeClock(
      colors = colors,
      compact = true,
      onClick = WidgetIntents.clockIntent(context, ready.key),
      modifier = GlanceModifier.padding(end = 9.dp),
    )
    Box(GlanceModifier.width(1.dp).height(34.dp).background(ColorProvider(colors.divider))) {}
    Spacer(GlanceModifier.width(9.dp))

    Row(
      GlanceModifier.defaultWeight().clickable(actionStartActivity(intent)),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      WeatherGlyph(view.kind, 30.dp, colors)
      Spacer(GlanceModifier.width(7.dp))
      Column(GlanceModifier.defaultWeight()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          view.tempC?.let { temp ->
            Text(
              Units.deg(temp),
              style = TextStyle(color = ColorProvider(colors.temperature(temp)), fontSize = 18.sp, fontWeight = FontWeight.Bold),
              maxLines = 1,
            )
            Spacer(GlanceModifier.width(6.dp))
          }
          Text(
            view.name,
            style = TextStyle(color = ColorProvider(colors.text), fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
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
            // One line only: the yellow triangle without its words, before the rain or the route. Both signs are one picture:
            // as an image of its own the triangle was missing on a Pixel 6 Pro (Android 17), whose home screen showed all the
            // rest of the same widget. The cause was not found, no test on the JVM shows it.
            val warning = WidgetFlash.warningBeside(flash, view)
            val yellow = colors.tone("yellow")
            val signs =
              remember(statusIcon, accentColor, warning != null, yellow) {
                BoardArt.signsBitmap(context, listOfNotNull(warning?.let { R.drawable.ic_warning to yellow }, statusIcon to accentColor))
              }
            Image(
              ImageProvider(signs),
              contentDescription = warning,
              modifier = GlanceModifier.width(BoardArt.signsWidth(if (warning != null) 2 else 1).dp).height(BoardArt.SIGN.dp),
              contentScale = ContentScale.FillBounds,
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
      val rainBars = view.rain?.bars
      if (showRainBars && flash.showRainBars && !rainBars.isNullOrEmpty()) {
        Spacer(GlanceModifier.width(6.dp))
        MiniRainBars(rainBars, widthDp = 46.dp, heightDp = 18.dp, colors = colors)
      }
    }
  }
}

/**
 * Under this room (dp) the banner leaves out its rain bars: beside them, on a widget three cells wide, its words were cut to
 * « Pluie dan… » and « faible, puis f… ».
 */
private const val BANNER_BARS_FROM = 250f

/** Under this room (dp) the header beside the clock leaves out its weather glyph, for the temperature to stay whole. */
private const val HEADER_GLYPH_FROM = 250f

/** The height of the row of the shortcuts. */
private const val SHORTCUTS = 29f

@Composable
private fun DesignFlashBanner(ready: Content.Ready, flash: WidgetFlash.Item, colors: WidgetColors, showBars: Boolean) {
  val context = LocalContext.current
  val toneColor = colors.tone(flash.tone)
  val bannerIcon = WidgetFlash.bannerSign(flash)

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
      // The warning has its own line: beside the detail, in a narrow widget, it left no room for the hour of a route.
      WidgetFlash.warningBeside(flash, ready.view)?.let { warning ->
        Row(verticalAlignment = Alignment.CenterVertically) {
          Image(
            ImageProvider(R.drawable.ic_warning),
            contentDescription = null,
            modifier = GlanceModifier.size(11.dp),
            colorFilter = ColorFilter.tint(ColorProvider(colors.tone("yellow"))),
          )
          Spacer(GlanceModifier.width(3.dp))
          Text(
            warning,
            style = TextStyle(color = ColorProvider(colors.tone("yellow")), fontSize = 11.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
          )
        }
      }
      flash.detail?.let { detail ->
        Text(
          detail,
          style = TextStyle(color = ColorProvider(colors.textSecondary), fontSize = 11.sp),
          maxLines = 1,
        )
      }
    }
    val rainBars = ready.view.rain?.bars
    if (showBars && flash.showRainBars && !rainBars.isNullOrEmpty()) {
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
}

@Composable
private fun DesignShortcutsRow(
  ready: Content.Ready,
  shortcuts: List<WidgetShortcut>,
  colors: WidgetColors,
  compactLabels: Boolean,
) {
  val context = LocalContext.current
  val activeRoute = ready.ctx.activeRoute
  val routeId = activeRoute?.first?.id ?: ready.ctx.firstRoute?.id
  val routeDir = activeRoute?.second?.direction

  Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    shortcuts.forEachIndexed { i, shortcut ->
      val iconOnly = compactLabels || (shortcuts.size >= 4 && i == shortcuts.lastIndex)
      ShortcutPill(
        shortcut = shortcut,
        colors = colors,
        intent = WidgetIntents.shortcutIntent(context, shortcut, ready.key, routeId, routeDir),
        showLabel = !iconOnly,
        modifier = if (iconOnly && !compactLabels) GlanceModifier else GlanceModifier.defaultWeight(),
      )
      if (i < shortcuts.lastIndex) Spacer(GlanceModifier.width(5.dp))
    }
  }
}

@Composable
private fun DesignSectionTitle(title: String, colors: WidgetColors, topPad: androidx.compose.ui.unit.Dp) {
  Text(
    title,
    style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.sp, fontWeight = FontWeight.Bold),
    modifier = GlanceModifier.fillMaxWidth().padding(top = topPad, bottom = 4.dp),
    maxLines = 1,
  )
}

@Composable
private fun DesignHoursRow(ready: Content.Ready, cols: List<BoardWidget.FriseColumn>, colors: WidgetColors) {
  val context = LocalContext.current
  // When one hour of the row has its rain, every tile keeps the line: a dry hour's tile was shorter and stood lower, in
  // the middle of the row.
  val rainLine = cols.any { (it.mm ?: 0.0) >= 0.1 }
  Row(
    GlanceModifier.fillMaxWidth()
      .padding(bottom = 5.dp)
      .clickable(actionStartActivity(WidgetIntents.hoursIntent(context, ready.key))),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    cols.forEachIndexed { i, col ->
      val hour = col.ts?.let { HomeBoard.hourOnly(it, ready.view.offsetS) }.orEmpty()
      Column(
        GlanceModifier.defaultWeight()
          .cornerRadius(11.dp)
          .background(ColorProvider(colors.chipBg))
          .padding(vertical = 5.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Text(
          hour,
          style = TextStyle(color = ColorProvider(colors.textMuted), fontSize = 10.sp, textAlign = TextAlign.Center),
          maxLines = 1,
        )
        Spacer(GlanceModifier.height(2.dp))
        WeatherGlyph(col.kind, 20.dp, colors)
        Spacer(GlanceModifier.height(2.dp))
        Text(
          Units.deg(col.high),
          style = TextStyle(color = ColorProvider(colors.temperature(col.high)), fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center),
          maxLines = 1,
        )
        val mm = col.mm
        if (rainLine) {
          Text(
            if (mm != null && mm >= 0.1) "${HomeBoard.fmt(mm, if (mm < 10) 1 else 0)} mm" else " ",
            style = TextStyle(color = ColorProvider(colors.rainInk(mm ?: 0.0)), fontSize = 9.5.sp, textAlign = TextAlign.Center),
            maxLines = 1,
          )
        }
      }
      if (i < cols.lastIndex) Spacer(GlanceModifier.width(4.dp))
    }
  }
}

@Composable
private fun DesignDayLine(ready: Content.Ready, day: HomeBoard.DayColumn, colors: WidgetColors) {
  val context = LocalContext.current
  Row(
    GlanceModifier.fillMaxWidth()
      .padding(bottom = 4.dp)
      .cornerRadius(11.dp)
      .background(ColorProvider(colors.chipBg))
      .clickable(actionStartActivity(WidgetIntents.placeIntent(context, ready.key)))
      .padding(horizontal = 9.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      if (day.today) day.nameShort else day.name,
      style =
        TextStyle(
          color = ColorProvider(if (day.today) colors.accent else colors.text),
          fontSize = 11.5.sp,
          fontWeight = FontWeight.Bold,
        ),
      modifier = GlanceModifier.width(56.dp),
      maxLines = 1,
    )
    WeatherGlyph(day.kind, 19.dp, colors)
    Spacer(GlanceModifier.width(8.dp))
    val rainTxt = day.rainMm?.takeIf { it >= 0.5 }?.let { "${HomeBoard.fmt(it, if (it < 10) 1 else 0)} mm" }
    val windTxt = day.windMax?.let { "${Units.windFigure(it)} ${Units.windUnit()}" }
    val middle = listOfNotNull(rainTxt, windTxt).joinToString(" · ")
    Text(
      middle,
      style = TextStyle(color = ColorProvider(if (rainTxt != null) colors.rainInk(day.rainPeak ?: 0.0) else colors.textMuted), fontSize = 10.5.sp),
      modifier = GlanceModifier.defaultWeight(),
      maxLines = 1,
    )
    Text(
      Units.deg(day.tmin),
      style = TextStyle(color = ColorProvider(colors.temperature(day.tmin)), fontSize = 11.5.sp, fontWeight = FontWeight.Medium),
      maxLines = 1,
    )
    Spacer(GlanceModifier.width(5.dp))
    Text(
      Units.deg(day.tmax),
      style = TextStyle(color = ColorProvider(colors.temperature(day.tmax)), fontSize = 12.sp, fontWeight = FontWeight.Bold),
      maxLines = 1,
    )
  }
}

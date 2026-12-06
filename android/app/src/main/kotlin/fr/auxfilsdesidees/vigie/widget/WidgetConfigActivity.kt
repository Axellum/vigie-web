package fr.auxfilsdesidees.vigie.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.lifecycle.lifecycleScope
import fr.auxfilsdesidees.vigie.MainActivity
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.ui.AccentAction
import fr.auxfilsdesidees.vigie.ui.Glass
import fr.auxfilsdesidees.vigie.ui.SkyPage
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.ui.theme.VigieTheme
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/**
 * Interactive configurator opened when placing or reconfiguring any Vigie widget:
 * live preview over a dark or light wallpaper, place picker, 5 visual styles (including Transparent and
 * Material You System), opacity slider, optional native clock, automatic or custom quick shortcuts,
 * and Hours/Days forecast selector for board/frise widgets.
 */
class WidgetConfigActivity : ComponentActivity() {
  private var selectedPlaceKey by mutableStateOf<String?>(null)
  private var forecast by mutableStateOf(BoardWidget.Forecast.Hours)
  private var style by mutableStateOf(WidgetStyle.GlassDark)
  private var opacityPct by mutableIntStateOf(WidgetAppearance.DEFAULT_OPACITY_PCT)
  private var showClock by mutableStateOf(true)
  private var showShortcuts by mutableStateOf(true)
  private var shortcutsAuto by mutableStateOf(true)
  private var selectedShortcuts by mutableStateOf(WidgetShortcut.DEFAULT_ORDER)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val appWidgetId =
      intent?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        ?: AppWidgetManager.INVALID_APPWIDGET_ID
    setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
    if (appWidgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
      finish()
      return
    }
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
    )
    val places = AppData.places(this).load().places
    val kind = WidgetRefresh.kindOf(this, appWidgetId)
    selectedPlaceKey = places.firstOrNull()?.key

    lifecycleScope.launch {
      runCatching {
        val id = GlanceAppWidgetManager(applicationContext).getGlanceIdBy(appWidgetId)
        val prefs = getAppWidgetState(applicationContext, PreferencesGlanceStateDefinition, id)
        prefs[PlaceWidget.PLACE]?.takeIf { key -> places.any { it.key == key } }?.let { selectedPlaceKey = it }
        forecast = BoardWidget.forecast(prefs[PlaceWidget.FORECAST])
        val app = WidgetPrefs.appearance(prefs)
        style = app.style
        opacityPct = WidgetAppearance.clampOpacity(prefs[WidgetPrefs.OPACITY])
        showClock = WidgetPrefs.showClock(prefs, default = true)
        val sc = WidgetPrefs.shortcuts(prefs)
        showShortcuts = sc.enabled
        shortcutsAuto = sc.auto
        selectedShortcuts = sc.selected
      }
    }

    setContent {
      VigieTheme {
        WidgetConfigScreen(
          kind = kind,
          places = places,
          selectedPlaceKey = selectedPlaceKey,
          forecast = forecast,
          style = style,
          opacityPct = opacityPct,
          showClock = showClock,
          showShortcuts = showShortcuts,
          shortcutsAuto = shortcutsAuto,
          selectedShortcuts = selectedShortcuts,
          onSelectPlace = { selectedPlaceKey = it.key },
          onForecast = { forecast = it },
          onStyle = { style = it },
          onOpacity = { opacityPct = it },
          onShowClock = { showClock = it },
          onShowShortcuts = { showShortcuts = it },
          onShortcutsAuto = { shortcutsAuto = it },
          onToggleShortcut = { s ->
            selectedShortcuts =
              if (s in selectedShortcuts) {
                val next = selectedShortcuts - s
                if (next.isEmpty()) selectedShortcuts else next
              } else {
                selectedShortcuts + s
              }
          },
          onSave = {
            val chosen = places.firstOrNull { it.key == selectedPlaceKey } ?: places.firstOrNull()
            if (chosen != null) save(appWidgetId, chosen)
          },
          onOpenApp = {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            finish()
          },
        )
      }
    }
  }

  private fun save(appWidgetId: Int, followed: FollowedPlace) {
    lifecycleScope.launch {
      val id = GlanceAppWidgetManager(applicationContext).getGlanceIdBy(appWidgetId)
      updateAppWidgetState(applicationContext, id) {
        it[PlaceWidget.PLACE] = followed.key
        it[PlaceWidget.NAME] = followed.place.label
        it[PlaceWidget.FORECAST] = BoardWidget.key(forecast)
        it[WidgetPrefs.STYLE] = style.key
        it[WidgetPrefs.OPACITY] = WidgetAppearance.clampOpacity(opacityPct)
        it[WidgetPrefs.SHOW_CLOCK] = showClock
        it[WidgetPrefs.SHOW_SHORTCUTS] = showShortcuts
        it[WidgetPrefs.SHORTCUTS_AUTO] = shortcutsAuto
        it[WidgetPrefs.SHORTCUTS_LIST] = WidgetShortcut.encodeList(selectedShortcuts)
        it[PlaceWidget.STAMP] = System.currentTimeMillis()
      }
      WidgetRefresh.widgetOf(applicationContext, appWidgetId).update(applicationContext, id)
      WidgetRefresh.schedule(applicationContext)
      WidgetRefresh.now(applicationContext)
      setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))
      finish()
    }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WidgetConfigScreen(
  kind: WidgetRefresh.Kind,
  places: List<FollowedPlace>,
  selectedPlaceKey: String?,
  forecast: BoardWidget.Forecast,
  style: WidgetStyle,
  opacityPct: Int,
  showClock: Boolean,
  showShortcuts: Boolean,
  shortcutsAuto: Boolean,
  selectedShortcuts: List<WidgetShortcut>,
  onSelectPlace: (FollowedPlace) -> Unit,
  onForecast: (BoardWidget.Forecast) -> Unit,
  onStyle: (WidgetStyle) -> Unit,
  onOpacity: (Int) -> Unit,
  onShowClock: (Boolean) -> Unit,
  onShowShortcuts: (Boolean) -> Unit,
  onShortcutsAuto: (Boolean) -> Unit,
  onToggleShortcut: (WidgetShortcut) -> Unit,
  onSave: () -> Unit,
  onOpenApp: () -> Unit,
) {
  val context = LocalContext.current
  var lightWallpaper by remember { mutableStateOf(false) }
  val chosenPlace = places.firstOrNull { it.key == selectedPlaceKey } ?: places.firstOrNull()
  val appearance = WidgetAppearance(style, opacityPct)
  val previewColors = remember(appearance, context.resources.configuration.uiMode) { WidgetColors.resolve(context, appearance) }

  SkyPage {
    Text(
      stringResource(R.string.widget_config_title),
      color = VigieColors.Text,
      style = MaterialTheme.typography.headlineSmall,
    )
    if (places.isEmpty()) {
      Text(stringResource(R.string.widget_choose_none), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
      AccentAction(R.drawable.ic_add, stringResource(R.string.widget_open_app), onOpenApp)
      return@SkyPage
    }

    // Live Preview Card over simulated wallpaper.
    Row(
      Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(stringResource(R.string.widget_config_preview), color = VigieColors.Text2, style = MaterialTheme.typography.labelLarge)
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(
          selected = !lightWallpaper,
          onClick = { lightWallpaper = false },
          label = { Text(stringResource(R.string.widget_config_wp_dark), fontSize = 11.sp) },
          colors = configChipColors(),
        )
        FilterChip(
          selected = lightWallpaper,
          onClick = { lightWallpaper = true },
          label = { Text(stringResource(R.string.widget_config_wp_light), fontSize = 11.sp) },
          colors = configChipColors(),
        )
      }
    }

    LiveWidgetPreview(
      kind = kind,
      placeName = chosenPlace?.place?.label ?: "Vigie",
      colors = previewColors,
      lightWallpaper = lightWallpaper,
      showClock = showClock,
      showShortcuts = showShortcuts,
      shortcuts = if (shortcutsAuto) WidgetShortcut.DEFAULT_ORDER else selectedShortcuts,
    )

    // Style & Opacity section.
    Glass {
      Text(stringResource(R.string.widget_config_style), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall)
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        val styleOptions =
          listOf(
            WidgetStyle.GlassDark to R.string.widget_style_glass_dark,
            WidgetStyle.Transparent to R.string.widget_style_transparent,
            WidgetStyle.GlassLight to R.string.widget_style_glass_light,
            WidgetStyle.Sky to R.string.widget_style_sky,
            WidgetStyle.System to R.string.widget_style_system,
          )
        styleOptions.forEach { (s, res) ->
          FilterChip(
            selected = style == s,
            onClick = { onStyle(s) },
            label = { Text(stringResource(res)) },
            colors = configChipColors(),
          )
        }
      }

      if (style != WidgetStyle.Transparent) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(stringResource(R.string.widget_config_opacity), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
          Text(
            WidgetColors.formatOpacity(opacityPct),
            color = VigieColors.Accent,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
          )
        }
        Slider(
          value = opacityPct.toFloat(),
          onValueChange = { onOpacity(((it / 5f).roundToInt() * 5).coerceIn(0, WidgetAppearance.MAX_OPACITY_PCT)) },
          valueRange = 0f..WidgetAppearance.MAX_OPACITY_PCT.toFloat(),
          colors =
            SliderDefaults.colors(
              thumbColor = VigieColors.Accent,
              activeTrackColor = VigieColors.Accent,
              inactiveTrackColor = VigieColors.Rule,
            ),
        )
      }
    }

    // Clock & Shortcuts options (Express & Clock widgets).
    if (kind == WidgetRefresh.Kind.Express || kind == WidgetRefresh.Kind.Clock) {
      Glass {
        if (kind == WidgetRefresh.Kind.Express) {
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
              Text(stringResource(R.string.widget_config_clock), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall)
              Text(stringResource(R.string.widget_config_clock_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
            }
            Switch(
              checked = showClock,
              onCheckedChange = onShowClock,
              colors = SwitchDefaults.colors(checkedThumbColor = VigieColors.OnPill, checkedTrackColor = VigieColors.Accent),
            )
          }
        } else {
          Text(stringResource(R.string.widget_config_clock_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
        }

        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
          Text(stringResource(R.string.widget_config_shortcuts), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall)
          Switch(
            checked = showShortcuts,
            onCheckedChange = onShowShortcuts,
            colors = SwitchDefaults.colors(checkedThumbColor = VigieColors.OnPill, checkedTrackColor = VigieColors.Accent),
          )
        }

        if (showShortcuts) {
          Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
              selected = shortcutsAuto,
              onClick = { onShortcutsAuto(true) },
              label = { Text(stringResource(R.string.widget_config_shortcuts_auto)) },
              colors = configChipColors(),
            )
            FilterChip(
              selected = !shortcutsAuto,
              onClick = { onShortcutsAuto(false) },
              label = { Text(stringResource(R.string.widget_config_shortcuts_custom)) },
              colors = configChipColors(),
            )
          }

          if (!shortcutsAuto) {
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              WidgetShortcut.entries.forEach { shortcut ->
                FilterChip(
                  selected = shortcut in selectedShortcuts,
                  onClick = { onToggleShortcut(shortcut) },
                  leadingIcon = {
                    Icon(
                      painterResource(shortcutIconRes(shortcut)),
                      contentDescription = null,
                      modifier = Modifier.size(16.dp),
                    )
                  },
                  label = { Text(shortcutLabel(context, shortcut)) },
                  colors = configChipColors(),
                )
              }
            }
          }
        }
      }
    }

    // Forecast option (Place & Frise widgets).
    if (kind == WidgetRefresh.Kind.Place || kind == WidgetRefresh.Kind.Frise) {
      Glass {
        Text(stringResource(R.string.widget_forecast), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          listOf(BoardWidget.Forecast.Hours to R.string.widget_forecast_hours, BoardWidget.Forecast.Days to R.string.widget_forecast_days).forEach { (f, words) ->
            FilterChip(
              selected = forecast == f,
              onClick = { onForecast(f) },
              label = { Text(stringResource(words)) },
              colors = configChipColors(),
            )
          }
        }
        Text(stringResource(R.string.widget_forecast_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
      }
    }

    // Place list.
    Glass {
      Text(stringResource(R.string.widget_config_place), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall)
      Column {
        places.forEach { f ->
          val picked = f.key == chosenPlace?.key
          Row(
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(14.dp))
              .background(if (picked) VigieColors.Accent.copy(alpha = 0.16f) else Color.Transparent)
              .clickable { onSelectPlace(f) }
              .heightIn(min = 52.dp)
              .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              painterResource(if (picked) R.drawable.ic_check else R.drawable.ic_location),
              contentDescription = null,
              tint = if (picked) VigieColors.Accent else VigieColors.Text2,
              modifier = Modifier.size(20.dp),
            )
            Column(Modifier.padding(start = 12.dp)) {
              Text(f.place.label, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
              Words.where(f.place.region)?.let { Text(it, color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium) }
            }
          }
        }
      }
    }

    Button(
      onClick = onSave,
      modifier = Modifier.fillMaxWidth().height(52.dp),
      shape = RoundedCornerShape(16.dp),
      colors = ButtonDefaults.buttonColors(containerColor = VigieColors.Accent, contentColor = VigieColors.OnPill),
    ) {
      Text(stringResource(R.string.widget_config_apply), fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }

    Spacer(Modifier.height(12.dp))
  }
}

@Composable
private fun configChipColors() =
  FilterChipDefaults.filterChipColors(
    labelColor = VigieColors.Text2,
    selectedLabelColor = VigieColors.Text,
    selectedContainerColor = VigieColors.Accent.copy(alpha = 0.28f),
    selectedLeadingIconColor = VigieColors.Accent,
    iconColor = VigieColors.Text2,
  )

@Composable
private fun LiveWidgetPreview(
  kind: WidgetRefresh.Kind,
  placeName: String,
  colors: WidgetColors,
  lightWallpaper: Boolean,
  showClock: Boolean,
  showShortcuts: Boolean,
  shortcuts: List<WidgetShortcut>,
) {
  val context = LocalContext.current
  val wallBrush =
    if (lightWallpaper) {
      Brush.linearGradient(listOf(Color(0xFF82B8E0), Color(0xFFD5E6F5), Color(0xFFF0F4F8)))
    } else {
      Brush.linearGradient(listOf(Color(0xFF0A1628), Color(0xFF1A3A57), Color(0xFF28485A)))
    }
  val cardShape = RoundedCornerShape(if (kind == WidgetRefresh.Kind.Express) 20.dp else 24.dp)
  val cardBrush = Brush.verticalGradient(listOf(colors.surfaceTop, colors.surfaceBottom))
  val textShadow =
    if (colors.useShadow) Shadow(color = Color(0xCC000000), offset = Offset(0f, 2f), blurRadius = 8f)
    else null

  Box(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(24.dp))
      .background(wallBrush)
      .border(1.dp, VigieColors.GlassBorder, RoundedCornerShape(24.dp))
      .padding(16.dp),
  ) {
    val cardMod =
      Modifier.fillMaxWidth()
        .clip(cardShape)
        .background(cardBrush)
        .let { if (colors.border.alpha > 0.01f) it.border(1.dp, colors.border, cardShape) else it }
        .padding(horizontal = 14.dp, vertical = if (kind == WidgetRefresh.Kind.Express) 10.dp else 12.dp)

    if (kind == WidgetRefresh.Kind.Express) {
      Column(cardMod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          if (showClock) {
            Column(Modifier.padding(end = 10.dp)) {
              Text("21:14", style = TextStyle(color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.Medium, shadow = textShadow))
              Text(stringResource(R.string.widget_preview_date_short), style = TextStyle(color = colors.textSecondary, fontSize = 11.sp, shadow = textShadow))
            }
            Box(Modifier.width(1.dp).height(30.dp).background(colors.divider))
            Spacer(Modifier.width(10.dp))
          }
          Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Text("13°", style = TextStyle(color = colors.temperature(13.0), fontSize = 16.sp, fontWeight = FontWeight.Bold, shadow = textShadow))
              Text(placeName, style = TextStyle(color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, shadow = textShadow), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(
              stringResource(R.string.widget_preview_rain),
              style = TextStyle(color = colors.rain, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, shadow = textShadow),
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          Text(stringResource(R.string.widget_page_flash), style = TextStyle(color = colors.textMuted, fontSize = 9.5.sp, shadow = textShadow))
          Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(colors.chipBg).padding(horizontal = 7.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
          ) {
            Text("‹", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Box(Modifier.size(width = 10.dp, height = 4.dp).clip(CircleShape).background(colors.dotActive))
            Box(Modifier.size(4.dp).clip(CircleShape).background(colors.dotInactive))
            if (showShortcuts) Box(Modifier.size(4.dp).clip(CircleShape).background(colors.dotInactive))
            Box(Modifier.size(4.dp).clip(CircleShape).background(colors.dotInactive))
            Text("›", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
          }
        }
      }
    } else {
      Column(cardMod, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
          if (kind == WidgetRefresh.Kind.Clock) {
            Column {
              Text("21:14", style = TextStyle(color = colors.text, fontSize = 32.sp, fontWeight = FontWeight.Light, shadow = textShadow))
              Text(stringResource(R.string.widget_preview_date_long), style = TextStyle(color = colors.textSecondary, fontSize = 12.sp, shadow = textShadow))
            }
          } else {
            Column {
              Text(placeName, style = TextStyle(color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, shadow = textShadow), maxLines = 1)
              Text(stringResource(R.string.widget_preview_no_warning), style = TextStyle(color = colors.good, fontSize = 11.sp, shadow = textShadow))
            }
          }
          Column(horizontalAlignment = Alignment.End) {
            Text("13°", style = TextStyle(color = colors.temperature(13.0), fontSize = 26.sp, fontWeight = FontWeight.Bold, shadow = textShadow))
            Text(
              if (kind == WidgetRefresh.Kind.Clock) "$placeName · 18 km/h O" else stringResource(R.string.widget_preview_feels),
              style = TextStyle(color = colors.textSecondary, fontSize = 11.sp, shadow = textShadow),
              maxLines = 1,
            )
          }
        }

        // Flash banner preview.
        Row(
          Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.bannerBg("rain"))
            .border(1.dp, colors.bannerBorder("rain"), RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(stringResource(R.string.widget_preview_rain), style = TextStyle(color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.SemiBold), maxLines = 1)
          Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom) {
            listOf(3, 3, 6, 11, 14, 10, 5, 3).forEach { h ->
              Box(
                Modifier.size(width = 3.dp, height = h.dp)
                  .clip(RoundedCornerShape(2.dp))
                  .background(if (h > 4) colors.rain else colors.hollow),
              )
            }
          }
        }

        if (kind == WidgetRefresh.Kind.Clock && showShortcuts) {
          val shown = shortcuts.take(4)
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            shown.forEachIndexed { idx, sc ->
              val iconOnly = shown.size >= 4 && idx == shown.lastIndex
              Row(
                Modifier.let { if (iconOnly) it else it.weight(1f) }
                  .clip(RoundedCornerShape(10.dp))
                  .background(colors.chipBg)
                  .padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(painterResource(shortcutIconRes(sc)), contentDescription = null, tint = colors.chipText, modifier = Modifier.size(13.dp))
                if (!iconOnly) {
                  Spacer(Modifier.width(4.dp))
                  Text(shortcutLabel(context, sc), color = colors.chipText, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
              }
            }
          }
        }
      }
    }
  }
}

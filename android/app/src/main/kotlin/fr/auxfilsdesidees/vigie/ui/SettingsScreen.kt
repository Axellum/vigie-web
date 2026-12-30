package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.crash.CrashAnswer
import fr.auxfilsdesidees.vigie.crash.CrashReports
import fr.auxfilsdesidees.vigie.data.AppColorsStore
import fr.auxfilsdesidees.vigie.data.AppPage
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.HeightUnit
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.Idle
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.data.moved
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.widget.WidgetRefresh

/** The one place that says what Vigie's forecasts are not for: the box at the head of the site's About page. */
internal const val TERMS_URL = VigieRepository.BASE_URL + "/about#conditions"

/** What is kept and sent, by the site and by the app. */
internal const val PRIVACY_URL = VigieRepository.BASE_URL + "/privacy"

/** Where the source of the app is: its licence (AGPL) asks that whoever has the app can find it. */
internal const val SOURCE_CODE_URL = "https://github.com/Axellum/vigie-web"

/**
 * « Réglages », opened by the gear (the owner's sketch 4B, 2026-12-22): the headings of the Home Assistant card, in its order, each line
 * with what is chosen now. « Mes lieux », « Accueil », « Apparence », « Pages », « Alertes », then « Avancé », folded, « Confidentialité » and the source code. [onAlerts] null: a
 * build without notifications has no alert.
 */
@Composable
internal fun SettingsScreen(viewModel: HomeViewModel, onPlaces: () -> Unit, onHomeLook: () -> Unit, onAppearance: () -> Unit, onPages: () -> Unit, onAlerts: () -> Unit, onBack: () -> Unit) {
  val context = LocalContext.current
  val app by viewModel.app.collectAsStateWithLifecycle()
  val look = lookAt(app.choices.currentPlace)
  val colors by AppColorsStore.of(context).colors.collectAsStateWithLifecycle()
  val store = AppSettingsStore.of(context)
  val settings by store.settings.collectAsStateWithLifecycle()
  val canNotify = remember { VigieNotifications.available(context) }
  var advanced by rememberSaveable { mutableStateOf(false) }
  SkyPage {
    SettingsHead(R.string.settings_title, onBack)
    Glass(padding = 12.dp) {
      val places = app.choices.places.size
      val spots = app.choices.places.flatMap { it.spots }.distinct().size
      val said = listOfNotNull(pluralStringResource(R.plurals.settings_places, places, places), if (spots > 0) pluralStringResource(R.plurals.settings_spots, spots, spots) else null)
      LinkRow(stringResource(R.string.places_title), said.joinToString(", "), onPlaces)
    }
    Heading(R.string.look_title) {
      LinkRow(stringResource(R.string.settings_blocks), stringResource(R.string.settings_blocks_count, look.blocks.size, HomeBlock.entries.size), onHomeLook)
      RowRule()
      LinkRow(stringResource(R.string.look_block_hours), stringResource(styleLabel(look.hours)), onHomeLook)
      RowRule()
      LinkRow(stringResource(R.string.look_block_days), stringResource(styleLabel(look.days)), onHomeLook)
    }
    Heading(R.string.appearance_title) {
      LinkRow(stringResource(R.string.colors_open), stringResource(themeLabel(colors.theme)), onAppearance)
      RowRule()
      LinkRow(stringResource(R.string.icons_title), stringResource(iconsLabel(settings.icons)), onAppearance)
      RowRule()
      LinkRow(stringResource(R.string.text_title), stringResource(textLabel(settings.text)), onAppearance)
    }
    Heading(R.string.pages_title) { LinkRow(stringResource(R.string.settings_pages), "${AppPage.entries.size - settings.hidden.size}", onPages) }
    if (canNotify) {
      Glass(padding = 12.dp) {
        val on = app.choices.alertsOn
        LinkRow(stringResource(R.string.settings_alerts), if (on == 0) stringResource(R.string.settings_alerts_none) else pluralStringResource(R.plurals.settings_alerts_on, on, on), onAlerts)
      }
    }
    Glass(padding = 12.dp) {
      Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { advanced = !advanced }.heightIn(min = 48.dp).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(stringResource(R.string.settings_advanced), color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.settings_advanced_what), color = VigieColors.Text3, style = MaterialTheme.typography.bodyMedium)
        Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.padding(start = 4.dp).size(16.dp).rotate(if (advanced) 270f else 90f))
      }
      if (advanced) {
        BlockTitle(stringResource(R.string.units_title))
        val units = { s: AppSettings ->
          store.set(s)
          Units.follow(s)
          WidgetRefresh.onUnitsChanged(context)
        }
        Choice(R.string.units_wind) { Pills(WindUnit.entries, settings.wind, { Units.windUnit(it) }) { units(settings.copy(wind = it)) } }
        Choice(R.string.units_temp) { Pills(TempUnit.entries, settings.temp, { it.label }) { units(settings.copy(temp = it)) } }
        Choice(R.string.units_height) { Pills(HeightUnit.entries, settings.height, { it.label }) { units(settings.copy(height = it)) } }
        Text(stringResource(R.string.units_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
        BlockTitle(stringResource(R.string.idle_title))
        OptionGroup(R.string.idle_what, Idle.entries, settings.idle, ::idleLabel) { store.set(settings.copy(idle = it)) }
        if (settings.idle != Idle.Stay) {
          Choice(R.string.idle_after) { Pills(AppSettings.IDLE_MINUTES, settings.idleMinutes, { stringResource(R.string.idle_minutes, it) }) { store.set(settings.copy(idleMinutes = it)) } }
        }
        Text(stringResource(R.string.idle_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
      }
    }
    val uri = LocalUriHandler.current
    val crash = CrashReports.of(context)
    if (crash.offered) {
      Heading(R.string.privacy_title) {
        val answer by crash.answer.collectAsStateWithLifecycle()
        SwitchRow(stringResource(R.string.crash_send), answer == CrashAnswer.Yes, enabled = true, onChange = crash::answer)
        for (line in listOf(R.string.crash_hint, R.string.crash_what, R.string.crash_settings)) {
          Text(stringResource(line), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 4.dp, end = 4.dp, bottom = 8.dp))
        }
        RowRule()
        LinkRow(stringResource(R.string.privacy_page), "") { openHttpsUri(uri, PRIVACY_URL) }
      }
    }
    Glass(padding = 12.dp) {
      LinkRow(stringResource(R.string.settings_terms), stringResource(R.string.settings_terms_site)) { openHttpsUri(uri, TERMS_URL) }
      RowRule()
      LinkRow(stringResource(R.string.settings_source), stringResource(R.string.settings_source_licence)) { openHttpsUri(uri, SOURCE_CODE_URL) }
    }
  }
}

@Composable
private fun Heading(@StringRes title: Int, rows: @Composable () -> Unit) {
  Glass(padding = 12.dp) {
    Text(stringResource(title), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
    Column {
      RowRule()
      rows()
    }
  }
}

@StringRes
private fun idleLabel(i: Idle): Int =
  when (i) {
    Idle.Stay -> R.string.idle_stay
    Idle.Return -> R.string.idle_return
    Idle.Cycle -> R.string.idle_cycle
  }

@StringRes
internal fun pageLabel(p: AppPage): Int =
  when (p) {
    AppPage.Home -> R.string.tab_home
    AppPage.Details -> R.string.tab_details
    AppPage.Hours -> R.string.tab_hours
    AppPage.Sea -> R.string.pages_sea
    AppPage.Place -> R.string.tab_place
  }

/** « Pages », in the settings: which pages the bar has, in which order, and the one the app opens on. */
@Composable
internal fun PagesScreen(onBack: () -> Unit) {
  val store = AppSettingsStore.of(LocalContext.current)
  val s by store.settings.collectAsStateWithLifecycle()
  SkyPage {
    SettingsHead(R.string.pages_title, onBack)
    Row(verticalAlignment = Alignment.CenterVertically) {
      BlockTitle(stringResource(R.string.pages_bar))
      Text(stringResource(R.string.order_hint), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
    Glass(padding = 8.dp) {
      OrderedRows(s.order, { it.key }, { stringResource(pageLabel(it)) }, { from, to -> store.set(s.copy(order = moved(s.order, from, to))) }) { _, p ->
        SwitchRow(stringResource(pageLabel(p)), s.shows(p), enabled = p != AppPage.Home) { store.set(s.show(p, it)) }
      }
    }
    Text(stringResource(R.string.pages_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    Glass { OptionGroup(R.string.pages_start, s.order.filter(s::shows), s.start, ::pageLabel) { store.set(s.copy(start = it)) } }
  }
}

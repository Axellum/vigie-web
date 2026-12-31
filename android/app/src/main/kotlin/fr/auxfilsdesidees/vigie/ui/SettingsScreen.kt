package fr.auxfilsdesidees.vigie.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppPage
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.HeightUnit
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.Idle
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.data.Tap
import fr.auxfilsdesidees.vigie.data.TempUnit
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.data.moved
import fr.auxfilsdesidees.vigie.notify.AccountState
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.widget.WidgetRefresh

/** The one place that says what Vigie's forecasts are not for: the box at the head of the site's About page. */
internal const val TERMS_URL = VigieRepository.BASE_URL + "/about#conditions"

/** What is kept and sent, by the site and by the app. */
internal const val PRIVACY_URL = VigieRepository.BASE_URL + "/privacy"

/** Where the source of the app is: its licence (AGPL) asks that whoever has the app can find it. */
internal const val SOURCE_CODE_URL = "https://github.com/Axellum/vigie-web"

/** The pages the first page of the settings opens. */
internal class SettingsLinks(
  val places: () -> Unit,
  val alerts: () -> Unit,
  val routes: () -> Unit,
  val home: () -> Unit,
  val pages: () -> Unit,
  val appearance: () -> Unit,
  val units: () -> Unit,
  val account: () -> Unit,
)

/**
 * « Réglages », opened by the gear: one page a subject, each with what is chosen there now (arrangement A, chosen by the author on
 * 31/12/2026). What one follows (« Lieux », « Alertes »), what one sees (« Accueil », « Pages », « Apparence », « Unités »), then « Compte et
 * confidentialité »; at the foot, the version, the terms and the source code. A build without notifications has no alert: the regular trips,
 * which are under them, have their own line.
 */
@Composable
internal fun SettingsScreen(viewModel: HomeViewModel, open: SettingsLinks, onBack: () -> Unit) {
  val context = LocalContext.current
  val app by viewModel.app.collectAsStateWithLifecycle()
  val settings by AppSettingsStore.of(context).settings.collectAsStateWithLifecycle()
  val canNotify = remember { VigieNotifications.available(context) }
  val account = remember { PhoneAccount.session(context).state() }
  SettingsPage(R.string.settings_title, onBack) {
    LineList {
      LinkRow(stringResource(R.string.places_title), icon = R.drawable.ic_location, sub = app.choices.places.joinToString(", ") { it.place.label }, onClick = open.places)
      RowRule()
      if (canNotify) LinkRow(stringResource(R.string.settings_alerts), icon = R.drawable.ic_bell, sub = alertsSaid(app.choices), onClick = open.alerts)
      else LinkRow(stringResource(R.string.alerts_routes), icon = R.drawable.ic_route, onClick = open.routes)
    }
    LineList {
      LinkRow(stringResource(R.string.look_title), icon = R.drawable.ic_home, sub = homeSaid(lookAt(app.choices.currentPlace)), onClick = open.home)
      RowRule()
      LinkRow(stringResource(R.string.pages_title), icon = R.drawable.ic_layers, sub = stringResource(R.string.settings_pages_what), onClick = open.pages)
      RowRule()
      LinkRow(stringResource(R.string.appearance_title), icon = R.drawable.ic_palette, sub = stringResource(R.string.settings_appearance_what), onClick = open.appearance)
      RowRule()
      LinkRow(stringResource(R.string.units_title), icon = R.drawable.ic_ruler, sub = "${Units.windUnit(settings.wind)}, ${settings.temp.label}, ${stringResource(heightName(settings.height))}", onClick = open.units)
    }
    LineList {
      val said =
        when (account) {
          AccountState.SignedOut -> stringResource(R.string.settings_signed_out)
          is AccountState.SignedIn -> account.account?.name?.takeIf { it.isNotBlank() } ?: stringResource(R.string.settings_signed_in)
        }
      LinkRow(stringResource(R.string.settings_account), icon = R.drawable.ic_person, sub = said, onClick = open.account)
    }
    AboutLine()
  }
}

/** « 2 lieux prévenus, 2 alertes »: the places with a bell, then the alerts switched on. */
@Composable
private fun alertsSaid(choices: Choices): String {
  val belled = choices.belled.size
  val on = choices.alertsOn
  return listOfNotNull(
      if (belled > 0) pluralStringResource(R.plurals.settings_belled, belled, belled) else null,
      if (on > 0) pluralStringResource(R.plurals.settings_alerts_on, on, on) else null,
    )
    .joinToString(", ")
    .ifEmpty { stringResource(R.string.settings_alerts_none) }
}

/** « 7 blocs, dessin Nuages »: the blocks shown, then how its strips are drawn. */
@Composable
private fun homeSaid(look: HomeLook): String {
  val blocks = pluralStringResource(R.plurals.settings_home_blocks, look.blocks.size, look.blocks.size)
  val styles = stripStyles(look).map { stringResource(styleLabel(it)) }
  return when (styles.size) {
    0 -> blocks
    1 -> "$blocks, ${stringResource(R.string.settings_home_style, styles[0])}"
    else -> "$blocks, ${stringResource(R.string.settings_home_styles, styles[0], styles[1])}"
  }
}

/** The styles of the strips [look] shows, each once, the hours first. */
internal fun stripStyles(look: HomeLook): List<StripStyle> =
  listOfNotNull(look.hours.takeIf { look.shows(HomeBlock.Hours) }, look.days.takeIf { look.shows(HomeBlock.Days) }).distinct()

@StringRes
private fun heightName(u: HeightUnit): Int =
  when (u) {
    HeightUnit.M -> R.string.units_metres
    HeightUnit.Ft -> R.string.units_feet
  }

/** The number of the version, as the notes of the updates give it. */
private fun versionOf(context: Context): String =
  runCatching { PackageInfoCompat.getLongVersionCode(context.packageManager.getPackageInfo(context.packageName, 0)).toString() }.getOrDefault("")

/** « Version 54 · Conditions · Code source », at the foot of the page. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutLine() {
  val context = LocalContext.current
  val uri = LocalUriHandler.current
  FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
    val version = remember { versionOf(context) }
    AboutPiece(stringResource(R.string.settings_version, version), null)
    AboutPiece(stringResource(R.string.settings_terms)) { openHttpsUri(uri, TERMS_URL) }
    AboutPiece(stringResource(R.string.settings_source)) { openHttpsUri(uri, SOURCE_CODE_URL) }
  }
}

@Composable
private fun AboutPiece(text: String, onClick: (() -> Unit)?) {
  Box(
    Modifier.clip(RoundedCornerShape(8.dp)).then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier).heightIn(min = 48.dp).padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(text, color = if (onClick != null) VigieColors.Accent else VigieColors.Text3, style = MaterialTheme.typography.bodyMedium)
  }
}

/** « Unités », in the settings: what the wind, the temperatures and the sea are written in, on every page and on the widgets. */
@Composable
internal fun UnitsScreen(onBack: () -> Unit) {
  val context = LocalContext.current
  val store = AppSettingsStore.of(context)
  val s by store.settings.collectAsStateWithLifecycle()
  val set = { next: AppSettings ->
    store.set(next)
    Units.follow(next)
    WidgetRefresh.onUnitsChanged(context)
  }
  SettingsPage(R.string.units_title, onBack) {
    BlockTitle(stringResource(R.string.units_wind))
    Pills(WindUnit.entries, s.wind, { Units.windUnit(it) }) { set(s.copy(wind = it)) }
    BlockTitle(stringResource(R.string.units_temp))
    Pills(TempUnit.entries, s.temp, { it.label }) { set(s.copy(temp = it)) }
    BlockTitle(stringResource(R.string.units_height))
    Pills(HeightUnit.entries, s.height, { stringResource(heightName(it)) }) { set(s.copy(height = it)) }
    SettingHint(R.string.units_hint)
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
private fun tapLabel(t: Tap): Int =
  when (t) {
    Tap.Day -> R.string.tap_day
    Tap.Details -> R.string.tap_details
    Tap.Nothing -> R.string.tap_nothing
  }

/** The name of a page of the bar; the fourth has three, [short] gives the first alone. */
@StringRes
internal fun pageLabel(p: AppPage, short: Boolean = false): Int =
  when (p) {
    AppPage.Home -> R.string.tab_home
    AppPage.Details -> R.string.tab_details
    AppPage.Hours -> R.string.tab_hours
    AppPage.Sea -> if (short) R.string.tab_sea else R.string.pages_sea
    AppPage.Place -> R.string.tab_place
  }

/**
 * « Pages », in the settings: which pages the bar has and in which order, the one the app opens on, what the Détails and the Mer always show, what a
 * touch opens and what the app does left alone.
 */
@Composable
internal fun PagesScreen(onBack: () -> Unit) {
  val store = AppSettingsStore.of(LocalContext.current)
  val s by store.settings.collectAsStateWithLifecycle()
  SettingsPage(R.string.pages_title, onBack) {
    OrderTitle(R.string.pages_bar)
    LineList {
      OrderedRows(s.order, { it.key }, { stringResource(pageLabel(it)) }, { from, to -> store.set(s.copy(order = moved(s.order, from, to))) }) { _, p ->
        SwitchRow(stringResource(pageLabel(p)), s.shows(p), enabled = p != AppPage.Home) { store.set(s.show(p, it)) }
      }
    }
    SettingHint(R.string.pages_hint)

    BlockTitle(stringResource(R.string.pages_start))
    Pills(s.order.filter(s::shows), s.start, { stringResource(pageLabel(it, short = true)) }) { store.set(s.copy(start = it)) }

    LineList {
      SwitchRow(stringResource(R.string.look_details_full), s.detailsFull, hint = stringResource(R.string.look_details_full_hint)) { store.set(s.copy(detailsFull = it)) }
      RowRule()
      SwitchRow(stringResource(R.string.look_sea_table), s.seaTable, hint = stringResource(R.string.look_sea_table_hint)) { store.set(s.copy(seaTable = it)) }
    }

    BlockTitle(stringResource(R.string.tap_strip))
    Pills(Tap.entries, s.tapStrip, { stringResource(tapLabel(it)) }) { store.set(s.copy(tapStrip = it)) }
    BlockTitle(stringResource(R.string.tap_rain))
    Pills(Tap.entries, s.tapRain, { stringResource(tapLabel(it)) }) { store.set(s.copy(tapRain = it)) }

    BlockTitle(stringResource(R.string.idle_title))
    Pills(Idle.entries, s.idle, { stringResource(idleLabel(it)) }) { store.set(s.copy(idle = it)) }
    if (s.idle != Idle.Stay) Choice(R.string.idle_after) { Pills(AppSettings.IDLE_MINUTES, s.idleMinutes, { stringResource(R.string.idle_minutes, it) }) { store.set(s.copy(idleMinutes = it)) } }
    SettingHint(R.string.idle_hint)
  }
}

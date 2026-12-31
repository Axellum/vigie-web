package fr.auxfilsdesidees.vigie.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.notify.AccountState
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.TimeZone

/**
 * « Alertes », in the settings and behind the bell of the head: everything that rings. The official warnings first, each place with its bell;
 * then « Mes alertes » (B1): every alert (the rain, the gusts, the hail or the aurora of a place, a slot at a spot, the snow of an area) with
 * its state as the server sees it and a switch, and « + Nouvelle alerte ». A line touched opens the sheet of its place, spot or area (its
 * settings, « Supprimer l'alerte »). Then the regular trips ([onRoutes]), and the notifications of the phone: their sound, a test, and what the alerts
 * told ([onTold]). The states are read from the server when the page opens; [nearby] gives the ski areas kept, for a new alert of snow.
 */
@Composable
internal fun AlertsScreen(viewModel: HomeViewModel, nearby: NearbyViewModel, routeStore: RouteStore, onRoutes: () -> Unit, onTold: () -> Unit, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val bells by viewModel.bells.collectAsStateWithLifecycle()
  val account by phoneAccount(viewModel, routeStore).ui.collectAsStateWithLifecycle()
  val routes by routeStore.routes.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) {
    viewModel.openBells()
    viewModel.openAlerts()
  }
  var sheet by remember { mutableStateOf<RainAsk?>(null) }
  var spotSheet by remember { mutableStateOf<SpotAsk?>(null) }
  var gustSheet by remember { mutableStateOf<GustAsk?>(null) }
  var auroraSheet by remember { mutableStateOf<String?>(null) }
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val choices = app.choices
  val muted = mutedNow()
  val bell = bellAsk(viewModel)

  SettingsPage(R.string.settings_alerts, onBack) {
    BlockTitle(stringResource(R.string.alerts_official))
    LineList {
      choices.places.forEachIndexed { i, f ->
        if (i > 0) RowRule()
        BellRow(f.place.label, f.bell) { bell.open(i) }
      }
    }
    BellsSaid(bells, choices.belled.size, choices.belled.all { it.bell == Bell.RED }, bell.denied, muted)
    // A setting of the account, changed on the site: without one, an orange warning rings at night too.
    if ((account.state as? AccountState.SignedIn)?.account?.quietHours == true) SettingHint(R.string.account_quiet)

    BlockTitle(AlertSheetWords.myAlertsTitle())
    bells.rainError?.let { Line(it, VigieColors.Warning) }
    if (!choices.anyAlert) {
      Text(AlertSheetWords.emptyTitle(), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      Text(AlertSheetWords.emptyBody().replace("« ", "«\u00A0").replace(" »", "\u00A0»"), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
    } else {
      val now = System.currentTimeMillis() / 1000
      val offset = TimeZone.getDefault().getOffset(now * 1000) / 1000
      LineList {
        val lines = buildList<@Composable () -> Unit> {
          choices.alerted.forEach { f -> add { RainAlertLine(f, Bells.ruleOf(bells.alerts, f), now, offset, viewModel) { sheet = RainAsk.Of(f.key) } } }
          choices.gusted.forEach { f -> add { GustAlertLine(f, Bells.ruleOf(bells.alerts, f, Bells.GUSTS_SOON), now, offset, viewModel) { gustSheet = GustAsk(f.key) } } }
          choices.hailed.forEach { f -> add { HailAlertLine(f, Bells.ruleOf(bells.alerts, f, Bells.HAIL_SOON), now, offset, viewModel) { gustSheet = GustAsk(f.key) } } }
          choices.auroras.forEach { f -> add { AuroraAlertLine(f, Bells.ruleOf(bells.alerts, f, Bells.AURORA_VISIBLE), now, offset, viewModel) { auroraSheet = f.key } } }
          choices.slots.forEach { a -> add { SlotAlertLine(a, Bells.ruleOf(bells.alerts, a), now, offset, viewModel) { spotSheet = SpotAsk.Slot(a.target, a.activity) } } }
          choices.snows.forEach { a -> add { SnowAlertLine(a, Bells.ruleOf(bells.alerts, a), now, offset, viewModel) { spotSheet = SpotAsk.Snow(a.target, a.topM) } } }
        }
        lines.forEachIndexed { i, line ->
          if (i > 0) RowRule()
          line()
        }
      }
    }
    AmberButton(AlertSheetWords.addAlertButton()) { sheet = RainAsk.New }
    LineList { LinkRow(stringResource(R.string.alerts_routes), if (routes.isEmpty()) stringResource(R.string.alerts_routes_none) else "${routes.size}", onClick = onRoutes) }

    BlockTitle(stringResource(R.string.notify_header))
    LineList {
      val context = LocalContext.current
      LinkRow(stringResource(R.string.notify_settings)) { openNotificationSettings(context) }
      RowRule()
      TapRow(stringResource(R.string.notify_test), enabled = choices.belled.isNotEmpty() && !bells.busy && !bells.testing, onClick = viewModel::testBell)
      TestSaid(bells.test, muted)
      RowRule()
      LinkRow(stringResource(R.string.alerts_told), stringResource(R.string.alerts_told_days), onClick = onTold)
    }
    Credits(stringResource(R.string.notify_privacy))
    Credits(AlertSheetWords.credits())
  }
  sheet?.let { RainAlertSheet(viewModel, it, keptAreas(reads, kept)) { sheet = null } }
  spotSheet?.let { SpotAlertSheet(viewModel, it) { spotSheet = null } }
  gustSheet?.let { GustHailSheet(viewModel, it) { gustSheet = null } }
  auroraSheet?.let { AuroraSheet(viewModel, it) { auroraSheet = null } }
}

/** What the bell of a place does: [open] its choices (its index); [denied]: the person just refused Android's permission, the bell stayed off. */
internal class BellAsk(val denied: Boolean, val open: (Int) -> Unit)

/** The window of a place's bell, then Android's permission (Android 13 and later) when a bell turns on. */
@Composable
internal fun bellAsk(viewModel: HomeViewModel): BellAsk {
  val context = LocalContext.current
  val app by viewModel.app.collectAsStateWithLifecycle()
  var bellFor by rememberSaveable { mutableStateOf<Int?>(null) }
  var waiting by remember { mutableStateOf<Pair<Int, Bell>?>(null) }
  var denied by rememberSaveable { mutableStateOf(false) }
  val askPermission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      val (index, bell) = waiting ?: return@rememberLauncherForActivityResult
      waiting = null
      denied = !ok
      if (ok) viewModel.setBell(index, bell)
    }

  fun choose(index: Int, bell: Bell?) {
    bellFor = null
    if (bell != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(context)) {
      waiting = index to bell
      askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      denied = false
      viewModel.setBell(index, bell)
    }
  }
  bellFor?.let { i -> app.choices.places.getOrNull(i)?.let { f -> BellDialog(f.place.label, f.bell, onChoose = { choose(i, it) }, onClose = { bellFor = null }) } }
  return BellAsk(denied) { bellFor = it }
}

/** The kinds « Déjà reçues » shows. */
private val TOLD_KINDS =
  setOf(Bells.RAIN_SOON, Bells.GUSTS_SOON, Bells.HAIL_SOON, Bells.AURORA_VISIBLE, Bells.ACTIVITY_SLOT, Bells.FRESH_SNOW)

/** « Déjà reçues », from « Alertes »: what « Mes alertes » told in 30 days, as the server keeps it. */
@Composable
internal fun ToldScreen(viewModel: HomeViewModel, onBack: () -> Unit) {
  val bells by viewModel.bells.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { if (viewModel.bells.value.alerts == null) viewModel.openAlerts() }
  val now = System.currentTimeMillis() / 1000
  val offset = TimeZone.getDefault().getOffset(now * 1000) / 1000
  SettingsPage(R.string.alerts_told, onBack) {
    SettingHint(R.string.alerts_told_hint)
    val history = bells.alerts?.history.orEmpty().filter { it.kind in TOLD_KINDS }
    when {
      history.isNotEmpty() ->
        Glass {
          history.forEach { e ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Top) {
              Text(RainWords.toldWhen(e.toldUtc, now, offset), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall, modifier = Modifier.widthIn(min = 92.dp))
              val what =
                when (e.kind) {
                  Bells.RAIN_SOON -> RainWords.toldWhat(e, offset)
                  Bells.GUSTS_SOON,
                  Bells.HAIL_SOON -> GustWords.toldWhat(e, offset)
                  Bells.AURORA_VISIBLE -> AuroraWords.toldWhat(e, offset)
                  else -> SpotWords.toldWhat(e, offset)
                }
              Text("${e.place} · $what", color = VigieColors.Text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            }
          }
        }
      bells.rainError != null -> Line(bells.rainError.orEmpty(), VigieColors.Warning)
      bells.alerts == null && (bells.reading || bells.busy) -> Line(stringResource(R.string.alerts_told_reading), VigieColors.Text2)
      else -> Line(stringResource(R.string.alerts_told_none), VigieColors.Text)
    }
  }
}

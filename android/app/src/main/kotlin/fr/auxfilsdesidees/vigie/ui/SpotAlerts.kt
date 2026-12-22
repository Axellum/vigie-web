package fr.auxfilsdesidees.vigie.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AlertTarget
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SlotAlert
import fr.auxfilsdesidees.vigie.data.SnowAlert
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.board.SlotBells
import fr.auxfilsdesidees.vigie.ui.board.SnowButton
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

// The alerts on a spot and on a ski area (lot 4 of the plan of the alerts, sketches E and F): a good slot of an activity at a
// followed spot, told the evening before at 19:00 and in the morning at 07:00 (Paris), each round unticked at will; the fresh
// snow at the top of a ski area. Their sheets are the rain's (C1, vigie-web#225): the same chips, summary and amber button.

/** What the sheet of a spot or an area is for: the slot of [activity] (the first offered when null) at a spot, the snow of an area. */
sealed interface SpotAsk {
  /** [offered]: the activities the spot is judged for (all when null), the others greyed. */
  data class Slot(val target: AlertTarget, val activity: String?, val offered: List<String>? = null) : SpotAsk

  data class Snow(val target: AlertTarget, val topM: Int?) : SpotAsk
}

/**
 * Runs an action that makes an alert once Android lets Vigie notify: the permission is asked first when needed (Android 13
 * and later), as for a bell and for the rain. [onDenied] when it is refused: the alert is not made.
 */
@Composable
internal fun rememberNotifyGate(onDenied: () -> Unit): (() -> Unit) -> Unit {
  val context = LocalContext.current
  var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
  val launcher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      if (ok) pending?.invoke() else onDenied()
      pending = null
    }
  return { action ->
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(context)) {
      pending = action
      launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      action()
    }
  }
}

/** The activities of a slot: [offered] only can be chosen (all when null). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SlotActivities(activity: String, offered: List<String>?, onActivity: (String) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    SpotWords.ACTIVITIES.forEach { a ->
      val can = offered == null || a in offered
      Chip(Words.activity(a), chosen = a == activity, enabled = can) { onActivity(a) }
    }
  }
}

internal object SpotSheetWords {
  fun eveningLabel(): String = Lang.pick("La veille à 19 h", "The evening before at 19:00")

  fun eveningNote(): String = Lang.pick("pour un créneau du lendemain", "for a slot the next day")

  fun morningLabel(): String = Lang.pick("Le matin à 7 h", "In the morning at 07:00")

  fun morningNote(): String = Lang.pick("pour un créneau du jour", "for a slot the same day")

  fun slotTitle(name: String): String = Lang.pick("Créneau à $name", "Slot at $name")

  fun qActivity(numbered: Boolean = false): String =
    if (numbered) Lang.pick("3. Pour quelle activité ?", "3. For which activity?")
    else Lang.pick("Pour quelle activité ?", "For which activity?")

  fun qWhen(numbered: Boolean = false): String =
    if (numbered) Lang.pick("4. Quand me prévenir ?", "4. When should I alert you?")
    else Lang.pick("Quand me prévenir ?", "When should I alert you?")

  fun snowTitle(name: String): String = Lang.pick("Neige fraîche à $name", "Fresh snow at $name")

  fun qSnowAmount(numbered: Boolean = false): String =
    if (numbered) Lang.pick("3. À partir de combien en 48 h ?", "3. From how much in 48 h?")
    else Lang.pick("À partir de combien en 48 h ?", "From how much in 48 h?")

  fun noSpotHint(): String =
    Lang.pick(
      "Suivez un spot dans l'onglet Mer (« Choisir des spots ») pour être prévenu d'un créneau.",
      "Follow a spot in the Sea tab (\"Choose spots\") to be alerted for a slot.",
    )

  fun spotsFailed(): String =
    Lang.pick(
      "Les spots n'ont pas pu être lus. Réessayez dans un moment.",
      "Spots could not be loaded. Try again in a moment.",
    )

  fun spotsLoading(): String = Lang.pick("Lecture des spots…", "Loading spots…")

  fun noAreaHint(): String =
    Lang.pick(
      "Gardez un domaine (l'étoile) dans l'onglet Pistes, ou touchez « Me prévenir » sur un domaine, pour être prévenu de la neige fraîche.",
      "Star a ski area in the Slopes tab, or tap \"Alert me\" on a ski area, to be alerted for fresh snow.",
    )

  fun ruleNote(): String =
    Lang.pick(
      "Une alerte calculée par Vigie : une règle, pas un conseil de sécurité.",
      "An alert computed by Vigie: a rule, not safety advice.",
    )

  fun snowNote(): String =
    Lang.pick(
      "Une alerte calculée par Vigie d'après la prévision, pas un bulletin officiel.",
      "An alert computed by Vigie from the forecast, not an official bulletin.",
    )
}

/** The two rounds of a slot, each unticked at will; the last one ticked cannot be unticked (an alert needs one). */
@Composable
internal fun SlotRounds(evening: Boolean, morning: Boolean, onEvening: (Boolean) -> Unit, onMorning: (Boolean) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    TickBox(SpotSheetWords.eveningLabel(), SpotSheetWords.eveningNote(), evening, enabled = !evening || morning, onEvening)
    TickBox(SpotSheetWords.morningLabel(), SpotSheetWords.morningNote(), morning, enabled = !morning || evening, onMorning)
  }
}

/** A box of the sheets, with its words and a note under them: the rounds of a slot, the gusts and the hail. */
@Composable
internal fun TickBox(label: String, note: String, checked: Boolean, enabled: Boolean, onChecked: (Boolean) -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .heightIn(min = 52.dp)
      .clip(RoundedCornerShape(12.dp))
      .clickable(enabled = enabled, role = Role.Checkbox) { onChecked(!checked) }
      .padding(vertical = 2.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Checkbox(
      checked = checked,
      onCheckedChange = null,
      enabled = enabled,
      colors =
        CheckboxDefaults.colors(
          checkedColor = VigieColors.Accent,
          uncheckedColor = VigieColors.Ink.copy(alpha = 0.5f),
          checkmarkColor = VigieColors.OnPill,
          disabledCheckedColor = VigieColors.Accent.copy(alpha = 0.6f),
        ),
    )
    Spacer(Modifier.width(6.dp))
    Column {
      Text(label, color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge)
      Text(note, color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    }
  }
}

/** The thresholds of the fresh snow, 15 cm by default. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SnowThresholds(cm: Int, onCm: (Int) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    SnowAlert.THRESHOLDS.forEach { c -> Chip("$c cm", chosen = c == cm) { onCm(c) } }
  }
}

/**
 * The sheet of a slot (E) or of the snow (F): the spot or the area chosen, its questions, the summary, « Me prévenir » (or
 * « Garder ce réglage », « Rallumer l'alerte ») and « Supprimer l'alerte » when it exists.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpotAlertSheet(viewModel: HomeViewModel, ask: SpotAsk, onClose: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var denied by remember { mutableStateOf(false) }
  val gate = rememberNotifyGate { denied = true }
  ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = SheetColor, contentColor = VigieColors.Text) {
    PageSize {
      Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        when (ask) {
          is SpotAsk.Slot -> {
            val first = ask.activity ?: ask.offered?.firstOrNull() ?: SpotWords.ACTIVITIES.first()
            var activity by rememberSaveable(ask.target.id) { mutableStateOf(first) }
            val set = app.choices.slots.firstOrNull { it.key == SlotAlert.slotKey(ask.target.id, activity) }
            var evening by rememberSaveable(ask.target.id, activity) { mutableStateOf(set?.evening ?: true) }
            var morning by rememberSaveable(ask.target.id, activity) { mutableStateOf(set?.morning ?: true) }
            Text(SpotSheetWords.slotTitle(ask.target.name), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
            SheetHint(RULE_NOTE)
            Question(SpotSheetWords.qActivity())
            SlotActivities(activity, ask.offered) { activity = it }
            Question(SpotSheetWords.qWhen())
            SlotRounds(evening, morning, { evening = it }, { morning = it })
            SummaryBox(SpotWords.slotSummary(activity, ask.target.name, evening, morning))
            if (denied) SheetHint(DENIED_NOTE, VigieColors.Warning)
            AmberButton(AlertSheetWords.alertAction(exists = set != null, on = set?.on == true)) {
              val alert = SlotAlert(ask.target, activity, evening, morning)
              gate {
                viewModel.setSlot(alert.key, alert)
                onClose()
              }
            }
            if (set != null) RemoveButton { viewModel.setSlot(set.key, null).also { onClose() } }
            SheetHint(SpotWords.privacy(spot = true))
          }
          is SpotAsk.Snow -> {
            val set = app.choices.snows.firstOrNull { it.key == SnowAlert.snowKey(ask.target.id) }
            var cm by rememberSaveable(ask.target.id) { mutableStateOf(set?.thresholdCm ?: SnowAlert.DEFAULT_CM) }
            val top = ask.topM ?: set?.topM
            Text(SpotSheetWords.snowTitle(ask.target.name), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
            SheetHint(SNOW_NOTE)
            Question(SpotSheetWords.qSnowAmount())
            SnowThresholds(cm) { cm = it }
            SummaryBox(SpotWords.snowSummary(cm, ask.target.name, top))
            if (denied) SheetHint(DENIED_NOTE, VigieColors.Warning)
            AmberButton(AlertSheetWords.alertAction(exists = set != null, on = set?.on == true)) {
              val alert = SnowAlert(ask.target, cm, top)
              gate {
                viewModel.setSnow(alert.key, alert)
                onClose()
              }
            }
            if (set != null) RemoveButton { viewModel.setSnow(set.key, null).also { onClose() } }
            SheetHint(SpotWords.privacy(spot = false))
          }
        }
      }
    }
  }
}

/**
 * « Nouvelle alerte » (C1), a slot chosen: where (the followed spots, named by the catalogue), which activity, when, then the
 * summary and « Créer l'alerte ».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewSlot(viewModel: HomeViewModel, onClose: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val catalogue by viewModel.catalogue.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { viewModel.loadCatalogue() }
  val ids = app.choices.places.flatMap { it.spots }
  val spots = followedSpots(ids, (catalogue as? CatalogueState.Ready)?.spots)
  var id by rememberSaveable { mutableStateOf<String?>(null) }
  val target = spots.firstOrNull { it.id == id } ?: spots.firstOrNull()
  var activity by rememberSaveable { mutableStateOf(SpotWords.ACTIVITIES.first()) }
  var evening by rememberSaveable { mutableStateOf(true) }
  var morning by rememberSaveable { mutableStateOf(true) }
  var denied by remember { mutableStateOf(false) }
  val gate = rememberNotifyGate { denied = true }
  Question(AlertSheetWords.qWhere())
  when {
    spots.isNotEmpty() ->
      FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        spots.forEach { s -> Chip(s.name, chosen = s.id == target?.id) { id = s.id } }
      }
    ids.isEmpty() -> SheetHint(SpotSheetWords.noSpotHint())
    catalogue is CatalogueState.Failed -> SheetHint(SpotSheetWords.spotsFailed(), VigieColors.Warning)
    else -> SheetHint(SpotSheetWords.spotsLoading())
  }
  Question(SpotSheetWords.qActivity(numbered = true))
  SlotActivities(activity, null) { activity = it }
  Question(SpotSheetWords.qWhen(numbered = true))
  SlotRounds(evening, morning, { evening = it }, { morning = it })
  target?.let { SummaryBox(SpotWords.slotSummary(activity, it.name, evening, morning)) }
  if (denied) SheetHint(DENIED_NOTE, VigieColors.Warning)
  AmberButton(AlertSheetWords.createAlert(), enabled = target != null) {
    val t = target ?: return@AmberButton
    val alert = SlotAlert(t, activity, evening, morning)
    gate {
      viewModel.setSlot(alert.key, alert)
      onClose()
    }
  }
  if (target != null) SheetHint(SpotWords.privacy(spot = true))
}

/**
 * « Nouvelle alerte » (C1), the fresh snow chosen: where (the ski areas kept with the star of Pistes, as the phone read them),
 * how much, then the summary and « Créer l'alerte ».
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NewSnow(viewModel: HomeViewModel, areas: List<SkiArea>, onClose: () -> Unit) {
  var id by rememberSaveable { mutableStateOf<String?>(null) }
  val area = areas.firstOrNull { it.id == id } ?: areas.firstOrNull()
  var cm by rememberSaveable { mutableStateOf(SnowAlert.DEFAULT_CM) }
  var denied by remember { mutableStateOf(false) }
  val gate = rememberNotifyGate { denied = true }
  Question(AlertSheetWords.qWhere())
  if (areas.isEmpty()) {
    SheetHint(SpotSheetWords.noAreaHint())
  } else {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
      areas.forEach { a -> Chip(a.name, chosen = a.id == area?.id) { id = a.id } }
    }
  }
  Question(SpotSheetWords.qSnowAmount(numbered = true))
  SnowThresholds(cm) { cm = it }
  area?.let { SummaryBox(SpotWords.snowSummary(cm, it.name, it.topM)) }
  if (denied) SheetHint(DENIED_NOTE, VigieColors.Warning)
  AmberButton(AlertSheetWords.createAlert(), enabled = area != null) {
    val a = area ?: return@AmberButton
    val alert = SnowAlert(a.target(), cm, a.topM)
    gate {
      viewModel.setSnow(alert.key, alert)
      onClose()
    }
  }
  if (area != null) SheetHint(SpotWords.privacy(spot = false))
}

/** « Supprimer l'alerte », in red, under the amber button. */
@Composable
internal fun RemoveButton(onClick: () -> Unit) {
  Box(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Text(AlertSheetWords.removeAlert(), color = VigieColors.Poor, style = MaterialTheme.typography.titleSmall)
  }
}

/** The spots of the places, with their names and points from the catalogue (the ones it does not list are left out). */
internal fun followedSpots(spots: List<String>, catalogue: List<CatalogueSpot>?): List<AlertTarget> {
  val where = catalogue?.associateBy { it.id } ?: return emptyList()
  return spots.distinct().mapNotNull { id -> where[id]?.let { AlertTarget(it.id, it.name, it.lat, it.lon) } }
}

/** The ski areas kept (the star of Pistes) that the phone has read, with their names, points and heights. */
internal fun keptAreas(reads: Map<String, NearbyRead>, kept: List<String>): List<SkiArea> {
  if (kept.isEmpty()) return emptyList()
  val known = reads.values.flatMap { r -> (r.value as? Catalogue<*>)?.items.orEmpty().filterIsInstance<SkiArea>() }.associateBy { it.id }
  return kept.mapNotNull { known[it] }
}

/** The target of an area for an alert. */
internal fun SkiArea.target(): AlertTarget = AlertTarget(id, name, lat, lon)

/** What the Mer and Pistes tabs need for the alerts of their spot or area: the saved [choices], and [open] for a sheet. */
internal class SpotAlertLink(val choices: Choices, val open: (SpotAsk) -> Unit)

/** The link of the Mer and Pistes tabs to the alerts on a spot or an area; null without notifications. */
internal val LocalSpotAlerts = staticCompositionLocalOf<SpotAlertLink?> { null }

/**
 * E2: the bells at the end of the activity lines of [beach], gold for the slots on at this spot; each opens the sheet of
 * its slot, offering the activities judged there. [name], the spot's name as the tab shows it. Null without the spot's point.
 */
internal fun slotBells(link: SpotAlertLink, beach: Beach, name: String?): SlotBells? {
  val s = beach.spot
  val lat = s.lat ?: return null
  val lon = s.lon ?: return null
  val target = AlertTarget(s.id, name ?: s.name ?: s.id, lat, lon)
  val offered = beach.activities.filter { it.available }.map { it.id }
  val on = link.choices.slots.filter { it.on && it.target.id == s.id }.map { it.activity }.toSet()
  return SlotBells(on) { a -> link.open(SpotAsk.Slot(target, a, offered)) }
}

/** F2: the button of the fresh snow of [area], with its threshold once its alert is on; it opens the sheet of its snow. */
internal fun snowButton(link: SpotAlertLink, area: SkiArea): SnowButton {
  val on = link.choices.snows.firstOrNull { it.on && it.target.id == area.id }
  return SnowButton(on?.thresholdCm) { link.open(SpotAsk.Snow(area.target(), area.topM)) }
}

/** A line of « Mes alertes » for a slot: its icon, its title, its rule, its state and a switch. */
@Composable
internal fun SlotAlertLine(a: SlotAlert, rule: RuleSeen?, now: Long, offset: Int, viewModel: HomeViewModel, onOpen: () -> Unit) {
  AlertRow(
    icon = R.drawable.ic_waves,
    tint = VigieColors.Accent,
    title = SpotWords.slotTitle(a.activity, a.target.name),
    rule = SpotWords.slotRule(a.evening, a.morning),
    state = SpotWords.state(a.on, snow = false, rule, now, offset),
    on = a.on,
    onSwitch = { viewModel.setSlot(a.key, a.copy(on = it)) },
    onOpen = onOpen,
  )
}

/** A line of « Mes alertes » for the snow of an area. */
@Composable
internal fun SnowAlertLine(a: SnowAlert, rule: RuleSeen?, now: Long, offset: Int, viewModel: HomeViewModel, onOpen: () -> Unit) {
  AlertRow(
    icon = R.drawable.ic_snow,
    tint = VigieColors.Text,
    title = SpotWords.snowTitle(a.target.name),
    rule = SpotWords.snowRule(a.thresholdCm),
    state = SpotWords.state(a.on, snow = true, rule, now, offset),
    on = a.on,
    onSwitch = { viewModel.setSnow(a.key, a.copy(on = it)) },
    onOpen = onOpen,
  )
}

/** One line of « Mes alertes »: the same for every kind (sketch B1). */
@Composable
internal fun AlertRow(icon: Int, tint: Color, title: String, rule: String, state: RainWords.State, on: Boolean, onSwitch: (Boolean) -> Unit, onOpen: () -> Unit) {
  val dot =
    when (state.kind) {
      RainWords.Kind.On -> VigieColors.Good
      RainWords.Kind.Paused -> VigieColors.Orange
      RainWords.Kind.Off,
      RainWords.Kind.Waiting -> VigieColors.Text3
    }
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onOpen).heightIn(min = 56.dp).padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Box(Modifier.size(32.dp).background(tint.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
      Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
    }
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(title, color = VigieColors.Text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(rule, color = VigieColors.Text2, style = MaterialTheme.typography.bodySmall)
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(dot, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(state.text, color = VigieColors.Text2, style = MaterialTheme.typography.bodySmall)
      }
    }
    Switch(
      checked = on,
      onCheckedChange = onSwitch,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = VigieColors.OnPill,
          checkedTrackColor = VigieColors.Accent,
          checkedBorderColor = VigieColors.Accent,
          uncheckedThumbColor = VigieColors.Text3,
          uncheckedTrackColor = VigieColors.Track,
          uncheckedBorderColor = VigieColors.Track,
        ),
    )
  }
}

internal val RULE_NOTE: String
  get() = SpotSheetWords.ruleNote()
internal val SNOW_NOTE: String
  get() = SpotSheetWords.snowNote()
internal val DENIED_NOTE: String
  get() = AlertSheetWords.deniedNote()

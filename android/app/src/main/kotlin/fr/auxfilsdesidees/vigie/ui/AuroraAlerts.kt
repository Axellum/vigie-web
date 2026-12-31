package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AuroraAlert
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

// The alert of the aurora visible at a saved place (lot 6 of the plan of the alerts, sheet I of the sketches of 30/11/2026, I2
// chosen by the author): its place given, the level (« Aurores possibles », 20 % and more, by default; « Probables », 50 % and
// more), the box « Me réveiller la nuit » (unticked by default), the summary of the rule and the button. « Mes alertes » has a
// line for it, and « + Nouvelle alerte » offers « Aurores », which opens the same questions after « Où ? ». The app has no page
// of the aurora yet: the notification opens « Mes alertes ». The server decides (`auroraAlerts.ts` of the site).

/** The colour of the line of « Mes alertes »: the green of an aurora. */
private val AURORA_TINT get() = VigieColors.Good

internal object AuroraSheetWords {
  fun qWhen(numbered: Boolean = false): String =
    if (numbered) Lang.pick("3. Quand me prévenir ?", "3. When should I alert you?")
    else Lang.pick("Me prévenir quand ?", "When should I alert you?")

  fun hereNote(): String =
    Lang.pick(
      "« Ici » suit le téléphone : Vigie ne le suit pas pour les aurores. Enregistrez le lieu pour être prévenu.",
      "\"Here\" follows the phone: Vigie does not track it for aurora alerts. Save the place to be alerted.",
    )

  fun save(): SaveWords =
    SaveWords(
      Lang.pick("Enregistrer ce lieu", "Save this place"),
      Lang.pick("des aurores", "aurora alerts"),
    )
}

/**
 * The questions of the sheet I for the place [place]: the levels, the box of the night, the summary, the button and, when the
 * alert is already set, « Supprimer l'alerte ». [numbered]: under « Nouvelle alerte », the question is the third. Android's
 * permission is asked before the alert is made, as for a bell.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AuroraQuestions(viewModel: HomeViewModel, place: FollowedPlace, numbered: Boolean = false, onClose: () -> Unit) {
  val set = place.aurora
  var level by rememberSaveable(place.key) { mutableStateOf(set?.level ?: AuroraAlert.DEFAULT_LEVEL) }
  var night by rememberSaveable(place.key) { mutableStateOf(set?.night ?: false) }
  var denied by remember { mutableStateOf(false) }
  val gate = rememberNotifyGate { denied = true }
  val label = place.place.label

  Question(AuroraSheetWords.qWhen(numbered))
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    AuroraAlert.LEVELS.forEach { l -> Chip(AuroraWords.chip(l), chosen = l == level) { level = l } }
  }
  TickBox(AuroraWords.NIGHT, AuroraWords.NIGHT_NOTE, night, enabled = true) { night = it }
  SummaryBox(AuroraWords.summary(level, night, label))
  SheetFoot {
    if (denied) SheetHint(DENIED_NOTE, VigieColors.Warning)
    AmberButton(AlertSheetWords.alertAction(exists = set != null, on = set?.on == true, createLabel = AlertSheetWords.createAlert())) {
      gate {
        viewModel.setAurora(place.key, AuroraAlert(level, night))
        onClose()
      }
    }
  }
  if (set != null) {
    RemoveButton {
      viewModel.setAurora(place.key, null)
      onClose()
    }
  }
  SheetHint(AuroraWords.privacy(label))
}

/** The sheet I of a place [key], opened from its line of « Mes alertes ». On « Ici », the button saves the place instead. */
@Composable
internal fun AuroraSheet(viewModel: HomeViewModel, key: String, onClose: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  var shown by rememberSaveable { mutableStateOf(key) }
  val place = app.choices.places.firstOrNull { it.key == shown }
  AlertSheet(onClose) {
    when {
      place == null -> Text(AlertSheetWords.placeGone(), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
      place.place.here -> {
        Text(AuroraWords.sheetTitle(place.place.label), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
        SheetHint(AuroraWords.SOURCE)
        Text(HERE_AURORA_NOTE, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
        SaveHere(viewModel, place, AURORA_SAVE, foot = true) { k -> shown = k }
      }
      else -> {
        Text(AuroraWords.sheetTitle(place.place.label), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
        SheetHint(AuroraWords.SOURCE)
        AuroraQuestions(viewModel, place, onClose = onClose)
      }
    }
  }
}

/** The line of « Mes alertes » of the aurora of [f]. */
@Composable
internal fun AuroraAlertLine(f: FollowedPlace, rule: RuleSeen?, now: Long, offset: Int, viewModel: HomeViewModel, onOpen: () -> Unit) {
  val alert = f.aurora ?: return
  AlertRow(
    icon = R.drawable.ic_aurora,
    tint = AURORA_TINT,
    title = AuroraWords.title(f.place.label),
    rule = AuroraWords.rule(alert),
    state = AuroraWords.state(alert.on, rule, now, offset),
    on = alert.on,
    onSwitch = { viewModel.setAurora(f.key, alert.copy(on = it)) },
    onOpen = onOpen,
  )
}

internal val HERE_AURORA_NOTE: String
  get() = AuroraSheetWords.hereNote()

/** The words of « Enregistrer ce lieu » for the aurora. */
internal val AURORA_SAVE: SaveWords
  get() = AuroraSheetWords.save()

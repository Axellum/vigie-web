package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AlertZones
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GustAlert
import fr.auxfilsdesidees.vigie.data.HailAlert
import fr.auxfilsdesidees.vigie.notify.RuleSeen
import fr.auxfilsdesidees.vigie.ui.board.GustBells
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

// The alerts of strong gusts and of hail possible at a saved place (lot 6 of the plan of the alerts, sheet G of the sketches of
// 30/11/2026): one sheet for both, its place given, two boxes (the gusts with their threshold, 70 km/h by default; the hail),
// the summary of the rule and the button. « Mes alertes » has a line for each, and « + Nouvelle alerte » offers « Rafales » and
// « Grêle », which open the same questions after « Où ? ». The server decides (`gustAlerts.ts` of the site).

/** The colours of the lines of « Mes alertes »: the gusts in orange, as the curve of the Détails; the hail in pale blue. */
private val GUST_TINT get() = VigieColors.Orange
private val HAIL_TINT get() = VigieColors.Text

internal object GustSheetWords {
  fun qWhat(): String = Lang.pick("Me prévenir de quoi ?", "What should I alert you about?")

  fun gustsLabel(): String = Lang.pick("Rafales de plus de…", "Gusts above…")

  fun gustsNote(): String = Lang.pick("dans les 6 prochaines heures", "in the next 6 hours")

  fun hailLabel(): String = Lang.pick("Grêle possible", "Possible hail")

  fun hailNote(): String =
    Lang.pick("quand le modèle prévoit de la grêle, même petite", "when the model forecasts hail, even small")

  fun hereNote(): String =
    Lang.pick(
      "« Ici » suit le téléphone : Vigie ne le suit pas pour les rafales ni la grêle. Enregistrez le lieu pour être prévenu.",
      "\"Here\" follows the phone: Vigie does not track it for gusts or hail. Save the place to be alerted.",
    )

  fun save(): SaveWords =
    SaveWords(
      Lang.pick("Enregistrer ce lieu", "Save this place"),
      Lang.pick("des rafales et de la grêle", "gust and hail alerts"),
    )
}

/**
 * The questions of the sheet G for the place [place]: the two boxes, the thresholds, the summary, the button and, when an
 * alert is already set, « Supprimer l'alerte ». [gustsFirst] and [hailFirst]: the boxes ticked for a new alert (from the chip
 * of « Nouvelle alerte »). Android's permission is asked before an alert is made, as for a bell.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GustHailQuestions(viewModel: HomeViewModel, place: FollowedPlace, gustsFirst: Boolean = true, hailFirst: Boolean = true, onClose: () -> Unit) {
  val set = place.gusts != null || place.hail != null
  var gusts by rememberSaveable(place.key, gustsFirst) { mutableStateOf(if (set) place.gusts != null else gustsFirst) }
  var hail by rememberSaveable(place.key, hailFirst) { mutableStateOf(if (set) place.hail != null else hailFirst) }
  var kmh by rememberSaveable(place.key) { mutableIntStateOf(place.gusts?.thresholdKmh ?: GustAlert.DEFAULT_KMH) }
  var denied by remember { mutableStateOf(false) }
  val gate = rememberNotifyGate { denied = true }
  val label = place.place.label

  Question(GustSheetWords.qWhat())
  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    TickBox(GustSheetWords.gustsLabel(), GustSheetWords.gustsNote(), gusts, enabled = true) { gusts = it }
    if (gusts) {
      FlowRow(Modifier.padding(start = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        GustAlert.THRESHOLDS.forEach { k -> Chip(GustWords.chip(k, k == kmh), chosen = k == kmh) { kmh = k } }
      }
    }
    TickBox(GustSheetWords.hailLabel(), GustSheetWords.hailNote(), hail, enabled = true) { hail = it }
  }
  // Where they are not watched, the sheet says so in place of its promise, and makes no alert.
  val watched = AlertZones.gustsAndHail(place.place)
  if (watched) GustWords.summary(kmh.takeIf { gusts }, hail, label)?.let { SummaryBox(it) } else SheetHint(GustWords.OUTSIDE, VigieColors.Warning)
  if (denied) SheetHint(DENIED_NOTE, VigieColors.Warning)
  val on = (place.gusts?.on ?: true) && (place.hail?.on ?: true)
  AmberButton(
    AlertSheetWords.alertAction(exists = set, on = on),
    enabled = watched && (gusts || hail),
  ) {
    gate {
      viewModel.setGustHail(place.key, if (gusts) GustAlert(kmh) else null, if (hail) HailAlert() else null)
      onClose()
    }
  }
  if (set) {
    RemoveButton {
      viewModel.setGustHail(place.key, null, null)
      onClose()
    }
  }
  if (watched || set) SheetHint(GustWords.privacy(label))
}

/**
 * What the sheet G opens on: the place [key], and the boxes ticked first for a new alert ([gusts], [hail]): both from its line
 * of « Mes alertes », the one of the bell touched in the Détails (G2).
 */
data class GustAsk(val key: String, val gusts: Boolean = true, val hail: Boolean = true)

/**
 * The sheet G of a place, opened from its line of « Mes alertes » or from a bell of the Détails (G2). On « Ici », the button
 * saves the place instead, since Vigie never follows the phone; the questions follow on the place saved.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GustHailSheet(viewModel: HomeViewModel, ask: GustAsk, onClose: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  var key by rememberSaveable { mutableStateOf(ask.key) }
  val place = app.choices.places.firstOrNull { it.key == key }
  val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = SheetColor, contentColor = VigieColors.Text) {
    PageSize {
      Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        when {
          place == null -> Text(AlertSheetWords.placeGone(), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
          place.place.here -> {
            Text(GustWords.sheetTitle(place.place.label), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
            SheetHint(GustWords.SOURCE)
            if (AlertZones.gustsAndHail(place.place)) {
              Text(HERE_GUST_NOTE, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
              SaveHere(viewModel, place, GUST_SAVE) { k -> key = k }
            } else SheetHint(GustWords.OUTSIDE, VigieColors.Warning)
          }
          else -> {
            Text(GustWords.sheetTitle(place.place.label), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
            SheetHint(GustWords.SOURCE)
            GustHailQuestions(viewModel, place, gustsFirst = ask.gusts, hailFirst = ask.hail, onClose = onClose)
          }
        }
      }
    }
  }
}

/** G2: the bells of the gusts and of the hail of [place] in the Détails, gold when on; each opens the sheet G with its box. */
internal fun gustBells(place: FollowedPlace, open: (GustAsk) -> Unit): GustBells =
  GustBells(
    gusts = place.gusts?.on == true,
    hail = place.hail?.on == true,
    onGusts = { open(GustAsk(place.key, gusts = true, hail = false)) },
    onHail = { open(GustAsk(place.key, gusts = false, hail = true)) },
  )

/** The line of « Mes alertes » of the gusts of [f]. */
@Composable
internal fun GustAlertLine(f: FollowedPlace, rule: RuleSeen?, now: Long, offset: Int, viewModel: HomeViewModel, onOpen: () -> Unit) {
  val alert = f.gusts ?: return
  AlertRow(
    icon = R.drawable.ic_wind,
    tint = GUST_TINT,
    title = GustWords.gustTitle(f.place.label),
    rule = GustWords.gustRule(alert.thresholdKmh),
    state = GustWords.state(alert.on, rule, now, offset),
    on = alert.on,
    onSwitch = { viewModel.setGustHail(f.key, alert.copy(on = it), f.hail) },
    onOpen = onOpen,
  )
}

/** The line of « Mes alertes » of the hail of [f]. */
@Composable
internal fun HailAlertLine(f: FollowedPlace, rule: RuleSeen?, now: Long, offset: Int, viewModel: HomeViewModel, onOpen: () -> Unit) {
  val alert = f.hail ?: return
  AlertRow(
    icon = R.drawable.ic_hail,
    tint = HAIL_TINT,
    title = GustWords.hailTitle(f.place.label),
    rule = GustWords.HAIL_RULE,
    state = GustWords.state(alert.on, rule, now, offset),
    on = alert.on,
    onSwitch = { viewModel.setGustHail(f.key, f.gusts, alert.copy(on = it)) },
    onOpen = onOpen,
  )
}

internal val HERE_GUST_NOTE: String
  get() = GustSheetWords.hereNote()

/** The words of « Enregistrer ce lieu » for the gusts and the hail. */
internal val GUST_SAVE: SaveWords
  get() = GustSheetWords.save()

package fr.auxfilsdesidees.vigie.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RainAlert
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.notify.Bells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.TimeZone

// The rain alerts of the app (lot 3 of the plan of the alerts, sketches chosen by the author on 30/11/2026): the bell of the
// head of the card opens « Mes alertes » (B1), « + Nouvelle alerte » asks three questions in one sheet (C1), and the rain of
// a place has its own button, on the rain tile of the Accueil (D1) and under the rain of the Détails (D2), which opens the
// sheet of that place (D). The slots of the spots and the fresh snow of the ski areas (lot 4), the gusts and the hail of a
// place (lot 6, GustAlerts.kt) and its aurora (AuroraAlerts.kt) take the same sheet and the same page; the rain stopping is
// still greyed, « bientôt ».

/** What the sheet is for: a new alert, any saved place ([New]), or the place [key] ([Of]). */
sealed interface RainAsk {
  data object New : RainAsk

  data class Of(val key: String) : RainAsk
}

internal val SheetColor get() = VigieColors.Sheet
private val DROP = R.drawable.ic_umbrella

/** What the bell of the head says to a screen reader: « Mes alertes, 2 allumées », « My alerts, 2 on ». */
internal fun bellLabel(on: Int): String =
  if (Lang.en) (if (on > 0) "My alerts, $on on" else "My alerts")
  else if (on > 0) "Mes alertes, $on allumée${if (on > 1) "s" else ""}" else "Mes alertes"

/**
 * The bell of the head of the card, beside the map and the gear: « Mes alertes », with the number of alerts on. The badge
 * sits beside the round button, not inside it: the button's circle clips what it holds, and cut the badge in half.
 */
@Composable
internal fun HeadBell(on: Int, onClick: () -> Unit) {
  val label = bellLabel(on)
  Box(Modifier.size(30.dp)) {
    Box(
      Modifier.matchParentSize().clip(CircleShape).background(VigieColors.Ink.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick).semantics {
        contentDescription = label
      },
      contentAlignment = Alignment.Center,
    ) {
      Icon(painterResource(R.drawable.ic_bell), contentDescription = null, tint = VigieColors.Text, modifier = Modifier.size(18.dp))
    }
    if (on > 0) {
      Box(
        Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(15.dp).background(VigieColors.Accent, CircleShape),
        contentAlignment = Alignment.Center,
      ) {
        Text("$on", color = VigieColors.OnPill, fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1)
      }
    }
  }
}

/** D1: the pill of the rain tile, « Me prévenir », or « Prévenu · 15 min » once the alert is on ([lead]). */
@Composable
internal fun RainPill(lead: Int?, onClick: () -> Unit) {
  val shape = RoundedCornerShape(50)
  val on = lead != null
  Box(Modifier.heightIn(min = 36.dp).clip(shape).clickable(role = Role.Button, onClick = onClick), contentAlignment = Alignment.CenterStart) {
    Row(
      Modifier.then(if (on) Modifier.border(1.5.dp, VigieColors.Accent, shape) else Modifier.background(VigieColors.Accent, shape))
        .padding(start = 8.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      val ink = if (on) VigieColors.Accent else VigieColors.OnPill
      Icon(painterResource(R.drawable.ic_bell), contentDescription = null, tint = ink, modifier = Modifier.size(14.dp))
      Spacer(Modifier.width(5.dp))
      Text(if (lead != null) RainWords.told(lead) else Lang.pick("Me prévenir", "Alert me"), color = ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
  }
}

/** D2: the full-width button under the rain of the Détails. */
@Composable
internal fun RainButton(lead: Int?, onClick: () -> Unit) {
  AlertButton(if (lead != null) RainWords.toldLong(lead) else "Me prévenir avant la pluie", on = lead != null, onClick = onClick)
}

/** The button of an alert, full width: amber with its bell to make it, outlined in amber once [on]. */
@Composable
internal fun AlertButton(label: String, on: Boolean, onClick: () -> Unit) {
  val shape = RoundedCornerShape(14.dp)
  Row(
    Modifier.fillMaxWidth()
      .heightIn(min = 48.dp)
      .clip(shape)
      .then(if (on) Modifier.border(1.5.dp, VigieColors.Accent, shape) else Modifier.background(VigieColors.Accent, shape))
      .clickable(role = Role.Button, onClick = onClick)
      .padding(horizontal = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.Center,
  ) {
    val ink = if (on) VigieColors.Accent else VigieColors.OnPill
    Icon(painterResource(R.drawable.ic_bell), contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(8.dp))
    Text(label, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

/** A choice of the sheets: amber when chosen, greyed (« bientôt ») when not offered yet. */
@Composable
internal fun Chip(label: String, chosen: Boolean, enabled: Boolean = true, soon: Boolean = false, onClick: () -> Unit = {}) {
  val shape = RoundedCornerShape(50)
  val border = if (chosen) VigieColors.Accent else VigieColors.Ink.copy(alpha = if (enabled) 0.28f else 0.14f)
  Box(
    Modifier.heightIn(min = 40.dp).clip(shape).clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      Modifier.background(if (chosen) VigieColors.Accent.copy(alpha = 0.18f) else Color.Transparent, shape)
        .border(1.5.dp, border, shape)
        .padding(horizontal = 12.dp, vertical = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        label,
        color = if (chosen) VigieColors.Accent else if (enabled) VigieColors.Text else VigieColors.Text3.copy(alpha = 0.7f),
        fontSize = 14.sp,
        fontWeight = if (chosen) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
      )
      if (soon) {
        Spacer(Modifier.width(4.dp))
        Text("bientôt", color = VigieColors.Text3.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1)
      }
    }
  }
}

/** The big amber button of the sheets. */
@Composable
internal fun AmberButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
  val shape = RoundedCornerShape(14.dp)
  Box(
    Modifier.fillMaxWidth()
      .heightIn(min = 50.dp)
      .clip(shape)
      .background(if (enabled) VigieColors.Accent else VigieColors.Accent.copy(alpha = 0.35f), shape)
      .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = VigieColors.OnPill, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
  }
}

@Composable
internal fun SummaryBox(text: String) {
  val shape = RoundedCornerShape(12.dp)
  Text(
    text,
    color = VigieColors.Text,
    style = MaterialTheme.typography.bodyMedium,
    modifier = Modifier.fillMaxWidth().background(VigieColors.Ink.copy(alpha = 0.05f), shape).border(1.dp, VigieColors.Ink.copy(alpha = 0.18f), shape).padding(12.dp),
  )
}

@Composable
internal fun Question(text: String) {
  Text(text, color = VigieColors.Text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
}

/** The lead times, 15 minutes by default. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Leads(lead: Int, onLead: (Int) -> Unit) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    RainAlert.LEADS.forEach { m -> Chip("$m min", chosen = m == lead) { onLead(m) } }
  }
}

/**
 * The sheet of a rain alert. [RainAsk.New]: the questions of C1 (what, where, then how long before for the rain), the rain
 * chosen first, a slot and the fresh snow offered ([NewSlot], [NewSnow]: [areas] are the ski areas kept), the other kinds
 * greyed, the saved places and « Ici » greyed. [RainAsk.Of]: the place is chosen, one question (D); on « Ici », the button
 * saves the place instead, since Vigie never follows the phone. Android's permission is asked before an alert is made, as for
 * a bell.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun RainAlertSheet(viewModel: HomeViewModel, ask: RainAsk, areas: List<SkiArea> = emptyList(), onClose: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val choices = app.choices
  val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var asked by remember { mutableStateOf(ask) }
  val saved = choices.places.filter { !it.place.here }
  val here = choices.herePlace
  // The place of the sheet: the one asked, else for a new alert the place shown when it is saved, else the first saved one.
  var key by rememberSaveable {
    mutableStateOf(
      when (val a = ask) {
        is RainAsk.Of -> a.key
        RainAsk.New -> (choices.currentPlace?.takeIf { !it.place.here } ?: saved.firstOrNull())?.key
      }
    )
  }
  val place = choices.places.firstOrNull { it.key == key }
  var lead by rememberSaveable(key) { mutableIntStateOf(place?.rain?.leadMinutes ?: RainAlert.DEFAULT_LEAD) }
  var denied by remember { mutableStateOf(false) }
  var what by rememberSaveable { mutableStateOf(RAIN) }
  val askPermission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      denied = !ok
      val k = key
      if (ok && k != null) {
        viewModel.setRain(k, RainAlert(lead))
        onClose()
      }
    }

  fun make() {
    val k = key ?: return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(context)) {
      askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      viewModel.setRain(k, RainAlert(lead))
      onClose()
    }
  }

  ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = SheetColor, contentColor = VigieColors.Text) {
    Column(
      Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when {
        asked == RainAsk.New -> {
          Text("Nouvelle alerte", color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
          Question("1. Quoi ?")
          FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Chip("Pluie qui arrive", chosen = what == RAIN) { what = RAIN }
            Chip("Pluie qui s'arrête", chosen = false, enabled = false, soon = true)
            Chip("Créneau d'activité", chosen = what == SLOT) { what = SLOT }
            Chip("Neige fraîche", chosen = what == SNOW) { what = SNOW }
            Chip("Rafales", chosen = what == GUSTS) { what = GUSTS }
            Chip("Grêle", chosen = what == HAIL) { what = HAIL }
            Chip("Aurores", chosen = what == AURORA) { what = AURORA }
          }
          when (what) {
            SLOT -> NewSlot(viewModel, onClose)
            SNOW -> NewSnow(viewModel, areas, onClose)
            GUSTS,
            HAIL -> {
              Question("2. Où ?")
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                saved.forEach { f -> Chip(f.place.label, chosen = f.key == key) { key = f.key } }
                if (here != null) Chip(Place.HERE, chosen = false, enabled = false)
              }
              if (here != null) SheetHint(HERE_GUST_NOTE)
              if (saved.isEmpty()) SaveHere(viewModel, here, GUST_SAVE) { k -> key = k }
              if (place != null && !place.place.here) {
                SheetHint(GustWords.OFFICIAL)
                GustHailQuestions(viewModel, place, gustsFirst = what == GUSTS, hailFirst = what == HAIL, onClose = onClose)
              }
            }
            AURORA -> {
              Question("2. Où ?")
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                saved.forEach { f -> Chip(f.place.label, chosen = f.key == key) { key = f.key } }
                if (here != null) Chip(Place.HERE, chosen = false, enabled = false)
              }
              if (here != null) SheetHint(HERE_AURORA_NOTE)
              if (saved.isEmpty()) SaveHere(viewModel, here, AURORA_SAVE) { k -> key = k }
              if (place != null && !place.place.here) {
                SheetHint(AuroraWords.OFFICIAL)
                AuroraQuestions(viewModel, place, numbered = true, onClose = onClose)
              }
            }
            else -> {
              Question("2. Où ?")
              FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                saved.forEach { f -> Chip(f.place.label, chosen = f.key == key) { key = f.key } }
                if (here != null) Chip(Place.HERE, chosen = false, enabled = false)
              }
              if (here != null) SheetHint(HERE_NOTE)
              if (saved.isEmpty()) SaveHere(viewModel, here) { k -> key = k }
              Question("3. Combien de temps avant ?")
              Leads(lead) { lead = it }
              if (place != null && !place.place.here) SummaryBox(RainWords.summary(lead, place.place.label))
              if (denied) SheetHint(DENIED, VigieColors.Warning)
              AmberButton("Créer l'alerte", enabled = place != null && !place.place.here) { make() }
              if (place != null && !place.place.here) SheetHint(RainWords.privacy(place.place.label))
            }
          }
        }
        place == null -> {
          Text("Ce lieu n'est plus suivi.", color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
        }
        place.place.here -> {
          Text("Pluie à ${place.place.label}", color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
          SheetHint(OFFICIAL)
          Text(HERE_NOTE, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
          SaveHere(viewModel, place) { k ->
            key = k
            asked = RainAsk.Of(k)
          }
        }
        else -> {
          Text("Pluie à ${place.place.label}", color = VigieColors.Text, style = MaterialTheme.typography.titleLarge)
          SheetHint(OFFICIAL)
          Question("Me prévenir combien de temps avant ?")
          Leads(lead) { lead = it }
          SummaryBox(RainWords.RULES)
          if (denied) SheetHint(DENIED, VigieColors.Warning)
          val set = place.rain
          AmberButton(if (set == null) "Me prévenir" else if (set.on) "Garder ce réglage" else "Rallumer l'alerte") { make() }
          if (set != null) {
            Box(
              Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) {
                viewModel.setRain(place.key, null)
                onClose()
              },
              contentAlignment = Alignment.Center,
            ) {
              Text("Supprimer l'alerte", color = VigieColors.Poor, style = MaterialTheme.typography.titleSmall)
            }
          }
          SheetHint(RainWords.privacy(place.place.label))
        }
      }
    }
  }
}

/** The words of [SaveHere]: its button, and what the place saved is for (« de la pluie »). */
internal class SaveWords(val button: String, val of: String)

private val RAIN_SAVE = SaveWords("Enregistrer ce lieu pour être prévenu de la pluie", "de la pluie")

/** « Enregistrer ce lieu pour être prévenu de la pluie »: « Ici » saved under its town's name; without a town yet, a hint. */
@Composable
internal fun SaveHere(viewModel: HomeViewModel, here: FollowedPlace?, words: SaveWords = RAIN_SAVE, onSaved: (String) -> Unit) {
  if (here == null) {
    SheetHint("Ajoutez un lieu dans « Mes lieux et mes spots » pour être prévenu ${words.of}.")
    return
  }
  if (here.place.name.isBlank()) {
    SheetHint("« Ici » n'a pas encore de nom de ville. Ajoutez le lieu dans « Mes lieux et mes spots » pour être prévenu ${words.of}.")
    return
  }
  AmberButton(words.button) { viewModel.saveHere()?.let(onSaved) }
  SheetHint("${here.place.name} rejoint vos lieux, à son point d'aujourd'hui : il ne suit plus le téléphone.")
}

@Composable
internal fun SheetHint(text: String, color: Color = VigieColors.Text3) {
  Text(text, color = color, style = MaterialTheme.typography.bodySmall)
}

private const val RAIN = "rain"
private const val SLOT = "slot"
private const val SNOW = "snow"
private const val GUSTS = "gusts"
private const val HAIL = "hail"
private const val AURORA = "aurora"
private const val HERE_NOTE = "« Ici » suit le téléphone : Vigie ne le suit pas pour la pluie. Enregistrez le lieu pour être prévenu."
private const val OFFICIAL = "Une alerte calculée par Vigie, pas une vigilance officielle."
private const val DENIED = "Android n'autorise pas les notifications de Vigie : l'alerte n'est pas créée."

/**
 * « Mes alertes » (B1): every alert (the rain, the gusts, the hail or the aurora of a place, a slot at a spot, the snow of an area) with
 * its state as the server sees it and a switch, « + Nouvelle alerte », and what they told in 30 days. A line touched opens the
 * sheet of its place, spot or area (its settings, « Supprimer l'alerte »). The states are read from the server when the page opens; [nearby]
 * gives the ski areas kept, for a new alert of snow.
 */
@Composable
internal fun AlertsScreen(viewModel: HomeViewModel, nearby: NearbyViewModel? = null, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val bells by viewModel.bells.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { viewModel.openAlerts() }
  var sheet by remember { mutableStateOf<RainAsk?>(null) }
  var spotSheet by remember { mutableStateOf<SpotAsk?>(null) }
  var gustSheet by remember { mutableStateOf<GustAsk?>(null) }
  var auroraSheet by remember { mutableStateOf<String?>(null) }
  val reads = nearby?.reads?.collectAsStateWithLifecycle()?.value.orEmpty()
  val kept = nearby?.kept?.collectAsStateWithLifecycle()?.value.orEmpty()
  val alerted = app.choices.alerted
  val slots = app.choices.slots
  val snows = app.choices.snows
  val now = System.currentTimeMillis() / 1000
  val offset = TimeZone.getDefault().getOffset(now * 1000) / 1000

  SkyPage {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), "Retour", tint = VigieColors.Text) }
      Text("Mes alertes", color = VigieColors.Text, style = MaterialTheme.typography.headlineSmall)
    }
    bells.rainError?.let { Text(it, color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium) }
    Glass {
      if (!app.choices.anyAlert) {
        Text("Aucune alerte pour l'instant.", color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
        Text(
          "Une alerte vous prévient avant la pluie, des fortes rafales, de la grêle ou des aurores à un lieu enregistré, d'un bon " +
            "créneau à un spot, ou de la neige fraîche sur un domaine. Touchez « Me prévenir » sur la pluie d'un lieu, ou « Nouvelle " +
            "alerte ».",
          color = VigieColors.Text2,
          style = MaterialTheme.typography.bodyMedium,
        )
      }
      alerted.forEach { f -> AlertLine(f, Bells.ruleOf(bells.alerts, f), now, offset, viewModel) { sheet = RainAsk.Of(f.key) } }
      app.choices.gusted.forEach { f ->
        GustAlertLine(f, Bells.ruleOf(bells.alerts, f, Bells.GUSTS_SOON), now, offset, viewModel) { gustSheet = GustAsk(f.key) }
      }
      app.choices.hailed.forEach { f ->
        HailAlertLine(f, Bells.ruleOf(bells.alerts, f, Bells.HAIL_SOON), now, offset, viewModel) { gustSheet = GustAsk(f.key) }
      }
      app.choices.auroras.forEach { f ->
        AuroraAlertLine(f, Bells.ruleOf(bells.alerts, f, Bells.AURORA_VISIBLE), now, offset, viewModel) { auroraSheet = f.key }
      }
      slots.forEach { a ->
        SlotAlertLine(a, Bells.ruleOf(bells.alerts, a), now, offset, viewModel) { spotSheet = SpotAsk.Slot(a.target, a.activity) }
      }
      snows.forEach { a -> SnowAlertLine(a, Bells.ruleOf(bells.alerts, a), now, offset, viewModel) { spotSheet = SpotAsk.Snow(a.target, a.topM) } }
    }
    AmberButton("+ Nouvelle alerte") { sheet = RainAsk.New }
    val history = bells.alerts?.history.orEmpty().filter { it.kind in TOLD_KINDS }
    if (history.isNotEmpty()) {
      Text("CE QU'ELLES ONT DIT · 30 JOURS", color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 6.dp))
      Glass {
        history.forEach { e ->
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Text(RainWords.toldWhen(e.toldUtc, now, offset), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall, modifier = Modifier.widthIn(min = 92.dp))
            Spacer(Modifier.width(8.dp))
            Text(
              "${e.place} · ${
                when (e.kind) {
                  Bells.RAIN_SOON -> RainWords.toldWhat(e, offset)
                  Bells.GUSTS_SOON,
                  Bells.HAIL_SOON -> GustWords.toldWhat(e, offset)
                  Bells.AURORA_VISIBLE -> AuroraWords.toldWhat(e, offset)
                  else -> SpotWords.toldWhat(e, offset)
                }
              }",
              color = VigieColors.Text,
              style = MaterialTheme.typography.bodySmall,
              modifier = Modifier.weight(1f),
            )
          }
        }
      }
    }
    Credits(
      "Alertes calculées par Vigie d'après la prévision immédiate de Météo-France (PIAF, France métropolitaine et Corse) et son " +
        "radar prolongé par Vigie (Martinique, Guadeloupe) pour la pluie, le modèle AROME-PI de Météo-France pour les rafales et " +
        "la grêle, les prévisions d'Open-Meteo et de Copernicus Marine pour les créneaux, les modèles de Météo-France (AROME, " +
        "ARPEGE) ou d'Open-Meteo pour la neige, l'estimation de Vigie d'après le Kp prévu par la NOAA (SWPC) pour les aurores. " +
        "Une prévision, pas une " +
        "vigilance officielle ni un conseil de sécurité : elles ne remplacent pas les vigilances."
    )
  }
  sheet?.let { RainAlertSheet(viewModel, it, keptAreas(reads, kept)) { sheet = null } }
  spotSheet?.let { SpotAlertSheet(viewModel, it) { spotSheet = null } }
  gustSheet?.let { GustHailSheet(viewModel, it) { gustSheet = null } }
  auroraSheet?.let { AuroraSheet(viewModel, it) { auroraSheet = null } }
}

/** The kinds « Ce qu'elles ont dit » shows. */
private val TOLD_KINDS =
  setOf(Bells.RAIN_SOON, Bells.GUSTS_SOON, Bells.HAIL_SOON, Bells.AURORA_VISIBLE, Bells.ACTIVITY_SLOT, Bells.FRESH_SNOW)

@Composable
private fun AlertLine(f: FollowedPlace, rule: fr.auxfilsdesidees.vigie.notify.RuleSeen?, now: Long, offset: Int, viewModel: HomeViewModel, onOpen: () -> Unit) {
  val alert = f.rain ?: return
  val state = RainWords.state(alert, rule, now, offset)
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
    Box(Modifier.size(32.dp).background(VigieColors.Rain.copy(alpha = 0.18f), CircleShape), contentAlignment = Alignment.Center) {
      Icon(painterResource(DROP), contentDescription = null, tint = VigieColors.Rain, modifier = Modifier.size(18.dp))
    }
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(RainWords.title(f.place.label), color = VigieColors.Text, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
      Text(RainWords.lead(alert.leadMinutes), color = VigieColors.Text2, style = MaterialTheme.typography.bodySmall)
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).background(dot, CircleShape))
        Spacer(Modifier.width(6.dp))
        Text(state.text, color = VigieColors.Text2, style = MaterialTheme.typography.bodySmall)
      }
    }
    Switch(
      checked = alert.on,
      onCheckedChange = { viewModel.setRain(f.key, alert.copy(on = it)) },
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

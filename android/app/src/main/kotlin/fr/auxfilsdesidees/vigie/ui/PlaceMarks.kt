package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.PlaceIcon
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs

/*
 * The places kept from the map and their pictures (as the Home Assistant card's places, ADR 0081 of the API): the six
 * pictures, the form that names a place and picks its picture, and the menu of the places in the head of the card.
 */

/** The picture of a followed place: its own, else the pin; the place « Ici » has the phone's position. */
@DrawableRes
internal fun placeIcon(f: FollowedPlace?): Int =
  when {
    f == null -> R.drawable.ic_location
    f.place.here -> R.drawable.ic_locate
    else -> iconRes(f.icon ?: PlaceIcon.Pin)
  }

@DrawableRes
internal fun iconRes(icon: PlaceIcon): Int =
  when (icon) {
    PlaceIcon.Pin -> R.drawable.ic_location
    PlaceIcon.Home -> R.drawable.ic_home
    PlaceIcon.Fish -> R.drawable.ic_fish
    PlaceIcon.Mountain -> R.drawable.ic_mountain
    PlaceIcon.Waves -> R.drawable.ic_waves
    PlaceIcon.Star -> R.drawable.ic_star_outline
  }

@StringRes
private fun iconName(icon: PlaceIcon): Int =
  when (icon) {
    PlaceIcon.Pin -> R.string.icon_pin
    PlaceIcon.Home -> R.string.icon_home
    PlaceIcon.Fish -> R.string.icon_fish
    PlaceIcon.Mountain -> R.string.icon_mountain
    PlaceIcon.Waves -> R.string.icon_waves
    PlaceIcon.Star -> R.string.icon_star
  }

/** The colour of a place's picture: the phone's blue for « Ici », the accent for the others. */
internal fun placeTint(f: FollowedPlace?): Color = if (f?.place?.here == true) VigieColors.Wind else VigieColors.Accent

/**
 * What the list of the places says under a name: « ma maison », « ma position », « gardé le 13/12 depuis la carte » or
 * « lieu suivi », then its region when it has one.
 */
@Composable
internal fun placeSub(f: FollowedPlace, inList: Boolean = false): String {
  val kind =
    when {
      f.home -> stringResource(R.string.place_sub_home)
      f.place.here -> stringResource(R.string.place_sub_here)
      f.keptUtc != null -> stringResource(R.string.place_sub_kept, dayMonth(f.keptUtc))
      inList -> null
      else -> stringResource(R.string.place_sub_followed)
    }
  return listOfNotNull(kind, Words.where(f.place.region)?.takeIf { it.isNotBlank() }).joinToString(" · ")
}

/** « 13 déc. », « 13 Dec » in English ([Words.dayMonth]): the day a place was kept, at the phone's hour. */
internal fun dayMonth(utc: Long, zone: ZoneId = ZoneId.systemDefault()): String {
  val d = Instant.ofEpochSecond(utc).atZone(zone)
  return Words.dayMonth(d.dayOfMonth, d.monthValue)
}

/** « 43,527° N · 1,523° O »: a point, at the phone's decimal mark, as the card writes it. */
@Composable
internal fun coordsText(lat: Double, lon: Double): String {
  val north = stringResource(R.string.coord_north)
  val south = stringResource(R.string.coord_south)
  val east = stringResource(R.string.coord_east)
  val west = stringResource(R.string.coord_west)
  fun one(v: Double, pos: String, neg: String) = "%.3f°".format(Locale.getDefault(), abs(v)) + '\u00A0' + (if (v >= 0) pos else neg)
  return "${one(lat, north, south)} · ${one(lon, east, west)}"
}

/**
 * The name and the picture of a place (« Garder ce lieu » on the map, « Nom et icône » in « Lieux »): its name, up to
 * [Choices.NAME_MAX] characters, a few ideas, the six pictures and a word on the house, then « Annuler » and [keep]. The
 * name cannot be blank. [writes]: the keyboard opens at once for its name;
 * [picture]: the line of what is over its Accueil, which the keyboard would hide.
 */
@Composable
internal fun NamingForm(
  name: String,
  onName: (String) -> Unit,
  icon: PlaceIcon,
  onIcon: (PlaceIcon) -> Unit,
  keep: String,
  onCancel: () -> Unit,
  onKeep: () -> Unit,
  writes: Boolean = true,
  picture: (@Composable () -> Unit)? = null,
) {
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { if (writes) runCatching { focus.requestFocus() } }
  val ready = name.isNotBlank()
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      Text(stringResource(R.string.place_name_label), color = VigieColors.Text2, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
      Text(stringResource(R.string.place_name_count, name.length, Choices.NAME_MAX), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
    }
    OutlinedTextField(
      value = name,
      onValueChange = { onName(it.take(Choices.NAME_MAX)) },
      modifier = Modifier.fillMaxWidth().focusRequester(focus),
      singleLine = true,
      placeholder = { Text(stringResource(R.string.place_name_hint), color = VigieColors.Text3) },
      keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
      keyboardActions = KeyboardActions(onDone = { if (ready) onKeep() }),
      shape = RoundedCornerShape(12.dp),
      colors =
        OutlinedTextFieldDefaults.colors(
          focusedTextColor = VigieColors.Text,
          unfocusedTextColor = VigieColors.Text,
          focusedBorderColor = VigieColors.Accent,
          unfocusedBorderColor = VigieColors.Rule,
          cursorColor = VigieColors.Accent,
          focusedContainerColor = VigieColors.Ink.copy(alpha = 0.06f),
          unfocusedContainerColor = VigieColors.Ink.copy(alpha = 0.06f),
        ),
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      stringArrayResource(R.array.place_name_ideas).forEachIndexed { i, idea ->
        val pill = RoundedCornerShape(50)
        Text(
          idea,
          color = VigieColors.Text2,
          fontSize = 14.sp,
          modifier =
            Modifier.clip(pill)
              .border(1.dp, VigieColors.Rule, pill)
              .clickable(role = Role.Button) {
                onName(idea)
                // « Maison », the first one, is the house too: its name alone did not make the place « ma maison ».
                if (i == 0) onIcon(PlaceIcon.Home)
              }
              .padding(horizontal = 12.dp, vertical = 6.dp),
        )
      }
    }
    Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      PlaceIcon.entries.forEach { choice ->
        val on = choice == icon
        val box = RoundedCornerShape(12.dp)
        Column(
          Modifier.weight(1f)
            .heightIn(min = 44.dp)
            .clip(box)
            .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.06f), box)
            .border(1.dp, if (on) chosenEdge else VigieColors.Rule, box)
            .selectable(selected = on, role = Role.RadioButton) { onIcon(choice) }
            .padding(vertical = 10.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Icon(painterResource(iconRes(choice)), stringResource(iconName(choice)), tint = if (on) chosenWords else VigieColors.Text2, modifier = Modifier.size(22.dp))
        }
      }
    }
    Row(verticalAlignment = Alignment.Top) {
      Icon(painterResource(R.drawable.ic_home), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.padding(top = 2.dp).size(16.dp))
      Spacer(Modifier.width(8.dp))
      Text(stringResource(R.string.place_home_note), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    }
    picture?.invoke()
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      val shape = RoundedCornerShape(12.dp)
      Text(
        stringResource(R.string.map_undo),
        color = VigieColors.Text,
        fontWeight = FontWeight.Bold,
        modifier =
          Modifier.weight(1f)
            .clip(shape)
            .border(1.dp, VigieColors.Rule, shape)
            .clickable(role = Role.Button, onClick = onCancel)
            .padding(vertical = 13.dp),
        textAlign = TextAlign.Center,
      )
      Row(
        Modifier.weight(1f)
          .clip(shape)
          .background(if (ready) VigieColors.Accent else VigieColors.Accent.copy(alpha = 0.35f), shape)
          .clickable(enabled = ready, role = Role.Button, onClick = onKeep)
          .padding(vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(painterResource(R.drawable.ic_star_outline), contentDescription = null, tint = VigieColors.OnPill, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(keep, color = VigieColors.OnPill, fontWeight = FontWeight.Bold)
      }
    }
  }
}

/**
 * « Nom, icône et image » of a followed place, from « Lieux »: the same form, in a window; [onSave] with what was chosen. « Changer » keeps it too, then goes on
 * to the picture ([onPicture]). [found]: the landscape the app finds for the place.
 */
@Composable
internal fun PlaceNameDialog(f: FollowedPlace, found: String?, onSave: (String, PlaceIcon) -> Unit, onPicture: () -> Unit, onClose: () -> Unit) {
  var name by rememberSaveable(f.key) { mutableStateOf(f.place.name) }
  var icon by rememberSaveable(f.key) { mutableStateOf((f.icon ?: PlaceIcon.Pin).key) }
  Dialog(onDismissRequest = onClose) {
    PageSize {
      val shape = RoundedCornerShape(22.dp)
      Column(
        Modifier.fillMaxWidth().background(VigieColors.Bar.copy(alpha = 1f), shape).border(1.5.dp, VigieColors.GlassBorder, shape).clip(shape).verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        // An old Android gives the focus of a new window to the first that takes it: the title, not the name and its keyboard.
        Text(stringResource(R.string.place_edit_title), color = VigieColors.Text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.focusable())
        NamingForm(
          name,
          { name = it },
          PlaceIcon.of(icon) ?: PlaceIcon.Pin,
          { icon = it.key },
          stringResource(R.string.place_save),
          onCancel = onClose,
          onKeep = {
            onSave(name, PlaceIcon.of(icon) ?: PlaceIcon.Pin)
            onClose()
          },
          writes = false,
          picture = {
            PictureLine(f.picture, found, stringResource(R.string.picture_change)) {
              onSave(name, PlaceIcon.of(icon) ?: PlaceIcon.Pin)
              onClose()
              onPicture()
            }
          },
        )
      }
    }
  }
}

/**
 * The menu of the places, under the name in the head of the card: each followed place with its picture, what it is and its
 * weather now (« ma maison » first), the one shown outlined; then « Ajouter un lieu », « Poser un lieu sur la carte » and « Gérer mes lieux ».
 */
@Composable
internal fun PlacesMenuItems(app: AppState, shownKey: String?, onPick: (Int) -> Unit, onAdd: () -> Unit, onMap: () -> Unit, onManage: () -> Unit) {
  Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    app.choices.places.forEachIndexed { i, f ->
      val on = f.key == shownKey
      val shape = RoundedCornerShape(12.dp)
      Row(
        Modifier.fillMaxWidth()
          .clip(shape)
          .then(if (on) Modifier.background(VigieColors.Ink.copy(alpha = 0.06f), shape).border(1.5.dp, chosenEdge, shape) else Modifier)
          .selectable(selected = on, role = Role.RadioButton) { onPick(i) }
          .heightIn(min = 56.dp)
          .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(painterResource(placeIcon(f)), contentDescription = null, tint = placeTint(f), modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
          Text(f.place.label, color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(placeSub(f), color = VigieColors.Text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        (app.stateOf(f) as? HomeState.Ready)?.snapshot?.point?.let { p ->
          Spacer(Modifier.width(8.dp))
          WeatherIcon(p.weatherCode, p.hours.firstOrNull()?.isDay != false, 22.dp)
          Spacer(Modifier.width(6.dp))
          Text(Words.degrees(p.tempC), color = VigieColors.temperature(p.tempC), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
      }
    }
    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = VigieColors.GlassBorder)
    MenuAction(R.drawable.ic_add, stringResource(R.string.place_add), onAdd)
    MenuAction(R.drawable.ic_location, stringResource(R.string.places_put), onMap)
    MenuAction(R.drawable.ic_settings, stringResource(R.string.places_manage), onManage)
  }
}

@Composable
private fun MenuAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 46.dp).padding(horizontal = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(icon), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(10.dp))
    Text(label, color = VigieColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
  }
}

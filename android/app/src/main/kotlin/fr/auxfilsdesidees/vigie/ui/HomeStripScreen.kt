package fr.auxfilsdesidees.vigie.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.HomeLayout
import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.SkyRain
import fr.auxfilsdesidees.vigie.data.SkyWind
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.data.moved
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * « Heures » or « Jours » ([days]), from « Accueil »: how that strip is drawn and how much of it, and with the drawn sky its rain, its wind and its
 * motion, one for both strips. The settings of the Home Assistant card (vigie-api #275), the same for every place, the Accueil drawn small over them.
 */
@Composable
internal fun StripScreen(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, days: Boolean, onBack: () -> Unit) {
  val store = HomeLookStore.of(LocalContext.current)
  val look by store.look.collectAsStateWithLifecycle()
  SettingsPage(if (days) R.string.look_block_days else R.string.look_block_hours, onBack) {
    Pinned({ LookPreview(viewModel, sea, nearby, it) }) {
      val style = if (days) look.days else look.hours
      BlockTitle(stringResource(R.string.look_drawing))
      StyleChoice(style) { store.set(if (days) look.copy(days = it) else look.copy(hours = it)) }
      BlockTitle(stringResource(R.string.look_how_many))
      if (days) Pills(HomeLook.DAYS, look.daysShown, { stringResource(R.string.look_days_shown, it) }) { store.set(look.copy(daysShown = it)) }
      else Pills(HomeLook.HOURS, look.hoursShown, { stringResource(R.string.look_hours_shown, it) }) { store.set(look.copy(hoursShown = it)) }

      if (style == StripStyle.Sky) {
        BlockTitle(stringResource(R.string.look_sky_title))
        Glass {
          OptionGroup(R.string.look_sky_rain, SkyRain.entries, look.skyRain, ::rainLabel) { store.set(look.copy(skyRain = it)) }
          OptionGroup(R.string.look_sky_wind, SkyWind.entries, look.skyWind, ::windLabel) { store.set(look.copy(skyWind = it)) }
          SwitchRow(stringResource(R.string.look_sky_animation), look.skyAnimation, hint = stringResource(R.string.look_sky_animation_hint)) { store.set(look.copy(skyAnimation = it)) }
        }
        SettingHint(R.string.look_sky_both)
      }
      SettingHint(R.string.look_styles_hint)
    }
  }
}

/**
 * The lines of the block « Jour et heures », from « Accueil », in their order: a handle to move one, a cross to take it off, and the drawer of
 * all of them. The last one stays.
 */
@Composable
internal fun LinesScreen(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, onSpots: () -> Unit, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val store = HomeLookStore.of(LocalContext.current)
  val place = app.choices.currentPlace
  val look = lookAt(place)
  val set = { l: HomeLayout -> store.arrange(place?.key, l) }
  var adding by rememberSaveable { mutableStateOf(false) }
  SettingsPage(R.string.look_block_day_hours, onBack) {
    Pinned({ LookPreview(viewModel, sea, nearby, it) }) {
      OrderTitle(R.string.lines_title)
      LineList {
        OrderedRows(look.lines, { it.key }, { stringResource(lineName(it)) }, { from, to -> set(look.copy(lines = moved(look.lines, from, to)).layout) }) { _, l ->
          val name = stringResource(lineName(l))
          BlockRow(name, stringResource(R.string.home_remove, name), onRemove = if (look.lines.size > 1) ({ set(look.show(l, false).layout) }) else null)
        }
      }
      AccentAction(R.drawable.ic_add, stringResource(R.string.lines_add)) { adding = true }
    }
  }
  if (!adding) return
  AddSheet(stringResource(R.string.lines_add), onClose = { adding = false }) {
    PieceGrid(HourLine.entries, { it in look.lines }, { look.lines.singleOrNull() == it }, { stringResource(lineName(it)) }) { l, on -> set(look.show(l, on).layout) }
    if (place != null && place.spots.isEmpty()) {
      Text(stringResource(R.string.lines_no_beach), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
      AccentAction(R.drawable.ic_waves, stringResource(R.string.home_choose_beach)) {
        adding = false
        onSpots()
      }
    }
  }
}

/** The name of a line in a list, where no height follows « Gel dès »: that of the block of the 0 °C. */
private fun lineName(l: HourLine): Int = if (l == HourLine.Freezing) R.string.look_block_freezing else lineLabel(l)

@StringRes
internal fun styleLabel(s: StripStyle): Int =
  when (s) {
    StripStyle.Clouds -> R.string.look_clouds
    StripStyle.Classic -> R.string.look_classic
    StripStyle.Sky -> R.string.look_sky
  }

@StringRes
private fun rainLabel(r: SkyRain): Int =
  when (r) {
    SkyRain.Veil -> R.string.look_rain_veil
    SkyRain.Ribbon -> R.string.look_rain_ribbon
    SkyRain.Columns -> R.string.look_rain_columns
  }

@StringRes
private fun windLabel(w: SkyWind): Int =
  when (w) {
    SkyWind.Band -> R.string.look_wind_band
    SkyWind.Pills -> R.string.look_wind_pills
    SkyWind.Line -> R.string.look_wind_line
  }

/** One choice among [options] under its [title]: a row each, its name and a dot, the one chosen in green. */
@Composable
internal fun <T> OptionGroup(@StringRes title: Int, options: List<T>, chosen: T, label: (T) -> Int, onChoose: (T) -> Unit) {
  Text(stringResource(title), color = VigieColors.Text2, style = MaterialTheme.typography.labelLarge)
  Column {
    options.forEach { o ->
      val on = o == chosen
      Row(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .selectable(selected = on, role = Role.RadioButton) { onChoose(o) }
          .heightIn(min = 44.dp)
          .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Canvas(Modifier.padding(start = 2.dp).size(18.dp)) {
          val r = size.height / 2
          val c = Offset(r, r)
          drawCircle(if (on) chosenEdge else VigieColors.Text3, r - 1.dp.toPx(), c, style = Stroke(2.dp.toPx()))
          if (on) drawCircle(chosenEdge, r - 5.dp.toPx(), c)
        }
        Text(stringResource(label(o)), color = if (on) chosenWords else VigieColors.Text, style = MaterialTheme.typography.bodyLarge)
      }
    }
  }
}

/** A style to choose for a strip: a small picture of each style and its name, the one chosen ringed in green. */
@Composable
private fun StyleChoice(chosen: StripStyle, onChoose: (StripStyle) -> Unit) {
  ChoiceRows {
    StripStyle.entries.forEach { s ->
      val on = s == chosen
      val shape = RoundedCornerShape(12.dp)
      Column(
        Modifier.clip(shape)
          .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.12f), shape)
          .border(1.5.dp, if (on) chosenEdge else VigieColors.Ink.copy(alpha = 0.16f), shape)
          .selectable(selected = on, role = Role.RadioButton) { onChoose(s) }
          .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) { vignette(s) }
        Text(stringResource(styleLabel(s)), color = if (on) chosenWords else VigieColors.Text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
      }
    }
  }
}

/** A small picture of a style: three columns of it. */
private fun DrawScope.vignette(s: StripStyle) {
  val k = density
  val n = 3
  val cw = size.width / n
  val h = size.height
  for (i in 0 until n) {
    val x = cw * i + 2 * k
    val w = cw - 4 * k
    when (s) {
      StripStyle.Clouds -> {
        drawRoundRect(Color(0x33A9B6C4), Offset(x, 0f), Size(w, h), CornerRadius(5 * k))
        for (r in 0 until 3) drawRoundRect(VigieColors.Ink.copy(alpha = 0.25f + 0.2f * ((i + r) % 3)), Offset(x + 4 * k, (4 + r * 4) * k), Size(w - 8 * k, 2.5f * k), CornerRadius(1.25f * k))
      }
      StripStyle.Sky -> {
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF46566E), Color(0xFF5FA0E0)), startY = 0f, endY = h * 0.8f), Offset(x, 0f), Size(w, h * 0.8f), CornerRadius(5 * k))
        drawRoundRect(Color(0xFF0E1624), Offset(x, h * 0.8f), Size(w, h * 0.2f), CornerRadius(2 * k))
        drawRoundRect(Color.White.copy(alpha = 0.85f), Offset(x + 3 * k, 3 * k), Size(w - 6 * k, (3.5f + i) * k), CornerRadius(2 * k))
        drawArc(Color(0xFFFFC94A).copy(alpha = 0.6f), 180f, 180f, true, Offset(x + 4 * k, h * 0.8f - 9 * k), Size(w - 8 * k, 18 * k))
      }
      StripStyle.Classic -> {
        drawRoundRect(VigieColors.Ink.copy(alpha = 0.10f), Offset(x, 0f), Size(w, h), CornerRadius(5 * k))
        drawCircle(Color(0xFFFFC83D), 4 * k, Offset(x + w / 2, 9 * k))
        drawRoundRect(Color(0xFF7BE495), Offset(x + w / 2 - 5 * k, 18 * k), Size(10 * k, 4 * k), CornerRadius(2 * k))
        drawRoundRect(VigieColors.Text2.copy(alpha = 0.6f), Offset(x + w / 2 - 6 * k, 26 * k), Size(12 * k, 3 * k), CornerRadius(1.5f * k))
      }
    }
  }
  if (s == StripStyle.Clouds || s == StripStyle.Sky) {
    val path = Path().apply {
      moveTo(cw * 0.5f, h * 0.72f)
      cubicTo(cw * 1.0f, h * 0.55f, cw * 1.2f, h * 0.62f, cw * 1.5f, h * 0.62f)
      cubicTo(cw * 1.9f, h * 0.62f, cw * 2.1f, h * 0.48f, cw * 2.5f, h * 0.5f)
    }
    drawPath(path, Color(0xFF7BE495), style = Stroke(2.5f * k))
  }
}

package fr.auxfilsdesidees.vigie.ui

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppColorsStore
import fr.auxfilsdesidees.vigie.data.AppMode
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.AppTheme
import fr.auxfilsdesidees.vigie.data.IconStyle
import fr.auxfilsdesidees.vigie.data.Room
import fr.auxfilsdesidees.vigie.data.TextSize
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcon
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.ui.theme.previewPalette

/**
 * « Apparence », in the settings, the Accueil drawn small over it ([LookPreview]): the drawings of the weather icons, and the theme of every page
 * (« Ciel Vigie » by default, « Nuit », « Clair », Material You), each shown by a small picture in its colours, and for
 * Material You light or dark. Applied at once, kept on the phone ([AppColorsStore]).
 */
@Composable
internal fun AppColorsScreen(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, onBack: () -> Unit) {
  val context = LocalContext.current
  val store = AppColorsStore.of(context)
  val chosen by store.colors.collectAsStateWithLifecycle()
  val systemDark = isSystemInDarkTheme()
  val appStore = AppSettingsStore.of(context)
  val app by appStore.settings.collectAsStateWithLifecycle()
  SkyPage {
    SettingsHead(R.string.appearance_title, onBack)
    Pinned({ LookPreview(viewModel, sea, nearby, it) }) {
    BlockTitle(stringResource(R.string.colors_open))
    Glass {
      Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AppTheme.entries.chunked(2).forEach { pair ->
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            pair.forEach { t ->
              val light = chosen.copy(theme = t).light(systemDark)
              val preview = remember(t, light) { previewPalette(context, t, light) }
              ThemeCard(t, preview, t == chosen.theme, Modifier.weight(1f)) { store.set(chosen.copy(theme = t)) }
            }
          }
        }
      }
    }

    if (chosen.theme == AppTheme.You) {
      Glass {
        Text(stringResource(R.string.colors_mode), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          AppMode.entries.forEach { m ->
            val on = m == chosen.mode
            val shape = RoundedCornerShape(50)
            Box(
              Modifier.weight(1f)
                .clip(shape)
                .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.08f), shape)
                .border(1.5.dp, if (on) chosenEdge else Color.Transparent, shape)
                .selectable(selected = on, role = Role.RadioButton) { store.set(chosen.copy(mode = m)) }
                .heightIn(min = 44.dp)
                .padding(horizontal = 6.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                stringResource(modeLabel(m)),
                color = if (on) chosenWords else VigieColors.Text,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                textAlign = TextAlign.Center,
              )
            }
          }
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
          Text(stringResource(R.string.colors_you_old), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
        }
      }
    }
    Text(stringResource(R.string.colors_intro), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

    BlockTitle(stringResource(R.string.icons_title))
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      IconStyle.entries.forEach { i -> IconCard(i, i == app.icons, Modifier.weight(1f)) { appStore.set(app.copy(icons = i)) } }
    }
    Text(stringResource(R.string.icons_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)

    BlockTitle(stringResource(R.string.comfort_title))
    Glass {
      Choice(R.string.text_title) { Pills(TextSize.entries, app.text, { stringResource(textLabel(it)) }) { appStore.set(app.copy(text = it)) } }
      Choice(R.string.room_title) { Pills(Room.entries, app.room, { stringResource(roomLabel(it)) }) { appStore.set(app.copy(room = it)) } }
      Choice(R.string.motion_title) {
        Pills(listOf(false, true), app.still, { stringResource(if (it) R.string.motion_none else R.string.motion_auto) }) { appStore.set(app.copy(still = it)) }
      }
      Text(stringResource(R.string.comfort_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    }
    Text(stringResource(R.string.colors_hint), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
    }
  }
}

@StringRes
internal fun textLabel(t: TextSize): Int =
  when (t) {
    TextSize.Normal -> R.string.size_normal
    TextSize.Large -> R.string.text_large
    TextSize.Larger -> R.string.text_larger
  }

@StringRes
private fun roomLabel(r: Room): Int =
  when (r) {
    Room.Normal -> R.string.size_normal
    Room.Compact -> R.string.room_compact
    Room.Airy -> R.string.room_airy
  }

/** A set of icons to choose: three of its drawings and its name. */
@Composable
private fun IconCard(style: IconStyle, on: Boolean, modifier: Modifier, onChoose: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  val pal = BoardPalette.current
  Column(
    modifier
      .clip(shape)
      .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.05f), shape)
      .border(1.5.dp, if (on) chosenEdge else VigieColors.GlassBorder, shape)
      .selectable(selected = on, role = Role.RadioButton, onClick = onChoose)
      .padding(vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    listOf("eclaircies", "pluie", "lune").forEach { FamilyIcon(it, 30.dp, pal, style = style) }
    Text(stringResource(iconsLabel(style)), color = if (on) chosenWords else VigieColors.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
  }
}

@StringRes
internal fun iconsLabel(s: IconStyle): Int =
  when (s) {
    IconStyle.Meridien -> R.string.icons_meridien
    IconStyle.Line -> R.string.icons_line
    IconStyle.Duo -> R.string.icons_duo
    IconStyle.Badge -> R.string.icons_badge
  }

/** A theme to choose: a small page in its colours (its sky, two glass cards, the accent of the boards), its name and its word. */
@Composable
private fun ThemeCard(theme: AppTheme, p: AppPalette, on: Boolean, modifier: Modifier, onChoose: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  val mini = RoundedCornerShape(8.dp)
  val card = RoundedCornerShape(5.dp)
  val accent = p.boardAccent ?: (if (p.light) BoardPalette.Light.accent else BoardPalette.Dark.accent)
  Column(
    modifier
      .clip(shape)
      .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.05f), shape)
      .border(if (on) 2.dp else 1.dp, if (on) chosenEdge else VigieColors.GlassBorder, shape)
      .selectable(selected = on, role = Role.RadioButton, onClick = onChoose)
      .padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    Column(
      Modifier.fillMaxWidth().height(66.dp).clip(mini).background(Brush.verticalGradient(listOf(p.skyTop, p.skyBottom)), mini)
        .border(1.dp, VigieColors.GlassBorder, mini).padding(8.dp),
      verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Box(Modifier.fillMaxWidth().height(16.dp).background(p.glass, card).border(1.dp, p.glassBorder, card))
      Box(Modifier.fillMaxWidth(0.7f).height(12.dp).background(p.glass, card).border(1.dp, p.glassBorder, card))
      Box(Modifier.width(26.dp).height(4.dp).background(accent, RoundedCornerShape(2.dp)))
    }
    Text(stringResource(themeLabel(theme)), color = if (on) chosenWords else VigieColors.Text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
    Text(stringResource(themeTag(theme)), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
  }
}

@StringRes
internal fun themeLabel(t: AppTheme): Int =
  when (t) {
    AppTheme.Sky -> R.string.colors_sky
    AppTheme.Night -> R.string.colors_night
    AppTheme.Light -> R.string.colors_light
    AppTheme.You -> R.string.colors_you
  }

@StringRes
private fun themeTag(t: AppTheme): Int =
  when (t) {
    AppTheme.Sky -> R.string.colors_sky_tag
    AppTheme.Night -> R.string.colors_night_tag
    AppTheme.Light -> R.string.colors_light_tag
    AppTheme.You -> R.string.colors_you_tag
  }

@StringRes
private fun modeLabel(m: AppMode): Int =
  when (m) {
    AppMode.System -> R.string.colors_mode_system
    AppMode.Light -> R.string.colors_mode_light
    AppMode.Dark -> R.string.colors_mode_dark
  }

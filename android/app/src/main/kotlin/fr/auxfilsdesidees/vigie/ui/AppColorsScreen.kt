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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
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
 * « Apparence », in the settings, the Accueil drawn small over it ([LookPreview]): the theme of every page (« Ciel Vigie » by default, « Nuit »,
 * « Clair », the colours of the wallpaper), each shown by a small picture in its colours, and for the last one light or dark ([AppColorsStore]); the
 * drawings of the weather icons; the size of the text, the room between things and the motion. Applied at once, kept on the phone.
 */
@Composable
internal fun AppColorsScreen(viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, onBack: () -> Unit) {
  val context = LocalContext.current
  val store = AppColorsStore.of(context)
  val chosen by store.colors.collectAsStateWithLifecycle()
  val systemDark = isSystemInDarkTheme()
  val appStore = AppSettingsStore.of(context)
  val app by appStore.settings.collectAsStateWithLifecycle()
  SettingsPage(R.string.appearance_title, onBack) {
    Pinned({ LookPreview(viewModel, sea, nearby, it) }) {
      BlockTitle(stringResource(R.string.colors_open))
      ChoiceRows {
        AppTheme.entries.forEach { t ->
          val light = chosen.copy(theme = t).light(systemDark)
          val preview = remember(t, light) { previewPalette(context, t, light) }
          ThemeCard(t, preview, t == chosen.theme) { store.set(chosen.copy(theme = t)) }
        }
      }
      if (chosen.theme == AppTheme.You) {
        Choice(R.string.colors_mode) { Pills(AppMode.entries, chosen.mode, { stringResource(modeLabel(it)) }) { store.set(chosen.copy(mode = it)) } }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) SettingHint(R.string.colors_you_old)
      }

      BlockTitle(stringResource(R.string.icons_title))
      ChoiceRows { IconStyle.entries.forEach { i -> IconCard(i, i == app.icons) { appStore.set(app.copy(icons = i)) } } }

      BlockTitle(stringResource(R.string.text_title))
      Pills(TextSize.entries, app.text, { stringResource(textLabel(it)) }) { appStore.set(app.copy(text = it)) }
      BlockTitle(stringResource(R.string.room_title))
      Pills(Room.entries, app.room, { stringResource(roomLabel(it)) }) { appStore.set(app.copy(room = it)) }
      BlockTitle(stringResource(R.string.motion_title))
      Pills(listOf(false, true), app.still, { stringResource(if (it) R.string.motion_none else R.string.motion_auto) }) { appStore.set(app.copy(still = it)) }

      listOf(R.string.colors_intro, R.string.icons_hint, R.string.comfort_hint, R.string.colors_hint).forEach { SettingHint(it) }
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
    Room.Normal -> R.string.room_normal
    Room.Compact -> R.string.room_compact
    Room.Airy -> R.string.room_airy
  }

/** A set of icons to choose: two of its drawings and its name. */
@Composable
private fun IconCard(style: IconStyle, on: Boolean, onChoose: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  val pal = BoardPalette.current
  Column(
    Modifier.clip(shape)
      .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.05f), shape)
      .border(1.5.dp, if (on) chosenEdge else VigieColors.GlassBorder, shape)
      .selectable(selected = on, role = Role.RadioButton, onClick = onChoose)
      .padding(horizontal = 4.dp, vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { listOf("eclaircies", "pluie").forEach { FamilyIcon(it, 28.dp, pal, style = style) } }
    Text(stringResource(iconsLabel(style)), color = if (on) chosenWords else VigieColors.Text, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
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

/** A theme to choose: a small page in its colours (its sky, two glass cards, the accent of the boards) and its name. */
@Composable
private fun ThemeCard(theme: AppTheme, p: AppPalette, on: Boolean, onChoose: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  val mini = RoundedCornerShape(8.dp)
  val card = RoundedCornerShape(5.dp)
  val accent = p.boardAccent ?: (if (p.light) BoardPalette.Light.accent else BoardPalette.Dark.accent)
  Column(
    Modifier.clip(shape)
      .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.05f), shape)
      .border(1.5.dp, if (on) chosenEdge else VigieColors.GlassBorder, shape)
      .selectable(selected = on, role = Role.RadioButton, onClick = onChoose)
      .padding(6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Column(
      Modifier.fillMaxWidth().height(42.dp).clip(mini).background(Brush.verticalGradient(listOf(p.skyTop, p.skyBottom)), mini)
        .border(1.dp, VigieColors.GlassBorder, mini).padding(6.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Box(Modifier.fillMaxWidth().height(8.dp).background(p.glass, card).border(1.dp, p.glassBorder, card))
      Box(Modifier.fillMaxWidth(0.7f).height(8.dp).background(p.glass, card).border(1.dp, p.glassBorder, card))
      Box(Modifier.width(16.dp).height(4.dp).background(accent, RoundedCornerShape(2.dp)))
    }
    Text(stringResource(themeLabel(theme)), color = if (on) chosenWords else VigieColors.Text, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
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
private fun modeLabel(m: AppMode): Int =
  when (m) {
    AppMode.System -> R.string.colors_mode_system
    AppMode.Light -> R.string.colors_mode_light
    AppMode.Dark -> R.string.colors_mode_dark
  }

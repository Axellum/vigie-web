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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.SkyRain
import fr.auxfilsdesidees.vigie.data.SkyWind
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * « Affichage de l'Accueil », opened from « Mes lieux et mes spots »: the settings of the Home Assistant card of 2026-12-13
 * (vigie-api #275) for the app, the same for every place and applied at once: the style of the hours and of the days, and the
 * blocks the Accueil shows, in its order; with the drawn sky, its rain, its wind and its motion (the card's `sky_rain`, `sky_wind`
 * and `sky_animation`).
 */
@Composable
internal fun HomeLookScreen(onBack: () -> Unit) {
  val store = HomeLookStore.of(LocalContext.current)
  val look by store.look.collectAsStateWithLifecycle()
  SkyPage {
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = VigieColors.Text) }
      Text(stringResource(R.string.look_title), color = VigieColors.Text, style = MaterialTheme.typography.headlineSmall)
    }

    Glass {
      StyleChoice(R.string.look_hours, look.hours) { store.set(look.copy(hours = it)) }
      StyleChoice(R.string.look_days, look.days) { store.set(look.copy(days = it)) }
      Text(stringResource(R.string.look_styles_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    }

    if (look.drawsSky) {
      Glass {
        Text(stringResource(R.string.look_sky_title), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
        OptionGroup(R.string.look_sky_rain, SkyRain.entries, look.skyRain, ::rainLabel) { store.set(look.copy(skyRain = it)) }
        OptionGroup(R.string.look_sky_wind, SkyWind.entries, look.skyWind, ::windLabel) { store.set(look.copy(skyWind = it)) }
        SwitchRow(R.string.look_sky_animation, look.skyAnimation, enabled = true) { store.set(look.copy(skyAnimation = it)) }
        Text(stringResource(R.string.look_sky_animation_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
      }
    }

    Glass {
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.look_blocks), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.look_blocks_order), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 2.dp))
      }
      Column {
        HomeBlock.entries.forEach { b ->
          val on = look.shows(b)
          SwitchRow(blockLabel(b), on, enabled = !(on && look.blocks.size == 1)) { store.set(look.show(b, it)) }
        }
      }
      Text(stringResource(R.string.look_blocks_hint), color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
    }

    Text(stringResource(R.string.look_hint), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
  }
}

@StringRes
private fun blockLabel(b: HomeBlock): Int =
  when (b) {
    HomeBlock.Now -> R.string.look_block_now
    HomeBlock.SkyBand -> R.string.look_block_sky_band
    HomeBlock.RainHour -> R.string.look_block_rain_hour
    HomeBlock.Season -> R.string.look_block_season
    HomeBlock.Hours -> R.string.look_block_hours
    HomeBlock.Days -> R.string.look_block_days
  }

@StringRes
private fun styleLabel(s: StripStyle): Int =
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

/** A setting on or off: its name and its switch, the whole row to tap; [enabled] false keeps it as it is (the last block). */
@Composable
private fun SwitchRow(@StringRes label: Int, on: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(12.dp))
      .toggleable(value = on, enabled = enabled, role = Role.Switch) { onChange(it) }
      .heightIn(min = 48.dp)
      .padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(stringResource(label), color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    Switch(
      checked = on,
      onCheckedChange = null,
      enabled = enabled,
      colors =
        SwitchDefaults.colors(
          checkedThumbColor = VigieColors.OnPill,
          checkedTrackColor = VigieColors.Accent,
          checkedBorderColor = VigieColors.Accent,
          uncheckedThumbColor = VigieColors.Text3,
          uncheckedTrackColor = VigieColors.Track,
          uncheckedBorderColor = VigieColors.Track,
          disabledCheckedThumbColor = VigieColors.OnPill,
          disabledCheckedTrackColor = VigieColors.Accent.copy(alpha = 0.6f),
          disabledCheckedBorderColor = VigieColors.Accent.copy(alpha = 0.6f),
        ),
    )
  }
}

/** One choice among [options] under its [title]: a row each, its name and a dot, the one chosen in amber. */
@Composable
private fun <T> OptionGroup(@StringRes title: Int, options: List<T>, chosen: T, label: (T) -> Int, onChoose: (T) -> Unit) {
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
          drawCircle(if (on) VigieColors.Accent else VigieColors.Text3, r - 1.dp.toPx(), c, style = Stroke(2.dp.toPx()))
          if (on) drawCircle(VigieColors.Accent, r - 5.dp.toPx(), c)
        }
        Text(stringResource(label(o)), color = if (on) VigieColors.Accent else VigieColors.Text, style = MaterialTheme.typography.bodyLarge)
      }
    }
  }
}

/** A style to choose for a strip: a small picture of each style and its name, the one chosen in an amber outline. */
@Composable
private fun StyleChoice(@StringRes title: Int, chosen: StripStyle, onChoose: (StripStyle) -> Unit) {
  Text(stringResource(title), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    StripStyle.entries.forEach { s ->
      val on = s == chosen
      val shape = RoundedCornerShape(12.dp)
      Column(
        Modifier.weight(1f)
          .clip(shape)
          .background(if (on) VigieColors.Accent.copy(alpha = 0.12f) else VigieColors.Ink.copy(alpha = 0.12f), shape)
          .border(1.5.dp, if (on) VigieColors.Accent else VigieColors.Ink.copy(alpha = 0.16f), shape)
          .selectable(selected = on, role = Role.RadioButton) { onChoose(s) }
          .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) { vignette(s) }
        Text(stringResource(styleLabel(s)), color = if (on) VigieColors.Accent else VigieColors.Text, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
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

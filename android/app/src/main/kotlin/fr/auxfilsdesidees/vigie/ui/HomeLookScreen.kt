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
import fr.auxfilsdesidees.vigie.data.StripStyle
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * « Affichage de l'Accueil », opened from « Mes lieux et mes spots »: the settings of the Home Assistant card of 2026-12-13
 * (vigie-api #275) for the app, the same for every place and applied at once: the style of the hours and of the days, and the
 * blocks the Accueil shows, in its order.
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

    Glass {
      Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.look_blocks), color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.look_blocks_order), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(bottom = 2.dp))
      }
      Column {
        HomeBlock.entries.forEach { b ->
          val on = look.shows(b)
          val last = on && look.blocks.size == 1
          Row(
            Modifier.fillMaxWidth()
              .clip(RoundedCornerShape(12.dp))
              .toggleable(value = on, enabled = !last, role = Role.Switch) { store.set(look.show(b, it)) }
              .heightIn(min = 48.dp)
              .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(stringResource(blockLabel(b)), color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(
              checked = on,
              onCheckedChange = null,
              enabled = !last,
              colors =
                SwitchDefaults.colors(
                  checkedThumbColor = VigieColors.OnPill,
                  checkedTrackColor = VigieColors.Accent,
                  checkedBorderColor = VigieColors.Accent,
                  uncheckedThumbColor = VigieColors.Text3,
                  uncheckedTrackColor = Color(0xFF46586C),
                  uncheckedBorderColor = Color(0xFF46586C),
                  disabledCheckedThumbColor = VigieColors.OnPill,
                  disabledCheckedTrackColor = VigieColors.Accent.copy(alpha = 0.6f),
                  disabledCheckedBorderColor = VigieColors.Accent.copy(alpha = 0.6f),
                ),
            )
          }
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
          .background(if (on) VigieColors.Accent.copy(alpha = 0.12f) else Color(0x1FFFFFFF), shape)
          .border(1.5.dp, if (on) VigieColors.Accent else Color(0x29FFFFFF), shape)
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
        for (r in 0 until 3) drawRoundRect(Color.White.copy(alpha = 0.25f + 0.2f * ((i + r) % 3)), Offset(x + 4 * k, (4 + r * 4) * k), Size(w - 8 * k, 2.5f * k), CornerRadius(1.25f * k))
      }
      StripStyle.Classic -> {
        drawRoundRect(Color(0x1AF4F7FA), Offset(x, 0f), Size(w, h), CornerRadius(5 * k))
        drawCircle(Color(0xFFFFC83D), 4 * k, Offset(x + w / 2, 9 * k))
        drawRoundRect(Color(0xFF7BE495), Offset(x + w / 2 - 5 * k, 18 * k), Size(10 * k, 4 * k), CornerRadius(2 * k))
        drawRoundRect(Color(0x99CBD5DF), Offset(x + w / 2 - 6 * k, 26 * k), Size(12 * k, 3 * k), CornerRadius(1.5f * k))
      }
    }
  }
  if (s == StripStyle.Clouds) {
    val path = Path().apply {
      moveTo(cw * 0.5f, h * 0.72f)
      cubicTo(cw * 1.0f, h * 0.55f, cw * 1.2f, h * 0.62f, cw * 1.5f, h * 0.62f)
      cubicTo(cw * 1.9f, h * 0.62f, cw * 2.1f, h * 0.48f, cw * 2.5f, h * 0.5f)
    }
    drawPath(path, Color(0xFF7BE495), style = Stroke(2.5f * k))
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.ui.AlertSheetWords
import fr.auxfilsdesidees.vigie.ui.openHttpsUri

/** The credit Open-Meteo asks for beside its data, with its link (https://open-meteo.com/en/licence). */
private const val OPEN_METEO = "Weather data by Open-Meteo.com"

/**
 * « Sources et mentions ▸ » at the foot of the pages the alerts of Vigie open (Détails, Mer, Pistes): from what they are
 * calculated, and that they replace no official warning. Folded until touched: the notifications no longer say it.
 */
@Composable
internal fun AlertSources(pal: BoardPalette) {
  var open by rememberSaveable { mutableStateOf(false) }
  Column(Modifier.fillMaxWidth()) {
    Text(
      "${stringResource(R.string.route_credits_toggle)} ${if (open) "▾" else "▸"}",
      color = pal.t4,
      fontSize = fs(13f),
      fontWeight = FontWeight.Medium,
      modifier = Modifier.clickable(role = Role.Button) { open = !open }.heightIn(min = 48.dp).wrapContentHeight(),
    )
    if (open) {
      val uri = LocalUriHandler.current
      Text(AlertSheetWords.credits(), color = pal.t4, fontSize = fs(13f), fontWeight = FontWeight.Medium)
      Text(
        OPEN_METEO,
        color = pal.t4,
        fontSize = fs(13f),
        fontWeight = FontWeight.Medium,
        textDecoration = TextDecoration.Underline,
        modifier = Modifier.clickable(role = Role.Button) { openHttpsUri(uri, "https://open-meteo.com/") }.heightIn(min = 48.dp).wrapContentHeight(),
      )
    }
  }
}

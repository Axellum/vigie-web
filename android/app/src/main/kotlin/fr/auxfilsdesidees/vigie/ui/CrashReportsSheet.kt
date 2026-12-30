package fr.auxfilsdesidees.vigie.ui

import android.os.SystemClock
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.crash.CrashReports
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.delay

/** The Accueil is drawn, and the last touch of the first-launch steps is over, before the question comes. */
private const val SETTLED_MS = 700L

/** A touch meant for the page under the sheet, as it rises, neither answers nor closes it for good. */
private const val RISING_MS = 400L

/**
 * « Envoyer les rapports de plantage ? », over the Accueil once a place is chosen ([ready]): at the first launch after its steps, and
 * at the first plain opening of a version that did not ask yet. When and how often: [CrashReports.askOnce].
 */
@Composable
internal fun CrashReportsQuestion(ready: Boolean) {
  val crash = CrashReports.of(LocalContext.current)
  if (!crash.offered) return
  val asking by crash.asking.collectAsStateWithLifecycle()
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(ready, owner) {
    if (!ready) return@LaunchedEffect
    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      delay(SETTLED_MS)
      crash.askOnce()
    }
  }
  if (asking) CrashReportsSheet(crash::answer, crash::close)
}

/** The question: what leaves, what does not, and two answers alike in size and in style. Closing it is not a yes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CrashReportsSheet(onAnswer: (Boolean) -> Unit, onClose: () -> Unit) {
  val risen = remember { (SystemClock.uptimeMillis() + RISING_MS).let { end -> { SystemClock.uptimeMillis() >= end } } }
  val answer = { yes: Boolean -> if (risen()) onAnswer(yes) }
  ModalBottomSheet(
    // The back button asks to close even when the sheet refused to go.
    onDismissRequest = { if (risen()) onClose() },
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true, confirmValueChange = remember { { it != SheetValue.Hidden || risen() } }),
    containerColor = SheetColor,
    contentColor = VigieColors.Text,
  ) {
    PageSize {
      Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // The words scroll in what is left: both answers stay on the screen, however large the text.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          Text(
            stringResource(R.string.crash_ask),
            color = VigieColors.Text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
          )
          for (line in listOf(R.string.crash_why, R.string.crash_what, R.string.crash_settings)) {
            Text(stringResource(line), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
          }
          SheetHint(stringResource(R.string.crash_change))
          val uri = LocalUriHandler.current
          Box(
            Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { openHttpsUri(uri, PRIVACY_URL) }.heightIn(min = 48.dp),
            contentAlignment = Alignment.CenterStart,
          ) {
            Text(stringResource(R.string.privacy_page), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium, textDecoration = TextDecoration.Underline)
          }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          Answer(stringResource(R.string.crash_no), Modifier.weight(1f)) { answer(false) }
          Answer(stringResource(R.string.crash_yes), Modifier.weight(1f)) { answer(true) }
        }
      }
    }
  }
}

@Composable
private fun Answer(label: String, modifier: Modifier, onClick: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  Box(
    modifier.heightIn(min = 50.dp).clip(shape).border(1.5.dp, VigieColors.Text2, shape).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Text(label, color = VigieColors.Text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
  }
}

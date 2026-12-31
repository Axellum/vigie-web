package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/** What [SheetFoot] keeps under the questions of the [AlertSheet] it is in; null outside one. */
private val LocalSheetFoot = staticCompositionLocalOf<MutableState<(@Composable () -> Unit)?>?> { null }

/**
 * The sheet of an alert (rain, gusts and hail, aurora, slot, snow): its questions scroll in what is left over the foot, where the
 * button that sets the alert stays on the screen ([SheetFoot]). On a small phone or with a large text, nothing said it was under
 * the last question.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AlertSheet(onClose: () -> Unit, questions: @Composable ColumnScope.() -> Unit) {
  val foot = remember { mutableStateOf<(@Composable () -> Unit)?>(null) }
  val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = SheetColor, contentColor = VigieColors.Text) {
    PageSize {
      Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, bottom = 18.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
          CompositionLocalProvider(LocalSheetFoot provides foot) { questions() }
        }
        Foot(foot)
      }
    }
  }
}

/** Reads the foot on its own, so that a new one does not draw the questions again. */
@Composable
private fun Foot(foot: MutableState<(@Composable () -> Unit)?>) {
  val content = foot.value ?: return
  Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
}

/** [content] (the button that sets the alert, and why it cannot) in the foot of the [AlertSheet]; where it stands outside one. One at a time in a sheet. */
@Composable
internal fun SheetFoot(content: @Composable () -> Unit) {
  val foot = LocalSheetFoot.current
  if (foot == null) {
    content()
    return
  }
  // When the questions change, the foot of those before is taken away first, then this one is set.
  DisposableEffect(foot) { onDispose { foot.value = null } }
  SideEffect { foot.value = content }
}

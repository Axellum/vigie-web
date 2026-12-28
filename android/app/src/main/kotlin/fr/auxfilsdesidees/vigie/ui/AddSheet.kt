package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * The drawer the pieces of the Accueil are taken from (sketch 7 of 27/12/2026): it comes up from the foot of the page under its [title],
 * and stays while one touches several. The small Accueil at the top of the settings is left in sight over it, hardly darkened: what a
 * touch adds shows there at once. It never gets shorter while it is open: its tabs stay under the finger.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
  ModalBottomSheet(
    onDismissRequest = onClose,
    sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor = SheetColor,
    contentColor = VigieColors.Text,
    scrimColor = Color.Black.copy(alpha = 0.18f),
  ) {
    PageSize {
      Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).holdHeight(remember { intArrayOf(0) }, holds = true).padding(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, color = VigieColors.Text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        content()
      }
    }
  }
}

/**
 * The [pieces] of a drawer two by two, each with its name: ringed in green with a tick when it is [on], with a plus when it can be
 * added. A touch adds it or takes it off; [locked], the last one left, stays. None moves in the drawer: the next one is where it was.
 */
@Composable
internal fun <T> PieceGrid(pieces: List<T>, on: (T) -> Boolean, locked: (T) -> Boolean, label: @Composable (T) -> String, onToggle: (T, Boolean) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    pieces.chunked(2).forEach { row ->
      Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        row.forEach { p ->
          val chosen = on(p)
          val shape = RoundedCornerShape(14.dp)
          Row(
            Modifier.weight(1f)
              .fillMaxHeight()
              .clip(shape)
              .background(if (chosen) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.08f), shape)
              .border(1.5.dp, if (chosen) chosenEdge else Color.Transparent, shape)
              .toggleable(value = chosen, enabled = !locked(p), role = Role.Checkbox) { onToggle(p, it) }
              .heightIn(min = 56.dp)
              .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Text(label(p), color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Icon(painterResource(if (chosen) R.drawable.ic_check else R.drawable.ic_add), contentDescription = null, tint = if (locked(p)) VigieColors.Text3 else chosenEdge, modifier = Modifier.size(20.dp))
          }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
      }
    }
  }
}

package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.ui.map.RouteFormat
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.launch

/**
 * « Trajets réguliers », from « Alertes »: the trips saved from the map, read again from the server when the page opens, each with its way back
 * to the map ([onOpen]), its cross and a switch for each of its departures.
 */
@Composable
internal fun RoutesScreen(store: RouteStore, repository: RouteRepository, onOpen: (SavedRoute, RouteDirection) -> Unit, onBack: () -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val routes by store.routes.collectAsStateWithLifecycle()
  val signedIn = remember { PhoneAccount.signedIn(context) }
  fun bearer() = PhoneAccount.session(context).token ?: PhoneBells.secret(context)
  LaunchedEffect(Unit) { bearer()?.let { b -> runCatching { repository.listSavedRoutes(b) }.getOrNull()?.let(store::replaceAll) } }
  SettingsPage(R.string.alerts_routes, onBack) {
    if (!signedIn) Line(stringResource(R.string.routes_anonymous_warning), VigieColors.Warning)
    if (routes.isEmpty()) Text(stringResource(R.string.routes_empty), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
    else
      LineList {
        routes.forEachIndexed { i, saved ->
          if (i > 0) RowRule()
          RouteLines(
            saved,
            onOpen = { onOpen(saved, RouteDirection.OUTBOUND) },
            onDelete = {
              scope.launch {
                val left = bearer()?.let { b -> runCatching { repository.deleteRoute(b, saved.id) }.getOrNull() }
                if (left != null) store.replaceAll(left) else store.remove(saved.id)
              }
            },
          ) { sched, on ->
            scope.launch {
              val b = bearer() ?: return@launch
              runCatching { repository.upsertSchedule(b, saved.id, sched.copy(enabled = on)) }.getOrNull()?.let(store::upsert)
            }
          }
        }
      }
  }
}

/** A saved trip: its name, its way back to the map and its cross, then its departures. */
@Composable
private fun RouteLines(saved: SavedRoute, onOpen: () -> Unit, onDelete: () -> Unit, onSwitch: (RouteSchedule, Boolean) -> Unit) {
  Column(Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f)) {
        Text(saved.name, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
        // « Voir sur la carte » under the name, not beside it: it cut the names of the two towns in the middle of a word.
        Row(verticalAlignment = Alignment.CenterVertically) {
          Text(
            RouteFormat.savedRouteSubtitle(stringResource(RouteFormat.profileRes(saved.profile)), saved.distanceM),
            color = VigieColors.Text3,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.weight(1f),
          )
          TextButton(onClick = onOpen) { Text(stringResource(R.string.routes_open_map), color = VigieColors.Accent) }
        }
      }
      IconButton(onClick = onDelete) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.routes_delete, saved.name), tint = VigieColors.Text3) }
    }
    saved.schedules.forEach { sched ->
      val way = stringResource(if (sched.direction == RouteDirection.OUTBOUND) R.string.route_outbound else R.string.route_return)
      Row(
        Modifier.fillMaxWidth().toggleable(value = sched.enabled, role = Role.Switch) { onSwitch(sched, it) }.heightIn(min = 48.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f)) {
          Text(
            stringResource(R.string.routes_schedule_line, way, sched.departureLocalTime, sched.leadMinutes),
            color = if (sched.enabled) VigieColors.Text2 else VigieColors.Text3,
            style = MaterialTheme.typography.bodyMedium,
          )
          Text(RouteFormat.scheduleDays(sched).replaceFirstChar { it.uppercase() }, color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
        }
        GreenSwitch(sched.enabled)
      }
    }
  }
}

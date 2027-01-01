package fr.auxfilsdesidees.vigie.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.PlaceIcon
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.launch

/** A position older than this is not where the phone is: with the location off, Android gives the last one it had, of another town maybe. */
private const val FRESH_S = 10 * 60L

internal fun whereIAm(fix: PhoneFix?, nowUtc: Long): PhoneFix? = fix?.takeIf { nowUtc - it.atUtc <= FRESH_S }

/**
 * « Enregistrer l'endroit où je suis »: the position of the phone, read once, becomes a place that stays there, unlike « Ici ». It is named first ([naming]), the
 * town it is near being proposed. [onKeep] says whether it was kept: a place may be there already.
 */
@Composable
internal fun KeepWhereIAm(viewModel: HomeViewModel, naming: Boolean, onNaming: (Boolean) -> Unit, onKeep: (Place, PlaceIcon) -> Boolean) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var at by rememberSaveable { mutableStateOf<DoubleArray?>(null) }
  var typed by rememberSaveable { mutableStateOf<String?>(null) }
  var iconKey by rememberSaveable { mutableStateOf(PlaceIcon.Pin.key) }
  var locating by remember { mutableStateOf(false) }
  var said by remember { mutableStateOf<Int?>(null) }

  fun locate() {
    locating = true
    said = null
    scope.launch {
      val fix = whereIAm(Locator.fix(context), System.currentTimeMillis() / 1000)
      locating = false
      if (fix == null) {
        said = R.string.locate_none
      } else {
        typed = null
        iconKey = PlaceIcon.Pin.key
        at = doubleArrayOf(Geo.roundKm(fix.lat), Geo.roundKm(fix.lon))
        onNaming(true)
      }
    }
  }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) locate() else said = R.string.keep_here_denied }

  val point = at
  if (!naming || point == null) {
    AccentAction(R.drawable.ic_location, stringResource(if (locating) R.string.locating else R.string.keep_here)) {
      if (!locating) if (Locator.granted(context)) locate() else ask.launch(Locator.PERMISSION)
    }
    Text(stringResource(said ?: R.string.keep_here_hint), color = if (said != null) VigieColors.Warning else VigieColors.Text3, style = MaterialTheme.typography.bodyMedium)
    return
  }

  val near by produceState<PlaceHit?>(null, point) { value = viewModel.nearTown(point[0], point[1]) }
  val name = typed ?: near?.name.orEmpty()
  val giveUp = {
    said = null
    onNaming(false)
  }
  BackHandler(onBack = giveUp)
  Text(near?.let { stringResource(R.string.keep_here_near, Words.near(it.name)) } ?: coordsText(point[0], point[1]), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
  NamingForm(
    name,
    onName = { typed = it },
    icon = PlaceIcon.of(iconKey) ?: PlaceIcon.Pin,
    onIcon = { iconKey = it.key },
    keep = stringResource(R.string.place_save),
    onCancel = giveUp,
    onKeep = {
      val region = near?.let { Words.placeWhere(it.region, it.country).ifEmpty { null } }
      if (!onKeep(Place(name.trim(), point[0], point[1], region), PlaceIcon.of(iconKey) ?: PlaceIcon.Pin)) said = R.string.place_exists
    },
    writes = false,
  )
  said?.let { Text(stringResource(it), color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium) }
  Text(stringResource(R.string.keep_here_precision), color = VigieColors.Text3, style = MaterialTheme.typography.bodyMedium)
}

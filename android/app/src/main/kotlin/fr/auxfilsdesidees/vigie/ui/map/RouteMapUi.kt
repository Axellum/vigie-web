package fr.auxfilsdesidees.vigie.ui.map

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.ApiException
import fr.auxfilsdesidees.vigie.data.CriterionResolution
import fr.auxfilsdesidees.vigie.data.HikingPace
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteGeocodeHit
import fr.auxfilsdesidees.vigie.data.RouteGpxParser
import fr.auxfilsdesidees.vigie.data.RouteMath
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRiskLevel
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteStopSearch
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.RouteWarning
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWindowSlot
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.Locator
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.chosenEdge
import fr.auxfilsdesidees.vigie.ui.chosenWords
import fr.auxfilsdesidees.vigie.ui.errorText
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.TimeZone
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun RouteEntryChip(active: Boolean, onClick: () -> Unit) {
  val shape = RoundedCornerShape(22.dp)
  Row(
    Modifier.heightIn(min = 44.dp)
      .clip(shape)
      .background(if (active) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Bar, shape)
      .border(1.dp, if (active) chosenEdge else VigieColors.GlassBorder, shape)
      .clickable(role = Role.Button, onClick = onClick)
      .padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(
      painterResource(R.drawable.ic_route),
      contentDescription = null,
      tint = if (active) chosenWords else VigieColors.Text,
      modifier = Modifier.size(18.dp),
    )
    Text(
      stringResource(R.string.route_chip),
      color = if (active) chosenWords else VigieColors.Text,
      fontSize = 13.sp,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
    )
  }
}

@Composable
internal fun RouteTopPanel(
  route: SeaMapViewModel.RouteUi,
  savedRoutes: List<SavedRoute>,
  routeStore: RouteStore?,
  viewModel: SeaMapViewModel,
  onMe: (Double, Double) -> Unit,
  onNote: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val resources = LocalResources.current
  val scope = rememberCoroutineScope()
  val shape = RoundedCornerShape(22.dp)
  // The stop being written: its field takes the keyboard as soon as it is drawn, so whatever else is touched closes it.
  var editingWaypointIdx by remember { mutableStateOf<Int?>(null) }

  val openDoc =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      uri ?: return@rememberLauncherForActivityResult
      scope.launch {
        val parsed =
          withContext(Dispatchers.IO) {
            runCatching { RouteGpxParser.parseFromUri(context.contentResolver, uri) }
          }
        parsed
          .onSuccess { viewModel.importLocalTrace(it) }
          .onFailure { onNote(resources.getString(R.string.route_err_gmaps)) }
      }
    }

  suspend fun locateHere(): Pair<Double, Double>? {
    val loc = Locator.locate(context) ?: return null
    onMe(loc.latitude, loc.longitude)
    return loc.latitude to loc.longitude
  }

  val askLoc =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      if (ok) {
        scope.launch {
          val coords = locateHere()
          viewModel.calculateRoute(coords)
        }
      } else {
        onNote(resources.getString(R.string.route_err_here))
      }
    }

  fun launchCalculate() {
    val needsHere = route.waypoints.any { it.isHere }
    if (!needsHere) {
      viewModel.calculateRoute(null)
      return
    }
    if (!Locator.granted(context)) {
      askLoc.launch(Locator.PERMISSION)
      return
    }
    scope.launch {
      val coords = locateHere()
      viewModel.calculateRoute(coords)
    }
  }

  Column(
    modifier
      .fillMaxWidth()
      .padding(horizontal = 12.dp)
      .clip(shape)
      .background(VigieColors.Bar.copy(alpha = 0.96f))
      .border(1.dp, VigieColors.GlassBorder, shape)
      .holdsTouches()
      .padding(10.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    // Header row: title / collapse toggle / GPX import / close
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Icon(painterResource(R.drawable.ic_route), null, tint = VigieColors.Accent, modifier = Modifier.size(18.dp))
      Text(
        stringResource(R.string.route_chip),
        color = VigieColors.Text,
        fontSize = 15.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (route.plan != null) {
        SmallPill(
          label = stringResource(if (route.collapsed) R.string.route_expand else R.string.route_collapse),
          selected = false,
          onClick = { viewModel.setRouteCollapsed(!route.collapsed) },
        )
      }
      SmallPill(
        label = stringResource(R.string.route_import_trace),
        selected = false,
        iconRes = R.drawable.ic_upload,
        // Beside « Modifier l'itinéraire », its words left the title no room (« Traje / t »).
        iconOnly = route.plan != null,
        onClick = {
          openDoc.launch(
            arrayOf(
              "application/gpx+xml",
              "application/vnd.google-earth.kml+xml",
              "application/geo+json",
              "application/xml",
              "text/xml",
              "application/octet-stream",
              "*/*",
            )
          )
        },
      )
      val closeLabel = stringResource(R.string.route_close)
      Box(
        Modifier.minimumInteractiveComponentSize()
          .size(48.dp)
          .clip(CircleShape)
          .semantics { contentDescription = closeLabel }
          .clickable(role = Role.Button) { viewModel.setRouteMode(false) },
        contentAlignment = Alignment.Center,
      ) {
        Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(18.dp))
      }
    }

    // Seven stops, a search open or large letters are taller than the screen: all of it scrolls under the title and its cross.
    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      // 1-tap quick-launch chips for saved regular routes
      if (savedRoutes.isNotEmpty() && !route.collapsed) {
        Row(
          Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          Text(stringResource(R.string.route_saved_quick), color = VigieColors.Text3, fontSize = 11.sp)
          savedRoutes.take(4).forEach { saved ->
            val active = route.activeSavedRouteId == saved.id
            val guessedDir = routeStore?.guessedDirection(saved) ?: RouteDirection.OUTBOUND
            SmallPill(
              label = saved.name,
              selected = active,
              onClick = { viewModel.openSavedRoute(saved, guessedDir) },
            )
          }
        }
      }

      if (route.collapsed && route.plan != null) {
        val summaryTitle = RouteFormat.collapsedRouteTitle(route.waypoints, stringResource(R.string.route_here))
        if (summaryTitle != null || route.activeSavedRouteId != null) {
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (summaryTitle != null) {
              Text(
                summaryTitle,
                color = VigieColors.Text2,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
            } else {
              Spacer(Modifier.weight(1f))
            }
            if (route.activeSavedRouteId != null) {
              val dir = route.activeDirection
              SmallPill(
                label = stringResource(if (dir == RouteDirection.OUTBOUND) R.string.route_outbound else R.string.route_return),
                selected = true,
                onClick = {
                  val saved = savedRoutes.firstOrNull { it.id == route.activeSavedRouteId } ?: return@SmallPill
                  val nextDir = if (dir == RouteDirection.OUTBOUND) RouteDirection.RETURN else RouteDirection.OUTBOUND
                  viewModel.openSavedRoute(saved, nextDir)
                },
              )
            }
          }
        }
      } else {
        // Profile selector
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ProfileChip(RouteProfile.CAR, R.drawable.ic_car, R.string.route_profile_car, route.profile == RouteProfile.CAR, Modifier.weight(1f)) {
            viewModel.setRouteProfile(RouteProfile.CAR)
          }
          ProfileChip(RouteProfile.BIKE, R.drawable.ic_bike, R.string.route_profile_bike, route.profile == RouteProfile.BIKE, Modifier.weight(1f)) {
            viewModel.setRouteProfile(RouteProfile.BIKE)
          }
          ProfileChip(RouteProfile.FOOT, R.drawable.ic_walk, R.string.route_profile_foot, route.profile == RouteProfile.FOOT, Modifier.weight(1f)) {
            viewModel.setRouteProfile(RouteProfile.FOOT)
          }
        }
        if (route.profile == RouteProfile.BIKE) {
          Text(stringResource(R.string.route_bike_notice), color = VigieColors.Text3, fontSize = 11.5.sp, lineHeight = 14.sp)
        }
        if (route.profile == RouteProfile.FOOT) {
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HikingPace.entries.forEach { p ->
              val labelRes =
                when (p) {
                  HikingPace.SLOW -> R.string.route_pace_slow
                  HikingPace.NORMAL -> R.string.route_pace_normal
                  HikingPace.FAST -> R.string.route_pace_fast
                }
              SmallPill(stringResource(labelRes), route.pace == p) { viewModel.setHikingPace(p) }
            }
          }
        }

        // Waypoints list (2..7)
        route.waypoints.forEachIndexed { idx, wp ->
          val hint =
            when (idx) {
              0 -> stringResource(R.string.route_start_hint)
              route.waypoints.lastIndex -> stringResource(R.string.route_end_hint)
              else -> stringResource(R.string.route_stop_hint, idx)
            }
          val display =
            when {
              wp.isHere -> stringResource(R.string.route_here)
              !wp.label.isNullOrBlank() -> wp.label
              wp.lat != 0.0 || wp.lon != 0.0 -> String.format(Locale.ROOT, "%.4f, %.4f", wp.lat, wp.lon)
              else -> ""
            }
          Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(
              Modifier.weight(1f)
                .clip(RoundedCornerShape(8.dp))
                .background(VigieColors.Ink.copy(alpha = 0.06f))
                .border(
                  1.dp,
                  if (route.pickWaypointIndex == idx) chosenEdge else VigieColors.GlassBorder,
                  RoundedCornerShape(8.dp),
                )
                .clickable { editingWaypointIdx = if (editingWaypointIdx == idx) null else idx }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
              Text(
                display.ifEmpty { hint },
                color = if (display.isEmpty()) VigieColors.Text3 else VigieColors.Text,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
            SmallPill(stringResource(R.string.route_here), wp.isHere) {
              editingWaypointIdx = null
              viewModel.setWaypoint(idx, RouteWaypoint(0.0, 0.0, isHere = true))
            }
            SmallPill(stringResource(R.string.route_pick_map), route.pickWaypointIndex == idx) {
              editingWaypointIdx = null
              viewModel.startPickWaypoint(if (route.pickWaypointIndex == idx) null else idx)
            }
            if (route.waypoints.size > 2 && idx in 1 until route.waypoints.lastIndex) {
              val removeLabel = stringResource(R.string.route_remove_stop, idx)
              Box(
                Modifier.minimumInteractiveComponentSize()
                  .size(48.dp)
                  .clip(CircleShape)
                  .semantics { contentDescription = removeLabel }
                  .clickable(role = Role.Button) {
                    editingWaypointIdx = null
                    viewModel.removeWaypoint(idx)
                  },
                contentAlignment = Alignment.Center,
              ) {
                Icon(painterResource(R.drawable.ic_close), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(16.dp))
              }
            }
          }
          if (editingWaypointIdx == idx) {
            WaypointSearchBox(
              hint = hint,
              search = viewModel::searchRouteLocations,
              onPick = { hit ->
                viewModel.setWaypoint(idx, RouteWaypoint(hit.lat, hit.lon, label = hit.label, isHere = false))
                editingWaypointIdx = null
              },
            )
          }
        }

        if (route.pickWaypointIndex != null) {
          Text(stringResource(R.string.route_pick_hint), color = VigieColors.Accent, fontSize = 12.sp)
        }

        // Add stop / Swap / Departure offset / Calculate. In large type the two pills go one above the other: « Calculer » keeps its
        // whole width, it was written one letter a line.
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (route.waypoints.size < 7) {
              SmallPill("+ " + stringResource(R.string.route_add_stop), false) { viewModel.addWaypoint() }
            }
            SmallPill(stringResource(R.string.route_swap), false, iconRes = R.drawable.ic_swap) {
              editingWaypointIdx = null
              viewModel.swapWaypoints()
            }
          }
          Box(
            Modifier.clip(RoundedCornerShape(12.dp))
              .background(VigieColors.Accent)
              .clickable(enabled = !route.loadingPlan && !route.loadingWeather) {
                editingWaypointIdx = null
                launchCalculate()
              }
              .padding(horizontal = 14.dp, vertical = 7.dp),
          ) {
            Text(
              stringResource(R.string.route_calculate),
              color = VigieColors.OnPill,
              fontSize = 13.sp,
              fontWeight = FontWeight.Bold,
            )
          }
        }

        Row(
          Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          listOf(0, 15, 30, 60, 180).forEach { mins ->
            val label =
              when {
                mins == 0 -> stringResource(R.string.route_dep_now)
                mins >= 60 -> stringResource(R.string.route_dep_plus_h, mins / 60)
                else -> stringResource(R.string.route_dep_plus, mins)
              }
            SmallPill(label, route.departureOffsetFromNowMin == mins) {
              viewModel.setDepartureOffsetMinutes(mins)
            }
          }
        }
      }
    }

    // Under what scrolls, always in sight: the answer to « Calculer ».
    if (route.loadingImport || route.loadingPlan || route.loadingWeather) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(color = VigieColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
        Text(
          // The weather of the path still shown can be read again while another one is computed: the path is what is waited for.
          stringResource(if (route.loadingWeather && !route.loadingPlan) R.string.route_weather_loading else R.string.route_calculating),
          color = VigieColors.Text2,
          fontSize = 12.sp,
        )
      }
    }

    route.errorCode?.let { code ->
      Text(stringResource(RouteFormat.planErrorRes(code)), color = VigieColors.Warning, fontSize = 12.sp, lineHeight = 15.sp)
    }
  }
}

@Composable
private fun WaypointSearchBox(
  hint: String,
  search: suspend (String) -> RouteStopSearch,
  onPick: (RouteGeocodeHit) -> Unit,
) {
  var q by remember { mutableStateOf("") }
  var found by remember { mutableStateOf(RouteStopSearch(emptyList())) }
  // One touch on the line of a stop is enough to write: the field it opens takes the keyboard.
  val field = remember { FocusRequester() }
  LaunchedEffect(Unit) { field.requestFocus() }
  LaunchedEffect(q) {
    if (q.trim().length < 2) {
      found = RouteStopSearch(emptyList())
      return@LaunchedEffect
    }
    delay(250)
    found = search(q)
  }
  Column(
    Modifier.fillMaxWidth()
      .clip(RoundedCornerShape(8.dp))
      .background(VigieColors.Ink.copy(alpha = 0.05f))
      .padding(8.dp),
    verticalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    BasicTextField(
      value = q,
      onValueChange = { q = it },
      singleLine = true,
      textStyle = TextStyle(color = VigieColors.Text, fontSize = 13.sp),
      cursorBrush = SolidColor(VigieColors.Accent),
      decorationBox = { inner ->
        if (q.isEmpty()) Text(hint, color = VigieColors.Text3, fontSize = 13.sp)
        inner()
      },
      modifier = Modifier.fillMaxWidth().focusRequester(field).padding(vertical = 4.dp),
    )
    found.error?.let { Text(errorText(it), color = VigieColors.Warning, fontSize = 12.5.sp) }
    found.hits.forEach { hit ->
      Text(
        hit.label,
        color = VigieColors.Text,
        fontSize = 12.5.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().clickable { onPick(hit) }.padding(vertical = 4.dp),
      )
    }
  }
}

/** The most of the screen's height the summary of a trip takes. */
private const val SUMMARY_SHARE = 0.45f

@Composable
internal fun RouteBottomSummary(
  route: SeaMapViewModel.RouteUi,
  viewModel: SeaMapViewModel,
  onNote: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val plan = route.plan ?: return
  val context = LocalContext.current
  val resources = LocalResources.current
  val scope = rememberCoroutineScope()
  val shape = RoundedCornerShape(22.dp)
  var showSaveDialog by rememberSaveable { mutableStateOf(false) }
  var saving by remember { mutableStateOf(false) }
  var saveError by remember { mutableStateOf<String?>(null) }
  var showCredits by rememberSaveable { mutableStateOf(false) }

  Column(
    modifier
      .fillMaxWidth()
      .clip(shape)
      .background(VigieColors.Bar.copy(alpha = 0.96f))
      .border(1.dp, VigieColors.GlassBorder, shape)
      // Never more than its share of the screen: the trip's panel is above it, and what does not fit scrolls.
      .heightIn(max = LocalConfiguration.current.screenHeightDp.dp * SUMMARY_SHARE)
      .verticalScroll(rememberScrollState())
      .padding(12.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    val kmText = RouteFormat.distance(plan.distanceM)
    val durText = RouteFormat.duration(plan.nominalDurationS)
    val elevGain = computeGainLoss(plan.points)
    val headText =
      buildString {
        append(stringResource(R.string.route_summary_dist_dur, kmText, durText))
        // The dot is written here: Android drops the space a text of the resources starts with.
        if (elevGain != null) append(" · ").append(stringResource(R.string.route_summary_elev, elevGain.first, elevGain.second))
      }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Text(headText, color = VigieColors.Text, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
      if (plan.canSave) {
        SmallPill(stringResource(R.string.route_save_action), false, enabled = !route.pathOutdated) {
          // The answer of a try left meanwhile is not said of this one.
          saveError = null
          showSaveDialog = true
        }
      }
    }
    // Not while it is calculated again: the panel above says so.
    if (plan.canSave && route.pathOutdated && !route.loadingPlan) {
      Text(
        stringResource(RouteFormat.outdatedRes(plan)),
        color = VigieColors.Text2,
        fontSize = 12.sp,
        lineHeight = 15.sp,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
      )
    }

    // Weather metrics for active slot
    val shown = route.shownSamples
    if (shown.isNotEmpty()) {
      val temps = shown.mapNotNull { it.tempC }
      val minT = temps.minOrNull()
      val maxT = temps.maxOrNull()
      val maxRain = shown.mapNotNull { it.rainMmH }.maxOrNull()
      val maxGust = shown.mapNotNull { it.gustKmh }.maxOrNull()
      val hasHail = shown.any { RouteMath.isHail(it.hailKgM2, route.weather?.hailSmallKgM2 ?: RouteMath.HAIL_SMALL_KG_M2) }
      val hasUnknown = shown.any { it.risk == RouteRiskLevel.UNKNOWN }

      val metrics = buildList {
        if (minT != null && maxT != null) {
          add(stringResource(R.string.route_summary_temp, RouteFormat.tempRange(minT, maxT)))
        }
        if (maxRain != null) {
          add(stringResource(R.string.route_summary_rain, RouteFormat.rainRate(maxRain)))
        }
        if (maxGust != null) {
          add(stringResource(R.string.route_summary_gust, Words.kmh(maxGust)))
        }
        if (hasHail) add(stringResource(R.string.route_summary_hail))
      }
      if (metrics.isNotEmpty()) {
        Text(metrics.joinToString(" · "), color = VigieColors.Text2, fontSize = 12.5.sp)
      }
      if (hasUnknown) {
        Text(stringResource(R.string.route_summary_unknown), color = VigieColors.Text3, fontSize = 11.5.sp)
      }
    }

    // Official warnings intersected along corridor (verbatim headline)
    val warnings = route.weather?.warnings.orEmpty()
    if (warnings.isNotEmpty()) {
      warnings.take(2).map { it.inAppLanguage() }.forEach { w ->
        WarningLine(warningWords(w), w.level, 12f, maxLines = 2)
      }
    }

    // 30-min comparative timeline strip (zero extra API calls)
    val window = route.window
    if (window != null && window.slots.isNotEmpty()) {
      val rainResText = resolutionLabel(window.rainResolution)
      val gustResText = resolutionLabel(window.gustResolution)
      Text(
        "${stringResource(R.string.route_window_title)} · ${stringResource(R.string.route_window_res, rainResText, gustResText)}",
        color = VigieColors.Text3,
        fontSize = 11.sp,
      )
      Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        window.slots.forEach { slot ->
          WindowSlotChip(
            slot = slot,
            selected = slot.deltaMin == route.selectedDeltaMin,
            best = slot.deltaMin == window.bestDeltaMin,
            onClick = { viewModel.selectWindowSlot(slot.deltaMin) },
          )
        }
      }
      if (window.allIncomplete) {
        Text(stringResource(R.string.route_window_incomplete), color = VigieColors.Warning, fontSize = 11.5.sp)
      }
    }

    // Collapsible source credits
    val weatherCredit = route.weather?.attribution?.takeIf { it.isNotBlank() } ?: "Météo-France / Open-Meteo"
    Text(
      text = "${stringResource(R.string.route_credits_toggle)} ${if (showCredits) "▾" else "▸"}",
      color = VigieColors.Text2,
      fontSize = 11.sp,
      fontWeight = FontWeight.Medium,
      modifier = Modifier.clickable { showCredits = !showCredits }.padding(vertical = 2.dp),
    )
    if (showCredits) {
      Box(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState())) {
        Text(
          stringResource(R.string.route_credits_combined, weatherCredit),
          color = VigieColors.Text3,
          fontSize = 10.5.sp,
          lineHeight = 13.sp,
        )
      }
    }
  }

  if (showSaveDialog) {
    RouteSaveDialog(
      defaultName =
        listOfNotNull(
            route.waypoints.firstOrNull()?.label?.let(RouteFormat::townOf)?.takeIf { it.isNotBlank() },
            route.waypoints.lastOrNull()?.label?.let(RouteFormat::townOf)?.takeIf { it.isNotBlank() },
          )
          .joinToString(" → ")
          .ifBlank { stringResource(R.string.route_chip) },
      signedIn = PhoneAccount.signedIn(context),
      canNotify = VigieNotifications.available(context),
      saving = saving,
      error = saveError,
      onDismiss = {
        showSaveDialog = false
        saveError = null
      },
      onSave = { name, schedule ->
        saving = true
        saveError = null
        scope.launch {
          // What goes wrong is said in the window itself: a note of the map stays hidden behind it.
          try {
            val sessionToken = PhoneAccount.session(context).token
            val bearer = sessionToken ?: PhoneBells.ensureRouteDevice(context)
            if (bearer == null) {
              saveError = resources.getString(R.string.route_save_no_notify)
              return@launch
            }
            viewModel
              .saveCurrentRoute(name, schedule, bearer) { if (sessionToken == null) PhoneBells.renewRouteDevice(context) else null }
              .getOrThrow()
            if (sessionToken == null) PhoneBells.routeSaved(context)
            onNote(resources.getString(R.string.route_save_ok))
            showSaveDialog = false
          } catch (err: CancellationException) {
            throw err
          } catch (err: ApiException) {
            // The registration of the phone was refused (too many tries, a full server).
            saveError = PhoneBells.describe(err)
          } catch (err: Exception) {
            saveError = resources.getString(RouteFormat.saveErrorRes(err, PhoneAccount.signedIn(context)))
          } finally {
            saving = false
          }
        }
      },
    )
  }
}

/** The title a warning came with, else its own event, else its hazard and its level (« YELLOW » was shown as it is). */
internal fun warningWords(w: RouteWarning): String =
  w.headline?.takeIf { it.isNotBlank() } ?: w.event?.takeIf { it.isNotBlank() } ?: Vigil.plainTitle(w.phenomenon, w.level)

/**
 * An official warning on the way: its sign in the colour of its level, then its words. The sign is a picture: a phone set to
 * high contrast text writes every letter black or white, and « ⚠ » with them.
 */
@Composable
private fun WarningLine(words: String, level: String?, size: Float, maxLines: Int = Int.MAX_VALUE) {
  val colour = if (level in listOf("YELLOW", "ORANGE", "RED")) VigieColors.warning(level) else VigieColors.Warning
  Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    Icon(painterResource(R.drawable.ic_warning), contentDescription = null, tint = colour, modifier = Modifier.padding(top = 1.dp).size(14.dp))
    Text(words, color = colour, fontSize = size.sp, fontWeight = FontWeight.SemiBold, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
private fun WindowSlotChip(
  slot: RouteWindowSlot,
  selected: Boolean,
  best: Boolean,
  onClick: () -> Unit,
) {
  val offsetS = TimeZone.getDefault().getOffset(slot.departureUtc * 1000) / 1000
  val clockStr = Words.clock(slot.departureUtc, offsetS)
  val borderColor =
    when {
      selected -> chosenEdge
      best -> VigieColors.Good
      else -> VigieColors.GlassBorder
    }
  val bg = if (selected) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.04f)
  val dotColor =
    when {
      slot.worstRisk == RouteRiskLevel.HIGH -> Color(0xFFEF4444)
      slot.worstRisk == RouteRiskLevel.MODERATE -> Color(0xFFF59E0B)
      slot.incomplete -> Color(0xFF94A3B8)
      else -> Color(0xFF22C55E)
    }
  Column(
    Modifier.clip(RoundedCornerShape(8.dp))
      .background(bg)
      .border(1.dp, borderColor, RoundedCornerShape(8.dp))
      .clickable(onClick = onClick)
      .padding(horizontal = 9.dp, vertical = 6.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
      Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
      Text(
        if (best) "${stringResource(R.string.route_window_best)} $clockStr" else clockStr,
        color = if (selected) chosenWords else VigieColors.Text,
        fontSize = 12.sp,
        fontWeight = if (selected || best) FontWeight.Bold else FontWeight.Medium,
      )
    }
    val sub =
      if (slot.incomplete) stringResource(R.string.route_window_incomplete)
      else RouteFormat.windowSlotMetric(slot)
    if (sub != null) {
      Text(sub, color = VigieColors.Text3, fontSize = 10.5.sp)
    }
  }
}

@Composable
internal fun RouteStopBody(index: Int, viewModel: SeaMapViewModel) {
  val routeState by viewModel.route.collectAsStateWithLifecycle()
  val sample = routeState.plan?.samples?.firstOrNull { it.index == index } ?: return
  val weather = routeState.shownSamples.firstOrNull { it.index == index } ?: routeState.weather?.samples?.firstOrNull { it.index == index }
  val hailSmall = routeState.weather?.hailSmallKgM2 ?: RouteMath.HAIL_SMALL_KG_M2
  val now = weather?.timeUtc ?: (routeState.departureUtc + sample.offsetS)
  val offsetS = TimeZone.getDefault().getOffset(now * 1000) / 1000
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Text(
      stringResource(R.string.route_stop_title, Words.clock(now, offsetS)),
      color = VigieColors.Text,
      fontSize = 15.sp,
      fontWeight = FontWeight.Bold,
    )
    Text(
      stringResource(R.string.route_stop_km, RouteFormat.stopKm(sample.distM)),
      color = VigieColors.Text3,
      fontSize = 12.5.sp,
    )
    weather?.elevationCorrectedM?.let { ele ->
      Text(stringResource(R.string.route_stop_elev, ele), color = VigieColors.Accent, fontSize = 12.5.sp)
    }
    weather?.tempC?.let { temp ->
      Text(RouteFormat.temp(temp), color = VigieColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
    val rainTxt =
      weather?.rainMmH?.let(RouteFormat::rainRate)
        ?: stringResource(R.string.route_stop_unavailable)
    Text(stringResource(R.string.route_stop_rain, RouteFormat.withSource(rainTxt, weather?.rainSource)), color = VigieColors.Text2, fontSize = 13.sp)
    val gustTxt = weather?.gustKmh?.let(Words::kmh) ?: stringResource(R.string.route_stop_unavailable)
    Text(stringResource(R.string.route_stop_gust, RouteFormat.withSource(gustTxt, weather?.gustSource)), color = VigieColors.Text2, fontSize = 13.sp)
    weather?.hailKgM2?.takeIf { RouteMath.isHail(it, hailSmall) }?.let { hail ->
      Text(stringResource(R.string.route_stop_hail, RouteFormat.hail(hail)), color = VigieColors.Warning, fontSize = 13.sp)
    }
    weather?.warnings?.map { it.inAppLanguage() }?.forEach { w ->
      WarningLine(warningWords(w), w.level, 12.5f)
    }
  }
}

@Composable
internal fun RouteImportConfirmDialog(
  route: SeaMapViewModel.RouteUi,
  viewModel: SeaMapViewModel,
) {
  val pending = route.pendingImport ?: return
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var waypoints by remember(pending) { mutableStateOf(pending.waypoints) }
  var profile by remember(pending) { mutableStateOf(pending.profile ?: route.profile) }

  val askLoc =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      if (ok) {
        scope.launch {
          val loc = Locator.locate(context)
          viewModel.confirmImport(waypoints, profile, loc?.let { it.latitude to it.longitude })
        }
      }
    }

  AlertDialog(
    onDismissRequest = viewModel::dismissPendingImport,
    containerColor = VigieColors.Bar,
    title = { Text(stringResource(R.string.route_import_title), color = VigieColors.Text, fontWeight = FontWeight.Bold) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pending.singlePlace) {
          Text(stringResource(R.string.route_import_single_hint), color = VigieColors.Text2, fontSize = 12.5.sp)
        }
        if (pending.unresolvedLabels.isNotEmpty()) {
          Text(stringResource(R.string.route_import_unresolved), color = VigieColors.Warning, fontSize = 12.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          ProfileChip(RouteProfile.CAR, R.drawable.ic_car, R.string.route_profile_car, profile == RouteProfile.CAR, Modifier.weight(1f)) {
            profile = RouteProfile.CAR
          }
          ProfileChip(RouteProfile.BIKE, R.drawable.ic_bike, R.string.route_profile_bike, profile == RouteProfile.BIKE, Modifier.weight(1f)) {
            profile = RouteProfile.BIKE
          }
          ProfileChip(RouteProfile.FOOT, R.drawable.ic_walk, R.string.route_profile_foot, profile == RouteProfile.FOOT, Modifier.weight(1f)) {
            profile = RouteProfile.FOOT
          }
        }
        if (profile == RouteProfile.BIKE) {
          Text(stringResource(R.string.route_bike_notice), color = VigieColors.Text3, fontSize = 11.5.sp)
        }
        waypoints.forEachIndexed { idx, wp ->
          val text =
            when {
              wp.isHere -> stringResource(R.string.route_here)
              !wp.label.isNullOrBlank() -> wp.label
              else -> String.format(Locale.ROOT, "%.4f, %.4f", wp.lat, wp.lon)
            }
          OutlinedTextField(
            value = text,
            onValueChange = { nextLabel ->
              waypoints = waypoints.mapIndexed { i, item ->
                if (i == idx) item.copy(label = nextLabel, isHere = false) else item
              }
            },
            label = {
              Text(
                when (idx) {
                  0 -> stringResource(R.string.route_start_hint)
                  waypoints.lastIndex -> stringResource(R.string.route_end_hint)
                  else -> stringResource(R.string.route_stop_hint, idx)
                },
                color = VigieColors.Text3,
              )
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          val needsHere = waypoints.any { it.isHere }
          if (needsHere && !Locator.granted(context)) {
            askLoc.launch(Locator.PERMISSION)
          } else {
            scope.launch {
              val coords = if (needsHere) Locator.locate(context)?.let { it.latitude to it.longitude } else null
              viewModel.confirmImport(waypoints, profile, coords)
            }
          }
        }
      ) {
        Text(stringResource(R.string.route_import_confirm), color = VigieColors.Accent, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = viewModel::dismissPendingImport) {
        Text(stringResource(R.string.route_import_cancel), color = VigieColors.Text3)
      }
    },
  )
}

@Composable
private fun RouteSaveDialog(
  defaultName: String,
  signedIn: Boolean,
  canNotify: Boolean,
  saving: Boolean,
  error: String?,
  onDismiss: () -> Unit,
  onSave: (String, RouteSchedule?) -> Unit,
) {
  val context = LocalContext.current
  var name by remember { mutableStateOf(defaultName.take(60)) }
  var time by remember { mutableStateOf("08:00") }
  var lead by remember { mutableIntStateOf(45) }
  var skipHolidays by remember { mutableStateOf(false) }
  var quietAllowed by remember { mutableStateOf(false) }
  var suggestWindow by remember { mutableStateOf(true) }
  var enableAlert by remember { mutableStateOf(true) }

  val askPerm =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
      // Proceed even if denied or allowed; device provisioning handles availability cleanly.
      val sched =
        if (enableAlert) {
          RouteSchedule(
            direction = RouteDirection.OUTBOUND,
            enabled = true,
            weekdays = listOf(1, 2, 3, 4, 5),
            skipFrHolidays = skipHolidays,
            departureLocalTime = time.trim().ifEmpty { "08:00" },
            timeZone = TimeZone.getDefault().id,
            leadMinutes = lead,
            suggestWindow30m = suggestWindow,
            allowDuringQuietHours = quietAllowed,
          )
        } else null
      onSave(name.trim().ifEmpty { defaultName }, sched)
    }

  AlertDialog(
    onDismissRequest = onDismiss,
    containerColor = VigieColors.Bar,
    title = { Text(stringResource(R.string.route_save_title), color = VigieColors.Text, fontWeight = FontWeight.Bold) },
    text = {
      Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!signedIn) {
          Text(stringResource(R.string.routes_anonymous_warning), color = VigieColors.Warning, fontSize = 12.sp, lineHeight = 15.sp)
        }
        OutlinedTextField(
          value = name,
          onValueChange = { name = it.take(60) },
          label = { Text(stringResource(R.string.route_save_name), color = VigieColors.Text3) },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
          Text(stringResource(R.string.route_save_enable_alert), color = VigieColors.Text, fontSize = 13.sp, modifier = Modifier.weight(1f))
          Switch(checked = enableAlert, onCheckedChange = { enableAlert = it })
        }
        if (enableAlert) {
          OutlinedTextField(
            value = time,
            onValueChange = { time = it.take(5) },
            label = { Text(stringResource(R.string.route_save_time), color = VigieColors.Text3) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          Text(stringResource(R.string.route_save_lead, lead), color = VigieColors.Text2, fontSize = 12.sp)
          Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(30, 45, 60, 90).forEach { m ->
              SmallPill(RouteFormat.duration(m * 60), lead == m) { lead = m }
            }
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = skipHolidays, onCheckedChange = { skipHolidays = it })
            Text(stringResource(R.string.route_save_holidays), color = VigieColors.Text2, fontSize = 12.5.sp)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = quietAllowed, onCheckedChange = { quietAllowed = it })
            Text(stringResource(R.string.route_save_quiet), color = VigieColors.Text2, fontSize = 12.5.sp)
          }
          Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = suggestWindow, onCheckedChange = { suggestWindow = it })
            Text(stringResource(R.string.route_save_window), color = VigieColors.Text2, fontSize = 12.5.sp)
          }
        }
        if (error != null) {
          // The window scrolls: the reason comes into sight by itself, and a screen reader says it.
          val sight = remember { BringIntoViewRequester() }
          LaunchedEffect(error) { sight.bringIntoView() }
          Text(
            error,
            color = VigieColors.Warning,
            fontSize = 13.sp,
            modifier = Modifier.bringIntoViewRequester(sight).semantics { liveRegion = LiveRegionMode.Polite },
          )
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = !saving,
        onClick = {
          if (!signedIn && canNotify && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(context)) {
            askPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
          } else {
            val sched =
              if (enableAlert) {
                RouteSchedule(
                  direction = RouteDirection.OUTBOUND,
                  enabled = true,
                  weekdays = listOf(1, 2, 3, 4, 5),
                  skipFrHolidays = skipHolidays,
                  departureLocalTime = time.trim().ifEmpty { "08:00" },
                  timeZone = TimeZone.getDefault().id,
                  leadMinutes = lead,
                  suggestWindow30m = suggestWindow,
                  allowDuringQuietHours = quietAllowed,
                )
              } else null
            onSave(name.trim().ifEmpty { defaultName }, sched)
          }
        }
      ) {
        Text(stringResource(R.string.route_save_confirm), color = VigieColors.Accent, fontWeight = FontWeight.Bold)
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.route_import_cancel), color = VigieColors.Text3)
      }
    },
  )
}

@Composable
private fun ProfileChip(
  profile: RouteProfile,
  iconRes: Int,
  labelRes: Int,
  selected: Boolean,
  modifier: Modifier = Modifier,
  onClick: () -> Unit,
) {
  val shape = RoundedCornerShape(8.dp)
  Row(
    modifier
      .clip(shape)
      .background(if (selected) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.05f))
      .border(1.dp, if (selected) chosenEdge else VigieColors.GlassBorder, shape)
      .clickable(onClick = onClick)
      .padding(horizontal = 8.dp, vertical = 7.dp),
    horizontalArrangement = Arrangement.Center,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(iconRes), null, tint = if (selected) chosenWords else VigieColors.Text2, modifier = Modifier.size(16.dp))
    Spacer(Modifier.width(5.dp))
    Text(
      stringResource(labelRes),
      color = if (selected) chosenWords else VigieColors.Text2,
      fontSize = 12.sp,
      fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
      maxLines = 1,
    )
  }
}

@Composable
private fun SmallPill(
  label: String,
  selected: Boolean,
  iconRes: Int? = null,
  iconOnly: Boolean = false,
  enabled: Boolean = true,
  onClick: () -> Unit,
) {
  val shape = RoundedCornerShape(12.dp)
  // Greyed as the chips of the alerts' sheets.
  val ink = if (selected) chosenWords else if (enabled) VigieColors.Text2 else VigieColors.Text3.copy(alpha = 0.7f)
  Row(
    Modifier.clip(shape)
      .background(if (selected) chosenEdge.copy(alpha = CHOSEN_VEIL) else VigieColors.Ink.copy(alpha = 0.06f))
      .border(1.dp, if (selected) chosenEdge else VigieColors.GlassBorder, shape)
      .clickable(enabled = enabled, onClick = onClick)
      .padding(horizontal = 9.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    if (iconRes != null) {
      Icon(
        painterResource(iconRes),
        contentDescription = if (iconOnly) label else null,
        tint = ink,
        modifier = Modifier.size(if (iconOnly) 18.dp else 13.dp),
      )
    }
    if (!iconOnly) Text(label, color = ink, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
  }
}

@Composable
private fun resolutionLabel(res: CriterionResolution): String =
  when (res) {
    CriterionResolution.MIN_5 -> stringResource(R.string.route_res_5m)
    CriterionResolution.MIN_15 -> stringResource(R.string.route_res_15m)
    CriterionResolution.MIN_60 -> stringResource(R.string.route_res_60m)
    CriterionResolution.MIXED -> stringResource(R.string.route_res_mixed)
  }

private fun computeGainLoss(points: List<fr.auxfilsdesidees.vigie.data.RoutePoint3D>): Pair<Int, Int>? {
  var hasEle = false
  var gain = 0.0
  var loss = 0.0
  var prevEle: Double? = null
  for (pt in points) {
    val e = pt.eleM ?: continue
    hasEle = true
    prevEle?.let { p ->
      val d = e - p
      if (d > 0) gain += d else loss += -d
    }
    prevEle = e
  }
  return if (!hasEle) null else gain.roundToInt() to loss.roundToInt()
}

internal data class RouteCameraPadding(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * Computes asymmetric pixel padding for `CameraUpdateFactory.newLatLngBounds` so a fitted route stays
 * visible between the top route header and bottom summary sheet without collapsing the viewport on short screens.
 */
internal fun computeRouteCameraPadding(
  mapWidthPx: Int,
  mapHeightPx: Int,
  topOverlayPx: Int,
  bottomOverlayPx: Int,
  sideMarginPx: Int,
  verticalGapPx: Int,
): RouteCameraPadding {
  val safeW = mapWidthPx.coerceAtLeast(1)
  val safeH = mapHeightPx.coerceAtLeast(1)
  val maxSide = (safeW * 0.25f).toInt().coerceAtLeast(0)
  val side = sideMarginPx.coerceIn(0, maxSide)
  val desiredTop = topOverlayPx.coerceAtLeast(0) + verticalGapPx.coerceAtLeast(0)
  val desiredBottom = bottomOverlayPx.coerceAtLeast(0) + verticalGapPx.coerceAtLeast(0)
  val maxVertical = (safeH * 0.72f).toInt().coerceAtLeast(0)
  val totalVertical = desiredTop + desiredBottom
  val (top, bottom) =
    if (totalVertical <= maxVertical || totalVertical == 0) {
      desiredTop to desiredBottom
    } else {
      val scale = maxVertical.toFloat() / totalVertical.toFloat()
      (desiredTop * scale).toInt() to (desiredBottom * scale).toInt()
    }
  return RouteCameraPadding(left = side, top = top, right = side, bottom = bottom)
}

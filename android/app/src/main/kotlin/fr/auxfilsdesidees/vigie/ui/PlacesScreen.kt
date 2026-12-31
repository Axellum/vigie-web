package fr.auxfilsdesidees.vigie.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.material3.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Bell
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.notify.AccountState
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.map.RouteFormat
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.launch

/**
 * « Mes lieux », in the settings (sketch A, chosen by the author): the followed places (touch one to show it, drag it by its handle,
 * cross to stop following it), « Ajouter un lieu » by name or position, then the spots of the shown place (the star
 * marks the one drawn in the frise) and the nearest other spots to add.
 */
@Composable
internal fun PlacesScreen(
  viewModel: HomeViewModel,
  nearby: NearbyViewModel? = null,
  routeStore: RouteStore? = null,
  routeRepository: RouteRepository? = null,
  onOpenRoute: (SavedRoute, RouteDirection) -> Unit = { _, _ -> },
  onBack: () -> Unit,
) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val catalogue by viewModel.catalogue.collectAsStateWithLifecycle()
  val bells by viewModel.bells.collectAsStateWithLifecycle()
  val nearbyReads = nearby?.reads?.collectAsStateWithLifecycle()?.value.orEmpty()
  val keptNearby = nearby?.kept?.collectAsStateWithLifecycle()?.value.orEmpty()
  val savedRoutes = routeStore?.routes?.collectAsStateWithLifecycle()?.value.orEmpty()
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  // A build without a Firebase config (the CI's) has no bell at all.
  val canNotify = remember { VigieNotifications.available(context) }
  LaunchedEffect(Unit) {
    viewModel.loadCatalogue()
    if (canNotify) viewModel.openBells()
    if (routeStore != null && routeRepository != null) {
      val bearer = PhoneAccount.session(context).token ?: PhoneBells.secret(context)
      if (bearer != null) {
        runCatching { routeRepository.listSavedRoutes(bearer) }.getOrNull()?.let(routeStore::replaceAll)
      }
    }
  }
  var adding by rememberSaveable { mutableStateOf(false) }
  // The place whose name and picture are being changed (its key), null when none.
  var editing by rememberSaveable { mutableStateOf<String?>(null) }
  // The place whose cross was touched: it goes only once confirmed.
  var removing by rememberSaveable { mutableStateOf<String?>(null) }
  var exists by remember { mutableStateOf(false) }
  val choices = app.choices

  // The bells: the window of a place's bell, then Android's permission (Android 13 and later) when a bell turns on.
  var bellFor by rememberSaveable { mutableStateOf<Int?>(null) }
  var waiting by remember { mutableStateOf<Pair<Int, Bell>?>(null) }
  var denied by rememberSaveable { mutableStateOf(false) }
  val askPermission =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
      val (index, bell) = waiting ?: return@rememberLauncherForActivityResult
      waiting = null
      denied = !ok
      if (ok) viewModel.setBell(index, bell)
    }

  fun chooseBell(index: Int, bell: Bell?) {
    bellFor = null
    if (bell != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !VigieNotifications.allowed(context)) {
      waiting = index to bell
      askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      denied = false
      viewModel.setBell(index, bell)
    }
  }

  // Vigie account: available even without Firebase notifications; syncs FCM token, account places and routes when signed in.
  val account: AccountViewModel = viewModel {
    val appCtx = context.applicationContext
    AccountViewModel(
      session = PhoneAccount.session(appCtx),
      describe = { err -> PhoneAccount.describe(appCtx, err) },
      localPlaces = viewModel::savedPlaces,
      applyPlaces = viewModel::applyAccountPlaces,
      deviceSecret = { PhoneBells.secret(appCtx) },
      onRemoteRoutes = { list -> routeStore?.replaceAll(list) },
    )
  }
  val accountUi by account.ui.collectAsStateWithLifecycle()
  LaunchedEffect(account) { account.open() }

  SkyPage {
    SettingsHead(R.string.places_title, onBack)

    Section(stringResource(R.string.places_header))
    Glass {
      OrderedRows(choices.places, { it.key }, { it.place.label }, viewModel::movePlace) { i, f ->
        val shown = i == choices.current
        Row(
          Modifier.fillMaxWidth()
            .chosen(shown)
            .clickable { viewModel.select(i) }
            .heightIn(min = 56.dp)
            .padding(start = 10.dp, top = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(painterResource(placeIcon(f)), contentDescription = null, tint = placeTint(f), modifier = Modifier.size(20.dp))
          Spacer(Modifier.width(10.dp))
          Column(Modifier.weight(1f)) {
            Text(f.place.label, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
            val where = listOfNotNull(placeSub(f), if (shown) stringResource(R.string.place_shown) else null).joinToString(" · ")
            Text(where, color = if (shown) chosenWords else VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
            // The bell and the buttons on their own line: beside the name, they left it so little room that « Brest » was cut in two.
            // The place « Ici » has the phone's name and picture.
            val named = !f.place.here
            val several = choices.places.size > 1
            if (canNotify || named || several) {
              Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (canNotify) BellPill(f.bell, f.place.label) { bellFor = i }
                Spacer(Modifier.weight(1f))
                if (named) {
                  IconButton(onClick = { editing = f.key }) {
                    Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.place_edit, f.place.label), tint = VigieColors.Text3, modifier = Modifier.size(20.dp))
                  }
                }
                if (several) {
                  IconButton(onClick = { removing = f.key }) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.place_remove, f.place.label), tint = VigieColors.Text3)
                  }
                }
              }
            }
          }
        }
      }
    }
    Text(stringResource(R.string.places_hint), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
    removing?.let { key ->
      val index = choices.places.indexOfFirst { it.key == key }
      if (index < 0) {
        removing = null
      } else {
        RemovePlaceDialog(
          choices.places[index].place.label,
          onConfirm = {
            removing = null
            viewModel.removePlace(index)
            account.syncPlacesQuietly()
          },
          onClose = { removing = null },
        )
      }
    }
    editing?.let { key ->
      choices.places.firstOrNull { it.key == key }?.let { f -> PlaceNameDialog(f, { name, icon -> viewModel.markPlace(f.key, name, icon) }) { editing = null } } ?: run { editing = null }
    }

    if (!adding) {
      AccentAction(R.drawable.ic_add, stringResource(R.string.place_add)) { adding = true }
    } else {
      Glass {
        PlaceSearch(viewModel, picked = null) { place, skiAreaId ->
          val spots =
            if (skiAreaId != null) emptyList()
            else (catalogue as? CatalogueState.Ready)?.spots?.let { Geo.suggested(it, place.lat, place.lon) }.orEmpty()
          if (viewModel.addPlace(place, spots)) {
            account.syncPlacesQuietly()
            if (skiAreaId != null) {
              nearby?.keep(skiAreaId)
              nearby?.askArea(skiAreaId)
            }
            adding = false
            exists = false
            viewModel.clearSearch()
          } else if (skiAreaId != null) {
            nearby?.keep(skiAreaId)
            nearby?.askArea(skiAreaId)
            adding = false
            exists = false
            viewModel.clearSearch()
          } else {
            exists = true
          }
        }
        if (exists) Text(stringResource(R.string.place_exists), color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.place_add_hint), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
      }
    }

    if (canNotify) {
      NotificationsSection(bells, choices.belled.size, choices.belled.all { it.bell == Bell.RED }, denied, viewModel::testBell)
      bellFor?.let { i ->
        choices.places.getOrNull(i)?.let { f -> BellDialog(f.place.label, f.bell, onChoose = { chooseBell(i, it) }, onClose = { bellFor = null }) }
      }
    }

    if (routeStore != null) {
      RegularRoutesSection(
        routes = savedRoutes,
        signedIn = accountUi.state is AccountState.SignedIn,
        onOpenRoute = onOpenRoute,
        onToggleSchedule = { saved, sched ->
          val repo = routeRepository ?: return@RegularRoutesSection
          scope.launch {
            val bearer = PhoneAccount.session(context).token ?: PhoneBells.secret(context) ?: return@launch
            val updated = runCatching { repo.upsertSchedule(bearer, saved.id, sched.copy(enabled = !sched.enabled)) }.getOrNull()
            if (updated != null) routeStore.upsert(updated)
          }
        },
        onDeleteRoute = { saved ->
          val repo = routeRepository ?: return@RegularRoutesSection
          scope.launch {
            val bearer = PhoneAccount.session(context).token ?: PhoneBells.secret(context)
            val updated = if (bearer != null) runCatching { repo.deleteRoute(bearer, saved.id) }.getOrNull() else null
            if (updated != null) routeStore.replaceAll(updated)
            else routeStore.remove(saved.id)
          }
        },
      )
    }

    AccountSection(
      ui = accountUi,
      canNotify = canNotify,
      onCredentialSignIn = account::signInWithCredentialManager,
      onStartEmailCode = account::startEmailCode,
      onVerifyEmailCode = account::verifyEmailCode,
      onCancelEmailStep = account::cancelEmailStep,
      onAddPasskey = account::addPasskey,
      onRedeemCode = account::redeemCode,
      onSyncPlaces = account::syncPlacesNow,
      onTestPush = account::testPush,
      onSignOut = account::signOut,
    )

    val f = choices.currentPlace ?: return@SkyPage
    val areasAsk = nearby?.let { NearbyReader.areas(it.baseUrl, f.place.lat, f.place.lon) }
    LaunchedEffect(nearby, areasAsk?.first) {
      if (nearby != null && areasAsk != null) nearby.ask(areasAsk, 24 * 60 * 60L, NearbyParser::areas)
    }
    val nearbyAreas = areasAsk?.let { nearbyReads[it.first].of<Catalogue<SkiArea>>()?.items }.orEmpty()

    if (nearby != null && nearbyAreas.isNotEmpty()) {
      val keptHere = keptNearby.mapNotNull { id -> nearbyAreas.firstOrNull { it.id == id } }
      val otherAreas = nearbyAreas.filter { it.id !in keptNearby }
      Section(stringResource(R.string.ski_areas_header, Words.near(f.place.nearName)))
      Text(stringResource(R.string.ski_areas_hint), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
      if (f.spots.isNotEmpty()) {
        Text(stringResource(R.string.ski_areas_sea_hint), color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
      }
      Glass {
        if (keptHere.isEmpty()) Text(stringResource(R.string.ski_areas_none), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
        keptHere.forEach { area ->
          SkiAreaLine(area) {
            IconButton(onClick = { nearby.unkeep(area.id) }) {
              Icon(painterResource(R.drawable.ic_close), stringResource(R.string.spot_remove, area.name), tint = VigieColors.Text3)
            }
          }
        }
      }
      if (otherAreas.isNotEmpty()) {
        var shownAreas by rememberSaveable(f.key, "ski") { mutableIntStateOf(ADD_STEP) }
        Section(stringResource(R.string.ski_areas_add_header, Words.near(f.place.nearName)))
        Glass {
          otherAreas.take(shownAreas).forEach { area ->
            SkiAreaLine(area) {
              IconButton(onClick = {
                nearby.keep(area.id)
                nearby.askArea(area.id)
              }) {
                Icon(painterResource(R.drawable.ic_add), stringResource(R.string.spot_add, area.name), tint = VigieColors.Accent)
              }
            }
          }
        }
        if (otherAreas.size > shownAreas) {
          TextButton(onClick = { shownAreas += ADD_STEP }) { Text(stringResource(R.string.spots_more), color = VigieColors.Accent) }
        }
      }
      Credits(stringResource(R.string.credits_ski_areas))
    }

    // Far from the sea, no spot is « near » the place (457 km for Bron): nothing followed, their distance on a button first.
    val farKm = (catalogue as? CatalogueState.Ready)?.spots?.let { Geo.farKm(it, f.place.lat, f.place.lon) }
    var showFarSpots by rememberSaveable(f.key) { mutableStateOf(false) }
    val near = if (farKm != null) "" else Words.near(f.place.nearName)
    if (farKm != null && f.spots.isEmpty() && !showFarSpots) {
      TextButton(onClick = { showFarSpots = true }) {
        Text(stringResource(R.string.spots_show_far, Words.km(farKm)), color = VigieColors.Text2)
      }
    } else {
      val bySpot = (catalogue as? CatalogueState.Ready)?.spots?.associateBy { it.id }.orEmpty()
      Section(stringResource(R.string.spots_header, near).trim())
      Text(stringResource(R.string.spots_star_hint), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
      Glass {
        if (f.spots.isEmpty()) Text(stringResource(R.string.spots_none), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
        OrderedRows(f.spots, { it }, { bySpot[it]?.name ?: it }, viewModel::moveSpot) { k, id ->
          val spot = bySpot[id]
          val name = spot?.name ?: id
          SpotLine(spot, name, f.place) {
            val starred = k == 0
            // A curve, not a star: the star means « suivi », on the sea map (the author's choice of 28/11/2026).
            IconButton(onClick = { viewModel.star(id) }) {
              Icon(
                painterResource(R.drawable.ic_frise),
                stringResource(if (starred) R.string.spot_starred else R.string.spot_star, name),
                tint = if (starred) chosenEdge else VigieColors.Text3.copy(alpha = 0.55f),
              )
            }
            IconButton(onClick = { viewModel.unfollow(id) }) {
              Icon(painterResource(R.drawable.ic_close), stringResource(R.string.spot_remove, name), tint = VigieColors.Text3)
            }
          }
        }
      }

      Section(stringResource(R.string.spots_add_header, near).trim())
      when (val c = catalogue) {
        CatalogueState.Idle,
        CatalogueState.Loading -> Text(stringResource(R.string.spots_loading), color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
        is CatalogueState.Failed -> {
          Text(c.message, color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
          TextButton(onClick = { viewModel.loadCatalogue(force = true) }) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
        }
        is CatalogueState.Ready -> {
          var steps by rememberSaveable(f.key, showFarSpots) { mutableIntStateOf(if (showFarSpots) 1 else 0) }
          val others = Geo.nearest(c.spots, f.place.lat, f.place.lon).filter { it.first.id !in f.spots }
          val shownCount = Geo.listed(others.map { it.second }, steps, ADD_STEP)
          if (shownCount > 0) Glass {
            others.take(shownCount).forEach { (spot, _) ->
              SpotLine(spot, spot.name, f.place) {
                IconButton(onClick = { viewModel.follow(spot.id) }) {
                  Icon(painterResource(R.drawable.ic_add), stringResource(R.string.spot_add, spot.name), tint = VigieColors.Accent)
                }
              }
            }
          }
          if (others.size > shownCount) {
            TextButton(onClick = { steps++ }) { Text(stringResource(R.string.spots_more), color = VigieColors.Accent) }
          }
        }
      }
      Credits(stringResource(R.string.credits_sea))
    }
  }
}

private const val ADD_STEP = 6

/**
 * The place search, shared by the settings and the first launch: a field (the site's search, two letters at least),
 * its answers, and « Utiliser ma position » (the coarse permission, asked only when touched). [picked] is highlighted.
 */
@Composable
internal fun PlaceSearch(viewModel: HomeViewModel, picked: Place?, onPick: (Place, String?) -> Unit) {
  val search by viewModel.search.collectAsStateWithLifecycle()
  var text by rememberSaveable { mutableStateOf(search.query) }
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val focus = LocalFocusManager.current
  val keyboard = LocalSoftwareKeyboardController.current
  var locating by remember { mutableStateOf(false) }
  var locateError by remember { mutableStateOf<Int?>(null) }
  val myPosition = stringResource(R.string.my_position)
  val current = search.query == text

  // The keyboard hid the answers: once they come, the page moves until the field is at its top and they are between the two.
  val page = LocalPageScroll.current
  val bar = WindowInsets.safeDrawing.getTop(LocalDensity.current)
  val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
  var field by remember { mutableStateOf<LayoutCoordinates?>(null) }
  var typing by remember { mutableStateOf(false) }
  LaunchedEffect(page, typing, search.hits) {
    if (page == null || !typing || search.hits.isEmpty()) return@LaunchedEffect
    // The page is as long as its new answers from the next frame on only.
    repeat(2) { withFrameNanos {} }
    field?.takeIf { it.isAttached }?.let { page.animateScrollBy(it.positionInRoot().y - bar - gap) }
  }

  // A place chosen: the keyboard goes away, so the next step (« Suivant », the spots) is in sight.
  fun pick(place: Place, skiAreaId: String? = null) {
    focus.clearFocus()
    keyboard?.hide()
    onPick(place, skiAreaId)
  }

  fun locate() {
    locating = true
    locateError = null
    scope.launch {
      val at = Locator.fix(context)
      locating = false
      if (at == null) {
        locateError = R.string.locate_none
      } else {
        viewModel.located(at.atUtc)
        pick(Place("", Geo.roundKm(at.lat), Geo.roundKm(at.lon), here = true))
      }
    }
  }
  val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) locate() else locateError = R.string.locate_denied }

  OutlinedTextField(
    value = text,
    onValueChange = {
      text = it
      viewModel.search(it)
    },
    modifier =
      Modifier.fillMaxWidth()
        .onGloballyPositioned { field = it }
        .onFocusChanged { typing = it.isFocused },
    singleLine = true,
    placeholder = { Text(stringResource(R.string.search_hint), color = VigieColors.Text3) },
    leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = VigieColors.Text3) },
    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search),
    shape = RoundedCornerShape(12.dp),
    colors =
      OutlinedTextFieldDefaults.colors(
        focusedTextColor = VigieColors.Text,
        unfocusedTextColor = VigieColors.Text,
        focusedBorderColor = VigieColors.Accent,
        unfocusedBorderColor = VigieColors.Rule,
        cursorColor = VigieColors.Accent,
        focusedContainerColor = VigieColors.Ink.copy(alpha = 0.06f),
        unfocusedContainerColor = VigieColors.Ink.copy(alpha = 0.06f),
      ),
  )
  when {
    text.trim().length == 1 -> Hint(stringResource(R.string.search_short))
    current && search.busy -> Hint(stringResource(R.string.search_busy))
    current && search.error != null -> Hint(search.error.orEmpty(), VigieColors.Warning)
    current && search.done && search.hits.isEmpty() -> Hint(stringResource(R.string.search_none))
  }
  if (current) {
    val hamlets = remember(search.hits) { namesakes(search.hits) }
    var allHamlets by remember(search.hits) { mutableStateOf(false) }
    search.hits.forEach { hit ->
      val chosen = picked != null && samePoint(picked, hit)
      if (allHamlets || chosen || hit !in hamlets) {
        HitLine(hit, chosen) { pick(Place(hit.name, hit.lat, hit.lon, Words.hitWhere(hit).ifEmpty { null }), hit.skiAreaId) }
      }
    }
    if (hamlets.isNotEmpty() && !allHamlets) {
      TextButton(onClick = { allHamlets = true }) {
        Text(stringResource(R.string.search_hamlets, hamlets.size, hamlets.first().name), color = VigieColors.Accent)
      }
    }
  }
  if (picked != null && picked.here) HitLine(PlaceHit(myPosition, null, null, picked.lat, picked.lon, null), true) {}

  AccentAction(R.drawable.ic_location, stringResource(if (locating) R.string.locating else R.string.locate)) {
    if (!locating) {
      if (Locator.granted(context)) locate() else ask.launch(Locator.PERMISSION)
    }
  }
  locateError?.let { Hint(stringResource(it), VigieColors.Warning) }
  if (picked?.here == true) Hint(stringResource(R.string.locate_follows))
  Credits(stringResource(R.string.credits_places))
  if (current && search.hits.any { it.skiAreaId != null }) Credits(stringResource(R.string.credits_ski_areas))
}

/**
 * The hamlets of the answers [hits] that have the name of a town among them, on one line until it is touched: « Bron » came six
 * times, the town then five hamlets. None for a single one, nor where no town has the name (« Hossegor »).
 */
internal fun namesakes(hits: List<PlaceHit>): List<PlaceHit> {
  val towns = hits.filter { it.commune == null && it.skiAreaId == null }.map { it.name.lowercase() }.toSet()
  return hits.filter { it.commune != null && it.name.lowercase() in towns }.takeIf { it.size > 1 }.orEmpty()
}

/** A chosen line: ringed in green over its veil, as every choice. */
private fun Modifier.chosen(on: Boolean): Modifier {
  val shape = RoundedCornerShape(12.dp)
  return if (!on) clip(shape) else chosenMark(true, shape)
}

private fun samePoint(p: Place, h: PlaceHit): Boolean = p.name == h.name && p.lat == h.lat && p.lon == h.lon

@Composable
private fun HitLine(hit: PlaceHit, selected: Boolean, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .chosen(selected)
      .clickable(onClick = onClick)
      .heightIn(min = 48.dp)
      .padding(horizontal = 10.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (hit.skiAreaId != null) {
      Icon(painterResource(R.drawable.ic_mountain), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(10.dp))
    }
    Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
      Text(hit.name, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      val where =
        if (hit.skiAreaId != null) {
          listOfNotNull(
            stringResource(R.string.ski_area_kind),
            Words.placeWhere(hit.region, hit.country).ifEmpty { null },
            Words.skiRange(hit.footM, hit.topM),
          )
        } else {
          listOf(Words.hitWhere(hit), hit.population?.takeIf { it > 0 }?.let(Words::population).orEmpty()).filter { it.isNotEmpty() }
        }
      if (where.isNotEmpty()) Text(where.joinToString(" · "), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
    }
  }
}

/** One ski area of the settings list: its name, heights, lift count and distance to the shown place. */
@Composable
private fun SkiAreaLine(area: SkiArea, actions: @Composable () -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(R.drawable.ic_mountain), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(area.name, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      val lifts = area.lifts?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.ski_lifts, it, it) }
      val meta = listOfNotNull(Words.skiRange(area.footM, area.topM), lifts, Words.km(area.distanceKm))
      if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
    }
    actions()
  }
}

/** A spot of a list: its name, its commune and its distance to the place; [actions] at the end of the line. */
@Composable
internal fun SpotLine(spot: CatalogueSpot?, name: String, from: Place, actions: @Composable () -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      Text(name, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      if (spot != null) {
        val km = Words.km(Geo.km(from.lat, from.lon, spot.lat, spot.lon))
        Text(listOfNotNull(spot.place, km).joinToString(" · "), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
      }
    }
    actions()
  }
}

@Composable
private fun Hint(text: String, color: Color = VigieColors.Text3) {
  Text(text, color = color, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
internal fun Section(text: String) {
  Text(text, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 6.dp))
}

/** An accent text action with its pictogram, at least 48 dp high. */
@Composable
internal fun AccentAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(icon), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.size(22.dp))
    Spacer(Modifier.width(10.dp))
    Text(label, color = VigieColors.Accent, style = MaterialTheme.typography.titleMedium)
  }
}

/**
 * A full page from edge to edge, outside the tabs: scrolls under the clock of the phone ([BarPlates]), and stays clear of the keyboard. The page itself takes
 * the focus a field gives up: Android 8 hands it back to the first thing that accepts it, which was the next field of the page
 * (the e-mail of the account, its keyboard open and the page moved, once a place was added). [foot]: what stays under the scroll,
 * always on the screen (the button of a step).
 */
@Composable
internal fun SkyPage(foot: (@Composable () -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
  val scroll = rememberScrollState()
  Box(Modifier.fillMaxSize().focusTarget().pageGround()) {
    val side = evenSide() + gapSide()
    // With a foot, the page ends over it: the foot alone stands clear of the buttons and of the keyboard.
    Column(Modifier.fillMaxSize().then(if (foot != null) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)) {
      Column(
        Modifier.fillMaxWidth().weight(1f).pageScroll(scroll).padding(horizontal = side, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(gapDp(12)),
      ) {
        CompositionLocalProvider(LocalPageScroll provides scroll, LocalBleed provides gapSide()) { content() }
        Spacer(Modifier.height(12.dp))
      }
      if (foot != null) Box(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 8.dp)) { foot() }
    }
    BarPlates(scroll, underButtons = foot == null)
  }
}

@Composable
private fun RegularRoutesSection(
  routes: List<SavedRoute>,
  signedIn: Boolean,
  onOpenRoute: (SavedRoute, RouteDirection) -> Unit,
  onToggleSchedule: (SavedRoute, RouteSchedule) -> Unit,
  onDeleteRoute: (SavedRoute) -> Unit,
) {
  Section(stringResource(R.string.routes_header))
  if (!signedIn) {
    Text(stringResource(R.string.routes_anonymous_warning), color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
  }
  Glass {
    if (routes.isEmpty()) {
      Text(stringResource(R.string.routes_empty), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge)
    }
    routes.forEach { saved ->
      Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
              TextButton(onClick = { onOpenRoute(saved, RouteDirection.OUTBOUND) }) {
                Text(stringResource(R.string.routes_open_map), color = VigieColors.Accent)
              }
            }
          }
          IconButton(onClick = { onDeleteRoute(saved) }) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.routes_delete, saved.name), tint = VigieColors.Text3)
          }
        }
        saved.schedules.forEach { sched ->
          val dirLabel = stringResource(if (sched.direction == RouteDirection.OUTBOUND) R.string.route_outbound else R.string.route_return)
          Row(
            Modifier.fillMaxWidth().clickable { onToggleSchedule(saved, sched) }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(Modifier.weight(1f)) {
              Text(
                stringResource(R.string.routes_schedule_line, dirLabel, sched.departureLocalTime, sched.leadMinutes),
                color = if (sched.enabled) VigieColors.Text2 else VigieColors.Text3,
                style = MaterialTheme.typography.bodyMedium,
              )
              Text(RouteFormat.scheduleDays(sched).replaceFirstChar { it.uppercase() }, color = VigieColors.Text3, style = MaterialTheme.typography.bodySmall)
            }
            Icon(
              painterResource(if (sched.enabled) R.drawable.ic_bell else R.drawable.ic_bell_off),
              contentDescription = null,
              tint = if (sched.enabled) VigieColors.Accent else VigieColors.Text3,
              modifier = Modifier.size(18.dp),
            )
          }
        }
      }
    }
  }
}

/** The small dots under the place name on the Accueil: one per followed place, the shown one in green. */
@Composable
internal fun PageDots(page: Int, count: Int, modifier: Modifier = Modifier) {
  Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    repeat(count) { i -> Box(Modifier.size(7.dp).background(if (i == page) chosenEdge else VigieColors.Text3.copy(alpha = 0.5f), CircleShape)) }
  }
}

/** « Retirer ce lieu ? » : a place goes with its spots and its alerts, so the cross asks first. */
@Composable
private fun RemovePlaceDialog(name: String, onConfirm: () -> Unit, onClose: () -> Unit) {
  AlertDialog(
    onDismissRequest = onClose,
    containerColor = VigieColors.Bar,
    title = { Text(stringResource(R.string.place_remove_title, name), color = VigieColors.Text) },
    text = { Text(stringResource(R.string.place_remove_text), color = VigieColors.Text2) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.place_remove_confirm), color = VigieColors.Accent) } },
    dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.account_cancel), color = VigieColors.Text3) } },
  )
}

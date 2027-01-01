package fr.auxfilsdesidees.vigie.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Catalogue
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlinx.coroutines.launch

/** The pages « Lieux » opens; [picture]: the drawer of the pictures of a place, by its key. */
internal class PlacesLinks(val add: () -> Unit, val spots: () -> Unit, val skiAreas: () -> Unit, val alerts: () -> Unit, val picture: (String) -> Unit)

/**
 * « Lieux », in the settings: the followed places (touch one to show it, drag it by its handle, the pencil for its name and its picture, the
 * cross to stop following it) and « Ajouter un lieu »; then what is followed around them, each on its page, and the way to their alerts.
 */
@Composable
internal fun PlacesScreen(viewModel: HomeViewModel, sea: SeaReads, nearby: NearbyViewModel, routeStore: RouteStore, open: PlacesLinks, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  val context = LocalContext.current
  // A build without a Firebase config (the CI's) has no alert at all.
  val canNotify = remember { VigieNotifications.available(context) }
  val account = phoneAccount(viewModel, routeStore)
  // The place whose name and picture are being changed (its key), null when none.
  var editing by rememberSaveable { mutableStateOf<String?>(null) }
  // The place whose cross was touched: it goes only once confirmed.
  var removing by rememberSaveable { mutableStateOf<String?>(null) }
  val choices = app.choices

  SettingsPage(R.string.places_title, onBack) {
    LineList {
      OrderedRows(choices.places, { it.key }, { it.place.label }, viewModel::movePlace) { i, f ->
        PlaceLine(
          f,
          shown = i == choices.current,
          onShow = { viewModel.select(i) },
          // The place « Ici » has the phone's name and picture.
          onEdit = if (f.place.here) null else ({ editing = f.key }),
          onRemove = if (choices.places.size > 1) ({ removing = f.key }) else null,
        )
      }
    }
    AccentAction(R.drawable.ic_add, stringResource(R.string.place_add), open.add)
    AccountFull(account)

    LineList {
      val spots = choices.places.flatMap { it.spots }.distinct().size
      LinkRow(stringResource(R.string.spots_title), followedCount(spots), icon = R.drawable.ic_waves, onClick = open.spots)
      RowRule()
      LinkRow(stringResource(R.string.ski_areas_title), followedCount(kept.count(NearbyParser::isArea)), icon = R.drawable.ic_mountain, onClick = open.skiAreas)
    }
    if (canNotify) {
      LineList {
        val belled = choices.belled.size
        LinkRow(stringResource(R.string.places_alerts), if (belled > 0) pluralStringResource(R.plurals.settings_belled, belled, belled) else "", icon = R.drawable.ic_bell, onClick = open.alerts)
      }
    }
    SettingHint(R.string.places_hint)
  }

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
    choices.places.firstOrNull { it.key == key }?.let { f ->
      val readUtc = (app.stateOf(f) as? HomeState.Ready)?.snapshot?.point?.serverUtc ?: 0L
      val found = (rememberHomeDrawing(f, readUtc, sea, nearby) as? HomeCover.Drawing.Of)?.place?.file
      PlaceNameDialog(f, found, { name, icon -> viewModel.markPlace(f.key, name, icon) }, onPicture = { open.picture(f.key) }) { editing = null }
    } ?: run { editing = null }
  }
}

/** Said where places are added too, not only with the account: it holds no more of them, the last ones stay on this phone. */
@Composable
private fun AccountFull(account: AccountViewModel) {
  val ui by account.ui.collectAsStateWithLifecycle()
  if (ui.note == AccountNote.PLACES_LIMIT_REACHED) Line(stringResource(R.string.account_note_places_limit), VigieColors.Warning)
}

/** « 3 suivis », « aucun ». */
@Composable
private fun followedCount(n: Int): String = if (n > 0) pluralStringResource(R.plurals.places_followed, n, n) else stringResource(R.string.places_followed_none)

/** A followed place in its list: its picture, its name, what it is and where, whether it is the one [shown], then its pencil and its cross. */
@Composable
private fun PlaceLine(f: FollowedPlace, shown: Boolean, onShow: () -> Unit, onEdit: (() -> Unit)?, onRemove: (() -> Unit)?) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).selectable(selected = shown, role = Role.RadioButton, onClick = onShow).heightIn(min = 60.dp).padding(start = 4.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(placeIcon(f)), contentDescription = null, tint = placeTint(f), modifier = Modifier.size(20.dp))
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(f.place.label, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      val sub = placeSub(f, inList = true)
      val said = stringResource(R.string.place_shown)
      val words = buildAnnotatedString {
        append(sub)
        if (shown) {
          if (sub.isNotEmpty()) append(" · ")
          withStyle(SpanStyle(color = chosenWords, fontWeight = FontWeight.Bold)) { append(said) }
        }
      }
      if (words.isNotEmpty()) Text(words, color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
    }
    if (onEdit != null) {
      IconButton(onClick = onEdit, modifier = Modifier.size(44.dp, 48.dp)) {
        Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.place_edit, f.place.label), tint = VigieColors.Text3, modifier = Modifier.size(20.dp))
      }
    }
    if (onRemove != null) {
      IconButton(onClick = onRemove, modifier = Modifier.size(44.dp, 48.dp)) {
        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.place_remove, f.place.label), tint = VigieColors.Text3, modifier = Modifier.size(20.dp))
      }
    }
  }
}

/**
 * « Ajouter un lieu », from « Lieux » and from the menu of the places on the Accueil: by where the phone is, or by name. The place added is the one shown, with
 * the spots nearest to it; a ski area is followed with the place it is at. [onAdded]: it is done, with the key of the place when it is a new one.
 */
@Composable
internal fun AddPlaceScreen(viewModel: HomeViewModel, nearby: NearbyViewModel, routeStore: RouteStore, onAdded: (String?) -> Unit, onBack: () -> Unit) {
  val catalogue by viewModel.catalogue.collectAsStateWithLifecycle()
  val account = phoneAccount(viewModel, routeStore)
  LaunchedEffect(Unit) { viewModel.loadCatalogue() }
  var exists by remember { mutableStateOf(false) }
  var naming by rememberSaveable { mutableStateOf(false) }
  SettingsPage(R.string.place_add, onBack) {
    KeepWhereIAm(viewModel, naming, { naming = it }) { place, icon ->
      val spots = (catalogue as? CatalogueState.Ready)?.spots?.let { Geo.suggested(it, place.lat, place.lon) }.orEmpty()
      val kept = viewModel.keepWhereIAm(place, icon, spots)
      if (kept) {
        account.syncPlacesQuietly()
        viewModel.clearSearch()
        onAdded(viewModel.app.value.choices.currentPlace?.key)
      }
      kept
    }
    // One thing at a time: the search comes back once the place is named or given up.
    if (naming) return@SettingsPage
    // The field stops under the arrow back, which stays in sight.
    PlaceSearch(viewModel, picked = null, under = 48.dp, locateLabel = R.string.locate_follow) { place, skiAreaId ->
      val spots =
        if (skiAreaId != null) emptyList()
        else (catalogue as? CatalogueState.Ready)?.spots?.let { Geo.suggested(it, place.lat, place.lon) }.orEmpty()
      val before = viewModel.app.value.choices.places.map { it.key }
      val added = viewModel.addPlace(place, spots)
      if (added) account.syncPlacesQuietly()
      if (skiAreaId != null) {
        nearby.keep(skiAreaId)
        nearby.askArea(skiAreaId)
      }
      exists = !added && skiAreaId == null
      if (!exists) {
        viewModel.clearSearch()
        onAdded(viewModel.app.value.choices.currentPlace?.key?.takeIf { added && it !in before })
      }
    }
    AccountFull(account)
    if (exists) Text(stringResource(R.string.place_exists), color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
    SettingHint(R.string.place_add_hint)
  }
}

/** Around which followed place the spots and the ski areas are listed: a chip each, the one shown on the Accueil chosen; nothing for a place alone. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaceChips(choices: Choices, onChoose: (Int) -> Unit) {
  if (choices.places.size < 2) return
  FlowRow(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    choices.places.forEachIndexed { i, f -> Chip(f.place.label, i == choices.current) { onChoose(i) } }
  }
}

/**
 * « Plages et spots », from « Lieux » and « Choisir des spots »: the spots of the place shown (the curve marks the one drawn in the frise) and
 * the nearest other ones to add. Another place chosen there is the one shown.
 */
@Composable
internal fun SpotsScreen(viewModel: HomeViewModel, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val catalogue by viewModel.catalogue.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { viewModel.loadCatalogue() }
  SettingsPage(R.string.spots_title, onBack) {
    PlaceChips(app.choices, viewModel::select)
    val f = app.choices.currentPlace ?: return@SettingsPage
    // Far from the sea, no spot is « near » the place (457 km for Bron): nothing followed, their distance on a button first.
    val farKm = (catalogue as? CatalogueState.Ready)?.spots?.let { Geo.farKm(it, f.place.lat, f.place.lon) }
    var showFarSpots by rememberSaveable(f.key) { mutableStateOf(false) }
    val near = if (farKm != null) "" else Words.near(f.place.nearName)
    if (farKm != null && f.spots.isEmpty() && !showFarSpots) {
      AccentAction(R.drawable.ic_waves, stringResource(R.string.spots_show_far, Words.km(farKm))) { showFarSpots = true }
      return@SettingsPage
    }
    val bySpot = (catalogue as? CatalogueState.Ready)?.spots?.associateBy { it.id }.orEmpty()
    Section(stringResource(R.string.spots_header, near).trim())
    SettingHint(R.string.spots_star_hint)
    LineList {
      if (f.spots.isEmpty()) Text(stringResource(R.string.spots_none), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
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
          IconButton(onClick = { viewModel.unfollow(id) }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.spot_remove, name), tint = VigieColors.Text3) }
        }
      }
    }

    Section(stringResource(R.string.spots_add_header, near).trim())
    when (val c = catalogue) {
      CatalogueState.Idle,
      CatalogueState.Loading -> Line(stringResource(R.string.spots_loading), VigieColors.Text2)
      is CatalogueState.Failed -> {
        Line(c.message, VigieColors.Warning)
        TextButton(onClick = { viewModel.loadCatalogue(force = true) }) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
      }
      is CatalogueState.Ready -> {
        var steps by rememberSaveable(f.key, showFarSpots) { mutableIntStateOf(if (showFarSpots) 1 else 0) }
        val others = Geo.nearest(c.spots, f.place.lat, f.place.lon).filter { it.first.id !in f.spots }
        val shownCount = Geo.listed(others.map { it.second }, steps, ADD_STEP)
        if (shownCount > 0)
          LineList {
            others.take(shownCount).forEachIndexed { i, (spot, _) ->
              if (i > 0) RowRule()
              SpotLine(spot, spot.name, f.place) {
                IconButton(onClick = { viewModel.follow(spot.id) }) { Icon(painterResource(R.drawable.ic_add), stringResource(R.string.spot_add, spot.name), tint = VigieColors.Accent) }
              }
            }
          }
        if (others.size > shownCount) TextButton(onClick = { steps++ }) { Text(stringResource(R.string.spots_more), color = VigieColors.Accent) }
      }
    }
    Credits(stringResource(R.string.credits_sea))
  }
}

/**
 * « Domaines skiables », from « Lieux »: every ski area followed, wherever it is, then the nearest other ones around the place shown, to add.
 * The areas around each place are read (once a day) for the names of those followed.
 */
@Composable
internal fun SkiAreasScreen(viewModel: HomeViewModel, nearby: NearbyViewModel, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val kept by nearby.kept.collectAsStateWithLifecycle()
  fun around(p: Place) = NearbyReader.areas(nearby.baseUrl, p.lat, p.lon)
  val points = app.choices.places.map { it.place.pointKey }
  LaunchedEffect(points) { app.choices.places.forEach { nearby.ask(around(it.place), 24 * 60 * 60L, NearbyParser::areas) } }
  SettingsPage(R.string.ski_areas_title, onBack) {
    val f = app.choices.currentPlace ?: return@SettingsPage
    val known = keptAreas(reads, kept).associateBy { it.id }
    val followed = kept.filter(NearbyParser::isArea)
    Section(stringResource(R.string.ski_areas_followed))
    LineList {
      if (followed.isEmpty()) Text(stringResource(R.string.ski_areas_none), color = VigieColors.Text2, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 8.dp))
      followed.forEachIndexed { i, id ->
        if (i > 0) RowRule()
        // One read around another place, or not read at all: far from every followed place, its name is in its id.
        val area = known[id]?.let { it.copy(distanceKm = Geo.km(f.place.lat, f.place.lon, it.lat, it.lon)) }
        val name = area?.name ?: NearbyParser.areaName(id)
        SkiAreaLine(name, area) {
          IconButton(onClick = { nearby.unkeep(id) }) { Icon(painterResource(R.drawable.ic_close), stringResource(R.string.spot_remove, name), tint = VigieColors.Text3) }
        }
      }
    }
    SettingHint(R.string.ski_areas_hint)

    PlaceChips(app.choices, viewModel::select)
    val ask = around(f.place)
    val read = reads[ask.first]
    val areas = read.of<Catalogue<SkiArea>>()?.items
    val others = areas.orEmpty().filter { it.id !in kept }
    if (areas.isNullOrEmpty()) {
      when {
        read?.known == true -> Line(stringResource(R.string.ski_areas_far, Words.near(f.place.nearName)), VigieColors.Text2)
        read?.failed == true && !read.reading -> {
          Line(stringResource(R.string.ski_areas_failed), VigieColors.Warning)
          // A failed read waits before it tries again, for minutes: woken at once; asked anew when it has given up.
          TextButton(onClick = {
            nearby.pulled()
            nearby.ask(ask, 0L, NearbyParser::areas, pulled = true)
          }) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
        }
        else -> Line(stringResource(R.string.ski_areas_reading), VigieColors.Text2)
      }
      return@SettingsPage
    }
    if (others.isNotEmpty()) {
      var shownAreas by rememberSaveable(f.key, "ski") { mutableIntStateOf(ADD_STEP) }
      Section(stringResource(R.string.ski_areas_add_header, Words.near(f.place.nearName)))
      LineList {
        others.take(shownAreas).forEachIndexed { i, area ->
          if (i > 0) RowRule()
          SkiAreaLine(area.name, area) {
            IconButton(onClick = {
              nearby.keep(area.id)
              nearby.askArea(area.id)
            }) {
              Icon(painterResource(R.drawable.ic_add), stringResource(R.string.spot_add, area.name), tint = VigieColors.Accent)
            }
          }
        }
      }
      if (others.size > shownAreas) TextButton(onClick = { shownAreas += ADD_STEP }) { Text(stringResource(R.string.spots_more), color = VigieColors.Accent) }
    }
    Credits(stringResource(R.string.credits_ski_areas))
  }
}

private const val ADD_STEP = 6

/**
 * The place search, shared by the settings and the first launch: a field (the site's search, two letters at least),
 * its answers, and « Utiliser ma position » (the coarse permission, asked only when touched), under [locateLabel]. [picked] is highlighted.
 */
@Composable
internal fun PlaceSearch(viewModel: HomeViewModel, picked: Place?, under: Dp = 0.dp, @StringRes locateLabel: Int = R.string.locate, onPick: (Place, String?) -> Unit) {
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
  val gap = with(LocalDensity.current) { (8.dp + under).roundToPx() }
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

  AccentAction(R.drawable.ic_location, stringResource(if (locating) R.string.locating else locateLabel)) {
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

/** One ski area of the settings list: its [name], and once read its heights, its lift count and its distance to the shown place. */
@Composable
private fun SkiAreaLine(name: String, area: SkiArea?, actions: @Composable () -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
    Icon(painterResource(R.drawable.ic_mountain), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(10.dp))
    Column(Modifier.weight(1f)) {
      Text(name, color = VigieColors.Text, style = MaterialTheme.typography.titleMedium)
      val lifts = area?.lifts?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.ski_lifts, it, it) }
      val meta = if (area == null) emptyList() else listOfNotNull(Words.skiRange(area.footM, area.topM), lifts, Words.km(area.distanceKm))
      if (meta.isNotEmpty()) Text(meta.joinToString(" · "), color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
    }
    actions()
  }
}

/** A spot of a list: its name, its commune and its distance to the place; [actions] at the end of the line. */
@Composable
internal fun SpotLine(spot: CatalogueSpot?, name: String, from: Place, actions: @Composable () -> Unit) {
  Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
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
 * always on the screen (the button of a step). [onBack]: the arrow of the head comes back under the clock once the head is out of sight.
 */
@Composable
internal fun SkyPage(foot: (@Composable () -> Unit)? = null, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
  val scroll = rememberScrollState()
  Box(Modifier.fillMaxSize().focusTarget().pageGround()) {
    val side = evenSide() + gapSide()
    // With a foot, the page ends over it: the foot alone stands clear of the buttons and of the keyboard.
    Column(Modifier.fillMaxSize().then(if (foot != null) Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)) else Modifier)) {
      PageColumn(scroll, Modifier.fillMaxWidth().weight(1f), side = side, ends = 8.dp, gap = gapDp(12), overFoot = foot != null) {
        content()
        Spacer(Modifier.height(12.dp))
      }
      if (foot != null) Box(Modifier.fillMaxWidth().padding(horizontal = side, vertical = 8.dp)) { foot() }
    }
    BarPlates(scroll, underButtons = foot == null)
    if (onBack != null) BackInSight(scroll, onBack)
  }
}

/** The arrow back of a page whose head has gone up out of sight: a round button on a small plate of its own, as the clock's, never a band. */
@Composable
private fun BoxScope.BackInSight(scroll: ScrollState, onBack: () -> Unit) {
  val head = with(LocalDensity.current) { 44.dp.roundToPx() }
  val gone by remember(scroll, head) { derivedStateOf { scroll.value > head } }
  if (!gone) return
  Box(
    Modifier.align(Alignment.TopStart)
      .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Start))
      .padding(start = 6.dp)
      .size(48.dp)
      .clip(CircleShape)
      .clickable(role = Role.Button, onClick = onBack),
    contentAlignment = Alignment.Center,
  ) {
    Box(Modifier.size(40.dp).background(VigieColors.Sheet.copy(alpha = 0.92f), CircleShape).border(1.dp, VigieColors.GlassBorder, CircleShape), contentAlignment = Alignment.Center) {
      Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = VigieColors.Text, modifier = Modifier.size(22.dp))
    }
  }
}

/** The small dots under the place name on the Accueil: one per followed place, the shown one in green. */
@Composable
internal fun PageDots(page: Int, count: Int, modifier: Modifier = Modifier, onPicture: Boolean = false) {
  Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    repeat(count) { i -> Box(Modifier.size(7.dp).background(if (onPicture) (if (i == page) CoverInk.ChosenEdge else Color.White.copy(alpha = 0.55f)) else if (i == page) chosenEdge else VigieColors.Text3.copy(alpha = 0.5f), CircleShape)) }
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

package fr.auxfilsdesidees.vigie

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.ui.NavDisplay
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.Favourites
import fr.auxfilsdesidees.vigie.data.GoogleMapsResolver
import fr.auxfilsdesidees.vigie.data.HomeLookStore
import fr.auxfilsdesidees.vigie.data.KeptNearby
import fr.auxfilsdesidees.vigie.data.MapActivity
import fr.auxfilsdesidees.vigie.data.PlacePhotos
import fr.auxfilsdesidees.vigie.data.PointGate
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.RouteGpxParser
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.VigieRepository
import fr.auxfilsdesidees.vigie.notify.PhoneAccount
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.ui.AccountScreen
import fr.auxfilsdesidees.vigie.ui.AddPlaceScreen
import fr.auxfilsdesidees.vigie.ui.AlertsScreen
import fr.auxfilsdesidees.vigie.ui.AppColorsScreen
import fr.auxfilsdesidees.vigie.ui.BellLink
import fr.auxfilsdesidees.vigie.ui.CrashReportsQuestion
import fr.auxfilsdesidees.vigie.ui.DayScreen
import fr.auxfilsdesidees.vigie.ui.ErrorWords
import fr.auxfilsdesidees.vigie.ui.GoTripViewModel
import fr.auxfilsdesidees.vigie.ui.HomeLinks
import fr.auxfilsdesidees.vigie.ui.HomeLookScreen
import fr.auxfilsdesidees.vigie.ui.HomeViewModel
import fr.auxfilsdesidees.vigie.ui.LinesScreen
import fr.auxfilsdesidees.vigie.ui.LocalGoTrip
import fr.auxfilsdesidees.vigie.ui.Locator
import fr.auxfilsdesidees.vigie.ui.NearbyViewModel
import fr.auxfilsdesidees.vigie.ui.PagesScreen
import fr.auxfilsdesidees.vigie.ui.PhoneSize
import fr.auxfilsdesidees.vigie.ui.PlacesLinks
import fr.auxfilsdesidees.vigie.ui.PlacesScreen
import fr.auxfilsdesidees.vigie.ui.RoutesScreen
import fr.auxfilsdesidees.vigie.ui.SeaViewModel
import fr.auxfilsdesidees.vigie.ui.SettingsLinks
import fr.auxfilsdesidees.vigie.ui.SettingsScreen
import fr.auxfilsdesidees.vigie.ui.SkiAreasScreen
import fr.auxfilsdesidees.vigie.ui.SpotsScreen
import fr.auxfilsdesidees.vigie.ui.StripScreen
import fr.auxfilsdesidees.vigie.ui.ToldScreen
import fr.auxfilsdesidees.vigie.ui.UnitsScreen
import fr.auxfilsdesidees.vigie.ui.VigieApp
import fr.auxfilsdesidees.vigie.ui.WarningsScreen
import fr.auxfilsdesidees.vigie.ui.map.SeaMapScreen
import fr.auxfilsdesidees.vigie.ui.map.SeaMapViewModel
import fr.auxfilsdesidees.vigie.ui.rememberPictureChoice
import fr.auxfilsdesidees.vigie.widget.WidgetRefresh
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How long a change of the places waits before it goes to the account. */
private const val PLACES_SYNC_DELAY_MS = 8_000L

/** How long the photo of a place taken away stays: longer than the line that gives the place back. */
private const val PHOTOS_LEFT_MS = 10_000L

/**
 * The destinations: the tabs ([Main]), a day hour by hour ([DayPage]), the settings ([Settings]) and their pages, one
 * a subject ([PlacesPage], [AlertsPage], [HomeLookPage], [PagesPage], [AppColorsPage], [UnitsPage], [AccountPage]) and those they open, the official warnings of the place shown ([WarningsPage]), the sea map ([MapPage]), which opens on the
 * place shown. One view model for all, held by the activity, so a choice made in the settings is
 * on the tabs when the user comes back. Instant, by taste.
 *
 * [placeAsked] is the place a widget or a notification was touched for: the tabs come back and show it (with its warnings
 * for a bell's notification, its Détails for a rain notification), then it is cleared. Each time the app comes to the front, then every 5 minutes while it stays there
 * ([HomeViewModel.refreshForRain]), the place « Ici » goes where the phone is (with the permission already given: it is never asked here).
 */
@Composable
fun MainNavigation(
  baseUrl: String,
  siteUrl: String,
  placeAsked: MutableStateFlow<Asked?>,
  routeAlertAsked: MutableStateFlow<RouteAlertAsked?> = MutableStateFlow(null),
  routeImportAsked: MutableStateFlow<RouteImportAsked?> = MutableStateFlow(null),
) {
  val context = LocalContext.current.applicationContext
  val routeStore = remember { RouteStore(AppData.settings(context)) }
  val routeRepository = remember { RouteRepository(siteUrl) }
  val mapsResolver = remember { GoogleMapsResolver(siteUrl) }

  val viewModel: HomeViewModel = viewModel {
    val places = AppData.places(context)
    places.load().takeIf { it.places.isNotEmpty() }?.let { c ->
      val followed = c.places.map { it.key }
      HomeLookStore.of(context).keepOnly(followed)
      HomeLookStore.of(context).keepFar(followed + Favourites.spots(c) + KeptNearby(AppData.settings(context)).load())
    }
    HomeViewModel(
      AppData.repository(context, baseUrl, siteUrl),
      places,
      // The widgets show what the app reads: a new read or a place removed redraws them, once the app goes.
      onChange = { WidgetRefresh.afterChange(context) },
      bellLink =
        BellLink({ PhoneBells.run(context) }, { PhoneBells.test(context) }, { PhoneBells.alerts(context) }) {
          PhoneBells.run(context, retry = false)
        },
      phone = { if (Locator.granted(context)) Locator.fix(context) else null },
      initialForceRefresh = placeAsked.value?.fromNotification == true,
      onPlaceRemoved = { key -> PhoneAccount.session(context).noteRemoved(key) },
      // The blocks a place has for itself are kept by its point.
      onPlacesMoved = { keys -> HomeLookStore.of(context).moved(keys) },
      describeError = { err -> ErrorWords.of(err).let { e -> if (e.status != null) context.getString(e.text, e.status) else context.getString(e.text) } },
    )
  }
  LifecycleStartEffect(viewModel) {
    viewModel.followPhone()
    if (placeAsked.value == null) viewModel.refreshIfStale()
    onStopOrDispose {}
  }
  // The beaches around (Mer without a followed spot) and Pistes: their reads on a share of `/v1/point` of their own, four a minute.
  val nearby: NearbyViewModel = viewModel { NearbyViewModel(AppData.nearby(context, baseUrl), KeptNearby(AppData.settings(context))) }
  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(lifecycleOwner, viewModel, nearby) {
    lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      launch {
        networkBack(context).collect {
          viewModel.networkBack()
          nearby.networkBack()
        }
      }
      while (true) {
        delay(HomeViewModel.TICK_MS)
        viewModel.tick()
      }
    }
  }

  // The account's places follow the phone's, from whichever screen they change: at each start, then after each change.
  // The short wait lets « Annuler » take a change back before it reaches the account.
  LaunchedEffect(viewModel) {
    viewModel.app
      .map { app -> app.choices.places.filterNot { it.place.here }.map { it.key to it.place.name } }
      .distinctUntilChanged()
      .collectLatest {
        delay(PLACES_SYNC_DELAY_MS)
        withContext(NonCancellable) {
          runCatching { PhoneAccount.session(context).syncPlaces(viewModel::savedPlaces, viewModel::applyAccountPlaces) }
        }
      }
  }

  // Sync saved regular routes from the server once on start when signed in or holding an anonymous device secret.
  LaunchedEffect(routeStore, routeRepository) {
    val token = PhoneAccount.session(context).token
    val bearer = token ?: PhoneBells.secret(context)
    if (bearer != null) {
      runCatching { routeRepository.listSavedRoutes(bearer) }.getOrNull()?.let {
        routeStore.replaceAll(it)
        // Saved on the server while its answer was lost: the daily work was not started then.
        if (token == null && it.isNotEmpty()) PhoneBells.routeSaved(context)
      }
    }
  }

  // The beaches of the Sea page, read when it shows one.
  val sea: SeaViewModel = viewModel { SeaViewModel(AppData.beaches(context, baseUrl)) }
  // The sea map: its base map read once, its pins again when it opens after ten minutes; its search of towns is the site's.
  // Its sheets read `/v1/point` (a town's weather, a beach's water) on a share of their own, four a minute.
  val seaMap: SeaMapViewModel = viewModel {
    val places = AppData.repository(context, baseUrl, siteUrl)
    val gate = PointGate()
    SeaMapViewModel(
      SeaMapReader(baseUrl, siteUrl, gate, styles = AppData.mapStyles(context), io = Dispatchers.IO, copies = AppData.mapCopies(context), knownWarnings = places::knownWarnings),
      { q -> places.searchPlaces(q).first },
      BeachReader(baseUrl, fetch = gate.gated(VigieRepository::httpGet)),
      kept = AppData.settings(context),
      routeRepository = routeRepository,
      mapsResolver = mapsResolver,
      routeStore = routeStore,
    )
  }
  // « J'y vais ou pas ? »: the weather along a saved trip, read while the block is in front of the reader, never out of an account.
  val goTrip: GoTripViewModel = viewModel { GoTripViewModel(routeStore.routes, { PhoneAccount.signedIn(context) }) { trip, at -> routeRepository.weather(trip.samples, at, trip.profile) } }
  val backStack = rememberNavBackStack(Main)
  val instant = { EnterTransition.None togetherWith ExitTransition.None }
  val pictures = rememberPictureChoice()
  val choices = viewModel.app.collectAsStateWithLifecycle().value.choices
  // The photos no place has any more go, once nothing is being chosen: that of a place taken away, or of a choice given up. What is saved says it: another
  // window of the app may have changed it.
  LaunchedEffect(choices.photos, pictures.key) {
    if (pictures.key != null) return@LaunchedEffect
    delay(PHOTOS_LEFT_MS)
    withContext(Dispatchers.IO) { viewModel.savedPhotos()?.let { PlacePhotos(context).sweep(it) } }
  }
  val asked by placeAsked.collectAsStateWithLifecycle()
  LaunchedEffect(asked) {
    val place = asked ?: return@LaunchedEffect
    // A warning touched is not left under the drawer of another place.
    pictures.close()
    val key = place.key
    if (key != null) viewModel.show(key, refresh = place.fromNotification) else viewModel.refreshIfStale()
    while (backStack.size > 1) backStack.removeLastOrNull()
    if (place.warnings) backStack.add(WarningsPage)
    if (place.rain) viewModel.askDetails()
    if (place.hours) viewModel.askHours()
    if (place.beaches) {
      val followed = place.key?.let { k -> viewModel.app.value.choices.places.firstOrNull { it.key == k } }
      if (followed != null && followed.spots.isNotEmpty()) {
        viewModel.askOuting(Outing.Sea, place.key)
      } else {
        seaMap.setRouteMode(false)
        seaMap.choose(MapActivity.Surf)
        backStack.add(MapPage)
      }
    }
    if (place.mountain) {
      seaMap.setRouteMode(false)
      seaMap.choose(MapActivity.Ski)
      backStack.add(MapPage)
    }
    if (place.map) {
      seaMap.setRouteMode(false)
      backStack.add(MapPage)
    }
    if (place.route) {
      backStack.add(MapPage)
      val target =
        place.routeId?.let(routeStore::findById)
          ?: routeStore.activePreDeparture()?.first
          ?: routeStore.routes.value.firstOrNull()
      if (target != null) {
        val dir = place.routeDirection ?: routeStore.guessedDirection(target)
        seaMap.openSavedRoute(target, dir)
      } else {
        seaMap.setRouteMode(true)
      }
    }
    place.spot?.let {
      sea.askSpot(it)
      viewModel.askOuting(Outing.Sea, place.key)
    }
    place.area?.let {
      nearby.askArea(it)
      viewModel.askOuting(Outing.Mountain, place.key)
    }
    if (place.alerts) backStack.add(AlertsPage)
    placeAsked.value = null
  }

  // Pre-departure route_alert notification deep-link: opens MapPage centered on the saved route and recommended 30-min slot.
  val routeAlert by routeAlertAsked.collectAsStateWithLifecycle()
  LaunchedEffect(routeAlert) {
    val alert = routeAlert ?: return@LaunchedEffect
    pictures.close()
    while (backStack.size > 1) backStack.removeLastOrNull()
    backStack.add(MapPage)
    var saved = routeStore.findById(alert.routeId)
    if (saved == null) {
      val bearer = PhoneAccount.session(context).token ?: PhoneBells.secret(context)
      if (bearer != null) {
        runCatching { routeRepository.listSavedRoutes(bearer) }.getOrNull()?.let { list ->
          routeStore.replaceAll(list)
          saved = routeStore.findById(alert.routeId)
        }
      }
    }
    saved?.let {
      seaMap.openSavedRoute(it, alert.direction, alert.atUtc, alert.offsetMin)
    } ?: seaMap.setRouteMode(true)
    routeAlertAsked.value = null
  }

  // Incoming Google Maps share / geo: / GPX / KML / GeoJSON intent: opens MapPage with confirmation sheet before calculation.
  val routeImport by routeImportAsked.collectAsStateWithLifecycle()
  LaunchedEffect(routeImport) {
    val req = routeImport ?: return@LaunchedEffect
    pictures.close()
    while (backStack.size > 1) backStack.removeLastOrNull()
    backStack.add(MapPage)
    when (req.kind) {
      RouteImportKind.MAPS_TEXT -> req.rawText?.let(seaMap::importGoogleMaps)
      RouteImportKind.MAPS_OR_GEO_URI -> req.uriString?.let(seaMap::importGoogleMaps)
      RouteImportKind.TRACE_URI -> {
        val parsed =
          req.uriString?.let { rawUri ->
            withContext(Dispatchers.IO) {
              runCatching { RouteGpxParser.parseFromUri(context.contentResolver, rawUri.toUri()) }.getOrNull()
            }
          }
        if (parsed != null) seaMap.importLocalTrace(parsed)
        else seaMap.setRouteMode(true)
      }
    }
    routeImportAsked.value = null
  }

  val back: () -> Unit = { backStack.removeLastOrNull() }
  // Without the words of the last search.
  val addPlace = {
    viewModel.clearSearch()
    backStack.add(AddPlacePage)
    Unit
  }
  // « Changer » on the picture of a place: the drawer is over its Accueil.
  val choosePicture = { key: String ->
    viewModel.app.value.choices.places.firstOrNull { it.key == key }?.let { f ->
      while (backStack.size > 1) backStack.removeLastOrNull()
      viewModel.show(key)
      pictures.open(f)
    }
    Unit
  }
  CompositionLocalProvider(LocalGoTrip provides goTrip) {
    NavDisplay(
      backStack = backStack,
      onBack = { backStack.removeLastOrNull() },
      transitionSpec = { instant() },
      popTransitionSpec = { instant() },
      predictivePopTransitionSpec = { instant() },
      entryProvider =
        entryProvider {
          entry<Main> {
            VigieApp(
              viewModel,
              sea,
              nearby,
              onSettings = { backStack.add(Settings) },
              onPlaces = { backStack.add(PlacesPage) },
              onAddPlace = addPlace,
              onSpots = { backStack.add(SpotsPage) },
              onHomeLook = { if (backStack.lastOrNull() == Main) backStack.add(HomeLookPage) },
              onWarnings = { backStack.add(WarningsPage) },
              onMap = { backStack.add(MapPage) },
              onAlerts = { backStack.add(AlertsPage) },
              // Two touches at once open one page.
              onDay = { place, day, hour -> if (backStack.lastOrNull() == Main) backStack.add(DayPage(place, day, hour)) },
              routeStore = routeStore,
              onOpenRoute = { saved, dir, leavesUtc ->
                backStack.add(MapPage)
                seaMap.openSavedRoute(saved, dir, leavesUtc = leavesUtc)
              },
              onNewRoute = {
                seaMap.clearRoute()
                seaMap.setRouteMode(true)
                if (backStack.lastOrNull() == Main) backStack.add(MapPage)
              },
              onSpot = {
                seaMap.setRouteMode(false)
                seaMap.choose(MapActivity.Surf)
                seaMap.open(SeaMapViewModel.Sheet.Spot(it))
                if (backStack.lastOrNull() == Main) backStack.add(MapPage)
              },
              pictures = pictures,
            )
            val app by viewModel.app.collectAsStateWithLifecycle()
            CrashReportsQuestion(ready = !app.firstLaunch)
          }
          entry<Settings> {
            SettingsScreen(
              viewModel,
              SettingsLinks(
                places = { backStack.add(PlacesPage) },
                alerts = { backStack.add(AlertsPage) },
                routes = { backStack.add(RoutesPage) },
                home = { backStack.add(HomeLookPage) },
                pages = { backStack.add(PagesPage) },
                appearance = { backStack.add(AppColorsPage) },
                units = { backStack.add(UnitsPage) },
                account = { backStack.add(AccountPage) },
              ),
              back,
            )
          }
          entry<PlacesPage> {
            PlacesScreen(
              viewModel,
              sea,
              nearby,
              routeStore,
              PlacesLinks(add = addPlace, spots = { backStack.add(SpotsPage) }, skiAreas = { backStack.add(SkiAreasPage) }, alerts = { backStack.add(AlertsPage) }, picture = choosePicture),
              back,
            )
          }
          entry<AddPlacePage> {
            AddPlaceScreen(
              viewModel,
              nearby,
              routeStore,
              onAdded = { key ->
                back()
                // Said on the Accueil alone: from « Lieux », the pencil of the place is right there.
                pictures.added = key.takeIf { backStack.lastOrNull() == Main }
              },
              onBack = back,
            )
          }
          entry<SpotsPage> { SpotsScreen(viewModel, back) }
          entry<SkiAreasPage> { SkiAreasScreen(viewModel, nearby, back) }
          entry<PagesPage> { PagesScreen(back) }
          entry<HomeLookPage> {
            HomeLookScreen(viewModel, sea, nearby, HomeLinks(spots = { backStack.add(SpotsPage) }, strip = { backStack.add(StripPage(it)) }, lines = { backStack.add(LinesPage) }), back)
          }
          entry<StripPage> { StripScreen(viewModel, sea, nearby, it.days, back) }
          entry<LinesPage> { LinesScreen(viewModel, sea, nearby, onSpots = { backStack.add(SpotsPage) }, onBack = back) }
          entry<AppColorsPage> { AppColorsScreen(viewModel, sea, nearby, back) }
          entry<UnitsPage> { UnitsScreen(back) }
          entry<AccountPage> { AccountScreen(viewModel, routeStore, back) }
          entry<DayPage> { DayScreen(viewModel, it) { backStack.removeLastOrNull() } }
          entry<WarningsPage> { WarningsScreen(viewModel) { backStack.removeLastOrNull() } }
          entry<MapPage> { PhoneSize { SeaMapScreen(seaMap, viewModel, nearby, routeStore, onPicture = choosePicture) { backStack.removeLastOrNull() } } }
          entry<AlertsPage> { AlertsScreen(viewModel, nearby, routeStore, onRoutes = { backStack.add(RoutesPage) }, onTold = { backStack.add(ToldPage) }, onBack = back) }
          entry<ToldPage> { ToldScreen(viewModel, back) }
          entry<RoutesPage> {
            RoutesScreen(
              routeStore,
              routeRepository,
              onOpen = { saved, dir ->
                while (backStack.size > 1) backStack.removeLastOrNull()
                backStack.add(MapPage)
                seaMap.openSavedRoute(saved, dir)
              },
              onBack = back,
            )
          }
        },
    )
  }
}

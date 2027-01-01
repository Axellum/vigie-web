package fr.auxfilsdesidees.vigie.ui

import android.os.SystemClock
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppPage
import fr.auxfilsdesidees.vigie.data.AppSettings
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.FollowedArea
import fr.auxfilsdesidees.vigie.data.FollowedBeach
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.Idle
import fr.auxfilsdesidees.vigie.data.Outing
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Tap
import fr.auxfilsdesidees.vigie.data.TravelCard
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.board.AnalysisBoard
import fr.auxfilsdesidees.vigie.ui.board.BackToNow
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.board.BoardPages
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoardView
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import fr.auxfilsdesidees.vigie.ui.board.HomeBoardView
import fr.auxfilsdesidees.vigie.ui.board.LocalOpenWords
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.OpenDay
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoardView
import fr.auxfilsdesidees.vigie.ui.board.SeaCoverPage
import fr.auxfilsdesidees.vigie.ui.board.StaysNow
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.LocalPageAhead
import fr.auxfilsdesidees.vigie.ui.scene.PhotoState
import fr.auxfilsdesidees.vigie.ui.scene.rememberDrawn
import fr.auxfilsdesidees.vigie.ui.scene.rememberPlacePhoto
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop

/** The tabs, in the bar of the head of the card. « Détails » is there only when the place has details (as in the card). */
private enum class Tab(@StringRes val label: Int, val page: AppPage) {
  Home(R.string.tab_home, AppPage.Home),
  Details(R.string.tab_details, AppPage.Details),
  Hours(R.string.tab_hours, AppPage.Hours),
  Sea(R.string.tab_outings, AppPage.Sea),
  Place(R.string.tab_place, AppPage.Place);

  companion object {
    fun of(page: AppPage): Tab = entries.first { it.page == page }
  }
}

/**
 * The app's frame: no bar at the bottom. The place, the day, the time of the read, the warnings and the gear are at the top of every page, with the
 * bar Accueil · Détails · Heures · Sorties · Lieu under the name (chosen by the author on 31/12/2026): at the same height on all of them, with a
 * picture under it or without. Everything scrolls, the system bars included, and a tab is changed at the top of the page.
 * The tabs switch instantly (no animation, by taste); back returns to the Accueil before it leaves the app.
 * No place followed yet: the first-launch steps instead. Every tab swipes between the followed places, except where a frise or a strip keeps
 * the finger; at a place without the tab chosen, the Accueil shows, and the tab comes back with the next place that has it.
 * The gear opens [onSettings], « Choisir des spots » [onSpots], and the menu of the places [onAddPlace] and [onPlaces]; the warning banner and the warning mark of the head open [onWarnings];
 * the map button of the head, beside the gear, opens the sea map ([onMap]); « Personnaliser cet accueil », under the Accueil, its settings ([onHomeLook]). The bell of the head opens « Alertes »
 * ([onAlerts]); the rain of a place has its button on the rain tile and in the Détails, which opens the sheet of its rain
 * alert. A touch on the strips of the Accueil opens the page of that day ([onDay]). A rain notification touched shows the Détails of its place ([HomeViewModel.detailsAsked]). A build without a
 * Firebase config (the CI's) has neither bell nor rain alert.
 */
@Composable
internal fun VigieApp(
  viewModel: HomeViewModel,
  sea: SeaViewModel,
  nearby: NearbyViewModel,
  onSettings: () -> Unit,
  onPlaces: () -> Unit,
  onAddPlace: () -> Unit,
  onSpots: () -> Unit,
  onHomeLook: () -> Unit,
  onWarnings: () -> Unit,
  onMap: () -> Unit,
  onAlerts: () -> Unit = {},
  routeStore: RouteStore? = null,
  onOpenRoute: (SavedRoute, RouteDirection, leavesUtc: Long?) -> Unit = { _, _, _ -> },
  onDay: (String, Long, Long?) -> Unit = { _, _, _ -> },
  onSpot: (CatalogueSpot) -> Unit = {},
  pictures: PictureChoice = rememberPictureChoice(),
  onNewRoute: () -> Unit = {},
) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  if (app.firstLaunch) {
    FirstLaunch(viewModel, nearby)
    return
  }
  val settings by AppSettingsStore.of(LocalContext.current).settings.collectAsStateWithLifecycle()
  // The app opens on the page chosen in the settings, the Accueil without a choice, or where the place shown has not that page.
  val point = (app.choices.currentPlace?.let(app::stateOf) as? HomeState.Ready)?.snapshot?.point
  val wallNowUtc = remember(point) { System.currentTimeMillis() / 1000 }
  val has = { page: AppPage -> hasPage(page, point, wallNowUtc) }
  val first = Tab.of(settings.opening(has))
  var shown by rememberSaveable { mutableIntStateOf(Tab.of(settings.start).ordinal) }
  val tab = Tab.entries[shown]
  // What the place shown has of it.
  val seen = if (has(tab.page)) tab else Tab.Home
  val onTab = { t: Tab -> shown = t.ordinal }
  var opened by rememberSaveable { mutableStateOf(false) }
  LaunchedEffect(point != null) {
    if (point != null && !opened) {
      opened = true
      if (tab.page == settings.start) onTab(first)
    }
  }
  // Each page a notification opens counts as a touch for the app left alone.
  var asked by remember { mutableIntStateOf(0) }
  // Back from another tab goes to the opening page (the Accueil); from there it leaves the app, as everywhere in Android.
  BackHandler(enabled = seen != first) { onTab(first) }
  val details by viewModel.detailsAsked.collectAsStateWithLifecycle()
  LaunchedEffect(details) {
    if (details) {
      shown = Tab.Details.ordinal
      asked++
      viewModel.detailsShown()
    }
  }
  // A notification of a slot or of the snow: « Sorties », which opens the Mer page on the spot or the Pistes page on the area.
  val outing = remember { mutableStateOf<AskedOuting?>(null) }
  val outingAsked by viewModel.outingAsked.collectAsStateWithLifecycle()
  LaunchedEffect(outingAsked) {
    if (outingAsked != null) {
      outing.value = outingAsked
      shown = Tab.Sea.ordinal
      asked++
      viewModel.outingShown()
    }
  }
  val hoursAsked by viewModel.hoursAsked.collectAsStateWithLifecycle()
  LaunchedEffect(hoursAsked) {
    if (hoursAsked) {
      shown = Tab.Hours.ordinal
      asked++
      viewModel.hoursShown()
    }
  }
  val context = LocalContext.current
  // The drawer of the pictures is over the Accueil of its place, wherever it was opened from.
  val drawer = pictures.key?.let { key -> app.choices.places.firstOrNull { it.key == key } }
  LaunchedEffect(pictures.key, drawer == null) { if (pictures.key != null) if (drawer == null) pictures.close() else shown = Tab.Home.ordinal }
  val canNotify = remember { VigieNotifications.available(context) }
  var rainSheet by remember { mutableStateOf<RainAsk?>(null) }
  val bell = if (canNotify) HeadBellLink(app.choices.alertsOn, onAlerts) else null
  val openRain: ((String) -> Unit)? = if (canNotify) ({ key -> rainSheet = RainAsk.Of(key) }) else null
  var spotSheet by remember { mutableStateOf<SpotAsk?>(null) }
  val spots = if (canNotify) SpotAlertLink(app.choices) { spotSheet = it } else null
  var gustSheet by remember { mutableStateOf<GustAsk?>(null) }
  val openGust: ((GustAsk) -> Unit)? = if (canNotify) ({ gustSheet = it }) else null
  val savedRoutes = routeStore?.routes?.collectAsStateWithLifecycle()?.value.orEmpty()
  val comingRoutes: (Long) -> List<Pair<SavedRoute, RouteSchedule?>> = remember(savedRoutes) { { now -> RouteStore.leavingSoon(savedRoutes, now) + savedRoutes.take(1).map { it to null } } }
  CompositionLocalProvider(
    LocalOpenMap provides onMap,
    LocalPlacesMenu provides PlacesMenuLink(app, viewModel::select, onAddPlace, onMap, onPlaces),
    LocalHeadBell provides bell,
    LocalOpenRain provides openRain,
    LocalOpenDay provides onDay,
    LocalOpenSpots provides onSpots,
    LocalOpenBeach provides { b ->
      val holder = b.holder
      if (holder == null) b.spot?.let(onSpot)
      else {
        b.spot?.let { sea.askSpot(it.id) }
        b.beachId?.let(nearby::askBeach)
        viewModel.show(holder)
        viewModel.askOuting(Outing.Sea, holder)
      }
    },
    LocalOpenArea provides { a ->
      nearby.askArea(a.area.id)
      viewModel.show(a.holder)
      viewModel.askOuting(Outing.Mountain, a.holder)
    },
    LocalOpenHomeLook provides onHomeLook,
    LocalSettings provides settings,
    LocalSpotAlerts provides spots,
    LocalOpenGust provides openGust,
    LocalComingRoutes provides comingRoutes,
    LocalOpenSavedRoute provides onOpenRoute,
    LocalPictureChoice provides pictures,
    LocalNewRoute provides onNewRoute,
    LocalAskedOuting provides outing,
  ) {
    LeftAlone(settings, seen, first, onTab, { t -> Tab.of(settings.next(t.page, has)) }, asked, busy = rainSheet != null || spotSheet != null || gustSheet != null || drawer != null) {
      Frame(app, viewModel, sea, nearby, tab, onTab, onSettings, onWarnings)
    }
    val current = app.choices.currentPlace
    if (drawer != null)
      PictureDrawer(pictures, drawer, (app.stateOf(drawer) as? HomeState.Ready)?.snapshot?.point?.serverUtc ?: 0L, sea, nearby) {
        viewModel.choosePicture(drawer.key, it)
        pictures.close()
      }
    else if (current != null && seen == Tab.Home) {
      if (pictures.added == current.key) AddedBar(current, { pictures.open(current) }) { if (pictures.added == current.key) pictures.added = null }
      else if (rememberPlacePhoto(current.picture as? PlacePicture.Photo) == PhotoState.Missing) LostPhotoBar({ pictures.open(current) }) { viewModel.choosePicture(current.key, null) }
    }
  }
  rainSheet?.let { RainAlertSheet(viewModel, it) { rainSheet = null } }
  spotSheet?.let { SpotAlertSheet(viewModel, it) { spotSheet = null } }
  gustSheet?.let { GustHailSheet(viewModel, it) { gustSheet = null } }
}

/**
 * The app nobody touches ([AppSettings.idle]), counted from the last touch or key, from its return to the front, or from a page a
 * notification opened ([asked]): after [AppSettings.idleMinutes] it goes back to its opening page ([first]), or its pages go by, 20
 * seconds each ([next]), until a touch. Never under a sheet ([busy]), nor while a screen reader explores the screen. By default it stays
 * where it is, and nothing runs.
 */
@Composable
private fun LeftAlone(settings: AppSettings, tab: Tab, first: Tab, onTab: (Tab) -> Unit, next: (Tab) -> Tab, asked: Int, busy: Boolean, content: @Composable () -> Unit) {
  if (settings.idle == Idle.Stay) {
    content()
    return
  }
  var touched by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
  val now by rememberUpdatedState(tab)
  val go by rememberUpdatedState(onTab)
  val after by rememberUpdatedState(next)
  val opening by rememberUpdatedState(first)
  val sheet by rememberUpdatedState(busy)
  val context = LocalContext.current
  val reader = remember { context.getSystemService(AccessibilityManager::class.java) }
  LaunchedEffect(asked, busy) { touched = SystemClock.elapsedRealtime() }
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(settings, owner) {
    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      touched = SystemClock.elapsedRealtime()
      while (true) {
        if (sheet || reader?.isTouchExplorationEnabled == true) touched = SystemClock.elapsedRealtime()
        val left = touched + settings.idleMinutes * 60_000L - SystemClock.elapsedRealtime()
        if (left > 0) {
          delay(left)
          continue
        }
        if (settings.idle == Idle.Cycle) go(after(now)) else if (now != opening) go(opening)
        delay(AppSettings.CYCLE_MS)
      }
    }
  }
  Box(
    Modifier.fillMaxSize().onPreviewKeyEvent {
      touched = SystemClock.elapsedRealtime()
      false
    }.pointerInput(Unit) {
      awaitPointerEventScope {
        while (true) {
          awaitPointerEvent(PointerEventPass.Initial)
          touched = SystemClock.elapsedRealtime()
        }
      }
    }
  ) {
    content()
  }
}

/** The bell of the head of the card: how many alerts are on (rain, gusts, hail, slots, snow), and « Alertes ». */
private class HeadBellLink(val on: Int, val open: () -> Unit)

/** The bell of the head, on every tab; null without notifications. */
private val LocalHeadBell = staticCompositionLocalOf<HeadBellLink?> { null }

/** Opens the sheet of the rain alert of a place (its key); null without notifications. */
private val LocalOpenRain = staticCompositionLocalOf<((String) -> Unit)?> { null }

/** Opens the page of a day of a place (its key), on an hour or on its own. */
private val LocalOpenDay = staticCompositionLocalOf<(String, Long, Long?) -> Unit> { { _, _, _ -> } }

/** Opens the sheet of the gusts and the hail of a place (G2); null without notifications. */
private val LocalOpenGust = staticCompositionLocalOf<((GustAsk) -> Unit)?> { null }

/** The menu of the places under the name in the head: the places with their weather, « Ajouter un lieu », the map and « Lieux ». */
private class PlacesMenuLink(val app: AppState, val select: (Int) -> Unit, val onAdd: () -> Unit, val onMap: () -> Unit, val onManage: () -> Unit)

/** The menu of the places, on every tab; none in a preview. */
private val LocalPlacesMenu = compositionLocalOf<PlacesMenuLink?> { null }

/** Opens « Plages et spots », where the spots of a place are chosen. */
private val LocalOpenSpots = staticCompositionLocalOf<() -> Unit> { {} }

/** Opens a followed beach: the Mer page of the place that shows it, or its sheet on the map. */
private val LocalOpenBeach = staticCompositionLocalOf<(FollowedBeach) -> Unit> { {} }

/** Opens a ski area « J'y vais ou pas ? » answered for, on the Pistes page of its place. */
private val LocalOpenArea = staticCompositionLocalOf<(FollowedArea) -> Unit> { {} }

/** Opens the settings of the Accueil. */
private val LocalOpenHomeLook = staticCompositionLocalOf<() -> Unit> { {} }

/** The settings of the app: the pages of the bar, what a touch opens. */
private val LocalSettings = compositionLocalOf { AppSettings.DEFAULT }

/** The map button of the head of the card, on every tab: given once here rather than through every page. */
private val LocalOpenMap = staticCompositionLocalOf<(() -> Unit)?> { null }

/** What a touch on the Accueil asks « Sorties » to open, once: the page of the sea or that of the mountain. */
private val LocalAskedOuting = staticCompositionLocalOf<MutableState<AskedOuting?>> { mutableStateOf(null) }

/** Opens the map to draw a new trip. */
private val LocalNewRoute = staticCompositionLocalOf<() -> Unit> { {} }

/** Whether a place has [page]: its Détails and its « Lieu » by what was read of it ([point], null: nothing yet, it may have them). Every place has « Sorties »: the trips are of none. */
private fun hasPage(page: AppPage, point: PointNow?, now: Long): Boolean =
  when (page) {
    AppPage.Details -> point == null || DetailsBoard.available(point, now)
    AppPage.Place -> point == null || PlaceBoard.available(point)
    else -> true
  }

/** The trips the small card « Trajet à venir » may tell of at a time: those that leave soon, with their schedule, then the first one saved. */
private val LocalComingRoutes = staticCompositionLocalOf<(nowUtc: Long) -> List<Pair<SavedRoute, RouteSchedule?>>> { { emptyList() } }

/** Opens a saved trip on the map, for its departure when it leaves soon. */
private val LocalOpenSavedRoute = staticCompositionLocalOf<(SavedRoute, RouteDirection, leavesUtc: Long?) -> Unit> { { _, _, _ -> } }

/**
 * One page per followed place, swiped left and right, whatever the [tab]. The pager starts on the place shown last and tells
 * the view model which page settled; it is not restored from a saved state, so a place chosen in the settings wins. Its first
 * settled page is not told: it is only the page the pager was made on, and telling it put back the place shown before when a
 * notification or a widget asked for another one at the same moment (a touched rain alert opened the Détails of « Ici »).
 */
@Composable
private fun Frame(app: AppState, viewModel: HomeViewModel, sea: SeaViewModel, nearby: NearbyViewModel, tab: Tab, onTab: (Tab) -> Unit, onSettings: () -> Unit, onWarnings: () -> Unit) {
  Box(Modifier.fillMaxSize().pageGround()) {
    val places = app.choices.places
    if (app.choices.currentPlace == null) return@Box
    val pull = remember(viewModel, nearby) { PagePull(viewModel::refresh, nearby) }
    val count by rememberUpdatedState(places.size)
    val pager = remember { PagerState(currentPage = app.choices.current) { count } }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { viewModel.select(it) } }
    LaunchedEffect(app.choices.current) { if (pager.currentPage != app.choices.current) pager.scrollToPage(app.choices.current) }
    val ahead = rememberPagesAhead(pager, places.map { it.key }, tab)
    // Where the reader was on a page stays when the page goes, as the pager does for its own.
    val held = rememberSaveableStateHolder()
    HorizontalPager(pager, Modifier.fillMaxSize().nestedScroll(ahead), beyondViewportPageCount = 1, key = { places.getOrNull(it)?.key ?: it }) { page ->
      val f = places.getOrNull(page)
      val near = remember(page, pager) { derivedStateOf { abs(page - pager.currentPage - pager.currentPageOffsetFraction) < 1 } }
      val inView by near
      val shown = page == app.choices.current
      if (f != null && !shown && (inView || ahead.has(page))) LaunchedEffect(f) { viewModel.readCopy(f) }
      // One the phone has no copy of has nothing to make ready.
      if (f != null && (inView || ahead.has(page) && app.pageOf(f) != HomeState.Loading)) {
        val comes by remember(page, pager) { derivedStateOf { pager.targetPage == page } }
        // « Ici » may move while its page waits: what was asked for around where it was is then forgotten.
        val reads = remember(nearby, sea, f.place.pointKey) { ReadsAhead(nearby, sea) }
        // Read here, and not in the effect alone, which nothing would run again as the page comes.
        val asks = shown || comes
        SideEffect { reads.show(asks) }
        val dots = remember(page, places.size) { Dots(page, places.size) }
        val viewed = remember(near) { { near.value } }
        CompositionLocalProvider(LocalPageShown provides shown, LocalPageAhead provides !shown, LocalPageInView provides viewed) {
          held.SaveableStateProvider(f.key) { PlacePages(app, f, dots, viewModel, reads.seaReads, reads.nearbyReads, pull, tab, onTab, onSettings, onWarnings) }
        }
      }
    }
  }
}

/** The page of the place [f] for the [tab] chosen, or its Accueil when it has not that one. What a touch opens follows the place shown: this one, even touched while it slides in. */
@Composable
private fun PlacePages(
  app: AppState,
  f: FollowedPlace,
  dots: Dots,
  viewModel: HomeViewModel,
  sea: SeaReads,
  nearby: NearbyReads,
  pull: PagePull,
  tab: Tab,
  onTab: (Tab) -> Unit,
  onSettings: () -> Unit,
  onWarnings: () -> Unit,
) {
  // What « Sorties » opens follows the place: the sea or the spots followed, the ski areas.
  AskCatalogues(f.place, f.spots.isNotEmpty(), nearby)
  val state = app.pageOf(f)
  val seen = if (hasPage(tab.page, (state as? HomeState.Ready)?.snapshot?.point, rememberWallNowUtc())) tab else Tab.Home
  val select = { viewModel.select(dots.page) }
  val go = { t: Tab ->
    select()
    onTab(t)
  }
  // « Plus suivi » and its « Annuler » for a few seconds after the star of a beach's tab, as on the sea map. Kept here: when
  // the last spot of the place goes, the tab shows the beaches around or leaves, and the note stays.
  var unstarred by remember { mutableStateOf<UnstarNote?>(null) }
  LaunchedEffect(unstarred) {
    if (unstarred != null) {
      delay(UNSTAR_NOTE_MS)
      unstarred = null
    }
  }
  // The page of « Sorties » on show; each time the tab is opened, the one it opens on.
  var view by rememberSaveable(f.place.pointKey) { mutableStateOf<String?>(null) }
  LaunchedEffect(seen) { if (seen != Tab.Sea) view = null }
  PlaceContent(state, if (seen == Tab.Sea) "$seen ${view.orEmpty()}" else seen.name, pull) {
    val top =
      PageTop(it, seen, go, dots, onSettings, onBeachWarning = if (seen == Tab.Hours) null else ({ go(Tab.Hours) })) {
        select()
        onWarnings()
      }
    when (seen) {
      Tab.Home,
      Tab.Details -> {
        // The card of a journey, on the Accueil of « Ici » only (sketch B of the voyage plan).
        val travel = app.choices.travel
        val journey: (@Composable () -> Unit)? =
          if (f.place.here && travel.card != TravelCard.NONE && seen == Tab.Home) ({ TravelCardView(travel, f, it.snapshot, nearby, viewModel, hasError = it.warningsFailed) }) else null
        val analysis = if (analysisShown(it.snapshot, nearby)) ({ go(Tab.Place) }) else null
        HomeTab(top, f, app.choices, sea, nearby, journey, analysis, onSelect = select)
      }
      Tab.Hours -> {
        CardHead(top)
        HoursTab(it, followsSpots = f.spots.isNotEmpty())
      }
      Tab.Sea -> {
        val asked = LocalAskedOuting.current
        val openSavedRoute = LocalOpenSavedRoute.current
        val links = OutingLinks(LocalOpenBeach.current, LocalOpenArea.current, { trip, leavesUtc -> openSavedRoute(trip, GoBlock.WAY, leavesUtc) }, LocalNewRoute.current, LocalPlacesMenu.current?.onManage ?: {})
        OutingsPage(f, it, app.choices, sea, nearby, view, { v -> view = v }, asked.value?.takeIf { a -> a.place == null || a.place == f.key }?.outing, { asked.value = null }, links, { board -> CardHead(top) { board() } }) { page ->
          if (page == NearbyBoard.Fourth.Sea)
            SeaTab(top, f, app.choices.places.flatMap { p -> p.spots }.toSet(), sea, nearby) { text, spot -> viewModel.unstarSpot(spot)?.let { u -> unstarred = UnstarNote(text, u) } }
          else NearbyPage(page, it.snapshot.place, it.snapshot.point, nearby, CoverFrame(f, it, onHours = if (LocalSettings.current.shows(AppPage.Hours)) ({ go(Tab.Hours) }) else null) { hour -> PageHead(top, onPicture = true, hour) }) { board -> CardHead(top) { OutingsBackLine(); board() } }
        }
      }
      Tab.Place -> CardHead(top) { PlacePage(it, nearby) }
    }
  }
  unstarred?.let { n ->
    UnstarBar(n.text) {
      viewModel.undoUnstar(n.undo)
      unstarred = null
    }
  }
}

/**
 * Whether the « Lieu » tab of [snap] opens on « Analyse », by the rule of the tab itself: two days to compare, or normals already
 * read. The Accueil asks for nothing: a touch it cannot be sure of is not offered.
 */
@Composable
private fun analysisShown(snap: Snapshot, nearby: NearbyReads): Boolean {
  val p = snap.point
  if (!PlaceBoard.available(p)) return false
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val normals = reads[PlaceAsks.normals(nearby.baseUrl, snap.place.lat, snap.place.lon, p.forecastElevationM).first].of<ClimateNormals>()
  val now = rememberWallNowUtc()
  return PlaceBoard.View.Analysis in PlaceBoard.views(normals, null, null, null, null, now, days = AnalysisBoard.twoDays(p, now) != null)
}

/**
 * What was read for a place: a wait, a failure with « Réessayer », or the [content] with « pull to refresh ». The page opens at
 * its top for each [page]: the rain tile opens the Détails at the top of the card, not in the middle of it.
 */
@Composable
private fun PlaceContent(state: HomeState, page: String, pull: PagePull, content: @Composable (HomeState.Ready) -> Unit) {
  when (state) {
    HomeState.Loading -> Centered { CircularProgressIndicator(color = VigieColors.Accent); Text(stringResource(R.string.loading), color = VigieColors.Text2) }
    is HomeState.Failed ->
      Centered {
        Text(state.message, color = VigieColors.Text, textAlign = TextAlign.Center)
        FailedFoot(state, pull::all)
      }
    is HomeState.Ready -> Refreshable(state, page, pull::all) { content(state) }
  }
}

@Composable
private fun Centered(content: @Composable () -> Unit) {
  Column(
    Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)).verticalScroll(rememberScrollState())
      .padding(horizontal = evenSide()).padding(24.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    content()
  }
}

/** The left and right margin the system bars and the cutout need, the larger of the two on both sides: in landscape the camera's
 *  cutout is on one side only, and the card stood 145 px right of the middle (seen on the Pixel 6 Pro, 27/11/2026). Also the margin
 *  of the pages drawn on the sky ([SkyPage]: the places, the warnings, the first launch, the settings of a widget). */
@Composable
internal fun evenSide(): Dp {
  val insets = WindowInsets.safeDrawing
  val density = LocalDensity.current
  val direction = LocalLayoutDirection.current
  return with(density) { maxOf(insets.getLeft(density, direction), insets.getRight(density, direction)).toDp() }
}

/** The room over the head of a page beyond that of the bars: the head starts where it does on a picture ([headTop]). */
@Composable
private fun headRoom(): Dp =
  with(LocalDensity.current) { maxOf(0.dp, headTop(WindowInsets.statusBars.getTop(this).toDp().value).dp - WindowInsets.safeDrawing.getTop(this).toDp()) }

/**
 * The page that scrolls, from edge to edge as [SkyPage]: it passes under the clock and the buttons of the phone, over which [BarPlates] stand.
 * One with a cover ([CoverSlot]) starts at the very top, its picture under the clock.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Refreshable(state: HomeState.Ready, page: String, onRefresh: () -> Unit, content: @Composable () -> Unit) {
  val scroll = rememberSaveable(page, saver = ScrollState.Saver) { ScrollState(0) }
  val pull = rememberPullToRefreshState()
  // On a page made ready beside the one on show, its wheel would turn unseen, 120 frames a second.
  val refreshing = state.refreshing && LocalPageShown.current
  PullToRefreshBox(
    isRefreshing = refreshing,
    onRefresh = onRefresh,
    modifier = Modifier.fillMaxSize(),
    state = pull,
    indicator = {
      PullToRefreshDefaults.Indicator(
        state = pull,
        isRefreshing = refreshing,
        modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars),
      )
    },
  ) {
    val slot = remember { CoverSlot() }
    val ground = VigieColors.palette.grounds.last()
    CompositionLocalProvider(LocalCoverSlot provides slot) {
      PageColumn(scroll, Modifier.fillMaxSize().drawBehind { if (slot.on) drawRect(ground) }, side = evenSide() + gapSide(), ends = 6.dp, gap = gapDp(8), cover = slot, top = headRoom()) {
        content()
        Spacer(Modifier.height(8.dp))
      }
    }
    BarPlates(scroll, overPicture = slot.on && !slot.past)
  }
}

// ------------------------------------------------------------------------------------------------------------ pieces

/** A part of a page: no frame around it, its content as wide as the page, [padding] over and under it, and a thin line from edge to edge at its end. */
@Composable
internal fun Glass(modifier: Modifier = Modifier, padding: Dp = 12.dp, content: @Composable () -> Unit) {
  Column(
    modifier.fillMaxWidth().endLine(LocalBleed.current).padding(vertical = padding),
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    content()
  }
}


/** The followed places: the one of the page and how many, dots at the end of the line under its name. */
private class Dots(val page: Int, val count: Int)

/**
 * What the top of a page needs: the place read, the [tab] shown and how to change it, its rank among the places, and what its buttons open.
 * [onBeachWarning]: a touch on the coastal warning of the beach followed, which the hours of the page Heures tell; nothing on that page.
 */
private class PageTop(
  val state: HomeState.Ready,
  val tab: Tab,
  val onTab: (Tab) -> Unit,
  val dots: Dots,
  val onSettings: () -> Unit,
  val onBeachWarning: (() -> Unit)?,
  val onWarnings: () -> Unit,
)

/**
 * A page without a picture: its top ([PageHead]), then, on the Accueil and the Détails, the banner of the warnings in force, always over the rest, and the
 * [board]; Heures has its own parts under it. [then]: the hour chosen on the Accueil in place of now, said under the name; [onNow] goes back to now.
 */
@Composable
private fun CardHead(top: PageTop, then: Long? = null, onNow: () -> Unit = {}, board: (@Composable () -> Unit)? = null) {
  val state = top.state
  val snap = state.snapshot
  val p = snap.point
  val vigilNow = Vigil.nowUtc(snap, rememberWallNowUtc())
  // The official warnings of the place (`/v1/vigilances`), never `local_alert_level`, a level Vigie works out over a wide
  // radius: on 22/11/2026 it said green at Ajaccio while Météo-France had the wind in orange there.
  val said = HeadWarnings.of(state, vigilNow)
  val banners = top.tab == Tab.Home || top.tab == Tab.Details
  PageHead(top, onPicture = false, hour = then?.let { Words.readoutTitle(it, p.utcOffsetS) }, onNow = onNow, bannerUnder = banners && (said.place != null || said.beach != null))
  if (!banners && board == null) return
  Column(Modifier.fillMaxWidth().endLine(LocalBleed.current).padding(top = 2.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    if (banners) {
      fun readTime(ref: Long) = if (ref > 0L) Words.readTime(ref, vigilNow, p.utcOffsetS) else null
      said.place?.let { StaysNow(then != null, line = Vigil.oneLine(it.status)) { WarningBanner(it, vigilNow, p.utcOffsetS, readTime(Vigil.toldUtc(it, Vigil.readUtc(snap, vigilNow))), onOpen = top.onWarnings) } }
      said.beach?.let { StaysNow(then != null) { WarningBanner(it, vigilNow, p.utcOffsetS, readTime(snap.favourite?.generatedUtc ?: 0L), onOpen = top.onBeachWarning) } }
      said.hazards?.let { StaysNow(then != null) { HazardNotice(it, top.onWarnings) } }
    }
    board?.invoke()
  }
}

/** The heights of the head (dp), the same on every page whatever the size of the text: the row of the name and its round buttons, the line under it. */
internal const val HEAD_ROW = 38
private const val HEAD_LINE = 20

/** [size], or as much of it as holds in a line [high] dp high: the bar of the pages under it stays where it is with a very large text. */
@Composable
private fun held(size: TextUnit, high: Float): TextUnit = with(LocalDensity.current) { minOf(size.toDp(), high.dp).toSp() }

/**
 * The top of every page, at the same height on all of them: the name of the place with its menu, the mark of its warnings, the bell, the map
 * and the settings; the day and when the place was read, or the [hour] chosen on the page in place of now, from which [onNow] goes back; the bar of
 * the pages. Then what an old read or an old position says. [onPicture]: white over a cover. [bannerUnder]: the page says the warnings in words
 * under it, the mark leaves its room.
 */
@Composable
private fun PageHead(top: PageTop, onPicture: Boolean, hour: String?, onNow: (() -> Unit)? = null, bannerUnder: Boolean = false) {
  val state = top.state
  val snap = state.snapshot
  val p = snap.point
  val wallNowUtc = rememberWallNowUtc()
  val ink = if (onPicture) Color.White else VigieColors.Text
  val quiet = if (onPicture) Color.White else VigieColors.Text3
  val read = readNote(state, wallNowUtc)
  Column {
    Row(Modifier.fillMaxWidth().height(HEAD_ROW.dp), verticalAlignment = Alignment.CenterVertically) {
      PlaceName(snap, ink, quiet, onPicture, Modifier.weight(1f))
      HeadButtons(top, wallNowUtc, onPicture, bannerUnder)
    }
    Row(Modifier.fillMaxWidth().height(HEAD_LINE.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      val day = HomeBoard.today(Vigil.nowUtc(snap, wallNowUtc), p.utcOffsetS)
      val said = hour ?: listOfNotNull(day, read.text.takeIf { read.inHead && it.isNotEmpty() }?.replaceFirstChar { it.lowercase() }).joinToString(" · ")
      val size = held(13.sp, 15.5f)
      Box(Modifier.weight(1f)) {
        BasicText(
          said,
          style = LocalTextStyle.current.merge(TextStyle(color = if (onPicture) ink else if (hour != null) VigieColors.Accent else VigieColors.Text2, fontSize = size, fontWeight = if (hour != null) FontWeight.Bold else FontWeight.Medium)),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          autoSize = TextAutoSize.StepBased(minFontSize = size * 0.75f, maxFontSize = size, stepSize = 0.25.sp),
        )
      }
      if (hour != null && onNow != null) BackToNow(small = true, ink = Color.White.takeIf { onPicture }, onNow = onNow)
      else if (top.dots.count > 1) {
        val label = stringResource(R.string.page_of, top.dots.page + 1, top.dots.count)
        PageDots(top.dots.page, top.dots.count, Modifier.semantics { contentDescription = label }, onPicture)
      }
    }
    Spacer(Modifier.height(4.dp))
    PagesBar(state, top.tab, top.onTab, onPicture)
    // A read kept on the phone says how old it is: « Données d'hier 18 h 05 · Pas de réponse du serveur… », on its own line.
    if (!read.inHead && read.text.isNotEmpty()) Text(read.text, Modifier.padding(top = 6.dp), color = if (onPicture) ink else read.color, style = MaterialTheme.typography.labelMedium)
    // « Ici » at an old position of the phone says when it was read: « Position de 14 h 05, il y a 2 h ».
    LocalPlacesMenu.current?.app?.takeIf { snap.place.here }?.let { app ->
      HereAge.note(app.hereReadUtc, wallNowUtc, app.locating)?.let {
        Text(it.text, Modifier.padding(top = 6.dp), color = if (onPicture) ink else if (it.quiet) VigieColors.Text3 else VigieColors.Warning, style = MaterialTheme.typography.labelMedium)
      }
    }
  }
}

/** The name of the place on one line, smaller where it is long, with its picture: touched, the menu of the places opens under it. */
@Composable
private fun PlaceName(snap: Snapshot, ink: Color, quiet: Color, onPicture: Boolean, modifier: Modifier) {
  val menu = LocalPlacesMenu.current
  val followed = menu?.app?.choices?.places?.firstOrNull { it.place.here == snap.place.here && (it.place.here || it.place.pointKey == snap.place.pointKey) }
  var open by remember { mutableStateOf(false) }
  Box(modifier) {
    Row(
      Modifier.fillMaxHeight()
        .clip(RoundedCornerShape(8.dp))
        .then(if (menu != null) Modifier.clickable(role = Role.Button, onClickLabel = stringResource(R.string.places_menu)) { open = true } else Modifier),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(painterResource(placeIcon(followed)), contentDescription = null, tint = if (onPicture || followed?.home == true) ink else quiet, modifier = Modifier.size(20.dp))
      Spacer(Modifier.width(6.dp))
      val size = held(22.sp, 28f)
      Box(Modifier.weight(1f, fill = false)) {
        BasicText(
          snap.place.label,
          style = LocalTextStyle.current.merge(TextStyle(color = ink, fontSize = size, fontWeight = FontWeight.Bold)),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          autoSize = TextAutoSize.StepBased(minFontSize = size * 0.6f, maxFontSize = size, stepSize = 0.5.sp),
        )
      }
      if (menu != null) Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = quiet, modifier = Modifier.padding(start = 2.dp).size(16.dp).rotate(90f))
    }
    if (menu != null) {
      DropdownMenu(
        expanded = open,
        onDismissRequest = { open = false },
        modifier = Modifier.widthIn(min = 300.dp, max = 380.dp),
        shape = RoundedCornerShape(12.dp),
        containerColor = VigieColors.Bar.copy(alpha = 1f),
      ) {
        // Without the shadow of the words of a cover.
        CompositionLocalProvider(LocalTextStyle provides LocalTextStyle.current.copy(color = Color.Unspecified, shadow = null)) {
          PageSize {
            PlacesMenuItems(
              menu.app,
              followed?.key,
              onPick = {
                open = false
                menu.select(it)
              },
              onAdd = {
                open = false
                menu.onAdd()
              },
              onMap = {
                open = false
                menu.onMap()
              },
              onManage = {
                open = false
                menu.onManage()
              },
            )
          }
        }
      }
    }
  }
}

/** The mark of the warnings, the bell, the map and the settings, one round button each. */
@Composable
private fun HeadButtons(top: PageTop, wallNowUtc: Long, onPicture: Boolean, bannerUnder: Boolean) {
  val said = HeadWarnings.of(top.state, Vigil.nowUtc(top.state.snapshot, wallNowUtc))
  Spacer(Modifier.width(6.dp))
  // On the page Heures, where the beach's is told, the mark goes on opening the warnings of the place when it has some. Over the
  // banner that says the same in words, no mark, but its room: the name beside it is as large on every page.
  if (bannerUnder) Spacer(Modifier.width(HEAD_ROW.dp))
  else
    VigilMark(
      said.beach?.takeIf { said.beachMark } ?: said.official,
      if (said.beachMark) top.onBeachWarning ?: top.onWarnings.takeIf { said.official.view.live.isNotEmpty() } else top.onWarnings,
      onPicture,
    )
  LocalHeadBell.current?.let { b ->
    Spacer(Modifier.width(6.dp))
    HeadBell(b.on, onPicture, b.open)
  }
  LocalOpenMap.current?.let { onMap ->
    Spacer(Modifier.width(6.dp))
    HeadButton(R.drawable.ic_map, stringResource(R.string.map_open), onPicture, onMap)
  }
  Spacer(Modifier.width(6.dp))
  HeadButton(R.drawable.ic_settings, stringResource(R.string.settings_title), onPicture, top.onSettings)
}

/** A round button of the head. */
@Composable
private fun HeadButton(@DrawableRes icon: Int, label: String, cover: Boolean, onClick: () -> Unit) {
  Box(
    Modifier.size(HEAD_ROW.dp).clip(CircleShape).background(if (cover) CoverInk.Button else VigieColors.Ink.copy(alpha = 0.12f)).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Icon(painterResource(icon), label, tint = if (cover) Color.White else VigieColors.Text, modifier = Modifier.size(20.dp))
  }
}

/** The pages of the bar for the place of the page, [tab] the one open. */
@Composable
private fun PagesBar(state: HomeState.Ready, tab: Tab, onTab: (Tab) -> Unit, onPicture: Boolean) {
  val now = rememberWallNowUtc()
  val tabs = LocalSettings.current.bar(tab.page) { hasPage(it, state.snapshot.point, now) }.map(Tab::of)
  val shown = if (tab in tabs) tab else Tab.Home
  BoardPages(tabs.map { stringResource(it.label) }, tabs.indexOf(shown), { onTab(tabs[it]) }, onPicture = onPicture)
}

/**
 * The warnings of the head, one mark, that of the place or of the beach followed, the strongest: the green check when none is in
 * force and data is fresh, grey when no official source is read here, unreadable, expired/unknown or stale, the colour of
 * the highest level when warnings are active or last known; warnings, expired, and unknown states open [WarningsScreen], a warning
 * of the beach the page Heures. [onWarnings] null: there is nothing more to see.
 */
@Composable
private fun VigilMark(report: Vigil.Report, onWarnings: (() -> Unit)?, cover: Boolean = false) {
  val (icon, color, words) =
    when (report.status) {
      Vigil.Status.None -> Triple(R.drawable.ic_check, VigieColors.Good, R.string.vigil_none)
      Vigil.Status.NoSource -> Triple(R.drawable.ic_check, VigieColors.Text3, R.string.vigil_nosource)
      Vigil.Status.Unread -> Triple(R.drawable.ic_warning, VigieColors.Text3, R.string.vigil_unread)
      Vigil.Status.Warnings,
      Vigil.Status.LastKnownWarnings -> Triple(R.drawable.ic_warning, VigieColors.warning(report.view.level), R.string.vigil_open)
      Vigil.Status.ExpiredUnknown,
      Vigil.Status.StatusUnknown -> Triple(R.drawable.ic_warning, VigieColors.Text3, R.string.vigil_open)
    }
  val open =
    report.status == Vigil.Status.Warnings ||
      report.status == Vigil.Status.LastKnownWarnings ||
      report.status == Vigil.Status.ExpiredUnknown ||
      report.status == Vigil.Status.StatusUnknown
  Box(
    Modifier.size(HEAD_ROW.dp).clip(CircleShape).background(if (cover) CoverInk.Button else VigieColors.Ink.copy(alpha = 0.12f)).then(if (open && onWarnings != null) Modifier.clickable(role = Role.Button, onClick = onWarnings) else Modifier),
    contentAlignment = Alignment.Center,
  ) {
    Icon(painterResource(icon), if (open && onWarnings == null) Vigil.levelTitle(report.view.level) else stringResource(words), tint = if (cover) CoverInk.mark(report.status, report.view.level) else color, modifier = Modifier.size(21.dp))
  }
}

/**
 * Ticks at each minute boundary so warning expirations and read-age labels update while a screen stays open, and at once when the app
 * comes back to the front: a wait stands still while the phone sleeps, and an answer hours old would pass for one of now.
 */
@Composable
internal fun rememberWallNowUtc(): Long {
  val owner = LocalLifecycleOwner.current
  val now by
    produceState(System.currentTimeMillis() / 1000, owner) {
      owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
        while (true) {
          val ms = System.currentTimeMillis()
          value = ms / 1000
          delay(60_000 - ms % 60_000 + 50)
        }
      }
    }
  return now
}

/**
 * What a page says of the read: short, beside its title (« Relevé à 14 h 36 », « Mise à jour… »), or longer, on a line of its own. [inHead]: it holds in the
 * line under the name of the place ([PageHead]).
 */
internal class ReadNote(val text: String, val color: Color, val ownLine: Boolean, val inHead: Boolean = !ownLine)

@Composable
internal fun readNote(state: HomeState.Ready, wallNowUtc: Long = rememberWallNowUtc()): ReadNote {
  val p = state.snapshot.point
  val hasTime = p.serverUtc > 0L
  val now = Vigil.nowUtc(state.snapshot, wallNowUtc)
  val readTime = if (hasTime) Words.readTime(p.serverUtc, now, p.utcOffsetS) else null
  val old = hasTime && now - p.serverUtc >= Words.OLD_READ_S
  return when {
    state.error != null && readTime != null -> ReadNote(stringResource(R.string.old_data, readTime, state.error), VigieColors.Warning, true)
    state.error != null -> ReadNote(state.error, VigieColors.Warning, true)
    state.refreshing && old && readTime != null -> ReadNote(stringResource(R.string.old_data_refreshing, readTime), VigieColors.Text3, true)
    state.refreshing && hasTime ->
      ReadNote(stringResource(R.string.read_at_refreshing, Words.clock(p.serverUtc, p.utcOffsetS)), VigieColors.Text3, true, inHead = true)
    state.refreshing -> ReadNote(stringResource(R.string.refreshing), VigieColors.Text3, false)
    hasTime -> ReadNote(stringResource(R.string.read_at, Words.clock(p.serverUtc, p.utcOffsetS)), VigieColors.Text3, false)
    else -> ReadNote("", VigieColors.Text3, false)
  }
}

@Composable
internal fun Credits(text: String) {
  Text(text, color = VigieColors.Text3, style = MaterialTheme.typography.labelMedium)
}

// ----------------------------------------------------------------------------------------------------------- the tabs

/**
 * Accueil and Détails: the home and Details pages of the Home Assistant card, drawn natively (board/), in the card of the head:
 * now, the rain of the hour, the season, the next 24 hours and the days; the rain until noon, by 5 and 15 minutes, 48 hours
 * and the chances of the ensembles. As in the card, the rain tile opens the Détails; no swipe between the two (a swipe changes
 * the place). The clock is the phone's: a copy read without network shows its hours from now on. [journey] is the card of a
 * journey of « Ici » ([TravelCardView]), above the board. The rain of [place] has the button of its rain alert, on the rain
 * tile (D1), on the card of a calm place in the Détails and under their rain (D2); its gusts and its hail have their bells in the block by quarter hour
 * of the Détails (G2). The blocks are those chosen for the place, or for every place ([lookAt]); [onSelect] makes it the place shown before
 * a page that follows it opens.
 * The Accueil has the landscape of its place over it, wide and high as on the beach and in the mountain ([HomeCoverPage]); without one, abroad, it keeps the top of
 * the other pages and its weather in large.
 */
@Composable
private fun HomeTab(top: PageTop, place: FollowedPlace, choices: Choices, sea: SeaReads, nearby: NearbyReads, journey: (@Composable () -> Unit)?, onTemperature: (() -> Unit)?, onSelect: () -> Unit) {
  val state = top.state
  val tab = top.tab
  val onTab = top.onTab
  val snap = state.snapshot
  val p = snap.point
  val now = rememberWallNowUtc()
  val vigilNow = Vigil.nowUtc(snap, now)
  val warnings = HeadWarnings.of(state, vigilNow)
  val hasDetails = DetailsBoard.available(p, now)
  val openRain = LocalOpenRain.current
  // The alert switched on: « Prévenu · 15 min »; off or none: « Me prévenir ».
  val lead = place.rain?.takeIf { it.on }?.leadMinutes
  val pill: (@Composable () -> Unit)? = openRain?.let { open -> { RainPill(lead) { open(place.key) } } }
  val button: (@Composable () -> Unit)? = openRain?.let { open -> { RainButton(lead) { open(place.key) } } }
  // G2: the bells of the gusts and of the hail in the block by quarter hour.
  val gusts = LocalOpenGust.current?.let { gustBells(place, it) }
  val comingRoutes = if (tab == Tab.Home) LocalComingRoutes.current(vigilNow) else emptyList()
  val openSavedRoute = LocalOpenSavedRoute.current
  // A touch on an hour, a day or the title of a strip: the page of that day.
  val openDay by rememberUpdatedState(LocalOpenDay.current)
  // What a touch opens is a setting: that page by default, the Détails, or nothing.
  val settings = LocalSettings.current
  val showDetails by rememberUpdatedState({ onTab(Tab.Details) })
  val onDay: OpenDay? =
    remember(place.key, settings.tapStrip, hasDetails) {
      when {
        settings.tapStrip == Tap.Nothing -> null
        settings.tapStrip == Tap.Details && hasDetails -> { _, _ -> showDetails() }
        else -> { day, hour -> openDay(place.key, day, hour) }
      }
    }
  val onRain: (() -> Unit)? =
    when {
      settings.tapRain == Tap.Nothing -> null
      settings.tapRain == Tap.Day -> ({ openDay(place.key, HomeBoard.localDay(now, p.utcOffsetS), null) })
      hasDetails -> ({ onTab(Tab.Details) })
      else -> null
    }
  val board = !(hasDetails && tab == Tab.Details)
  val pictures = LocalPictureChoice.current
  val chosenPicture = if (pictures != null) pictures.of(place) else place.picture
  val photo = rememberPlacePhoto((chosenPicture as? PlacePicture.Photo)?.takeIf { board }).takeUnless { it == PhotoState.Missing }
  val drawing = if (board) HomeCover.chosen(rememberHomeDrawing(place, p.serverUtc, sea, nearby), chosenPicture, place.place) else HomeCover.Drawing.None
  // The picture one is choosing is at the top of the page, which goes up on a short screen: its landscape is over the drawer, not under it.
  val scroll = LocalPageScroll.current
  val choosing = pictures?.key == place.key
  val hides = if (choosing) pictures.hides else 0
  val windowH = LocalWindowInfo.current.containerSize.height
  val coverH = with(LocalDensity.current) { rememberCoverSize(mountain = false).h.dp.roundToPx() }
  val seen = drawing as? HomeCover.Drawing.Of
  val (drawn, undraw) = rememberDrawn(seen?.place)
  val covered = drawing == HomeCover.Drawing.Reading || drawn != null || photo != null
  var chose by remember { mutableStateOf(false) }
  LaunchedEffect(choosing, hides, covered) {
    if (choosing) scroll?.animateScrollTo(if (covered) (coverH - (windowH - hides)).coerceAtLeast(0) else 0) else if (chose) scroll?.animateScrollTo(0)
    chose = choosing
  }
  val look = lookAt(place).let { if (covered) it else it.uncovered }
  val chosen = rememberHomeHour(place.key)
  // Only the block « Jour et heures » chooses an hour: without it the whole page is now.
  val then = if (board && HomeBlock.DayHours in look.drawn) homeThen(state, chosen) else null
  val openSpots = LocalOpenSpots.current
  val asked = LocalAskedOuting.current
  val opens =
    HomeOpens(
      hours = { onTab(Tab.Hours) },
      outing = {
        asked.value = AskedOuting(it, null)
        onTab(Tab.Sea)
      },
      spots = openSpots,
      trip = { trip, leavesUtc -> openSavedRoute(trip, GoBlock.WAY, leavesUtc) },
      beach = LocalOpenBeach.current,
      area = LocalOpenArea.current,
    )
  val photoWords = stringResource(R.string.picture_photo_still)
  val picture = if (covered) homePicture(drawing, place, p, now, then, look.againstYesterday, sea, nearby).let { if (photo != null) it.underPhoto(photoWords) else it } else null
  val more = if (board) homeExtras(state, place, look, now, chosen, sea, nearby, opens, choices, then?.at, if (covered) drawing else HomeCover.Drawing.None, picture?.credits) else null
  val onNow = { chosen.choose(null, null) }
  val page: @Composable () -> Unit = {
    journey?.invoke()
    GoBlock.small(more?.first?.toldTrip, comingRoutes)?.let { (saved, sched) ->
      val dir = sched?.direction ?: RouteDirection.OUTBOUND
      val dirText = stringResource(if (dir == RouteDirection.OUTBOUND) R.string.route_outbound else R.string.route_return)
      val leaves = sched?.let { RouteStore.departure(it, vigilNow) }
      val sub =
        if (sched != null) stringResource(R.string.routes_home_card_sub, dirText, leaves?.let { GoWords.time(it.utc, it.offsetS) } ?: sched.departureLocalTime)
        else dirText
      Row(
        Modifier.fillMaxWidth()
          .clip(RoundedCornerShape(12.dp))
          .background(VigieColors.Ink.copy(alpha = 0.06f))
          .border(1.dp, VigieColors.GlassBorder, RoundedCornerShape(12.dp))
          .clickable { openSavedRoute(saved, dir, leaves?.utc) }
          .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(painterResource(R.drawable.ic_route), null, tint = VigieColors.Accent, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
          Text(stringResource(R.string.routes_home_card_title, saved.name), color = VigieColors.Text, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
          Text(sub, color = VigieColors.Text3, fontSize = 11.5.sp)
        }
        Text(stringResource(R.string.routes_home_card_open), color = VigieColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
      }
    }
    if (!board) DetailsBoardView(p, now, rainAlert = button, rainPill = pill, gustBells = gusts, full = settings.detailsFull)
    else
      CompositionLocalProvider(LocalOpenWords provides if (settings.tapStrip == Tap.Details && hasDetails) R.string.details_open else R.string.day_open) {
        HomeBoardView(p, now, onRain = onRain, rainAlert = pill, look = look, onDay = onDay, place = place.place, extras = more?.first, then = then, onTemperature = onTemperature, covered = covered)
      }
  }
  // What ends the page: in the card under a picture, whose margin the page itself has not.
  val foot: @Composable () -> Unit = {
    if (board) {
      val open = LocalOpenHomeLook.current
      Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
          stringResource(R.string.home_customise),
          color = VigieColors.Text2,
          style = MaterialTheme.typography.labelLarge,
          modifier =
            Modifier.clip(RoundedCornerShape(50))
              .border(1.5.dp, VigieColors.GlassBorder, RoundedCornerShape(50))
              .clickable(role = Role.Button) {
                onSelect()
                open()
              }
              .heightIn(min = 48.dp)
              .wrapContentHeight()
              .padding(horizontal = 18.dp),
        )
      }
    }
    // The foot of the Détails names them already, with the models.
    if (p.provider != null && (board || !DetailsBoard.namesWeather(p))) Credits(stringResource(R.string.credits_weather, p.provider))
    DetailsBoard.cloudCredit(p.weatherAttribution)?.let { Credits(it) }
    more?.second?.forEach { Credits(it) }
    if (photo == null && seen != null && drawn != null && picturedPlace(drawn)) Credits(DrawnScenes.reliefCredit(drawn))
    val shownVigils = listOfNotNull(warnings.official, warnings.beach).flatMap(Vigil::credited)
    if (shownVigils.isNotEmpty()) Credits(stringResource(R.string.credits_vigil, Vigil.issuers(shownVigils)))
  }
  if (picture != null) {
    val card = more?.first?.covered?.takeIf { then == null }
    HomeCoverPage(
      rememberCoverSize(mountain = photo == null && mountainous(seen?.place)),
      drawn,
      undraw,
      picture,
      place.place.lat,
      place.place.lon,
      go = card?.let { HomeCover.answer(it, it.offsetS ?: p.utcOffsetS) },
      onGo = card?.let { c -> more.first.open?.let { open -> { open(c) } } },
      onTemperature = onTemperature,
      alerts =
        if (warnings.place == null && warnings.beach == null && warnings.hazards == null) null
        else {
          {
            // The beach of the warning is named under it, unless the place is at that very one, which the picture shows.
            val beach = snap.favourite?.takeIf { f -> seen?.shore.let { it == null || it.afar || it.spot != f.id } }?.let { SeaBoard.shortName(it.name) }
            CoverWarnings(warnings.copy(beach = warnings.beach?.let { Vigil.unnamed(it, snap.favourite) }), vigilNow, p.utcOffsetS, Vigil.readUtc(snap, vigilNow), snap.favourite?.generatedUtc ?: 0L, beach, then != null, top.onWarnings, top.onBeachWarning)
          }
        },
      head = { PageHead(top, onPicture = true, hour = then?.let { Words.readoutTitle(it.at, p.utcOffsetS) }, onNow = onNow, bannerUnder = warnings.place != null || warnings.beach != null) },
      photo = photo,
      onHold = pictures?.let { { onSelect(); it.open(place) } },
    ) {
      page()
      foot()
    }
  } else {
    CardHead(top, then = then?.at, onNow = onNow) { page() }
    foot()
  }
}

/**
 * Mer: the Sea page of the Home Assistant card (board/SeaBoard*), in the card of the head: a tab per followed spot of the place,
 * then the beach shown (its tide and water, its tiles, its activities hour by hour, the tide and the next hours). A beach is
 * read when it shows (its copy on the phone first): again after 10 minutes, or after a minute when the place is read again (a
 * pull to refresh). A copy shown because the read failed says how old it is. The tab
 * of the beach shown carries its star, full: a touch stops following the spot ([onUnstar], with the words of its note).
 */
@Composable
private fun SeaTab(top: PageTop, place: FollowedPlace, followed: Set<String>, sea: SeaReads, nearby: NearbyReads, onUnstar: (String, String) -> Unit) {
  val state = top.state
  val snap = state.snapshot
  val ids = place.spots
  LaunchedEffect(followed) { sea.keepOnly(followed) }
  if (ids.isEmpty()) return
  var shown by rememberSaveable(place.key) { mutableIntStateOf(0) }
  // The spot a notification of a slot named, once.
  val askedSpot by sea.askedSpot.collectAsStateWithLifecycle()
  val pageShown = LocalPageShown.current
  LaunchedEffect(askedSpot, ids, pageShown) {
    val k = if (pageShown) ids.indexOf(askedSpot) else -1
    if (k >= 0) {
      shown = k
      sea.spotShown()
    }
  }
  val i = shown.coerceIn(0, ids.lastIndex)
  val id = ids[i]
  val beaches by sea.beaches.collectAsStateWithLifecycle()
  val b = beaches[id] ?: BeachState()
  val readAt = remember(id) { snap.point.serverUtc }
  LaunchedEffect(id, snap.point.serverUtc) { sea.ask(id, if (snap.point.serverUtc == readAt) 10 * 60L else 60L) }
  // The names of the overview, or the one the beach gives; « Plage 2 » without either, as the card.
  val names = ids.mapIndexed { j, s -> (if (j == i) b.beach?.spot?.name else null) ?: snap.spots.firstOrNull { it.id == s }?.name }
  val now = rememberWallNowUtc()
  val status =
    when {
      b.beach != null -> null
      b.failed -> stringResource(R.string.sea_unread)
      else -> stringResource(R.string.sea_loading)
    }
  val old = b.beach?.takeIf { b.failed && now - it.readUtc >= Words.OLD_READ_S }
  val note = old?.let { stringResource(R.string.sea_old, Words.readTime(it.readUtc, now, snap.point.utcOffsetS)) }
  // E2: a bell at the end of each activity line, to be told of its good slots here.
  val link = LocalSpotAlerts.current
  val bells = b.beach?.let { beach -> link?.let { slotBells(it, beach, names[i]) } }
  // The star of the beach shown, in its tab (the card's, sketch B « dans l'onglet »): a spot of this tab is followed, its star full.
  val shownName = names[i] ?: SeaBoard.beachN(i)
  val unstarred = stringResource(R.string.map_unstarred, shownName)
  val star = BeachStar(on = true, label = stringResource(R.string.map_unstar, shownName)) { onUnstar(unstarred, id) }
  val settings by AppSettingsStore.of(LocalContext.current).settings.collectAsStateWithLifecycle()
  val chips = names.mapIndexed { j, n -> SeaBoard.shortName(n) ?: SeaBoard.beachN(j) }
  val onHours = if (settings.shows(AppPage.Hours)) ({ top.onTab(Tab.Hours) }) else null
  // A beach the app has a drawing for opens on it; the others keep their page.
  val size = rememberCoverSize(mountain = false)
  val (drawn, undraw) = rememberDrawn(b.beach?.spot?.let { DrawnScenes.beachOf(it) ?: BeachKinds.of(it) })
  if (drawn != null && b.beach != null) {
    SeaCoverPage(
      size,
      drawn,
      undraw,
      beach = b.beach,
      name = shownName,
      where = null,
      tabs = chips,
      selected = i,
      onSelect = { shown = it },
      star = star,
      go = beachGo(state, place, b.beach, shownName, now, nearby),
      note = note,
      now = now,
      offsetS = snap.point.utcOffsetS,
      bells = bells,
      table = settings.seaTable,
      onHours = onHours,
      head = { hour -> PageHead(top, onPicture = true, hour) },
    ) {
      AccentAction(R.drawable.ic_add, stringResource(R.string.sea_choose), LocalOpenSpots.current)
    }
    return
  }
  CardHead(top) {
    OutingsBackLine()
    SeaBoardView(
      tabs = chips,
      selected = i,
      onSelect = { shown = it },
      name = shownName,
      beach = b.beach,
      status = status,
      note = note,
      now = now,
      offsetS = snap.point.utcOffsetS,
      bells = bells,
      star = star,
      table = settings.seaTable,
      onHours = onHours,
    )
  }
  AccentAction(R.drawable.ic_add, stringResource(R.string.sea_choose), LocalOpenSpots.current)
}

/** « Plus suivi : … » after the star of a beach's tab, and what « Annuler » puts back. */
private class UnstarNote(val text: String, val undo: HomeViewModel.Unstarred)

/** How long « Plus suivi » and its « Annuler » show, as on the sea map. */
private const val UNSTAR_NOTE_MS = 6_000L

/** The note of a star taken away in the Mer tab, with « Annuler » (the sea map's note), at the foot of the screen: nothing of the page moves for it. */
@Composable
private fun UnstarBar(text: String, onUndo: () -> Unit) {
  Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)).padding(horizontal = evenSide() + gapSide(), vertical = 10.dp), contentAlignment = Alignment.BottomCenter) {
    Row(
      Modifier.widthIn(max = 600.dp).fillMaxWidth().background(VigieColors.Bar.copy(alpha = 1f), RoundedCornerShape(12.dp)).border(1.dp, VigieColors.GlassBorder, RoundedCornerShape(12.dp)).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(text, color = VigieColors.Text, fontSize = 14.sp, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
      TextButton(onClick = onUndo) { Text(stringResource(R.string.map_undo), color = VigieColors.Accent, fontWeight = FontWeight.Bold) }
    }
  }
}

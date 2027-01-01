package fr.auxfilsdesidees.vigie.ui.map

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Paint
import android.graphics.PointF
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.BeachTide
import fr.auxfilsdesidees.vigie.data.BundledMap
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.Choices
import fr.auxfilsdesidees.vigie.data.Favourites
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Geo
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.MapActivity
import fr.auxfilsdesidees.vigie.data.MapBackground
import fr.auxfilsdesidees.vigie.data.MapWeather
import fr.auxfilsdesidees.vigie.data.NearBeach
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.PillVerdict
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceAsks
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.PlaceIcon
import fr.auxfilsdesidees.vigie.data.PlaceMarks
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Radar
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.data.Starred
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownWeather
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.WindField
import fr.auxfilsdesidees.vigie.data.WindUnit
import fr.auxfilsdesidees.vigie.ui.ActivityGlyph
import fr.auxfilsdesidees.vigie.ui.AskAgain
import fr.auxfilsdesidees.vigie.ui.BeachState
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.Credits
import fr.auxfilsdesidees.vigie.ui.HomeViewModel
import fr.auxfilsdesidees.vigie.ui.Locator
import fr.auxfilsdesidees.vigie.ui.Motion
import fr.auxfilsdesidees.vigie.ui.NamingForm
import fr.auxfilsdesidees.vigie.ui.PictureLine
import fr.auxfilsdesidees.vigie.ui.NearbyViewModel
import fr.auxfilsdesidees.vigie.ui.TownWarnings
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.WarningsAlone
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.board.BeachPartView
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeBoardView
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoardView
import fr.auxfilsdesidees.vigie.ui.board.SeaSurf
import fr.auxfilsdesidees.vigie.ui.board.SkiBoardView
import fr.auxfilsdesidees.vigie.ui.chosenEdge
import fr.auxfilsdesidees.vigie.ui.chosenWords
import fr.auxfilsdesidees.vigie.ui.coordsText
import fr.auxfilsdesidees.vigie.ui.dangerNow
import fr.auxfilsdesidees.vigie.ui.dangerOver
import fr.auxfilsdesidees.vigie.ui.errorText
import fr.auxfilsdesidees.vigie.ui.lookAt
import fr.auxfilsdesidees.vigie.ui.of
import fr.auxfilsdesidees.vigie.ui.openExternalUri
import fr.auxfilsdesidees.vigie.ui.rememberWallNowUtc
import fr.auxfilsdesidees.vigie.ui.scene.BeachKinds
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.SpotWaves
import fr.auxfilsdesidees.vigie.ui.skiNotes
import fr.auxfilsdesidees.vigie.ui.snowBelowAsk
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.StatusBarInk
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import fr.auxfilsdesidees.vigie.ui.waiting
import fr.auxfilsdesidees.vigie.ui.wavesOf
import java.util.Locale
import java.util.TimeZone
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * The sea map, as the site's `/sea` (the sketches chosen by the author on 28/11/2026): the site's dark base map
 * (OpenFreeMap) in full screen, a pin per spot for the activity of the chip chosen, the search of a beach or a town, the
 * phone's position when asked for, and the credits of the base map, always shown. It opens on the place shown by the
 * tabs; the system's back, or the arrow, goes back to them. Only the search stays at the top: everything else is under
 * one button at the foot of the map (the author's sketch « B revu », 02/12/2026), whose menu has a page for each part — the
 * activity, the rain radar, the wind measured and forecast, the tides, the towns' weather, the base map (the IGN's plan or its
 * photographs instead of the dark plan) and the legend with every source. Its lines turn a layer on or off; the radar's
 * frise of time (Play and the slider) shows at the foot of the map only when chosen there. Each choice is kept.
 *
 * A touch on a spot, a followed place or a town of the base map opens its sheet from the bottom: the beach as the Mer tab
 * draws it, or the town's weather as the Accueil. Its star follows it ([Favourites]): the Accueil, the Mer tab and the
 * widgets read it, and a note says where it went, with « Annuler » for six seconds.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SeaMapScreen(
  viewModel: SeaMapViewModel,
  home: HomeViewModel,
  nearby: NearbyViewModel? = null,
  routeStore: RouteStore? = null,
  onPicture: (String) -> Unit = {},
  onBack: () -> Unit,
) {
  val ui by viewModel.ui.collectAsStateWithLifecycle()
  val app by home.app.collectAsStateWithLifecycle()
  val sheet by viewModel.sheet.collectAsStateWithLifecycle()
  LaunchedEffect(Unit) { viewModel.weather.followUnit() }
  val weather by viewModel.weather.state.collectAsStateWithLifecycle()
  val towns by viewModel.townWeather.state.collectAsStateWithLifecycle()
  val flow by viewModel.windField.state.collectAsStateWithLifecycle()
  val tide by viewModel.tideField.state.collectAsStateWithLifecycle()
  val routeState by viewModel.route.collectAsStateWithLifecycle()
  val savedRoutes = routeStore?.routes?.collectAsStateWithLifecycle()?.value.orEmpty()
  val keptNearby = nearby?.kept?.collectAsStateWithLifecycle()?.value.orEmpty()
  val choices = app.choices
  val followedSpots = remember(choices) { Favourites.spots(choices) }
  val followedPlaces = remember(choices) { Favourites.places(choices) }
  val context = LocalContext.current
  val resources = LocalResources.current
  val density = LocalDensity.current
  val scope = rememberCoroutineScope()
  val extraPlaces by viewModel.townWeather.extraPlaces.collectAsStateWithLifecycle()
  val configuration = LocalConfiguration.current
  LaunchedEffect(viewModel, configuration) {
    Lang.sync(context)
    viewModel.load()
    viewModel.townWeather.loadExtraPlaces()
  }

  // Where the map looks, kept when the screen turns: the place shown at first.
  var camera by rememberSaveable { mutableStateOf(choices.currentPlace?.place?.let { listOf(it.lat, it.lon, START_ZOOM) } ?: FRANCE) }
  val timing = remember { MapTiming() }
  val mapView = rememberMapView()
  var map by remember { mutableStateOf<MapLibreMap?>(null) }
  var style by remember { mutableStateOf<Style?>(null) }
  var me by remember { mutableStateOf<Pair<Double, Double>?>(null) }
  var locateFailed by remember { mutableStateOf(false) }
  val tall by viewModel.tall.collectAsStateWithLifecycle()
  var note by remember { mutableStateOf<Note?>(null) }
  var starring by remember { mutableStateOf(false) }
  // The name typed for the point picked (null: not naming it) and the picture chosen for it.
  var naming by rememberSaveable { mutableStateOf<String?>(null) }
  var namingIcon by rememberSaveable { mutableStateOf(PlaceIcon.Pin.key) }
  val pickHint by viewModel.pickHint.collectAsStateWithLifecycle()
  // The town the point picked is near (the site's, as for « Ici »): its sheet says it, and the place kept takes its region.
  val pickedPlace = (sheet as? SeaMapViewModel.Sheet.Point)?.place
  val near by produceState<PlaceHit?>(null, pickedPlace) { value = pickedPlace?.let { home.nearTown(it.lat, it.lon) } }
  LaunchedEffect(pickedPlace) { if (pickedPlace == null) naming = null }
  // Measured overlay heights (px) so fitting a calculated route frames it between top bar and bottom summary sheet.
  var routeTopOverlayPx by remember { mutableIntStateOf(0) }
  var routeBottomOverlayPx by remember { mutableIntStateOf(0) }
  // The map's menu, over the foot of the map: open or not, on its first page (null) or one of its pages.
  var menuOpen by rememberSaveable { mutableStateOf(false) }
  var page by rememberSaveable { mutableStateOf<MenuPage?>(null) }
  // The bar of the tides taken down to its hours, to see the foot of the map.
  var tideFolded by rememberSaveable { mutableStateOf(false) }
  // Where the wind's badges were laid out last: the view and the zoom (again after each move, and while zooming).
  var windView by remember { mutableStateOf<Pair<GeoBox, Double>?>(null) }
  // The phone's animations are off: nothing runs on the map by itself.
  val animationsOff = Motion.off || remember { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
  // The forecast wind's trails, still when the phone's animations are off (the site's "reduce motion"), or on a phone too old to
  // draw them as triangles (Android 9 and before): stroked one by one, they are drawn once after each move.
  val flowEngine = remember {
    WindFlow(still = animationsOff || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q)
  }

  /** The share of the screen the sheet takes, and how far down the top bar goes: the point touched stays between them. */
  fun sheetPx(): Double = mapView.height * (if (viewModel.tall.value) SHEET_TALL else SHEET_SHORT).toDouble()
  val topPx = with(density) { TOP_BAR.toPx() }.toDouble()

  /** Takes the map to a point, above the sheet when one is open. */
  fun goTo(lat: Double, lon: Double, zoom: Double, open: Boolean) {
    val m = map ?: return
    val bottom = if (open) sheetPx() else 0.0
    m.animateCamera(CameraUpdateFactory.newCameraPosition(CameraPosition.Builder().target(LatLng(lat, lon)).zoom(zoom).padding(0.0, if (open) topPx else 0.0, 0.0, bottom).build()))
  }

  /** For the tides, asked for where there is no sea: the coast found for them, up to where their bar does not hide it. */
  fun toTheCoast(sea: Pair<Double, Double>) {
    val m = map ?: return
    val dpPerDegree = 512 * 2.0.pow(TIDES_ZOOM) / 360
    val down = mapView.height / density.density * (0.5 - TIDES_AT)
    val lat = TideFrame.unmercator(TideFrame.mercator(sea.first) - down / dpPerDegree)
    // Without the room a sheet closed since had been given.
    val coast = CameraPosition.Builder().target(LatLng(lat, sea.second)).zoom(TIDES_ZOOM).padding(0.0, 0.0, 0.0, 0.0).build()
    m.animateCamera(CameraUpdateFactory.newCameraPosition(coast), TIDES_BACK_MS)
  }

  /** The point touched, brought above the sheet when the sheet would hide it; the map stays where it is otherwise. */
  fun reveal(m: MapLibreMap, at: PointF, lat: Double, lon: Double) {
    if (at.y < mapView.height - sheetPx() - with(density) { 24.dp.toPx() } && at.y > topPx) return
    goTo(lat, lon, m.cameraPosition.zoom, open = true)
  }

  // The pills of the beaches on the map, by its zoom.
  val spotsOnMap = remember { SpotsOnMap(density.density) }
  val onTap by rememberUpdatedState<(MapLibreMap, LatLng) -> Unit> { m, latLng ->
    val at = m.projection.toScreenLocation(latLng)
    when (val pick = MapLayers.pick(m, ui.townLayers, at, with(density) { TOUCH.toPx() })) {
      // A beach, or the list of a place that has several, of one that is a followed place too also.
      is MapLayers.Pick.Spot ->
        // The beach whose sheet is open keeps it, and the list it was opened from.
        spotsOnMap.shown.value.firstOrNull { it.pill.id == pick.id && (it.pill.place || it.pill.id != (sheet as? SeaMapViewModel.Sheet.Spot)?.spot?.id) }?.let { s ->
          val group = SeaMapViewModel.Sheet.Group(s.name, s.pill.pins.map { it.id }, s.kept?.key)
          val sheet = if (s.kept != null || s.pill.pins.size >= LIST_FROM) group else viewModel.spot(s.pill.pin.id)?.let { SeaMapViewModel.Sheet.Spot(it) }
          sheet?.let {
            viewModel.open(it)
            reveal(m, at, s.pill.lat, s.pill.lon)
          }
        }
      is MapLayers.Pick.Ski ->
        viewModel.skiArea(pick.id)?.let {
          viewModel.open(SeaMapViewModel.Sheet.Ski(it))
          reveal(m, at, it.lat, it.lon)
        }
      is MapLayers.Pick.Followed ->
        choices.places.firstOrNull { it.key == pick.key }?.let {
          viewModel.open(viewModel.followedSheet(it))
          reveal(m, at, it.place.lat, it.place.lon)
        }
      is MapLayers.Pick.Town -> {
        val place =
          if (pick.kind == TownKind.Town) townAt(choices, pick)
          else Place(pick.name, round4(pick.lat), round4(pick.lon))
        viewModel.open(viewModel.townSheet(place, pick.kind, pick.placeId))
        reveal(m, at, place.lat, place.lon)
      }
      // A badge of the wind: what it measured, in a note (the site's bubble).
      is MapLayers.Pick.Wind ->
        viewModel.weather.state.value.windMap?.points?.firstOrNull { it.id == pick.id }?.let { p ->
          val now = System.currentTimeMillis()
          val lines = WeatherWords.windLines(p, TimeZone.getDefault().getOffset(now) / 1000, viewModel.weather.state.value.unit)
          note = Note(lines.joinToString("\n"), title = WeatherWords.windName(p))
        }
      is MapLayers.Pick.RouteStop -> {
        viewModel.open(SeaMapViewModel.Sheet.RouteStop(pick.index))
        viewModel.route.value.plan?.samples?.firstOrNull { it.index == pick.index }?.let { s ->
          reveal(m, at, s.lat, s.lon)
        }
      }
      // A port of the tides: its own curve, without another read.
      is MapLayers.Pick.Port ->
        TidePorts.byId(pick.id)?.let {
          viewModel.open(SeaMapViewModel.Sheet.Port(it))
          reveal(m, at, it.lat, it.lon)
        }
      // The map touched elsewhere: the sheet and the menu close.
      null -> {
        viewModel.close()
        menuOpen = false
      }
    }
  }

  // A long press anywhere: a compact sheet ("Ce point") with Keep / Open, no weather fetched before Open.
  val onPick by rememberUpdatedState<(MapLibreMap, LatLng) -> Unit> { m, latLng ->
    menuOpen = false
    naming = null
    val place = Place("", round4(latLng.latitude), round4(latLng.longitude))
    viewModel.open(SeaMapViewModel.Sheet.Point(place))
    reveal(m, m.projection.toScreenLocation(latLng), place.lat, place.lon)
  }

  val styleNow by rememberUpdatedState(style)
  // The parts of the map under the search and the chips (above) and the cards (below), px: the labels of the ports go elsewhere.
  val covers = remember { HashMap<String, TownPicker.Cover>() }
  // The words of the tides also keep out of the phone's own bars, over which the map goes on.
  val bars = WindowInsets.systemBars
  val tidePainter =
    remember(map) {
      map?.let {
        TidePainter(mapView, it, context.resources.displayMetrics, animationsOff) {
          val w = mapView.width.toFloat()
          val h = mapView.height.toFloat()
          covers.values +
            listOf(
              TownPicker.Cover(0f, 0f, w, bars.getTop(density).toFloat()),
              TownPicker.Cover(0f, h - bars.getBottom(density), w, h),
              TownPicker.Cover(0f, 0f, bars.getLeft(density, LayoutDirection.Ltr).toFloat(), h),
              TownPicker.Cover(w - bars.getRight(density, LayoutDirection.Ltr), 0f, w, h),
            )
        }
      }
    }

  /** A part of the screen over the map ([cover]; null: no longer): the ports' labels are placed again when it changes. */
  fun setCover(part: String, cover: TownPicker.Cover?) {
    if (covers[part] == cover) return
    if (cover == null) covers.remove(part) else covers[part] = cover
    tidePainter?.placeAgain()
  }
  LaunchedEffect(mapView) {
    mapView.addOnDidFinishRenderingFrameListener { _, _, _ -> if (styleNow != null) timing.mark("first frame with the style") }
    mapView.addOnDidFinishRenderingMapListener { fully -> if (fully && styleNow != null) timing.mark("drawn with every tile") }
    val m = mapView.awaitMap()
    m.uiSettings.apply {
      // The credits are drawn by the app, always visible (below); MapLibre's own button and logo would repeat them.
      isAttributionEnabled = false
      isLogoEnabled = false
      isCompassEnabled = false
      isRotateGesturesEnabled = false
      isTiltGesturesEnabled = false
    }
    m.cameraPosition = CameraPosition.Builder().target(LatLng(camera[0], camera[1])).zoom(camera[2]).build()
    m.addOnCameraIdleListener {
      m.cameraPosition.target?.let { camera = listOf(it.latitude, it.longitude, m.cameraPosition.zoom) }
      val view = viewOf(m)
      viewModel.moveMap(view)
      viewModel.weather.move(view, m.cameraPosition.zoom)
      viewModel.townWeather.move(m.cameraPosition.zoom)
      viewModel.windField.move(view, m.cameraPosition.zoom)
      viewModel.tideField.move(view)
      windView = view to m.cameraPosition.zoom
      flowEngine.moveEnd()
    }
    // While zooming, the badges are laid out again every third of a level, so that they never pile up for long.
    m.addOnCameraMoveListener {
      // No trail lags behind the base map: none is drawn while it moves.
      flowEngine.moveStart()
      val zoom = m.cameraPosition.zoom
      if (abs(zoom - (windView?.second ?: zoom)) >= WIND_RELAYOUT_ZOOM) windView = viewOf(m) to zoom
    }
    m.addOnMapClickListener { latLng ->
      onTap(m, latLng)
      true
    }
    m.addOnMapLongClickListener { latLng ->
      if (viewModel.route.value.pickWaypointIndex != null) {
        viewModel.onMapPickedWaypoint(latLng.latitude, latLng.longitude)
        true
      } else if (!viewModel.route.value.active) {
        onPick(m, latLng)
        true
      } else {
        false
      }
    }
    map = m
    val first = viewOf(m)
    viewModel.moveMap(first)
    viewModel.weather.move(first, m.cameraPosition.zoom)
    viewModel.townWeather.move(m.cameraPosition.zoom)
    viewModel.windField.move(first, m.cameraPosition.zoom)
    viewModel.tideField.move(first)
    windView = first to m.cameraPosition.zoom
  }
  // The base map chosen: its style set once, again when another background is chosen (the pins are added to it again).
  var styleSet by remember { mutableStateOf<String?>(null) }
  LaunchedEffect(map, ui.style) {
    val m = map ?: return@LaunchedEffect
    val json = ui.style ?: return@LaunchedEffect
    if (json == styleSet) return@LaunchedEffect
    styleSet = json
    // The style before is no longer drawn: nothing is added to it while the next one loads.
    style = null
    timing.mark("style given")
    m.setStyle(Style.Builder().fromJson(json)) { loaded ->
      timing.mark("style loaded")
      MapLayers.add(loaded, context)
      style = loaded
    }
  }
  // On the IGN's plan, light, the clock and the icons of the system's bars are drawn dark; as the theme again when the map closes.
  val view = LocalView.current
  StatusBarInk(dark = ui.background == MapBackground.PlanIgn)
  DisposableEffect(ui.background, view) {
    val bars = view.context.activity()?.window?.let { WindowCompat.getInsetsController(it, view) }
    val light = ui.background == MapBackground.PlanIgn
    bars?.isAppearanceLightNavigationBars = light
    onDispose {
      bars?.isAppearanceLightNavigationBars = VigieColors.light
    }
  }
  LaunchedEffect(ui.pinsFailed) { if (ui.pinsFailed) note = Note(resources.getString(R.string.map_pins_failed), null) }
  LaunchedEffect(ui.pinsReadAt) {
    val at = ui.pinsReadAt ?: return@LaunchedEffect
    val now = System.currentTimeMillis()
    note = Note(resources.getString(R.string.map_pins_old, Words.readTime(at / 1000, now / 1000, TimeZone.getDefault().getOffset(now) / 1000)), null)
  }
  LaunchedEffect(ui.backgroundFailed) { if (ui.backgroundFailed != null) note = Note(resources.getString(R.string.map_background_failed), null) }
  // While the tides are on, the other layers step back, their choices kept: the colours and the lines of the sea are read alone.
  // The towns stay: they are on the land, and make room for the labels of the ports.
  // Not over a trip, whose form and summary take the place of their bar: nothing would bring the others back.
  val alone = tide.alone && !routeState.active
  // The radar's bar goes with its images: they do not run on unseen.
  LaunchedEffect(alone) { if (alone) viewModel.weather.pause() }
  val ski = ui.activity == MapActivity.Ski
  // A followed place is a pill among the towns', and has its label while it has none (KeptPills).
  val marked = if (alone) emptyList() else followedPlaces
  // The star of a ski area is on its pill, or on that of the followed place of its name; at its point where neither is there.
  val slopes = if (alone || !ski) emptySet() else keptNearby.toSet()
  LaunchedEffect(slopes) { viewModel.townWeather.slopes.value = slopes }
  val starred = remember(ui.pins, slopes, marked, towns) { KeptPills.marked(ui.pins.filter { it.id in slopes }, marked, towns) }
  LaunchedEffect(style, ui.pins, ski, slopes, starred, alone) {
    style?.let { MapLayers.show(it, if (alone || !ski) emptyList() else ui.pins, slopes, starred, context) }
  }
  LaunchedEffect(marked) { viewModel.townWeather.followed.value = marked }
  // The beaches of the sea: laid out once for the whole coast, then drawn by the zoom.
  val beaches = if (alone || ski) emptyList() else ui.pins
  val spotPills by
    produceState(emptyList<SpotPill>(), beaches, followedSpots, marked, towns.on, configuration.locales) {
      value = withContext(Dispatchers.Default) { SpotLayout.of(beaches, followedSpots, marked, towns.on) { TownPillArt.spotRoom(it, density.density) } }
    }
  val openBeach = (sheet as? SeaMapViewModel.Sheet.Spot)?.spot?.id
  LaunchedEffect(spotPills) { viewModel.townWeather.sea.value = spotPills }
  LaunchedEffect(map, tidePainter, spotPills, marked, openBeach) { map?.let { spotsOnMap.run(it, spotPills, marked, openBeach, viewModel.townWeather, tidePainter?.taken) } }
  val shownSpots by spotsOnMap.shown.collectAsStateWithLifecycle()
  val freed by spotsOnMap.freed.collectAsStateWithLifecycle()
  // The newest list only, once the one before is drawn: during a zoom it changes faster than a slow phone draws.
  LaunchedEffect(style, configuration.locales) {
    val s = style ?: return@LaunchedEffect
    snapshotFlow { shownSpots }.conflate().collect { spots ->
      MapLayers.showSpots(s, spots, context) { n -> resources.getQuantityString(R.plurals.settings_spots, n, n) }
      if (spots.isNotEmpty()) timing.mark("pins shown")
    }
  }
  val labelled = remember(marked, towns, shownSpots, freed) { KeptPills.labelled(marked, towns, freed).filterNot { SpotLayout.hides(it.key, shownSpots) } }
  LaunchedEffect(style, labelled) { style?.let { MapLayers.showPlaces(it, labelled, context) } }
  // One of them turned on: it is asked for, and they all come back, as by the button of the tides. Another activity chosen, or a
  // layer turned on over a trip, where nothing is held back: for these tides only.
  val chosenLayers = listOf(weather.rain, weather.wind, flow.on)
  var layersBefore by remember { mutableStateOf(chosenLayers to ui.activity) }
  LaunchedEffect(chosenLayers, ui.activity) {
    val (before, activity) = layersBefore
    layersBefore = chosenLayers to ui.activity
    val turnedOn = chosenLayers.zip(before).any { (now, was) -> now && !was }
    if (turnedOn) viewModel.tideField.layerTurnedOn(trip = routeState.active) else if (activity != ui.activity) viewModel.tideField.showOthersForNow()
  }
  LaunchedEffect(style, pickedPlace) { style?.let { MapLayers.showPicked(it, pickedPlace?.let { p -> p.lat to p.lon }) } }
  // The rain radar: the image shown, all of them once played or slid.
  LaunchedEffect(style, weather.radar, weather.epoch, weather.preload, alone) {
    val s = style ?: return@LaunchedEffect
    val radar = weather.radar.takeUnless { alone }
    MapLayers.showRadar(s, radar, weather.epoch, weather.preload) { frame -> viewModel.radarTiles(radar!!, frame) }
  }
  // The wind's badges kept on screen, the strongest first where two would touch.
  LaunchedEffect(style, weather.windMap, windView, weather.unit, alone) {
    val s = style ?: return@LaunchedEffect
    val (view, zoom) = windView ?: return@LaunchedEffect
    val radius = MapWeather.badgeRadius(zoom)
    val points = if (alone) emptyList() else weather.windMap?.points.orEmpty()
    val kept = if (points.isEmpty()) emptyList() else withContext(Dispatchers.Default) { MapWeather.declutter(points, view, zoom, radius) }
    MapLayers.showWind(s, kept, radius, weather.unit, context)
  }
  // The towns' pills at the moment chosen; none while the layer is off. The newest only, once those before are drawn.
  // One name, one pill: a town leaves its own to the beaches of its name, a followed place too.
  val pills by rememberUpdatedState(remember(towns, beaches, shownSpots) { towns.pills?.filterNot { SpotLayout.hides(it.town, beaches, shownSpots) } })
  LaunchedEffect(style) {
    val s = style ?: return@LaunchedEffect
    snapshotFlow { pills }.conflate().collect { MapLayers.showTowns(s, it, context) }
  }
  // Which towns have one, while the map moves too. Their names are in the language of the app.
  LaunchedEffect(map, style, configuration.locales) {
    val m = map ?: return@LaunchedEffect
    val s = style ?: return@LaunchedEffect
    TownsOnMap(mapView, m, s, density.density, viewModel.townWeather).run()
  }
  // While the map is shown: the radar, the wind and the towns asked again when old (every minute at most); the animation stops in the background.
  val owner = LocalLifecycleOwner.current
  LaunchedEffect(owner) {
    owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      try {
        while (true) {
          viewModel.weather.sync()
          viewModel.townWeather.sync()
          viewModel.windField.sync()
          viewModel.tideField.sync()
          delay(SYNC_MS)
        }
      } finally {
        viewModel.weather.pause()
        viewModel.tideField.pause()
      }
    }
  }
  // The map of the tides, drawn while the map is shown and the layer on ([TidePainter] waits, off).
  val lightMap = ui.background == MapBackground.PlanIgn
  LaunchedEffect(owner, tidePainter, style, lightMap) {
    val painter = tidePainter ?: return@LaunchedEffect
    val s = style ?: return@LaunchedEffect
    owner.repeatOnLifecycle(Lifecycle.State.STARTED) { painter.run(s, lightMap, viewModel.tideField.state) }
  }
  // The forecast wind: its grids followed by the trails, about 30 images a second while the map is shown and the layer on;
  // nothing is computed while the app is in the background or the screen off (battery).
  val flowGrids = flow.shown.takeUnless { alone }
  LaunchedEffect(flowGrids) { flowEngine.setGrids(flowGrids.orEmpty()) }
  var flowTick by remember { mutableIntStateOf(0) }
  LaunchedEffect(owner, map, flowGrids != null) {
    val m = map
    if (m == null || flowGrids == null) {
      flowTick = flowEngine.version
      return@LaunchedEffect
    }
    owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
      var last = 0L
      while (true) {
        val now = withFrameNanos { it }
        val dt = if (last == 0L) WindFlow.FRAME_MS / 1000.0 else (now - last) / 1e9
        last = now
        flowView(m, mapView, density.density)?.let { flowEngine.frame(it, dt) }
        flowTick = flowEngine.version
        // Still trails are drawn again only after a move: looked at a few times a second.
        delay(if (flowEngine.still) STILL_MS else WindFlow.FRAME_MS - FRAME_SLACK_MS)
      }
    }
  }
  LaunchedEffect(style, me) {
    val s = style ?: return@LaunchedEffect
    me?.let { (lat, lon) -> MapLayers.showMe(s, lat, lon) }
  }
  LaunchedEffect(style, routeState.active, routeState.segments, routeState.plan, routeState.shownSamples) {
    val s = style ?: return@LaunchedEffect
    val plan = routeState.plan
    if (!routeState.active || plan == null) {
      MapLayers.showRoute(s, emptyList(), emptyList(), emptyList())
    } else {
      MapLayers.showRoute(s, routeState.segments, plan.samples, routeState.shownSamples)
    }
  }
  LaunchedEffect(map, routeState.fitBoundsId) {
    val m = map ?: return@LaunchedEffect
    if (routeState.fitBoundsId == 0L) return@LaunchedEffect
    val pts = routeState.plan?.points.orEmpty()
    if (pts.size < 2) return@LaunchedEffect
    val builder = LatLngBounds.Builder()
    pts.forEach { builder.include(LatLng(it.lat, it.lon)) }
    val bounds = runCatching { builder.build() }.getOrNull() ?: return@LaunchedEffect
    // Wait one composition frame when the bottom summary sheet has just mounted so its measured height is available.
    if (routeBottomOverlayPx == 0) withFrameNanos { }
    val fallbackTop = with(density) { 140.dp.roundToPx() }
    val fallbackBottom = with(density) { 260.dp.roundToPx() }
    val sideMargin = with(density) { 36.dp.roundToPx() }
    val verticalGap = with(density) { 24.dp.roundToPx() }
    val topPx = if (routeTopOverlayPx > 0) routeTopOverlayPx else fallbackTop
    val bottomPx = if (routeBottomOverlayPx > 0) routeBottomOverlayPx else fallbackBottom
    val pad = computeRouteCameraPadding(mapView.width, mapView.height, topPx, bottomPx, sideMargin, verticalGap)
    m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad.left, pad.top, pad.right, pad.bottom))
  }
  LaunchedEffect(note) {
    if (note != null) {
      delay(NOTE_MS)
      note = null
    }
  }
  BackHandler(enabled = sheet != null) { viewModel.back() }
  // Back from a page of the menu goes to its first page, from there it closes the menu.
  BackHandler(enabled = sheet == null && menuOpen) { if (page != null) page = null else menuOpen = false }
  LaunchedEffect(sheet, routeState.active) { if (menuCloses(sheet = sheet != null, trip = routeState.active)) menuOpen = false }

  fun locate() {
    scope.launch {
      val at = Locator.locate(context)
      locateFailed = at == null
      if (at != null) {
        me = at.latitude to at.longitude
        goTo(at.latitude, at.longitude, LOCATE_ZOOM, sheet != null)
      }
    }
  }
  val askPosition = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) locate() else locateFailed = true }

  fun starred(s: Starred): String =
    when (s) {
      is Starred.Joined -> resources.getString(R.string.map_starred_joined, s.spotName, Words.of(s.placeName))
      is Starred.WithPlace -> resources.getString(R.string.map_starred_with_place, s.spotName, s.placeName)
      is Starred.Town -> resources.getString(R.string.map_starred_town, s.placeName)
    }

  /** Toggle follow state for a ski area from its sheet (either joining a nearby mountain place or adding it as a place). */
  fun starSki(skiId: String, place: Place) {
    val c = home.app.value.choices
    val heldPlace = Favourites.placeAt(c, place)
    val holder = skiHolder(c, place.lat, place.lon)
    val isFollowed = skiId in keptNearby && (heldPlace != null || holder != null)
    if (isFollowed) {
      nearby?.unkeep(skiId)
      val unstarred = heldPlace?.let { home.unstarTown(it.key) }
      note =
        Note(resources.getString(R.string.map_unstarred, place.name)) {
          nearby?.keep(skiId)
          unstarred?.let(home::undoUnstar)
        }
    } else {
      nearby?.keep(skiId)
      nearby?.askArea(skiId)
      if (holder != null) {
        note =
          Note(resources.getString(R.string.map_starred_ski_joined, place.name, Words.of(holder.place.label))) {
            nearby?.unkeep(skiId)
          }
      } else {
        val added = home.starTown(place)
        note =
          Note(resources.getString(R.string.map_starred_ski_place, place.name)) {
            nearby?.unkeep(skiId)
            added?.let(home::undoStar)
          }
      }
    }
  }

  /** The star of the sheet: on, it follows the spot, ski area or town; off, it takes them away. */
  fun star(shown: SeaMapViewModel.Sheet) {
    if (starring) return
    val c = home.app.value.choices
    when (shown) {
      is SeaMapViewModel.Sheet.Spot -> {
        val spot = shown.spot
        if (spot.id in Favourites.spots(c)) {
          home.unstarSpot(spot.id)?.let { u -> note = Note(resources.getString(R.string.map_unstarred, spot.name)) { home.undoUnstar(u) } }
        } else {
          starring = true
          scope.launch {
            try {
              home.starSpot(spot)?.let { s -> note = Note(starred(s)) { home.undoStar(s) } }
            } finally {
              starring = false
            }
          }
        }
      }
      is SeaMapViewModel.Sheet.Ski -> starSki(shown.area.id, shown.place)
      is SeaMapViewModel.Sheet.Town -> {
        val skiId = shown.skiAreaId
        if (skiId != null) {
          starSki(skiId, shown.place)
        } else {
          val held = Favourites.placeAt(c, shown.place)
          if (held != null) {
            val words = if (held.spots.isNotEmpty()) R.string.map_unstarred_with_spots else R.string.map_unstarred
            // The ski area it stands for was followed with it, and has no pill of its own to be let go from: it goes too, unless
            // another followed place has it.
            val ski = keptSkiOf(c, held, shown.stands, keptNearby)
            home.unstarTown(held.key)?.let { u ->
              ski?.let { nearby?.unkeep(it) }
              note =
                Note(resources.getString(words, held.place.label)) {
                  ski?.let { nearby?.keep(it) }
                  home.undoUnstar(u)
                }
            }
          } else {
            home.starTown(shown.place)?.let { s -> note = Note(starred(s)) { home.undoStar(s) } }
          }
        }
      }
      is SeaMapViewModel.Sheet.Point,
      is SeaMapViewModel.Sheet.RouteStop,
      is SeaMapViewModel.Sheet.Group,
      is SeaMapViewModel.Sheet.Port -> Unit
    }
  }

  /** « Garder » of the point picked: followed under its name and picture, with the region of the town it is near. [picture]: then its Accueil, to choose what is over it. */
  fun keep(point: Place, picture: Boolean = false) {
    val name = naming?.trim().orEmpty()
    if (name.isEmpty()) return
    val region = near?.let { Words.placeWhere(it.region, it.country).ifEmpty { null } }
    val kept = home.keepPlace(point.copy(name = name, region = region), PlaceIcon.of(namingIcon) ?: PlaceIcon.Pin)
    if (kept == null) {
      note = Note(resources.getString(R.string.map_kept_exists))
      return
    }
    naming = null
    if (picture) {
      onPicture(kept.place)
      return
    }
    note = Note(resources.getString(R.string.map_kept, name)) { home.undoStar(kept) }
    home.app.value.choices.places.firstOrNull { it.key == kept.place }?.let { viewModel.open(SeaMapViewModel.Sheet.Town(it.place)) }
  }

  Box(Modifier.fillMaxSize().background(Color(LAND))) {
    AndroidView(factory = { mapView }, modifier = Modifier.fillMaxSize())
    // The forecast wind's trails, over the map and under its cards, with nothing to touch: a touch goes to the map below.
    if (flowGrids != null) {
      val inks = if (lightMap) WindField.INKS_LIGHT else WindField.INKS_DARK
      val alphaScale = if (lightMap) WindField.LIGHT_FLOW_ALPHA_SCALE else 1f
      val widthScale = if (lightMap) WindField.LIGHT_FLOW_WIDTH_SCALE else 1f
      val paint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
      val mesh = remember { FlowMesh() }
      Spacer(
        // A layer of its own: each image draws the trails again, not the rest of the screen.
        Modifier.fillMaxSize().graphicsLayer().drawBehind {
          // Read here, so that each image only draws again, without composing the screen.
          if (flowTick < 0) return@drawBehind
          drawFlow(drawContext.canvas.nativeCanvas, flowEngine, mesh, inks, density.density, paint, alphaScale, widthScale)
        }
      )
    }

    // Only the search at the top: every other control is under the menu's button, at the foot of the map.
    val wide = LocalConfiguration.current.let { it.screenWidthDp > it.screenHeightDp }
    // It stops over what is at the foot of the map: the phone's bar or keyboard, and with a trip its summary or, upright, the two
    // buttons. It is drawn over them, and what it hid there could not be reached.
    val summary = if (routeState.plan != null && sheet == null) routeBottomOverlayPx else 0
    val typing = WindowInsets.isImeVisible
    // What the phone's own bars leave of the window: on a recent Android, the size of the configuration counts them.
    val window = LocalWindowInfo.current.containerSize
    val phoneBars = WindowInsets.systemBars
    val roomWidth = with(density) { (window.width - phoneBars.getLeft(this, LayoutDirection.Ltr) - phoneBars.getRight(this, LayoutDirection.Ltr)).toDp() }
    val roomHeight = with(density) { (window.height - phoneBars.getTop(this) - phoneBars.getBottom(this)).toDp() }
    // Sideways, the menu stands between the search and the round buttons, where the window is wide enough for both.
    val besideMenu = roomWidth - MENU_WIDTH - MENU_SIDE
    val barWidth = if (menuOpen && besideMenu >= 340.dp) minOf(540.dp, besideMenu) else 540.dp
    val buttons = WindowInsets.navigationBars.add(WindowInsets(bottom = FOOT_BUTTONS)).getBottom(density)
    val foot = WindowInsets(bottom = if (routeState.active) tripFoot(summary, buttons, wide = wide, typing = typing) else 0)
    Column(
      Modifier.zIndex(1f)
        .fillMaxWidth()
        .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)).union(WindowInsets.ime).union(foot))
        .padding(top = 6.dp)
    ) {
      if (routeState.active) {
        RouteTopPanel(
          route = routeState,
          savedRoutes = savedRoutes,
          routeStore = routeStore,
          viewModel = viewModel,
          onMe = { lat, lon -> me = lat to lon },
          onNote = { msg -> note = Note(msg) },
          modifier = Modifier.weight(1f, fill = false).then(if (wide) Modifier.widthIn(max = minOf(520.dp, barWidth)) else Modifier),
        )
      } else {
        TopBar(
          viewModel = viewModel,
          onBack = onBack,
          modifier = Modifier.weight(1f, fill = false).then(if (wide) Modifier.widthIn(max = barWidth) else Modifier),
          trailing = { RouteEntryChip(active = false) { viewModel.setRouteMode(true) } },
        ) { hit ->
          menuOpen = false
          goTo(hit.lat, hit.lon, if (hit.spot) SPOT_ZOOM else TOWN_ZOOM, open = true)
          viewModel.open(viewModel.sheetOf(hit))
        }
      }
      if (pickHint && !menuOpen && !routeState.active && sheet == null && ui.style != null) {
        PickHint(viewModel::pickHintDone)
        // Said once: shown, it does not come back behind the menu, a sheet or a trip that is closed, nor on the next visit. A phone only
        // turned has it still.
        DisposableEffect(Unit) { onDispose { if ((context as? Activity)?.isChangingConfigurations != true) viewModel.pickHintDone() } }
      }
      // The foot of the search, where the towns' pills may begin.
      Spacer(
        Modifier.height(8.dp).onGloballyPositioned {
          val y = it.positionInRoot().y
          setCover(TOP, TownPicker.Cover(-FAR, -FAR, FAR, y))
          routeTopOverlayPx = y.toInt().coerceAtLeast(0)
        }
      )
    }

    if (ui.style == null || ui.failed) {
      Column(
        Modifier.align(Alignment.Center).padding(24.dp).background(VigieColors.Bar, RoundedCornerShape(22.dp)).holdsTouches().padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        if (ui.failed) {
          Text(stringResource(R.string.map_failed), color = VigieColors.Text)
          TextButton(onClick = viewModel::load) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
        } else {
          CircularProgressIndicator(color = VigieColors.Accent)
          Text(stringResource(R.string.map_loading), color = VigieColors.Text2)
        }
      }
    }

    val keptAbove =
      aboveSheet(
        window.height,
        search = phoneBars.getTop(density) + with(density) { SEARCH_FOOT.roundToPx() },
        trip = routeTopOverlayPx.takeIf { routeState.active },
        // Where it will stop, not where it is: read once, not at each image of its way up.
        keyboard = WindowInsets.imeAnimationTarget.getBottom(density),
        least = with(density) { SHEET_LEAST.roundToPx() },
      )
    Column(
      Modifier.align(Alignment.BottomStart)
        .fillMaxWidth()
        .then(if (sheet != null) Modifier.padding(top = with(density) { keptAbove.toDp() }) else Modifier)
        .onGloballyPositioned {
          // With a sheet or route summary, the whole width from its top; else the frise and buttons cover only their own parts.
          val routeSummaryVisible = routeState.active && routeState.plan != null && sheet == null
          if (routeSummaryVisible) routeBottomOverlayPx = it.size.height
          else if (!routeState.active || routeState.plan == null) routeBottomOverlayPx = 0
          if (sheet != null || routeSummaryVisible) {
            setCover(BOTTOM, TownPicker.Cover(-FAR, it.positionInRoot().y, FAR, FAR))
            setCover(LEFT, null)
            setCover(RIGHT, null)
          } else setCover(BOTTOM, null)
        }
        // A sheet goes down to the edge of the screen, under the buttons of the phone.
        .windowInsetsPadding((if (sheet != null) WindowInsets.navigationBars.only(WindowInsetsSides.Horizontal) else WindowInsets.navigationBars).union(WindowInsets.ime)),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      val rainShown = weather.rain && weather.area != null && !alone
      val meteo = WeatherWords.meteoFranceLayers(rain = rainShown, wind = weather.wind && !alone, flow = flowGrids != null)
      val townsShown = towns.on && towns.near
      // Beaches and ski areas among the towns' pills are OpenStreetMap's and the IGN's: credited whatever the base map.
      val placesShown = townsShown && extraPlaces.isNotEmpty()
      val piaf = rainShown && weather.radar?.hasNowcast == true
      // Every credit, each with its licence, on the menu's page « Légende et sources ».
      val (baseCredits, baseLicence) =
        when (ui.background) {
          MapBackground.Dark -> R.string.map_credits to OSM_COPYRIGHT
          MapBackground.PlanIgn -> R.string.map_credits_plan_ign to LICENCE_OUVERTE
          // The names and the sea come from the dark plan: OpenStreetMap's licence asks for the link.
          MapBackground.PhotoIgn -> R.string.map_credits_photo_ign to OSM_COPYRIGHT
        }
      val sources =
        listOfNotNull(
          stringResource(baseCredits) to baseLicence,
          if (ui.activity == MapActivity.Ski) stringResource(R.string.map_credits_ski) to OSM_COPYRIGHT else null,
          if (townsShown) stringResource(R.string.map_credits_towns) to LICENCE_OUVERTE else null,
          if (placesShown) stringResource(R.string.map_credits_town_places) to OSM_COPYRIGHT else null,
          towns.markCredits[TownKind.Beach]?.takeIf { placesShown }?.let { TideFieldWords.beachesCredit(it, resources::getString) },
          if (placesShown && TownKind.SkiArea in towns.markCredits) stringResource(R.string.map_credits_ski_snow) to LICENCE_OUVERTE else null,
          meteo?.let { stringResource(R.string.map_credits_meteo_france, it) to LICENCE_OUVERTE },
          // The forecast's own credit, without a licence: the one of PIAF is not checked yet (the API's `SOURCES.md`).
          if (piaf) stringResource(R.string.map_credits_piaf) to null else null,
        ) + TideFieldWords.creditsOf(tide, resources::getString) { id, m -> resources.getString(id, m) }
      // The credits in short, always on screen; touched, the menu opens on all of them.
      val shortCredits =
        listOfNotNull(
          stringResource(
            when (ui.background) {
              MapBackground.Dark -> R.string.map_credits_short
              // The IGN's plan alone does not name OpenStreetMap, whose beaches and ski areas are among the pills.
              MapBackground.PlanIgn -> if (placesShown) R.string.map_credits_short_photo_ign else R.string.map_credits_short_plan_ign
              MapBackground.PhotoIgn -> R.string.map_credits_short_photo_ign
            }
          ),
          if (meteo != null || piaf || townsShown) stringResource(R.string.map_credits_short_meteo) else null,
          if (townsShown) stringResource(R.string.map_credits_short_towns) else null,
          TideFieldWords.shortOf(tide, resources::getString),
        ).joinToString(" · ")
      val credits: @Composable () -> Unit = {
        ShortCredits(shortCredits) {
          menuOpen = true
          page = MenuPage.Info
        }
      }
      Column(Modifier.padding(horizontal = 8.dp).padding(bottom = if (sheet == null) 8.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        note?.let { n -> NoteBar(n) { note = null } }
        if (locateFailed) Small(stringResource(R.string.map_locate_none), VigieColors.Warning)
        if (sheet != null) credits()
        else if (routeState.active && routeState.plan != null) {
          RouteBottomSummary(routeState, viewModel, onNote = { msg -> note = Note(msg) })
        } else {
          // Sideways, the menu has the map's height but for the bars, its lines a little closer: all of them fit.
          val menuHeight = if (wide) roomHeight - 16.dp else LocalConfiguration.current.screenHeightDp.dp * 0.62f
          val menu: @Composable (Modifier) -> Unit = { m ->
            CompositionLocalProvider(LocalMenuLine provides if (wide) 44.dp else 48.dp) {
            MapMenu(
              page,
              ui,
              weather,
              towns,
              flow,
              tide,
              sources,
              viewModel,
              m.width(MENU_WIDTH).heightIn(max = menuHeight),
              lightMap = lightMap,
              centreLon = camera[1],
              onPage = { page = it },
              // Turned on, the tides are looked at: their bar takes the menu's place, on the coast the map is at.
              onTides = { on ->
                viewModel.tideField.show(on)
                if (on) menuOpen = false
              },
              onLink = { url -> openExternalUri(context, url) },
              onBackground = {
                viewModel.chooseBackground(it)
                menuOpen = false
              },
            )
            }
          }
          // Upright, the menu opens above the buttons; sideways, left of them.
          if (menuOpen && !wide) menu(Modifier.align(Alignment.End))
          Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).onGloballyPositioned { setCover(LEFT, it.cover()) }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
              // Said as well while the tides are of another hour: the towns keep the moment of their own bar.
              if (townsShown && (towns.moment > 0 || (tide.on && tide.chosen != null))) {
                TownMomentBadge(towns) {
                  menuOpen = true
                  page = MenuPage.Towns
                }
              }
              // On a phone held sideways, a trip being asked takes its place; a tablet has room for both.
              if (weather.timeline && rainShown && !(routeState.active && wide && roomHeight < 480.dp)) TimeBar(weather, viewModel.weather, Modifier.widthIn(max = 560.dp).fillMaxWidth())
              // Upright, the menu takes its place, and so does a trip being asked: there is no room for both.
              if (tide.on && !routeState.active && (wide || !menuOpen)) {
                TideBar(
                  tide,
                  viewModel.tideField,
                  lightMap,
                  brief = wide,
                  folded = tideFolded,
                  onFold = { tideFolded = it },
                  onMore = {
                    menuOpen = true
                    page = MenuPage.Tides
                  },
                  onCoast = ::toTheCoast,
                  modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                )
              }
              credits()
            }
            if (menuOpen && wide) menu(Modifier)
            Column(Modifier.onGloballyPositioned { setCover(RIGHT, it.cover()) }, verticalArrangement = Arrangement.spacedBy(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
              Round(R.drawable.ic_locate, stringResource(R.string.map_locate)) { if (Locator.granted(context)) locate() else askPosition.launch(Locator.PERMISSION) }
              MenuButton(open = menuOpen, lit = weather.rain || weather.wind || flow.on || towns.on || tide.on) {
                menuOpen = !menuOpen
                page = null
              }
            }
          }
        }
      }
      sheet?.let { shown ->
        val followed =
          when (shown) {
            is SeaMapViewModel.Sheet.Spot -> shown.spot.id in followedSpots
            is SeaMapViewModel.Sheet.Ski ->
              shown.area.id in keptNearby && (Favourites.placeAt(choices, shown.place) != null || skiHolder(choices, shown.area.lat, shown.area.lon) != null)
            is SeaMapViewModel.Sheet.Town -> {
              val skiId = shown.skiAreaId
              if (skiId != null) skiId in keptNearby && (Favourites.placeAt(choices, shown.place) != null || skiHolder(choices, shown.place.lat, shown.place.lon) != null)
              else Favourites.placeAt(choices, shown.place) != null
            }
            is SeaMapViewModel.Sheet.Point,
            is SeaMapViewModel.Sheet.RouteStop,
            is SeaMapViewModel.Sheet.Group,
            is SeaMapViewModel.Sheet.Port -> false
          }
        val sizeMode = sheetSize(shown, tall)
        val screenHeight = LocalConfiguration.current.screenHeightDp.dp
        // The room of the buttons of the phone, which the sheet covers: its top does not move for it.
        val phoneFoot = with(density) { WindowInsets.navigationBars.getBottom(this).toDp() }
        // Its share of the screen, or what the credits leave of the room under the search where that is less: on a recent Android the
        // screen counts the phone's own bars, and the credits went up under the search.
        val sheetModifier =
          Modifier.weight(1f, fill = false).then(
            when (sizeMode) {
              SheetSize.Compact -> Modifier.heightIn(max = screenHeight * SHEET_TALL + phoneFoot)
              SheetSize.Short -> Modifier.height(screenHeight * SHEET_SHORT + phoneFoot)
              SheetSize.Tall -> Modifier.height(screenHeight * SHEET_TALL + phoneFoot)
            }
          )
        SheetView(
          shown,
          viewModel,
          tide = tide,
          nearby = nearby,
          marks = towns,
          followed = followed,
          starring = starring,
          starredSpots = followedSpots,
          tall = tall,
          compact = sizeMode == SheetSize.Compact,
          onTall = viewModel::setTall,
          onStar = { star(shown) },
          point =
            (shown as? SeaMapViewModel.Sheet.Point)?.let { p ->
              PointActions(
                naming = naming,
                icon = PlaceIcon.of(namingIcon) ?: PlaceIcon.Pin,
                near = near?.name,
                onName = { naming = it },
                onIcon = { namingIcon = it.key },
                onKeep = { keep(p.place) },
                onPicture = { keep(p.place, picture = true) },
                onOpen = viewModel::openPickedPoint,
                onAll = { viewModel.setTall(true) },
              )
            },
          // A share of the screen for full sheets; wraps tightly for an unopened long-press point.
          modifier = sheetModifier,
        )
      }
    }
    if (routeState.pendingImport != null) {
      RouteImportConfirmDialog(routeState, viewModel)
    }
  }
}

/** A note of the map: what the star did, and « Annuler » while it shows; or what a wind's badge measured, under its [title]. */
private class Note(val text: String, val title: String? = null, val undo: (() -> Unit)? = null)

/** The ski area among [kept] that goes with [held], a followed place no longer followed: the one it [stands] for, when no other followed place has it. */
internal fun keptSkiOf(choices: Choices, held: FollowedPlace, stands: TownPlace?, kept: Collection<String>): String? =
  stands
    ?.takeIf { it.kind == TownKind.SkiArea && it.placeId in kept }
    ?.takeIf { skiHolder(choices.copy(places = choices.places - held), it.lat, it.lon) == null }
    ?.placeId

/** Nearest followed place without sea spots within [NearbyBoard.SKI_KM] whose Slopes tab covers ([lat], [lon]). */
private fun skiHolder(choices: Choices, lat: Double, lon: Double): FollowedPlace? =
  choices.places
    .filter { !it.place.here && it.spots.isEmpty() }
    .map { it to Geo.km(lat, lon, it.place.lat, it.place.lon) }
    .filter { it.second <= NearbyBoard.SKI_KM }
    .minByOrNull { it.second }
    ?.first

/**
 * The town of the base map touched: the followed place of that name a few kilometres away when there is one (its star is
 * on), else the town at the point of its label.
 */
private fun townAt(choices: Choices, pick: MapLayers.Pick.Town): Place =
  choices.places.firstOrNull { !it.place.here && it.place.name.equals(pick.name, ignoreCase = true) && Geo.km(pick.lat, pick.lon, it.place.lat, it.place.lon) <= SAME_TOWN_KM }?.place
    ?: Place(pick.name, round4(pick.lat), round4(pick.lon))

private fun round4(v: Double): Double = Math.round(v * 10_000) / 10_000.0

@Composable
private fun NoteBar(note: Note, onDone: () -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .background(VigieColors.Bar, RoundedCornerShape(12.dp))
      .border(1.dp, VigieColors.GlassBorder, RoundedCornerShape(12.dp))
      .holdsTouches()
      .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
      note.title?.let { Text(it, color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
      Text(note.text, color = if (note.title == null) VigieColors.Text else VigieColors.Text2, fontSize = 14.sp)
    }
    note.undo?.let { undo ->
      TextButton(
        onClick = {
          undo()
          onDone()
        }
      ) {
        Text(stringResource(R.string.map_undo), color = VigieColors.Accent, fontWeight = FontWeight.Bold)
      }
    }
  }
}

/** The map's menu closes when a [sheet] opens or a [trip] is asked: the trip's panel comes over it, both were read one through the other. */
internal fun menuCloses(sheet: Boolean, trip: Boolean): Boolean = sheet || trip

/**
 * What the trip's panel leaves free at the foot of the map, in pixels: its [summary] when there is one, else, upright, the round
 * [buttons]. While [typing] it may cover them: over a keyboard there is no room for both, and the lines being filled come first.
 */
internal fun tripFoot(summary: Int, buttons: Int, wide: Boolean, typing: Boolean): Int =
  when {
    typing -> 0
    summary > 0 -> summary
    wide -> 0
    else -> buttons
  }

/**
 * What a sheet and the credits over it leave free at the top of a window [height] px high: the phone's bar and the search, down to
 * [search] px, or the panel of the trip, down to [trip] px. That one grows while the trip is edited: it takes a third of the window at
 * most from the sheet. Nothing where the [keyboard] would leave them less than [least] px (sideways, or two apps on the screen): the
 * line one writes in comes first.
 */
internal fun aboveSheet(height: Int, search: Int, trip: Int?, keyboard: Int, least: Int): Int {
  val above = trip?.coerceIn(search, maxOf(search, height / 3)) ?: search
  return if (keyboard > 0 && height - above - keyboard < least) 0 else above
}

internal enum class SheetSize {
  Compact,
  Short,
  Tall,
}

/** An unopened long-press point sheet wraps its buttons instead of claiming half the screen. */
internal fun sheetSize(sheet: SeaMapViewModel.Sheet, tall: Boolean): SheetSize =
  when {
    sheet is SeaMapViewModel.Sheet.Point && !sheet.opened -> SheetSize.Compact
    tall -> SheetSize.Tall
    else -> SheetSize.Short
  }

/** Shows "All its home page" only after Open when the sheet is lowered (never a no-op while already tall). */
internal fun showAllHomeButton(sheet: SeaMapViewModel.Sheet.Point, tall: Boolean): Boolean = sheet.opened && !tall

/**
 * The sheet of a spot or a town, from the bottom, instant: a handle (touched or pulled, it takes half the screen or most of
 * it; pulled down from half, it closes), the name, the star and the cross, then the beach as the Mer tab draws it or the
 * town's weather as the Accueil, with their credits.
 */
@Composable
private fun SheetView(
  sheet: SeaMapViewModel.Sheet,
  viewModel: SeaMapViewModel,
  tide: TideFieldModel.State,
  nearby: NearbyViewModel? = null,
  marks: TownWeatherModel.State = TownWeatherModel.State(),
  followed: Boolean,
  starring: Boolean,
  starredSpots: Set<String>,
  tall: Boolean,
  compact: Boolean = false,
  onTall: (Boolean) -> Unit,
  onStar: () -> Unit,
  point: PointActions? = null,
  modifier: Modifier,
) {
  val (name, where) =
    when (sheet) {
      is SeaMapViewModel.Sheet.Spot -> sheet.spot.name to sheet.spot.place
      is SeaMapViewModel.Sheet.Ski -> {
        val a = sheet.area
        val lifts = a.lifts?.takeIf { it > 0 }?.let { pluralStringResource(R.plurals.ski_lifts, it, it) }
        val meta = listOfNotNull(stringResource(R.string.ski_area_kind), lifts, Words.skiRange(a.footM, a.topM)).joinToString(" · ")
        a.name to meta
      }
      is SeaMapViewModel.Sheet.Town -> {
        val kindLabel =
          when (sheet.kind) {
            TownKind.Beach -> stringResource(R.string.map_kind_beach)
            TownKind.SkiArea -> stringResource(R.string.map_kind_ski)
            TownKind.Town -> null
          }
        sheet.place.name to listOfNotNull(kindLabel, Words.where(sheet.place.region)).joinToString(" · ").ifEmpty { null }
      }
      is SeaMapViewModel.Sheet.Point ->
        stringResource(R.string.map_point) to
          listOfNotNull(point?.near?.let(Words::near), coordsText(sheet.place.lat, sheet.place.lon)).joinToString(" · ")
      is SeaMapViewModel.Sheet.RouteStop -> stringResource(R.string.route_chip) to null
      is SeaMapViewModel.Sheet.Group -> sheet.name to pluralStringResource(R.plurals.settings_spots, sheet.spots.size, sheet.spots.size)
      is SeaMapViewModel.Sheet.Port -> sheet.port.name to stringResource(R.string.map_menu_tides)
    }
  val behind by viewModel.behind.collectAsStateWithLifecycle()
  val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp)
  var pulled by remember { mutableStateOf(0f) }
  val pull = rememberDraggableState { pulled += it }
  val handle = stringResource(R.string.map_sheet_size)
  Column(modifier.fillMaxWidth().clip(shape).background(VigieColors.Bar.copy(alpha = 1f)).border(1.dp, VigieColors.GlassBorder, shape).holdsTouches()) {
    Box(
      Modifier.fillMaxWidth()
        .height(22.dp)
        .semantics { contentDescription = handle }
        .clickable(enabled = !compact, role = Role.Button) { onTall(!tall) }
        .draggable(
          pull,
          Orientation.Vertical,
          onDragStarted = { pulled = 0f },
          onDragStopped = {
            when {
              compact && pulled > PULL -> viewModel.close()
              compact -> Unit
              pulled < -PULL -> onTall(true)
              pulled > PULL && tall -> onTall(false)
              pulled > PULL -> viewModel.close()
            }
          },
        ),
      contentAlignment = Alignment.Center,
    ) {
      Box(Modifier.size(width = 36.dp, height = 4.dp).clip(CircleShape).background(VigieColors.Text3.copy(alpha = 0.6f)))
    }
    Row(Modifier.padding(start = if (behind != null) 4.dp else 16.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
      behind?.let {
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = viewModel::back), contentAlignment = Alignment.Center) {
          Icon(painterResource(R.drawable.ic_back), stringResource(R.string.map_group_back, it.name), tint = VigieColors.Text3, modifier = Modifier.size(22.dp))
        }
      }
      Column(Modifier.weight(1f)) {
        Text(name, color = VigieColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        where?.takeIf { it.isNotBlank() }?.let { Text(it, color = VigieColors.Text3, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
      }
      if (sheet !is SeaMapViewModel.Sheet.RouteStop && sheet !is SeaMapViewModel.Sheet.Point && sheet !is SeaMapViewModel.Sheet.Group && sheet !is SeaMapViewModel.Sheet.Port) {
        Box(
          Modifier.size(48.dp).clip(CircleShape).clickable(enabled = !starring, role = Role.Button, onClick = onStar),
          contentAlignment = Alignment.Center,
        ) {
          if (starring) CircularProgressIndicator(color = VigieColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
          else
            Icon(
              painterResource(if (followed) R.drawable.ic_star else R.drawable.ic_star_outline),
              stringResource(if (followed) R.string.map_unstar else R.string.map_star, name),
              tint = VigieColors.Accent,
              modifier = Modifier.size(26.dp),
            )
        }
      }
      Box(Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = viewModel::close), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.map_sheet_close), tint = VigieColors.Text3, modifier = Modifier.size(22.dp))
      }
    }
    // Its words pass under the thin bar of the gestures, never under three buttons, whose foot is higher.
    val foot = WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)
    val gestures = with(LocalDensity.current) { foot.getBottom(this).toDp() } <= 32.dp
    Column(
      Modifier.fillMaxWidth()
        .then(if (gestures) Modifier else Modifier.windowInsetsPadding(foot))
        .verticalScroll(rememberScrollState())
        .then(if (gestures) Modifier.windowInsetsPadding(foot) else Modifier)
        .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      when (sheet) {
        is SeaMapViewModel.Sheet.Spot -> SpotBody(sheet.spot, viewModel)
        is SeaMapViewModel.Sheet.Ski ->
          if (nearby != null) {
            SheetWarnings(sheet.place, viewModel)
            SkiSheetBody(sheet.area, nearby)
          } else TownBody(sheet.place, viewModel)
        is SeaMapViewModel.Sheet.Town -> {
          val beachSpot = sheet.beachSpotId?.let(viewModel::spot)
          val skiId = sheet.skiAreaId.takeIf { sheet.kind == TownKind.SkiArea } ?: sheet.stands?.placeId?.takeIf { sheet.stands.kind == TownKind.SkiArea }
          if (beachSpot != null) {
            SheetButton(R.drawable.ic_waves, stringResource(R.string.map_go_beach), filled = false, Modifier.fillMaxWidth()) {
              viewModel.open(SeaMapViewModel.Sheet.Spot(beachSpot), from = viewModel.behind.value)
            }
          } else if (skiId != null) {
            SheetButton(R.drawable.ic_mountain, stringResource(R.string.map_go_mountain), filled = false, Modifier.fillMaxWidth()) {
              viewModel.openSkiArea(skiId, sheet.stands?.let { Place(it.name, it.lat, it.lon) } ?: sheet.place)
            }
          }
          if (sheet.kind == TownKind.Beach && nearby != null) BeachSheetPart(sheet.stands?.let { Place(it.name, it.lat, it.lon) } ?: sheet.place, marks, nearby)
          skiId?.let { NearbyBoard.snowAtTop(marks.snowOf(it)?.topCm, marks.snowDay) }?.let { Text(it, color = VigieColors.Text, fontSize = 15.sp) }
          TownBody(sheet.place, viewModel)
        }
        is SeaMapViewModel.Sheet.Point -> if (point != null) PointBody(sheet, point, tall, viewModel) else TownBody(sheet.place, viewModel)
        is SeaMapViewModel.Sheet.RouteStop -> RouteStopBody(sheet.index, viewModel)
        is SeaMapViewModel.Sheet.Group -> GroupBody(sheet, viewModel, marks, starredSpots)
        is SeaMapViewModel.Sheet.Port -> {
          TidePortBody(sheet.port, tide)
          SheetButton(R.drawable.ic_home, stringResource(R.string.map_tides_port_weather), filled = false, Modifier.fillMaxWidth()) {
            viewModel.open(viewModel.townSheet(sheet.place))
          }
        }
      }
    }
  }
}

/**
 * A ski area sheet backed by the existing Slopes view (`SkiBoardView`), without its name and its star: the head of the sheet has them.
 */
@Composable
private fun SkiSheetBody(area: SkiArea, nearby: NearbyViewModel) {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val base = nearby.baseUrl
  val topAsk = NearbyReader.height(base, area, area.topM)
  val footAsk = area.footM?.takeIf { area.topM != null && it < area.topM }?.let { NearbyReader.height(base, area, it) }
  val avAsk = NearbyReader.avalanches(base, area)
  val snowAsk = area.footM?.let { f -> area.topM?.takeIf { f in 0 until it }?.let { t -> PlaceAsks.snow(base, area, f, t) } }
  val now = rememberWallNowUtc()
  // The map is not pulled down and its place is not read here: asked when the sheet opens, then while it stays open.
  AskAgain(area.id, 0L, nearby) {
    // The top and the foot in one read of `/v1/points`, as the Pistes page asks them.
    nearby.askEnds(area, 15 * 60L)
    nearby.ask(avAsk, 30 * 60L, NearbyParser::bulletin, pulled = dangerOver(reads[avAsk.first], now))
    snowAsk?.let { nearby.ask(it, 60 * 60L, PlaceParser::snow) }
  }
  val snow = snowAsk?.let { reads[it.first].of<SnowDepth>() }
  val belowAsk = snowBelowAsk(base, area, snow)
  AskAgain(belowAsk?.first, 0L, nearby) { belowAsk?.let { nearby.ask(it, 60 * 60L, PlaceParser::snow) } }
  val status = if (reads[topAsk.first]?.failed == true) stringResource(R.string.sea_unread) else stringResource(R.string.sea_loading)
  val top = reads[topAsk.first].of<PointNow>()
  val foot = footAsk?.let { reads[it.first].of<PointNow>() }
  SkiBoardView(
    area = area,
    kept = false,
    onStar = {},
    named = false,
    top = top,
    foot = foot,
    status = status,
    bulletin = dangerNow(reads[avAsk.first], now),
    onBulletin = { url -> openExternalUri(context, url) },
    now = now,
    snow = snow,
    snowBelow = belowAsk?.let { reads[it.first].of<SnowDepth>() },
    topFailed = reads[topAsk.first]?.failed == true,
    footFailed = footAsk?.let { reads[it.first]?.failed } == true,
    snowWaiting = snowAsk != null && reads[snowAsk.first].waiting || belowAsk != null && reads[belowAsk.first].waiting,
    notes = skiNotes(reads[topAsk.first], footAsk?.let { reads[it.first] }, reads[avAsk.first], snowAsk?.let { reads[it.first] }, now, (top ?: foot)?.utcOffsetS ?: 0),
  )
}

/**
 * What a beach adds over its weather, as the Home Assistant card and the site do ([BeachPartView]): its sea, its tide and its
 * bathing water. Its waters are those of its pill ([marks]); the list leaves out the beaches of lakes and rivers, which have neither
 * tide nor waves. `/v1/tides` is read for the coefficient alone, where it means something.
 */
@Composable
private fun BeachSheetPart(place: Place, marks: TownWeatherModel.State, nearby: NearbyViewModel) {
  val reads by nearby.reads.collectAsStateWithLifecycle()
  val turns = marks.tides[PlaceMarks.beachId(place.lat, place.lon)]
  val beach = remember(place) { NearBeach(PlaceMarks.beachId(place.lat, place.lon), place.name, place.lat, place.lon, sea = true, distanceKm = 0.0) }
  val base = nearby.baseUrl
  val now = rememberWallNowUtc()
  val pointAsk = NearbyReader.beach(base, beach)
  val tideAsk = NearbyReader.tide(base, beach, now).takeIf { turns != null && PlaceMarks.showsFrenchCoefficient(place.lat, place.lon) }
  val bathAsk = NearbyReader.bathing(base, beach).takeIf { NearbyParser.hasBathingSites(place.lat, place.lon) }
  LaunchedEffect(beach.id, tideAsk != null) {
    nearby.ask(pointAsk, 15 * 60L, VigieParser::point)
    tideAsk?.let { nearby.ask(it, 30 * 60L, NearbyParser::tide) }
    bathAsk?.let { nearby.ask(it, 24 * 60 * 60L, { text -> NearbyParser.bathingQuality(text, place.lat, place.lon) }) }
  }
  val read = reads[pointAsk.first]
  val point = read.of<PointNow>()?.let { NearbyBoard.beachNow(it, read?.readUtc ?: 0, now) } ?: return
  val coefficients = tideAsk?.let { reads[it.first] }?.takeIf { now - it.readUtc < NearbyBoard.BEACH_FRESH_S }.of<BeachTide>()?.coefficients.orEmpty()
  val drawn = DrawnScenes.beachListed(place.lat, place.lon)
  val sea = if (drawn == null) turns != null else DrawnScenes.tellsSea(drawn, hasTide = turns != null, tidesRead = marks.tides.isNotEmpty())
  BeachPartView(
    point = point,
    tide = turns?.let { PlaceMarks.nextWaters(it, now, coefficients, marks.markCredits[TownKind.Beach]) },
    quality = bathAsk?.let { reads[it.first].of<String>() },
    now = now,
    // The beaches of the map are those of France: the others have that of another place.
    drawn = drawn ?: BeachKinds.of(place.name, place.lat, place.lon),
    sea = sea,
    waves = drawn?.takeIf { sea }?.let { wavesOf(it, nearby, 0L, now) } ?: BeachKinds.waves(sea),
  )
}

/** A beach, as the Mer tab draws it: read when the sheet opens, again after ten minutes; at the phone's hour. */
@Composable
private fun SpotBody(spot: CatalogueSpot, viewModel: SeaMapViewModel) {
  val beaches by viewModel.beaches.collectAsStateWithLifecycle()
  val ui by viewModel.ui.collectAsStateWithLifecycle()
  val b = beaches[spot.id] ?: BeachState(reading = true)
  val now = rememberWallNowUtc()
  val status =
    when {
      b.beach != null -> null
      b.failed -> stringResource(R.string.sea_unread)
      else -> stringResource(R.string.sea_loading)
    }
  val settings by AppSettingsStore.of(LocalContext.current).settings.collectAsStateWithLifecycle()
  SeaBoardView(
    tabs = listOf(SeaBoard.shortName(spot.name) ?: spot.name),
    selected = 0,
    onSelect = {},
    name = b.beach?.spot?.name ?: spot.name,
    beach = b.beach,
    status = status,
    note = null,
    now = now,
    offsetS = TimeZone.getDefault().getOffset(now * 1000) / 1000,
    // The sheet's head says the beach's name already.
    named = false,
    table = settings.seaTable,
    under = ui.pins.firstOrNull { it.id == spot.id }?.judged?.let { j -> { PillLine(j, b.beach?.let { SeaSurf.dayVerdictAt(it, j.activity, now) }, now) } },
  )
  if (b.failed && !b.reading) TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
}

/** The sign of the beach's pill and what it says ([Words.pillLine]): the best moment of the day to come, when the sheet above tells of now. */
@Composable
private fun PillLine(judged: PillVerdict, current: String?, now: Long) {
  val text = Words.pillLine(judged, current, now, TimeZone.getDefault().getOffset(now * 1000) / 1000) ?: return
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    VerdictSign(judged.verdict, said = false)
    Text(text, color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, lineHeight = 1.35.em, modifier = Modifier.weight(1f))
  }
}

/** What the sheet of a point picked can do, and the name being typed ([naming]; null while it is not named). */
private class PointActions(
  val naming: String?,
  val icon: PlaceIcon,
  val near: String?,
  val onName: (String?) -> Unit,
  val onIcon: (PlaceIcon) -> Unit,
  val onKeep: () -> Unit,
  val onPicture: () -> Unit,
  val onOpen: () -> Unit,
  val onAll: () -> Unit,
)

/**
 * A point held on the map, aligned with vigie-web#369: offers « Garder » / « Ouvrir » (« Keep » / « Open ») without
 * sending any weather request until Open is chosen; Keep pre-fills the suggested nearby town name.
 */
@Composable
private fun PointBody(sheet: SeaMapViewModel.Sheet.Point, actions: PointActions, tall: Boolean, viewModel: SeaMapViewModel) {
  val naming = actions.naming
  if (naming != null) {
    Text(stringResource(R.string.map_keep_place), color = VigieColors.Text, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    NamingForm(naming, actions.onName, actions.icon, actions.onIcon, stringResource(R.string.map_point_keep), onCancel = { actions.onName(null) }, onKeep = actions.onKeep) {
      PictureLine(null, null, stringResource(R.string.picture_keep_choose), actions.onPicture)
    }
    return
  }
  Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    SheetButton(R.drawable.ic_star_outline, stringResource(R.string.map_point_keep), filled = true, Modifier.weight(1f)) { actions.onName(actions.near.orEmpty()) }
    if (!sheet.opened) {
      SheetButton(R.drawable.ic_home, stringResource(R.string.map_point_open), filled = false, Modifier.weight(1f), actions.onOpen)
    } else if (showAllHomeButton(sheet, tall)) {
      SheetButton(R.drawable.ic_home, stringResource(R.string.map_all_home), filled = false, Modifier.weight(1f), actions.onAll)
    }
  }
  if (!sheet.opened) {
    Text(
      stringResource(R.string.map_point_hint),
      color = VigieColors.Text3,
      fontSize = 12.sp,
      lineHeight = 16.sp,
    )
  } else {
    TownBody(sheet.place, viewModel)
  }
}

/** What a pill of the map stands for, a row each: the followed place it is too, then its beaches, the best first, those followed ([starred]) with their star. A row opens its sheet, from which one goes back to the list. */
@Composable
private fun GroupBody(group: SeaMapViewModel.Sheet.Group, viewModel: SeaMapViewModel, towns: TownWeatherModel.State, starred: Set<String>) {
  val ui by viewModel.ui.collectAsStateWithLifecycle()
  val followed by viewModel.townWeather.followed.collectAsStateWithLifecycle()
  val kept = group.kept?.let { key -> followed.firstOrNull { it.key == key } }
  val spots = remember(ui.pins, group) { ui.pins.filter { it.id in group.spots }.sortedBy { it.rank } }
  Column {
    kept?.let { f ->
      val reading = towns.towns.firstOrNull { it.kept == f.key }?.let(towns::readingOf)
      val text = reading?.let { r -> listOfNotNull(Units.deg(r.temp), if (TownWeather.rainShown(r)) "${TownWeather.rainFigure(r.rainMm)}\u00a0mm" else null).joinToString(" · ") }
      GroupRow(KeptPills.pillName(f.place.label), text, start = { Icon(painterResource(R.drawable.ic_star), stringResource(R.string.map_group_followed), tint = VigieColors.Accent, modifier = Modifier.size(20.dp)) }) {
        viewModel.open(viewModel.followedSheet(f), from = group)
      }
    }
    spots.forEach { pin ->
      GroupRow(pin.name, pin.text, starred = pin.id in starred, start = { VerdictSign(pin.verdict) }) { viewModel.spot(pin.id)?.let { viewModel.open(SeaMapViewModel.Sheet.Spot(it), from = group) } }
    }
  }
}

@Composable
private fun GroupRow(name: String, text: String?, starred: Boolean = false, start: @Composable () -> Unit, onClick: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClick = onClick).heightIn(min = 52.dp).padding(vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { start() }
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(name, color = VigieColors.Text, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
      if (starred) Icon(painterResource(R.drawable.ic_star), stringResource(R.string.map_group_starred), tint = VigieColors.Accent, modifier = Modifier.size(16.dp))
    }
    text?.let { Text(it, color = VigieColors.Text2, fontSize = 14.sp, maxLines = 1) }
    Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(16.dp))
  }
}

/** The sign of a verdict, as on the pills of the map; a dash where the API gave none. */
@Composable
private fun VerdictSign(verdict: String?, said: Boolean = true) {
  val word = Words.verdict(verdict)
  Canvas(Modifier.size(20.dp).then(if (said) Modifier.semantics { contentDescription = word } else Modifier)) {
    drawIntoCanvas { c -> if (!TownPillArt.sign(c.nativeCanvas, verdict, size.width / 2, size.height / 2, density)) drawLine(VigieColors.Text3, Offset(size.width * 0.3f, size.height / 2), Offset(size.width * 0.7f, size.height / 2), 2.dp.toPx()) }
  }
}

@Composable
private fun SheetButton(@DrawableRes icon: Int, label: String, filled: Boolean, modifier: Modifier, onClick: () -> Unit) {
  val shape = RoundedCornerShape(12.dp)
  val ink = if (filled) VigieColors.OnPill else VigieColors.Text
  Row(
    modifier
      .clip(shape)
      .then(if (filled) Modifier.background(VigieColors.Accent, shape) else Modifier.border(1.dp, VigieColors.Rule, shape))
      .clickable(role = Role.Button, onClick = onClick)
      .heightIn(min = 46.dp)
      .padding(horizontal = 10.dp),
    horizontalArrangement = Arrangement.Center,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(icon), contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
    Spacer(Modifier.width(6.dp))
    Text(label, color = ink, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

/** The hint of the long press, under the search until a point is first picked; touched, it goes. */
@Composable
private fun PickHint(onDone: () -> Unit) {
  Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
    val shape = RoundedCornerShape(50)
    Text(
      stringResource(R.string.map_pick_hint),
      color = VigieColors.Text,
      fontSize = 14.sp,
      modifier =
        Modifier.clip(shape)
          .background(VigieColors.Bar, shape)
          .border(1.dp, VigieColors.Accent, shape)
          .clickable(role = Role.Button, onClick = onDone)
          .padding(horizontal = 14.dp, vertical = 7.dp),
    )
  }
}

/**
 * The official warnings of the place of a sheet, over what it shows: those of a town, and those of a ski area at the place of its pin. They
 * have their own read: the weather of the place may fail without them.
 */
@Composable
private fun SheetWarnings(place: Place, viewModel: SeaMapViewModel) {
  val towns by viewModel.towns.collectAsStateWithLifecycle()
  val t = towns[place.pointKey] ?: return
  // Not a word while they are being read: « not read » is said only once the read is over without them.
  if (t.warnings == null && t.reading) return
  val p = t.point
  if (p != null) TownWarnings(place.pointKey, t.warnings, p.serverUtc, p.utcOffsetS, t.warningsAt / 1000)
  else WarningsAlone(place.pointKey, t.warnings, t.warningsAt / 1000)
}

/** A town's weather, as the Accueil draws it (`/v1/point`, through the map's share): read when the sheet opens, again after ten minutes. */
@Composable
private fun TownBody(place: Place, viewModel: SeaMapViewModel) {
  val towns by viewModel.towns.collectAsStateWithLifecycle()
  val t = towns[place.pointKey] ?: SeaMapViewModel.TownState(reading = true)
  val p = t.point
  when {
    p != null -> {
      SheetWarnings(place, viewModel)
      val now = rememberWallNowUtc()
      // The warnings over it may be of now: a weather of before says its own time.
      if (t.failed && p.serverUtc > 0L) Text(stringResource(R.string.old_data, Words.readTime(p.serverUtc, now, p.utcOffsetS), stringResource(R.string.map_town_failed)), color = VigieColors.Text2, fontSize = 14.sp)
      HomeBoardView(p, now, look = lookAt(null).weatherOnly.uncovered, place = place)
      p.provider?.let { Credits(stringResource(R.string.credits_weather, it)) }
      DetailsBoard.cloudCredit(p.weatherAttribution)?.let { Credits(it) }
    }
    t.failed -> {
      Text(stringResource(R.string.map_town_failed), color = VigieColors.Text2, fontSize = 14.sp)
      TextButton(onClick = viewModel::retry) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
      SheetWarnings(place, viewModel)
    }
    else -> {
      Text(stringResource(R.string.sea_loading), color = VigieColors.Text2, fontSize = 14.sp, modifier = Modifier.padding(vertical = 8.dp))
      SheetWarnings(place, viewModel)
    }
  }
}
/** The back arrow and the search: the spots of the map first, then the towns of the site's search (two letters at least). */
@Composable
private fun TopBar(
  viewModel: SeaMapViewModel,
  onBack: () -> Unit,
  modifier: Modifier,
  trailing: @Composable () -> Unit = {},
  onHit: (SeaMapViewModel.Hit) -> Unit,
) {
  val search by viewModel.search.collectAsStateWithLifecycle()
  var text by rememberSaveable { mutableStateOf("") }
  // A line touched closes the list until the next letter typed (its name may be the very word searched: « Capbreton »).
  var closed by rememberSaveable { mutableStateOf(false) }
  val focus = LocalFocusManager.current
  val field = remember { FocusRequester() }
  val keyboard = LocalSoftwareKeyboardController.current
  fun pick(hit: SeaMapViewModel.Hit) {
    text = hit.name
    closed = true
    onHit(hit)
    focus.clearFocus()
  }
  Column(modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Round(R.drawable.ic_back, stringResource(R.string.back), onBack)
      Row(
        Modifier.weight(1f)
          .height(44.dp)
          .background(VigieColors.Bar, RoundedCornerShape(22.dp))
          .border(1.dp, VigieColors.GlassBorder, RoundedCornerShape(22.dp))
          // The text is one line high: beside it (the glass, the edges of the field), a tap writes too, it does not reach the map.
          .pointerInput(Unit) {
            detectTapGestures {
              field.requestFocus()
              // The field may have the focus still, its keyboard closed by « Back »: asking for the focus alone opens nothing.
              keyboard?.show()
            }
          }
          .padding(start = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(painterResource(R.drawable.ic_search), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(20.dp))
        Spacer(Modifier.size(8.dp))
        Box(Modifier.weight(1f)) {
          if (text.isEmpty()) Text(stringResource(R.string.map_search_hint), color = VigieColors.Text3, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
          BasicTextField(
            value = text,
            onValueChange = {
              text = it
              closed = false
              viewModel.search(it)
            },
            singleLine = true,
            textStyle = TextStyle(color = VigieColors.Text, fontSize = 15.sp),
            cursorBrush = SolidColor(VigieColors.Accent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search.hits.firstOrNull()?.let(::pick) ?: focus.clearFocus() }),
            modifier = Modifier.fillMaxWidth().focusRequester(field),
          )
        }
        if (text.isNotEmpty()) {
          // The cross 14 dp from the edge of the field, in the middle of all the end of the field: a cross of 20 dp is missed by a finger.
          Box(
            Modifier.size(width = 48.dp, height = 44.dp).clip(CircleShape).clickable(role = Role.Button) {
              text = ""
              closed = false
              viewModel.search("")
            },
            contentAlignment = Alignment.Center,
          ) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.map_search_clear), tint = VigieColors.Text3, modifier = Modifier.size(20.dp))
          }
        } else Spacer(Modifier.size(14.dp))
      }
      trailing()
    }
    val current = !closed && search.query == text && text.trim().length >= 2
    if (current && (search.hits.isNotEmpty() || search.done)) {
      // Over the keyboard, whatever is left of the screen: the last lines are reached by scrolling.
      Column(Modifier.fillMaxWidth().background(VigieColors.Bar, RoundedCornerShape(22.dp)).holdsTouches().padding(vertical = 4.dp).verticalScroll(rememberScrollState())) {
        // Said first: the spots under it are those of the phone, the towns were not looked for.
        val error = search.error
        if (error != null) Small(errorText(error), VigieColors.Warning, Modifier.padding(12.dp))
        else if (search.hits.isEmpty()) Small(stringResource(R.string.map_search_none), VigieColors.Text3, Modifier.padding(12.dp))
        search.hits.forEach { hit ->
          Row(
            Modifier.fillMaxWidth()
              .clickable { pick(hit) }
              .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            when {
              hit.spot -> ActivityGlyph("surf", VigieColors.Text3, 18.dp)
              hit.skiArea != null -> Icon(painterResource(R.drawable.ic_mountain), null, tint = VigieColors.Accent, modifier = Modifier.size(18.dp))
              else -> Icon(painterResource(R.drawable.ic_location), null, tint = VigieColors.Text3, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
              Text(hit.name, color = VigieColors.Text, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
              hit.detail?.let { Text(it, color = VigieColors.Text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
          }
        }
      }
    }
  }
}

/** The pages of the map's menu, after its first one. */
private enum class MenuPage {
  Activity,
  Rain,
  Wind,
  Tides,
  Towns,
  Base,
  Info,
}

/**
 * The map's menu (the author's sketch « B revu »): on its first page a line per part, with its switch and a chevron to its
 * page, the frise of time, the base map and the legend; on each page, its choices, its legend and its notes, and an arrow
 * back to the first page.
 */
@Composable
private fun MapMenu(
  page: MenuPage?,
  ui: SeaMapViewModel.Ui,
  weather: MapWeatherModel.State,
  towns: TownWeatherModel.State,
  flow: WindFieldModel.State,
  tide: TideFieldModel.State,
  sources: List<Pair<String, String?>>,
  viewModel: SeaMapViewModel,
  modifier: Modifier,
  lightMap: Boolean,
  centreLon: Double,
  onPage: (MenuPage?) -> Unit,
  onTides: (Boolean) -> Unit,
  onLink: (String) -> Unit,
  onBackground: (MapBackground) -> Unit,
) {
  val shape = RoundedCornerShape(22.dp)
  // A new page starts at its top.
  val scroll = remember(page) { ScrollState(0) }
  Column(
    modifier.clip(shape).background(VigieColors.Bar.copy(alpha = 0.97f)).border(1.dp, VigieColors.GlassBorder, shape).verticalScroll(scroll).padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 8.dp)
  ) {
    val model = viewModel.weather
    when (page) {
      null -> {
        MenuRow({ ActivityGlyph(ui.activity.id, VigieColors.Accent, 20.dp) }, stringResource(R.string.map_activity), value = Words.activity(ui.activity.id), onOpen = { onPage(MenuPage.Activity) })
        MenuRule()
        MenuRow({ MenuIcon(R.drawable.ic_drop, weather.rain) }, stringResource(R.string.map_menu_rain), on = weather.rain, onToggle = model::showRain, onOpen = { onPage(MenuPage.Rain) })
        // The wind's switch: off turns off both winds, on turns on the wind measured.
        val windOn = weather.wind || flow.on
        MenuRow(
          { MenuIcon(R.drawable.ic_wind, windOn) },
          stringResource(R.string.map_menu_wind),
          on = windOn,
          onToggle = { on ->
            model.showWind(on)
            if (!on) viewModel.windField.show(false)
          },
          onOpen = { onPage(MenuPage.Wind) },
        )
        MenuRow({ MenuIcon(R.drawable.ic_waves, tide.on) }, stringResource(R.string.map_menu_tides), value = if (tide.on) stringResource(tideViewName(tide.view)) else null, on = tide.on, onToggle = onTides, onOpen = { onPage(MenuPage.Tides) })
        MenuRow({ MenuIcon(R.drawable.ic_city, towns.on) }, stringResource(R.string.map_menu_towns), on = towns.on, onToggle = viewModel.townWeather::show, onOpen = { onPage(MenuPage.Towns) })
        MenuRule()
        MenuRow(
          { MenuIcon(R.drawable.ic_clock, weather.timeline && weather.rain) },
          stringResource(R.string.map_timeline),
          detail = if (!weather.rain) stringResource(R.string.map_timeline_needs_rain) else null,
          on = weather.timeline,
          onToggle = model::showTimeline,
        )
        MenuRow({ MenuIcon(R.drawable.ic_layers, true) }, stringResource(R.string.map_background_title), value = stringResource(backgroundName(ui.chosen)), onOpen = { onPage(MenuPage.Base) })
        MenuRow({ MenuIcon(R.drawable.ic_info, true) }, stringResource(R.string.map_info), onOpen = { onPage(MenuPage.Info) })
      }
      MenuPage.Activity -> {
        MenuHead(stringResource(R.string.map_activity)) { onPage(null) }
        Column(Modifier.selectableGroup()) {
          MapActivity.entries.forEach { a ->
            val on = a == ui.activity
            ChoiceRow(on, Words.activity(a.id), icon = { ActivityGlyph(a.id, if (on) chosenWords else VigieColors.Text3, 20.dp) }) { viewModel.choose(a) }
          }
        }
        MenuNote(stringResource(if (ui.activity == MapActivity.Ski) R.string.map_ski_legend else R.string.map_legend))
      }
      MenuPage.Rain -> {
        MenuHead(stringResource(R.string.map_menu_rain)) { onPage(null) }
        RainPage(weather, model)
      }
      MenuPage.Wind -> {
        MenuHead(stringResource(R.string.map_menu_wind)) { onPage(null) }
        WindPage(weather, flow, model, viewModel.windField::show)
      }
      MenuPage.Tides -> {
        MenuHead(stringResource(R.string.map_menu_tides)) { onPage(null) }
        MenuRow({ MenuIcon(R.drawable.ic_waves, tide.on) }, stringResource(R.string.map_menu_tides), detail = stringResource(R.string.map_tides_detail), on = tide.on, onToggle = onTides)
        TidesPage(tide, viewModel.tideField, lightMap, centreLon)
      }
      MenuPage.Towns -> {
        MenuHead(stringResource(R.string.map_menu_towns)) { onPage(null) }
        MenuRow({ MenuIcon(R.drawable.ic_city, towns.on) }, stringResource(R.string.map_towns), detail = stringResource(R.string.map_towns_detail), on = towns.on, onToggle = viewModel.townWeather::show)
        if (towns.on) {
          if (towns.near) {
            MomentBar(towns, viewModel.townWeather::choose)
            MenuNote(stringResource(R.string.map_towns_hint))
          } else MenuNote(stringResource(R.string.map_towns_zoom_in))
          if (towns.paused) MenuNote(stringResource(R.string.map_towns_paused))
          if (towns.failed) MenuNote(stringResource(R.string.map_towns_failed))
        }
      }
      MenuPage.Base -> {
        MenuHead(stringResource(R.string.map_background_title)) { onPage(null) }
        Column(Modifier.selectableGroup()) {
          MapBackground.entries.forEach { b ->
            val detail =
              when (b) {
                MapBackground.Dark -> R.string.map_background_dark_detail
                MapBackground.PlanIgn -> R.string.map_background_plan_ign_detail
                MapBackground.PhotoIgn -> R.string.map_background_photo_ign_detail
              }
            val on = b == ui.chosen
            ChoiceRow(on, stringResource(backgroundName(b)), detail = stringResource(detail), busy = on && ui.backgroundBusy) { onBackground(b) }
          }
        }
      }
      MenuPage.Info -> {
        MenuHead(stringResource(R.string.map_info)) { onPage(null) }
        MenuLabel(stringResource(R.string.map_info_spots))
        Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
          listOf("good", "possible", "poor").forEach { v ->
            VerdictSign(v, said = false)
            Text(Words.verdict(v), color = VigieColors.Text2, fontSize = 13.sp)
            Spacer(Modifier.size(6.dp))
          }
        }
        MenuNote(stringResource(R.string.map_legend), indent = false)
        MenuLabel(stringResource(R.string.map_info_sources))
        sources.forEach { (text, link) ->
          Text(
            text,
            color = if (link != null) VigieColors.Text2 else VigieColors.Text3,
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            modifier = Modifier.fillMaxWidth().then(if (link != null) Modifier.clickable(role = Role.Button) { onLink(link) } else Modifier).padding(end = 8.dp, top = 5.dp, bottom = 5.dp),
          )
        }
      }
    }
  }
}

/** The rain's page: its switch, then the choice of the measured or the forecast images, the legend and the notes. */
@Composable
private fun RainPage(weather: MapWeatherModel.State, model: MapWeatherModel) {
  val radar = weather.radar
  val epoch = weather.epoch
  val lead = weather.frame?.leadMinutes
  val title =
    when {
      !weather.rain || radar == null || epoch == null -> stringResource(R.string.map_rain)
      lead != null -> stringResource(R.string.map_rain_nowcast_at, WeatherWords.lead(lead), Words.clock(epoch, TimeZone.getDefault().getOffset(epoch * 1000) / 1000))
      else -> stringResource(R.string.map_rain_at, Words.clock(epoch, TimeZone.getDefault().getOffset(epoch * 1000) / 1000))
    }
  MenuRow({ MenuIcon(R.drawable.ic_drop, weather.rain) }, title, detail = stringResource(R.string.map_rain_detail), on = weather.rain, onToggle = model::showRain)
  if (!weather.rain) return
  when {
    weather.area == null -> MenuNote(stringResource(R.string.map_rain_none))
    radar == null || epoch == null -> MenuNote(stringResource(if (weather.radarStatus == MapWeatherModel.Status.Failed) R.string.map_rain_failed else R.string.map_rain_loading))
    else -> {
      if (radar.hasNowcast) {
        // How far the forecast reaches, in minutes: the lead of its last image (« +90 min »), not a fixed hour.
        val reach = WeatherWords.lead(radar.timeline.last().leadMinutes ?: 60)
        Box(Modifier.padding(vertical = 4.dp)) {
          PhaseChoice(reach, forecast = lead != null, onObserved = { model.choose(radar.observedCount - 1) }, onForecast = { model.choose(radar.observedCount) })
        }
      }
      RainScale(radar)
      MenuNote(stringResource(if (lead != null) R.string.map_rain_nowcast_note else R.string.map_rain_measured), indent = false)
      if (!weather.timeline) MenuNote(stringResource(R.string.map_timeline_hint), indent = false)
    }
  }
}

/** The legend of the rain's intensities: a bar of their colours and some of their limits, in mm/h. */
@Composable
private fun RainScale(radar: Radar) {
  val classes = radar.legend
  val legend = stringResource(R.string.map_rain_legend)
  val unit = stringResource(R.string.map_rain_unit)
  Column(Modifier.padding(end = 8.dp, top = 4.dp, bottom = 2.dp).semantics { contentDescription = legend + " : " + classes.joinToString(", ") { "≥ " + WeatherWords.rate(it.minMmH) } + " " + unit }) {
    Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
      classes.forEach { c -> Box(Modifier.weight(1f).fillMaxHeight().background(hexColour(c.color).copy(alpha = c.alpha.toFloat()))) }
    }
    Spacer(Modifier.height(2.dp))
    Marks(
      WeatherWords.radarMarks(classes.size).map { i ->
        if (i == classes.lastIndex) Mark(1f, WeatherWords.rate(classes[i].minMmH) + " " + unit, 1) else Mark(i / classes.size.toFloat(), WeatherWords.rate(classes[i].minMmH), -1)
      }
    )
  }
}

/** The wind's page: the wind measured and the wind forecast, each with its switch and its legend, then the unit of both. */
@Composable
private fun WindPage(weather: MapWeatherModel.State, flow: WindFieldModel.State, model: MapWeatherModel, onFlow: (Boolean) -> Unit) {
  val data = weather.windMap
  val unit = weather.unit
  val offset = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
  MenuRow(
    { MenuIcon(R.drawable.ic_wind, weather.wind) },
    data?.measured?.let { stringResource(R.string.map_wind_at, Words.clock(it, offset)) } ?: stringResource(R.string.map_wind),
    detail = stringResource(R.string.map_wind_detail),
    on = weather.wind,
    onToggle = model::showWind,
  )
  if (weather.wind) {
    val legend = WeatherWords.windLegend(unit)
    // The unit stands beside the bar: under it, seven steps leave no room between the last figure and « nœuds ».
    Row(Modifier.padding(end = 8.dp, top = 2.dp, bottom = 4.dp).semantics { contentDescription = legend }, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      Column(Modifier.weight(1f)) {
        Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))) {
          MapWeather.WIND_COLOURS.forEach { Box(Modifier.weight(1f).fillMaxHeight().background(TempScale.rgb(it))) }
        }
        Spacer(Modifier.height(2.dp))
        Marks(WeatherWords.windMarks(unit).mapIndexed { i, v -> Mark((i + 1) / MapWeather.WIND_COLOURS.size.toFloat(), v.toString(), 0) })
      }
      Text(WeatherWords.unitName(unit), color = VigieColors.Text3, fontSize = held(10.5.sp, 1.3f), lineHeight = held(12.sp, 1.3f), maxLines = 1)
    }
    when {
      weather.windStatus == MapWeatherModel.Status.Failed && data == null -> MenuNote(stringResource(R.string.map_wind_failed), indent = false)
      data == null -> MenuNote(stringResource(R.string.map_wind_loading), indent = false)
      data.points.isEmpty() -> MenuNote(stringResource(R.string.map_wind_empty), indent = false)
      else -> MenuNote(stringResource(R.string.map_wind_note), indent = false)
    }
  }
  MenuRule()
  val valid = flow.valid
  MenuRow(
    { MenuIcon(R.drawable.ic_wind, flow.on) },
    if (flow.on && valid != null) stringResource(R.string.map_flow_at, Words.clock(valid, TimeZone.getDefault().getOffset(valid * 1000) / 1000)) else stringResource(R.string.map_flow),
    detail = stringResource(R.string.map_flow_detail),
    on = flow.on,
    onToggle = onFlow,
  )
  if (flow.on) {
    when {
      flow.answer?.status == "off" -> MenuNote(stringResource(R.string.map_flow_off), indent = false)
      flow.answer?.status == "unavailable" || (flow.status == WindFieldModel.Status.Failed && flow.answer == null) -> MenuNote(stringResource(R.string.map_flow_failed), indent = false)
      valid != null -> {
        val old = flow.answer?.stale == true || valid != WindField.nearestHour(System.currentTimeMillis())
        FlowScale(unit, Modifier.padding(vertical = 4.dp))
        MenuNote(stringResource(if (old) R.string.map_flow_legend_old else R.string.map_flow_legend, Words.clock(valid, TimeZone.getDefault().getOffset(valid * 1000) / 1000)), indent = false)
        MenuNote(stringResource(R.string.map_flow_note), indent = false)
      }
      else -> MenuNote(stringResource(R.string.map_flow_loading), indent = false)
    }
  }
  if (weather.wind || flow.on) {
    MenuRule()
    UnitChoice(unit, model::setUnit, Modifier.padding(end = 8.dp, top = 6.dp, bottom = 4.dp))
  }
}

/** The name of a base map, as its line in the menu. */
private fun backgroundName(b: MapBackground): Int =
  when (b) {
    MapBackground.Dark -> R.string.map_background_dark
    MapBackground.PlanIgn -> R.string.map_background_plan_ign
    MapBackground.PhotoIgn -> R.string.map_background_photo_ign
  }

/**
 * A line of the menu: its pictogram, its name (and a line under it), a value; a switch when it turns a layer on or off, a
 * chevron when it has a page (the name opens it then, the switch only switches).
 */
@Composable
private fun MenuRow(
  icon: @Composable () -> Unit,
  name: String,
  detail: String? = null,
  value: String? = null,
  on: Boolean? = null,
  onToggle: ((Boolean) -> Unit)? = null,
  onOpen: (() -> Unit)? = null,
) {
  // Without a page, the whole line (its switch included) switches; with one, the name opens the page, the switch switches.
  val whole = onOpen == null && on != null && onToggle != null
  val line = LocalMenuLine.current
  // In large letters, the value goes under the name: side by side, the name would be left a letter's width.
  val under = LocalDensity.current.fontScale > 1.3f
  Row(
    Modifier.fillMaxWidth().heightIn(min = line).then(if (whole) Modifier.toggleable(on!!, role = Role.Switch, onValueChange = onToggle!!) else Modifier),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      Modifier.weight(1f).heightIn(min = line).then(if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
      Spacer(Modifier.size(12.dp))
      Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
        Text(name, color = VigieColors.Text, fontSize = 15.sp, lineHeight = 19.sp)
        detail?.let { Text(it, color = VigieColors.Text3, fontSize = 12.sp, lineHeight = 15.sp) }
        if (under) value?.let { Text(it, color = VigieColors.Text3, fontSize = 13.sp, maxLines = 1) }
      }
      if (!under) value?.let {
        Text(it, color = VigieColors.Text3, fontSize = 13.sp, maxLines = 1)
        Spacer(Modifier.size(4.dp))
      }
    }
    if (on != null && onToggle != null) {
      Switch(
        checked = on,
        // Without a page, the line switches (above); else the switch alone.
        onCheckedChange = if (whole) null else onToggle,
        colors =
          SwitchDefaults.colors(
            checkedThumbColor = VigieColors.OnPill,
            checkedTrackColor = VigieColors.Accent,
            checkedBorderColor = VigieColors.Accent,
            uncheckedThumbColor = VigieColors.Text3,
            uncheckedTrackColor = VigieColors.Rule.copy(alpha = 0.35f),
            uncheckedBorderColor = VigieColors.Rule,
          ),
        modifier = Modifier.padding(start = 6.dp),
      )
    }
    if (onOpen != null) {
      Box(Modifier.size(width = 48.dp, height = line).clip(CircleShape).clickable(role = Role.Button, onClick = onOpen), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_chevron), contentDescription = null, tint = VigieColors.Text3, modifier = Modifier.size(18.dp))
      }
    } else Spacer(Modifier.size(8.dp))
  }
}

/** The pictogram of a line of the menu: in the accent colour while its layer is on. */
@Composable
private fun MenuIcon(icon: Int, on: Boolean) {
  Icon(painterResource(icon), contentDescription = null, tint = if (on) chosenWords else VigieColors.Text3, modifier = Modifier.size(22.dp))
}

/** The head of a page of the menu: an arrow back to its first page, and the page's name. */
@Composable
private fun MenuHead(title: String, onBack: () -> Unit) {
  val back = stringResource(R.string.map_menu_back)
  Row(
    Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClickLabel = back, onClick = onBack),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(R.drawable.ic_back), back, tint = VigieColors.Text2, modifier = Modifier.size(22.dp))
    Spacer(Modifier.size(12.dp))
    Text(title, color = VigieColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
  }
}

/** One choice of a page (an activity, a base map): its mark when chosen, a wheel while it is read. */
@Composable
private fun ChoiceRow(on: Boolean, name: String, detail: String? = null, busy: Boolean = false, icon: (@Composable () -> Unit)? = null, onChoose: () -> Unit) {
  Row(
    Modifier.fillMaxWidth().heightIn(min = LocalMenuLine.current).selectable(selected = on, role = Role.RadioButton, onClick = onChoose).padding(end = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (icon != null) {
      Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { icon() }
      Spacer(Modifier.size(12.dp))
    }
    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
      Text(name, color = if (on) chosenWords else VigieColors.Text, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
      detail?.let { Text(it, color = VigieColors.Text3, fontSize = 12.sp, lineHeight = 15.sp) }
    }
    Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
      when {
        busy -> CircularProgressIndicator(color = VigieColors.Accent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
        on -> Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = chosenEdge, modifier = Modifier.size(20.dp))
      }
    }
  }
}

@Composable
private fun MenuRule() {
  Box(Modifier.padding(vertical = 4.dp).padding(end = 8.dp).fillMaxWidth().height(1.dp).background(VigieColors.GlassBorder))
}

/** The name of a part of a page, in small capitals' place: quiet. */
@Composable
private fun MenuLabel(text: String) {
  Text(text.uppercase(Locale.FRENCH), color = VigieColors.Text3, fontSize = 11.5.sp, letterSpacing = 0.6.sp, modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
}

/** A note of the menu, under the line it explains ([indent]: under its name, past the pictogram). */
@Composable
private fun MenuNote(text: String, indent: Boolean = true) {
  Text(text, color = VigieColors.Text3, fontSize = 12.sp, lineHeight = 15.sp, modifier = Modifier.padding(start = if (indent) 36.dp else 0.dp, end = 8.dp, bottom = 6.dp))
}

/** The menu's button, at the foot of the map: its border and pictogram in the accent colour while the menu is open, a dot while a layer is on. */
@Composable
private fun MenuButton(open: Boolean, lit: Boolean, onClick: () -> Unit) {
  val label = stringResource(R.string.map_menu)
  Box(
    Modifier.size(54.dp).clip(CircleShape).background(VigieColors.Bar).border(1.dp, if (open) VigieColors.Accent else VigieColors.GlassBorder, CircleShape).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = label },
    contentAlignment = Alignment.Center,
  ) {
    Icon(painterResource(R.drawable.ic_tune), contentDescription = null, tint = if (open) VigieColors.Accent else VigieColors.Text, modifier = Modifier.size(26.dp))
    if (lit) Box(Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 11.dp).size(9.dp).clip(CircleShape).background(VigieColors.Accent))
  }
}

/** The credits in short, on the map itself: touched, they open the menu's page of every source. */
@Composable
private fun ShortCredits(text: String, onOpen: () -> Unit) {
  val label = stringResource(R.string.map_info)
  val shape = RoundedCornerShape(8.dp)
  Row(
    // On a pill, whatever the background: the names and the pills of the map go on under it.
    Modifier.clip(shape)
      .background(VigieColors.Bar, shape)
      .border(1.dp, VigieColors.GlassBorder, shape)
      .clickable(role = Role.Button, onClickLabel = label, onClick = onOpen)
      .padding(horizontal = 6.dp, vertical = 3.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = VigieColors.Text2, modifier = Modifier.size(14.dp))
    Spacer(Modifier.size(5.dp))
    Text(
      text,
      color = VigieColors.Text2,
      fontSize = 10.5.sp,
      lineHeight = 13.sp,
    )
  }
}

/** Compact pill shown on the map while town weather displays a future forecast moment; tapping opens the Towns page. */
@Composable
private fun TownMomentBadge(towns: TownWeatherModel.State, onOpen: () -> Unit) {
  val choice = towns.choices.getOrNull(towns.moment) ?: return
  val offset = TimeZone.getDefault().getOffset(towns.nowS * 1000) / 1000
  val moment = WeatherWords.moment(choice, towns.nowS, offset)
  val label = stringResource(R.string.map_towns_moment)
  val shape = RoundedCornerShape(12.dp)
  Row(
    Modifier.clip(shape)
      .background(VigieColors.Bar)
      .border(1.dp, VigieColors.Accent.copy(alpha = 0.55f), shape)
      .clickable(role = Role.Button, onClickLabel = label, onClick = onOpen)
      .padding(horizontal = 10.dp, vertical = 5.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Icon(painterResource(R.drawable.ic_city), contentDescription = null, tint = VigieColors.Accent, modifier = Modifier.size(14.dp))
    Text(
      stringResource(R.string.map_towns_moment_badge, moment),
      color = VigieColors.Text,
      fontSize = 12.sp,
      fontWeight = FontWeight.SemiBold,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
  }
}

/**
 * The radar's frise of time at the foot of the map, when chosen in the menu: Play or Pause, the time of the image and
 * whether it is measured or the PIAF forecast, the slider (a mark between the measured and the forecast) and how far the
 * forecast reaches.
 */
@Composable
private fun TimeBar(weather: MapWeatherModel.State, model: MapWeatherModel, modifier: Modifier) {
  val radar = weather.radar
  val epoch = weather.epoch
  val shape = RoundedCornerShape(22.dp)
  Row(
    modifier
      .height(52.dp)
      .clip(shape)
      .background(VigieColors.Bar)
      .border(1.dp, VigieColors.GlassBorder, shape)
      .holdsTouches()
      .padding(start = 6.dp, end = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    if (radar == null || epoch == null) {
      Text(
        stringResource(if (weather.radarStatus == MapWeatherModel.Status.Failed) R.string.map_rain_failed else R.string.map_rain_loading),
        color = VigieColors.Text3,
        fontSize = 13.sp,
        modifier = Modifier.padding(start = 10.dp),
      )
      return@Row
    }
    val frames = radar.timeline
    val time = Words.clock(epoch, TimeZone.getDefault().getOffset(epoch * 1000) / 1000)
    val lead = weather.frame?.leadMinutes
    Box(
      Modifier.size(40.dp).clip(CircleShape).background(VigieColors.Accent).clickable(enabled = frames.size > 1, role = Role.Button) { model.togglePlay() },
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        painterResource(if (weather.playing) R.drawable.ic_pause else R.drawable.ic_play),
        stringResource(if (weather.playing) R.string.map_rain_pause else R.string.map_rain_play),
        tint = VigieColors.OnPill,
        modifier = Modifier.size(20.dp),
      )
    }
    Spacer(Modifier.size(10.dp))
    Column {
      Text(time, color = VigieColors.Text, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, lineHeight = 17.sp, maxLines = 1)
      Text(
        if (lead != null) stringResource(R.string.map_time_nowcast, WeatherWords.lead(lead)) else stringResource(R.string.map_time_observed),
        color = VigieColors.Text3,
        fontSize = 10.5.sp,
        lineHeight = 13.sp,
        maxLines = 1,
      )
    }
    Spacer(Modifier.size(8.dp))
    if (frames.size > 1) {
      // Where the measured images end on the slider, as the site's mark between « Observé » and the forecast.
      val split = if (radar.hasNowcast) (radar.observedCount - 1) / (frames.size - 1).toFloat() else null
      val slider = stringResource(R.string.map_rain_slider)
      Slider(
        value = weather.index.toFloat(),
        onValueChange = { model.choose(it.roundToInt()) },
        valueRange = 0f..(frames.size - 1).toFloat(),
        steps = frames.size - 2,
        // A quiet track: the thumb, in the accent, says which image is shown; a tick per image.
        colors =
          SliderDefaults.colors(
            thumbColor = VigieColors.Accent,
            activeTrackColor = VigieColors.Accent.copy(alpha = 0.35f),
            inactiveTrackColor = VigieColors.Rule.copy(alpha = 0.45f),
            activeTickColor = VigieColors.Accent,
            inactiveTickColor = VigieColors.Text3,
          ),
        modifier =
          Modifier.weight(1f)
            .height(32.dp)
            .drawBehind { split?.let { splitMark(it) } }
            .semantics {
              contentDescription = slider
              stateDescription = if (lead != null) "$time (${WeatherWords.lead(lead)})" else time
            },
      )
    } else Spacer(Modifier.weight(1f))
    if (radar.hasNowcast) {
      Spacer(Modifier.size(6.dp))
      Text(WeatherWords.lead(radar.timeline.last().leadMinutes ?: 60), color = VigieColors.Text3, fontSize = 11.sp, maxLines = 1)
    }
  }
}

/** The two inks of the forecast wind's trails, each with the strength from which it is drawn in the [unit] chosen (the site's `FlowScale`). */
@Composable
private fun FlowScale(unit: WindUnit, modifier: Modifier) {
  val strong = WeatherWords.flowStrong(WindField.STRONG_KMH[0], unit)
  val stronger = WeatherWords.flowStrong(WindField.STRONG_KMH[1], unit)
  val scale = stringResource(R.string.map_flow_scale, strong, stronger)
  val inks = WindField.legendInks(VigieColors.light)
  Row(modifier.semantics(mergeDescendants = true) { contentDescription = scale }, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
    listOf(1 to strong, 2 to stronger).forEach { (ink, text) ->
      Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 16.dp, height = 2.dp).clip(RoundedCornerShape(1.dp)).background(Color(inks[ink])))
        Spacer(Modifier.size(6.dp))
        Text(text, color = VigieColors.Text3, fontSize = 11.5.sp, lineHeight = 14.sp, maxLines = 1)
      }
    }
  }
}

/** The trails of an image: in one go as triangles, or stroked one by one on Android 9 and before (still, drawn once a move). */
private fun drawFlow(
  canvas: android.graphics.Canvas,
  flow: WindFlow,
  mesh: FlowMesh,
  inks: IntArray,
  density: Float,
  paint: Paint,
  alphaScale: Float = 1f,
  widthScale: Float = 1f,
) {
  val segments = flow.segments()
  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    mesh.build(segments, flow.segmentCount, inks, density, alphaScale, widthScale)
    var from = 0
    while (from < mesh.count) {
      val n = minOf(FlowMesh.CHUNK, mesh.count - from)
      canvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, n * 8, mesh.xy, from * 8, null, 0, mesh.colors, from * 4, mesh.indices, 0, n * 6, paint)
      from += n
    }
    return
  }
  for (k in 0 until flow.segmentCount) {
    val o = k * WindFlow.SEGMENT_FLOATS
    val ink = segments[o + 6].toInt()
    paint.color = inks[ink]
    paint.alpha = (segments[o + 4] * alphaScale * 255).roundToInt().coerceIn(0, 255)
    paint.strokeWidth = WindFlow.widthDp(ink) * widthScale * density
    canvas.drawLine(segments[o], segments[o + 1], segments[o + 2], segments[o + 3], paint)
  }
}

/** Where the map lies on the screen for one image of the trails; null before it has a size. */
private fun flowView(m: MapLibreMap, view: View, density: Float): FlowView? {
  val target = m.cameraPosition.target ?: return null
  if (view.width < 2 || view.height < 2) return null
  // A degree to the east, or to the west near the antimeridian: its length in pixels sizes the whole map.
  val d = if (target.longitude > 0) -1.0 else 1.0
  val p0 = m.projection.toScreenLocation(target)
  val p1 = m.projection.toScreenLocation(LatLng(target.latitude, target.longitude + d))
  val pxPerDeg = (p1.x - p0.x) / d
  if (!(pxPerDeg > 0)) return null
  return FlowView(p0.x.toDouble(), p0.y.toDouble(), target.longitude, target.latitude, pxPerDeg, view.width, view.height, density.toDouble())
}

/** The two buttons of the wind's unit (the site's `.units`): the one chosen ringed and written in the accent colour. */
@Composable
private fun UnitChoice(unit: WindUnit, onUnit: (WindUnit) -> Unit, modifier: Modifier) {
  val label = stringResource(R.string.map_wind_unit)
  Row(modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
    // Km/h and knots, as ever; the unit of the settings with them when it is another.
    (listOf(WindUnit.Kmh, WindUnit.Kn) + Units.wind).distinct().forEach { u ->
      val on = u == unit
      Box(
        Modifier.weight(1f)
          .heightIn(min = 30.dp)
          .clip(RoundedCornerShape(50))
          .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else Color.Transparent)
          .border(1.dp, if (on) chosenEdge else VigieColors.GlassBorder, RoundedCornerShape(50))
          .selectable(selected = on, role = Role.RadioButton) { onUnit(u) },
        contentAlignment = Alignment.Center,
      ) {
        Text(
          WeatherWords.unitName(u),
          color = if (on) chosenWords else VigieColors.Text3,
          fontSize = 12.sp,
          fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
          maxLines = 1,
        )
      }
    }
  }
}

/**
 * Where the ticks of Material's slider (1.4) start and end inside it: the first and the last image. Measured on the Pixel
 * (a capture at 1 440 px): with 2 dp, the mark stood 10 px before the tick of the newest image measured.
 */
private val TICK_INSET = 12.dp

/** The height of the mark: a little more than the track (16 dp), as the site's stands across its slider. */
private val SPLIT_HEIGHT = 24.dp

/** The site's `.split-mark`: 2 dp of the text's colour, a little see-through, on the tick at [at] (0 to 1), under the slider. */
private fun DrawScope.splitMark(at: Float) {
  val inset = TICK_INSET.toPx()
  val width = 2.dp.toPx()
  val height = SPLIT_HEIGHT.toPx()
  val x = inset + at * (size.width - 2 * inset)
  drawRect(VigieColors.Text.copy(alpha = 0.45f), topLeft = Offset(x - width / 2, (size.height - height) / 2), size = Size(width, height))
}

/**
 * The two parts of the radar's slider (the site's `.phase`): « Observé » goes to the newest image measured, « Prévision PIAF
 * +90 min » (how far the forecast [reach]es) to the first forecast. The part shown is ringed and written in the accent colour,
 * the forecast's ring dashed.
 */
@Composable
private fun PhaseChoice(reach: String, forecast: Boolean, onObserved: () -> Unit, onForecast: () -> Unit) {
  Row(Modifier.padding(end = 8.dp).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
    PhasePart(stringResource(R.string.map_rain_phase_observed), on = !forecast, dashed = false, onObserved)
    Text("|", color = VigieColors.Rule, fontSize = 12.sp)
    PhasePart(stringResource(R.string.map_rain_phase_nowcast, reach), on = forecast, dashed = true, onForecast)
  }
}

@Composable
private fun PhasePart(text: String, on: Boolean, dashed: Boolean, onClick: () -> Unit) {
  val green = chosenEdge
  Box(
    Modifier.heightIn(min = 30.dp)
      .clip(RoundedCornerShape(50))
      .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else Color.Transparent)
      .drawBehind {
        if (!on) return@drawBehind
        val stroke = 1.dp.toPx()
        val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx())) else null
        drawRoundRect(
          green,
          topLeft = Offset(stroke / 2, stroke / 2),
          size = Size(size.width - stroke, size.height - stroke),
          cornerRadius = CornerRadius(size.height / 2),
          style = Stroke(stroke, pathEffect = dash),
        )
      }
      .selectable(selected = on, role = Role.RadioButton, onClick = onClick)
      .padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(text, color = if (on) chosenWords else VigieColors.Text3, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
  }
}

/** A mark under a legend's bar: its place along the bar (0 to 1), its text, aligned on it from the start (-1), the centre (0) or the end (1). */
internal class Mark(val at: Float, val text: String, val align: Int)

/** The marks under a legend's bar, each at its place, kept inside the bar's width. */
@Composable
internal fun Marks(marks: List<Mark>) {
  val size = held(10.5.sp, 1.3f)
  val line = held(12.sp, 1.3f)
  Layout(
    content = { marks.forEach { Text(it.text, color = VigieColors.Text3, fontSize = size, lineHeight = line, maxLines = 1) } },
    modifier = Modifier.fillMaxWidth(),
  ) { measurables, constraints ->
    val placed = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
    val width = constraints.maxWidth
    layout(width, placed.maxOfOrNull { it.height } ?: 0) {
      placed.forEachIndexed { i, p ->
        val m = marks[i]
        val x =
          when (m.align) {
            -1 -> m.at * width
            0 -> m.at * width - p.width / 2f
            else -> m.at * width - p.width
          }
        p.placeRelative(x.roundToInt().coerceIn(0, (width - p.width).coerceAtLeast(0)), 0)
      }
    }
  }
}

private fun hexColour(hex: String): Color = Color(android.graphics.Color.parseColor(hex))

/** The box of the map in view, for the weather layers. */
private fun viewOf(m: MapLibreMap): GeoBox {
  val b = m.projection.visibleRegion.latLngBounds
  return GeoBox(b.longitudeWest, b.latitudeSouth, b.longitudeEast, b.latitudeNorth)
}

/**
 * The bar under the map while the towns' layer is on (the site's `MomentBar`): the moment the pills show, now, in 3, 6 and 9
 * hours, tomorrow at 8 and 14 h at each town's clock, the two days after; one pressed at a time, the hours at the phone's clock.
 */
@Composable
private fun MomentBar(towns: TownWeatherModel.State, onChoose: (Int) -> Unit) {
  val offset = TimeZone.getDefault().getOffset(towns.nowS * 1000) / 1000
  val label = stringResource(R.string.map_towns_moment)
  Row(
    Modifier.background(VigieColors.Bar, RoundedCornerShape(12.dp))
      .border(1.dp, VigieColors.GlassBorder, RoundedCornerShape(12.dp))
      .horizontalScroll(rememberScrollState())
      .padding(horizontal = 5.dp, vertical = 5.dp)
      .semantics { contentDescription = label },
    horizontalArrangement = Arrangement.spacedBy(4.dp),
  ) {
    towns.choices.forEachIndexed { i, m ->
      val on = i == towns.moment
      Text(
        WeatherWords.moment(m, towns.nowS, offset),
        color = if (on) chosenWords else VigieColors.Text,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier =
          Modifier.clip(RoundedCornerShape(8.dp))
            .background(if (on) chosenEdge.copy(alpha = CHOSEN_VEIL) else Color.Transparent)
            .border(1.5.dp, if (on) chosenEdge else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(role = Role.Tab) { onChoose(i) }
            .padding(horizontal = 10.dp, vertical = 6.dp),
      )
    }
  }
}

@Composable
private fun Small(text: String, color: Color, modifier: Modifier = Modifier) {
  Text(
    text,
    color = color,
    fontSize = 10.5.sp,
    lineHeight = 13.sp,
    modifier = modifier.widthIn(max = 320.dp).background(VigieColors.Bar.copy(alpha = 0.62f), RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp),
  )
}

@Composable
private fun Round(icon: Int, label: String, onClick: () -> Unit) {
  Box(
    Modifier.size(44.dp).clip(CircleShape).background(VigieColors.Bar).border(1.dp, VigieColors.GlassBorder, CircleShape).clickable(role = Role.Button, onClick = onClick),
    contentAlignment = Alignment.Center,
  ) {
    Icon(painterResource(icon), label, tint = VigieColors.Text, modifier = Modifier.size(22.dp))
  }
}

/** A MapView that follows the screen's lifecycle (MapLibre asks for each step), destroyed with the screen. */
@Composable
private fun rememberMapView(): MapView {
  val context = LocalContext.current
  val mapView =
    remember {
      // MapLibre is made when the app is idle after its start (VigieApplication); here only if the map came first.
      BundledMap.install(context)
      MapView(context).apply { onCreate(Bundle()) }
    }
  val lifecycle = LocalLifecycleOwner.current.lifecycle
  DisposableEffect(lifecycle, mapView) {
    var started = false
    var resumed = false
    val observer = LifecycleEventObserver { _, event ->
      when (event) {
        Lifecycle.Event.ON_START -> mapView.onStart().also { started = true }
        Lifecycle.Event.ON_RESUME -> mapView.onResume().also { resumed = true }
        Lifecycle.Event.ON_PAUSE -> mapView.onPause().also { resumed = false }
        Lifecycle.Event.ON_STOP -> mapView.onStop().also { started = false }
        else -> Unit
      }
    }
    lifecycle.addObserver(observer)
    onDispose {
      lifecycle.removeObserver(observer)
      if (resumed) mapView.onPause()
      if (started) mapView.onStop()
      mapView.onDestroy()
    }
  }
  return mapView
}

private tailrec fun Context.activity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
  }

private suspend fun MapView.awaitMap(): MapLibreMap = suspendCancellableCoroutine { cont -> getMapAsync { cont.resume(it) } }

/** Where a part of the screen lies, as the towns' pills avoid it. */
private fun androidx.compose.ui.layout.LayoutCoordinates.cover(): TownPicker.Cover = boundsInRoot().let { TownPicker.Cover(it.left, it.top, it.right, it.bottom) }

/** The keys of the parts of the screen the towns' pills avoid, and a length beyond any screen. */
private const val TOP = "top"
private const val BOTTOM = "bottom"
private const val LEFT = "left"
private const val RIGHT = "right"
private const val FAR = 1e6f

/** The width of the map's menu. */
private val MENU_WIDTH = 300.dp

/** Sideways, what is right of the menu, the round buttons and the gaps, less the margin of the search. */
private val MENU_SIDE = 68.dp

/** The height of the two round buttons at the foot of the map, with their gaps. */
private val FOOT_BUTTONS = 132.dp

/** The foot of the search under the phone's bar: its margin, its height and the space below. */
private val SEARCH_FOOT = 58.dp

/** What the credits, the head of a sheet and the line one writes in take together. */
private val SHEET_LEAST = 200.dp

/** The least height of a line of the menu: 48 dp, 44 on a phone held sideways (all the first page's lines fit). */
private val LocalMenuLine = compositionLocalOf { 48.dp }

/** The site's `--map-land` (dark), under the map while it loads. */
private const val LAND = 0xFF1B2A33
private const val START_ZOOM = 9.5
private const val SPOT_ZOOM = 12.5
/** A place with this many beaches opens their list; with fewer, its best beach (the site's). */
private const val LIST_FROM = 3
private const val TOWN_ZOOM = 11.0
private const val LOCATE_ZOOM = 11.0

/** From inland, the nearest coast is shown from here. */
private const val TIDES_ZOOM = 7.0
private const val TIDES_BACK_MS = 900

/** How far down the map its sea is then: between the search and the bar of the tides. */
private const val TIDES_AT = 0.36
/** France as a whole, when no place is shown. */
private val FRANCE = listOf(46.6, 2.4, 4.8)
private const val OSM_COPYRIGHT = "https://www.openstreetmap.org/copyright"
/** The licence of the IGN's data (Licence Ouverte 2.0, Etalab). */
private const val LICENCE_OUVERTE = "https://www.etalab.gouv.fr/licence-ouverte-open-licence/"
/** The sheet: half the screen, or most of it once pulled up. */
private const val SHEET_SHORT = 0.5f
private const val SHEET_TALL = 0.82f
/** How far the top bar and the chips go down: a point touched under them is brought into view. */
private val TOP_BAR = 150.dp
/** The finger's reach around a touch, for a pin or a town's name. */
private val TOUCH = 14.dp
/** A pull of the handle longer than this, in pixels, changes the sheet's size. */
internal const val PULL = 40f
private const val NOTE_MS = 6_000L
/** The weather layers are asked again, when old, this often while the map is shown. */
private const val SYNC_MS = 60_000L
/** Still trails (the phone's animations off) are looked at this often, to be drawn again after a move. */
private const val STILL_MS = 250L
/** The trails' next image is asked a little before its time: the screen's next frame comes after. */
private const val FRAME_SLACK_MS = 8L
/** While zooming, the wind's badges are laid out again each time the zoom moves this much. */
private const val WIND_RELAYOUT_ZOOM = 0.33
/** A town of the base map this near a followed place of the same name is that place. */
private const val SAME_TOWN_KM = 5.0

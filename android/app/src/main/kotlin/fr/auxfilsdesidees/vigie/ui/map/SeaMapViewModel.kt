package fr.auxfilsdesidees.vigie.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.GoogleMapsImportResult
import fr.auxfilsdesidees.vigie.data.GoogleMapsResolver
import fr.auxfilsdesidees.vigie.data.HikingPace
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.MapActivity
import fr.auxfilsdesidees.vigie.data.MapBackground
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.ParsedRouteTrace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Radar
import fr.auxfilsdesidees.vigie.data.RadarFrame
import fr.auxfilsdesidees.vigie.data.RouteApiException
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteGeocodeHit
import fr.auxfilsdesidees.vigie.data.RouteMath
import fr.auxfilsdesidees.vigie.data.RoutePlan
import fr.auxfilsdesidees.vigie.data.RoutePoint3D
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteRepository
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteSegment
import fr.auxfilsdesidees.vigie.data.RouteStopSearch
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.RouteWeatherResponse
import fr.auxfilsdesidees.vigie.data.RouteWeatherSample
import fr.auxfilsdesidees.vigie.data.RouteWindow
import fr.auxfilsdesidees.vigie.data.RouteWindowMode
import fr.auxfilsdesidees.vigie.data.RouteWindowResult
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.SeaTurns
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.TidePort
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.BeachState
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.Words
import java.text.Normalizer
import java.util.Locale
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The sea map's state, held by the activity: the base map's style read once, the verdicts and the figures of every spot read
 * again when the map opens after [FRESH_MS], the activity chosen and its pins, and the search. A read that fails keeps
 * what was read before; the map says it failed only when it has nothing to show.
 *
 * The sheet of a spot or a town touched ([sheet]) reads its beach ([beaches], with [beachReader], kept in memory only) or
 * its weather ([towns], `/v1/point` through the map's gate): again after [FRESH_MS], never more often.
 *
 * The base map is the site's dark plan, or the IGN's plan or photographs when chosen ([chooseBackground]): the choice is
 * kept on the phone ([kept]); each style is read once. When the IGN cannot be read, the dark plan is shown, and said so.
 *
 * The rain radar and the wind measured, layers of the same menu, are held by [weather]; the weather of the towns, by
 * [townWeather]; the forecast wind, by [windField].
 */
class SeaMapViewModel(
  private val reader: SeaMapReader,
  private val searchPlaces: suspend (String) -> List<PlaceHit>,
  private val beachReader: BeachReader = BeachReader(),
  private val clock: () -> Long = System::currentTimeMillis,
  /** Where the overview and the style are parsed: off the main thread (a test gives its own). */
  private val work: CoroutineContext = Dispatchers.Default,
  /** Where the background chosen is kept (the app's settings); nowhere in a test. */
  private val kept: KeyValue? = null,
  private val routeRepository: RouteRepository = RouteRepository(),
  private val mapsResolver: GoogleMapsResolver = GoogleMapsResolver(),
  private val routeStore: RouteStore? = null,
) : ViewModel() {
  /** The weather layers of the map: the rain radar and the wind measured, off until chosen, the choice kept on the phone. */
  val weather = MapWeatherModel(viewModelScope, reader, clock, kept)

  /** The weather of the towns the base map names: a pill each, on until turned off, the choice kept on the phone. */
  val townWeather = TownWeatherModel(viewModelScope, reader, clock, kept)

  /** The forecast wind, drawn as trails: off until chosen, the choice kept on the phone. */
  val windField = WindFieldModel(viewModelScope, reader, FieldImage::pixels, clock, kept)

  /** The map of the tides: off until chosen, the choice and its view kept on the phone. */
  val tideField = TideFieldModel(viewModelScope, reader, clock, kept, work)

  /** The address of the tiles of one image of the radar's slider, measured or forecast. */
  fun radarTiles(radar: Radar, frame: RadarFrame): String = reader.radarTiles(radar, frame)

  /** What the sheet shows: a spot of the map (its Mer page), a ski area, a town (its Accueil), a point picked, a route stop, what a pill stands for, or a port and its tide. */
  sealed interface Sheet {
    data class Spot(val spot: CatalogueSpot) : Sheet

    data class Ski(val area: SkiArea) : Sheet {
      val place: Place
        get() = Place(area.name, area.lat, area.lon, Words.placeWhere(null, area.country).ifEmpty { null })
    }

    data class Town(
      val place: Place,
      val skiAreaId: String? = null,
      val kind: TownKind = TownKind.Town,
      val beachSpotId: String? = null,
      /** The beach or the ski area a followed place stands for ([KeptPills]): its tide, its snow, its page. The star is that of the place. */
      val stands: TownPlace? = null,
    ) : Sheet

    /** A point picked by a long press on the map: waits for Keep or Open ([opened] stays false until Open fetches weather). */
    data class Point(val place: Place, val opened: Boolean = false) : Sheet

    data class RouteStop(val index: Int) : Sheet

    /** What one pill of the map stands for: the beaches of a place ([spots], their ids), and the followed place it is too ([kept], its key). A row each. */
    data class Group(val name: String, val spots: List<String>, val kept: String? = null) : Sheet

    /** A port of the map of the tides: its tide is already read ([tideField]). */
    data class Port(val port: TidePort) : Sheet {
      val place: Place
        get() = Place(port.name, port.lat, port.lon)
    }
  }

  /** State for the "Trajet" / Route weather mode on the map. */
  data class RouteUi(
    val active: Boolean = false,
    val collapsed: Boolean = false,
    val profile: RouteProfile = RouteProfile.CAR,
    val pace: HikingPace = HikingPace.NORMAL,
    val waypoints: List<RouteWaypoint> = listOf(RouteWaypoint(0.0, 0.0, isHere = true), RouteWaypoint(0.0, 0.0)),
    val pickWaypointIndex: Int? = null,
    val departureUtc: Long = 0L,
    val departureOffsetFromNowMin: Int = 0,
    val plan: RoutePlan? = null,
    /** The stops [plan] was made for: [waypoints] may have changed since. */
    val planStops: List<RouteWaypoint> = emptyList(),
    val weather: RouteWeatherResponse? = null,
    val window: RouteWindowResult? = null,
    val selectedDeltaMin: Int = 0,
    val segments: List<RouteSegment> = emptyList(),
    val shownSamples: List<RouteWeatherSample> = emptyList(),
    val pendingImport: GoogleMapsImportResult? = null,
    val loadingImport: Boolean = false,
    val loadingPlan: Boolean = false,
    val loadingWeather: Boolean = false,
    val savingRoute: Boolean = false,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val activeSavedRouteId: String? = null,
    val activeDirection: RouteDirection = RouteDirection.OUTBOUND,
    val fitBoundsId: Long = 0L,
  ) {
    /**
     * The stops or the profile are no longer those the path shown was made for, or a stop is empty. Saved so, the route would
     * keep the old path, and its alerts, which read the path and not the stops, would follow it.
     */
    val pathOutdated: Boolean
      get() =
        plan != null &&
          (plan.profile != profile ||
            waypoints.size != planStops.size ||
            waypoints.zip(planStops).any { (now, made) -> now.lat != made.lat || now.lon != made.lon } ||
            waypoints.any { it.lat == 0.0 && it.lon == 0.0 })
  }

  /**
   * The weather of a town's sheet: the last good read (null before one), whether it or its warnings are being read, whether it failed.
   * [warnings]: the official warnings read beside it, whether it failed or not, or the last known when they did ([Vigilances.lastKnown]);
   * null when none was ever read; [warningsAt]: when.
   */
  data class TownState(
    val point: PointNow? = null,
    val readAt: Long = 0,
    val reading: Boolean = false,
    val failed: Boolean = false,
    val warnings: Vigilances? = null,
    val warningsAt: Long = 0,
  )

  private val _sheet = MutableStateFlow<Sheet?>(null)
  val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()
  private val _beaches = MutableStateFlow<Map<String, BeachState>>(emptyMap())
  val beaches: StateFlow<Map<String, BeachState>> = _beaches.asStateFlow()
  private val _towns = MutableStateFlow<Map<String, TownState>>(emptyMap())
  val towns: StateFlow<Map<String, TownState>> = _towns.asStateFlow()
  private var sheetJob: Job? = null

  /**
   * Whether the sheet takes most of the screen (pulled up, or a held point opened) rather than half of it. Kept from one
   * sheet to the next, but a point just held always starts short: its sheet is a title and two buttons, and its pin
   * must stay in view above it.
   */
  private val _tall = MutableStateFlow(false)
  val tall: StateFlow<Boolean> = _tall.asStateFlow()

  fun setTall(tall: Boolean) {
    _tall.value = tall
  }

  /** The list the sheet was opened from, there again when one goes back. */
  private val _behind = MutableStateFlow<Sheet.Group?>(null)
  val behind: StateFlow<Sheet.Group?> = _behind.asStateFlow()

  /** Opens the sheet of [sheet], over the list [from] when it was opened there, and reads what it shows, when it was not read in the last [FRESH_MS]. */
  fun open(sheet: Sheet, from: Sheet.Group? = null) {
    _behind.value = from
    _sheet.value = sheet
    sheetJob?.cancel()
    if (sheet is Sheet.RouteStop || sheet is Sheet.Port || sheet is Sheet.Group) return
    if (sheet is Sheet.Point && !sheet.opened) {
      _tall.value = false
      pickHintDone()
      return
    }
    sheetJob =
      viewModelScope.launch {
        when (sheet) {
          is Sheet.Spot -> readBeach(sheet.spot.id)
          is Sheet.Ski -> readTown(sheet.place)
          is Sheet.Town -> readTown(sheet.place)
          is Sheet.Point -> readTown(sheet.place)
          is Sheet.RouteStop,
          is Sheet.Group,
          is Sheet.Port -> Unit
        }
      }
    if (sheet is Sheet.Point) pickHintDone()
    // The sheet of a beach says what its pill means: a map left open reads its pills again with it.
    if (sheet is Sheet.Spot) load()
  }

  /** Opens the weather of the currently held point (the user chose Open in the long-press sheet): the sheet rises over it. */
  fun openPickedPoint() {
    val current = _sheet.value as? Sheet.Point ?: return
    _tall.value = true
    open(current.copy(opened = true))
  }

  /** The hint of the long press, over the map until a point is first picked on this phone (or the hint touched). */
  private val _pickHint = MutableStateFlow(kept?.read(PICK_HINT_KEY) == null)
  val pickHint: StateFlow<Boolean> = _pickHint.asStateFlow()

  fun pickHintDone() {
    if (!_pickHint.value) return
    _pickHint.value = false
    kept?.write(PICK_HINT_KEY, "1")
  }

  fun close() {
    _behind.value = null
    _sheet.value = null
    sheetJob?.cancel()
  }

  /** Back to the list the sheet was opened from; closed, when it was opened from the map. */
  fun back() {
    _behind.value?.let { open(it) } ?: close()
  }

  /** Reads the sheet's beach or town again (its retry), whatever its age. */
  fun retry() {
    val sheet = _sheet.value ?: return
    when (sheet) {
      is Sheet.Spot -> _beaches.update { it - sheet.spot.id }
      is Sheet.Ski -> readWeatherAgain(sheet.place)
      is Sheet.Town -> readWeatherAgain(sheet.place)
      is Sheet.Point -> readWeatherAgain(sheet.place)
      is Sheet.RouteStop,
      is Sheet.Group,
      is Sheet.Port -> return
    }
    open(sheet, _behind.value)
  }

  /** The weather of [place] goes, its warnings stay on show until they are read again. */
  private fun readWeatherAgain(place: Place) = _towns.update { all -> all[place.pointKey]?.let { all + (place.pointKey to TownState(warnings = it.warnings, warningsAt = it.warningsAt)) } ?: all }

  private suspend fun readBeach(id: String) {
    val known = _beaches.value[id]?.beach
    if (known != null && clock() / 1000 - known.readUtc < FRESH_MS / 1000) return
    _beaches.update { it + (id to (it[id] ?: BeachState()).copy(reading = true, failed = false)) }
    try {
      val beach = beachReader.read(id)
      _beaches.update { it + (id to BeachState(beach)) }
      // A few beaches in memory, the last ones opened.
      _beaches.update { all -> if (all.size <= KEPT) all else all.entries.sortedByDescending { it.value.beach?.readUtc ?: 0 }.take(KEPT).associate { it.key to it.value } }
    } catch (err: CancellationException) {
      _beaches.update { it + (id to (it[id] ?: BeachState()).copy(reading = false)) }
      throw err
    } catch (err: Exception) {
      _beaches.update { it + (id to (it[id] ?: BeachState()).copy(reading = false, failed = true)) }
    }
  }

  private suspend fun readTown(place: Place) {
    val key = place.pointKey
    val known = _towns.value[key]
    // Warnings that could not be read are asked again when the sheet opens again: « not read » must not stay ten minutes.
    // The weather still fresh is not: its reads are counted, and those of the next town would wait.
    val recent = known?.point?.takeIf { clock() - known.readAt < FRESH_MS }
    if (recent != null && known.warnings?.let { w -> !w.unavailable && w.items.none { it.keptUtc != null } } == true && clock() - known.warningsAt < FRESH_MS) return
    fun set(change: TownState.() -> TownState) = _towns.update { it + (key to (it[key] ?: TownState()).change()) }
    // A read given up leaves it so: its sheet is gone, and the next one reads again.
    set { copy(reading = true, failed = false) }
    coroutineScope {
      val pointTask = async { recent ?: orNull { reader.point(place) } }
      val warningsTask = async { orNull { reader.vigilances(place) }?.let { it to clock() } }
      // The weather shows as soon as it is there, or that it failed; the warnings, when they are late, come over it, with or without it.
      val point = pointTask.await()
      set { if (point == null) copy(failed = true) else copy(point = point, readAt = if (recent != null) readAt else clock()) }
      val read = warningsTask.await()
      set { if (read == null) copy(reading = false, warnings = warnings?.lastKnown()) else copy(reading = false, warnings = read.first, warningsAt = read.second) }
    }
    // A few towns in memory, the last ones read, and the one just asked, read or not.
    _towns.update { all ->
      if (all.size <= KEPT) all
      else all.entries.sortedByDescending { if (it.key == key) Long.MAX_VALUE else maxOf(it.value.readAt, it.value.warningsAt) }.take(KEPT).associate { it.key to it.value }
    }
  }

  /** The spot of the map of this [id], to open its sheet or to star it; null when the overview does not have it. */
  fun spot(id: String): CatalogueSpot? = catalogue.firstOrNull { it.id == id }

  /** The ski area currently shown on the map with this [id]; null when absent. */
  fun skiArea(id: String): SkiArea? = skiAreas.firstOrNull { it.id == id }

  /** Builds a town/beach/ski-area sheet, resolving nearby surf spot (5 km) or ski area id when applicable. */
  fun townSheet(place: Place, kind: TownKind = TownKind.Town, placeId: String? = null): Sheet.Town =
    Sheet.Town(
      place = place,
      skiAreaId = if (kind == TownKind.SkiArea) placeId?.takeIf { it.isNotBlank() } else null,
      kind = kind,
      beachSpotId = if (kind == TownKind.Beach) SeaMap.nearestSpotId(catalogue, place.lat, place.lon, 5.0) else null,
    )

  /** The sheet of a followed place touched on the map: with what the beach or the ski area it stands for has to say, as its pill. */
  fun followedSheet(followed: FollowedPlace): Sheet.Town {
    val stands = KeptPills.standsFor(followed, townWeather.state.value, townWeather.extraPlaces.value)
    if (stands?.kind != TownKind.Beach) return townSheet(followed.place).copy(stands = stands)
    // Its Mer page is that of the beach, as its tide.
    return townSheet(Place(stands.name, stands.lat, stands.lon), TownKind.Beach).copy(place = followed.place, stands = stands)
  }

  /**
   * The sheet of an answer of the search. A ski area opens its own, wherever it is: it was that of a town, without its mountain nor its
   * lifts, for an area the map had not drawn yet, which is any area far from what it shows.
   */
  fun sheetOf(hit: Hit): Sheet =
    hit.id?.let(::spot)?.let { Sheet.Spot(it) }
      ?: hit.skiArea?.let { Sheet.Ski(skiArea(it.id) ?: it) }
      ?: Sheet.Town(Place(hit.name, hit.lat, hit.lon, hit.detail))

  /** Opens the mountain sheet for ski area [id], loading its metadata from `/v1/ski/areas` if not yet cached. */
  fun openSkiArea(id: String, fallback: Place) {
    skiArea(id)?.let {
      open(Sheet.Ski(it))
      return
    }
    viewModelScope.launch {
      val box =
        GeoBox(
          west = (fallback.lon - 0.1).coerceAtLeast(-180.0),
          south = (fallback.lat - 0.1).coerceAtLeast(-85.0),
          east = (fallback.lon + 0.1).coerceAtMost(180.0),
          north = (fallback.lat + 0.1).coerceAtMost(85.0),
        )
      val found =
        orNull { reader.skiAreas(box) }?.let { loaded ->
          val merged = (skiAreas + loaded.items).distinctBy { it.id }
          skiAreas = merged
          loaded.items.firstOrNull { it.id == id }
        }
      open(
        Sheet.Ski(
          found ?: SkiArea(
            id = id,
            name = fallback.name,
            lat = fallback.lat,
            lon = fallback.lon,
            distanceKm = 0.0,
            footM = null,
            topM = null,
            lifts = null,
          )
        )
      )
    }
  }

  data class Ui(
    val style: String? = null,
    val loading: Boolean = false,
    /** Nothing could be shown: no style of the base map on the phone, and none read. */
    val failed: Boolean = false,
    /** The base map is shown, but the spots could not be read: the map is without its pins. */
    val pinsFailed: Boolean = false,
    /** The pins shown are those of an older read (epoch ms), the API not answering now; null otherwise. */
    val pinsReadAt: Long? = null,
    val activity: MapActivity = MapActivity.Surf,
    val pins: List<MapPin> = emptyList(),
    /** The layers of the base map that name the towns, a touch on which opens a town's sheet. */
    val townLayers: List<String> = emptyList(),
    /** The base map of [style] (the one chosen, before the first style is read). */
    val background: MapBackground = MapBackground.Dark,
    /** The background touched last: [background] once read, another one while it is read ([backgroundBusy]). */
    val chosen: MapBackground = background,
    /** A background chosen is being read. */
    val backgroundBusy: Boolean = false,
    /** The background chosen that could not be read: the dark plan is shown instead. */
    val backgroundFailed: MapBackground? = null,
  )

  /** A line of the search: a spot of the map, a ski area, or a town of the site's search, and where to take the map. */
  data class Hit(
    val name: String,
    val detail: String?,
    val lat: Double,
    val lon: Double,
    val spot: Boolean,
    val id: String? = null,
    val skiArea: SkiArea? = null,
  )

  /** [error]: why the towns could not be looked for; [hits] are then the spots of the map alone, and no town is said to be missing. */
  data class Search(val query: String = "", val hits: List<Hit> = emptyList(), val busy: Boolean = false, val done: Boolean = false, val error: Exception? = null)

  private val _ui = MutableStateFlow(MapBackground.of(kept?.read(BACKGROUND_KEY)).let { Ui(background = it, chosen = it) })
  val ui: StateFlow<Ui> = _ui.asStateFlow()
  private val _search = MutableStateFlow(Search())
  val search: StateFlow<Search> = _search.asStateFlow()
  private val _route = MutableStateFlow(RouteUi())
  val route: StateFlow<RouteUi> = _route.asStateFlow()
  /** The path being computed. Another departure or another pace leaves it, only what replaces it stops it ([stopPlanAndImport]). */
  private var planJob: Job? = null
  /** The weather being read for the path shown: stopped only by another read of it, or with the path. */
  private var weatherJob: Job? = null
  /** The link of Google Maps being read, until its stops are proposed. */
  private var importJob: Job? = null

  private var dark: String? = null
  /** Language (`Lang.en`) for which [dark] and [photos] were translated, so runtime language changes rebuild them. */
  private var styleLangEn: Boolean? = null
  /** The dark style was read from the site while the app runs (else it is the phone's copy, or none). */
  private var styleRead = false
  private var planIgn: String? = null
  private var planRead = false
  private var photos: String? = null
  private var backgroundJob: Job? = null
  private var overview: String? = null
  private var catalogue: List<CatalogueSpot> = emptyList()
  private var surf: String? = null
  private var skiAreas: List<SkiArea> = emptyList()
  private var skiBox: GeoBox? = null
  private var lastBox: GeoBox? = null
  private var skiJob: Job? = null
  private var readAt = 0L
  private var pinsUnits = ""
  private var loadJob: Job? = null
  private var searchJob: Job? = null
  private var turns = SeaTurns()

  init {
    // The way of the tide on the pins, minute by minute while the map is shown: the sea turns between two reads.
    viewModelScope.launch {
      townWeather.state.map { it.tides to it.nowS / 60 }.distinctUntilChanged().collect { (tides, _) ->
        if (turns.of !== tides) turns = SeaTurns(tides)
        if (_ui.value.pins.any { it.tideHour != null }) {
          townWeather.readTides()
          _ui.update { it.copy(pins = turns.follow(it.pins, clock() / 1000)) }
        }
      }
    }
  }

  /**
   * Reads what the map lacks, or what is older than [FRESH_MS]. The base map shows at once from the style the phone has
   * (the last one read, else the app's own), and is read again from the site once while the app runs: shown again only
   * when it changed. The pins come when the API answers.
   */
  fun load() {
    val langChanged = styleLangEn != null && styleLangEn != Lang.en
    // The pins keep the figures they were written with: the units of the settings may have changed since.
    if (!langChanged && overview != null && pinsUnits != Units.mark()) viewModelScope.launch { applyOverview() }
    if (loadJob?.isActive == true) return
    if (!langChanged && _ui.value.style != null && overview != null && clock() - readAt < FRESH_MS) return
    loadJob =
      viewModelScope.launch {
        if (langChanged) {
          val rebuilt = reader.keptStyle()
          photos = null
          styleLangEn = Lang.en
          if (rebuilt != null) {
            dark = rebuilt
            show(_ui.value.background)
          } else {
            styleRead = false
          }
          // The pins hold words and figures written in the language too (« 1,4 m » or « 1.4 m », the thirds of the tide).
          if (overview != null) applyOverview()
          if (overview != null && clock() - readAt < FRESH_MS && dark != null) return@launch
        }
        _ui.update { it.copy(loading = true, failed = false, pinsFailed = false) }
        if (dark == null) reader.keptStyle()?.let { kept -> dark = kept; styleLangEn = Lang.en }
        if (_ui.value.style == null && dark != null) show(_ui.value.background)
        // The pins of the last read kept on the phone, at once; read again unless they are recent enough.
        if (overview == null) keptPins()
        val pinsFresh = overview != null && clock() - readAt in 0 until FRESH_MS
        try {
          coroutineScope {
            val style = if (!styleRead) async { orNull { reader.style() } } else null
            val o = if (pinsFresh) null else async { reader.overview() }
            val s = if (pinsFresh) null else async { reader.surf() }
            style?.await()?.let { fresh ->
              styleRead = true
              styleLangEn = Lang.en
              if (fresh != dark) {
                dark = fresh
                photos = null
                // The map shows the new style when it shows the dark plan or the photos (whose names are the dark plan's).
                val now = _ui.value
                if (now.style == null || (now.background != MapBackground.PlanIgn && !now.backgroundBusy)) show(now.background)
              }
            }
            if (dark == null) throw java.io.IOException("no style of the base map")
            if (o != null) {
              overview = o.await()
              surf = s?.await()
              readAt = clock()
              applyOverview()
            }
            _ui.update { it.copy(loading = false, pinsReadAt = null) }
          }
        } catch (err: CancellationException) {
          throw err
        } catch (err: Exception) {
          // The pins shown, if any, are those of an older read: the map says when.
          _ui.update { it.copy(loading = false, failed = it.style == null, pinsFailed = overview == null, pinsReadAt = readAt.takeIf { overview != null }) }
        }
      }
  }

  /** The spots and their pins from [overview] and [surf]. */
  private suspend fun applyOverview() {
    pinsUnits = Units.mark()
    val spots = overview?.let { text -> withContext(work) { runCatching { VigieParser.catalogue(text) }.getOrNull() } }
    val first = catalogue.isEmpty()
    if (spots != null) catalogue = spots
    // A search typed before the spots were read is run again with them.
    if (first && catalogue.isNotEmpty() && _search.value.query.trim().length >= 2) search(_search.value.query)
    if (_ui.value.activity != MapActivity.Ski) {
      val pins = pinsOf(_ui.value.activity)
      _ui.update { it.copy(pins = pins) }
    }
  }

  /** The verdicts and figures kept on the phone, when younger than [PINS_KEPT_MS]: the pins show before the API answers. */
  private suspend fun keptPins() {
    val kept = reader.keptOverview() ?: return
    if (clock() - kept.at !in 0..PINS_KEPT_MS) return
    overview = kept.text
    surf = reader.keptSurf()?.takeIf { clock() - it.at in 0..PINS_KEPT_MS }?.text
    readAt = kept.at
    applyOverview()
  }

  /** Shows [background] and keeps it on the phone: the next opening shows it too. */
  fun chooseBackground(background: MapBackground) {
    kept?.write(BACKGROUND_KEY, background.id)
    val now = _ui.value
    if (background == now.background && background == now.chosen && !now.backgroundBusy) return
    backgroundJob?.cancel()
    if (dark == null) {
      // Nothing read yet: the map opens on it once the dark plan is read.
      _ui.update { it.copy(background = background, chosen = background, backgroundFailed = null) }
      return
    }
    _ui.update { it.copy(chosen = background, backgroundBusy = true, backgroundFailed = null) }
    backgroundJob = viewModelScope.launch { show(background) }
  }

  /** The style of [background], read or built once; the dark plan's when the IGN cannot be read. */
  private suspend fun show(background: MapBackground) {
    val base = dark ?: return
    val style =
      try {
        when (background) {
          MapBackground.Dark -> base
          MapBackground.PhotoIgn -> photos ?: withContext(work) { SeaMap.styleWithPhotos(base) }.also { photos = it }
          MapBackground.PlanIgn -> plan()
        }
      } catch (err: CancellationException) {
        _ui.update { it.copy(chosen = it.background, backgroundBusy = false) }
        throw err
      } catch (err: Exception) {
        null
      }
    val shown = if (style == null) MapBackground.Dark else background
    val json = style ?: base
    val towns = withContext(work) { SeaMap.townLayers(json) }
    _ui.update { it.copy(style = json, background = shown, chosen = shown, townLayers = towns, backgroundFailed = background.takeIf { style == null }, backgroundBusy = false) }
  }

  /**
   * The IGN's plan: the one read, else the one the phone has (read again behind it, once), else read now.
   */
  private suspend fun plan(): String {
    planIgn?.let { return it }
    val kept = reader.keptPlanIgn()
    if (kept == null) return reader.planIgn().also {
      planIgn = it
      planRead = true
    }
    planIgn = kept
    if (!planRead) viewModelScope.launch { refreshPlan() }
    return kept
  }

  private suspend fun refreshPlan() {
    val fresh = orNull { reader.planIgn() } ?: return
    planRead = true
    if (fresh == planIgn) return
    planIgn = fresh
    val now = _ui.value
    if (now.background == MapBackground.PlanIgn && !now.backgroundBusy) show(MapBackground.PlanIgn)
  }

  /** A read that may fail without failing the map: null then; a cancellation still cancels. */
  private suspend fun <T> orNull(read: suspend () -> T): T? =
    try {
      read()
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  fun choose(activity: MapActivity) {
    if (activity == _ui.value.activity) return
    // The ski areas are not beaches, while those are read.
    _ui.update { it.copy(activity = activity, pins = if (it.activity == MapActivity.Ski) emptyList() else it.pins) }
    if (activity == MapActivity.Ski) {
      _ui.update { it.copy(pins = SeaMap.skiPins(skiAreas)) }
      lastBox?.let(::loadSkiAreas)
      return
    }
    skiJob?.cancel()
    viewModelScope.launch {
      val pins = pinsOf(activity)
      if (_ui.value.activity == activity) _ui.update { it.copy(pins = pins) }
    }
  }

  /** Updates the visible map area so the Ski activity loads ski areas in view without extra calls on other activities. */
  fun moveMap(box: GeoBox) {
    lastBox = box
    if (_ui.value.activity == MapActivity.Ski) loadSkiAreas(box)
  }

  private fun loadSkiAreas(box: GeoBox) {
    if (box.west >= box.east) return
    val covered = skiBox
    if (covered != null && skiAreas.isNotEmpty() && contains(covered, box)) return
    val padded = pad(box)
    skiJob?.cancel()
    skiJob =
      viewModelScope.launch {
        val loaded = orNull { reader.skiAreas(padded) } ?: return@launch
        skiAreas = loaded.items
        skiBox = padded
        if (_ui.value.activity == MapActivity.Ski) {
          val pins = withContext(work) { SeaMap.skiPins(loaded.items) }
          if (_ui.value.activity == MapActivity.Ski) _ui.update { it.copy(pins = pins) }
        }
      }
  }

  private fun contains(outer: GeoBox, inner: GeoBox): Boolean =
    inner.west >= outer.west && inner.east <= outer.east && inner.south >= outer.south && inner.north <= outer.north

  private fun pad(box: GeoBox): GeoBox {
    val dw = ((box.east - box.west) * 0.25).coerceIn(0.05, 4.0)
    val dh = ((box.north - box.south) * 0.25).coerceIn(0.05, 4.0)
    return GeoBox(
      west = (box.west - dw).coerceAtLeast(-180.0),
      south = (box.south - dh).coerceAtLeast(-85.0),
      east = (box.east + dw).coerceAtMost(180.0),
      north = (box.north + dh).coerceAtMost(85.0),
    )
  }

  private suspend fun pinsOf(activity: MapActivity): List<MapPin> {
    if (activity == MapActivity.Ski) return SeaMap.skiPins(skiAreas)
    val o = overview ?: return emptyList()
    val s = surf
    val pins = withContext(work) { runCatching { SeaMap.pins(o, s, activity) }.getOrDefault(emptyList()) }
    if (pins.any { it.tideHour != null }) townWeather.readTides()
    return turns.follow(pins, clock() / 1000)
  }

  /**
   * The spots of the map whose name or town holds the words typed (accents aside), then the towns of the site's search.
   * Two letters at least; the site is asked 300 ms after the last letter.
   */
  fun search(query: String) {
    searchJob?.cancel()
    if (query.trim().length < 2) {
      _search.value = Search(query)
      return
    }
    _search.value = Search(query, busy = true)
    searchJob =
      viewModelScope.launch {
        delay(300)
        val words = fold(query.trim())
        val spots =
          catalogue
            .filter { fold(it.name).contains(words) || fold(it.place.orEmpty()).contains(words) }
            .take(SPOTS_SHOWN)
            .map { Hit(it.name, it.place, it.lat, it.lon, spot = true, id = it.id) }
        var error: Exception? = null
        val towns =
          try {
            searchPlaces(query).take(TOWNS_SHOWN).map { hit ->
              val where = Words.hitWhere(hit).ifEmpty { null }
              val detail =
                if (hit.skiAreaId != null) listOfNotNull(where, Words.skiRange(hit.footM, hit.topM)).joinToString(" · ").ifEmpty { null }
                else where
              Hit(hit.name, detail, hit.lat, hit.lon, spot = false, skiArea = hit.skiArea)
            }
          } catch (err: CancellationException) {
            throw err
          } catch (err: Exception) {
            error = err
            emptyList()
          }
        _search.value = Search(query, spots + towns, busy = false, done = true, error = error)
      }
  }

  private fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

  // ---------------------------------------------------------------------------------------------------- route weather

  fun setRouteMode(open: Boolean) {
    _route.update { cur ->
      if (open == cur.active) cur
      else if (open) cur.copy(active = true, errorCode = null, errorMessage = null)
      else cur.copy(active = false, pickWaypointIndex = null)
    }
    if (!open && _sheet.value is Sheet.RouteStop) close()
  }

  fun clearRoute() {
    stopPlanAndImport()
    weatherJob?.cancel()
    _route.value = RouteUi(active = _route.value.active)
    if (_sheet.value is Sheet.RouteStop) close()
  }

  fun setRouteCollapsed(collapsed: Boolean) {
    _route.update { it.copy(collapsed = collapsed) }
  }

  fun setRouteProfile(profile: RouteProfile) {
    _route.update { it.copy(profile = profile, errorCode = null, errorMessage = null) }
  }

  fun setHikingPace(pace: HikingPace) {
    val cur = _route.value
    _route.update { it.copy(pace = pace) }
    val plan = cur.plan
    if (plan != null && plan.profile == RouteProfile.FOOT && plan.engine.startsWith("local:")) {
      val retimed = RouteMath.withHikingTiming(plan.points, pace)
      val dur = (retimed.lastOrNull()?.offsetS ?: plan.nominalDurationS).coerceAtLeast(1)
      val samples = RouteMath.sampleRoute(retimed, dur, RouteProfile.FOOT)
      val updatedPlan = plan.copy(nominalDurationS = dur, points = retimed, samples = samples)
      _route.update { it.copy(plan = updatedPlan) }
      refreshRouteWeather(updatedPlan)
    }
  }

  fun setDepartureOffsetMinutes(minutes: Int) {
    val dep = (clock() / 1000) + minutes.coerceAtLeast(0) * 60L
    _route.update { it.copy(departureOffsetFromNowMin = minutes, departureUtc = dep) }
    _route.value.plan?.let(::refreshRouteWeather)
  }

  fun setDepartureUtc(epochUtc: Long) {
    _route.update { it.copy(departureUtc = epochUtc, departureOffsetFromNowMin = -1) }
    _route.value.plan?.let(::refreshRouteWeather)
  }

  fun setWaypoint(index: Int, waypoint: RouteWaypoint) {
    _route.update { cur ->
      if (index !in cur.waypoints.indices) cur
      else cur.copy(waypoints = cur.waypoints.mapIndexed { i, w -> if (i == index) waypoint else w }, errorCode = null, errorMessage = null)
    }
  }

  fun addWaypoint() {
    _route.update { cur ->
      if (cur.waypoints.size >= 7) cur
      else {
        val next = cur.waypoints.dropLast(1) + RouteWaypoint(0.0, 0.0) + cur.waypoints.last()
        cur.copy(waypoints = next)
      }
    }
  }

  fun removeWaypoint(index: Int) {
    _route.update { cur ->
      if (cur.waypoints.size <= 2 || index !in cur.waypoints.indices) cur
      else cur.copy(waypoints = cur.waypoints.filterIndexed { i, _ -> i != index })
    }
  }

  fun swapWaypoints() {
    _route.update { cur -> cur.copy(waypoints = cur.waypoints.reversed()) }
  }

  fun startPickWaypoint(index: Int?) {
    _route.update { it.copy(pickWaypointIndex = index) }
  }

  fun onMapPickedWaypoint(lat: Double, lon: Double) {
    val idx = _route.value.pickWaypointIndex ?: return
    val label = String.format(Locale.ROOT, "%.4f, %.4f", lat, lon)
    setWaypoint(idx, RouteWaypoint(lat, lon, label = label, isHere = false))
    _route.update { it.copy(pickWaypointIndex = null) }
  }

  /** Searches places via `/data/places.json` first and `/api/route/geocode` for full street addresses. */
  suspend fun searchRouteLocations(query: String): RouteStopSearch {
    val q = query.trim()
    if (q.length < 2) return RouteStopSearch(emptyList())
    val hasAddressHint = q.contains(',') || q.any { it.isDigit() }
    var error: Exception? = null
    suspend fun <T> found(read: suspend () -> List<T>): List<T> =
      try {
        read()
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        error = error ?: err
        emptyList()
      }
    val places = if (hasAddressHint) emptyList() else found { searchPlaces(q) }
    // IGN's service refuses what is shorter or starts otherwise, and the site then answers an error: « 12 », on the way to an address.
    val geocoded = if (q.length < 3 || !q.first().isLetterOrDigit()) emptyList() else found { routeRepository.geocode(q) }
    val fromPlaces = places.take(4).map { h ->
      val where = Words.hitWhere(h).ifEmpty { null }
      RouteGeocodeHit(label = if (where != null) "${h.name} ($where)" else h.name, lat = h.lat, lon = h.lon, kind = "place")
    }
    val hits = (geocoded + fromPlaces).distinctBy { "${RouteMath.snapToGrid(it.lat, it.lon, 0.01)}:${it.label}" }.take(6)
    return RouteStopSearch(hits, error.takeIf { hits.isEmpty() })
  }

  /** Prepares a local GPX/KML/GeoJSON trace confirmation sheet before computing weather. */
  fun importLocalTrace(parsed: ParsedRouteTrace, profile: RouteProfile? = null) {
    val chosenProfile = profile ?: _route.value.profile
    val localPlan = parsed.toRoutePlan(chosenProfile, _route.value.pace)
    _route.update {
      it.copy(
        active = true,
        pendingImport =
          GoogleMapsImportResult(
            waypoints = parsed.waypoints,
            profile = chosenProfile,
            singlePlace = false,
            localPlan = localPlan,
          ),
        errorCode = null,
        errorMessage = null,
      )
    }
  }

  /**
   * Resolves an incoming Google Maps share or `geo:` URI and opens the confirmation sheet before routing. A path being computed
   * is given up for it; the one shown stays, and its weather still arrives.
   */
  fun importGoogleMaps(rawInput: String) {
    stopPlanAndImport()
    _route.update { it.copy(active = true, loadingImport = true, errorCode = null, errorMessage = null) }
    importJob =
      viewModelScope.launch {
        try {
          val resolved = mapsResolver.resolve(rawInput)
          if (resolved == null || resolved.waypoints.isEmpty()) {
            _route.update { it.copy(loadingImport = false, errorCode = "gmaps_unreadable") }
            return@launch
          }
          val enrichedWaypoints =
            resolved.waypoints.map { wp ->
              if (!wp.isHere && wp.lat == 0.0 && wp.lon == 0.0 && !wp.label.isNullOrBlank()) {
                val hit = orNull { routeRepository.geocode(wp.label).firstOrNull() }
                if (hit != null) wp.copy(lat = hit.lat, lon = hit.lon) else wp
              } else {
                wp
              }
            }
          _route.update {
            it.copy(
              loadingImport = false,
              pendingImport = resolved.copy(waypoints = enrichedWaypoints),
            )
          }
        } catch (err: CancellationException) {
          throw err
        } catch (_: Exception) {
          _route.update { it.copy(loadingImport = false, errorCode = "gmaps_unreadable") }
        }
      }
  }

  fun dismissPendingImport() {
    _route.update { it.copy(pendingImport = null) }
  }

  fun confirmImport(
    waypoints: List<RouteWaypoint>,
    profile: RouteProfile,
    hereCoords: Pair<Double, Double>? = null,
  ) {
    val pending = _route.value.pendingImport
    stopPlanAndImport()
    _route.update {
      it.copy(
        pendingImport = null,
        waypoints = waypoints,
        profile = profile,
        activeSavedRouteId = null,
      )
    }
    val localPlan = pending?.localPlan
    if (localPlan != null && waypoints == pending.waypoints) {
      val updatedPlan =
        if (localPlan.profile != profile) {
          val retimed = RouteMath.withNominalTiming(localPlan.points, profile)
          val dur = (retimed.lastOrNull()?.offsetS ?: localPlan.nominalDurationS).coerceAtLeast(1)
          localPlan.copy(
            profile = profile,
            nominalDurationS = dur,
            points = retimed,
            samples = RouteMath.sampleRoute(retimed, dur, profile),
          )
        } else {
          localPlan
        }
      _route.update { it.copy(plan = updatedPlan, planStops = waypoints, collapsed = true, fitBoundsId = it.fitBoundsId + 1) }
      refreshRouteWeather(updatedPlan)
    } else {
      calculateRoute(hereCoords)
    }
  }

  fun calculateRoute(hereCoords: Pair<Double, Double>? = null) {
    val cur = _route.value
    val resolvedWaypoints =
      cur.waypoints.map { wp ->
        if (wp.isHere && hereCoords != null) wp.copy(lat = hereCoords.first, lon = hereCoords.second)
        else wp
      }
    if (resolvedWaypoints.size < 2 || resolvedWaypoints.any { (it.lat == 0.0 && it.lon == 0.0) }) {
      _route.update { it.copy(errorCode = if (resolvedWaypoints.any { it.isHere } && hereCoords == null) "here_unavailable" else "missing_waypoints") }
      return
    }
    val depUtc = cur.departureUtc.takeIf { it > 0L } ?: ((clock() / 1000) + cur.departureOffsetFromNowMin.coerceAtLeast(0) * 60L)
    stopPlanAndImport()
    _route.update {
      it.copy(
        loadingPlan = true,
        waypoints = resolvedWaypoints,
        departureUtc = depUtc,
        errorCode = null,
        errorMessage = null,
        activeSavedRouteId = null,
      )
    }
    planJob =
      viewModelScope.launch {
        try {
          val plan = routeRepository.plan(resolvedWaypoints, cur.profile, cur.pace, ephemeral = true)
          _route.update {
            it.copy(loadingPlan = false, plan = plan, planStops = resolvedWaypoints, collapsed = true, fitBoundsId = it.fitBoundsId + 1)
          }
          // For the departure of now: it may have changed since the path was asked.
          refreshRouteWeather(plan)
        } catch (err: CancellationException) {
          throw err
        } catch (err: RouteApiException) {
          _route.update { it.copy(loadingPlan = false, errorCode = err.code ?: "plan_failed", errorMessage = err.message) }
        } catch (err: Exception) {
          _route.update { it.copy(loadingPlan = false, errorCode = "network", errorMessage = err.message) }
        }
      }
  }

  /** Shows a saved route: for now, for the half hour from its departure to come ([leavesUtc]), or around the one an alert told ([atUtc]). */
  fun openSavedRoute(
    saved: SavedRoute,
    direction: RouteDirection,
    atUtc: Long? = null,
    preferredOffsetMin: Int? = null,
    leavesUtc: Long? = null,
  ) {
    val pts =
      if (direction == RouteDirection.RETURN) {
        RouteMath.withNominalTiming(saved.geometry.reversed(), saved.profile, saved.nominalDurationS)
      } else {
        RouteMath.withNominalTiming(saved.geometry, saved.profile, saved.nominalDurationS)
      }
    val samples =
      if (direction == RouteDirection.RETURN) {
        saved.samples.reversed().mapIndexed { idx, s ->
          s.copy(
            index = idx,
            offsetS = (saved.nominalDurationS - s.offsetS).coerceAtLeast(0),
            distM = (saved.distanceM - s.distM).coerceAtLeast(0.0),
          )
        }
      } else {
        saved.samples
      }
    val wps = if (direction == RouteDirection.RETURN) saved.waypoints.reversed() else saved.waypoints
    val plan =
      RoutePlan(
        distanceM = saved.distanceM,
        nominalDurationS = saved.nominalDurationS,
        points = pts.ifEmpty { samples.map { RoutePoint3D(it.lat, it.lon, it.eleM, it.distM, it.offsetS) } },
        samples = samples,
        engine = "saved",
        profile = saved.profile,
        canSave = true,
        attribution = "Saved Vigie route",
      )
    val nowUtc = clock() / 1000
    // route_alert passes `at` already shifted by `offset_min`; recover the nominal departure before AROUND slot evaluation.
    val depUtc =
      when {
        atUtc == null -> maxOf(nowUtc, leavesUtc ?: 0)
        preferredOffsetMin != null && preferredOffsetMin != 0 -> atUtc - preferredOffsetMin * 60L
        else -> atUtc
      }
    val mode = if (atUtc != null) RouteWindowMode.AROUND else RouteWindowMode.SOON
    stopPlanAndImport()
    weatherJob?.cancel()
    _route.update {
      it.copy(
        active = true,
        collapsed = true,
        profile = saved.profile,
        waypoints = wps,
        departureUtc = depUtc,
        // « Maintenant » is the pill of a departure now, no other.
        departureOffsetFromNowMin = if (depUtc == nowUtc) 0 else -1,
        plan = plan,
        planStops = wps,
        activeSavedRouteId = saved.id,
        activeDirection = direction,
        fitBoundsId = it.fitBoundsId + 1,
        errorCode = null,
        errorMessage = null,
      )
    }
    weatherJob =
      viewModelScope.launch {
        loadWeatherAndWindow(plan, depUtc, mode, preferredOffsetMin = preferredOffsetMin)
      }
  }

  /** Gives up the path being computed and the link being read, for what replaces them: neither will answer, nothing waits for them. */
  private fun stopPlanAndImport() {
    planJob?.cancel()
    importJob?.cancel()
    _route.update { it.copy(loadingPlan = false, loadingImport = false) }
  }

  /** Reads the weather of [plan], the path shown, for the departure chosen, in place of the read under way. */
  private fun refreshRouteWeather(plan: RoutePlan) {
    val depUtc = _route.value.departureUtc.takeIf { it > 0L } ?: (clock() / 1000)
    weatherJob?.cancel()
    weatherJob =
      viewModelScope.launch {
        loadWeatherAndWindow(plan, depUtc, RouteWindowMode.SOON, preferredOffsetMin = 0)
      }
  }

  private suspend fun loadWeatherAndWindow(
    plan: RoutePlan,
    departureUtc: Long,
    mode: RouteWindowMode,
    preferredOffsetMin: Int?,
  ) {
    _route.update { it.copy(loadingWeather = true, errorCode = null, errorMessage = null) }
    try {
      val weather = routeRepository.weather(plan.samples, departureUtc, plan.profile)
      val nowUtc = clock() / 1000
      val window =
        if (weather.rainSoonByCell.isNotEmpty() || weather.gustHailSoonByCell.isNotEmpty() || weather.hourlyByCell.isNotEmpty()) {
          RouteWindow.evaluate(
            samples = plan.samples,
            profile = plan.profile,
            baseDepartureUtc = departureUtc,
            nowUtc = nowUtc,
            mode = mode,
            rainSoonByCell = weather.rainSoonByCell,
            gustHailSoonByCell = weather.gustHailSoonByCell,
            hourlyByCell = weather.hourlyByCell,
            warnings = weather.warnings,
            hailSmallKgM2 = weather.hailSmallKgM2,
          )
        } else {
          null
        }
      val chosenDelta =
        when {
          preferredOffsetMin != null && window?.slots?.any { it.deltaMin == preferredOffsetMin } == true -> preferredOffsetMin
          window?.bestDeltaMin != null -> window.bestDeltaMin
          else -> 0
        }
      val slot = window?.slots?.firstOrNull { it.deltaMin == chosenDelta }
      val shownSamples = slot?.sampleWeathers?.takeIf { it.size == plan.samples.size } ?: weather.samples
      val segments = RouteMath.buildSegments(plan.points, shownSamples, plan.samples)
      _route.update {
        it.copy(
          loadingWeather = false,
          weather = weather,
          window = window,
          selectedDeltaMin = chosenDelta,
          shownSamples = shownSamples,
          segments = segments,
        )
      }
    } catch (err: CancellationException) {
      throw err
    } catch (err: RouteApiException) {
      _route.update { it.copy(loadingWeather = false, errorCode = err.code ?: "weather_failed", errorMessage = err.message) }
    } catch (err: Exception) {
      _route.update { it.copy(loadingWeather = false, errorCode = "weather_failed", errorMessage = err.message) }
    }
  }

  /** Switches active 30-min departure slot purely in memory (zero extra API calls). */
  fun selectWindowSlot(deltaMin: Int) {
    val cur = _route.value
    val plan = cur.plan ?: return
    val slot = cur.window?.slots?.firstOrNull { it.deltaMin == deltaMin } ?: return
    val shown = slot.sampleWeathers.takeIf { it.size == plan.samples.size } ?: cur.weather?.samples.orEmpty()
    val segments = RouteMath.buildSegments(plan.points, shown, plan.samples)
    _route.update {
      it.copy(
        selectedDeltaMin = deltaMin,
        shownSamples = shown,
        segments = segments,
      )
    }
  }

  /**
   * Saves the route shown, refused when its path is not the one of its stops ([RouteUi.pathOutdated]). A secret the server
   * refuses (it forgot this phone) is asked again once from [renew], and the route saved with the new one.
   */
  suspend fun saveCurrentRoute(
    name: String,
    schedule: RouteSchedule?,
    bearerSecret: String,
    renew: suspend () -> String? = { null },
  ): Result<SavedRoute> {
    val cur = _route.value
    val plan = cur.plan ?: return Result.failure(IllegalStateException("No computed route"))
    if (!plan.canSave) return Result.failure(RouteApiException(422, "ephemeral_route"))
    if (cur.pathOutdated) return Result.failure(RouteApiException(422, "outdated_route"))
    _route.update { it.copy(savingRoute = true) }
    return try {
      val saved =
        routeRepository.createRoute(bearerSecret, name, plan, cur.waypoints, schedule)
          ?: renew()?.let { routeRepository.createRoute(it, name, plan, cur.waypoints, schedule) }
          ?: throw RouteApiException(401, "unauthorized")
      routeStore?.upsert(saved)
      _route.update { it.copy(savingRoute = false, activeSavedRouteId = saved.id) }
      Result.success(saved)
    } catch (err: CancellationException) {
      _route.update { it.copy(savingRoute = false) }
      throw err
    } catch (err: Exception) {
      _route.update { it.copy(savingRoute = false) }
      Result.failure(err)
    }
  }

  companion object {
    /** The verdicts and the figures of the hour, read again when the map opens later than this. */
    const val FRESH_MS = 10 * 60_000L
    /** The verdicts kept on the phone are shown at the opening when younger than this: they are those of the hours to come. */
    const val PINS_KEPT_MS = 3 * 3_600_000L
    /** The key of the background chosen, in the app's settings. */
    const val BACKGROUND_KEY = "map_background"

    /** Set once a point was picked by a long press: the hint of the gesture no longer shows. */
    const val PICK_HINT_KEY = "map_pick_hint_done"
    private const val KEPT = 8
    private const val SPOTS_SHOWN = 4
    private const val TOWNS_SHOWN = 6
    private val MARKS = Regex("\\p{M}+")
  }
}

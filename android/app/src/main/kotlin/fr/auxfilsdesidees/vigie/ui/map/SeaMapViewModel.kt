package fr.auxfilsdesidees.vigie.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.CatalogueSpot
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.MapActivity
import fr.auxfilsdesidees.vigie.data.MapBackground
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlaceHit
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Radar
import fr.auxfilsdesidees.vigie.data.RadarFrame
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.BeachState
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
) : ViewModel() {
  /** The weather layers of the map: the rain radar and the wind measured, off until chosen, the choice kept on the phone. */
  val weather = MapWeatherModel(viewModelScope, reader, clock, kept)

  /** The weather of the towns the base map names: a pill each, on until turned off, the choice kept on the phone. */
  val townWeather = TownWeatherModel(viewModelScope, reader, clock, kept)

  /** The forecast wind, drawn as trails: off until chosen, the choice kept on the phone. */
  val windField = WindFieldModel(viewModelScope, reader, FieldImage::pixels, clock, kept)

  /** The address of the tiles of one image of the radar's slider, measured or forecast. */
  fun radarTiles(radar: Radar, frame: RadarFrame): String = reader.radarTiles(radar, frame)

  /** What the sheet shows: a spot of the map (its Mer page), a ski area, or a town (its Accueil). */
  sealed interface Sheet {
    data class Spot(val spot: CatalogueSpot) : Sheet

    data class Ski(val area: SkiArea) : Sheet {
      val place: Place
        get() = Place(area.name, area.lat, area.lon, Words.placeWhere(null, area.country).ifEmpty { null })
    }

    data class Town(val place: Place, val skiAreaId: String? = null) : Sheet
  }

  /** The weather of a town's sheet: the last good read (null before one), whether it is being read, whether it failed. */
  data class TownState(val point: PointNow? = null, val readAt: Long = 0, val reading: Boolean = false, val failed: Boolean = false)

  private val _sheet = MutableStateFlow<Sheet?>(null)
  val sheet: StateFlow<Sheet?> = _sheet.asStateFlow()
  private val _beaches = MutableStateFlow<Map<String, BeachState>>(emptyMap())
  val beaches: StateFlow<Map<String, BeachState>> = _beaches.asStateFlow()
  private val _towns = MutableStateFlow<Map<String, TownState>>(emptyMap())
  val towns: StateFlow<Map<String, TownState>> = _towns.asStateFlow()
  private var sheetJob: Job? = null

  /** Opens the sheet of [sheet] and reads what it shows, when it was not read in the last [FRESH_MS]. */
  fun open(sheet: Sheet) {
    _sheet.value = sheet
    sheetJob?.cancel()
    sheetJob =
      viewModelScope.launch {
        when (sheet) {
          is Sheet.Spot -> readBeach(sheet.spot.id)
          is Sheet.Ski -> readTown(sheet.place)
          is Sheet.Town -> readTown(sheet.place)
        }
      }
  }

  fun close() {
    _sheet.value = null
    sheetJob?.cancel()
  }

  /** Reads the sheet's beach or town again (its retry), whatever its age. */
  fun retry() {
    val sheet = _sheet.value ?: return
    when (sheet) {
      is Sheet.Spot -> _beaches.update { it - sheet.spot.id }
      is Sheet.Ski -> _towns.update { it - sheet.place.pointKey }
      is Sheet.Town -> _towns.update { it - sheet.place.pointKey }
    }
    open(sheet)
  }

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
    if (known?.point != null && clock() - known.readAt < FRESH_MS) return
    _towns.update { it + (key to (it[key] ?: TownState()).copy(reading = true, failed = false)) }
    try {
      val point = reader.point(place)
      _towns.update { it + (key to TownState(point, clock())) }
      _towns.update { all -> if (all.size <= KEPT) all else all.entries.sortedByDescending { it.value.readAt }.take(KEPT).associate { it.key to it.value } }
    } catch (err: CancellationException) {
      _towns.update { it + (key to (it[key] ?: TownState()).copy(reading = false)) }
      throw err
    } catch (err: Exception) {
      _towns.update { it + (key to (it[key] ?: TownState()).copy(reading = false, failed = true)) }
    }
  }

  /** The spot of the map of this [id], to open its sheet or to star it; null when the overview does not have it. */
  fun spot(id: String): CatalogueSpot? = catalogue.firstOrNull { it.id == id }

  /** The ski area currently shown on the map with this [id]; null when absent. */
  fun skiArea(id: String): SkiArea? = skiAreas.firstOrNull { it.id == id }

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
    val skiAreaId: String? = null,
  )

  data class Search(val query: String = "", val hits: List<Hit> = emptyList(), val busy: Boolean = false, val done: Boolean = false)

  private val _ui = MutableStateFlow(MapBackground.of(kept?.read(BACKGROUND_KEY)).let { Ui(background = it, chosen = it) })
  val ui: StateFlow<Ui> = _ui.asStateFlow()
  private val _search = MutableStateFlow(Search())
  val search: StateFlow<Search> = _search.asStateFlow()

  private var dark: String? = null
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
  private var loadJob: Job? = null
  private var searchJob: Job? = null

  /**
   * Reads what the map lacks, or what is older than [FRESH_MS]. The base map shows at once from the style the phone has
   * (the last one read, else the app's own), and is read again from the site once while the app runs: shown again only
   * when it changed. The pins come when the API answers.
   */
  fun load() {
    if (loadJob?.isActive == true) return
    if (_ui.value.style != null && overview != null && clock() - readAt < FRESH_MS) return
    loadJob =
      viewModelScope.launch {
        _ui.update { it.copy(loading = true, failed = false, pinsFailed = false) }
        if (dark == null) reader.keptStyle()?.let { kept -> dark = kept }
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
    _ui.update { it.copy(activity = activity) }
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
    return withContext(work) { runCatching { SeaMap.pins(o, s, activity) }.getOrDefault(emptyList()) }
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
        val towns =
          try {
            searchPlaces(query).take(TOWNS_SHOWN).map { hit ->
              val where = Words.placeWhere(hit.region, hit.country).ifEmpty { null }
              val detail =
                if (hit.skiAreaId != null) listOfNotNull(where, Words.skiRange(hit.footM, hit.topM)).joinToString(" · ").ifEmpty { null }
                else where
              Hit(hit.name, detail, hit.lat, hit.lon, spot = false, skiAreaId = hit.skiAreaId)
            }
          } catch (err: CancellationException) {
            throw err
          } catch (err: Exception) {
            emptyList()
          }
        _search.value = Search(query, spots + towns, busy = false, done = true)
      }
  }

  private fun fold(s: String): String = Normalizer.normalize(s, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

  companion object {
    /** The verdicts and the figures of the hour, read again when the map opens later than this. */
    const val FRESH_MS = 10 * 60_000L
    /** The verdicts kept on the phone are shown at the opening when younger than this: they are those of the hours to come. */
    const val PINS_KEPT_MS = 3 * 3_600_000L
    /** The key of the background chosen, in the app's settings. */
    const val BACKGROUND_KEY = "map_background"
    private const val KEPT = 8
    private const val SPOTS_SHOWN = 4
    private const val TOWNS_SHOWN = 6
    private val MARKS = Regex("\\p{M}+")
  }
}

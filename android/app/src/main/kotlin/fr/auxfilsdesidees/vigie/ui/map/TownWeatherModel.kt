package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.Moment
import fr.auxfilsdesidees.vigie.data.PlaceMark
import fr.auxfilsdesidees.vigie.data.PlaceMarks
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.SnowMark
import fr.auxfilsdesidees.vigie.data.TideExtreme
import fr.auxfilsdesidees.vigie.data.Town
import fr.auxfilsdesidees.vigie.data.TownCell
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A town, beach or ski area in view, the most important first. [id] is its stable identifier across map moves. */
data class TownInView(
  val id: String,
  val name: String,
  val lat: Double,
  val lon: Double,
  val order: Double,
  val kind: TownKind = TownKind.Town,
  val placeId: String? = null,
) {
  val cell: TownCell get() = TownWeather.cellOf(lat, lon)
}

/** A pill to draw: a town and what it shows at the moment chosen; the tide of a beach or the snow of a ski area ([mark]), null for a town. */
data class TownPill(val town: TownInView, val reading: TownReading, val mark: PlaceMark? = null)

/**
 * The « Météo des villes » layer of the sea map, as the site's home map (`townLayer.svelte.ts`): a pill for each town the base
 * map names in view ([TownPicker]), with the weather of the town's cell read through the site's `/data/towns.json`, at the
 * moment chosen in the map's menu. On until it is turned off there, the choice kept on the phone ([kept]).
 * A cell is asked again after a quarter of an hour, one not read after a minute; the towns of a view are asked in one request.
 * The tides of the beaches and the snow of the ski areas come from one answer each, asked once one of them is in view and again
 * after three hours ([PlaceMarks]).
 */
class TownWeatherModel(
  private val scope: CoroutineScope,
  private val reader: SeaMapReader,
  private val clock: () -> Long = System::currentTimeMillis,
  private val kept: KeyValue? = null,
) {
  /** The weather of a cell (null: the site could not read it), and when it was read. */
  data class Read(val town: Town?, val at: Long)

  data class State(
    val on: Boolean = true,
    val zoom: Double = 0.0,
    val towns: List<TownInView> = emptyList(),
    /** The moment shown: an index in [choices]. */
    val moment: Int = 0,
    val cells: Map<TownCell, Read> = emptyMap(),
    /** The site's share of the day is used up: some towns have no pill. */
    val paused: Boolean = false,
    val failed: Boolean = false,
    /** The turns of the sea at each beach and the snow of each ski area, by the id of its pill; empty until they are read. */
    val tides: Map<String, List<TideExtreme>> = emptyMap(),
    val snow: Map<String, SnowMark> = emptyMap(),
    /** The day of the snow model, « 2026-12-16 ». */
    val snowDay: String? = null,
    /** Their credits, by the kind of the places. */
    val markCredits: Map<TownKind, String> = emptyMap(),
    /** The current minute, so that « Maintenant » moves on with the map open (epoch seconds). */
    val nowS: Long = 0,
  ) {
    /** Whether the map is close enough for towns. */
    val near: Boolean
      get() = zoom >= TownWeather.MIN_ZOOM

    val choices: List<Moment>
      get() = TownWeather.moments(nowS)

    fun weatherOf(t: TownInView): Town? = cells[t.cell]?.town

    /** What the map draws, the most important first: null while the layer is off, none far out or before a town is read. */
    val pills: List<TownPill>?
      get() {
        if (!on) return null
        if (!near) return emptyList()
        val m = choices.getOrElse(moment) { choices.first() }
        return towns.mapNotNull { t ->
          val weather = weatherOf(t) ?: return@mapNotNull null
          TownWeather.readAt(weather, m, nowS)?.let { TownPill(t, it, markOf(t, m, weather.utcOffsetS)) }
        }
      }

    /** The snow of a ski area by the id of its pill; null when it is not known, or when its model is too old to be drawn. */
    fun snowOf(id: String): SnowMark? = snow[id]?.takeIf { PlaceMarks.snowIsRecent(snowDay, nowS) }

    /** The sea at a beach at the moment [m], none for a whole day; the snow of the last model at a ski area. */
    private fun markOf(t: TownInView, m: Moment, offsetS: Long?): PlaceMark? =
      when (t.kind) {
        TownKind.Town -> null
        TownKind.SkiArea -> PlaceMark(snow = snowOf(t.id))
        TownKind.Beach -> {
          val at = if (m == Moment.Now) nowS else TownWeather.momentTime(m, nowS, offsetS)
          PlaceMark(tide = at?.let { PlaceMarks.tideMark(tides[t.id], it) })
        }
      }
  }

  private val _state = MutableStateFlow(State(on = kept?.read(KEY) != OFF, nowS = clock() / 1000))
  val state: StateFlow<State> = _state.asStateFlow()

  private val _extraPlaces = MutableStateFlow<List<TownPlace>>(emptyList())
  /** Beaches and ski areas (ADR 0095 of the API), each read once from the site's short list ([SeaMapReader.townPlaces]). */
  val extraPlaces: StateFlow<List<TownPlace>> = _extraPlaces.asStateFlow()
  private val extraRead = HashSet<TownKind>()
  private var extraReading = false

  private val loading = HashSet<TownCell>()

  init {
    // The towns of the last openings kept on the phone, younger than [KEPT_MS]: their pills show at once, and their
    // cells are asked again as any other read of that age.
    scope.launch {
      val now = clock()
      val kept = LinkedHashMap<TownCell, Read>()
      for ((answer, at) in runCatching { reader.keptTowns() }.getOrDefault(emptyList())) {
        if (now - at !in 0..KEPT_MS) continue
        for ((cell, town) in answer.towns) if (town != null && cell !in kept) kept[cell] = Read(town, at)
      }
      if (kept.isEmpty()) return@launch
      _state.update { s -> s.copy(cells = kept + s.cells) }
      sync()
    }
  }

  /**
   * Reads the ski areas and the beaches, each once; the towns alone meanwhile. A list that could not be read is asked
   * again the next time the map is shown, the other stays.
   */
  fun loadExtraPlaces() {
    if (extraReading) return
    val missing = EXTRA_KINDS.filter { it !in extraRead }
    if (missing.isEmpty()) return
    extraReading = true
    scope.launch {
      try {
        for (kind in missing) {
          val list = reader.townPlaces(kind) ?: continue
          extraRead += kind
          if (list.isNotEmpty()) _extraPlaces.update { it + list }
        }
      } finally {
        extraReading = false
      }
    }
  }

  fun show(on: Boolean) {
    kept?.write(KEY, if (on) ON else OFF)
    _state.update { it.copy(on = on) }
    sync()
  }

  fun move(zoom: Double) {
    _state.update { it.copy(zoom = zoom) }
  }

  /** The towns the map names in view ([TownPicker.inView]), after each move once the tiles are there. */
  fun towns(list: List<TownInView>) {
    if (list == _state.value.towns) return
    _state.update { it.copy(towns = list) }
    sync()
  }

  /** The moment at [index] of the bar. */
  fun choose(index: Int) {
    _state.update { it.copy(moment = index.coerceIn(0, it.choices.lastIndex)) }
  }

  /** Asks the cells of the towns in view that are missing or old. Called after each change, and every minute while the map is shown. */
  fun sync() {
    val now = clock()
    _state.update { it.copy(nowS = now / 1000) }
    val s = _state.value
    if (!s.on || !s.near) return
    EXTRA_KINDS.filter { kind -> s.towns.any { it.kind == kind } }.forEach { loadMarks(it, now) }
    val due = LinkedHashSet<TownCell>()
    for (t in s.towns) {
      val cell = t.cell
      if (cell in due || cell in loading) continue
      val known = s.cells[cell]
      if (known != null && now - known.at < (if (known.town != null) TownWeather.REFRESH_MS else TownWeather.RETRY_MS)) continue
      due += cell
    }
    due.toList().chunked(TownWeather.PER_REQUEST).forEach(::load)
  }

  /** When the marks of each kind are asked again. */
  private val marksDue = HashMap<TownKind, Long>()

  /** The tides of the beaches or the snow of the ski areas: kept as they were when they cannot be read, asked again 5 minutes later. */
  private fun loadMarks(kind: TownKind, now: Long) {
    if (now < (marksDue[kind] ?: Long.MIN_VALUE)) return
    marksDue[kind] = now + MARKS_RETRY_MS
    scope.launch {
      if (kind == TownKind.Beach) {
        val read = reader.beachTides() ?: return@launch
        _state.update { it.copy(tides = read.of, markCredits = it.markCredits + listOfNotNull(read.attribution?.let { c -> kind to c })) }
      } else {
        val read = reader.skiSnow() ?: return@launch
        _state.update { it.copy(snow = read.of, snowDay = read.day, markCredits = it.markCredits + listOfNotNull(read.attribution?.let { c -> kind to c })) }
      }
      marksDue[kind] = now + MARKS_REFRESH_MS
    }
  }

  private fun load(cells: List<TownCell>) {
    loading += cells
    scope.launch {
      try {
        val answer = reader.towns(cells)
        val at = clock()
        val read = answer.towns.associate { (cell, town) -> cell to Read(town, at) }
        // A cell the answer leaves out counts as not read: asked again in a minute, not at each sync.
        val missing = cells.filter { it !in read }.associateWith { Read(null, at) }
        _state.update { s -> s.copy(cells = s.cells + missing + read, paused = answer.paused, failed = false) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        // Asked again after a minute; what was read before stays drawn.
        val now = clock()
        _state.update { s ->
          s.copy(
            cells = s.cells + cells.map { c -> c to (s.cells[c]?.town?.let { Read(it, now - TownWeather.REFRESH_MS + TownWeather.RETRY_MS) } ?: Read(null, now)) },
            failed = true,
          )
        }
      } finally {
        loading -= cells.toSet()
      }
    }
  }

  companion object {
    const val KEY = "map_towns"
    /** The kinds of places drawn among the towns, the shorter list first (the ski areas show from a farther zoom). */
    private val EXTRA_KINDS = listOf(TownKind.SkiArea, TownKind.Beach)
    /** The towns' weather kept on the phone is shown when younger than this: each pill reads its own hour in it. */
    const val KEPT_MS = 12 * 3_600_000L
    /** The API makes the tides for six hours and the snow once a day. */
    private const val MARKS_REFRESH_MS = 3 * 3_600_000L
    private const val MARKS_RETRY_MS = 300_000L
    private const val ON = "on"
    private const val OFF = "off"
  }
}

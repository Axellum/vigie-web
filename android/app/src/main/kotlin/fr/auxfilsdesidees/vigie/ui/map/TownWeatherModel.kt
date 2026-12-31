package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.FollowedPlace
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
import fr.auxfilsdesidees.vigie.data.TownNowRow
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * A town, beach or ski area in view, the most important first. [id] is its stable identifier across map moves. A followed place among
 * them ([KeptPills]) has its key ([kept]), the beach or the ski area it stands for ([of], whose tide or snow it has) and the point of
 * the town of its name, which the base map stops writing ([hides]). [starred]: a ski area followed itself, whose own pill has the star.
 */
data class TownInView(
  val id: String,
  val name: String,
  val lat: Double,
  val lon: Double,
  val order: Double,
  val kind: TownKind = TownKind.Town,
  val placeId: String? = null,
  val kept: String? = null,
  val of: String? = null,
  val hides: Pair<Double, Double>? = null,
  val city: Boolean = false,
  val starred: Boolean = false,
) {
  /** Whether its pill has a star at its corner. */
  val star: Boolean
    get() = kept != null || starred

  val cell: TownCell = TownWeather.cellOf(lat, lon)
}

/** A pill to draw: a town and what it shows at the moment chosen, its name alone until its weather is read ([reading] null); the tide of a beach or the snow of a ski area ([mark]), null for a town. */
data class TownPill(val town: TownInView, val reading: TownReading?, val mark: PlaceMark? = null)

/**
 * The « Météo des villes » layer of the sea map, as the site's home map (`townLayer.svelte.ts`): a pill for each town of the base
 * map in view ([TownPool]), its name first, then its weather at the moment chosen in the map's menu. On until it is turned off
 * there, the choice kept on the phone ([kept]).
 * « Now » is read from the summary of every town the site keeps ready, asked once and again after five minutes, so that a map that
 * moves asks for nothing; the cells it does not hold, and the other moments, through the site's `/data/towns.json`: a cell is asked
 * again after a quarter of an hour, one not read after a minute; the towns of a view are asked in one request.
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
    /** « Now » in every cell of the site's summary; empty until it is read, or when the site has none to give. */
    val summary: Map<TownCell, TownNowRow> = emptyMap(),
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

    /** The row of a cell in the summary, while it is not too old to be drawn. */
    fun rowOf(cell: TownCell): TownNowRow? = summary[cell]?.takeIf { nowS - it.timeUtc <= TownWeather.SUMMARY_MAX_S }

    private val chosen: Moment
      get() = choices.let { it.getOrElse(moment) { _ -> it.first() } }

    /** What a town shows at the moment chosen, « now » from the summary when it holds the town, under the sun of this minute; null until it is read. */
    fun readingOf(t: TownInView, m: Moment = chosen): TownReading? =
      (if (m == Moment.Now) rowOf(t.cell)?.under(HomeBoard.sunUp(t.lat, t.lon, nowS)) else null) ?: weatherOf(t)?.let { TownWeather.readAt(it, m, nowS) }

    /** What the map draws, the first to come in first: null while the layer is off, none far out. */
    val pills: List<TownPill>?
      get() {
        if (!on) return null
        if (!near) return emptyList()
        val m = chosen
        return towns.map { t ->
          val reading = readingOf(t, m)
          TownPill(t, reading, if (reading == null) null else markOf(t, m, weatherOf(t)?.utcOffsetS))
        }
      }

    /** The snow of a ski area by the id of its pill; null when it is not known, or when its model is too old to be drawn. */
    fun snowOf(id: String): SnowMark? = snow[id]?.takeIf { PlaceMarks.snowIsRecent(snowDay, nowS) }

    /** The sea at a beach at the moment [m], none for a whole day; the snow of the last model at a ski area. */
    private fun markOf(t: TownInView, m: Moment, offsetS: Long?): PlaceMark? =
      when (t.kind) {
        TownKind.Town -> null
        TownKind.SkiArea -> PlaceMark(snow = snowOf(t.of ?: t.id))
        TownKind.Beach -> {
          val at = if (m == Moment.Now) nowS else TownWeather.momentTime(m, nowS, offsetS)
          PlaceMark(tide = at?.let { PlaceMarks.tideMark(tides[t.of ?: t.id], it) })
        }
      }
  }

  private val _state = MutableStateFlow(State(on = kept?.read(KEY) != OFF, nowS = clock() / 1000))
  val state: StateFlow<State> = _state.asStateFlow()

  private val _extraPlaces = MutableStateFlow<List<TownPlace>>(emptyList())
  /** Beaches and ski areas (ADR 0095 of the API), each read once from the site's short list ([SeaMapReader.townPlaces]). */
  val extraPlaces: StateFlow<List<TownPlace>> = _extraPlaces.asStateFlow()
  /** The followed places the map marks, each a pill of its own ([KeptPills]); none while the tides are drawn alone. */
  val followed = MutableStateFlow<List<FollowedPlace>>(emptyList())
  /** The ski areas followed, by their id, while the map shows those: their own pills have the star. */
  val slopes = MutableStateFlow<Set<String>>(emptySet())
  /** The pills of the beaches of the sea, which the towns leave their room ([TownPool.rank]). */
  internal val sea = MutableStateFlow<List<SpotPill>>(emptyList())
  private val extraRead = HashSet<TownKind>()
  private var extraReading = false

  private val loading = HashSet<TownCell>()
  /** The towns whose weather is asked for: those on the screen where the map last rested, without those drawn around it. */
  private var seen: List<TownInView> = emptyList()
  private var summaryAsked: Long? = null
  private var summaryReading = false
  private var viewKept = false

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
    val near = _state.value.near
    _state.update { it.copy(zoom = zoom) }
    // The summary is on its way before the towns are known.
    if (!near && _state.value.near) sync()
  }

  /** The pills of the view ([TownPool.view]): [list] drawn, [onScreen] on the screen. Their weather is asked for once the map is [still], drawn with every tile. */
  fun towns(list: List<TownInView>, onScreen: List<TownInView> = list, still: Boolean = true) {
    if (list != _state.value.towns) _state.update { it.copy(towns = list) }
    if (!still || onScreen == seen) return
    seen = onScreen
    sync()
  }

  /** The moment at [index] of the bar. */
  fun choose(index: Int) {
    _state.update { it.copy(moment = index.coerceIn(0, it.choices.lastIndex)) }
    sync()
  }

  /** Asks the cells of the towns in view that are missing or old. Called after each change, and every minute while the map is shown. */
  fun sync() {
    val now = clock()
    _state.update { it.copy(nowS = now / 1000) }
    val s = _state.value
    if (!s.on || !s.near) return
    EXTRA_KINDS.filter { kind -> s.towns.any { it.kind == kind } }.forEach { loadMarks(it, now) }
    val atNow = s.moment == 0
    if (atNow) {
      if (!summaryReading && now - (summaryAsked ?: (now - TownWeather.SUMMARY_REFRESH_MS)) >= TownWeather.SUMMARY_REFRESH_MS) loadSummary(now)
      // It is waited for when what is held of it is too old, or nothing: it has most of the towns in view, which are then not asked one by one.
      if (summaryReading && seen.none { s.rowOf(it.cell) != null }) return
    }
    due(s, now) { atNow && s.rowOf(it) != null }.chunked(TownWeather.PER_REQUEST).forEach(::load)
  }

  /** The cells of the towns on the screen that are missing or old, without those [held] elsewhere. */
  private fun due(s: State, now: Long, held: (TownCell) -> Boolean): List<TownCell> =
    seen.map { it.cell }.distinct().filter { cell ->
      val known = s.cells[cell]
      cell !in loading && !held(cell) && (known == null || now - known.at >= (if (known.town != null) TownWeather.REFRESH_MS else TownWeather.RETRY_MS))
    }

  /** The summary of the towns: dropped when the site says it has none to give (the cells are then asked for), kept as it was when it cannot be read. */
  private fun loadSummary(now: Long) {
    summaryReading = true
    summaryAsked = now
    scope.launch {
      try {
        val rows = reader.townsNow()
        _state.update { it.copy(summary = rows, failed = it.failed && rows.isEmpty()) }
        if (rows.isNotEmpty() && !viewKept) scope.launch { keepView() }
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // Asked again in five minutes; its rows are drawn until they are too old.
      } finally {
        summaryReading = false
      }
      sync()
    }
  }

  /**
   * The forecast of the view at hand, read once an opening, a little after the summary: the phone keeps it, and draws it at the next
   * opening before anything is read, or without network ([SeaMapReader.keptTowns]).
   */
  private suspend fun keepView() {
    delay(KEEP_AFTER_MS)
    val s = _state.value
    if (viewKept || !s.on || !s.near || seen.isEmpty()) return
    viewKept = true
    due(s, clock()) { false }.take(TownWeather.PER_REQUEST).takeIf { it.isNotEmpty() }?.let { load(it, needed = false) }
  }

  /** The turns of the sea for the pins of the spots, whose way of the tide follows them: read with the towns off too, and far out. */
  fun readTides() = loadMarks(TownKind.Beach, clock())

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

  /** Reads [cells]; a failure, or a share of the day used up, is said when they are [needed] for what is drawn. */
  private fun load(cells: List<TownCell>, needed: Boolean = true) {
    loading += cells
    scope.launch {
      try {
        val answer = reader.towns(cells)
        val at = clock()
        val read = answer.towns.associate { (cell, town) -> cell to Read(town, at) }
        // A cell the answer leaves out counts as not read: asked again in a minute, not at each sync.
        val missing = cells.filter { it !in read }.associateWith { Read(null, at) }
        _state.update { s -> s.copy(cells = s.cells + missing + read, paused = if (needed) answer.paused else s.paused, failed = false) }
      } catch (err: CancellationException) {
        throw err
      } catch (err: Exception) {
        // Asked again after a minute; what was read before stays drawn.
        val now = clock()
        _state.update { s ->
          s.copy(
            cells = s.cells + cells.map { c -> c to (s.cells[c]?.town?.let { Read(it, now - TownWeather.REFRESH_MS + TownWeather.RETRY_MS) } ?: Read(null, now)) },
            failed = s.failed || needed,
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
    private const val KEEP_AFTER_MS = 5_000L
    private const val ON = "on"
    private const val OFF = "off"
  }
}

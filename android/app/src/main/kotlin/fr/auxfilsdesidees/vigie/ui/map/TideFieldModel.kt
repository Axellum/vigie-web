package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.PortTide
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TidePort
import fr.auxfilsdesidees.vigie.data.TidePorts
import fr.auxfilsdesidees.vigie.data.TidePortsData
import fr.auxfilsdesidees.vigie.data.TideView
import java.util.LinkedHashMap
import java.util.TimeZone
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The map of the tides as the screen sees it (vigie-api ADR 0104 and 0105; the site's `src/lib/tideFieldLayer.svelte.ts`): the view
 * chosen, the instant, and what it reads: `/data/tide-field.json` once an hour, `/data/tide-field/grid.bin?bbox=…&v=…` per box of
 * 10 degrees (within the latitudes the grid covers; [MAX_CACHED_GRIDS] kept), and `/data/tide-ports.json` near the ports of
 * France. Moving the time or changing the view asks nothing more. [TidePainter] draws it.
 */
class TideFieldModel(
  private val scope: CoroutineScope,
  private val reader: SeaMapReader,
  private val clock: () -> Long = System::currentTimeMillis,
  private val kept: KeyValue? = null,
  private val work: CoroutineContext = Dispatchers.Default,
  private val zone: () -> TimeZone = TimeZone::getDefault,
) {
  data class State(
    val on: Boolean = false,
    val view: TideView = TideView.Now,
    val meta: TideFieldMeta? = null,
    /** The grid of the view; the last one stays while the next is on its way ([ready] is false then). */
    val grid: TideFieldGrid? = null,
    val ready: Boolean = false,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** True when the server answered 404 (no map of the tides on this one). */
    val unavailable: Boolean = false,
    /** The hour chosen (epoch seconds); null: now. */
    val chosen: Long? = null,
    /** The midnight the bar of time starts from, for a day chosen past its two days from now; null: from now. */
    val from: Long? = null,
    /** The phone's clock, a minute old at most. */
    val nowS: Long = 0L,
    val playing: Boolean = false,
    /** Whether the other layers were asked back over the tides. */
    val restored: Boolean = false,
    /** The ports in view: their hours, the coefficients and the gauges are said for these coasts only. */
    val near: List<TidePort> = emptyList(),
    /** What of the world the map shows. */
    val seen: GeoBox? = null,
    /** Whether that had no sea, when its grid was last read: said until the grid of the next place is, so that nothing blinks on the way. */
    val land: Boolean = false,
    val ports: TidePortsData? = null,
    val portsFailed: Boolean = false,
  ) {
    /** The instant shown. */
    val t: Long
      get() = chosen ?: nowS

    /**
     * Whether the sea in view may have no colour, as its grid could not be read: the last one is kept, but it is of elsewhere,
     * unless it is the world's.
     */
    val lost: Boolean
      get() = failed && !ready && grid?.let { it.east - it.west < 350 } == true

    /** Whether there is no sea to colour on the part of the map shown: in the mountains, the tides have nothing to say. */
    val inland: Boolean
      get() = on && land

    /**
     * Whether the other layers of the map step back: the colours and the lines of the tides are read on an empty sea. Not before there
     * are some: in the mountains the others would leave, and come back at once. Nor where they could not be read.
     */
    val alone: Boolean
      get() = on && !restored && !inland && grid != null && !lost

    /** Inland, the coast the tides are to be seen at, latitude and longitude; null: none to go to. */
    val coast: Pair<Double, Double>? by lazy {
      if (!inland || grid == null || seen == null) null else TideField.coast(grid, (seen.south + seen.north) / 2, (seen.west + seen.east) / 2)
    }

    /** The tides of the ports, near them only. */
    val portsNear: TidePortsData?
      get() = ports?.takeIf { on && near.isNotEmpty() }

    /** The tides of the ports in view. */
    val inView: List<PortTide>
      get() = portsNear?.ports?.filter { p -> near.any { it.id == p.id } }.orEmpty()

    /** The last instant the map reaches: the constants hold for a week, the ports' list for a little less. */
    val last: Long
      get() = meta?.let { it.referenceUtc + min(REACH_S, it.validWindowDays * DAY_S) } ?: nowS

    /**
     * The instants the bar of time stops at: now, then the whole hours over two days; or those of the two
     * days from the one chosen ([from]), as far as the map reaches.
     */
    val stops: List<Long> by lazy {
      if (from != null) (0..WINDOW_H).map { from + it * HOUR_S }.filter { it <= last }
      else {
        val first = Math.floorDiv(nowS, HOUR_S) * HOUR_S + HOUR_S
        listOf(nowS) + (0 until WINDOW_H).map { first + it * HOUR_S }.filter { it <= last }
      }
    }

    /** Every instant a day of the page can go to: now, then the whole hours as far as the map reaches. */
    val hours: List<Long> by lazy {
      val first = Math.floorDiv(nowS, HOUR_S) * HOUR_S + HOUR_S
      listOf(nowS) + (first..last step HOUR_S)
    }

    /** Where the instant shown is among [stops]. */
    val stop: Int
      get() = if (chosen == null && from == null) 0 else stops.indices.minByOrNull { abs(stops[it] - t) } ?: 0
  }

  /** Whether the others were asked to stay over the tides ([restoreOthers]): kept on the phone, until they are held back again. */
  private var othersKept = kept?.read(TideField.OTHERS_KEY) == ON

  private val _state =
    MutableStateFlow(
      State(
        on = kept?.read(TideField.ON_KEY) == ON,
        view = TideView.of(kept?.read(TideField.VIEW_KEY)),
        nowS = clock() / 1000,
        restored = othersKept,
      )
    )
  val state: StateFlow<State> = _state.asStateFlow()

  /** The last view of the map, cut again into a box when the metadata (and its latitudes) arrive. */
  private var lastView: GeoBox? = null
  private var box: String? = null
  private var metaAt = 0L
  private var metaLoading = false
  private var metaFailed = false
  private var portsAt = Long.MIN_VALUE / 2
  private var portsLoading = false
  private val inFlight = HashSet<String>()
  private val failedBoxes = HashMap<String, Long>()
  private var playJob: Job? = null

  private val grids =
    object : LinkedHashMap<String, TideFieldGrid>(8, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TideFieldGrid>?): Boolean = size > MAX_CACHED_GRIDS
    }

  /** How many decoded grids are kept. */
  internal fun cachedCount(): Int = grids.size

  /** Whether the grid of [key] (`"$version:$bbox"`) is kept. */
  internal fun hasCached(key: String): Boolean = grids.containsKey(key)

  fun show(on: Boolean) {
    kept?.write(TideField.ON_KEY, if (on) ON else OFF)
    if (on == _state.value.on) return
    pause()
    // The hour chosen, and the others shown for now, last as long as the tides stay on; the others asked back stay so.
    // Nor does the grid read last, unless it is that of the place shown now.
    val known = _state.value.meta?.let { grids["${it.version}:$box"] }
    _state.update {
      val fresh =
        it.copy(on = on, restored = othersKept, chosen = null, from = null, nowS = clock() / 1000, grid = null, ready = false, failed = false, land = false)
      if (known != null) fresh.read(known) else fresh
    }
    if (on) sync()
  }

  fun setView(view: TideView) {
    if (view == _state.value.view) return
    kept?.write(TideField.VIEW_KEY, view.id)
    _state.update { it.copy(view = view) }
  }

  /** The other layers shown again over the tides, or held back again: kept on the phone, for the next tides and the next visits. */
  fun restoreOthers(restored: Boolean) {
    if (!_state.value.on) return
    othersKept = restored
    kept?.write(TideField.OTHERS_KEY, if (restored) ON else OFF)
    _state.update { it.copy(restored = restored) }
  }

  /**
   * A layer of the map was turned on: all of them are back over the tides, for good, or for these only over a [trip] or before there are
   * tides to see, where none was held back. Inland, nothing changes for the coast.
   */
  fun layerTurnedOn(trip: Boolean) {
    val s = _state.value
    if (trip || s.grid == null || s.lost) showOthersForNow() else if (!s.inland) restoreOthers(true)
  }

  /** The other layers shown again for these tides only, the choice of [restoreOthers] unchanged; inland they never left. */
  fun showOthersForNow() {
    _state.update { if (it.on && !it.inland) it.copy(restored = true) else it }
  }

  // ------------------------------------------------------------------------------------------------------------------ the time

  /** The instant of the bar at [index] ([State.stops]). */
  fun chooseStop(index: Int) {
    pause()
    goTo(index)
  }

  private fun goTo(index: Int) {
    _state.update { s ->
      val i = index.coerceIn(0, s.stops.lastIndex)
      s.copy(chosen = if (i == 0 && s.from == null) null else s.stops[i])
    }
  }

  /** An instant the map reaches, of a day chosen in the page: past the two days from now, the bar starts at that day. */
  fun chooseInstant(t: Long) {
    pause()
    _state.update { s ->
      val fromNow = s.copy(chosen = null, from = null)
      if (t <= s.nowS) fromNow
      else if (t <= fromNow.stops.last()) fromNow.copy(chosen = t)
      else s.copy(chosen = t, from = TidePorts.midnight(t, 0, zone()))
    }
  }

  /** Back to now. */
  fun chooseNow() {
    pause()
    _state.update { it.copy(chosen = null, from = null, nowS = clock() / 1000) }
  }

  /** The hours one after the other to the end of the bar; from its start when it is at its end. */
  fun togglePlay() {
    if (_state.value.playing) return pause()
    val s = _state.value
    if (!s.on || s.stops.size < 2) return
    if (s.stop == s.stops.lastIndex) goTo(0)
    _state.update { it.copy(playing = true) }
    playJob?.cancel()
    playJob =
      scope.launch {
        while (true) {
          val now = _state.value
          if (now.stop >= now.stops.lastIndex) break
          goTo(now.stop + 1)
          delay(HOUR_MS)
        }
        _state.update { it.copy(playing = false) }
      }
  }

  fun pause() {
    playJob?.cancel()
    playJob = null
    if (_state.value.playing) _state.update { it.copy(playing = false) }
  }

  // ------------------------------------------------------------------------------------------------------------------ the reads

  /** Where the map looks, after each move. */
  fun move(view: GeoBox?) {
    lastView = view
    box = snap(view, _state.value.meta)
    _state.update { it.copy(near = TidePorts.inView(view), seen = view) }
    sync()
  }

  /** Every minute too: « now » moves on, and what is too old, or failed, is asked again. */
  fun sync() {
    val now = clock()
    _state.update { s ->
      val nowS = now / 1000
      // The hour chosen has come: it is now.
      val passed = s.chosen != null && !s.playing && s.chosen <= nowS
      s.copy(nowS = nowS, chosen = if (passed) null else s.chosen, from = if (passed) null else s.from)
    }
    val s = _state.value
    if (!s.on) return
    val wait = if (metaFailed || s.unavailable) TideField.RETRY_MS else TideField.META_REFRESH_MS
    if (!metaLoading && (s.meta == null || now - metaAt > wait)) loadMeta()
    else if (s.meta != null) box?.let { ensureGrid(s.meta.version, it) }
    // The API missed some: the site asks it again a minute later, and so does the phone.
    val missing = s.ports != null && s.ports.ports.size < TidePorts.ALL.size
    val portsWait = if (s.portsFailed || missing) TideField.RETRY_MS else PORTS_REFRESH_MS
    if (s.near.isNotEmpty() && !portsLoading && now - portsAt > portsWait) loadPorts()
  }

  private fun loadMeta() {
    metaLoading = true
    metaAt = clock()
    metaFailed = false
    _state.update { it.copy(loading = it.meta == null, failed = it.failed && it.meta != null, unavailable = false) }
    scope.launch {
      try {
        val meta = reader.tideFieldMeta()
        if (meta == null) {
          _state.update { it.copy(meta = null, grid = null, ready = false, loading = false, failed = false, unavailable = true, land = false) }
          return@launch
        }
        if (_state.value.meta?.version != meta.version) {
          grids.clear()
          failedBoxes.clear()
        }
        _state.update { it.copy(meta = meta, loading = false) }
        // The answer says how far north and south it goes (-80 to 80 with FES2022b): the box is cut again.
        val cut = snap(lastView, meta)
        box = cut
        if (_state.value.on) ensureGrid(meta.version, cut)
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        metaFailed = true
        // The last ones hold for days: the picture stays, and goes on with the clock.
        val last = _state.value.meta
        _state.update { it.copy(loading = false, failed = it.failed || last == null) }
        if (last != null && _state.value.on) box?.let { ensureGrid(last.version, it) }
      } finally {
        metaLoading = false
      }
    }
  }

  /** [view] cut into a box within the latitudes of the grid [meta] describes; the default ones until it is known. */
  private fun snap(view: GeoBox?, meta: TideFieldMeta?): String =
    if (meta != null) TideField.snapBox(view, meta.latBounds) else TideField.snapBox(view)

  /** The grid of the view is there: what it shows has sea, or not. */
  private fun State.read(grid: TideFieldGrid) =
    copy(grid = grid, ready = true, loading = false, failed = false, land = !TideField.seaIn(grid, seen))

  private fun ensureGrid(version: String, bbox: String) {
    val key = "$version:$bbox"
    val known = grids[key]
    if (known != null) {
      _state.update { it.read(known) }
      return
    }
    _state.update { it.copy(ready = false) }
    if (key in inFlight) return
    if (clock() - (failedBoxes[key] ?: Long.MIN_VALUE / 2) < TideField.RETRY_MS) {
      _state.update { it.copy(loading = false, failed = true, land = false) }
      return
    }
    inFlight += key
    _state.update { it.copy(loading = true) }
    scope.launch {
      try {
        val raw = reader.tideFieldGrid(bbox, version) ?: throw IllegalStateException("no grid for this box")
        val parsed = withContext(work) { TideField.parseVtid(raw, version) }
        grids[key] = parsed
        failedBoxes.remove(key)
        // The map may have moved meanwhile, or another version come.
        val wanted = box == bbox && _state.value.meta?.version == version
        _state.update { if (wanted) it.read(parsed) else it }
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        failedBoxes[key] = clock()
        // Nothing is known of the place then: not even that it has no sea.
        if (box == bbox) _state.update { it.copy(loading = false, failed = true, land = false) }
      } finally {
        inFlight -= key
      }
    }
  }

  private fun loadPorts() {
    portsLoading = true
    portsAt = clock()
    scope.launch {
      try {
        val ports = reader.tidePorts()
        _state.update { it.copy(ports = ports, portsFailed = false) }
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        // The last ones stay: the hours of a tide do not change.
        _state.update { it.copy(portsFailed = true) }
      } finally {
        portsLoading = false
      }
    }
  }

  companion object {
    const val MAX_CACHED_GRIDS = 6

    /** An hour of the tide while it plays; the picture takes as long to run from one to the next ([TidePainter]). */
    const val HOUR_MS = 700L
    private const val PORTS_REFRESH_MS = 600_000L
    private const val HOUR_S = 3600L
    private const val DAY_S = 86_400L

    /** How far the instants of the map go. */
    private const val REACH_S = 6 * DAY_S

    /** How many hours the bar of time holds. */
    private const val WINDOW_H = 48
    private const val ON = "on"
    private const val OFF = "off"
  }
}

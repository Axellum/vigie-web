package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.Bitmap
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.KeyValue
import fr.auxfilsdesidees.vigie.data.SeaMapReader
import fr.auxfilsdesidees.vigie.data.TideField
import fr.auxfilsdesidees.vigie.data.TideFieldGrid
import fr.auxfilsdesidees.vigie.data.TideFieldMeta
import fr.auxfilsdesidees.vigie.data.TideFieldStyle
import java.util.LinkedHashMap
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Reactive controller for the open-ocean tide field layers (`vigie-api` ADR 0104, `vigie-web#459`).
 * The boxes are snapped within the latitudes the grid covers (`latBounds` of its metadata), as on the site.
 * Loads `/data/tide-field.json` once per hour and `/data/tide-field/grid.bin?bbox=...&v=...` per 10°-snapped box,
 * keeping an LRU cache of [MAX_CACHED_GRIDS] decoded slices. All harmonic evaluation, vector extraction and bitmap
 * rendering execute off the main thread on [work].
 */
class TideFieldModel(
  private val scope: CoroutineScope,
  private val reader: SeaMapReader,
  private val clock: () -> Long = System::currentTimeMillis,
  private val kept: KeyValue? = null,
  private val work: CoroutineContext = Dispatchers.Default,
  private val createBitmap: (argb: IntArray, width: Int, height: Int) -> Bitmap? = { argb, w, h ->
    Bitmap.createBitmap(argb, w, h, Bitmap.Config.ARGB_8888)
  },
) {
  data class State(
    val on: Boolean = false,
    val style: TideFieldStyle = TideFieldStyle.Shaded,
    val meta: TideFieldMeta? = null,
    val loading: Boolean = false,
    val failed: Boolean = false,
    /** True when the server returned 404 (open-ocean tide field disabled on this API). */
    val unavailable: Boolean = false,
    val bitmap: Bitmap? = null,
    val vectorsGeoJson: String = TideField.EMPTY_FC,
    val prismsGeoJson: String = TideField.EMPTY_FC,
    /** Raster placement bounds `[west, south, east, north]`. */
    val gridQuad: List<Double> = emptyList(),
    val timeUtc: Long = 0L,
    val timeOffsetHours: Int = 0,
    val isLight: Boolean = false,
  )

  private val _state =
    MutableStateFlow(
      State(
        on = kept?.read(TideField.ON_KEY) == ON,
        style = TideFieldStyle.of(kept?.read(TideField.STYLE_KEY)),
      )
    )
  val state: StateFlow<State> = _state.asStateFlow()

  private var box: String = TideField.WORLD_BOX
  /** The last view of the map, snapped again when the metadata (and its latitudes) arrive. */
  private var lastView: GeoBox? = null
  private var metaAt = 0L
  private var metaLoading = false
  private val inFlight = HashSet<String>()
  private val failedBoxes = HashMap<String, Long>()
  private var renderJob: Job? = null

  private val grids =
    object : LinkedHashMap<String, TideFieldGrid>(8, 0.75f, true) {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TideFieldGrid>?): Boolean =
        size > MAX_CACHED_GRIDS
    }

  /** Number of decoded grid slices currently retained in the LRU cache. */
  internal fun cachedCount(): Int = synchronized(grids) { grids.size }

  /** Whether [key] (`"$version:$bbox"`) is currently held in the LRU cache. */
  internal fun hasCached(key: String): Boolean = synchronized(grids) { grids.containsKey(key) }

  fun show(on: Boolean) {
    kept?.write(TideField.ON_KEY, if (on) ON else OFF)
    if (on == _state.value.on) {
      if (on) sync()
      return
    }
    _state.update {
      if (on) it.copy(on = true)
      else it.copy(on = false, loading = false, bitmap = null, vectorsGeoJson = TideField.EMPTY_FC, prismsGeoJson = TideField.EMPTY_FC, gridQuad = emptyList())
    }
    if (on) sync() else renderJob?.cancel()
  }

  fun setStyle(style: TideFieldStyle) {
    if (style == _state.value.style) return
    kept?.write(TideField.STYLE_KEY, style.id)
    _state.update { it.copy(style = style) }
    renderCurrent()
  }

  fun setTheme(isLight: Boolean) {
    if (isLight == _state.value.isLight) return
    _state.update { it.copy(isLight = isLight) }
    renderCurrent()
  }

  fun setTimeOffsetHours(hours: Int) {
    val clamped = hours.coerceIn(-6, 48)
    if (clamped == _state.value.timeOffsetHours) return
    _state.update { it.copy(timeOffsetHours = clamped) }
    renderCurrent()
  }

  /** Updates the visible map bounds, snapping to a 10° grid and fetching a slice only when needed. */
  fun move(view: GeoBox?) {
    lastView = view
    val snapped = snap(view, _state.value.meta)
    if (snapped == box) return
    box = snapped
    if (_state.value.on) sync()
  }

  /** Refreshes metadata if missing/stale (1 h TTL, 1 min retry on failure) and ensures the active grid slice is loaded. */
  fun sync() {
    val s = _state.value
    if (!s.on || metaLoading) return
    val now = clock()
    val wait = if (s.failed || s.unavailable) TideField.RETRY_MS else TideField.META_REFRESH_MS
    if (s.meta == null || now - metaAt > wait) {
      loadMeta()
    } else {
      ensureGrid(s.meta.version, box)
    }
  }

  private fun loadMeta() {
    metaLoading = true
    metaAt = clock()
    _state.update { it.copy(loading = true, failed = false, unavailable = false) }
    scope.launch {
      try {
        val meta = reader.tideFieldMeta()
        if (meta == null) {
          _state.update {
            it.copy(
              meta = null,
              loading = false,
              failed = false,
              unavailable = true,
              bitmap = null,
              vectorsGeoJson = TideField.EMPTY_FC,
              prismsGeoJson = TideField.EMPTY_FC,
              gridQuad = emptyList(),
            )
          }
          return@launch
        }
        val oldVersion = _state.value.meta?.version
        if (oldVersion != null && oldVersion != meta.version) {
          synchronized(grids) { grids.clear() }
          failedBoxes.clear()
        }
        _state.update { it.copy(meta = meta, loading = false, failed = false, unavailable = false) }
        box = snap(lastView, meta)
        if (_state.value.on) ensureGrid(meta.version, box)
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        _state.update { it.copy(loading = false, failed = it.meta == null) }
      } finally {
        metaLoading = false
      }
    }
  }

  /** [view] snapped within the latitudes of the grid [meta] describes; the default ones until it is known. */
  private fun snap(view: GeoBox?, meta: TideFieldMeta?): String =
    if (meta != null) TideField.snapBox(view, meta.latBounds) else TideField.snapBox(view)

  private fun ensureGrid(version: String, bbox: String) {
    val key = "$version:$bbox"
    val cached = synchronized(grids) { grids[key] }
    if (cached != null) {
      _state.update { it.copy(loading = false, failed = false) }
      renderCurrent()
      return
    }
    if (key in inFlight) return
    val now = clock()
    if (now - (failedBoxes[key] ?: Long.MIN_VALUE / 2) < TideField.RETRY_MS) return
    inFlight += key
    _state.update { it.copy(loading = true) }
    scope.launch {
      try {
        val raw = reader.tideFieldGrid(bbox, version)
        if (raw == null) {
          failedBoxes[key] = clock()
          _state.update { it.copy(loading = false, failed = true) }
          return@launch
        }
        val parsed = withContext(work) { TideField.parseVtid(raw, version) }
        synchronized(grids) { grids[key] = parsed }
        failedBoxes.remove(key)
        _state.update { it.copy(loading = false, failed = false) }
        if (_state.value.on && _state.value.meta?.version == version && box == bbox) {
          renderCurrent()
        }
      } catch (err: CancellationException) {
        throw err
      } catch (_: Exception) {
        failedBoxes[key] = clock()
        _state.update { it.copy(loading = false, failed = true) }
      } finally {
        inFlight -= key
      }
    }
  }

  private fun renderCurrent() {
    val s = _state.value
    val meta = s.meta
    if (!s.on || meta == null) return
    val key = "${meta.version}:$box"
    val grid = synchronized(grids) { grids[key] } ?: return
    val style = s.style
    val isLight = s.isLight
    val timeUtc = (clock() / 1000L) + s.timeOffsetHours * 3600L

    renderJob?.cancel()
    renderJob =
      scope.launch {
        try {
          val rendered =
            withContext(work) {
              val evalNow = TideField.evaluate(meta, grid, timeUtc)
              val vectors = TideField.buildGeoJson(meta, grid, timeUtc, style, evalNow)
              val bmp =
                if (style == TideFieldStyle.Shaded) {
                  val (outW, outH) = TideField.rasterSize(grid)
                  val argb = TideField.paintShadedArgb(grid, evalNow.h, isLight, outW, outH, meta.scaleM)
                  createBitmap(argb, outW, outH)
                } else {
                  null
                }
              val quad = if (style == TideFieldStyle.Shaded) TideField.rasterQuad(grid) else emptyList()
              Rendered(bmp, vectors.vectors, vectors.prisms, quad, timeUtc)
            }
          _state.update {
            if (!it.on || it.style != style || it.isLight != isLight) it
            else {
              it.copy(
                bitmap = rendered.bitmap,
                vectorsGeoJson = rendered.vectors,
                prismsGeoJson = rendered.prisms,
                gridQuad = rendered.quad,
                timeUtc = rendered.timeUtc,
              )
            }
          }
        } catch (err: CancellationException) {
          throw err
        }
      }
  }

  private class Rendered(
    val bitmap: Bitmap?,
    val vectors: String,
    val prisms: String,
    val quad: List<Double>,
    val timeUtc: Long,
  )

  companion object {
    const val MAX_CACHED_GRIDS = 6
    private const val ON = "on"
    private const val OFF = "off"
  }
}

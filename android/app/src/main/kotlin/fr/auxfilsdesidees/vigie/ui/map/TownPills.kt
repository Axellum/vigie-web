package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextUtils
import android.text.TextPaint
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.graphics.PathParser
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.GeoBox
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.Step
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.familyIcon
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

/**
 * Which towns of the base map get a pill, as the site chooses them (`townMarkers.ts`): read from the tiles, not from the labels
 * on screen (the labels change as the pills hide them, the tiles do not); the capital, the cities, the towns, the villages, each
 * from the zoom the base map names it; the most important first, a town whose pill would touch one already kept left out; 40 at
 * most, the site's limit for a request. On the IGN's plan, its own names (`toponyme_localite_ponc`) by their importance.
 */
internal object TownPicker {
  /** A pill and its name under it, dp: the box kept free around each when they are laid out. */
  const val PILL_H = 44f
  private const val PILL_GAP = 4f

  /** The town's point is under its pill, above its name (the name is 13 dp high). */
  const val POINT_FROM_BOTTOM = 7f

  /** The zoom from which OpenMapTiles' base map names each kind of place (its `label_city`, `label_town`, `label_village`). */
  private val FROM_ZOOM = mapOf("city" to 3.0, "town" to 6.0, "village" to 9.0)
  private val CLASS_ORDER = mapOf("city" to 0, "town" to 1, "village" to 2)
  /** The site's zooms (vigie-web#372): a ski area from the zoom the base map names a town at, a beach from a village's. */
  const val SKI_MIN_ZOOM = 5.0
  const val BEACH_MIN_ZOOM = 6.5

  /**
   * Where a ski area and a beach stand in the order of importance, as on the site (vigie-web#378): after every town the base
   * map names, the villages too (a town's order is 1,075,000 at most), so that a place only takes the room the towns leave;
   * the ski areas before the beaches.
   */
  private const val SKI_ORDER = 2_000_000.0
  private const val BEACH_ORDER = 2_000_001.0

  private const val PLACES = "place"
  private const val IGN_PLACES = "toponyme_localite_ponc"

  /** The IGN's importance of a town (1 the largest), read from its `txt_typo`, and the zoom its plan names it from. */
  private val IGN_LEVEL = Regex("""(?:commune |TYPO_A_|BAT_COMMUNE[_-]?)(\d)""")
  private val IGN_FROM = mapOf(1 to 3.0, 2 to 4.0, 3 to 5.0, 4 to 7.0, 5 to 9.0, 6 to 7.0, 7 to 7.0)
  private val SPACES = Regex("\\s+")
  private val HYPHEN_BREAK = Regex("-\\s+")

  /** A town of the tiles: the name the pill writes, the name of the tiles (its id), its point and its order. */
  data class Candidate(val name: String, val raw: String, val lat: Double, val lon: Double, val order: Double)

  /**
   * The town of a place of the tiles ([prop] reads its properties) at [zoom]; null for a country, a region, a hamlet, or a town
   * the base map does not name yet at this zoom. Its name in French when the map has one.
   */
  fun candidate(prop: (String) -> Any?, lat: Double, lon: Double, zoom: Double): Candidate? {
    // The IGN breaks a long name over two lines, after a hyphen or between words.
    fun text(key: String) = (prop(key) as? String)?.replace(HYPHEN_BREAK, "-")?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotEmpty() }
    fun num(key: String) = (prop(key) as? Number)?.toDouble()?.takeIf { it.isFinite() }
    val cls = text("class")
    if (cls != null) {
      val from = FROM_ZOOM[cls] ?: return null
      if (zoom < from) return null
      val raw = text("name") ?: return null
      val name =
        if (Lang.en) text("name:en") ?: text("name_en") ?: text("name:latin") ?: raw
        else text("name:fr") ?: text("name:latin") ?: raw
      val order = (if (num("capital") == 2.0) 0 else 1) * 1e6 + CLASS_ORDER.getValue(cls) * 1e4 + (num("rank") ?: 99.0) * 10
      return Candidate(name, raw, lat, lon, order)
    }
    val typo = text("txt_typo") ?: return null
    val level = IGN_LEVEL.find(typo)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    if (zoom < (IGN_FROM[level] ?: return null)) return null
    val name = text("texte") ?: return null
    return Candidate(name, name, lat, lon, 1e6 + level * 1e4 + (if (typo.contains("capitale")) 0 else 5000))
  }

  /** What the band of a beach or of a ski area adds to the width of its pill, dp (the card's `PLACE_MARK_W`). */
  const val MARK_W = 25f

  /** The width of a pill with what it shows, dp (the drawing's own measures, a little generous), or of its name when wider. */
  fun pillWidth(r: TownReading?, name: String, kind: TownKind = TownKind.Town): Float {
    var w = 62f + (if (kind == TownKind.Town) 0f else MARK_W)
    if (r?.tempMin != null) w += 22
    if (r != null && TownWeather.rainShown(r)) w += 36
    if (r?.wind != null) w += 34
    return max(w, min(150f, name.length * 6.6f + 8))
  }

  /** A point on the screen, dp. */
  data class At(val x: Float, val y: Float)

  private class Box(val left: Float, val top: Float, val right: Float, val bottom: Float)

  /** A part of the screen under the map's controls or cards, px from the map's top left: a pill there is not read. */
  data class Cover(val left: Float, val top: Float, val right: Float, val bottom: Float)

  /**
   * Whether the pill of a town at [at] (dp), [pillWidth] dp wide, lies in the map ([width] x [height] dp) and under none of
   * [covers] (px, at [density]).
   */
  fun readable(at: At, pillWidth: Float, width: Float, height: Float, covers: Collection<Cover>, density: Float): Boolean {
    val top = at.y + POINT_FROM_BOTTOM - PILL_H
    val bottom = at.y + POINT_FROM_BOTTOM
    if (at.x < 0 || at.x > width || top < 0 || bottom > height) return false
    val left = at.x - pillWidth / 2
    val right = at.x + pillWidth / 2
    return covers.none { c -> left < c.right / density && c.left / density < right && top < c.bottom / density && c.top / density < bottom }
  }

  /** The towns kept, the most important first ([list] is in that order), one whose box would touch a box kept left out. */
  fun <T> layout(list: List<T>, xy: (T) -> At, widthOf: (T) -> Float): List<T> {
    val kept = ArrayList<Pair<T, Box>>()
    for (t in list) {
      val p = xy(t)
      val w = widthOf(t)
      val box = Box(p.x - w / 2, p.y + POINT_FROM_BOTTOM - PILL_H, p.x + w / 2, p.y + POINT_FROM_BOTTOM)
      if (kept.any { (_, k) -> touch(k, box) }) continue
      kept += t to box
    }
    return kept.map { it.first }
  }

  private fun touch(a: Box, b: Box) =
    a.left < b.right + PILL_GAP && b.left < a.right + PILL_GAP && a.top < b.bottom + PILL_GAP && b.top < a.bottom + PILL_GAP

  /**
   * Merges [base] (tile town candidates with screen positions) with [extraPlaces] (beaches and ski areas from
   * the site's short lists) inside [box] at [zoom], honoring zoom thresholds, de-duplication by id, non-overlapping pill
   * spacing, and the [TownWeather.PER_REQUEST] cap.
   */
  fun select(
    base: List<Pair<TownInView, At>>,
    extraPlaces: List<TownPlace>,
    zoom: Double,
    box: GeoBox,
    project: (Double, Double) -> At,
    width: Float,
    height: Float,
    covers: Collection<Cover>,
    density: Float,
  ): List<TownInView> {
    val seen = LinkedHashMap<String, Pair<TownInView, At>>()
    val sized = HashMap<String, TownPlace>()
    for (entry in base) {
      if (entry.first.id !in seen) seen[entry.first.id] = entry
    }
    if (extraPlaces.isNotEmpty() && zoom >= SKI_MIN_ZOOM) {
      for (p in extraPlaces) {
        val minZ =
          when (p.kind) {
            TownKind.SkiArea -> SKI_MIN_ZOOM
            TownKind.Beach -> BEACH_MIN_ZOOM
            TownKind.Town -> continue
          }
        if (zoom < minZ) continue
        if (p.lat < box.south || p.lat > box.north || p.lon < box.west || p.lon > box.east) continue
        val at = project(p.lat, p.lon)
        if (!readable(at, pillWidth(null, p.name, p.kind), width, height, covers, density)) continue
        val order = if (p.kind == TownKind.SkiArea) SKI_ORDER else BEACH_ORDER
        if (p.id !in seen) {
          seen[p.id] = TownInView(p.id, p.name, p.lat, p.lon, order, p.kind, p.placeId) to at
          sized[p.id] = p
        }
      }
    }
    if (seen.isEmpty()) return emptyList()
    // By order, then the ski areas with the most lifts, then the biggest drop, then by name (the site's `byImportance`).
    val sorted =
      seen.values.sortedWith(
        compareBy<Pair<TownInView, At>> { it.first.order }
          .thenByDescending { sized[it.first.id]?.lifts ?: -1 }
          .thenByDescending { sized[it.first.id]?.dropM ?: -1.0 }
          .thenBy { it.first.name }
      )
    return layout(sorted, { it.second }, { pillWidth(null, it.first.name, it.first.kind) }).take(TownWeather.PER_REQUEST).map { it.first }
  }

  /**
   * Filters [places] (beaches and ski areas from the site's short lists) to the visible [box] at [zoom], honoring zoom
   * thresholds and non-overlapping pill spacing, capped at [TownWeather.PER_REQUEST].
   */
  fun placesInView(
    places: List<TownPlace>,
    zoom: Double,
    box: GeoBox,
    project: (Double, Double) -> At,
    width: Float,
    height: Float,
    covers: Collection<Cover>,
    density: Float,
  ): List<TownInView> = select(emptyList(), places, zoom, box, project, width, height, covers, density)

  /**
   * The towns in view the base map names at this zoom, optionally merged with [extraPlaces] (beaches and ski areas from
   * the site's short lists), the most important first; [width] × [height] the map, px. None while [style] is not loaded:
   * the map's resting listener may still hold the style before when another background is chosen, and MapLibre throws when
   * it is read ("Calling getLayers when a newer style is loading/has loaded."), from a native callback that stops the app.
   * Its pills went with it; the map's first rest with the new style lays them out again (the view seen is keyed on the style).
   */
  fun inView(
    map: MapLibreMap,
    style: Style,
    width: Int,
    height: Int,
    density: Float,
    covers: Collection<Cover>,
    extraPlaces: List<TownPlace> = emptyList(),
  ): List<TownInView> {
    if (!style.isFullyLoaded) return emptyList()
    val zoom = map.cameraPosition.zoom
    val w = width / density
    val h = height / density
    val sources =
      style.layers.filterIsInstance<SymbolLayer>().mapNotNull { l -> l.sourceLayer.takeIf { it == PLACES || it == IGN_PLACES }?.let { l.sourceId to it } }.distinct()
    val base = ArrayList<Pair<TownInView, At>>()
    val seen = HashSet<String>()
    for ((sourceId, sourceLayer) in sources) {
      val source = style.getSourceAs<VectorSource>(sourceId) ?: continue
      for (f in source.querySourceFeatures(arrayOf(sourceLayer), null)) {
        val point = f.geometry() as? Point ?: continue
        val c = candidate({ key -> value(f, key) }, point.latitude(), point.longitude(), zoom) ?: continue
        val px = map.projection.toScreenLocation(LatLng(c.lat, c.lon))
        val at = At(px.x / density, px.y / density)
        if (!readable(at, pillWidth(null, c.name), w, h, covers, density)) continue
        val id = String.format(Locale.ROOT, "%s@%.3f,%.3f", c.raw, c.lat, c.lon)
        if (seen.add(id)) base += TownInView(id, c.name, c.lat, c.lon, c.order) to at
      }
    }
    val bounds = map.projection.visibleRegion.latLngBounds
    val box = GeoBox(bounds.longitudeWest, bounds.latitudeSouth, bounds.longitudeEast, bounds.latitudeNorth)
    val project: (Double, Double) -> At = { lat, lon ->
      val px = map.projection.toScreenLocation(LatLng(lat, lon))
      At(px.x / density, px.y / density)
    }
    return select(base, extraPlaces, zoom, box, project, w, h, covers, density)
  }

  /** The pills as GeoJSON: each one's picture, its town (to open its sheet when touched) and its order (MapLibre keeps the first). */
  fun features(pills: List<TownPill>): String =
    JsonObject(
        mapOf(
          "type" to JsonPrimitive("FeatureCollection"),
          "features" to
            JsonArray(
              pills.map { p ->
                JsonObject(
                  mapOf(
                    "type" to JsonPrimitive("Feature"),
                    "geometry" to JsonObject(mapOf("type" to JsonPrimitive("Point"), "coordinates" to JsonArray(listOf(JsonPrimitive(p.town.lon), JsonPrimitive(p.town.lat))))),
                    "properties" to
                      JsonObject(
                        mapOf(
                          "id" to JsonPrimitive(p.town.id),
                          "name" to JsonPrimitive(p.town.name),
                          "lat" to JsonPrimitive(p.town.lat),
                          "lon" to JsonPrimitive(p.town.lon),
                          "order" to JsonPrimitive(p.town.order),
                          "kind" to JsonPrimitive(p.town.kind.wire),
                          "placeId" to JsonPrimitive(p.town.placeId.orEmpty()),
                          "image" to JsonPrimitive(TownWeather.pillKey(p.reading, p.town.name, p.town.kind)),
                        )
                      ),
                  )
                )
              }
            ),
        )
      )
      .toString()

  private fun value(f: Feature, key: String): Any? {
    val v = f.getProperty(key) ?: return null
    if (!v.isJsonPrimitive) return null
    val p = v.asJsonPrimitive
    return when {
      p.isNumber -> p.asDouble
      p.isString -> p.asString
      else -> null
    }
  }
}

/**
 * A town's pill, drawn as the site draws it (`.vigie-town` of `MapView.svelte`, the sketch B chosen on 2026-11-28): the icon of
 * the sky and the temperature in its colour in a dark pill; the lowest of the day for a day; a drop and the millimetres when it
 * rains in the next hours, the gust and where it blows when it is strong; the town's name under it. A beach and a ski area start
 * with a band of a colour of their own, as on the Home Assistant card (`PLACE_MARKS`): a white flag on blue, snowy peaks. The flag
 * is no bathing flag: the list has not its colour, and none is drawn that could be read as one. The card's dark palette
 * ([BoardPalette.Dark]); drawn at the screen's density, which MapLibre reads from the bitmap. Its point is [OFFSET] dp above the
 * bottom of the picture.
 */
internal object TownPillArt {
  private val P = BoardPalette.Dark
  private const val SURFACE = 0xFF121E26.toInt()
  private const val FILL = 0xF0121E26.toInt()
  private const val LINE = 0xFF22323C.toInt()
  private const val INK = 0xFFE2E9ED.toInt()
  private const val SHADOW = 0x38000000

  /** Room around the pill and the name for the shadow and the halo, dp. */
  private const val MARGIN = 3f
  private const val PILL = 28f
  private const val NAME = 13f

  /** How far under the point the picture's bottom is, dp: the site's offset, and the margin. */
  const val OFFSET = TownPicker.POINT_FROM_BOTTOM + MARGIN

  private val DROP by lazy { PathParser.createPathFromPathData("M6 1C6 1 1 7.5 1 10.5a5 5 0 0 0 10 0C11 7.5 6 1 6 1Z") }
  private val ARROW by lazy { PathParser.createPathFromPathData("M8 1.5 L12.5 12 L8 9.6 L3.5 12 Z") }
  // The marks of the card, each path with its colour and the width of its stroke: the pole and the cloth of a flag; the far peak, the
  // near one and the foot of its snow. In boxes of 14 x 15 and 20 x 15.
  private class Stroke(data: String, val colour: Int, val width: Float, val filled: Boolean = true) {
    val path: android.graphics.Path by lazy { PathParser.createPathFromPathData(data) }
  }

  private const val WHITE = 0xFFFFFFFF.toInt()
  private const val BEACH_BAND = 0xFF1D86C4.toInt()
  private const val SKI_BAND = 0xFF5C7BB0.toInt()
  private const val FAR_PEAK = 0xFFB9C8E2.toInt()
  private val FLAG = listOf(Stroke("M2.6 13.6V1.6", WHITE, 1.7f, filled = false), Stroke("M3 2L12.8 5 3 8.6Z", WHITE, 0.8f))
  private val PEAKS =
    listOf(
      Stroke("M8.6 14L13.8 5.8 19 14Z", FAR_PEAK, 0.9f),
      Stroke("M1 14L7.6 2.2 13.6 14Z", WHITE, 0.9f),
      Stroke("M7.6 2.4L5 7 6.6 8 7.7 6.9 8.9 8.1 10 7.1Z", SKI_BAND, 0f),
    )

  /** The width of the band at the head of a pill, dp. */
  private const val BAND = 26f
  private val medium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

  fun draw(town: TownInView, r: TownReading, density: Float, densityDpi: Int): Bitmap {
    val d = density
    val temp = paint(15f * d, Typeface.DEFAULT_BOLD, P.temperature(r.temp).toArgb())
    val tempText = Units.deg(r.temp)
    val low = r.tempMin?.let { paint(12f * d, medium, P.temperature(it).copy(alpha = 0.9f).toArgb()) to Units.deg(it) }
    val rain = if (TownWeather.rainShown(r)) paint(11.5f * d, medium, P.rain.toArgb()) to TownWeather.rainFigure(r.rainMm) else null
    val wind = r.wind?.let { paint(11.5f * d, medium, (P.stripTone(Step.Wind, it) ?: P.t2).toArgb()) to Units.windFigure(it) }
    // The pill's row: padding 3, icon 24, the temperature, then each part 3 apart; a part with a rule before it (margin 2, rule 1, padding 4).
    val part = (3 + 2 + 1 + 4 + 10 + 1) * d
    val head = (if (town.kind == TownKind.Town) 3f else 3f + TownPicker.MARK_W) * d
    var pillW = head + (24 + 3) * d + temp.measureText(tempText) + 8 * d
    low?.let { (p, s) -> pillW += 3 * d + p.measureText(s) }
    rain?.let { (p, s) -> pillW += part + p.measureText(s) }
    wind?.let { (p, s) -> pillW += part + p.measureText(s) }
    val namePaint = paint(11.5f * d, medium, INK)
    val name = TextUtils.ellipsize(town.name, namePaint, 140 * d, TextUtils.TruncateAt.END).toString()
    val nameW = namePaint.measureText(name)
    val inner = max(pillW, nameW)
    val m = MARGIN * d
    val width = ceil(inner + 2 * m).toInt()
    val height = ceil((PILL + 1 + NAME) * d + 2 * m).toInt()
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    bitmap.density = densityDpi
    val canvas = Canvas(bitmap)
    val left = (width - pillW) / 2
    val top = m
    val pill = RectF(left + d / 2, top + d / 2, left + pillW - d / 2, top + PILL * d - d / 2)
    val radius = PILL * d / 2
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL; setShadowLayer(1.5f * d, 0f, d, SHADOW) })
    val cy = top + PILL * d / 2
    if (town.kind != TownKind.Town) band(canvas, town.kind, pill, radius, cy, d)
    val edge = when (town.kind) { TownKind.Town -> LINE; TownKind.Beach -> BEACH_BAND; TownKind.SkiArea -> SKI_BAND }
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = edge; style = Paint.Style.STROKE; strokeWidth = d })
    var x = left + head
    CanvasDrawScope().draw(Density(d), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(canvas), Size(width.toFloat(), height.toFloat())) {
      familyIcon(r.kind, x + 12 * d, cy, 24 * d, P, fr.auxfilsdesidees.vigie.data.IconStyle.Meridien)
    }
    x += (24 + 3) * d
    x = write(canvas, tempText, temp, x, cy)
    low?.let { (p, s) -> x = write(canvas, s, p, x + 3 * d, cy) }
    rain?.let { (p, s) ->
      x = rule(canvas, x, cy, d)
      glyph(canvas, DROP, 12f, 16f, x, cy, d, p.color, null)
      x = write(canvas, s, p, x + 11 * d, cy)
    }
    wind?.let { (p, s) ->
      x = rule(canvas, x, cy, d)
      glyph(canvas, ARROW, 16f, 16f, x, cy, d, p.color, r.windDeg?.let { TownWeather.windStep(it) + 180f })
      write(canvas, s, p, x + 11 * d, cy)
    }
    // The name under the pill, haloed to read on any background.
    val nameY = top + (PILL + 1) * d + NAME * d / 2 - (namePaint.ascent() + namePaint.descent()) / 2
    val nameX = (width - nameW) / 2
    canvas.drawText(name, nameX, nameY, TextPaint(namePaint).apply { color = SURFACE; style = Paint.Style.STROKE; strokeWidth = 3f * d; strokeJoin = Paint.Join.ROUND })
    canvas.drawText(name, nameX, nameY, namePaint)
    return bitmap
  }

  /** The band of a beach or of a ski area over the left end of its [pill], with its mark. */
  private fun band(canvas: Canvas, kind: TownKind, pill: RectF, radius: Float, cy: Float, d: Float) {
    val beach = kind == TownKind.Beach
    canvas.save()
    canvas.clipRect(pill.left - d, pill.top - d, pill.left + BAND * d, pill.bottom + d)
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = if (beach) BEACH_BAND else SKI_BAND })
    canvas.restore()
    // The card's sizes: 14 dp high, a little right of the middle, where the round end leaves its room.
    val k = 14f / 15f * d
    val w = (if (beach) 14f else 20f) * k
    canvas.save()
    canvas.translate(pill.left + (BAND * d - w) / 2 + 1f * d, cy - 7f * d)
    canvas.scale(k, k)
    for (part in if (beach) FLAG else PEAKS) {
      canvas.drawPath(
        part.path,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = part.colour
          strokeWidth = part.width
          strokeCap = Paint.Cap.ROUND
          strokeJoin = Paint.Join.ROUND
          style = if (!part.filled) Paint.Style.STROKE else if (part.width > 0) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
        },
      )
    }
    canvas.restore()
  }

  private fun paint(size: Float, face: Typeface, colour: Int) =
    TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      textSize = size
      typeface = face
      color = colour
      isSubpixelText = true
    }

  /** Writes [s] from [x], centred on the line [cy]; returns where it ends. */
  private fun write(canvas: Canvas, s: String, p: Paint, x: Float, cy: Float): Float {
    canvas.drawText(s, x, cy - (p.ascent() + p.descent()) / 2, p)
    return x + p.measureText(s)
  }

  /** The rule before a part (3 apart, margin 2, a line of 1, padding 4); returns where the part's drawing starts. */
  private fun rule(canvas: Canvas, x: Float, cy: Float, d: Float): Float {
    val at = x + (3 + 2 + 0.5f) * d
    canvas.drawLine(at, cy - 7 * d, at, cy + 7 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = LINE; strokeWidth = d })
    return x + (3 + 2 + 1 + 4) * d
  }

  /** A drawing of a box [boxW] × [boxH] in the site's box of 10 × 11 dp at [x], centred on [cy], turned by [turn] degrees. */
  private fun glyph(canvas: Canvas, path: android.graphics.Path, boxW: Float, boxH: Float, x: Float, cy: Float, d: Float, colour: Int, turn: Float?) {
    val k = min(10f / boxW, 11f / boxH) * d
    val w = boxW * k
    val h = boxH * k
    val cx = x + 5 * d
    canvas.save()
    if (turn != null) canvas.rotate(turn, cx, cy)
    canvas.translate(cx - w / 2, cy - h / 2)
    canvas.scale(k, k)
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colour })
    canvas.restore()
  }
}

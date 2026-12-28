package fr.auxfilsdesidees.vigie.ui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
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
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.PlaceMark
import fr.auxfilsdesidees.vigie.data.SnowMark
import fr.auxfilsdesidees.vigie.data.TideMark
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownReading
import fr.auxfilsdesidees.vigie.data.TownWeather
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.Step
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.familyIcon
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

/**
 * The towns the base map names, as the site reads them (`townMarkers.ts`): from the tiles, not from the labels on screen (the labels
 * change as the pills hide them, the tiles do not); the capital, the cities, the towns, the villages, each from the zoom the base map
 * names it. On the IGN's plan, its own names (`toponyme_localite_ponc`) by their importance. Which of them have a pill is [TownPool]'s
 * choice.
 */
internal object TownPicker {
  /** A pill, its name under it and the room of their shadow and halo, dp: the height of the picture MapLibre places ([TownPillArt]). */
  const val PILL_BOX_H = 48f
  /** What the picture of a pill has beside it, both sides together, dp. */
  const val PILL_EDGE = 6f

  /** The town's point is under its pill, above its name (the name is 13 dp high). */
  const val POINT_FROM_BOTTOM = 7f

  /** The zoom from which OpenMapTiles' base map names each kind of place (its `label_city`, `label_town`, `label_village`). */
  private val FROM_ZOOM = mapOf("city" to 3.0, "town" to 6.0, "village" to 9.0)
  private val CLASS_ORDER = mapOf("city" to 0, "town" to 1, "village" to 2)
  /** The rule of the site (vigie-web#372): a ski area from the zoom of its towns, a beach from that of the villages, which come before it. */
  const val SKI_MIN_ZOOM = 5.0
  const val BEACH_MIN_ZOOM = 9.0

  /**
   * Where a ski area and a beach stand in the order of importance, as on the site (vigie-web#378): after every town the base
   * map names, the villages too (a town's order is 1,075,000 at most), so that a place only takes the room the towns leave;
   * the ski areas before the beaches.
   */
  const val SKI_ORDER = 2_000_000.0
  const val BEACH_ORDER = 2_000_001.0
  /** Of an order: its class alone (the capital, a city, a town, a village, a place). */
  private const val ORDER_CLASS = 10_000

  private const val PLACES = "place"
  private const val IGN_PLACES = "toponyme_localite_ponc"

  /** The IGN's importance of a town (1 the largest), read from its `txt_typo`, and the zoom its plan names it from. */
  private val IGN_LEVEL = Regex("""(?:commune |TYPO_A_|BAT_COMMUNE[_-]?)(\d)""")
  private val IGN_FROM = mapOf(1 to 3.0, 2 to 4.0, 3 to 5.0, 4 to 7.0, 5 to 9.0, 6 to 7.0, 7 to 7.0)
  /** The least of the IGN's levels that is a city's: its plan names them from the zooms of a country. */
  private const val IGN_CITY = 2
  private val SPACES = Regex("\\s+")
  private val HYPHEN_BREAK = Regex("-\\s+")

  /**
   * A town of the tiles: the name the pill writes, the name of the tiles (its id), its point, its order, the zoom the base map names it
   * from, and whether it is a [city], whose weather comes before the beaches of the sea.
   */
  data class Candidate(val name: String, val raw: String, val lat: Double, val lon: Double, val order: Double, val from: Double, val city: Boolean = false)

  /**
   * The town of a place of the tiles ([prop] reads its properties); null for a country, a region, a hamlet, or a town the base map
   * does not name yet at [zoom], when one is given. Its name in French when the map has one.
   */
  fun candidate(prop: (String) -> Any?, lat: Double, lon: Double, zoom: Double = Double.POSITIVE_INFINITY): Candidate? {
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
      return Candidate(name, raw, lat, lon, order, from, city = cls == "city")
    }
    val typo = text("txt_typo") ?: return null
    val level = IGN_LEVEL.find(typo)?.groupValues?.get(1)?.toIntOrNull() ?: return null
    val from = IGN_FROM[level] ?: return null
    if (zoom < from) return null
    val name = text("texte") ?: return null
    return Candidate(name, name, lat, lon, 1e6 + level * 1e4 + (if (typo.contains("capitale")) 0 else 5000), from, city = level <= IGN_CITY)
  }

  /** The width of the band at the head of a pill, dp, as on the site: the flag and the way of the sea, the flag alone, the peaks. */
  fun bandWidth(kind: TownKind, tide: Boolean): Float =
    when (kind) {
      TownKind.Town -> 0f
      TownKind.SkiArea -> 30f
      TownKind.Beach -> if (tide) 37f else 27f
    }

  /** The width of a pill with what it shows, dp (the drawing's own measures, a little generous), or of its name when wider; a beach's with its tide. */
  fun pillWidth(r: TownReading?, name: String, kind: TownKind = TownKind.Town): Float {
    var w = 62f + bandWidth(kind, tide = true)
    if (r?.tempMin != null) w += 22
    if (r != null && TownWeather.rainShown(r)) w += 36
    if (r?.wind != null) w += 34
    return max(w, min(150f, name.length * 6.6f + 8))
  }

  /** The room of a pill whose weather is not known, dp: that of a town where it rains, so that no neighbour has to go once it is read. */
  fun roomWidth(r: TownReading?, name: String, kind: TownKind = TownKind.Town): Float =
    if (r == null) max(pillWidth(null, name, kind), 62f + 36f + bandWidth(kind, tide = true)) else pillWidth(r, name, kind)

  /** A part of the screen under the map's controls or cards, px from the map's top left: no label of a port there. */
  data class Cover(val left: Float, val top: Float, val right: Float, val bottom: Float)

  /** The places of OpenMapTiles that may have a pill; the IGN's plan is filtered once read ([candidate]). */
  private val TOWN_PLACES by lazy { Expression.any(*CLASS_ORDER.keys.map { Expression.eq(Expression.get("class"), Expression.literal(it)) }.toTypedArray()) }

  /**
   * The towns the tiles of the map name now, in no order. None while [style] is not loaded: the map's listeners may still hold the
   * style before when another background is chosen, and MapLibre throws when it is read ("Calling getLayers when a newer style is
   * loading/has loaded."), from a native callback that stops the app.
   */
  fun read(style: Style): List<Candidate> {
    if (!style.isFullyLoaded) return emptyList()
    val sources =
      style.layers.filterIsInstance<SymbolLayer>().mapNotNull { l -> l.sourceLayer.takeIf { it == PLACES || it == IGN_PLACES }?.let { l.sourceId to it } }.distinct()
    return sources.flatMap { (sourceId, sourceLayer) ->
      val found = style.getSourceAs<VectorSource>(sourceId)?.querySourceFeatures(arrayOf(sourceLayer), if (sourceLayer == PLACES) TOWN_PLACES else null).orEmpty()
      found.mapNotNull { f -> (f.geometry() as? Point)?.let { candidate({ key -> value(f, key) }, it.latitude(), it.longitude()) } }
    }
  }

  /**
   * The pills, the first to come in first, as GeoJSON: each one's picture, its town (to open its sheet when touched) and the class of
   * its order. Of two that touch, MapLibre keeps the lowest class and, in a class, the last it was given in a tile: so they are written
   * backwards. A followed place ([KeptPills]) has its key, and with it, at the point of the town of its name, the empty picture
   * [NOTHING], which keeps the base map from writing that name again.
   */
  fun features(pills: List<TownPill>): String =
    JsonObject(
        mapOf(
          "type" to JsonPrimitive("FeatureCollection"),
          "features" to
            JsonArray(
              pills.asReversed().flatMap { p ->
                val hidden = p.town.hides?.let { (lat, lon) -> feature(lat, lon, mapOf("own" to JsonPrimitive(true), "image" to JsonPrimitive(NOTHING))) }
                listOfNotNull(
                  hidden,
                  feature(
                    p.town.lat,
                    p.town.lon,
                    mapOf(
                      "id" to JsonPrimitive(p.town.id),
                      "name" to JsonPrimitive(p.town.name),
                      "lat" to JsonPrimitive(p.town.lat),
                      "lon" to JsonPrimitive(p.town.lon),
                      "class" to JsonPrimitive((p.town.order / ORDER_CLASS).toInt()),
                      "kind" to JsonPrimitive(p.town.kind.wire),
                      "placeId" to JsonPrimitive(p.town.placeId.orEmpty()),
                      "image" to JsonPrimitive(TownWeather.pillKey(p.reading, p.town.name, p.town.kind, p.mark, p.town.kept != null)),
                    ) + (p.town.kept?.let { mapOf("own" to JsonPrimitive(true), "key" to JsonPrimitive(it)) } ?: emptyMap()),
                  ),
                )
              }
            ),
        )
      )
      .toString()

  /** The name of the empty picture that takes the room of a name of the base map. */
  const val NOTHING = "vigie-nothing"

  private fun feature(lat: Double, lon: Double, properties: Map<String, JsonPrimitive>) =
    JsonObject(
      mapOf(
        "type" to JsonPrimitive("Feature"),
        "geometry" to JsonObject(mapOf("type" to JsonPrimitive("Point"), "coordinates" to JsonArray(listOf(JsonPrimitive(lon), JsonPrimitive(lat))))),
        "properties" to JsonObject(properties),
      )
    )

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
 * with a band that shows the place itself, the drawing of the site (`placeBand`) and of the Home Assistant card: a flag before the
 * sea, which stands as high on the sand as the tide is full, and the way it goes, or the flag alone where there is no tide to tell;
 * peaks, white from the top as far down as the snow comes, dashed when it is not known. The flag is no bathing flag: it is always
 * white, the colour of the day is not known. The hour of the next high or low water and the depth of the snow, which the site writes
 * on a second line, are in the sheet a touch opens: the pills of a phone stay on one line (the owner's choice, 2026-12-26). The card's dark palette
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
  /** How far the star of a followed place stands out of its pill, dp. */
  private const val STAR_OUT = 6f
  /** How much farther from the end of the pill the sign of a verdict is under a star, dp. */
  private const val STAR_GAP = 5f

  /** How far under the point the picture's bottom is, dp: the site's offset, and the margin. */
  const val OFFSET = TownPicker.POINT_FROM_BOTTOM + MARGIN

  private val DROP by lazy { PathParser.createPathFromPathData("M6 1C6 1 1 7.5 1 10.5a5 5 0 0 0 10 0C11 7.5 6 1 6 1Z") }
  private val ARROW by lazy { PathParser.createPathFromPathData("M8 1.5 L12.5 12 L8 9.6 L3.5 12 Z") }
  // The marks of the bands: the pole and the cloth of a flag in a box of 14 x 16, the way of the sea in one of 13 x 18, the peaks in one
  // of 21.5 x 16.
  private val POLE by lazy { PathParser.createPathFromPathData("M2.6 14.6V1.8") }
  private val CLOTH by lazy { PathParser.createPathFromPathData("M3 2L12.6 5.2 3 8.8Z") }
  private val WAY by lazy { PathParser.createPathFromPathData("M6.5 15.5V4M2.2 8.2L6.5 3.6 10.8 8.2") }
  private val PEAKS by lazy { PathParser.createPathFromPathData("M9.4 15L14.8 6.4 20.5 15ZM1 15L8.3 2 14.8 15Z") }
  private val RIDGE by lazy { PathParser.createPathFromPathData("M8.3 2L14.8 15") }

  private const val WHITE = 0xFFFFFFFF.toInt()
  /** The dark outline of the flag and of the arrow, which keeps them legible on the sand and on the water. */
  private const val EDGE = 0xBF0B2B45.toInt()
  private const val SHORE = 0xFF2F93D6.toInt()
  private const val STILL = 0xFF3F7F96.toInt()
  private const val FOAM = 0xFFEAF6FF.toInt()
  private val SAND = intArrayOf(0xFFE9C47C.toInt(), 0xFFD3A052.toInt())
  private val SEA = intArrayOf(0xFF3AA0E6.toInt(), 0xFF1668AE.toInt())
  private val SLOPE = intArrayOf(0xFF6F8FC6.toInt(), 0xFF4D6BA6.toInt())
  private const val ROCK = 0xFF2C3D63.toInt()
  private const val UNKNOWN = 0xFFDFE7F5.toInt()

  /** How much of the band the sea fills, from low to high water: never none nor all, so that both show. */
  fun water(tide: TideMark): Float = (12 + tide.full.toFloat() * 76) / 100

  /** How far down the peaks are white, in their box: their tips alone when bare, 30 % of the height at least with any snow at the top. */
  fun snowLine(fill: Double): Float = 1.4f + if (fill > 0) 14f * (0.3f + 0.7f * fill.toFloat()) else 0f

  private val medium: Typeface by lazy { Typeface.create("sans-serif-medium", Typeface.NORMAL) }

  /** The picture of a pill; of the name alone, where the pill will have it, while its weather is not read ([r] null). */
  fun draw(town: TownInView, r: TownReading?, mark: PlaceMark?, density: Float, densityDpi: Int): Bitmap {
    val d = density
    val namePaint = paint(11.5f * d, medium, INK)
    val name = TextUtils.ellipsize(town.name, namePaint, 140 * d, TextUtils.TruncateAt.END).toString()
    val nameW = namePaint.measureText(name)
    val m = MARGIN * d
    val kept = town.kept != null
    // The star of a followed place stands out of the corner of the pill: room for it above, and as much on both sides.
    val out = if (kept) STAR_OUT * d else 0f
    val height = ceil((PILL + 1 + NAME) * d + 2 * m + out).toInt()
    if (r == null) return blank(nameW + 2 * m, height, densityDpi).also { name(Canvas(it), name, nameW, namePaint, it.width, d) }
    val temp = paint(15f * d, Typeface.DEFAULT_BOLD, P.temperature(r.temp).toArgb())
    val tempText = Units.deg(r.temp)
    val low = r.tempMin?.let { paint(12f * d, medium, P.temperature(it).copy(alpha = 0.9f).toArgb()) to Units.deg(it) }
    val rain = if (TownWeather.rainShown(r)) paint(11.5f * d, medium, P.rain.toArgb()) to TownWeather.rainFigure(r.rainMm) else null
    val wind = r.wind?.let { paint(11.5f * d, medium, (P.stripTone(Step.Wind, it) ?: P.t2).toArgb()) to Units.windFigure(it) }
    // The pill's row: padding 3, icon 24, the temperature, then each part 3 apart; a part with a rule before it (margin 2, rule 1, padding 4).
    val part = (3 + 2 + 1 + 4 + 10 + 1) * d
    val bandW = TownPicker.bandWidth(town.kind, mark?.tide != null)
    val head = (3f + bandW) * d
    var pillW = head + (24 + 3) * d + temp.measureText(tempText) + 8 * d
    low?.let { (p, s) -> pillW += 3 * d + p.measureText(s) }
    rain?.let { (p, s) -> pillW += part + p.measureText(s) }
    wind?.let { (p, s) -> pillW += part + p.measureText(s) }
    if (kept) pillW += 3 * d
    val bitmap = blank(max(pillW + 2 * out, nameW) + 2 * m, height, densityDpi)
    val width = bitmap.width
    val canvas = Canvas(bitmap)
    canvas.translate(0f, out)
    val left = (width - pillW) / 2
    val top = m
    val pill = RectF(left + d / 2, top + d / 2, left + pillW - d / 2, top + PILL * d - d / 2)
    val radius = PILL * d / 2
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL; setShadowLayer(1.5f * d, 0f, d, SHADOW) })
    val cy = top + PILL * d / 2
    if (town.kind != TownKind.Town) band(canvas, town.kind, mark, pill, radius, bandW, cy, d)
    val edge = when (town.kind) { TownKind.Town -> LINE; TownKind.Beach -> SHORE; TownKind.SkiArea -> SLOPE.first() }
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
    name(canvas, name, nameW, namePaint, width, d)
    if (kept) Marks.badge(canvas, pill.right - 2.5f * d, pill.top + 1.5f * d, 9.5f * d, d)
    return bitmap
  }

  /** Where the water stands on the band for the third of the range the tide is in: the middle of that third. */
  private val THIRD = mapOf("low" to 1.0 / 6, "mid" to 1.0 / 2, "high" to 5.0 / 6)
  private val SIGNS by lazy {
    mapOf(
      "good" to PathParser.createPathFromPathData("M4.2 8.4l2.6 2.7 5-5.8"),
      "possible" to PathParser.createPathFromPathData("M3.8 9.2c1.5-2.4 2.9-2.4 4.2-1.2s2.7 1.2 4.2-1.2"),
      "poor" to PathParser.createPathFromPathData("M5.2 5.2l5.6 5.6M10.8 5.2l-5.6 5.6"),
    )
  }
  /** The side of the sign of a verdict, and the height of the line that says how many beaches a pill stands for, dp. */
  private const val SIGN = 17f
  private const val COUNT = 12f

  private fun toneOf(verdict: String?): Int? =
    when (verdict) {
      "good" -> P.green.toArgb()
      "possible" -> P.yellow.toArgb()
      "poor" -> P.red.toArgb()
      else -> null
    }

  private fun tideOf(pin: MapPin): TideMark? = THIRD[pin.stage]?.let { full -> pin.tide?.let { TideMark(full, it == "rising", 0) } }

  private fun figures(d: Float) = paint(13.5f * d, Typeface.DEFAULT_BOLD, INK)

  private fun names(d: Float) = paint(11.5f * d, medium, INK)

  private fun counts(d: Float) = paint(10.5f * d, medium, P.t2.toArgb())

  private fun shortName(name: String, p: TextPaint, d: Float) = TextUtils.ellipsize(name, p, 140 * d, TextUtils.TruncateAt.END).toString()

  /** The width of the pill of a beach of the sea, dp: its band, the way of the swell, the figures, the way of the wind, the sign. */
  private fun spotWidth(pin: MapPin, d: Float): Float {
    var w = 3f + TownPicker.bandWidth(TownKind.Beach, tideOf(pin) != null) + 5
    if (pin.swellFrom != null) w += 11 + 2
    pin.text?.let { w += figures(d).measureText(it) / d }
    if (pin.windFrom != null) w += 3 + 11
    return w + if (toneOf(pin.verdict) != null) (if (pin.text != null) 5 else 0) + SIGN + 5 else 6f
  }

  /** The room of the pill of a beach of the sea with its name, dp, or that of the followed place it is the pill of too, and its star. */
  fun spotRoom(pill: SpotPill, density: Float): PillRoom {
    val names = names(density)
    val out = if (pill.mine) STAR_OUT else 0f
    val name = listOfNotNull(pill.name, pill.followed?.let { KeptPills.pillName(it.place.label) }).maxOf { names.measureText(shortName(it, names, density)) }
    val widest = max(spotWidth(pill.pin, density) + (if (pill.mine) STAR_GAP else 0f) + 2 * out, name / density)
    return PillRoom(widest + 2 * MARGIN, MARGIN + PILL + 1 + NAME - TownPicker.POINT_FROM_BOTTOM + out, OFFSET + if (pill.count != null) COUNT else 0f)
  }

  /** The room of the pill of a town [width] dp wide, and that of a followed place. */
  fun townRoom(width: Float, kept: Boolean) = PillRoom(width, MARGIN + PILL + 1 + NAME - TownPicker.POINT_FROM_BOTTOM + if (kept) STAR_OUT else 0f, OFFSET)

  /** How far under the point the bottom of the picture of a pill that says how many beaches it stands for is, dp. */
  const val COUNTED_OFFSET = OFFSET + COUNT

  /**
   * The pill of a beach of the sea, as the site's (`spotPillHtml`): the band of a beach, the sea as high on the sand as the tide is, the
   * figures of the hour for the activity chosen, the sign of the verdict in its colour, the name under it, and under the name how many
   * beaches it stands for ([count], in words).
   */
  fun spot(shown: SpotShown, count: String?, density: Float, densityDpi: Int): Bitmap {
    val d = density
    val pin = shown.pill.pin
    val names = names(d)
    val name = shortName(shown.name, names, d)
    val nameW = names.measureText(name)
    val m = MARGIN * d
    val out = if (shown.star) STAR_OUT * d else 0f
    // The star leaves the sign its own corner.
    val gap = if (shown.star) STAR_GAP else 0f
    val pillW = (spotWidth(pin, d) + gap) * d
    val height = ceil((PILL + 1 + NAME + if (count != null) COUNT else 0f) * d + 2 * m + out).toInt()
    val bitmap = blank(max(pillW + 2 * out, nameW) + 2 * m, height, densityDpi)
    val canvas = Canvas(bitmap)
    canvas.translate(0f, out)
    val left = (bitmap.width - pillW) / 2
    val pill = RectF(left + d / 2, m + d / 2, left + pillW - d / 2, m + PILL * d - d / 2)
    val radius = PILL * d / 2
    val cy = m + PILL * d / 2
    val tide = tideOf(pin)
    val tone = toneOf(pin.verdict)
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL; setShadowLayer(1.5f * d, 0f, d, SHADOW) })
    val bandW = TownPicker.bandWidth(TownKind.Beach, tide != null)
    band(canvas, TownKind.Beach, PlaceMark(tide = tide), pill, radius, bandW, cy, d)
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tone ?: P.t3.toArgb(); style = Paint.Style.STROKE; strokeWidth = (if (tone != null) 1.5f else 1f) * d }
    if (tone == null) edge.pathEffect = DashPathEffect(floatArrayOf(3 * d, 2 * d), 0f)
    canvas.drawRoundRect(pill, radius, radius, edge)
    var x = left + (3f + bandW + 5) * d
    pin.swellFrom?.let {
      glyph(canvas, ARROW, 16f, 16f, x, cy, d, P.rain.toArgb(), it + 180f)
      x += (11 + 2) * d
    }
    pin.text?.let { x = write(canvas, it, figures(d), x, cy) }
    pin.windFrom?.let { glyph(canvas, ARROW, 16f, 16f, x + 3 * d, cy, d, INK, it + 180f) }
    if (tone != null) sign(canvas, pin.verdict, left + pillW - (5 + gap + SIGN / 2) * d, cy, d)
    name(canvas, name, nameW, names, bitmap.width, d)
    if (count != null) {
      val small = counts(d)
      name(canvas, count, small.measureText(count), small, bitmap.width, d, down = NAME / 2 + COUNT / 2)
    }
    if (shown.star) Marks.badge(canvas, pill.right - 2.5f * d, pill.top + 1.5f * d, 9.5f * d, d)
    return bitmap
  }

  /** The sign of a [verdict] in its colour, its middle at ([cx], [cy]): by its shape as well as by its colour; false when there is none. */
  fun sign(canvas: Canvas, verdict: String?, cx: Float, cy: Float, d: Float): Boolean {
    val tone = toneOf(verdict) ?: return false
    val k = SIGN / 16f * d
    canvas.drawCircle(cx, cy, SIGN / 2 * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = tone })
    canvas.save()
    canvas.translate(cx - 8 * k, cy - 8 * k)
    canvas.scale(k, k)
    canvas.drawPath(SIGNS.getValue(verdict!!), line(SURFACE, 2.2f))
    canvas.restore()
    return true
  }

  private fun blank(width: Float, height: Int, densityDpi: Int): Bitmap =
    Bitmap.createBitmap(ceil(width).toInt(), height, Bitmap.Config.ARGB_8888).apply { density = densityDpi }

  /** The [name] under the pill, in the middle of the picture, haloed to read on any background; [down]: how far under its place, dp. */
  private fun name(canvas: Canvas, name: String, nameW: Float, paint: TextPaint, width: Int, d: Float, down: Float = 0f) {
    val y = (MARGIN + PILL + 1 + down) * d + NAME * d / 2 - (paint.ascent() + paint.descent()) / 2
    val x = (width - nameW) / 2
    canvas.drawText(name, x, y, TextPaint(paint).apply { color = SURFACE; style = Paint.Style.STROKE; strokeWidth = 3f * d; strokeJoin = Paint.Join.ROUND })
    canvas.drawText(name, x, y, paint)
  }

  /** The band of a beach or of a ski area over the left end of its [pill], [width] dp wide, with what [mark] says of the place. */
  private fun band(canvas: Canvas, kind: TownKind, mark: PlaceMark?, pill: RectF, radius: Float, width: Float, cy: Float, d: Float) {
    val right = pill.left + width * d
    /** The left end of the pill between [top] and [bottom], in one colour or shaded down from [top]. */
    fun fill(top: Float, bottom: Float, vararg colours: Int) {
      canvas.save()
      canvas.clipRect(pill.left - d, top, right, bottom)
      canvas.drawRoundRect(
        pill,
        radius,
        radius,
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          if (colours.size > 1) shader = LinearGradient(0f, top, 0f, bottom, colours, null, Shader.TileMode.CLAMP) else color = colours[0]
        },
      )
      canvas.restore()
    }
    val bottom = pill.bottom + d
    // The marks are 3 dp right of the middle, where the round end leaves its room.
    if (kind == TownKind.SkiArea) {
      fill(pill.top - d, bottom, *SLOPE)
      peaks(canvas, mark?.snow, pill.left + (3 + (width - 3 - 22) / 2) * d, cy, d)
      return
    }
    val tide = mark?.tide
    if (tide == null) {
      fill(pill.top - d, bottom, STILL)
      flag(canvas, pill.left + (3 + (width - 3 - 14) / 2) * d, cy, d)
      return
    }
    val surface = pill.bottom - pill.height() * water(tide)
    fill(pill.top - d, bottom, *SAND)
    fill(surface, bottom, *SEA)
    fill(surface, surface + 2 * d, FOAM)
    val x = pill.left + (3 + (width - 3 - 14 - 1 - 13) / 2) * d
    flag(canvas, x, cy, d)
    canvas.save()
    if (!tide.rising) canvas.rotate(180f, x + (14 + 1 + 6.5f) * d, cy)
    canvas.translate(x + (14 + 1) * d, cy - 9 * d)
    canvas.scale(d, d)
    canvas.drawPath(WAY, line(EDGE, 5f))
    canvas.drawPath(WAY, line(WHITE, 2.5f))
    canvas.restore()
  }

  private fun flag(canvas: Canvas, x: Float, cy: Float, d: Float) {
    canvas.save()
    canvas.translate(x, cy - 8 * d)
    canvas.scale(d, d)
    canvas.drawPath(POLE, line(EDGE, 3.6f))
    canvas.drawPath(CLOTH, line(EDGE, 2.4f))
    canvas.drawPath(POLE, line(WHITE, 1.8f))
    canvas.drawPath(CLOTH, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE })
    canvas.restore()
  }

  private fun peaks(canvas: Canvas, snow: SnowMark?, x: Float, cy: Float, d: Float) {
    val k = 22f / 21.5f * d
    canvas.save()
    canvas.translate(x, cy - 8 * k)
    canvas.scale(k, k)
    val fill = snow?.fill
    if (fill == null) {
      canvas.drawPath(PEAKS, line(UNKNOWN, 1.3f).apply { strokeCap = Paint.Cap.BUTT; pathEffect = DashPathEffect(floatArrayOf(2.2f, 1.6f), 0f) })
    } else {
      canvas.drawPath(PEAKS, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ROCK })
      canvas.drawPath(PEAKS, line(WHITE, 1f))
      canvas.save()
      canvas.clipRect(0f, 0f, 21.5f, snowLine(fill))
      canvas.drawPath(PEAKS, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = WHITE })
      canvas.restore()
      canvas.drawPath(RIDGE, line(SLOPE.last(), 0.9f))
    }
    canvas.restore()
  }

  private fun line(colour: Int, width: Float) =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = colour
      style = Paint.Style.STROKE
      strokeWidth = width
      strokeCap = Paint.Cap.ROUND
      strokeJoin = Paint.Join.ROUND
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

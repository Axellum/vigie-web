package fr.auxfilsdesidees.vigie.ui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.graphics.Typeface
import android.util.DisplayMetrics
import androidx.core.graphics.toColorInt
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.MapPin
import fr.auxfilsdesidees.vigie.data.MapWeather
import fr.auxfilsdesidees.vigie.data.PortSide
import fr.auxfilsdesidees.vigie.data.Radar
import fr.auxfilsdesidees.vigie.data.RadarFrame
import fr.auxfilsdesidees.vigie.data.RouteRiskLevel
import fr.auxfilsdesidees.vigie.data.RouteSample
import fr.auxfilsdesidees.vigie.data.RouteSegment
import fr.auxfilsdesidees.vigie.data.RouteWeatherSample
import fr.auxfilsdesidees.vigie.data.SeaMap
import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownWeather
import fr.auxfilsdesidees.vigie.data.WindPoint
import fr.auxfilsdesidees.vigie.data.WindUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.WeakHashMap
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngQuad
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.all
import org.maplibre.android.style.expressions.Expression.any
import org.maplibre.android.style.expressions.Expression.color
import org.maplibre.android.style.expressions.Expression.concat
import org.maplibre.android.style.expressions.Expression.eq
import org.maplibre.android.style.expressions.Expression.get
import org.maplibre.android.style.expressions.Expression.has
import org.maplibre.android.style.expressions.Expression.literal
import org.maplibre.android.style.expressions.Expression.match
import org.maplibre.android.style.expressions.Expression.neq
import org.maplibre.android.style.expressions.Expression.not
import org.maplibre.android.style.expressions.Expression.stop
import org.maplibre.android.style.expressions.Expression.toString
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.FillLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory.circleColor
import org.maplibre.android.style.layers.PropertyFactory.circleRadius
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor
import org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth
import org.maplibre.android.style.layers.PropertyFactory.fillColor
import org.maplibre.android.style.layers.PropertyFactory.iconAllowOverlap
import org.maplibre.android.style.layers.PropertyFactory.iconAnchor
import org.maplibre.android.style.layers.PropertyFactory.iconIgnorePlacement
import org.maplibre.android.style.layers.PropertyFactory.iconImage
import org.maplibre.android.style.layers.PropertyFactory.iconOffset
import org.maplibre.android.style.layers.PropertyFactory.iconPadding
import org.maplibre.android.style.layers.PropertyFactory.iconRotate
import org.maplibre.android.style.layers.PropertyFactory.iconRotationAlignment
import org.maplibre.android.style.layers.PropertyFactory.lineCap
import org.maplibre.android.style.layers.PropertyFactory.lineColor
import org.maplibre.android.style.layers.PropertyFactory.lineDasharray
import org.maplibre.android.style.layers.PropertyFactory.lineJoin
import org.maplibre.android.style.layers.PropertyFactory.lineWidth
import org.maplibre.android.style.layers.PropertyFactory.rasterFadeDuration
import org.maplibre.android.style.layers.PropertyFactory.rasterOpacity
import org.maplibre.android.style.layers.PropertyFactory.symbolSortKey
import org.maplibre.android.style.layers.PropertyFactory.visibility
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.TransitionOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.android.style.sources.ImageSource
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import org.maplibre.android.style.sources.VectorSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.Point

/**
 * The layers the app puts over the base map, as the site's map: a pill per beach of the sea that has its room at the zoom
 * ([SpotLayout]), with its name, and none for the others. The ski areas of the activity « Ski » have a dot each, always drawn,
 * and to its left a label with their name; where two labels would touch, MapLibre keeps the one with the most lifts
 * (`symbol-sort-key` = the rank) and the dots stay; a followed one has a star in place of its dot. A followed place has a pill with
 * a star and its name. Over them, the phone's position when asked for.
 *
 * From the first to have its room to the last: the ports of the tides, the followed places and beaches, the pills of the beaches,
 * which leave theirs to the cities ([SpotsOnMap]), those of the towns' weather ([TownWeatherModel]), the names of the base map and the
 * labels of the ski areas: a name or a label a pill would cover is not written (the pill writes its own). Wind badges and the user's
 * position stay above the pills. Lower still, under the base map names so that they stay readable, sit the rain radar images, and
 * under them the picture of the tides ([TidePicture]), whose ports have a label each ([TidePins]).
 */
internal object MapLayers {
  /** The beginning of the names of the sources and the layers the app adds to a base map. */
  const val OWN = "vigie-"
  private const val PINS = "vigie-pins"
  private const val DOTS = "vigie-dots"
  private const val STARS = "vigie-stars"
  private const val LABELS = "vigie-labels"
  private const val PLACES = "vigie-places"
  private const val ME = "vigie-me"
  private const val PICKED = "vigie-picked"
  private const val WIND = "vigie-wind"
  private const val BEAKS = "vigie-wind-beaks"
  private const val BADGES = "vigie-wind-badges"
  private const val RADAR = "vigie-radar-"
  private const val TOWNS = "vigie-towns"
  private const val KEPT = "vigie-kept"
  private const val SPOTS = "vigie-spots"
  private const val SPOTS_OWN = "vigie-spots-own"
  private const val ROUTE_SEGMENTS = "vigie-route-segments"
  private const val ROUTE_SOLID = "vigie-route-solid"
  private const val ROUTE_DASHED = "vigie-route-dashed"
  private const val ROUTE_STOPS = "vigie-route-stops"
  private const val ROUTE_STOPS_LAYER = "vigie-route-stops-layer"
  private const val TIDE = "vigie-tide"
  private const val TIDE_SEA = "vigie-tide-sea"
  private const val TIDE_PORTS = "vigie-tide-ports"
  private const val TIDE_LABELS = "vigie-tide-labels"
  private const val TIDE_POINTS = "vigie-tide-points"
  /** The room of a name of the base map that a followed place takes the place of, dp. */
  private const val NAME_W = 34f
  private const val NAME_H = 14f
  /** The side of a port's point and its rim, dp. */
  private const val TIDE_POINT = 14f
  private const val STAR = "vigie-star:"
  private const val EMPTY = """{"type":"FeatureCollection","features":[]}"""

  private const val ROUTE_CALM = "#22c55e"
  private const val ROUTE_MODERATE = "#f59e0b"
  private const val ROUTE_HIGH = "#ef4444"
  private const val ROUTE_UNKNOWN = "#94a3b8"

  /** The colour of a dot without a verdict: the charter's rule grey, never a verdict's blue. */
  private const val NO_VERDICT = "#5e738c"

  /** What a touch on the map found: the pill of a beach or of a place's, a ski area, a followed place's pill, a port of the tides, a route stop, or a town named by the base map. */
  sealed interface Pick {
    /** By the id of its pill ([SpotPill.id]). */
    data class Spot(val id: String) : Pick

    data class Ski(val id: String) : Pick

    data class Followed(val key: String) : Pick

    data class Town(
      val name: String,
      val lat: Double,
      val lon: Double,
      val kind: TownKind = TownKind.Town,
      val placeId: String? = null,
    ) : Pick

    data class Wind(val id: String) : Pick

    data class RouteStop(val index: Int) : Pick

    data class Port(val id: String) : Pick
  }

  fun add(style: Style, context: Context) {
    val metrics = context.resources.displayMetrics
    style.addSource(GeoJsonSource(PINS, EMPTY))
    // The labels of the ski areas, at the bottom of the app's layers: MapLibre places the layers above first, so a label that would
    // touch a town's pill is not written.
    style.addLayer(
      SymbolLayer(LABELS, PINS)
        .withFilter(has("label"))
        .withProperties(
          iconImage(get("label")),
          iconAnchor(Property.ICON_ANCHOR_RIGHT),
          iconOffset(arrayOf(-9f, 0f)),
          iconAllowOverlap(false),
          symbolSortKey(get("rank")),
        )
    )
    // Their dots sit above their labels but below the town pills, so that they do not obscure the temperatures.
    style.addLayer(
      CircleLayer(DOTS, PINS)
        .withFilter(not(has("followed")))
        .withProperties(
          circleRadius(6.5f),
          circleColor(
            match(
              get("band"),
              color(NO_VERDICT.toColorInt()),
              *SeaMap.BAND_COLOURS.map { (band, hex) -> stop(band, color(hex.toColorInt())) }.toTypedArray(),
            )
          ),
          circleStrokeWidth(2f),
          circleStrokeColor("rgba(10, 18, 32, 0.85)"),
        )
    )
    // The towns' pills: laid out by TownPool, with nothing more around their pictures; placed by MapLibre: one over the label of a
    // port is not drawn, and a name of the base map they cover is not written. Two may touch while the map goes away: the town is kept
    // before the village. The key is the class alone: MapLibre makes a draw call for each value of it in a tile, and a call for each
    // pill took images from a map that moves.
    style.addSource(GeoJsonSource(TOWNS, EMPTY))
    style.addLayer(
      SymbolLayer(TOWNS, TOWNS)
        .withFilter(not(has("own")))
        .withProperties(
          iconImage(get("image")),
          iconAnchor(Property.ICON_ANCHOR_BOTTOM),
          iconOffset(arrayOf(0f, TownPillArt.OFFSET)),
          iconAllowOverlap(false),
          iconPadding(0f),
          symbolSortKey(get("class")),
        )
    )
    // The pills of the beaches of the sea: laid out by SpotLayout and SpotsOnMap; one over the label of a port or a followed place is
    // not drawn, and the towns, placed after them, make room. Those with a star, and the one whose sheet is open, are always drawn, over
    // the followed places' (below).
    style.addSource(GeoJsonSource(SPOTS, EMPTY))
    style.addLayer(spotLayer(SPOTS, own = false))
    // The wind's badges: the beak under its round, turned toward where the wind goes; badges placed by MapWeather.declutter.
    style.addSource(GeoJsonSource(WIND, EMPTY))
    style.addLayer(
      SymbolLayer(BEAKS, WIND)
        .withFilter(has("beak"))
        .withProperties(iconImage(get("beak")), iconRotate(get("rot")), iconRotationAlignment(Property.ICON_ROTATION_ALIGNMENT_MAP), iconAllowOverlap(true), iconIgnorePlacement(true))
    )
    style.addLayer(SymbolLayer(BADGES, WIND).withProperties(iconImage(get("badge")), iconAllowOverlap(true), iconIgnorePlacement(true)))
    style.addImages(HashMap((listOf(-1) + SeaMap.BAND_COLOURS.keys).associate { "$STAR$it" to Marks.star(SeaMap.BAND_COLOURS[it] ?: NO_VERDICT, metrics.density, metrics.densityDpi) }))
    // The pills of the followed places ([KeptPills]): always drawn, and nothing of the towns nor of the base map's names under them.
    style.addImage(TownPicker.NOTHING, Bitmap.createBitmap(ceil(NAME_W * metrics.density).toInt(), ceil(NAME_H * metrics.density).toInt(), Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi })
    style.addLayer(
      SymbolLayer(KEPT, TOWNS)
        .withFilter(has("own"))
        .withProperties(
          iconImage(get("image")),
          iconAnchor(Property.ICON_ANCHOR_BOTTOM),
          iconOffset(arrayOf(0f, TownPillArt.OFFSET)),
          iconAllowOverlap(true),
          iconIgnorePlacement(false),
          iconPadding(0f),
        )
    )
    style.addLayer(spotLayer(SPOTS_OWN, own = true))
    style.addSource(GeoJsonSource(PLACES, EMPTY))
    style.addLayer(
      SymbolLayer(PLACES, PLACES).withProperties(iconImage(get("image")), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true))
    )
    style.addLayer(
      SymbolLayer(STARS, PINS)
        .withFilter(all(has("followed"), not(has("marked"))))
        .withProperties(iconImage(concat(literal(STAR), toString(get("band")))), iconAllowOverlap(true), iconIgnorePlacement(true))
    )
    // The ports of the map of the tides: a point each, and beside it the label of those TidePins has found room for.
    style.addSource(GeoJsonSource(TIDE_PORTS, EMPTY))
    style.addLayer(
      CircleLayer(TIDE_PORTS, TIDE_PORTS).withProperties(circleRadius(4f), circleColor("#f2f6f9"), circleStrokeWidth(2f), circleStrokeColor("#121e26"))
    )
    // The room of the points, which a circle does not take: no town's pill over one, whether its port has its label or not.
    val point = ceil(TIDE_POINT * metrics.density).toInt()
    style.addImage(TIDE_POINTS, Bitmap.createBitmap(point, point, Bitmap.Config.ARGB_8888).apply { density = metrics.densityDpi })
    style.addLayer(SymbolLayer(TIDE_POINTS, TIDE_PORTS).withProperties(iconImage(TIDE_POINTS), iconAllowOverlap(true), iconIgnorePlacement(false)))
    style.addLayer(
      SymbolLayer(TIDE_LABELS, TIDE_PORTS)
        .withFilter(has("image"))
        .withProperties(
          iconImage(get("image")),
          iconAnchor(
            match(
              get("side"),
              literal(Property.ICON_ANCHOR_LEFT),
              stop(PortSide.Left.name, literal(Property.ICON_ANCHOR_RIGHT)),
              stop(PortSide.Top.name, literal(Property.ICON_ANCHOR_BOTTOM)),
              stop(PortSide.Bottom.name, literal(Property.ICON_ANCHOR_TOP)),
            )
          ),
          iconOffset(
            match(
              get("side"),
              literal(arrayOf<Any>(TidePins.GAP, 0f)),
              stop(PortSide.Left.name, literal(arrayOf<Any>(-TidePins.GAP, 0f))),
              stop(PortSide.Top.name, literal(arrayOf<Any>(0f, -TidePins.GAP))),
              stop(PortSide.Bottom.name, literal(arrayOf<Any>(0f, TidePins.GAP))),
            )
          ),
          iconAllowOverlap(true),
          // Always drawn, and counted: a town's pill, placed after them, makes room.
          iconIgnorePlacement(false),
        )
    )
    // The point picked by a long press: a yellow pin, its tip on the point.
    style.addImage(PICKED, Marks.pin(metrics.density, metrics.densityDpi))
    style.addSource(GeoJsonSource(PICKED, EMPTY))
    style.addLayer(SymbolLayer(PICKED, PICKED).withProperties(iconImage(PICKED), iconAnchor(Property.ICON_ANCHOR_BOTTOM), iconAllowOverlap(true), iconIgnorePlacement(true)))
    style.addSource(GeoJsonSource(ME, EMPTY))
    style.addLayer(
      CircleLayer(ME, ME).withProperties(circleRadius(7f), circleColor("#4b9dff"), circleStrokeWidth(3f), circleStrokeColor("#ffffff"))
    )
    // Route weather segments and clickable stops sit above hazards/radar/towns.
    style.addSource(GeoJsonSource(ROUTE_SEGMENTS, EMPTY))
    style.addLayer(
      LineLayer(ROUTE_SOLID, ROUTE_SEGMENTS)
        .withFilter(neq(get("risk"), literal("unknown")))
        .withProperties(
          lineWidth(5f),
          lineCap(Property.LINE_CAP_ROUND),
          lineJoin(Property.LINE_JOIN_ROUND),
          lineColor(
            match(
              get("risk"),
              color(ROUTE_UNKNOWN.toColorInt()),
              stop("calm", color(ROUTE_CALM.toColorInt())),
              stop("moderate", color(ROUTE_MODERATE.toColorInt())),
              stop("high", color(ROUTE_HIGH.toColorInt())),
            )
          ),
        )
    )
    style.addLayer(
      LineLayer(ROUTE_DASHED, ROUTE_SEGMENTS)
        .withFilter(eq(get("risk"), literal("unknown")))
        .withProperties(
          lineWidth(4.5f),
          lineCap(Property.LINE_CAP_ROUND),
          lineJoin(Property.LINE_JOIN_ROUND),
          lineColor(ROUTE_UNKNOWN.toColorInt()),
          lineDasharray(arrayOf(2.0f, 1.6f)),
        )
    )
    style.addSource(GeoJsonSource(ROUTE_STOPS, EMPTY))
    style.addLayer(
      CircleLayer(ROUTE_STOPS_LAYER, ROUTE_STOPS)
        .withProperties(
          circleRadius(7f),
          circleColor(
            match(
              get("risk"),
              color(ROUTE_UNKNOWN.toColorInt()),
              stop("calm", color(ROUTE_CALM.toColorInt())),
              stop("moderate", color(ROUTE_MODERATE.toColorInt())),
              stop("high", color(ROUTE_HIGH.toColorInt())),
              stop("endpoint", color("#ffc857".toColorInt())),
            )
          ),
          circleStrokeWidth(2.5f),
          circleStrokeColor("#0a1220"),
        )
    )
  }

  /** The pills of the beaches with a star or a sheet open ([own]), or the others, their point under the pill and above the name. */
  private fun spotLayer(id: String, own: Boolean) =
    SymbolLayer(id, SPOTS)
      .withFilter(eq(get("own"), literal(own)))
      .withProperties(
        iconImage(get("image")),
        iconAnchor(Property.ICON_ANCHOR_BOTTOM),
        // A pill that says how many beaches it stands for has a line more under its point.
        iconOffset(match(get("counted"), literal(arrayOf<Any>(0f, TownPillArt.OFFSET)), stop(1, literal(arrayOf<Any>(0f, TownPillArt.COUNTED_OFFSET))))),
        iconAllowOverlap(own),
        iconIgnorePlacement(false),
        iconPadding(0f),
      )

  /** Renders Lagrangian route segments and stop markers, or clears both when [segments] and [samples] are empty. */
  fun showRoute(
    style: Style,
    segments: List<RouteSegment>,
    samples: List<RouteSample>,
    weathers: List<RouteWeatherSample>,
  ) {
    if (segments.isEmpty() && samples.isEmpty()) {
      style.getSourceAs<GeoJsonSource>(ROUTE_SEGMENTS)?.setGeoJson(EMPTY)
      style.getSourceAs<GeoJsonSource>(ROUTE_STOPS)?.setGeoJson(EMPTY)
      return
    }
    val segGeoJson =
      buildJsonObject {
        put("type", "FeatureCollection")
        put(
          "features",
          buildJsonArray {
            segments.forEach { seg ->
              if (seg.points.size >= 2) {
                add(
                  buildJsonObject {
                    put("type", "Feature")
                    put(
                      "geometry",
                      buildJsonObject {
                        put("type", "LineString")
                        put(
                          "coordinates",
                          buildJsonArray {
                            seg.points.forEach { pt ->
                              add(buildJsonArray { add(JsonPrimitive(pt.lon)); add(JsonPrimitive(pt.lat)) })
                            }
                          },
                        )
                      },
                    )
                    put(
                      "properties",
                      buildJsonObject {
                        put("risk", seg.risk.wire)
                        put("partial", seg.partial)
                      },
                    )
                  }
                )
              }
            }
          },
        )
      }.toString()
    val weatherByIndex = weathers.associateBy { it.index }
    val stopsGeoJson =
      buildJsonObject {
        put("type", "FeatureCollection")
        put(
          "features",
          buildJsonArray {
            samples.forEachIndexed { idx, s ->
              val w = weatherByIndex[s.index]
              val isEndpoint = idx == 0 || idx == samples.lastIndex
              val riskLabel = w?.risk?.wire ?: if (isEndpoint) "endpoint" else RouteRiskLevel.UNKNOWN.wire
              add(
                buildJsonObject {
                  put("type", "Feature")
                  put(
                    "geometry",
                    buildJsonObject {
                      put("type", "Point")
                      put("coordinates", buildJsonArray { add(JsonPrimitive(s.lon)); add(JsonPrimitive(s.lat)) })
                    },
                  )
                  put(
                    "properties",
                    buildJsonObject {
                      put("routeIndex", s.index)
                      put("risk", riskLabel)
                    },
                  )
                }
              )
            }
          },
        )
      }.toString()
    style.getSourceAs<GeoJsonSource>(ROUTE_SEGMENTS)?.setGeoJson(segGeoJson)
    style.getSourceAs<GeoJsonSource>(ROUTE_STOPS)?.setGeoJson(stopsGeoJson)
  }

  /** The pictures of the beaches' pills drawn on each style. */
  private val spotImages = WeakHashMap<Style, MutableSet<String>>()

  /** The pills of the beaches ([SpotsOnMap]), [countOf] writing how many beaches one stands for; each picture is drawn once, off the main thread. */
  suspend fun showSpots(style: Style, shown: List<SpotShown>, context: Context, countOf: (Int) -> String) {
    val metrics = context.resources.displayMetrics
    val drawn = spotImages.getOrPut(style) { HashSet() }
    fun count(s: SpotShown) = s.pill.count?.let(countOf)
    val needed = shown.associateBy { SeaMap.spotKey(it.pill.pin, it.name, count(it), it.star) }
    val missing = needed - drawn
    val pictures =
      if (missing.isEmpty()) emptyMap()
      else withContext(Dispatchers.Default) { missing.mapValues { (_, s) -> TownPillArt.spot(s, count(s), metrics.density, metrics.densityDpi) } }
    // A newer style may have replaced this one meanwhile: MapLibre throws when it is changed.
    if (!style.isFullyLoaded) return
    if (pictures.isNotEmpty()) style.addImages(HashMap(pictures))
    drawn += pictures.keys
    style.getSourceAs<GeoJsonSource>(SPOTS)?.setGeoJson(SeaMap.spotFeatures(shown.map { s ->
      SeaMap.SpotFeature(s.pill.id, s.pill.lat, s.pill.lon, SeaMap.spotKey(s.pill.pin, s.name, count(s), s.star), counted = s.pill.count != null, own = s.own)
    }))
    if (drawn.size > KEPT_TOWN_IMAGES) {
      (drawn - needed.keys).forEach(style::removeImage)
      drawn.retainAll(needed.keys)
    }
  }

  /** The ski areas of the activity « Ski », a star on the [followed] ones but those [marked] by a pill; the label pictures not drawn yet are drawn once. */
  fun show(style: Style, pins: List<MapPin>, followed: Set<String>, marked: Set<String>, context: Context) {
    val metrics = context.resources.displayMetrics
    val missing = HashMap<String, Bitmap>()
    for (pin in pins) {
      val key = SeaMap.labelKey(pin) ?: continue
      if (key !in missing && style.getImage(key) == null) missing[key] = PinLabel.draw(pin, metrics.density, metrics.densityDpi)
    }
    if (missing.isNotEmpty()) style.addImages(missing)
    style.getSourceAs<GeoJsonSource>(PINS)?.setGeoJson(SeaMap.features(pins, followed, marked))
  }

  /** The followed places that have no pill among the towns' ([KeptPills.labelled]): a label each, with a star and the name. */
  fun showPlaces(style: Style, places: List<FollowedPlace>, context: Context) {
    if (!style.isFullyLoaded) return
    val metrics = context.resources.displayMetrics
    val missing = HashMap<String, Bitmap>()
    for (f in places) {
      val key = SeaMap.placeKey(f.place.label)
      if (key !in missing && style.getImage(key) == null) missing[key] = Marks.place(f.place.label, metrics.density, metrics.densityDpi)
    }
    if (missing.isNotEmpty()) style.addImages(missing)
    style.getSourceAs<GeoJsonSource>(PLACES)?.setGeoJson(SeaMap.placeFeatures(places))
  }

  /**
   * The rain radar: a raster layer per image drawn, under the first name of the base map. Only the image shown ([active])
   * until [preload], then all of them, the others see-through, so that the slider and the animation wait for no tile. Null
   * [radar]: none. The images of the nowcast have the zooms and the box of its own grid.
   */
  fun showRadar(style: Style, radar: Radar?, active: Long?, preload: Boolean, tiles: (RadarFrame) -> String) {
    val wanted = if (radar == null || active == null) emptyList() else radar.timeline.filter { preload || it.epoch == active }
    val keep = wanted.map { radarId(radar!!, it) }.toSet()
    style.layers.filter { it.id.startsWith(RADAR) && it.id !in keep }.forEach {
      style.removeLayer(it)
      style.removeSource(it.id)
    }
    if (radar == null) return
    val below = style.layers.firstOrNull { it is SymbolLayer && !it.id.startsWith("vigie-") }?.id ?: style.layers.firstOrNull { it.id.startsWith("vigie-") }?.id
    for (frame in wanted) {
      val id = radarId(radar, frame)
      val opacity = if (frame.epoch == active) MapWeather.RADAR_OPACITY else 0f
      val known = style.getLayerAs<RasterLayer>(id)
      if (known != null) {
        known.setProperties(rasterOpacity(opacity))
        continue
      }
      val nowcast = radar.nowcast?.takeIf { frame.forecast }
      val minZoom = nowcast?.minZoom ?: radar.minZoom
      val maxZoom = nowcast?.maxZoom ?: radar.maxZoom
      val bounds = nowcast?.bounds ?: radar.bounds
      val set =
        TileSet("2.1.0", tiles(frame)).apply {
          setMinZoom(minZoom.toFloat())
          setMaxZoom(maxZoom.toFloat())
          setBounds(bounds.west.toFloat(), bounds.south.toFloat(), bounds.east.toFloat(), bounds.north.toFloat())
        }
      style.addSource(RasterSource(id, set, 256))
      val layer = RasterLayer(id, id).withProperties(rasterOpacity(opacity), rasterFadeDuration(0f))
      layer.rasterOpacityTransition = TransitionOptions(0, 0)
      if (below != null) style.addLayerBelow(layer, below) else style.addLayer(layer)
    }
  }

  /** A layer per image; a forecast's names its run, so that the next run draws its time again rather than keep the old one. */
  private fun radarId(radar: Radar, frame: RadarFrame) =
    if (frame.forecast) "${RADAR}piaf-${radar.nowcast?.run ?: 0}-${frame.epoch}" else "$RADAR${radar.area.id}-${frame.epoch}"

  /** The pictures of the wind drawn on each style, to let go of those no longer shown when they pile up. */
  private val windImages = WeakHashMap<Style, MutableSet<String>>()

  /**
   * The wind's badges kept on screen ([MapWeather.declutter]), [radius] dp, in the [unit] chosen; each picture is drawn once.
   * Nothing on a style that is not loaded: their layout is computed away from the main thread, and another background may be
   * chosen meanwhile; MapLibre throws when the style it replaced is read. The new style gets its badges when it is there.
   */
  fun showWind(style: Style, points: List<WindPoint>, radius: Int, unit: WindUnit, context: Context) {
    if (!style.isFullyLoaded) return
    val metrics = context.resources.displayMetrics
    val drawn = windImages.getOrPut(style) { HashSet() }
    val used = HashSet<String>()
    val missing = HashMap<String, Bitmap>()
    for (p in points) {
      val badge = MapWeather.badgeKey(p, radius, unit)
      used += badge
      if (badge !in drawn && badge !in missing) missing[badge] = WindBadge.badge(p, radius, unit, metrics.density, metrics.densityDpi)
      if (p.fromDeg != null) {
        val beak = MapWeather.beakKey(p, radius)
        used += beak
        if (beak !in drawn && beak !in missing) missing[beak] = WindBadge.beak(p, radius, metrics.density, metrics.densityDpi)
      }
    }
    if (missing.isNotEmpty()) style.addImages(missing)
    drawn += missing.keys
    style.getSourceAs<GeoJsonSource>(WIND)?.setGeoJson(MapWeather.windFeatures(points, radius, unit))
    if (drawn.size > KEPT_WIND_IMAGES) {
      (drawn - used).forEach(style::removeImage)
      drawn.retainAll(used)
    }
  }

  private const val KEPT_WIND_IMAGES = 400

  /** The pictures of the towns' pills drawn on each style. */
  private val townImages = WeakHashMap<Style, MutableSet<String>>()

  /**
   * The towns' pills ([TownWeatherModel.State.pills]); none when [pills] is null or empty. Each picture is drawn once, off the main
   * thread: the map goes on moving.
   */
  suspend fun showTowns(style: Style, pills: List<TownPill>?, context: Context) {
    val metrics = context.resources.displayMetrics
    // A followed place has its label until its weather is read ([KeptPills.labelled]).
    val list = pills.orEmpty().filter { it.reading != null || it.town.kept == null }
    val drawn = townImages.getOrPut(style) { HashSet() }
    val needed = list.associateBy { TownWeather.pillKey(it.reading, it.town.name, it.town.kind, it.mark, it.town.star) }
    val missing = needed - drawn
    val pictures =
      if (missing.isEmpty()) emptyMap()
      else withContext(Dispatchers.Default) { missing.mapValues { (_, p) -> TownPillArt.draw(p.town, p.reading, p.mark, metrics.density, metrics.densityDpi) } }
    // A newer style may have replaced this one meanwhile: MapLibre throws when it is changed.
    if (!style.isFullyLoaded) return
    if (pictures.isNotEmpty()) style.addImages(HashMap(pictures))
    drawn += pictures.keys
    style.getSourceAs<GeoJsonSource>(TOWNS)?.setGeoJson(TownPicker.features(list))
    if (drawn.size > KEPT_TOWN_IMAGES) {
      (drawn - needed.keys).forEach(style::removeImage)
      drawn.retainAll(needed.keys)
    }
  }

  private const val KEPT_TOWN_IMAGES = 200

  /**
   * Under what the picture of the tides goes: the images of the radar, then the first name of the base map, both over its sea (the
   * IGN's plan has names of contour lines under its own).
   */
  private fun belowNames(style: Style): String? {
    val layers = style.layers
    val over = layers.drop(layers.indexOfLast { it is FillLayer && it.sourceLayer in SEA_LAYERS && !it.id.startsWith("vigie-") } + 1)
    return over.firstOrNull { it.id.startsWith(RADAR) }?.id
      ?: over.firstOrNull { it is SymbolLayer && !it.id.startsWith("vigie-") }?.id
      ?: over.firstOrNull { it.id.startsWith("vigie-") }?.id
  }

  /** The layers of the tiles with the sea in them: of OpenMapTiles (the dark plan and the photographs), and of the IGN's plan. */
  private val SEA_LAYERS = listOf("water", "hydro_surf")

  /** The layer of the base map its sea is drawn with; null when it has none. */
  private fun seaLayer(style: Style): FillLayer? =
    style.layers.firstNotNullOfOrNull { layer -> (layer as? FillLayer)?.takeIf { it.sourceLayer in SEA_LAYERS && !it.id.startsWith("vigie-") } }

  /**
   * Makes the sea of the base map ready for [seaOf], or lets it go. The dark plan and the photographs: only the tiles of the map's
   * own zoom are held, as MapLibre also loads the ones four zooms wider, ahead of the next move, and a coast drawn at both is cut
   * with straight strokes across its bays. The IGN's plan: its own tiles again, up to the last zoom at which they tell the sea from
   * the lakes, in a layer that shows nothing. The style must be loaded.
   */
  fun holdSea(style: Style, on: Boolean) {
    val layer = seaLayer(style) ?: return
    if (layer.sourceLayer == "water") {
      style.getSourceAs<VectorSource>(layer.sourceId)?.prefetchZoomDelta = if (on) 0 else null
    } else if (!on) {
      style.removeLayer(TIDE_SEA)
      style.removeSource(TIDE_SEA)
    } else if (style.getSource(TIDE_SEA) == null) {
      val tiles = TileSet("2.1.0", SeaMap.PLAN_IGN_TILES).apply { maxZoom = SeaMap.PLAN_IGN_SEA_ZOOM.toFloat() }
      style.addSource(VectorSource(TIDE_SEA, tiles).apply { prefetchZoomDelta = 0 })
      style.addLayerAt(FillLayer(TIDE_SEA, TIDE_SEA).withSourceLayer("hydro_surf").withFilter(IGN_SEA).withProperties(fillColor(Color.TRANSPARENT)), 0)
    }
  }

  /** The sea and the foreshore of the IGN's plan. */
  private val IGN_SEA
    get() = any(eq(get("symbo"), literal("ZONE_MARINE")), eq(get("symbo"), literal("ZONE_D_ESTRAN")))

  /** The sea of the base map in view, as its own tiles draw it, for the shores of the map of the tides; null when it has none. */
  fun seaOf(style: Style): List<Feature>? {
    val layer = seaLayer(style) ?: return null
    return if (layer.sourceLayer == "water")
      style.getSourceAs<VectorSource>(layer.sourceId)?.querySourceFeatures(arrayOf("water"), eq(get("class"), literal("ocean")))
    else style.getSourceAs<VectorSource>(TIDE_SEA)?.querySourceFeatures(arrayOf("hydro_surf"), IGN_SEA)
  }

  /** The picture of the tides ([TidePicture]) over the stretch of the map it covers, under the names of the base map. */
  fun showTidePicture(style: Style, picture: Bitmap, frame: TideFrame) {
    val quad =
      LatLngQuad(
        LatLng(frame.north, frame.west),
        LatLng(frame.north, frame.east),
        LatLng(frame.south, frame.east),
        LatLng(frame.south, frame.west),
      )
    val source = style.getSourceAs<ImageSource>(TIDE)
    if (source == null) style.addSource(ImageSource(TIDE, quad, picture))
    else {
      source.setCoordinates(quad)
      source.setImage(picture)
    }
    val layer = style.getLayer(TIDE)
    if (layer != null) {
      layer.setProperties(visibility(Property.VISIBLE))
      return
    }
    val made = RasterLayer(TIDE, TIDE).withProperties(rasterFadeDuration(0f))
    val below = belowNames(style)
    if (below != null) style.addLayerBelow(made, below) else style.addLayer(made)
  }

  fun hideTidePicture(style: Style) {
    if (style.isFullyLoaded) style.getLayer(TIDE)?.setProperties(visibility(Property.NONE))
  }

  /** Nothing of the tides on the map. */
  fun hideTide(style: Style) {
    if (!style.isFullyLoaded) return
    hideTidePicture(style)
    if (tidePins[style].isNullOrEmpty()) return
    tidePins[style] = emptyList()
    style.getSourceAs<GeoJsonSource>(TIDE_PORTS)?.setGeoJson(EMPTY)
  }

  /** The labels of the ports now on each style, and the pictures drawn on it. */
  private val tidePins = WeakHashMap<Style, List<String>>()
  private val tideImages = WeakHashMap<Style, MutableSet<String>>()

  /** The ports of the map of the tides: a point each, and beside it the label of those that have room for one. */
  fun showTidePins(style: Style, pins: List<TidePin>, metrics: DisplayMetrics) {
    val key = pins.map { "${it.place.port.id}|${it.place.side}|${it.image}" }
    if (tidePins[style].orEmpty() == key) return
    tidePins[style] = key
    val drawn = tideImages.getOrPut(style) { HashSet() }
    val missing = HashMap<String, Bitmap>()
    for (pin in pins) pin.image?.let { if (it !in drawn && it !in missing) missing[it] = pin.draw() }
    if (missing.isNotEmpty()) style.addImages(missing)
    drawn += missing.keys
    val geoJson =
      buildJsonObject {
        put("type", "FeatureCollection")
        put(
          "features",
          buildJsonArray {
            for (pin in pins) {
              add(
                buildJsonObject {
                  put("type", "Feature")
                  put(
                    "geometry",
                    buildJsonObject {
                      put("type", "Point")
                      put("coordinates", buildJsonArray { add(JsonPrimitive(pin.place.port.lon)); add(JsonPrimitive(pin.place.port.lat)) })
                    },
                  )
                  put(
                    "properties",
                    buildJsonObject {
                      put("port", pin.place.port.id)
                      pin.image?.let {
                        put("image", it)
                        put("side", pin.place.side!!.name)
                      }
                    },
                  )
                }
              )
            }
          },
        )
      }.toString()
    style.getSourceAs<GeoJsonSource>(TIDE_PORTS)?.setGeoJson(geoJson)
    if (drawn.size > KEPT_TIDE_IMAGES) {
      val used = pins.mapNotNull { it.image }.toSet()
      (drawn - used).forEach(style::removeImage)
      drawn.retainAll(used)
    }
  }

  private const val KEPT_TIDE_IMAGES = 200

  /** The pin of the point picked on the map by a long press; none for null. */
  fun showPicked(style: Style, at: Pair<Double, Double>?) {
    style.getSourceAs<GeoJsonSource>(PICKED)?.setGeoJson(at?.let { (lat, lon) -> """{"type":"Point","coordinates":[$lon,$lat]}""" } ?: EMPTY)
  }

  /** The phone's position, a blue dot (it never leaves the phone). */
  fun showMe(style: Style, lat: Double, lon: Double) {
    style.getSourceAs<GeoJsonSource>(ME)?.setGeoJson("""{"type":"Point","coordinates":[$lon,$lat]}""")
  }

  /**
   * What lies under a touch at [at] (screen pixels), within [slop] pixels: a beach's pill first, then a followed place, then
   * a town the base map names ([townLayers], [SeaMap.townLayers]); null on the sea or the land alone.
   */
  fun pick(map: MapLibreMap, townLayers: List<String>, at: PointF, slop: Float): Pick? {
    val box = RectF(at.x - slop, at.y - slop, at.x + slop, at.y + slop)
    map.queryRenderedFeatures(box, ROUTE_STOPS_LAYER).firstNotNullOfOrNull {
      if (it.hasProperty("routeIndex")) it.getNumberProperty("routeIndex").toInt() else null
    }?.let { return Pick.RouteStop(it) }
    map.queryRenderedFeatures(at, TIDE_LABELS).firstNotNullOfOrNull { it.getStringProperty("port") }?.let { return Pick.Port(it) }
    map.queryRenderedFeatures(box, TIDE_PORTS).firstNotNullOfOrNull { it.getStringProperty("port") }?.let { return Pick.Port(it) }
    map.queryRenderedFeatures(box, STARS).firstNotNullOfOrNull { it.getStringProperty("id") }?.let { return Pick.Ski(it) }
    map.queryRenderedFeatures(at, SPOTS_OWN, SPOTS).firstNotNullOfOrNull { it.getStringProperty("id") }?.let { return Pick.Spot(it) }
    map.queryRenderedFeatures(box, PLACES, KEPT).firstNotNullOfOrNull { if (it.hasProperty("key")) it.getStringProperty("key") else null }?.let { return Pick.Followed(it) }
    map.queryRenderedFeatures(box, BADGES).firstNotNullOfOrNull { it.getStringProperty("id") }?.let { return Pick.Wind(it) }
    // A direct hit on a town pill wins over the dots hidden beneath it, while nearby dots keep their touch slop.
    fun pickTown(features: List<Feature>): Pick.Town? =
      features.firstNotNullOfOrNull { f ->
        val name = if (f.hasProperty("name")) f.getStringProperty("name") else null
        if (name == null || !f.hasProperty("lat") || !f.hasProperty("lon")) null
        else {
          val kind = if (f.hasProperty("kind")) TownKind.of(f.getStringProperty("kind")) else TownKind.Town
          val placeId = if (f.hasProperty("placeId")) f.getStringProperty("placeId")?.takeIf { it.isNotBlank() } else null
          Pick.Town(name, f.getNumberProperty("lat").toDouble(), f.getNumberProperty("lon").toDouble(), kind, placeId)
        }
      }
    pickTown(map.queryRenderedFeatures(at, TOWNS))?.let { return it }
    map.queryRenderedFeatures(box, SPOTS_OWN, SPOTS).firstNotNullOfOrNull { it.getStringProperty("id") }?.let { return Pick.Spot(it) }
    map.queryRenderedFeatures(box, DOTS, LABELS).firstNotNullOfOrNull { it.getStringProperty("id") }?.let { return Pick.Ski(it) }
    // A town's pill within touch slop: its sheet, as a touch on its name.
    pickTown(map.queryRenderedFeatures(box, TOWNS))?.let { return it }
    if (townLayers.isEmpty()) return null
    return map.queryRenderedFeatures(box, *townLayers.toTypedArray()).firstNotNullOfOrNull { f ->
      val point = f.geometry() as? Point ?: return@firstNotNullOfOrNull null
      val kind = if (f.hasProperty("class")) f.getStringProperty("class") else null
      if (kind != null && kind !in SeaMap.TOWN_CLASSES) return@firstNotNullOfOrNull null
      // The IGN breaks a long name over two lines.
      val name = SeaMap.TOWN_NAMES.firstNotNullOfOrNull { k -> if (f.hasProperty(k)) f.getStringProperty(k)?.replace(SPACES, " ")?.trim()?.takeIf { it.isNotBlank() } else null }
      name?.let { Pick.Town(it, point.latitude(), point.longitude()) }
    }
  }

  private val SPACES = Regex("\\s+")
}

/** The marks of the followed spots and places, drawn at the screen's density, which MapLibre reads from the bitmap. */
internal object Marks {
  private val INK = "#F20A1220".toColorInt()
  private val FILL = "#EB0D161E".toColorInt()
  private val BORDER = "#479FD3F5".toColorInt()
  private val TEXT = "#F6F8FB".toColorInt()
  private val ACCENT = "#FFC857".toColorInt()

  /** A five-pointed star [size] dp wide in the blue of a verdict ([hex]), outlined in the app's yellow so it reads as « suivi ». */
  fun star(hex: String, density: Float, densityDpi: Int, size: Float = 20f): Bitmap {
    val px = ceil(size * density).toInt()
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    bitmap.density = densityDpi
    val canvas = Canvas(bitmap)
    val path = starPath(px / 2f, px / 2f, px / 2f - 1.5f * density)
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeWidth = 3.5f * density; strokeJoin = Paint.Join.ROUND })
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = hex.toColorInt() })
    canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT; style = Paint.Style.STROKE; strokeWidth = 1.6f * density; strokeJoin = Paint.Join.ROUND })
    return bitmap
  }

  /** The mark of a followed place, a dark star in a yellow round of radius [r] at ([cx], [cy]): at the corner of its pill. */
  fun badge(canvas: Canvas, cx: Float, cy: Float, r: Float, density: Float) {
    canvas.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK })
    canvas.drawCircle(cx, cy, r - 1.5f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT })
    canvas.drawPath(starPath(cx, cy + 0.3f * density, r * 0.62f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK })
  }

  /** The point picked by a long press: a yellow map pin with a dark ring and a dark eye, its tip at the bottom middle. */
  fun pin(density: Float, densityDpi: Int): Bitmap {
    val d = density
    val w = 30f * d
    val h = 38f * d
    val bitmap = Bitmap.createBitmap(ceil(w).toInt(), ceil(h).toInt(), Bitmap.Config.ARGB_8888)
    bitmap.density = densityDpi
    val canvas = Canvas(bitmap)
    val cx = w / 2
    val r = 12f * d
    val cy = r + 2f * d
    // A round head and two sides that meet at the tip.
    val body = Path().apply {
      addCircle(cx, cy, r, Path.Direction.CW)
      moveTo(cx - r * 0.86f, cy + r * 0.5f)
      lineTo(cx, h - 1.5f * d)
      lineTo(cx + r * 0.86f, cy + r * 0.5f)
      close()
    }
    canvas.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeWidth = 3f * d; strokeJoin = Paint.Join.ROUND })
    canvas.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT })
    canvas.drawCircle(cx, cy, 4.5f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK })
    return bitmap
  }

  /** The room of [place] for a [name], dp. */
  fun placeRoom(name: String, density: Float): PillRoom {
    val words = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f * density; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    return PillRoom(33f + words.measureText(name) / density, up = 29f, down = 0f)
  }

  /** A followed place: a dark pill with a yellow star and its [name], its point at the middle of its bottom edge. */
  fun place(name: String, density: Float, densityDpi: Int): Bitmap {
    val d = density
    val words =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT
        textSize = 13f * d
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      }
    val height = 24f * d
    val pad = 8f * d
    val star = 12f * d
    val gap = 5f * d
    val textWidth = words.measureText(name)
    val width = pad + star + gap + textWidth + pad
    // A small tip under the pill points at the place.
    val tip = 5f * d
    val bitmap = Bitmap.createBitmap(ceil(width).toInt(), ceil(height + tip).toInt(), Bitmap.Config.ARGB_8888)
    bitmap.density = densityDpi
    val canvas = Canvas(bitmap)
    val half = d / 2
    val pill = RectF(half, half, width - half, height - half)
    val radius = height / 2
    val body = Path().apply {
      addRoundRect(pill, radius, radius, Path.Direction.CW)
      moveTo(width / 2 - tip, height - half - 0.5f)
      lineTo(width / 2, height + tip - half)
      lineTo(width / 2 + tip, height - half - 0.5f)
      close()
    }
    canvas.drawPath(body, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL })
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = BORDER })
    canvas.drawPath(starPath(pad + star / 2, height / 2, star / 2), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT })
    val metrics = words.fontMetrics
    canvas.drawText(name, pad + star + gap, height / 2 - (metrics.ascent + metrics.descent) / 2, words)
    return bitmap
  }

  private fun starPath(cx: Float, cy: Float, outer: Float): Path {
    val inner = outer * 0.45f
    return Path().apply {
      for (k in 0 until 10) {
        val r = if (k % 2 == 0) outer else inner
        val a = Math.toRadians(-90.0 + k * 36.0)
        val x = cx + (r * cos(a)).toFloat()
        val y = cy + (r * sin(a)).toFloat()
        if (k == 0) moveTo(x, y) else lineTo(x, y)
      }
      close()
    }
  }
}
/**
 * The label of a pin, drawn as the site draws it (`.epingle` of the sketches, the pins of `/sea`): a dark pill with the dot
 * of the verdict, the figures in white, for the kite and the boat an arrow where the wind blows, and the way the tide goes
 * in yellow. Drawn at the screen's density, which MapLibre reads from the bitmap.
 */
internal object PinLabel {
  private val FILL = "#EB0D161E".toColorInt()
  private val BORDER = "#479FD3F5".toColorInt()
  private val TEXT = "#F6F8FB".toColorInt()
  private val TIDE = "#FFC857".toColorInt()

  fun draw(pin: MapPin, density: Float, densityDpi: Int): Bitmap {
    val text = pin.text.orEmpty()
    val d = density
    val words =
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = TEXT
        textSize = 13f * d
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
      }
    val height = 24f * d
    val padLeft = 6f * d
    val padRight = 9f * d
    val dot = 10f * d
    val gap = 5f * d
    val arrow = 10f * d
    val arrows = listOfNotNull(pin.windFrom?.let { (it + 180f) to TEXT }, pin.tide?.let { (if (it == "rising") 0f else 180f) to TIDE })
    val textWidth = words.measureText(text)
    val width = padLeft + dot + gap + textWidth + arrows.size * (gap + arrow) + padRight
    val bitmap = Bitmap.createBitmap(ceil(width).toInt(), ceil(height).toInt(), Bitmap.Config.ARGB_8888)
    bitmap.density = densityDpi
    val canvas = Canvas(bitmap)
    val half = d / 2
    val pill = RectF(half, half, width - half, height - half)
    val radius = height / 2
    canvas.drawRoundRect(pill, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = FILL })
    canvas.drawRoundRect(
      pill,
      radius,
      radius,
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = d
        color = BORDER
      },
    )
    val band = SeaMap.BAND_COLOURS[SeaMap.band(pin.verdict)] ?: "#5e738c"
    canvas.drawCircle(padLeft + dot / 2, height / 2, dot / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = band.toColorInt() })
    val metrics = words.fontMetrics
    val x = padLeft + dot + gap
    canvas.drawText(text, x, height / 2 - (metrics.ascent + metrics.descent) / 2, words)
    var ax = x + textWidth + gap + arrow / 2
    arrows.forEach { (angle, colour) ->
      drawArrow(canvas, ax, height / 2, arrow, angle, colour, 1.8f * d)
      ax += gap + arrow
    }
    return bitmap
  }

  /**
   * The site's arrow (`M8 13V3M4 7l4-4 4 4`), [size] high, centred on ([cx], [cy]), pointing up turned by [angle] degrees
   * clockwise: the wind where it blows to (its direction + 180°), the tide up when it rises.
   */
  private fun drawArrow(canvas: Canvas, cx: Float, cy: Float, size: Float, angle: Float, colour: Int, stroke: Float) {
    val top = cy - size / 2
    val back = top + size * 0.45f
    val path =
      Path().apply {
        moveTo(cx, cy + size / 2)
        lineTo(cx, top)
        moveTo(cx - size * 0.4f, back)
        lineTo(cx, top)
        lineTo(cx + size * 0.4f, back)
      }
    canvas.save()
    canvas.rotate(angle, cx, cy)
    canvas.drawPath(
      path,
      Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = stroke
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = colour
      },
    )
    canvas.restore()
  }
}

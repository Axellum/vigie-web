package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.ui.Units
import java.math.BigDecimal
import java.math.RoundingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/**
 * The base maps of the sea map (the sketches chosen by the author on 28/11/2026): the site's dark plan (OpenFreeMap, the
 * whole world) at first, the IGN's plan and its photographs as options (France and its overseas departments). [id] is
 * what the phone keeps of the choice.
 */
enum class MapBackground(val id: String) {
  Dark("dark"),
  PlanIgn("plan-ign"),
  PhotoIgn("photo-ign");

  companion object {
    /** The background kept on the phone; the dark plan for anything else. */
    fun of(id: String?): MapBackground = entries.firstOrNull { it.id == id } ?: Dark
  }
}

/** The activities of the map: four sea activities (the site's `/sea` page) plus ski areas (`/v1/ski/areas`). */
enum class MapActivity(val id: String) {
  Surf("surf"),
  Kite("kite"),
  Boat("boat"),
  ShoreFishing("shore_fishing"),
  Ski("ski"),
}

/**
 * A pin of the sea map: a spot that can be judged for the activity chosen, its verdict and the few figures of the current
 * hour that activity is judged on, with the way the tide goes.
 */
data class MapPin(
  val id: String,
  val name: String,
  val place: String?,
  val lat: Double,
  val lon: Double,
  /** good, possible, poor; null when the API could not judge it. */
  val verdict: String?,
  /** 0 good, 1 possible, 2 poor, 3 no verdict: where two pins would touch, the lower is kept. */
  val rank: Int,
  /** The figures of the hour: `2,5 m · 12 s`, `26 km/h`, `tiers bas`; null when the API gave none. */
  val text: String?,
  /** rising or falling, on every spot the tide model reaches; null elsewhere. */
  val tide: String?,
  /**
   * Where the wind of the hour comes from, in degrees, for the kite and the boat (whose figure is the wind), as the site's
   * arrow after the speed; to 15° (a few pictures for the whole coast, the same arrow to the eye). Null otherwise.
   */
  val windFrom: Int? = null,
  /** Where the swell comes from, in degrees, for the surf, to 15° too; null otherwise. */
  val swellFrom: Int? = null,
  /** The third of the range the tide is in: low, mid, high; null where the API does not say. */
  val stage: String? = null,
  /** The start of the hour [tide] and [stage] were read for (epoch seconds), null without a tide: [SeaTurns.follow] takes them on from there. */
  val tideHour: Long? = null,
  /** [text] is the word of [stage] (shore fishing), and follows it. */
  val textIsThird: Boolean = false,
  /** When [verdict] is, for the sheet to say it; null for a ski area. */
  val judged: PillVerdict? = null,
)

/**
 * The verdict of a pill for the [activity] of the map: the best of the daylight hours of the 24 that follow [madeUtc], when the API made it,
 * and its longest run of hours, from [startUtc] to [endUtc] (excluded), none for a `poor`.
 */
data class PillVerdict(val activity: String, val verdict: String?, val startUtc: Long?, val endUtc: Long?, val madeUtc: Long?)

/**
 * The sea map of the app, as the site's (`src/lib/sea/map.ts` of vigie-web, page `/sea`): one pin per spot that can be
 * judged for the activity chosen, in the blue of its verdict, with the figures of the current hour (the swell for the surf,
 * the wind for the kite and the boat, the tide for shore fishing) and the way the tide goes. The verdicts are the API's
 * (`/v1/activities/overview`), the figures of the hour too (`/v1/surf/overview`, joined by the spot's id); a figure the
 * API did not give is left out, never guessed. Nothing here is for safety.
 *
 * The base map is the site's dark style (`/data/basemap/dark.json`, OpenFreeMap), with the site's two changes: the names
 * in French where the tiles have them, and its own land and water.
 */
object SeaMap {
  /** The site's `--map-land` and `--map-water` of the dark theme (`src/app.css`). */
  const val LAND = "#202f40"
  const val WATER = "#091726"

  /** The blue ramp of the site's surf map, dark theme (`--surf-q0` to `--surf-q3`): the verdict's band, -1 without one. */
  val BAND_COLOURS = mapOf(0 to "#2a3b46", 1 to "#2f6185", 2 to "#4f97c9", 3 to "#9fd3f5")

  /** The band of a verdict (`BAND` of the site): good 3, possible 2, poor 0, none -1. */
  fun band(verdict: String?): Int =
    when (verdict) {
      "good" -> 3
      "possible" -> 2
      "poor" -> 0
      else -> -1
    }

  private fun rank(verdict: String?): Int =
    when (verdict) {
      "good" -> 0
      "possible" -> 1
      "poor" -> 2
      else -> 3
    }

  /**
   * One pin per spot of the overview whose [activity] is available, with the figures of its current hour when the surf
   * overview has the spot (without it, the pins keep their verdict and nothing else). A spot without a point is left out.
   */
  fun pins(overview: String, surf: String?, activity: MapActivity): List<MapPin> {
    if (activity == MapActivity.Ski) return emptyList()
    val now: Map<String, JsonObject> =
      surf?.let { text ->
        runCatching {
            Json.parseToJsonElement(text).obj()["spots"].arr().mapNotNull { it.objOrNull() }.mapNotNull { s ->
              val id = s["id"].str() ?: return@mapNotNull null
              s["now"].objOrNull()?.let { id to it }
            }
          }
          .getOrNull()
          ?.toMap()
      } ?: emptyMap()
    val root = Json.parseToJsonElement(overview).obj()
    val made = root["generated_utc"].dbl()?.toLong()
    return root["spots"].arr().mapNotNull { it.objOrNull() }.mapNotNull { s ->
      val id = s["id"].str() ?: return@mapNotNull null
      val lat = s["lat"].dbl() ?: return@mapNotNull null
      val lon = s["lon"].dbl() ?: return@mapNotNull null
      val a = s["activities"].arr().mapNotNull { it.objOrNull() }.firstOrNull { it["id"].str() == activity.id } ?: return@mapNotNull null
      if (a["available"].bool() != true) return@mapNotNull null
      val verdict = a["verdict"].str()?.takeIf { it in VERDICTS }
      val hour = now[id]
      val tide = hour?.get("tide").objOrNull()
      val stage = tide?.get("stage").str()?.takeIf { it in STAGES }
      val text = pinText(activity, hour)
      MapPin(
        id = id,
        name = s["name"].str() ?: id,
        place = s["place"].str(),
        lat = lat,
        lon = lon,
        verdict = verdict,
        rank = rank(verdict),
        text = text,
        tide = tide?.get("trend").str()?.takeIf { it == "rising" || it == "falling" },
        windFrom =
          if (activity == MapActivity.Kite || activity == MapActivity.Boat) hour?.get("wind").objOrNull()?.get("from_deg").dbl()?.let(::windStep)
          else null,
        swellFrom = if (activity == MapActivity.Surf && text != null) hour?.get("swell").objOrNull()?.get("from_deg").dbl()?.let(::windStep) else null,
        stage = stage,
        tideHour = hour?.get("time_utc").dbl()?.toLong()?.takeIf { tide != null },
        textIsThird = activity == MapActivity.ShoreFishing && stage != null,
        judged =
          a["best_slot"].objOrNull().let { slot ->
            PillVerdict(activity.id, verdict, slot?.get("start_utc").dbl()?.toLong(), slot?.get("end_utc").dbl()?.toLong(), made)
          },
      )
    }
  }

  /**
   * The figures a pin shows for an activity, from the current hour of the spot (`now` of `/v1/surf/overview`): the swell's
   * height and period for the surf, the mean wind for the kite and the boat, the third of the tide range for shore
   * fishing (else its height). Null when the API gave none of them.
   */
  fun pinText(activity: MapActivity, now: JsonObject?): String? {
    now ?: return null
    return when (activity) {
      MapActivity.Surf -> {
        val swell = now["swell"].objOrNull() ?: return null
        val height = swell["height_m"].dbl() ?: return null
        val period = swell["period_s"].dbl()
        if (period == null) Units.sea(height) else "${Units.sea(height)} · ${number(period, 0)}${NBSP}s"
      }
      MapActivity.Kite,
      MapActivity.Boat -> now["wind"].objOrNull()?.get("speed_kmh").dbl()?.let { Units.speed(it) }
      MapActivity.ShoreFishing -> {
        val tide = now["tide"].objOrNull() ?: return null
        thirdWord(tide["stage"].str()) ?: tide["height_m"].dbl()?.let { h -> "${if (h >= 0) "+" else ""}${Units.tide(h)}" }
      }
      MapActivity.Ski -> null
    }
  }

  /** The third of the range the tide is in, as a pin of shore fishing writes it; null when it is not known. */
  fun thirdWord(stage: String?): String? =
    when (stage) {
      "low" -> Lang.pick("tiers bas", "low third")
      "mid" -> Lang.pick("mi-marée", "mid-tide")
      "high" -> Lang.pick("tiers haut", "high third")
      else -> null
    }

  /**
   * One pin per ski area of `/v1/ski/areas?bbox=...`: major resorts keep their label first where two would touch
   * (`rank` from lift count), drawn in the light glacier blue of the ramp. No verdict is invented: the label holds the
   * area's name (and summit height when short).
   */
  fun skiPins(areas: List<SkiArea>): List<MapPin> =
    areas.map { a ->
      val rank =
        when {
          (a.lifts ?: 0) >= 30 -> 0
          (a.lifts ?: 0) >= 10 -> 1
          (a.lifts ?: 0) >= 3 -> 2
          else -> 3
        }
      MapPin(
        id = a.id,
        name = a.name,
        place = null,
        lat = a.lat,
        lon = a.lon,
        verdict = "good",
        rank = rank,
        text = skiPinLabel(a),
        tide = null,
      )
    }

  private val PARENS = Regex("""\s*\([^)]*\)$""")

  internal fun skiPinLabel(area: SkiArea): String {
    val clean = area.name.replace(PARENS, "").trim().ifEmpty { area.name }
    val short = if (clean.length <= 22) clean else clean.take(21).trimEnd() + "…"
    val top = area.topM
    return if (top != null && short.length <= 15) "$short · ${top}${NBSP}m" else short
  }

  /** A direction to the nearest 15°, from 0 to 345. */
  internal fun windStep(deg: Double): Int = ((Math.round(deg / 15.0) * 15) % 360 + 360).toInt() % 360

  /**
   * The name of the picture of a pin's label: pins that look the same share one (the verdict's band, the way the tide
   * goes, the wind's direction, the figures). Null for a pin without figures, which is a dot only.
   */
  fun labelKey(pin: MapPin): String? = pin.text?.let { "vigie-pin:${band(pin.verdict)}:${pin.tide ?: "-"}:${pin.windFrom ?: "-"}:$it" }

  /**
   * The pins as GeoJSON for the map: a point each, with its id, its band (the colour of its dot), its rank (the lower is
   * placed first where labels would touch), the name of its label's picture when it has one, and `followed` for the spots
   * in [followed] (a star in place of the dot), `marked` for those of them whose star is already on a pill (neither).
   */
  fun features(pins: List<MapPin>, followed: Set<String> = emptySet(), marked: Set<String> = emptySet()): String =
    collection(
      pins.map { p ->
        point(
          p.lat,
          p.lon,
          buildMap {
            put("id", JsonPrimitive(p.id))
            put("band", JsonPrimitive(band(p.verdict)))
            put("rank", JsonPrimitive(p.rank))
            labelKey(p)?.let { put("label", JsonPrimitive(it)) }
            if (p.id in followed) put("followed", JsonPrimitive(true))
            if (p.id in marked) put("marked", JsonPrimitive(true))
          },
        )
      }
    )

  /** The name of the picture of the pill of a beach: what it shows, the [name] and the [count] written under it, the [star]. */
  fun spotKey(pin: MapPin, name: String, count: String?, star: Boolean): String =
    "vigie-spot:${pin.verdict ?: "-"}:${pin.tide ?: "-"}:${pin.stage ?: "-"}:${pin.swellFrom ?: "-"}:${pin.windFrom ?: "-"}:${pin.text ?: "-"}:$star:${count ?: "-"}:$name"

  /** The pill of a beach, or of a place's, on the map: its id, its point, its picture; [counted]: it says how many beaches it stands for; [own]: drawn whatever it covers. */
  data class SpotFeature(val id: String, val lat: Double, val lon: Double, val image: String, val counted: Boolean, val own: Boolean)

  fun spotFeatures(spots: List<SpotFeature>): String =
    collection(
      spots.map { s ->
        point(
          s.lat,
          s.lon,
          mapOf("id" to JsonPrimitive(s.id), "image" to JsonPrimitive(s.image), "counted" to JsonPrimitive(if (s.counted) 1 else 0), "own" to JsonPrimitive(s.own)),
        )
      }
    )

  /** The name of the picture of a followed place on the map: a star and its name in a pill. */
  fun placeKey(name: String): String = "vigie-place:$name"

  /** The followed places the map marks ([Favourites.places]), as GeoJSON: their key and the name of their picture. */
  fun placeFeatures(places: List<FollowedPlace>): String =
    collection(places.map { f -> point(f.place.lat, f.place.lon, mapOf("key" to JsonPrimitive(f.key), "image" to JsonPrimitive(placeKey(f.place.label)))) })

  private fun collection(features: List<JsonObject>): String =
    JsonObject(mapOf("type" to JsonPrimitive("FeatureCollection"), "features" to JsonArray(features))).toString()

  private fun point(lat: Double, lon: Double, properties: Map<String, JsonElement>): JsonObject =
    JsonObject(
      mapOf(
        "type" to JsonPrimitive("Feature"),
        "geometry" to JsonObject(mapOf("type" to JsonPrimitive("Point"), "coordinates" to JsonArray(listOf(JsonPrimitive(lon), JsonPrimitive(lat))))),
        "properties" to JsonObject(properties),
      )
    )

  /**
   * A number as the site writes it in French (`toLocaleString('fr-FR', { maximumFractionDigits })`): at most [digits]
   * decimals, half away from zero, no trailing zero, a comma.
   */
  internal fun number(value: Double, digits: Int): String {
    val text = BigDecimal(value.toString()).setScale(digits, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
    val clean = if (text == "-0") "0" else text
    return if (Lang.en) clean else clean.replace('.', ',')
  }

  /**
   * The site's dark style (`/data/basemap/dark.json`) changed as the site changes it once loaded (`MapView.svelte`): every
   * label that names a place in English takes its French name where the tiles have one (`name:fr`), and the land and the
   * water take the site's colours. Its tiles, named by the site's own protocol (`vigie-base://`, which MapLibre Native does
   * not know), are asked by `https` ([BaseTiles.tilesForApp], the site at [siteUrl] for its low zooms). The rest is kept as
   * served.
   */
  fun styleForApp(style: String, siteUrl: String? = null): String {
    val root = Json.parseToJsonElement(style).obj()
    val sources =
      root["sources"].objOrNull()?.mapValues { (_, source) ->
        val s = source.objOrNull() ?: return@mapValues source
        val tiles = s["tiles"] as? JsonArray ?: return@mapValues source
        JsonObject(s + ("tiles" to JsonArray(tiles.map { t -> t.str()?.let { JsonPrimitive(BaseTiles.tilesForApp(it, siteUrl)) } ?: t })))
      }
    val layers =
      root["layers"].arr().map { element ->
        val layer = element.objOrNull() ?: return@map element
        when {
          layer["id"].str() == "background" -> layer.withPaint("background-color", LAND)
          layer["id"].str() == "water" -> layer.withPaint("fill-color", WATER)
          layer["type"].str() == "symbol" -> if (Lang.en) layer else layer.inFrench()
          else -> layer
        }
      }
    val changed = root + ("layers" to JsonArray(layers))
    return JsonObject(if (sources != null) changed + ("sources" to JsonObject(sources)) else changed).toString()
  }

  /**
   * The layers of the base map that name the towns, the ones a touch opens a town's sheet from: OpenMapTiles' `place`
   * layer (the dark plan and the photos), or the IGN's `toponyme_localite_ponc` (its plan). The names of countries,
   * regions and seas are not towns. Empty for a style that is not read.
   */
  fun townLayers(style: String): List<String> =
    runCatching { Json.parseToJsonElement(style).obj()["layers"].arr() }
      .getOrDefault(emptyList())
      .mapNotNull { it.objOrNull() }
      .filter { it["type"].str() == "symbol" }
      .filter { layer ->
        val id = layer["id"].str().orEmpty()
        when (layer["source-layer"].str()) {
          "place" -> TOWN_WORDS.any { id.contains(it) } || TOWN_CLASSES.any { layer["filter"].toString().contains("\"$it\"") }
          IGN_TOWNS -> id.contains("localite")
          else -> false
        }
      }
      .mapNotNull { it["id"].str() }

  /** The classes of OpenMapTiles' places that are towns: a touch on another (a country, a region) opens nothing. */
  val TOWN_CLASSES = setOf("city", "town", "village", "hamlet", "suburb")
  private val TOWN_WORDS = setOf("city", "town", "village", "hamlet", "suburb")
  private const val IGN_TOWNS = "toponyme_localite_ponc"

  /** Closest surf spot within [maxKm] of ([lat], [lon]); null when no spot is near enough (hides the Beach button). */
  fun nearestSpotId(spots: List<CatalogueSpot>, lat: Double, lon: Double, maxKm: Double = 5.0): String? =
    spots
      .map { it.id to Geo.km(lat, lon, it.lat, it.lon) }
      .filter { it.second <= maxKm }
      .minByOrNull { it.second }
      ?.first

  /** The names a town's label is read from: French first in French (OpenMapTiles), English first in English, the IGN's `texte`, then the others. */
  val TOWN_NAMES: List<String>
    get() = if (Lang.en) listOf("name_en", "name", "texte", "name:fr") else listOf("name:fr", "texte", "name", "name_en")

  /**
   * [style] with its sources of [local] read from the phone: a source named there takes that address (an MBTiles file the
   * app carries, `mbtiles:///…`), its other keys kept, and no longer its `tiles`. The way in for a base map the app would
   * carry itself (a low-resolution base, under the tiles of the network); a style without such a source is returned as is.
   */
  fun withLocalSources(style: String, local: Map<String, String>): String {
    if (local.isEmpty()) return style
    val root = Json.parseToJsonElement(style).obj()
    val sources = root["sources"].objOrNull() ?: return style
    if (local.keys.none { it in sources }) return style
    val changed =
      sources.mapValues { (id, source) ->
        val url = local[id] ?: return@mapValues source
        val kept = source.objOrNull() ?: return@mapValues source
        JsonObject(kept - "tiles" + ("url" to JsonPrimitive(url)))
      }
    return JsonObject(root + ("sources" to JsonObject(changed))).toString()
  }

  /** Whether [text] is a map style: an object with its layers. */
  fun isStyle(text: String): Boolean = runCatching { Json.parseToJsonElement(text).obj()["layers"] is JsonArray }.getOrDefault(false)

  /** The style of the IGN's plan (the Géoplateforme's vector tiles), served as it is: in French, with its own colours. */
  const val PLAN_IGN_STYLE = "https://data.geopf.fr/annexes/ressources/vectorTiles/styles/PLAN.IGN/standard.json"

  /** Its tiles, and the last zoom at which they tell the sea from the lakes. */
  const val PLAN_IGN_TILES = "https://data.geopf.fr/tms/1.0.0/PLAN.IGN/{z}/{x}/{y}.pbf"
  const val PLAN_IGN_SEA_ZOOM = 9

  /** The IGN's aerial photographs (WMTS, zoom 0 to 19, France and its overseas departments). */
  const val IGN_PHOTOS =
    "https://data.geopf.fr/wmts?SERVICE=WMTS&REQUEST=GetTile&VERSION=1.0.0&LAYER=ORTHOIMAGERY.ORTHOPHOTOS&STYLE=normal&FORMAT=image/jpeg&TILEMATRIXSET=PM&TILEMATRIX={z}&TILEROW={y}&TILECOL={x}"
  private const val PHOTOS = "ign-photos"
  private const val WATER_OVER = "water-over-photos"

  /**
   * The app's dark style ([styleForApp]) over the IGN's photographs (the sketch chosen on 28/11/2026): the photos under the
   * names, and the dark sea over the photos, since out at sea the IGN serves white pictures. Nothing else of the base map
   * is kept: its roads and borders are on the photos. The names are written in white, ringed with dark, to be read on them.
   */
  fun styleWithPhotos(appStyle: String): String {
    val root = Json.parseToJsonElement(appStyle).obj()
    val layers = root["layers"].arr().mapNotNull { it.objOrNull() }
    val water = layers.firstOrNull { it["id"].str() == "water" }
    val photos = JsonObject(mapOf("id" to JsonPrimitive(PHOTOS), "type" to JsonPrimitive("raster"), "source" to JsonPrimitive(PHOTOS), "paint" to JsonObject(mapOf("raster-fade-duration" to JsonPrimitive(0)))))
    val kept =
      buildList {
        layers.firstOrNull { it["id"].str() == "background" }?.let(::add)
        add(photos)
        water?.let { add(JsonObject(it + ("id" to JsonPrimitive(WATER_OVER)))) }
        layers.filter { it["type"].str() == "symbol" }.forEach { add(if (it["layout"].objOrNull()?.get("text-field") != null) it.onPhotos() else it) }
      }
    val source =
      JsonObject(
        mapOf(
          "type" to JsonPrimitive("raster"),
          "tiles" to JsonArray(listOf(JsonPrimitive(IGN_PHOTOS))),
          "tileSize" to JsonPrimitive(256),
          "maxzoom" to JsonPrimitive(19),
          "attribution" to JsonPrimitive("© IGN"),
        )
      )
    val sources = root["sources"].objOrNull() ?: JsonObject(emptyMap())
    return JsonObject(root + mapOf("sources" to JsonObject(sources + (PHOTOS to source)), "layers" to JsonArray(kept))).toString()
  }

  private fun JsonObject.onPhotos(): JsonObject {
    val paint = this["paint"].objOrNull() ?: JsonObject(emptyMap())
    val white = mapOf("text-color" to JsonPrimitive(PHOTO_TEXT), "text-halo-color" to JsonPrimitive(PHOTO_HALO), "text-halo-width" to JsonPrimitive(1.6))
    return JsonObject(this + ("paint" to JsonObject(paint + white)))
  }

  private const val PHOTO_TEXT = "#f6f8fb"
  private const val PHOTO_HALO = "#0a141b"

  private fun JsonObject.withPaint(key: String, value: String): JsonObject {
    val paint = this["paint"].objOrNull() ?: JsonObject(emptyMap())
    return JsonObject(this + ("paint" to JsonObject(paint + (key to JsonPrimitive(value)))))
  }

  /** `localizedTextField` of the site: `["coalesce", ["get", "name:fr"], <the field>]` when the field reads `name_en`. */
  private fun JsonObject.inFrench(): JsonObject {
    val layout = this["layout"].objOrNull() ?: return this
    val field = layout["text-field"] ?: return this
    if (!field.toString().contains("\"name_en\"")) return this
    val french = JsonArray(listOf(JsonPrimitive("coalesce"), JsonArray(listOf(JsonPrimitive("get"), JsonPrimitive("name:fr"))), field))
    return JsonObject(this + ("layout" to JsonObject(layout + ("text-field" to french))))
  }

  private val VERDICTS = setOf("good", "possible", "poor")
  private val STAGES = setOf("low", "mid", "high")
  private const val NBSP = ' '

  private fun JsonElement.obj(): JsonObject = this as? JsonObject ?: JsonObject(emptyMap())

  private fun JsonElement?.objOrNull(): JsonObject? = this as? JsonObject

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull

  private fun JsonElement?.dbl(): Double? = prim()?.takeUnless { it.isString }?.doubleOrNull

  private fun JsonElement?.bool(): Boolean? = prim()?.booleanOrNull
}

/**
 * The styles of the base maps the phone has at once: the last one read from the network ([shelf], a folder of the app),
 * else the one the app carries ([bundled], [BundledMap.style]). Kept as they were served, under the names `dark` and
 * `plan-ign`.
 */
class MapStyles(private val shelf: Shelf?, private val bundled: (String) -> String?) {
  /** The style kept for [name]: the last read, else the app's; null without either, or when neither is a style. */
  fun kept(name: String): String? =
    runCatching { shelf?.read(name) }.getOrNull()?.takeIf(SeaMap::isStyle) ?: bundled(name)?.takeIf(SeaMap::isStyle)

  /** Whether a style of [name] was read and kept on the phone (not only the app's). */
  fun hasRead(name: String): Boolean = runCatching { shelf?.read(name) }.getOrNull()?.let(SeaMap::isStyle) == true

  /** Keeps [raw], a style just read, for the next opening; a copy that cannot be written is no reason to fail. */
  fun keep(name: String, raw: String) {
    runCatching { shelf?.write(name, raw) }
  }

  companion object {
    const val DARK = "dark"
    const val PLAN_IGN = "plan-ign"
  }
}

/**
 * The reads of the sea map: the site's dark style, the API's verdicts of every spot and the figures of their current hour
 * (two requests to the API each time the map opens, none to `/v1/point`), and the weather of a town whose sheet is opened:
 * `/v1/point` there, as the Accueil reads it, through the map's [gate] (the server limits that route per address).
 *
 * The styles of the base maps are also kept on the phone ([styles]): [keptStyle] and [keptPlanIgn] give them at once,
 * from the last read or from the app, while [style] and [planIgn] read them again.
 */
class SeaMapReader(
  private val baseUrl: String = VigieRepository.BASE_URL,
  private val siteUrl: String = VigieRepository.BASE_URL,
  private val gate: PointGate = PointGate(),
  /** The images of the forecast wind. */
  private val fetchBytes: suspend (String) -> ByteArray = { VigieRepository.httpGetBytes(it) },
  /** The styles the phone has at once; none in a test that does not give them. */
  private val styles: MapStyles? = null,
  /** The sources of the dark style the app carries as files ([SeaMap.withLocalSources]): none yet. */
  private val localSources: Map<String, String> = emptyMap(),
  /**
   * Where the styles and the copies are kept, read and parsed: the app gives a thread off the screen's; null stays on the
   * caller's (a test, whose scheduler waits for it).
   */
  private val io: kotlin.coroutines.CoroutineContext? = null,
  /** The last answers of the map kept on the phone ([MapCopies]); none in a test that does not give them. */
  private val copies: MapCopies? = null,
  private val clock: () -> Long = System::currentTimeMillis,
  /** The last warnings read at a followed place, as its copy keeps them ([VigieRepository.knownWarnings]). */
  private val knownWarnings: suspend (Place) -> String? = { null },
  private val fetch: suspend (String) -> String = VigieRepository::httpGet,
) {
  /** The last warnings read for the sheets, by point, a few of them: the places of the map have no copy on the phone. */
  private val lastWarnings =
    object : LinkedHashMap<String, String>() {
      override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 20
    }

  /** The weather of [place] for its sheet at the 0.01° grid node, after waiting for the gate. */
  suspend fun point(place: Place): PointNow {
    gate.take()
    return VigieParser.point(fetch("$baseUrl/v1/point?${Geo.nodeQuery(place.lat, place.lon)}&cell=0.01&compact=false"))
  }

  /**
   * The official warnings in force at [place] for its sheet, at the same 0.01° grid node, with those still known of a source that gave the
   * API nothing ([KeptWarnings]). Without the gate: it shares `/v1/point` only.
   */
  suspend fun vigilances(place: Place): Vigilances {
    val key = place.pointKey
    val answer = fetch(VigieRepository.vigilancesUrl(baseUrl, place))
    val text = KeptWarnings.joined(answer) { listOfNotNull(lastWarnings[key], knownWarnings(place)).maxByOrNull(KeptWarnings::timeOf) }
    return VigieParser.vigilances(text).also { lastWarnings[key] = text }
  }

  /** The site's dark style, read now and kept for the next opening; an [Exception] when the answer is not a style. */
  suspend fun style(): String {
    val raw = fetch("$siteUrl/data/basemap/dark.json")
    require(SeaMap.isStyle(raw)) { "the site's dark style is not a style" }
    onDisk { styles?.keep(MapStyles.DARK, raw) }
    return onDisk { forApp(raw) }
  }

  /** The dark style the phone has at once (the last read, else the app's), changed as [style]; null without one. */
  suspend fun keptStyle(): String? = onDisk { styles?.kept(MapStyles.DARK)?.let(::forApp) }

  private fun forApp(raw: String): String = SeaMap.withLocalSources(SeaMap.styleForApp(raw, siteUrl), localSources)

  /** The IGN's plan, its style as the IGN serves it; an [Exception] when the answer is not a style (a page of maintenance). */
  suspend fun planIgn(): String =
    fetch(SeaMap.PLAN_IGN_STYLE).also {
      require(SeaMap.isStyle(it)) { "the IGN's plan is not a style" }
      onDisk { styles?.keep(MapStyles.PLAN_IGN, it) }
    }

  /** The IGN's plan the phone has at once (the last read, else the app's); null without one. */
  suspend fun keptPlanIgn(): String? = onDisk { styles?.kept(MapStyles.PLAN_IGN) }

  /** The phone's storage, and the parsing of a whole style, on [io]. */
  private suspend fun <T> onDisk(work: () -> T): T = io?.let { kotlinx.coroutines.withContext(it) { work() } } ?: work()

  /** The verdicts of every spot, read now and kept for the next opening. */
  suspend fun overview(): String =
    fetch("$baseUrl/v1/activities/overview").also { text ->
      copies?.let { c -> onDisk { c.write(MapCopies.OVERVIEW, text, clock()) } }
    }

  /** The verdicts kept on the phone, and when they were read; null without a copy. */
  suspend fun keptOverview(): MapCopies.Kept? = copies?.let { c -> onDisk { c.read(MapCopies.OVERVIEW) } }

  /** The figures of the hour kept on the phone, and when they were read; null without a copy. */
  suspend fun keptSurf(): MapCopies.Kept? = copies?.let { c -> onDisk { c.read(MapCopies.SURF) } }

  /** The last answers of the towns' weather kept on the phone, parsed, the newest first; those that cannot be read left out. */
  suspend fun keptTowns(): List<Pair<TownsAnswer, Long>> =
    copies?.let { c -> onDisk { c.towns().mapNotNull { k -> runCatching { TownWeather.towns(k.text) to k.at }.getOrNull() } } } ?: emptyList()

  /**
   * The radar's images of [area] on the site (the API's, relayed and kept a few minutes by the site); on France, with the
   * rain nowcast PIAF of the next hour asked at the same time, as the site asks it.
   */
  suspend fun radar(area: RadarArea): Radar = coroutineScope {
    val nowcast = if (area == RadarArea.France) async { nowcast() } else null
    MapWeather.radar(fetch("$siteUrl/data/radar.json?area=${area.id}"), area).copy(nowcast = nowcast?.await())
  }

  /** The nowcast on the site; null when it has none (a 404) or it cannot be read: the radar is shown without it. */
  private suspend fun nowcast(): RadarNowcast? =
    try {
      MapWeather.nowcast(fetch("$siteUrl/data/radar/france/nowcast"))
    } catch (err: CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  /** The wind measured in [box] (whole degrees, [MapWeather.windQueryBox]), on the site. */
  suspend fun wind(box: GeoBox): WindMap = MapWeather.wind(fetch("$siteUrl/data/wind.json?bbox=${MapWeather.windBox(box)}"), box)

  /** The address of the tiles of one image of the radar's slider, measured or forecast. */
  fun radarTiles(radar: Radar, frame: RadarFrame): String = MapWeather.frameTiles(siteUrl, radar, frame)

  /** The grids of the forecast wind of the hour, on the site. */
  suspend fun windField(): WindFieldAnswer = WindField.answer(fetch("$siteUrl/data/wind-field.json"))

  /** The image of one grid (a PNG), on the site: it never changes, its address holds its hour. */
  suspend fun windFieldImage(level: FieldLevel): ByteArray = fetchBytes("$siteUrl${level.image}")

  /** Open-ocean tide field metadata (`/data/tide-field.json`); null on 404 (not served by this API). */
  suspend fun tideFieldMeta(): TideFieldMeta? =
    try {
      TideField.parseMeta(fetch("$siteUrl/data/tide-field.json"))
    } catch (err: CancellationException) {
      throw err
    } catch (err: ApiException) {
      if (err.status == 404) null else throw err
    }

  /** Binary `vtid-1` open-ocean tide field slice (`/data/tide-field/grid.bin?bbox=...&v=...`); null on 404. */
  suspend fun tideFieldGrid(bbox: String, version: String): ByteArray? =
    try {
      val encBox = java.net.URLEncoder.encode(bbox, "UTF-8")
      val encVersion = java.net.URLEncoder.encode(version, "UTF-8")
      fetchBytes("$siteUrl/data/tide-field/grid.bin?bbox=$encBox&v=$encVersion")
    } catch (err: CancellationException) {
      throw err
    } catch (err: ApiException) {
      if (err.status == 404) null else throw err
    }

  /** The high and low waters of the ports, the gauges and the coefficients (`/data/tide-ports.json`), on the site: one answer for all. */
  suspend fun tidePorts(): TidePortsData = TidePorts.parse(fetch("$siteUrl/data/tide-ports.json"))

  /** The weather « now » of every town of the site's list, in one answer (about 70 kB); an [Exception] when it cannot be read. */
  suspend fun townsNow(): Map<TownCell, TownNowRow> {
    val text = fetch("$siteUrl/data/towns-now.json")
    return onDisk { TownWeather.summary(text) }
  }

  /** The weather of the towns' [cells] (at most [TownWeather.PER_REQUEST]), on the site: never `/v1/points` from the phone. */
  suspend fun towns(cells: List<TownCell>): TownsAnswer {
    val text = fetch(TownWeather.url(siteUrl, cells))
    val answer = TownWeather.towns(text)
    // Kept only when it was read whole: the towns of this view show at once at the next opening.
    if (!answer.paused) copies?.let { c -> onDisk { c.addTowns(text, clock()) } }
    return answer
  }

  /**
   * The beaches and the ski areas of France drawn among the towns (vigie-api ADR 0095): the site's short lists
   * (`/data/town-places.json?kind=<kind>`: position and name, a ski area's id and size; the phone keeps them a day), not
   * the API's list of every town with its weather (1.3 MB, new every few minutes). Null when the list of this [kind] could
   * not be read.
   */
  suspend fun townPlaces(kind: TownKind): List<TownPlace>? =
    try {
      val raw = fetch("$siteUrl/data/town-places.json?kind=${kind.wire}")
      onDisk { TownWeather.places(raw, kind) }
    } catch (err: kotlinx.coroutines.CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  /** The turns of the sea at every beach of France (`/data/beach-tides.json`), on the site; null when they cannot be read. */
  suspend fun beachTides(): PlaceStates<List<TideExtreme>>? = placeStates("beach-tides.json", PlaceMarks::tides)

  /** The snow of the day of every ski area (`/data/ski.json`), on the site; null when it cannot be read. */
  suspend fun skiSnow(): PlaceStates<SnowMark>? = placeStates("ski.json", PlaceMarks::snow)

  private suspend fun <T> placeStates(file: String, parse: (String) -> PlaceStates<T>?): PlaceStates<T>? =
    try {
      val raw = fetch("$siteUrl/data/$file")
      onDisk { parse(raw) }
    } catch (err: kotlinx.coroutines.CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  /** The figures of the hour are a bonus: without them the pins keep their verdict. */
  suspend fun surf(): String? =
    try {
      fetch("$baseUrl/v1/surf/overview").also { text -> copies?.let { c -> onDisk { c.write(MapCopies.SURF, text, clock()) } } }
    } catch (err: kotlinx.coroutines.CancellationException) {
      throw err
    } catch (err: Exception) {
      null
    }

  /** Ski areas inside [box] (`/v1/ski/areas?bbox=...`), read from the API's in-memory catalogue. */
  suspend fun skiAreas(box: GeoBox): Catalogue<SkiArea> {
    val w = box.west.coerceIn(-180.0, 180.0)
    val s = box.south.coerceIn(-90.0, 90.0)
    val e = box.east.coerceIn(-180.0, 180.0)
    val n = box.north.coerceIn(-90.0, 90.0)
    val q = String.format(java.util.Locale.ROOT, "%.2f,%.2f,%.2f,%.2f", w, s, e, n)
    return NearbyParser.areasByBox(fetch("$baseUrl/v1/ski/areas?bbox=$q&limit=150"))
  }
}

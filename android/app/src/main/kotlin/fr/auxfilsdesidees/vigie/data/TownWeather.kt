package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.math.BigDecimal
import java.time.LocalDate
import kotlin.math.roundToLong
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** A cell of the weather grid (0.05°, about 5 km) a town falls in: its row and column, the same key wherever it is asked from. */
data class TownCell(val i: Long, val j: Long) {
  /** The node, as the API writes it: 43.3, not 43.300000000000004. */
  val lat: Double get() = plain(i).toDouble()
  val lon: Double get() = plain(j).toDouble()

  /** As the site's `cellKey` asks it: `47.6,-3.05`. */
  val query: String get() = "${plain(i)},${plain(j)}"

  private fun plain(k: Long): String = BigDecimal.valueOf(k).multiply(STEP).stripTrailingZeros().toPlainString()

  companion object {
    private val STEP = BigDecimal("0.05")
  }
}

/** What a town's pill reads of an hour. */
data class TownHour(
  val t: Long,
  val tempC: Double?,
  val precipMm: Double?,
  val windKmh: Double?,
  val gustKmh: Double?,
  val windDeg: Double?,
  val code: Int?,
  val isDay: Boolean?,
)

/** Kind of row in `/v1/towns/weather` (vigie-api ADR 0095). */
enum class TownKind(val wire: String) {
  Town("town"),
  Beach("beach"),
  SkiArea("ski_area");

  companion object {
    fun of(wire: String?): TownKind =
      when (wire) {
        "beach" -> Beach
        "ski_area" -> SkiArea
        else -> Town
      }
  }
}

/**
 * A beach or a ski area of France of the site's short lists (`/data/town-places.json`, from the API's list of the towns, its
 * ADR 0095), or a town. [id] tells its pill apart. [placeId] is a ski area's id in the API's catalogue (its Mountain page); a
 * beach has none. [lifts] and [dropM] are a ski area's size, null when the catalogue does not know it.
 */
data class TownPlace(
  val id: String,
  val name: String,
  val lat: Double,
  val lon: Double,
  val kind: TownKind = TownKind.Town,
  val placeId: String? = null,
  val lifts: Int? = null,
  val dropM: Double? = null,
)

/**
 * What a town's pill reads of a day: its date at the town, its sky, the low of its night and the high of its daylight when they are
 * given, as [Day.lowC] and [Day.highC] (else those of its 24 hours), its rain and its strongest wind.
 */
data class TownDay(val date: String, val code: Int?, val tminC: Double?, val tmaxC: Double?, val rainMm: Double?, val windMaxKmh: Double?)

/** The weather now at a town. */
data class TownNow(val tempC: Double?, val windKmh: Double?, val gustKmh: Double?, val windDeg: Double?, val code: Int?)

/** The weather of a town's cell as the site's `/data/towns.json` sends it. */
data class Town(val lat: Double, val lon: Double, val utcOffsetS: Long?, val now: TownNow?, val hours: List<TownHour>, val days: List<TownDay>)

/** The answer of `/data/towns.json`: each cell asked with its weather (null: not read), and whether the site's share of the day is used up. */
data class TownsAnswer(val towns: List<Pair<TownCell, Town?>>, val attribution: String?, val paused: Boolean)

/** A moment the pills show: now; a coming hour (the same instant everywhere); an hour of tomorrow at each town's clock; a later day. */
sealed interface Moment {
  data object Now : Moment

  data class Hour(val t: Long) : Moment

  data class Local(val days: Int, val hour: Int) : Moment

  data class Day(val days: Int) : Moment
}

/** What a pill shows of a town at a moment: the sky, the temperature (the highest and the lowest for a day), the rain, a strong wind. */
data class TownReading(
  val kind: String?,
  val temp: Double,
  val tempMin: Double?,
  /** The rain of the 3 hours from the moment (of the day for a day), mm. */
  val rainMm: Double,
  /** The strongest gust, else the mean wind, km/h; null when it is not strong. */
  val wind: Double?,
  /** Where the wind comes from, degrees. */
  val windDeg: Double?,
  val day: Boolean,
  /** The reading is of a whole day: its rain is the day's total. */
  val wholeDay: Boolean = false,
)

/** What a pill shows at « now », by day, from a row of the site's summary of the towns, and when the API read it (epoch seconds). */
data class TownNowRow(val reading: TownReading, val timeUtc: Long) {
  /** The same under the sun of the minute it is drawn at: a row is read up to two hours before. */
  fun under(day: Boolean): TownReading = if (day) reading else reading.copy(kind = HomeBoard.atNight(reading.kind, false), day = false)
}

/**
 * The weather of the towns of the map, as the site's home map draws it (`townWeather.ts`, vigie-web#164, the sketch B chosen on
 * 2026-11-28): a pill per town the base map names, the icon of the sky and the temperature; a drop and the millimetres when it
 * rains in the next 3 hours; the gust when it is strong. « Now » is read from the site's summary of every town
 * (`/data/towns-now.json`); the other moments, and the towns the summary does not hold, through `/data/towns.json` (never
 * `/v1/points`, which the rented server limits to 3 a minute).
 */
object TownWeather {
  /** The step of the weather grid, degrees (`WEATHER_GRID_DEG` of the site). */
  const val GRID = 0.05

  /** Towns asked in one request: the API's limit. */
  const val PER_REQUEST = 40

  /** Below this zoom the base map names countries, not towns: no pill. */
  const val MIN_ZOOM = 3.0

  /** A town's weather is asked again after a quarter of an hour, as a point's; one not read, after a minute. */
  const val REFRESH_MS = 900_000L
  const val RETRY_MS = 60_000L

  /** The site makes its summary twice an hour: asked again after five minutes. A row read longer ago than two hours is not drawn. */
  const val SUMMARY_REFRESH_MS = 300_000L
  const val SUMMARY_MAX_S = 7200L

  /** The rain of the next 3 hours from which a pill shows its drop, mm; a whole day has the bound of a wet day ([HomeBoard.WET_DAY_MM]). */
  const val RAIN_SHOWN_MM = 0.2

  /** The gust, or the mean wind, from which a pill shows the wind, km/h. */
  const val GUST_SHOWN_KMH = 45.0
  const val WIND_SHOWN_KMH = 30.0

  /** The cell a point falls in: the API's node of it ([Geo.gridNode], the site's `snapToGrid`). */
  fun cellOf(lat: Double, lon: Double): TownCell {
    val (nodeLat, nodeLon) = Geo.gridNode(lat, lon, GRID)
    return TownCell(Math.rint(nodeLat / GRID).toLong(), Math.rint(nodeLon / GRID).toLong())
  }

  /** The address of the weather of [cells] at the site. */
  fun url(siteUrl: String, cells: List<TownCell>): String = "$siteUrl/data/towns.json?" + cells.joinToString("&") { "at=${it.query}" }

  /** The answer of `/data/towns.json`; throws on anything that is not one. */
  fun towns(text: String): TownsAnswer {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: error("not an answer of towns")
    val list = root["towns"] as? JsonArray ?: error("no towns")
    return TownsAnswer(
      towns =
        list.mapNotNull { raw ->
          val o = raw as? JsonObject ?: return@mapNotNull null
          val lat = o["lat"].num() ?: return@mapNotNull null
          val lon = o["lon"].num() ?: return@mapNotNull null
          cellOf(lat, lon) to (o["weather"] as? JsonObject)?.let(::town)
        },
      attribution = root["attribution"].str(),
      paused = root["paused"].bool() == true,
    )
  }

  /**
   * The rows of the site's summary (`/data/towns-now.json`, `townsNow.ts`) by cell, each read by the names of `fields`; empty when the
   * site says it has none to give. A row without a temperature, or without the time it was read, is left out. Its `isDay` is that of
   * the reading: the sun of the minute drawn decides ([TownNowRow.under]).
   */
  fun summary(text: String): Map<TownCell, TownNowRow> {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: error("not a summary of towns")
    val usable = root["usable"].bool() ?: error("not a summary of towns")
    if (!usable) return emptyMap()
    val fields = root["fields"].arr().map { it.str() }
    val (lat, lon, time, temp, code) = listOf("lat", "lon", "timeUtc", "tempC", "weatherCode").map(fields::indexOf)
    val (wind, from, gust, rain) = listOf("windKmh", "windDeg", "gustKmh", "rain3hMm").map(fields::indexOf)
    val rows = HashMap<TownCell, TownNowRow>()
    for (raw in root["towns"].arr()) {
      val row = raw as? JsonArray ?: continue
      val la = row.getOrNull(lat).num() ?: continue
      val lo = row.getOrNull(lon).num() ?: continue
      val at = row.getOrNull(time).long() ?: continue
      val t = row.getOrNull(temp).num() ?: continue
      rows[cellOf(la, lo)] =
        TownNowRow(
          TownReading(
            kind = HomeBoard.wmoKind(row.getOrNull(code).num()?.toInt()),
            temp = t,
            tempMin = null,
            rainMm = row.getOrNull(rain).num() ?: 0.0,
            wind = strong(row.getOrNull(gust).num(), row.getOrNull(wind).num()),
            windDeg = row.getOrNull(from).num(),
            day = true,
          ),
          at,
        )
    }
    return rows
  }

  private fun town(w: JsonObject): Town? {
    val lat = w["lat"].num() ?: return null
    val lon = w["lon"].num() ?: return null
    val now =
      (w["current"] as? JsonObject)?.let { c ->
        TownNow(c["tempC"].num(), c["windKmh"].num(), c["gustKmh"].num(), c["windDeg"].num(), c["code"].num()?.toInt())
      }
    val hours =
      w["hourly"].arr().mapNotNull { raw ->
        val h = raw as? JsonObject ?: return@mapNotNull null
        TownHour(
          t = h["t"].long() ?: return@mapNotNull null,
          tempC = h["tempC"].num(),
          precipMm = h["precipMm"].num(),
          windKmh = h["windKmh"].num(),
          gustKmh = h["windGustKmh"].num(),
          windDeg = h["windDeg"].num(),
          code = h["weatherCode"].num()?.toInt(),
          isDay = h["isDay"].bool(),
        )
      }
    val days =
      w["daily"].arr().mapNotNull { raw ->
        val d = raw as? JsonObject ?: return@mapNotNull null
        fun told(key: String): Double? = (d[key] as? JsonObject)?.takeIf { it["whole"].bool() == true }?.get("c").num()
        TownDay(d["date"].str() ?: return@mapNotNull null, d["code"].num()?.toInt(), told("nightLow") ?: d["tminC"].num(), told("dayHigh") ?: d["tmaxC"].num(), d["rainMm"].num(), d["windMaxKmh"].num())
      }
    if (now == null) return null
    return Town(lat, lon, w["utcOffsetS"].long(), now, hours, days)
  }

  // ------------------------------------------------------------------------------------------- the moments of the bar

  /** The moments of the bar: now, in 3, 6 and 9 hours, tomorrow at 8 and 14 h, the two days after. */
  fun moments(nowS: Long): List<Moment> {
    val next = nowS - Math.floorMod(nowS, 3600L) + 3600
    return listOf(Moment.Now) + listOf(2, 5, 8).map { Moment.Hour(next + it * 3600L) } +
      listOf(Moment.Local(1, 8), Moment.Local(1, 14), Moment.Day(2), Moment.Day(3))
  }

  /** The instant of a moment at a town (the start of its hour); null for a day. */
  fun momentTime(m: Moment, nowS: Long, offsetS: Long?): Long? =
    when (m) {
      Moment.Now -> nowS - Math.floorMod(nowS, 3600L)
      is Moment.Hour -> m.t
      is Moment.Day -> null
      is Moment.Local -> {
        val off = offsetS ?: 0
        val midnight = Math.floorDiv(nowS + off, 86_400L) * 86_400 - off
        midnight + m.days * 86_400L + m.hour * 3600L
      }
    }

  /** The town's own date of an instant. */
  private fun localDay(t: Long, offsetS: Long): String = LocalDate.ofEpochDay(Math.floorDiv(t + offsetS, 86_400L)).toString()

  private fun strong(gust: Double?, wind: Double?): Double? = if ((gust ?: 0.0) >= GUST_SHOWN_KMH || (wind ?: 0.0) >= WIND_SHOWN_KMH) gust ?: wind else null

  /** What a town shows at a moment; null when its forecast does not reach it. */
  fun readAt(t: Town, m: Moment, nowS: Long): TownReading? {
    val off = t.utcOffsetS ?: 0
    if (m is Moment.Day) {
      val date = localDay(nowS + m.days * 86_400L, off)
      val d = t.days.firstOrNull { it.date == date } ?: return null
      val high = d.tmaxC ?: return null
      return TownReading(
        kind = HomeBoard.wmoKind(d.code),
        temp = high,
        tempMin = d.tminC,
        rainMm = d.rainMm ?: 0.0,
        wind = d.windMaxKmh?.takeIf { it >= WIND_SHOWN_KMH },
        windDeg = null,
        day = true,
        wholeDay = true,
      )
    }
    val at = momentTime(m, nowS, t.utcOffsetS) ?: return null
    val i = t.hours.indexOfFirst { it.t <= at && at < it.t + 3600 }
    val hour = if (i >= 0) t.hours[i] else null
    val next3 = if (i >= 0) t.hours.subList(i, minOf(i + 3, t.hours.size)) else emptyList()
    val rain = next3.sumOf { it.precipMm ?: 0.0 }
    if (m == Moment.Now) {
      val c = t.now
      val day = hour?.isDay != false
      val temp = c?.tempC ?: hour?.tempC ?: return null
      return TownReading(
        kind = HomeBoard.atNight(HomeBoard.wmoKind(c?.code ?: hour?.code), day),
        temp = temp,
        tempMin = null,
        rainMm = rain,
        wind = strong(c?.gustKmh ?: hour?.gustKmh, c?.windKmh ?: hour?.windKmh),
        windDeg = c?.windDeg ?: hour?.windDeg,
        day = day,
      )
    }
    val temp = hour?.tempC ?: return null
    val day = hour.isDay != false
    return TownReading(
      kind = HomeBoard.atNight(HomeBoard.wmoKind(hour.code), day),
      temp = temp,
      tempMin = null,
      rainMm = rain,
      wind = strong(next3.mapNotNull { it.gustKmh }.maxOrNull(), next3.mapNotNull { it.windKmh }.maxOrNull()),
      windDeg = hour.windDeg,
      day = day,
    )
  }

  /**
   * The beaches or the ski areas of the site's short list (`/data/town-places.json?kind=<kind>`), each row read by the names
   * of `fields`: a ski area has its id in the API's catalogue and its size (its lifts, its drop), a beach has neither and is
   * told apart by where it is. Null when the site says the list is not usable, when it is of another kind than [kind], or
   * when it gives no name or no position.
   */
  fun places(text: String, kind: TownKind): List<TownPlace>? {
    val root = Json.parseToJsonElement(text) as? JsonObject ?: return null
    if (root["usable"].bool() != true || root["kind"].str() != kind.wire) return null
    val fields = root["fields"].arr().map { it.str() }
    val idxId = fields.indexOf("id")
    val idxName = fields.indexOf("name")
    val idxLat = fields.indexOf("lat")
    val idxLon = fields.indexOf("lon")
    val idxLifts = fields.indexOf("lifts")
    val idxDrop = fields.indexOf("drop_m")
    if (idxName < 0 || idxLat < 0 || idxLon < 0) return null
    return root["places"].arr().mapNotNull { raw ->
      val row = raw as? JsonArray ?: return@mapNotNull null
      val name = row.getOrNull(idxName).str() ?: return@mapNotNull null
      val lat = row.getOrNull(idxLat).num() ?: return@mapNotNull null
      val lon = row.getOrNull(idxLon).num() ?: return@mapNotNull null
      val id = row.getOrNull(idxId).str()
      TownPlace(
        id = id ?: PlaceMarks.beachId(lat, lon),
        name = name,
        lat = lat,
        lon = lon,
        kind = kind,
        placeId = id,
        lifts = row.getOrNull(idxLifts).num()?.toInt(),
        dropM = row.getOrNull(idxDrop).num(),
      )
    }
  }

  /** Whether a pill shows its drop. */
  fun rainShown(r: TownReading): Boolean = r.rainMm >= if (r.wholeDay) HomeBoard.WET_DAY_MM else RAIN_SHOWN_MM

  /**
   * The picture of a pill: the same for the same reading, name, kind and [mark] of the place, drawn once, with a star for a followed
   * one ([kept]); that of a name alone ([r] null) is the same for all.
   */
  fun pillKey(r: TownReading?, name: String, kind: TownKind = TownKind.Town, mark: PlaceMark? = null, kept: Boolean = false): String {
    if (r == null) return "vigie-town-name:$name"
    val prefix = (if (kept) "vigie-kept:" else "vigie-town:") + if (kind == TownKind.Town) "" else "${kind.wire}:${mark?.key ?: "?"}:"
    return "$prefix${Units.mark()}${r.kind}:${HomeBoard.fmt(r.temp)}:${r.tempMin?.let { HomeBoard.fmt(it) } ?: "-"}:" +
      "${if (rainShown(r)) rainFigure(r.rainMm) else "-"}:${r.wind?.let { HomeBoard.fmt(it) } ?: "-"}:${r.windDeg?.let { windStep(it) } ?: "-"}:$name"
  }

  /** The millimetres a pill writes: one decimal under 10. */
  fun rainFigure(mm: Double): String = HomeBoard.fmt(mm, if (mm < 10) 1 else 0)

  /** The pill's arrow, turned by steps of 5° (the picture is drawn once per step). */
  fun windStep(deg: Double): Long = (deg / 5).roundToLong() * 5 % 360

  private fun JsonElement?.arr(): List<JsonElement> = (this as? JsonArray) ?: emptyList()

  private fun JsonElement?.prim(): JsonPrimitive? = if (this == null || this is JsonNull) null else this as? JsonPrimitive

  private fun JsonElement?.str(): String? = prim()?.takeIf { it.isString }?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }

  private fun JsonElement?.num(): Double? = prim()?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  private fun JsonElement?.long(): Long? = prim()?.takeUnless { it.isString }?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }

  private fun JsonElement?.bool(): Boolean? = prim()?.booleanOrNull
}

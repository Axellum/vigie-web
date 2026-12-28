package fr.auxfilsdesidees.vigie.data

import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull

/** Where a port's label goes beside its point. */
enum class PortSide {
  Right,
  Left,
  Top,
  Bottom,
}

/**
 * A port of the map of the tides. [lat] and [lon] are on the 0.05 degree grid the site asks the tide on, so that the label and the
 * curve are of the same point; [sides] are the sides its label takes, the best first; [rank] says which labels are kept where
 * they do not all fit, the lowest first.
 */
data class TidePort(val id: String, val name: String, val lat: Double, val lon: Double, val sides: List<PortSide>, val rank: Int)

/** The high and low waters of a port, from a tide before now to about six days on, in time order. */
data class PortTide(val id: String, val extremes: List<TideExtreme>)

/**
 * What a tide gauge measures above (or under) the computed tide, a mean over 12 hours: the wind, the pressure, the season.
 * [measuredUtc] is when the gauge measured last.
 */
data class WeatherGap(val station: String, val cm: Int, val measuredUtc: Long)

/**
 * The answer of the site's `/data/tide-ports.json`: the [ports], the [gaps] of the gauges, the [coefficients] the API estimates
 * (one per high water at Brest, over two weeks) and the [attributions], of the computed tides, then of the gauges when [gaps] has
 * any.
 */
data class TidePortsData(
  val ports: List<PortTide>,
  val gaps: List<WeatherGap>,
  val coefficients: List<TideCoefficient>,
  val attributions: List<String>,
)

/**
 * The tide of a port at an instant: its [next] high or low water, whether it is [rising], how [full] the tide is from 0 (low
 * water) to 1 (high water), the [rangeM] from the low to the high water of the tide under way, the [nextHigh] water (null past the
 * end of the list), and [slack], within a few minutes of its high or low water, where the level hardly moves.
 */
data class PortNow(
  val next: TideExtreme,
  val rising: Boolean,
  val full: Double,
  val rangeM: Double,
  val nextHigh: TideExtreme?,
  val slack: Boolean,
)

/** A port one high water passes, and when. */
data class TideStop(val id: String, val name: String, val timeUtc: Long)

/** The usual words for a coefficient. */
enum class TideForce {
  Great,
  Strong,
  Modest,
  Small,
}

/** A day of the two weeks, from the reader's midnight to the next: its highest coefficient, null without one, and its Moon. */
data class TideDay(val fromUtc: Long, val toUtc: Long, val coefficient: Int?, val elongation: Double)

/**
 * The ports of the map of the tides: a dozen of France, each read from the API's own tide of that point (`/v1/tides`, the
 * harmonics of its REFMAR gauge where there is one), so that the hours on the map are those of the curve a touch opens. The grid
 * that colours the sea is coarser. One answer for every visitor (`/data/tide-ports.json`), assembled by the site. A port of
 * `src/lib/tidePorts.ts`.
 */
object TidePorts {
  /** In the order the high water passes along the coast, then the Mediterranean. */
  val ALL: List<TidePort> =
    listOf(
      TidePort("biarritz", "Biarritz", 43.5, -1.55, listOf(PortSide.Right, PortSide.Left, PortSide.Bottom), 4),
      TidePort("la-rochelle", "La Rochelle", 46.15, -1.2, listOf(PortSide.Right, PortSide.Left), 3),
      TidePort("saint-nazaire", "Saint-Nazaire", 47.25, -2.2, listOf(PortSide.Right, PortSide.Left), 7),
      TidePort("brest", "Brest", 48.4, -4.5, listOf(PortSide.Left, PortSide.Top, PortSide.Bottom), 0),
      TidePort("saint-malo", "Saint-Malo", 48.65, -2.05, listOf(PortSide.Right, PortSide.Bottom, PortSide.Top), 1),
      TidePort("cherbourg", "Cherbourg", 49.65, -1.6, listOf(PortSide.Top, PortSide.Left), 8),
      TidePort("le-havre", "Le Havre", 49.5, 0.1, listOf(PortSide.Right, PortSide.Bottom), 5),
      TidePort("boulogne", "Boulogne", 50.75, 1.6, listOf(PortSide.Right, PortSide.Left), 9),
      TidePort("dunkerque", "Dunkerque", 51.05, 2.35, listOf(PortSide.Right, PortSide.Top, PortSide.Left), 2),
      TidePort("marseille", "Marseille", 43.3, 5.35, listOf(PortSide.Top, PortSide.Bottom, PortSide.Right), 6),
    )

  /** The ports one high water passes, one after the other. */
  private val JOURNEY = listOf("biarritz", "brest", "saint-malo", "cherbourg", "le-havre", "boulogne", "dunkerque")
  private const val JOURNEY_FROM = "brest"

  /** Under this range (m) a port has « hardly any tide »: its hours mean little, and no arrow is drawn. */
  const val HARDLY_ANY_M = 0.5
  private const val HALF_TIDE_S = 6.2 * 3600
  private const val HALF_DAY_S = 12 * 3600L
  private const val BEFORE_BREST_S = 5400L
  private const val DAY_S = 86_400L

  fun byId(id: String): TidePort? = ALL.firstOrNull { it.id == id }

  /** Reads `/data/tide-ports.json`; a part that is not as expected is left out, an answer without ports is refused. */
  fun parse(raw: String): TidePortsData {
    val root = Json.parseToJsonElement(raw) as? JsonObject ?: throw IllegalArgumentException("invalid tide ports payload")
    val ports =
      root["ports"].list().mapNotNull { p ->
        val id = p["id"].text() ?: return@mapNotNull null
        val extremes =
          p["extremes"].list().mapNotNull { e ->
            val t = e["t"].number()?.toLong() ?: return@mapNotNull null
            val h = e["h"].number() ?: return@mapNotNull null
            val kind = e["kind"].text()?.takeIf { it == "high" || it == "low" } ?: return@mapNotNull null
            TideExtreme(t, kind == "high", h)
          }
        PortTide(id, extremes.sortedBy { it.timeUtc })
      }
    require(root["ports"] is JsonArray) { "no tide ports" }
    return TidePortsData(
      ports = ports,
      gaps =
        root["gaps"].list().mapNotNull { g ->
          WeatherGap(
            station = g["station"].text() ?: return@mapNotNull null,
            cm = g["cm"].number()?.roundToInt() ?: return@mapNotNull null,
            measuredUtc = g["measured"].number()?.toLong() ?: return@mapNotNull null,
          )
        },
      coefficients =
        root["coefficients"].list().mapNotNull { c ->
          TideCoefficient(c["t"].number()?.toLong() ?: return@mapNotNull null, c["value"].number() ?: return@mapNotNull null)
        },
      attributions = (root["attributions"] as? JsonArray)?.mapNotNull { it.text() }.orEmpty(),
    )
  }

  private fun JsonElement?.list(): List<JsonObject> = (this as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()

  private fun JsonElement?.text(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

  private fun JsonElement?.number(): Double? = (this as? JsonPrimitive)?.takeUnless { it.isString }?.doubleOrNull?.takeIf { it.isFinite() }

  /** The tide of a port at [t], between its two high or low waters around it; null outside the list. */
  fun now(extremes: List<TideExtreme>, t: Long): PortNow? {
    val i = extremes.indexOfFirst { it.timeUtc > t }
    if (i <= 0) return null
    val before = extremes[i - 1]
    val next = extremes[i]
    if (before.high == next.high) return null
    // Between two of them the sea goes up or down as half a turn of a wheel.
    val done = (1 - cos(PI * (t - before.timeUtc) / (next.timeUtc - before.timeUtc))) / 2
    val full = if (next.high) done else 1 - done
    return PortNow(
      next = next,
      rising = next.high,
      full = full,
      rangeM = abs(next.heightM - before.heightM),
      nextHigh = extremes.subList(i, extremes.size).firstOrNull { it.high },
      slack = full > 0.96 || full < 0.04,
    )
  }

  /** One high water followed from port to port: the one nearest [t] at the first port, then the next one of each. */
  fun journey(ports: List<PortTide>, t: Long): List<TideStop> {
    val out = ArrayList<TideStop>()
    for (id in JOURNEY) {
      val highs = ports.firstOrNull { it.id == id }?.extremes?.filter { it.high }.orEmpty()
      val last = out.lastOrNull()
      val high =
        if (last == null) highs.minByOrNull { abs(it.timeUtc - t) }
        // The wave never takes half a tide between two of these ports: a gap in the list is left out, not jumped over.
        else highs.firstOrNull { it.timeUtc >= last.timeUtc - 1800 && it.timeUtc < last.timeUtc + HALF_TIDE_S }
      if (high != null) out += TideStop(id, byId(id)!!.name, high.timeUtc)
    }
    return out
  }

  /** The journey of that high water from Brest to the last port, the two stops; null without both. */
  fun journeyEnds(stops: List<TideStop>): Pair<TideStop, TideStop>? {
    val from = stops.firstOrNull { it.id == JOURNEY_FROM } ?: return null
    val to = stops.last().takeIf { it.id == JOURNEY.last() } ?: return null
    return from to to
  }

  /** The highest coefficient of the high waters from [from] to [to] (epoch seconds); null when the list has none there. */
  fun dayCoefficient(list: List<TideCoefficient>, from: Long, to: Long): Int? =
    list.filter { it.brestHighWaterUtc in from until to }.maxOfOrNull { it.value }?.roundToInt()

  /** The coefficient of the high water nearest [t], within a day of it. */
  fun coefficientAt(list: List<TideCoefficient>, t: Long): Int? =
    list.minByOrNull { abs(it.brestHighWaterUtc - t) }?.takeIf { abs(it.brestHighWaterUtc - t) < DAY_S }?.value?.roundToInt()

  /**
   * The coefficient of a high water at a port, at [t]: the one of the high water at Brest it comes from, up to half a day
   * earlier in the east of the Channel (eight hours at Dunkerque, nearer the next one of Brest), an hour later at most in the south.
   */
  fun coefficientOf(list: List<TideCoefficient>, t: Long): Int? =
    list.filter { it.brestHighWaterUtc in t - HALF_DAY_S..t + BEFORE_BREST_S }.maxByOrNull { it.brestHighWaterUtc }?.value?.roundToInt()

  /** How long the sea falls, on average, from a high water to the low water after it (seconds). */
  private const val FALLS_S = 22_350L

  /**
   * The coefficient of the tide of a [turn], not of the high water nearest to now: a low water has that of the high water it falls
   * from. Null when the list does not have it: never the one of another tide.
   */
  fun coefficientOf(list: List<TideCoefficient>, turn: TideExtreme): Int? = coefficientOf(list, if (turn.high) turn.timeUtc else turn.timeUtc - FALLS_S)

  /** 95 and over a great tide, 70 the mean of all tides, under 50 a small one. */
  fun force(coefficient: Int): TideForce =
    when {
      coefficient >= 95 -> TideForce.Great
      coefficient >= 70 -> TideForce.Strong
      coefficient >= 50 -> TideForce.Modest
      else -> TideForce.Small
    }

  /** A view without a port says the tide of the nearest, this near its middle. */
  private const val NEAR_KM = 150.0

  /** Those that have a tide to show: Marseille has hardly any. */
  private val TIDAL = ALL.filter { it.id != "marseille" }

  private fun nearest(ports: List<TidePort>, lat: Double, lon: Double, within: Double): TidePort? =
    ports.minBy { Geo.km(lat, lon, it.lat, it.lon) }.takeIf { Geo.km(lat, lon, it.lat, it.lon) <= within }

  /** The port with a tide nearest to a point, no farther than [within] km. */
  fun nearestTidal(lat: Double, lon: Double, within: Double): TidePort? = nearest(TIDAL, lat, lon, within)

  /**
   * The ports a view speaks of: those it has in it, or the nearest one along that coast, whose name is said with its tide. The ports,
   * the coefficients and the gauges are read and said only there.
   */
  fun inView(view: GeoBox?): List<TidePort> {
    if (view == null) return emptyList()
    // The phone gives a view across the antimeridian as a west above its east: none of these ports is there.
    ALL.filter { it.lat in view.south..view.north && it.lon in view.west..view.east }.takeIf { it.isNotEmpty() }?.let { return it }
    if (view.east <= view.west) return emptyList()
    return listOfNotNull(nearest(ALL, (view.south + view.north) / 2, (view.west + view.east) / 2, NEAR_KM))
  }

  /** The start of the day [days] days after that of [t], at midnight in [zone] (a day of a change of hour has 23 or 25 hours). */
  fun midnight(t: Long, days: Int, zone: TimeZone): Long {
    val local = Math.floorDiv(t + offset(t, zone), DAY_S) + days
    val guess = local * DAY_S - offset(t, zone)
    // The offset of that midnight, not of now.
    return local * DAY_S - offset(guess, zone)
  }

  private fun offset(t: Long, zone: TimeZone): Long = zone.getOffset(t * 1000) / 1000L

  /** The fourteen days from the one of [now], in [zone]. */
  fun days(list: List<TideCoefficient>, now: Long, zone: TimeZone): List<TideDay> =
    (0 until 14).map { n ->
      val from = midnight(now, n, zone)
      val to = midnight(now, n + 1, zone)
      TideDay(from, to, dayCoefficient(list, from, to), MoonSun.at((from + to) / 2).elongation)
    }

  /**
   * The instant of a [day] the map goes to when it is touched: the hour of the day now looked at ([t]), on the hours the bar can
   * stop at ([notches]), and never another day's; null when the map does not reach that day.
   */
  fun instantOf(day: TideDay, t: Long, notches: List<Long>, zone: TimeZone): Long? {
    val sinceMidnight = t - midnight(t, 0, zone)
    val wanted = max(day.fromUtc, day.fromUtc + sinceMidnight)
    return notches.filter { it >= day.fromUtc && it < day.toUtc }.minByOrNull { abs(it - wanted) }
  }
}

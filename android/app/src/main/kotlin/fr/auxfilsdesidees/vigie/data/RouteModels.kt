package fr.auxfilsdesidees.vigie.data

import fr.auxfilsdesidees.vigie.Lang
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Routing profile supported by Vigie's route weather engine. */
enum class RouteProfile(val wire: String) {
  CAR("car"),
  BIKE("bike"),
  FOOT("foot");

  companion object {
    fun of(value: String?): RouteProfile = entries.firstOrNull { it.wire == value } ?: CAR
  }
}

/** Hiking pace multiplier used by Naismith/Munter elevation-aware traversal times. */
enum class HikingPace(val wire: String, val factor: Double) {
  SLOW("slow", 0.8),
  NORMAL("normal", 1.0),
  FAST("fast", 1.2);

  companion object {
    fun of(value: String?): HikingPace = entries.firstOrNull { it.wire == value } ?: NORMAL
  }
}

/** Weather risk level for a route sample or segment. Missing weather stays UNKNOWN, never CALM. */
enum class RouteRiskLevel(val wire: String, val severity: Int) {
  CALM("calm", 0),
  UNKNOWN("unknown", 1),
  MODERATE("moderate", 2),
  HIGH("high", 3);

  companion object {
    fun of(value: String?): RouteRiskLevel = entries.firstOrNull { it.wire == value } ?: UNKNOWN
  }
}

enum class RouteDirection(val wire: String) {
  OUTBOUND("outbound"),
  RETURN("return");

  companion object {
    fun of(value: String?): RouteDirection = entries.firstOrNull { it.wire == value } ?: OUTBOUND
  }
}

/** Waypoint along a route (2..7 entries). When [isHere] is true, uses phone's coarse position. */
data class RouteWaypoint(
  val lat: Double,
  val lon: Double,
  val label: String? = null,
  val isHere: Boolean = false,
)

/** 3D point along a route polyline with cumulative horizontal distance and traversal offset. */
data class RoutePoint3D(
  val lat: Double,
  val lon: Double,
  val eleM: Double? = null,
  val distM: Double = 0.0,
  val offsetS: Int = 0,
)

/** Sample point along a route snapped to Vigie's 0.05° forecast grid and 0.01° rain nowcast grid. */
data class RouteSample(
  val index: Int,
  val lat: Double,
  val lon: Double,
  val eleM: Double? = null,
  val distM: Double,
  val offsetS: Int,
  val cell005: String,
  val cell001: String,
)

/** Planned route geometry and samples returned by `/api/route/plan` or computed from a local trace. */
data class RoutePlan(
  val distanceM: Int,
  val nominalDurationS: Int,
  val points: List<RoutePoint3D>,
  val samples: List<RouteSample>,
  val engine: String,
  val profile: RouteProfile,
  val canSave: Boolean,
  val attribution: String,
)

/** Geocode search hit from `/api/route/geocode`. */
data class RouteGeocodeHit(
  val label: String,
  val lat: Double,
  val lon: Double,
  val kind: String? = null,
)

/** What a search of a stop found; [error]: nothing, and not everywhere: why a service that was asked did not say. */
data class RouteStopSearch(val hits: List<RouteGeocodeHit>, val error: Exception? = null)

/**
 * Official warning intersected along the route corridor, retaining issuer wording verbatim. [event] to [instruction] are
 * the issuer's French words when it published some; [english] its English ones when it published those too, read through
 * [inAppLanguage], as for [Vigilance].
 */
data class RouteWarning(
  val id: String,
  val level: String?,
  val phenomenon: String?,
  val event: String?,
  val area: String?,
  val issuer: String?,
  val onsetUtc: Long?,
  val endUtc: Long?,
  val headline: String?,
  val description: String?,
  val instruction: String?,
  val english: VigilanceWords? = null,
) {
  /**
   * The warning in the app's language, chosen when it is shown so that a change of language needs no new read of the
   * route: in English the issuer's English words when it published both, else the words it published, as they are.
   */
  fun inAppLanguage(): RouteWarning {
    val e = english ?: return this
    if (!Lang.en) return this
    return copy(event = e.event, headline = e.headline, description = e.description, instruction = e.instruction, english = null)
  }
}

/** Weather evaluated at a route sample for a passage instant `t_i = departureUtc + offsetS`. */
data class RouteWeatherSample(
  val index: Int,
  val timeUtc: Long,
  val tempC: Double?,
  val rainMmH: Double?,
  val rainSource: String,
  val precipProbPct: Double?,
  val gustKmh: Double?,
  val gustSource: String,
  val hailKgM2: Double?,
  val elevationCorrectedM: Int?,
  val warnings: List<RouteWarning>,
  val risk: RouteRiskLevel,
)

/** Colored polyline segment `[fromIndex, toIndex]`. */
data class RouteSegment(
  val fromIndex: Int,
  val toIndex: Int,
  val points: List<RoutePoint3D>,
  val risk: RouteRiskLevel,
  val partial: Boolean = false,
)

/** Cached 5-min rain series per `0.01°` cell for zero-cost 30-min departure window scoring. */
data class RouteRainSeries(
  val status: String,
  val startUtc: Long?,
  val intervalMinutes: Int,
  val rate5mMmH: List<Double?>,
  /** The API's name of the source (`meteofrance_piaf`, `meteofrance_radar_nowcast` in the French Antilles). */
  val source: String? = null,
)

/** Cached 15-min AROME-PI gust/hail/rain series per `0.05°` cell. */
data class RouteGustHailSeries(
  val status: String,
  val stepEndUtc: List<Long>,
  val gustKmh: List<Double?>,
  val hailKgM2: List<Double?>,
  val rainMm: List<Double?>,
  /** The hail should be known up to there, and could not be read or is too old, as the site gives it. */
  val hailUnreadUntilUtc: Long? = null,
)

/** Cached 60-min hourly series per `0.05°` cell. */
data class RouteHourlyPoint(
  val timeUtc: Long,
  val tempC: Double?,
  val precipMm: Double?,
  val precipProbPct: Double?,
  val windGustKmh: Double?,
)

/** Full response from `/api/route/weather` including time series for local ±30 min slot comparison. */
data class RouteWeatherResponse(
  val samples: List<RouteWeatherSample>,
  val warnings: List<RouteWarning>,
  val attribution: String,
  val disclaimer: String,
  val rainSoonByCell: Map<String, RouteRainSeries> = emptyMap(),
  val gustHailSoonByCell: Map<String, RouteGustHailSeries> = emptyMap(),
  val hourlyByCell: Map<String, List<RouteHourlyPoint>> = emptyMap(),
  /** From how much the hail diagnostic counts as hail, as the site gives it. */
  val hailSmallKgM2: Double = RouteMath.HAIL_SMALL_KG_M2,
  /** Every country along the route had its warnings read; false when the site does not say so. */
  val warningsRead: Boolean = false,
)

/** Pre-departure alert schedule attached to a saved regular route. */
data class RouteSchedule(
  val id: String? = null,
  val routeId: String? = null,
  val direction: RouteDirection = RouteDirection.OUTBOUND,
  val enabled: Boolean = true,
  val weekdays: List<Int> = listOf(1, 2, 3, 4, 5),
  val skipFrHolidays: Boolean = false,
  val departureLocalTime: String = "08:00",
  val timeZone: String = "Europe/Paris",
  val leadMinutes: Int = 45,
  val rainEnabled: Boolean = true,
  val gustThresholdKmh: Int? = 60,
  val hailEnabled: Boolean = true,
  val vigilanceMinLevel: String? = "YELLOW",
  val suggestWindow30m: Boolean = true,
  val allowDuringQuietHours: Boolean = false,
)

/** When a saved route leaves by its schedule: [utc], and the offset (s) of the time zone of that schedule, in which its hour is told. */
data class RouteDeparture(val utc: Long, val offsetS: Int)

/** Persisted private regular route (`is_private = true`). */
data class SavedRoute(
  val id: String,
  val name: String,
  val profile: RouteProfile,
  val waypoints: List<RouteWaypoint>,
  val geometry: List<RoutePoint3D>,
  val distanceM: Int,
  val nominalDurationS: Int,
  val samples: List<RouteSample>,
  val schedules: List<RouteSchedule> = emptyList(),
  val isPrivate: Boolean = true,
)

/** Extracted waypoint/profile payload from a Google Maps share, URI, or local trace before route calculation. */
data class GoogleMapsImportResult(
  val waypoints: List<RouteWaypoint>,
  val profile: RouteProfile?,
  val singlePlace: Boolean = false,
  val unresolvedLabels: List<String> = emptyList(),
  val sourceUrl: String? = null,
  val localPlan: RoutePlan? = null,
)

/** Pure route geometry, Naismith/Munter hiking duration, grid snapping, and segment coloring utilities. */
object RouteMath {
  const val POINTS_MAX = 40
  const val SAMPLES_MAX = 80
  const val PROMINENCE_M = 150.0
  const val RELIEF_DELTA_M = 250.0
  const val DEFAULT_DISCLAIMER =
    "Calculated by Vigie from model forecasts — does not replace official warnings."

  private fun formatGridCoord(value: Double): String {
    val bd = BigDecimal.valueOf(value).setScale(6, RoundingMode.HALF_UP).stripTrailingZeros()
    return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
  }

  /** The key of the API's node of the point on the grid of [stepDeg] ([Geo.gridNode]), as the site writes it: `48.8,2.3`. */
  fun snapToGrid(lat: Double, lon: Double, stepDeg: Double): String {
    val (nodeLat, nodeLon) = Geo.gridNode(lat, lon, stepDeg)
    return "${formatGridCoord(nodeLat)},${formatGridCoord(nodeLon)}"
  }

  /** Normalizes an incoming cell key (e.g. `"48.80,2.30"` -> `"48.8,2.3"`) for defensive map lookup. */
  fun normalizeCellKey(key: String): String {
    val parts = key.split(",")
    if (parts.size != 2) return key.trim()
    val lat = parts[0].trim().toDoubleOrNull() ?: return key.trim()
    val lon = parts[1].trim().toDoubleOrNull() ?: return key.trim()
    return "${formatGridCoord(lat)},${formatGridCoord(lon)}"
  }

  /** Naismith/Munter hiking segment traversal time in seconds. */
  fun computeHikingSegmentSeconds(distM: Double, dzM: Double, pace: HikingPace = HikingPace.NORMAL): Int {
    if (distM <= 0.0 && abs(dzM) <= 0.0) return 0
    val vFlatKmh = 4.0 * pace.factor
    val vUpMh = 350.0 * pace.factor
    val vDownMh = 500.0 * pace.factor
    val tHoriz = (distM / 1000.0) / vFlatKmh * 3600.0
    val tVert = (max(0.0, dzM) / vUpMh + max(0.0, -dzM) / vDownMh) * 3600.0
    return (max(tHoriz, tVert) + 0.5 * min(tHoriz, tVert)).roundToInt().coerceAtLeast(1)
  }

  /** Recomputes cumulative distances and Naismith/Munter offsets along a 3D track. */
  fun withHikingTiming(points: List<RoutePoint3D>, pace: HikingPace = HikingPace.NORMAL): List<RoutePoint3D> {
    if (points.isEmpty()) return emptyList()
    val out = ArrayList<RoutePoint3D>(points.size)
    var totalDist = 0.0
    var totalSec = 0
    out += points[0].copy(distM = 0.0, offsetS = 0)
    for (i in 1 until points.size) {
      val prev = points[i - 1]
      val curr = points[i]
      val segDist = Geo.km(prev.lat, prev.lon, curr.lat, curr.lon) * 1000.0
      totalDist += segDist
      val dz = if (prev.eleM != null && curr.eleM != null) curr.eleM - prev.eleM else 0.0
      totalSec += computeHikingSegmentSeconds(segDist, dz, pace)
      out += curr.copy(distM = totalDist, offsetS = totalSec)
    }
    return out
  }

  /** Recomputes cumulative distances and nominal constant-speed offsets when duration is known or estimated. */
  fun withNominalTiming(points: List<RoutePoint3D>, profile: RouteProfile, nominalDurationS: Int? = null): List<RoutePoint3D> {
    if (points.isEmpty()) return emptyList()
    if (profile == RouteProfile.FOOT && points.any { it.eleM != null }) {
      return withHikingTiming(points, HikingPace.NORMAL)
    }
    val dists = DoubleArray(points.size)
    var totalDist = 0.0
    for (i in 1 until points.size) {
      val prev = points[i - 1]
      val curr = points[i]
      totalDist += Geo.km(prev.lat, prev.lon, curr.lat, curr.lon) * 1000.0
      dists[i] = totalDist
    }
    val speedMs =
      when (profile) {
        RouteProfile.CAR -> 60_000.0 / 3600.0
        RouteProfile.BIKE -> 18_000.0 / 3600.0
        RouteProfile.FOOT -> 4_000.0 / 3600.0
      }
    val duration = nominalDurationS?.takeIf { it > 0 } ?: ((totalDist / speedMs).roundToInt().coerceAtLeast(60))
    return points.mapIndexed { idx, p ->
      val off = if (totalDist > 0.0) ((dists[idx] / totalDist) * duration).roundToInt() else 0
      p.copy(distM = dists[idx], offsetS = off)
    }
  }

  /** Adaptively samples a route into 2..80 [RouteSample]s and aims for <= 40 distinct 0.05° forecast cells. */
  fun sampleRoute(
    points: List<RoutePoint3D>,
    totalDurationS: Int,
    profile: RouteProfile = RouteProfile.CAR,
  ): List<RouteSample> {
    if (points.isEmpty()) return emptyList()
    if (points.size == 1) {
      val p = points[0]
      return listOf(toSample(0, p))
    }
    val extrema = if (profile == RouteProfile.FOOT) findElevationExtrema(points, PROMINENCE_M) else emptySet()
    val baseStepS =
      when {
        totalDurationS <= 3600 -> 300
        totalDurationS <= 21_600 -> 900
        totalDurationS <= 43_200 -> 1800
        else -> 3600
      }
    var stepS = baseStepS
    val stepDistM = if (profile == RouteProfile.FOOT && totalDurationS <= 3600) 1500.0 else Double.POSITIVE_INFINITY
    var chosen = pickIndices(points, stepS, stepDistM, extrema)
    // Widen temporal sampling if distinct 0.05° cells exceed POINTS_MAX (40).
    var attempts = 0
    while (chosen.map { snapToGrid(points[it].lat, points[it].lon, 0.05) }.distinct().size > POINTS_MAX && attempts < 4) {
      stepS *= 2
      chosen = pickIndices(points, stepS, Double.POSITIVE_INFINITY, extrema)
      attempts++
    }
    if (chosen.size > SAMPLES_MAX) {
      chosen = downsamplePreserving(chosen, points, extrema, SAMPLES_MAX)
    }
    return chosen.mapIndexed { idx, ptIdx -> toSample(idx, points[ptIdx]) }
  }

  private fun pickIndices(
    points: List<RoutePoint3D>,
    stepS: Int,
    stepDistM: Double,
    extrema: Set<Int>,
  ): List<Int> {
    val indices = LinkedHashSet<Int>()
    indices += 0
    var lastOffset = points[0].offsetS
    var lastDist = points[0].distM
    for (i in 1 until points.lastIndex) {
      val p = points[i]
      if (i in extrema || p.offsetS - lastOffset >= stepS || p.distM - lastDist >= stepDistM) {
        indices += i
        lastOffset = p.offsetS
        lastDist = p.distM
      }
    }
    indices += points.lastIndex
    return indices.sorted()
  }

  private fun downsamplePreserving(
    indices: List<Int>,
    points: List<RoutePoint3D>,
    extrema: Set<Int>,
    maxCount: Int,
  ): List<Int> {
    val mustKeep = LinkedHashSet<Int>()
    mustKeep += indices.first()
    mustKeep += indices.last()
    indices.filterTo(mustKeep) { it in extrema }
    if (mustKeep.size >= maxCount) {
      return mustKeep.sorted().take(maxCount - 1) + indices.last()
    }
    val remainingBudget = maxCount - mustKeep.size
    val candidates = indices.filter { it !in mustKeep }
    val stride = max(1.0, candidates.size.toDouble() / remainingBudget)
    var pos = 0.0
    while (mustKeep.size < maxCount && pos < candidates.size) {
      mustKeep += candidates[pos.toInt()]
      pos += stride
    }
    return mustKeep.sorted()
  }

  private fun findElevationExtrema(points: List<RoutePoint3D>, minProminenceM: Double): Set<Int> {
    val result = HashSet<Int>()
    var lastEle = points[0].eleM ?: return result
    var candidateIdx = 0
    var dir = 0 // +1 climbing, -1 descending
    for (i in 1 until points.size) {
      val ele = points[i].eleM ?: continue
      val delta = ele - lastEle
      when {
        dir >= 0 && ele >= lastEle -> {
          lastEle = ele
          candidateIdx = i
          dir = 1
        }
        dir >= 0 && -delta >= minProminenceM -> {
          if (candidateIdx in 1 until points.lastIndex) result += candidateIdx
          lastEle = ele
          candidateIdx = i
          dir = -1
        }
        dir <= 0 && ele <= lastEle -> {
          lastEle = ele
          candidateIdx = i
          dir = -1
        }
        dir <= 0 && delta >= minProminenceM -> {
          if (candidateIdx in 1 until points.lastIndex) result += candidateIdx
          lastEle = ele
          candidateIdx = i
          dir = 1
        }
      }
    }
    return result
  }

  private fun toSample(index: Int, p: RoutePoint3D): RouteSample =
    RouteSample(
      index = index,
      lat = p.lat,
      lon = p.lon,
      eleM = p.eleM,
      distM = p.distM,
      offsetS = p.offsetS,
      cell005 = snapToGrid(p.lat, p.lon, 0.05),
      cell001 = snapToGrid(p.lat, p.lon, 0.01),
    )

  /** Douglas-Peucker polyline simplification (~0.0007 deg ≈ 50–100 m). */
  fun simplifyDouglasPeucker(points: List<RoutePoint3D>, toleranceDeg: Double = 0.0007): List<RoutePoint3D> {
    if (points.size <= 2) return points
    val keep = BooleanArray(points.size)
    keep[0] = true
    keep[points.lastIndex] = true
    dpStep(points, 0, points.lastIndex, toleranceDeg, keep)
    return points.filterIndexed { i, _ -> keep[i] }
  }

  private fun dpStep(pts: List<RoutePoint3D>, start: Int, end: Int, tol: Double, keep: BooleanArray) {
    if (end <= start + 1) return
    var maxDist = -1.0
    var maxIdx = -1
    val a = pts[start]
    val b = pts[end]
    for (i in (start + 1) until end) {
      val d = perpendicularDeg(pts[i], a, b)
      if (d > maxDist) {
        maxDist = d
        maxIdx = i
      }
    }
    if (maxDist > tol && maxIdx > 0) {
      keep[maxIdx] = true
      dpStep(pts, start, maxIdx, tol, keep)
      dpStep(pts, maxIdx, end, tol, keep)
    }
  }

  private fun perpendicularDeg(p: RoutePoint3D, a: RoutePoint3D, b: RoutePoint3D): Double {
    val dx = b.lon - a.lon
    val dy = b.lat - a.lat
    if (dx == 0.0 && dy == 0.0) {
      val px = p.lon - a.lon
      val py = p.lat - a.lat
      return sqrt(px * px + py * py)
    }
    val num = abs(dy * p.lon - dx * p.lat + b.lon * a.lat - b.lat * a.lon)
    val den = sqrt(dx * dx + dy * dy)
    return num / den
  }

  fun gustModKmh(profile: RouteProfile): Double =
    when (profile) {
      RouteProfile.CAR -> 60.0
      RouteProfile.BIKE -> 35.0
      RouteProfile.FOOT -> 40.0
    }

  fun gustHighKmh(profile: RouteProfile): Double =
    when (profile) {
      RouteProfile.CAR -> 80.0
      RouteProfile.BIKE -> 55.0
      RouteProfile.FOOT -> 65.0
    }

  /** Météo-France's "small hail" threshold of its diagnostic (`HAIL_SMALL_KG_M2` of the site's `gustHail.ts`), when the site does not say it. */
  const val HAIL_SMALL_KG_M2 = 8.0

  /**
   * Whether a hail diagnostic counts as hail on a route (`isHail` of the site's `route.ts`): from "small hail", as the alerts
   * of a place. The model gives a trace of it (over 0) in many a plain shower.
   */
  fun isHail(hailKgM2: Double?, hailSmallKgM2: Double = HAIL_SMALL_KG_M2): Boolean = hailKgM2 != null && hailKgM2 >= hailSmallKgM2

  /** Classifies risk for a single sample; missing rain or gust, or a hail that could not be read, stays UNKNOWN (never CALM). */
  fun classifySampleRisk(
    profile: RouteProfile,
    rainMmH: Double?,
    precipProbPct: Double?,
    gustKmh: Double?,
    hailKgM2: Double?,
    warnings: List<RouteWarning>,
    hailSmallKgM2: Double = HAIL_SMALL_KG_M2,
    hailUnread: Boolean = false,
  ): RouteRiskLevel {
    val hasRedOrOrange = warnings.any { it.level == "ORANGE" || it.level == "RED" }
    val hasYellow = warnings.any { it.level == "YELLOW" }
    if (hasRedOrOrange ||
      (rainMmH != null && rainMmH >= 4.0) ||
      isHail(hailKgM2, hailSmallKgM2) ||
      (gustKmh != null && gustKmh >= gustHighKmh(profile))
    ) {
      return RouteRiskLevel.HIGH
    }
    val rainModerate =
      rainMmH != null &&
        rainMmH >= 0.2 &&
        !(precipProbPct != null && precipProbPct < 30.0 && rainMmH < 0.3)
    if (hasYellow || rainModerate || (gustKmh != null && gustKmh >= gustModKmh(profile))) {
      return RouteRiskLevel.MODERATE
    }
    if (rainMmH == null || gustKmh == null || hailUnread) return RouteRiskLevel.UNKNOWN
    return RouteRiskLevel.CALM
  }

  /** Deterministic worst risk for a segment `[a, b]`, marking partial when one endpoint is UNKNOWN while the other has elevated risk. */
  fun segmentRisk(a: RouteRiskLevel, b: RouteRiskLevel): Pair<RouteRiskLevel, Boolean> {
    val worst = if (a.severity >= b.severity) a else b
    val partial = (a == RouteRiskLevel.UNKNOWN || b == RouteRiskLevel.UNKNOWN) && worst != RouteRiskLevel.UNKNOWN
    return worst to partial
  }

  /** Builds Lagrangian colored segments between consecutive samples over the route polyline. */
  fun buildSegments(points: List<RoutePoint3D>, samples: List<RouteWeatherSample>, planSamples: List<RouteSample>): List<RouteSegment> {
    if (samples.size < 2 || planSamples.size != samples.size || points.size < 2) return emptyList()
    val out = ArrayList<RouteSegment>(samples.size - 1)
    for (i in 0 until samples.lastIndex) {
      val sA = planSamples[i]
      val sB = planSamples[i + 1]
      val slice =
        points.filter { it.distM >= sA.distM - 1.0 && it.distM <= sB.distM + 1.0 }.ifEmpty {
          listOf(
            RoutePoint3D(sA.lat, sA.lon, sA.eleM, sA.distM, sA.offsetS),
            RoutePoint3D(sB.lat, sB.lon, sB.eleM, sB.distM, sB.offsetS),
          )
        }
      val (risk, partial) = segmentRisk(samples[i].risk, samples[i + 1].risk)
      out += RouteSegment(i, i + 1, slice, risk, partial)
    }
    return out
  }
}

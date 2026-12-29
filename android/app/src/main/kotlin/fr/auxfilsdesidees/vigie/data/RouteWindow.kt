package fr.auxfilsdesidees.vigie.data

import kotlin.math.max

enum class RouteWindowMode {
  SOON,
  AROUND,
}

enum class CriterionResolution(val wire: String) {
  MIN_5("5m"),
  MIN_15("15m"),
  MIN_60("60m"),
  MIXED("mixed"),
}

data class RouteWindowSlot(
  val deltaMin: Int,
  val departureUtc: Long,
  val score: Double,
  val incomplete: Boolean,
  val maxRainMmH: Double?,
  val maxGustKmh: Double?,
  val hasHail: Boolean,
  val minTempC: Double?,
  val maxTempC: Double?,
  val worstRisk: RouteRiskLevel,
  val sampleWeathers: List<RouteWeatherSample>,
)

data class RouteWindowResult(
  val slots: List<RouteWindowSlot>,
  val bestDeltaMin: Int?,
  val allIncomplete: Boolean,
  val rainResolution: CriterionResolution,
  val gustResolution: CriterionResolution,
)

/**
 * Pure Kotlin mirror of `src/lib/routeWindow.ts` (SPEC §5.2):
 * - Zero extra API calls: evaluates strictly from in-memory series.
 * - Independent per-criterion resolution alignment (Rain vs Gusts/Hail) across all candidate deltas.
 * - Strict `unknown` handling: incomplete slots never count as calm/dry and never beat complete slots.
 * - `precipProbPct == null` (France) uses full weight 1.0; low-probability (< 30%) light rain (< 0.3 mm/h) outside FR uses 0.6.
 * - >= 15% anti-oscillation hysteresis over `delta = 0`.
 */
object RouteWindow {
  private val SOON_DELTAS = listOf(0, 5, 10, 15, 20, 25, 30)
  private val AROUND_DELTAS = listOf(-15, -10, -5, 0, 5, 10, 15)

  const val HYSTERESIS_RATIO = 0.15

  fun evaluate(
    samples: List<RouteSample>,
    profile: RouteProfile,
    baseDepartureUtc: Long,
    nowUtc: Long,
    mode: RouteWindowMode,
    rainSoonByCell: Map<String, RouteRainSeries>,
    gustHailSoonByCell: Map<String, RouteGustHailSeries>,
    hourlyByCell: Map<String, List<RouteHourlyPoint>>,
    warnings: List<RouteWarning> = emptyList(),
    hailSmallKgM2: Double = RouteMath.HAIL_SMALL_KG_M2,
  ): RouteWindowResult {
    val rawDeltas = if (mode == RouteWindowMode.SOON) SOON_DELTAS else AROUND_DELTAS
    val validDeltas =
      if (mode == RouteWindowMode.AROUND) {
        rawDeltas.filter { baseDepartureUtc + it * 60L >= nowUtc }
      } else {
        rawDeltas
      }

    if (samples.isEmpty() || validDeltas.isEmpty()) {
      return RouteWindowResult(
        slots = emptyList(),
        bestDeltaMin = null,
        allIncomplete = true,
        rainResolution = CriterionResolution.MIN_60,
        gustResolution = CriterionResolution.MIN_60,
      )
    }

    // 1. Determine independent per-criterion resolution per sample across ALL valid candidate deltas.
    val sampleRainRes = Array(samples.size) { CriterionResolution.MIN_60 }
    val sampleGustRes = Array(samples.size) { CriterionResolution.MIN_60 }

    for ((idx, sample) in samples.withIndex()) {
      val rainSeries = rainSoonByCell[sample.cell001]
      val ghSeries = gustHailSoonByCell[sample.cell005]

      val allIn5m =
        rainSeries != null &&
          rainSeries.status == "ok" &&
          validDeltas.all { d ->
            val t = baseDepartureUtc + d * 60L + sample.offsetS
            lookupRain5m(rainSeries, t) != null
          }

      val allIn15mRain =
        !allIn5m &&
          ghSeries != null &&
          ghSeries.status == "ok" &&
          validDeltas.all { d ->
            val t = baseDepartureUtc + d * 60L + sample.offsetS
            lookupGustHail15m(ghSeries, t)?.rainMm != null
          }

      sampleRainRes[idx] =
        when {
          allIn5m -> CriterionResolution.MIN_5
          allIn15mRain -> CriterionResolution.MIN_15
          else -> CriterionResolution.MIN_60
        }

      val allIn15mGust =
        ghSeries != null &&
          ghSeries.status == "ok" &&
          validDeltas.all { d ->
            val t = baseDepartureUtc + d * 60L + sample.offsetS
            lookupGustHail15m(ghSeries, t)?.gustKmh != null
          }

      sampleGustRes[idx] = if (allIn15mGust) CriterionResolution.MIN_15 else CriterionResolution.MIN_60
    }

    val overallRainRes = aggregateResolution(sampleRainRes)
    val overallGustRes = aggregateResolution(sampleGustRes)

    // 2. Evaluate each candidate delta using the aligned per-sample resolutions.
    val slots =
      validDeltas.map { delta ->
        val depUtc = baseDepartureUtc + delta * 60L
        var totalWeatherPenalty = 0.0
        var maxWarnPenalty = 0.0
        var incomplete = false
        var maxRain: Double? = null
        var maxGust: Double? = null
        var hasHail = false
        var minTemp: Double? = null
        var maxTemp: Double? = null
        var worstRisk = RouteRiskLevel.CALM
        val sampleWeathers = ArrayList<RouteWeatherSample>(samples.size)

        for ((idx, sample) in samples.withIndex()) {
          val t = depUtc + sample.offsetS
          val hourly = hourlyByCell[sample.cell005].orEmpty()
          val hourPoint = lookupHourly(hourly, t)

          val (rainMmH, rainSource) =
            when (sampleRainRes[idx]) {
              CriterionResolution.MIN_5 -> {
                val series = rainSoonByCell[sample.cell001]
                val r = lookupRain5m(series, t)
                // As the site (`lookupRainSoonMmH`).
                r to if (r == null) "none" else if (series?.source == "meteofrance_radar_nowcast") "antilles_radar" else "piaf"
              }
              CriterionResolution.MIN_15 -> {
                val r = lookupGustHail15m(gustHailSoonByCell[sample.cell005], t)?.rainMm?.let { it * 4.0 }
                r to if (r != null) "arome_pi" else "none"
              }
              else -> {
                val r = hourPoint?.precipMm
                r to if (r != null) "hourly" else "none"
              }
            }

          val (gustKmh, hailKgM2, gustSource) =
            if (sampleGustRes[idx] == CriterionResolution.MIN_15) {
              val step = lookupGustHail15m(gustHailSoonByCell[sample.cell005], t)
              Triple(step?.gustKmh, step?.hailKgM2, if (step?.gustKmh != null) "arome_pi" else "none")
            } else {
              Triple(hourPoint?.windGustKmh, null, if (hourPoint?.windGustKmh != null) "hourly" else "none")
            }

          val precipProb = if (sampleRainRes[idx] == CriterionResolution.MIN_60) hourPoint?.precipProbPct else null
          val tempC = hourPoint?.tempC

          val activeWarnings =
            warnings.filter { w ->
              val startOk = w.onsetUtc == null || w.onsetUtc <= t
              val endOk = w.endUtc == null || t <= w.endUtc
              startOk && endOk
            }

          val hailUnread = isHailUnread(gustHailSoonByCell[sample.cell005], t)
          if (hailUnread) incomplete = true
          if (rainMmH == null || gustKmh == null) {
            incomplete = true
          } else {
            totalWeatherPenalty += weatherPenalty(profile, rainMmH, precipProb, gustKmh, hailKgM2, hailSmallKgM2)
          }
          maxWarnPenalty = max(maxWarnPenalty, warningPenalty(activeWarnings))

          val risk = RouteMath.classifySampleRisk(profile, rainMmH, precipProb, gustKmh, hailKgM2, activeWarnings, hailSmallKgM2, hailUnread)
          if (risk.severity > worstRisk.severity) worstRisk = risk

          if (rainMmH != null) maxRain = max(maxRain ?: rainMmH, rainMmH)
          if (gustKmh != null) maxGust = max(maxGust ?: gustKmh, gustKmh)
          if (RouteMath.isHail(hailKgM2, hailSmallKgM2)) hasHail = true
          if (tempC != null) {
            minTemp = minOf(minTemp ?: tempC, tempC)
            maxTemp = maxOf(maxTemp ?: tempC, tempC)
          }

          sampleWeathers +=
            RouteWeatherSample(
              index = sample.index,
              timeUtc = t,
              tempC = tempC,
              rainMmH = rainMmH,
              rainSource = rainSource,
              precipProbPct = precipProb,
              gustKmh = gustKmh,
              gustSource = gustSource,
              hailKgM2 = hailKgM2,
              elevationCorrectedM = null,
              warnings = activeWarnings,
              risk = risk,
            )
        }

        val score = kotlin.math.round(((totalWeatherPenalty / samples.size) + maxWarnPenalty) * 1000.0) / 1000.0

        RouteWindowSlot(
          deltaMin = delta,
          departureUtc = depUtc,
          score = score,
          incomplete = incomplete,
          maxRainMmH = maxRain,
          maxGustKmh = maxGust,
          hasHail = hasHail,
          minTempC = minTemp,
          maxTempC = maxTemp,
          worstRisk = worstRisk,
          sampleWeathers = sampleWeathers,
        )
      }

    val completeSlots = slots.filter { !it.incomplete }
    if (completeSlots.isEmpty()) {
      return RouteWindowResult(
        slots = slots,
        bestDeltaMin = null,
        allIncomplete = true,
        rainResolution = overallRainRes,
        gustResolution = overallGustRes,
      )
    }

    val minSlot = completeSlots.minWith(compareBy<RouteWindowSlot> { it.score }.thenBy { kotlin.math.abs(it.deltaMin) })
    val zeroSlot = completeSlots.firstOrNull { it.deltaMin == 0 }

    val bestDelta =
      when {
        zeroSlot == null -> minSlot.deltaMin
        minSlot.deltaMin == 0 -> 0
        zeroSlot.score <= 0.0 -> 0
        else -> {
          val improvement = (zeroSlot.score - minSlot.score) / zeroSlot.score
          val avoidsHazard =
            minSlot.worstRisk.severity < zeroSlot.worstRisk.severity ||
              (zeroSlot.hasHail && !minSlot.hasHail) ||
              (minSlot.score == 0.0 && zeroSlot.score > 0.0)
          if (improvement >= HYSTERESIS_RATIO && avoidsHazard) minSlot.deltaMin else 0
        }
      }

    return RouteWindowResult(
      slots = slots,
      bestDeltaMin = bestDelta,
      allIncomplete = false,
      rainResolution = overallRainRes,
      gustResolution = overallGustRes,
    )
  }

  /**
   * `/v1/rain/soon`: `startUtc + 300 * k` is the START of 5-min step `k` (`[start, start + 300)`).
   * `rate5mMmH[k]` is already in mm/h.
   */
  fun lookupRain5m(series: RouteRainSeries?, tUtc: Long): Double? {
    series ?: return null
    if (series.status != "ok") return null
    val start = series.startUtc ?: return null
    val stepSec = (series.intervalMinutes.takeIf { it > 0 } ?: 5) * 60L
    if (tUtc < start) return null
    val idx = ((tUtc - start) / stepSec).toInt()
    if (idx !in series.rate5mMmH.indices) return null
    val stepStart = start + idx * stepSec
    if (tUtc < stepStart || tUtc >= stepStart + stepSec) return null
    return series.rate5mMmH[idx]
  }

  data class GustHailStepValue(val gustKmh: Double?, val hailKgM2: Double?, val rainMm: Double?)

  /**
   * `/v1/gusts-hail/soon`: `stepEndUtc[k]` is the END of 15-min step `k` (`(end - 900, end]`).
   */
  fun lookupGustHail15m(series: RouteGustHailSeries?, tUtc: Long): GustHailStepValue? {
    series ?: return null
    if (series.status != "ok") return null
    for (k in series.stepEndUtc.indices) {
      val end = series.stepEndUtc[k]
      if (tUtc > end - 900L && tUtc <= end) {
        return GustHailStepValue(
          gustKmh = series.gustKmh.getOrNull(k),
          hailKgM2 = series.hailKgM2.getOrNull(k),
          rainMm = series.rainMm.getOrNull(k),
        )
      }
    }
    return null
  }

  /**
   * Whether the hail at `tUtc` should be known and could not be read (`isHailUnread` of the site's `route.ts`). False where the
   * model says nothing: a place `outside` it, a passage past its last step, a place never asked (no series).
   */
  fun isHailUnread(series: RouteGustHailSeries?, tUtc: Long): Boolean {
    if (series == null || series.status == "outside") return false
    series.hailUnreadUntilUtc?.let { return tUtc <= it }
    if (series.status != "ok" || series.stepEndUtc.isEmpty()) return true
    val amid = tUtc > series.stepEndUtc.first() - 900L && tUtc <= series.stepEndUtc.last()
    return amid && lookupGustHail15m(series, tUtc)?.hailKgM2 == null
  }

  /**
   * `/v1/points` `hourly`: `timeUtc` is the START of the hour (`[time_utc, time_utc + 3600)`).
   */
  fun lookupHourly(hours: List<RouteHourlyPoint>, tUtc: Long): RouteHourlyPoint? =
    hours.firstOrNull { h -> tUtc >= h.timeUtc && tUtc < h.timeUtc + 3600L }

  internal fun samplePenalty(
    profile: RouteProfile,
    rainMmH: Double?,
    precipProbPct: Double?,
    gustKmh: Double?,
    hailKgM2: Double?,
    warnings: List<RouteWarning>,
    hailSmallKgM2: Double = RouteMath.HAIL_SMALL_KG_M2,
  ): Double =
    weatherPenalty(profile, rainMmH, precipProbPct, gustKmh, hailKgM2, hailSmallKgM2) + warningPenalty(warnings)

  private fun weatherPenalty(
    profile: RouteProfile,
    rainMmH: Double?,
    precipProbPct: Double?,
    gustKmh: Double?,
    hailKgM2: Double?,
    hailSmallKgM2: Double,
  ): Double {
    var total = 0.0
    if (rainMmH != null && rainMmH > 0.0) {
      val weight =
        if (precipProbPct != null && rainMmH < 0.3 && precipProbPct < 30.0) 0.6
        else 1.0
      val rainCost =
        when (profile) {
          RouteProfile.CAR ->
            when {
              rainMmH < 1.0 -> rainMmH * 2.0
              rainMmH < 4.0 -> 2.0 + (rainMmH - 1.0) * 4.0
              else -> 14.0 + (rainMmH - 4.0) * 10.0
            }
          RouteProfile.BIKE, RouteProfile.FOOT ->
            when {
              rainMmH < 0.2 -> 0.0
              rainMmH < 2.0 -> 2.0 + (rainMmH - 0.2) * 10.0
              else -> 20.0 + (rainMmH - 2.0) * 15.0
            }
        }
      total += rainCost * weight
    }

    if (gustKmh != null) {
      total +=
        when (profile) {
          RouteProfile.CAR ->
            when {
              gustKmh < 65.0 -> 0.0
              gustKmh < 90.0 -> 5.0 + (gustKmh - 65.0) * 1.2
              else -> 35.0 + (gustKmh - 90.0) * 3.0
            }
          RouteProfile.BIKE ->
            when {
              gustKmh < 35.0 -> 0.0
              gustKmh < 55.0 -> 8.0 + (gustKmh - 35.0) * 1.5
              else -> 38.0 + (gustKmh - 55.0) * 3.5
            }
          RouteProfile.FOOT ->
            when {
              gustKmh < 40.0 -> 0.0
              gustKmh < 65.0 -> 8.0 + (gustKmh - 40.0) * 1.5
              else -> 45.5 + (gustKmh - 65.0) * 3.5
            }
        }
    }

    if (hailKgM2 != null && RouteMath.isHail(hailKgM2, hailSmallKgM2)) {
      total += if (profile == RouteProfile.CAR) 100.0 + hailKgM2 * 5.0 else 200.0 + hailKgM2 * 10.0
    }
    return total
  }

  private fun warningPenalty(warnings: List<RouteWarning>): Double {
    var best = 0.0
    for (w in warnings) {
      val cost =
        when (w.level) {
          "RED" -> 150.0
          "ORANGE" -> 40.0
          "YELLOW" -> 5.0
          else -> 0.0
        }
      if (cost > best) best = cost
    }
    return best
  }

  private fun aggregateResolution(resolutions: Array<CriterionResolution>): CriterionResolution {
    val distinct = resolutions.toSet()
    return if (distinct.size == 1) distinct.first() else CriterionResolution.MIXED
  }
}

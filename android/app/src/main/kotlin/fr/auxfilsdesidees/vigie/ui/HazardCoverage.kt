package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.PointNow

/**
 * Evaluates the explicit hazard-coverage contract on `/v1/point` (`local_alert_level`, `hazards_coverage`,
 * `hazards_sources_ok`, `hazards_sources_total`), covering global hazards within a 500 km watch radius (distinct
 * from official place warnings on `/v1/vigilances`).
 *
 * [Report.isAllClear] is `true` ONLY when [Status.Complete] and `alertLevel == "GREEN"`. Degraded or missing
 * coverage (`Unavailable`, `Partial`, `Unknown`) or a null `alertLevel` never yields all-clear.
 */
object HazardCoverage {
  enum class Status { Complete, Partial, Unavailable, Unknown }

  data class Report(
    val status: Status,
    val alertLevel: String?,
    val sourcesOk: Int?,
    val sourcesTotal: Int?,
    val isAllClear: Boolean,
  ) {
    /** Whether [alertLevel] indicates an elevated non-green level (`YELLOW`, `ORANGE`, `RED`). */
    val hasElevatedAlert: Boolean
      get() = alertLevel == "YELLOW" || alertLevel == "ORANGE" || alertLevel == "RED"
  }

  fun assess(point: PointNow): Report {
    val rawStatus =
      when (point.hazardsCoverage) {
        "complete" -> Status.Complete
        "partial" -> Status.Partial
        "unavailable" -> Status.Unavailable
        else -> Status.Unknown
      }
    val status =
      if (rawStatus == Status.Complete && (point.hazardsSourcesTotal == 0 || point.hazardsSourcesOk == 0)) Status.Unavailable
      else rawStatus
    val level = point.alertLevel
    return Report(
      status = status,
      alertLevel = level,
      sourcesOk = point.hazardsSourcesOk,
      sourcesTotal = point.hazardsSourcesTotal,
      isAllClear = status == Status.Complete && level == "GREEN",
    )
  }
}

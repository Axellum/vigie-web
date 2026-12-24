package fr.auxfilsdesidees.vigie.data

/**
 * Whether the official warnings of a place were read, from what the API says of each source (`coverage` of `/v1/vigilances`).
 * The API answers 200 with an empty list when every source failed, and keeps the last copy of a source for as long as it has
 * one: « none in force » may only be said once the sources that would tell were read, and recently. The site follows the same
 * rule for a country (vigie-web `src/lib/warningsRead.ts`). Pure functions: tested on the JVM.
 */
object WarningsRead {
  /** One source of one country: [status] is « ok », « stale » (its last copy, read [ageS] seconds ago) or « unavailable ». */
  data class Source(val source: String?, val id: String?, val country: String?, val status: String?, val ageS: Long?)

  /** An older read no longer proves that nothing is in force. */
  const val MAX_AGE_S = 3 * 3600L

  private const val RIVERS = "vigicrues"

  /** Sources of one hazard only: read or not, they say nothing of the country's other warnings. */
  private val SINGLE_HAZARD = setOf(RIVERS, "tsunami")

  /** The same for a service of the WMO's exchange, known by its id: NVE in Norway (floods, landslides, avalanches). */
  private val SINGLE_HAZARD_IDS = setOf("no-nve-xx")

  private fun general(s: Source): Boolean = s.source !in SINGLE_HAZARD && s.id !in SINGLE_HAZARD_IDS

  private fun answered(s: Source): Boolean = s.status == "ok" || (s.status == "stale" && s.ageS != null && s.ageS <= MAX_AGE_S)

  /**
   * True when, in each country of the place (two within 2 km of a border), a general source answered; the single-hazard ones
   * count only in a country without any other. Without [sources] nothing tells that one failed: read.
   */
  fun read(sources: List<Source>): Boolean =
    sources
      .groupBy { it.country }
      .values
      .all { ofCountry -> ofCountry.filter(::general).ifEmpty { ofCountry }.any(::answered) }

  /**
   * In each country, the age of the most recent copy among its general sources when none of them answered; the oldest of the
   * countries, null when no copy is served.
   */
  fun copyAgeS(sources: List<Source>): Long? =
    sources
      .groupBy { it.country }
      .values
      .mapNotNull { ofCountry ->
        val telling = ofCountry.filter(::general).ifEmpty { ofCountry }
        if (telling.any { it.status == "ok" }) null else telling.filter { it.status == "stale" }.mapNotNull { it.ageS }.minOrNull()
      }
      .maxOrNull()

  /** The same for the rivers' warnings alone (Vigicrues). */
  fun riversRead(sources: List<Source>): Boolean = sources.isEmpty() || sources.any { it.source == RIVERS && answered(it) }
}

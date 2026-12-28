package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Snapshot

/**
 * The warnings the head says: the official ones of the place ([official]), and, null when they have nothing to say, the coastal one over
 * the first [beach] followed and the [hazards] watched around. Made of what was read alone, never of the blocks of the Accueil: the head
 * is not one of them, so that none can be taken off, added or moved so as to hide a warning in force.
 */
internal data class HeadWarnings(val official: Vigil.Report, val beach: Vigil.Report?, val hazards: HazardCoverage.Report?) {
  /** The official ones, when the head has words for them. */
  val place: Vigil.Report?
    get() = official.takeIf { Vigil.inWords(it.status) }

  /** Whether the mark of the head is that of the beach, whose warning is the strongest one found: no green check beside it, nor a lower colour. */
  val beachMark: Boolean
    get() = beach != null && (official.view.live.isEmpty() || Vigil.rank(beach.view.level) > Vigil.rank(official.view.level))

  companion object {
    /** The warnings of [snap] at [nowUtc]; [stale]: what was read is too old, or the last read failed. */
    fun of(snap: Snapshot, nowUtc: Long, stale: Boolean): HeadWarnings {
      val official = Vigil.report(snap.vigilances, nowUtc, stale)
      val hazards = HazardCoverage.assess(snap.point)
      val told = hazards.hasElevatedAlert || hazards.status == HazardCoverage.Status.Unavailable || hazards.status == HazardCoverage.Status.Partial
      return HeadWarnings(official, Vigil.beach(snap.favourite, official, nowUtc, stale), hazards.takeIf { told })
    }
  }
}

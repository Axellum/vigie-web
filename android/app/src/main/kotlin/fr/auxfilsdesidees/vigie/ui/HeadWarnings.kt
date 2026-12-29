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
    /**
     * What the head of the page [state] says at [nowUtc]. The beach is read with the weather and is as old as it: the warnings of the place
     * read without it say nothing new of the beach, and those kept from before do not make it older.
     */
    fun of(state: HomeState.Ready, nowUtc: Long): HeadWarnings {
      val snap = state.snapshot
      return of(snap, nowUtc, Vigil.isStale(snap, nowUtc, state.warningsFailed), beachStale = Vigil.isStale(snap.point.serverUtc, nowUtc, state.failed))
    }

    /** The warnings of [snap] at [nowUtc]; [stale]: what was read is too old, or the last read failed; [beachStale]: the same for those of the beach. */
    fun of(snap: Snapshot, nowUtc: Long, stale: Boolean, beachStale: Boolean = stale): HeadWarnings {
      val official = Vigil.report(snap.vigilances, nowUtc, stale)
      val hazards = HazardCoverage.assess(snap.point)
      val told = hazards.hasElevatedAlert || hazards.status == HazardCoverage.Status.Unavailable || hazards.status == HazardCoverage.Status.Partial
      return HeadWarnings(official, Vigil.beach(snap.favourite, official, nowUtc, beachStale), hazards.takeIf { told })
    }
  }
}

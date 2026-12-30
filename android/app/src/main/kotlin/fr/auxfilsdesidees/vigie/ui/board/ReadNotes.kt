package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.ui.NearbyRead
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.waiting

/**
 * What a page made of several reads says of those that failed, each named, under its title: the head of the card tells only when the
 * place itself was read. A copy that could not be read again and is old says when it was read, by the rule and in the words of the Mer
 * tab; a source that never answered says so, where its block was simply not there. Pure.
 */
internal object ReadNotes {
  private const val NBSP = '\u00A0'

  /**
   * A source of a page: its [name] and its last [read]. [dated]: its old copy says when it was read; not for what tells its own day
   * (the snow of the model) or was computed ahead (the tide). [missed]: said when nothing of it could be read; not where the page says
   * it already.
   */
  class Source(val name: String, val read: NearbyRead?, val dated: Boolean = true, val missed: Boolean = true)

  /** « Météo, avalanches : données de 14 h 05, il y a 2 h », then « Neige au sol : pas de réponse pour le moment »; empty when all is well. */
  fun of(sources: List<Source>, now: Long, offsetS: Int): List<String> {
    val failed = sources.filter { it.read?.failed == true }
    // A copy that had nothing to show is no copy: a bulletin may have come since.
    val old = failed.filter { it.dated && it.read?.value != null && now - it.read.readUtc >= Words.OLD_READ_S }
    val silent = failed.filter { it.missed && it.read?.value == null }
    return old.groupBy { Words.readTime(it.read!!.readUtc, now, offsetS) }.map { (time, them) -> said(them, Lang.pick("données ", "data ") + time) } +
      listOfNotNull(silent.takeIf { it.isNotEmpty() }?.let { said(it, Lang.pick("pas de réponse pour le moment", "no answer for now")) })
  }

  private fun said(them: List<Source>, what: String): String {
    val names = them.map { it.name }.distinct().mapIndexed { i, n -> if (i == 0) n else n.replaceFirstChar(Char::lowercase) }
    return names.joinToString(", ") + Lang.pick("$NBSP: ", ": ") + what
  }

  /** Of two reads of one source (the top and the foot of an area), the one to tell of: failed first, then the older. */
  fun worst(a: NearbyRead?, b: NearbyRead?): NearbyRead? =
    listOfNotNull(a, b).filter { it.value != null }.sortedWith(compareByDescending<NearbyRead> { it.failed }.thenBy { it.readUtc }).firstOrNull()

  /** What a page whose reads all have nothing to show is waiting for. */
  enum class Wait {
    /** At least one was not heard of yet. */
    Reading,
    /** None is on its way, and one or more never answered. */
    Unread,
    /** All were read: there is nothing on this place. */
    Nothing,
  }

  fun wait(reads: List<NearbyRead?>): Wait =
    when {
      reads.any { it.waiting } -> Wait.Reading
      reads.any { it?.known != true } -> Wait.Unread
      else -> Wait.Nothing
    }

  fun weather(): String = Lang.pick("Météo", "Weather")

  fun avalanches(): String = "Avalanches"

  fun snow(): String = Lang.pick("Neige au sol", "Snow on the ground")

  fun tide(): String = Lang.pick("Marée", "Tide")

  fun bathing(): String = Lang.pick("Qualité de l’eau", "Water quality")

  fun normals(): String = Lang.pick("Normales du mois", "Normals of the month")
}

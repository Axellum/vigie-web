package fr.auxfilsdesidees.vigie.ui.scene

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull

/**
 * Goes from an hour to another (the site's `ScenePlayer`), whatever paints them: [A] what is asked, [P] what [paint] makes of it, out
 * of the thread of the screen. [now]: a clock in ms. Pure, so that its rules are tested without a screen.
 *
 * One hour is worked out at a time: a finger that slides over ten hours sees those there was time for, then the last, and none is
 * waited for.
 */
internal class ScenePlayer<A : Any, P : Any>(private val now: () -> Long, private val paint: suspend (A) -> P) {
  private val wanted = MutableStateFlow<A?>(null)

  /** The hours painted lately, the last used last. */
  private val kept = LinkedHashMap<A, P>()
  private var since = 0L

  /** The hour being left, while it changes, and the one shown. */
  private var from: P? = null
  private var to: P? = null

  /** What a frame draws: from an hour to another, [share] of the way; the same one twice when nothing changes. */
  class Showing<P>(val from: P, val to: P, val share: Double)

  /** What is on show now; null before the first hour. */
  fun showing(): Showing<P>? {
    val to = to ?: return null
    val share = share()
    return Showing(from ?: to, to, share)
  }

  fun show(ask: A) {
    wanted.value = ask
  }

  /** Starts on an hour painted before, for another page: it is on show at once. */
  fun start(ask: A, painted: P) {
    kept[ask] = painted
    to = painted
    wanted.value = ask
  }

  /** Works the hours asked out, until it is cancelled. [still]: nothing may move, an hour chosen shows at once. [shown]: one has come. */
  suspend fun work(still: () -> Boolean, shown: () -> Unit) {
    wanted.filterNotNull().collect { ask ->
      go(painted(ask), still())
      shown()
    }
  }

  private suspend fun painted(ask: A): P {
    val painted = kept.remove(ask) ?: paint(ask)
    kept[ask] = painted
    // Those on the screen are still laid down.
    val old = kept.values.iterator()
    while (kept.size > KEPT && old.hasNext()) old.next().let { if (it !== painted && it !== from && it !== to) old.remove() }
    return painted
  }

  private fun go(painted: P, still: Boolean) {
    // The hour shown, or on its way, asked again (the clock of the page goes by the minute): nothing changes.
    if (painted === to) return
    val t = now()
    if (painted === from) {
      // Back to the hour being left: the change goes the other way, from where it was.
      from = to
      since = t - maxOf(0, CHANGE_MS - (t - since))
    } else {
      // Asked in the middle of a change: it goes on from the nearer of the two hours.
      from = if (share() < 0.5) from ?: to else to
      since = t
    }
    if (still) from = null
    to = painted
  }

  /** How far the light has gone from the hour before to this one, 0 to 1. */
  private fun share(): Double {
    if (from == null) return 1.0
    val f = smooth(0.0, 1.0, (now() - since) / CHANGE_MS.toDouble())
    if (f >= 1) from = null
    return f
  }

  /** The change ends now: the scene stops moving. */
  fun settle() {
    from = null
  }

  companion object {
    /** How long the light takes to go from an hour to another (ms). */
    const val CHANGE_MS = 320L

    /** Hours kept painted: a step back costs nothing. Each costs a few MB, and a long slide is past them anyway. */
    const val KEPT = 3
  }
}

package fr.auxfilsdesidees.vigie.ui

import android.content.Context
import android.os.PowerManager
import android.os.SystemClock
import androidx.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.ui.scene.ScenePictures
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

/*
 * The pages of the places beside the one shown, made ready while nothing moves: the finger then only slides them in. Before, a page was made under the finger, which
 * held the slide for 0.1 to 0.3 s, and its landscape painted once it was there, 0.3 to 1.2 s after the finger (a phone of the middle range, 2026-12-31).
 */

/** Whether some of the page is on the screen: false for one made ready beside it, which then keeps no picture of its bands on the graphics chip. */
internal val LocalPageInView = staticCompositionLocalOf<() -> Boolean> { { true } }

/** The next page to make around [at], of [count]: the one on the [way] the finger went (1 or −1), then the one on the other side; null once both are [made]. */
internal fun nextAhead(at: Int, count: Int, way: Int, made: Set<Int>): Int? = listOf(at + way, at - way).firstOrNull { it in 0 until count && it !in made }

/** Which pages of the places are made. [at]: the one on show; [clock]: a clock in ms; [busy]: a picture is being painted, the one on show first of all. */
internal class PagesAhead(private var at: Int, private val clock: () -> Long, private val busy: () -> Boolean = { false }) : NestedScrollConnection {
  /** Those made ready, by their rank; of the tab on show only. */
  private var made by mutableStateOf(setOf(at))
  private var movedMs = 0L
  private var way = 1

  init {
    opens()
  }

  /** The page on show is itself being made, or the app comes back to it: it goes first. */
  fun opens() {
    movedMs = clock() + FIRST_MS - QUIET_MS
  }

  fun has(page: Int): Boolean = page in made

  /** A finger or a fling moves something, up, down or sideways. */
  override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
    movedMs = clock()
    return Offset.Zero
  }

  /** The page [page] is on show, its slide over: only those beside it stay, none where they are not to be made ([beside]). */
  fun settled(page: Int, beside: Boolean = true) {
    if (page != at) {
      way = if (page > at) 1 else -1
      movedMs = clock() - QUIET_MS + SETTLED_MS
    }
    at = page
    made = if (beside) made.filterTo(mutableSetOf(page)) { abs(it - page) <= 1 } else setOf(page)
  }

  /** The app is being left: the phone gets the memory of the pages beside back. */
  fun left() {
    made = setOf(at)
  }

  /** Makes the pages beside the one on show, of [count], one at a time and never while something moves. */
  suspend fun make(count: Int) {
    while (true) {
      val next = nextAhead(at, count, way, made) ?: return
      while (true) {
        // Its picture painted, the page on show gets the screen before another is made.
        if (busy()) breathe()
        val rest = movedMs + QUIET_MS - clock()
        if (rest <= 0) break
        delay(rest)
      }
      made = made + next
      // One, then a breath: a touch in between goes first.
      breathe()
    }
  }

  private fun breathe() {
    movedMs = maxOf(movedMs, clock() - QUIET_MS + BREATH_MS)
  }

  companion object {
    /** How long nothing must have moved. */
    const val QUIET_MS = 450L

    /** Less once a page has slid in: the next one may come as fast. */
    const val SETTLED_MS = 120L

    /** More when it is itself being made, as the app opens, comes back or its tab changes. */
    const val FIRST_MS = 900L
    const val BREATH_MS = 250L
  }
}

/** The [PagesAhead] of [pager], whose pages are [keys], for [tab]: another tab, or other places, and they are made again. None on a phone with little memory, nor on its battery saver. */
@Composable
internal fun rememberPagesAhead(pager: PagerState, keys: List<String>, tab: Any): PagesAhead {
  val context = LocalContext.current.applicationContext
  val owner = LocalLifecycleOwner.current
  val pages = remember(pager, keys, tab) { PagesAhead(pager.currentPage, SystemClock::elapsedRealtime, ScenePictures::painting) }
  LaunchedEffect(pages, owner) {
    val roomy = ScenePictures.roomy(context)
    // Once stopped, nothing is composed any more and they would stay.
    owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
      pages.opens()
      try {
        snapshotFlow { pager.settledPage }
          .collectLatest {
            val beside = roomy && context.getSystemService(PowerManager::class.java)?.isPowerSaveMode != true
            pages.settled(it, beside)
            if (beside) pages.make(keys.size)
          }
      } finally {
        pages.left()
      }
    }
  }
  return pages
}

/**
 * The reads of a page made ready beside the one on show: what the phone keeps a copy of comes at once, and nothing is asked of the server until the page is [shown], or
 * the finger brings it in: it then asks for all it did. A phone opened on one place asks for that one alone, as before.
 */
internal class ReadsAhead(private val nearby: NearbyViewModel, private val sea: SeaViewModel) {
  private var shown = false
  private val later = LinkedHashMap<String, () -> Unit>()

  fun show(on: Boolean) {
    shown = on
    if (!on) return
    val asks = later.values.toList()
    later.clear()
    asks.forEach { it() }
  }

  private fun later(name: String, copy: () -> Unit, ask: () -> Unit) {
    copy()
    later[name] = ask
  }

  val nearbyReads: NearbyReads =
    object : NearbyReads by nearby {
      override fun ask(ask: Pair<String, String>, maxAgeS: Long, parse: (String) -> Any?, pulled: Boolean) =
        if (shown) nearby.ask(ask, maxAgeS, parse, pulled) else later(ask.first, { nearby.copy(ask.first, parse) }) { nearby.ask(ask, maxAgeS, parse, pulled) }

      override fun askEnds(a: SkiArea, maxAgeS: Long, pulled: Boolean) =
        if (shown) nearby.askEnds(a, maxAgeS, pulled) else later("${a.id} ends", { nearby.copyEnds(a) }) { nearby.askEnds(a, maxAgeS, pulled) }
    }

  val seaReads: SeaReads =
    object : SeaReads by sea {
      override fun ask(spotId: String, maxAgeS: Long) = if (shown) sea.ask(spotId, maxAgeS) else later("spot $spotId", { sea.copy(spotId) }) { sea.ask(spotId, maxAgeS) }
    }
}

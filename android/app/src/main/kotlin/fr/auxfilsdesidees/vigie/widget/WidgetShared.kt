package fr.auxfilsdesidees.vigie.widget

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import fr.auxfilsdesidees.vigie.Lang
import kotlin.math.abs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * What the sizes of one widget share while its session lives. Glance composes a widget once for each size the home screen
 * asks for ([androidx.glance.appwidget.SizeMode.Exact]), each size with its own `remember`. On the Pixel 6 Pro that is three
 * sizes: two upright, a few dp apart but just as wide, and one lying. Each size read the place again, so a widget read it three
 * times per redraw. The two upright sizes also painted the same blocks twice, pixel for pixel: a third of the pictures,
 * 350 to 410 ms of the main thread per redraw of a widget of four cells by four (2026-12-15). Here the place is read once for all the sizes,
 * and a block is painted once for all the sizes that draw it the same, then handed to each.
 *
 * Used from the widget's composition only (one thread).
 */
internal class WidgetShared(first: Content, initialLangEn: Boolean = Lang.en) {
  /** What the widget shows, the same object for all its sizes. */
  var content: Content by mutableStateOf(first)
    private set

  private var loadedLangEn: Boolean = initialLangEn
  private val reading = Mutex()

  /** Read [content] again with [read] when [key], [stamp] or [langEn] changed; the other sizes then find it read. */
  suspend fun follow(key: String?, stamp: Long, langEn: Boolean = Lang.en, read: suspend () -> Content) {
    reading.withLock {
      if (content.key != key || content.stamp != stamp || loadedLangEn != langEn) {
        content = read()
        loadedLangEn = langEn
      }
    }
  }

  /** The blocks painted for [content], handed to every size that draws them the same. */
  val pictures = WidgetPictures()
}

/**
 * The pictures of one widget, painted once for all its sizes ([WidgetShared]). Used from the widget's composition only (one
 * thread).
 */
internal class WidgetPictures {
  private val sizes = ArrayList<Pair<Float, Float>>()

  /**
   * The size (dp) the pictures of a widget of [w] × [h] are painted at: one already asked for when it is within [NEAR] dp both
   * ways. The two upright sizes the home screen asks for then share their pictures, and the system counts them once.
   */
  fun size(w: Float, h: Float): Pair<Float, Float> =
    sizes.firstOrNull { abs(it.first - w) <= NEAR && abs(it.second - h) <= NEAR } ?: (w to h).also { sizes += it }

  private var paintedFor: Any? = null
  private val painted = HashMap<List<Any?>, Any?>()

  /**
   * The picture [key] of [view], painted by [paint] the first time a size asks for it. [key] holds everything else [paint]
   * depends on; a new [view] (a new read) forgets the pictures of the old one.
   */
  @Suppress("UNCHECKED_CAST")
  fun <T> of(view: Any, key: List<Any?>, paint: () -> T): T {
    if (view !== paintedFor) {
      painted.clear()
      paintedFor = view
    }
    if (key in painted) return painted[key] as T
    return paint().also { painted[key] = it }
  }

  private companion object {
    const val NEAR = 8f
  }
}

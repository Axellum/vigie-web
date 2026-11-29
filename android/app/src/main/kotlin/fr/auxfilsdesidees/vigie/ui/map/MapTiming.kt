package fr.auxfilsdesidees.vigie.ui.map

import android.os.SystemClock
import android.util.Log

/**
 * How long the sea map takes to show, in the log (tag `VigieMap`), from the moment its screen is composed: when its style
 * is given to MapLibre, when MapLibre has loaded it, its first frame drawn with it, when it is drawn with every tile, and
 * when the pins are on it. Each step is written once per opening of the map, to measure it on a phone
 * (`adb logcat -s VigieMap`). Nothing else is written: no place, no position.
 */
internal class MapTiming(private val clock: () -> Long = SystemClock::elapsedRealtime) {
  private val start = clock()
  private val seen = HashSet<String>()

  /** Writes [step] with the time since the screen was composed, the first time only. */
  fun mark(step: String) {
    if (!seen.add(step)) return
    Log.i(TAG, "$step +${clock() - start} ms")
  }

  private companion object {
    const val TAG = "VigieMap"
  }
}

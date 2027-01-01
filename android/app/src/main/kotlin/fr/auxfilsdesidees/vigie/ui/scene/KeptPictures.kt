package fr.auxfilsdesidees.vigie.ui.scene

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import java.util.concurrent.atomic.AtomicInteger

/**
 * The latest pictures painted, up to [most] bytes of them, whatever page they were for: the place one comes back to, or its Accueil after its page Mer, shows its
 * own at once. [bytes]: what one weighs. The one used last goes last. On the thread of the screen or not.
 */
internal class KeptPictures<K : Any, P : Any>(private val most: Long, private val bytes: (P) -> Long) {
  private val kept = LinkedHashMap<K, P>(8, 0.75f, true)
  private var held = 0L

  @Synchronized operator fun get(key: K): P? = kept[key]

  @Synchronized
  operator fun set(key: K, picture: P) {
    kept.put(key, picture)?.let { held -= bytes(it) }
    held += bytes(picture)
    val old = kept.entries.iterator()
    while (held > most && old.hasNext()) {
      held -= bytes(old.next().value)
      old.remove()
    }
  }

  @Synchronized
  fun clear() {
    kept.clear()
    held = 0
  }
}

/** A picture asked for: a place at an hour, in its size. */
internal data class PictureKey(val place: DrawnPlace, val ask: SceneAsk, val width: Int, val height: Int, val room: Room)

/**
 * The [KeptPictures] of the app. A cover weighs 3.5 to 6 MB: those of the place shown and of the two beside it hold in it, each with the scene that painted it, closed,
 * for its frames. A phone with little memory keeps the last one, and all of it is given back when the app leaves the screen or the phone runs short.
 */
internal object ScenePictures {
  private const val MOST = 20L shl 20
  private const val LEAST = 6L shl 20

  @Volatile private var kept: KeptPictures<PictureKey, Painted>? = null

  fun of(context: Context): KeptPictures<PictureKey, Painted> =
    kept
      ?: synchronized(this) {
        kept
          ?: KeptPictures<PictureKey, Painted>(if (roomy(context)) MOST else LEAST, Painted::bytes).also {
            context.applicationContext.registerComponentCallbacks(Trim(it::clear))
            kept = it
          }
      }

  private val paintings = AtomicInteger()

  /** Whether a picture is being painted. */
  fun painting(): Boolean = paintings.get() > 0

  suspend fun <T> painted(paint: suspend () -> T): T {
    paintings.incrementAndGet()
    try {
      return paint()
    } finally {
      paintings.decrementAndGet()
    }
  }

  /** Whether the phone has memory enough for pictures nobody looks at yet. */
  fun roomy(context: Context): Boolean = context.getSystemService(ActivityManager::class.java)?.let { !it.isLowRamDevice && it.memoryClass >= ROOMY_MB } ?: false

  /** The heap of an app, in MB, on the phones with little memory: 128 or less. */
  private const val ROOMY_MB = 192
}

/** Lets go ([clear]) when the phone runs short of memory, or no longer shows the app. */
internal class Trim(private val clear: () -> Unit) : ComponentCallbacks2 {
  override fun onConfigurationChanged(newConfig: Configuration) {}

  @Deprecated("Deprecated in Java") override fun onLowMemory() = clear()

  override fun onTrimMemory(level: Int) {
    if (shortOf(level)) clear()
  }
}

/** Whether a level of [ComponentCallbacks2.onTrimMemory] says to: all but the first of those while the app is shown. */
@Suppress("DEPRECATION") internal fun shortOf(level: Int): Boolean = level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW

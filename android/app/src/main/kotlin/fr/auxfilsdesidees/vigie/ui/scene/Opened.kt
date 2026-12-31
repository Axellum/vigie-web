package fr.auxfilsdesidees.vigie.ui.scene

/**
 * What is long to open and heavy to hold, on the thread of the screen: opened when it is first used, and closed as soon as nobody keeps it ([keep]) nor uses it.
 * Used again after that, it is opened again.
 */
internal class Opened<S : Any>(private val open: () -> S, private val close: (S) -> Unit) {
  private var held: Lazy<S>? = null
  private var uses = 0
  private var kept = false

  /** [block] opens it where it reads it, out of the thread of the screen. */
  suspend fun <T> use(block: suspend (Lazy<S>) -> T): T {
    val it = held ?: lazy(open).also { held = it }
    uses++
    try {
      return block(it)
    } finally {
      uses--
      letGo()
    }
  }

  fun keep(on: Boolean) {
    kept = on
    letGo()
  }

  private fun letGo() {
    // Never under a use: its end closes it.
    if (kept || uses > 0) return
    held?.let { if (it.isInitialized()) close(it.value) }
    held = null
  }
}

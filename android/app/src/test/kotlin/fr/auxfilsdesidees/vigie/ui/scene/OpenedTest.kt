package fr.auxfilsdesidees.vigie.ui.scene

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the land a picture is painted from is read, and when it is let go: a phone holds three pictures and one land. */
@OptIn(ExperimentalCoroutinesApi::class)
class OpenedTest {
  private val told = ArrayList<String>()
  private var count = 0
  private val land = Opened({ (++count).also { told += "open $it" } }, { told += "close $it" })

  @Test
  fun `for a page nobody sees, it goes as soon as the hour is painted`() = runTest {
    assertEquals(1, land.use { it.value })
    assertEquals(listOf("open 1", "close 1"), told)
    assertEquals(2, land.use { it.value })
  }

  @Test
  fun `while its picture is seen, it stays from an hour to the next, however long`() = runTest {
    land.keep(true)
    repeat(3) { land.use { it.value } }
    assertEquals(listOf("open 1"), told)
    land.keep(false)
    assertEquals(listOf("open 1", "close 1"), told)
  }

  @Test
  fun `it is never closed under a painting, but at its end`() = runTest {
    val gate = CompletableDeferred<Unit>()
    land.keep(true)
    val painting = launch { land.use { it.value; gate.await() } }
    runCurrent()
    land.keep(false)
    land.use { it.value }
    assertEquals(listOf("open 1"), told)
    gate.complete(Unit)
    painting.join()
    assertEquals(listOf("open 1", "close 1"), told)
  }

  @Test
  fun `a painting given up closes it too, and one never opened has nothing to close`() = runTest {
    val painting = launch { land.use { it.value; CompletableDeferred<Unit>().await() } }
    runCurrent()
    painting.cancel()
    painting.join()
    assertEquals(listOf("open 1", "close 1"), told)
    land.use {}
    land.keep(false)
    assertEquals(listOf("open 1", "close 1"), told)
  }

  @Test
  fun `the waves go on from an hour to the next, whatever scene draws them`() {
    val waves = Waves()
    val first = waves.at(10.0, 10.0)
    assertEquals(first + 0.01, waves.at(10.1, 10.0), 1e-9)
    // The period changes with the hour, and the picture stood still for a while: a step, never a jump.
    val then = waves.at(10.2, 5.0)
    assertEquals(first + 0.03, then, 1e-9)
    assertTrue(waves.at(60.0, 5.0) - then <= 0.2 / 5 + 1e-9)
    // The clock of the motion starts again: they wait.
    assertEquals(waves.at(60.0, 5.0), waves.at(0.0, 5.0), 1e-9)
  }
}

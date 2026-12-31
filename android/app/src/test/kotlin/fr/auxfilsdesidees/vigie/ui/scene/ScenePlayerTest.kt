package fr.auxfilsdesidees.vigie.ui.scene

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules of the site's player (`player.test.ts`): one hour at a time, the last one asked, a change that never jumps. */
@OptIn(ExperimentalCoroutinesApi::class)
class ScenePlayerTest {
  private class Picture(val hour: Int)

  private class Bench(scope: TestScope, var still: Boolean = false) {
    var ms = 1_000L
    val painted = ArrayList<Int>()
    var shown = 0

    /** Where set, a painting waits for it. */
    var gate: CompletableDeferred<Unit>? = null
    val player =
      ScenePlayer<Int, Picture>({ ms }) {
        painted += it
        gate?.await()
        Picture(it)
      }

    init {
      scope.backgroundScope.launch { player.work({ still }) { shown++ } }
    }

    fun state(): Triple<Int?, Int?, Double?> = player.showing().let { Triple(it?.from?.hour, it?.to?.hour, it?.share) }
  }

  private fun bench(still: Boolean = false, test: TestScope.(Bench) -> Unit) = runTest { test(Bench(this, still)) }

  private fun TestScope.ask(b: Bench, hour: Int) {
    b.player.show(hour)
    runCurrent()
  }

  @Test
  fun `the first hour shows at once, and nothing before it`() = bench { b ->
    assertNull(b.player.showing())
    ask(b, 8)
    assertEquals(Triple(8, 8, 1.0), b.state())
    assertEquals(1, b.shown)
  }

  @Test
  fun `an hour painted before, for another page, is there from the start and is not painted again`() = bench { b ->
    b.player.start(8, Picture(8))
    assertEquals(Triple(8, 8, 1.0), b.state())
    ask(b, 8)
    assertEquals(emptyList<Int>(), b.painted)
    ask(b, 9)
    assertEquals(listOf(9), b.painted)
    assertEquals(Triple(8, 9, 0.0), b.state())
  }

  @Test
  fun `an hour is reached over the one before, in the time of the change`() = bench { b ->
    ask(b, 8)
    ask(b, 9)
    assertEquals(Triple(8, 9, 0.0), b.state())
    b.ms += ScenePlayer.CHANGE_MS / 2
    assertEquals(Triple(8, 9, 0.5), b.state())
    b.ms += ScenePlayer.CHANGE_MS / 2
    assertEquals(Triple(9, 9, 1.0), b.state())
  }

  @Test
  fun `back to the hour being left, the change goes the other way from where it was`() = bench { b ->
    ask(b, 8)
    ask(b, 9)
    b.ms += ScenePlayer.CHANGE_MS / 4
    val gone = b.state().third!!
    ask(b, 8)
    val (from, to, share) = b.state()
    assertEquals(9 to 8, from to to)
    assertEquals(1 - gone, share!!, 1e-9)
  }

  @Test
  fun `another hour in the middle of a change starts from the nearer of the two`() = bench { b ->
    ask(b, 8)
    ask(b, 9)
    b.ms += ScenePlayer.CHANGE_MS / 4
    ask(b, 10)
    assertEquals(Triple(8, 10, 0.0), b.state())
    b.ms += ScenePlayer.CHANGE_MS * 3 / 4
    ask(b, 11)
    assertEquals(Triple(10, 11, 0.0), b.state())
  }

  @Test
  fun `one hour is worked out at a time, then the last one asked`() = bench { b ->
    val gate = CompletableDeferred<Unit>()
    b.gate = gate
    ask(b, 8)
    for (h in 9..17) ask(b, h)
    assertEquals(listOf(8), b.painted)
    gate.complete(Unit)
    runCurrent()
    assertEquals(listOf(8, 17), b.painted)
    assertEquals(17, b.state().second)
  }

  @Test
  fun `the last hours stay painted, the oldest goes`() = bench { b ->
    for (h in listOf(8, 9, 10, 9, 8)) {
      ask(b, h)
      b.ms += ScenePlayer.CHANGE_MS
      b.state()
    }
    assertEquals(listOf(8, 9, 10), b.painted)
    ask(b, 11)
    b.ms += ScenePlayer.CHANGE_MS
    b.state()
    // 10 was the oldest used.
    ask(b, 9)
    ask(b, 10)
    assertEquals(listOf(8, 9, 10, 11, 10), b.painted)
  }

  @Test
  fun `still, an hour chosen shows at once`() = bench(still = true) { b ->
    ask(b, 8)
    ask(b, 9)
    assertEquals(Triple(9, 9, 1.0), b.state())
  }

  @Test
  fun `a scene that stops in the middle of a change ends on the hour asked`() = bench { b ->
    ask(b, 8)
    ask(b, 9)
    b.ms += ScenePlayer.CHANGE_MS / 4
    b.player.settle()
    assertEquals(Triple(9, 9, 1.0), b.state())
  }

  @Test
  fun `the hour shown asked again changes nothing`() = bench { b ->
    ask(b, 8)
    val before = b.player.showing()!!.to
    ask(b, 8)
    assertSame(before, b.player.showing()!!.to)
    assertEquals(1, b.painted.size)
    assertTrue(b.state().third == 1.0)
  }
}

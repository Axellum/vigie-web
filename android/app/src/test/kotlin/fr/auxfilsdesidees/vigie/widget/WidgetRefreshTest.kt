package fr.auxfilsdesidees.vigie.widget

import androidx.work.Constraints
import androidx.work.NetworkType
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetRefreshTest {
  @Test
  fun `the half-hourly work runs without network, the read of a widget just placed needs it`() {
    // Without network the half-hourly work still draws every widget from its copy, with its age.
    assertEquals(NetworkType.NOT_REQUIRED, WidgetRefresh.periodicRequest().workSpec.constraints.requiredNetworkType)
    assertEquals(Constraints.NONE, WidgetRefresh.periodicRequest().workSpec.constraints)
    // A widget just placed is drawn at once from the copy; its read is of no use without network.
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.networkConstraints().requiredNetworkType)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.nowRequest(21).workSpec.constraints.requiredNetworkType)
  }

  @Test
  fun `the work of every widget comes every half hour, not more often`() {
    assertEquals(TimeUnit.MINUTES.toMillis(30), WidgetRefresh.periodicRequest().workSpec.intervalDuration)
  }

  @Test
  fun `the read of a placed widget names that widget`() {
    assertEquals(21, WidgetRefresh.nowRequest(21).workSpec.input.getInt(RefreshWorker.PLACED, -1))
    assertEquals(-1, WidgetRefresh.periodicRequest().workSpec.input.getInt(RefreshWorker.PLACED, -1))
  }

  @Test
  fun `a language change on a phone without a widget does not start the half-hourly read`() {
    // Glance calls onUpdate on LOCALE_CHANGED with the ids of the widgets on the home screen: none on a phone without one.
    assertFalse(WidgetRefresh.startsRefresh(intArrayOf()))
    assertTrue(WidgetRefresh.startsRefresh(intArrayOf(21)))
  }

  @Test
  fun `a change is drawn at once while the app is not in front`() {
    val later = LaterWhileInFront()
    assertTrue(later.changed())
    later.cameToFront()
    assertFalse(later.away())
    assertTrue(later.changed())
  }

  @Test
  fun `the changes kept while the app is in front are drawn once when it goes`() {
    val later = LaterWhileInFront()
    later.cameToFront()
    assertFalse(later.changed())
    assertFalse(later.changed())
    assertFalse(later.changed())
    assertTrue(later.away())
    // Gone and back with nothing new: nothing to draw.
    later.cameToFront()
    assertFalse(later.away())
  }

  @Test
  fun `a change waits again after the app came back to the front`() {
    val later = LaterWhileInFront()
    later.cameToFront()
    assertFalse(later.changed())
    assertTrue(later.away())
    assertTrue(later.changed())
    later.cameToFront()
    assertFalse(later.changed())
    assertTrue(later.away())
  }

  @Test
  fun `two refreshes asking 155 ms apart draw the widgets once`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    val drawn = mutableListOf<Long>()
    launch { drawings.ask(null) { draws++; delay(150) }; drawn += currentTime }
    delay(155)
    launch { drawings.ask(null) { draws++; delay(150) }; drawn += currentTime }
    advanceUntilIdle()
    assertEquals(1, draws)
    // Both wait for the drawing that covers them.
    assertEquals(listOf(WidgetRefresh.SETTLE_MS + 150, WidgetRefresh.SETTLE_MS + 150), drawn)
  }

  @Test
  fun `the asks that come while a drawing is under way are drawn once after it`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    launch { drawings.ask(null) { draws++; delay(1_000) } }
    delay(WidgetRefresh.SETTLE_MS + 100)
    repeat(3) { launch { drawings.ask(null) { draws++; delay(1_000) } } }
    advanceUntilIdle()
    assertEquals(2, draws)
  }

  @Test
  fun `an ask after the drawing is drawn again`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    drawings.ask(null) { draws++ }
    drawings.ask(null) { draws++ }
    assertEquals(2, draws)
  }

  @Test
  fun `the asks of one place and of every widget close together draw every widget once`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    val drawn = mutableListOf<Set<String>?>()
    launch { drawings.ask(setOf("a")) { drawn += it } }
    delay(155)
    launch { drawings.ask(null) { drawn += it } }
    advanceUntilIdle()
    assertEquals(listOf<Set<String>?>(null), drawn)
  }

  @Test
  fun `the asks of two places close together draw the widgets of both once`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    val drawn = mutableListOf<Set<String>?>()
    launch { drawings.ask(setOf("a")) { drawn += it } }
    delay(155)
    launch { drawings.ask(setOf("b")) { drawn += it } }
    advanceUntilIdle()
    assertEquals(listOf<Set<String>?>(setOf("a", "b")), drawn)
  }

  @Test
  fun `the places of a drawing that failed are drawn with the next ask`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    val drawn = mutableListOf<Set<String>?>()
    try {
      drawings.ask(setOf("a")) { error("no drawing") }
    } catch (_: IllegalStateException) {
      // The widgets keep what they show.
    }
    drawings.ask(setOf("b")) { drawn += it }
    assertEquals(listOf<Set<String>?>(setOf("a", "b")), drawn)
  }
}

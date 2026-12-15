package fr.auxfilsdesidees.vigie.widget

import androidx.work.NetworkType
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
  fun `widget refresh constraints and requests require a connected network`() {
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.networkConstraints().requiredNetworkType)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.periodicRequest().workSpec.constraints.requiredNetworkType)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.nowRequest().workSpec.constraints.requiredNetworkType)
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
    launch { drawings.ask { draws++; delay(150) }; drawn += currentTime }
    delay(155)
    launch { drawings.ask { draws++; delay(150) }; drawn += currentTime }
    advanceUntilIdle()
    assertEquals(1, draws)
    // Both wait for the drawing that covers them.
    assertEquals(listOf(WidgetRefresh.SETTLE_MS + 150, WidgetRefresh.SETTLE_MS + 150), drawn)
  }

  @Test
  fun `the asks that come while a drawing is under way are drawn once after it`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    launch { drawings.ask { draws++; delay(1_000) } }
    delay(WidgetRefresh.SETTLE_MS + 100)
    repeat(3) { launch { drawings.ask { draws++; delay(1_000) } } }
    advanceUntilIdle()
    assertEquals(2, draws)
  }

  @Test
  fun `an ask after the drawing is drawn again`() = runTest {
    val drawings = OneDrawing(WidgetRefresh.SETTLE_MS)
    var draws = 0
    drawings.ask { draws++ }
    drawings.ask { draws++ }
    assertEquals(2, draws)
  }
}

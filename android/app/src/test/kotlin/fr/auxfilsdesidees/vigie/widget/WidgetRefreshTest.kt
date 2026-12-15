package fr.auxfilsdesidees.vigie.widget

import androidx.work.NetworkType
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
}

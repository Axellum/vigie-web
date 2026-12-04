package fr.auxfilsdesidees.vigie.widget

import androidx.work.NetworkType
import org.junit.Assert.assertEquals
import org.junit.Test

class WidgetRefreshTest {
  @Test
  fun `widget refresh constraints and requests require a connected network`() {
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.networkConstraints().requiredNetworkType)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.periodicRequest().workSpec.constraints.requiredNetworkType)
    assertEquals(NetworkType.CONNECTED, WidgetRefresh.nowRequest().workSpec.constraints.requiredNetworkType)
  }
}

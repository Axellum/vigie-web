package fr.auxfilsdesidees.vigie.notify

import androidx.work.NetworkType
import fr.auxfilsdesidees.vigie.notify.PhoneBells.Daily
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the phone tells the server its bells again. */
class BellWorkTest {
  private val on = BellState.On(1, RainSync.None)
  private val failed = BellState.Failed("no answer")

  @Test
  fun `a sync that failed keeps the phone trying every day, not for an hour only`() {
    assertEquals(Daily.LATER, PhoneBells.dailyFor(failed, hasRoutes = false, noFirebase = false))
    assertEquals(Daily.LATER, PhoneBells.dailyFor(failed, hasRoutes = true, noFirebase = false))
    // A build that receives no notification has nothing to try.
    assertEquals(Daily.AS_IT_IS, PhoneBells.dailyFor(failed, hasRoutes = false, noFirebase = true))
  }

  @Test
  fun `the daily work goes on with a bell or a route, and stops without either`() {
    assertEquals(Daily.NOW, PhoneBells.dailyFor(on, hasRoutes = false, noFirebase = false))
    assertEquals(Daily.NOW, PhoneBells.dailyFor(BellState.Off, hasRoutes = true, noFirebase = false))
    assertEquals(Daily.STOP, PhoneBells.dailyFor(BellState.Off, hasRoutes = false, noFirebase = false))
  }

  @Test
  fun `the daily work of a failure starts once the tries in the background are over`() {
    val spec = PhoneBells.dailyAfterFailure().workSpec
    val tries = (0 until 6).sumOf { TimeUnit.MINUTES.toMillis(1L shl it) }
    assertTrue(spec.initialDelay > tries)
    assertEquals(TimeUnit.DAYS.toMillis(1), spec.intervalDuration)
    assertEquals(NetworkType.CONNECTED, spec.constraints.requiredNetworkType)
  }
}

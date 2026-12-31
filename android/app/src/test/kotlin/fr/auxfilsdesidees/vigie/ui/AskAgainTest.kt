package fr.auxfilsdesidees.vigie.ui

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import fr.auxfilsdesidees.vigie.data.NearbyReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * When the Lieu, Plages and Pistes pages ask again (seen on 30/12/2026: pulled down four times, the page of a ski area read its weather,
 * its avalanches and its snow at the first pull only). The composable itself is run, without a screen.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AskAgainTest {
  private val main = StandardTestDispatcher()
  private val clock = BroadcastFrameClock()
  private val nearby by lazy { NearbyViewModel(NearbyReader("https://api", fetch = { "{}" }), null, work = main) }

  /** How many times the place itself was asked again by a pull. */
  private var placeAsked = 0
  private val pull by lazy { PagePull({ placeAsked++ }, nearby) }

  private var key by mutableStateOf("area-1")
  private var placeReadUtc by mutableLongStateOf(1_000L)

  /** Whether its place is the one on show. */
  private var shown by mutableStateOf(true)

  /** What was asked: false at the pace of each read, true for a pull. */
  private val asked = mutableListOf<Boolean>()

  private class Front : LifecycleOwner {
    val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle
      get() = registry
  }

  private val front = Front()

  private class NoNodes : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit

    override fun insertBottomUp(index: Int, instance: Unit) = Unit

    override fun remove(index: Int, count: Int) = Unit

    override fun move(from: Int, to: Int, count: Int) = Unit

    override fun onClear() = Unit
  }

  @Before
  fun setUp() = Dispatchers.setMain(main)

  @After
  fun tearDown() = Dispatchers.resetMain()

  /** Lets what changed reach the page, as the next frames of the phone do. */
  private fun TestScope.settle() =
    repeat(3) {
      Snapshot.sendApplyNotifications()
      runCurrent()
      clock.sendFrame(0L)
      runCurrent()
    }

  private fun page(test: suspend TestScope.() -> Unit) =
    runTest(main) {
      front.registry.currentState = Lifecycle.State.RESUMED
      val recomposer = Recomposer(backgroundScope.coroutineContext + clock)
      backgroundScope.launch(clock) { recomposer.runRecomposeAndApplyChanges() }
      val composition = Composition(NoNodes(), recomposer)
      composition.setContent { CompositionLocalProvider(LocalLifecycleOwner provides front, LocalPageShown provides shown) { AskAgain(key, placeReadUtc, nearby) { asked += it } } }
      settle()
      test()
      composition.dispose()
      recomposer.cancel()
    }

  @Test
  fun `every pull asks again, not the first one only`() = page {
    assertEquals(listOf(false), asked)
    repeat(4) { n ->
      asked.clear()
      pull.all()
      settle()
      assertEquals("pull ${n + 1}", listOf(true), asked)
      assertEquals(n + 1, placeAsked)
      // The place itself is then read again: the page asks at the pace of each read, which a copy just read does not need.
      placeReadUtc += 70
      settle()
      assertEquals("read ${n + 1}", listOf(true, false), asked)
    }
  }

  @Test
  fun `the page of another place, made ready beside the one pulled, does not take the pull for itself`() = page {
    shown = false
    settle()
    asked.clear()
    pull.all()
    settle()
    assertEquals(emptyList<Boolean>(), asked)
    // Nor once it is on show; its own pulls are.
    shown = true
    settle()
    assertEquals(emptyList<Boolean>(), asked)
    pull.all()
    settle()
    assertEquals(listOf(true), asked)
  }

  @Test
  fun `a page left open asks again every five minutes, though its place is not read`() = page {
    asked.clear()
    advanceTimeBy(HomeViewModel.RAIN_REFRESH_MS * 3 + 1)
    settle()
    assertEquals(listOf(false, false, false), asked)
  }

  @Test
  fun `the app out of sight asks for nothing, and at once when it is back`() = page {
    front.registry.currentState = Lifecycle.State.CREATED
    settle()
    asked.clear()
    advanceTimeBy(HomeViewModel.RAIN_REFRESH_MS * 4)
    settle()
    assertEquals(emptyList<Boolean>(), asked)
    front.registry.currentState = Lifecycle.State.RESUMED
    settle()
    assertEquals(listOf(false), asked)
  }

  @Test
  fun `an area opened after a pull is asked for at its own pace`() = page {
    pull.all()
    settle()
    asked.clear()
    key = "area-2"
    settle()
    assertEquals(listOf(false), asked)
    pull.all()
    settle()
    assertEquals(listOf(false, true), asked)
  }

  @Test
  fun `a pull lets a copy live a minute, and never longer than its own pace`() {
    assertEquals(1_800L, ageAsked(1_800L, pulled = false))
    assertEquals(60L, ageAsked(1_800L, pulled = true))
    assertEquals(30L, ageAsked(30L, pulled = true))
  }
}

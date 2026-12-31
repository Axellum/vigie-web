package fr.auxfilsdesidees.vigie.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import fr.auxfilsdesidees.vigie.data.BeachReader
import fr.auxfilsdesidees.vigie.data.NearbyReader
import fr.auxfilsdesidees.vigie.data.SkiArea
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The pages made ready beside the one on show: which, when, and that they ask nothing of the server. */
@OptIn(ExperimentalCoroutinesApi::class)
class PagesAheadTest {
  private val main = StandardTestDispatcher()
  private var painting = false

  @Before
  fun setUp() = Dispatchers.setMain(main)

  @After
  fun tearDown() = Dispatchers.resetMain()

  private fun TestScope.pages(at: Int) = PagesAhead(at, { testScheduler.currentTime }, { painting })

  private fun PagesAhead.made(count: Int = 6) = (0 until count).filter(::has)

  private fun TestScope.after(ms: Long) {
    advanceTimeBy(ms)
    runCurrent()
  }

  @Test
  fun `the way the finger went first, then the other side`() {
    assertEquals(3, nextAhead(2, 6, 1, setOf(2)))
    assertEquals(1, nextAhead(2, 6, 1, setOf(2, 3)))
    assertEquals(1, nextAhead(2, 6, -1, setOf(2)))
    assertNull(nextAhead(2, 6, 1, setOf(1, 2, 3)))
    // At an end, the one side there is; a single place has none.
    assertEquals(4, nextAhead(5, 6, 1, setOf(5)))
    assertEquals(1, nextAhead(0, 6, -1, setOf(0)))
    assertNull(nextAhead(0, 1, 1, setOf(0)))
  }

  @Test
  fun `the page on show has the opening for itself, then one is made after the other`() =
    runTest(main) {
      val pages = pages(2)
      backgroundScope.launch { pages.make(6) }
      after(PagesAhead.FIRST_MS - 1)
      assertEquals(listOf(2), pages.made())
      after(1)
      assertEquals(listOf(2, 3), pages.made())
      after(PagesAhead.BREATH_MS - 1)
      assertEquals(listOf(2, 3), pages.made())
      after(1)
      assertEquals(listOf(1, 2, 3), pages.made())
    }

  @Test
  fun `none is made while a picture is painted, nor while something moves`() =
    runTest(main) {
      val pages = pages(2)
      painting = true
      backgroundScope.launch { pages.make(6) }
      after(PagesAhead.FIRST_MS + 5_000)
      assertEquals(listOf(2), pages.made())
      painting = false
      repeat(10) {
        pages.onPreScroll(Offset.Zero, NestedScrollSource.UserInput)
        after(PagesAhead.QUIET_MS - 50)
      }
      assertEquals(listOf(2), pages.made())
      after(50)
      assertEquals(listOf(2, 3), pages.made())
    }

  @Test
  fun `once a page has slid in, the next one that way comes soon, and those too far go`() =
    runTest(main) {
      val pages = pages(2)
      val first = backgroundScope.launch { pages.make(6) }
      after(PagesAhead.FIRST_MS + PagesAhead.BREATH_MS)
      assertEquals(listOf(1, 2, 3), pages.made())
      first.cancel()
      pages.onPreScroll(Offset.Zero, NestedScrollSource.UserInput)
      pages.settled(1)
      assertEquals(listOf(1, 2), pages.made())
      backgroundScope.launch { pages.make(6) }
      after(PagesAhead.SETTLED_MS)
      assertEquals(listOf(0, 1, 2), pages.made())
    }

  @Test
  fun `where none is to be made, the page just left goes too`() =
    runTest(main) {
      val pages = pages(2)
      pages.settled(3)
      assertEquals(listOf(2, 3), pages.made())
      pages.settled(4, beside = false)
      assertEquals(listOf(4), pages.made())
    }

  @Test
  fun `the app left, only the page on show stays`() =
    runTest(main) {
      val pages = pages(2)
      backgroundScope.launch { pages.make(6) }
      after(5_000)
      pages.left()
      assertEquals(listOf(2), pages.made())
    }

  @Test
  fun `the app back a minute later, the page on show goes first again`() =
    runTest(main) {
      val pages = pages(2)
      val before = backgroundScope.launch { pages.make(6) }
      after(5_000)
      before.cancel()
      pages.left()
      after(60_000)
      pages.opens()
      pages.settled(2)
      backgroundScope.launch { pages.make(6) }
      after(PagesAhead.FIRST_MS - 1)
      assertEquals(listOf(2), pages.made())
      after(1)
      assertEquals(listOf(2, 3), pages.made())
    }

  // ---------------------------------------------------------------------------------------------------- its reads

  private val asked = mutableListOf<String>()
  private val area = SkiArea("ski-test-area", "Domaine d'essai", 45.25, 6.74, 3.0, footM = 1850, topM = 2750, lifts = 12)

  private fun refused(url: String): String {
    asked += url
    throw IOException("offline")
  }

  private val nearby by lazy {
    NearbyViewModel(NearbyReader("https://api", clock = { 1_000_000L }, fetch = { refused(it) }), null, clock = { 1_000_000L }, work = main, retryS = emptyList())
  }
  private val sea by lazy { SeaViewModel(BeachReader("https://api", clock = { 1_000_000L }, fetch = { refused(it) }), clock = { 1_000_000L }) }

  private fun ask(reads: ReadsAhead) {
    reads.nearbyReads.ask("beaches" to "https://api/beaches", 900L, { it })
    reads.nearbyReads.askEnds(area, 900L)
    reads.seaReads.ask("a-beach", 600L)
  }

  @Test
  fun `a page nobody sees asks nothing of the server, however often it wants to`() =
    runTest(main) {
      val reads = ReadsAhead(nearby, sea)
      reads.show(false)
      repeat(3) { ask(reads) }
      advanceUntilIdle()
      assertEquals(emptyList<String>(), asked)
    }

  @Test
  fun `a copy known to be past its time is asked for again once the page is on show, though it was just read`() =
    runTest(main) {
      var now = 1_000_000L
      val reader = NearbyReader("https://api", clock = { now }, fetch = { asked += it; "{}" })
      val near = NearbyViewModel(reader, null, clock = { now }, work = main)
      val bulletin = "bulletin" to "https://api/bulletin"
      near.ask(bulletin, 900L, { it })
      advanceUntilIdle()
      asked.clear()
      now += 5 * 60_000L
      val reads = ReadsAhead(near, sea)
      reads.nearbyReads.ask(bulletin, 900L, { it }, pulled = true)
      advanceUntilIdle()
      assertEquals(emptyList<String>(), asked)
      reads.show(true)
      advanceUntilIdle()
      assertEquals(listOf("https://api/bulletin"), asked)
    }

  @Test
  fun `once on show it asks for all it wanted, once, then as any page does`() =
    runTest(main) {
      val alone = NearbyViewModel(NearbyReader("https://api", clock = { 1_000_000L }, fetch = { refused(it) }), null, clock = { 1_000_000L }, work = main, retryS = emptyList())
      alone.ask("beaches" to "https://api/beaches", 900L, { it })
      alone.askEnds(area, 900L)
      sea.ask("a-beach", 600L)
      advanceUntilIdle()
      val usual = asked.sorted()
      assertTrue(usual.size >= 3)
      asked.clear()

      val reads = ReadsAhead(nearby, sea)
      repeat(3) { ask(reads) }
      reads.show(true)
      advanceUntilIdle()
      assertEquals(usual, asked.sorted())
      asked.clear()
      reads.show(true)
      advanceUntilIdle()
      assertEquals(emptyList<String>(), asked)
      ask(reads)
      advanceUntilIdle()
      assertEquals(usual, asked.sorted())
    }
}

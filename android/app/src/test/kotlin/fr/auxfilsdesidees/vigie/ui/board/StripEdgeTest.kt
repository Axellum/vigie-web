package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

/** The end of a strip of hours or days: the rest of the gesture must not turn the page of the places. */
class StripEdgeTest {
  @Test
  fun `a strip that scrolls keeps the sideways rest and gives the vertical one to the page`() {
    val edge = StripEdge { true }
    assertEquals(Offset(-40f, 0f), edge.onPostScroll(Offset(-10f, 0f), Offset(-40f, 12f), NestedScrollSource.UserInput))
    assertEquals(Velocity(-900f, 0f), runBlocking { edge.onPostFling(Velocity.Zero, Velocity(-900f, 300f)) })
  }

  @Test
  fun `the steps of a fling are not kept, so that it stops at the end of the strip`() {
    assertEquals(Offset.Zero, StripEdge { true }.onPostScroll(Offset.Zero, Offset(-40f, 0f), NestedScrollSource.SideEffect))
  }

  @Test
  fun `a strip that fits whole keeps nothing, a swipe on it still changes the place`() {
    val edge = StripEdge { false }
    assertEquals(Offset.Zero, edge.onPostScroll(Offset.Zero, Offset(-40f, 0f), NestedScrollSource.UserInput))
    assertEquals(Velocity.Zero, runBlocking { edge.onPostFling(Velocity.Zero, Velocity(-900f, 0f)) })
  }
}

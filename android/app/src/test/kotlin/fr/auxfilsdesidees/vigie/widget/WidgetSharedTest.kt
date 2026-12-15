package fr.auxfilsdesidees.vigie.widget

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class WidgetSharedTest {
  @Test
  fun `the sizes of a widget read its place once per new stamp`() = runTest {
    val shared = WidgetShared(Content.NoPlace(0L))
    var reads = 0
    val gate = CompletableDeferred<Unit>()
    // Glance composes the widget once per size: three sizes ask for the same stamp at the same time.
    val asks =
      List(3) {
        launch {
          shared.follow("lorient", 7L) {
            reads++
            gate.await()
            Content.Gone("lorient", 7L, "Lorient")
          }
        }
      }
    // The first size is reading; the two others wait for it rather than read too.
    runCurrent()
    assertEquals(1, reads)
    gate.complete(Unit)
    asks.forEach { it.join() }
    assertEquals(1, reads)
    assertEquals(Content.Gone("lorient", 7L, "Lorient"), shared.content)

    // A new read (new stamp) is read again, once.
    shared.follow("lorient", 8L) {
      reads++
      Content.Gone("lorient", 8L, "Lorient")
    }
    shared.follow("lorient", 8L) {
      reads++
      Content.Gone("lorient", 8L, "Lorient")
    }
    assertEquals(2, reads)
    assertEquals(8L, shared.content.stamp)
  }

  @Test
  fun `a block is painted once for the sizes that draw it the same`() {
    val pictures = WidgetPictures()
    val view = Any()
    var paints = 0
    val upright = pictures.of(view, listOf("hours", 284f, false)) { paints++; Any() }
    val uprightAgain = pictures.of(view, listOf("hours", 284f, false)) { paints++; Any() }
    assertSame(upright, uprightAgain)
    assertEquals(1, paints)

    // Another width is another picture.
    pictures.of(view, listOf("hours", 601.7f, false)) { paints++; Any() }
    assertEquals(2, paints)

    // No rain tile outside France: the null is kept too.
    var rains = 0
    assertNull(pictures.of<Any?>(view, listOf("rain", 284f)) { rains++; null })
    assertNull(pictures.of<Any?>(view, listOf("rain", 284f)) { rains++; null })
    assertEquals(1, rains)
  }

  @Test
  fun `a new read paints its blocks again`() {
    val pictures = WidgetPictures()
    var paints = 0
    val old = pictures.of(Any(), listOf("now", 284f)) { paints++; Any() }
    val new = pictures.of(Any(), listOf("now", 284f)) { paints++; Any() }
    assertEquals(2, paints)
    assertNotSame(old, new)
  }
}

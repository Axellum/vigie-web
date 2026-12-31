package fr.auxfilsdesidees.vigie.ui.scene

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pictures kept from a page to another: how much of them, which ones go first, and when they all go. */
class KeptPicturesTest {
  private val kept = KeptPictures<String, Long>(most = 10) { it }

  private fun keep(vararg pictures: Pair<String, Long>) = pictures.forEach { (key, bytes) -> kept[key] = bytes }

  @Test
  fun `past their room, the one looked at the longest ago goes first`() {
    keep("a" to 4, "b" to 4)
    assertEquals(4L, kept["a"])
    keep("c" to 4)
    assertNull(kept["b"])
    assertEquals(4L, kept["a"])
    assertEquals(4L, kept["c"])
  }

  @Test
  fun `one painted again takes the place of the one before, and its room`() {
    keep("a" to 6, "a" to 5, "b" to 5)
    assertEquals(5L, kept["a"])
    assertEquals(5L, kept["b"])
  }

  @Test
  fun `one too heavy for the room is not kept, nor any beside it`() {
    keep("a" to 4, "b" to 11)
    assertNull(kept["a"])
    assertNull(kept["b"])
    keep("c" to 10)
    assertEquals(10L, kept["c"])
  }

  @Test
  fun `cleared, the whole room is free again`() {
    keep("a" to 5, "b" to 5)
    kept.clear()
    assertNull(kept["a"])
    keep("c" to 5, "d" to 5)
    assertEquals(5L, kept["c"])
  }

  @Test
  @Suppress("DEPRECATION")
  fun `they go when the phone runs short or the app leaves the screen, not at the first sign`() {
    assertFalse(shortOf(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE))
    assertTrue(shortOf(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW))
    assertTrue(shortOf(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN))
    assertTrue(shortOf(ComponentCallbacks2.TRIM_MEMORY_COMPLETE))
  }
}

package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.IconStyle
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class OrderedRowsTest {
  @Test
  fun `a line passes its neighbour once over half of it, and never leaves the list`() {
    val h = listOf(50, 50, 100, 50)
    assertEquals(0, dropIndex(h, 0, 24f))
    assertEquals(1, dropIndex(h, 0, 26f))
    assertEquals(1, dropIndex(h, 0, 99f))
    assertEquals(2, dropIndex(h, 0, 101f))
    assertEquals(3, dropIndex(h, 0, 9_000f))
    assertEquals(3, dropIndex(h, 3, -49f))
    assertEquals(2, dropIndex(h, 3, -51f))
    assertEquals(0, dropIndex(h, 3, -9_000f))
  }

  @Test
  fun `the preview cuts its blocks in two columns of the nearest heights, in their order`() {
    assertEquals(3, previewSplit(listOf(60, 60, 40, 150)))
    assertEquals(1, previewSplit(listOf(200, 60, 60)))
    assertEquals(1, previewSplit(listOf(80)))
    assertEquals(0, previewSplit(emptyList()))
  }

  @Test
  fun `the four sets of icons draw the same weathers`() {
    val names = FamilyIcons.set(IconStyle.Meridien).keys
    assertEquals(20, names.size)
    IconStyle.entries.forEach { s ->
      assertEquals(names, FamilyIcons.set(s).keys)
      names.forEach { assertNotNull(FamilyIcons.icon(it, s)) }
    }
  }
}

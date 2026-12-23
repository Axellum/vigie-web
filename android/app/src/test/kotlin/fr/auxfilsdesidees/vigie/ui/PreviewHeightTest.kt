package fr.auxfilsdesidees.vigie.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class PreviewHeightTest {
  @Test
  fun `the preview keeps its height on a phone upright, and leaves room for the settings sideways`() {
    assertEquals(190, previewHeight(640))
    assertEquals(190, previewHeight(890))
    assertEquals(108, previewHeight(360))
  }
}

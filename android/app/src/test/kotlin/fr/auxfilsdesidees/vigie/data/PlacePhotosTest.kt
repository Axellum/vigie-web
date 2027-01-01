package fr.auxfilsdesidees.vigie.data

import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** The photos of the places: written whole or not at all, and gone with their place. */
class PlacePhotosTest {
  @get:Rule val folder = TemporaryFolder()

  @Test
  fun `a photo is kept under a name its choice can be read again from`() {
    val photos = PlacePhotos(folder.root.resolve("place-photos"))
    val photo = photos.keep { it.write(byteArrayOf(1, 2, 3)) }
    assertArrayEquals(byteArrayOf(1, 2, 3), photos.file(photo).readBytes())
    assertEquals(photo, PlacePicture.of(photo.wire))
  }

  @Test
  fun `a photo that could not be written leaves nothing`() {
    val photos = PlacePhotos(folder.root)
    val failed = runCatching { photos.keep { it.write(1); throw IOException("full") } }
    assertTrue(failed.exceptionOrNull() is IOException)
    assertEquals(0, folder.root.listFiles()!!.size)
  }

  @Test
  fun `those no place has go, the others stay`() {
    val photos = PlacePhotos(folder.root)
    val kept = photos.keep { it.write(1) }
    val left = photos.keep { it.write(2) }
    // Within the hour, another window may be choosing it.
    photos.sweep(setOf(kept.file))
    assertTrue(photos.file(left).exists())
    photos.sweep(setOf(kept.file), System.currentTimeMillis() + 2 * 3_600_000L)
    assertTrue(photos.file(kept).exists())
    assertFalse(photos.file(left).exists())
  }
}

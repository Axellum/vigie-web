package fr.auxfilsdesidees.vigie.ui.scene

import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pictures one may choose for a place, and the photo under its words. */
class PlacePictureTest {
  private val lyon = Place("Lyon", 45.7485, 4.8467)

  @Test
  fun `every drawing of the app is offered once, with its small picture`() {
    val drawn = DrawnScenes.BEACHES.map { it.file } + DrawnScenes.MOUNTAINS.map { it.file } + BeachKind.entries.map { it.wire } + MountainKind.entries.map { it.wire } + TownScene.entries.map { it.wire }
    assertEquals(drawn.sorted(), PictureCatalog.ALL.map { it.file }.sorted())
    val assets = File("src/main/assets")
    for (view in PictureCatalog.ALL) assertTrue(view.thumb, assets.resolve(view.thumb).length() > 500)
    assertEquals(PictureCatalog.ALL.size, assets.resolve("scene/thumb").listFiles()!!.size)
  }

  @Test
  fun `each sort has its chip, and « Tout » has them all`() {
    assertEquals(PictureCatalog.ALL.map { it.file }.toSet(), PictureCatalog.of(null).map { it.file }.toSet())
    assertEquals(PictureCatalog.ALL.size, PictureCatalog.of(null).size)
    assertEquals(PictureCatalog.ALL.size, PictureKind.entries.sumOf { PictureCatalog.of(it).size })
  }

  @Test
  fun `a drawing chosen is under the sky of the place, whatever it is`() {
    for (view in PictureCatalog.ALL) {
      val at = view.at(lyon.lat, lyon.lon)
      assertNotNull(view.file, at)
      assertEquals(view.file, at!!.file)
    }
    val cliffs = PictureCatalog.of("etretat")!!.at(lyon.lat, lyon.lon) as PlaceElsewhere
    assertEquals(lyon.lat, cliffs.lat, 0.0)
    assertEquals(lyon.lon, cliffs.lon, 0.0)
  }

  @Test
  fun `only the picture changes, and a place abroad gets one`() {
    val village = HomeCover.Drawing.Of(DrawnTown(TownScene.VILLAGE, lyon.lat, lyon.lon))
    val chosen = HomeCover.chosen(village, PlacePicture.Drawing("etretat"), lyon) as HomeCover.Drawing.Of
    assertEquals("etretat", chosen.place.file)
    assertEquals("etretat", chosen.chosen!!.file)
    assertNull(chosen.shore)
    assertTrue(HomeCover.chosen(HomeCover.Drawing.None, PlacePicture.Drawing("etretat"), lyon) is HomeCover.Drawing.Of)
  }

  @Test
  fun `without a choice, or with one the app does not know, the place keeps its own`() {
    val village = HomeCover.Drawing.Of(DrawnTown(TownScene.VILLAGE, lyon.lat, lyon.lon))
    assertSame(village, HomeCover.chosen(village, null, lyon))
    assertSame(village, HomeCover.chosen(village, PlacePicture.Drawing("gone"), lyon))
    assertSame(village, HomeCover.chosen(village, PlacePicture.Photo("a.jpg"), lyon))
    assertSame(village, HomeCover.chosen(village, PlacePicture.Drawing(village.place.file), lyon))
    assertSame(HomeCover.Drawing.Reading, HomeCover.chosen(HomeCover.Drawing.Reading, PlacePicture.Drawing("etretat"), lyon))
  }

  @Test
  fun `white words read on any photo`() {
    fun veil(argb: Int) = PhotoLight.veil(IntArray(100) { argb })
    val white = 0xFFFFFFFF.toInt()
    val black = 0xFF000000.toInt()
    assertTrue(veil(white) > veil(0xFF808080.toInt()))
    assertTrue(veil(black) <= veil(0xFF808080.toInt()))
    for (c in listOf(white, black, 0xFFFFE08A.toInt(), 0xFF87CEEB.toInt())) assertTrue(PhotoLight.contrast(c, veil(c).toDouble()) >= PhotoLight.CONTRAST)
    // A lamp in the night does not darken the photo.
    assertEquals(veil(black), PhotoLight.veil(IntArray(100) { if (it < 3) white else black }), 0f)
  }

  @Test
  fun `a photo always covers its frame, and what is kept has its shape`() {
    for ((w, h) in listOf(4000f to 3000f, 3000f to 4000f, 300f to 2000f)) {
      var crop = PhotoCrop(w, h, 600f, 900f)
      for ((dx, dy, by) in listOf(Triple(5000f, 5000f, 1f), Triple(-9000f, 10f, 3f), Triple(0f, -9000f, 9f), Triple(40f, 40f, 0.1f))) {
        crop = crop.moved(dx, dy, by, 300f, 450f)
        assertTrue(crop.x <= 0f && crop.y <= 0f)
        assertTrue(crop.x + w * crop.scale >= 600f - 0.5f && crop.y + h * crop.scale >= 900f - 0.5f)
        val (x, y, kw, kh) = crop.kept()
        assertTrue(x >= 0 && y >= 0 && x + kw <= w && y + kh <= h)
        assertEquals(600f / 900f, kw.toFloat() / kh, 0.02f)
      }
    }
  }
}

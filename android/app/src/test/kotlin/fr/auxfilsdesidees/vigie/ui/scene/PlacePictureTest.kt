package fr.auxfilsdesidees.vigie.ui.scene

import androidx.compose.runtime.saveable.SaverScope
import fr.auxfilsdesidees.vigie.data.FollowedPlace
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.ui.PictureChoice
import fr.auxfilsdesidees.vigie.ui.board.HomeCover
import java.io.File
import java.util.zip.GZIPInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The pictures one may choose for a place, and the photo under its words. */
class PlacePictureTest {
  private val lyon = Place("Lyon", 45.76, 4.84)

  @Test
  fun `every drawing of the app is offered once, with its small picture`() {
    val drawn = DrawnScenes.BEACHES.map { it.file } + DrawnScenes.MOUNTAINS.map { it.file } + AerialPlaces.ALL.map { it.file } + BeachKind.entries.map { it.wire } + MountainKind.entries.map { it.wire } + TownScene.entries.map { it.wire }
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
    // A town from the air keeps its own file, its people and its credit, and has the sky of the place.
    for (town in AerialPlaces.ALL) {
      val at = PictureCatalog.of(town.file)!!.at(lyon.lat, lyon.lon) as PlaceElsewhere
      assertEquals(town.asset, at.asset)
      assertTrue(at.lively)
      assertTrue(DrawnScenes.reliefCredit(at).endsWith(AerialPlaces.credit))
      val stage = at.stage(GZIPInputStream(File("src/main/assets/${at.asset}").inputStream()).use { it.readBytes() })
      assertEquals(lyon.lat, stage.view.lat, 0.0)
      assertEquals(lyon.lon, stage.view.lon, 0.0)
      stage.close()
    }
  }

  @Test
  fun `only the picture changes, and a place abroad gets one`() {
    val beach = HomeCover.Drawing.Of(DrawnScenes.BEACHES.first { it.file != "etretat" }, shore = HomeCover.Shore(43.0, -1.5, openSea = true))
    val chosen = HomeCover.chosen(beach, PlacePicture.Drawing("etretat"), lyon) as HomeCover.Drawing.Of
    assertEquals("etretat", chosen.place.file)
    assertEquals("etretat", chosen.chosen!!.file)
    assertEquals(beach.shore, chosen.shore)
    // The snow of its area is counted from the village of its own view, not from the foot of the area, which may be far below.
    val peclet = DrawnScenes.MOUNTAINS.first { it.file == "val-thorens" }
    assertEquals(peclet.villageM, (HomeCover.chosen(HomeCover.Drawing.Of(peclet), PlacePicture.Drawing("la-bresse"), lyon) as HomeCover.Drawing.Of).baseM)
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

  @Test
  fun `the snow of a ski area is at its place on whatever is chosen for it`() {
    fun from(file: String, fromM: Double) =
      MountainKinds.onto(PictureCatalog.of(file)!!.at(lyon.lat, lyon.lon)!!, 1500, 2500, SceneAsk(0L, 0, SceneWeather(known = true, cloud = 0.0, rain = 0.0, snow = 0.0, storm = false, fog = false, windKmh = 0.0), snowFromM = fromM)).snowFromM
    val hohneck = DrawnScenes.MOUNTAINS.first { it.file == "la-bresse" }
    // Snow at the foot of the area is snow everywhere, on a low mountain too.
    assertEquals(0.0, from("la-bresse", 1500.0)!!, 0.0)
    assertEquals(hohneck.villageM + 300.0, from("la-bresse", 1800.0)!!, 0.0)
    assertEquals(0.0, from("village", 1400.0)!!, 0.0)
    assertNull(from("village", 2400.0))
    assertEquals(0.0, from("honfleur", 1400.0)!!, 0.0)
    assertNull(from("honfleur", 2400.0))
    assertNull(from("etretat", 1400.0))
    assertNull(from("landes", 1400.0))
  }

  @Test
  fun `what is being chosen is for its place alone, and is given up with the drawer`() {
    val a = FollowedPlace(lyon, emptyList(), picture = PlacePicture.Photo("a.jpg"))
    val b = FollowedPlace(Place("Paris", 48.85, 2.35), emptyList(), picture = PlacePicture.Drawing("cassis"))
    val choice = PictureChoice()
    choice.open(a)
    choice.choose(PlacePicture.Drawing("etretat"))
    assertEquals(PlacePicture.Drawing("etretat"), choice.of(a))
    assertEquals(b.picture, choice.of(b))
    assertEquals(a.picture, choice.photo)
    val saved = with(PictureChoice.Saver) { SaverScope { true }.save(choice) }!!
    val back = PictureChoice.Saver.restore(saved)!!
    assertEquals(listOf(choice.key, choice.picture, choice.photo, null), listOf(back.key, back.picture, back.photo, back.cutting))
    choice.close()
    assertEquals(a.picture, choice.of(a))
  }
}

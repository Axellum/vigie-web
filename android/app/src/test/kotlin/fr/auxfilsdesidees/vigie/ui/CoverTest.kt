package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.GoAnswer
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.PlaceParser
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaCover
import fr.auxfilsdesidees.vigie.ui.board.SkiCover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * The cover of a beach and of a ski area: the room of its picture, and what is written on it, on the answers of the API the pages under it are
 * tested on (the Plage des Corsaires and Brévent/Flégère, read on Sunday 20/12/2026).
 */
class CoverTest {
  private val nb = '\u00A0'
  private val offset = 3600

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val seaNow = 1_797_790_711L
  private val beach =
    BeachParser.beach(BeachParser.keep(fixture("beach_corsaires_surf_72h.json"), fixture("beach_corsaires_activities_72h.json"), fixture("beach_corsaires_point_72h.json"), null, seaNow)!!)!!

  private val now = 1_797_797_721L
  private val top = VigieParser.point(fixture("mountain_chamonix_top_72h.json"))
  private val foot = VigieParser.point(fixture("mountain_chamonix_foot_72h.json"))
  private val snow = PlaceParser.snow(fixture("mountain_chamonix_snow.json"))!!
  private val bulletin = NearbyParser.bulletin(fixture("mountain_chamonix_avalanches.json"))!!
  /** The same top with 9 cm of snow on the day after: the read kept no days. */
  private val topSnow = top.copy(days = listOf(Day("2026-12-21", 73, -12.0, -6.0, 0.0, snowfallCm = 9.0)))
  private val area = SkiArea("x", "Brévent/Flégère", 45.93, 6.85, 1.0, 1047, 2486, 20)
  private val hours = MountainSection.hours(top, foot, now)

  @Before
  fun french() = LangRes.french()

  private fun said(w: CoverWeather) = listOf(w.temp, w.sky, w.under.joinToString("") { it.first })

  private fun said(f: CoverFigure) = "${f.key} | ${f.value} | ${f.detail}"

  @Test
  fun `the picture is 560 high on the phone of the sketch, less on a lower one, and none is made on a tablet or a phone laid flat`() {
    val sketch = Cover.size(412f, 892f, 34f, false)!!
    assertEquals(560f, sketch.h, 0.01f)
    assertEquals(560.0, sketch.roomFor(sketch.h).height, 1e-3)
    assertEquals(160.0, sketch.roomFor(sketch.h).sky, 1e-3)
    val mountain = Cover.size(412f, 892f, 34f, true)!!.let { it.roomFor(it.h) }
    assertEquals(110.0, mountain.sky, 1e-3)
    assertEquals(50.0, mountain.foot, 1e-3)
    assertEquals(560.0, mountain.height, 1e-3)
    assertEquals(440f, Cover.size(360f, 640f, 24f, false)!!.h, 0.01f)
    // a higher status bar gives as much more sky, the drawing keeps its scale
    val high = Cover.size(412f, 892f, 54f, false)!!
    assertEquals(580f, high.h, 0.01f)
    assertEquals(560.0 / 560f, high.roomFor(high.h).height / high.h, 1e-3)
    assertNull(Cover.size(800f, 1280f, 24f, false))
    assertNull(Cover.size(500f, 400f, 24f, false))
  }

  @Test
  fun `a picture that grew for its words has more sky, its drawing is the same`() {
    val size = Cover.size(412f, 892f, 34f, true)!!
    val grown = size.roomFor(size.h + 40f)
    assertEquals(150.0, grown.sky, 1e-3)
    assertEquals(50.0, grown.foot, 1e-3)
  }

  @Test
  fun `the cover of a beach says the waves, the wind and the next tide, and the card under it the rain`() {
    assertEquals(listOf("Mer grosse | 7,6${nb}m", "Vent de mer | 36${nb}km/h", "Pleine mer | 1${nb}h${nb}30"), SeaCover.figures(beach, seaNow, offset).map { said(it).substringBeforeLast(" | ") })
    val figures = SeaCover.figures(beach, seaNow, offset)
    assertEquals("rafales 79", figures[1].detail)
    assertTrue(figures[2].detail!!.startsWith("monte, coef. "))
    assertEquals(listOf("Pluie", "Marée"), SeaCover.more(beach, seaNow, false, figures).map { it.key.single().text })
  }

  @Test
  fun `the felt air is that of now, not said of an hour to come`() {
    val later = SeaBoard.ribbonHours(beach, seaNow)[5]
    assertTrue(said(SeaCover.weather(beach, seaNow, false))[2]!!.contains("ressenti"))
    assertFalse(said(SeaCover.weather(beach, later, true))[2]!!.contains("ressenti"))
  }

  @Test
  fun `without its waves the cover of a beach gives their room to the rain, which is not said twice`() {
    val flat = beach.copy(hours = beach.hours.map { it.copy(waveM = null) })
    val figures = SeaCover.figures(flat, seaNow, offset)
    assertEquals(listOf("Vent de mer", "Pleine mer", "Pluie"), figures.map { it.key })
    assertEquals(listOf("Marée"), SeaCover.more(flat, seaNow, false, figures).map { it.key.single().text })
  }

  @Test
  fun `the cover of a ski area says what falls at its top, and its foot under it`() {
    val w = SkiCover.weather(hours[0], top, foot, false)
    assertEquals(listOf("−8°", "Neige en haut", "en bas 0° et neige"), said(w))
    // an hour to come: its own temperatures
    val later = SkiCover.weather(hours[2], top, foot, true)
    assertEquals("−8°", later.temp)
    // without the read of the foot, nothing of it
    assertEquals(emptyList<Pair<String, Boolean>>(), SkiCover.weather(hours[0], top, null, false).under)
  }

  @Test
  fun `the figures of a ski area are its snow, that of tomorrow and its wind, and the tiles do not say them again`() {
    val figures = SkiCover.figures(hours[0], topSnow, snow, now, offset)
    assertEquals(listOf("Neige en haut", "Demain en haut", "Vent (10${nb}m)"), figures.map { it.key })
    assertEquals("+9${nb}cm", figures[1].value)
    val tiles = SkiCover.tiles(hours[0], area, snow, 1200.0, now, offset, figures).map { it.key.single().text }
    assertEquals(tiles.distinct(), tiles)
    assertTrue(tiles.containsAll(listOf("Ressenti", "0${nb}°C à", "Neige dès", "Remontées", "Vent venu")))
    // no snow read: the 0 °C takes its room, and leaves the tiles
    val bare = SkiCover.figures(hours[0], topSnow, null, now, offset)
    assertEquals(listOf("Demain en haut", "Vent (10${nb}m)", "0${nb}°C à"), bare.map { it.key })
    assertFalse("0${nb}°C à" in SkiCover.tiles(hours[0], area, null, null, now, offset, bare).map { it.key.single().text })
  }

  @Test
  fun `the sentence under the cover leaves out its temperatures`() {
    val sentence = { covered: Boolean -> NearbyBoard.areaSentence(area, top, foot, bulletin, now, offset, covered).joinToString("") { it.text } }
    assertTrue(sentence(false).contains("en haut, "))
    assertTrue(sentence(true).startsWith("Avalanches"))
  }

  @Test
  fun `only an answer given for the avalanches says their danger`() {
    assertTrue(SkiCover.saysDanger(GoAnswer.No(GoAnswer.Why.Avalanche, 3)))
    assertFalse(SkiCover.saysDanger(GoAnswer.Dry))
    assertFalse(SkiCover.saysDanger(null))
    assertNotNull(SkiCover.weather(hours[0], top, foot, false).kind)
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.BeachParser
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HomeBlock
import fr.auxfilsdesidees.vigie.data.NearbyParser
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.ui.Words
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small tiles of the sea, the surf and the mountain say what the Mer and Pistes pages say of the same beach and the same area. */
class HomeTilesTest {
  private val nb = '\u00A0'
  private val t0 = 1795856400L // 28/11/2026 at 9 h UTC
  private val now = t0 + 600
  private val offset = 3600

  private fun fixture(name: String): String = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private val beach: Beach =
    BeachParser.beach(
      BeachParser.keep(fixture("beach_corsaires_surf.json"), fixture("beach_corsaires_activities.json"), fixture("beach_corsaires_point.json"), fixture("beach_corsaires_bathing.json"), now)!!
    )!!

  @Test
  fun `the tide says the next water, the one after it and the coefficient`() {
    val t = HomeTiles.tide(beach, now, offset)!!
    // As the head of the Mer page: « La mer descend · basse mer 13 h 03 · coef. 85 (estimé) ».
    assertEquals("Basse à 13${nb}h${nb}03", t.value)
    assertEquals(2, t.lines.size)
    assertTrue(t.lines[0], t.lines[0].startsWith("puis haute à "))
    assertEquals("coef. 85 (estimé)", t.lines[1])
  }

  @Test
  fun `at another hour the surf and the 0 °C are those of that hour`() {
    val day = beach.hours.filter { it.timeUtc >= t0 }.mapIndexed { i, h -> h.copy(points = if (i == 5) 7.0 else 3.0, outOf = 8.0, daylight = i < 8) }
    val b = beach.copy(hours = day)
    // The best one chosen: it is said so, without calling it now; another one keeps the best of the days to come.
    val best = HomeTiles.surf(b, now, offset, at = t0 + 5 * 3600)!!
    assertEquals("7" to listOf("au mieux à cette heure"), best.value to best.lines)
    assertEquals("3", HomeTiles.surf(b, now, offset, at = t0 + 6 * 3600)!!.value)
    // By night: no rating, and never the figure of the best one, which is another hour's.
    val night = HomeTiles.surf(b, now, offset, at = t0 + 10 * 3600)!!
    assertEquals("—" to listOf("de nuit", "mieux à 15${nb}h"), night.value to night.lines)
    val top = VigieParser.point(fixture("mountain_chamonix_top_72h.json"))
    val foot = VigieParser.point(fixture("mountain_chamonix_foot_72h.json"))
    val h = top.hours[30]
    assertEquals(NearbyBoard.freezingSaid(NearbyBoard.isoAt(top, foot, h.timeUtc)!!).first, HomeTiles.freezing(area, top, foot, top.hours[2].timeUtc, at = h.timeUtc)!!.value)
    assertNull(HomeTiles.freezing(area, top, foot, top.hours[2].timeUtc, at = top.hours.last().timeUtc + 7200))
    assertEquals(listOf("pas de prévision"), HomeTiles.nothing(HomeBlock.Freezing).lines)
  }

  @Test
  fun `hardly any tide is said so, no tide leaves its room`() {
    val flat = beach.copy(hours = beach.hours.map { it.copy(tideM = if (it.timeUtc / 3600 % 2 == 0L) 0.1 else 0.2) })
    assertEquals("Presque aucune", HomeTiles.tide(flat, now, offset)!!.value)
    assertNull(HomeTiles.tide(beach.copy(hours = emptyList(), extremes = emptyList()), now, offset))
  }

  @Test
  fun `the water says its temperature and the waves of the hour, or the waves alone`() {
    val h = SeaBoard.hourAt(beach, now)!!
    val t = HomeTiles.water(beach, now)!!
    assertEquals("16°", t.value)
    assertEquals("mer ${SeaBoard.seaState(h.waveM!!)}", t.lines[1])
    val dry = HomeTiles.water(beach.copy(waterC = null), now)!!
    assertEquals(SeaBoard.tiles(beach, now, offset)[0].value, dry.value)
    assertNull(HomeTiles.water(beach.copy(waterC = null, hours = emptyList()), now))
  }

  @Test
  fun `figures of now read a while ago, the network gone since, say their hour`() {
    val t = HomeTiles.water(beach, now)!!
    assertEquals(t, HomeTiles.aged(t, now - 5 * 3600, failed = false, now, offset))
    assertEquals(t, HomeTiles.aged(t, now - 60, failed = true, now, offset))
    val old = HomeTiles.aged(t, now - 5 * 3600, failed = true, now, offset)
    assertEquals(listOf(t.lines[0], "données ${Words.readTime(now - 5 * 3600, now, offset)}"), old.lines)
  }

  @Test
  fun `the surf says the rating of the hour and a better one to come, never a night's`() {
    val day = beach.hours.filter { it.timeUtc >= t0 }.mapIndexed { i, h -> h.copy(points = if (i == 5) 7.0 else 3.0, outOf = 8.0, daylight = i < 8) }
    val b = beach.copy(hours = day)
    val t = HomeTiles.surf(b, now, offset)!!
    assertEquals("3", t.value)
    assertEquals("sur 8", t.unit)
    assertEquals(listOf("mieux à 15${nb}h", "7 sur 8"), t.lines)
    // The best hour is this one.
    assertEquals(listOf("au mieux maintenant"), HomeTiles.surf(b, t0 + 5 * 3600 + 600, offset)!!.lines)
    // By night, no figure and when it is better; without a rating to come, nothing.
    val night = b.copy(hours = day.mapIndexed { i, h -> h.copy(daylight = i > 3) })
    assertEquals("—" to listOf("de nuit", "mieux à 15${nb}h"), HomeTiles.surf(night, now, offset)!!.let { it.value to it.lines })
    assertNull(HomeTiles.surf(b.copy(hours = day.map { it.copy(points = null) }), now, offset))
  }

  @Test
  fun `the first tiles of the Mer page are the block of the swell`() {
    val all = SeaBoard.tiles(beach, now, offset)
    val first = SeaBoard.seaTiles(beach, now)
    assertEquals(3, first.size)
    assertEquals(first, all.take(3))
  }

  @Test
  fun `beside the wind of the place, that of the beach says where it is`() {
    fun text(parts: List<SeaBoard.Part>) = parts.joinToString("") { it.text }
    val b = beach.copy(hours = beach.hours.map { it.copy(windKmh = 23.0, gustKmh = 44.0, windRelative = "offshore", windFromDeg = 90.0) })
    fun wind(level: Int, away: Boolean = true, of: Beach = b) = SeaBoard.seaTiles(of, now, level, away = away).last().let { text(it.key) to text(it.detail) }
    assertEquals("Vent à la plage" to "de terre · rafales 44 · d’est", wind(0))
    assertEquals("Vent à la plage" to "de terre · raf. 44", wind(2))
    val along = b.copy(hours = b.hours.map { it.copy(windRelative = "cross-shore") })
    assertEquals("Vent à la plage" to "rafales 44", wind(1, of = along))
    // On the page of the beach nothing changes.
    assertEquals("Vent de terre" to "rafales 44 · d’est", wind(0, away = false))
  }

  private val area = SkiArea("a", "Le Brévent", 45.93, 6.84, 2.0, 1030, 2525, 10)
  private val top = VigieParser.point(fixture("mountain_chamonix_top_72h.json"))
  private val foot = VigieParser.point(fixture("mountain_chamonix_foot_72h.json"))
  private val at = top.serverUtc

  @Test
  fun `the mountain says the 0 °C, the avalanches and the snow ahead as the Pistes page`() {
    val iso = HomeTiles.freezing(area, top, foot, at)!!
    assertEquals(NearbyBoard.freezingNow(top, foot, at)!!.first, iso.value)
    assertEquals("Le Brévent", iso.lines.last())
    val bulletin = NearbyParser.bulletin(fixture("mountain_chamonix_avalanches.json"))!!
    val av = HomeTiles.avalanches(area, bulletin)!!
    assertEquals(NearbyBoard.areaLevel(area, bulletin), av.level)
    assertEquals(HomeBoard.avalancheWord(av.level!!), av.value)
    assertNull(HomeTiles.avalanches(area, null))
    // A bulletin of yesterday is not the danger of now.
    val until = bulletin.copy(validUntilUtc = at)
    assertEquals(listOf(true, false), listOf(until.inForce(at - 1), until.inForce(at)))
    assertTrue(bulletin.copy(validUntilUtc = null).inForce(at))
  }

  @Test
  fun `the line of the 0 °C says for now what its tile says, whatever was forecast of the hour`() {
    val hour = foot.hours[0].timeUtc
    // Forecast above 0 °C at the foot, and under it now: the two would not judge the height of the model alike.
    val low = foot.copy(tempC = -0.7, elevationM = 1050.0, hours = foot.hours.map { it.copy(tempC = 0.3, freezingLevelM = 1200.0) })
    val high = top.copy(tempC = -9.0, hours = top.hours.map { it.copy(tempC = -9.0) })
    fun line(h: Long) = NearbyBoard.freezingSaid(NearbyBoard.isoShown(high, low, h, hour + 600)!!).first
    assertEquals("<${nb}1${nb}050${nb}m", line(hour))
    assertEquals(HomeTiles.freezing(area, high, low, hour + 600)!!.value, line(hour))
    assertEquals("1${nb}200${nb}m", line(hour + 3600))
    assertEquals(HomeTiles.freezing(area, high, low, hour + 600, at = hour + 3600)!!.value, line(hour + 3600))
  }

  @Test
  fun `the snow ahead says the most of the next six days and its day, none, or leaves its room`() {
    val from = HomeBoard.localDay(at, top.utcOffsetS)
    fun days(vararg cm: Double?) = top.copy(days = cm.mapIndexed { i, c -> Day(LocalDate.ofEpochDay(from + i).toString(), null, null, null, null, snowfallCm = c) })
    val some = HomeTiles.freshSnow(area, days(30.0, 0.0, 12.0, 4.0), at)!!
    // Today's 30 cm are not ahead; the day is that of the 12.
    assertEquals("12${nb}cm", some.value)
    assertEquals("${NearbyBoard.dayFull(from + 2, from)}, en haut", some.lines[0])
    assertEquals("2,5${nb}cm", HomeTiles.freshSnow(area, days(0.0, 2.5), at)!!.value)
    assertEquals("Aucune", HomeTiles.freshSnow(area, days(0.0, 0.0, 0.0), at)!!.value)
    // This answer has no days.
    assertNull(HomeTiles.freshSnow(area, top, at))
    assertNull(HomeTiles.freshSnow(area, null, at))
  }

  @Test
  fun `a tile not read yet has its title, one that failed says so`() {
    HomeBlock.entries.filter { it.half }.forEach { b ->
      assertTrue(b.key, HomeTiles.waiting(b, false).title.isNotEmpty())
      assertEquals(listOf("non lu pour le moment"), HomeTiles.waiting(b, true).lines)
    }
  }
}

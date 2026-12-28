package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.widget.BoardWidget
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The rain of an old copy: what it still knows is shown, with the time it was read. */
class KeptRainTest {
  /** 2026-12-22, 15:45 at a place one hour ahead of UTC. */
  private val read = 1_797_950_700L
  private val hour = read - read % 3600

  @Before fun french() = LangRes.french()

  @After fun back() = LangRes.french()

  /** Read at 15:45: [rates] by five minutes, then hours that rain [mm] at the indexes [wet] (0 is 15:00). */
  private fun copy(rates: List<Double>?, wet: Set<Int> = emptySet(), mm: Double = 3.0, count: Int = 48, start: Long? = read): PointNow =
    BoardWidget.sample(read, 3600).point.copy(
      serverUtc = read,
      shortTerm = null,
      hours = (0 until count).map { i -> HourWeather(hour + i * 3600L, 10.0, if (i in wet) mm else 0.0, 10.0, 20.0, 240.0, if (i in wet) 61 else 3, true) },
      rainSoon = rates?.let { RainNowcast(15, it.chunked(3).map { q -> q.sum() / 12 }, it, start) },
    )

  private fun rates(wet: IntRange, r: Double = 2.4) = List(12) { if (it in wet) r else 0.0 }

  private val NB = '\u00A0'

  private fun String.plain() = replace('\u00A0', ' ')

  private fun HomeBoard.RainTile.words() = head.plain() to sub.plain()

  @Test
  fun `the end of the nowcast is still shown forty minutes after the read, with its time`() {
    val now = read + 40 * 60
    val t = KeptRain.tile(copy(rates(10..11)), now, clock = true)!!
    // Read at 15:45, rain from 16:35 to 16:45, dry after it by the forecast.
    assertEquals("Pluie vers 16 h 35" to "relevé de 15 h 45", t.words())
    // The app has room for the strength too.
    assertEquals("relevé de 15 h 45 · modérée", KeptRain.tile(copy(rates(10..11)), now)!!.sub.plain())
    assertEquals(listOf(2.4, 2.4), t.bars.map { it.r }.filter { it > 0 })
    assertEquals(12, t.bars.size)
    assertNull(t.window)
  }

  @Test
  fun `once the nowcast is over the forecast says the hour`() {
    val now = read + 2 * 3600
    val dry = copy(rates(0..3), wet = setOf(6))
    // Dry by the forecast alone: out of date, never « pas de pluie »; the next rain is still said.
    val t = KeptRain.tile(dry, now)!!
    assertEquals("Pluie de l’heure pas à jour" to "relevé de 15 h 45 · Prochaine pluie vers 21 h", t.words())
    assertFalse(KeptRain.tells(dry, KeptRain.hour(dry, now)!!, now))
    // While the nowcast lasts (to 16:45) its dry hour is said, to its end and no further.
    assertEquals("Pas de pluie avant 16 h 45", KeptRain.tile(dry, read + 40 * 60)!!.head.plain())
    assertEquals("Pluie de l’heure pas à jour", KeptRain.tile(dry, read + 56 * 60)!!.head)
    // 17:45, rain from 18:00.
    assertEquals("Pluie vers 18 h", KeptRain.tile(copy(rates(0..3), wet = setOf(3)), now, clock = true)!!.head.plain())
  }

  @Test
  fun `the snow of the read is that of the hour for an hour, no longer`() {
    // An hour of rain under an overcast code, so of no kind of its own.
    fun at(now: Long) = copy(rates(0..11), wet = (0..5).toSet()).let { p -> p.copy(weatherCode = 73, hours = p.hours.map { it.copy(weatherCode = 3) }) }.let { KeptRain.tile(it, now)!!.head }
    assertEquals("Neige prévue", at(read + 40 * 60))
    assertEquals("Pluie prévue", at(read + 2 * 3600))
  }

  @Test
  fun `where the radar stops in an hour of rain, the start is not made up`() {
    // Dry to 16:45 by the radar, the hour of 16:00 rains by the forecast: not « Pluie vers 16 h 45 », the end of the radar.
    val t = KeptRain.tile(copy(rates(1..0), wet = setOf(1)), read + 40 * 60)!!
    assertEquals("Pas de pluie avant 16 h 45" to "relevé de 15 h 45", t.words())
    assertTrue(t.bars.any { it.r > 0 })
  }

  @Test
  fun `beside a dry hour, the next rain keeps its hour, and the forecast alone never says it stays dry`() {
    // AROME-PI rains from 17:45, an hour after the end of the radar: its start is said, not only its end.
    val steps = (0 until 24).map { i -> ShortStep(hour + i * 900L, 20.0, if (i in 11..14) "rain" else "none", if (i in 11..14) 0.3 else 0.0) }
    val t = KeptRain.tile(copy(rates(1..0)).copy(shortTerm = ShortTerm(15, steps)), read + 40 * 60)!!.words()
    assertEquals("Pas de pluie avant 16 h 45", t.first)
    assertTrue(t.second, Regex("""relevé de 15 h 45 · Pluie à 17 h (30|45)""").matches(t.second))
    assertEquals("Pluie de l’heure pas à jour" to "relevé de 15 h 45", KeptRain.tile(copy(rates(1..0)), read + 7200)!!.words())
  }

  @Test
  fun `a rain under way in an old copy is only expected, whatever its radar measured`() {
    val p = copy(rates(8..11), wet = setOf(1)).let { it.copy(rainSoon = it.rainSoon!!.copy(wetNow = true, wetNowSource = "radar", radarUtc = read + 1900, radarMmH = 9.0)) }
    val t = KeptRain.tile(p, read + 45 * 60)!!
    assertEquals("Pluie prévue", t.head)
    assertEquals(2.4, t.bars[0].r, 1e-9)
    // Measured by the radar, dry in the steps: not a rain of now.
    assertEquals("Pas de pluie avant 16${NB}h${NB}45", KeptRain.tile(p.copy(rainSoon = p.rainSoon!!.copy(rate5mMmH = rates(1..0)), hours = copy(null).hours), read + 32 * 60)!!.head)
  }

  @Test
  fun `a copy that does not cover the hour says it is out of date, never a dry hour`() {
    val short = copy(rates(1..0), count = 1)
    assertNull(KeptRain.hour(short, read + 40 * 60))
    val t = KeptRain.tile(short, read + 40 * 60)!!
    assertEquals("Pluie de l’heure pas à jour" to "relevé de 15 h 45", t.words())
    assertTrue(t.bars.isEmpty())
    assertNull(KeptRain.tile(copy(null), read + 3600))
  }

  @Test
  fun `steps without their start are not placed in time`() {
    // An older API: which of the steps are over is not known, the forecast alone is said.
    assertEquals(List(12) { 0.0 }, KeptRain.hour(copy(rates(0..11), start = null), read + 40 * 60)!!.rainSoon!!.rate5mMmH)
  }

  @Test
  fun `a copy of the server says it is old, a copy of yesterday its day`() {
    val stale = copy(rates(10..11)).copy(provider = "Météo-France (stale cache)")
    assertTrue(HomeBoard.nowcastStale(stale, read + 60))
    val t = KeptRain.tile(stale, read + 60)!!
    assertTrue(t.sub, t.sub.startsWith("relevé ancien"))
    assertFalse(HomeBoard.nowcastStale(KeptRain.hour(stale, read + 60)!!, read + 60))
    assertEquals("relevé d’hier 15 h 45", KeptRain.read(copy(null), read + 20 * 3600).plain().replace('\'', '’'))
    LangRes.english()
    assertEquals("read at 15:45", KeptRain.read(copy(null), read + 3600))
  }
}

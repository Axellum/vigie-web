package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.runtime.saveable.SaverScope
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The bar of time of the Accueil on an answer of Paris read on Sunday 27/12/2026 at 10 h 56 (UTC+1), asked for as the app does. */
class TimeBarTest {
  private val nb = '\u00A0'
  private val hour = 3600L
  private val day = 86_400L
  private val paris = VigieParser.point(fixture("point_paris_time_bar.json"))
  private val now = 1_798_365_361L
  private val anchor = 1_798_365_300L // 10 h 55
  private val notches = TimeBar.notches(paris, now)

  private fun fixture(name: String) = requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText()

  private fun of(r: TimeBar.Range) = notches.filter { it.range == r }.map { it.t }

  @Test
  fun `the notches go by 5 minutes, a quarter hour, an hour, then 3 and 6 hours of the place`() {
    assertEquals((0..12).map { anchor + it * 300L }, of(TimeBar.Range.Hour))
    val short = of(TimeBar.Range.Short)
    assertEquals(1_798_369_200L, short.first()) // 12 h
    assertTrue(short.zipWithNext().all { (a, b) -> b - a == 900L } && short.last() <= anchor + 6 * hour)
    val two = of(TimeBar.Range.TwoDays)
    assertTrue(two.all { it % hour == 0L } && two.zipWithNext().all { (a, b) -> b - a == hour })
    assertTrue(two.last() <= anchor + 48 * hour && two.last() > anchor + 47 * hour)
    val days = of(TimeBar.Range.Days)
    val local = days.map { (it + 3600) % day / hour }
    assertTrue(local.all { it % 3 == 0L })
    val (near, far) = days.partition { it <= anchor + 7 * day }
    assertTrue(near.zipWithNext().all { (a, b) -> b - a == 3 * hour } && far.zipWithNext().all { (a, b) -> b - a == 6 * hour })
    // Never past the last temperature known.
    assertTrue(days.last() <= TimeBar.end(paris)!!)
    assertTrue(days.last() > anchor + 13 * day)
  }

  @Test
  fun `at Delhi the notches stand on the hours of the place, half past those of UTC, which the answer gives`() {
    val delhi = VigieParser.point(fixture("point_delhi_half_hour.json"))
    val at = 1_797_947_691L // 19 h 24 at Delhi
    assertEquals(1800L, TimeBar.phase(delhi))
    val starts = delhi.tempHourly!!.let { s -> s.tempC.indices.map { s.startUtc + it * hour } }.toSet()
    val n = TimeBar.notches(delhi, at)
    assertTrue(n.zipWithNext().all { (a, b) -> b.t > a.t })
    val hours = n.filter { it.range == TimeBar.Range.TwoDays || it.range == TimeBar.Range.Days }
    assertTrue(hours.size > 60 && hours.all { it.t in starts })
    assertTrue(n.filter { it.range == TimeBar.Range.Days }.all { (it.t + 19_800) % (3 * hour) == 0L })
    assertEquals("Auj. · 20${nb}h", TimeBar.title(n.first { it.t in starts }.t, at, 19_800))
    // The ruler marks the midnights of the place.
    assertTrue(n.filter { it.range == TimeBar.Range.Days && TimeBar.marked(it, TimeBar.shift(delhi)) }.let { m -> m.isNotEmpty() && m.all { (it.t + 19_800) % day == 0L } })
  }

  @Test
  fun `the bar goes as far as the steps of 3 hours that follow the hours, never over a hole`() {
    val last = paris.hours.last().timeUtc
    val near = paris.copy(tempHourly = null)
    assertEquals(paris.mediumHours.last().timeUtc, TimeBar.end(near))
    assertEquals(last, TimeBar.end(near.copy(mediumHours = near.mediumHours.drop(2))))
    val r = HomeReading(near, now)
    assertTrue(TimeBar.notches(near, now).drop(1).all { r.pointAt(it.t).tempC != null })
  }

  @Test
  fun `without the rain by 5 minutes the first hour goes by quarter hour`() {
    val n = TimeBar.notches(paris.copy(rainSoon = null), now)
    assertEquals(listOf(anchor, 1_798_365_600L, 1_798_366_500L), n.take(3).map { it.t })
  }

  @Test
  fun `no bar without hours to show`() {
    assertFalse(TimeBar.available(paris.copy(hours = emptyList(), tempHourly = null), now))
    assertEquals(emptyList<TimeBar.Notch>(), TimeBar.notches(paris.copy(hours = emptyList(), tempHourly = null), now))
    // An old copy whose forecast is over.
    assertFalse(TimeBar.available(paris, now + 20 * day))
  }

  @Test
  fun `a page that goes by the hour has no step that changes nothing`() {
    val n = TimeBar.notches(paris, now, hourly = true)
    assertEquals(listOf(TimeBar.Range.Short, TimeBar.Range.TwoDays, TimeBar.Range.Days), n.map { it.range }.distinct())
    // Now, then each whole hour of the next 6.
    assertEquals(anchor, n[0].t)
    val near = n.drop(1).filter { it.range == TimeBar.Range.Short }
    assertEquals(6, near.size)
    assertTrue(near.zipWithNext().all { (a, b) -> b.t - a.t == hour } && near.all { it.t % hour == 0L })
    assertEquals(TimeBar.Range.Short, TimeBar.rangeOf(n, null))
    assertEquals(near.last().t, TimeBar.runEnd(n, null))
    // The days are those of the Accueil.
    assertEquals(of(TimeBar.Range.Days), n.filter { it.range == TimeBar.Range.Days }.map { it.t })
  }

  @Test
  fun `the bar stops where the page does, and says so of an instant further`() {
    val end = anchor - anchor % hour + 71 * hour
    val n = TimeBar.notches(paris, now, hourly = true, until = end)
    assertTrue(n.last().t in end - 3 * hour..end)
    assertEquals("3${nb}jours", TimeBar.name(TimeBar.Range.Days, n, true))
    // Chosen on the Accueil, further than the sea goes: its last hour, then the instant again on the Accueil.
    val m = HomeMoment(now + 9 * day)
    m.last = end
    assertEquals(end, m.at(now))
    assertTrue(m.ended)
    m.last = null
    assertEquals(now + 9 * day, m.at(now))
    assertFalse(m.ended)
    // A copy whose last hour has gone: now.
    m.last = now - hour
    assertNull(m.at(now))
  }

  @Test
  fun `a ribbon stands on the hour the instant is in`() {
    val first = now - now % hour
    val hours = List(72) { first + it * hour }
    assertEquals(0, TimeBar.hourOf(hours, null))
    assertEquals(0, TimeBar.hourOf(hours, now + 60))
    assertEquals(1, TimeBar.hourOf(hours, first + hour))
    assertEquals(1, TimeBar.hourOf(hours, first + hour + 2700))
    assertEquals(71, TimeBar.hourOf(hours, first + 90 * hour))
    assertTrue(TimeBar.follows(hours, now))
    assertFalse(TimeBar.follows(hours.take(4), now))
    assertFalse(TimeBar.follows(emptyList(), now))
  }

  @Test
  fun `a run stops at the end of its stretch, then goes on in the next`() {
    assertEquals(anchor + hour, TimeBar.runEnd(notches, null))
    assertEquals(of(TimeBar.Range.Short).last(), TimeBar.runEnd(notches, anchor + hour))
    assertEquals(of(TimeBar.Range.TwoDays).last(), TimeBar.runEnd(notches, of(TimeBar.Range.TwoDays)[3]))
    assertNull(TimeBar.runEnd(notches, notches.last().t))
    // Five minutes later the first hour ends a notch further: the button goes on through the next stretch, not that notch alone.
    val later = TimeBar.notches(paris, now + 300)
    assertEquals(later.last { it.range == TimeBar.Range.Short }.t, TimeBar.runEnd(later, anchor + hour))
    assertEquals(anchor + 300, TimeBar.after(notches, null)!!.t)
  }

  @Test
  fun `a place on the ruler and its notch are each other's`() {
    val parts = TimeBar.parts(notches, 1000f, 9f) { if (it == TimeBar.Range.Short) 4f else 1f }
    assertEquals(4, parts.size)
    assertEquals(0f, parts.first().x0)
    assertEquals(1000f, parts.last().x1, 0.01f)
    for (part in parts) for (i in part.first..part.last) assertEquals(i, TimeBar.rankAt(parts, part.xOf(i.toFloat())))
    assertEquals(0, TimeBar.rankAt(parts, -20f))
    assertEquals(notches.lastIndex, TimeBar.rankAt(parts, 1200f))
    assertEquals(0f, TimeBar.rankOf(notches, null))
    // An hour of the strip between two notches stands between them.
    val noon = notches.indexOfFirst { it.range == TimeBar.Range.Days }
    assertEquals(noon + 1 / 3f, TimeBar.rankOf(notches, notches[noon].t + hour), 0.01f)
  }

  @Test
  fun `the bar says the instant, how far it is and that it is a forecast`() {
    assertEquals("Maintenant", TimeBar.title(null, now, 3600))
    assertEquals("relevé à 10${nb}h${nb}56", TimeBar.read(paris, now))
    assertTrue(TimeBar.read(paris, now + 5 * hour).startsWith("données de 10"))
    assertEquals("Auj. · 11${nb}h${nb}10", TimeBar.title(1_798_366_200L, now, 3600))
    assertEquals("prévision · dans 14${nb}min", TimeBar.under(1_798_366_200L, now))
    assertEquals("Demain · 8${nb}h", TimeBar.title(1_798_441_200L, now, 3600))
    assertEquals("prévision · dans 21${nb}h", TimeBar.under(1_798_441_200L, now))
    assertEquals("Mar${nb}29 · 15${nb}h", TimeBar.title(1_798_552_800L, now, 3600))
    assertEquals("prévision · dans 2${nb}jours", TimeBar.under(1_798_552_800L, now))
    assertEquals("prévision peu sûre · 9${nb}j", TimeBar.under(now + 9 * day, now))
    assertEquals("14${nb}jours", TimeBar.name(TimeBar.Range.Days, notches, true))
  }

  @Test
  fun `an instant that has come is now again, and a hand stops the run`() {
    val m = HomeMoment()
    assertNull(m.at(now))
    m.play()
    m.runTo(now + 300)
    assertTrue(m.playing)
    assertEquals(now + 300, m.at(now))
    assertNull(m.at(now + 301))
    m.choose(now + 900)
    assertFalse(m.playing)
  }

  @Test
  fun `the instant comes back with its page, not after a long time away`() {
    var clock = 1_000_000L
    val saver = HomeMoment.saver { clock }
    val kept = with(saver) { SaverScope { true }.save(HomeMoment(now + 900)) }!!
    clock += 9 * 60_000
    assertEquals(now + 900, saver.restore(kept)!!.chosen)
    clock += 60_000
    assertNull(saver.restore(kept)!!.chosen)
    assertNull(saver.restore(with(saver) { SaverScope { true }.save(HomeMoment()) }!!)!!.chosen)
  }
}

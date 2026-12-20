package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.data.HomeLook
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.StormHour
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The storm drawn the same in the three styles of the Accueil (« Nuages », « Classique », « Ciel dessiné »), their hours and their
 * days, by the one rule ([HomeBoard.stormByHour], the card's of 2026-12-20): AROME's « probable » with no weather code of a storm
 * gives a bolt, a code 95 with no `storms` (outside France) too, neither of them none. A real answer (Brest), its storms and its
 * codes changed.
 */
class StormStylesTest {
  private val base = VigieParser.point(requireNotNull(javaClass.classLoader?.getResource("point_brest_details.json")) { "missing fixture" }.readText())
  private val now = base.serverUtc
  private val w = 360f

  /** Nothing stormy: no `storms`, every hour overcast. */
  private val calm = base.copy(storms = null, codeHourly = null, hours = base.hours.map { it.copy(weatherCode = 3) })

  /** The fourth hour of the strip, and 15 h at the place tomorrow. */
  private val h3 = HomeBoard.homeHours(calm, now, w)!!.slots[3].ts
  private val tomorrow = (HomeBoard.localDay(now, base.utcOffsetS) + 1) * 86_400L - base.utcOffsetS + 15 * 3600L

  /** AROME's « probable » at those two hours, their codes still overcast. */
  private val arome = calm.copy(storms = listOf(StormHour(h3 + 3600, 1.5, "likely"), StormHour(tomorrow + 3600, 1.5, "likely")))

  /** No `storms` (outside France), a code 95 at those two hours. */
  private val code95 = calm.copy(hours = calm.hours.map { if (it.timeUtc == h3 || it.timeUtc == tomorrow) it.copy(weatherCode = 95) else it })

  /** What each style draws of the storm: the levels of its hours and of its days, the bolts of the drawn sky. */
  private class Drawn(
    val stormy: List<Int>,
    val skyStormy: List<Int>,
    val airyHours: List<Int>,
    val classicHours: List<Int>,
    val skyHours: List<Int>,
    val skySignBolts: List<Pair<Float, Int>>,
    val skyLeft: (Int) -> Float,
    val airyDays: List<Int>,
    val classicDays: List<Int>,
    val skyDays: List<Int>,
    val skyDayBolts: List<Int>,
    val skyDaySignBolts: Int,
    val tomorrowAt: Int,
    /** The bolts the drawings draw: of the hours (Nuages, Classique, the drawn sky, the strip of the widgets), after the name of the days. */
    val bolts: List<List<Pair<Int, Int>>>,
    val skyBolts: List<Pair<Int, Int>>,
    val dayBolts: List<List<Int?>>,
    val skyDayNames: List<Int?>,
  )

  private fun drawn(p: PointNow): Drawn {
    val strip = HomeBoard.homeHours(p, now, w)!!
    val cw = w / strip.shown
    val sky = SkyHoursPlan.of(p, now, w, HomeLook.DEFAULT)!!
    val days = HomeBoard.days(p, now, 14)
    val dcw = w / minOf(days.size, HomeBoard.dayCols(w))
    val skyDays = SkyDaysPlan.of(p, now, w, HomeLook.DEFAULT)!!
    val day = HomeBoard.localDay(tomorrow, p.utcOffsetS)
    return Drawn(
      strip.slots.indices.filter { strip.slots[it].ts == h3 || strip.slots[it].ts == tomorrow },
      sky.list.indices.filter { sky.list[it].ts == h3 || sky.list[it].ts == tomorrow },
      AiryHourPlan(p, now, strip, cw).stormLevels,
      ClassicHourPlan(p, now, strip, cw).stormLevels,
      sky.stormLevels,
      sky.signs.filter { it.s.bolt }.map { it.x + it.w / 2 to it.s.lv },
      sky::left,
      AiryDayPlan(p, now, days, dcw).storms,
      stormsOfDays(p, now, days),
      skyDays.stormDays,
      skyDays.bolts.map { it.lv },
      skyDays.signs.count { it.s.bolt },
      days.indexOfFirst { HomeBoard.dayOf(it.date) == day },
      listOf(AiryHourPlan(p, now, strip, cw).bolts, ClassicHourPlan(p, now, strip, cw).bolts, HourPlan(p, now, strip, cw).bolts),
      sky.bolts,
      listOf(AiryDayPlan(p, now, days, dcw).dayBolts, ClassicDayPlan(days, dcw, stormsOfDays(p, now, days)).dayBolts),
      skyDays.dayBolts,
    ).also { assertEquals(0, skyDays.list.indexOfFirst { HomeBoard.dayOf(it.date) == day }) }
  }

  private fun assertOneBoltEach(d: Drawn) {
    // The hours: a bolt at the fourth hour and at 15 h tomorrow (in the 72 hours of the strip) in each style, « probable »,
    // nowhere else.
    assertEquals(3, d.stormy.first())
    assertEquals(2, d.stormy.size)
    for (levels in listOf(d.airyHours, d.classicHours)) assertEquals(d.stormy.map { it to 2 }, levels.withIndex().filter { it.value > 0 }.map { it.index to it.value })
    assertEquals(d.skyStormy.map { it to 2 }, d.skyHours.withIndex().filter { it.value > 0 }.map { it.index to it.value })
    // The drawn sky: the sign of each of those hours has its bolt, in the colour of its level.
    assertEquals(d.skyStormy.size, d.skySignBolts.size)
    for ((i, b) in d.skyStormy.zip(d.skySignBolts)) {
      assertTrue(b.first > d.skyLeft(i) && b.first < d.skyLeft(i + 1))
      assertEquals(2, b.second)
    }
    // The days: today and tomorrow have a bolt after their name in the three styles; the sky's days start tomorrow, one bolt there.
    assertTrue(d.tomorrowAt > 0)
    for (levels in listOf(d.airyDays, d.classicDays)) {
      assertEquals(2, levels[0])
      assertEquals(2, levels[d.tomorrowAt])
      assertEquals(2, levels.count { it > 0 })
    }
    assertEquals(listOf(2), d.skyDays.filter { it > 0 })
    assertEquals(2, d.skyDays[0])
    assertEquals(listOf(2), d.skyDayBolts)
    assertEquals(0, d.skyDaySignBolts)
    // What is drawn: those bolts and no other.
    for (b in d.bolts) assertEquals(d.stormy.map { it to 2 }, b)
    assertEquals(d.skyStormy.map { it to 2 }, d.skyBolts)
    for (b in d.dayBolts) assertEquals(b.indices.map { if (it == 0 || it == d.tomorrowAt) 2 else null }, b)
    assertEquals(d.skyDayNames.indices.map { if (it == 0) 2 else null }, d.skyDayNames)
  }

  @Test
  fun `AROME's probable with no code of a storm, a bolt in the three styles`() = assertOneBoltEach(drawn(arome))

  @Test
  fun `a code 95 with no storms, a bolt in the three styles too`() = assertOneBoltEach(drawn(code95))

  @Test
  fun `neither of them, no bolt anywhere`() {
    val d = drawn(calm)
    for (levels in listOf(d.airyHours, d.classicHours, d.skyHours, d.airyDays, d.classicDays, d.skyDays)) assertFalse(levels.any { it > 0 })
    assertTrue(d.skySignBolts.isEmpty())
    assertTrue(d.skyDayBolts.isEmpty())
    assertEquals(0, d.skyDaySignBolts)
    assertTrue(d.bolts.all { it.isEmpty() } && d.skyBolts.isEmpty())
    assertTrue((d.dayBolts.flatten() + d.skyDayNames).all { it == null })
  }

  @Test
  fun `a bolt only where the storm has a level`() {
    assertEquals(listOf(1 to 2, 3 to 1), boltsOf(listOf(0, 2, 0, 1)))
    assertTrue(boltsOf(listOf(0, 0)).isEmpty())
    assertEquals(listOf(null, 1, 2), listOf(0, 1, 2).map(::dayBoltOf))
  }
}

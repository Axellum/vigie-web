package fr.auxfilsdesidees.vigie.ui.board

import fr.auxfilsdesidees.vigie.LangRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

/** The motion of the mountain in section (its second piece): what falls, the wind, the clouds and the stars, hour by hour. */
class MountainSectionMotionTest {
  private val start = 1_797_796_800L

  private fun hour(
    windKmh: Double? = 10.0,
    windDeg: Double? = 270.0,
    mm: Double? = 0.0,
    day: Boolean? = true,
    cloudPct: Double? = 50.0,
    isoM: Double? = null,
    topC: Double? = -5.0,
    footC: Double? = 1.0,
    topCode: Int? = null,
    footCode: Int? = null,
    topMm: Double? = mm,
    footMm: Double? = mm,
  ) = MountainSection.Hour(start, topC, footC, null, null, windKmh, null, windDeg, mm, day, cloudPct, null, isoM?.let { NearbyBoard.Iso(NearbyBoard.IsoKind.MODEL, it) }, topCode, footCode, topMm, footMm)

  private val flakesOverDrops = MountainSection.Falls(MountainSection.Fall.FLAKES, MountainSection.Fall.DROPS)

  /** A grain on a side where something falls. */
  private fun grainOf(i: Int, t: Float, x0: Float, x1: Float, top: Float, limitY: Float, bottom: Float, m: MountainSection.Motion, falls: MountainSection.Falls) =
    requireNotNull(MountainSection.grain(i, t, x0, x1, top, limitY, bottom, m, falls))

  @Test
  fun `the 10 m wind gives the way things are pushed, from the west to the right, from the east to the left, nowhere without a direction`() {
    val west = MountainSection.motion(hour(windDeg = 270.0))
    assertEquals(1f, west.east)
    assertTrue(west.snowDrift > 0 && west.rainDrift > 0 && west.cloudDps > 0)
    // the snow drifts more than the rain
    assertTrue(west.snowDrift > west.rainDrift)
    val east = MountainSection.motion(hour(windDeg = 90.0))
    assertEquals(-1f, east.east)
    assertTrue(east.snowDrift < 0 && east.cloudDps < 0)
    // from the north-west it blows to the south-east: to the right
    assertEquals(1f, MountainSection.motion(hour(windDeg = 315.0)).east)
    // from the north (or the south) nearly nothing across: nothing pushed sideways, no streak
    val north = MountainSection.motion(hour(windKmh = 30.0, windDeg = 5.0))
    assertEquals(0f, north.east)
    assertEquals(0, north.streaks)
    assertEquals(0f, north.snowDrift)
    // without a direction, no way is made up
    val none = MountainSection.motion(hour(windKmh = 30.0, windDeg = null))
    assertEquals(0f, none.east)
    assertEquals(0, none.streaks)
    assertEquals(0f, none.cloudDps)
  }

  @Test
  fun `the clouds stand still under 6 km_h or without a speed, and drift with the wind above`() {
    // A direction but no wind, or no speed known: the clouds do not drift (they went by at 6 dp a second).
    assertEquals(0f, MountainSection.motion(hour(windKmh = 0.0, windDeg = 270.0)).cloudDps)
    assertEquals(0f, MountainSection.motion(hour(windKmh = null, windDeg = 270.0)).cloudDps)
    assertEquals(0f, MountainSection.motion(hour(windKmh = 5.9, windDeg = 90.0)).cloudDps)
    // From 6 km/h, as the streaks, the way of the wind and faster with it.
    val at6 = MountainSection.motion(hour(windKmh = 6.0, windDeg = 270.0)).cloudDps
    assertTrue(at6 > 0f)
    assertTrue(MountainSection.motion(hour(windKmh = 30.0, windDeg = 270.0)).cloudDps > at6)
    assertTrue(MountainSection.motion(hour(windKmh = 6.0, windDeg = 90.0)).cloudDps < 0f)
  }

  @Test
  fun `no streak under 6 km_h, more and faster with the wind, six at most`() {
    assertEquals(0, MountainSection.motion(hour(windKmh = 5.0)).streaks)
    assertEquals(1, MountainSection.motion(hour(windKmh = 6.0)).streaks)
    assertEquals(3, MountainSection.motion(hour(windKmh = 25.0)).streaks)
    assertEquals(6, MountainSection.motion(hour(windKmh = 120.0)).streaks)
    assertEquals(0, MountainSection.motion(hour(windKmh = null)).streaks)
    assertTrue(MountainSection.motion(hour(windKmh = 30.0)).streakDps > MountainSection.motion(hour(windKmh = 8.0)).streakDps)
    assertEquals(140f, MountainSection.motion(hour(windKmh = 120.0)).streakDps)
  }

  @Test
  fun `a cloud more each 30 per cent of the sky, the stars twinkling at night under a sky half clear`() {
    assertEquals(0, MountainSection.motion(hour(cloudPct = 10.0)).clouds)
    assertEquals(1, MountainSection.motion(hour(cloudPct = 30.0)).clouds)
    assertEquals(2, MountainSection.motion(hour(cloudPct = 60.0)).clouds)
    assertEquals(3, MountainSection.motion(hour(cloudPct = 100.0)).clouds)
    assertEquals(0, MountainSection.motion(hour(cloudPct = null)).clouds)
    assertTrue(MountainSection.motion(hour(day = false, cloudPct = 20.0)).twinkle)
    assertFalse(MountainSection.motion(hour(day = false, cloudPct = 80.0)).twinkle)
    assertFalse(MountainSection.motion(hour(day = true, cloudPct = 0.0)).twinkle)
    val m = MountainSection.motion(hour(day = false, cloudPct = 0.0))
    val a = (0..40).map { MountainSection.starAlpha(3, it * 0.25f, m) }
    assertTrue(a.all { it in 0.3f..1f })
    assertTrue(a.max() - a.min() > 0.05f)
    // still by day
    val d = MountainSection.motion(hour(day = true))
    assertEquals(MountainSection.starAlpha(3, 0f, d), MountainSection.starAlpha(3, 7f, d))
  }

  @Test
  fun `30 frames a second while rain falls or the wind streaks fast, 15 for snow alone`() {
    fun ms(h: MountainSection.Hour) = MountainSection.frameMs(h, MountainSection.motion(h))
    assertEquals(66L, ms(hour(windKmh = 2.0, mm = 0.0)))
    // snow alone, at the top (−5°) and at the foot (+1°): slow flakes
    assertEquals(66L, ms(hour(windKmh = 2.0, mm = 0.4, isoM = 600.0)))
    // rain at the foot (+4°, code 61) mixed under the line, or rain everywhere: quick drops
    assertEquals(33L, ms(hour(windKmh = 2.0, mm = 0.4, isoM = 1500.0, footC = 4.0, footCode = 61)))
    assertEquals(33L, ms(hour(windKmh = 2.0, mm = 0.4, isoM = 3000.0, topC = 4.0, footC = 8.0, topCode = 61, footCode = 61)))
    // wet but under 0,1 mm, or the foot unknown: nothing falls
    assertEquals(66L, ms(hour(windKmh = 2.0, mm = 0.05, isoM = 1500.0, footC = 4.0, footCode = 61)))
    assertEquals(66L, ms(hour(windKmh = 2.0, mm = 0.4, isoM = 1500.0, footC = null)))
    // snow at the top alone, the foot dry at +4°: slow flakes; rain at the foot alone under a dry top: quick drops
    assertEquals(66L, ms(hour(windKmh = 2.0, mm = 0.4, isoM = 1500.0, footC = 4.0, footCode = 3, footMm = 0.0)))
    assertEquals(33L, ms(hour(windKmh = 2.0, mm = 0.4, isoM = 1500.0, footC = 4.0, footCode = 61, topMm = 0.0)))
    // a wind of 20 km/h streaks fast, one of 8 slowly; fast from 10 km/h (80 dp a second), not at 9
    assertEquals(33L, ms(hour(windKmh = 20.0, mm = 0.0)))
    assertEquals(66L, ms(hour(windKmh = 8.0, mm = 0.0)))
    assertEquals(33L, ms(hour(windKmh = 10.0, mm = 0.0)))
    assertEquals(66L, ms(hour(windKmh = 9.0, mm = 0.0)))
  }

  @Test
  fun `a flake falls slowly, a drop quickly, each keeps to its side of the line, what it is coming from its side`() {
    val m = MountainSection.motion(hour(windKmh = 20.0, windDeg = 270.0))
    val (x0, x1, top, limit, bottom) = listOf(34f, 300f, 14f, 150f, 240f)
    val mixed = MountainSection.Falls(MountainSection.Fall.FLAKES, MountainSection.Fall.MIXED)
    for (falls in listOf(flakesOverDrops, mixed)) {
      for (i in 0 until 70) {
        for (k in 0 until 120) {
          val g = grainOf(i, k * 0.37f, x0, x1, top, limit, bottom, m, falls)
          assertTrue("x $i ${g.x}", g.x >= x0 && g.x < x1)
          assertTrue("y $i ${g.y}", g.y >= top && g.y <= bottom + 0.01f)
          // flakes above the line; under it the foot's: drops, or one in two mixed
          if (abs(g.y - limit) > 0.01f) assertEquals("$i at ${k * 0.37f}: y ${g.y}", MountainSection.drop(if (g.y < limit) falls.above else falls.under, i), g.drop)
        }
      }
    }
    // a flake goes down, slowly; a drop, quickly
    val s0 = grainOf(0, 0f, x0, x1, top, bottom, bottom, m, flakesOverDrops)
    val s1 = grainOf(0, 0.5f, x0, x1, top, bottom, bottom, m, flakesOverDrops)
    assertFalse(s0.drop || s1.drop)
    assertEquals(MountainSection.SNOW_DPS * 0.5f, s1.y - s0.y, 0.01f)
    val r0 = grainOf(0, 0f, x0, x1, top, top, bottom, m, flakesOverDrops)
    val r1 = grainOf(0, 0.1f, x0, x1, top, top, bottom, m, flakesOverDrops)
    assertTrue(r0.drop && r1.drop)
    assertEquals(MountainSection.RAIN_DPS * 0.1f, r1.y - r0.y, 0.01f)
    // mixed under the line: the flakes among the drops fall as slowly as flakes
    val f0 = grainOf(1, 0f, x0, x1, top, top, bottom, m, mixed)
    val f1 = grainOf(1, 0.1f, x0, x1, top, top, bottom, m, mixed)
    assertFalse(f0.drop || f1.drop)
    assertEquals(MountainSection.SNOW_DPS * 0.1f, f1.y - f0.y, 0.01f)
    assertEquals(35, (0 until 70).count { grainOf(it, 3f, x0, x1, top, top - 50, bottom, m, mixed).drop })
    // all flakes when the line is under the foot, all drops when it is over the top
    assertTrue((0 until 70).none { grainOf(it, 3f, x0, x1, top, bottom + 50, bottom, m, flakesOverDrops).drop })
    assertTrue((0 until 70).all { grainOf(it, 3f, x0, x1, top, top - 50, bottom, m, flakesOverDrops).drop })
    // the wind from the west pushes it to the right
    val a = grainOf(5, 0f, x0, x1, top, bottom, bottom, m, flakesOverDrops)
    val b = grainOf(5, 0.2f, x0, x1, top, bottom, bottom, m, flakesOverDrops)
    assertTrue(b.x > a.x || b.x < a.x - (x1 - x0) / 2)
    // with the line half way down, about half of them fall as rain, at any time (not a drop now and then)
    val mid = (top + bottom) / 2
    for (k in 0 until 40) {
      val rain = (0 until 70).count { grainOf(it, k * 0.23f, x0, x1, top, mid, bottom, m, flakesOverDrops).drop }
      assertTrue("$rain drops at ${k * 0.23f}", rain in 28..42)
    }
    // at t = 0 each is where the still section put it
    assertEquals(top + (53 % 89) / 89f * (bottom - top), grainOf(1, 0f, x0, x1, top, bottom, bottom, m, flakesOverDrops).y, 0.01f)
    // a dry end: nothing on its side, at any time, and the other side as before
    val topOnly = MountainSection.Falls(MountainSection.Fall.FLAKES, null)
    val footOnly = MountainSection.Falls(null, MountainSection.Fall.DROPS)
    for (k in 0 until 40) for (i in 0 until 70) {
      val g = MountainSection.grain(i, k * 0.37f, x0, x1, top, limit, bottom, m, topOnly)
      if (g != null) assertTrue("$i at ${k * 0.37f}: y ${g.y}", g.y <= limit + 0.01f && !g.drop)
      val h = MountainSection.grain(i, k * 0.37f, x0, x1, top, limit, bottom, m, footOnly)
      if (h != null) assertTrue("$i at ${k * 0.37f}: y ${h.y}", h.y >= limit - 0.01f && h.drop)
    }
    assertEquals((0 until 70).count { grainOf(it, 2f, x0, x1, top, limit, bottom, m, flakesOverDrops).y < limit }, (0 until 70).count { MountainSection.grain(it, 2f, x0, x1, top, limit, bottom, m, topOnly) != null })
  }

  @Test
  fun `the play of the 72 hours goes hour by hour from the one shown and stops after the last`() {
    LangRes.french()
    // from the hour shown, or from the first again when the last is shown
    assertEquals(0, MountainSection.playFrom(0, 71))
    assertEquals(30, MountainSection.playFrom(30, 71))
    assertEquals(0, MountainSection.playFrom(71, 71))
    assertEquals(1, MountainSection.playNext(0, 71))
    assertEquals(71, MountainSection.playNext(70, 71))
    assertNull(MountainSection.playNext(71, 71))
    // played through, the 72 hours in about 22 s
    var i: Int? = MountainSection.playFrom(0, 71)
    var steps = 0
    while (true) {
      i = MountainSection.playNext(i!!, 71) ?: break
      steps++
    }
    assertEquals(71, steps)
    assertEquals(21.3, steps * MountainSection.PLAY_STEP_MS / 1000.0, 0.01)
    // The button says the hours a play reads from the hour shown: all of them from now (72 at most, 69 when the answers end
    // sooner, from « Lun 14 h » to « Jeu 10 h »), those left from an hour further on, all again from the last.
    assertEquals(69, MountainSection.playHours(0, 69))
    assertEquals(12, MountainSection.playHours(57, 69))
    assertEquals(2, MountainSection.playHours(67, 69))
    assertEquals(69, MountainSection.playHours(68, 69))
    assertEquals("▶ 72\u00A0h", MountainSection.playLabel(false, MountainSection.playHours(0, 72)))
    assertEquals("▶ 69\u00A0h", MountainSection.playLabel(false, 69))
    assertEquals("▶ 12\u00A0h", MountainSection.playLabel(false, MountainSection.playHours(57, 69)))
    assertEquals("❚❚ Pause", MountainSection.playLabel(true, 12))
    assertEquals("Lire les 69 heures", MountainSection.playWords(false, 69, 69))
    assertEquals("Lire les 12 heures restantes", MountainSection.playWords(false, 12, 69))
    assertEquals("Arrêter la lecture des heures", MountainSection.playWords(true, 12, 69))
    LangRes.english()
    assertEquals("Play the 69 hours", MountainSection.playWords(false, 69, 69))
    assertEquals("Play the 12 hours left", MountainSection.playWords(false, 12, 69))
    assertEquals("Stop playing the hours", MountainSection.playWords(true, 12, 69))
    assertEquals("▶ 72\u00A0h", MountainSection.playLabel(false, 72))
    LangRes.french()
  }

  @Test
  fun `a play shows the next hour each 300 ms up to the last, and stops at once where the section cannot move`() = runTest {
    var shown = 68
    val seen = mutableListOf<Pair<Int, Long>>()
    MountainSection.play(true, { shown }, 71) { shown = it; seen += it to currentTime }
    assertEquals(listOf(69 to 300L, 70 to 600L, 71 to 900L), seen)
    // A finger on another hour: the play goes on from there.
    seen.clear()
    shown = 10
    val from = currentTime
    MountainSection.play(true, { shown }, 12) { shown = it; seen += it to currentTime - from }
    assertEquals(listOf(11 to 300L, 12 to 600L), seen)
    // Out of sight, in the background, the animations off or the battery saver on: no hour shown, and no wait.
    seen.clear()
    val before = currentTime
    MountainSection.play(false, { 0 }, 71) { seen += it to currentTime }
    assertTrue(seen.isEmpty())
    assertEquals(before, currentTime)
  }

  @Test
  fun `the streaks cross the way the wind blows and come back on the other side`() {
    val west = MountainSection.motion(hour(windKmh = 30.0, windDeg = 270.0))
    val s0 = MountainSection.streak(2, 0f, 34f, 300f, 24f, 120f, west)
    val s1 = MountainSection.streak(2, 0.1f, 34f, 300f, 24f, 120f, west)
    assertTrue(s1.head > s0.head)
    assertTrue(s0.head > s0.tail)
    assertEquals(s0.y, s1.y)
    assertTrue(s0.y in 24f..120f)
    val east = MountainSection.motion(hour(windKmh = 30.0, windDeg = 90.0))
    val e0 = MountainSection.streak(2, 0f, 34f, 300f, 24f, 120f, east)
    val e1 = MountainSection.streak(2, 0.1f, 34f, 300f, 24f, 120f, east)
    assertTrue(e1.head < e0.head)
    assertTrue(e0.head < e0.tail)
    (0..200).forEach { k ->
      val s = MountainSection.streak(1, k * 0.5f, 34f, 300f, 24f, 120f, west)
      assertTrue(s.head >= 34f - 34f && s.head <= 300f + 34f)
    }
    // the clouds too, a cloud's width past each side
    (0..200).forEach { k -> assertTrue(MountainSection.cloudX(1, k * 0.9f, 34f, 300f, west) in -16f..350f) }
    assertEquals(MountainSection.cloudX(1, 0f, 34f, 300f, MountainSection.motion(hour(windDeg = null))), MountainSection.cloudX(1, 9f, 34f, 300f, MountainSection.motion(hour(windDeg = null))))
  }

  @Test
  fun `wrap brings a value back into its span`() {
    assertEquals(5f, MountainSection.wrap(15f, 0f, 10f), 1e-5f)
    assertEquals(5f, MountainSection.wrap(-5f, 0f, 10f), 1e-5f)
    assertEquals(12f, MountainSection.wrap(32f, 10f, 10f), 1e-5f)
  }
}

package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.PointNow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetLayoutTest {
  private val midnight = 1_795_737_600L // 2026-11-27 00:00 UTC
  private val now = midnight + 14 * 3600

  private fun richPoint(hourCount: Int = 72, dayCount: Int = 14): PointNow {
    val days =
      (0 until dayCount).map { d ->
        val dayNum = 27 + d
        val iso =
          if (dayNum <= 30) "2026-11-%02d".format(dayNum)
          else "2026-12-%02d".format(dayNum - 30)
        Day(
          date = iso,
          code = if (d % 3 == 0) 61 else 2,
          tminC = 6.0 + (d % 4),
          tmaxC = 13.0 + (d % 5),
          rainMm = if (d % 3 == 0) 4.2 else 0.0,
          windMaxKmh = 22.0 + d,
        )
      }
    val hours =
      (0 until hourCount).map { h ->
        HourWeather(
          timeUtc = now + h * 3600L,
          tempC = 12.0 + (h % 6) * 0.5,
          rainMm = if (h % 5 == 0) 0.8 else 0.0,
          windKmh = 16.0,
          gustKmh = if (h == 3) 44.0 else 24.0,
          windDeg = 250.0,
          weatherCode = if (h % 5 == 0) 61 else 2,
          isDay = (h % 24) in 0..8,
          cloudLowPct = 40.0,
          cloudMidPct = 20.0,
          cloudHighPct = 10.0,
          shortwaveWm2 = if ((h % 24) in 0..8) 280.0 else 0.0,
        )
      }
    return PointNow(
      serverUtc = now,
      utcOffsetS = 3600,
      provider = "Météo-France",
      alertLevel = null,
      tempC = 13.4,
      feelsLikeC = 11.2,
      windKmh = 18.0,
      gustKmh = 42.0,
      windDeg = 250.0,
      rain1hMm = 0.0,
      weatherCode = 2,
      days = days,
      hours = hours,
      humidityPct = 78.0,
      pressureHpa = 1016.0,
      uvIndex = 3.0,
      aqiEu = 22.0,
      lat = 47.58,
      lon = -3.08,
    )
  }

  @Test
  fun `tier classifies heights across 1, 2, 3 and 4+ grid rows`() {
    assertEquals(WidgetLayout.HeightTier.OneRow, WidgetLayout.tier(64f))
    assertEquals(WidgetLayout.HeightTier.OneRow, WidgetLayout.tier(104.9f))
    assertEquals(WidgetLayout.HeightTier.TwoRows, WidgetLayout.tier(105f))
    assertEquals(WidgetLayout.HeightTier.TwoRows, WidgetLayout.tier(184.9f))
    assertEquals(WidgetLayout.HeightTier.ThreeRows, WidgetLayout.tier(185f))
    assertEquals(WidgetLayout.HeightTier.ThreeRows, WidgetLayout.tier(274.9f))
    assertEquals(WidgetLayout.HeightTier.FourPlusRows, WidgetLayout.tier(275f))
    assertEquals(WidgetLayout.HeightTier.FourPlusRows, WidgetLayout.tier(420f))
  }

  @Test
  fun `column counts scale smoothly with widget width`() {
    assertEquals(3, WidgetLayout.designHourColumns(210f))
    assertEquals(4, WidgetLayout.designHourColumns(270f))
    assertEquals(5, WidgetLayout.designHourColumns(360f))

    assertEquals(5, WidgetLayout.stripHourColumns(195f))
    assertEquals(6, WidgetLayout.stripHourColumns(230f))
    assertEquals(8, WidgetLayout.stripHourColumns(280f))

    assertEquals(4, WidgetLayout.stripDayColumns(185f))
    assertEquals(5, WidgetLayout.stripDayColumns(220f))
    assertEquals(7, WidgetLayout.stripDayColumns(270f))
  }

  @Test
  fun `hourRows and allDays expose full scrollable horizon`() {
    val point = richPoint(hourCount = 72, dayCount = 14)
    val rows = WidgetLayout.hourRows(point, now, perRow = 4, maxHours = 48)
    assertEquals(12, rows.size)
    assertEquals(48, rows.sumOf { it.size })

    val days = WidgetLayout.allDays(point, now, maxDays = 14)
    assertEquals(14, days.size)
  }

  @Test
  fun `hourStripChunks and dayStripChunks cover full 72h and 14d forecast`() {
    val point = richPoint(hourCount = 72, dayCount = 14)

    val hourChunksNarrow = WidgetLayout.hourStripChunks(point, now, widthDp = 280f, maxChunks = 4)
    assertEquals(3, hourChunksNarrow.size)
    assertTrue(hourChunksNarrow.all { it.slots.size in 2..8 })
    val titleFr = WidgetLayout.hourChunkTitle(hourChunksNarrow.first(), point.utcOffsetS, french = true)
    val titleEn = WidgetLayout.hourChunkTitle(hourChunksNarrow.first(), point.utcOffsetS, french = false)
    assertTrue(titleFr.contains("→"))
    assertTrue(titleFr.contains("par "))
    assertTrue(titleEn.contains("step"))

    val dayChunksNarrow = WidgetLayout.dayStripChunks(point, now, widthDp = 220f, maxChunks = 3)
    assertEquals(3, dayChunksNarrow.size)
    assertEquals(14, dayChunksNarrow.sumOf { it.size })

    val dayChunksWide = WidgetLayout.dayStripChunks(point, now, widthDp = 270f, maxChunks = 3)
    assertEquals(2, dayChunksWide.size)
    assertEquals(14, dayChunksWide.sumOf { it.size })
    assertTrue(WidgetLayout.dayChunkTitle(dayChunksWide.first()).contains("→"))
  }

  @Test
  fun `factsSummary and extraFactsSummary format progressive 3-row and 4-row lines`() {
    val point = richPoint()
    val factsFr = WidgetLayout.factsSummary(point, now, french = true)
    val factsEn = WidgetLayout.factsSummary(point, now, french = false)
    assertNotNull(factsFr)
    assertNotNull(factsEn)
    assertTrue(factsFr!!.contains("Ressenti"))
    assertTrue(factsFr.contains("78 %"))
    assertTrue(factsFr.contains("Raf."))
    assertTrue(factsEn!!.contains("Feels"))
    assertTrue(factsEn.contains("Gusts"))

    val extraFr = WidgetLayout.extraFactsSummary(point, now, french = true)
    assertNotNull(extraFr)
    assertTrue(extraFr!!.contains("Air "))
    assertTrue(extraFr.contains("UV 3"))
    assertTrue(extraFr.contains("↑") || extraFr.contains("↓"))

    val bare =
      point.copy(
        feelsLikeC = null,
        humidityPct = null,
        gustKmh = null,
        pressureHpa = null,
        aqiEu = null,
        uvIndex = null,
        lat = null,
        lon = null,
      )
    assertNull(WidgetLayout.factsSummary(bare, now, french = true))
    assertNull(WidgetLayout.extraFactsSummary(bare, now, french = true))
  }

  /** A card of [room] with now, its facts under it, the rain tile and a strip of 226 dp with its words. */
  private fun fold(room: Float, season: Float = 0f) = WidgetLayout.fold(room, now = 94f, facts = 39f, rain = 64f, season = season, strip = 226f)

  @Test
  fun `a card too low for the strip shows a row of the forecast, now's facts leave it their room`() {
    // Four cells by three on a phone 392 dp wide: the title of the strip alone was in sight.
    assertEquals(WidgetLayout.Fold(facts = false, season = true, rowDp = 73f), fold(239f))
    assertEquals(WidgetLayout.Fold(facts = true, season = true, rowDp = 95f), fold(300f))
    assertEquals(WidgetLayout.Fold(facts = true, season = true, rowDp = 110f), fold(400f))
    // The season goes too when the row needs its room.
    assertEquals(WidgetLayout.Fold(facts = false, season = false, rowDp = 73f), fold(239f, season = 41f))
    // Facts beside now take no room: they stay.
    assertEquals(WidgetLayout.Fold(facts = true, season = false, rowDp = 73f), WidgetLayout.fold(239f, 94f, 0f, 64f, 41f, 226f))
  }

  @Test
  fun `without a strip the row stands alone, without any forecast nothing leaves its room`() {
    assertEquals(WidgetLayout.Fold(facts = true, season = true, rowDp = 95f), WidgetLayout.fold(300f, 94f, 39f, 64f, 0f, strip = null))
    assertEquals(WidgetLayout.Fold(facts = true, season = true, rowDp = null), WidgetLayout.fold(300f, 94f, 39f, 64f, 41f, strip = null, row = false))
  }

  @Test
  fun `a day of the row is wide enough for its rain`() {
    for (w in 180..420) assertTrue("$w", w.toFloat() / WidgetLayout.rowColumns(w.toFloat(), days = true) >= 46f)
    assertEquals(8, WidgetLayout.rowColumns(364f, days = false))
  }

  @Test
  fun `the strip that fits needs no row, and a card with room for neither keeps now and the rain`() {
    assertEquals(WidgetLayout.Fold(facts = true, season = true, rowDp = null, strip = true), fold(423f))
    assertTrue(fold(423f).forecast)
    assertTrue(fold(239f).forecast)
    assertFalse(fold(181f).forecast)
    assertEquals(WidgetLayout.Fold(facts = false, season = true, rowDp = null), fold(181f))
    assertEquals(WidgetLayout.Fold(facts = true, season = true, rowDp = null), WidgetLayout.fold(200f, 94f, 0f, 64f, 0f, 226f))
  }

  @Test
  fun `a title is not left alone at the foot, it starts under the fold with its hours`() {
    // The clock as it is first placed (203 dp high on 27/12/2026): 23 dp left, the title and nothing under it.
    assertEquals(23f, WidgetLayout.underFold(23f), 0f)
    // Its title and the top of the hours in sight: they say that there is more under them.
    assertEquals(0f, WidgetLayout.underFold(50f), 0f)
    // Less of them than that is a cut line: it goes under with its title.
    assertEquals(49f, WidgetLayout.underFold(49f), 0f)
    assertEquals(0f, WidgetLayout.underFold(120f), 0f)
    // Nothing left: the title is out of sight already.
    assertEquals(0f, WidgetLayout.underFold(0f), 0f)
    assertEquals(0f, WidgetLayout.underFold(-12f), 0f)
    // The header of the clock: its temperature and the line of the place, 55 dp, more with larger letters.
    assertEquals(54.5f, WidgetLayout.linesDp({ it }, 30f, 11f), 0.1f)
    assertEquals(70.9f, WidgetLayout.linesDp({ it * 1.3f }, 30f, 11f), 0.1f)
  }
}

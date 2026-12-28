package fr.auxfilsdesidees.vigie.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteWindowTest {
  private val baseDep = 1_800_000_000L // exact multiple of 3600

  private fun sample(idx: Int, offsetS: Int, cell005: String = "48.85,2.35", cell001: String = "48.85,2.35") =
    RouteSample(idx, 48.85, 2.35, null, idx * 1000.0, offsetS, cell005, cell001)

  @Test
  fun `exact interval lookups match SPEC boundaries for 5m, 15m and 60m`() {
    val rain5m = RouteRainSeries("ok", startUtc = baseDep, intervalMinutes = 5, rate5mMmH = listOf(1.2, 3.4))
    assertEquals(1.2, RouteWindow.lookupRain5m(rain5m, baseDep)!!, 1e-6)
    assertEquals(1.2, RouteWindow.lookupRain5m(rain5m, baseDep + 299)!!, 1e-6)
    assertEquals(3.4, RouteWindow.lookupRain5m(rain5m, baseDep + 300)!!, 1e-6)
    assertNull(RouteWindow.lookupRain5m(rain5m, baseDep - 1))
    assertNull(RouteWindow.lookupRain5m(rain5m, baseDep + 600))

    val gh15m =
      RouteGustHailSeries(
        status = "ok",
        stepEndUtc = listOf(baseDep + 900, baseDep + 1800),
        gustKmh = listOf(45.0, 62.0),
        hailKgM2 = listOf(0.0, 0.4),
        rainMm = listOf(0.5, 1.5),
      )
    // (end - 900, end] -> baseDep is NOT in step 0 (which covers (baseDep, baseDep+900])
    assertNull(RouteWindow.lookupGustHail15m(gh15m, baseDep))
    assertEquals(45.0, RouteWindow.lookupGustHail15m(gh15m, baseDep + 1)!!.gustKmh!!, 1e-6)
    assertEquals(45.0, RouteWindow.lookupGustHail15m(gh15m, baseDep + 900)!!.gustKmh!!, 1e-6)
    assertEquals(62.0, RouteWindow.lookupGustHail15m(gh15m, baseDep + 901)!!.gustKmh!!, 1e-6)
    assertEquals(1.5, RouteWindow.lookupGustHail15m(gh15m, baseDep + 1800)!!.rainMm!!, 1e-6)

    val hours = listOf(RouteHourlyPoint(baseDep, 12.0, 2.0, null, 40.0))
    assertEquals(2.0, RouteWindow.lookupHourly(hours, baseDep)!!.precipMm!!, 1e-6)
    assertEquals(2.0, RouteWindow.lookupHourly(hours, baseDep + 3599)!!.precipMm!!, 1e-6)
    assertNull(RouteWindow.lookupHourly(hours, baseDep + 3600))
  }

  @Test
  fun `anti-bias rule aligns rain on common 60m when later slot leaves PIAF while keeping gusts on AROME-PI 15m`() {
    // Sample at offset +50 min: delta=0..+10m are in PIAF (0..60m), delta=+15..+30m exit PIAF -> Rain must use 60m for ALL deltas!
    // Meanwhile AROME-PI covers 0..+6h so gusts stay on 15m for ALL deltas!
    val s0 = sample(0, offsetS = 50 * 60)
    // PIAF has intense 8.0 mm/h at +50m; hourly has flat 0.5 mm/h across the whole hour -> without anti-bias, +15m would look artificially drier!
    val rain5m = RouteRainSeries("ok", baseDep, 5, List(12) { 8.0 })
    val gh15m =
      RouteGustHailSeries(
        "ok",
        stepEndUtc = (1..24).map { baseDep + it * 900L },
        gustKmh = List(24) { 25.0 },
        hailKgM2 = List(24) { 0.0 },
        rainMm = List(24) { null }, // no 15m rain_mm -> falls back to 60m hourly
      )
    val hourly =
      listOf(
        RouteHourlyPoint(baseDep, 14.0, 0.5, null, 25.0),
        RouteHourlyPoint(baseDep + 3600, 14.0, 0.5, null, 25.0),
      )

    val res =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.BIKE,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = mapOf(s0.cell001 to rain5m),
        gustHailSoonByCell = mapOf(s0.cell005 to gh15m),
        hourlyByCell = mapOf(s0.cell005 to hourly),
      )

    assertEquals(CriterionResolution.MIN_60, res.rainResolution)
    assertEquals(CriterionResolution.MIN_15, res.gustResolution)
    // Because all slots align on 60m hourly rain (0.5 mm/h everywhere), delta=0 has identical score and wins by hysteresis!
    assertEquals(0, res.bestDeltaMin)
  }

  @Test
  fun `incomplete slots never beat complete slots and allIncomplete yields null bestDelta`() {
    val s0 = sample(0, offsetS = 0)
    // Hourly missing for first hour (baseDep..baseDep+3600), present for second hour (baseDep+3600..+7200).
    // Wait: make departure 45 min into hour 0, so delta=0..10m are in missing hour 0, delta=+15..+30m are in complete hour 1.
    val dep = baseDep + 45 * 60
    val hourly = listOf(RouteHourlyPoint(baseDep + 3600, 15.0, 1.0, null, 30.0))

    val partialWin =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.BIKE,
        baseDepartureUtc = dep,
        nowUtc = dep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = emptyMap(),
        gustHailSoonByCell = emptyMap(),
        hourlyByCell = mapOf(s0.cell005 to hourly),
      )
    assertFalse(partialWin.allIncomplete)
    assertTrue(partialWin.slots.first { it.deltaMin == 0 }.incomplete)
    assertFalse(partialWin.slots.first { it.deltaMin == 15 }.incomplete)
    assertEquals(15, partialWin.bestDeltaMin)

    val allMissing =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.CAR,
        baseDepartureUtc = dep,
        nowUtc = dep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = emptyMap(),
        gustHailSoonByCell = emptyMap(),
        hourlyByCell = emptyMap(),
      )
    assertTrue(allMissing.allIncomplete)
    assertNull(allMissing.bestDeltaMin)
  }

  @Test
  fun `hysteresis requires 15 pct improvement over delta=0 and precipProbPct null uses full weight`() {
    val s0 = sample(0, offsetS = 0)
    val rainRates = List(12) { idx ->
      when (idx) {
        0 -> 4.0 // +0m: 4.0 mm/h
        1 -> 3.8 // +5m: tiny improvement (< 15%)
        6 -> 0.0 // +30m: dry (>= 15% improvement)
        else -> 3.8
      }
    }
    val rain5m = RouteRainSeries("ok", baseDep, 5, rainRates)
    val gh15m = RouteGustHailSeries("ok", listOf(baseDep, baseDep + 900, baseDep + 1800, baseDep + 2700), listOf(20.0, 20.0, 20.0, 20.0), listOf(0.0, 0.0, 0.0, 0.0), listOf(null, null, null, null))

    // Without +30m dry slot (all ~4.0 -> 3.8), delta=0 stays due to < 15% gain
    val smallGain =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.BIKE,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = mapOf(s0.cell001 to rain5m.copy(rate5mMmH = List(12) { if (it == 0) 4.0 else 3.8 })),
        gustHailSoonByCell = mapOf(s0.cell005 to gh15m),
        hourlyByCell = emptyMap(),
      )
    assertEquals(0, smallGain.bestDeltaMin)

    // With dry slot at +30m, +30m wins cleanly
    val bigGain =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.BIKE,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = mapOf(s0.cell001 to rain5m),
        gustHailSoonByCell = mapOf(s0.cell005 to gh15m),
        hourlyByCell = emptyMap(),
      )
    assertEquals(30, bigGain.bestDeltaMin)

    // The rain of the hour is Météo-France's PIAF, or the radar carried forward in the French Antilles.
    fun rainSource(source: String?) =
      RouteWindow.evaluate(
          samples = listOf(s0),
          profile = RouteProfile.BIKE,
          baseDepartureUtc = baseDep,
          nowUtc = baseDep,
          mode = RouteWindowMode.SOON,
          rainSoonByCell = mapOf(s0.cell001 to rain5m.copy(source = source)),
          gustHailSoonByCell = mapOf(s0.cell005 to gh15m),
          hourlyByCell = emptyMap(),
        )
        .slots
        .first()
        .sampleWeathers
        .single()
        .rainSource
    assertEquals("antilles_radar", rainSource("meteofrance_radar_nowcast"))
    assertEquals("piaf", rainSource("meteofrance_piaf"))
    assertEquals("piaf", rainSource(null))

    // France precipProbPct == null vs outside FR < 30% low rain moderation
    val francePenalty = RouteWindow.samplePenalty(RouteProfile.BIKE, 0.25, null, 15.0, null, emptyList())
    val outsidePenalty = RouteWindow.samplePenalty(RouteProfile.BIKE, 0.25, 20.0, 15.0, null, emptyList())
    assertEquals(francePenalty * 0.6, outsidePenalty, 1e-6)
  }

  @Test
  fun `AROUND mode filters past candidate slots below nowUtc`() {
    val s0 = sample(0, offsetS = 0)
    val hourly = listOf(RouteHourlyPoint(baseDep, 10.0, 0.0, null, 15.0))
    val res =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.CAR,
        baseDepartureUtc = baseDep + 600, // +10 min from now
        nowUtc = baseDep + 300, // +5 min from now -> delta=-15 and -10 are in the past!
        mode = RouteWindowMode.AROUND,
        rainSoonByCell = emptyMap(),
        gustHailSoonByCell = emptyMap(),
        hourlyByCell = mapOf(s0.cell005 to hourly),
      )
    assertEquals(listOf(-5, 0, 5, 10, 15), res.slots.map { it.deltaMin })
  }

  @Test
  fun `drizzle under 0_2 mm_h has zero bike penalty and warning penalty is max per slot`() {
    assertEquals(0.0, RouteWindow.samplePenalty(RouteProfile.BIKE, 0.15, null, 20.0, null, emptyList()), 1e-6)
    assertEquals(0.0, RouteWindow.samplePenalty(RouteProfile.FOOT, 0.19, null, 20.0, null, emptyList()), 1e-6)

    // Two samples spanning the same YELLOW warning -> warning penalty 5.0 applied ONCE per slot, not 2x.
    val s0 = sample(0, offsetS = 0)
    val s1 = sample(1, offsetS = 300)
    val gh =
      RouteGustHailSeries(
        "ok",
        stepEndUtc = listOf(baseDep + 900, baseDep + 1800, baseDep + 2700),
        gustKmh = listOf(20.0, 20.0, 20.0),
        hailKgM2 = listOf(0.0, 0.0, 0.0),
        rainMm = listOf(0.0, 0.0, 0.0),
      )
    val warn = RouteWarning("w1", "YELLOW", "wind", "Vent", null, "MF", baseDep - 600, baseDep + 3600, null, null, null)
    val res =
      RouteWindow.evaluate(
        samples = listOf(s0, s1),
        profile = RouteProfile.CAR,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = emptyMap(),
        gustHailSoonByCell = mapOf(s0.cell005 to gh),
        hourlyByCell = emptyMap(),
        warnings = listOf(warn),
      )
    assertEquals(5.0, res.slots.first { it.deltaMin == 0 }.score, 1e-6)
  }

  @Test
  fun `a trace of hail is ignored, hail from the small hail threshold is avoided`() {
    val s0 = sample(0, offsetS = 0)
    val hourly = List(3) { RouteHourlyPoint(baseDep + it * 3600L, 12.0, 0.0, null, 20.0) }
    // The hail is in the first 15 minutes only: a departure from +5 min on is clear of it (the numbers of routeWindow.test.ts).
    fun evaluate(hail: Double, small: Double = RouteMath.HAIL_SMALL_KG_M2) =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.CAR,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = emptyMap(),
        gustHailSoonByCell =
          mapOf(
            s0.cell005 to
              RouteGustHailSeries("ok", List(4) { baseDep + it * 900L }, List(4) { 20.0 }, listOf(hail, 0.0, 0.0, 0.0), List(4) { 0.0 })
          ),
        hourlyByCell = mapOf(s0.cell005 to hourly),
        hailSmallKgM2 = small,
      )

    val trace = evaluate(7.9)
    assertFalse(trace.slots[0].hasHail)
    assertEquals(RouteRiskLevel.CALM, trace.slots[0].worstRisk)
    assertEquals(0.0, trace.slots[0].score, 1e-6)
    assertEquals(0, trace.bestDeltaMin)

    val small = evaluate(8.0)
    assertTrue(small.slots[0].hasHail)
    assertEquals(RouteRiskLevel.HIGH, small.slots[0].worstRisk)
    assertEquals(140.0, small.slots[0].score, 1e-6)
    assertEquals(5, small.bestDeltaMin)

    // The threshold the site gives comes first.
    val higher = evaluate(8.0, small = 10.0)
    assertFalse(higher.slots[0].hasHail)
    assertEquals(RouteRiskLevel.CALM, higher.slots[0].worstRisk)
  }

  @Test
  fun `a hail that could not be read is never calm, and calm where the model does not cover it`() {
    val s0 = sample(0, offsetS = 0)
    fun evaluate(series: RouteGustHailSeries?, rain: Double = 0.0) =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.CAR,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = emptyMap(),
        gustHailSoonByCell = if (series == null) emptyMap() else mapOf(s0.cell005 to series),
        hourlyByCell = mapOf(s0.cell005 to List(3) { RouteHourlyPoint(baseDep + it * 3600L, 12.0, rain, null, 20.0) }),
      )
    val none = RouteGustHailSeries("unknown", emptyList(), emptyList(), emptyList(), emptyList())

    val unread = evaluate(none)
    assertTrue(unread.slots.all { it.incomplete && it.worstRisk == RouteRiskLevel.UNKNOWN })
    assertTrue(unread.allIncomplete)
    assertNull(unread.bestDeltaMin)
    // What is known stays told.
    assertEquals(RouteRiskLevel.HIGH, evaluate(none, rain = 5.0).slots[0].worstRisk)
    // Marked by the site: a run too old is no all-clear, and past the 6 hours of the model nothing is missing.
    val old = RouteGustHailSeries("ok", List(4) { baseDep + it * 900L }, List(4) { 20.0 }, List(4) { 0.0 }, List(4) { 0.0 }, baseDep + 3600)
    assertTrue(evaluate(old).slots.all { it.worstRisk == RouteRiskLevel.UNKNOWN })
    assertTrue(evaluate(old.copy(hailUnreadUntilUtc = baseDep - 1)).slots.all { it.worstRisk == RouteRiskLevel.CALM })
    for (notCovered in listOf(none.copy(status = "outside"), null)) {
      assertTrue(evaluate(notCovered).slots.all { !it.incomplete && it.worstRisk == RouteRiskLevel.CALM })
    }
  }

  @Test
  fun `avoidsHazard prevents oscillation when later slot stays in same moderate tier and is not dry`() {
    val s0 = sample(0, offsetS = 0)
    // All steps have moderate bike rain (>= 0.2 and < 2.0): +0m = 1.8 mm/h, +30m = 1.0 mm/h (> 15% score drop, but same MODERATE tier, not dry).
    val rates = List(12) { idx -> if (idx == 0) 1.8 else 1.0 }
    val rain5m = RouteRainSeries("ok", baseDep, 5, rates)
    val gh =
      RouteGustHailSeries(
        "ok",
        stepEndUtc = listOf(baseDep, baseDep + 900, baseDep + 1800, baseDep + 2700),
        gustKmh = listOf(20.0, 20.0, 20.0, 20.0),
        hailKgM2 = listOf(0.0, 0.0, 0.0, 0.0),
        rainMm = listOf(null, null, null, null),
      )
    val res =
      RouteWindow.evaluate(
        samples = listOf(s0),
        profile = RouteProfile.BIKE,
        baseDepartureUtc = baseDep,
        nowUtc = baseDep,
        mode = RouteWindowMode.SOON,
        rainSoonByCell = mapOf(s0.cell001 to rain5m),
        gustHailSoonByCell = mapOf(s0.cell005 to gh),
        hourlyByCell = emptyMap(),
      )
    assertEquals(0, res.bestDeltaMin)
  }
}

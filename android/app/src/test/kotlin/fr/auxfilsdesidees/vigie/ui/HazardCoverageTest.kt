package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.VigieParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HazardCoverageTest {
  private fun point(
    alertLevel: String?,
    hazardsCoverage: String?,
    ok: Int? = null,
    total: Int? = null,
  ) =
    PointNow(
      serverUtc = 1_795_353_506L,
      utcOffsetS = 3600,
      provider = "Météo-France",
      alertLevel = alertLevel,
      tempC = 14.0,
      feelsLikeC = 12.0,
      windKmh = 20.0,
      gustKmh = 35.0,
      windDeg = 270.0,
      rain1hMm = 0.0,
      weatherCode = 1,
      days = emptyList(),
      hazardsCoverage = hazardsCoverage,
      hazardsSourcesOk = ok,
      hazardsSourcesTotal = total,
    )

  @Test
  fun `complete coverage with GREEN alert level is all clear`() {
    val report = HazardCoverage.assess(point("GREEN", "complete", ok = 9, total = 9))
    assertEquals(HazardCoverage.Status.Complete, report.status)
    assertEquals("GREEN", report.alertLevel)
    assertEquals(9, report.sourcesOk)
    assertEquals(9, report.sourcesTotal)
    assertTrue(report.isAllClear)
    assertFalse(report.hasElevatedAlert)
  }

  @Test
  fun `complete coverage with elevated alert level is not all clear`() {
    val report = HazardCoverage.assess(point("RED", "complete", ok = 9, total = 9))
    assertEquals(HazardCoverage.Status.Complete, report.status)
    assertEquals("RED", report.alertLevel)
    assertFalse(report.isAllClear)
    assertTrue(report.hasElevatedAlert)
  }

  @Test
  fun `partial coverage with GREEN alert level is never all clear`() {
    val report = HazardCoverage.assess(point("GREEN", "partial", ok = 7, total = 9))
    assertEquals(HazardCoverage.Status.Partial, report.status)
    assertEquals(7, report.sourcesOk)
    assertEquals(9, report.sourcesTotal)
    assertFalse(report.isAllClear)
    assertFalse(report.hasElevatedAlert)
  }

  @Test
  fun `unavailable coverage 0 of 9 with null alert level is never all clear`() {
    val report = HazardCoverage.assess(point(null, "unavailable", ok = 0, total = 9))
    assertEquals(HazardCoverage.Status.Unavailable, report.status)
    assertNull(report.alertLevel)
    assertEquals(0, report.sourcesOk)
    assertEquals(9, report.sourcesTotal)
    assertFalse(report.isAllClear)
    assertFalse(report.hasElevatedAlert)
  }

  @Test
  fun `unavailable coverage 0 of 9 with marine or AQI ORANGE warning keeps elevated alert`() {
    val report = HazardCoverage.assess(point("ORANGE", "unavailable", ok = 0, total = 9))
    assertEquals(HazardCoverage.Status.Unavailable, report.status)
    assertEquals("ORANGE", report.alertLevel)
    assertFalse(report.isAllClear)
    assertTrue(report.hasElevatedAlert)
  }

  @Test
  fun `buggy payload with unavailable coverage and GREEN alert level is never all clear`() {
    val report = HazardCoverage.assess(point("GREEN", "unavailable", ok = 0, total = 9))
    assertEquals(HazardCoverage.Status.Unavailable, report.status)
    assertFalse(report.isAllClear)
  }

  @Test
  fun `legacy payload without hazards_coverage parses as Unknown and never claims all clear`() {
    val json = requireNotNull(javaClass.classLoader?.getResource("point_lorient.json")) { "missing fixture" }.readText()
    val parsed = VigieParser.point(json)
    val report = HazardCoverage.assess(parsed)
    assertEquals("GREEN", report.alertLevel)
    assertEquals(HazardCoverage.Status.Unknown, report.status)
    assertNull(report.sourcesOk)
    assertNull(report.sourcesTotal)
    assertFalse(report.isAllClear)
  }

  @Test
  fun `complete coverage without counts keeps null counts without fabricating them`() {
    val report = HazardCoverage.assess(point("GREEN", "complete", ok = null, total = null))
    assertEquals(HazardCoverage.Status.Complete, report.status)
    assertNull(report.sourcesOk)
    assertNull(report.sourcesTotal)
    assertTrue(report.isAllClear)
  }

  @Test
  fun `malformed complete payload with zero total or zero ok sources degrades to Unavailable`() {
    val zeroZero = HazardCoverage.assess(point("GREEN", "complete", ok = 0, total = 0))
    assertEquals(HazardCoverage.Status.Unavailable, zeroZero.status)
    assertFalse(zeroZero.isAllClear)

    val zeroOfNine = HazardCoverage.assess(point("GREEN", "complete", ok = 0, total = 9))
    assertEquals(HazardCoverage.Status.Unavailable, zeroOfNine.status)
    assertFalse(zeroOfNine.isAllClear)
  }
}

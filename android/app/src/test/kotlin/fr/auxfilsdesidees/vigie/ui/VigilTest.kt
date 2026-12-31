package fr.auxfilsdesidees.vigie.ui

import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.VigieParser
import fr.auxfilsdesidees.vigie.data.Vigilances
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The official warnings read as the site's widget reads them. Fixtures: real answers of `/v1/vigilances` on 22/11/2026
 * at 19 h 45 (Paris, UTC+1): Ajaccio (orange wind from 17 h, yellow waves-flooding from 20 h, both until Monday 16 h),
 * Montreuil-sur-Mer (the Canche in orange, no hours), Rabat (no source).
 */
class VigilTest {
  private fun fixture(name: String): Vigilances =
    VigieParser.vigilances(requireNotNull(javaClass.classLoader?.getResource(name)) { "missing fixture $name" }.readText())

  private val now = 1795373156L // 22/11/2026 19 h 45 56 in Paris
  private val off = 3600
  private val nb = ' '

  private fun warning(level: String?, onset: Long?, end: Long?, phenomenon: String? = "wind", event: String? = null) =
    Vigilance("w-$level-$onset", "meteofrance", "Météo-France", level, phenomenon, event, null, false, null, onset, end, null, null, null, null, null, null)

  @Test
  fun `the banner says the highest level, its phenomena, until when, and how many others`() {
    val view = Vigil.view(fixture("vigilances_ajaccio.json"), now)
    assertEquals(Vigil.State.Warnings, view.state)
    assertEquals("ORANGE", view.level)
    assertEquals(listOf("Vent"), view.labels)
    assertEquals(1795446000L, view.until)
    assertEquals(1, view.more)
    assertEquals(listOf("wind", "coastal"), view.live.map { it.phenomenon })
    assertEquals("Vigilance orange", Vigil.levelTitle(view.level))
    assertEquals("jusqu'à demain 16${nb}h", Vigil.until(view.until!!, now, off))
    assertEquals("Météo-France", Vigil.issuers(view.live))
  }

  @Test
  fun `the time of the last update is said as the rest of the page, in the hour of the place`() {
    val paris = 3600
    val at = "mer. 23 déc., 16${nb}h${nb}00"
    val said = "Dernière mise à jour : $at"
    assertEquals("Licence Ouverte 2.0. $said", Vigil.updatedHere("Licence Ouverte 2.0. Last update: 2026-12-23T15:00:07Z", paris))
    assertEquals("Dernière mise à jour des débits : $at", Vigil.updatedHere("Last update of the flow: 2026-12-23T15:00:29+00:00", paris))
    // La Réunion, four hours ahead of UTC
    assertEquals("Dernière mise à jour : mer. 23 déc., 19${nb}h${nb}00", Vigil.updatedHere("Last update: 2026-12-23T15:00:07Z", 4 * 3600))
    // What is not a time is left as it is.
    assertEquals("Last update: yesterday", Vigil.updatedHere("Last update: yesterday", paris))
    assertEquals("Source: B", Vigil.updatedHere("Source: B", paris))
  }

  @Test
  fun `the issuers' credits are kept word for word, each once`() {
    val ajaccio = Vigil.view(fixture("vigilances_ajaccio.json"), now).live
    // two warnings of Météo-France carry the same credit: it is written once
    assertEquals(1, Vigil.fullCredits(ajaccio, null, off).size)
    assertTrue(Vigil.fullCredits(ajaccio, null, off).single().startsWith("Source: Météo-France"))
    // a credit of two sources joined by « | » is cut in two; the disclaimer comes last
    val joined = warning("ORANGE", null, null).copy(attribution = "Source: A. Licence Ouverte 2.0 | Source: B")
    assertEquals(listOf("Source: A. Licence Ouverte 2.0", "Source: B", "Note"), Vigil.fullCredits(listOf(joined, joined), "Note", off))
    assertTrue(Vigil.fullCredits(emptyList(), null, off).isEmpty())
  }

  @Test
  fun `each warning says since or from when, and until when`() {
    val (wind, coast) = Vigil.view(fixture("vigilances_ajaccio.json"), now).live
    assertEquals("Depuis 17${nb}h · jusqu'à demain 16${nb}h", Vigil.period(wind, now, off))
    assertEquals("Dès 20${nb}h · jusqu'à demain 16${nb}h", Vigil.period(coast, now, off))
    assertEquals("Vagues, submersion", Vigil.label(coast))
    assertEquals("Corse-du-Sud", Vigil.where(wind))
  }

  @Test
  fun `the banner says from when while the highest level is still to come`() {
    fun said(vararg w: Vigilance) = Vigil.moment(Vigil.view(fixture("vigilances_ajaccio.json").copy(items = w.toList()), now), now, off)
    val evening = 1795377600L // 21 h
    val end = 1795446000L // tomorrow 16 h
    assertEquals("dès 21${nb}h", said(warning("YELLOW", evening, end)))
    assertEquals("dès demain 16${nb}h", said(warning("YELLOW", end, null)))
    // One of the same level is in force: the banner says until when, as before.
    assertEquals("jusqu'à demain 16${nb}h", said(warning("YELLOW", evening, end), warning("YELLOW", now - 3600, now + 3600, "rain")))
    assertEquals("jusqu'à demain 16${nb}h", said(warning("YELLOW", null, end)))
    // A lower level in force does not make the orange one start.
    assertEquals("dès 21${nb}h", said(warning("ORANGE", evening, end), warning("YELLOW", now - 3600, end)))
    assertNull(said(warning("YELLOW", null, null)))
  }

  @Test
  fun `a lower level in force is counted while the highest is still to come, even for the same phenomenon`() {
    fun more(vararg w: Vigilance) = Vigil.view(fixture("vigilances_ajaccio.json").copy(items = w.toList()), now).more
    val yellowNow = warning("YELLOW", now - 3600, now + 7200)
    assertEquals(1, more(warning("ORANGE", now + 7200, now + 90000), yellowNow))
    // Once the orange one is in force, or while the yellow one is to come too, the same phenomenon is said once.
    assertEquals(0, more(warning("ORANGE", now - 60, now + 90000), yellowNow))
    assertEquals(0, more(warning("ORANGE", now + 7200, now + 90000), warning("YELLOW", now + 3600, now + 7200)))
  }

  @Test
  fun `a river in flood names the river and its distance, has no hours and no place on the frise`() {
    val view = Vigil.view(fixture("vigilances_montreuil.json"), now)
    assertEquals("ORANGE", view.level)
    assertEquals(listOf("Crues : Canche, à 0,6${nb}km"), view.labels)
    assertNull(view.until)
    val w = view.live.single()
    assertEquals("En cours, sans heure de fin", Vigil.period(w, now, off))
    assertTrue(Vigil.lanes(view.live, now, now + 86_400).isEmpty())
    assertEquals(listOf(w), Vigil.untimed(view.live))
  }

  @Test
  fun `no warning, no source, unread and expired are told apart`() {
    assertEquals(Vigil.State.Unread, Vigil.view(null, now).state)
    assertEquals(Vigil.State.NoSource, Vigil.view(fixture("vigilances_rabat.json"), now).state)
    assertEquals(Vigil.State.None, Vigil.view(Vigilances(true, false, emptyList(), null), now).state)
    assertEquals(Vigil.State.Unread, Vigil.view(Vigilances(true, true, emptyList(), null), now).state)
    val ended = Vigilances(true, false, listOf(warning("ORANGE", now - 7200, now - 60)), null)
    assertEquals(Vigil.State.None, Vigil.view(ended, now).state)
  }

  @Test
  fun `warnings that no place can be given are not an all-clear`() {
    val italy = { unplaced: Int, warnings: String ->
      VigieParser.vigilances(
        """{"server_utc":$now,"countries":["IT"],"vigilances":[$warnings],
          "coverage":[{"source":"meteoalarm","country":"IT","status":"ok","fetched_age_s":0,"warnings_not_matchable":$unplaced}]}"""
      )
    }
    val hidden = italy(4, "")
    assertEquals(Vigil.State.Unread, Vigil.view(hidden, now).state)
    assertEquals(Vigil.Status.Unread, Vigil.report(hidden, now, stale = false).status)
    assertEquals(Vigil.Status.Unread, Vigil.report(hidden, now, stale = true).status)
    assertNull(Welcome.vigil(Vigil.view(hidden, now)))
    assertEquals(Vigil.State.None, Vigil.view(italy(0, ""), now).state)
    // One found at the place is told, whatever the others; once it is over, nothing says that none is left.
    val orange = """{"id":"w","source":"meteoalarm","level":"ORANGE","phenomenon":"wind","ends_utc":${now + 3600}}"""
    assertEquals("ORANGE", Vigil.view(italy(3, orange), now).level)
    assertEquals(Vigil.State.Unread, Vigil.view(italy(3, orange), now + 7200).state)
    // The hours it does not cover are not free of warnings either.
    assertEquals(Vigil.Status.Unread, Vigil.rest(Vigil.report(italy(3, orange), now, stale = false)))
    assertEquals(Vigil.Status.None, Vigil.rest(Vigil.report(italy(0, orange), now, stale = false)))
    assertEquals(Vigil.Status.StatusUnknown, Vigil.rest(Vigil.report(italy(0, orange), now, stale = true)))
  }

  @Test
  fun `warnings of a neighbour that no place can be given say nothing of the place`() {
    val menton =
      VigieParser.vigilances(
        """{"server_utc":$now,"countries":["FR","IT"],"vigilances":[],"coverage":[
          {"source":"meteofrance","country":"FR","status":"ok","fetched_age_s":0,"warnings_not_matchable":0},
          {"source":"meteoalarm","country":"IT","status":"ok","fetched_age_s":0,"warnings_not_matchable":167}]}"""
      )
    assertEquals(Vigil.State.None, Vigil.view(menton, now).state)
  }

  @Test
  fun `on a small plate the day of the week stands for the date, within the week`() {
    fun said(w: Vigilance) = Vigil.momentShort(Vigil.view(fixture("vigilances_ajaccio.json").copy(items = listOf(w)), now), now, off)
    val tuesday = 1795543200L // the 24th at 19 h
    assertEquals("jusqu'à mar. 19${nb}h", said(warning("YELLOW", null, tuesday)))
    assertEquals("dès mar. 19${nb}h", said(warning("YELLOW", tuesday, null)))
    // Tomorrow is a word shorter than its day; in a week, « dim. » would be today.
    assertEquals("jusqu'à demain 16${nb}h", said(warning("YELLOW", null, 1795446000L)))
    assertEquals("jusqu'au dim. 29 nov., 19${nb}h", said(warning("YELLOW", null, tuesday + 5 * 86_400))?.replace("29${nb}nov.", "29 nov."))
    assertNull(said(warning("YELLOW", null, null)))
  }

  @Test
  fun `the frise draws each warning over its hours, cut to the window`() {
    val live = Vigil.view(fixture("vigilances_ajaccio.json"), now).live
    val t0 = 1795370400L // 19 h
    val lanes = Vigil.lanes(live, t0, t0 + 24 * 3600)
    assertEquals(listOf(t0 to 1795446000L, 1795374000L to 1795446000L), lanes.map { it.start to it.end })
    assertEquals(listOf("wind"), Vigil.at(live, t0).map { it.phenomenon })
    assertEquals(listOf("wind", "coastal"), Vigil.at(live, 1795374000L).map { it.phenomenon })
    // the reading of Monday 3 h says until when from Monday, not from tonight
    assertEquals("jusqu'à 16${nb}h", Vigil.until(1795446000L, 1795399200L, off))
    // the next day after 16 h: nothing
    assertTrue(Vigil.lanes(live, 1795446000L, 1795446000L + 24 * 3600).isEmpty())
  }

  @Test
  fun `an hour has the warnings that start or end inside it`() {
    val h20 = 1795374000L // Sunday 20 h
    fun said(w: Vigilance, vararg hours: Long) = hours.map { Vigil.at(listOf(w), it).size }
    // From 20 h 41 to Monday 16 h 20: « maintenant, 20 h » has it, as the hour of 16 h, not that of 19 h nor of 17 h.
    val red = warning("RED", h20 + 41 * 60, h20 + 20 * 3600 + 20 * 60)
    assertEquals(listOf(0, 1, 1, 1, 0), said(red, h20 - 3600, h20, h20 + 3600, h20 + 20 * 3600, h20 + 21 * 3600))
    // On the hour, at both ends: the hour before has nothing of it, nor the one after.
    assertEquals(listOf(0, 1, 0), said(warning("RED", h20, h20 + 3600), h20 - 3600, h20, h20 + 3600))
    // Over midnight, the last hour of a day and the first of the next; and whole inside one hour.
    assertEquals(listOf(0, 1, 1, 0), said(warning("RED", h20 + 3 * 3600 + 1800, h20 + 4 * 3600 + 1200), h20 + 2 * 3600, h20 + 3 * 3600, h20 + 4 * 3600, h20 + 5 * 3600))
    assertEquals(listOf(0, 1, 0), said(warning("RED", h20 + 600, h20 + 1200), h20 - 3600, h20, h20 + 3600))
    // A start or an end alone; without any, the banner says it, no hour does.
    assertEquals(listOf(0, 1, 1), said(warning("RED", h20 + 60, null), h20 - 3600, h20, h20 + 3600))
    assertEquals(listOf(1, 1, 0), said(warning("RED", null, h20 + 60), h20 - 3600, h20, h20 + 3600))
    assertEquals(listOf(0), said(warning("RED", null, null), h20))
  }

  @Test
  fun `the hour a warning starts in says from when, the next ones until when`() {
    val h20 = 1795374000L
    val red = warning("RED", h20 + 41 * 60, h20 + 20 * 3600)
    assertEquals("dès 20${nb}h${nb}41", Vigil.hourWords(red, h20, now, off))
    // Under way since 20 h 41, at 20 h 50.
    assertEquals("jusqu'à demain 16${nb}h", Vigil.hourWords(red, h20, h20 + 50 * 60, off))
    assertEquals("jusqu'à demain 16${nb}h", Vigil.hourWords(red, h20 + 3600, now, off))
    assertEquals("dès 23${nb}h${nb}30", Vigil.hourWords(warning("RED", h20 + 3 * 3600 + 1800, null), h20 + 3 * 3600, now, off))
    assertNull(Vigil.hourWords(warning("RED", h20, null), h20 + 3600, now, off))
  }

  @Test
  fun `the label is the site's word, else the issuer's without its level`() {
    assertEquals("Canicule", Vigil.label(warning("YELLOW", null, null, phenomenon = "other", event = "Vigilance jaune canicule")))
    assertEquals("Autre", Vigil.label(warning("YELLOW", null, null, phenomenon = null)))
    assertEquals("Neige, verglas", Vigil.label(warning("YELLOW", null, null, phenomenon = "snow-ice")))
  }

  @Test
  fun `times far away carry their date, minutes only when there are some`() {
    assertEquals("jusqu'à 22${nb}h${nb}30", Vigil.until(now + 2 * 3600 + 44 * 60 + 4, now, off))
    assertEquals("jusqu'au mar. 24 nov., 6${nb}h", Vigil.until(1795496400L, now, off))
    assertEquals("Dès mar. 24 nov. 6${nb}h · sans heure de fin", Vigil.period(warning("YELLOW", 1795496400L, null), now, off))
    assertEquals(11, Words.monthOf(Words.dayKey(now, off)))
    assertEquals("Vigilance", Vigil.levelTitle(null))
  }

  @Test
  fun `effectiveNowUtc handles normal, cached, lagging, skewed, and legacy clocks`() {
    assertEquals(now + 600, Vigil.effectiveNowUtc(now + 600, now, now))
    assertEquals(now, Vigil.effectiveNowUtc(now - 30, now, now - 30))
    assertEquals(now + 600, Vigil.effectiveNowUtc(now + 600, now, null))
    assertEquals(now + 50, Vigil.effectiveNowUtc(now + 50, 0L, null))
    // Normal /v1/point HTTP cache hit (max-age=450 <= 600s tolerance): must NOT subtract 450s as clock skew.
    val cachedFetched = now + 450
    assertEquals(now + 1950, Vigil.effectiveNowUtc(now + 1950, now, cachedFetched))
    val pointOnly = PointNow(now, off, null, null, null, null, null, null, null, null, null, emptyList())
    val cachedSnap = Snapshot(Place("Test", 48.0, -3.0), pointOnly, emptyList(), spotsStale = false, vigilances = null, fetchedAtUtc = cachedFetched)
    val effAt1950 = Vigil.effectiveNowUtc(now + 1950, Vigil.referenceServerUtc(cachedSnap), cachedSnap.fetchedAtUtc)
    assertEquals(now + 1950, effAt1950)
    assertEquals(true, Vigil.isStale(cachedSnap, effAt1950, hasError = false))
    // True device skew (> 600s): 601s ahead and 2h behind/ahead still adjust elapsed time from serverUtc.
    assertEquals(now + 300, Vigil.effectiveNowUtc(now + 601 + 300, now, now + 601))
    val skewedFetched = now - 7200
    assertEquals(now + 2700, Vigil.effectiveNowUtc(skewedFetched + 2700, now, skewedFetched))
    val aheadFetched = now + 7200
    assertEquals(now + 1800, Vigil.effectiveNowUtc(aheadFetched + 1800, now, aheadFetched))
  }

  @Test
  fun `report never returns green None when stale or offline`() {
    val emptyCovered = Vigilances(covered = true, unavailable = false, items = emptyList(), disclaimer = null, serverUtc = now)
    assertEquals(Vigil.Status.None, Vigil.report(emptyCovered, now, stale = false).status)
    assertEquals(Vigil.Status.StatusUnknown, Vigil.report(emptyCovered, now, stale = true).status)

    val ended = Vigilances(true, false, listOf(warning("ORANGE", now - 7200, now - 60), warning("YELLOW", now - 7200, now - 120)), null, now)
    assertEquals(Vigil.Status.None, Vigil.report(ended, now, stale = false).status)
    val expiredReport = Vigil.report(ended, now, stale = true)
    assertEquals(Vigil.Status.ExpiredUnknown, expiredReport.status)
    assertEquals(listOf("ORANGE", "YELLOW"), expiredReport.expired.map { it.level })

    val live = Vigilances(true, false, listOf(warning("ORANGE", now - 3600, now + 3600)), null, now)
    assertEquals(Vigil.Status.Warnings, Vigil.report(live, now, stale = false).status)
    assertEquals(Vigil.Status.LastKnownWarnings, Vigil.report(live, now, stale = true).status)
    // Sources not read may leave warnings that were found: they stay, old or not.
    assertEquals(Vigil.Status.Warnings, Vigil.report(live.copy(unavailable = true), now, stale = false).status)
    assertEquals(Vigil.Status.LastKnownWarnings, Vigil.report(live.copy(unavailable = true), now, stale = true).status)
    assertEquals(Vigil.Status.ExpiredUnknown, Vigil.report(ended.copy(unavailable = true), now, stale = true).status)

    assertEquals(Vigil.Status.NoSource, Vigil.report(fixture("vigilances_rabat.json"), now, stale = true).status)
    assertEquals(Vigil.Status.Unread, Vigil.report(null, now, stale = true).status)
    assertEquals(Vigil.Status.Unread, Vigil.report(Vigilances(true, true, emptyList(), null), now, stale = true).status)

    assertEquals(emptyList<Vigilance>(), Vigil.credited(Vigil.report(emptyCovered, now, stale = true)))
    assertEquals(listOf("ORANGE", "YELLOW"), Vigil.credited(expiredReport).map { it.level })
    assertEquals(listOf("ORANGE"), Vigil.credited(Vigil.report(live, now, stale = true)).map { it.level })
    assertEquals(listOf("ORANGE"), Vigil.credited(Vigil.report(live, now, stale = false)).map { it.level })
  }

  @Test
  fun `referenceServerUtc and isStale prefer vigilances serverUtc and flag errors or old reads`() {
    val point = PointNow(now - 600, off, null, null, null, null, null, null, null, null, null, emptyList())
    val vig = Vigilances(true, false, emptyList(), null, serverUtc = now)
    val snap = Snapshot(Place("Test", 48.0, -3.0), point, emptyList(), spotsStale = false, vigilances = vig)
    assertEquals(now, Vigil.referenceServerUtc(snap))
    assertEquals(false, Vigil.isStale(snap, now + 60, hasError = false))
    assertEquals(true, Vigil.isStale(snap, now + 60, hasError = true))
    assertEquals(true, Vigil.isStale(snap, now + Words.OLD_READ_S, hasError = false))
    assertEquals(point.serverUtc, Vigil.referenceServerUtc(snap.copy(vigilances = null)))
  }

  @Test
  fun `only none in force is left to the green check, everything else is written`() {
    val read = Vigilances(covered = true, unavailable = false, items = emptyList(), disclaimer = null)
    val inWords = { v: Vigilances?, stale: Boolean -> Vigil.inWords(Vigil.report(v, now, stale).status) }
    assertEquals(false, inWords(read, false))
    // The source failed, a warning has no place, nothing was read, no source here, no network: the lack of information is said.
    assertEquals(true, inWords(read.copy(unavailable = true), false))
    assertEquals(true, inWords(read.copy(unplaced = 1), false))
    assertEquals(true, inWords(null, false))
    assertEquals(true, inWords(read.copy(covered = false), false))
    assertEquals(true, inWords(read, true))
  }

  @Test
  fun `the page counts its time from the last of its two reads, the weather or the warnings`() {
    val point = PointNow(now, off, null, null, null, null, null, null, null, null, null, emptyList())
    fun snap(phoneAhead: Long, warningsAt: Long?, warningsUtc: Long = 0L) =
      Snapshot(Place("Test", 48.0, -3.0), point, emptyList(), spotsStale = false, vigilances = Vigilances(true, false, emptyList(), null, serverUtc = warningsUtc, fetchedAtUtc = warningsAt), fetchedAtUtc = now + phoneAhead)
    for (ahead in listOf(-7200L, 0L, 7200L)) {
      // Read together, or the warnings 40 minutes after the weather, or 40 minutes before it: a minute after the last read.
      assertEquals("$ahead", now + 60, Vigil.nowUtc(snap(ahead, null, now), now + ahead + 60))
      assertEquals("$ahead", now + 2460, Vigil.nowUtc(snap(ahead, now + ahead + 2400, now + 2400), now + ahead + 2460))
      assertEquals("$ahead", now + 60, Vigil.nowUtc(snap(ahead, now + ahead - 2400, now - 2400), now + ahead + 60))
      // An answer the server did not date has the time of its own read, never that of the weather beside it.
      assertEquals("$ahead", now + ahead - 2400, Vigil.referenceServerUtc(snap(ahead, now + ahead - 2400)))
    }
    // The phone was two hours ahead when the weather was read, and is on time since: the warnings read after tell the time.
    assertEquals(now + 2460, Vigil.nowUtc(snap(7200, now + 2400, now + 2400), now + 2460))
  }

  @Test
  fun `warnings that the last read did not bring are the last known, however young`() {
    val point = PointNow(now, off, null, null, null, null, null, null, null, null, null, emptyList())
    val orange = Vigilances(true, false, listOf(warning("ORANGE", now - 3600, now + 3600)), null, serverUtc = now - 300, fetchedAtUtc = now - 300)
    val snap = Snapshot(Place("Test", 48.0, -3.0), point, emptyList(), spotsStale = false, vigilances = orange, fetchedAtUtc = now)
    assertEquals(false, Vigil.isStale(snap, now, hasError = false))
    val kept = snap.copy(vigilances = orange.copy(kept = true))
    assertEquals(true, Vigil.isStale(kept, now, hasError = false))
    assertEquals(now - 300, Vigil.readUtc(kept, now))
  }

  @Test
  fun `a warning whose source is silent is the last known, what was read beside it is of now`() {
    val river = warning("RED", null, null, "flood").copy(keptUtc = now - 7200)
    val wind = warning("ORANGE", now - 3600, now + 3600)
    fun report(vararg w: Vigilance, stale: Boolean = false) = Vigil.report(Vigilances(true, false, w.toList(), null, serverUtc = now), now, stale)
    val alone = report(river)
    assertEquals(listOf<Any?>(Vigil.Status.LastKnownWarnings, Vigil.Status.StatusUnknown, now - 7200), listOf(alone.status, Vigil.rest(alone), Vigil.toldUtc(alone, now)))
    // Stronger than what was read now, it is still what the banner says; the other one is counted.
    assertEquals(listOf<Any?>(Vigil.Status.LastKnownWarnings, "RED", 1, now - 7200), report(wind, river).let { listOf(it.status, it.view.level, it.view.more, it.view.keptUtc) })
    // Weaker, or as strong, the banner is of now, and the hours without a warning are still not all clear.
    for ((mine, old) in listOf(wind to river.copy(level = "YELLOW"), wind.copy(level = "RED") to river)) {
      val both = report(old, mine)
      assertEquals(listOf<Any?>(Vigil.Status.Warnings, mine.level, listOf("Vent"), 1, null), both.view.let { listOf(both.status, it.level, it.labels, it.more, it.keptUtc) })
      assertEquals(Vigil.Status.StatusUnknown, Vigil.rest(both))
      assertEquals(now, Vigil.toldUtc(both, now))
    }
    // An answer that is old itself is not younger than it says.
    assertEquals(now - 7200, Vigil.toldUtc(report(river, stale = true), now - 600))
    assertEquals(now - 9000, Vigil.toldUtc(report(river, stale = true), now - 9000))
  }

  @Test
  fun `the day says when the warnings it shows were last known`() {
    val river = warning("RED", null, null, "flood").copy(keptUtc = now - 7200)
    val wind = warning("ORANGE", now - 3600, now + 3600)
    assertEquals(null, Vigil.knownUtc(listOf(wind), stale = false, readUtc = now))
    assertEquals(now - 7200, Vigil.knownUtc(listOf(wind, river), stale = false, readUtc = now))
    // The whole read is not one of now.
    assertEquals(now - 600, Vigil.knownUtc(listOf(wind), stale = true, readUtc = now - 600))
    assertEquals(now - 7200, Vigil.knownUtc(listOf(river), stale = true, readUtc = now - 600))
    assertEquals(null, Vigil.knownUtc(emptyList(), stale = true, readUtc = now - 600))
  }
}

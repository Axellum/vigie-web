package fr.auxfilsdesidees.vigie.widget

import androidx.compose.ui.graphics.Color
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilance
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.board.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetFlashAndStyleTest {
  private val midnight = 1_795_737_600L // 2026-11-27 00:00 UTC
  private val now = midnight + 14 * 3600 + 10 * 60
  private val brest = Place("Brest", 48.39, -4.49)

  private fun basePoint(
    rain: RainNowcast? = RainNowcast(15, listOf(0.0, 0.0, 0.0, 0.0), List(12) { 0.0 }, now),
    gustMax: Double = 30.0,
  ): PointNow =
    PointNow(
      serverUtc = now,
      utcOffsetS = 3600,
      provider = "Météo-France",
      alertLevel = null,
      tempC = 13.0,
      feelsLikeC = 11.0,
      windKmh = 18.0,
      gustKmh = 28.0,
      windDeg = 270.0,
      rain1hMm = 0.0,
      weatherCode = 2,
      days = listOf(Day("2026-11-27", 2, 8.0, 14.0, 0.0, 10.0), Day("2026-11-28", 3, 7.0, 13.0, 0.0, 20.0)),
      hours =
        (0 until 12).map { i ->
          HourWeather(midnight + (14 + i) * 3600L, 13.0 - i * 0.2, 0.0, 18.0, if (i == 2) gustMax else 25.0, 270.0, 2, i < 3)
        },
      rainSoon = rain,
    )

  private fun sampleRoute(): Pair<SavedRoute, RouteSchedule> {
    val schedule =
      RouteSchedule(
        id = "sched-1",
        direction = RouteDirection.OUTBOUND,
        weekdays = listOf(1, 2, 3, 4, 5),
        departureLocalTime = "08:15",
        timeZone = "Europe/Paris",
        leadMinutes = 30,
        enabled = true,
      )
    val route =
      SavedRoute(
        id = "route-1",
        name = "Brest → Le Conquet",
        profile = RouteProfile.BIKE,
        waypoints = listOf(RouteWaypoint(48.39, -4.49, "Brest"), RouteWaypoint(48.36, -4.77, "Le Conquet")),
        geometry = emptyList(),
        distanceM = 24_000,
        nominalDurationS = 4_200,
        samples = emptyList(),
        schedules = listOf(schedule),
      )
    return route to schedule
  }

  // ----------------------------------------------------------------------------------------------- styles & opacity

  @Test
  fun `transparent style always resolves to 0 opacity with text shadow`() {
    val appearance = WidgetAppearance(WidgetStyle.Transparent, 75)
    assertEquals(0, appearance.effectiveOpacityPct)
    val colors = WidgetColors.resolve(appearance, systemDark = true)
    assertEquals(0f, colors.surfaceTop.alpha, 0.001f)
    assertEquals(0f, colors.surfaceBottom.alpha, 0.001f)
    assertEquals(0f, colors.border.alpha, 0.001f)
    assertTrue(colors.useShadow)
    assertFalse(colors.isLight)
  }

  @Test
  fun `all 5 styles resolve cleanly including light glass and Material You system`() {
    val darkGlass = WidgetColors.resolve(WidgetAppearance(WidgetStyle.GlassDark, 50), systemDark = true)
    assertFalse(darkGlass.isLight)
    assertFalse(darkGlass.useShadow)
    assertTrue(darkGlass.surfaceBottom.alpha in 0.49f..0.51f)

    val lightGlass = WidgetColors.resolve(WidgetAppearance(WidgetStyle.GlassLight, 60), systemDark = true)
    assertTrue(lightGlass.isLight)
    assertFalse(lightGlass.useShadow)

    val sky = WidgetColors.resolve(WidgetAppearance(WidgetStyle.Sky, 20), systemDark = true)
    assertFalse(sky.isLight)
    assertTrue(sky.useShadow)

    val dynLight =
      WidgetColors.resolve(
        WidgetAppearance(WidgetStyle.System, 55),
        systemDark = false,
        dynamicSurface = Color(0xFFF3EDF7),
        dynamicAccent = Color(0xFF6750A4),
        dynamicOnSurface = Color(0xFF1C1B1F),
      )
    assertTrue(dynLight.isLight)
    assertEquals(Color(0xFF6750A4), dynLight.accent)

    val dynDark =
      WidgetColors.resolve(
        WidgetAppearance(WidgetStyle.System, 55),
        systemDark = true,
        dynamicSurface = Color(0xFF1C1B1F),
        dynamicAccent = Color(0xFFD0BCFF),
        dynamicOnSurface = Color(0xFFE6E1E5),
      )
    assertFalse(dynDark.isLight)
    assertEquals(Color(0xFFD0BCFF), dynDark.accent)
  }

  @Test
  fun `opacity is clamped between 0 and 95`() {
    assertEquals(0, WidgetAppearance.clampOpacity(-10))
    assertEquals(95, WidgetAppearance.clampOpacity(120))
    assertEquals(WidgetAppearance.DEFAULT_OPACITY_PCT, WidgetAppearance.clampOpacity(null))
  }

  // ----------------------------------------------------------------------------------------------- shortcuts

  @Test
  fun `auto shortcuts prioritize beaches, mountain, and saved routes from local context`() {
    val auto = ShortcutConfig(enabled = true, auto = true)
    val mountainFirst = auto.resolve(limit = 3, hasNearSki = true, hasSavedRoutes = true)
    assertEquals(listOf(WidgetShortcut.Mountain, WidgetShortcut.Routes, WidgetShortcut.Beaches), mountainFirst)

    val coastFirst = auto.resolve(limit = 4, hasSpots = true, hasSavedRoutes = true)
    assertEquals(listOf(WidgetShortcut.Beaches, WidgetShortcut.Routes, WidgetShortcut.Mountain, WidgetShortcut.Map), coastFirst)

    val disabled = ShortcutConfig(enabled = false, auto = true)
    assertTrue(disabled.resolve(limit = 4, hasSpots = true).isEmpty())
  }

  @Test
  fun `custom shortcuts preserve user selection and encode-decode roundtrip`() {
    val custom = ShortcutConfig(enabled = true, auto = false, selected = listOf(WidgetShortcut.Routes, WidgetShortcut.Alerts, WidgetShortcut.Routes))
    assertEquals(listOf(WidgetShortcut.Routes, WidgetShortcut.Alerts), custom.resolve(limit = 4, hasNearSki = true))
    val encoded = WidgetShortcut.encodeList(listOf(WidgetShortcut.Mountain, WidgetShortcut.Routes, WidgetShortcut.Map))
    assertEquals(listOf(WidgetShortcut.Mountain, WidgetShortcut.Routes, WidgetShortcut.Map), WidgetShortcut.decodeList(encoded))
    assertEquals(WidgetShortcut.DEFAULT_ORDER, WidgetShortcut.decodeList(null))
  }

  // ----------------------------------------------------------------------------------------------- Flash priority

  @Test
  fun `orange or red official warning takes top priority over rain and upcoming route`() {
    val wet = RainNowcast(15, listOf(0.2, 0.5, 0.5, 0.0), listOf(0.0, 0.0, 0.5, 1.4, 2.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0), now)
    val warn = Vigilance("w", "meteofrance", "Météo-France", "ORANGE", "wind", null, "Finistère", false, null, now - 3600, now + 6 * 3600, null, null, null, null, null, null)
    val v = BoardWidget.view("Brest", Snapshot(brest, basePoint(rain = wet), emptyList(), false, vigilances = Vigilances(true, false, listOf(warn), null)), now)
    val flash = WidgetFlash.pick(v, activeRoute = sampleRoute(), french = true)
    assertEquals(WidgetFlash.Kind.WarningHigh, flash.kind)
    assertEquals(WidgetFlash.Tap.Warnings, flash.tap)
    assertEquals("orange", flash.tone)
    assertTrue(flash.title.contains("Vent orange"))
  }

  @Test
  fun `a warning still in force stays on show from an old copy, with the time it was read`() {
    val warn = Vigilance("w", "meteofrance", "Météo-France", "ORANGE", "wind", null, "Finistère", false, null, now - 3600, now + 12 * 3600, null, null, null, null, null, null)
    val copy = Snapshot(brest, basePoint(), emptyList(), false, vigilances = Vigilances(true, false, listOf(warn), null))
    val fresh = WidgetFlash.pick(BoardWidget.view("Brest", copy, now), french = true)
    assertEquals("Vent orange", fresh.title)
    // Under three hours nothing changes: until when it lasts, no age.
    val young = WidgetFlash.pick(BoardWidget.view("Brest", copy, now + 2 * 3600), french = true)
    assertEquals("Vent orange", young.title)
    assertTrue(young.detail.orEmpty().isNotEmpty())
    val later = now + 8 * 3600
    val v = BoardWidget.view("Brest", copy, later)
    val old = WidgetFlash.pick(v, french = true)
    assertEquals(WidgetFlash.Kind.WarningHigh, old.kind)
    assertEquals("Vent orange · lue il y a 8\u00A0h", old.title)
    assertEquals("lue il y a 8\u00A0h", RainFirst.notices(v, null, french = true).first().tail)
    // A copy the API itself held for ten hours is as old as it is, though the phone has just read it.
    val held = copy.copy(vigilances = Vigilances(true, true, listOf(warn), null, copyAgeS = 10 * 3600L))
    assertTrue(WidgetFlash.pick(BoardWidget.view("Brest", held, now), french = true).title.endsWith("lue il y a 10\u00A0h"))
    assertEquals(Vigil.Status.LastKnownWarnings, Vigil.report(held.vigilances, now, Vigil.isStale(held, now, false)).status)
    // The two ages add up: 2 h at the API, then 2 h on the phone.
    val none = copy.copy(vigilances = Vigilances(true, false, emptyList(), null, copyAgeS = 2 * 3600L))
    assertEquals(Vigil.State.None, BoardWidget.view("Brest", none, now).warnings.state)
    assertEquals(Vigil.State.Unread, BoardWidget.view("Brest", none, now + 2 * 3600).warnings.state)
    // Over, it goes, and the old copy tells no absence.
    val over = BoardWidget.view("Brest", copy, now + 13 * 3600)
    assertEquals(Vigil.State.Unread, over.warnings.state)
  }

  @Test
  fun `rain within the hour beats upcoming route and displays rain bars`() {
    val wet = RainNowcast(15, listOf(0.0, 0.4, 0.6, 0.0), listOf(0.0, 0.0, 0.0, 0.6, 1.5, 2.2, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0), now)
    val v = BoardWidget.view("Brest", Snapshot(brest, basePoint(rain = wet), emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), now)
    val flash = WidgetFlash.pick(v, activeRoute = sampleRoute(), french = true)
    assertEquals(WidgetFlash.Kind.RainSoon, flash.kind)
    assertEquals(WidgetFlash.Tap.RainDetails, flash.tap)
    assertTrue(flash.showRainBars)
  }

  @Test
  fun `a yellow warning is said beside the rain and beside the route, never left out`() {
    val wet = RainNowcast(15, listOf(0.0, 0.4, 0.6, 0.0), listOf(0.0, 0.0, 0.0, 0.6, 1.5, 2.2, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0), now)
    val warn = Vigilance("w", "meteofrance", "Météo-France", "YELLOW", "wind", null, "Finistère", false, null, now - 3600, now + 6 * 3600, null, null, null, null, null, null)
    fun view(rain: RainNowcast?, vararg w: Vigilance) =
      BoardWidget.view("Brest", Snapshot(brest, if (rain == null) basePoint() else basePoint(rain = rain), emptyList(), false, vigilances = Vigilances(true, false, w.toList(), null)), now)

    val wetWarned = view(wet, warn)
    val rainy = WidgetFlash.pick(wetWarned, activeRoute = sampleRoute(), french = true)
    assertEquals(WidgetFlash.Kind.RainSoon, rainy.kind)
    assertEquals("Vent jaune", WidgetFlash.warningBeside(rainy, wetWarned))

    val dryWarned = view(null, warn)
    val route = WidgetFlash.pick(dryWarned, activeRoute = sampleRoute(), french = true)
    assertEquals(WidgetFlash.Kind.RouteSoon, route.kind)
    assertEquals("Vent jaune", WidgetFlash.warningBeside(route, dryWarned))

    // Alone, the warning is the title: not said twice.
    val alone = WidgetFlash.pick(dryWarned, activeRoute = null, french = true)
    assertEquals(WidgetFlash.Kind.WarningLow, alone.kind)
    assertEquals("Vent jaune", alone.title)
    assertNull(WidgetFlash.warningBeside(alone, dryWarned))

    // No warning in force: nothing beside the rain.
    val calm = view(wet)
    assertNull(WidgetFlash.warningBeside(WidgetFlash.pick(calm, activeRoute = null, french = true), calm))
  }

  @Test
  fun `upcoming route surfaces when sky is dry and no high warning`() {
    val v = BoardWidget.view("Brest", Snapshot(brest, basePoint(), emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), now)
    val flash = WidgetFlash.pick(v, activeRoute = sampleRoute(), french = true)
    assertEquals(WidgetFlash.Kind.RouteSoon, flash.kind)
    assertEquals(WidgetFlash.Tap.Route, flash.tap)
    assertEquals("route-1", flash.routeId)
    assertEquals(RouteDirection.OUTBOUND, flash.routeDirection)
    assertEquals("08:15", flash.detail)
  }

  @Test
  fun `a step of the wind has the colour of its figures on a widget, never the grey of an unknown tone`() {
    for (style in listOf(WidgetStyle.GlassDark, WidgetStyle.GlassLight)) {
      val colors = WidgetColors.resolve(WidgetAppearance(style, 60), systemDark = true)
      val inks =
        WindScale.STEPS.mapIndexed { i, kmh ->
          val ink = colors.boardPalette().stripTone(Step.Gust, kmh.toDouble())!!
          assertEquals(ink, colors.tone("wind${i + 1}"))
          assertEquals(ink, colors.bannerBorder("wind${i + 1}").copy(alpha = 1f))
          ink
        }
      assertEquals(6, inks.toSet().size)
      assertFalse(colors.textSecondary in inks)
    }
  }

  @Test
  fun `strong gusts and calm weather fall through cleanly in FR and EN`() {
    val gusty = BoardWidget.view("Brest", Snapshot(brest, basePoint(gustMax = 75.0), emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), now)
    val flashGust = WidgetFlash.pick(gusty, activeRoute = null, french = false)
    assertEquals(WidgetFlash.Kind.GustsOrSeason, flashGust.kind)
    assertTrue(flashGust.title.startsWith("Gusts "))
    assertEquals("wind6", flashGust.tone) // the colour of its step, not of a warning
    // Nor its sign: the wind's, on the banner and on the page of its own.
    assertEquals(R.drawable.ic_wind, WidgetFlash.bannerSign(flashGust))
    assertEquals(R.drawable.ic_wind, WidgetFlash.sign(RainFirst.notices(gusty, null, french = false).single().tone))
    // An official warning keeps the triangle, a route its own.
    for (tone in listOf("red", "orange", "yellow")) assertEquals(tone, R.drawable.ic_warning, WidgetFlash.sign(tone))
    val leaving = WidgetFlash.route(sampleRoute(), french = false)
    assertEquals(R.drawable.ic_route, WidgetFlash.sign(leaving.tone))
    assertEquals(R.drawable.ic_route, WidgetFlash.bannerSign(leaving))

    val calm = BoardWidget.view("Brest", Snapshot(brest, basePoint(gustMax = 25.0), emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), now)
    val flashCalm = WidgetFlash.pick(calm, activeRoute = null, french = true)
    assertEquals(WidgetFlash.Kind.Calm, flashCalm.kind)
    assertEquals(R.drawable.ic_umbrella, WidgetFlash.bannerSign(flashCalm))
    assertEquals("green", flashCalm.tone)
    assertEquals("18 km/h O", WidgetFlash.windLine(calm))
    assertNull(flashCalm.routeId)
  }
}

package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.Vigil
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The words and the pages of the rain-first widget, whatever its drawing. */
class RainFirstTest {
  /** 2026-12-22, 15:45 at a place one hour ahead of UTC. */
  private val now = 1_797_950_700L
  private val hour = now - now % 3600

  @Before fun french() = LangRes.french()

  @After fun back() = LangRes.french()

  private fun rates(vararg r: Double) = r.toList() + List(12 - r.size) { 0.0 }

  private fun view(rates: List<Double>?, rainAt: IntRange? = null, code: Int = 61, count: Int = 48, warning: WidgetModel.Warnings? = null, readAt: Long = now): BoardWidget.View {
    val hours = (0 until count).map { i -> HourWeather(hour + i * 3600L, 10.0, if (rainAt != null && i in rainAt) 0.6 else 0.0, 10.0, 20.0, 240.0, if (rainAt != null && i in rainAt) code else 3, true) }
    val p =
      BoardWidget.sample(now, 3600).point.copy(
        serverUtc = readAt,
        hours = hours,
        rainSoon = rates?.let { RainNowcast(15, it.chunked(3).map { c -> c.sum() / 12 }, it, now) },
      )
    val v = BoardWidget.view("Mon lieu", Snapshot(Place("Mon lieu", 0.0, 0.0), p, emptyList(), false, vigilances = Vigilances(true, false, emptyList(), null)), now)
    return if (warning == null) v else v.copy(warnings = warning)
  }

  private fun warning(level: String, hazard: String) = WidgetModel.Warnings(Vigil.State.Warnings, level, "Vigilance ${level.lowercase()}", "jusqu’à 20 h", hazard, 0)

  private fun String.plain() = replace('\u00A0', ' ')

  private fun RainFirst.Headline.words() = listOf(lead, big, tail).map { it.plain() }

  @Test
  fun `a shower to come is said by its hour, its end and its strength`() {
    val l = RainFirst.rain(view(rates(0.0, 0.0, .4, 1.1, 2.4, 9.0, 3.6, 2.1, .9, .3)))
    assertEquals(listOf("Pluie à", "15 h 55", "jusqu’à 16 h 35"), l.words())
    assertEquals(listOf("forte à 16 h 10", "finie à 16 h 35"), l.notes.map { it.plain() })
    assertEquals(listOf("maint.", "16 h 15", "16 h 45"), l.marks.map { it.text.plain() })
    assertTrue(l.wet)
    assertEquals(12, l.bars.size)
    // Drawn again when it starts: « Pluie à 15 h 55 » is over then.
    assertEquals(now + 600, l.turns)
  }

  @Test
  fun `a dry step of five minutes does not end a shower, ten minutes do`() {
    assertEquals("jusqu’à 16 h 10", RainFirst.rain(view(rates(0.0, 0.5, 0.5, 0.0, 0.5))).tail.plain())
    assertEquals("jusqu’à 16 h", RainFirst.rain(view(rates(0.0, 0.5, 0.5, 0.0, 0.0, 0.5))).tail.plain())
  }

  @Test
  fun `rain now is said by its end, or that it lasts`() {
    assertEquals(listOf("Pluie jusqu’à", "16 h 15", "pluie faible"), RainFirst.rain(view(rates(.5, .5, 1.0, 1.0, .5, .4))).words())
    assertEquals(now + 1800, RainFirst.rain(view(rates(.5, .5, 1.0, 1.0, .5, .4))).turns)
    val lasting = RainFirst.rain(view(List(12) { 1.0 + it * .2 }))
    assertEquals(listOf("Pluie encore à", "16 h 45", "modérée à 16 h 40"), lasting.words())
    assertEquals("Encore à", lasting.short)
    assertEquals(null, lasting.turns)
  }

  @Test
  fun `a rain that goes on past the hour has no made-up end`() {
    val l = RainFirst.rain(view(List(12) { if (it < 6) 0.0 else 1.0 }))
    assertEquals(listOf("Pluie à", "16 h 15", "encore à 16 h 45"), l.words())
  }

  @Test
  fun `after a dry hour the next rain of the forecast is written as large`() {
    val l = RainFirst.rain(view(rates(), rainAt = 3..4, code = 80))
    assertEquals(listOf("Au sec jusqu’à", "18 h", "puis averses"), l.words())
    assertEquals(listOf(3, 4), l.bars.indices.filter { l.bars[it] > 0 })
    assertEquals(listOf("maint.", "19 h", "23 h", "3 h"), l.marks.map { it.text.plain() })
    assertFalse(l.wet)
  }

  @Test
  fun `a rain of tomorrow is written by its day, its hour under it`() {
    val l = RainFirst.rain(view(rates(), rainAt = 19..20))
    assertEquals(listOf("Au sec jusqu’à", "demain", "vers 10 h, puis pluie"), l.words())
    assertTrue(l.needsTail)
    // Twelve bars of three hours, each day named at its midday.
    assertEquals(listOf(6), l.bars.indices.filter { l.bars[it] > 0 })
    assertEquals(listOf("maint.", "demain"), l.marks.map { it.text }.take(2))
  }

  @Test
  fun `a rain of later is written by the name of its day, its bars wide enough to reach it`() {
    val l = RainFirst.rain(view(rates(), rainAt = 60..62, count = 96))
    assertEquals(listOf("Au sec jusqu’à", "vendredi", "vers 3 h, puis pluie"), l.words())
    assertEquals(1, l.bars.count { it > 0 })
    assertEquals(listOf("maint.", "demain", "Jeu"), l.marks.map { it.text }.take(3))
  }

  @Test
  fun `no rain in the whole forecast says how long that is, never a day`() {
    val l = RainFirst.rain(view(rates()))
    assertEquals(listOf("Au sec pendant", "2 jours", "selon la prévision"), l.words())
    assertEquals(null, l.turns)
    assertEquals(listOf("Au sec pendant", "11 h", "selon la prévision"), RainFirst.rain(view(rates(), count = 12)).words())
    assertEquals(listOf("Au sec pendant", "1 h", "au moins"), RainFirst.rain(view(rates(), count = 0)).words())
  }

  @Test
  fun `without a radar the forecast answers, never to the minute`() {
    assertEquals(listOf("Au sec jusqu’à", "18 h", "puis pluie"), RainFirst.rain(view(null, rainAt = 3..4)).words())
    assertEquals(listOf("Pluie jusque vers", "17 h", "selon la prévision"), RainFirst.rain(view(null, rainAt = 0..1)).words())
    assertEquals(listOf("Pluie à venir", "inconnue", ""), RainFirst.rain(view(null, count = 0)).words())
  }

  @Test
  fun `an old copy never gives an hour of rain`() {
    val l = RainFirst.rain(view(rates(0.0, 0.0, 1.0), readAt = now - 7200))
    assertEquals(listOf("Pluie de l’heure", "non lue", "relevé de 13 h 45"), l.words())
    assertTrue(l.bars.isEmpty())
    assertEquals(null, l.turns)
  }

  @Test
  fun `the hours are written in English too`() {
    LangRes.english()
    assertEquals(listOf("Rain at", "15:55", "until 16:10"), RainFirst.rain(view(rates(0.0, 0.0, 1.0, 1.0, 1.0))).words())
    assertEquals(listOf("Dry until", "18:00", "then rain"), RainFirst.rain(view(rates(), rainAt = 3..4)).words())
  }

  private val route =
    SavedRoute(
      id = "route-1",
      name = "Brest → Le Conquet",
      profile = RouteProfile.BIKE,
      waypoints = listOf(RouteWaypoint(48.39, -4.49, "Brest"), RouteWaypoint(48.36, -4.77, "Le Conquet")),
      geometry = emptyList(),
      distanceM = 24_000,
      nominalDurationS = 4_200,
      samples = emptyList(),
    ) to RouteSchedule(direction = RouteDirection.OUTBOUND, departureLocalTime = "08:05")

  private fun kinds(v: BoardWidget.View, width: RainFirst.Width, stacked: Boolean = false, route: Pair<SavedRoute, RouteSchedule>? = null, shortcuts: Int = 4) =
    RainFirst.pages(v, width, stacked, route, shortcuts, true).map { it::class.simpleName }

  @Test
  fun `the rain is the first page at every size`() {
    val v = view(rates(0.0, 1.0))
    assertEquals(listOf("Rain", "Now", "Hours", "Days"), kinds(v, RainFirst.Width.One))
    assertEquals(listOf("Rain", "Hours", "Days", "Shortcuts"), kinds(v, RainFirst.Width.Two))
    assertEquals(listOf("Rain", "Hours", "Days"), kinds(v, RainFirst.Width.Wide, shortcuts = 0))
    // From three rows the hours stand under the rain: no page repeats them.
    assertEquals(listOf("Rain", "Days", "Shortcuts"), kinds(v, RainFirst.Width.Wide, stacked = true))
  }

  @Test
  fun `an orange warning has its page after the rain, a yellow one its triangle only`() {
    assertEquals(listOf("Rain", "Notice", "Hours", "Days", "Shortcuts"), kinds(view(rates(1.0), warning = warning("ORANGE", "Vent")), RainFirst.Width.Wide))
    assertEquals(listOf("Rain", "Hours", "Days", "Shortcuts"), kinds(view(rates(1.0), warning = warning("YELLOW", "Vent")), RainFirst.Width.Wide))
    val notice = RainFirst.notices(view(rates(1.0), warning = warning("ORANGE", "Vent · Orages")), null, true).single()
    assertEquals(listOf("Vigilance orange", "Vent", "jusqu’à 20 h"), notice.words())
    assertEquals(WidgetFlash.Tap.Warnings, notice.tap?.tap)
  }

  @Test
  fun `a route about to leave comes before a dry hour, after a rain`() {
    assertEquals(listOf("Notice", "Rain"), kinds(view(rates(), rainAt = 3..4), RainFirst.Width.Wide, route = route).take(2))
    assertEquals(listOf("Rain", "Notice"), kinds(view(rates(1.0)), RainFirst.Width.Wide, route = route).take(2))
    assertEquals(listOf("Départ à", "8 h 05"), RainFirst.notices(view(rates()), route, true).single().words().take(2))
  }

  @Test
  fun `the width of a widget follows its cells`() {
    assertEquals(RainFirst.Width.One, RainFirst.width(84f))
    assertEquals(RainFirst.Width.Two, RainFirst.width(180f))
    assertEquals(RainFirst.Width.Wide, RainFirst.width(276f))
  }

  @Test
  fun `the widget is drawn again when its large hour is over, or when its copy turns old`() {
    val ms = now * 1000
    assertEquals(ms + 600_000, WidgetRefresh.nextDrawingMs(ms + 1_800_000, listOf(now + 600), ms))
    assertEquals(ms + 1_800_000, WidgetRefresh.nextDrawingMs(ms + 1_800_000, listOf(now + 7200, now - 60), ms))
    // An hour over in twenty seconds still turns, a minute later; one already over does not, or it would draw on and on.
    assertEquals(ms + 60_000, WidgetRefresh.nextDrawingMs(ms + 1_800_000, listOf(now + 20), ms))
    assertEquals(null, WidgetRefresh.nextDrawingMs(null, listOf(now), ms))
    assertEquals(null, WidgetRefresh.nextDrawingMs(null, emptyList(), ms))
  }

  @Test
  fun `whole pages only where the launcher can`() {
    assertFalse(canSnap(36))
    assertTrue(canSnap(37))
  }
}

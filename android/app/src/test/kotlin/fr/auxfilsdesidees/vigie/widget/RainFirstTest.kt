package fr.auxfilsdesidees.vigie.widget

import fr.auxfilsdesidees.vigie.LangRes
import fr.auxfilsdesidees.vigie.data.HourWeather
import fr.auxfilsdesidees.vigie.data.Place
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RainNowcast
import fr.auxfilsdesidees.vigie.data.RouteDirection
import fr.auxfilsdesidees.vigie.data.RouteProfile
import fr.auxfilsdesidees.vigie.data.RouteSchedule
import fr.auxfilsdesidees.vigie.data.RouteStore
import fr.auxfilsdesidees.vigie.data.RouteWaypoint
import fr.auxfilsdesidees.vigie.data.SavedRoute
import fr.auxfilsdesidees.vigie.data.ShortStep
import fr.auxfilsdesidees.vigie.data.ShortTerm
import fr.auxfilsdesidees.vigie.data.Snapshot
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.ui.Vigil
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.w3c.dom.Element

/** The words and the pages of the rain-first widget, whatever its drawing. */
class RainFirstTest {
  /** 2026-12-22, 15:45 at a place one hour ahead of UTC. */
  private val now = 1_797_950_700L
  private val hour = now - now % 3600

  @Before fun french() = LangRes.french()

  @After fun back() = LangRes.french()

  private fun rates(vararg r: Double) = r.toList() + List(12 - r.size) { 0.0 }

  private fun view(rates: List<Double>?, rainAt: Iterable<Int>? = null, code: Int = 61, count: Int = 48, warning: WidgetModel.Warnings? = null, readAt: Long = now): BoardWidget.View {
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
  fun `a day under half a millimetre is dry on the pages of the widget, as in the app`() {
    assertEquals(listOf(null, null, null, "0,5", "9,6", "12"), listOf(null, 0.1, 0.4, 0.5, 9.6, 12.3).map(RainFirst::dayMm))
    assertEquals(listOf("sec", "0,5 mm"), listOf(0.4, 0.5).map { HomeBoard.dayRainText(it, null)!!.plain() })
  }

  @Test
  fun `a shower to come is said by about when it starts, its margin and its strength, never its end`() {
    val l = RainFirst.rain(view(rates(0.0, 0.0, .4, 1.1, 2.4, 9.0, 3.6, 2.1, .9, .3)))
    assertEquals(listOf("Pluie vers", "16 h", "± 15 min"), l.words())
    assertEquals(listOf("± 15 min", "pluie forte"), l.notes.map { it.plain() })
    assertEquals(listOf("maint.", "16 h 15", "16 h 45"), l.marks.map { it.text.plain() })
    assertTrue(l.wet)
    assertEquals(12, l.bars.size)
    // Drawn again when the drops before it start, at 15:55.
    assertEquals(now + 600, l.turns)
  }

  @Test
  fun `a rain to come by quarter hours keeps its end, the margin is not known there`() {
    val v = view(null)
    val l = RainFirst.rain(v.copy(point = v.point.copy(rainSoon = RainNowcast(15, listOf(0.0, 0.0, 0.9, 0.0), null, now))))
    assertEquals(listOf("Pluie vers", "16 h 15", "jusqu’à 16 h 30"), l.words())
    assertEquals(listOf("modérée à 16 h 15", "finie à 16 h 30"), l.notes.map { it.plain() })
  }

  @Test
  fun `drops alone are possible, at no time`() {
    val l = RainFirst.rain(view(rates(0.0, 0.0, 0.3, 0.7)))
    assertEquals(listOf("Quelques gouttes", "possibles", "dans l’heure"), l.words())
    assertEquals(now + 600, l.turns)
  }

  @Test
  fun `a dry step of five minutes does not end a shower, ten minutes do`() {
    assertEquals("16 h 10", RainFirst.rain(view(rates(0.5, 0.5, 0.5, 0.0, 0.5))).big.plain())
    assertEquals("16 h", RainFirst.rain(view(rates(0.5, 0.5, 0.5, 0.0, 0.0, 0.5))).big.plain())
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
    assertEquals(listOf("Pluie vers", "16 h 15", "± 20 min"), l.words())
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
  fun `a rain that starts within an hour starts within its bar`() {
    // Dry by the radar until 16:45, then the forecast's rain of 16 h to 19 h.
    val l = RainFirst.rain(view(rates(), rainAt = 1..3))
    assertEquals(listOf("Au sec jusque vers", "16 h 45", "puis pluie"), l.words())
    assertEquals(listOf(1, 2, 3), l.bars.indices.filter { l.bars[it] > 0 })
    assertEquals(listOf(listOf(RainFirst.Part(0.75f, 1f)), listOf(RainFirst.Part(0f, 1f)), listOf(RainFirst.Part(0f, 1f))), l.parts.subList(1, 4))
    assertEquals(l.bars.size, l.parts.size)
  }

  @Test
  fun `a rain under way by the forecast fills its bar from now`() {
    val l = RainFirst.rain(view(null, rainAt = 0..1))
    assertEquals(listOf(listOf(RainFirst.Part(0f, 1f)), listOf(RainFirst.Part(0f, 1f))), l.parts.take(2))
    // Bars of three hours: the rain of 10 h to 12 h stands where it falls in the one of 9 h.
    val later = RainFirst.rain(view(rates(), rainAt = 19..20))
    assertEquals(1 / 3f, later.parts[6].single().from, 0.01f)
    assertEquals(1f, later.parts[6].single().to, 0.01f)
  }

  @Test
  fun `a part of a bar is never too thin, nor a sliver short of an end`() {
    // Ten minutes at the end of an hour, on a bar of 14 dp: at the right of the bar, wide enough to be seen.
    assertEquals(8.4f, RainFirst.Part(0.83f, 1f).on(14f).from, 0.01f)
    assertEquals(14f, RainFirst.Part(0.83f, 1f).on(14f).to, 0.01f)
    assertEquals(RainFirst.Part(0f, 14f), RainFirst.Part(0.1f, 0.9f).on(14f))
    assertEquals(7f, RainFirst.Part(0.5f, 1f).on(14f).from, 0.01f)
    // The bars of one cell are too thin to be cut.
    assertEquals(RainFirst.Part(0f, 3f), RainFirst.Part(0.83f, 1f).on(3f))
  }

  @Test
  fun `two showers of the same bar stay two, the dry spell between them kept`() {
    // AROME-PI alone, by quarters of an hour from 15:45: rain until 16:15, then again from 16:45 to 17:00.
    val v = view(null)
    val quarters = listOf(true, true, false, false, true).mapIndexed { i, wet -> ShortStep(now + i * 900L, null, precipitation = if (wet) "rain" else "none", rainMm = if (wet) 0.3 else 0.0) }
    val l = RainFirst.rain(v.copy(point = v.point.copy(shortTerm = ShortTerm(15, quarters))))
    assertEquals(listOf("Pluie jusque vers", "16 h 15", "selon la prévision"), l.words())
    assertEquals(listOf(RainFirst.Part(0f, 1f)), l.parts[0])
    assertEquals(listOf(RainFirst.Part(0f, 0.25f), RainFirst.Part(0.75f, 1f)), l.parts[1])
    // Bars of three hours: 9 h to 10 h, then 11 h to midday.
    assertEquals(2, RainFirst.rain(view(rates(), rainAt = listOf(18, 20))).parts[6].size)
  }

  @Test
  fun `a bar is drawn of its rains and of the dry minutes around them`() {
    fun drawn(wide: Float, vararg p: RainFirst.Part) = RainFirst.pieces(p.toList(), wide).map { Triple(it.from, it.to, it.wet) }
    val start = RainFirst.Part(0f, 0.25f)
    val end = RainFirst.Part(0.75f, 1f)
    assertEquals(listOf(Triple(0f, 18f, false), Triple(20f, 40f, true)), drawn(40f, RainFirst.Part(0.5f, 1f)))
    assertEquals(listOf(Triple(0f, 20f, true), Triple(22f, 40f, false)), drawn(40f, RainFirst.Part(0f, 0.5f)))
    assertEquals(listOf(Triple(0f, 40f, true), Triple(42f, 58f, false), Triple(60f, 100f, true)), drawn(100f, start, end))
    // Too thin to tell two rains apart, or to be cut at all: one bar.
    assertEquals(listOf(Triple(0f, 6f, true)), drawn(6f, start, end))
    assertEquals(listOf(Triple(0f, 3f, true)), drawn(3f, end))
    assertEquals(listOf(Triple(0f, 14f, true)), drawn(14f))
  }

  @Test
  fun `the snow of now is not that of a rain of later`() {
    val snowing = view(rates(), rainAt = 5..6, code = 3).let { it.copy(point = it.point.copy(weatherCode = 73)) }
    assertEquals("puis pluie", RainFirst.rain(snowing).tail.plain())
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

  /** The view with the chance of rain of some hours, counted from the hour under way. */
  private fun BoardWidget.View.likely(vararg pct: Pair<Int, Double>) =
    copy(point = point.copy(hours = point.hours.mapIndexed { i, h -> h.copy(rainProbabilityPct = pct.toMap()[i]) }))

  @Test
  fun `a dry spell ends where rain is likely, though it has no amount`() {
    assertEquals(listOf("Au sec jusqu’à", "18 h", "puis pluie possible"), RainFirst.rain(view(rates()).likely(3 to 77.0)).words())
    assertEquals(listOf("Au sec pendant", "2 jours", "selon la prévision"), RainFirst.rain(view(rates()).likely(3 to 49.0)).words())
    assertEquals(listOf("Au sec jusqu’à", "demain", "vers 10 h, pluie possible"), RainFirst.rain(view(rates()).likely(19 to 60.0)).words())
    // Before a rain with an amount too: its bars stay.
    val before = RainFirst.rain(view(rates(), rainAt = 6..7).likely(3 to 77.0))
    assertEquals(listOf("Au sec jusqu’à", "18 h", "puis pluie possible"), before.words())
    assertTrue(before.bars.any { it > 0 })
    // The radar is believed for its hour; without it, rain is likely from now on.
    assertEquals(listOf("Au sec pendant", "2 jours", "selon la prévision"), RainFirst.rain(view(rates()).likely(0 to 90.0)).words())
    val now = RainFirst.rain(view(null).likely(0 to 90.0))
    assertEquals(listOf("Pluie possible", "90 %", "jusqu’à 16 h"), now.words())
    assertEquals("Pluie", now.short)
    assertEquals(listOf("Pluie possible", "90 %", "puis pluie vers 16 h"), RainFirst.rain(view(null, rainAt = 1..2).likely(0 to 90.0)).words())
  }

  @Test
  fun `without a radar the forecast answers, never to the minute`() {
    assertEquals(listOf("Au sec jusqu’à", "18 h", "puis pluie"), RainFirst.rain(view(null, rainAt = 3..4)).words())
    assertEquals(listOf("Pluie jusque vers", "17 h", "selon la prévision"), RainFirst.rain(view(null, rainAt = 0..1)).words())
    assertEquals(listOf("Pluie à venir", "inconnue", ""), RainFirst.rain(view(null, count = 0)).words())
  }

  @Test
  fun `an old copy gives the rain it still knows of, and when it was read`() {
    val l = RainFirst.rain(view(rates(0.0, 0.0, 1.0), readAt = now - 7200))
    assertEquals(listOf("Pluie vers", "15 h 55", "relevé de 13 h 45"), l.words())
    assertEquals(12, l.bars.size)
    // No margin: it was measured on fresh readings. The hour of the read is never replaced by a warning.
    assertEquals(listOf("relevé de 13 h 45"), l.notes.map { it.plain() })
    assertTrue(l.needsTail)
    // A dry hour is said to the end of its nowcast; after it the copy is out of date, its bars still give the next rain.
    assertEquals(listOf("Au sec jusque vers", "16 h 45", "relevé de 13 h 45"), RainFirst.rain(view(rates(), rainAt = 18..19, readAt = now - 7200)).words())
    val over = RainFirst.rain(view(rates(), rainAt = 4..5, readAt = now - 7200).with { it.copy(rainSoon = it.rainSoon!!.copy(startUtc = now - 7200)) })
    assertEquals(listOf("Pluie de l’heure", "pas à jour", "relevé de 13 h 45"), over.words())
    assertTrue(over.bars.any { it > 0 })
    assertFalse(over.wet)
    // A rain the old copy has now is only expected, by its nowcast or by its forecast: no end is said for it.
    assertEquals(listOf("Pluie", "prévue", "relevé de 13 h 45"), RainFirst.rain(view(rates(1.0, 1.0, 1.0), readAt = now - 7200)).words())
    val forecast = RainFirst.rain(view(rates(), rainAt = 0..2, readAt = now - 7200).with { it.copy(rainSoon = it.rainSoon!!.copy(startUtc = now - 7200)) })
    assertEquals(listOf("Pluie", "prévue", "relevé de 13 h 45"), forecast.words())
    // Nothing at all known of the hour.
    val none = RainFirst.rain(view(rates(), count = 0, readAt = now - 7200).with { it.copy(rainSoon = it.rainSoon!!.copy(startUtc = now - 7200)) })
    assertEquals(listOf("Pluie de l’heure", "pas à jour", "relevé de 13 h 45"), none.words())
    assertTrue(none.bars.isEmpty())
  }

  @Test
  fun `a copy of another day says which, and its age in one cell`() {
    val yesterday = view(rates(1.0), readAt = now - 20 * 3600)
    assertEquals("relevé d’hier 19 h 45", RainFirst.rain(yesterday).tail.plain().replace('\'', '’'))
    assertEquals("il y a 20 h", RainFirst.ago(yesterday)?.plain())
    assertEquals("il y a 3 j", RainFirst.ago(view(rates(1.0), readAt = now - 80 * 3600))?.plain())
    assertEquals(null, RainFirst.ago(view(rates(1.0))))
  }

  /** The same view with its point changed. */
  private fun BoardWidget.View.with(change: (PointNow) -> PointNow) = copy(point = change(point))

  @Test
  fun `a fresh answer the server kept from before says it is old`() {
    // The API flags such a provider « (stale … ) » while its own time is fresh.
    val v = view(rates(0.0, 0.0, 1.0)).with { it.copy(provider = "Météo-France (stale cache)") }
    assertEquals(listOf("Pluie vers", "15 h 55", "relevé ancien"), RainFirst.rain(v).words())
  }

  private fun measured(rates: List<Double>, mmH: Double) =
    view(rates).with { it.copy(rainSoon = it.rainSoon!!.copy(wetNow = true, wetNowSource = "radar", radarUtc = now - 300, radarMmH = mmH)) }

  @Test
  fun `a rain only the radar sees has no made-up end`() {
    val l = RainFirst.rain(measured(rates(), 3.0))
    assertEquals(listOf("Pluie", "en cours", "modérée, vue au radar"), l.words())
    assertTrue(l.wet)
    // Drawn again once the radar's image is too old to say so.
    assertEquals(now - 300 + 1201, l.turns)
    // The forecast sees it too, or a rain right after: its end is the forecast's.
    assertEquals(listOf("Pluie jusqu’à", "15 h 50"), RainFirst.rain(measured(rates(.5), 3.0)).words().take(2))
    assertEquals(listOf("Pluie jusqu’à", "16 h"), RainFirst.rain(measured(rates(0.0, .5, .5), 3.0)).words().take(2))
  }

  @Test
  fun `a rain of the forecast already there when the radar's hour ends has no sharp start`() {
    assertEquals(listOf("Au sec jusque vers", "16 h 45", "puis pluie"), RainFirst.rain(view(rates(), rainAt = 1..2)).words())
  }

  @Test
  fun `a forecast that ends in the rain does not end it`() {
    val l = RainFirst.rain(view(null, rainAt = 0..5, count = 6))
    assertEquals(listOf("Pluie encore vers", "21 h", "selon la prévision"), l.words())
    assertEquals(null, l.turns)
  }

  @Test
  fun `the hours are written in English too`() {
    LangRes.english()
    assertEquals(listOf("Rain around", "15:55", "± 15 min"), RainFirst.rain(view(rates(0.0, 0.0, 1.0, 1.0, 1.0))).words())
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
  fun `the widget is drawn again when the route has left`() {
    // 08:05 in Paris on that day, an hour ahead of UTC.
    val leaves = now - Math.floorMod(now + 3600, 86_400L) + 8 * 3600 + 300
    assertEquals(leaves, RouteStore.departureUtc(route.second, now))
    val v = view(rates(), rainAt = 3..4)
    assertEquals(listOf(hour + 3 * 3600, leaves + 1), RainFirst.turns(v, route))
    assertEquals(listOf(hour + 3 * 3600), RainFirst.turns(v, null))
    assertEquals(null, RouteStore.departureUtc(route.second.copy(departureLocalTime = "soon"), now))
  }

  @Test
  fun `a tall widget without hours keeps its height for the rain`() {
    assertTrue(RainFirst.stacked(view(rates()), 320f))
    assertFalse(RainFirst.stacked(view(rates()), 206f))
    val bare = view(rates(1.0), count = 0)
    assertTrue(RainFirst.hours(bare).isEmpty())
    assertFalse(RainFirst.stacked(bare, 420f))
    assertFalse("Hours" in kinds(bare, RainFirst.Width.Wide))
  }

  @Test
  fun `the pictures of a widget hold in what the system allows`() {
    // A phone of 1080 × 2400: the pages of two shapes and three grounds, under one screen and a half.
    val screen = 1080f * 2400f
    for (pages in 1..RainFirst.MAX_PAGES) assertTrue(2 * pages * RainArt.budget(screen, pages) + 3 * RainArt.GROUND * RainArt.GROUND < 1.5f * screen)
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
  fun `the shortcuts stand side by side, clear of the dots of the pages`() {
    for (w in listOf(84f, 180f, 374f)) for (n in 1..4) {
      val tiles = RainArt.tiles(n, w)
      assertEquals(n, tiles.size)
      assertEquals(12f, tiles.first().first, 0.01f)
      assertEquals(w - 22, tiles.last().second, 0.01f)
      for ((a, b) in tiles.zipWithNext()) assertEquals(6f, b.first - a.second, 0.01f)
    }
  }

  @Test
  fun `the pages stand beside a list, without which the launcher keeps the swipe`() {
    val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/layout/widget_pages.xml")).documentElement
    val children = (0 until root.childNodes.length).map { root.childNodes.item(it) }.filterIsInstance<Element>()
    assertEquals(listOf("ListView", "FrameLayout"), children.map { it.tagName })
    // The document goes alone into its own frame: emptied at each update, it would take the list away with it.
    assertEquals("@+id/widget_pages_document", children[1].getAttribute("android:id"))
    assertEquals(0, children[1].getElementsByTagName("*").length)
  }

  @Test
  fun `an update takes the pages of before away first`() {
    val source = File("src/main/kotlin/fr/auxfilsdesidees/vigie/widget/PagesDocument.kt").readText()
    val away = source.indexOf("removeAllViews(R.id.widget_pages_document)")
    assertTrue(away > 0 && away < source.indexOf("addView(R.id.widget_pages_document, document)"))
    assertTrue("PagesDocument.remoteViews(" in File("src/main/kotlin/fr/auxfilsdesidees/vigie/widget/RainFirstContent.kt").readText())
  }

  @Test
  fun `the taps of the shortcuts follow the picture when it is painted for a neighbouring size`() {
    assertEquals(RainArt.tiles(4, 374f), RainArt.tilesOn(4, 374f, 95f, 374f, 95f))
    // Eight dp lower: the picture is smaller and in the middle, and so are the taps.
    val low = RainArt.tilesOn(4, 374f, 95f, 374f, 87f)
    assertEquals(26.7f, low.first().first, 0.1f)
    assertEquals(100.5f, low.first().second, 0.1f)
    assertEquals(374f - 15.7f - 22 * 87 / 95f, low.last().second, 0.1f)
  }

  @Test
  fun `a dark widget one sees the wallpaper through has its text shaded, a light one never`() {
    fun shaded(style: WidgetStyle, pct: Int) = RainArt.shaded(WidgetColors.resolve(WidgetAppearance(style, pct), systemDark = true))
    assertTrue(shaded(WidgetStyle.Transparent, 95))
    for (style in listOf(WidgetStyle.GlassDark, WidgetStyle.System)) {
      assertTrue(shaded(style, WidgetAppearance.DEFAULT_OPACITY_PCT))
      assertFalse(shaded(style, 80))
    }
    assertFalse(shaded(WidgetStyle.GlassLight, 20))
  }

  @Test
  fun `whole pages only where the launcher can`() {
    assertFalse(canSnap(36))
    assertTrue(canSnap(37))
  }
}

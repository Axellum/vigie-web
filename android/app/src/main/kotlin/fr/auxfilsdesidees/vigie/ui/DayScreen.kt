package fr.auxfilsdesidees.vigie.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.DayPage
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Beach
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.HourLine
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.SpotHours
import fr.auxfilsdesidees.vigie.ui.board.BackToNow
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.CertaintySentence
import fr.auxfilsdesidees.vigie.ui.board.DayIcon
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.HomeThen
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.StripEdge
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The page of a day, opened by a touch on a strip of the Accueil: the way back, the place, then [DayView] on the day and the hour
 * touched. A page of its own, not a tab, so that back finds the Accueil and its strips where they were.
 */
@Composable
internal fun DayScreen(viewModel: HomeViewModel, page: DayPage, onBack: () -> Unit) {
  val app by viewModel.app.collectAsStateWithLifecycle()
  val place = app.choices.places.firstOrNull { it.key == page.place }
  // No longer followed (removed from the account while the page was open): nothing to show here any more.
  if (place == null) {
    LaunchedEffect(Unit) { onBack() }
    return
  }
  var day by rememberSaveable { mutableLongStateOf(page.day) }
  var hour by rememberSaveable { mutableStateOf(page.hour) }
  SkyPage {
    val state = app.stateOf(place)
    Row(verticalAlignment = Alignment.CenterVertically) {
      IconButton(onClick = onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back), tint = VigieColors.Text) }
      Text(
        (state as? HomeState.Ready)?.snapshot?.place?.label ?: place.place.label,
        color = VigieColors.Text,
        style = MaterialTheme.typography.titleLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (state is HomeState.Ready) {
        val read = readNote(state)
        if (!read.ownLine && read.text.isNotEmpty()) Text(read.text, color = read.color, style = MaterialTheme.typography.labelMedium, maxLines = 1)
      }
    }
    when (state) {
      HomeState.Loading ->
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          CircularProgressIndicator(color = VigieColors.Accent, modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
          Text(stringResource(R.string.loading), color = VigieColors.Text2)
        }
      is HomeState.Failed -> {
        Text(state.message, color = VigieColors.Warning, style = MaterialTheme.typography.bodyMedium)
        FailedFoot(state, viewModel::refresh)
      }
      is HomeState.Ready -> {
        val read = readNote(state)
        if (read.ownLine && read.text.isNotEmpty()) Text(read.text, color = read.color, style = MaterialTheme.typography.labelMedium)
        DayView(state, followsSpots = place.spots.isNotEmpty(), day = day, hourUtc = hour, swipes = true) { d, h ->
          day = d
          hour = h
        }
      }
    }
  }
}

/**
 * A day hour by hour, the same on the « Heures » tab and on the page of a day: its date between two arrows, the band of the 14 days,
 * one sentence worked out on the hours drawn, the hour chosen, the frise, then the sun, the moon, the UV and the sunshine of the day.
 * [day] (days since 1970 at the place) null: today; [hourUtc] null: now for today, noon for another day. [onChoose] gives both back.
 * [swipes]: on the page of a day a swipe on the date and the sentence changes the day, never one on the frise, which moves the hour; on the
 * tab it changes the place, as on every other tab.
 */
@Composable
internal fun DayView(state: HomeState.Ready, followsSpots: Boolean, day: Long?, hourUtc: Long?, swipes: Boolean = false, onChoose: (Long, Long?) -> Unit) {
  val r = readDay(state, state.snapshot.favourite, followsSpots, day, hourUtc)
  val goTo = goToDay(r, onChoose)
  val p = r.p
  val swipe = if (swipes) Modifier.daySwipe({ goTo(r.shown - 1) }, { goTo(r.shown + 1) }) else Modifier
  Column(swipe, verticalArrangement = Arrangement.spacedBy(6.dp)) {
    DayTitle(r.shown, r.days, goTo)
  }
  DayBand(r.days, r.shown, r.today, r.daily, goTo)
  val sentence =
    if (r.isToday) PageWords.nextHours(p, r.now) ?: r.day?.let(Words::daySentence)
    else Words.wholeDay(r.hours.map { it.weather }, r.off, r.day) ?: r.day?.let(Words::daySentence)
  PageSentence(sentence, swipe)
  CertaintySentence(r.day?.iconUnsure)
  r.knownUtc?.let { t -> LastKnownLine(t.takeIf { it > 0 }?.let { Words.readTime(it, r.vigilNow, r.off) }, inset = 0.dp) }
  DayFrise(r, onChoose) { head, body -> Pinned(head, body) }
  if (r.seaRows) SeaReadout(r.hours[r.c], r.spot, r.off)
  DayFoot(p, r.shown, if (r.isToday) r.now else null, r.day)
  when {
    r.seaFar -> Mention(stringResource(R.string.day_sea_far))
    r.spot != null -> Mention(stringResource(R.string.hours_drag, r.spot.name))
    followsSpots -> Mention(stringResource(R.string.hours_sea_unread))
    else -> Mention(stringResource(R.string.hours_no_spot))
  }
  if (r.hasWeather && p.provider != null) Credits(stringResource(R.string.credits_weather, p.provider))
  // The image counts for the next 4 hours at most: a later day owes it nothing.
  if (r.hasWeather && r.start < r.now + 4 * 3600) DetailsBoard.cloudCredit(p.weatherAttribution)?.let { Credits(it) }
  if (r.seaRows && r.spot != null) Credits(stringResource(R.string.credits_sea))
  if (r.live.isNotEmpty()) Credits(stringResource(R.string.credits_vigil, Vigil.issuers(r.live)))
}

/** The day and the hour chosen on an Accueil, which its blocks share: both null for now. */
@Stable
internal class HomeHour(day: Long? = null, hourUtc: Long? = null) {
  var day by mutableStateOf(day)
    private set

  var hourUtc by mutableStateOf(hourUtc)
    private set

  /** When its page was last left for another place or another app (ms), while it is; null on show. */
  private var leftMs: Long? = null

  fun leave(nowMs: Long) {
    leftMs = nowMs
  }

  /** On show again: now, after a while. A clock set back does not keep the hour chosen for ever. */
  fun comeBack(nowMs: Long) {
    val left = leftMs ?: return
    leftMs = null
    if (nowMs - left !in 0 until KEPT_MS) choose(null, null)
  }

  /** The day (days since 1970 at the place) and its hour; a null hour: now for today, noon for another day. */
  fun choose(day: Long?, hourUtc: Long?) {
    this.day = day
    this.hourUtc = hourUtc
  }

  companion object {
    /** How long an hour chosen is kept while the page is away: after it the page opens on now, not on an hour chosen earlier. */
    const val KEPT_MS = 10 * 60_000L

    private const val NONE = Long.MIN_VALUE

    /** The hour and when it was left, for a return from the page of a day or a turn of the phone. */
    fun saver(clockMs: () -> Long = System::currentTimeMillis): Saver<HomeHour, LongArray> =
      Saver(
        { longArrayOf(it.day ?: NONE, it.hourUtc ?: NONE, it.leftMs ?: clockMs()) },
        // Still left since then: a page made again beside the one on show may wait there for long.
        { (d, h, left) -> if (clockMs() - left in 0 until KEPT_MS) HomeHour(d.takeIf { it != NONE }, h.takeIf { it != NONE }).apply { leave(left) } else HomeHour() },
      )
  }
}

/** The hour chosen on the Accueil of the place [key]: now again once the app, or that place, has been left for a while ([HomeHour.KEPT_MS]). */
@Composable
internal fun rememberHomeHour(key: String): HomeHour {
  val chosen = rememberSaveable(key, saver = HomeHour.saver()) { HomeHour() }
  // Its page may stay made beside the one on show ([PagesAhead]).
  val shown = LocalPageShown.current
  LifecycleStartEffect(chosen, shown) {
    if (shown) chosen.comeBack(System.currentTimeMillis())
    onStopOrDispose { if (shown) chosen.leave(System.currentTimeMillis()) }
  }
  return chosen
}

/**
 * The same day and its hours in a block of the Accueil: the band of the days, the hour [chosen], and the [lines] the reader picked
 * ([HourLines]), without the date, the sentence, the warnings and the foot of the page of a day. [beach]: the first beach followed, for
 * its swell and its tide, null while it is not read. [top] and [foot]: the two ends of the ski area the page
 * tells of, whose 0 °C is then the one of the line. [short]: without the lines, for the small Accueil of the settings, which would
 * shrink all the rest to hold them.
 */
@Composable
internal fun DayHoursBlock(state: HomeState.Ready, chosen: HomeHour, lines: List<HourLine>, beach: Beach?, modifier: Modifier = Modifier, short: Boolean = false, top: PointNow? = null, foot: PointNow? = null) {
  val r = readDay(state, null, false, chosen.day, chosen.hourUtc)
  val spot = state.snapshot.favourite
  val p = state.snapshot.point
  val sea =
    remember(r.hours, p, beach, spot, r.now, top, foot, r.seen, r.dry) {
      // The place itself is the foot where no ski area is read: its own temperature judges the 0 °C too.
      lineReading(r, beach, spot) { NearbyBoard.isoShown(top, foot ?: p.takeIf { top == null }, it, r.now) }
    }
  val now = r.isToday && r.c == 0
  Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
    // The 24 hours from now run into tomorrow: the day ringed is the one the mark is on, and today is then a way back to now.
    val ringed = Words.dayKey(r.cursor, r.off)
    val goTo = goToDay(r, chosen::choose)
    val back by rememberUpdatedState(r.isToday && ringed != r.today)
    DayBand(r.days, ringed, r.today, r.daily, remember(goTo, r.today) { { d: Long -> if (back && d == r.today) chosen.choose(null, null) else goTo(d) } })
    // As tall with its button as without: the lines under it never move away from the finger.
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
      val pal = BoardPalette.current
      Text(
        buildAnnotatedString {
          append("${Words.dayName(Words.dayKey(r.cursor, r.off)).replaceFirstChar { it.uppercase() }}, ")
          withStyle(SpanStyle(color = pal.accent)) { append(if (now) stringResource(R.string.lines_at_now) else Words.hour(r.cursor, r.off)) }
        },
        color = VigieColors.Text,
        fontSize = fs(19f),
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.weight(1f),
      )
      if (!now) BackToNow { chosen.choose(null, null) }
    }
    if (!short) {
      if (r.dayWind != null && !r.far && HourLine.Wind in lines) Text(r.dayWind, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
      HourLines(lines, sea, r.c, now, r.off, r.dayWind.takeIf { r.far }, Words.readoutTitle(r.cursor, r.off)) { chosen.choose(r.shown, r.start + it * 3600L) }
    }
  }
}

/** The Accueil at the hour of [chosen]; null while it is now, the hour under way of today. */
@Composable
internal fun homeThen(state: HomeState.Ready, chosen: HomeHour): HomeThen? {
  if (chosen.day == null && chosen.hourUtc == null) return null
  val p = state.snapshot.point
  val now = Frise.now(rememberWallNowUtc(), p)
  val m = remember(p, now.key, chosen.day, chosen.hourUtc) { DayMoment(p, now.utc, chosen.day, chosen.hourUtc) }
  if (m.shown == m.today && m.cursor == m.start) return null
  val hours = remember(p) { Frise.hourly(p) }
  return remember(p, m.cursor) { HomeThen.of(p, hours, m.cursor) }
}

/** The hours of a day ([r]) with the swell off [beach] and the 0 °C ([freezing]) at each, and its tide: that of the verdicts of the spot while the beach is not read. */
private fun lineReading(r: DayReading, beach: Beach?, spot: SpotHours?, freezing: (Long) -> NearbyBoard.Iso?): LineReading {
  val swell = beach?.hours.orEmpty().associate { it.timeUtc to it.swellM }
  val tide = beach?.extremes?.takeIf { it.size > 1 } ?: spot?.tide.orEmpty()
  return LineReading(hoursOfThePage(r.hours, r.p, r.now), r.hours.map { swell[it.timeUtc] }, tide, r.hours.map { freezing(it.timeUtc) }, r.now, r.seen, r.dry)
}

/**
 * A day read hour by hour, for the page of a day and the block of the Accueil: the day [shown] among [days] and its [hours] from
 * [start], the one chosen ([c]), the warnings, and what of the weather and of the sea is known that day.
 */
private class DayReading(
  val p: PointNow,
  val spot: SpotHours?,
  followsSpots: Boolean,
  val now: Long,
  val today: Long,
  val days: List<Long>,
  val shown: Long,
  val start: Long,
  val cursor: Long,
  val hours: List<FriseHour>,
  val daily: Map<Long, Day>,
  val report: Vigil.Report,
  /** Now for the warnings: by the server's clock where the phone's is wrong ([Vigil.effectiveNowUtc]). */
  val vigilNow: Long,
  val warningRows: Int,
  /** When the warnings of the day shown were last known; null while they were read now ([Vigil.knownUtc]). */
  val knownUtc: Long?,
  wallNowUtc: Long,
) {
  val off = p.utcOffsetS
  val isToday = shown == today
  val c = ((cursor - start) / 3600).toInt()
  val day = daily[shown]
  val live = report.view.live

  // No spot followed at the place: the rows of the sea (tide, coast, activities) would only say « non lue », so they go; they go too
  // on a day the sea is not worked out for yet.
  val seaFar = spot != null && !Frise.seaCovers(start, spot)
  val seaRows = (spot != null || followsSpots) && !seaFar && (spot != null || isToday)
  val hasWeather = hours.any { it.weather != null }
  val far = hasWeather && hours.none { it.weather?.windKmh != null }

  // The wind of the day: in the frise when no hour has one, over it when some have none, or a stronger one would be kept silent.
  val dayWind = if (isToday || Frise.windWhole(hours)) null else Words.dayWind(day, far = far || !hasWeather, hours = hours.map { it.weather })

  // The rain the radar sees now, for the hour under way; what the hour chosen says of its rain with it, and whether the whole day is dry.
  val seen = DayRain.seen(p, now, now, wallNowUtc)
  val radar = DayRain.seen(p, hours[c].timeUtc, now, wallNowUtc)
  val read = DayRain.read(hours[c], radar, p.weatherCode)
  val dry = DayRain.dry(hours, day.takeIf { !isToday }, seen = isToday && seen != null)
}

/** A [day] and an hour asked for, held in the days there are: the day [shown], the [start] of its 24 hours and the hour of the [cursor]. */
private class DayMoment(p: PointNow, now: Long, day: Long?, hourUtc: Long?) {
  val days = Frise.days(p, now)
  val today = Words.dayKey(now, p.utcOffsetS)

  // A day gone by, or further than what is served now: the nearest one there is.
  val shown = (day ?: today).coerceIn(days.first(), days.last())
  val start = Frise.start(shown, now, p.utcOffsetS)
  val cursor = Frise.cursor(shown, hourUtc, now, p.utcOffsetS)
}

/** The [day] (null: today) of the place read hour by hour, with the hours of [spot]; [hourUtc] null: now for today, noon for another. */
@Composable
private fun readDay(state: HomeState.Ready, spot: SpotHours?, followsSpots: Boolean, day: Long?, hourUtc: Long?): DayReading {
  val snap = state.snapshot
  val p = snap.point
  val off = p.utcOffsetS
  val wallNowUtc = rememberWallNowUtc()
  // The phone's clock, as the Accueil's: a copy read hours ago starts at the hour it is, not at the hour of its read (that one
  // stays in the head of the page). The frise is worked out again when the hour turns, not each minute.
  val friseNow = Frise.now(wallNowUtc, p)
  val now = friseNow.utc
  val m = remember(p, friseNow.key, day, hourUtc) { DayMoment(p, now, day, hourUtc) }
  val start = m.start
  val byHour = remember(p) { Frise.hourly(p) }
  val hours = remember(byHour, spot, start) { Frise.window(start, byHour, spot) }
  val daily =
    remember(p, friseNow.key) {
      p.days.mapNotNull { d ->
        val key = HomeBoard.dayOf(d.date) ?: return@mapNotNull null
        key to (Frise.extremes(key, byHour, now, off)?.let { (lo, hi) -> d.copy(tminC = lo, tmaxC = hi) } ?: d)
      }.toMap()
    }

  val vigilNow = Vigil.nowUtc(snap, wallNowUtc)
  val stale = Vigil.isStale(snap, vigilNow, state.warningsFailed)
  val report = remember(snap, vigilNow, stale) { Vigil.report(snap.vigilances, vigilNow, stale) }
  val live = report.view.live
  val warningRows = remember(live, start) { hours.maxOf { Vigil.at(live, it.timeUtc).size } }
  // Those the frise shows: the ones on its hours, else the ones without any hour, which it names.
  val shown = remember(live, start) { hours.flatMap { Vigil.at(live, it.timeUtc) }.ifEmpty { Vigil.untimed(live) } }
  val knownUtc = Vigil.knownUtc(shown, stale, Vigil.readUtc(snap, vigilNow))
  return DayReading(p, spot, followsSpots, now, m.today, m.days, m.shown, start, m.cursor, hours, daily, report, vigilNow, warningRows, knownUtc, wallNowUtc)
}

/** Opens a day of [r], at the hour of the one shown; the same function at every hour chosen: the band of the days is then left alone while
 *  the finger slides on the frise. */
@Composable
private fun goToDay(r: DayReading, onChoose: (Long, Long?) -> Unit): (Long) -> Unit {
  val choose by rememberUpdatedState { d: Long -> if (d != r.shown && d in r.days) onChoose(d, if (r.isToday && r.cursor == r.start) null else Frise.sameHour(d, r.cursor, r.now, r.off)) }
  return remember { { d: Long -> choose(d) } }
}

/** The hour chosen over the frise of its day, [held] together: the page keeps the first in sight while it goes down along the second. */
@Composable
private fun DayFrise(r: DayReading, onChoose: (Long, Long?) -> Unit, held: @Composable (@Composable (Modifier) -> Unit, @Composable () -> Unit) -> Unit) {
  if (r.dayWind != null && !r.far) Text(r.dayWind, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
  val at = r.hours[r.c]
  val label = Words.hourCell(r.read.weather, r.read.timeUtc, r.off)
  // A day with no hour at all has nothing to read by the hour.
  if (r.hasWeather || r.seaRows || r.warningRows > 0 || r.isToday)
    held({ if (r.hasWeather || r.warningRows > 0) Readout(r.read, Vigil.at(r.live, at.timeUtc), Vigil.rest(r.report), r.warningRows, r.vigilNow, r.now, r.off, r.far, r.hasWeather, it, r.radar) }) {
      FriseCard(r.hours, r.c, today = r.isToday, spot = r.spot, seaRows = r.seaRows, report = r.report, offsetS = r.off, dayWind = r.dayWind.takeIf { r.far }, label = label, dry = r.dry) {
        onChoose(r.shown, r.start + it * 3600L)
      }
    }
}

/** The scroll of the page a content is on ([SkyPage], the tabs), for what stays in sight on it ([Pinned]); null without one. */
internal val LocalPageScroll = staticCompositionLocalOf<ScrollState?> { null }

/**
 * [head] over [body], held under the clock of the phone while the page scrolls along the body and pushed away by its end ([held]). The head
 * is given an opaque ground: the body passes under it.
 */
@Composable
internal fun Pinned(head: @Composable (Modifier) -> Unit, body: @Composable () -> Unit) {
  val scroll = LocalPageScroll.current
  val bar = WindowInsets.safeDrawing.getTop(LocalDensity.current)
  // Where the block starts in the page and the heights, in px: known once laid out, the same at every scroll.
  var top by remember { mutableIntStateOf(Int.MAX_VALUE) }
  var whole by remember { mutableIntStateOf(0) }
  var tall by remember { mutableIntStateOf(0) }
  fun at() = if (scroll == null || top == Int.MAX_VALUE) Held(0, 0) else held(scroll.value, top, bar, whole, tall)
  val ground = VigieColors.palette.grounds.first()
  val side = LocalBleed.current
  Column(
    Modifier.onGloballyPositioned {
      if (scroll != null) top = it.positionInRoot().y.roundToInt() + scroll.value
      whole = it.size.height
    },
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    head(
      Modifier.zIndex(1f)
        .onSizeChanged { tall = it.height }
        .offset { IntOffset(0, at().down) }
        // From edge to edge, and up to the top of the screen once held: nothing of the frise shows over it.
        .drawBehind {
          val up = at().up
          drawRect(ground, Offset(-side.toPx(), -up.toFloat()), Size(size.width + 2 * side.toPx(), size.height + up))
        }
        // A touch on it stays on it: without this the frise that passes under would take it and move the hour.
        .pointerInput(Unit) {}
    )
    body()
  }
}

/** A swipe of 48 dp or more to the right calls [previous], to the left [next]. */
@Composable
private fun Modifier.daySwipe(previous: () -> Unit, next: () -> Unit): Modifier {
  val back by rememberUpdatedState(previous)
  val on by rememberUpdatedState(next)
  return pointerInput(Unit) {
    var dx = 0f
    detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = { if (abs(dx) >= 48.dp.toPx()) if (dx > 0) back() else on() }) { change, d ->
      change.consume()
      dx += d
    }
  }
}

/** « ‹ Mercredi 23 décembre › »: the day shown, between the day before and the day after. */
@Composable
private fun DayTitle(day: Long, days: List<Long>, goTo: (Long) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    DayArrow(stringResource(R.string.day_previous), left = true, on = day > days.first()) { goTo(day - 1) }
    Text(
      Words.dayTitle(day),
      color = VigieColors.Text,
      style = MaterialTheme.typography.titleLarge,
      textAlign = TextAlign.Center,
      modifier = Modifier.weight(1f).semantics { heading() },
    )
    DayArrow(stringResource(R.string.day_next), left = false, on = day < days.last()) { goTo(day + 1) }
  }
}

@Composable
private fun DayArrow(label: String, left: Boolean, on: Boolean, onClick: () -> Unit) {
  Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
    if (on)
      Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
      ) {
        Icon(painterResource(R.drawable.ic_chevron), label, tint = VigieColors.Text, modifier = Modifier.size(24.dp).rotate(if (left) 180f else 0f))
      }
  }
}

/** The width of a day of the band, and the gap between two (dp). */
private const val BAND_DAY = 56
private const val BAND_GAP = 4

/** The days that can be opened, each with its icon, its highest and its lowest; the one shown ringed in green and brought into sight. */
@Composable
private fun DayBand(days: List<Long>, shown: Long, today: Long, daily: Map<Long, Day>, goTo: (Long) -> Unit) {
  val pal = BoardPalette.current
  val scroll = rememberScrollState()
  val density = LocalDensity.current
  val out = LocalBleed.current
  val at = days.indexOf(shown)
  LaunchedEffect(at, scroll.maxValue) {
    // The middle of the day in the middle of the band, which goes past its column on both sides.
    val middle = with(density) { (out + ((BAND_DAY + BAND_GAP) * at + BAND_DAY / 2).dp).roundToPx() }
    if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.animateScrollTo((middle - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue))
  }
  // On the Accueil, a swipe past the last day would show the next place.
  val edge = remember(scroll) { StripEdge { scroll.maxValue > 0 } }
  Row(Modifier.bleed(out).fillMaxWidth().nestedScroll(edge).horizontalScroll(scroll).padding(horizontal = out), horizontalArrangement = Arrangement.spacedBy(BAND_GAP.dp)) {
    days.forEach { d ->
      val on = d == shown
      val day = daily[d]
      val shape = RoundedCornerShape(12.dp)
      val words = Words.dayCell(d, day, day?.lowC, day?.highC)
      Column(
        Modifier.width(BAND_DAY.dp)
          .background(VigieColors.Ink.copy(alpha = 0.05f), shape)
          .chosenMark(on, shape, rest = Color.Transparent)
          .clickable { goTo(d) }
          .clearAndSetSemantics {
            contentDescription = words
            selected = on
            role = Role.Tab
            onClick {
              goTo(d)
              true
            }
          }
          .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
      ) {
        Text(if (d == today) HomeBoard.todayShort() else "${HomeBoard.dayName(d)} ${HomeBoard.dayOfMonth(d)}", color = if (on) pal.chosenInk else pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1)
        if (day?.code != null) DayIcon(HomeBoard.wmoKind(day.code), day.iconUnsure, 28.dp, pal) else Spacer(Modifier.size(28.dp))
        Text(day?.highC?.let(Words::degrees) ?: " ", color = pal.temperature(day?.highC), fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1)
        Text(day?.lowC?.let(Words::degrees) ?: " ", color = pal.temperature(day?.lowC), fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 1)
      }
    }
  }
}

/**
 * The foot of a day: sunrise, sunset and the length of the day, the moon, the highest UV, the hours of sunshine; what is not known (no
 * sunrise in the polar night) is left out. [nowUtc]: the time, for today (the moon as the Accueil says it), else noon.
 */
@Composable
private fun DayFoot(p: PointNow, day: Long, nowUtc: Long?, daily: Day?) {
  val off = p.utcOffsetS
  val noon = day * 86_400L - off + 43_200L
  val sun = remember(p.lat, p.lon, off, day) { HomeBoard.sunDay(p, noon) }
  val moon = HomeBoard.moonPhase(nowUtc ?: noon)
  Glass(padding = 14.dp) {
    if (sun != null) Row(Modifier.fillMaxWidth()) {
      FootCell(stringResource(R.string.day_rise), sun.rise?.let { Words.clock(it, off) }, Modifier.weight(1f))
      FootCell(stringResource(R.string.day_set), sun.set?.let { Words.clock(it, off) }, Modifier.weight(1f))
      FootCell(stringResource(R.string.day_length), sun.len?.let(HomeBoard::dayLength), Modifier.weight(1.2f))
    }
    Row(Modifier.fillMaxWidth()) {
      FootCell(stringResource(R.string.day_sun), daily?.sunshineH?.let { HomeBoard.sunHoursText(it, false) }, Modifier.weight(1f))
      FootCell(stringResource(R.string.day_uv), daily?.uvMax?.roundToInt()?.toString(), Modifier.weight(1f))
      FootCell(stringResource(R.string.day_moon), "${(moon.lit * 100).roundToInt()}\u00a0%", Modifier.weight(1.2f), HomeBoard.moonWords(moon).second)
    }
  }
}

@Composable
private fun FootCell(name: String, value: String?, modifier: Modifier, more: String? = null) {
  if (value == null) return Spacer(modifier)
  Column(modifier.semantics(mergeDescendants = true) {}) {
    Text(name.uppercase(Locale.FRENCH), color = VigieColors.Text3, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(value, color = VigieColors.Text, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
    if (more != null) Text(more, color = VigieColors.Text2, style = MaterialTheme.typography.labelMedium, maxLines = 1)
  }
}

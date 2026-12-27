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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import fr.auxfilsdesidees.vigie.DayPage
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.Day
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.DetailsBoard
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcon
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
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
        TextButton(onClick = viewModel::refresh) { Text(stringResource(R.string.retry), color = VigieColors.Accent) }
      }
      is HomeState.Ready -> {
        val read = readNote(state)
        if (read.ownLine && read.text.isNotEmpty()) Text(read.text, color = read.color, style = MaterialTheme.typography.labelMedium)
        DayView(state, followsSpots = place.spots.isNotEmpty(), day = day, hourUtc = hour) { d, h ->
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
 * A swipe on the date and the sentence changes the day, never one on the frise, which moves the hour.
 */
@Composable
internal fun DayView(state: HomeState.Ready, followsSpots: Boolean, day: Long?, hourUtc: Long?, onChoose: (Long, Long?) -> Unit) {
  val snap = state.snapshot
  val p = snap.point
  val spot = snap.favourite
  val off = p.utcOffsetS
  val wallNowUtc = rememberWallNowUtc()
  // The phone's clock, as the Accueil's: a copy read hours ago starts at the hour it is, not at the hour of its read (that one
  // stays in the head of the page). The frise is worked out again when the hour turns, not each minute.
  val friseNow = Frise.now(wallNowUtc, p)
  val now = friseNow.utc
  val today = Words.dayKey(now, off)
  val days = remember(p, friseNow.key) { Frise.days(p, now) }
  // A day gone by, or further than what is served now: the nearest one there is.
  val shown = (day ?: today).coerceIn(days.first(), days.last())
  val start = Frise.start(shown, now, off)
  val cursor = Frise.cursor(shown, hourUtc, now, off)
  val byHour = remember(p) { Frise.hourly(p) }
  val hours = remember(byHour, spot, start) { Frise.window(start, byHour, spot) }
  val c = ((cursor - start) / 3600).toInt()
  val daily =
    remember(p, friseNow.key) {
      p.days.mapNotNull { d ->
        val key = HomeBoard.dayOf(d.date) ?: return@mapNotNull null
        key to (Frise.extremes(key, byHour, now, off)?.let { (lo, hi) -> d.copy(tminC = lo, tmaxC = hi) } ?: d)
      }.toMap()
    }

  val vigilNow = Vigil.effectiveNowUtc(wallNowUtc, Vigil.referenceServerUtc(snap), snap.fetchedAtUtc)
  val stale = Vigil.isStale(snap, vigilNow, state.error != null)
  val report = remember(snap, vigilNow, stale) { Vigil.report(snap.vigilances, vigilNow, stale) }
  val live = report.view.live
  val warningRows = remember(live, start) { hours.maxOf { Vigil.at(live, it.timeUtc).size } }

  val choose by rememberUpdatedState { d: Long -> if (d != shown && d in days) onChoose(d, if (shown == today && cursor == start) null else Frise.sameHour(d, cursor, now, off)) }
  // One and the same at every hour chosen: the band of the days is then left alone while the finger slides on the frise.
  val goTo = remember { { d: Long -> choose(d) } }
  Column(Modifier.daySwipe({ goTo(shown - 1) }, { goTo(shown + 1) }), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    DayTitle(shown, days, goTo)
  }
  DayBand(days, shown, today, daily, goTo)
  val sentence =
    if (shown == today) PageWords.nextHours(p, now) ?: daily[shown]?.let(Words::daySentence)
    else Words.wholeDay(hours.map { it.weather }, off, daily[shown]?.rainProbabilityPct) ?: daily[shown]?.let(Words::daySentence)
  PageSentence(sentence, Modifier.daySwipe({ goTo(shown - 1) }, { goTo(shown + 1) }))

  // No spot followed at the place: the rows of the sea (tide, coast, activities) would only say « non lue », so they go; they go too
  // on a day the sea is not worked out for yet.
  val seaFar = spot != null && !Frise.seaCovers(start, spot)
  val seaRows = (spot != null || followsSpots) && !seaFar && (spot != null || shown == today)
  val hasWeather = hours.any { it.weather != null }
  val far = hasWeather && hours.none { it.weather?.windKmh != null }
  // The wind of the day: in the frise when no hour has one, over it when some have none, or a stronger one would be kept silent.
  val dayWind = if (shown == today || Frise.windWhole(hours)) null else Words.dayWind(daily[shown], far = far || !hasWeather, hours = hours.map { it.weather })
  if (dayWind != null && !far) Text(dayWind, color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
  val label = Words.hourCell(hours[c].weather, hours[c].timeUtc, off)
  // The rain the radar sees goes before the forecast of the hour under way: its rate, and the sky of now where the forecast had a dry one.
  val under = hours[c].timeUtc <= now && now < hours[c].timeUtc + 3600
  val radar = p.rainSoon?.takeIf { it.measuredNow(wallNowUtc) == true }?.radarRate
  val raining = radar.takeIf { under }
  // The whole frise is said dry when each of its hours is, the day not being likelier wet than dry, and no rain seen now.
  val dry =
    (shown != today || radar == null) &&
      HomeBoard.dayRain(0.0, daily[shown]?.rainProbabilityPct.takeIf { shown != today }) == HomeBoard.RainWord.Dry &&
      hours.all { h -> HomeBoard.hourRain(h.weather?.rainMm, h.weather?.rainProbabilityPct) == HomeBoard.RainWord.Dry }
  val read = hours[c].let { h -> if (raining != null && (h.weather?.weatherCode ?: 0) < 51 && (p.weatherCode ?: 0) >= 51) h.copy(weather = h.weather?.copy(weatherCode = p.weatherCode)) else h }
  // The hour chosen stays in sight while the page goes down along the frise. A day with no hour at all has nothing to read by the hour.
  if (hasWeather || seaRows || warningRows > 0 || shown == today)
    Pinned({ if (hasWeather || warningRows > 0) Readout(read, Vigil.at(live, hours[c].timeUtc), warningRows, now, off, far, hasWeather, it, raining) }) {
      FriseCard(hours, c, today = shown == today, spot = spot, seaRows = seaRows, report = report, offsetS = off, dayWind = dayWind.takeIf { far }, label = label, dry = dry) {
        onChoose(shown, start + it * 3600L)
      }
    }
  if (seaRows) SeaReadout(hours[c], spot, off)
  DayFoot(p, shown, if (shown == today) now else null, daily[shown])
  when {
    seaFar -> Mention(stringResource(R.string.day_sea_far))
    spot != null -> Mention(stringResource(R.string.hours_drag, spot.name))
    followsSpots -> Mention(stringResource(R.string.hours_sea_unread))
    else -> Mention(stringResource(R.string.hours_no_spot))
  }
  if (hasWeather && p.provider != null) Credits(stringResource(R.string.credits_weather, p.provider))
  // The image counts for the next 4 hours at most: a later day owes it nothing.
  if (hasWeather && start < now + 4 * 3600) DetailsBoard.cloudCredit(p.weatherAttribution)?.let { Credits(it) }
  if (seaRows && spot != null) Credits(stringResource(R.string.credits_sea))
  if (live.isNotEmpty()) Credits(stringResource(R.string.credits_vigil, Vigil.issuers(live)))
}

/** The scroll of the page a content is on ([SkyPage], the tabs), for what stays in sight on it ([Pinned]); null without one. */
internal val LocalPageScroll = staticCompositionLocalOf<ScrollState?> { null }

/**
 * [head] over [body], held under the status bar while the page scrolls along the body and pushed away by its end. The head is given an
 * opaque ground: the body passes under it.
 */
@Composable
internal fun Pinned(head: @Composable (Modifier) -> Unit, body: @Composable () -> Unit) {
  val scroll = LocalPageScroll.current
  val bar = WindowInsets.safeDrawing.getTop(LocalDensity.current)
  // Where the block starts in the page and the heights, in px: known once laid out, the same at every scroll.
  var top by remember { mutableIntStateOf(Int.MAX_VALUE) }
  var whole by remember { mutableIntStateOf(0) }
  var held by remember { mutableIntStateOf(0) }
  Column(
    Modifier.onGloballyPositioned {
      if (scroll != null) top = it.positionInRoot().y.roundToInt() + scroll.value
      whole = it.size.height
    },
    verticalArrangement = Arrangement.spacedBy(10.dp),
  ) {
    head(
      Modifier.zIndex(1f)
        .onSizeChanged { held = it.height }
        .offset { IntOffset(0, if (scroll == null || top == Int.MAX_VALUE) 0 else (scroll.value + bar - top).coerceIn(0, maxOf(0, whole - held))) }
        .background(VigieColors.palette.grounds.first(), RoundedCornerShape(22.dp))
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
  val at = days.indexOf(shown)
  LaunchedEffect(at, scroll.maxValue) {
    // The middle of the day in the middle of the band.
    val middle = with(density) { ((BAND_DAY + BAND_GAP) * at + BAND_DAY / 2).dp.roundToPx() }
    if (scroll.maxValue in 1 until Int.MAX_VALUE) scroll.animateScrollTo((middle - scroll.viewportSize / 2).coerceIn(0, scroll.maxValue))
  }
  Row(Modifier.fillMaxWidth().horizontalScroll(scroll), horizontalArrangement = Arrangement.spacedBy(BAND_GAP.dp)) {
    days.forEach { d ->
      val on = d == shown
      val day = daily[d]
      val shape = RoundedCornerShape(12.dp)
      val words = Words.dayCell(d, day)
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
        if (day?.code != null) FamilyIcon(HomeBoard.wmoKind(day.code), 28.dp, pal) else Spacer(Modifier.size(28.dp))
        Text(day?.tmaxC?.let(Words::degrees) ?: " ", color = pal.temperature(day?.tmaxC), fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1)
        Text(day?.tminC?.let(Words::degrees) ?: " ", color = pal.temperature(day?.tminC), fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 1)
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

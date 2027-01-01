package fr.auxfilsdesidees.vigie.ui.runs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunColour
import fr.auxfilsdesidees.vigie.data.RunRule
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.data.RunsMap
import fr.auxfilsdesidees.vigie.data.RunsPlan
import fr.auxfilsdesidees.vigie.data.RunsWeather
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.Cover
import fr.auxfilsdesidees.vigie.ui.CoverChips
import fr.auxfilsdesidees.vigie.ui.CoverPage
import fr.auxfilsdesidees.vigie.ui.CoverSize
import fr.auxfilsdesidees.vigie.ui.LocalPageScroll
import fr.auxfilsdesidees.vigie.ui.LocalPageShown
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SkiReads
import fr.auxfilsdesidees.vigie.ui.board.SkiRest
import fr.auxfilsdesidees.vigie.ui.board.SnowAlertButton
import fr.auxfilsdesidees.vigie.ui.board.SnowButton
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.nearbyTone
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainOfRuns
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object RunsPages {
  /** From November to April, a page of runs is shown before the snow is known, or when it cannot be read. */
  private val WINTER = setOf(11, 12, 1, 2, 3, 4)

  /** Under it (cm), at the highest level of the model, the area has no runs to speak of. */
  private const val LEAST_CM = 5.0

  /** A page too low for a mountain with its runs keeps the other one. */
  private const val LEAST_HIGH = 400f

  fun fits(size: CoverSize): Boolean = !size.beside && size.h >= LEAST_HIGH

  /** Whether there is snow to ski on: the model's word, else the season's. */
  fun snowy(snow: SnowDepth?, now: Long, offsetS: Int): Boolean =
    snow?.levels?.takeIf { it.isNotEmpty() }?.let { all -> all.maxOf { it.depthCm } >= LEAST_CM } ?: (HomeBoard.civil(HomeBoard.localDay(now, offsetS)).second in WINTER)

  /** The hours the page offers: those the lifts run at, from that of now on. */
  fun offered(hours: List<RunsHour>, now: Long): List<RunsHour> = hours.filter { it.local in RunRule.SKIED && it.ts >= MountainSection.hourFrom(now) }
}

/**
 * The page of a ski area whose runs the app has, under the same head as the others: the whole mountain with its runs, those to choose and those to avoid at the
 * hour; under it the days, the sum of the one shown, the mountain cut through and the runs side by side; a run touched, its side of the mountain closer, then itself cut through.
 * One day and one hour lead it all. The bulletin and the rest of the page of an area ([SkiRest]) are folded at its foot.
 */
@Composable
internal fun RunsPage(
  size: CoverSize,
  place: MountainOfRuns,
  map: RunsMap,
  onFailed: () -> Unit,
  area: SkiArea,
  footM: Int,
  topM: Int,
  reads: SkiReads,
  foot: PointNow,
  chips: List<String>,
  selected: Int,
  onSelect: (Int) -> Unit,
  star: BeachStar,
  now: Long,
  snowAlert: SnowButton?,
  onBulletin: (String) -> Unit,
  head: @Composable (hour: String?) -> Unit,
) {
  val pal = BoardPalette.current
  val top = reads.top
  val off = top.utcOffsetS
  val hours = remember(top, foot, now) { RunsWords.hours(top, foot, now) }
  val offered = remember(hours, now) { RunsPages.offered(hours, now) }

  var chosen by rememberSaveable(area.id) { mutableStateOf<Long?>(null) }
  // Without a choice, now; from 17:00, when the day has nothing left to advise on, and at night, the first hour of the next one.
  val at = chosen?.takeIf { it >= MountainSection.hourFrom(now) } ?: (offered.firstOrNull { it.local in RunRule.TABLE } ?: offered.firstOrNull())?.ts
  val index = SeaBoard.ribbonIndex(MountainSection.ribbonHours(reads.hours, now), at)
  val h = reads.hours[index]
  val ts = MountainSection.hourFrom(h.ts)
  val hour = hours.firstOrNull { it.ts == ts }
  val future = index > 0

  val snow = reads.snow
  val levels = snow?.levels.orEmpty() + reads.snowBelow?.levels.orEmpty()
  val fallen = top.days.mapNotNull { d -> HomeBoard.dayOf(d.date)?.let { day -> d.snowfallCm?.let { day to it } } }.toMap()
  val weather = remember(hours, levels, fallen, reads.sides, reads.bulletin?.air) { RunsWeather(topM, footM, hours, levels, fallen, reads.sides, reads.bulletin?.air.orEmpty()) }
  val from = MountainSection.hourFrom(now)
  // Worked out again with what it is made of, not with each minute that passes. The snow can take half a minute to come: the rest does not wait for it.
  val plan by
    produceState<RunsPlan?>(null, map, hours.map { listOf(it.ts, it.top, it.foot) }, levels, fallen, reads.sides, reads.bulletin?.air, reads.snowWaiting) {
      if (reads.snowWaiting) delay(SNOW_WAIT_MS)
      value = withContext(Dispatchers.Default) { RunRule.plan(map, weather, from) }
    }
  val advice = plan?.hours?.get(ts)
  val danger = reads.bulletin?.takeIf { MountainSection.bulletinUntil(it, h.ts, now, off) == null }?.let { NearbyBoard.areaLevel(area, it) }

  val fromM = DrawnScenes.snowFromM(snow, reads.snowBelow)
  val ask = if (reads.snowWaiting) null else SceneAsk(DrawnScenes.instant(h.ts, now), off, DrawnScenes.mountainWeather(foot, h, true, footM, topM, place.villageM, now), snowFromM = fromM)

  val scope = rememberCoroutineScope()
  val state = remember(area.id) { RunsState(scope) }
  val shown = LocalPageShown.current
  val scroll = LocalPageScroll.current
  var framing by remember { mutableStateOf<RunsFraming?>(null) }
  var keptRun by rememberSaveable(area.id) { mutableStateOf<String?>(null) }
  val choose = { run: Run, others: List<Run> ->
    framing?.let { f ->
      state.choose(run, map, f, others)
      keptRun = run.id
      // Chosen in a list under it, the mountain comes back in sight.
      if (scroll != null && scroll.value > 0) scope.launch { scroll.animateScrollTo(0) }
    }
    Unit
  }
  val back = {
    framing?.let(state::back)
    Unit
  }
  LaunchedEffect(state.side == null) { if (state.side == null && state.cam != null) keptRun = null }
  // The phone was turned, or the page comes back: as it was.
  LaunchedEffect(framing) {
    val f = framing ?: return@LaunchedEffect
    map.runs.firstOrNull { it.id == keptRun }?.let { state.restore(it, map, f) }
  }
  BackHandler(enabled = state.side != null && shown, onBack = back)

  val density = LocalDensity.current.density
  var pictureTop by remember { mutableFloatStateOf(0f) }
  var wordsFoot by remember { mutableFloatStateOf(0f) }
  val run = state.run.takeIf { state.side != null }

  CoverPage(
    size,
    veil = ask?.let { Cover.veil(it, area.lat, area.lon, mountain = true) } ?: Cover.WAITING_VEIL,
    picture = { high, room ->
      val scale = min(high / room.height.toFloat(), size.w / RunsFraming.RUNS_WIDTH).coerceAtLeast(size.w / WIDEST)
      // On a narrow phone every run is on the picture: smaller, with more sky over it.
      val own = if (scale * room.height.toFloat() >= high - 0.5f) room else Room(high / scale - (room.height - room.sky), room.foot)
      val topDp = ((wordsFoot - pictureTop) / density).coerceAtLeast(0f)
      val made = remember(size, high, scale, own, topDp.toInt()) { RunsFraming(size.w, high, scale, own.sky.toFloat() * scale, topDp) }
      LaunchedEffect(made, wordsFoot > 0) { if (wordsFoot > 0) framing = made }
      Box(Modifier.onGloballyPositioned { pictureTop = it.positionInRoot().y }) {
        RunsMapView(
          place,
          map,
          state,
          made,
          ask,
          DrawnScenes.aria(place, "${MountainSection.whenLabel(h, now, off)} · ${DrawnScenes.mountainWords(h, true)}"),
          advice,
          high,
          own,
          shown,
          choose,
          onFailed,
        )
      }
    },
    words = {
      head(if (future) MountainSection.whenLabel(h, now, off) else null)
      reads.notes.forEach { Text(it, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
      Spacer(Modifier.height(8.dp))
      Box(Modifier.fillMaxWidth().heightIn(min = 44.dp).onGloballyPositioned { wordsFoot = it.positionInRoot().y + it.size.height }, contentAlignment = Alignment.CenterStart) {
        val side = state.side
        if (side == null) CoverChips(chips, selected, star, onSelect) else BackRow(side.name, back)
      }
    },
    weather = { EndsRow(h, hour?.let(weather::ridge), Modifier.graphicsLayer { alpha = 1 - state.closer }) },
    answer = null,
    figures = {},
  ) {
    ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
      BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth.value
        val p = plan
        val dayOf = hour?.day ?: HomeBoard.localDay(ts, off)
        val day = p?.days?.get(dayOf)?.takeIf { it.hours.isNotEmpty() }
        val pickHour = { t: Long -> chosen = t }
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
          // Over the whole width of a phone; on a tablet, no larger than its words need.
          val cut = if (w.dp > CUT_MOST) Modifier.align(Alignment.CenterHorizontally).width(CUT_MOST).clip(RoundedCornerShape(16.dp)) else Modifier.bleed()
          if (run != null) {
            RunHead(run, map, state.others, pal) { choose(it, emptyList()) }
            if (hour != null) RunCut(run, p?.covers?.get(run), weather, hour, advice?.all?.get(run), now, cut)
          }
          DaysRow(top, offered, weather, dayOf, off, ts, pal, pickHour)
          if (run == null) {
            Legend(advice != null, pal)
            if (p != null && day != null && hour != null) {
              DayBrief(weather, p, day, hour, reads, danger, map, now, off, pal, onRun = { choose(it, emptyList()) })
              LiveLink(area.id, pal)
            } else if (hour != null) DangerRow(reads, danger, hour, off, pal)
            if (levels.isEmpty()) NoSnow(reads.snowWaiting, pal)
            if (hour != null) {
              MountainCut(weather, hour, now, area.lat, area.lon, cut)
              HoursChart(weather, offered, hour, null, p, pal, Modifier.bleed(), pickHour)
              SnowToFall(weather, hour, null, now, off, pal)
            }
            if (p != null && advice != null && day != null && hour != null) {
              RunsTable(area.id, map, p, day, advice, hour, reads.snowWaiting, pal, onHour = pickHour) { choose(it, emptyList()) }
            } else if (p != null) Text(Lang.pick("Conseils par piste de 9 h à 17 h.", "Advice for each run from 9:00 to 17:00."), color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Medium)
            Terms(pal)
            snowAlert?.let { SnowAlertButton(it) }
            Folded(Lang.pick("Bulletin d’avalanche, heures et jours", "Avalanche bulletin, hours and days"), pal) { SkiRest(area, top, foot, foot, reads.bulletin, onBulletin, now, w, pal, snow, reads.hours) }
          } else {
            if (hour != null) {
              HoursChart(weather, offered, hour, run, p, pal, Modifier.bleed(), pickHour)
              SunLegend(pal)
              SnowToFall(weather, hour, run, now, off, pal)
            }
            if (levels.isEmpty()) NoSnow(reads.snowWaiting, pal)
            if (p != null && day != null) RunTimeBox(run, p, day, pal)
            if (hour != null) DangerRow(reads, danger, hour, off, pal)
            Terms(pal)
          }
          SnowSource(snow, reads.sides.isNotEmpty(), now, off, pal)
          Text(RunsWords.credit(), color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium)
        }
      }
    }
  }
}

/** How long the page waits for the snow before it says what it can without it. */
private const val SNOW_WAIT_MS = 1500L

/** The widest a picture of the mountain cut through is. */
private val CUT_MOST = 480.dp

/** The points past which the land of a drawing would end inside the picture. */
private const val WIDEST = 700f

/** « ‹ Toute la montagne », white over the drawing, and the side on show. */
@Composable
private fun BackRow(side: String, onBack: () -> Unit) {
  val shape = RoundedCornerShape(50)
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(
      Modifier.heightIn(min = 44.dp).clip(shape).background(Color.White).clickable(role = Role.Button, onClick = onBack).padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(painterResource(R.drawable.ic_chevron), null, tint = RunsInk.Night, modifier = Modifier.size(24.dp).rotate(180f))
      Text(RunsWords.whole(), color = RunsInk.Night, fontSize = fs(15f), fontWeight = FontWeight.Bold, style = LocalTextStyle.current.copy(shadow = null))
    }
    Text(side, fontSize = fs(16f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

/** The weather of the two ends, in one line: the mountain has the room. */
@Composable
private fun EndsRow(h: MountainSection.Hour, ridge: Pair<Double, Boolean>?, modifier: Modifier) {
  FlowRow(modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    @Composable
    fun end(value: String, words: String) =
      Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(value, Modifier.alignByBaseline(), fontSize = fs(19f), fontWeight = FontWeight.Bold)
        Text(words, Modifier.alignByBaseline(), fontSize = fs(14f), fontWeight = FontWeight.Medium)
      }
    h.topC?.let { end(Units.deg(it), Lang.pick("en haut", "on top")) }
    h.footC?.let { end(Units.deg(it), Lang.pick("en bas", "at the base")) }
    // The same wind as under the mountain: that of the avalanche bulletin where it is the stronger, to 5 km/h as it gives it.
    if (ridge?.second == true) end(Units.speed(RunsBrief.fives(ridge.first)), Lang.pick("vent en haut", "wind on top"))
    else h.gustKmh?.let { end(Units.speed(it), Lang.pick("rafales en haut", "gusts on top")) }
  }
}

@Composable
internal fun ColourDot(c: RunColour, size: Dp) = Box(Modifier.size(size).background(RunsInk.of(c), CircleShape).border(1.5.dp, Color.White, CircleShape))

/** The run chosen: its name, what it is, the one before and the one after it, and those the finger may have meant. */
@Composable
private fun RunHead(run: Run, map: RunsMap, others: List<Run>, pal: BoardPalette, onRun: (Run) -> Unit) {
  // From the left of the drawing to its right.
  val around = remember(map, run.view) { map.runs.filter { it.view == run.view }.sortedBy { Box.of(it.lines).x0 } }
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    ColourDot(run.colour, 22.dp)
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
      Text(run.name, color = pal.text, fontSize = fs(20f), fontWeight = FontWeight.Bold)
      Text(RunsWords.short(run, map.view(run.view).name), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    }
    for ((step, label) in listOf(-1 to Lang.pick("Piste d’avant", "Previous run"), 1 to Lang.pick("Piste d’après", "Next run")))
      Box(
        Modifier.size(44.dp).clip(CircleShape).border(1.5.dp, pal.rule, CircleShape).clickable(role = Role.Button) { onRun(around[Math.floorMod(around.indexOf(run) + step, around.size)]) },
        contentAlignment = Alignment.Center,
      ) {
        Icon(painterResource(R.drawable.ic_chevron), label, tint = pal.text, modifier = Modifier.size(22.dp).rotate(if (step < 0) 180f else 0f))
      }
  }
  if (others.isNotEmpty())
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp), itemVerticalAlignment = Alignment.CenterVertically) {
      Text(Lang.pick("ou", "or"), color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Medium)
      for (other in others)
        Row(
          Modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(50)).border(1.5.dp, pal.rule, RoundedCornerShape(50)).clickable(role = Role.Button) { onRun(other) }.padding(horizontal = 12.dp, vertical = 6.dp),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
          ColourDot(other.colour, 13.dp)
          Text(other.name, color = pal.text, fontSize = fs(14f), fontWeight = FontWeight.SemiBold)
        }
    }
}

/** What the lines over the mountain say. */
@Composable
private fun Legend(advised: Boolean, pal: BoardPalette) {
  @Composable
  fun entry(words: String, sign: @Composable () -> Unit) =
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
      sign()
      Text(words, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    }
  @Composable
  fun stroke(good: Boolean) =
    Canvas(Modifier.size(30.dp, 14.dp)) {
      val from = Offset(7.dp.toPx(), size.height / 2)
      val to = Offset(size.width - 7.dp.toPx(), size.height / 2)
      fun line(c: Color, w: Float, dash: PathEffect? = null) = drawLine(c, from, to, w.dp.toPx(), StrokeCap.Round, dash)
      if (good) line(RunsInk.Gold, 11f) else line(pal.t4, 7f)
      line(Color.White, 5.5f)
      line(RunsInk.of(RunColour.Blue), 2.8f, if (good) null else PathEffect.dashPathEffect(floatArrayOf(1.5.dp.toPx(), 5.dp.toPx())))
    }
  FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    if (advised) {
      entry(Lang.pick("à privilégier", "to choose")) { stroke(true) }
      entry(Lang.pick("à éviter", "to avoid")) { stroke(false) }
    }
    entry(Lang.pick("difficulté", "difficulty")) {
      Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) { for (c in listOf(RunColour.Green, RunColour.Blue, RunColour.Red, RunColour.Black)) ColourDot(c, 12.dp) }
    }
  }
}

@Composable
private fun DangerRow(reads: SkiReads, danger: Int?, hour: RunsHour, offsetS: Int, pal: BoardPalette) {
  val (first, second) = RunsWords.bulletin(reads.bulletin, danger, hour, offsetS, reads.bulletinWaiting, reads.bulletinFailed)
  val ink = danger?.let { pal.nearbyTone(HomeBoard.avalancheTone(it)) } ?: pal.t3
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.5.dp, ink, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 9.dp).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(danger?.toString() ?: if (reads.bulletinWaiting) "…" else "?", color = ink, fontSize = fs(26f), fontWeight = FontWeight.Bold)
    Column {
      Text(first, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold)
      Text(second, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    }
  }
}

@Composable
private fun NoSnow(waiting: Boolean, pal: BoardPalette) = Text(RunsWords.noSnow(waiting), color = pal.text, fontSize = fs(14f), fontWeight = FontWeight.SemiBold, lineHeight = 1.3.em)

/** What the advice is not, said in one place and folded. */
@Composable
private fun Terms(pal: BoardPalette) {
  var open by rememberSaveable { mutableStateOf(false) }
  Column {
    Box(Modifier.heightIn(min = 40.dp).clickable(role = Role.Button) { open = !open }, contentAlignment = Alignment.CenterStart) {
      Text(Lang.pick("Ce que valent ces conseils", "What this advice is worth"), color = pal.accent, fontSize = fs(13f), fontWeight = FontWeight.Bold)
    }
    if (open) Text(RunsWords.terms(), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
  }
}

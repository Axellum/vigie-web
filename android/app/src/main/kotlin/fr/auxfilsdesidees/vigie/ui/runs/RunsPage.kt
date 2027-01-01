package fr.auxfilsdesidees.vigie.ui.runs

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import fr.auxfilsdesidees.vigie.data.RunVerdict
import fr.auxfilsdesidees.vigie.data.RunsAdvice
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.data.RunsMap
import fr.auxfilsdesidees.vigie.data.RunsWeather
import fr.auxfilsdesidees.vigie.data.SkiArea
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.board.BeachStar
import fr.auxfilsdesidees.vigie.ui.Cover
import fr.auxfilsdesidees.vigie.ui.CoverAnswer
import fr.auxfilsdesidees.vigie.ui.CoverChips
import fr.auxfilsdesidees.vigie.ui.CoverFigures
import fr.auxfilsdesidees.vigie.ui.board.CoverGo
import fr.auxfilsdesidees.vigie.ui.CoverPage
import fr.auxfilsdesidees.vigie.ui.CoverSize
import fr.auxfilsdesidees.vigie.ui.LocalPageScroll
import fr.auxfilsdesidees.vigie.ui.LocalPageShown
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcon
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.MountainSection
import fr.auxfilsdesidees.vigie.ui.board.MountainSectionView
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.SeaBoard
import fr.auxfilsdesidees.vigie.ui.board.SectionCover
import fr.auxfilsdesidees.vigie.ui.board.SkiCover
import fr.auxfilsdesidees.vigie.ui.board.SkiReads
import fr.auxfilsdesidees.vigie.ui.board.SkiRest
import fr.auxfilsdesidees.vigie.ui.board.SnowAlertButton
import fr.auxfilsdesidees.vigie.ui.board.SnowButton
import fr.auxfilsdesidees.vigie.ui.board.TilesView
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.nearbyTone
import fr.auxfilsdesidees.vigie.ui.board.parts
import fr.auxfilsdesidees.vigie.ui.scene.DrawnMountain
import fr.auxfilsdesidees.vigie.ui.scene.DrawnScenes
import fr.auxfilsdesidees.vigie.ui.scene.MountainOfRuns
import fr.auxfilsdesidees.vigie.ui.scene.Room
import fr.auxfilsdesidees.vigie.ui.scene.SceneAsk
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.Dispatchers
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
 * hour; a run touched, its side of the mountain closer and what the weather makes of it; then all that the page of an area has ([SkiCoverPage][fr.auxfilsdesidees.vigie.ui.board.SkiCoverPage]).
 */
@Composable
internal fun RunsPage(
  size: CoverSize,
  drawn: DrawnMountain,
  map: RunsMap,
  name: String,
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
  go: CoverGo?,
  now: Long,
  snowAlert: SnowButton?,
  onBulletin: (String) -> Unit,
  head: @Composable (hour: String?) -> Unit,
) {
  val pal = BoardPalette.current
  val top = reads.top
  val off = top.utcOffsetS
  val place = remember(name, drawn) { MountainOfRuns(name, drawn) }
  val hours = remember(top, foot, now) { RunsWords.hours(top, foot, now) }
  val offered = remember(hours, now) { RunsPages.offered(hours, now) }

  var chosen by rememberSaveable(area.id) { mutableStateOf<Long?>(null) }
  // Without a choice, now; at night and in the evening, the first hour the lifts run at.
  val at = chosen?.takeIf { it >= MountainSection.hourFrom(now) } ?: offered.firstOrNull()?.ts
  val index = SeaBoard.ribbonIndex(MountainSection.ribbonHours(reads.hours, now), at)
  val h = reads.hours[index]
  val ts = MountainSection.hourFrom(h.ts)
  val hour = hours.firstOrNull { it.ts == ts }
  val future = index > 0

  val snow = reads.snow
  val levels = snow?.levels.orEmpty() + reads.snowBelow?.levels.orEmpty()
  val fallen = top.days.mapNotNull { d -> HomeBoard.dayOf(d.date)?.let { day -> d.snowfallCm?.let { day to it } } }.toMap()
  // Worked out again with what it is made of, not with each minute that passes.
  val all by
    produceState<Map<Long, RunsAdvice>?>(null, map, hours.map { listOf(it.ts, it.top, it.foot) }, levels, fallen, reads.snowWaiting) {
      if (!reads.snowWaiting) value = withContext(Dispatchers.Default) { RunRule.of(map, RunsWeather(topM, footM, hours, levels, fallen)) }
    }
  val advice = all?.get(ts)
  val danger = reads.bulletin?.takeIf { MountainSection.bulletinUntil(it, h.ts, now, off) == null }?.let { NearbyBoard.areaLevel(area, it) }

  val fromM = DrawnScenes.snowFromM(snow, reads.snowBelow)
  val ask = if (reads.snowWaiting) null else SceneAsk(DrawnScenes.instant(h.ts, now), off, DrawnScenes.mountainWeather(foot, h, true, footM, topM, drawn.villageM, now), snowFromM = fromM)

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
  val told = go?.let { g -> if (!future) g else g.danger()?.takeIf { danger != null } }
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
          name,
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
    weather = { EndsRow(h, Modifier.graphicsLayer { alpha = 1 - state.closer }) },
    answer = null,
    figures = {},
  ) {
    ProvideTextStyle(TextStyle(lineHeight = 1.17.em)) {
      BoxWithConstraints(Modifier.fillMaxWidth()) {
        val w = maxWidth.value
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          if (run != null) RunHead(run, map, advice, danger, state.others, pal) { choose(it, emptyList()) }
          HoursStrip(offered, ts, off, run, all, pal) { chosen = it }
          if (run == null) {
            Legend(advice != null, pal)
            if (hour != null) DangerRow(reads, danger, hour, off, pal)
            if (advice != null) {
              RunList(R.drawable.ic_star, RunsInk.Gold, RunsWords.verdict(RunVerdict.Good, null), advice.chosen, advice, danger, Lang.pick("Aucune ne se détache", "None stands out"), pal) { choose(it, emptyList()) }
              RunList(R.drawable.ic_close, pal.t2, RunsWords.verdict(RunVerdict.Avoid, null), advice.avoided, advice, danger, Lang.pick("Aucune à cette heure", "None at this hour"), pal) { choose(it, emptyList()) }
            } else if (all != null)
              Text(Lang.pick("Conseils par piste de 9 h à 17 h.", "Advice for each run from 9:00 to 17:00."), color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Medium)
            Terms(pal)
            val figures = SkiCover.figures(h, top, snow, now, off)
            ProvideTextStyle(TextStyle(color = Color.White, lineHeight = 1.17.em)) {
              told?.let { CoverAnswer(it.words, it.spoken) }
              CoverFigures(figures)
            }
            // The danger is told above, for the hour shown.
            val sentence = NearbyBoard.areaSentence(area, top, foot, null, now, off, covered = true)
            if (sentence.isNotEmpty()) Text(parts(sentence, pal), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
            snowAlert?.let { SnowAlertButton(it) }
            val under = SectionCover(at, { chosen = it }) { of ->
              TilesView(w, pal) { SkiCover.tiles(of, area, snow, fromM, now, off, figures) }
              Text(NearbyBoard.areaRest(area), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium)
            }
            MountainSectionView(area.id, footM, topM, reads.hours, off, reads.bulletin, snow, now, w, pal, MountainSection.waiting(true, true, false, reads.footFailed), cover = under)
            SkiRest(area, top, foot, foot, reads.bulletin, onBulletin, now, w, pal, snow, reads.hours)
          } else {
            val a = advice?.all?.get(run)
            if (danger != null && danger >= RunsWords.HIGH_DANGER && hour != null) DangerRow(reads, danger, hour, off, pal)
            if (a != null) TilesView(w, pal) { RunsWords.tiles(run, a, hour?.top?.gustKmh) }
            Profile(run, pal)
            Terms(pal)
          }
          Text(RunsWords.credit(), color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium)
        }
      }
    }
  }
}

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
private fun EndsRow(h: MountainSection.Hour, modifier: Modifier) {
  FlowRow(modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
    @Composable
    fun end(value: String, words: String) =
      Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(value, Modifier.alignByBaseline(), fontSize = fs(19f), fontWeight = FontWeight.Bold)
        Text(words, Modifier.alignByBaseline(), fontSize = fs(14f), fontWeight = FontWeight.Medium)
      }
    h.topC?.let { end(Units.deg(it), Lang.pick("en haut", "on top")) }
    h.footC?.let { end(Units.deg(it), Lang.pick("en bas", "at the base")) }
    h.gustKmh?.let { end(Units.speed(it), Lang.pick("rafales en haut", "gusts on top")) }
  }
}

@Composable
private fun ColourDot(c: RunColour, size: Dp) = Box(Modifier.size(size).background(RunsInk.of(c), CircleShape).border(1.5.dp, Color.White, CircleShape))

/** The mark of a verdict: a star, a cross, or a small dot for neither. */
@Composable
private fun Mark(stands: RunVerdict, size: Dp, pal: BoardPalette) {
  when (stands) {
    RunVerdict.Good -> Icon(painterResource(R.drawable.ic_star), null, tint = RunsInk.Gold, modifier = Modifier.size(size))
    RunVerdict.Avoid -> Icon(painterResource(R.drawable.ic_close), null, tint = pal.text, modifier = Modifier.size(size))
    RunVerdict.Fair -> Box(Modifier.size(size), contentAlignment = Alignment.Center) { Box(Modifier.size(size * 0.4f).background(pal.t4, CircleShape)) }
  }
}

/** The run chosen: its name, what it is, the one before and the one after it, those the finger may have meant, and what the weather makes of it. */
@Composable
private fun RunHead(run: Run, map: RunsMap, advice: RunsAdvice?, danger: Int?, others: List<Run>, pal: BoardPalette, onRun: (Run) -> Unit) {
  // From the left of the drawing to its right.
  val around = remember(map, run.view) { map.runs.filter { it.view == run.view }.sortedBy { Box.of(it.lines).x0 } }
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
    ColourDot(run.colour, 22.dp)
    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
      Text(run.name, color = pal.text, fontSize = fs(20f), fontWeight = FontWeight.Bold)
      Text(RunsWords.about(run), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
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
  val a = advice?.all?.get(run)
  if (a != null) {
    val stands = advice.standsOut(run)
    val (ground, ink) =
      when (stands) {
        RunVerdict.Good -> RunsInk.Gold to Color(0xFF241A00)
        RunVerdict.Avoid -> Color(0xFFE6ECF5) to Color(0xFF14233C)
        RunVerdict.Fair -> pal.text.copy(alpha = 0.1f) to pal.text
      }
    FlowRow(
      Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(ground).padding(horizontal = 12.dp, vertical = 9.dp).semantics(mergeDescendants = true) {},
      horizontalArrangement = Arrangement.spacedBy(8.dp),
      itemVerticalAlignment = Alignment.CenterVertically,
    ) {
      if (stands != RunVerdict.Fair) Icon(painterResource(if (stands == RunVerdict.Good) R.drawable.ic_star else R.drawable.ic_close), null, tint = ink, modifier = Modifier.size(18.dp))
      Text(RunsWords.verdict(stands, danger), color = ink, fontSize = fs(16f), fontWeight = FontWeight.Bold)
      Text(RunsWords.why(a, stands, danger), color = ink, fontSize = fs(14f), fontWeight = FontWeight.Medium)
    }
  }
}

/** A day, then the line over its hours: the weather on the summit, or what each hour makes of [run]. A finger slides along them. */
@Composable
private fun HoursStrip(offered: List<RunsHour>, ts: Long, offsetS: Int, run: Run?, all: Map<Long, RunsAdvice>?, pal: BoardPalette, onHour: (Long) -> Unit) {
  if (offered.isEmpty()) return
  val days = offered.groupBy { it.day }
  val day = offered.firstOrNull { it.ts == ts }?.day ?: HomeBoard.localDay(ts, offsetS).takeIf { it in days } ?: days.keys.first()
  val local = Math.floorMod(ts + offsetS, 86_400L).toInt() / 3600
  Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for ((d, of) in days) {
      val on = d == day
      Box(
        Modifier.weight(1f)
          .heightIn(min = 40.dp)
          .clip(RoundedCornerShape(50))
          .background(if (on) pal.accent.copy(alpha = 0.22f) else Color.Transparent)
          .border(1.5.dp, if (on) pal.accent else pal.rule, RoundedCornerShape(50))
          .clickable(role = Role.Tab) { onHour((of.firstOrNull { it.local >= local } ?: of.last()).ts) }
          .semantics { selected = on },
        contentAlignment = Alignment.Center,
      ) {
        Text(RunsWords.day(d), color = pal.text, fontSize = fs(14f), fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
      }
    }
  }
  val hours = days.getValue(day)
  val choose by rememberUpdatedState(onHour)
  Row(
    Modifier.fillMaxWidth().pointerInput(hours.map { it.ts }) {
      detectHorizontalDragGestures { change, _ ->
        change.consume()
        choose(hours[(change.position.x / size.width * hours.size).toInt().coerceIn(hours.indices)].ts)
      }
    }
  ) {
    for (h in hours) {
      val on = h.ts == ts
      val stands = run?.let { r -> all?.get(h.ts)?.takeIf { r in it.all }?.standsOut(r) }
      val said =
        listOfNotNull(HomeBoard.hourOnly(h.ts, offsetS), if (run == null) h.top.tempC?.let { Units.deg(it) + Lang.pick(" en haut", " on top") } else stands?.let { RunsWords.verdict(it, null) }).joinToString(", ")
      Column(
        Modifier.weight(1f)
          .clip(RoundedCornerShape(12.dp))
          .background(if (on) pal.accent.copy(alpha = 0.22f) else Color.Transparent)
          .border(1.5.dp, if (on) pal.accent else Color.Transparent, RoundedCornerShape(12.dp))
          .clickable { onHour(h.ts) }
          .clearAndSetSemantics {
            contentDescription = said
            role = Role.Tab
            selected = on
            onClick {
              onHour(h.ts)
              true
            }
          }
          .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text("${h.local}", color = pal.text, fontSize = fs(14f), fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
        if (run == null) {
          FamilyIcon(HomeBoard.wmoKind(h.top.weatherCode), 24.dp, pal)
          Text(h.top.tempC?.let { Units.deg(it) } ?: "–", color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        } else if (stands != null) Mark(stands, 20.dp, pal) else Spacer(Modifier.size(20.dp))
      }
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
  val (first, second) = RunsWords.bulletin(reads.bulletin, danger, hour, offsetS)
  val ink = danger?.let { pal.nearbyTone(HomeBoard.avalancheTone(it)) } ?: pal.t3
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.5.dp, ink, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 9.dp).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Text(danger?.toString() ?: "?", color = ink, fontSize = fs(26f), fontWeight = FontWeight.Bold)
    Column {
      Text(first, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold)
      Text(second, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    }
  }
}

@Composable
private fun RunList(icon: Int, tint: Color, title: String, runs: List<Run>, advice: RunsAdvice, danger: Int?, none: String, pal: BoardPalette, onRun: (Run) -> Unit) {
  Column {
    Row(Modifier.padding(top = 4.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
      Icon(painterResource(icon), null, tint = tint, modifier = Modifier.size(19.dp))
      Text(title, color = pal.text, fontSize = fs(17f), fontWeight = FontWeight.Bold)
      if (runs.isNotEmpty()) Text("${runs.size}", color = pal.t3, fontSize = fs(14f), fontWeight = FontWeight.Medium)
    }
    if (runs.isEmpty()) Text(none, color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Medium)
    // A whole mountain in the cloud has its runs by the dozen: the longest, then the others when asked for.
    var open by rememberSaveable(title) { mutableStateOf(false) }
    val listed = if (open || runs.size <= FEW + 1) runs else runs.take(FEW)
    for (run in listed) {
      val a = advice.all.getValue(run)
      Box(Modifier.fillMaxWidth().height(1.dp).background(pal.rule))
      Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(role = Role.Button) { onRun(run) }.padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        ColourDot(run.colour, 15.dp)
        Text(run.name, Modifier.weight(1f), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.SemiBold)
        Text(RunsWords.why(a, advice.standsOut(run), danger), Modifier.weight(1.1f), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
        Icon(painterResource(R.drawable.ic_chevron), null, tint = pal.t3, modifier = Modifier.size(18.dp))
      }
    }
    if (listed.size < runs.size) {
      Box(Modifier.fillMaxWidth().height(1.dp).background(pal.rule))
      Box(Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(role = Role.Button) { open = true }, contentAlignment = Alignment.CenterStart) {
        Text(Lang.pick("Voir les ${runs.size - FEW} autres", "See the ${runs.size - FEW} others"), color = pal.accent, fontSize = fs(14f), fontWeight = FontWeight.Bold)
      }
    }
  }
}

private const val FEW = 6

/** The run from its top to its foot, in the colour of its signs. */
@Composable
private fun Profile(run: Run, pal: BoardPalette) {
  if (run.profile.size < 2) return
  Canvas(Modifier.fillMaxWidth().height(58.dp)) {
    val long = run.profile.last().first
    val high = run.profile.maxOf { it.second }
    val low = run.profile.minOf { it.second }
    val pad = 6.dp.toPx()
    val line = Path()
    run.profile.forEachIndexed { i, (m, z) ->
      val x = (m / long * size.width).toFloat()
      val y = (pad + (high - z) / max(1.0, high - low) * (size.height - 2 * pad)).toFloat()
      if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
    }
    val ground =
      Path().apply {
        addPath(line)
        lineTo(size.width, size.height)
        lineTo(0f, size.height)
        close()
      }
    drawPath(ground, pal.text.copy(alpha = 0.1f))
    drawPath(line, Color.White, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    drawPath(line, RunsInk.of(run.colour), style = Stroke(2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
  }
}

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

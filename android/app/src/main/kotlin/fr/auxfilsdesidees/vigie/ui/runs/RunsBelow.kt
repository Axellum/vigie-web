package fr.auxfilsdesidees.vigie.ui.runs

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.Run
import fr.auxfilsdesidees.vigie.data.RunColour
import fr.auxfilsdesidees.vigie.data.RunRule
import fr.auxfilsdesidees.vigie.data.RunsAdvice
import fr.auxfilsdesidees.vigie.data.RunsDay
import fr.auxfilsdesidees.vigie.data.RunsHour
import fr.auxfilsdesidees.vigie.data.RunsMap
import fr.auxfilsdesidees.vigie.data.RunsPlan
import fr.auxfilsdesidees.vigie.data.RunsWeather
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcon
import fr.auxfilsdesidees.vigie.ui.board.HomeBoard
import fr.auxfilsdesidees.vigie.ui.board.NearbyBoard
import fr.auxfilsdesidees.vigie.ui.board.PlaceBoard
import fr.auxfilsdesidees.vigie.ui.board.SkiReads
import fr.auxfilsdesidees.vigie.ui.board.bold
import fr.auxfilsdesidees.vigie.ui.board.fs
import fr.auxfilsdesidees.vigie.ui.board.nearbyTone
import fr.auxfilsdesidees.vigie.ui.evenSide
import fr.auxfilsdesidees.vigie.ui.gapSide
import fr.auxfilsdesidees.vigie.ui.openHttpsUri
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * What is under the mountain on the page of the runs: the days, the sum of the day, the hours, and the runs side by side. One day and one hour for all of it.
 */

private const val NBSP = '\u00A0'

/** A picture of the mountain goes over the margins of the page, edge to edge. */
@Composable
internal fun Modifier.bleed(): Modifier {
  val side = evenSide() + gapSide()
  return layout { measurable, limits ->
    val wide = limits.maxWidth + 2 * side.roundToPx()
    val placed = measurable.measure(limits.copy(minWidth = wide, maxWidth = wide))
    layout(limits.maxWidth, placed.height) { placed.place(-side.roundToPx(), 0) }
  }
}

private val Ground = Color(0xFF0A2142)
private val Line = Color(0xFF173A69)

/** The snow of the small pictures: white does not show on a light page. */
private fun BoardPalette.snow(): Color = if (theme == TempScale.Theme.Light) Color(0xFF9DB8D9) else Color.White

/** What is written on [Ground] and on [RunsTone.Pill], dark whatever the theme of the app. */
private fun BoardPalette.onNight(): BoardPalette = if (theme == TempScale.Theme.Light) BoardPalette.Dark else this

/** The tone of a wind on the page itself: those of the dark grounds do not read on a light one. */
private fun BoardPalette.windTone(kmh: Double): Color? = RunsTone.of(kmh)?.let { if (theme != TempScale.Theme.Light) it else if (kmh >= 62) red else orange }

/** On one line, smaller where the phone is narrow. */
@Composable
private fun Fitted(text: String, color: Color, size: Float, weight: FontWeight, modifier: Modifier = Modifier, lines: Int = 1, align: TextAlign = TextAlign.Start) {
  val most = fs(size)
  BasicText(text, modifier, LocalTextStyle.current.merge(TextStyle(color = color, fontSize = most, fontWeight = weight, textAlign = align)), maxLines = lines, softWrap = false, autoSize = TextAutoSize.StepBased(minFontSize = most * 0.7f, maxFontSize = most, stepSize = 0.25.sp))
}

private object CellInk {
  val Sun = Color(0xFFFFD34D)
  val Veiled = Color(0xFFB79C55)
  val Hidden = Color(0xFF6C7F9A)
  val Cloud = Color(0xFFAEBCCD)
}

private fun groundOf(c: RunsBrief.Cell): Color =
  when (c) {
    RunsBrief.Cell.Sun -> CellInk.Sun
    RunsBrief.Cell.Veiled -> CellInk.Veiled
    RunsBrief.Cell.Hidden -> CellInk.Hidden
    RunsBrief.Cell.Shade -> Line
    RunsBrief.Cell.Rain -> CellInk.Cloud
    RunsBrief.Cell.Windy -> RunsTone.Windy
    RunsBrief.Cell.TooWindy -> RunsTone.TooWindy
  }

private fun wordsOf(c: RunsBrief.Cell): String =
  when (c) {
    RunsBrief.Cell.Sun -> Lang.pick("soleil", "sun")
    RunsBrief.Cell.Veiled -> Lang.pick("voilé", "veiled")
    RunsBrief.Cell.Hidden -> Lang.pick("caché", "hidden")
    RunsBrief.Cell.Shade -> Lang.pick("à l’ombre", "in the shade")
    RunsBrief.Cell.Rain -> Lang.pick("pluie", "rain")
    RunsBrief.Cell.Windy -> Lang.pick("vent fort", "strong wind")
    RunsBrief.Cell.TooWindy -> Lang.pick("trop de vent", "too much wind")
  }

// --------------------------------------------------------------------------------------------------------------- the days

/** The days, the one shown in green. Those past the hours of the forecast are shown for what is coming, and cannot be chosen. */
@Composable
internal fun DaysRow(top: PointNow, offered: List<RunsHour>, w: RunsWeather, day: Long, offsetS: Int, ts: Long, pal: BoardPalette, onHour: (Long) -> Unit) {
  val hours = offered.groupBy { it.day }
  val first = hours.keys.minOrNull() ?: return
  val days = top.days.mapNotNull { d -> HomeBoard.dayOf(d.date)?.takeIf { it >= first }?.let { it to d } }
  val local = Math.floorMod(ts + offsetS, 86_400L).toInt() / 3600
  Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for ((d, of) in days) {
      val here = hours[d]
      val on = d == day
      val shape = RoundedCornerShape(13.dp)
      val wind = here?.mapNotNull { w.ridge(it)?.first }?.maxOrNull() ?: of.gustMax
      val said = listOfNotNull(RunsWords.day(d), of.tmaxC?.let { Units.deg(it) }, wind?.let { Lang.pick("vent ", "wind ") + Units.speed(it) }).joinToString(", ")
      val choose = { here?.let { all -> onHour((all.firstOrNull { it.local >= local } ?: all.last()).ts) } ?: Unit }
      val ink = if (here == null) 0.6f else 1f
      Column(
        Modifier.width(60.dp)
          .clip(shape)
          .background(if (on) pal.accent.copy(alpha = 0.22f) else Color.Transparent)
          .border(1.5.dp, if (on) pal.accent else pal.rule, shape)
          .then(if (here != null) Modifier.clickable(onClick = choose) else Modifier)
          .clearAndSetSemantics {
            contentDescription = said
            if (here != null) {
              role = Role.Tab
              selected = on
              onClick {
                choose()
                true
              }
            }
          }
          .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp),
      ) {
        Text(RunsWords.day(d), color = pal.text.copy(alpha = ink), fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        FamilyIcon(HomeBoard.wmoKind(of.code), 30.dp, pal)
        Text(of.tmaxC?.let { Units.deg(it) } ?: "–", color = pal.text.copy(alpha = ink), fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
          val tone = wind?.let(pal::windTone) ?: pal.t3
          Icon(painterResource(R.drawable.ic_wind), null, tint = tone, modifier = Modifier.size(13.dp))
          Text(wind?.let { Units.windFigure(it) } ?: "–", color = tone, fontSize = fs(12f), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
      }
    }
  }
}

// ---------------------------------------------------------------------------------------------------------- the sum of it

/** The day in a sentence, three figures, what to beware of, and the runs of the morning and of the afternoon. */
@Composable
internal fun DayBrief(
  w: RunsWeather,
  plan: RunsPlan,
  day: RunsDay,
  hour: RunsHour,
  reads: SkiReads,
  danger: Int?,
  map: RunsMap,
  now: Long,
  offsetS: Int,
  pal: BoardPalette,
  onRun: (Run) -> Unit,
) {
  val soon = hour.day - HomeBoard.localDay(now, offsetS) <= 1
  val (first, second) = remember(plan, day, w) { RunsBrief.sentence(w, day, plan, soon) }
  Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
    Text(first, color = pal.text, fontSize = fs(21f), fontWeight = FontWeight.Bold)
    Text(second, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Medium, lineHeight = 1.35.em)
  }
  Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    for (f in listOf(RunsBrief.feels(hour), RunsBrief.freezing(w, hour, offsetS), RunsBrief.avalanches(reads.bulletin, danger, hour, reads.bulletinWaiting, offsetS))) {
      val ink = f.tone?.let { pal.nearbyTone(it) }
      Column(Modifier.weight(1f).fillMaxHeight().border(1.5.dp, ink ?: pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 7.dp).semantics(mergeDescendants = true) {}) {
        Fitted(f.title, pal.t2, 12f, FontWeight.Medium)
        Fitted(f.value, ink ?: pal.text, 16f, FontWeight.Bold)
        Text(f.detail, color = pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 2)
      }
    }
  }
  val night = pal.onNight()
  for (t in RunsBrief.warnings(w, day.hours, reads.bulletin?.region, soon, offsetS)) {
    val ink = if (t.of == RunsBrief.Trap.Cloud) Color(0xFFDFE6EF) else if (t.strong) RunsTone.TooWindy else RunsTone.Windy
    Row(
      Modifier.fillMaxWidth()
        .clip(RoundedCornerShape(topStart = 4.dp, bottomStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp))
        .background(Ground)
        .drawBehind { drawRect(ink, size = Size(4.dp.toPx(), size.height)) }
        .padding(start = 16.dp, end = 12.dp, top = 7.dp, bottom = 7.dp)
        .semantics(mergeDescendants = true) {},
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
      if (t.of == RunsBrief.Trap.Wind) Icon(painterResource(R.drawable.ic_wind), null, tint = ink, modifier = Modifier.size(21.dp)) else Canvas(Modifier.size(21.dp)) { cloud(ink, size.width) }
      Column {
        Text(t.title, color = night.text, fontSize = fs(15.5f), fontWeight = FontWeight.Bold)
        Text(t.text, color = night.t2, fontSize = fs(13.5f), fontWeight = FontWeight.Medium)
      }
    }
  }
  val last = day.hours.last().local
  Column {
    for ((title, runs, over) in
      listOf(Triple(Lang.pick("Matin", "Morning"), day.morning, day.hours.first().local > 11), Triple(Lang.pick("Après-midi", "Afternoon"), day.afternoon, last < 13))) {
      if (over) continue
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.width(82.dp), color = pal.t2, fontSize = fs(14.5f), fontWeight = FontWeight.SemiBold)
        if (runs.isEmpty()) Text(RunsBrief.nothing(day), Modifier.padding(vertical = 7.dp), color = pal.t3, fontSize = fs(14.5f), fontWeight = FontWeight.Medium)
        else
          FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (run in runs)
              Row(Modifier.heightIn(min = 34.dp).clickable(role = Role.Button) { onRun(run) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ColourDot(run.colour, 13.dp)
                Text(run.name, color = pal.text, fontSize = fs(14.5f), fontWeight = FontWeight.Bold)
              }
          }
      }
    }
  }
}

/** Where a resort says which of its runs are open: only the pages that were looked at. */
private val LIVE = mapOf("ski-la-clusaz-74f9" to "https://bulletinv3.lumiplan.pro/bulletin.php?station=la-clusaz&lang=fr&isSoir=false")

@Composable
internal fun LiveLink(area: String, pal: BoardPalette) {
  val url = LIVE[area] ?: return
  val uri = LocalUriHandler.current
  Box(Modifier.heightIn(min = 40.dp).clickable(role = Role.Button) { openHttpsUri(uri, url) }, contentAlignment = Alignment.CenterStart) {
    Text(Lang.pick("Ouvertures en direct, sur le site de la station ↗", "What is open now, on the resort’s site ↗"), color = if (pal.theme == TempScale.Theme.Light) pal.accent else RunsTone.Cold, fontSize = fs(14f), fontWeight = FontWeight.SemiBold)
  }
}

// -------------------------------------------------------------------------------------------------------------- the hours

private const val LABELS = 62f
private const val HOURS_WIDE = 342f

/** The hours of the day shown, the one chosen in green: the sky and the wind on top, or what each is on [run]. A finger slides along them. */
@Composable
internal fun HoursChart(w: RunsWeather, offered: List<RunsHour>, hour: RunsHour, run: Run?, plan: RunsPlan?, page: BoardPalette, modifier: Modifier, onHour: (Long) -> Unit) {
  val pal = page.onNight()
  val all = remember(w, hour.day) { w.hours.filter { it.day == hour.day }.associateBy { it.local } }
  val open = remember(offered) { offered.mapTo(HashSet()) { it.ts } }
  val slots = RunRule.SKIED.map { l -> all[l]?.takeIf { it.ts in open } }
  val winds = slots.map { h -> if (h == null) null else if (run == null) w.ridge(h) else plan?.hours?.get(h.ts)?.all?.get(run)?.let { it.gustKmh to it.official } }
  val official = winds.any { it?.second == true }
  val windName = if (official) Lang.pick("Vent", "Wind") else Lang.pick("Rafales", "Gusts")
  val most = maxOf(75.0, winds.maxOfOrNull { it?.first ?: 0.0 } ?: 0.0)
  val bands = remember(w, run, hour.day, slots.map { it?.ts }) { if (run == null) emptyList() else sunBands(w, slots, run) }

  @Composable
  fun line(label: String, high: Int, each: @Composable (Int, RunsHour) -> Unit) =
    Row(Modifier.fillMaxWidth().height(high.dp), verticalAlignment = Alignment.CenterVertically) {
      Fitted(label, pal.t2, 12.5f, FontWeight.SemiBold, Modifier.weight(LABELS).padding(start = 10.dp, end = 2.dp), lines = 2)
      for ((i, h) in slots.withIndex()) Box(Modifier.weight(HOURS_WIDE / slots.size).fillMaxHeight(), contentAlignment = Alignment.Center) { if (h != null) each(i, h) }
      Spacer(Modifier.weight(8f))
    }

  Box(modifier.background(RunsTone.Pill).height(IntrinsicSize.Min)) {
    Column(Modifier.padding(top = 3.dp, bottom = 8.dp)) {
      Row(Modifier.fillMaxWidth().height(28.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.weight(LABELS))
        for ((i, l) in RunRule.SKIED.withIndex()) {
          val on = l == hour.local
          Box(Modifier.weight(HOURS_WIDE / slots.size).fillMaxHeight().background(if (on) pal.accent else Color.Transparent, RoundedCornerShape(50)), contentAlignment = Alignment.Center) {
            Text(if (Lang.en) "$l" else "$l${NBSP}h", color = if (on) Color(0xFF05281A) else if (slots[i] == null) pal.t4 else pal.t2, fontSize = fs(13f), fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, softWrap = false)
          }
        }
        Spacer(Modifier.weight(8f))
      }
      line(Lang.pick("Ciel", "Sky"), 38) { _, h -> FamilyIcon(HomeBoard.wmoKind(h.top.weatherCode), 30.dp, pal) }
      if (run != null) {
        Row(Modifier.fillMaxWidth().height(24.dp), verticalAlignment = Alignment.CenterVertically) {
          Text(Lang.pick("Soleil", "Sun"), Modifier.weight(LABELS).padding(start = 10.dp), color = pal.t2, fontSize = fs(12.5f), fontWeight = FontWeight.SemiBold)
          Canvas(Modifier.weight(HOURS_WIDE).height(18.dp)) {
            val step = size.width / bands.size.coerceAtLeast(1)
            bands.forEachIndexed { i, c -> if (c != null) drawRect(c, Offset(i * step, 0f), Size(step + 0.6f, size.height)) }
          }
          Spacer(Modifier.weight(8f))
        }
        line(Lang.pick("Air à\nmi-piste", "Air\nmidway"), 36) { _, h ->
          val t = w.at((run.topM + run.footM) / 2.0, h.top.tempC, h.foot.tempC)
          Text(t?.let { Units.deg(it) } ?: "–", color = pal.text, fontSize = fs(14f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
      }
      line("$windName\n" + if (run == null) Lang.pick("en haut", "on top") else Lang.pick("ici", "here"), 60) { i, _ ->
        val v = winds[i]?.first ?: return@line
        val tone = RunsTone.of(v)
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.Bottom, horizontalAlignment = Alignment.CenterHorizontally) {
          Text(Units.windFigure(if (winds[i]?.second == true) (v / 5).roundToInt() * 5.0 else v), color = tone ?: pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
          Spacer(Modifier.height(2.dp))
          Box(Modifier.width(24.dp).height((v / most * 38).dp).background(tone ?: RunsTone.Calm, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
        }
      }
    }
    // Over the lines: what the finger touches, and the green frame of the hour.
    val choose by rememberUpdatedState(onHour)
    val times = slots.map { it?.ts }
    Row(Modifier.fillMaxWidth().fillMaxHeight().padding(top = 3.dp, bottom = 4.dp)) {
      Spacer(Modifier.weight(LABELS))
      Row(
        Modifier.weight(HOURS_WIDE).fillMaxHeight().pointerInput(times) {
          detectHorizontalDragGestures { change, _ ->
            change.consume()
            times[(change.position.x / size.width * times.size).toInt().coerceIn(times.indices)]?.let { choose(it) }
          }
        }
      ) {
        for ((i, h) in slots.withIndex()) {
          val on = h != null && h.local == hour.local
          val shape = RoundedCornerShape(10.dp)
          if (h == null) Spacer(Modifier.weight(1f))
          else
            Box(
              Modifier.weight(1f)
                .fillMaxHeight()
                .clip(shape)
                .then(if (on) Modifier.background(pal.accent.copy(alpha = 0.1f)).border(2.dp, pal.accent, shape) else Modifier)
                .clickable { onHour(h.ts) }
                .clearAndSetSemantics {
                  contentDescription =
                    listOfNotNull(
                        HomeBoard.hourOnly(h.ts, ((h.day * 86_400 + h.local * 3600L) - h.ts).toInt()),
                        h.top.tempC?.let { Units.deg(it) + Lang.pick(" en haut", " on top") },
                        winds[i]?.let { "$windName " + Units.speed(it.first) },
                      )
                      .joinToString(", ")
                  role = Role.Tab
                  selected = on
                  onClick {
                    onHour(h.ts)
                    true
                  }
                }
            )
        }
      }
      Spacer(Modifier.weight(8f))
    }
  }
}

/** The light on a run, by quarters of an hour; null where there is no hour. */
private fun sunBands(w: RunsWeather, slots: List<RunsHour?>, run: Run): List<Color?> =
  slots.flatMap { h ->
    (0..3).map { q ->
      if (h == null) null
      else {
        val by = RunsBrief.through(w, h, (run.topM + run.footM) / 2.0)
        if (RunRule.lit(run, h.ts + q * 900.0 + 450) < 0.34) Line else if (by == null) CellInk.Hidden else if (by >= 0.6) CellInk.Sun else if (by >= 0.25) CellInk.Veiled else CellInk.Hidden
      }
    }
  }

@Composable
private fun Swatches(cells: List<RunsBrief.Cell>, pal: BoardPalette) =
  FlowRow(horizontalArrangement = Arrangement.spacedBy(13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
    for (c in cells)
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(15.dp, 12.dp).background(groundOf(c), RoundedCornerShape(3.dp)).border(if (c == RunsBrief.Cell.Shade) 1.dp else 0.5.dp, if (c == RunsBrief.Cell.Shade) pal.t4 else pal.rule, RoundedCornerShape(3.dp)))
        Text(wordsOf(c), color = pal.t2, fontSize = fs(12.5f), fontWeight = FontWeight.Medium)
      }
  }

@Composable
internal fun SunLegend(pal: BoardPalette) = Swatches(listOf(RunsBrief.Cell.Sun, RunsBrief.Cell.Veiled, RunsBrief.Cell.Hidden, RunsBrief.Cell.Shade), pal)

/** « Environ 50 cm de plus en haut d'ici dimanche 11 h, 5 cm au village »: what the dotted line over the snow is. Nothing under 3 cm. */
@Composable
internal fun SnowToFall(w: RunsWeather, h: RunsHour, run: Run?, now: Long, offsetS: Int, pal: BoardPalette) {
  fun words(cm: Double): String = if (cm < 3) Lang.pick("presque rien", "hardly any") else "${RunsWords.five(cm).coerceAtLeast(5)}${NBSP}cm"
  // From now on, as the dotted line of the mountain cut through.
  val high = RunsBrief.toFall(w, now, h.ts, run?.topM?.toDouble() ?: w.topM.toDouble())
  val low = RunsBrief.toFall(w, now, h.ts, run?.footM?.toDouble() ?: w.footM.toDouble())
  if (high < 3) return
  val day = if (HomeBoard.localDay(now, offsetS) == h.day) "" else RunsWords.longDay(h.day) + " "
  Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
    val snow = pal.snow()
    Canvas(Modifier.size(24.dp, 14.dp)) {
      drawRoundRect(snow.copy(alpha = 0.5f), cornerRadius = CornerRadius(3.dp.toPx()))
      drawRoundRect(snow, cornerRadius = CornerRadius(3.dp.toPx()), style = Stroke(1.3.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
    }
    Text(
      buildAnnotatedString {
        withStyle(bold(pal.text)) { append(Lang.pick("Environ ${words(high)} de plus en haut", "About ${words(high)} more at the top")) }
        append(Lang.pick(" d’ici $day${h.local}${NBSP}h, ${words(low)} en bas", " by $day${h.local}:00, ${words(low)} at the base"))
      },
      color = pal.t2,
      fontSize = fs(14f),
      fontWeight = FontWeight.Medium,
      lineHeight = 1.3.em,
    )
  }
}

// --------------------------------------------------------------------------------------------------------------- the runs

private const val NAME = 126f
private const val SNOW = 60f
private const val CELLS = 210f

/** How many runs a touch brings at a time: three hundred rows at once would hold the page. */
private const val PAGE = 40

/** The runs side by side, a square for each hour: the best few, then all of them when asked, by colour, with those left out and why. */
@Composable
internal fun RunsTable(area: String, map: RunsMap, plan: RunsPlan, day: RunsDay, advice: RunsAdvice, hour: RunsHour, snowWaiting: Boolean, pal: BoardPalette, onHour: (Long) -> Unit, onRun: (Run) -> Unit) {
  var whole by rememberSaveable(area) { mutableStateOf(false) }
  var colour by rememberSaveable(area) { mutableStateOf<RunColour?>(null) }
  var many by rememberSaveable(area, whole, colour) { mutableIntStateOf(PAGE) }
  var asked by rememberSaveable(area) { mutableStateOf<Boolean?>(null) }
  var manyOut by rememberSaveable(area, whole, colour) { mutableIntStateOf(PAGE) }
  val sides = remember(map) { map.views.associate { it.id to it.name } }
  val listed =
    remember(plan, day, advice, whole, colour) {
      if (!whole) advice.best
      else day.sorted(map.runs.filter { it !in day.out && (colour == null || it.colour == colour) }, advice.notes, advice.all)
    }
  val shown = if (whole) listed.take(many) else listed
  // With every run left out, they are what there is to read.
  val outs = asked ?: listed.isEmpty()
  val hours = remember(day) { day.hours.associateBy { it.local } }
  fun cells(run: Run): List<RunsBrief.Cell?> = RunRule.TABLE.map { l -> hours[l]?.let { h -> plan.hours[h.ts]?.all?.get(run)?.let(RunsBrief::cell) } }
  val rows = remember(shown, plan, day) { shown.map { it to cells(it) } }

  Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
      Text(Lang.pick("Les pistes à ${hour.local}${NBSP}h", "The runs at ${hour.local}:00"), color = pal.text, fontSize = fs(17f), fontWeight = FontWeight.Bold)
      Text(RunsBrief.order(advice), color = pal.t3, fontSize = fs(14f), fontWeight = FontWeight.Medium)
    }
    if (whole) ColourFilter(colour, map, pal) { colour = it }
    if (rows.isNotEmpty()) Column {
      Row(Modifier.fillMaxWidth().height(30.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(Lang.pick("Piste", "Run"), Modifier.weight(NAME), color = pal.t2, fontSize = fs(12.5f), fontWeight = FontWeight.SemiBold)
        Fitted(Lang.pick("Neige, cm", "Snow, cm"), pal.t2, 11f, FontWeight.SemiBold, Modifier.weight(SNOW).padding(horizontal = 2.dp), align = TextAlign.Center)
        for (l in RunRule.TABLE) {
          val on = l == hour.local
          val to = hours[l]
          Box(
            Modifier.weight(CELLS / RunRule.TABLE.count())
              .fillMaxHeight()
              .background(if (on) pal.accent else Color.Transparent, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
              .then(if (to != null) Modifier.clickable(role = Role.Button, onClickLabel = Lang.pick("Choisir cette heure", "Choose this hour")) { onHour(to.ts) } else Modifier),
            contentAlignment = Alignment.Center,
          ) {
            Text("$l", color = if (on) pal.onPill else if (to == null) pal.t4 else pal.t2, fontSize = fs(12.5f), fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold)
          }
        }
      }
      for ((run, c) in rows) TableRow(run, c, sides[run.view].orEmpty(), plan, hour, snowWaiting, pal) { onRun(run) }
    }
    val present = remember(rows) { rows.flatMapTo(HashSet()) { it.second.filterNotNull() } }
    Swatches(RunsBrief.Cell.entries.filter { it in present }, pal)
    if (whole && shown.size < listed.size) Opener(Lang.pick("Voir la suite, ${listed.size - shown.size} pistes", "See more, ${listed.size - shown.size} runs"), false, pal) { many += PAGE }
    if (day.out.isNotEmpty() && whole) {
      val (many1, why) = RunsBrief.leftOut(day)
      val left = remember(day, colour) { day.out.keys.filter { colour == null || it.colour == colour }.sortedByDescending { it.lengthM } }
      Opener(many1 + why, outs, pal) { asked = !outs }
      if (outs)
        Column {
          for (run in left.take(manyOut))
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).clickable(role = Role.Button) { onRun(run) }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
              ColourDot(run.colour, 13.dp)
              Text(run.name, Modifier.weight(1f), color = pal.text, fontSize = fs(14f), fontWeight = FontWeight.SemiBold)
              Text(RunsWords.reason(day.out.getValue(run).reason), Modifier.weight(1.1f), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, textAlign = TextAlign.End)
            }
        }
      if (outs && left.size > manyOut) Opener(Lang.pick("Voir la suite, ${left.size - manyOut} pistes", "See more, ${left.size - manyOut} runs"), false, pal) { manyOut += PAGE }
    }
    Opener(if (whole) Lang.pick("Seulement les meilleures", "Only the best") else Lang.pick("Voir les ${map.runs.size} pistes", "See the ${map.runs.size} runs"), whole, pal) { whole = !whole }
  }
}

@Composable
private fun TableRow(run: Run, cells: List<RunsBrief.Cell?>, side: String, plan: RunsPlan, hour: RunsHour, snowWaiting: Boolean, pal: BoardPalette, onClick: () -> Unit) {
  val cover = plan.covers[run]
  val at = cells.getOrNull(hour.local - RunRule.TABLE.first)
  val said =
    listOfNotNull(
        run.name,
        RunsWords.colour(run.colour),
        side,
        cover?.let { Lang.pick("neige estimée ${RunsWords.depth(it.depths.first())} en haut, ${RunsWords.depth(it.depths.last())} en bas", "snow estimated ${RunsWords.depth(it.depths.first())} at the top, ${RunsWords.depth(it.depths.last())} at the foot") },
        at?.let { Lang.pick("à ${hour.local} h, ", "at ${hour.local}:00, ") + wordsOf(it) },
      )
      .joinToString(", ")
  val accent = pal.accent
  val rule = pal.rule
  val edge = pal.t4
  val snow = pal.snow()
  val wind = painterResource(R.drawable.ic_wind)
  Row(
    Modifier.fillMaxWidth().heightIn(min = 53.dp).height(IntrinsicSize.Min).drawBehind { drawLine(rule, Offset.Zero, Offset(size.width, 0f), 1.dp.toPx()) }.clickable(role = Role.Button, onClick = onClick).semantics(mergeDescendants = true) { contentDescription = said },
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(Modifier.weight(NAME).padding(end = 4.dp, top = 4.dp, bottom = 4.dp).clearAndSetSemantics {}) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        ColourDot(run.colour, 12.dp)
        Text(run.name, color = pal.text, fontSize = fs(13.5f), fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
      }
      Text(listOfNotNull(side, run.faces?.let(RunsWords::facingShort)).joinToString(" · "), color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Column(Modifier.weight(SNOW).clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
      if (cover != null) {
        val high = cover.depths.first()
        val low = cover.depths.last()
        // A small picture of it: 30 points for 180 cm.
        Canvas(Modifier.size(44.dp, 32.dp)) {
          val k = size.width / 44f
          fun up(cm: Double) = (27.5f - (cm.coerceAtMost(200.0) * 24 / 180).toFloat()) * k
          drawPath(
            Path().apply {
              moveTo(4 * k, up(high))
              lineTo(40 * k, up(low))
              lineTo(40 * k, 27.5f * k)
              lineTo(4 * k, 27.5f * k)
              close()
            },
            snow,
          )
          drawLine(RunsTone.Earth, Offset(0f, 29 * k), Offset(size.width, 29 * k), 3.5f * k)
        }
        Text("${RunsWords.five(high)}${Lang.pick(" à ", "–")}${RunsWords.five(low)}", color = pal.text, fontSize = fs(11.5f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible)
      } else Text(if (snowWaiting) "…" else "–", color = pal.t3, fontSize = fs(13f))
    }
    Canvas(Modifier.weight(CELLS).fillMaxHeight()) {
      val one = size.width / cells.size
      val gap = 1.5.dp.toPx()
      val inside = 4.dp.toPx()
      cells.forEachIndexed { i, c ->
        if (i + RunRule.TABLE.first == hour.local) drawRect(accent, Offset(i * one, 0f), Size(one, size.height))
        if (c == null) return@forEachIndexed
        drawRoundRect(groundOf(c), Offset(i * one + gap, inside), Size(one - 2 * gap, size.height - 2 * inside), CornerRadius(5.dp.toPx()))
        if (c == RunsBrief.Cell.Shade) drawRoundRect(edge, Offset(i * one + gap, inside), Size(one - 2 * gap, size.height - 2 * inside), CornerRadius(5.dp.toPx()), style = Stroke(1.dp.toPx()), alpha = 0.6f)
        val s = 15.dp.toPx()
        translate(i * one + (one - s) / 2, (size.height - s) / 2) {
          when (c) {
            RunsBrief.Cell.Sun -> sun(Color(0xFF5B4300), s)
            RunsBrief.Cell.Veiled -> sun(Color(0xFF3C2F0C), s)
            RunsBrief.Cell.Hidden -> cloud(Color(0xFFDFE8F5), s)
            RunsBrief.Cell.Rain -> drops(Color(0xFF33475F), s)
            RunsBrief.Cell.Windy -> with(wind) { draw(Size(s, s), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFF3D2000))) }
            RunsBrief.Cell.TooWindy -> with(wind) { draw(Size(s, s), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(Color(0xFF3B0905))) }
            RunsBrief.Cell.Shade -> Unit
          }
        }
      }
    }
  }
}

@Composable
private fun ColourFilter(colour: RunColour?, map: RunsMap, pal: BoardPalette, onColour: (RunColour?) -> Unit) {
  val names = mapOf(RunColour.Green to Lang.pick("vertes", "green"), RunColour.Blue to Lang.pick("bleues", "blue"), RunColour.Red to Lang.pick("rouges", "red"), RunColour.Black to Lang.pick("noires", "black"))
  val present = remember(map) { map.runs.mapTo(HashSet()) { it.colour } }
  FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
    for (c in listOf<RunColour?>(null) + names.keys.filter { it in present }) {
      val on = c == colour
      Row(
        Modifier.heightIn(min = 40.dp)
          .clip(RoundedCornerShape(50))
          .background(if (on) pal.accent.copy(alpha = 0.22f) else Color.Transparent)
          .border(1.5.dp, if (on) pal.accent else pal.rule, RoundedCornerShape(50))
          .clickable(role = Role.Tab) { onColour(c) }
          .semantics { selected = on }
          .padding(horizontal = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
      ) {
        if (c != null) ColourDot(c, 11.dp)
        Text(c?.let(names::getValue) ?: Lang.pick("Toutes", "All"), color = pal.text, fontSize = fs(12.5f), fontWeight = FontWeight.SemiBold)
      }
    }
  }
}

/** A line that opens something under it, or closes it. */
@Composable
internal fun Opener(words: String, open: Boolean, pal: BoardPalette, onClick: () -> Unit) =
  Row(
    Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(RoundedCornerShape(12.dp)).background(if (pal.theme == TempScale.Theme.Light) pal.text.copy(alpha = 0.06f) else Line).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(words, Modifier.weight(1f), color = pal.text, fontSize = fs(14f), fontWeight = FontWeight.Bold)
    Icon(painterResource(R.drawable.ic_chevron), null, tint = pal.t3, modifier = Modifier.size(20.dp).rotate(if (open) -90f else 90f))
  }

@Composable
internal fun Folded(words: String, pal: BoardPalette, content: @Composable () -> Unit) {
  var open by rememberSaveable { mutableStateOf(false) }
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Opener(words, open, pal) { open = !open }
    if (open) content()
  }
}

/** The best time of a run on the day shown, or why it is left out of it. */
@Composable
internal fun RunTimeBox(run: Run, plan: RunsPlan, day: RunsDay, pal: BoardPalette) {
  val out = day.out[run]
  val time = day.times[run]
  val best =
    if (out != null) RunsBrief.Best(Lang.pick("À éviter ce jour-là", "To avoid that day"), RunsWords.reason(out.reason).replaceFirstChar { it.uppercase() } + ".", false)
    else if (time != null) remember(run, plan, day) { RunsBrief.time(run, time, day, plan) } else return
  val ink = Color(0xFF1B2230)
  Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(13.dp)).background(if (best.good) RunsInk.Gold else Color(0xFFE6ECF5)).padding(horizontal = 13.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(11.dp),
  ) {
    if (best.good || out != null) Icon(painterResource(if (out == null) R.drawable.ic_star else R.drawable.ic_close), null, tint = ink, modifier = Modifier.size(21.dp))
    Column {
      Text(best.first, color = ink, fontSize = fs(16f), fontWeight = FontWeight.Bold)
      Text(best.second, color = ink, fontSize = fs(14f), fontWeight = FontWeight.Medium)
    }
  }
}

/** What the snow of the page is, and is not. */
@Composable
internal fun SnowSource(snow: SnowDepth?, bySide: Boolean, now: Long, offsetS: Int, pal: BoardPalette) {
  if (snow == null || snow.levels.isEmpty()) return
  val date = snow.modelDate.split("-").mapNotNull { it.toIntOrNull() }.takeIf { it.size == 3 }?.let { (y, m, d) -> PlaceBoard.snowDay(PlaceBoard.daysOf(y, m, d) * 86_400L + 43_200L, now, offsetS) }
  fun on(day: String) = if (day.firstOrNull()?.isDigit() == true) Lang.pick("du $day", "of $day") else Lang.pick(if (day == "hier") "d’hier" else "d’$day", "of $day")
  val measured =
    snow.station?.let { s ->
      Lang.pick(" Mesuré à la station : ${RunsWords.exact(s.depthCm)} à ${NearbyBoard.metres(s.elevationM)}", " Measured at the station: ${RunsWords.exact(s.depthCm)} at ${NearbyBoard.metres(s.elevationM)}") + (s.observedUtc?.let { ", ${PlaceBoard.snowDay(it, now, offsetS)}" } ?: "") + "."
    }
  Text(
    buildAnnotatedString {
      append(Lang.pick("Neige naturelle ", "Natural snow, "))
      withStyle(bold(pal.t2)) { append(Lang.pick("estimée", "estimated")) }
      append(if (bySide) Lang.pick(" par altitude et par versant", " by height and slope") else Lang.pick(" par altitude", " by height"))
      append(Lang.pick(" : modèle de Météo-France ${date?.let(::on) ?: ""}, pas mesurée sur la piste. Neige de culture inconnue.", ": Météo-France’s model ${date?.let(::on) ?: ""}, not measured on the run. Machine-made snow is not known."))
      measured?.let { append(it) }
    },
    color = pal.t3,
    fontSize = fs(12.5f),
    fontWeight = FontWeight.Medium,
    lineHeight = 1.35.em,
  )
}

// ------------------------------------------------------------------------------------------------------- the small signs

private fun DrawScope.sun(c: Color, s: Float) {
  val w = s / 24 * 2.2f
  val m = Offset(s / 2, s / 2)
  drawCircle(c, s * 0.18f, m, style = Stroke(w))
  for (i in 0 until 8) {
    val a = i * PI / 4
    val way = Offset(cos(a).toFloat(), sin(a).toFloat())
    drawLine(c, m + way * (s * 0.33f), m + way * (s * 0.43f), w, StrokeCap.Round)
  }
}

private fun DrawScope.cloud(c: Color, s: Float) {
  val k = s / 24
  drawPath(
    Path().apply {
      moveTo(7 * k, 18 * k)
      cubicTo(1.5f * k, 18 * k, 1.5f * k, 10.5f * k, 7 * k, 10.5f * k)
      cubicTo(8 * k, 4.5f * k, 16 * k, 4.5f * k, 17 * k, 10.5f * k)
      cubicTo(22.5f * k, 10.5f * k, 22.5f * k, 18 * k, 17 * k, 18 * k)
      close()
    },
    c,
    style = Stroke(2.2f * k, join = StrokeJoin.Round),
  )
}

private fun DrawScope.drops(c: Color, s: Float) {
  for (i in 0..2) drawLine(c, Offset(s * (0.3f + i * 0.25f), s * 0.25f), Offset(s * (0.2f + i * 0.25f), s * 0.75f), s / 24 * 2.4f, StrokeCap.Round)
}

package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.zIndex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.R
import fr.auxfilsdesidees.vigie.data.AvalancheBulletin
import fr.auxfilsdesidees.vigie.data.SnowDepth
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.chosenMark
import fr.auxfilsdesidees.vigie.ui.hourRing
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/*
 * The mountain in section ([MountainSection]) as the sheet of a ski area draws it: a line of the hour chosen and what falls
 * then, the section, the ribbon of the 72 hours with its one cursor (a finger, a touch, the arrows of its pill or « Maintenant »),
 * the tiles of the top, the foot and the 10 m wind, and the notes. The section is a dark pane in both themes (the sketch's): its
 * words stand on dark chips, so each reads at 4.5 to 1 or more whatever the sky behind it.
 */

/** The colours of the pane of the section, the same in both themes but for its rock (the sketch's `SKY` and `rock`). */
internal object MountainInk {
  val night = Color(0xFF131D36)
  val grey = Color(0xFF46566E)
  val blue = Color(0xFF5FA0E0)
  val star = Color(0xFFEAF0FF)
  val veil = Color(0xFFC9D3E0)
  val rockDark = Color(0xFF2B3648)
  val rockLight = Color(0xFF5B6B7E)
  val ink = Color(0xFFF6F8FB)
  val iso = Color(0xFFD4C6FF)
  val rain = Color(0xFF62BCFF)

  /**
   * The bars of snow of the ribbon in the light theme: a slate grey, at 3 to 1 or more on the ribbon and on its nights, and apart
   * from the blue of the rain (the icons' light blue of snow read at 2.3 to 1 there, and close to the rain's).
   */
  val snowBarLight = Color(0xFF56647A)

  /**
   * The chip under every word of the pane, opaque: a flake behind a word showed through a chip a little transparent (a grey dot
   * by the minus of « -7° », seen on the emulator), and the next piece sets the flakes falling behind the words.
   */
  val chip = Color(0xFF0E141C)

  /** The ground every word of the pane lies on: its chip, whatever the sky and the rock behind. */
  val chipGrounds: List<Color> = listOf(chip)

  /** The sky of the hour: night, or the blue of the day greyed by its clouds. */
  fun sky(day: Boolean?, cloudPct: Double?): Color =
    if (day == false) night else TempScale.mix(blue, grey, ((cloudPct ?: 0.0) / 100.0).coerceIn(0.0, 1.0) * 0.85)

  /** A temperature written on the pane: the dark theme's colour of that temperature, made to read on every chip. */
  fun temperature(t: Double): Color = TempScale.readableOn(BoardPalette.Dark.temperature(t), chipGrounds)

  /** Any other colour written on the pane, made to read on every chip. */
  fun readable(c: Color): Color = TempScale.readableOn(c, chipGrounds)
}

/**
 * The section of an area from [footM] to [topM] at the hour chosen on its ribbon, the ribbon, the tiles and the notes. [hours] are
 * the area's ([MountainSection.hours], two at least: the sheet keeps its two blocks of now otherwise, [MountainSection.draws]);
 * [bulletin] and [snow] the sheet's; [offsetS] the offset of the place; [waiting] the end not read yet, said first under it.
 * [drawing]: what the area has over its section, given the same hour and its words (the mountain drawn as its village
 * sees it, for the areas that have one). The ribbon, what falls and the play then stand under that drawing, which they move too,
 * and the section folds under them with its tiles and its notes, folded until it is opened.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MountainSectionView(
  areaId: String,
  footM: Int,
  topM: Int,
  hours: List<MountainSection.Hour>,
  offsetS: Int,
  bulletin: AvalancheBulletin?,
  snow: SnowDepth?,
  now: Long,
  w: Float,
  pal: BoardPalette,
  waiting: String? = null,
  drawing: (@Composable (MountainSection.Hour?, String) -> Unit)? = null,
) {
  val off = offsetS
  val ribbon = remember(hours, now, off, footM, topM, w, Lang.en) { MountainSection.ribbon(hours, now, off, footM, topM, w) } ?: return
  // The two lines of rain that freezes have their place kept at every hour, where one of them has some: nothing moves under the
  // finger that changes the hour.
  val icy = remember(hours) { hours.any(MountainSection::freezes) }
  // The one cursor: the hour chosen (null: now), kept as its time so that it stays on its hour.
  var chosen by rememberSaveable(areaId) { mutableStateOf<Long?>(null) }
  val index = SeaBoard.ribbonIndex(ribbon.hours, chosen)
  // « ▶ 72 h » plays the hours one after the other, the section moving with them; a finger on the ribbon stops it.
  var playing by remember(areaId) { mutableStateOf(false) }
  val choose = { i: Int ->
    playing = false
    chosen = if (i <= 0) null else ribbon.hours[i]
  }
  // Under a drawing the section opens at a touch, for this visit of the page.
  var opened by rememberSaveable(areaId) { mutableStateOf(false) }
  val open = drawing == null || opened
  // Whether the section can move: on screen, the app in front, the animations on and no battery saver (the Mer's rule).
  val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
  var seen by remember { mutableStateOf(false) }
  // The drawing and its section are played together: either on screen is enough.
  var anySeen by remember { mutableStateOf(false) }
  val gate = rememberMotionGate(lifecycle)
  val still = gate.still
  val saving = gate.saving
  val started = lifecycle.isAtLeast(Lifecycle.State.STARTED)
  val runs = SeaScene.runs(seen, still, started, saving)
  val plays = SeaScene.runs(if (drawing == null) seen else anySeen, still, started, saving)
  // Out of sight, in the background, with the animations off or the battery saver on, the play stops (it does not wait).
  LaunchedEffect(playing, plays) {
    if (!playing) return@LaunchedEffect
    MountainSection.play(plays, { SeaBoard.ribbonIndex(ribbon.hours, chosen) }, ribbon.hours.lastIndex) { chosen = ribbon.hours[it] }
    playing = false
  }
  val h = hours[index]
  // Both ends read: what is said of the two together (what falls, the notes) waits for both.
  val whole = waiting == null
  val span = MountainSection.span(footM, topM)
  val ground = remember(snow, footM, topM) { MountainSection.ground(snow, footM, topM) }
  val bands = MountainSection.bandsAt(bulletin, span, h.ts, now, off)
  val until = bulletin?.let { MountainSection.bulletinUntil(it, h.ts, now, off) }
  val dated = remember(snow, now, off, Lang.en) { MountainSection.groundDate(snow?.takeIf { it.levels.isNotEmpty() }?.modelDate, now, off) }
  // While « ▶ 72 h » plays, the section keeps the tallest height it has had (its words and notes change with the hours), so
  // that the sheet under it does not jump three times a second, nor is laid out and drawn again each time.
  var tallest by remember(areaId, open) { mutableIntStateOf(0) }
  LaunchedEffect(playing) { if (!playing) tallest = 0 }
  val density = LocalDensity.current
  // Its own layer: an hour that changes (by a finger, or while « ▶ 72 h » plays) draws again the section, its words and its
  // ribbon, not the whole sheet around it.
  Column(
    Modifier.graphicsLayer()
      .onGloballyPositioned { anySeen = !it.boundsInWindow().isEmpty }
      .onSizeChanged { if (playing && it.height > tallest) tallest = it.height }
      .heightIn(min = with(density) { (if (playing) tallest else 0).toDp() }),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    // « ▶ 69 h » for the hours read, only where the hours can move (not with the animations off or the battery saver on) and where
    // there are two at least to play.
    val play: @Composable () -> Unit = {
      if (!still && !saving && ribbon.hours.size >= 2) {
        // The hours the play reads from the one shown, not all of them when it starts further on.
        PlayButton(playing, MountainSection.playHours(index, ribbon.hours.size), ribbon.hours.size, pal) {
          if (playing) playing = false
          else {
            val from = MountainSection.playFrom(index, ribbon.hours.lastIndex)
            chosen = if (from <= 0) null else ribbon.hours[from]
            playing = true
          }
        }
      }
    }
    val falls = MountainSection.phase(h, whole)
    val hours: @Composable () -> Unit = { SectionRibbon(ribbon, index, SeaBoard.ribbonLabel(ribbon.hours, index, now, off), pal, choose) }
    if (drawing != null) {
      drawing(h, MountainSection.whenLabel(h, now, off))
      hours()
      // What falls at the top and at the base is said nowhere else: it stays with the ribbon, or why it is not said yet.
      Row(Modifier.heightIn(min = if (icy) 32.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(falls ?: waiting ?: "", color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
        play()
      }
      FoldTitle(MountainSection.sectionTitle(), open, pal) { opened = !opened }
    } else {
      SectionHeader(MountainSection.sectionTitle(), pal) {}
      // The hour, then what falls: on the same line where both fit, the words on the next one otherwise (never cut); the play on
      // the right.
      Row(Modifier.heightIn(min = if (icy) 48.dp else 26.dp), verticalAlignment = Alignment.CenterVertically) {
        FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(1.dp), itemVerticalAlignment = Alignment.CenterVertically) {
          Text(MountainSection.whenLabel(h, now, off), color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1)
          falls?.let { Text(it, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
        }
        play()
      }
    }
    if (open) SectionPane(h, footM, topM, span, ground, dated, bands, now, off, w, pal, runs, whole, gate::refresh) { seen = it }
    if (drawing == null) {
      Spacer(Modifier.height(2.dp))
      hours()
    }
    if (open) {
      val tiles = MountainSection.tiles(h, footM, topM)
      if (tiles.isNotEmpty()) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          tiles.forEach { t -> TileView(t, pal, Modifier.weight(1f).fillMaxHeight()) }
          repeat(3 - tiles.size) { Spacer(Modifier.weight(1f)) }
        }
      }
      // First, the end not read yet ([MountainSection.waiting]), where it is not said above: the section is drawn without it,
      // completed when it comes. The notes that speak of both ends wait for both.
      val notes =
        listOfNotNull(
          waiting.takeIf { drawing == null },
          until,
          MountainSection.isoNote(h.iso).takeIf { whole },
          MountainSection.phaseNote().takeIf { whole && MountainSection.falls(h) != null },
        )
      if (notes.isNotEmpty()) Text(notes.joinToString(" "), color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium, lineHeight = fs(14.5f))
    }
  }
}

/** « ▶ 69 h », which plays the hours one after the other, or « ❚❚ Pause » while it does. */
@Composable
private fun PlayButton(playing: Boolean, left: Int, count: Int, pal: BoardPalette, onClick: () -> Unit) {
  Box(
    Modifier.padding(start = 6.dp)
      .height(26.dp)
      .clip(RoundedCornerShape(8.dp))
      .border(1.dp, pal.rule, RoundedCornerShape(8.dp))
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { contentDescription = MountainSection.playWords(playing, left, count) }
      .padding(horizontal = 10.dp),
    contentAlignment = Alignment.Center,
  ) {
    Text(MountainSection.playLabel(playing, left), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.SemiBold, maxLines = 1)
  }
}

/** Whether a part of a page is open, as a screen reader says it. */
internal fun foldState(open: Boolean): String = if (open) Lang.pick("déplié", "expanded") else Lang.pick("replié", "collapsed")

/** The title of a part that folds, written as that of a block: a touch anywhere on its line opens it, another folds it again. */
@Composable
internal fun FoldTitle(title: String, open: Boolean, pal: BoardPalette, onToggle: () -> Unit) {
  Row(
    Modifier.fillMaxWidth()
      .drawBehind { drawLine(pal.rule, Offset.Zero, Offset(size.width, 0f), density) }
      .clickable(role = Role.Button, onClick = onToggle)
      .semantics { stateDescription = foldState(open) }
      .heightIn(min = 48.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(title.uppercase(Locale.FRENCH), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Bold, letterSpacing = 0.06.em, modifier = Modifier.weight(1f))
    Icon(painterResource(R.drawable.ic_chevron), null, tint = pal.accent, modifier = Modifier.size(16.dp).rotate(if (open) 270f else 90f))
  }
}

/** The height of the pane of the section (dp). */
private const val PANE_H = 262f

/**
 * The section itself at the hour [h] (the sketch's `sceneB`), moving as the Mer's scene does: what falls on either side of
 * the line of the isotherm ([MountainSection.grain]), the streaks of the wind, the clouds it pushes, the stars at night. Out of
 * sight, in the background, with the animations turned off in the phone's settings or its battery saver on, it stands still
 * ([runs], [SeaScene.runs]: [onSeen] says whether it is on screen); else it moves for 30 s after it was last touched or the
 * hour it shows changed ([SeaScene.wakeKey]), 15 frames a second, 30 while rain falls or the wind streaks fast
 * ([MountainSection.frameMs]).
 *
 * What stands still at the hour (the sky, the veil of the clouds, the mountain and its snow, the lines, the words) is recorded
 * once into layers when the hour or the size changes, and only replayed at each frame; only what moves is drawn again. The
 * pane is its own layer (its clip), so that a frame draws the pane alone, not the page around it.
 */
@Composable
private fun SectionPane(
  h: MountainSection.Hour,
  footM: Int,
  topM: Int,
  span: MountainSection.Span,
  ground: MountainSection.Ground?,
  dated: String?,
  bands: List<MountainSection.Band>,
  now: Long,
  offsetS: Int,
  w: Float,
  pal: BoardPalette,
  runs: Boolean,
  whole: Boolean,
  check: () -> Unit,
  onSeen: (Boolean) -> Unit,
) {
  // The words of the pane change little from one hour to the next (the heights, « haut », « pied », the bands): kept measured.
  val measurer = rememberTextMeasurer(cacheSize = 32)
  val aria = MountainSection.aria(h, footM, topM, now, offsetS, whole)
  val light = pal.theme == TempScale.Theme.Light
  var touches by remember { mutableIntStateOf(0) }
  val motion = remember(h) { MountainSection.motion(h) }
  val clock = sceneClock(runs, SeaScene.wakeKey(h.ts) to touches, MountainSection.frameMs(h, motion), check)
  Spacer(
    Modifier.width(w.dp)
      .height(PANE_H.dp)
      .onGloballyPositioned { onSeen(!it.boundsInWindow().isEmpty) }
      // A touch on the section sets it moving again, taken from nothing else (the page still scrolls under the finger).
      .pointerInput(Unit) {
        awaitPointerEventScope {
          while (true) {
            if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) touches++
          }
        }
      }
      .semantics { contentDescription = aria }
      .clip(RoundedCornerShape(12.dp))
      .drawWithCache {
        val g = PaneGeo(h, footM, topM, span, size.width / density)
        val sky = obtainGraphicsLayer().apply { record { drawRect(MountainInk.sky(h.day, h.cloudPct)) } }
        val veil = obtainGraphicsLayer().apply { record { veil(g) } }
        val land = obtainGraphicsLayer().apply { record { land(g, ground, light) } }
        val words = obtainGraphicsLayer().apply { record { words(g, measurer, ground, dated, bands) } }
        onDrawBehind {
          val t = clock()
          drawLayer(sky)
          stars(g, t, motion)
          drawLayer(veil)
          clouds(g, t, motion)
          drawLayer(land)
          falls(g, t, motion)
          streaks(g, t, motion)
          drawLayer(words)
        }
      }
  )
}

/** Where the things of the section lie at the hour [h], in a pane [W] dp wide and [PANE_H] high (dp). */
private class PaneGeo(val h: MountainSection.Hour, val footM: Int, val topM: Int, val span: MountainSection.Span, val W: Float) {
  val H = PANE_H
  val zb = footM.toDouble()
  val zt = topM.toDouble()
  val d = zt - zb
  val x0 = 34f
  val xb = x0 + 14f
  val px = W * 0.56f
  val cloud = ((h.cloudPct ?: 0.0) / 100.0).coerceIn(0.0, 1.0)
  val isoMark = h.iso?.let { MountainSection.isoMark(it, span) }
  val isoY = isoMark?.let { MountainSection.isoY(it, span, H) }
  val falls = MountainSection.falls(h)
  val fallN = MountainSection.fallCount(MountainSection.drawnMm(h))
  val split = MountainSection.splitY(h, span, footM, topM, H)
  val fallBottom = min(H - 10f, y(zb - 40))

  fun y(z: Double) = span.y(z, H)

  /** The front slope of the area from its foot to its top, a broken line (the sketch's), and where a height lies on it. */
  fun xAt(z: Double): Float {
    val f = ((z - zb) / (zt - zb)).coerceIn(0.0, 1.0)
    for (i in 1 until FRONT.size) if (f <= FRONT[i].first) {
      val (f0, x0f) = FRONT[i - 1]
      val (f1, x1f) = FRONT[i]
      return (xb + (px - xb) * (x0f + (x1f - x0f) * (f - f0) / (f1 - f0))).toFloat()
    }
    return px
  }

  private companion object {
    val FRONT = listOf(0.0 to 0.0, 0.22 to 0.28, 0.56 to 0.55, 0.8 to 0.8, 1.0 to 1.0)
  }
}

/** The stars at night under a sky half clear, twinkling. */
private fun DrawScope.stars(g: PaneGeo, t: Float, motion: MountainSection.Motion) {
  if (g.h.day != false || g.cloud >= 0.5) return
  val k = density
  repeat(22) { i ->
    val sx = g.x0 + ((i * 61) % 101) / 101f * (g.W - 60)
    val sy = 10 + ((i * 37) % 53) / 53f * 90
    drawCircle(MountainInk.star.copy(alpha = MountainSection.starAlpha(i, t, motion)), 0.9f * k, Offset(sx * k, sy * k))
  }
}

/** The veil of the clouds at the top of the sky, the thicker the cloudier. */
private fun DrawScope.veil(g: PaneGeo) {
  if (g.cloud <= 0.15) return
  val k = density
  val vh = (26 + g.cloud * 30).toFloat()
  drawRect(Brush.verticalGradient(listOf(MountainInk.veil.copy(alpha = (g.cloud * 0.85).toFloat()), Color.Transparent), 0f, vh * k), size = Size(size.width, vh * k))
}

/** The clouds the wind pushes, high in the sky (still without a direction of the wind). */
private fun DrawScope.clouds(g: PaneGeo, t: Float, motion: MountainSection.Motion) {
  val k = density
  val puff = MountainInk.veil.copy(alpha = (0.16 + g.cloud * 0.2).toFloat())
  for (i in 0 until motion.clouds) {
    val cx = MountainSection.cloudX(i, t, g.x0, g.W - 26, motion)
    val cy = 22f + i * 15f
    drawOval(puff, Offset((cx - 32) * k, (cy - 5) * k), Size(64 * k, 12 * k))
    drawOval(puff, Offset((cx - 22) * k, (cy - 12) * k), Size(26 * k, 20 * k))
    drawOval(puff, Offset((cx - 4) * k, (cy - 15) * k), Size(30 * k, 24 * k))
  }
}

/** The ridges behind, the area's mountain, the snow on the ground, the heights of the top and of the foot, the line of 0 °C. */
private fun DrawScope.land(g: PaneGeo, ground: MountainSection.Ground?, light: Boolean) {
  val k = density
  val zb = g.zb
  val zt = g.zt
  val d = g.d
  val x0 = g.x0
  val xb = g.xb
  val px = g.px
  fun y(z: Double) = g.y(z)
  val rock = if (light) MountainInk.rockLight else MountainInk.rockDark
  val back =
    Path().apply {
      moveTo((x0 - 4) * k, y(zb + d * 0.35) * k)
      lineTo((x0 + 40) * k, y(zb + d * 0.62) * k)
      lineTo((x0 + 86) * k, y(zb + d * 0.42) * k)
      lineTo(g.W * 0.74f * k, y(zb + d * 0.9) * k)
      lineTo((g.W - 22) * k, y(zb + d * 0.5) * k)
      lineTo((g.W - 22) * k, g.H * k)
      lineTo((x0 - 4) * k, g.H * k)
      close()
    }
  drawPath(back, rock.copy(alpha = 0.45f))
  val pts =
    listOf(
      xb to y(zb),
      xb + (px - xb) * 0.28f to y(zb + d * 0.22),
      xb + (px - xb) * 0.55f to y(zb + d * 0.56),
      xb + (px - xb) * 0.8f to y(zb + d * 0.8),
      px to y(zt),
      px + 26 to y(zt - d * 0.24),
      px + 62 to y(zt - d * 0.36),
      (g.W - 30) to y(zt - d * 0.7),
    )
  val mountain =
    Path().apply {
      moveTo((x0 - 4) * k, g.H * k)
      lineTo((x0 - 4) * k, (y(zb) + 2) * k)
      pts.forEach { (x, yy) -> lineTo(x * k, yy * k) }
      lineTo((g.W - 30) * k, g.H * k)
      close()
    }
  drawPath(mountain, rock)
  // The snow on the ground of the model: a white coat along the slope, the thicker the deeper.
  ground?.levels?.let { lv ->
    fun th(cm: Double) = (cm / 16).coerceIn(1.5, 9.0).toFloat()
    for (i in 1 until lv.size) {
      val (za, ca) = lv[i - 1]
      val (zc, cc) = lv[i]
      drawLine(Color.White, Offset(g.xAt(za.toDouble()) * k, (y(za.toDouble()) - 1) * k), Offset(g.xAt(zc.toDouble()) * k, (y(zc.toDouble()) - 1) * k), (th(ca) + th(cc)) / 2 * k, cap = StrokeCap.Round)
    }
    lv.lastOrNull()?.takeIf { it.first >= zt - d * 0.3 }?.let { (_, cm) ->
      drawLine(Color.White, Offset(px * k, (y(zt) - 1) * k), Offset((px + 26) * k, (y(zt - d * 0.24) - 1) * k), th(cm) * k, cap = StrokeCap.Round)
    }
  }
  // The heights of the top and of the foot, as dotted lines across.
  listOf(zt, zb).forEach { z -> dashes(MountainInk.ink.copy(alpha = 0.28f), x0 - 4, g.W - 26, y(z), 1f, 2f, 4f) }
  // The line of the 0 °C isotherm of the hour, checked against the temperatures (its words come over what falls and the wind).
  val mark = g.isoMark
  val isoY = g.isoY
  if (mark != null && isoY != null) {
    if (mark.beyond != 0) dashes(MountainInk.iso, x0 - 4, g.W - 26, isoY, 1.6f, 2f, 5f) else dashes(MountainInk.iso, x0 - 4, g.W - 26, isoY, 1.6f, 6f, 4f)
  }
}

/**
 * What falls at the hour, each end's where it is wet: the top's above the line of the isotherm, the foot's under it, flakes and
 * drops mixed where it rains at the foot and snows at the top. Where the line does not cut the mountain as the temperatures say
 * (beyond an end, or in an inversion), the middle of the mountain. Each keeps to its side, down to a little under the foot;
 * nothing on the side of a dry end.
 */
private fun DrawScope.falls(g: PaneGeo, t: Float, motion: MountainSection.Motion) {
  val falls = g.falls ?: return
  val k = density
  val slant = motion.rainDrift / MountainSection.RAIN_DPS * 6f
  val flake = Color.White.copy(alpha = 0.9f)
  for (i in 0 until g.fallN) {
    val p = MountainSection.grain(i, t, g.x0, g.W - 28, 14f, g.split, g.fallBottom, motion, falls) ?: continue
    if (p.drop) drawLine(MountainInk.rain, Offset(p.x * k, p.y * k), Offset((p.x + slant) * k, (p.y + 6) * k), 1.3f * k, cap = StrokeCap.Round)
    else drawCircle(flake, (1f + (i % 3) * 0.3f) * k, Offset(p.x * k, p.y * k))
  }
}

/** The streaks of the wind in the air over the area, the way it blows. */
private fun DrawScope.streaks(g: PaneGeo, t: Float, motion: MountainSection.Motion) {
  val k = density
  val streak = Color.White.copy(alpha = 0.38f)
  for (i in 0 until motion.streaks) {
    val s = MountainSection.streak(i, t, g.x0, g.W - 28, 24f, g.y(g.zt) + 50f, motion)
    drawLine(streak, Offset(s.tail * k, s.y * k), Offset(s.head * k, s.y * k), 1.2f * k, cap = StrokeCap.Round)
  }
}

/**
 * The words over what falls and the streaks, so that nothing crosses them: those of the isotherm (clear of the temperature of the
 * top), the bands of the bulletin at their heights on the right, the heights on the left, the temperatures at the top and at the
 * foot, the snow on the ground at each and its day, the clouds.
 */
private fun DrawScope.words(g: PaneGeo, measurer: TextMeasurer, ground: MountainSection.Ground?, dated: String?, bands: List<MountainSection.Band>) {
  val h = g.h
  val x0 = g.x0
  val xb = g.xb
  val px = g.px
  val W = g.W
  val zb = g.zb
  val zt = g.zt
  fun y(z: Double) = g.y(z)
  val mark = g.isoMark
  val isoY = g.isoY
  if (mark != null && isoY != null) {
    chipText(measurer, mark.label, W - 30, MountainSection.isoWordsBaseline(isoY, y(zt)), 10.5f, MountainInk.readable(MountainInk.iso), 1, FontWeight.Bold)
  }
  val k = density
  bands.forEach { b ->
    val col = BoardPalette.Dark.tone(HomeBoard.avalancheTone(b.level))
    val top = y(b.hi)
    val bottom = y(b.lo)
    drawRoundRect(col, Offset((W - 20) * k, top * k), Size(16 * k, max(2f, bottom - top - 1) * k), CornerRadius(3 * k))
    if (bottom - top > 14) textMid(measurer, "${b.level}", W - 12, (top + bottom) / 2 + 4, 11f, TempScale.readableOn(Color(0xFF10151C), listOf(col)))
    b.lowerM?.let { chipText(measurer, NearbyBoard.thousands(it), W - 24, y(it.toDouble()) + 3.5f, 9f, MountainInk.ink, 1, FontWeight.Medium) }
  }
  if (bands.isNotEmpty()) chipText(measurer, "BRA", W - 12, 11f, 8f, MountainInk.ink, 0, FontWeight.Medium)
  chipText(measurer, NearbyBoard.thousands(g.topM), x0 - 6, y(zt) + 3.5f, 9.5f, MountainInk.ink, 1, FontWeight.Medium)
  chipText(measurer, MountainSection.topWord(), x0 - 6, y(zt) - 9f, 8.5f, MountainInk.ink, 1, FontWeight.Medium)
  chipText(measurer, NearbyBoard.thousands(g.footM), x0 - 6, y(zb) + 3.5f, 9.5f, MountainInk.ink, 1, FontWeight.Medium)
  chipText(measurer, MountainSection.footWord(), x0 - 6, y(zb) + 16f, 8.5f, MountainInk.ink, 1, FontWeight.Medium)
  h.topC?.let { t -> chipText(measurer, Units.deg(t), px + 12, y(zt) - 6, 15f, MountainInk.temperature(t), -1, FontWeight.Bold) }
  val footRight = h.footC?.let { t -> chipText(measurer, Units.deg(t), xb + 6, y(zb) + 19, 15f, MountainInk.temperature(t), -1, FontWeight.Bold) } ?: (xb + 6)
  ground?.topCm?.let { chipText(measurer, MountainSection.groundWords(it), px - 10, y(zt) - 12, 10f, MountainInk.ink, 1, FontWeight.Bold) }
  val footEnd = ground?.footCm?.let { chipText(measurer, MountainSection.groundWords(it), footRight + 8, y(zb) + 18, 10f, MountainInk.ink, -1, FontWeight.Bold) }
  // The day of the snow model when it is not today's, by the depth it dates: over the top's, else after the foot's.
  if (dated != null) {
    if (ground?.topCm != null) chipText(measurer, dated, px - 10, y(zt) - 26, 8.5f, MountainInk.ink, 1, FontWeight.Medium)
    else if (footEnd != null) chipText(measurer, dated, footEnd + 5, y(zb) + 18, 8.5f, MountainInk.ink, -1, FontWeight.Medium)
  }
  val foot = listOfNotNull(MountainSection.cloudWords(h), MountainSection.schematic()).joinToString(" · ")
  chipText(measurer, foot, x0 + 2, g.H - 6, 8.5f, MountainInk.ink, -1, FontWeight.Medium)
}

/**
 * Writes [text] on a dark chip, its baseline at [baseline] (dp), anchored at [x] by [align] (−1 start, 0 middle, 1 end); the x
 * where the chip ends on the right.
 */
private fun DrawScope.chipText(m: TextMeasurer, text: String, x: Float, baseline: Float, sizeDp: Float, colour: Color, align: Int, weight: FontWeight): Float {
  val r = m.measure(text, TextStyle(color = colour, fontSize = sizeDp.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1)
  val k = density
  val left = x * k - when (align) { 0 -> r.size.width / 2f; 1 -> r.size.width.toFloat(); else -> 0f }
  val top = baseline * k - r.firstBaseline
  val pad = 3 * k
  drawRoundRect(MountainInk.chip, Offset(left - pad, top - pad * 0.4f), Size(r.size.width + 2 * pad, r.size.height + pad * 0.8f), CornerRadius(4 * k))
  drawText(r, topLeft = Offset(left, top))
  return (left + r.size.width + pad) / k
}

/**
 * A dashed line across at [y], from [x0] to [x1], [width] thick, [on] drawn and [off] left out in turn (all in dp): drawn dash by dash,
 * a path effect on a line being dropped by some phones' drawing (seen solid on the Android 8 emulator).
 */
private fun DrawScope.dashes(colour: Color, x0: Float, x1: Float, y: Float, width: Float, on: Float, off: Float) {
  val k = density
  var x = x0
  while (x < x1) {
    drawLine(colour, Offset(x * k, y * k), Offset(min(x + on, x1) * k, y * k), width * k)
    x += on + off
  }
}

/** Writes [text] bold, centred on [x], its baseline at [baseline] (dp), without a chip (a level on its band). */
private fun DrawScope.textMid(m: TextMeasurer, text: String, x: Float, baseline: Float, sizeDp: Float, colour: Color) {
  val r = m.measure(text, TextStyle(color = colour, fontSize = sizeDp.dp.toSp(), fontWeight = FontWeight.Bold), softWrap = false, maxLines = 1)
  drawText(r, topLeft = Offset(x * density - r.size.width / 2f, baseline * density - r.firstBaseline))
}

/**
 * The ribbon of the 72 hours: the pill of the hour chosen with an arrow each side and « Maintenant » on its right (the Mer's),
 * then the bars of the precipitation, the nights, the midnights and the days, and the one cursor. A finger, a touch or the
 * arrows move it ([onIndex]); for a screen reader it is a slider of the hours, its value the words of the pill.
 */
@Composable
internal fun SectionRibbon(r: MountainSection.Ribbon, index: Int, label: String, pal: BoardPalette, onIndex: (Int) -> Unit) {
  val measurer = rememberTextMeasurer()
  val n = r.hours.size
  val pillW = SeaBoard.pillWidth(false)
  val snow = if (pal.theme == TempScale.Theme.Light) MountainInk.snowBarLight else pal.iconRoles["vg"] ?: pal.text
  Column {
    // Above the ribbon in the order of the touches (`zIndex`), as on the Mer.
    Box(Modifier.width(r.w.dp).height(SeaBoard.PILL_ROW.dp).zIndex(1f)) {
      val left = (r.x(index) - pillW / 2).coerceIn(0f, max(0f, r.w - pillW - SeaBoard.NOW_BUTTON))
      Row(Modifier.offset(x = left.dp).width(pillW.dp).height(23.dp).chosenMark(true, RoundedCornerShape(50)), verticalAlignment = Alignment.CenterVertically) {
        PillArrow("◀", index > 0, pal)
        Text(label, color = pal.chosenInk, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        PillArrow("▶", index < n - 1, pal)
      }
      val (earlier, later) = SeaBoard.arrowTouches(left, pillW, r.w)
      ArrowTouch(earlier, SeaBoard.ribbonPrev(), index > 0) { onIndex(index - 1) }
      ArrowTouch(later, SeaBoard.ribbonNext(), index < n - 1) { onIndex(index + 1) }
      Box(
        Modifier.align(Alignment.TopEnd).height(23.dp).clip(RoundedCornerShape(50)).border(1.dp, pal.rule, RoundedCornerShape(50)).clickable(role = Role.Button) { onIndex(0) }.padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(SeaBoard.ribbonNow(), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.SemiBold, maxLines = 1)
      }
    }
    Spacer(Modifier.height(4.dp))
    val labels = 16f
    Canvas(
      Modifier.width(r.w.dp)
        .height((r.h + labels).dp)
        .pointerInput(r) { detectTapGestures { o -> onIndex(r.indexAt(o.x / density)) } }
        .pointerInput(r) {
          detectHorizontalDragGestures(onDragStart = { o -> onIndex(r.indexAt(o.x / density)) }) { change, _ ->
            change.consume()
            onIndex(r.indexAt(change.position.x / density))
          }
        }
        .semantics {
          contentDescription = MountainSection.ribbonAria()
          stateDescription = label
          progressBarRangeInfo = ProgressBarRangeInfo(index.toFloat(), 0f..(n - 1).toFloat(), steps = max(0, n - 2))
          setProgress { v ->
            onIndex(v.roundToInt().coerceIn(0, n - 1))
            true
          }
        }
    ) {
      val k = density
      drawRoundRect(pal.text.copy(alpha = 0.05f), Offset.Zero, Size(r.w * k, r.h * k), CornerRadius(8 * k))
      r.nights.forEach { (x, bw) -> drawRect(pal.t3.copy(alpha = 0.13f), Offset(max(0f, x) * k, 0f), Size(min(bw, r.w - x) * k, r.h * k)) }
      r.midnights.forEach { x -> drawLine(pal.rule, Offset(x * k, 0f), Offset(x * k, r.h * k), k) }
      r.bars.forEach { b -> drawRoundRect(if (b.snow) snow else pal.rainOf(b.mm), Offset(b.x * k, (r.h - 2 - b.h) * k), Size(b.w * k, b.h * k), CornerRadius(1f * k)) }
      r.days.forEach { d -> textMid(measurer, d.text, d.x.coerceIn(12f, r.w - 12f), r.h + labels - 3, 11f, pal.t2) }
      val cx = r.x(index) * k
      hourRing(cx, r.w * k / n, 0f, r.h * k, pal.accent)
    }
  }
}

package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.ui.chosenMark
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

// ------------------------------------------------------------------------------------------------------------- the tabs

/** The tabs of the beach (the card's `.mc-switch`): Plage, Surf, Vent, the width of the page. */
@Composable
internal fun SeaTabsView(tab: String, pal: BoardPalette, onTab: (String) -> Unit) = SeaSwitch(SeaSurf.tabs(), tab, pal, fill = true, onPick = onTab)

/** The switch: a round chip a choice, the one made ringed in green ([chosenMark]); [fill] spreads them over the width (the tabs of the beach). */
@Composable
internal fun SeaSwitch(items: List<Pair<String, String>>, selected: String, pal: BoardPalette, fill: Boolean, onPick: (String) -> Unit) {
  Row(if (fill) Modifier.fillMaxWidth() else Modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    items.forEach { (id, word) ->
      val on = id == selected
      Box(
        (if (fill) Modifier.weight(1f) else Modifier)
          .chosenMark(on, RoundedCornerShape(50))
          .clickable(role = Role.Tab) { onPick(id) }
          .semantics { this.selected = on }
          .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(word, color = if (on) pal.chosenInk else pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1)
      }
    }
  }
}

// ---------------------------------------------------------------------------------------------------- shared drawings

/** The colour of a key's tone (the beach, the swell, the wind), readable on the board. */
internal fun keyInk(pal: BoardPalette, tone: String): Color = tileInk(pal, tone)

/**
 * The round of the site's map (the card's `seaRose`): the line of the beach with the sea on its side, the arrow of the swell and
 * the dashed one of the wind, each turned to where it comes from; [size] in dp.
 */
@Composable
internal fun RoseView(facing: Double, swell: Double?, wind: Double?, size: Float, pal: BoardPalette, aria: String) {
  val measurer = rememberTextMeasurer()
  val dirs = remember { listOf(0.0, 90.0, 180.0, 270.0).map { HomeBoard.sector(it) } }
  Canvas(Modifier.size(size.dp).semantics { contentDescription = aria }) {
    val k = this.size.width / 120f
    val c = Offset(60 * k, 60 * k)
    roseGround(facing, k, c, dirs, measurer, pal)
    wind?.let { w ->
      rotate(w.toFloat(), c) {
        val p = Path().apply { moveTo(60 * k, 12 * k); lineTo(60 * k, 40 * k); moveTo(54 * k, 34 * k); lineTo(60 * k, 41 * k); lineTo(66 * k, 34 * k) }
        drawPath(p, pal.wind, style = Stroke(2 * k, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * k, 3 * k))))
      }
    }
    swell?.let { s ->
      rotate(s.toFloat(), c) {
        val p = Path().apply { moveTo(60 * k, 10 * k); lineTo(60 * k, 54 * k); moveTo(53 * k, 46 * k); lineTo(60 * k, 55 * k); lineTo(67 * k, 46 * k) }
        drawPath(p, pal.rain, style = Stroke(3.5f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
      }
    }
  }
}

/** The ground of a round 120 [k] wide centred on [c]: its circle, its four letters, the line of the beach with the sea on its side. */
private fun DrawScope.roseGround(facing: Double?, k: Float, c: Offset, dirs: List<String>, measurer: TextMeasurer, pal: BoardPalette) {
  drawCircle(pal.rule, 46 * k, c, style = Stroke(1.5f * k))
  listOf(0.0, 90.0, 180.0, 270.0).forEachIndexed { i, deg ->
    val a = deg * PI / 180
    val layout = measurer.measure(dirs[i], TextStyle(fontSize = (10 * k).toSp(), fontWeight = FontWeight.Bold))
    drawText(layout, tileInk(pal, "t3"), Offset(c.x + (55 * sin(a)).toFloat() * k - layout.size.width / 2f, c.y - (55 * cos(a)).toFloat() * k - layout.size.height / 2f))
  }
  if (facing == null) return
  rotate(facing.toFloat(), c) {
    val half = Path().apply { arcTo(androidx.compose.ui.geometry.Rect(c.x - 46 * k, c.y - 46 * k, c.x + 46 * k, c.y + 46 * k), 180f, 180f, true); close() }
    drawPath(half, pal.rain.copy(alpha = 0.22f))
    drawLine(pal.text, Offset(c.x - 46 * k, c.y), Offset(c.x + 46 * k, c.y), 3 * k, StrokeCap.Round)
  }
}

/** A dashed line, as a path: drawn as a line, it comes out whole under Android 9 (seen on the emulator, Android 8). */
private fun DrawScope.dashes(ink: Color, a: Offset, b: Offset, width: Float, on: Float, off: Float, cap: StrokeCap = StrokeCap.Butt) =
  drawPath(Path().apply { moveTo(a.x, a.y); lineTo(b.x, b.y) }, ink, style = Stroke(width, cap = cap, pathEffect = PathEffect.dashPathEffect(floatArrayOf(on, off))))

/** The colour of a part of the sea: its arrow and its key; the violet of the secondary swell made to stand out on the card. */
internal fun partInk(pal: BoardPalette, tone: String): Color = if (tone == "night") TempScale.readableOn(pal.glowNight, pal.grounds) else pal.of(tone)

/**
 * What the sea is made of (« D’où viennent les vagues »): the round of the Surf tab, an arrow a part from where it comes, side
 * by side and as thick as it is high, that of the wind's waves dashed; beside it, the parts in words. [onBack] on the Plage tab,
 * where it stands in for the activities, at their height at least ([minH] dp).
 */
@Composable
internal fun PartsView(p: SeaBoard.SeaParts, pal: BoardPalette, minH: Float = 0f, onBack: (() -> Unit)? = null) {
  val measurer = rememberTextMeasurer()
  val dirs = remember(p) { listOf(0.0, 90.0, 180.0, 270.0).map { HomeBoard.sector(it) } }
  Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
    SectionHeader(p.title, pal) {
      Row(verticalAlignment = Alignment.CenterVertically) {
        Text(p.at, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
        if (onBack != null) Text(
          SeaBoard.activitiesBack(),
          color = pal.accent,
          fontSize = fs(11f),
          fontWeight = FontWeight.Bold,
          maxLines = 1,
          softWrap = false,
          modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button, onClick = onBack).padding(start = 10.dp),
        )
      }
    }
    Row(Modifier.fillMaxWidth().heightIn(min = minH.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
      Canvas(Modifier.size(150.dp).semantics { contentDescription = p.title }) {
        // 4 around the 120 of the round: a thick arrow reaches past its circle.
        val k = size.width / 128f
        val c = Offset(64 * k, 64 * k)
        roseGround(p.facingDeg, k, c, dirs, measurer, pal)
        p.parts.forEach { part ->
          val a = part.arrow ?: return@forEach
          rotate(a.fromDeg.toFloat(), c) {
            val x = c.x + a.aside * k
            val head = a.head * k
            val end = c.y + (a.end - 60) * k
            val ink = partInk(pal, part.tone)
            val from = Offset(x, c.y + (a.start - 60) * k)
            if (a.dashed) dashes(ink, from, Offset(x, end - 2 * k), a.width * k, 4 * k, 4 * k, StrokeCap.Round) else drawLine(ink, from, Offset(x, end - 2 * k), a.width * k, StrokeCap.Round)
            drawPath(Path().apply { moveTo(x - head, end - head); lineTo(x, end); lineTo(x + head, end - head) }, ink, style = Stroke(a.width * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
          }
        }
      }
      Column(Modifier.weight(1f)) {
        p.parts.forEachIndexed { i, part ->
          if (i > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(pal.rule))
          Column(Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              Box(Modifier.size(width = 16.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (part.arrow == null) pal.rule else partInk(pal, part.tone)))
              Text(part.name, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
              if (part.value.isNotEmpty()) Text(part.value, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
            if (part.words.isNotEmpty()) Text(part.words, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
          }
        }
      }
    }
    val note = p.note(pal.text.luminance() > 0.5f)
    if (note.isNotEmpty()) Text(note, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun KeysView(keys: List<SeaSurf.Key>, pal: BoardPalette, modifier: Modifier = Modifier) {
  Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    keys.forEach { k ->
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width = 14.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (k.tone == "text") pal.text else if (k.tone == "rain") pal.rain else pal.wind))
        Text(k.text, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
      }
    }
  }
}

/** The note of the hour as a ring (the card's `scoreRing`), its points in the colour of their share, « sur 8 » under. */
@Composable
private fun ScoreView(points: Double, outOf: Double, pal: BoardPalette) {
  val tone = SeaBoard.pointsTone(points, outOf)
  Column(horizontalAlignment = Alignment.CenterHorizontally) {
    Box(contentAlignment = Alignment.Center) {
      Canvas(Modifier.size(58.dp)) {
        val k = size.width / 50f
        val r = 21 * k
        drawCircle(pal.rule, r, center, style = Stroke(5 * k))
        drawArc(tileInk(pal, tone), -90f, 360f * (points / outOf).coerceIn(0.0, 1.0).toFloat(), false, Offset(center.x - r, center.y - r), Size(2 * r, 2 * r), style = Stroke(5 * k, cap = StrokeCap.Round))
      }
      Text(HomeBoard.fmt(points), color = tileInk(pal, tone), fontSize = fs(18f), fontWeight = FontWeight.Bold)
    }
    Text(SeaSurf.scoreOf(outOf), color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium)
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipsView(chips: List<SeaSurf.Chip>, pal: BoardPalette) {
  FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
    chips.forEach { c ->
      val text = buildAnnotatedString {
        c.parts.forEach { p ->
          if (p.tone == null && !p.bold) append(p.text)
          else withStyle(SpanStyle(color = if (p.tone != null) tileInk(pal, p.tone) else Color.Unspecified, fontWeight = if (p.bold) FontWeight.Bold else null)) { append(p.text) }
        }
      }
      Text(
        text,
        color = pal.text,
        fontSize = fs(13f),
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.border(1.5.dp, pal.of(c.tone), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp),
      )
    }
  }
}

/** The tiles [cols] by [cols] (the card's `.bts` of the Surf page, two by two; `.mc-summary` of the Wind page). */
@Composable
private fun TileGrid(tiles: List<SeaBoard.Tile>, cols: Int, pal: BoardPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    tiles.chunked(cols).forEach { row ->
      Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        row.forEach { TileView(it, pal, Modifier.weight(1f).fillMaxHeight()) }
        repeat(cols - row.size) { Spacer(Modifier.weight(1f)) }
      }
    }
  }
}

// ------------------------------------------------------------------------------------------------------- the Surf page

/**
 * The Surf tab at the hour chosen: [parts] is what the sea is made of; the section is the simple one, or its [detail] once
 * asked for ([onDetail]), where [onProfile] chooses a profile of the floor. On a wide page ([wide]) the card's two columns: the
 * round, the chips, the tiles, the sea and the days on the left, the section, what the profile says and the 72 hours on the
 * right.
 */
@Composable
internal fun SurfView(p: SeaSurf.Page, credit: String?, w: Float, wide: Boolean, pal: BoardPalette, detail: Boolean, onDetail: (Boolean) -> Unit, parts: @Composable () -> Unit, onProfile: (Int) -> Unit) {
  val half = (w - 28) / 2
  val cw = if (wide) half else w
  val round: @Composable () -> Unit = {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      p.facingDeg?.let { RoseView(it, p.swellDeg, p.windDeg, if (wide) 132f else 118f, pal, SeaSurf.faces(it)) }
      KeysView(p.keys, pal, Modifier.weight(1f))
      if (p.points != null && p.outOf != null && p.outOf > 0) ScoreView(p.points, p.outOf, pal)
    }
  }
  val cut: @Composable () -> Unit = {
    val c = p.cut
    if (c != null) SectionBox(c, p, cw, detail, pal, onDetail, onProfile)
    else p.cutWords?.let { Text(it, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
  }
  val indicators: @Composable () -> Unit = {
    if (p.indicators.isNotEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeader(SeaSurf.indicatorsTitle(), pal) { Text(SeaSurf.worked(), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
        p.indicators.forEach { (k, v) ->
          Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(k, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(v, color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End)
          }
        }
      }
    }
  }
  val frieze: @Composable () -> Unit = {
    p.frieze?.let { f ->
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeader(SeaSurf.friezeTitle(), pal) { Text(SeaSurf.friezeRight(), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
        FriezeView(f, if (wide) 150f else 128f, pal)
      }
    }
  }
  val days: @Composable () -> Unit = {
    if (p.days.isNotEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeader(SeaSurf.daysTitle(), pal) {}
        // A box a day (the card's `.sfj`).
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
          p.days.forEach { d ->
            Column(
              Modifier.weight(1f).fillMaxHeight().border(1.5.dp, pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 8.dp, vertical = 6.dp),
              verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
              Text(d.name, color = if (d.today) tileInk(pal, "accent") else pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Bold)
              d.swell?.let { Text(it, color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.SemiBold) }
              d.wind?.let { Text(it, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
              d.best?.let { Text(it, color = tileInk(pal, d.bestTone), fontSize = fs(13f), fontWeight = FontWeight.SemiBold) }
            }
          }
        }
      }
    }
  }
  val chips: @Composable () -> Unit = { if (p.chips.isNotEmpty()) ChipsView(p.chips, pal) }
  val tiles: @Composable () -> Unit = { if (p.tiles.isNotEmpty()) TileGrid(p.tiles, 2, pal) }
  Column(verticalArrangement = Arrangement.spacedBy(if (wide) 12.dp else 10.dp)) {
    if (wide) {
      Row(horizontalArrangement = Arrangement.spacedBy(28.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          round()
          chips()
          tiles()
          parts()
          days()
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
          cut()
          indicators()
          frieze()
        }
      }
    } else {
      round()
      chips()
      tiles()
      cut()
      // What the sea is made of at the hour chosen (the card's `beachParts`), between the section and what the profile says.
      parts()
      indicators()
      frieze()
      days()
    }
    Text(p.note, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    credit?.let { Text(it, color = pal.t4, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
  }
}

@Composable
private fun ProfileButton(p: SeaSurf.Profile, pal: BoardPalette, modifier: Modifier, onClick: () -> Unit) {
  val shape = RoundedCornerShape(8.dp)
  Column(
    modifier.chosenMark(p.on, shape)
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { selected = p.on }
      .padding(4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    val ink = if (p.on) pal.chosenInk else pal.t2
    Canvas(Modifier.fillMaxWidth().height(30.dp)) {
      val n = p.heights.size
      val path = Path()
      var open = false
      p.heights.forEachIndexed { j, z ->
        if (z == null) {
          open = false
          return@forEachIndexed
        }
        val x = j * size.width / (n - 1)
        val y = ((17 - z / 5.0).coerceIn(1.0, 33.0) / 34.0 * size.height).toFloat()
        if (open) path.lineTo(x, y) else path.moveTo(x, y)
        open = true
      }
      drawPath(path, ink, style = Stroke(1.6f * density))
    }
    Text(p.label, color = ink, fontSize = fs(11f), fontWeight = FontWeight.Bold, maxLines = 1)
  }
}

/** The sand of the section and what is written on it, fixed colours in every theme (the card's `SAND`), the paler one not measured. */
internal val SAND = Color(0xFFDCC794)
private val SAND_TOP = Color(0xFFF4E2B4)
internal val SAND_JOINED = Color(0xFFF1EAD6)
private val SAND_DASHES = Color(0xFF8A744A)
internal val SAND_INK = Color(0xFF3A2E10)

/**
 * The beach in section with its words: the simple drawing, where the waves break in one sentence and « Voir le détail »; or the
 * detailed one, with what its figures are, the survey's credit, whole, and the profiles to choose from.
 */
@Composable
private fun SectionBox(c: SeaSurf.Cut, p: SeaSurf.Page, w: Float, detail: Boolean, pal: BoardPalette, onDetail: (Boolean) -> Unit, onProfile: (Int) -> Unit) {
  val s = remember(c, w, detail) { SeaSurf.Section(c, w, detail) }
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    SectionHeader(if (detail) SeaSurf.detailTitle() else SeaSurf.cutTitle(), pal) {
      val right = if (!detail) SeaSurf.cutRight() else if (c.shoreM != null) SeaSurf.detailRight() else ""
      Text(right, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1)
    }
    SectionView(s, p.cutWords.orEmpty(), pal) { onDetail(true) }
    p.cutWords?.let { words ->
      val bold = SeaSurf.fromEdge(c)
      val at = bold?.let { words.indexOf(it) } ?: -1
      Text(
        buildAnnotatedString {
          append(words)
          if (bold != null && at >= 0) addStyle(SpanStyle(fontWeight = FontWeight.Bold), at, at + bold.length)
        },
        color = pal.text,
        fontSize = fs(15f),
        fontWeight = FontWeight.Medium,
      )
    }
    // The whole line opens or closes the detail: its words alone are a small target.
    Text(
      buildAnnotatedString {
        append(if (detail) SeaSurf.detailWords(s) else SeaSurf.simpleWords(s))
        append(" ")
        withStyle(SpanStyle(color = tileInk(pal, "accent"), fontWeight = FontWeight.Bold)) { append(if (detail) SeaSurf.detailClose() else SeaSurf.detailOpen()) }
      },
      color = pal.t2,
      fontSize = fs(13f),
      fontWeight = FontWeight.Medium,
      modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable(role = Role.Button) { onDetail(!detail) }.padding(vertical = 4.dp),
    )
    if (!detail) return@Column
    // The survey's credit, whole, and that it is not for navigation (the API's `not_for_navigation`).
    p.floorCredit?.let { Text(it, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
    if (p.profiles.isNotEmpty()) {
      SectionHeader(SeaSurf.profilesTitle(), pal) { Text(SeaSurf.surveyed(p.surveyYears), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
      Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { p.profiles.forEach { ProfileButton(it, pal, Modifier.weight(1f)) { onProfile(it.index) } } }
    }
  }
}

/**
 * The beach in section, as [s] says it: the sand where the survey has a value, paler and dashed over a short gap, hatched and
 * « non mesuré » over a wide one; the water at the tide of the hour with its swell, its edge, the foam and where the waves
 * break; the depths every 100 m. A touch opens the detail ([onOpen]); on the detail, it says « non mesuré » where it is.
 */
@Composable
private fun SectionView(s: SeaSurf.Section, words: String, pal: BoardPalette, onOpen: () -> Unit) {
  val measurer = rememberTextMeasurer()
  val halo = pal.grounds.first()
  val dens = LocalDensity.current.density
  var touched by remember(s) { mutableStateOf<SeaSurf.Blank?>(null) }
  val touch =
    if (s.detail) Modifier.pointerInput(s) { detectTapGestures { at -> touched = s.blankAt(at.x / dens)?.takeIf { it != touched } } }
    else Modifier.clickable(interactionSource = null, indication = null, onClickLabel = SeaSurf.detailOpen(), onClick = onOpen)
  Canvas(Modifier.fillMaxWidth().height((s.h + if (s.axis.isEmpty()) 0f else 18f).dp).then(touch).semantics { contentDescription = "${if (s.detail) SeaSurf.detailTitle() else SeaSurf.cutTitle()}. $words" }) {
    val k = density
    val w = size.width
    val h = s.h * k
    val c = s.cut
    fun px(d: Double, m: Double) = Offset(s.x(d) * k, s.y(m) * k)
    fun word(text: String, sizeDp: Float = 11.5f, weight: FontWeight = FontWeight.Bold) = measurer.measure(text, TextStyle(fontSize = sizeDp.dp.toSp(), fontWeight = weight), softWrap = false, maxLines = 1)
    /** The words with their baseline at [y] dp, centred on [x] dp. */
    fun at(t: TextLayoutResult, x: Float, y: Float) = Offset(x * k - t.size.width / 2f, y * k - t.firstBaseline)
    val frame = Path().apply { addRoundRect(RoundRect(0f, 0f, w, h, CornerRadius(12 * k))) }
    clipPath(frame) {
      drawRect(pal.rain.copy(alpha = 0.10f), size = Size(w, h))
      val water = s.surface.map { (d, m) -> px(d, m) }
      if (water.size > 1) {
        drawPath(Path().apply { moveTo(water.first().x, h); water.forEach { lineTo(it.x, it.y) }; lineTo(w, h); close() }, pal.rain.copy(alpha = 0.45f))
        val xb = c.breakM
        val foam = if (xb == null) emptyList() else s.surface.filter { it.first >= s.waterFrom && it.first <= xb }
        if (foam.size > 2) {
          val p = Path()
          foam.forEachIndexed { i, (d, m) -> px(d, m).let { if (i == 0) p.moveTo(it.x, it.y - 3 * k) else p.lineTo(it.x, it.y - 3 * k) } }
          foam.asReversed().forEach { (d, _) -> px(d, c.tide).let { p.lineTo(it.x, it.y + k) } }
          p.close()
          drawPath(p, Color.White.copy(alpha = 0.85f))
        }
        drawPath(Path().apply { water.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }, pal.rain, style = Stroke(2 * k))
      }
      // The sand: a run between two stretches not measured.
      val run = ArrayList<Offset>()
      fun flush() {
        if (run.size > 1) {
          drawPath(Path().apply { moveTo(run.first().x, h); run.forEach { lineTo(it.x, it.y) }; lineTo(run.last().x, h); close() }, SAND)
          drawPath(Path().apply { run.forEachIndexed { i, o -> if (i == 0) moveTo(o.x, o.y) else lineTo(o.x, o.y) } }, SAND_TOP, style = Stroke(2 * k))
        }
        run.clear()
      }
      for (d in s.d0..s.d1) {
        val z = c.floor.z(d)
        if (z == null || c.floor.gapAt(d.toDouble()) != null) flush() else run += px(d.toDouble(), z)
      }
      flush()
      c.floor.gaps.filter { it.joined }.forEach { g ->
        val a = px(g.fromM.toDouble(), c.floor.z(g.fromM) ?: return@forEach)
        val b = px(g.toM.toDouble(), c.floor.z(g.toM) ?: return@forEach)
        drawPath(Path().apply { moveTo(a.x - 0.4f * k, h); lineTo(a.x - 0.4f * k, a.y); lineTo(b.x + 0.4f * k, b.y); lineTo(b.x + 0.4f * k, h); close() }, SAND_JOINED)
        dashes(SAND_DASHES, a, b, 2 * k, 4 * k, 4 * k)
      }
      s.blanks.filter { !it.joined }.forEach { b ->
        clipRect(b.x0 * k, b.top * k, b.x1 * k, h) {
          var x = b.x0 * k
          while (x < b.x1 * k + h) {
            drawLine(pal.text.copy(alpha = 0.3f), Offset(x, b.top * k), Offset(x - (h - b.top * k), h), 1.5f * k)
            x += 11 * k
          }
        }
        if (b.word) haloText(word(SeaSurf.notMeasured()).let { it to at(it, (b.x0 + b.x1) / 2, s.h - 9) }, pal.text, halo)
      }
      s.depths.forEach { m ->
        drawLine(pal.text.copy(alpha = 0.65f), Offset(m.x * k, m.top * k), Offset(m.x * k, m.y * k), 1.1f * k)
        val t = word(m.text)
        if (m.inSand) drawText(t, SAND_INK, at(t, m.x, m.textY)) else haloText(t to at(t, m.x, m.textY), pal.text, halo)
      }
      s.upper?.let { m -> word(m.text).let { drawText(it, SAND_INK, Offset(m.x * k, m.y * k - it.firstBaseline)) } }
      // The two marks and their words, on one line at the top.
      val edge = s.shoreX?.let { word(SeaSurf.edgeWord()) }
      val breaks = s.breakX?.let { word(SeaSurf.breaksWord()) }
      val (xe, xw) = SeaSurf.headWords(s.shoreX, s.breakX, (edge?.size?.width ?: 0) / k, (breaks?.size?.width ?: 0) / k, w / k)
      val shoreX = s.shoreX
      if (shoreX != null && edge != null) {
        drawLine(pal.text, Offset(shoreX * k, 21 * k), Offset(shoreX * k, (s.y(c.tide) - 6) * k), 1.2f * k)
        haloText(edge to Offset(xe * k, 16 * k - edge.firstBaseline), pal.text, halo)
      }
      val breakX = s.breakX
      if (breakX != null && breaks != null) {
        val floorY = c.breakM?.let { c.floor.z(it) }?.let { s.y(it) } ?: s.h
        dashes(pal.orange, Offset(breakX * k, 21 * k), Offset(breakX * k, floorY * k), 2 * k, 4 * k, 3 * k)
        haloText(breaks to Offset(xw * k, 16 * k - breaks.firstBaseline), pal.orange, halo)
      }
      shoreX?.let {
        val o = Offset(it * k, s.y(c.tide) * k)
        drawCircle(Color.White, 4.5f * k, o)
        drawCircle(Color(0xFF112233), 4.5f * k, o, style = Stroke(1.5f * k))
      }
      touched?.let { b ->
        val cx = (b.x0 + b.x1) / 2
        val d = s.distance(cx)
        val cy = (c.floor.z(d)?.let { s.y(it) } ?: (b.top + 12)).coerceAtMost(s.h - 12)
        val t = word(SeaSurf.notMeasured())
        val bw = t.size.width / k + 18
        val left = (cx - bw / 2).coerceIn(4f, max(4f, w / k - 4 - bw))
        val top = cy - 36
        drawCircle(pal.text, 9 * k, Offset(cx * k, cy * k), style = Stroke(2 * k))
        drawRoundRect(Color.White, Offset(left * k, top * k), Size(bw * k, 19 * k), CornerRadius(9.5f * k))
        drawText(t, Color(0xFF10202E), Offset((left + 9) * k, top * k + (19 * k - t.size.height) / 2))
      }
    }
    s.axis.forEach { m -> word(m.text, 11f, FontWeight.Medium).let { drawText(it, pal.t2, at(it, m.x, m.y)) } }
  }
}

/**
 * Writes a laid-out text in [ink] over a halo of [halo] (the card's `paint-order="stroke"`), so that it reads over the drawing.
 * The fill is asked for by name: a layout drawn once as a stroke keeps the stroke in its paint otherwise, and the text came out
 * as a smear of thick strokes (seen on the emulator).
 */
private fun DrawScope.haloText(text: Pair<TextLayoutResult, Offset>, ink: Color, halo: Color) {
  val (layout, at) = text
  drawText(layout, halo, at, drawStyle = Stroke(3 * density, join = StrokeJoin.Round))
  drawText(layout, TempScale.readableOn(ink, listOf(halo)), at, drawStyle = Fill)
}

/**
 * The 72 hours of the surf (the card's `surfFrieze`): a bar an hour for the height of the swell, in the colour of the note of
 * Vigie (the daylight full, the night pale), the tide as a line, the days, the best hour of the daylight marked.
 */
@Composable
internal fun FriezeView(f: SeaSurf.Frieze, h: Float, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  Canvas(Modifier.fillMaxWidth().height(h.dp).semantics { contentDescription = SeaSurf.friezeTitle() }) {
    val k = density
    val n = f.hours.size
    val bw = size.width / n
    val top = 30 * k
    val bot = size.height - 20 * k
    val hsMax = max(2.5, f.hours.maxOf { it.swellM ?: 0.0 }) * 1.08
    val tides = f.hours.mapNotNull { it.tideM }
    val tMin = min(tides.minOrNull() ?: -1.0, -1.0)
    val tMax = max(tides.maxOrNull() ?: 1.0, 1.0)
    f.dayStarts.forEach { (i, _) -> drawLine(pal.rule, Offset(i * bw, top - 6 * k), Offset(i * bw, bot + 3 * k), k) }
    SeaSurf.friezeDays(f, size.width / k).forEach { (i, name) ->
      val layout = measurer.measure(name, TextStyle(fontSize = 11.dp.toSp(), fontWeight = FontWeight.Bold))
      drawText(layout, tileInk(pal, "t3"), Offset(i * bw + 3 * k, size.height - 5 * k - layout.size.height * 0.8f))
    }
    f.hours.forEachIndexed { i, x ->
      val s = x.swellM ?: return@forEachIndexed
      val bh = ((s / hsMax).coerceIn(0.03, 1.0) * (bot - top)).toFloat()
      drawRoundRect(pal.of(x.tone).copy(alpha = if (x.day) 0.95f else 0.38f), Offset(i * bw + 0.6f * k, bot - bh), Size(max(bw - 1.2f * k, k), bh), CornerRadius(1.5f * k))
    }
    val tide = Path()
    var open = false
    f.hours.forEachIndexed { i, x ->
      val t = x.tideM ?: run { open = false; return@forEachIndexed }
      val px = i * bw + bw / 2
      val py = (bot - (t - tMin) / (tMax - tMin) * (bot - top)).toFloat()
      if (open) tide.lineTo(px, py) else tide.moveTo(px, py)
      open = true
    }
    drawPath(tide, pal.t2.copy(alpha = 0.8f), style = Stroke(1.5f * k))
    val bi = f.best
    if (bi != null && f.bestWords != null) {
      val bx = bi * bw + bw / 2
      drawPath(Path().apply { moveTo(bx, top - 4 * k); lineTo(bx - 5 * k, top - 13 * k); lineTo(bx + 5 * k, top - 13 * k); close() }, pal.orange)
      val layout = measurer.measure(f.bestWords, TextStyle(fontSize = 12.dp.toSp(), fontWeight = FontWeight.Bold))
      val cx = bx.coerceIn(layout.size.width / 2f, size.width - layout.size.width / 2f)
      drawText(layout, tileInk(pal, "orange"), Offset(cx - layout.size.width / 2f, top - 16 * k - layout.size.height * 0.8f))
    }
  }
}

// ------------------------------------------------------------------------------------------------------- the Wind page

/** The Wind tab at the hour chosen: [knots] the unit, [onKnots] changes it; [onChoose] chooses an hour of the table. */
@Composable
internal fun WindView(
  p: SeaWind.Page,
  knots: Boolean,
  w: Float,
  pal: BoardPalette,
  credit: String?,
  activities: @Composable () -> Unit,
  onKnots: (Boolean) -> Unit,
  onChoose: (Int) -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    // The unit of the speeds (the card's: knots or km/h); the name of the beach is in the head above.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
      SeaSwitch(listOf("kn" to SeaWind.unit(true), "kmh" to SeaWind.unit(false)), if (knots) "kn" else "kmh", pal, fill = false) { onKnots(it == "kn") }
    }
    // As many columns of 120 dp at least as the width holds (the card's `.mc-summary`).
    if (p.tiles.isNotEmpty()) TileGrid(p.tiles, max(1, ((w + 7) / 127).toInt()), pal) else Text(SeaWind.noWind(), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      p.facingDeg?.let { RoseView(it, p.swellDeg, p.windDeg, if (w >= 600f) 160f else 116f, pal, SeaSurf.faces(it)) }
      KeysView(p.keys, pal, Modifier.weight(1f))
    }
    p.chart?.let { WindChartView(it, w, pal, SeaWind.chartAria(knots)) }
    p.table?.let { HoursTableView(it, pal, onChoose, sky = false) }
    activities()
    credit?.let { Text(it, color = pal.t4, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
  }
}

/** The wind and its gusts over the 24 hours around the hour chosen (the card's chart of `marineWind`), the hour chosen marked. */
@Composable
private fun WindChartView(c: SeaWind.Chart, w: Float, pal: BoardPalette, aria: String) {
  val measurer = rememberTextMeasurer()
  Canvas(Modifier.fillMaxWidth().height(118.dp).semantics { contentDescription = aria }) {
    val k = density
    val W = size.width
    val t0 = c.hours.first()
    val span = max(3600L, c.hours.last() - t0)
    val x = { t: Long -> 12 * k + (W - 24 * k) * (t - t0) / span }
    val y = { v: Double -> ((93 - 80 * v / c.max) * k).toFloat() }
    for ((colour, values) in listOf(pal.wind to c.wind, pal.orange to c.gust)) {
      values.forEachIndexed { i, v ->
        if (v == null) return@forEachIndexed
        val t = c.hours[i]
        val prev = values.getOrNull(i - 1)
        if (prev != null && t - c.hours[i - 1] == 3600L) drawLine(colour, Offset(x(t - 3600), y(prev)), Offset(x(t), y(v)), 2.5f * k)
        drawCircle(colour, (if (i == c.chosen) 5f else 1.8f) * k, Offset(x(t), y(v)))
      }
    }
    val at = x(c.hours[c.chosen.coerceIn(0, c.hours.size - 1)])
    drawLine(pal.t2, Offset(at, 3 * k), Offset(at, 96 * k), k, pathEffect = PathEffect.dashPathEffect(floatArrayOf(3 * k, 3 * k)))
    c.labels.forEach { (i, word) ->
      val layout = measurer.measure(word, TextStyle(fontSize = 11.dp.toSp()))
      val cx = x(c.hours[i]).coerceIn(18 * k, W - 18 * k)
      drawText(layout, pal.t2, Offset(cx - layout.size.width / 2f, 112 * k - layout.size.height * 0.8f))
    }
  }
}

/** The colour of a tone of the page (the same names as the tiles'). */
private fun BoardPalette.of(tone: String?): Color =
  when (tone) {
    "t2" -> t2
    "t3" -> t3
    "green" -> green
    "yellow" -> yellow
    "orange" -> orange
    "red" -> red
    "wind" -> wind
    "rain" -> rain
    "accent" -> accent
    else -> text
  }

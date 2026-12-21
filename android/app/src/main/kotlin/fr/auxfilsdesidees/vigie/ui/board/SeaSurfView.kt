package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

// ------------------------------------------------------------------------------------------------------------- the tabs

/** The tabs of the beach (the card's `.mc-switch`): Plage, Surf, Vent, the width of the page. */
@Composable
internal fun SeaTabsView(tab: String, pal: BoardPalette, onTab: (String) -> Unit) = SeaSwitch(SeaSurf.tabs(), tab, pal, fill = true, onPick = onTab)

/** The track of the card's switches (`--vc-piste`): the ink of the theme at 4 % over the card, as the bar of pages. */
internal fun switchTrack(pal: BoardPalette): Color = TempScale.over(VigieColors.Ink.copy(alpha = 0.04f), pal.grounds.first())

/** The words of the choice made, in the colour of the card (`--vc-sur`) on the text's (the card's `aria-pressed`). */
internal fun pressedInk(pal: BoardPalette): Color = TempScale.readableOn(pal.grounds.first(), listOf(pal.text))

/**
 * The card's switch (`.mc-switch`): a track, the choice made on the colour of the text; [fill] spreads it over the width (the
 * tabs of the beach), else it is as wide as its words (the unit of the wind).
 */
@Composable
internal fun SeaSwitch(items: List<Pair<String, String>>, selected: String, pal: BoardPalette, fill: Boolean, onPick: (String) -> Unit) {
  Row(
    (if (fill) Modifier.fillMaxWidth() else Modifier).background(switchTrack(pal), RoundedCornerShape(12.dp)).padding(3.dp),
    horizontalArrangement = Arrangement.spacedBy(3.dp),
  ) {
    items.forEach { (id, word) ->
      val on = id == selected
      Box(
        (if (fill) Modifier.weight(1f) else Modifier)
          .clip(RoundedCornerShape(9.dp))
          .background(if (on) pal.text else Color.Transparent)
          .clickable(role = Role.Tab) { onPick(id) }
          .semantics { this.selected = on }
          .padding(horizontal = 12.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(word, color = if (on) pressedInk(pal) else pal.t2, fontSize = fs(14f), fontWeight = FontWeight.SemiBold, maxLines = 1)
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
    drawCircle(pal.rule, 46 * k, c, style = Stroke(1.5f * k))
    listOf(0.0, 90.0, 180.0, 270.0).forEachIndexed { i, deg ->
      val a = deg * PI / 180
      val layout = measurer.measure(dirs[i], TextStyle(fontSize = (10 * k).toSp(), fontWeight = FontWeight.Bold))
      drawText(layout, tileInk(pal, "t3"), Offset((60 + 55 * sin(a)).toFloat() * k - layout.size.width / 2f, (60 - 55 * cos(a)).toFloat() * k - layout.size.height / 2f))
    }
    rotate(facing.toFloat(), c) {
      val half = Path().apply { arcTo(androidx.compose.ui.geometry.Rect(14 * k, 14 * k, 106 * k, 106 * k), 180f, 180f, true); close() }
      drawPath(half, pal.rain.copy(alpha = 0.22f))
      drawLine(pal.text, Offset(14 * k, 60 * k), Offset(106 * k, 60 * k), 3 * k, StrokeCap.Round)
    }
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

@Composable
private fun KeysView(keys: List<SeaSurf.Key>, pal: BoardPalette, modifier: Modifier = Modifier) {
  Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
    keys.forEach { k ->
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.size(width = 14.dp, height = 4.dp).clip(RoundedCornerShape(2.dp)).background(if (k.tone == "text") pal.text else if (k.tone == "rain") pal.rain else pal.wind))
        Text(k.text, color = pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Medium)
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
        fontSize = fs(12f),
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
 * The Surf tab at the hour chosen: [onProfile] chooses a profile of the floor, [parts] is what the sea is made of. On a wide
 * page ([wide]) the card's two columns: the round, the chips, the tiles, the sea and the days on the left, the profiles, the
 * section, what the profile says and the 72 hours on the right.
 */
@Composable
internal fun SurfView(p: SeaSurf.Page, credit: String?, w: Float, wide: Boolean, pal: BoardPalette, parts: @Composable () -> Unit, onProfile: (Int) -> Unit) {
  val half = (w - 28) / 2
  val cw = if (wide) half else w
  val round: @Composable () -> Unit = {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
      p.facingDeg?.let { RoseView(it, p.swellDeg, p.windDeg, if (wide) 132f else 118f, pal, SeaSurf.faces(it)) }
      KeysView(p.keys, pal, Modifier.weight(1f))
      if (p.points != null && p.outOf != null && p.outOf > 0) ScoreView(p.points, p.outOf, pal)
    }
  }
  val profiles: @Composable () -> Unit = {
    if (p.profiles.isNotEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SectionHeader(SeaSurf.profilesTitle(), pal) { Text(SeaSurf.surveyed(p.surveyYears), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { p.profiles.forEach { ProfileButton(it, pal, Modifier.weight(1f)) { onProfile(it.index) } } }
      }
    }
  }
  val cut: @Composable () -> Unit = {
    p.cut?.let { c ->
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionHeader(SeaSurf.cutTitle(), pal) { Text(SeaSurf.worked(), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
        CutView(c, cw, if (wide) 250f else 200f, pal)
        p.cutWords?.let { Text(it, color = pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Medium) }
        // The survey's credit, whole, and that it is not for navigation (the API's `not_for_navigation`), under the section.
        p.floorCredit?.let { Text(it, color = pal.t2, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
      }
    }
    if (p.cut == null) p.cutWords?.let { Text(it, color = pal.t2, fontSize = fs(12f), fontWeight = FontWeight.Medium) }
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
              Text(d.name, color = if (d.today) tileInk(pal, "accent") else pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Bold)
              d.swell?.let { Text(it, color = pal.text, fontSize = fs(12.5f), fontWeight = FontWeight.SemiBold) }
              d.wind?.let { Text(it, color = pal.t3, fontSize = fs(12.5f), fontWeight = FontWeight.Medium) }
              d.best?.let { Text(it, color = tileInk(pal, d.bestTone), fontSize = fs(12.5f), fontWeight = FontWeight.SemiBold) }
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
          profiles()
          cut()
          indicators()
          frieze()
        }
      }
    } else {
      round()
      chips()
      tiles()
      profiles()
      cut()
      // What the sea is made of at the hour chosen (the card's `beachParts`), between the section and what the profile says.
      parts()
      indicators()
      frieze()
      days()
    }
    Text(p.note, color = pal.t3, fontSize = fs(12f), fontWeight = FontWeight.Medium)
    credit?.let { Text(it, color = pal.t4, fontSize = fs(12f), fontWeight = FontWeight.Medium) }
  }
}

@Composable
private fun ProfileButton(p: SeaSurf.Profile, pal: BoardPalette, modifier: Modifier, onClick: () -> Unit) {
  // The card's `.mc-profiles button`: a thin border, the profile drawn on the colour of the text.
  val shape = RoundedCornerShape(9.dp)
  Column(
    modifier.clip(shape)
      .then(if (p.on) Modifier.background(pal.text) else Modifier.border(1.dp, pal.rule, shape))
      .clickable(role = Role.Button, onClick = onClick)
      .semantics { selected = p.on }
      .padding(4.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    val ink = if (p.on) pressedInk(pal) else pal.t2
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

/** The sand of the section, a fixed colour in both themes (the card's `SAND`). */
private val SAND_DRY = Color(0xFFE6CF9C)
private val SAND_TOP = Color(0xFFF4E2B4)

/**
 * The beach in section (the card's `beachCut`, surf mode): the sea floor in sand where the survey has a value (a gap left
 * open), the water at the tide of the hour with a swell that grows steeper as the water gets shallow and breaks, the foam, the
 * dashed line where the waves break and its words.
 */
@Composable
internal fun CutView(o: SeaSurf.Cut, w: Float, h: Float, pal: BoardPalette) {
  val measurer = rememberTextMeasurer()
  val halo = pal.grounds.first()
  Canvas(Modifier.fillMaxWidth().height(h.dp).clip(RoundedCornerShape(12.dp)).semantics { contentDescription = SeaSurf.cutTitle() }) {
    val W = size.width
    val H = size.height
    val X = { d: Double -> ((d - o.d0) / (o.d1 - o.d0) * W).toFloat() }
    val Y = { m: Double -> ((o.top - m) / (o.top - o.bottom) * H).toFloat() }
    val step = max(1, Math.round((o.d1 - o.d0) / 160.0).toInt())
    val xb = o.breakM
    val xs = o.shoreM
    // the surface
    val pts = ArrayList<Pair<Double, Double>>()
    var d = o.d0
    while (d <= o.d1) {
      var y = o.tide
      if (xb != null) {
        val z = o.floor.z(d)
        val dep = max(o.tide - (z ?: (o.tide - 6)), 0.3)
        val a = o.hs / 2
        if (d >= xb) {
          val sh = min(1.5, max(o.hs * 1.6 / dep, 1.0).pow(0.25))
          val ph = (d - xb) / 72.0 * 2 * PI
          y += a * sh * (cos(ph) + 0.3 * cos(2 * ph)) * (1 - (d - xb) / 380.0 + 0.35).coerceIn(0.5, 1.0)
        } else if (xs != null) {
          y += o.hs * 0.2 * ((d - xs).toDouble() / max(xb - xs, 1)).coerceIn(0.0, 1.0) * (0.6 + 0.4 * sin(d * 0.4))
        }
      } else {
        y += 0.05 * sin(d * 0.25)
      }
      pts += d.toDouble() to y
      d += step
    }
    drawRect(pal.rain.copy(alpha = 0.07f))
    val water = Path().apply {
      moveTo(0f, H)
      pts.forEach { (x, y) -> lineTo(X(x), Y(y)) }
      lineTo(W, H)
      close()
    }
    drawPath(water, pal.rain.copy(alpha = 0.45f))
    if (xb != null && xs != null) {
      val foam = pts.filter { it.first >= xs && it.first <= xb }
      if (foam.size > 2) {
        val p = Path()
        foam.forEachIndexed { i, (x, y) ->
          val top = Y(y) - H * 0.02f * ((x - xs) / max(xb - xs, 1)).coerceIn(0.0, 1.0).toFloat() - 3 * density
          if (i == 0) p.moveTo(X(x), top) else p.lineTo(X(x), top)
        }
        foam.asReversed().forEach { (x, y) -> p.lineTo(X(x), Y(y)) }
        p.close()
        drawPath(p, Color.White.copy(alpha = 0.7f))
      }
    }
    val line = Path().apply { pts.forEachIndexed { i, (x, y) -> if (i == 0) moveTo(X(x), Y(y)) else lineTo(X(x), Y(y)) } }
    drawPath(line, pal.rain, style = Stroke(2 * density))
    // the sand: a run a value, a gap left open
    val run = ArrayList<Pair<Double, Double>>()
    fun flush() {
      if (run.size > 1) {
        val fill = Path().apply {
          moveTo(X(run.first().first), H)
          run.forEach { (x, z) -> lineTo(X(x), Y(z)) }
          lineTo(X(run.last().first), H)
          close()
        }
        drawPath(fill, SAND_DRY.copy(alpha = 0.92f))
        val top = Path().apply { run.forEachIndexed { i, (x, z) -> if (i == 0) moveTo(X(x), Y(z)) else lineTo(X(x), Y(z)) } }
        drawPath(top, SAND_TOP, style = Stroke(2 * density))
      }
      run.clear()
    }
    d = o.d0
    while (d <= o.d1) {
      val z = o.floor.z(d)
      if (z == null) flush() else run += d.toDouble() to z
      d += step
    }
    flush()
    val fsPx = if (w > 400) 12.5f else 11.5f
    if (xb != null) {
      val bx = X(xb.toDouble())
      val zb = o.floor.z(xb)
      drawLine(pal.orange, Offset(bx, H * 0.1f), Offset(bx, zb?.let { Y(it) } ?: H), 2 * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5 * density, 5 * density)))
      val layout = measurer.measure(SeaSurf.breaksAt(xb), TextStyle(fontSize = (fsPx + 1).dp.toSp(), fontWeight = FontWeight.Bold))
      val end = bx > W * 0.62f
      val tx = if (end) bx - 8 * density - layout.size.width else bx + 8 * density
      haloText(layout, Offset(tx, H * 0.1f + 2 * density), pal.text, halo)
    } else {
      val layout = measurer.measure(SeaSurf.breaksNone(), TextStyle(fontSize = fsPx.dp.toSp(), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center), constraints = androidx.compose.ui.unit.Constraints.fixedWidth((W - 16 * density).toInt().coerceAtLeast(1)))
      haloText(layout, Offset(8 * density, H * 0.06f), pal.text, halo)
    }
    val label = measurer.measure(SeaSurf.cutLabel(SeaSurf.surveyYears(o.floor.survey)), TextStyle(fontSize = (fsPx - 1).dp.toSp(), fontWeight = FontWeight.Bold, letterSpacing = androidx.compose.ui.unit.TextUnit(0.05f, androidx.compose.ui.unit.TextUnitType.Em)))
    haloText(label, Offset(10 * density, H - 9 * density - label.size.height * 0.8f), pal.t2, halo)
  }
}

/**
 * Writes a laid-out text in [ink] over a halo of [halo] (the card's `paint-order="stroke"`), so that it reads over the drawing.
 * The fill is asked for by name: a layout drawn once as a stroke keeps the stroke in its paint otherwise, and the text came out
 * as a smear of thick strokes (seen on the emulator).
 */
private fun DrawScope.haloText(layout: androidx.compose.ui.text.TextLayoutResult, at: Offset, ink: Color, halo: Color) {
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
    credit?.let { Text(it, color = pal.t4, fontSize = fs(12f), fontWeight = FontWeight.Medium) }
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

package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.CloudOdds
import fr.auxfilsdesidees.vigie.data.Eclipse
import fr.auxfilsdesidees.vigie.data.EclipseFrame
import fr.auxfilsdesidees.vigie.data.PlaceRisks
import fr.auxfilsdesidees.vigie.data.PointNow
import fr.auxfilsdesidees.vigie.data.RiverReading
import fr.auxfilsdesidees.vigie.data.SargassumGases
import fr.auxfilsdesidees.vigie.data.Vigilances
import fr.auxfilsdesidees.vigie.data.WaterLevels
import fr.auxfilsdesidees.vigie.ui.PageSentence
import fr.auxfilsdesidees.vigie.ui.PageWords
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.gapDp
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/*
 * The « Lieu » tab in the card of the head (sketch A chosen by the author on 01/12/2026): a chip per view that has something to
 * show (Normal ?, Eau, Risques, then Sargasses in Martinique and Éclipse while one is due), a swipe to the next or the previous
 * one, then the view. The words are [PlaceBoard]'s; the sizes are the card's px in dp, the texts keep their size whatever the
 * phone's font scale (as the other boards).
 */

/** The stroke glyphs of the card this tab draws (a box of 24), beside the ones the family shares ([CARD_GLYPHS]). */
private val PLACE_GLYPHS =
  mapOf(
    "goutte" to """<path d="M12 3 C12 3 5 11 5 15 a7 7 0 0 0 14 0 C19 11 12 3 12 3 Z"/>""",
    "vagues" to """<path d="M3 8 q2.25 -3 4.5 0 t4.5 0 t4.5 0 t4.5 0"/><path d="M3 13 q2.25 -3 4.5 0 t4.5 0 t4.5 0 t4.5 0"/><path d="M3 18 q2.25 -3 4.5 0 t4.5 0 t4.5 0 t4.5 0"/>""",
    // The card's polyline as a path: the family's SVG reader draws no polyline.
    "onde" to """<path d="M2 12 L6 12 L8 6 L11 19 L14 4 L16 15 L18 12 L22 12"/>""",
    "info" to """<circle cx="12" cy="12" r="9"/><line x1="12" y1="11" x2="12" y2="16.5"/><circle cx="12" cy="7.8" r="0.6"/>""",
    "lien" to """<path d="M14 4 h6 v6"/><line x1="20" y1="4" x2="11" y2="13"/><path d="M18 14 v5 a1 1 0 0 1 -1 1 H5 a1 1 0 0 1 -1 -1 V7 a1 1 0 0 1 1 -1 h5"/>""",
    "thermo" to """<path d="M10 14 V5 a2 2 0 0 1 4 0 v9 a4 4 0 1 1 -4 0 Z"/>""",
    "jauge" to """<path d="M4 17 a8 8 0 1 1 16 0"/><line x1="12" y1="17" x2="16" y2="10"/>""",
    "flocon" to """<line x1="12" y1="3" x2="12" y2="21"/><line x1="4.2" y1="7.5" x2="19.8" y2="16.5"/><line x1="4.2" y1="16.5" x2="19.8" y2="7.5"/>""",
    "vent" to """<path d="M3 9 h11 a3 3 0 1 0 -3 -3"/><path d="M3 15 h15 a3 3 0 1 1 -3 3"/>""",
  )

private val placeGlyphs = ConcurrentHashMap<String, SvgNode>()

@Composable
private fun Glyph(name: String, size: Int, colour: Color, width: Float = 2f) {
  Canvas(Modifier.size(size.dp)) {
    val node = PLACE_GLYPHS[name]?.let { raw -> placeGlyphs.computeIfAbsent(name) { SvgReader.read(raw) } }
    if (node != null) drawSvg(node, 24f, this.size.width / 2, this.size.height / 2, this.size.width, emptyMap(), SvgStyle0("none", "currentColor", width, colour))
    else cardGlyph(name, this.size.width / 2, this.size.height / 2, this.size.width, colour, width)
  }
}

/** The colour of a tone of [PlaceBoard]. */
private fun BoardPalette.placeTone(t: String?): Color =
  when (t) {
    "vert" -> green
    "jaune" -> yellow
    "orange" -> orange
    "rouge" -> red
    "rain" -> rain
    "rainHeavy" -> rainHeavy
    "wind" -> wind
    "text" -> text
    "t2" -> t2
    else -> t3
  }

// The sky of a place by its clouds, in the card's colours of the theme (its `cielDegage`, `cielEntre`, `cielCouvert`).
private val SKY_CLEAR get() = Color(if (VigieColors.light) 0xFFE9B949 else 0xFFF2C14E)
private val SKY_BETWEEN get() = Color(if (VigieColors.light) 0xFFA7B6C0 else 0xFF6F8796)
private val SKY_CLOUDY get() = Color(if (VigieColors.light) 0xFF5B6B76 else 0xFF3C4D58)

/** The colour of a level of Madininair (the lowest a paler green). */
private fun BoardPalette.sargColour(level: Int): Color = if (level == 1) green.copy(alpha = 0.55f) else placeTone(PlaceBoard.sargTone(level))

/**
 * The tab: its chips, then the view chosen ([chosen], the first one when it has nothing to show). [status] is said while nothing
 * is read yet (« Chargement… », or that the server does not answer); while [waiting] it stays under a view that needs none of the
 * reads (a drought not known, an eclipse), so that neither hides that Vigie itself is still to answer. [onLink] opens the report of Géorisques.
 */
@Composable
fun PlaceBoardView(
  normals: ClimateNormals?,
  recent: ClimateRecent?,
  water: WaterLevels?,
  risks: PlaceRisks?,
  sargassum: SargassumGases?,
  eclipse: Eclipse?,
  point: PointNow,
  vigilances: Vigilances?,
  now: Long,
  status: String?,
  waiting: Boolean,
  chosen: String?,
  onChoose: (String) -> Unit,
  onLink: (String) -> Unit,
) {
  val pal = BoardPalette.current
  val views = PlaceBoard.views(normals, water, risks, sargassum, eclipse, now, point.season.drought)
  if (views.isEmpty()) {
    if (status != null) Text(status, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(vertical = 8.dp))
    return
  }
  val shown = views.firstOrNull { it.name == chosen } ?: views.first()
  val at = views.indexOf(shown)
  Column(verticalArrangement = Arrangement.spacedBy(gapDp(12))) {
    NearbyChips(views.map { NearbyChip(it.label) }, at) { onChoose(views[it].name) }
    // A swipe left or right shows the next or the previous view, as the card's « glisser ».
    val swipe = Modifier.pointerInput(views, at) {
      var dx = 0f
      detectHorizontalDragGestures(onDragStart = { dx = 0f }, onDragEnd = {
        val step = 56.dp.toPx()
        if (dx < -step && at < views.size - 1) onChoose(views[at + 1].name)
        else if (dx > step && at > 0) onChoose(views[at - 1].name)
      }) { change, amount ->
        dx += amount
        change.consume()
      }
    }
    BoxWithConstraints(swipe.fillMaxWidth()) {
      val w = maxWidth.value
      when (shown) {
        PlaceBoard.View.Normal -> NormalView(PlaceBoard.normal(normals!!, recent, point, now, w), w, pal)
        PlaceBoard.View.Water -> WaterView(PlaceBoard.water(water, vigilances, now, point.utcOffsetS, point.season.drought), w, pal, onLink)
        PlaceBoard.View.Risks -> RisksView(PlaceBoard.risks(risks!!), pal, onLink)
        PlaceBoard.View.Sargassum -> SargassumView(PlaceBoard.sargassum(sargassum!!), w, pal)
        PlaceBoard.View.Eclipse -> EclipseView(PlaceBoard.eclipse(eclipse!!, now, PlaceBoard.eclipseOffset(eclipse, point.utcOffsetS, now)), pal)
      }
    }
    if (status != null && PlaceBoard.stillToRead(waiting, normals, water, risks, sargassum)) Note(status, pal, pal.t2)
  }
}

@Composable
private fun Rule(pal: BoardPalette) {
  Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(pal.rule))
}

/** A block's title, as on every page: its name in grey capitals, a note on the right (« station à 4,3 km »). */
@Composable
private fun Title(name: String, note: String, pal: BoardPalette) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(name.uppercase(NearbyBoard.upperLocale()), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Bold, letterSpacing = 0.06.em, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    if (note.isNotEmpty()) Text(note, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
  }
}

@Composable
private fun Note(text: String, pal: BoardPalette, colour: Color = pal.t3) {
  Text(text, color = colour, fontSize = fs(13f), fontWeight = FontWeight.Medium)
}

@Composable
private fun Credit(text: String, pal: BoardPalette) {
  if (text.isNotEmpty()) Text(text, color = pal.t4, fontSize = fs(11f), fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 6.dp))
}

private fun parts(list: List<PlaceBoard.Part>, pal: BoardPalette, base: Color): AnnotatedString = buildAnnotatedString {
  list.forEach { p ->
    val colour = p.tempC?.let { pal.temperature(it) } ?: p.tone?.let { pal.placeTone(it) } ?: if (p.bold) pal.text else base
    withStyle(SpanStyle(color = colour, fontWeight = if (p.bold) FontWeight.Bold else null)) { append(p.text) }
  }
}

// ---------------------------------------------------------------------------------------------------------------- Normal ?

@Composable
private fun NormalView(n: PlaceBoard.NormalPage, w: Float, pal: BoardPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    if (n.answers.isNotEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        n.answers.forEach { a ->
          val colour = if (a.wind) pal.wind else pal.temperature(a.tempC)
          Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(a.glyph, 26, colour, 2.3f)
            Spacer(Modifier.width(10.dp))
            Text(a.text, color = pal.text, fontSize = fs(24f), fontWeight = FontWeight.Bold)
          }
        }
        n.mostly?.let { Text(it, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Medium) }
      }
      Rule(pal)
    }
    n.thermo?.let { t ->
      Title(t.title, t.note, pal)
      Thermometer(t, w, if (n.measured != null) 230f else 280f, pal)
      Rule(pal)
    }
    n.rain?.let { r ->
      Title(PlaceBoard.rainOfDayTitle(), "", pal)
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(r.today, color = pal.rain, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        Text(r.right, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Bold)
      }
      RecordRuler(r.todayMm, r.recordMm, r.label, w, pal.rain, pal)
    }
    n.measured?.let { m ->
      Rule(pal)
      Title(m.title, m.note, pal)
      Text(
        buildAnnotatedString {
          withStyle(SpanStyle(color = m.tminC?.let { pal.temperature(it) } ?: pal.t3, fontWeight = FontWeight.Bold)) { append(m.tminC?.let { Units.deg(it) } ?: "–") }
          withStyle(SpanStyle(color = pal.text, fontWeight = FontWeight.Bold)) { append(" / ") }
          withStyle(SpanStyle(color = m.tmaxC?.let { pal.temperature(it) } ?: pal.t3, fontWeight = FontWeight.Bold)) { append(m.tmaxC?.let { Units.deg(it) } ?: "–") }
          if (m.said.isNotEmpty()) withStyle(SpanStyle(color = pal.t2, fontWeight = FontWeight.Medium, fontSize = fs(15f))) { append("   ${m.said}") }
        },
        fontSize = fs(18f),
      )
      if (m.notes.isNotEmpty()) Note(m.notes, pal)
    }
    Credit(n.credit, pal)
  }
}

/**
 * The thermometer of the month (the card's `monthThermometer`): a tube from below the cold record to above the heat record, a
 * scale on its left, the normals as a grey band, the day as a bar from its minimum to its maximum, and on its right a name for
 * each mark, pushed apart when two are close (a short line joins a name to its mark); a record's day on a line of its own when
 * the line would be too long.
 */
@Composable
private fun Thermometer(t: PlaceBoard.Thermo, w: Float, h: Float, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  Canvas(Modifier.width(w.dp).height(h.dp)) {
    val k = density
    val fsz = 12f
    val top = 8f
    val bot = h - 8f
    val x = 44f
    fun y(v: Double) = (bot - ((v - t.lo) / (t.hi - t.lo)) * (bot - top)).toFloat()
    var v = ceil(t.lo / t.step) * t.step
    while (v <= t.hi) {
      // 0° in the colour of the freezing point, bold: where the frost starts.
      if (v == 0.0) textAt(m, Units.deg(0.0), x - 14f, y(v) + 4f, 11f, pal.temperature(0.0), FontWeight.Bold, align = 1)
      else textAt(m, Units.deg(v), x - 14f, y(v) + 4f, 11f, pal.t4, FontWeight.Medium, align = 1)
      v += t.step
    }
    drawRoundRect(
      Brush.verticalGradient(*tempRamp(pal, t.lo, t.hi).reversed().map { (f, c) -> 1 - f to c }.toTypedArray(), startY = top * k, endY = bot * k),
      topLeft = Offset((x - 7) * k, top * k),
      size = Size(14 * k, (bot - top) * k),
      cornerRadius = CornerRadius(7 * k),
      alpha = 0.35f,
    )
    if (t.nMax != null && t.nMin != null) {
      drawRoundRect(pal.t3.copy(alpha = 0.55f), Offset((x - 7) * k, y(t.nMax) * k), Size(14 * k, max(2f, y(t.nMin) - y(t.nMax)) * k), CornerRadius(3 * k))
    }
    if (t.dMax != null && t.dMin != null) {
      drawRoundRect(
        Brush.verticalGradient(listOf(pal.temperature(t.dMax), pal.temperature(t.dMin)), startY = y(t.dMax) * k, endY = y(t.dMin) * k),
        Offset((x - 5) * k, y(t.dMax) * k),
        Size(10 * k, max(4f, y(t.dMin) - y(t.dMax)) * k),
        CornerRadius(5 * k),
      )
    } else {
      listOfNotNull(t.dMax, t.dMin).forEach { d ->
        drawCircle(pal.onPill, 8 * k, Offset(x * k, y(d) * k))
        drawCircle(pal.temperature(d), 6 * k, Offset(x * k, y(d) * k))
      }
    }
    // From the top down, each name at least a line below the one above; then up from the bottom, so that none leaves the picture.
    val gap = fsz + 4
    val tx = x + 30
    fun colour(mk: PlaceBoard.Mark) = if (mk.tone == "temp") pal.temperature(mk.tempC) else pal.placeTone(mk.tone)
    fun line(mk: PlaceBoard.Mark): AnnotatedString = buildAnnotatedString {
      // The figure in the colour of its temperature, as written (to a tenth: « 0,4° » is not frost).
      if (mk.value != null) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = pal.temperature(mk.v, 1))) { append(mk.value) }
      append(mk.text)
    }
    fun plain(mk: PlaceBoard.Mark) = (mk.value ?: "") + mk.text
    fun two(mk: PlaceBoard.Mark) = mk.date != null && tx + (plain(mk).length + mk.date.length + 3) * fsz * 0.56f > w
    fun tall(mk: PlaceBoard.Mark) = if (two(mk)) gap - 2 else 0f
    val ys = FloatArray(t.marks.size)
    var below = Float.NEGATIVE_INFINITY
    t.marks.forEachIndexed { i, mk ->
      ys[i] = max(y(mk.v), below + gap)
      below = ys[i] + tall(mk)
    }
    var floor = h - 4 - fsz / 3
    for (i in t.marks.indices.reversed()) {
      val mk = t.marks[i]
      if (ys[i] + tall(mk) > floor) ys[i] = floor - tall(mk)
      floor = ys[i] - gap
    }
    t.marks.forEachIndexed { i, mk ->
      val c = colour(mk)
      val path = Path().apply {
        moveTo((x + 10) * k, y(mk.v) * k)
        lineTo((x + 18) * k, y(mk.v) * k)
        lineTo((tx - 4) * k, ys[i] * k)
      }
      drawPath(path, c, style = Stroke(1.6f * k))
      val text = if (mk.date != null && !two(mk)) line(mk) + AnnotatedString(" · ${mk.date}") else line(mk)
      drawLine(m, text, tx, ys[i], fsz, c)
      if (two(mk)) drawLine(m, AnnotatedString(mk.date!!), tx, ys[i] + gap - 2, fsz - 1, pal.t3)
    }
  }
}

/** Writes [text] from its left edge at [x], its middle on [yMid] (card px). */
private fun DrawScope.drawLine(m: TextMeasurer, text: AnnotatedString, x: Float, yMid: Float, sizePx: Float, colour: Color) {
  val r = m.measure(text, TextStyle(color = colour, fontSize = sizePx.dp.toSp(), fontWeight = FontWeight.Medium), softWrap = false, maxLines = 1)
  drawText(r, topLeft = Offset(x * density, yMid * density - r.size.height / 2f))
}

/** A bar from 0 to a value of the day, the record of the month as a tick, its label under the bar on the right (the card's `recordRuler`). */
@Composable
private fun RecordRuler(value: Double, record: Double, label: String, w: Float, colour: Color, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  Canvas(Modifier.width(w.dp).height(44.dp)) {
    val k = density
    val top = max(record, value) * 1.08
    fun x(v: Double) = (6 + (max(0.0, v) / top) * (w - 12)).toFloat()
    drawRoundRect(pal.rule, Offset(6 * k, 14 * k), Size((w - 12) * k, 8 * k), CornerRadius(4 * k))
    drawRoundRect(colour, Offset(6 * k, 14 * k), Size(max(8f, x(value) - 6) * k, 8 * k), CornerRadius(4 * k))
    drawLine(pal.t2, Offset(x(record) * k, 7 * k), Offset(x(record) * k, 29 * k), strokeWidth = 3 * k, cap = StrokeCap.Round)
    textAt(m, label, w - 2, 42f, 12f, pal.t3, FontWeight.Bold, align = 1)
  }
}

// ---------------------------------------------------------------------------------------------------------------- Eau

@Composable
private fun WaterView(p: PlaceBoard.WaterPage, w: Float, pal: BoardPalette, onLink: (String) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    PageSentence(PageWords.water(p))
    p.river?.let { r ->
      Title(r.name, r.km ?: "", pal)
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        r.height?.let { Text(it, color = pal.text, fontSize = fs(24f), fontWeight = FontWeight.Bold) }
        r.flow?.let {
          Spacer(Modifier.width(10.dp))
          Text(it, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 3.dp))
        }
      }
      r.trend?.let { Text("${it.sign} ${it.text}", color = pal.placeTone(it.tone), fontSize = fs(15f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.fillMaxWidth()) }
      if (r.series.size >= 2) {
        RiverCurve(r.series, w, 64f, pal)
        Axis(PlaceBoard.riverAxis(), pal)
      }
      r.note?.let { Note(it, pal) }
      if (r.others.isNotEmpty()) {
        Column(Modifier.fillMaxWidth().border(1.dp, pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
          r.others.forEach { o ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Text(o.name, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
              o.height?.let { Text(it, color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp)) }
              o.km?.let { Text(it, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium, textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 52.dp)) }
            }
          }
        }
      }
    }
    p.well?.let { g ->
      if (p.river != null) Rule(pal)
      Title(PlaceBoard.groundwaterTitle(), "Hub'Eau", pal)
      Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Text(g.words, color = g.tone?.let { pal.placeTone(it) } ?: pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        g.depth?.let { Text(it, color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Bold) }
      }
      if (g.gauge) {
        SeasonGauge(g.share, w, pal)
        Axis(PlaceBoard.seasonAxis(), pal)
      }
      if (g.note.isNotEmpty()) Note(g.note, pal)
    }
    if (p.droughtUnknown) {
      if (p.river != null || p.well != null) Rule(pal)
      DroughtUnknown(pal, onLink)
    }
    Credit(p.credit, pal)
  }
}

/** VigiEau could not be read: the word, why, and where to check (the card's « Sécheresse : inconnue »). */
@Composable
private fun DroughtUnknown(pal: BoardPalette, onLink: (String) -> Unit) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Glyph("secheresse", 18, pal.t3, 2.2f)
    Spacer(Modifier.width(8.dp))
    Text(PlaceBoard.droughtTitle(), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
    Text(PlaceBoard.droughtUnknownWord(), color = pal.t2, fontSize = fs(15f), fontWeight = FontWeight.Bold)
  }
  Note(PlaceBoard.droughtUnknownWhy(), pal, pal.t2)
  Row(
    Modifier.fillMaxWidth()
      .heightIn(min = 48.dp)
      .clip(RoundedCornerShape(24.dp))
      .border(1.dp, pal.rule, RoundedCornerShape(24.dp))
      .clickable(role = Role.Button) { onLink(PlaceBoard.VIGIEAU_URL) }
      .padding(horizontal = 14.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Glyph("lien", 15, pal.t2, 2.2f)
    Spacer(Modifier.width(8.dp))
    Text(PlaceBoard.droughtLinkLabel(), color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold)
  }
}

@Composable
private fun Axis(words: List<String>, pal: BoardPalette) {
  Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    words.forEach { Text(it, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium) }
  }
}

/** The 48 hours of the main station: its height, the last reading marked (the card's `riverCurve`). */
@Composable
private fun RiverCurve(series: List<RiverReading>, w: Float, h: Float, pal: BoardPalette) {
  Canvas(Modifier.width(w.dp).height(h.dp)) {
    val k = density
    val t0 = series.first().timeUtc
    val t1 = series.last().timeUtc
    var lo = series.minOf { it.heightM }
    val hi0 = series.maxOf { it.heightM }
    val span = max(hi0 - lo, 0.05) // a flat river is drawn flat in the middle, not stretched
    lo -= span * 0.15
    val hi = lo + span * 1.3
    fun x(t: Long) = ((2 + ((t - t0).toDouble() / max(t1 - t0, 1)) * (w - 8)) * k).toFloat()
    fun y(v: Double) = ((4 + (1 - (v - lo) / (hi - lo)) * (h - 8)) * k).toFloat()
    val line = Path()
    series.forEachIndexed { i, p -> if (i == 0) line.moveTo(x(p.timeUtc), y(p.heightM)) else line.lineTo(x(p.timeUtc), y(p.heightM)) }
    val area = Path().apply {
      addPath(line)
      lineTo(x(t1), h * k)
      lineTo(x(t0), h * k)
      close()
    }
    drawPath(area, pal.rain.copy(alpha = 0.22f))
    drawPath(line, pal.rain, style = Stroke(2 * k))
    drawCircle(pal.rain, 3.5f * k, Offset(x(t1), y(series.last().heightM)))
  }
}

/** Where the level of the well stands among the same season of the other years: a bar from very low to very high. */
@Composable
private fun SeasonGauge(share: Double?, w: Float, pal: BoardPalette) {
  Canvas(Modifier.width(w.dp).height(18.dp)) {
    val k = density
    fun x(f: Double) = ((6 + f * (w - 12)) * k).toFloat()
    drawLine(pal.rule, Offset(x(0.0), 9 * k), Offset(x(1.0), 9 * k), 6 * k, StrokeCap.Round)
    drawLine(pal.rain.copy(alpha = 0.55f), Offset(x(0.3), 9 * k), Offset(x(0.7), 9 * k), 6 * k)
    drawLine(pal.t3, Offset(x(0.5), 3 * k), Offset(x(0.5), 15 * k), 1.5f * k)
    if (share != null) {
      drawCircle(pal.onPill, 8 * k, Offset(x(share), 9 * k))
      drawCircle(pal.rain, 6 * k, Offset(x(share), 9 * k))
    }
  }
}

// ---------------------------------------------------------------------------------------------------------------- Risques

@Composable
private fun RisksView(p: PlaceBoard.RisksPage, pal: BoardPalette, onLink: (String) -> Unit) {
  Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
    PageSentence(PageWords.risks(p.natural.size, p.technological.size))
    if (p.natural.isNotEmpty()) {
      Title(PlaceBoard.naturalRisksTitle(), "Géorisques", pal)
      p.natural.forEach { RiskLine(it, pal) }
    }
    if (p.technological.isNotEmpty()) {
      if (p.natural.isNotEmpty()) Rule(pal)
      Title(PlaceBoard.techRisksTitle(), "", pal)
      p.technological.forEach { RiskLine(it, pal) }
    }
    p.reportUrl?.let { url ->
      Row(
        Modifier.padding(top = 4.dp).clip(RoundedCornerShape(8.dp)).clickable(role = Role.Button) { onLink(url) }.padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Glyph("lien", 15, pal.accent, 2.2f)
        Spacer(Modifier.width(6.dp))
        Text(PlaceBoard.fullReportLabel(), color = pal.accent, fontSize = fs(15f), fontWeight = FontWeight.Bold)
      }
    }
    Credit(p.credit, pal)
  }
}

@Composable
private fun RiskLine(r: PlaceBoard.RiskRow, pal: BoardPalette) {
  Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Glyph(r.glyph, 16, pal.t3, 2.1f)
    Spacer(Modifier.width(8.dp))
    Text(r.name, color = pal.text, fontSize = fs(15f), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
    Text(r.text, color = r.tone?.let { pal.placeTone(it) } ?: pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.padding(start = 8.dp).weight(0.9f))
  }
}

// ---------------------------------------------------------------------------------------------------------------- Sargasses

@Composable
private fun SargassumView(p: PlaceBoard.SargPage, w: Float, pal: BoardPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Title(PlaceBoard.sargTitle(), p.day ?: "", pal)
    Text(PlaceBoard.sargSubtitle(), color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium)
    p.communes.forEach { c ->
      Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Text(c.name, color = pal.text, fontSize = fs(13f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(98.dp))
          Text(c.km ?: "", color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium, modifier = Modifier.width(44.dp))
          Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            c.levels.forEach { l -> Box(Modifier.size(10.dp).clip(RoundedCornerShape(5.dp)).background(l?.let { pal.sargColour(it) } ?: pal.hollow)) }
          }
          val strong = c.top != null && c.top >= PlaceBoard.SARG_FROM
          Text(c.value ?: "", color = if (strong) pal.placeTone(PlaceBoard.sargTone(c.top)) else pal.t3, fontSize = fs(13f), fontWeight = if (strong) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        }
        c.hot?.let { Text(it, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
      }
    }
    SargScale(p.nearTop.coerceAtLeast(1), min(w, 300f), pal)
    Note(PlaceBoard.sargNote(), pal)
    Credit(p.credit, pal)
  }
}

/** Madininair's scale of five, the level near the place full. */
@Composable
private fun SargScale(level: Int, w: Float, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  Canvas(Modifier.padding(top = 6.dp).width(w.dp).height(26.dp)) {
    val k = density
    val gap = 4f
    val cw = (w - gap * 4) / 5
    for (i in 1..5) drawRoundRect(pal.sargColour(i), Offset((i - 1) * (cw + gap) * k, 1 * k), Size(cw * k, 10 * k), CornerRadius(5 * k), alpha = if (i == level) 1f else 0.22f)
    val words = PlaceBoard.SARG_WORDS
    textAt(m, words[1], 0f, 24f, 11f, pal.t3, FontWeight.Bold, align = -1)
    textAt(m, words[3], w / 2, 24f, 11f, pal.t3, FontWeight.Bold, align = 0)
    textAt(m, words[5], w, 24f, 11f, pal.t3, FontWeight.Bold, align = 1)
  }
}

// ---------------------------------------------------------------------------------------------------------------- Éclipse

@Composable
private fun EclipseView(p: PlaceBoard.EclipsePage, pal: BoardPalette) {
  Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
      p.frame?.let {
        SunDisc(it, 96, pal)
        Spacer(Modifier.width(14.dp))
      }
      Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(p.day, color = pal.text, fontSize = fs(18f), fontWeight = FontWeight.Bold)
        Text(parts(p.here, pal, pal.t2), fontSize = fs(15f), fontWeight = FontWeight.Medium)
        p.wider?.let { Text(it, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
      }
    }
    Rule(pal)
    Row(Modifier.fillMaxWidth()) {
      p.cols.forEach { c ->
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
          Text(c.label, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium)
          Text(c.time, color = pal.text, fontSize = fs(if (c.main) 18f else 15f), fontWeight = FontWeight.Bold, maxLines = 1)
          Text(c.below, color = pal.t3, fontSize = fs(13f), fontWeight = FontWeight.Medium)
        }
      }
    }
    p.edges.forEach { Text(it, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium) }
    if (p.clouds.isNotEmpty()) {
      Rule(pal)
      Title(PlaceBoard.cloudsAtMaxTitle(), "", pal)
      p.clouds.forEach { r ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(r.left, color = pal.t2, fontSize = fs(13f), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(r.right, color = if (r.rightPlain) pal.t3 else pal.text, fontSize = fs(13f), fontWeight = if (r.rightPlain) FontWeight.Medium else FontWeight.Bold, maxLines = 1)
          }
          if (r.odds != null) CloudBar(r.odds)
          else if (r.dashed) Box(Modifier.fillMaxWidth().height(12.dp).drawBehind {
            drawRoundRect(pal.t4, style = Stroke(1 * density, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4 * density, 3 * density))), cornerRadius = CornerRadius(6 * density))
          })
        }
      }
      if (p.legend) {
        val labels = PlaceBoard.eclipseLegend()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
          listOf(SKY_CLEAR to labels[0], SKY_BETWEEN to labels[1], SKY_CLOUDY to labels[2]).forEach { (c, words) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
              Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(c))
              Spacer(Modifier.width(4.dp))
              Text(words, color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Medium)
            }
          }
        }
      }
      p.note?.let { Note(it, pal) }
    }
    Box(Modifier.fillMaxWidth().border(1.5.dp, pal.yellow.copy(alpha = 0.7f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 8.dp)) {
      Text(PlaceBoard.eclipseWarning(), color = pal.yellow, fontSize = fs(15f), fontWeight = FontWeight.Bold)
    }
    Credit(p.credit, pal)
  }
}

/** A bar of the clouds: clear, in between, cloudy. */
@Composable
private fun CloudBar(o: CloudOdds) {
  val clear = o.clearShare.coerceIn(0.0, 1.0).toFloat()
  val cloudy = o.cloudyShare.coerceIn(0.0, (1 - clear).toDouble()).toFloat()
  Canvas(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(6.dp))) {
    val wpx = size.width
    drawRect(SKY_CLEAR, Offset.Zero, Size(wpx * clear, size.height))
    drawRect(SKY_BETWEEN, Offset(wpx * clear, 0f), Size(wpx * (1 - clear - cloudy), size.height))
    drawRect(SKY_CLOUDY, Offset(wpx * (1 - cloudy), 0f), Size(wpx * cloudy, size.height))
  }
}

/**
 * The Sun at the maximum as the place sees it (the API's frame: the Sun's radius 1, east to the left, north up, turned so that
 * the zenith is up), the Moon in the colour of the card (the card's `eclDisc`).
 */
@Composable
private fun SunDisc(f: EclipseFrame, size: Int, pal: BoardPalette) {
  val desc = PlaceBoard.sunAtMaxDescription()
  Canvas(Modifier.size(size.dp).semantics { contentDescription = desc }) {
    val mid = this.size.width / 2
    val r = mid / 1.12f
    val sun = Path().apply { addOval(androidx.compose.ui.geometry.Rect(Offset(mid, mid), r)) }
    rotate(-(f.zenithAngleDeg ?: 0.0).toFloat(), Offset(mid, mid)) {
      drawPath(sun, pal.iconRoles["vs"] ?: pal.yellow)
      clipPath(sun) { drawCircle(pal.onPill, (f.moonRadius * r).toFloat(), Offset((mid - f.moonEast * r).toFloat(), (mid - f.moonNorth * r).toFloat())) }
    }
  }
}

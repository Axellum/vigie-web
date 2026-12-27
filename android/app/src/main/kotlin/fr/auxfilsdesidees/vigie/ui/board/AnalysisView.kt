package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.ClimateNormals
import fr.auxfilsdesidees.vigie.data.ClimateRecent
import fr.auxfilsdesidees.vigie.data.PointNow
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * The « Analyse » view: one tile by question, its answer in bold, its drawing, a line under it. The drawings are those of the site
 * (`AnalysisPanel.svelte`), in the same box of 316 units, scaled to the width of the tile. The figures of the month are folded
 * under them, as on the site.
 */

private const val W = 316f

/** The view; [figures] draws what the station gives of the month, shown when the reader unfolds it. */
@Composable
internal fun AnalysisView(normals: ClimateNormals?, recent: ClimateRecent?, recentFailed: Boolean, announced: Map<String, Double>, here: Boolean, point: PointNow, now: Long, pal: BoardPalette, figures: (@Composable () -> Unit)?) {
  Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
    AnalysisBoard.twoDays(point, now)?.let { c ->
      val d = AnalysisBoard.days(c)
      Tile(Lang.pick("Aujourd’hui et hier", "Today and yesterday"), d.said, AnalysisBoard.daysNote(), pal) { DaysDrawing(d, pal) }
    }
    val judged = Lang.pick("Et hier, Vigie avait raison ?", "And yesterday, was Vigie right?")
    when (val week = recent?.let { AnalysisBoard.wasRight(it, announced, point, now, here) }) {
      is AnalysisBoard.Week -> Tile(judged, week.said, week.note, pal) { WeekDrawing(week, pal) }
      is AnalysisBoard.NoWeek -> Tile(judged, if (week.yet) Lang.pick("Pas encore de réponse", "No answer yet") else Lang.pick("Pas de réponse ici", "No answer here"), week.why, pal) {}
      null -> if (recentFailed) Tile(judged, null, Lang.pick("Les mesures des derniers jours n’ont pas pu être lues.", "The measures of the last days could not be read."), pal) {}
    }
    normals?.let { AnalysisBoard.season(it, point, now) }?.let { s ->
      Tile(Lang.pick("Pour la saison", "For the season"), s.said, s.note, pal) { SeasonDrawing(s, pal) }
    }
    val rained = Lang.pick("Pluie récente", "Recent rain")
    when (val rain = recent?.let { AnalysisBoard.rain(it, normals, point, now) }) {
      is AnalysisBoard.Rain -> Tile(rained, rain.said, rain.note, pal) { RainDrawing(rain, pal) }
      is AnalysisBoard.NoRain -> Tile(rained, Lang.pick("Pas de réponse ici", "No answer here"), rain.why, pal) {}
      null -> if (recentFailed) Tile(rained, null, Lang.pick("La pluie des derniers jours n’a pas pu être lue.", "The rain of the last days could not be read."), pal) {}
    }
    if (figures != null) {
      var open by rememberSaveable { mutableStateOf(false) }
      val state = if (open) Lang.pick("déplié", "expanded") else Lang.pick("replié", "collapsed")
      Text(
        (if (open) "▾  " else "▸  ") + Lang.pick("Les chiffres du mois", "The figures of the month"),
        color = pal.accent,
        fontSize = fs(15f),
        fontWeight = FontWeight.Medium,
        modifier = Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.semantics { stateDescription = state }.heightIn(min = 48.dp).wrapContentHeight(),
      )
      if (open) figures()
    }
  }
}

@Composable
private fun Tile(title: String, said: String?, note: String?, pal: BoardPalette, drawing: @Composable () -> Unit) {
  Column(
    Modifier.fillMaxWidth().border(1.dp, pal.rule, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(6.dp),
  ) {
    Text(title.uppercase(NearbyBoard.upperLocale()), color = pal.t3, fontSize = fs(11f), fontWeight = FontWeight.Bold, letterSpacing = 0.06.em)
    if (said != null) Text(said, color = pal.text, fontSize = fs(20f), fontWeight = FontWeight.Bold)
    drawing()
    if (note != null) Text(note, color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Medium)
  }
}

/** A drawing [height] units high on the box of [W]: it keeps its shape, and is read as [said]. The units are the dp of [textAt]. */
@Composable
private fun Drawing(height: Float, said: String, draw: DrawScope.() -> Unit) {
  Canvas(Modifier.widthIn(max = 400.dp).fillMaxWidth().aspectRatio(W / height).semantics { contentDescription = said }) {
    scale(size.width / (W * density), pivot = Offset.Zero) { draw() }
  }
}

/** A word on the drawing over a halo of the ground, so that a curve passing behind does not cross it. */
private fun DrawScope.word(m: TextMeasurer, text: String, x: Float, baseline: Float, colour: Color, pal: BoardPalette) {
  val ground = pal.grounds.first()
  for ((dx, dy) in HALO) textAt(m, text, x + dx, baseline + dy, 13f, ground, FontWeight.Bold, align = 0)
  textAt(m, text, x, baseline, 13f, colour, FontWeight.Bold, align = 0)
}

private val HALO = listOf(-1.5f to 0f, 1.5f to 0f, 0f to -1.5f, 0f to 1.5f, -1f to -1f, 1f to -1f, -1f to 1f, 1f to 1f)

@Composable
private fun DaysDrawing(d: AnalysisBoard.Days, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  val known = (d.todayC + d.yesterdayC).filterNotNull()
  val (lo, hi) = known.min() to known.max()
  fun x(h: Int) = 12 + h / 23f * (W - 24)
  fun y(c: Double) = if (hi == lo) 66f else (26 + (hi - c) / (hi - lo) * 80).toFloat()
  val words = Lang.pick("aujourd’hui", "today") to Lang.pick("hier", "yesterday")
  val hours = listOf(0, 6, 12, 18).map { it to Lang.pick("$it h", "%02d:00".format(Locale.ROOT, it)) }
  Drawing(150f, d.drawn) {
    val k = density
    drawRoundRect(pal.rain.copy(alpha = 0.14f), Offset(x(AnalysisBoard.FROM) * k, 4 * k), Size((x(AnalysisBoard.TO) - x(AnalysisBoard.FROM)) * k, 124 * k), CornerRadius(8 * k))
    fun curve(hoursC: List<Double?>, colour: Color, dashed: Boolean) {
      val path = Path()
      var pen = false
      hoursC.forEachIndexed { h, c ->
        if (c == null) pen = false
        else {
          if (pen) path.lineTo(x(h) * k, y(c) * k) else path.moveTo(x(h) * k, y(c) * k)
          pen = true
        }
      }
      drawPath(path, colour, style = Stroke(3 * k, cap = StrokeCap.Round, join = StrokeJoin.Round, pathEffect = if (dashed) PathEffect.dashPathEffect(floatArrayOf(5 * k, 6 * k)) else null))
    }
    curve(d.yesterdayC, pal.t3, true)
    curve(d.todayC, pal.orange, false)
    fun mark(hoursC: List<Double?>, at: Int, above: Boolean, colour: Color, name: String) {
      val c = hoursC[at] ?: return
      drawCircle(colour, 5 * k, Offset(x(at) * k, y(c) * k))
      // Over the warmest hour of the warmer day; under the whole curve around it for the other, where nothing crosses the word.
      val near = hoursC.subList(max(0, at - 3), min(hoursC.size, at + 4)).filterNotNull()
      word(m, name, x(at), if (above) y(c) - 11 else min(124f, y(near.min()) + 20), colour, pal)
    }
    mark(d.yesterdayC, d.yesterdayAt, !d.warmer, pal.t3, words.second)
    mark(d.todayC, d.todayAt, d.warmer, pal.orange, words.first)
    hours.forEach { (h, text) -> textAt(m, text, x(h), 146f, 13f, pal.t3, FontWeight.Medium, align = 0) }
  }
}

@Composable
private fun WeekDrawing(w: AnalysisBoard.Week, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  val known = w.days.filter { it.right != null }.flatMap { listOf(it.announcedC!!, it.measuredC!!) }
  val middle = (known.min() + known.max()) / 2
  // Six degrees high at least: two degrees never look like a gulf.
  val half = max(3.0, known.max() - middle)
  fun y(c: Double) = (33 + (middle - c) / half * 23).toFloat()
  Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
    Drawing(118f, w.drawn) {
      val k = density
      w.days.forEachIndexed { i, d ->
        val x = (i + 0.5f) * W / w.days.size
        if (d.right == null) textAt(m, "?", x, 88f, 13f, pal.t3, FontWeight.Medium, align = 0)
        else {
          val (told, seen) = y(d.announcedC!!) to y(d.measuredC!!)
          drawLine(pal.rule, Offset(x * k, 2 * k), Offset(x * k, 64 * k), 1.5f * k)
          drawLine(pal.t3, Offset(x * k, told * k), Offset(x * k, seen * k), 2.5f * k)
          drawCircle(pal.orange, 5.5f * k, Offset(x * k, seen * k))
          drawCircle(pal.text, (if (abs(told - seen) < 2) 9f else 5.5f) * k, Offset(x * k, told * k), style = Stroke(2.5f * k))
          val ink = if (d.right) pal.accent else pal.t3
          val line = Stroke(1.8f * k, cap = StrokeCap.Round, join = StrokeJoin.Round)
          drawCircle(ink, 9 * k, Offset(x * k, 84 * k), style = line)
          val sign = Path()
          if (d.right) {
            sign.moveTo((x - 4) * k, 84.5f * k)
            sign.lineTo((x - 1.2f) * k, 87.5f * k)
            sign.lineTo((x + 4.2f) * k, 81 * k)
          } else {
            sign.moveTo((x - 3.2f) * k, 80.8f * k)
            sign.lineTo((x + 3.2f) * k, 87.2f * k)
            sign.moveTo((x + 3.2f) * k, 80.8f * k)
            sign.lineTo((x - 3.2f) * k, 87.2f * k)
          }
          drawPath(sign, ink, style = line)
        }
        textAt(m, d.name, x, 112f, 13f, pal.t3, FontWeight.Medium, align = 0)
      }
    }
    Column {
      Legend(Lang.pick("prévu la veille", "forecast the day before"), pal.text, false, pal)
      Legend(Lang.pick("mesuré", "measured"), pal.orange, true, pal)
    }
  }
}

@Composable
private fun Legend(text: String, colour: Color, full: Boolean, pal: BoardPalette) {
  Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Canvas(Modifier.size(12.dp)) { if (full) drawCircle(colour) else drawCircle(colour, size.minDimension / 2 - 1.25.dp.toPx(), style = Stroke(2.5.dp.toPx())) }
    Text(text, color = pal.t2, fontSize = fs(14f), fontWeight = FontWeight.Medium)
  }
}

@Composable
private fun SeasonDrawing(s: AnalysisBoard.Season, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  val ramp = tempRamp(pal, s.coldC, s.hotC).toTypedArray()
  Drawing(84f, s.drawn) {
    val k = density
    fun x(share: Float) = 6 + share * (W - 12)
    drawRoundRect(Brush.horizontalGradient(*ramp, startX = 6 * k, endX = (W - 6) * k), Offset(6 * k, 34 * k), Size((W - 12) * k, 12 * k), CornerRadius(6 * k), alpha = 0.6f)
    drawRoundRect(pal.t3.copy(alpha = 0.55f), Offset(x(s.low) * k, 28 * k), Size(max(6f, x(s.high) - x(s.low)) * k, 24 * k), CornerRadius(8 * k))
    if (s.from != null && s.to != null) {
      drawRoundRect(pal.orange, Offset((x(s.from) - 4) * k, 22 * k), Size((x(s.to) - x(s.from) + 8) * k, 36 * k), CornerRadius(7 * k), style = Stroke(3.5f * k))
      word(m, Lang.pick("aujourd’hui", "today"), ((x(s.from) + x(s.to)) / 2).coerceIn(36f, W - 36), 14f, pal.orange, pal)
    }
    textAt(m, Lang.pick("record froid", "cold record"), 6f, 76f, 13f, pal.t3, FontWeight.Medium)
    // The words keep inside the drawing, and apart from those of the two ends.
    textAt(m, Lang.pick("normale", "normal"), ((x(s.low) + x(s.high)) / 2).coerceIn(118f, W - 128), 76f, 13f, pal.t2, FontWeight.Bold, align = 0)
    textAt(m, Lang.pick("record chaud", "heat record"), W - 6, 76f, 13f, pal.t3, FontWeight.Medium, align = 1)
  }
}

@Composable
private fun RainDrawing(r: AnalysisBoard.Rain, pal: BoardPalette) {
  val m = rememberTextMeasurer()
  val top = AnalysisBoard.rainTop(r.days)
  Drawing(92f, r.drawn) {
    val k = density
    r.days.forEachIndexed { i, d ->
      val left = 4f + i * 23
      if (d.mm == null) textAt(m, "?", left + 8, 66f, 13f, pal.t3, FontWeight.Medium, align = 0)
      else {
        val h = max(2f, (d.mm / top * 64).toFloat())
        drawRoundRect(if (d.mm >= 0.2) pal.rain else pal.hollow, Offset(left * k, (68 - h) * k), Size(16 * k, h * k), CornerRadius(min(4f, h / 2) * k))
      }
      if (i % 3 == 0) textAt(m, "${d.number}", left + 8, 86f, 13f, pal.t3, FontWeight.Medium, align = 0)
    }
    if (r.share != null) {
      val round = CornerRadius(8 * k)
      val glass = Path().apply { addRoundRect(RoundRect(Rect(264 * k, 4 * k, 302 * k, 68 * k), bottomLeft = round, bottomRight = round)) }
      clipPath(glass) {
        drawRect(pal.rain.copy(alpha = 0.14f), Offset(264 * k, 4 * k), Size(38 * k, 64 * k))
        val h = (min(1.0, r.share) * 64).toFloat()
        drawRect(pal.rain, Offset(264 * k, (68 - h) * k), Size(38 * k, h * k))
      }
      val side = Path().apply {
        moveTo(264 * k, 4 * k)
        lineTo(264 * k, 60 * k)
        quadraticTo(264 * k, 68 * k, 272 * k, 68 * k)
        lineTo(294 * k, 68 * k)
        quadraticTo(302 * k, 68 * k, 302 * k, 60 * k)
        lineTo(302 * k, 4 * k)
      }
      drawPath(side, pal.t3, style = Stroke(2.5f * k))
      textAt(m, Lang.pick("un mois", "a month"), 283f, 86f, 13f, pal.t3, FontWeight.Medium, align = 0)
    }
  }
}

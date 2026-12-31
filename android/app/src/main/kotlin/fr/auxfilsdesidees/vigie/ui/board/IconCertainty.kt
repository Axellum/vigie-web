package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import fr.auxfilsdesidees.vigie.Lang
import fr.auxfilsdesidees.vigie.data.Unsure
import fr.auxfilsdesidees.vigie.ui.Words
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/*
 * The icon of a day that is not sure: a small grey disc cut into its corner, a third or two thirds full, as on the site
 * (`iconCertainty.ts`). The icon keeps its colours, and neither the icon nor its cell moves. On trial: off until it is turned on in the
 * settings, and nothing to show while the API gives no `icon_certainty`.
 */
internal object IconCertainty {
  /** The setting, kept by the theme of the app as the style of the icons is; a drawing that reads it is drawn again when it changes. */
  var shown: Boolean by mutableStateOf(false)

  /** The mark in the box of an icon, as shares of its width: its centre, and the radius of the hole it lies in (a gap around it). */
  const val X = 107f / 128
  const val Y = 26f / 128
  const val HOLE = 27f / 128

  /** How wide the mark is, in dp, whatever the size of the icon. */
  const val DP = 9f

  /** Its ring, as a share of its radius. */
  const val RING = 5.5f / 20
}

/** The disc of [step] centred on [at], of the radius [r] (px): a ring, and its full part clockwise from the top. */
private fun DrawScope.certaintyDisc(step: Unsure, at: Offset, r: Float, colour: Color) {
  val ring = r * IconCertainty.RING
  val mid = r - ring / 2
  drawCircle(colour, mid, at, style = Stroke(ring))
  drawArc(colour, -90f, 120f * step.times, useCenter = true, topLeft = Offset(at.x - mid, at.y - mid), size = Size(2 * mid, 2 * mid))
}

/** The icon of a day ([familyIcon]), with the mark in its corner when it is [unsure] and the setting is on. */
internal fun DrawScope.dayIcon(kind: String?, unsure: Unsure?, cx: Float, cy: Float, size: Float, pal: BoardPalette) {
  if (kind == null || unsure == null || !IconCertainty.shown) return familyIcon(kind, cx, cy, size, pal)
  val at = Offset(cx - size / 2 + IconCertainty.X * size, cy - size / 2 + IconCertainty.Y * size)
  drawContext.canvas.saveLayer(Rect(cx - size, cy - size, cx + size, cy + size), Paint())
  familyIcon(kind, cx, cy, size, pal)
  drawCircle(Color.Black, IconCertainty.HOLE * size, at, blendMode = BlendMode.Clear)
  drawContext.canvas.restore()
  certaintyDisc(unsure, at, IconCertainty.DP / 2 * density, pal.t2)
}

@Composable
internal fun DayIcon(kind: String?, unsure: Unsure?, size: Dp, pal: BoardPalette) {
  Canvas(Modifier.size(size)) { dayIcon(kind, unsure, this.size.width / 2, this.size.height / 2, this.size.width, pal) }
}

/** Under the days, what their discs mean; nothing when none of them has one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CertaintyLegend(days: List<Unsure?>, pal: BoardPalette) {
  val steps = Unsure.entries.filter { it in days }
  if (!IconCertainty.shown || steps.isEmpty()) return
  FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(Lang.pick("Pas sûr\u00A0:", "Not sure:"), color = pal.t3, fontSize = fs(12f))
    steps.forEach { s ->
      Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(13.dp)) { certaintyDisc(s, center, size.width / 2, pal.t2) }
        Text(if (s == steps.first()) Lang.pick("juste ${s.times} fois sur 3", "right ${s.times} out of 3 times") else Lang.pick("${s.times} fois sur 3", "${s.times} out of 3 times"), color = pal.t3, fontSize = fs(12f))
      }
    }
  }
}

/** On the page of a day, the sentence of the day opened when its icon is not sure. */
@Composable
internal fun CertaintySentence(unsure: Unsure?) {
  if (unsure == null || !IconCertainty.shown) return
  Text("${Words.iconUnsure(unsure).replaceFirstChar { it.uppercase() }}.", color = VigieColors.Text2, style = MaterialTheme.typography.bodyMedium)
}

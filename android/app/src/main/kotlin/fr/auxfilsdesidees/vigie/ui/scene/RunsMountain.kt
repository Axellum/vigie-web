package fr.auxfilsdesidees.vigie.ui.scene

import android.content.Context
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import fr.auxfilsdesidees.vigie.ui.scene.place.OpenPlace
import fr.auxfilsdesidees.vigie.ui.scene.place.PLACES
import fr.auxfilsdesidees.vigie.ui.scene.place.PlaceStage
import fr.auxfilsdesidees.vigie.ui.scene.place.readPanorama
import java.util.zip.GZIPInputStream
import kotlin.math.roundToInt

/**
 * The whole mountain of a ski area with its runs, seen from higher up than from its village. [name]: that of its files in `assets/scene/runs/`; [area]: the id of
 * the area; [style]: the place whose houses, trees and grass it has, its own where the app draws it from its village too; [twin]: the same
 * area under another id, where OpenStreetMap has it twice.
 */
internal class MountainOfRuns(val name: String, val area: String, villageM: Int, val style: String = name, twin: String? = null) :
  DrawnMountain("runs-$name", "Les pistes", "The runs", listOfNotNull(area, twin), villageM) {
  override val asset: String
    get() = "scene/runs/$name.bin"

  override fun stage(file: ByteArray): Stage = PlaceStage(PLACES.getValue(style), file)
}

/** The ski areas whose runs the app draws. */
internal object RunsMountains {
  val ALL =
    listOf(
      MountainOfRuns("la-clusaz", "ski-la-clusaz-74f9", 1040),
      MountainOfRuns("avoriaz", "ski-avoriaz-b83a", 1800),
      MountainOfRuns("val-thorens", "ski-val-thorens-c7bc", 2300),
      MountainOfRuns("megeve", "ski-megeve-saint-gervais-6333", 1105),
      MountainOfRuns("alpe-d-huez", "ski-alpe-d-huez-grand-domaine-fd9f", 1860),
      MountainOfRuns("la-plagne", "ski-la-plagne-6f35", 1970),
      MountainOfRuns("les-arcs", "ski-les-arcs-peisey-vallandry-5161", 1800),
      MountainOfRuns("les-deux-alpes", "ski-les-deux-alpes-ec45", 1850),
      MountainOfRuns("tignes-val-d-isere", "ski-tignes-val-d-isere-7747", 2100, style = "tignes"),
      MountainOfRuns("les-3-vallees", "ski-les-3-vallees-e0f4", 1750, style = "courchevel"),
      MountainOfRuns("brevent-flegere", "ski-brevent-flegere-chamonix-b29b", 1035, style = "chamonix"),
      MountainOfRuns("grands-montets", "ski-les-grands-montets-2b69", 1250, style = "chamonix"),
      MountainOfRuns("chamrousse", "ski-domaine-skiable-chamrousse-36fa", 1670, style = "la-clusaz", twin = "ski-chamrousse-064e"),
      MountainOfRuns("flaine", "ski-flaine-60bd", 1560, style = "la-clusaz"),
      MountainOfRuns("val-cenis", "ski-val-cenis-e1b8", 1400, style = "la-clusaz"),
      MountainOfRuns("cauterets", "ski-cauterets-e610", 1850, style = "la-clusaz"),
    )

  fun of(areaId: String): MountainOfRuns? = ALL.find { areaId in it.areas }
}

/** How wide a side of the mountain is painted, in the points of its own drawing, [HEIGHT] high: what a phone shows of it and some more on each side. */
internal const val SIDE_WIDTH = 560.0

/** Its edges go into the drawing of the whole over this many points. */
private const val SIDE_FADE = 26f

/** A side of a mountain with runs, open to be painted hour after hour: only its colours change, its land (some 20 MB) is kept. */
internal class MountainSide(context: Context, of: MountainOfRuns, side: String) {
  private val place = OpenPlace(PLACES.getValue(of.style), readPanorama(GZIPInputStream(context.assets.open("scene/runs/${of.name}-$side.bin")).use { it.readBytes() }))

  /** Without a sky: that of the whole mountain is behind it. [ratio]: pixels in a point. Long: never on the thread of the screen. */
  fun paint(ask: SceneAsk, ratio: Double): ImageBitmap {
    val m = place.m
    val moment = momentOf(m.lat, m.lon, ask.t, ask.offsetS, ask.weather)
    val hour = Hour(ask, moment, SkyColours(coloursAt(SKY, moment)), coloursAt(MOUNTAIN, moment), (SIDE_WIDTH * ratio).roundToInt(), (HEIGHT * ratio).roundToInt())
    val picture = place.paint(hour).single().picture
    val canvas = android.graphics.Canvas(picture)
    val w = picture.width.toFloat()
    val h = picture.height.toFloat()
    val fade = SIDE_FADE * ratio.toFloat()
    val paint = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    fun along(x: Float, y: Float, over: Float) {
      val s = fade / over
      paint.shader = LinearGradient(0f, 0f, x, y, intArrayOf(0, -1, -1, 0), floatArrayOf(0f, s, 1 - s, 1f), Shader.TileMode.CLAMP)
      canvas.drawRect(0f, 0f, w, h, paint)
    }
    along(w, 0f, w)
    along(0f, h, h)
    picture.prepareToDraw()
    return picture.asImageBitmap()
  }

  fun close() = place.close()
}

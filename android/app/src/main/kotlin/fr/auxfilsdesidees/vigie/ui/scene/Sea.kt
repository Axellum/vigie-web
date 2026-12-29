package fr.auxfilsdesidees.vigie.ui.scene

import android.graphics.PorterDuff
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/*
 * The sea of a beach, painted again in each frame (the site's `sea.ts`): its colour down to the shore, the path of the sun or the
 * moon on it, the waves that come in and break, and the last of the water on the wet sand. The height and the period of the waves
 * are those of the hour.
 */

internal class SeaHour(
  val light: Light,
  val tones: Tones,
  /** The height of the waves (m), and how far the sea has gone in their coming and going (in waves). */
  val waveM: Double,
  val turn: Double,
  /** The height of the eye (m): what a wave of a metre is worth on the drawing. */
  val eyeM: Double,
)

/** The colour of the near sea. */
private fun deepOf(t: Tones, share: Double) = if (t.own != null) mix(t.seaDeep, t.own, share * t.ownShare) else t.seaDeep

internal fun drawWater(g: Pen, w: Double, h: SeaHour) {
  val t = h.tones
  g.fillStyle(fall(HORIZON, 370.0, Stop(0.0, mix(t.horizon, t.sea, 0.55)), Stop(0.25, t.sea), Stop(1.0, deepOf(t, 0.72))))
  g.fillRect(0.0, HORIZON, w, 190.0)
}

/** The path of light under the sun or the moon, which stands at [x]. [wave]: the motion of the scene. */
internal fun drawShine(g: Pen, w: Double, x: Double, colour: Int, strength: Double, wave: (Int, Double) -> Double) {
  // The light out of the picture leaves its path there too.
  val shine = strength * (1 - smooth(0.0, 160.0, maxOf(0.0, -x, x - w)))
  if (shine <= 0.02) return
  g.save()
  g.composite = PorterDuff.Mode.SCREEN
  for (i in 0 until 120) {
    val y = HORIZON + 2 + chance(i, 1).pow(1.6) * 150
    val down = (y - HORIZON) / 140
    val aside = (8 + down * 60) * (chance(i, 2) + chance(i, 3) - 1)
    g.fillStyle(alpha(colour, shine * clamp(0.5 + 0.6 * wave(2 + i % 3, chance(i, 4))) * (0.8 - 0.45 * down)))
    g.ellipse(x + aside, y, 4 + down * 15 * chance(i, 5), 0.55 + down * 1.3)
  }
  g.restore()
}

/** Lines of waves between the horizon and the shore. */
private const val WAVES = 6

private fun columns(w: Double, step: Int) = DoubleArray(ceil((w + 20) / step).toInt() + 1) { it * step - 10.0 }

/** Three thicknesses of foam, the thinnest the whitest: the share of the thickness, and how much it covers. */
private val FOAM = listOf(1.0 to 0.3, 0.62 to 0.42, 0.26 to 0.78)

/** The waves follow the shore as they come in. The bigger the sea, the farther out it breaks; under half a metre it is smooth. */
internal fun drawSwell(g: Pen, look: Look, h: SeaHour) {
  val t = h.tones
  val height = clamp(h.waveM, 0.1, 6.0)
  // Drawn a little apart from its height: 0.5 m and 1 m must not look the same.
  val tall = if (height < 1) 1.15 * height.pow(1.75) else 1.15 * height.pow(0.92)
  val breaksAt = clamp(1.02 - 0.42 * (ln(height / 0.55 + 0.35) / ln(2.0)) * 0.62, 0.16, 1.02)
  val body = clamp(0.25 + 0.6 * tall)
  val deep = deepOf(t, 0.5)
  val foam = mix(t.horizon, WHITE, 0.65)
  val xs = columns(look.w, 9)
  val foamXs = columns(look.w, 5)
  val crest = DoubleArray(xs.size)
  val under = DoubleArray(xs.size)
  for (i in 0 until WAVES) {
    val way = (i + (h.turn - floor(h.turn))) / WAVES
    val near = lerp(0.045, 1.0, way.pow(1.75))
    val breaking = smooth(breaksAt - 0.06, breaksAt + 0.2, way) * smooth(0.35, 0.8, height)
    fun line(x: Double) = HORIZON + 3 + (look.swell(x) - HORIZON - 3) * near
    fun heightAt(x: Double, y: Double) = (y - HORIZON) / h.eyeM * tall * (0.62 + 0.38 * noise(x / (60 + 170 * near) + i * 9.1 + 3, 21))
    var top = 999.0
    var foot = 0.0
    for (k in xs.indices) {
      val y = line(xs[k])
      val high = heightAt(xs[k], y)
      crest[k] = y - high
      under[k] = y + 1.5 + high * 0.5
      top = min(top, crest[k])
      foot = max(foot, under[k])
    }
    g.globalAlpha = smooth(0.0, 0.12, way) * smooth(1.0, 0.95, way)
    g.beginPath()
    g.softLine(xs, crest)
    for (k in xs.indices.reversed()) g.lineTo(xs[k], under[k])
    g.closePath()
    g.fillStyle(
      fall(
        top,
        foot,
        Stop(0.0, alpha(mix(t.sea, t.light, 0.42 * (1 - h.light.grey * 0.5)), body)),
        Stop(0.3, alpha(mix(t.sea, deep, 0.35), body)),
        Stop(0.85, alpha(deep, 0.7 * body)),
        Stop(1.0, alpha(deep, 0.0)),
      )
    )
    g.fill()
    g.beginPath()
    g.softLine(xs, crest)
    g.strokeStyle(alpha(mix(t.light, WHITE, 0.35), 0.25 + 0.3 * clamp(height)))
    g.lineWidth = 0.4 + near * clamp(height, 0.4, 1.2)
    g.stroke()
    if (breaking > 0) {
      val tops = DoubleArray(foamXs.size)
      val thick = DoubleArray(foamXs.size)
      foamXs.forEachIndexed { k, x ->
        val y = line(x)
        val high = heightAt(x, y)
        tops[k] = y - high - 0.4
        thick[k] = max(0.0, noise(x / (60 + 60 * near) + i * 3, 33) + 0.12 + breaking * 0.55) * (high * 0.95 + 1.5 * near) * breaking
      }
      FOAM.forEachIndexed { k, (share, a) ->
        g.fillStyle(alpha(foam, a))
        g.beginPath()
        for (m in foamXs.indices) g.lineTo(foamXs[m], tops[m])
        for (m in foamXs.indices.reversed()) g.lineTo(foamXs[m], tops[m] + thick[m] * share * (0.86 + 0.24 * noise(foamXs[m] / 7 + k * 9, 12)))
        g.fill()
      }
    }
    g.globalAlpha = 1.0
  }
}

/** How far the sand opens in front of the eye: nothing on the horizon. */
private fun openness(look: Look, x: Double) = clamp((look.shore(x) - HORIZON) / 120)

private const val SAND_STEP = 6

private fun sandColumns(w: Double) = DoubleArray(ceil(w / SAND_STEP).toInt() + 3) { it * SAND_STEP - 8.0 }

/** The sand of the foreground, from the shore to the foot of the drawing; [stones]: the colour of its gravel. */
internal fun drawSand(g: Pen, look: Look, t: Tones, light: Light, stones: Int?) {
  val own = if (stones != null) mix(t.beach, stones, 0.6 * (1 - light.night) * (1 - 0.6 * light.grey)) else t.beach
  g.beginPath()
  g.moveTo(-8.0, 405.0)
  for (x in sandColumns(look.w)) g.lineTo(x, look.shore(x) - (if (look.wet(x)) 9 * openness(look, x) else 0.5))
  g.lineTo(look.w + 10, 405.0)
  g.closePath()
  g.fillStyle(
    fall(
      HORIZON + 1,
      400.0,
      Stop(0.0, alpha(mix(own, t.horizon, 0.4), 0.0)),
      Stop(0.17, mix(own, t.horizon, 0.32)),
      Stop(0.6, own),
      Stop(1.0, mix(own, t.near, 0.16 + 0.26 * (1 - light.day))),
    )
  )
  g.fill()
}

/** The last of the water: it runs up the wet sand and goes back, with a thread of foam. */
internal fun drawBackwash(g: Pen, look: Look, h: SeaHour) {
  val t = h.tones
  val reach = -6 + (4 + 6 * clamp(h.waveM, 0.1, 6.0).pow(0.6)) * (0.5 + 0.5 * sin(TAU * h.turn))
  fun edge(x: Double, by: Double) = look.shore(x) + (by + 3 * noise(x / 34, 8)) * openness(look, x)
  val columns = sandColumns(look.w)
  var i = 0
  while (i < columns.size) {
    val from = i
    while (i < columns.size && look.wet(columns[i])) i++
    val wet = from until i
    i++
    if (wet.count() < 2) continue
    fun trace(by: Double) = wet.forEach { if (it == from) g.moveTo(columns[it], edge(columns[it], by)) else g.lineTo(columns[it], edge(columns[it], by)) }
    g.beginPath()
    trace(-12.0)
    for (k in wet.reversed()) g.lineTo(columns[k], edge(columns[k], reach))
    g.closePath()
    g.fillStyle(alpha(mix(t.horizon, t.middle, 0.35), 0.8))
    g.fill()
    g.beginPath()
    trace(reach)
    g.strokeStyle(alpha(mix(t.horizon, WHITE, 0.7), 0.85))
    g.lineWidth = 1.7
    g.stroke()
  }
}

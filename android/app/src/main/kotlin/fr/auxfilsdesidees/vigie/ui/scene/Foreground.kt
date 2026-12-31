package fr.auxfilsdesidees.vigie.ui.scene

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/*
 * The foreground of a made-up mountain (the site's `foreground.ts`): the woods of the valley in the mist, a meadow, and what frames it.
 * No village and no church: one would look for its name.
 */

/** [white]: the snow comes down to the foot of the area. */
internal fun drawFront(g: Pen, w: Double, v: FrontStyle, h: VillageHour, white: Boolean) {
  val hills = h.hills
  val day = h.light.day
  val night = h.light.night
  val lit = litOfVillage(h.light)
  val rise = { x: Double -> 350 - 9 * noise(x / 130, 3) - 4 * noise(x / 46, 5) }
  val soilLit = if (white) mix(hills.snow2, hills.snow1, 0.35) else hills.meadow1
  val soilShade = if (white) hills.snow3 else hills.meadow2
  val open = v.woods < 1

  // The woods of the valley, in the mist: two curtains, with gaps where meadows come between them.
  for (r in 0..1) {
    val base = { x: Double -> 330 + r * 14 - 16 * noise(x / (150 - r * 50), 8 + r) }
    val next = Seeded(21 + r)
    val colour = mix(mix(hills.forest2, hills.forest1, 0.35), hills.mist, if (r > 0) 0.34 else 0.6)
    var x = -6.0
    while (x < w + 6) {
      val aside = next()
      if (!open || noise(x / 60, 71 + r) >= 0.1) {
        val tall = (7 + 6 * r) * (0.65 + 0.7 * next()) * max(1.0, v.woods * 0.85)
        g.fir(x + aside * 2, base(x) + 6, tall, colour, x)
      }
      x += (2.4 + r) / min(1.0, v.woods + 0.1)
    }
    val top = if (open) mix(soilShade, hills.mist, if (r > 0) 0.3 else 0.5) else colour
    g.fillStyle(fall(320.0, 366.0, Stop(0.0, top), Stop(1.0, mix(colour, hills.mist, 0.72))))
    g.ground(w, 5.0) { base(it) + 3 }
  }

  // The meadow, and its waves of light and shade.
  drawSoil(g, w, soilLit, soilShade, hills.dark, rise)

  val black = mix(hills.dark, hills.forest2, 0.12)
  val small = mix(mix(hills.dark, hills.forest2, 0.45 + 0.2 * day), hills.mist, 0.16)
  val house = v.house?.let { w * it }
  if (!open) {
    val next = Seeded(77)
    List(15) { next() * w to next() }
      .sortedBy { it.second }
      .forEachIndexed { i, (x, near) ->
        if (house == null || abs(x - house) >= 52) g.fir(x, rise(x) + 2 + near * 16, 10 + 12 * chance(i, 78), small, i.toDouble())
      }
  }
  if (house != null) {
    val y = rise(house) + 15
    drawHouse(g, house, y, 34.0, houseLook(h, white, turned = -1), 2, Houses.WOOD)
    if (lit > 0.12) g.glow(house, y - 6, 54.0, h.sky.window, 0.42 * clamp(lit))
    g.fir(house + 45, y + 1, 34.0, small, 3.0)
    g.fir(house + 57, y + 3, 24.0, small, 4.0)
    g.fir(house - 40, y + 2, 26.0, small, 5.0)
  }
  for ((share, tall) in v.firs) {
    g.fir(w * share, 408.0, tall, black, tall)
    if (white) drawFirSnow(g, w * share, tall, h.side, alpha(hills.snow2, 0.5 - 0.25 * night))
  }
  if (v.fence) drawFence(g, { w * (1 - it) }, black, hills, white)
  if (v.tree != null) drawTree(g, w * v.tree, 1, h.side, h.leaves, black, hills.forest1)
}

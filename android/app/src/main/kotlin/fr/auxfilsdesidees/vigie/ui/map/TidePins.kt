package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.PortSide
import fr.auxfilsdesidees.vigie.data.TidePort

/** A port on the screen: its point, in dp, and how wide its label is. */
internal class PinAt(val port: TidePort, val x: Float, val y: Float, val w: Float)

/** Where the label of [port] goes: its [side], null for the point alone, and its [box] around the point, the point included. */
internal data class PinPlace(val port: TidePort, val side: PortSide?, val box: DpBox)

/**
 * Which ports of the map of the tides get a label and on which side of their point (the site's `src/lib/tidePins.ts`): the first
 * ranks first; a label that would cover another, or a point, or leave the map, or go under the search or the bar, is not written,
 * and its port keeps its point, which can still be touched.
 */
internal object TidePins {
  /** The height of a label, how far it is from its point, and the half-size of a point, dp. */
  const val HEIGHT = 40f
  const val GAP = 11f
  private const val POINT = 7f
  private const val ROOM = 3f
  private const val EDGE = 4f
  private val ALONE = DpBox(-POINT, -POINT, POINT, POINT)

  /** Where a label [w] wide goes beside its point, around the point. */
  fun box(side: PortSide, w: Float): DpBox =
    when (side) {
      PortSide.Right -> DpBox(-POINT, -HEIGHT / 2, GAP + w, HEIGHT / 2)
      PortSide.Left -> DpBox(-GAP - w, -HEIGHT / 2, POINT, HEIGHT / 2)
      PortSide.Top -> DpBox(-w / 2, -GAP - HEIGHT, w / 2, POINT)
      PortSide.Bottom -> DpBox(-w / 2, -POINT, w / 2, GAP + HEIGHT)
    }

  /** The places of the [ports] on a map [width] × [height] dp, away from the parts of the screen that cover it ([covers]). */
  fun place(ports: List<PinAt>, width: Float, height: Float, covers: List<DpBox>): List<PinPlace> {
    val inside = ports.filter { it.x > 0 && it.y > 0 && it.x < width && it.y < height }
    val taken = ArrayList<DpBox>()
    return inside.sortedBy { it.port.rank }.map { p ->
      for (side in p.port.sides) {
        val box = box(side, p.w)
        val at = box.moved(p.x, p.y)
        if (at.left < EDGE || at.top < EDGE || at.right > width - EDGE || at.bottom > height - EDGE) continue
        val wide = at.grown(ROOM)
        if (taken.any(wide::meets) || covers.any(at::meets)) continue
        if (inside.any { it !== p && wide.meets(ALONE.moved(it.x, it.y)) }) continue
        taken += at
        return@map PinPlace(p.port, side, box)
      }
      PinPlace(p.port, null, ALONE)
    }
  }
}

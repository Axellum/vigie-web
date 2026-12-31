package fr.auxfilsdesidees.vigie.ui.scene.place

import fr.auxfilsdesidees.vigie.ui.scene.chance
import fr.auxfilsdesidees.vigie.ui.scene.clamp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.roundToInt

/*
 * The woods the file only tells as a cover (the site's `place/forest.ts`): trees stood in them one by one, wherever one would be tall
 * enough to be seen as a tree. Pure.
 */

private const val STEP = 1.3
private const val ROOM = 16.0
private const val MOST = 8000

private fun cellOf(x: Double, y: Double, w: Double, h: Double): Int = floor(x / w).toInt() * 1000 + floor(y / h).toInt()

/** The measured trees of a place and the ones that fill its woods, from the farthest to the nearest. [leaf]: what its woods are made of. */
internal fun forestOf(m: Panorama, leaf: Int): List<Tree> {
  val kinds = HashMap<Int, Int>()
  val taken = HashSet<Int>()
  for (t in m.trees) {
    if (t.kind != NEEDLES && t.kind != LEAVES) continue
    kinds.merge(cellOf(t.x, t.y, ROOM, ROOM), if (t.kind == NEEDLES) 1 else -1, Int::plus)
    if (t.tall > 2.4) taken += cellOf(t.x, t.y, 3.0, 2.0)
  }
  var added = ArrayList<Tree>()
  var row = 0
  var y = 20.0
  while (y < 400) {
    var col = 0
    var x = 0.0
    while (x < m.width) {
      treeAt(m, row * 1009 + col, x, y, leaf, kinds, taken)?.let { added += it }
      x += STEP
      col++
    }
    y += STEP
    row++
  }
  if (added.size > MOST) {
    // The smallest go first, some sooner than others: no line where the trees stop.
    added = added.mapIndexed { i, t -> t to t.tall * (0.75 + 0.5 * chance(i, 35)) }.sortedByDescending { it.second }.take(MOST).mapTo(ArrayList(MOST)) { it.first }
  }
  return (m.trees + added).sortedByDescending { it.metres }
}

private fun treeAt(m: Panorama, n: Int, left: Double, top: Double, leaf: Int, kinds: Map<Int, Int>, taken: Set<Int>): Tree? {
  val x = left + STEP * chance(n, 31)
  val y = top + STEP * chance(n, 32)
  val up = m.eyeY - y
  for (p in m.planes) {
    val i = x / m.ridgeStep - p.i0
    val v = (up - m.lowest) / m.faceStep - p.r0
    if (i < 0 || i >= p.ridge.size - 1 || v < 0 || up > p.ridge[i.toInt()]) continue
    val e = clamp(x / m.faceStep - p.j0, 0.0, p.columns - 1.0).roundToInt() * p.rows + clamp(v, 0.0, p.rows - 1.0).roundToInt()
    if (p[Field.Wood] == null || p.at(Field.Wood, e) < 0.6 * Full.COVER) return null
    val metres = 40 * exp(p.at(Field.D, e) / 25.0)
    val sum = kinds[cellOf(x, y, ROOM, ROOM)] ?: 0
    val kind = if (abs(sum) > 2) (if (sum > 0) NEEDLES else LEAVES) else leaf
    val tall = (if (kind == NEEDLES) 15 else 12) * (0.7 + 0.6 * chance(n, 33)) * 57.3 * m.pxPerDeg / metres
    if (tall < 2.6 || tall > (if (m.sea) 90 else 110) || cellOf(x, y, 3.0, 2.0) in taken || chance(n, 34) > STEP * STEP / (0.4 * tall * 0.3 * tall)) return null
    return Tree(x, y, tall, kind, metres)
  }
  return null
}

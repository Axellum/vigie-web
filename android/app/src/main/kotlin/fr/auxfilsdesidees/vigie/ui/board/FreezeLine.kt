package fr.auxfilsdesidees.vigie.ui.board

// The geometry of the line of 0 °C (`freezeLine`, in HomeStrips.kt): the box of a figure, and the pieces of the line between
// the figures written across it. Here, apart from the drawing, so that the tests on the JVM can read them.

/**
 * The box of a temperature [txt] written [fs] px tall, its middle at [x], the top of its label at [top] (the card's `figureBox`:
 * Roboto, a digit 0.56 of the size, the minus 0.55, the degree 0.38, and 2 px; the line 1.2 of the size).
 */
internal fun figureBox(txt: String, fs: Float, x: Float, top: Float): DayCurve.Box {
  val w = fs * (0.56f * txt.count { it in '0'..'9' } + (if (txt.startsWith('-')) 0.55f else 0f) + 0.38f) + 2
  return DayCurve.Box(x - w / 2, top, w, fs * 1.2f)
}

/** The pieces of the line of 0 °C at [y], from 0 to [x1]: where no box of [holes] crosses it, 2 px off each box ([freezeLine]). */
internal fun freezePieces(y: Float, x1: Float, holes: List<DayCurve.Box>): List<Pair<Float, Float>> {
  val gaps = holes.filter { it.y <= y + 1 && y - 1 <= it.y + it.h }.map { (it.x - 2) to (it.x + it.w + 2) }.sortedBy { it.first }
  val out = ArrayList<Pair<Float, Float>>()
  var x = 0f
  for ((a, b) in gaps) {
    if (a > x) out += x to a
    x = maxOf(x, b)
  }
  if (x < x1) out += x to x1
  return out
}

/** The dashes of the line of 0 °C over its [pieces]: 5 px drawn, 4 px left out, each piece starting afresh (the card's path). */
internal fun freezeDashes(pieces: List<Pair<Float, Float>>): List<Pair<Float, Float>> =
  pieces.flatMap { (a, b) -> generateSequence(a) { it + 9f }.takeWhile { it < b }.map { it to minOf(it + 5f, b) }.toList() }

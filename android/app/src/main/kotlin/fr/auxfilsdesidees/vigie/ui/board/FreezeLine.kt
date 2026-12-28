package fr.auxfilsdesidees.vigie.ui.board

// The line of 0 °C on the curves of temperatures (the card's `freezeLine`, drawn by `drawFreeze` in HomeStrips.kt): whether it
// is drawn, and its dashes between the figures written across it. Here, apart from the drawing, so that the tests on the JVM
// read what is drawn.

/** Whether the curves of a strip go through 0 °C ([vals], their temperatures): one below and one above, not only their scale. */
internal fun crosses0(vals: List<Double>): Boolean = vals.any { it < 0 } && vals.any { it > 0 }

/** The line of 0 °C as it is drawn: at [y] (the card's px), its [dashes] from left to right. */
internal class FreezeLayout(val y: Float, val dashes: List<Pair<Float, Float>>)

/**
 * The line of 0 °C of a strip: at [y], from 0 to [x1], only where the curves go through 0 °C ([vals], [crosses0]), else null.
 * It gives way, 2 px each side, to the figures written across it ([holes], their boxes, [figureBox]): in the colour of 0 °C,
 * its dashes went through « -4° » at 1.6:1 (the card, 2026-12-20).
 */
internal fun freezeLayout(vals: List<Double>, y: Float, x1: Float, holes: List<DayCurve.Box>): FreezeLayout? =
  if (!crosses0(vals)) null else FreezeLayout(y, freezeDashes(freezePieces(y, x1, holes)))

/**
 * The box of a temperature [txt] written [fs] px tall, its middle at [x], the top of its label at [top] (the card's `figureBox`:
 * Roboto, a digit 0.56 of the size, the minus 0.55, the degree 0.38, and 2 px; the line 1.2 of the size).
 */
internal fun figureBox(txt: String, fs: Float, x: Float, top: Float): DayCurve.Box {
  val w = figureWidth(txt, fs)
  return DayCurve.Box(x - w / 2, top, w, fs * 1.2f)
}

/** The width of a temperature [txt] written [fs] px tall, as the card reckons it ([figureBox]). */
internal fun figureWidth(txt: String, fs: Float): Float = fs * (0.56f * txt.count { it in '0'..'9' } + (if (txt.startsWith('−') || txt.startsWith('-')) 0.55f else 0f) + 0.38f) + 2

/**
 * The top of the label of a low of [t] degrees written under its point, at [top] and [h] px tall: across the line of 0 °C, at
 * [zero] (null: not drawn), it goes down just under it, so that the line stays whole (the owner, 2026-12-27; the card's `lowTop`).
 * A low of the frost has its point under the line already; the line still gives way to the figures over their point.
 */
internal fun lowTop(t: Double, top: Float, h: Float, zero: Float?): Float = if (zero != null && t >= 0 && top <= zero + 1 && zero - 1 <= top + h) zero + 2 else top

/** The pieces of the line of 0 °C at [y], from 0 to [x1]: where no box of [holes] crosses it, 2 px off each box. */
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

/**
 * The dashes of a line from [from] to [to]: [on] px drawn, [off] px left out, the last one cut at [to]. Drawn one by one: a dash
 * effect on a line is not drawn before Android 9 with the hardware drawing (a plain line on Android 8, seen on its emulator).
 */
internal fun dashes(from: Float, to: Float, on: Float, off: Float): List<Pair<Float, Float>> {
  val out = ArrayList<Pair<Float, Float>>()
  var a = from
  while (a < to) {
    out += a to minOf(a + on, to)
    a += on + off
  }
  return out
}

/** The dashes of the line of 0 °C over its [pieces]: 5 px drawn, 4 px left out, each piece starting afresh (the card's path). */
internal fun freezeDashes(pieces: List<Pair<Float, Float>>): List<Pair<Float, Float>> {
  val out = ArrayList<Pair<Float, Float>>()
  for ((a, b) in pieces) {
    var x = a
    while (x < b) {
      out += x to minOf(x + 5f, b)
      x += 9f
    }
  }
  return out
}

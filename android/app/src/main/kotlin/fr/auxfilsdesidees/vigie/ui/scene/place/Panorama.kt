package fr.auxfilsdesidees.vigie.ui.scene.place

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/*
 * What the file of a place holds (the site's `place/panorama.ts`): the real place seen from a real point, worked out beforehand from the
 * IGN's relief, cover of the ground, buildings and measured trees (`assets/scene/place/NOTICE.md`). Its planes go from the nearest to the
 * farthest; each cell of a plane knows the light it gets from the left and from the right, the shadows cast on it being in it, how much of
 * the sky it sees, its altitude, its distance and what covers it. Pure.
 *
 * Each file of this package is the port of the file of the same name there, function by function, checked by `PlaceReferenceTest`.
 */

/** What a side of a building is; [ABOVE]: the roof of the [SLOPE] before it, higher up. */
internal const val ABOVE = 0
internal const val WALL = 1
internal const val SLOPE = 2
internal const val FLAT = 3

/**
 * A side of a building ([WALL], a [SLOPE] or a [FLAT] roof); its light from the left and from the right, 0 to 15. [at]: its corners
 * (points), a wall from its foot, from the left to the right. [floors] and [windows]: of a wall near enough to show them. [cast]: how much
 * of it others put in their shadow, place by place along it, with the light from the left (the high half of each byte) then from the right.
 */
internal class Face(val kind: Int, val left: Int, val right: Int, val at: DoubleArray, val floors: Int, val windows: Int, val cast: ByteArray? = null)

/** [fort]: a castle or a rampart, bare stone. [shades]: its shadow on the ground, with the light from the left then from the right; empty from afar. */
internal class House(val church: Boolean, val fort: Boolean, val metres: Int, val faces: List<Face>, val shades: List<DoubleArray>)

/** What a tree is, as the cover of the ground says. */
internal const val NEEDLES = 5
internal const val LEAVES = 6
internal const val BUSH = 7
internal const val PALM = 8

internal class Tree(val x: Double, val y: Double, val tall: Double, val kind: Int, val metres: Double)

/** What the maps have no volume for: a lighthouse, a needle of chalk, an arch, a round bell tower. */
internal class Mark(val kind: String, val x: Double, val foot: Double, val top: Double, val half: Double, val metres: Double)

/**
 * A piece of a [Monument]: a face with its light from each side and how much it looks up (0 to 15), its storeys and windows, or a stroke
 * [width] wide (0 for a face).
 */
internal class Piece(val colour: Int, val width: Double, val left: Int, val right: Int, val up: Int, val floors: Int, val windows: Int, val at: FloatArray)

/** What was modelled by hand over what is measured, [metres] away, its farthest piece first. [dull]: 1 or 2, what its stone is like. */
internal class Monument(val metres: Int, val dull: Int, val pieces: List<Piece>)

/** Someone, a lamp, a table: [what] stands at a point of the drawing where a metre is [size] points. */
internal class Thing(val metres: Int, val what: Int, val x: Double, val y: Double, val size: Double)

/** What goes along a [way] (x, y, the points of a metre there, whether it is in sight) in [seconds], [count] of them at once. */
internal class Mover(val what: String, val seconds: Double, val count: Int, val steps: Double, val way: List<DoubleArray>)

/** What a cell of a plane holds, in the order of the file. */
internal enum class Field(val key: String) {
  Z("z"),
  D("d"),
  A("a"),
  B("b"),
  Sky("sky"),
  Wood("wood"),
  Rock("rock"),
  Ice("ice"),
  Water("water"),
  Steep("steep"),
  Town("town"),
  Sand("sand"),
  Shore("shore"),
}

/** The steps between nothing and everything, by field. */
internal object Full {
  const val LIGHT = 32
  const val SKY = 12
  const val COVER = 8
  const val ICE = 10
  const val WATER = 10
  const val STEEP = 10
}

internal class Plane(val i0: Int, val ridge: FloatArray, val j0: Int, val columns: Int, val r0: Int, val rows: Int, val zStep: Double, private val fields: Array<ByteArray?>) {
  operator fun get(field: Field): ByteArray? = fields[field.ordinal]

  /** 0 where the plane has nothing of [field]. */
  fun at(field: Field, cell: Int): Int = fields[field.ordinal]?.let { it[cell].toInt() and 0xff } ?: 0

  fun close() = fields.fill(null)
}

internal class Panorama(
  val lat: Double,
  val lon: Double,
  val eyeM: Double,
  val azimuth: Double,
  val pxPerDeg: Double,
  /** The height of the horizon in the drawing. */
  val eyeY: Double,
  val width: Double,
  val ridgeStep: Double,
  val faceStep: Double,
  val lowest: Double,
  /** The lifts, support by support: where, its foot and its top. */
  val cables: List<List<DoubleArray>>,
  /** Free places on the sand (x and y ×10, the points of a metre ×100); on a slope, with the way down (points ×10 for 10 m). */
  val spots: List<DoubleArray>,
  val boats: List<DoubleArray>,
  /** Land yachts on the sand. */
  val carts: List<DoubleArray>,
  /** Its rocks and cliffs come down to the eye. */
  val rocks: Boolean,
  val marks: List<Mark>,
  /** The piers, pile by pile: x, the deck, the water, the points of a metre. */
  val piers: List<List<DoubleArray>>,
  val planes: List<Plane>,
  val houses: List<House>,
  val trees: List<Tree>,
  /** The edges of the water, step by step: 6 m up the sand, 14 m and 48 m out at sea, each with its x and its y. */
  val shores: List<FloatArray>,
  val lowM: Double,
  val highM: Double,
  val sea: Boolean,
  /** How high its village stands, where its file says so: it is a part of a larger view, and may show none of it. */
  private val villageOf: Double? = null,
  /** Of a place seen from the air. */
  val monuments: List<Monument> = emptyList(),
  val things: List<Thing> = emptyList(),
  val movers: List<Mover> = emptyList(),
) {
  /** The altitudes of a mountain, every 50 m from its lowest, and where each is seen in the drawing. */
  private val seen: FloatArray by lazy {
    val count = max(2, ceil((highM - lowM) / 50).toInt() + 1)
    val sum = DoubleArray(count)
    val cells = IntArray(count)
    for (p in planes) for (j in 0 until p.columns step 3) for (r in 0 until p.rows step 2) {
      val x = (p.j0 + j) * faceStep
      val up = lowest + (p.r0 + r) * faceStep
      val i = (x / ridgeStep).roundToInt() - p.i0
      if (i !in p.ridge.indices || p.ridge[i] < up) continue
      val k = ((p.at(Field.Z, j * p.rows + r) * p.zStep - lowM) / 50).roundToInt()
      if (k !in 0 until count) continue
      sum[k] += eyeY - up
      cells[k]++
    }
    var last = 400.0
    FloatArray(count) { k ->
      last = min(last, if (cells[k] > 0) sum[k] / cells[k] else last)
      last.toFloat()
    }
  }

  /** The height in the drawing an altitude is seen at: the middle of where its slopes show it, never lower than a lower altitude. */
  fun seenAt(metres: Double): Double {
    val k = min(seen.size - 1.001, max(0.0, (metres - lowM) / 50))
    val i = k.toInt()
    return seen[i] + (seen[i + 1] - seen[i]) * (k - i)
  }

  /** The height in the drawing of the lowest point of the skyline, where the sky goes down the furthest. */
  fun skylineFoot(): Double {
    val crest = FloatArray((width / ridgeStep).toInt() + 1) { Float.NEGATIVE_INFINITY }
    for (p in planes) for (i in p.ridge.indices) if (p.i0 + i in crest.indices) crest[p.i0 + i] = max(crest[p.i0 + i], p.ridge[i])
    return eyeY - (crest.filter { it.isFinite() }.minOrNull() ?: return eyeY)
  }

  /** Nothing more will be painted of it: lets go of its land, some 12 MB, but for what the drawing of a frame reads. */
  fun close() {
    seen
    planes.forEach(Plane::close)
  }

  /** The altitude its houses stand at (m), as the middle one does; that of its lowest ground where there is none. */
  val villageM: Double by lazy {
    if (villageOf != null) return@lazy villageOf
    val found =
      houses.mapNotNull { house ->
        val wall = house.faces.firstOrNull { it.kind == WALL } ?: return@mapNotNull null
        val up = eyeY - wall.at[1]
        planes.firstNotNullOfOrNull { p ->
          val j = (wall.at[0] / faceStep).roundToInt() - p.j0
          val r = ((up - lowest) / faceStep).roundToInt() - p.r0
          val z = if (j in 0 until p.columns && r in 0 until p.rows) p.at(Field.Z, j * p.rows + r) else 0
          if (z > 0) z * p.zStep else null
        }
      }
    if (found.isEmpty()) lowM else found.sorted()[found.size shr 1]
  }
}

/** Signed numbers, most of them small: a byte each up to 63. */
private class Reader(private val bytes: ByteArray, private var p: Int) {
  fun byte(): Int = bytes[p++].toInt() and 0xff

  fun number(): Int {
    var n = 0
    var turn = 0
    do {
      val b = byte()
      n = n or ((b and 127) shl turn)
      turn += 7
    } while (b > 127)
    return if (n and 1 != 0) -((n + 1) shr 1) else n shr 1
  }
}

private fun readHouses(count: Int, forts: Set<Int>, readers: List<Reader>, cast: Reader?): List<House> {
  val (head, faceOf, light, panes, points) = readers
  val shadow = readers[5]
  var metres = 0
  var left = 0
  var foot = 0
  return List(count) { n ->
    val first = head.byte()
    metres += head.number()
    left += points.number()
    foot += points.number()
    var x = left
    var y = foot
    val faces =
      List(first and 127) {
        val of = faceOf.byte()
        val both = light.byte()
        val kind = of and 3
        val floors = if (kind == WALL) panes.byte() else 0
        val at = DoubleArray((of shr 2) * 2)
        for (k in at.indices step 2) {
          x += points.number()
          y += points.number()
          at[k] = x / 10.0
          at[k + 1] = y / 10.0
        }
        val windows = if (floors > 0) panes.byte() else 0
        Face(kind, both shr 4, both and 15, at, floors, windows, cast?.let { c -> c.byte().takeIf { it > 0 }?.let { n -> ByteArray(n) { c.byte().toByte() } } })
      }
    val shades =
      List(2) {
        var sx = left
        var sy = foot
        val out = DoubleArray(head.byte() * 2)
        for (k in out.indices step 2) {
          sx += 5 * shadow.number()
          sy += 5 * shadow.number()
          out[k] = sx / 10.0
          out[k + 1] = sy / 10.0
        }
        out
      }
    House(first > 127, n in forts, metres, faces, shades)
  }
}

private fun readTrees(count: Int, of: Reader, at: Reader): List<Tree> {
  var metres = 0
  var y = 0
  return List(count) {
    val first = of.byte()
    metres += of.number()
    val x = at.number()
    y += at.number()
    val tall = if (first shr 2 > 0) (first shr 2).toDouble() else at.number() / 10.0
    Tree(x / 10.0, y / 10.0, tall, NEEDLES + (first and 3), metres.toDouble())
  }
}

private fun readShores(count: Int, r: Reader): List<FloatArray> =
  List(count) {
    val steps = r.number()
    val out = FloatArray(steps * 6)
    val c = IntArray(6)
    for (n in 0 until steps) {
      for (k in 0 until 6) c[k] += r.number()
      for (k in 0..1) {
        out[n * 6 + k] = c[k] / 10f
        out[n * 6 + 2 + k] = (c[k] + c[2 + k]) / 10f
        out[n * 6 + 4 + k] = (c[k] + c[2 + k] + c[4 + k]) / 10f
      }
    }
    out
  }

private fun readMonuments(count: Int, colours: List<Int>, r: Reader): List<Monument> =
  List(count) {
    val metres = r.number()
    val dull = r.byte()
    var x = 0
    var y = 0
    Monument(
      metres,
      dull,
      List(r.number()) {
        val of = r.number()
        val stroke = of and 1 == 1
        val width = if (stroke) r.number() / 100.0 else 0.0
        val both = if (stroke) 0 else r.byte()
        val stands = if (stroke) 0 else r.byte()
        val windows = if (stroke) 0 else r.byte()
        val at = FloatArray(r.number() * 2)
        for (k in at.indices step 2) {
          x += r.number()
          y += r.number()
          at[k] = x / 10f
          at[k + 1] = y / 10f
        }
        Piece(colours[of shr 1], width, both shr 4, both and 15, stands shr 4, stands and 15, windows, at)
      },
    )
  }

private fun numbers(e: JsonElement): DoubleArray = e.jsonArray.let { all -> DoubleArray(all.size) { all[it].jsonPrimitive.double } }

/** The file of a place, unzipped. Throws when it is not one. */
internal fun readPanorama(file: ByteArray): Panorama {
  val bytes = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)
  var p = 4 + bytes.getInt(0)
  val head = Json.parseToJsonElement(String(file, 4, p - 4, Charsets.UTF_8)).jsonObject
  fun number(key: String) = head.getValue(key).jsonPrimitive.double
  fun list(key: String): List<JsonElement> = (head[key] as? JsonArray).orEmpty()
  fun lines(key: String) = list(key).map { line -> line.jsonArray.map(::numbers) }
  val held = list("fields").map { name -> Field.entries.first { it.key == name.jsonPrimitive.content } }
  val heights = ArrayList<Double>()
  val planes =
    list("planes").map { e ->
      val of = e.jsonArray
      fun whole(i: Int) = of[i].jsonPrimitive.int
      val ridge = FloatArray(whole(1))
      var sum = 0
      for (i in ridge.indices) {
        sum += bytes.getShort(p)
        ridge[i] = sum / 20f
        p += 2
      }
      val columns = whole(3)
      val rows = whole(5)
      val zStep = of[7].jsonPrimitive.double
      val fields = arrayOfNulls<ByteArray>(Field.entries.size)
      val here = of[8].jsonPrimitive.content
      held.forEachIndexed { k, field ->
        if (here[k] != '1') return@forEachIndexed
        // Each cell is written as what it adds to the one before it and to the one under it.
        val out = file.copyOfRange(p, p + columns * rows)
        p += out.size
        for (i in rows until out.size) out[i] = (out[i] + out[i - rows]).toByte()
        for (i in out.indices) if (i % rows != 0) out[i] = (out[i] + out[i - 1]).toByte()
        fields[field.ordinal] = out
      }
      // A cell with nothing in it is written 0.
      fields[Field.Z.ordinal]?.let { z -> for (i in z.indices step 11) if (z[i].toInt() != 0) heights += (z[i].toInt() and 0xff) * zStep }
      Plane(whole(0), ridge, whole(2), columns, whole(4), rows, zStep, fields)
    }
  val readers = list("streams").map { length -> Reader(file, p).also { p += length.jsonPrimitive.int } }
  require(p == file.size) { "panorama: $p read of ${file.size}" }
  heights.sort()
  val above = readers.size > 9
  val (houses, trees, shores) = list("counts").map { it.jsonPrimitive.int }
  return Panorama(
    lat = number("lat"),
    lon = number("lon"),
    eyeM = number("eyeM"),
    azimuth = number("azimuth"),
    pxPerDeg = number("pxPerDeg"),
    eyeY = number("eyeY"),
    width = number("width"),
    ridgeStep = number("ridgeStep"),
    faceStep = number("faceStep"),
    lowest = number("lowest"),
    cables = lines("cables"),
    spots = list("spots").map(::numbers),
    boats = list("boats").map(::numbers),
    carts = list("carts").map(::numbers),
    rocks = head.yes("rocks"),
    marks = list("marks").map { e -> e.jsonArray.let { of -> of.drop(1).map { it.jsonPrimitive.double }.let { (x, foot, top, half, metres) -> Mark(of[0].jsonPrimitive.content, x, foot, top, half, metres) } } },
    piers = lines("piers"),
    planes = planes,
    houses = readHouses(houses, list("forts").map { it.jsonPrimitive.int }.toSet(), readers.subList(0, 6), readers.getOrNull(9)),
    trees = readTrees(trees, readers[6], readers[7]),
    shores = readShores(shores, readers[8]),
      // A place seen from the air says how high it goes; so does a part of a larger view, which has the light and the mist of the whole.
    lowM = head["lowM"]?.jsonPrimitive?.double ?: heights[(heights.size * 0.05).toInt()],
    highM = head["highM"]?.jsonPrimitive?.double ?: heights[(heights.size * 0.995).toInt()],
    sea = Field.Shore in held,
    monuments = if (above) readMonuments(number("monuments").toInt(), list("colours").map { it.jsonPrimitive.content.removePrefix("#").toInt(16) or (0xff shl 24) }, readers[10]) else emptyList(),
    things = list("things").map(::numbers).map { (metres, what, x, y, size) -> Thing(metres.toInt(), what.toInt(), x / 10, y / 10, size / 100) },
    movers =
      list("movers").map { e ->
        val of = e.jsonArray
        Mover(of[0].jsonPrimitive.content, of[1].jsonPrimitive.double, of[2].jsonPrimitive.int, of[3].jsonPrimitive.double, of[4].jsonArray.map { at -> numbers(at).let { doubleArrayOf(it[0] / 10, it[1] / 10, it[2] / 100, it[3]) } })
      },
    villageOf = head["villageM"]?.jsonPrimitive?.double,
  )
}

private fun JsonObject.yes(key: String) = get(key)?.jsonPrimitive?.content == "true"

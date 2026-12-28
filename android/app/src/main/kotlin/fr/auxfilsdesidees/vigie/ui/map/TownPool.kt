package fr.auxfilsdesidees.vigie.ui.map

import fr.auxfilsdesidees.vigie.data.TownKind
import fr.auxfilsdesidees.vigie.data.TownPlace
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan

/**
 * The towns the tiles named since the base map was given, and which of them have a pill, by the rule of the Home Assistant card
 * (`townZooms`): each comes in at one zoom, from the one it is named from, once its pill has room beside those already there. That
 * hangs on the towns alone, never on the view: a map that is dragged takes no town away, and one that comes closer only adds some,
 * since what is apart only gets farther apart. The beaches and the ski areas come after every town and leave it its room.
 *
 * Used on the main thread, but for [rank], which only reads what it is given.
 */
internal class TownPool {
  /**
   * A town, a beach or a ski area. [from]: the zoom it is named from, that of the widest tile that has it; [tile]: the closest
   * tile it was read in, which places it best.
   */
  data class Known(val town: TownInView, val from: Double, val tile: Double, val lifts: Int = -1, val dropM: Double = -1.0)

  /** What is known, and where it stands: [minz] the zoom its pill comes in at; [no] the zooms, from and to, at which a town has the place of a beach or of a ski area. */
  class Ranked(val known: Known) {
    val town get() = known.town
    val x = worldX(town.lon)
    val y = worldY(town.lat)
    /** The width of its pill and of what is kept free around it, dp. */
    var width = 0f
    var minz = Double.POSITIVE_INFINITY
    var no: List<Pair<Double, Double>> = emptyList()

    fun fits(zoom: Double) = zoom >= minz && no.none { (from, to) -> zoom >= from && zoom < to }
  }

  /**
   * The pills of a view, the first to come in first: [drawn] on it and just around it, [seen] on it, be it by an edge, whose weather is
   * asked for. [whole]: with every tile read and every town ranked; before, some of those drawn may leave and others come.
   */
  data class View(val drawn: List<TownInView>, val seen: List<TownInView>, val whole: Boolean)

  private val byName = HashMap<String, List<Known>>()
  private var ranked: List<Ranked> = emptyList()
  private var shown = emptySet<String>()
  private var given: List<TownInView> = emptyList()
  private var lastZoom = 0.0
  private var rankedVersion = 0
  /** The towns that gave their room away in the gesture under way, and the zoom at which they did. */
  private val gone = HashMap<String, Double>()

  /** Counts what changed in what is known: what is ranked is that of a version. */
  var version = 0
    private set

  /** How many are known. */
  val size: Int
    get() = byName.values.sumOf { it.size }

  /** A town read in a tile of zoom [tile] at most; whether that changes the pool. */
  fun add(c: TownPicker.Candidate, tile: Double): Boolean = put(c, min(tile, DEEPEST)).also { if (it) version++ }

  private fun put(c: TownPicker.Candidate, tile: Double): Boolean {
    val from = max(c.from, tile)
    val same = byName[c.raw].orEmpty()
    // The same town in tiles of two zooms: each rounds its place to its own grid.
    val at = same.indexOfFirst { abs(it.town.lat - c.lat) < 0.03 && abs(it.town.lon - c.lon) < 0.04 }
    if (at < 0) {
      val id = String.format(Locale.ROOT, "%s@%.3f,%.3f", c.raw, c.lat, c.lon)
      byName[c.raw] = same + Known(TownInView(id, c.name, c.lat, c.lon, c.order, city = c.city), from, tile)
      return true
    }
    val had = same[at]
    if (from >= had.from && tile <= had.tile) return false
    var now = had
    // Its rank among the towns is that of the widest tile, and its place that of the closest one; its name and its id stay.
    if (from < had.from) now = now.copy(from = from, town = now.town.copy(order = c.order))
    if (tile > had.tile) now = now.copy(tile = tile, town = now.town.copy(lat = c.lat, lon = c.lon))
    byName[c.raw] = same.toMutableList().also { it[at] = now }
    return true
  }

  /** The beaches and the ski areas of [places] that lie in the view or just around it, once the towns there are known; whether that changes the pool. */
  fun add(places: List<TownPlace>, lat: Double, lon: Double, zoom: Double, width: Float, height: Float): Boolean {
    var more = false
    val near = Near(lat, lon, zoom, width, height)
    for (p in places) {
      val (from, order) =
        when (p.kind) {
          TownKind.SkiArea -> TownPicker.SKI_MIN_ZOOM to TownPicker.SKI_ORDER
          TownKind.Beach -> TownPicker.BEACH_MIN_ZOOM to TownPicker.BEACH_ORDER
          TownKind.Town -> continue
        }
      if (zoom < from || p.id in byName || !near.holds(worldX(p.lon), worldY(p.lat), AROUND)) continue
      byName[p.id] = listOf(Known(TownInView(p.id, p.name, p.lat, p.lon, order, p.kind, p.placeId), from, from, p.lifts ?: -1, p.dropM ?: -1.0))
      more = true
    }
    if (more) version++
    return more
  }

  /** What is known, to be ranked; past [KEPT], the towns named at a close zoom and far from the view are forgotten first. */
  fun known(lat: Double, lon: Double, zoom: Double, width: Float, height: Float): List<Known> {
    if (size > KEPT) {
      val near = Near(lat, lon, zoom, width, height)
      val kept = byName.mapValues { (_, l) -> l.filter { it.from < WIDE || near.holds(worldX(it.town.lon), worldY(it.town.lat), 3.0) } }.filterValues { it.isNotEmpty() }
      byName.clear()
      byName.putAll(kept)
    }
    return byName.values.flatten()
  }

  /** The zooms worked out by [rank] from what was known at [version], from now on. */
  fun rankedAs(list: List<Ranked>, version: Int = this.version) {
    ranked = list
    rankedVersion = version
  }

  /**
   * The pills at a view of [width] × [height] dp around its middle. [still]: the gesture is over; [read]: the map is drawn with every
   * tile (it still waits for the towns read last to be ranked: one that a wider tile names too does not go and come back).
   * While the map goes away, a town that would leave again within a zoom and a half does not come in, and one drawn stays until the
   * wider tile that may name it too is read; one that gave its room away does not come back in the same gesture, but for a map that
   * comes closer again. The map lays out again whatever list it is given, which costs it a few images a second: while it moves, the
   * list is the one before until a town leaves, or comes near the screen.
   */
  fun view(lat: Double, lon: Double, zoom: Double, width: Float, height: Float, still: Boolean, read: Boolean): View {
    val whole = read && rankedVersion == version
    val away = !still && zoom < lastZoom - 1e-4
    lastZoom = zoom
    if (still) gone.clear()
    val near = Near(lat, lon, zoom, width, height)
    val drawn = ArrayList<TownInView>()
    val seen = ArrayList<TownInView>()
    var again = still
    for (t in ranked) {
      val id = t.town.id
      val kept = t.town.kept != null
      val place = t.town.kind != TownKind.Town && !kept
      val fits =
        if (id in shown) t.fits(zoom) || t.fits(zoom + STAYS) || (!place && !whole && zoom < t.known.from)
        // A followed place is there from the first zoom, but for another beside it.
        else if (kept) t.fits(zoom + 0.01)
        // A zoom asked is reached to a hair.
        else t.fits(zoom + 0.01) && (!away || t.fits(zoom - 1.5)) && (id !in gone || (!place && zoom > gone.getValue(id) + BACK))
      if (!fits) {
        if (id in shown) {
          gone[id] = zoom
          again = true
        }
        continue
      }
      if (!near.holds(t.x, t.y, AROUND)) continue
      drawn += t.town
      if (!again && id !in shown) again = near.holds(t.x, t.y, SOON, t.width / 2, TownPicker.PILL_BOX_H / 2)
      if (near.holds(t.x, t.y, 0.0, t.width / 2, TownPicker.PILL_BOX_H / 2)) seen += t.town
    }
    if (again) {
      given = drawn
      shown = drawn.mapTo(HashSet()) { it.id }
    }
    return View(given, seen, whole)
  }

  /** A view: whether a point of the world lies in it, or around it by a share of its size, and [dx] and [dy] dp. */
  private class Near(lat: Double, lon: Double, zoom: Double, private val width: Float, private val height: Float) {
    private val cx = worldX(lon)
    private val cy = worldY(lat)
    private val scale = 2.0.pow(zoom)

    fun holds(x: Double, y: Double, around: Double, dx: Float = 0f, dy: Float = 0f) =
      abs(x - cx) * scale <= width * (0.5 + around) + dx && abs(y - cy) * scale <= height * (0.5 + around) + dy
  }

  companion object {
    /** Past it, those far from the view are forgotten; those of a country's view stay. */
    private const val KEPT = 4000
    private const val WIDE = 6.0
    /** The closest tiles of the base maps that name towns: a map closer still draws them larger. */
    private const val DEEPEST = 14.0
    /** Of the view: the towns this far around it are drawn before they come in. */
    private const val AROUND = 0.25
    /** Of the view: while the map moves, a town that comes this near makes the list be given again. */
    private const val SOON = 0.1
    /** Of a zoom: a town comes in this much after its pill has room, and goes when it has none left: a finger that hesitates does not make it blink. */
    const val STAYS = 0.12
    /** Of a zoom: a ski area comes in for that much at least before a town takes its room back. */
    private const val PLACE_STAYS = 0.5
    /** Of a zoom: how much closer the map comes before a town that left in the same gesture is drawn again. */
    private const val BACK = 0.3

    /** dp past which two pills never touch, at the zoom of a grid; the steps of a zoom; the zoom past which none comes in. */
    private const val REACH = 220.0
    private const val STEP = 50
    private const val TILL = 16

    /** The room of the pill of a town and its name around its point ([TownPillArt.townRoom]). */
    private fun townRoom(width: Float) = PillRoom(width, TownPicker.PILL_BOX_H - TownPicker.POINT_FROM_BOTTOM - EDGE, TownPicker.POINT_FROM_BOTTOM + EDGE)

    private const val EDGE = 3f
    private val LN2 = ln(2.0)

    /** Where a place is on the world of zoom 0, dp (MapLibre's tiles are of 512 dp). */
    fun worldX(lon: Double) = (lon + 180) / 360 * 512

    fun worldY(lat: Double) = (1 - asinh(tan(Math.toRadians(lat))) / PI) / 2 * 512

    /** By order, then the ski areas with the most lifts, then the biggest drop, then by name (the site's `byImportance`). */
    private val IMPORTANCE =
      compareBy<Ranked> { it.town.order }.thenByDescending { it.known.lifts }.thenByDescending { it.known.dropM }.thenBy { it.town.name }

    /**
     * The zoom each of [list] comes in at, as if the map came closer from the whole world: from the one it is named from, once its
     * pill ([widthOf], dp) has room beside those already there, the most important first. In the order they come in, the places last.
     * The pills of the beaches of the [sea] ([SpotLayout]) come before the towns, but for the cities and the followed places: neither a
     * town nor a beach of the weather comes in before one of them takes its room.
     */
    fun rank(list: List<Known>, sea: List<SpotPill> = emptyList(), widthOf: (TownInView) -> Float): List<Ranked> {
      val all = list.map { k -> Ranked(k).apply { width = widthOf(k.town) + TownPicker.PILL_EDGE } }.sortedWith(IMPORTANCE)
      val nth = all.withIndex().associateTo(java.util.IdentityHashMap()) { (i, t) -> t to i }
      val grids = arrayOfNulls<HashMap<Long, ArrayList<Ranked>>>(TILL + 1)
      fun cell(v: Double, zoom: Int) = floor(v * 2.0.pow(zoom) / REACH).toLong()
      fun key(x: Long, y: Long) = x * 4_194_304L + y

      /** The pills drawn at the whole zoom [zoom] close enough to [t] to touch its own. */
      fun near(t: Ranked, zoom: Int): List<Ranked> {
        val grid = grids[zoom] ?: return emptyList()
        val gx = cell(t.x, zoom)
        val gy = cell(t.y, zoom)
        val found = ArrayList<Ranked>()
        for (x in gx - 1..gx + 1) for (y in gy - 1..gy + 1) grid[key(x, y)]?.let(found::addAll)
        return found
      }

      /** The zoom from which the pills of two towns no longer touch, and [STAYS] more. */
      fun apart(t: Ranked, k: Ranked): Double =
        min(ln((k.width + t.width) / 2 / abs(k.x - t.x)), ln(TownPicker.PILL_BOX_H / abs(k.y - t.y))) / LN2 + STAYS

      fun enter(t: Ranked, zoom: Double) {
        t.minz = zoom
        for (z in floor(zoom).toInt()..TILL) (grids[z] ?: HashMap<Long, ArrayList<Ranked>>().also { grids[z] = it }).getOrPut(key(cell(t.x, z), cell(t.y, z))) { ArrayList(2) } += t
      }

      val steps = Array(TILL * STEP + 1) { ArrayList<Ranked>(0) }
      fun wait(t: Ranked, step: Int) {
        if (step < steps.size) steps[step] += t
      }
      val (towns, places) = all.partition { it.town.kind == TownKind.Town || it.town.kept != null }
      for (t in towns) wait(t, ceil(t.known.from * STEP).toInt())
      for (i in steps.indices) {
        val zoom = i.toDouble() / STEP
        for (t in steps[i].sortedBy { nth.getValue(it) }) {
          val first = t.town.city || t.town.kept != null
          val beside = if (first || sea.isEmpty()) zoom else SpotLayout.freeFrom(sea, t.town, townRoom(t.width), zoom)
          val until = max(near(t, floor(zoom).toInt()).maxOfOrNull { apart(t, it) } ?: zoom, beside)
          // Two followed places side by side: the second is there at the closest zoom at the latest, over the first if it must.
          val last = if (t.town.kept != null) steps.lastIndex else steps.size
          if (until > zoom && i < last) wait(t, if (until < TILL) max(i + 1, ceil(until * STEP).toInt()) else last) else enter(t, zoom)
        }
      }
      for (p in places) {
        val no = ArrayList<Pair<Double, Double>>()
        for (z in floor(p.known.from).toInt()..TILL) {
          for (k in near(p, z)) {
            var from = max(p.known.from, k.minz)
            if (floor(from).toInt() != z) continue
            val to = apart(p, k)
            // A place takes no room from another while a town has its own.
            for ((gone, back) in k.no) {
              if (gone >= to) break
              if (gone > from) no += from to gone
              from = max(from, back)
            }
            if (to > from) no += from to to
          }
        }
        // A beach comes in to stay: it has one look and one place, whatever the zoom, and the map only adds others as it comes closer.
        if (p.town.kind == TownKind.Beach) {
          val zoom = max(no.maxOfOrNull { it.second } ?: 0.0, SpotLayout.freeFrom(sea, p.town, townRoom(p.width), p.known.from))
          if (zoom <= TILL) enter(p, zoom)
          continue
        }
        // The zooms at which a ski area has its room; one that would leave again at once does not come in.
        val room = ArrayList<Pair<Double, Double>>()
        var zoom = p.known.from
        for ((from, to) in no.sortedBy { it.first }) {
          if (from - zoom >= PLACE_STAYS) room += zoom to from
          zoom = max(zoom, to)
        }
        if (zoom <= TILL) room += zoom to Double.POSITIVE_INFINITY
        p.no = room.mapIndexed { i, (_, to) -> to to (room.getOrNull(i + 1)?.first ?: Double.POSITIVE_INFINITY) }.filter { (from, _) -> from.isFinite() }
        room.firstOrNull()?.let { enter(p, it.first) }
      }
      return towns.sortedWith(compareBy<Ranked> { it.minz }.thenBy { nth.getValue(it) }) + places
    }
  }
}

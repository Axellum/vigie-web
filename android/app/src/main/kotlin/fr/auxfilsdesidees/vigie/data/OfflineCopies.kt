package fr.auxfilsdesidees.vigie.data

import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** Where the copies are kept, one text per name: a folder of the app on the phone, a map in the tests. */
interface Shelf {
  fun read(name: String): String?

  fun write(name: String, text: String)

  fun delete(name: String)

  fun names(): List<String>
}

/**
 * The texts of the last good read of a place, as the API served them: the point, the activities overview cut down to the
 * place's spots, the favourite spot's hours and the official warnings (the last three null when they were not read). The [point] is null
 * where no weather was ever read, only the warnings: there is no page to show from it, but they are known when the weather comes.
 * [fetchedAtUtc] is when the point was read; [vigilancesFetchedAtUtc] when the warnings were, null when it was with it;
 * [vigilancesKept]: the point was read without them since, they are those of a read before.
 */
data class RawRead(
  val point: String?,
  val overview: String?,
  val favourite: String?,
  val vigilances: String?,
  val fetchedAtUtc: Long? = null,
  val avalanches: String? = null,
  val vigilancesFetchedAtUtc: Long? = null,
  val vigilancesKept: Boolean = false,
)

/**
 * The last good read of every followed place, kept on the phone so that the place shows at once, and without network,
 * with the time of that read. Nothing leaves the phone; a place no longer followed loses its copy. An unreadable copy
 * reads as no copy: the place then waits for the network as before. [announced]: what each read says of the next day.
 */
class OfflineCopies(private val shelf: Shelf, private val announced: Announced? = null) {
  /**
   * Writes what [change] makes of the copy of [place] (null: there is none), with no other write in between: a widget and the app may read
   * a place at the same moment, and the weather one has just written would go back to the one before.
   */
  fun update(place: Place, change: (RawRead?) -> RawRead) = synchronized(WRITES) { save(place, change(read(place))) }

  /**
   * A read takes the place of the copy, but for warnings the server told after those of [read]: a widget may have read a red one while the
   * app was still waiting for the spots of its own read.
   */
  fun save(place: Place, read: RawRead) = synchronized(WRITES) {
    val raw = read(place)?.let { read.withLatestWarnings(it) } ?: read
    val text =
      buildJsonObject {
          put("version", VERSION)
          put("point", raw.point)
          put("overview", raw.overview)
          put("favourite", raw.favourite)
          put("vigilances", raw.vigilances)
          raw.fetchedAtUtc?.let { put("fetched_at", it) }
          raw.avalanches?.let { put("avalanches", it) }
          // An app from before these keys reads the copy without them: the weather there has its own time all the same.
          raw.vigilancesFetchedAtUtc?.let { put("vigilances_fetched_at", it) }
          if (raw.vigilancesKept) put("vigilances_kept", true)
        }
        .toString()
    shelf.write(nameOf(place), text)
  }

  fun read(place: Place): RawRead? =
    try {
      val root = shelf.read(nameOf(place))?.let { Json.parseToJsonElement(it) as? JsonObject }
      if (root == null || (root["version"] as? JsonPrimitive)?.contentOrNull != VERSION.toString()) null
      else
        RawRead(
          point = root.text("point"),
          overview = root.text("overview"),
          favourite = root.text("favourite"),
          vigilances = root.text("vigilances"),
          fetchedAtUtc = (root["fetched_at"] as? JsonPrimitive)?.longOrNull,
          avalanches = root.text("avalanches"),
          vigilancesFetchedAtUtc = (root["vigilances_fetched_at"] as? JsonPrimitive)?.longOrNull,
          vigilancesKept = root.text("vigilances_kept") == "true",
        )
    } catch (err: Exception) {
      null
    }

  private fun RawRead.withLatestWarnings(copy: RawRead): RawRead {
    val known = copy.vigilances
    if (known == null || known == vigilances) return this
    if (vigilances != null && KeptWarnings.timeOf(vigilances) >= KeptWarnings.timeOf(known)) return this
    return copy(vigilances = known, vigilancesFetchedAtUtc = copy.vigilancesFetchedAtUtc ?: copy.fetchedAtUtc, vigilancesKept = copy.vigilancesKept)
  }

  /** Keeps what [point] announces for the next day. */
  fun announce(place: Place, point: PointNow) {
    announced?.keep(place, point)
  }

  /** The warmest announced the day before, by date. */
  fun announcedAt(place: Place, point: PointNow): Map<String, Double> = announced?.at(place, point).orEmpty()

  fun forget(place: Place) = shelf.delete(nameOf(place))

  /** Remove the copies of the places no longer followed (a removal cut short, a read that ended after it). */
  fun keepOnly(places: List<Place>) {
    val kept = places.map(::nameOf).toSet()
    shelf.names().filter { it !in kept }.forEach(shelf::delete)
    announced?.keepOnly(places)
  }

  private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

  companion object {
    private const val VERSION = 1

    /** One for the app: each of its readers makes its own [OfflineCopies] of the same folder. */
    private val WRITES = Any()

    /** « 47.7500_-3.3700 »: the place's point at four decimals, fit for a file name (the place « Ici » too). */
    fun nameOf(place: Place): String = place.pointKey.replace(',', '_')
  }
}

/**
 * A folder of the app on the phone, one file per name, each written whole before it replaces the old one. The app and
 * its widgets' refresh may write the same place at the same time: each write has its own temporary file.
 */
class FolderShelf(private val dir: File) : Shelf {
  override fun read(name: String): String? = file(name).takeIf { it.isFile }?.readText(Charsets.UTF_8)

  override fun write(name: String, text: String) {
    dir.mkdirs()
    val tmp = File.createTempFile("$name-", ".tmp", dir)
    tmp.writeText(text, Charsets.UTF_8)
    if (!tmp.renameTo(file(name))) {
      tmp.delete()
      error("copy not kept: $name")
    }
  }

  override fun delete(name: String) {
    file(name).delete()
  }

  override fun names(): List<String> = dir.listFiles().orEmpty().map { it.name }.filter { it.endsWith(SUFFIX) }.map { it.removeSuffix(SUFFIX) }

  private fun file(name: String) = File(dir, "$name$SUFFIX")

  private companion object {
    const val SUFFIX = ".json"
  }
}

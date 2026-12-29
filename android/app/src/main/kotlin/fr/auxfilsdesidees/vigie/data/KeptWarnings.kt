package fr.auxfilsdesidees.vigie.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull

/**
 * An answer of `/v1/vigilances` completed with what it says nothing of. The API answers 200 when one of its sources gave it nothing
 * (`unavailable` in `coverage`), with the warnings of the others alone: a red flood known a moment before would leave the page, the widgets
 * and the copy on the phone because Vigicrues did not answer. The site follows the same rule (vigie-web `src/lib/warningsFeed.ts`,
 * `keptWarnings`). One function for every reader of the warnings: the places ([VigieRepository]), so the app and its widgets, the sheets of
 * the map ([SeaMapReader]) and the followed beaches ([NearbyReader]).
 */
object KeptWarnings {
  /** The key put on a warning that is kept: the server's time its source last told it at. An app from before it reads the rest. */
  const val KEPT_UTC = "kept_utc"

  /**
   * [answer] as it came when every source answered; else with the warnings [known] before that are still in force, that it does not list
   * and whose source is silent ([WarningsRead.silent]), each marked [KEPT_UTC]. One of a source that did answer is over: it goes. [known]
   * is asked for only then. An answer without the server's time is not the API's: it fails, or it would take the place of what was read.
   */
  suspend fun joined(answer: String, known: suspend () -> String?): String {
    val root = root(answer)
    val now = root.time()
    require(now > 0L) { "not the warnings of a point" }
    val sources = VigieParser.warningSources(root)
    if (!WarningsRead.anySilent(sources)) return answer
    val text = known() ?: return answer
    val before = runCatching { root(text) }.getOrNull() ?: return answer
    val beforeUtc = before.time()
    val beforeSources = VigieParser.warningSources(before)
    val listed = root.warnings()
    val ids = listed.map { it["id"] }.toSet()
    val kept =
      before.warnings().filter { w ->
        val end = w.long("ends_utc") ?: w.long("expires_utc")
        (end == null || end > now) && w["id"] !in ids && WarningsRead.silent(sources, w.source())
      }
    if (kept.isEmpty()) return answer
    val marked = kept.map { w -> if (KEPT_UTC in w) w else JsonObject(w + (KEPT_UTC to JsonPrimitive(beforeUtc - WarningsRead.listAgeS(beforeSources, w.source())))) }
    return JsonObject(root + ("vigilances" to JsonArray(listed + marked))).toString()
  }

  /** The server's time of an answer kept as a text; 0 without one. */
  fun timeOf(text: String): Long = runCatching { root(text).time() }.getOrDefault(0L)

  private fun root(text: String): JsonObject = Json.parseToJsonElement(text) as? JsonObject ?: JsonObject(emptyMap())

  private fun JsonObject.time(): Long = long("server_utc") ?: 0L

  private fun JsonObject.warnings(): List<JsonObject> = (this["vigilances"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()

  /** Its source, with the service of the WMO's exchange its id names (`swic:mx-smn-es:…`): each has a line of its own in `coverage`. */
  private fun JsonObject.source(): WarningsRead.Source {
    val name = str("source")
    return WarningsRead.Source(name, if (name == "swic") str("id")?.split(':')?.getOrNull(1) else null, str("country"), null, null)
  }

  private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

  private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull
}

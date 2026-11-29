package fr.auxfilsdesidees.vigie.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/**
 * The last answers of the sea map kept on the phone (a folder of the app that the phone's backup leaves out), so that the
 * map shows its pins and its towns' weather at once at the next opening, and without network: the verdicts of every spot
 * and the figures of their hour (`/v1/activities/overview`, `/v1/surf/overview`), and the last few answers of the towns'
 * weather. Each is kept as the server served it, with the time it was read; nothing leaves the phone. A copy that cannot be
 * read is no copy.
 */
class MapCopies(private val shelf: Shelf) {
  /** A text kept and the time it was read (epoch milliseconds). */
  data class Kept(val text: String, val at: Long)

  fun read(name: String): Kept? =
    runCatching {
        val root = Json.parseToJsonElement(shelf.read(name) ?: return null) as? JsonObject ?: return null
        if ((root["version"] as? JsonPrimitive)?.contentOrNull != VERSION) return null
        val text = (root["text"] as? JsonPrimitive)?.contentOrNull ?: return null
        val at = (root["at"] as? JsonPrimitive)?.longOrNull ?: return null
        Kept(text, at)
      }
      .getOrNull()

  fun write(name: String, text: String, at: Long) {
    runCatching {
      shelf.write(
        name,
        buildJsonObject {
            put("version", VERSION)
            put("at", at)
            put("text", text)
          }
          .toString(),
      )
    }
  }

  /** The last answers of the towns' weather, the newest first ([TOWNS_KEPT] at most). */
  fun towns(): List<Kept> =
    runCatching {
        val root = Json.parseToJsonElement(shelf.read(TOWNS) ?: return emptyList()) as? JsonObject ?: return emptyList()
        if ((root["version"] as? JsonPrimitive)?.contentOrNull != VERSION) return emptyList()
        (root["answers"] as? JsonArray).orEmpty().mapNotNull { e ->
          val o = e as? JsonObject ?: return@mapNotNull null
          val text = (o["text"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
          val at = (o["at"] as? JsonPrimitive)?.longOrNull ?: return@mapNotNull null
          Kept(text, at)
        }
      }
      .getOrDefault(emptyList())

  /** Keeps an answer of the towns' weather in front of the others; the oldest beyond [TOWNS_KEPT] go. */
  fun addTowns(text: String, at: Long) {
    val all = (listOf(Kept(text, at)) + towns()).take(TOWNS_KEPT)
    runCatching {
      shelf.write(
        TOWNS,
        buildJsonObject {
            put("version", VERSION)
            put(
              "answers",
              buildJsonArray {
                all.forEach { k ->
                  add(
                    buildJsonObject {
                      put("at", k.at)
                      put("text", k.text)
                    }
                  )
                }
              },
            )
          }
          .toString(),
      )
    }
  }

  companion object {
    private const val VERSION = "1"
    const val OVERVIEW = "overview"
    const val SURF = "surf"
    private const val TOWNS = "towns"

    /** The answers of the towns kept: the views of the last openings (40 towns each at most). */
    const val TOWNS_KEPT = 6
  }
}

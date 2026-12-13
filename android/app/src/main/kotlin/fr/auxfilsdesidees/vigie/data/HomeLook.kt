package fr.auxfilsdesidees.vigie.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/*
 * How the Accueil is drawn: the settings of the Home Assistant card of 2026-12-12 and 13 (vigie-api #270 to #275), kept on the
 * phone, the same for every place. Without a setting the Accueil is the card's: both strips in « Nuages », every block shown.
 */

/** The style of a strip of the Accueil: the card's `hours_style` and `days_style`. */
enum class StripStyle(val key: String) {
  /** The sky by level, the light and a temperature curve, as the Meridien screen (the card's `clouds`). */
  Clouds("clouds"),

  /** A tile for each hour and each day, its icon and its figures (the card's `classic`). */
  Classic("classic");

  companion object {
    fun of(key: String?): StripStyle? = entries.firstOrNull { it.key == key }
  }
}

/** A block of the Accueil, in the order of the page: the card's `home_blocks`. */
enum class HomeBlock(val key: String) {
  Now("now"),
  SkyBand("sky_band"),
  RainHour("rain_hour"),
  Season("season"),
  Hours("hours"),
  Days("days");

  companion object {
    fun of(key: String?): HomeBlock? = entries.firstOrNull { it.key == key }
  }
}

/**
 * The look of the Accueil: the style of its hours and of its days, and the blocks it shows (at least one; their order is
 * the page's, whatever the order they were ticked in).
 */
data class HomeLook(
  val hours: StripStyle = StripStyle.Clouds,
  val days: StripStyle = StripStyle.Clouds,
  val blocks: Set<HomeBlock> = HomeBlock.entries.toSet(),
) {
  fun shows(block: HomeBlock): Boolean = block in blocks

  /** With [block] shown or not; the last block shown stays. */
  fun show(block: HomeBlock, on: Boolean): HomeLook {
    val next = if (on) blocks + block else blocks - block
    return if (next.isEmpty()) this else copy(blocks = next)
  }

  companion object {
    val DEFAULT = HomeLook()

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(l: HomeLook): String =
      buildJsonObject {
          put("hours", l.hours.key)
          put("days", l.days.key)
          put("blocks", buildJsonArray { HomeBlock.entries.filter { it in l.blocks }.forEach { add(JsonPrimitive(it.key)) } })
        }
        .toString()

    /**
     * The look written by [encode]; a value this version does not know (written by a later one) falls back to the default,
     * and so does an unreadable text.
     */
    fun decode(text: String?): HomeLook {
      val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return DEFAULT
      fun key(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
      val blocks = (o["blocks"] as? JsonArray)?.mapNotNull { HomeBlock.of((it as? JsonPrimitive)?.contentOrNull) }?.toSet().orEmpty()
      return HomeLook(
        hours = StripStyle.of(key("hours")) ?: DEFAULT.hours,
        days = StripStyle.of(key("days")) ?: DEFAULT.days,
        blocks = blocks.ifEmpty { DEFAULT.blocks },
      )
    }
  }
}

/** Where the look is kept: the app's private preferences; [look] follows every change at once. */
class HomeLookStore(private val kv: KeyValue) {
  private val state = MutableStateFlow(HomeLook.decode(kv.read(KEY)))
  val look: StateFlow<HomeLook> = state.asStateFlow()

  fun set(look: HomeLook) {
    state.value = look
    kv.write(KEY, HomeLook.encode(look))
  }

  companion object {
    private const val KEY = "home_look"

    @Volatile private var shared: HomeLookStore? = null

    /** The one store of the app: the Accueil and its settings page see the same look. */
    fun of(context: Context): HomeLookStore =
      shared ?: synchronized(this) { shared ?: HomeLookStore(AppData.settings(context)).also { shared = it } }
  }
}

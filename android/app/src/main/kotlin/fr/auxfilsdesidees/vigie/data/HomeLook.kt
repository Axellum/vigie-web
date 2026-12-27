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
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/*
 * How the Accueil is drawn: the settings of the Home Assistant card of 2026-12-12 and 13 (vigie-api #270 to #275), kept on the
 * phone, the same for every place. Without a setting the Accueil is the card's: both strips in « Nuages », every block shown,
 * and the drawn sky still, its rain in a veil and its wind in a band.
 */

/** The style of a strip of the Accueil: the card's `hours_style` and `days_style`. */
enum class StripStyle(val key: String) {
  /** The sky by level, the light and a temperature curve, as the Meridien screen (the card's `clouds`). */
  Clouds("clouds"),

  /** A tile for each hour and each day, its icon and its figures (the card's `classic`). */
  Classic("classic"),

  /** The sky drawn as a picture: its colour, its clouds, what falls from them, the sun and the moon (the card's `sky`). */
  Sky("sky");

  companion object {
    fun of(key: String?): StripStyle? = entries.firstOrNull { it.key == key }
  }
}

/** How the drawn sky shows the rain: the card's `sky_rain`. */
enum class SkyRain(val key: String) {
  /** A blue veil under the arc of the sun. */
  Veil("veil"),

  /** A ribbon under the sky. */
  Ribbon("ribbon"),

  /** Thin blue columns under the arc. */
  Columns("columns");

  companion object {
    fun of(key: String?): SkyRain? = entries.firstOrNull { it.key == key }
  }
}

/** How the drawn sky shows the wind: the card's `sky_wind`. */
enum class SkyWind(val key: String) {
  /** A band under each case, tinted by its force. */
  Band("band"),

  /** A pill under each case. */
  Pills("pills"),

  /** The curve of the wind over the band of its gusts. */
  Line("line");

  companion object {
    fun of(key: String?): SkyWind? = entries.firstOrNull { it.key == key }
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
 * The look of the Accueil: the style of its hours and of its days, how many of each it gives ([HOURS], [DAYS]), the blocks it shows
 * (at least one) and the [order] it draws them in; for the drawn sky, its rain, its wind and whether it moves (the drops
 * fall and the bolt lights the cloud, never when the phone asks for less motion); [againstYesterday]: whether now is followed by
 * « 6° de moins qu'hier », off until it is asked for (chosen by the author on 27/12/2026).
 */
data class HomeLook(
  val hours: StripStyle = StripStyle.Clouds,
  val days: StripStyle = StripStyle.Clouds,
  val blocks: Set<HomeBlock> = HomeBlock.entries.toSet(),
  val skyRain: SkyRain = SkyRain.Veil,
  val skyWind: SkyWind = SkyWind.Band,
  val skyAnimation: Boolean = false,
  val order: List<HomeBlock> = HomeBlock.entries,
  val hoursShown: Int = HOURS.last(),
  val daysShown: Int = DAYS.last(),
  val againstYesterday: Boolean = false,
) {
  /** The blocks drawn, from top to bottom. */
  val drawn: List<HomeBlock>
    get() = order.filter { it in blocks }

  fun shows(block: HomeBlock): Boolean = block in blocks

  /** Whether a strip is in the drawn sky: its own settings apply. */
  val drawsSky: Boolean
    get() = hours == StripStyle.Sky || days == StripStyle.Sky

  /** With [block] shown or not; the last block shown stays. */
  fun show(block: HomeBlock, on: Boolean): HomeLook {
    val next = if (on) blocks + block else blocks - block
    return if (next.isEmpty()) this else copy(blocks = next)
  }

  companion object {
    /** How many hours and days the Accueil can give; the last of each, all that the answer has, is the default. */
    val HOURS = listOf(24, 48, 72)
    val DAYS = listOf(5, 7, 10, 14)

    val DEFAULT = HomeLook()

    /** [read] without what is there twice, then the blocks it does not name (a later version's), at the place they have by default. */
    fun wholeOrder(read: List<HomeBlock>): List<HomeBlock> {
      val list = read.distinct().toMutableList()
      HomeBlock.entries.forEachIndexed { i, b -> if (b !in list) list.add(HomeBlock.entries.take(i).maxOfOrNull { list.indexOf(it) }?.plus(1) ?: 0, b) }
      return list
    }

    private val json = Json { ignoreUnknownKeys = true }

    fun encode(l: HomeLook): String =
      buildJsonObject {
          put("hours", l.hours.key)
          put("days", l.days.key)
          put("blocks", buildJsonArray { HomeBlock.entries.filter { it in l.blocks }.forEach { add(JsonPrimitive(it.key)) } })
          // The defaults of the drawn sky are not written, as the card's (a look of before reads the same).
          if (l.skyRain != DEFAULT.skyRain) put("sky_rain", l.skyRain.key)
          if (l.skyWind != DEFAULT.skyWind) put("sky_wind", l.skyWind.key)
          if (l.skyAnimation) put("sky_animation", true)
          if (l.order != DEFAULT.order) put("order", buildJsonArray { l.order.forEach { add(JsonPrimitive(it.key)) } })
          if (l.hoursShown != DEFAULT.hoursShown) put("hours_shown", l.hoursShown)
          if (l.daysShown != DEFAULT.daysShown) put("days_shown", l.daysShown)
          if (l.againstYesterday) put("against_yesterday", true)
        }
        .toString()

    /**
     * The look written by [encode]; a value this version does not know (written by a later one) falls back to the default,
     * and so does an unreadable text.
     */
    fun decode(text: String?): HomeLook {
      val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return DEFAULT
      fun key(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
      fun blocksOf(k: String) = (o[k] as? JsonArray)?.mapNotNull { HomeBlock.of((it as? JsonPrimitive)?.contentOrNull) }.orEmpty()
      fun number(k: String, among: List<Int>, other: Int) = (o[k] as? JsonPrimitive)?.intOrNull?.takeIf { it in among } ?: other
      val blocks = blocksOf("blocks").toSet()
      return HomeLook(
        hours = StripStyle.of(key("hours")) ?: DEFAULT.hours,
        days = StripStyle.of(key("days")) ?: DEFAULT.days,
        blocks = blocks.ifEmpty { DEFAULT.blocks },
        skyRain = SkyRain.of(key("sky_rain")) ?: DEFAULT.skyRain,
        skyWind = SkyWind.of(key("sky_wind")) ?: DEFAULT.skyWind,
        skyAnimation = (o["sky_animation"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.skyAnimation,
        order = wholeOrder(blocksOf("order")),
        hoursShown = number("hours_shown", HOURS, DEFAULT.hoursShown),
        daysShown = number("days_shown", DAYS, DEFAULT.daysShown),
        againstYesterday = (o["against_yesterday"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.againstYesterday,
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

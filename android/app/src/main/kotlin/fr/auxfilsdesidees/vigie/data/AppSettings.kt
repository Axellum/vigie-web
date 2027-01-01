package fr.auxfilsdesidees.vigie.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put

/*
 * The settings of the whole app (the owner's sketch 4B, 2026-12-22): its pages, its icons, what a touch opens, what it does left alone.
 * Without a setting the app is the one of before.
 */

/** A page of the bar of the head, in the order of the bar by default. */
enum class AppPage(val key: String) {
  Home("home"),
  Details("details"),
  Hours("hours"),
  Sea("sea"),
  Place("place");

  companion object {
    fun of(key: String?): AppPage? = entries.firstOrNull { it.key == key }
  }
}

/** What « Sorties » is made of: the beach, the ski area, the saved trips; each can be taken off the page. */
enum class Outing(val key: String) {
  Sea("sea"),
  Mountain("mountain"),
  Trips("trips");

  companion object {
    fun of(key: String?): Outing? = entries.firstOrNull { it.key == key }
  }
}

/** The drawings of the weather icons: the card's `icon_style`. */
enum class IconStyle(val key: String) {
  Meridien("meridien"),
  Line("line"),
  Duo("duo"),
  Badge("badge");

  companion object {
    fun of(key: String?): IconStyle? = entries.firstOrNull { it.key == key }
  }
}

/** What a touch on the Accueil opens. */
enum class Tap(val key: String) {
  Day("day"),
  Details("details"),
  Nothing("nothing");

  companion object {
    fun of(key: String?): Tap? = entries.firstOrNull { it.key == key }
  }
}

/** What the app does when nobody touches it: the card's `idle`, whose default is to come back; the app stays, as before. */
enum class Idle(val key: String) {
  Stay("stay"),
  Return("return"),
  Cycle("cycle");

  companion object {
    fun of(key: String?): Idle? = entries.firstOrNull { it.key == key }
  }
}

/** The size of the text, the card's `text_size`: how much larger the pages are drawn. */
enum class TextSize(val key: String, val scale: Float) {
  Normal("normal", 1f),
  Large("large", 1.15f),
  Larger("larger", 1.3f);

  companion object {
    fun of(key: String?): TextSize? = entries.firstOrNull { it.key == key }
  }
}

/** The room beside the blocks and between them, the card's `density`: the dp added to the [side]s and to each [gap]. */
enum class Room(val key: String, val side: Int, val gap: Int) {
  Normal("normal", 0, 0),
  Compact("compact", -6, -4),
  Airy("airy", 6, 4);

  companion object {
    fun of(key: String?): Room? = entries.firstOrNull { it.key == key }
  }
}

/** The unit the temperatures are written in: what [of] °C is worth in it, and a difference of °C ([gapOf]). */
enum class TempUnit(val key: String, val label: String) {
  C("c", "°C"),
  F("f", "°F");

  fun of(c: Double): Double = if (this == F) c * 1.8 + 32 else c

  fun gapOf(c: Double): Double = if (this == F) c * 1.8 else c

  companion object {
    fun of(key: String?): TempUnit? = entries.firstOrNull { it.key == key }
  }
}

/** The unit the waves, the swell and the tide are written in: what [of] metres are worth in it. */
enum class HeightUnit(val key: String, val label: String) {
  M("m", "m"),
  Ft("ft", "ft");

  fun of(m: Double): Double = if (this == Ft) m / 0.3048 else m

  companion object {
    fun of(key: String?): HeightUnit? = entries.firstOrNull { it.key == key }
  }
}

/**
 * The pages in their [order], those [hidden], the one the app opens on ([start]); the [icons]; what a touch on an hour or a day
 * ([tapStrip]) and on the tile of the rain ([tapRain]) opens; what the app does left alone ([idle]) for [idleMinutes]; the size of the
 * [text], the [room] around the blocks, [still] when nothing moves by itself; the units of the [wind], of the temperatures ([temp]) and
 * of the sea ([height]); both off until they are asked for (the author, 30/12/2026): [detailsFull], whether the Détails keep all their blocks at a
 * calm place, and [seaTable], whether the Mer page has the table of its hours.
 * [outingsOff]: what was taken off « Sorties » ([Outing]).
 * [iconCertainty], on trial and off: whether an icon of a day that is not sure ([Unsure]) says so.
 */
data class AppSettings(
  val order: List<AppPage> = AppPage.entries,
  val hidden: Set<AppPage> = emptySet(),
  val start: AppPage = AppPage.Home,
  val icons: IconStyle = IconStyle.Meridien,
  val tapStrip: Tap = Tap.Day,
  val tapRain: Tap = Tap.Details,
  val idle: Idle = Idle.Stay,
  val idleMinutes: Int = 1,
  val text: TextSize = TextSize.Normal,
  val room: Room = Room.Normal,
  val still: Boolean = false,
  val wind: WindUnit = WindUnit.Kmh,
  val temp: TempUnit = TempUnit.C,
  val height: HeightUnit = HeightUnit.M,
  val detailsFull: Boolean = false,
  val seaTable: Boolean = false,
  val iconCertainty: Boolean = false,
  val outingsOff: Set<Outing> = emptySet(),
) {
  fun shows(page: AppPage): Boolean = page !in hidden

  /** With [page] in the bar or not. The Accueil always stays: every other page falls back on it. The app no longer opens on a page taken out. */
  fun show(page: AppPage, on: Boolean): AppSettings =
    if (page == AppPage.Home) this
    else copy(hidden = if (on) hidden - page else hidden + page, start = if (!on && start == page) AppPage.Home else start)

  fun shows(outing: Outing): Boolean = outing !in outingsOff

  fun show(outing: Outing, on: Boolean): AppSettings = copy(outingsOff = if (on) outingsOff - outing else outingsOff + outing)

  /** The pages of the bar where [has] says which the place has; the page [shown] is there even hidden (a notification opened it). */
  fun bar(shown: AppPage?, has: (AppPage) -> Boolean): List<AppPage> = order.filter { (it !in hidden || it == shown) && has(it) }

  /** The page the app opens on, and Back returns to, where [has] says which the place has: the one chosen, else the Accueil. */
  fun opening(has: (AppPage) -> Boolean): AppPage = if (has(start)) start else AppPage.Home

  /** The page after [page] when the pages go by: the next of the bar, round and round. */
  fun next(page: AppPage, has: (AppPage) -> Boolean): AppPage = bar(null, has).let { it[(it.indexOf(page) + 1) % it.size] }

  companion object {
    val DEFAULT = AppSettings()

    /** After how many minutes the app counts as left alone. */
    val IDLE_MINUTES = listOf(1, 2, 5, 10)

    /** How long each page stays when they go by, as the card's. */
    const val CYCLE_MS = 20_000L

    private val json = Json { ignoreUnknownKeys = true }

    /** Only what differs from the default is written, so that a default changed later is followed. */
    fun encode(s: AppSettings): String =
      buildJsonObject {
          if (s.order != DEFAULT.order) put("order", buildJsonArray { s.order.forEach { add(JsonPrimitive(it.key)) } })
          if (s.hidden.isNotEmpty()) put("hidden", buildJsonArray { AppPage.entries.filter { it in s.hidden }.forEach { add(JsonPrimitive(it.key)) } })
          if (s.start != DEFAULT.start) put("start", s.start.key)
          if (s.icons != DEFAULT.icons) put("icons", s.icons.key)
          if (s.tapStrip != DEFAULT.tapStrip) put("tap_strip", s.tapStrip.key)
          if (s.tapRain != DEFAULT.tapRain) put("tap_rain", s.tapRain.key)
          if (s.idle != DEFAULT.idle) put("idle", s.idle.key)
          if (s.idleMinutes != DEFAULT.idleMinutes) put("idle_minutes", s.idleMinutes)
          if (s.text != DEFAULT.text) put("text_size", s.text.key)
          if (s.room != DEFAULT.room) put("density", s.room.key)
          if (s.wind != DEFAULT.wind) put("wind_unit", s.wind.key)
          if (s.temp != DEFAULT.temp) put("temp_unit", s.temp.key)
          if (s.height != DEFAULT.height) put("height_unit", s.height.key)
          if (s.still) put("animations", "none")
          if (s.detailsFull) put("details_full", true)
          if (s.seaTable) put("sea_table", true)
          if (s.iconCertainty) put("icon_certainty", true)
          if (s.outingsOff.isNotEmpty()) put("outings_off", buildJsonArray { Outing.entries.filter { it in s.outingsOff }.forEach { add(JsonPrimitive(it.key)) } })
        }
        .toString()

    /** What [encode] wrote; a value unknown to this version, or an unreadable text, gives the default. */
    fun decode(text: String?): AppSettings {
      val o = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() } ?: return DEFAULT
      fun key(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
      fun pages(k: String) = (o[k] as? JsonArray)?.mapNotNull { AppPage.of((it as? JsonPrimitive)?.contentOrNull) }.orEmpty().distinct()
      val hidden = pages("hidden").toSet() - AppPage.Home
      val order = pages("order")
      return AppSettings(
        order = order + AppPage.entries.filter { it !in order },
        hidden = hidden,
        start = AppPage.of(key("start"))?.takeIf { it !in hidden } ?: DEFAULT.start,
        icons = IconStyle.of(key("icons")) ?: DEFAULT.icons,
        tapStrip = Tap.of(key("tap_strip")) ?: DEFAULT.tapStrip,
        tapRain = Tap.of(key("tap_rain")) ?: DEFAULT.tapRain,
        idle = Idle.of(key("idle")) ?: DEFAULT.idle,
        idleMinutes = (o["idle_minutes"] as? JsonPrimitive)?.intOrNull?.takeIf { it in IDLE_MINUTES } ?: DEFAULT.idleMinutes,
        text = TextSize.of(key("text_size")) ?: DEFAULT.text,
        room = Room.of(key("density")) ?: DEFAULT.room,
        wind = WindUnit.of(key("wind_unit")) ?: DEFAULT.wind,
        temp = TempUnit.of(key("temp_unit")) ?: DEFAULT.temp,
        height = HeightUnit.of(key("height_unit")) ?: DEFAULT.height,
        still = key("animations") == "none",
        detailsFull = (o["details_full"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.detailsFull,
        seaTable = (o["sea_table"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.seaTable,
        iconCertainty = (o["icon_certainty"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.iconCertainty,
        outingsOff = (o["outings_off"] as? JsonArray)?.mapNotNull { Outing.of((it as? JsonPrimitive)?.contentOrNull) }.orEmpty().toSet(),
      )
    }
  }
}

/** Where the settings are kept: the app's private preferences; [settings] follows every change at once. */
class AppSettingsStore(private val kv: KeyValue) {
  private val state = MutableStateFlow(AppSettings.decode(kv.read(KEY)))
  val settings: StateFlow<AppSettings> = state.asStateFlow()

  fun set(settings: AppSettings) {
    // The unit chosen last wins: the one touched on the map before is forgotten when another is chosen in the settings.
    if (settings.wind != state.value.wind) kv.write(MAP_WIND_KEY, "")
    state.value = settings
    kv.write(KEY, AppSettings.encode(settings))
  }

  companion object {
    private const val KEY = "app_settings"

    /** The unit of the wind touched on the map, which the map prefers to the one of the settings. */
    const val MAP_WIND_KEY = "map_wind_unit"

    @Volatile private var shared: AppSettingsStore? = null

    /** The one store of the app: its pages and its settings see the same. */
    fun of(context: Context): AppSettingsStore =
      shared ?: synchronized(this) { shared ?: AppSettingsStore(AppData.settings(context)).also { shared = it } }
  }
}

/** [list] with its item [from] taken out and put back at [to]; the same list when either is out of it. */
fun <T> moved(list: List<T>, from: Int, to: Int): List<T> =
  if (from == to || from !in list.indices || to !in list.indices) list else list.toMutableList().apply { add(to, removeAt(from)) }

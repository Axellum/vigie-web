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

/**
 * The pages in their [order], those [hidden], the one the app opens on ([start]); the [icons]; what a touch on an hour or a day
 * ([tapStrip]) and on the tile of the rain ([tapRain]) opens; what the app does left alone ([idle]) for [idleMinutes].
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
) {
  fun shows(page: AppPage): Boolean = page !in hidden

  /** With [page] in the bar or not. The Accueil always stays: every other page falls back on it. The app no longer opens on a page taken out. */
  fun show(page: AppPage, on: Boolean): AppSettings =
    if (page == AppPage.Home) this
    else copy(hidden = if (on) hidden - page else hidden + page, start = if (!on && start == page) AppPage.Home else start)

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
      )
    }
  }
}

/** Where the settings are kept: the app's private preferences; [settings] follows every change at once. */
class AppSettingsStore(private val kv: KeyValue) {
  private val state = MutableStateFlow(AppSettings.decode(kv.read(KEY)))
  val settings: StateFlow<AppSettings> = state.asStateFlow()

  fun set(settings: AppSettings) {
    state.value = settings
    kv.write(KEY, AppSettings.encode(settings))
  }

  companion object {
    private const val KEY = "app_settings"

    @Volatile private var shared: AppSettingsStore? = null

    /** The one store of the app: its pages and its settings see the same. */
    fun of(context: Context): AppSettingsStore =
      shared ?: synchronized(this) { shared ?: AppSettingsStore(AppData.settings(context)).also { shared = it } }
  }
}

/** [list] with its item [from] taken out and put back at [to]; the same list when either is out of it. */
fun <T> moved(list: List<T>, from: Int, to: Int): List<T> =
  if (from == to || from !in list.indices || to !in list.indices) list else list.toMutableList().apply { add(to, removeAt(from)) }

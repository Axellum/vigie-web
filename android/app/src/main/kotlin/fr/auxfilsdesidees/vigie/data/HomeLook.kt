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
 * phone, the same for every place but for the blocks and their order, which a place can have for itself. Without a setting the
 * Accueil is the card's: both strips in « Nuages », the card's six blocks, and the drawn sky still, its rain in a veil and its wind
 * in a band; over them, « J'y vais ou pas ? » where it has an answer. The other blocks of the app alone (the day and its hours, the
 * sea, the mountain) are there to be added.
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

/** What a block of the Accueil tells: the blocks to add are listed by it. */
enum class BlockFamily {
  Weather,
  Sea,
  Surf,
  Mountain,
}

/**
 * A block of the Accueil, in the order of the page under its picture: « J'y vais ou pas ? » and the card's `home_blocks`, then those of
 * the app alone, which are not shown until they are [added]. [half]: a small tile, two of them side by side ([HomeLook.rows]).
 */
enum class HomeBlock(val key: String, val family: BlockFamily = BlockFamily.Weather, val added: Boolean = false, val half: Boolean = false) {
  /** « J'y vais ou pas ? »: the beach of the place and a saved trip, as on the site. Drawn only where one of them has an answer. */
  Go("go"),
  RainHour("rain_hour"),
  Season("season"),
  Hours("hours"),
  Days("days"),

  /** The gauges of now, under its temperature and its words where no picture over the page says them ([HomeLook.uncovered]). */
  Now("now"),
  SkyBand("sky_band"),

  /** A day to touch, then the mark on its hours: the « Heures » page in a block. */
  DayHours("day_hours", added = true),

  /** The tide of the first beach followed: the next low and high waters and the coefficient. */
  Tide("tide", BlockFamily.Sea, added = true, half = true),

  /** The temperature of its water and its waves. */
  Water("water", BlockFamily.Sea, added = true, half = true),

  /** The rating of its surf, now and at its best. */
  Surf("surf", BlockFamily.Surf, added = true, half = true),

  /** Its waves, its swell and the wind over it, each with its arrow. */
  Swell("swell", BlockFamily.Surf, added = true),

  /** The height of 0 °C over the ski area of the place. */
  Freezing("freezing", BlockFamily.Mountain, added = true, half = true),

  /** The danger of avalanches on it. */
  Avalanches("avalanches", BlockFamily.Mountain, added = true, half = true),

  /** The most fresh snow of the days to come at its top. */
  FreshSnow("fresh_snow", BlockFamily.Mountain, added = true, half = true);

  /** Whether the weather of any place fills it; the others leave their room where they have nothing to say. */
  val filled: Boolean
    get() = !added && this != Go

  companion object {
    fun of(key: String?): HomeBlock? = entries.firstOrNull { it.key == key }

    /** The Accueil without a setting. */
    val START = entries.filterNot { it.added }

    /** Those the Accueil without a setting got after blocks could be arranged: an Accueil arranged before receives them. */
    val LATER = setOf(Go)
  }
}

/** A line of the block « Jour et heures », which the mark on the hours reads with the others. */
enum class HourLine(val key: String, val family: BlockFamily = BlockFamily.Weather) {
  Sky("sky"),
  Temperature("temperature"),
  Rain("rain"),
  Wind("wind"),

  /** The swell off the first beach followed. */
  Swell("swell", BlockFamily.Surf),

  /** Its tide. */
  Tide("tide", BlockFamily.Sea),

  /** The height of 0 °C over the place. */
  Freezing("freezing", BlockFamily.Mountain);

  companion object {
    fun of(key: String?): HourLine? = entries.firstOrNull { it.key == key }

    /** Those of the « Heures » page that every place has. */
    val START = listOf(Sky, Temperature, Rain, Wind)
  }
}

/** The blocks shown, the order of all of them, and the [lines] of the hours from top to bottom: what a place can have for itself. */
data class HomeLayout(val blocks: Set<HomeBlock>, val order: List<HomeBlock>, val lines: List<HourLine> = HourLine.START) {
  /** Whether both show the same Accueil: the order of the blocks they do not show does not count, nor the lines without the block that has them. */
  fun sameAs(other: HomeLayout): Boolean =
    order.filter { it in blocks } == other.order.filter { it in other.blocks } && (HomeBlock.DayHours !in blocks || lines == other.lines)
}

/** An Accueil ready made, for a start: the blocks it shows and the lines of its hours, from top to bottom. The weather's is the Accueil without a setting. */
enum class HomeTemplate(val blocks: List<HomeBlock>, val lines: List<HourLine> = HourLine.START) {
  Weather(HomeBlock.START),
  Surf(listOf(HomeBlock.Go, HomeBlock.Surf, HomeBlock.Tide, HomeBlock.Swell, HomeBlock.DayHours, HomeBlock.Now), listOf(HourLine.Sky, HourLine.Wind, HourLine.Swell, HourLine.Tide)),
  Beach(listOf(HomeBlock.Go, HomeBlock.Tide, HomeBlock.Water, HomeBlock.RainHour, HomeBlock.DayHours, HomeBlock.Now), listOf(HourLine.Sky, HourLine.Temperature, HourLine.Rain, HourLine.Tide)),
  Mountain(listOf(HomeBlock.Go, HomeBlock.Freezing, HomeBlock.Avalanches, HomeBlock.DayHours, HomeBlock.Now), listOf(HourLine.Sky, HourLine.Temperature, HourLine.Wind, HourLine.Freezing));

  val layout: HomeLayout
    get() = HomeLayout(blocks.toSet(), HomeLook.wholeOrder(blocks), lines)

  companion object {
    /** The one [look] shows as it is; null once a block, or a line of the hours it shows, was added, removed or moved. */
    fun of(look: HomeLook): HomeTemplate? = entries.firstOrNull { it.blocks == look.drawn && (HomeBlock.DayHours !in it.blocks || it.lines == look.lines) }
  }
}

/**
 * The look of the Accueil: the style of its hours and of its days, how many of each it gives ([HOURS], [DAYS]), the blocks it shows
 * (at least one, see [last]) and the [order] it draws them in; for the drawn sky, its rain, its wind and whether it moves (the drops
 * fall and the bolt lights the cloud, never when the phone asks for less motion); [againstYesterday]: whether now is followed by
 * « 6° de moins qu'hier », off until it is asked for (chosen by the author on 27/12/2026); [farBeaches]: the followed beaches kept on the
 * Accueil however far the place on show is ([FollowedBeach.key]), none until they are asked for (the author, 30/12/2026).
 */
data class HomeLook(
  val hours: StripStyle = StripStyle.Clouds,
  val days: StripStyle = StripStyle.Clouds,
  val blocks: Set<HomeBlock> = HomeBlock.START.toSet(),
  val skyRain: SkyRain = SkyRain.Veil,
  val skyWind: SkyWind = SkyWind.Band,
  val skyAnimation: Boolean = false,
  val order: List<HomeBlock> = HomeBlock.entries,
  val hoursShown: Int = HOURS.last(),
  val daysShown: Int = DAYS.last(),
  val againstYesterday: Boolean = false,
  val lines: List<HourLine> = HourLine.START,
  val farBeaches: Set<String> = emptySet(),
) {
  /** The blocks drawn, from top to bottom. */
  val drawn: List<HomeBlock>
    get() = order.filter { it in blocks }

  fun shows(block: HomeBlock): Boolean = block in blocks

  /** Whether [block] is on the Accueil of every place or on that of one of [layouts]: a setting of that block then says something. */
  fun showsSomewhere(block: HomeBlock, layouts: Map<String, HomeLayout>): Boolean = shows(block) || layouts.values.any { block in it.blocks }

  /** Whether a strip is in the drawn sky: its own settings apply. */
  val drawsSky: Boolean
    get() = hours == StripStyle.Sky || days == StripStyle.Sky

  val layout: HomeLayout
    get() = HomeLayout(blocks, order, lines)

  /** With the blocks of [layout], in its order; as it is without one. */
  fun with(layout: HomeLayout?): HomeLook = if (layout == null) this else copy(blocks = layout.blocks, order = layout.order, lines = layout.lines)

  /** For a board that has the weather of a place alone (the sheet of a town on the map): the first Accueil in place of one with other blocks. */
  val weatherOnly: HomeLook
    get() = if (drawn.any { it.added }) with(HomeTemplate.Weather.layout) else this

  /**
   * For a page without a picture over it (a place abroad, the sheet of a town on the map): now, which the picture says, comes first again, but
   * for « J'y vais ou pas ? » where that leads. The course of the sun follows it, unless the order was arranged by hand. Now put by hand above another
   * block of the weather stays there: only at the foot of them all is it where the picture leaves it, the blocks added since being under it.
   */
  val uncovered: HomeLook
    get() {
      val made = HomeTemplate.entries.any { it.layout.order == order }
      if (!made && drawn.lastOrNull { it != HomeBlock.SkyBand && !it.added } != HomeBlock.Now) return this
      val first = listOfNotNull(HomeBlock.Go.takeIf { order.first() == it }, HomeBlock.Now, HomeBlock.SkyBand.takeIf { made })
      return copy(order = first + (order - first.toSet()))
    }

  /** With the block shown [from]th now [to]th among those shown; those not shown keep their place. */
  fun move(from: Int, to: Int): HomeLook {
    val next = moved(drawn, from, to).iterator()
    return copy(order = order.map { if (it in blocks) next.next() else it })
  }

  /** Whether [block] is the last one: it stays, or there would be no Accueil. « J'y vais ou pas ? » alone would often draw nothing. */
  fun last(block: HomeBlock): Boolean = (blocks - HomeBlock.Go).let { rest -> if (rest.isEmpty()) block in blocks else rest.singleOrNull() == block }

  /** With [block] shown or not; the last one stays. */
  fun show(block: HomeBlock, on: Boolean): HomeLook = if (on) copy(blocks = blocks + block) else if (last(block)) this else copy(blocks = blocks - block)

  /** With the followed beach [key] kept on the Accueil from afar, or not. */
  fun fromAfar(key: String, on: Boolean): HomeLook = copy(farBeaches = if (on) farBeaches + key else farBeaches - key)

  /** With [line] under the other lines of the hours, or without it; the last line stays. */
  fun show(line: HourLine, on: Boolean): HomeLook {
    val next = if (on) lines - line + line else lines - line
    return if (next.isEmpty()) this else copy(lines = next)
  }

  /** What the page reads for its blocks and for the lines of its hours. */
  val families: Set<BlockFamily>
    get() = (drawn.map { it.family } + if (shows(HomeBlock.DayHours)) lines.map { it.family } else emptyList()).toSet()

  companion object {
    /** How many hours and days the Accueil can give; the last of each, all that the answer has, is the default. */
    val HOURS = listOf(24, 48, 72)
    val DAYS = listOf(5, 7, 10, 14)

    val DEFAULT = HomeLook()

    /** [read] without what is there twice, then the blocks it does not name (a later version's), at the place they have by default ([usual]). */
    fun wholeOrder(read: List<HomeBlock>, usual: List<HomeBlock> = HomeBlock.entries): List<HomeBlock> {
      val list = read.distinct().toMutableList()
      usual.forEachIndexed { i, b -> if (b !in list) list.add(usual.take(i).maxOfOrNull { list.indexOf(it) }?.plus(1) ?: 0, b) }
      return list
    }

    /**
     * The version of the order written: under the picture of the Accueil (since [ORDER]) now and the sun come after the days. Without a
     * version, they came first.
     */
    private const val ORDER = 2
    private val FIRST_ORDER = (listOf(HomeBlock.Go, HomeBlock.Now, HomeBlock.SkyBand) + HomeBlock.entries).distinct()

    /** The orders of the ready made Accueils of before, and those of now. */
    private val REORDERED: Map<List<HomeBlock>, List<HomeBlock>> by lazy {
      HomeTemplate.entries.associate { t ->
        val before = if (t == HomeTemplate.Weather) FIRST_ORDER else wholeOrder((listOf(HomeBlock.Go, HomeBlock.Now) + t.blocks).distinct(), FIRST_ORDER)
        before to t.layout.order
      }
    }

    /** The order written in [o]; one of a ready made Accueil of before is that of the same one now, one arranged by hand stays as it is. */
    private fun orderOf(o: JsonObject): List<HomeBlock> {
      val read = blocksOf(o, "order")
      if (((o["v"] as? JsonPrimitive)?.intOrNull ?: 1) >= ORDER) return wholeOrder(read)
      if (read.isEmpty()) return HomeBlock.entries
      val before = wholeOrder(read, FIRST_ORDER)
      return REORDERED[before] ?: before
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
          // Also when a block of [HomeBlock.LATER] was taken off: named here, it does not come back ([received]).
          if (l.order != DEFAULT.order || !l.blocks.containsAll(HomeBlock.LATER)) {
            put("v", ORDER)
            put("order", buildJsonArray { l.order.forEach { add(JsonPrimitive(it.key)) } })
          }
          if (l.hoursShown != DEFAULT.hoursShown) put("hours_shown", l.hoursShown)
          if (l.daysShown != DEFAULT.daysShown) put("days_shown", l.daysShown)
          if (l.againstYesterday) put("against_yesterday", true)
          if (l.farBeaches.isNotEmpty()) put("far_beaches", buildJsonArray { l.farBeaches.forEach { add(JsonPrimitive(it)) } })
          if (l.lines != DEFAULT.lines) put("hour_lines", linesOf(l.lines))
        }
        .toString()

    /**
     * The look written by [encode]; a value this version does not know (written by a later one) falls back to the default,
     * and so does an unreadable text.
     */
    fun decode(text: String?): HomeLook {
      val o = objectOf(text) ?: return DEFAULT
      fun key(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
      fun number(k: String, among: List<Int>, other: Int) = (o[k] as? JsonPrimitive)?.intOrNull?.takeIf { it in among } ?: other
      val blocks = received(o)
      return HomeLook(
        hours = StripStyle.of(key("hours")) ?: DEFAULT.hours,
        days = StripStyle.of(key("days")) ?: DEFAULT.days,
        blocks = blocks.ifEmpty { DEFAULT.blocks },
        skyRain = SkyRain.of(key("sky_rain")) ?: DEFAULT.skyRain,
        skyWind = SkyWind.of(key("sky_wind")) ?: DEFAULT.skyWind,
        skyAnimation = (o["sky_animation"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.skyAnimation,
        order = orderOf(o),
        hoursShown = number("hours_shown", HOURS, DEFAULT.hoursShown),
        daysShown = number("days_shown", DAYS, DEFAULT.daysShown),
        againstYesterday = (o["against_yesterday"] as? JsonPrimitive)?.booleanOrNull ?: DEFAULT.againstYesterday,
        lines = linesOf(o),
        farBeaches = (o["far_beaches"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().toSet(),
      )
    }

    private fun objectOf(text: String?): JsonObject? = text?.let { runCatching { json.parseToJsonElement(it) as? JsonObject }.getOrNull() }

    private fun blocksOf(o: JsonObject, k: String) = (o[k] as? JsonArray)?.mapNotNull { HomeBlock.of((it as? JsonPrimitive)?.contentOrNull) }.orEmpty()

    /** The blocks written in [o], and those of [HomeBlock.LATER] when it was written before them: its order does not name them. Empty: none this version knows. */
    private fun received(o: JsonObject): Set<HomeBlock> {
      val written = blocksOf(o, "blocks").toSet()
      return if (written.isEmpty()) written else written + (HomeBlock.LATER - blocksOf(o, "order").toSet())
    }

    private fun linesOf(lines: List<HourLine>) = buildJsonArray { lines.forEach { add(JsonPrimitive(it.key)) } }

    /** The lines of the hours, once each; the first ones where none is written that this version knows. */
    private fun linesOf(o: JsonObject): List<HourLine> =
      (o["hour_lines"] as? JsonArray)?.mapNotNull { HourLine.of((it as? JsonPrimitive)?.contentOrNull) }.orEmpty().distinct().ifEmpty { HourLine.START }

    /** The lines of the page: a block each, but two small tiles that follow each other, side by side. */
    fun rows(blocks: List<HomeBlock>): List<List<HomeBlock>> {
      val out = mutableListOf<List<HomeBlock>>()
      blocks.forEach { b ->
        val last = out.lastOrNull()
        if (b.half && last != null && last.size == 1 && last[0].half) out[out.lastIndex] = last + b else out += listOf(b)
      }
      return out
    }

    /** The layouts of the places that have their own, by the key of the place. */
    fun encodeLayouts(layouts: Map<String, HomeLayout>): String =
      buildJsonObject {
          layouts.forEach { (place, l) ->
            put(
              place,
              buildJsonObject {
                put("v", ORDER)
                put("blocks", buildJsonArray { l.order.filter { it in l.blocks }.forEach { add(JsonPrimitive(it.key)) } })
                put("order", buildJsonArray { l.order.forEach { add(JsonPrimitive(it.key)) } })
                if (l.lines != HourLine.START) put("hour_lines", linesOf(l.lines))
              },
            )
          }
        }
        .toString()

    /** The layouts written by [encodeLayouts]; one that shows nothing this version knows is left out: the place then has the Accueil of all. */
    fun decodeLayouts(text: String?): Map<String, HomeLayout> =
      objectOf(text).orEmpty().mapNotNull { (place, v) ->
        val o = v as? JsonObject ?: return@mapNotNull null
        val blocks = received(o).ifEmpty { return@mapNotNull null }
        place to HomeLayout(blocks, orderOf(o), linesOf(o))
      }.toMap()
  }
}

/**
 * Where the look is kept: the app's private preferences; [look], the Accueil of every place, and [layouts], the blocks of those that
 * have their own, follow every change at once. What a change takes away is kept too, whatever closes the page: the blocks one had
 * arranged before a ready made Accueil ([arranged]), and what the switch « only for this place » gives back ([Before]).
 */
class HomeLookStore(private val kv: KeyValue, private val clockMs: () -> Long = System::currentTimeMillis) {
  private val state = MutableStateFlow(HomeLook.decode(kv.read(KEY)))
  val look: StateFlow<HomeLook> = state.asStateFlow()

  private val own = MutableStateFlow(HomeLook.decodeLayouts(kv.read(PLACES)))
  val layouts: StateFlow<Map<String, HomeLayout>> = own.asStateFlow()

  private val taken = MutableStateFlow(HomeLook.decodeLayouts(kv.read(ARRANGED)).entries.groupBy({ it.key.substringBefore(NTH) }, { it.value }))

  /**
   * The Accueils arranged by hand that another took the place of, the last one at the end ([ASIDE] at most): by the key of the place
   * that had its own, [ALL] for those of every place.
   */
  val arranged: StateFlow<Map<String, List<HomeLayout>>> = taken.asStateFlow()

  /** Before the changes made from [place]: the blocks of every place ([others]) and its own when it had some ([mine]); at [ms], the last change. */
  private class Before(val place: String, val others: HomeLayout, val mine: HomeLayout?, val ms: Long)

  private var before: Before? =
    kv.read(BEFORE_PLACE)?.takeIf { it.isNotEmpty() }?.let { place ->
      val l = HomeLook.decodeLayouts(kv.read(BEFORE))
      l[OTHERS]?.let { Before(place, it, l[MINE], kv.read(BEFORE_MS)?.toLongOrNull() ?: 0L) }
    }

  fun set(look: HomeLook) {
    state.value = look
    kv.write(KEY, HomeLook.encode(look))
  }

  private fun shownAt(place: String?): HomeLook = state.value.with(own.value[place])

  /** The key of the blocks a change made from [place] goes to: its own when it has some, else those of every place. */
  fun scope(place: String?): String = place?.takeIf { it in own.value } ?: ALL

  /** Gives [layout] to [place] when it has its own blocks, else to every place. */
  fun arrange(place: String?, layout: HomeLayout) {
    if (place != null && place in own.value) return write(own.value + (place to layout))
    keep(place?.let { begun(it) ?: Before(it, state.value.layout, null, clockMs()) })
    set(state.value.with(layout))
  }

  /** Shows a ready made Accueil from [place]; the blocks one had arranged are put aside ([arranged]). */
  fun start(place: String?, template: HomeTemplate) {
    aside(scope(place), shownAt(place))
    arrange(place, template.layout)
  }

  /** The blocks [takeBack] gives [place]: the last put aside that it does not show; null without any. */
  fun back(place: String?): HomeLayout? = shownAt(place).layout.let { shown -> taken.value[scope(place)]?.lastOrNull { !it.sameAs(shown) } }

  /** Back to the blocks put aside; those shown go aside in their turn when they were arranged, behind the others: none is lost on the way. */
  fun takeBack(place: String?) {
    val layout = back(place) ?: return
    aside(scope(place), shownAt(place), last = false, but = layout)
    arrange(place, layout)
  }

  /** [place] goes back to the blocks of every place; its own are kept aside, and for a while should it take them again ([keepOnlyAt]). */
  fun share(place: String) {
    val mine = own.value[place] ?: return
    aside(place, shownAt(place))
    keep(Before(place, state.value.layout, mine, clockMs()))
    write(own.value - place)
  }

  /**
   * Keeps the blocks shown at [place] for it alone. What was changed from it just before was changed for every place: the others
   * find back what they had, and those blocks go aside for them, should they be meant for every place after all. Nothing changed since
   * it gave up its own ([share]): it finds them back.
   */
  fun keepOnlyAt(place: String) {
    val b = begun(place)
    val shown = shownAt(place).layout
    write(own.value + (place to if (b?.mine != null && shown == b.others) b.mine else shown))
    if (b == null) return
    if (!state.value.layout.sameAs(b.others)) aside(ALL, state.value)
    set(state.value.with(b.others))
    keep(null)
  }

  /**
   * Forgets the blocks of the places that are no longer [followed] (their key says where they are). Asked at the start of the app and not
   * as a place goes: « Annuler » finds them back. The place « Ici » keeps its own while it is off.
   */
  fun keepOnly(followed: Collection<String>) {
    val known = followed + FollowedPlace.HERE_KEY + ALL
    if (!known.containsAll(own.value.keys)) write(own.value.filterKeys { it in known })
    if (!known.containsAll(taken.value.keys)) aside(taken.value.filterKeys { it in known })
    if (before?.let { it.place !in known } == true) keep(null)
  }

  /** Forgets, of the beaches kept from afar, those that are no longer [followed] (their keys): one that gets its star back months later starts anew. */
  fun keepFar(followed: Collection<String>) {
    val afar = state.value.farBeaches
    if (!followed.containsAll(afar)) set(state.value.copy(farBeaches = afar.filter(followed::contains).toSet()))
  }

  /** What was there before the changes made from [place], while they are recent ([SPELL_MS]): older, they were meant for every place. */
  private fun begun(place: String): Before? = before?.takeIf { it.place == place && clockMs() - it.ms in 0 until SPELL_MS }?.let { Before(it.place, it.others, it.mine, clockMs()) }

  private fun keep(b: Before?) {
    before = b
    kv.write(BEFORE_PLACE, b?.place.orEmpty())
    kv.write(BEFORE, HomeLook.encodeLayouts(listOfNotNull(b?.let { OTHERS to it.others }, b?.mine?.let { MINE to it }).toMap()))
    kv.write(BEFORE_MS, "${b?.ms ?: 0L}")
  }

  /** Puts what [look] shows aside for [scope], once, unless it is a ready made Accueil: at the end ([last]) or behind the others, and without [but]. */
  private fun aside(scope: String, look: HomeLook, last: Boolean = true, but: HomeLayout? = null) {
    val mine = listOfNotNull(look.layout.takeIf { HomeTemplate.of(look) == null })
    val rest = taken.value[scope].orEmpty().filterNot { l -> mine.any(l::sameAs) || but?.sameAs(l) == true }
    aside(taken.value + (scope to (if (last) rest + mine else mine + rest).takeLast(ASIDE)))
  }

  private fun aside(layouts: Map<String, List<HomeLayout>>) {
    taken.value = layouts.filterValues { it.isNotEmpty() }
    kv.write(ARRANGED, HomeLook.encodeLayouts(taken.value.flatMap { (scope, l) -> l.mapIndexed { i, x -> "$scope$NTH$i" to x } }.toMap()))
  }

  /** Follows places whose point changed ([keys]: the key of before to the one of now), two of which may have swapped theirs. */
  fun moved(keys: Map<String, String>) {
    fun now(place: String) = keys[place] ?: place
    // One that came to the point of a place gone brings its own.
    fun <T> follow(m: Map<String, T>) = m.filterKeys { it !in keys && it !in keys.values } + m.filterKeys(keys::containsKey).mapKeys { now(it.key) }
    val touched = keys.keys + keys.values
    if (own.value.keys.any { it in touched }) write(follow(own.value))
    if (taken.value.keys.any { it in touched }) aside(follow(taken.value))
    // A followed place that is at a beach is kept from afar by its point.
    val afar = state.value.farBeaches
    if (afar.any { it in touched }) set(state.value.copy(farBeaches = follow(afar.associateWith { true }).keys))
    before?.takeIf { it.place in keys }?.let { keep(Before(now(it.place), it.others, it.mine, it.ms)) }
  }

  private fun write(layouts: Map<String, HomeLayout>) {
    own.value = layouts
    kv.write(PLACES, HomeLook.encodeLayouts(layouts))
  }

  companion object {
    private const val KEY = "home_look"
    private const val PLACES = "home_look_places"
    private const val ARRANGED = "home_look_arranged"
    private const val BEFORE = "home_look_before"
    private const val BEFORE_PLACE = "home_look_before_place"
    private const val BEFORE_MS = "home_look_before_ms"
    private const val OTHERS = "others"
    private const val MINE = "mine"

    /** Between the key of a place and the rank of a layout put aside there. */
    private const val NTH = "#"

    /** How many Accueils arranged by hand are kept aside at a place. */
    const val ASIDE = 5

    /** The [scope] of the blocks of every place. */
    const val ALL = "all"

    /** How long after the last change the switch « only for this place » still takes it back from the others. */
    const val SPELL_MS = 30 * 60_000L

    @Volatile private var shared: HomeLookStore? = null

    /** The one store of the app: the Accueil and its settings page see the same look. */
    fun of(context: Context): HomeLookStore =
      shared ?: synchronized(this) { shared ?: HomeLookStore(AppData.settings(context)).also { shared = it } }
  }
}

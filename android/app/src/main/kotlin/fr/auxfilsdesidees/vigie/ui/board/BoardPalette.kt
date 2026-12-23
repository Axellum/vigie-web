package fr.auxfilsdesidees.vigie.ui.board

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import fr.auxfilsdesidees.vigie.data.WindScale
import fr.auxfilsdesidees.vigie.ui.CHOSEN_VEIL
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import fr.auxfilsdesidees.vigie.ui.theme.VigieColors

/**
 * The colours of the home page: the dark palette of the Home Assistant card (`PALETTES.dark` of `vigie-card.js`), so the
 * home of the app and the card's look the same: the temperature ramp, the rain and wind blues, the green accent of the hour
 * and the day under way, and the « Lueur » of the columns (grey to gold with the sun, navy at night).
 */
internal data class BoardPalette(
  val text: Color,
  val t2: Color,
  val t3: Color,
  val t4: Color,
  val rule: Color,
  val accent: Color,
  val onPill: Color,
  val green: Color,
  val yellow: Color,
  val orange: Color,
  val red: Color,
  val wind: Color,
  val rain: Color,
  val rainLight: Color,
  val rainHeavy: Color,
  /** The theme of the temperatures' colours on [TempScale]. */
  val theme: TempScale.Theme,
  val glowNight: Color,
  val glowCloud: Color,
  val glowSun: Color,
  val glowStrength: Float,
  val hollow: Color,
  val iconRoles: Map<String, Color>,
  /** The violet of the card (the extreme UV of the band of the sky). */
  val violet: Color = Color(0xFFC39BFF),
  /** The tint of a night behind the curve of the days (the dark theme's #0A1120 at 30 %); the light theme's is #12171C at 7 %. */
  val night: Color = Color(0xFF0A1120).copy(alpha = 0.30f),
  /**
   * The opaque grounds the boards are drawn on: the glass card over the two ends of the page's sky in the theme of the app
   * ([current]), else the card's ([TempScale.CARD_GROUNDS]: the drawn sky, the map's pills).
   */
  val grounds: List<Color> = TempScale.CARD_GROUNDS.getValue(theme),
  /** The other grounds a choice is written on: the sheets and the bars of the map, a little darker than the cards in Material You. */
  val choiceGrounds: List<Color> = emptyList(),
) {
  /** The colours of the temperature on [grounds] and the tiles of the strips over them. */
  private val temps: TempScale.Table by lazy { TempScale.table(theme, TempScale.withTiles(grounds, text, glowNight)) }

  /** The colours of the steps of each kind of figure ([Step]), made to read at 4.5:1 on the grounds of the strips ([stripGrounds]). */
  private val stepTones: Map<Step, List<Color>> by lazy {
    val gs = stripGrounds(grounds, text, glowNight, theme)
    Step.entries.associateWith { s -> s.raw(theme).map { TempScale.readableOn(it, gs) } }
  }

  /**
   * A figure of the strips in the colour of its step ([Step]), readable at 4.5:1 on the card, a day's tile, a night's and a sunny
   * column (the card's `stripTone`); null under the first step or unknown, where the figure keeps the colour of its text.
   */
  fun stripTone(step: Step, v: Double?): Color? {
    if (v == null || v.isNaN()) return null
    val i = step.index(v)
    return if (i < 0) null else stepTones.getValue(step)[i]
  }

  /** The colour of a temperature as written with [digits] decimals ([TempScale]); [t2] without one. */
  fun temperature(t: Double?, digits: Int = 0): Color = if (t == null) t2 else temps.of(t, digits)

  /** The words of what is chosen: the green, readable on its veil over each ground ([CHOSEN_VEIL]). */
  val chosenInk: Color by lazy { TempScale.readableOn(accent, (grounds + choiceGrounds).map { TempScale.over(accent.copy(alpha = CHOSEN_VEIL), it) }) }

  /** The colour of the bar of a rain rate in mm per hour, on the one scale of the rain ([rainBar]). */
  fun rainOf(mmH: Double): Color = rainBar(theme, mmH)

  /** The same as a figure is written: readable on the strips ([stripTone]), the first class under it. */
  fun rainInk(mmH: Double): Color = stripTone(Step.Rain, maxOf(mmH, HomeBoard.RAIN_SCALE[0])) ?: rainLight

  /** The colour of a step of the wind by the name of its tone ([WindScale.tone]: « wind1 » to « wind6 »); null for another tone. */
  fun windStep(tone: String?): Color? = tone?.removePrefix("wind")?.toIntOrNull()?.let { stripTone(Step.Wind, WindScale.STEPS.getOrNull(it - 1)?.toDouble()) }

  /** The colour of a tone of the card (`vert`, `jaune`, `orange`, `rouge`, `neutre`). */
  fun tone(t: String): Color = when (t) { "vert" -> green; "jaune" -> yellow; "orange" -> orange; "rouge" -> red; else -> t2 }

  /**
   * The « Lueur » of a column: the tint of its sky at the top, fading downwards. [sun] is the share of sun (0 to 1, a guess of
   * 0.3 without one), [day] false a night column. The card's `glow`.
   */
  fun glow(sun: Double?, day: Boolean, height: Float): Brush {
    val g = glowPaint(sun, day)
    return Brush.verticalGradient(*g.stops.map { (at, a) -> at to g.colour.copy(alpha = a) }.toTypedArray(), startY = 0f, endY = height)
  }

  /** The paint of a « Lueur » ([glow]): its colour, and its opacity at the top, at 38 % of the height and at the foot. */
  class GlowPaint(val colour: Color, val stops: List<Pair<Float, Float>>) {
    /** Its opacity [y] px down a column [h] px tall, as drawn (each stop at x/255). */
    fun at(y: Float, h: Float): Float {
      val f = (y / h).coerceIn(0f, 1f)
      fun drawn(i: Int) = Math.round(stops[i].second * 255) / 255f
      for (i in 1 until stops.size) if (f <= stops[i].first) return drawn(i - 1) + (drawn(i) - drawn(i - 1)) * (f - stops[i - 1].first) / (stops[i].first - stops[i - 1].first)
      return drawn(stops.size - 1)
    }
  }

  /** The card's `glowPaint`. */
  fun glowPaint(sun: Double?, day: Boolean): GlowPaint {
    val s = (sun ?: 0.3).coerceIn(0.0, 1.0).toFloat()
    val a = (if (day) 0.11f + 0.21f * s else 0.16f) * glowStrength
    return GlowPaint(if (day) lerp(glowCloud, glowSun, s) else glowNight, listOf(0f to minOf(0.62f, a * 2.3f), 0.38f to a * 0.9f, 1f to 0.03f))
  }

  /**
   * The most a glow of [colour] may cover the page for white to read on it at 4.55:1, on each of [grounds], in units of 1/255 as
   * drawn; null where white cannot read even without it (a light theme). The days of « Nuages » keep their gold under it in the
   * dark themes of the app: their body starts 20 px higher than the column did under the name of the day, in a stronger gold,
   * where a figure read at 4.1:1 at worst, neither white nor black reading at 4.5 (the review of 2026-12-20).
   */
  fun whiteCap(colour: Color): Float? {
    fun reads(k: Int) = grounds.all { TempScale.contrast(Color.White, TempScale.mix(it, colour, k / 255.0)) >= 4.55 }
    if (!reads(0)) return null
    var k = 0
    while (k < 255 && reads(k + 1)) k++
    return k / 255f
  }

  /**
   * The colour of a temperature written on a column painted by [paint] (the « Nuages » style), the middle of the figure [y] px
   * down a column [h] px tall: its colour ([temperature]) made to read at 4.5:1 there, on each of [grounds], through the paint at
   * the top and at the foot of the figure (7 px above and below it) and the [layers] over it there (a colour and its opacity: the
   * band of a night, the veil under the curve of the days). The card's `tempOnGlow`: the table's colours are made for the tiles;
   * on the gold top of a sunny column or the deeper blue of a night some fell under 4.5 (the review of 2026-12-20).
   */
  fun tempOnGlow(t: Double?, paint: GlowPaint, y: Float, h: Float, layers: List<Pair<Color, Float>> = emptyList()): Color =
    tempOnGlow(t, listOf(paint), y, h, listOf(layers))

  /**
   * [tempOnGlow] for a figure that may stand on several grounds, and reads on each (the card's of 2026-12-20): astride two columns
   * ([paints], one a column), or astride the edge of a night's band ([sets], each a list of the layers over it: with the band and
   * without it; the veil at the top and at the foot of the figure).
   */
  fun tempOnGlow(t: Double?, paints: List<GlowPaint>, y: Float, h: Float, sets: List<List<Pair<Color, Float>>>): Color =
    if (t == null) t2 else inkOnGlow(temperature(t), paints, y - 7, y + 7, h, sets)

  /**
   * Any colour [base] made to read so on columns painted by [paints], written from [top] to [foot] px down them (the card's
   * `inkOnGlow`, which its `tempOnGlow` calls: the same grounds, the same colours): the line of the sunshine of the days of
   * « Nuages », under the name of each day and its icon, where the gold of a sunny column is stronger than the one the colours
   * of the steps are made for (it read at 2.9:1 on the card, the review of 2026-12-20).
   */
  fun inkOnGlow(base: Color, paints: List<GlowPaint>, top: Float, foot: Float, h: Float, sets: List<List<Pair<Color, Float>>> = emptyList()): Color {
    // Each paint at the top and at the foot of the figure, as drawn (its stops at x/255); the key in units of 1/255, colours in
    // 8 bits as they are drawn and mixed ([TempScale.mix]).
    val tops = FloatArray(paints.size)
    val feet = FloatArray(paints.size)
    val key = ArrayList<Long>(paints.size + 4)
    paints.forEachIndexed { i, p ->
      tops[i] = p.at(top, h)
      feet[i] = p.at(foot, h)
      key += (p.colour.toArgb().toLong() and 0xFFFFFFFFL) shl 16 or (Math.round(tops[i] * 255).toLong() shl 8) or Math.round(feet[i] * 255).toLong()
    }
    val overs = if (sets.isEmpty()) listOf(emptyList()) else sets.map { s -> s.filter { it.second > 0 } }
    for (o in overs) {
      key += -1L // between the sets
      for ((c, a) in o) key += (c.toArgb().toLong() and 0xFFFFFFFFL) shl 8 or Math.round(a * 255).toLong()
    }
    val k = GlowKey(grounds, base.toArgb(), key)
    synchronized(GLOW_INKS) { GLOW_INKS[k] }?.let { return it }
    val gs = ArrayList<Color>(grounds.size * paints.size * overs.size * 2)
    for (g in grounds) for (i in paints.indices) for (over in overs) for (a in floatArrayOf(tops[i], feet[i])) {
      var under = TempScale.mix(g, paints[i].colour, a.toDouble())
      for ((c, o) in over) under = TempScale.mix(under, c, o.toDouble())
      gs += under
    }
    val ink = TempScale.readableOn(base, gs, 4.55) // 4.55: the grounds are worked out to the unit of each channel, as the page draws them
    synchronized(GLOW_INKS) { GLOW_INKS[k] = ink }
    return ink
  }

  /**
   * The colour of a temperature [t] written on a column of the strips, its glow by [sun] and [day] ([glowPaint]), the middle of
   * the figure [y] px down a column [h] px tall ([tempOnGlow]).
   */
  fun columnInk(t: Double, sun: Double?, day: Boolean, y: Float, h: Float): Color = tempOnGlow(t, glowPaint(sun, day), y, h)

  /** [columnInk] for a figure written on its [baseline] (the frise of the widgets), its digits standing 0.36 of their [size] over it. */
  fun baselineInk(t: Double, sun: Double?, day: Boolean, baseline: Float, size: Float, h: Float): Color = columnInk(t, sun, day, baseline - size * 0.36f, h)

  /** The key of an ink of [tempOnGlow]: the grounds, the colour of the degree, the paints and the layers over them, in 8 bits. */
  private data class GlowKey(val grounds: List<Color>, val base: Int, val rest: List<Long>)

  companion object {
    /**
     * The inks of [tempOnGlow], worked out once each: the last 1024 used (a board writes a few dozen figures; the glow of a column
     * goes by its share of sun, so the keys are many over time, and a map without a bound grew without end in the tests).
     */
    private const val GLOW_INKS_MOST = 1024
    private val GLOW_INKS =
      object : LinkedHashMap<GlowKey, Color>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<GlowKey, Color>?): Boolean = size > GLOW_INKS_MOST
      }

    /** How many inks of [tempOnGlow] are kept (for the tests). */
    internal fun glowInksKept(): Int = synchronized(GLOW_INKS) { GLOW_INKS.size }

    /** The last palette of the boards and the palette of the app it was made from ([current]). */
    @Volatile private var lastCurrent: Pair<AppPalette, BoardPalette>? = null

    /**
     * The palette of the boards in the theme of the app (« Couleurs de l'appli »): [Light] over a light theme, else [Dark];
     * with the accent of Material You when it is chosen, on the grounds of the theme ([AppPalette.grounds]). Its faintest text
     * [t4] made to read at 4.5:1 on those grounds ([onGrounds]). The drawn sky keeps [Dark] on the sky itself, as the card.
     */
    val current: BoardPalette
      get() {
        val p = VigieColors.palette
        lastCurrent?.let { (from, board) -> if (from === p) return board }
        val base = (if (p.light) Light else Dark).onGrounds(p.grounds)
        val over = listOf(p.sheet, TempScale.over(p.bar, p.skyTop), TempScale.over(p.bar, p.skyBottom))
        val board = base.copy(accent = p.boardAccent ?: base.accent, choiceGrounds = over)
        lastCurrent = p to board
        return board
      }

    /**
     * This palette on [grounds], its faintest text [t4] lightened (or darkened) by steps of 5 % until it reads at 4.5:1 on each
     * ([TempScale.readableOn]): the card's `#7d8b9b` read 3.3:1 at worst on the card of « Ciel » (the review of 2026-12-20), and
     * the credits, units and notes of the pages are written in it. Unchanged where it reads already (the card's own grounds).
     */
    internal fun BoardPalette.onGrounds(grounds: List<Color>): BoardPalette = copy(grounds = grounds, t4 = TempScale.readableOn(t4, grounds))

    private fun c(hex: Long) = Color(0xFF000000 or hex)

    val Dark =
      BoardPalette(
        text = c(0xF4F7FA),
        t2 = c(0xCBD5DF),
        t3 = c(0xA3B1C0),
        t4 = c(0x7D8B9B),
        rule = c(0x2C3947),
        accent = c(0x3DDC97),
        onPill = c(0x10151C),
        green = c(0x6FE3B0),
        yellow = c(0xFFD25C),
        orange = c(0xFFA24D),
        red = c(0xFF6B5E),
        wind = c(0x7FD1FF),
        rain = c(0x58B4FF),
        rainLight = c(0x7FD1FF),
        rainHeavy = c(0x3A8CF0),
        theme = TempScale.Theme.Dark,
        glowNight = c(0x6F8FE0),
        glowCloud = c(0xA9B6C4),
        glowSun = c(0xFFC94A),
        glowStrength = 1f,
        hollow = c(0x3A4654),
        iconRoles =
          mapOf(
            "vs" to c(0xFFC83D),
            "vl" to c(0xEFE9CF),
            "vn" to c(0xE3EAF2),
            "vm" to c(0x8F9DB2),
            "ve" to c(0x58B4FF),
            "vg" to c(0xFFFFFF),
            "vx" to c(0xFFD93D),
            "vb" to c(0xAAB6C4),
          ),
      )

    /** The light theme of the card (`PALETTES.light`), for « Clair » and Material You in light. */
    val Light =
      BoardPalette(
        text = c(0x12171C),
        t2 = c(0x37424E),
        t3 = c(0x4F5C6A),
        t4 = c(0x5F6B78),
        rule = c(0xD5DBE2),
        accent = c(0x0E8F5F),
        onPill = c(0xFFFFFF),
        green = c(0x1B8A5A),
        yellow = c(0x8A6400),
        orange = c(0xB45309),
        red = c(0xC22F2F),
        wind = c(0x0F78B0),
        rain = c(0x1E78D6),
        rainLight = c(0x4A9BE8),
        rainHeavy = c(0x155DB0),
        theme = TempScale.Theme.Light,
        glowNight = c(0x4A68C4),
        glowCloud = c(0x8C9AAA),
        glowSun = c(0xF0B400),
        glowStrength = 0.8f,
        hollow = c(0xC9D1DA),
        iconRoles =
          mapOf(
            "vs" to c(0xF2A900),
            "vl" to c(0xB9A642),
            "vn" to c(0xB8C3CF),
            "vm" to c(0x7D8B9B),
            "ve" to c(0x1E78D6),
            "vg" to c(0x7FA6CC),
            "vx" to c(0xE0A800),
            "vb" to c(0x8C99A8),
          ),
        violet = c(0x7C3AED),
        night = c(0x12171C).copy(alpha = 0.07f),
      )
  }
}

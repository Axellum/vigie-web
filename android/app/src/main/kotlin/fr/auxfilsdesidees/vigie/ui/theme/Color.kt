package fr.auxfilsdesidees.vigie.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * The colours of one theme of the app, read by every page through [VigieColors]. [ink] is the colour of the light veils of a
 * page (white over a dark theme, the text's over the light one); [track] that of a switch turned off; [boardAccent] the
 * accent of the boards of the Accueil when the theme has its own (Material You), else the board's green.
 */
@Immutable
class AppPalette(
  val skyTop: Color,
  val skyBottom: Color,
  val glass: Color,
  val glassBorder: Color,
  val bar: Color,
  val sheet: Color,
  val text: Color,
  val text2: Color,
  val text3: Color,
  val rule: Color,
  val accent: Color,
  val warning: Color,
  val onPill: Color,
  val good: Color,
  val possible: Color,
  val orange: Color,
  val poor: Color,
  val wind: Color,
  val rain: Color,
  val rainLight: Color,
  val rainHeavy: Color,
  val water: Color,
  val ink: Color,
  val track: Color,
  val light: Boolean,
  val boardAccent: Color? = null,
) {
  /** The theme of the temperatures' colours on [TempScale]. */
  val tempTheme: TempScale.Theme get() = if (light) TempScale.Theme.Light else TempScale.Theme.Dark

  /** The opaque grounds of the pages: the glass of a card over the two ends of the sky (its top and its foot). */
  val grounds: List<Color> by lazy { listOf(TempScale.over(glass, skyTop), TempScale.over(glass, skyBottom)) }

  /** The colours of the temperature on [grounds]. */
  internal val temps: TempScale.Table by lazy { TempScale.table(tempTheme, grounds) }

  companion object {
    /**
     * « Ciel Vigie », the charter's « Ciel » (values copied from Meridien's `visuel_themes.hpp`): a sky gradient, dark glass
     * cards, one colour per meaning, never a colour alone (always a word with it). The default, and the widgets' one.
     */
    val Sky =
      AppPalette(
        skyTop = Color(0xFF123F7D),
        skyBottom = Color(0xFF2A5A8F),
        // Glass: #0A1220 at 44 % over the sky, with a 1.5 dp border of white at 8 %.
        glass = Color(0x700A1220),
        glassBorder = Color(0x14FFFFFF),
        bar = Color(0xE60A1220),
        sheet = Color(0xFF14243A),
        text = Color(0xFFF6F8FB),
        text2 = Color(0xFFD3DCE6),
        text3 = Color(0xFFB4C2D2),
        rule = Color(0xFF5E738C),
        accent = Color(0xFFFFC857),
        warning = Color(0xFFFFCF66),
        onPill = Color(0xFF10151C),
        good = Color(0xFF7FE0A8),
        possible = Color(0xFFFFD25C),
        orange = Color(0xFFFFA24D),
        poor = Color(0xFFFF9A90),
        wind = Color(0xFF8FD6FF),
        rain = Color(0xFF5CB8FF),
        // Rain bars by intensity, as the Tab5: under 1 mm, under 3 mm, more.
        rainLight = Color(0xFF8FD6FF),
        rainHeavy = Color(0xFF3A8CF0),
        water = Color(0xFF62BCFF),
        ink = Color.White,
        track = Color(0xFF46586C),
        light = false,
      )

    /** « Nuit »: the dark glass of the widgets, a blue black, soft at night and for the battery of an OLED screen. */
    val Night =
      Sky.with(
        skyTop = Color(0xFF0A1220),
        skyBottom = Color(0xFF132030),
        glass = Color(0x0FFFFFFF),
        glassBorder = Color(0x1CFFFFFF),
        bar = Color(0xF2070D18),
        sheet = Color(0xFF111C2B),
      )

    /** « Clair »: the light glass of the widgets in the colours of the light theme of the Home Assistant card, for full sun. */
    val Light =
      AppPalette(
        skyTop = Color(0xFFECF3FA),
        skyBottom = Color(0xFFFFFFFF),
        glass = Color(0xEBFFFFFF),
        glassBorder = Color(0xFFD5DBE2),
        bar = Color(0xF2F4F7FB),
        sheet = Color(0xFFF4F7FB),
        text = Color(0xFF12171C),
        text2 = Color(0xFF37424E),
        text3 = Color(0xFF4F5C6A),
        rule = Color(0xFF8C99A8),
        accent = Color(0xFF1256A3),
        warning = Color(0xFF8A6400),
        onPill = Color(0xFFFFFFFF),
        good = Color(0xFF1B8A5A),
        possible = Color(0xFF8A6400),
        orange = Color(0xFFB45309),
        poor = Color(0xFFC22F2F),
        wind = Color(0xFF0F78B0),
        rain = Color(0xFF1E78D6),
        rainLight = Color(0xFF4A9BE8),
        rainHeavy = Color(0xFF155DB0),
        water = Color(0xFF1E78D6),
        ink = Color(0xFF12171C),
        track = Color(0xFFC9D1DA),
        light = true,
      )

    /**
     * « Material You »: the colours of the phone's wallpaper ([scheme], Android 12 and later), light or dark; the colours of a
     * meaning (warnings, rain, temperatures) stay those of « Nuit » or « Clair », so that they keep their sense.
     */
    fun you(scheme: ColorScheme, light: Boolean): AppPalette {
      val base = if (light) Light else Night
      return base.with(
        skyTop = scheme.surface,
        skyBottom = scheme.surfaceContainer,
        glass = if (light) scheme.surfaceContainerLowest.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.05f),
        glassBorder = scheme.primary.copy(alpha = 0.22f),
        bar = scheme.surfaceContainerHigh.copy(alpha = 0.95f),
        sheet = scheme.surfaceContainerHigh,
        text = scheme.onSurface,
        text2 = scheme.onSurfaceVariant,
        text3 = lerp(scheme.onSurfaceVariant, scheme.surface, 0.18f),
        rule = scheme.outline,
        accent = scheme.primary,
        onPill = scheme.onPrimary,
        ink = scheme.onSurface,
        track = scheme.surfaceContainerHighest,
        boardAccent = scheme.primary,
      )
    }
  }

  /** This palette with its surfaces and its chrome changed; the colours of a meaning kept. */
  fun with(
    skyTop: Color = this.skyTop,
    skyBottom: Color = this.skyBottom,
    glass: Color = this.glass,
    glassBorder: Color = this.glassBorder,
    bar: Color = this.bar,
    sheet: Color = this.sheet,
    text: Color = this.text,
    text2: Color = this.text2,
    text3: Color = this.text3,
    rule: Color = this.rule,
    accent: Color = this.accent,
    onPill: Color = this.onPill,
    ink: Color = this.ink,
    track: Color = this.track,
    boardAccent: Color? = this.boardAccent,
  ): AppPalette =
    AppPalette(
      skyTop, skyBottom, glass, glassBorder, bar, sheet, text, text2, text3, rule, accent, warning, onPill, good, possible,
      orange, poor, wind, rain, rainLight, rainHeavy, water, ink, track, light, boardAccent,
    )
}

/**
 * The colours of the theme chosen (« Couleurs de l'appli »): every page reads them here, and redraws when the theme changes
 * ([palette] is a state of Compose, set by [VigieTheme]). The widgets and the notifications keep « Ciel Vigie »
 * ([AppPalette.Sky]): they have their own style.
 */
object VigieColors {
  var palette: AppPalette by mutableStateOf(AppPalette.Sky)

  /** True for a light theme (« Clair », Material You in light): dark text, dark icons in the system's bars. */
  val light: Boolean get() = palette.light

  val SkyTop: Color get() = palette.skyTop
  val SkyBottom: Color get() = palette.skyBottom
  val Glass: Color get() = palette.glass
  val GlassBorder: Color get() = palette.glassBorder
  val Bar: Color get() = palette.bar
  val Sheet: Color get() = palette.sheet

  val Text: Color get() = palette.text
  val Text2: Color get() = palette.text2
  val Text3: Color get() = palette.text3
  val Rule: Color get() = palette.rule
  val Accent: Color get() = palette.accent
  val Warning: Color get() = palette.warning
  val OnPill: Color get() = palette.onPill
  val Ink: Color get() = palette.ink
  val Track: Color get() = palette.track

  val Good: Color get() = palette.good
  val Possible: Color get() = palette.possible
  val Orange: Color get() = palette.orange
  val Poor: Color get() = palette.poor

  val Wind: Color get() = palette.wind
  val Rain: Color get() = palette.rain
  val RainLight: Color get() = palette.rainLight
  val RainHeavy: Color get() = palette.rainHeavy
  val Water: Color get() = palette.water

  /** Colour of an official warning level; the word is always written with it. */
  fun warning(level: String?): Color =
    when (level) {
      "GREEN" -> Good
      "YELLOW" -> Possible
      "ORANGE" -> Orange
      "RED" -> Poor
      else -> Rule
    }

  /** Verdict colour; an unknown verdict takes the rule colour, never a verdict colour. */
  fun verdict(v: String?): Color =
    when (v) {
      "good" -> Good
      "possible" -> Possible
      "poor" -> Poor
      else -> Rule
    }

  /** The colour of a temperature as written with [digits] decimals ([TempScale]), on the grounds of the theme chosen; [Text] without one. */
  fun temperature(c: Double?, digits: Int = 0): Color = if (c == null) Text else palette.temps.of(c, digits)
}

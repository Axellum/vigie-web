package fr.auxfilsdesidees.vigie.widget

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import fr.auxfilsdesidees.vigie.ui.theme.AppPalette
import fr.auxfilsdesidees.vigie.ui.theme.TempScale
import kotlin.math.roundToInt

/**
 * Visual style of a home-screen widget, chosen per widget instance.
 * Five styles cover every wallpaper: translucent dark glass, fully transparent (with subtle text shadow),
 * translucent light glass, Vigie's signature sky gradient, and dynamic Material You system colors on Android 12+.
 */
enum class WidgetStyle(val key: String) {
  GlassDark("glass_dark"),
  Transparent("transparent"),
  GlassLight("glass_light"),
  Sky("sky"),
  System("system");

  companion object {
    fun of(key: String?): WidgetStyle = entries.firstOrNull { it.key == key } ?: GlassDark
  }
}

/** Quick-access destinations offered as widget shortcuts (configurable or auto-selected by context). */
enum class WidgetShortcut(val key: String) {
  Beaches("beaches"),
  Mountain("mountain"),
  Routes("routes"),
  Map("map"),
  Alerts("alerts");

  companion object {
    val DEFAULT_ORDER = listOf(Beaches, Mountain, Routes, Map)

    fun of(key: String?): WidgetShortcut? = entries.firstOrNull { it.key == key }

    fun decodeList(raw: String?): List<WidgetShortcut> {
      if (raw.isNullOrBlank()) return DEFAULT_ORDER
      val parsed = raw.split(',').mapNotNull { of(it.trim()) }.distinct()
      return parsed.ifEmpty { DEFAULT_ORDER }
    }

    fun encodeList(list: List<WidgetShortcut>): String = list.distinct().joinToString(",") { it.key }
  }
}

/** Per-widget appearance settings stored in Glance DataStore preferences. */
data class WidgetAppearance(
  val style: WidgetStyle = WidgetStyle.GlassDark,
  val opacityPct: Int = DEFAULT_OPACITY_PCT,
) {
  /** Clamped background opacity in 0..95; Transparent style always renders at 0 %. */
  val effectiveOpacityPct: Int
    get() = if (style == WidgetStyle.Transparent) 0 else opacityPct.coerceIn(0, MAX_OPACITY_PCT)

  val alpha: Float
    get() = effectiveOpacityPct / 100f

  /** Light-on-transparent widgets add a subtle drop shadow so text stays readable over bright wallpapers. */
  fun usesTextShadow(lightSurface: Boolean): Boolean =
    style == WidgetStyle.Transparent || (!lightSurface && effectiveOpacityPct < SHADOW_BELOW_PCT)

  companion object {
    const val DEFAULT_OPACITY_PCT = 50
    const val MAX_OPACITY_PCT = 95
    const val SHADOW_BELOW_PCT = 28

    fun clampOpacity(pct: Int?): Int = (pct ?: DEFAULT_OPACITY_PCT).coerceIn(0, MAX_OPACITY_PCT)
  }
}

/** Per-widget shortcut configuration: automatic context selection or explicit user picks. */
data class ShortcutConfig(
  val enabled: Boolean = true,
  val auto: Boolean = true,
  val selected: List<WidgetShortcut> = WidgetShortcut.DEFAULT_ORDER,
) {
  /**
   * Resolves up to [limit] shortcuts for a widget.
   * In automatic mode, puts relevant destinations first based on the place's spots, nearby beaches/ski areas,
   * and saved regular routes, then fills remaining slots in a stable order.
   */
  fun resolve(
    limit: Int,
    hasSpots: Boolean = false,
    hasNearBeach: Boolean = false,
    hasNearSki: Boolean = false,
    hasSavedRoutes: Boolean = false,
    hasAlerts: Boolean = false,
  ): List<WidgetShortcut> {
    if (!enabled || limit <= 0) return emptyList()
    if (!auto) return selected.distinct().take(limit)
    val prioritized = ArrayList<WidgetShortcut>(limit + 2)
    if (hasSpots || hasNearBeach) prioritized += WidgetShortcut.Beaches
    if (hasNearSki) prioritized += WidgetShortcut.Mountain
    if (hasSavedRoutes) prioritized += WidgetShortcut.Routes
    if (hasAlerts) prioritized += WidgetShortcut.Alerts
    for (fallback in WidgetShortcut.DEFAULT_ORDER) {
      if (fallback !in prioritized) prioritized += fallback
    }
    return prioritized.take(limit)
  }
}

/** Shared Glance preference keys used across all Vigie home-screen widgets. */
object WidgetPrefs {
  val STYLE = stringPreferencesKey("style")
  val OPACITY = intPreferencesKey("opacity")
  val SHOW_SHORTCUTS = booleanPreferencesKey("show_shortcuts")
  val SHORTCUTS_AUTO = booleanPreferencesKey("shortcuts_auto")
  val SHORTCUTS_LIST = stringPreferencesKey("shortcuts_list")
  val PAGE = intPreferencesKey("page")

  fun appearance(prefs: Preferences): WidgetAppearance =
    WidgetAppearance(
      style = WidgetStyle.of(prefs[STYLE]),
      opacityPct = WidgetAppearance.clampOpacity(prefs[OPACITY]),
    )

  fun shortcuts(prefs: Preferences): ShortcutConfig =
    ShortcutConfig(
      enabled = prefs[SHOW_SHORTCUTS] ?: true,
      auto = prefs[SHORTCUTS_AUTO] ?: true,
      selected = WidgetShortcut.decodeList(prefs[SHORTCUTS_LIST]),
    )

  fun page(prefs: Preferences, count: Int): Int =
    if (count <= 0) 0 else Math.floorMod(prefs[PAGE] ?: 0, count)
}

/** Resolved color tokens for rendering a widget surface and its native Glance/RemoteViews content. */
data class WidgetColors(
  val isLight: Boolean,
  val surfaceTop: Color,
  val surfaceBottom: Color,
  val border: Color,
  val text: Color,
  val textSecondary: Color,
  val textMuted: Color,
  val chipBg: Color,
  val chipBorder: Color,
  val chipText: Color,
  val divider: Color,
  val dotActive: Color,
  val dotInactive: Color,
  val accent: Color,
  val rain: Color,
  val rainLight: Color,
  val rainHeavy: Color,
  val good: Color,
  val yellow: Color,
  val orange: Color,
  val red: Color,
  val hollow: Color,
  val useShadow: Boolean,
) {
  /**
   * The grounds of the widget's temperatures: its two surfaces as they are at full opacity (the wallpaper under a translucent
   * widget is not known; under [WidgetAppearance.SHADOW_BELOW_PCT] a dark widget's text gets a shadow instead).
   */
  val grounds: List<Color> by lazy {
    val s = listOf(surfaceTop, surfaceBottom).filter { it.alpha > 0f }.map { it.copy(alpha = 1f) }
    s.ifEmpty { TempScale.CARD_GROUNDS.getValue(if (isLight) TempScale.Theme.Light else TempScale.Theme.Dark) }
  }

  /** The colour of a temperature as written with [digits] decimals ([TempScale]), readable on the widget's [grounds]; [text] without one. */
  fun temperature(c: Double?, digits: Int = 0): Color =
    if (c == null) text else TempScale.table(if (isLight) TempScale.Theme.Light else TempScale.Theme.Dark, grounds).of(c, digits)

  private val board: BoardPalette by lazy { boardPalette() }

  /** The colour of the bar of a rain rate in mm/h, on the one scale of the rain, as the app's ([BoardPalette.rainOf]). */
  fun rainOf(mmH: Double): Color = board.rainOf(mmH)

  /** The same as a figure is written on the widget ([BoardPalette.rainInk]). */
  fun rainInk(mmH: Double): Color = board.rainInk(mmH)

  /** Color for a semantic tone key (`red`, `orange`, `yellow`, `rain`, `green`, `route`, `neutral`, or a step of the wind, `wind1` to `wind6`). */
  fun tone(name: String): Color =
    when (name) {
      "red" -> red
      "orange" -> orange
      "yellow" -> yellow
      "rain" -> rain
      "green" -> good
      "route" -> accent
      else -> board.windStep(name) ?: textSecondary
    }

  /** Soft banner background matching a semantic tone. */
  fun bannerBg(toneName: String): Color {
    if (useShadow) return Color(0x780A1220)
    val base =
      when (toneName) {
        "red" -> red
        "orange" -> orange
        "yellow" -> yellow
        "rain" -> rain
        "green" -> good
        "route" -> accent
        else -> board.windStep(toneName) ?: if (isLight) Color(0xFF0F172A) else Color.White
      }
    val alpha =
      when (toneName) {
        "red", "orange" -> if (isLight) 0.16f else 0.24f
        "rain", "yellow", "route" -> if (isLight) 0.13f else 0.18f
        "green" -> if (isLight) 0.11f else 0.14f
        "neutral" -> if (isLight) 0.06f else 0.08f
        else -> if (isLight) 0.13f else 0.18f
      }
    return base.copy(alpha = alpha)
  }

  fun bannerBorder(toneName: String): Color {
    val base =
      when (toneName) {
        "red" -> red
        "orange" -> orange
        "yellow" -> yellow
        "rain" -> rain
        "green" -> good
        "route" -> accent
        else -> board.windStep(toneName) ?: if (isLight) Color(0xFF0F172A) else Color.White
      }
    val alpha = if (toneName == "neutral") 0.14f else if (isLight) 0.42f else 0.48f
    return base.copy(alpha = alpha)
  }

  /** Corresponding [BoardPalette] used when drawing the vector weather icon or card art over this widget surface. */
  internal fun boardPalette(): BoardPalette =
    if (!isLight) {
      BoardPalette.Dark.copy(grounds = grounds)
    } else {
      BoardPalette(
        text = text,
        t2 = textSecondary,
        t3 = textMuted,
        t4 = Color(0xFF64748B),
        rule = Color(0x240F172A),
        accent = Color(0xFF0E7A4E),
        onPill = Color.White,
        green = good,
        yellow = yellow,
        orange = orange,
        red = red,
        wind = Color(0xFF0E7490),
        rain = rain,
        rainLight = rainLight,
        rainHeavy = rainHeavy,
        theme = TempScale.Theme.Light,
        grounds = grounds,
        glowNight = Color(0xFF4F6CC0),
        glowCloud = Color(0xFF8396AA),
        glowSun = Color(0xFFE09F1F),
        glowStrength = 0.72f,
        hollow = hollow,
        iconRoles =
          mapOf(
            "vs" to Color(0xFFE09B18),
            "vl" to Color(0xFF5B6B82),
            "vn" to Color(0xFF6B7E94),
            "vm" to Color(0xFF475569),
            "ve" to Color(0xFF1A7FD6),
            "vg" to Color(0xFF334155),
            "vx" to Color(0xFFD97706),
            "vb" to Color(0xFF64748B),
          ),
        night = Color(0xFF12171C).copy(alpha = 0.07f),
      )
    }

  companion object {
    /** Resolves widget colors from Android context (reading night mode and Android 12+ Material You palette). */
    fun resolve(context: Context, appearance: WidgetAppearance): WidgetColors {
      val nightMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
      val systemDark = nightMode != Configuration.UI_MODE_NIGHT_NO
      var dynSurface: Color? = null
      var dynAccent: Color? = null
      var dynOnSurface: Color? = null
      if (appearance.style == WidgetStyle.System && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val surfaceRes = if (systemDark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_50
        val accentRes = if (systemDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
        val onSurfaceRes = if (systemDark) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900
        dynSurface = Color(context.getColor(surfaceRes))
        dynAccent = Color(context.getColor(accentRes))
        dynOnSurface = Color(context.getColor(onSurfaceRes))
      }
      return resolve(appearance, systemDark, dynSurface, dynAccent, dynOnSurface)
    }

    /** Pure JVM resolver for all 5 styles and any opacity level (unit tested). */
    fun resolve(
      appearance: WidgetAppearance,
      systemDark: Boolean = true,
      dynamicSurface: Color? = null,
      dynamicAccent: Color? = null,
      dynamicOnSurface: Color? = null,
    ): WidgetColors {
      val a = appearance.alpha
      val isLight =
        when (appearance.style) {
          WidgetStyle.GlassLight -> true
          WidgetStyle.System -> !systemDark
          else -> false
        }
      val useShadow = appearance.usesTextShadow(isLight)

      return when (appearance.style) {
        WidgetStyle.Transparent ->
          darkTokens(
            surfaceTop = Color.Transparent,
            surfaceBottom = Color.Transparent,
            border = Color.Transparent,
            chipBg = Color(0x6E0A1220),
            chipBorder = Color(0x2EFFFFFF),
            accent = AppPalette.Sky.accent,
            useShadow = true,
          )

        WidgetStyle.GlassDark ->
          darkTokens(
            surfaceTop = Color(0xFF132030).copy(alpha = minOf(0.96f, a + 0.08f)),
            surfaceBottom = Color(0xFF0A1220).copy(alpha = a),
            border = Color.White.copy(alpha = if (a < 0.04f) 0f else maxOf(0.11f, a * 0.24f)),
            chipBg = Color.White.copy(alpha = if (useShadow) 0.16f else 0.10f),
            chipBorder = Color.White.copy(alpha = 0.14f),
            accent = AppPalette.Sky.accent,
            useShadow = useShadow,
          )

        WidgetStyle.GlassLight ->
          lightTokens(
            surfaceTop = Color(0xFFFFFFFF).copy(alpha = minOf(0.97f, a + 0.12f)),
            surfaceBottom = Color(0xFFECF3FA).copy(alpha = a),
            border = Color.White.copy(alpha = if (a < 0.04f) 0f else minOf(0.85f, a + 0.22f)),
            accent = Color(0xFF1256A3),
            text = Color(0xFF0F172A),
          )

        WidgetStyle.Sky ->
          darkTokens(
            surfaceTop = AppPalette.Sky.skyTop.copy(alpha = minOf(0.97f, a + 0.12f)),
            surfaceBottom = AppPalette.Sky.skyBottom.copy(alpha = a),
            border = Color.White.copy(alpha = if (a < 0.04f) 0f else maxOf(0.14f, a * 0.28f)),
            chipBg = Color(0xFF0A1220).copy(alpha = 0.28f),
            chipBorder = Color.White.copy(alpha = 0.18f),
            accent = AppPalette.Sky.accent,
            useShadow = useShadow,
          )

        WidgetStyle.System -> {
          val surf = dynamicSurface ?: if (systemDark) Color(0xFF1B1E24) else Color(0xFFF5F7FA)
          val acc = dynamicAccent ?: if (systemDark) Color(0xFF9AC8FF) else Color(0xFF1B5FA7)
          val onSurf = dynamicOnSurface ?: if (systemDark) Color(0xFFF4F7FA) else Color(0xFF12161C)
          if (systemDark) {
            darkTokens(
              surfaceTop = lerp(surf, Color.White, 0.06f).copy(alpha = minOf(0.96f, a + 0.08f)),
              surfaceBottom = surf.copy(alpha = a),
              border = acc.copy(alpha = if (a < 0.04f) 0f else maxOf(0.16f, a * 0.30f)),
              chipBg = acc.copy(alpha = 0.15f),
              chipBorder = acc.copy(alpha = 0.24f),
              accent = acc,
              text = onSurf,
              useShadow = useShadow,
            )
          } else {
            lightTokens(
              surfaceTop = lerp(surf, Color.White, 0.35f).copy(alpha = minOf(0.97f, a + 0.10f)),
              surfaceBottom = surf.copy(alpha = a),
              border = acc.copy(alpha = if (a < 0.04f) 0f else maxOf(0.18f, a * 0.32f)),
              accent = acc,
              text = onSurf,
            )
          }
        }
      }
    }

    private fun darkTokens(
      surfaceTop: Color,
      surfaceBottom: Color,
      border: Color,
      chipBg: Color,
      chipBorder: Color,
      accent: Color,
      text: Color = Color(0xFFF4F7FA),
      useShadow: Boolean,
    ) =
      WidgetColors(
        isLight = false,
        surfaceTop = surfaceTop,
        surfaceBottom = surfaceBottom,
        border = border,
        text = text,
        textSecondary = Color(0xFFD2DCE6),
        textMuted = Color(0xFFA6B5C6),
        chipBg = chipBg,
        chipBorder = chipBorder,
        chipText = text,
        divider = Color.White.copy(alpha = 0.14f),
        dotActive = accent,
        dotInactive = Color.White.copy(alpha = 0.32f),
        accent = accent,
        rain = Color(0xFF58B4FF),
        rainLight = Color(0xFF8FD6FF),
        rainHeavy = Color(0xFF3A8CF0),
        good = Color(0xFF6FE3B0),
        yellow = Color(0xFFFFD25C),
        orange = Color(0xFFFFA24D),
        red = Color(0xFFFF6B5E),
        hollow = Color.White.copy(alpha = 0.22f),
        useShadow = useShadow,
      )

    private fun lightTokens(
      surfaceTop: Color,
      surfaceBottom: Color,
      border: Color,
      accent: Color,
      text: Color,
    ) =
      WidgetColors(
        isLight = true,
        surfaceTop = surfaceTop,
        surfaceBottom = surfaceBottom,
        border = border,
        text = text,
        textSecondary = Color(0xFF334155),
        textMuted = Color(0xFF526378),
        chipBg = Color(0xFF0F172A).copy(alpha = 0.08f),
        chipBorder = Color(0xFF0F172A).copy(alpha = 0.12f),
        chipText = text,
        divider = Color(0xFF0F172A).copy(alpha = 0.12f),
        dotActive = accent,
        dotInactive = Color(0xFF0F172A).copy(alpha = 0.26f),
        accent = accent,
        rain = Color(0xFF1976D2),
        rainLight = Color(0xFF3B93E8),
        rainHeavy = Color(0xFF0D47A1),
        good = Color(0xFF0E7A4E),
        yellow = Color(0xFFB4690E),
        orange = Color(0xFFC85A0E),
        red = Color(0xFFC62828),
        hollow = Color(0xFF0F172A).copy(alpha = 0.16f),
        useShadow = false,
      )

    /** Returns an ARGB integer with the alpha channel multiplied by [factor]. */
    fun withAlpha(color: Color, factor: Float): Color = color.copy(alpha = (color.alpha * factor).coerceIn(0f, 1f))

    /** Rounds an opacity step (0..95) cleanly for display ("45 %"). */
    fun formatOpacity(pct: Int): String = "${((pct.coerceIn(0, WidgetAppearance.MAX_OPACITY_PCT) / 5f).roundToInt() * 5)} %"
  }
}

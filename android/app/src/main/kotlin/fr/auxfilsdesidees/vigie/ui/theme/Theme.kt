package fr.auxfilsdesidees.vigie.ui.theme

import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.core.view.WindowCompat
import fr.auxfilsdesidees.vigie.data.AppColorsStore
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.AppTheme
import fr.auxfilsdesidees.vigie.ui.Comfort
import fr.auxfilsdesidees.vigie.ui.Motion
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.ui.board.FamilyIcons
import fr.auxfilsdesidees.vigie.ui.board.IconCertainty

/**
 * The theme chosen in « Couleurs de l'appli » ([AppColorsStore]): its palette for every page ([VigieColors]), the colours of
 * the components of Material and the icons of the system's bars, dark over a light theme. A change applies at once.
 */
@Composable
fun VigieTheme(content: @Composable () -> Unit) {
  val context = LocalContext.current
  val chosen by AppColorsStore.of(context).colors.collectAsStateWithLifecycle()
  val systemDark = isSystemInDarkTheme()
  val light = chosen.light(systemDark)
  val scheme = remember(chosen.theme, light) { schemeOf(context, chosen.theme, light) }
  // Set before the pages are composed, so that they read the theme of this frame (the theme is the root of the content).
  remember(chosen.theme, light, scheme) { paletteOf(chosen.theme, light, scheme).also { VigieColors.palette = it } }
  val settings by AppSettingsStore.of(context).settings.collectAsStateWithLifecycle()
  remember(settings) {
    settings.also {
      FamilyIcons.style = it.icons
      IconCertainty.shown = it.iconCertainty
      Motion.off = it.still
      Units.follow(it)
    }
  }
  LaunchedEffect(light) {
    val transparent = Color.Transparent.toArgb()
    val style = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
    context.findActivity()?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    StatusInks.apply(context.findActivity())
  }
  MaterialTheme(colorScheme = scheme, typography = Typography) { Comfort(settings.text, settings.room, content) }
}

/** The pages on screen that want the clock and the icons of the phone in an ink of their own: the last one opened has it, whichever leaves first. */
internal object StatusInks {
  class Ink(var dark: Boolean, val of: Any? = null)

  private val open = ArrayList<Ink>()

  /** The ink of the bar now: that of the last page opened with one in the same window ([of]: its activity), else the theme's. */
  fun dark(light: Boolean, of: Any? = null): Boolean = open.lastOrNull { it.of === of }?.dark ?: light

  fun add(ink: Ink) {
    open += ink
  }

  fun remove(ink: Ink) {
    open -= ink
  }

  fun apply(activity: ComponentActivity?) {
    val window = activity?.window ?: return
    WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = dark(VigieColors.light, activity)
  }
}

/** The clock and the icons of the phone [dark], or white, as long as this page is there, whatever the theme. */
@Composable
internal fun StatusBarInk(dark: Boolean) {
  val activity = LocalContext.current.findActivity()
  val ink = remember(activity) { StatusInks.Ink(dark, activity) }
  DisposableEffect(ink) {
    StatusInks.add(ink)
    onDispose {
      StatusInks.remove(ink)
      StatusInks.apply(activity)
    }
  }
  DisposableEffect(ink, dark) {
    ink.dark = dark
    StatusInks.apply(activity)
    onDispose {}
  }
}

/** The palette of [theme]: fixed for « Ciel Vigie », « Nuit » and « Clair », taken from [scheme] for Material You. */
fun paletteOf(theme: AppTheme, light: Boolean, scheme: ColorScheme): AppPalette =
  when (theme) {
    AppTheme.Sky -> AppPalette.Sky
    AppTheme.Night -> AppPalette.Night
    AppTheme.Light -> AppPalette.Light
    AppTheme.You -> AppPalette.you(scheme, light)
  }

/** The palette [theme] would give, for its picture in « Couleurs de l'appli ». */
fun previewPalette(context: Context, theme: AppTheme, light: Boolean): AppPalette =
  paletteOf(theme, light, schemeOf(context, theme, light))

private fun schemeOf(context: Context, theme: AppTheme, light: Boolean): ColorScheme =
  when (theme) {
    AppTheme.Sky -> schemeOf(AppPalette.Sky)
    AppTheme.Night -> schemeOf(AppPalette.Night)
    AppTheme.Light -> schemeOf(AppPalette.Light)
    AppTheme.You ->
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (light) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
      } else if (light) YouLight else YouDark
  }

/** The components of Material in the colours of a fixed palette: the accent for what is chosen, the sky behind. */
private fun schemeOf(p: AppPalette): ColorScheme =
  if (p.light) {
    lightColorScheme(
      primary = p.accent,
      onPrimary = p.onPill,
      secondary = p.wind,
      background = p.skyTop,
      onBackground = p.text,
      surface = p.skyBottom,
      onSurface = p.text,
      onSurfaceVariant = p.text3,
      outline = p.rule,
      surfaceContainerLowest = Color(0xFFFFFFFF),
      surfaceContainerLow = Color(0xFFF7F9FC),
      surfaceContainer = Color(0xFFF1F4F8),
      surfaceContainerHigh = Color(0xFFEBEFF4),
      surfaceContainerHighest = Color(0xFFE4E9EF),
    )
  } else {
    darkColorScheme(
      primary = p.accent,
      onPrimary = p.onPill,
      secondary = p.wind,
      background = p.skyTop,
      onBackground = p.text,
      surface = p.skyTop,
      onSurface = p.text,
      onSurfaceVariant = p.text3,
      outline = p.rule,
    )
  }

/** Material You before Android 12 (no colours of the wallpaper): a water green, the example of the settings page. */
private val YouDark =
  darkColorScheme(
    primary = Color(0xFF7CD7C3),
    onPrimary = Color(0xFF00382F),
    secondary = Color(0xFFB1CCC4),
    background = Color(0xFF1A2321),
    onBackground = Color(0xFFDEE4E1),
    surface = Color(0xFF1A2321),
    onSurface = Color(0xFFDEE4E1),
    onSurfaceVariant = Color(0xFFBEC9C5),
    outline = Color(0xFF899390),
    surfaceContainerLowest = Color(0xFF0F1513),
    surfaceContainerLow = Color(0xFF171D1B),
    surfaceContainer = Color(0xFF1F2A28),
    surfaceContainerHigh = Color(0xFF2A3432),
    surfaceContainerHighest = Color(0xFF343F3D),
  )

private val YouLight =
  lightColorScheme(
    primary = Color(0xFF006B5D),
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF4A635D),
    background = Color(0xFFF5FBF8),
    onBackground = Color(0xFF171D1B),
    surface = Color(0xFFF5FBF8),
    onSurface = Color(0xFF171D1B),
    onSurfaceVariant = Color(0xFF3F4946),
    outline = Color(0xFF6F7976),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFEFF5F2),
    surfaceContainer = Color(0xFFE9EFEC),
    surfaceContainerHigh = Color(0xFFE3EAE7),
    surfaceContainerHighest = Color(0xFFDEE4E1),
  )

internal tailrec fun Context.findActivity(): ComponentActivity? =
  when (this) {
    is ComponentActivity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

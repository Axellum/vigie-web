package fr.auxfilsdesidees.vigie.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The themes of « Couleurs de l'appli »; [key] is how it is kept. */
enum class AppTheme(val key: String) {
  Sky("sky"),
  Night("night"),
  Light("light"),
  You("you");

  companion object {
    fun of(key: String?): AppTheme? = entries.firstOrNull { it.key == key }
  }
}

/** Light or dark for Material You: as the phone, or always one of them. */
enum class AppMode(val key: String) {
  System("system"),
  Light("light"),
  Dark("dark");

  companion object {
    fun of(key: String?): AppMode? = entries.firstOrNull { it.key == key }
  }
}

/** The colours chosen for the app: a theme, and for Material You light or dark. « Ciel Vigie » as the phone by default. */
data class AppColors(val theme: AppTheme = AppTheme.Sky, val mode: AppMode = AppMode.System) {
  /** Whether the theme is light, the phone being in dark mode or not ([systemDark]). */
  fun light(systemDark: Boolean): Boolean =
    when (theme) {
      AppTheme.Sky, AppTheme.Night -> false
      AppTheme.Light -> true
      AppTheme.You -> when (mode) {
        AppMode.System -> !systemDark
        AppMode.Light -> true
        AppMode.Dark -> false
      }
    }

  companion object {
    val DEFAULT = AppColors()

    /** « you:system »; anything else unknown gives the default, never an error. */
    fun encode(c: AppColors): String = "${c.theme.key}:${c.mode.key}"

    fun decode(s: String?): AppColors {
      val parts = s?.split(':') ?: return DEFAULT
      return AppColors(AppTheme.of(parts.getOrNull(0)) ?: DEFAULT.theme, AppMode.of(parts.getOrNull(1)) ?: DEFAULT.mode)
    }
  }
}

/** Where the colours are kept: the app's private preferences; [colors] follows every change at once. */
class AppColorsStore(private val kv: KeyValue) {
  private val state = MutableStateFlow(AppColors.decode(kv.read(KEY)))
  val colors: StateFlow<AppColors> = state.asStateFlow()

  fun set(colors: AppColors) {
    state.value = colors
    kv.write(KEY, AppColors.encode(colors))
  }

  companion object {
    private const val KEY = "app_colors"

    @Volatile private var shared: AppColorsStore? = null

    /** The one store of the app: every activity and the settings page see the same colours. */
    fun of(context: Context): AppColorsStore =
      shared ?: synchronized(this) { shared ?: AppColorsStore(AppData.settings(context)).also { shared = it } }
  }
}

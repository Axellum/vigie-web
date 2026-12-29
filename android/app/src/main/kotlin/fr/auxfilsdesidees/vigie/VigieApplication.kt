package fr.auxfilsdesidees.vigie

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import fr.auxfilsdesidees.vigie.crash.CrashReports
import fr.auxfilsdesidees.vigie.data.AppSettingsStore
import fr.auxfilsdesidees.vigie.data.Http
import fr.auxfilsdesidees.vigie.notify.VigieNotifications
import fr.auxfilsdesidees.vigie.ui.Units
import fr.auxfilsdesidees.vigie.widget.WidgetRefresh

/**
 * The app's process, the screen's or the widgets' refresh: its HTTP client gets its disk cache at once (a folder, no
 * request). MapLibre is made by the screen ([MainActivity]), once idle after its first frame: the widgets' refresh never
 * pays for it.
 */
class VigieApplication : Application() {
  /** The one moment before Firebase starts by itself (its content provider comes next, then [onCreate]). */
  override fun attachBaseContext(base: Context) {
    CrashReports.beforeFirebase(base)
    super.attachBaseContext(base)
  }

  override fun onCreate() {
    super.onCreate()
    Http.init(this)
    CrashReports.of(this).start()
    Lang.sync(this)
    // Before a widget or a notification writes a figure without the app open.
    Units.follow(AppSettingsStore.of(this).settings.value)
    VigieNotifications.syncForLanguageChange(this)
  }

  /** The phone's language changed: the words written in code follow it and widgets redraw. */
  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    val was = Lang.en
    Lang.sync(this)
    VigieNotifications.syncForLanguageChange(this)
    if (Lang.en != was) WidgetRefresh.onLanguageChanged(this)
  }
}

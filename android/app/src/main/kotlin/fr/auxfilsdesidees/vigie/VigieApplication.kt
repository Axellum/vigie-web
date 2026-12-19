package fr.auxfilsdesidees.vigie

import android.app.Application
import android.content.res.Configuration
import fr.auxfilsdesidees.vigie.data.AppData
import fr.auxfilsdesidees.vigie.data.Http
import fr.auxfilsdesidees.vigie.notify.PhoneBells
import fr.auxfilsdesidees.vigie.notify.VigieNotifications

/**
 * The app's process, the screen's or the widgets' refresh: its HTTP client gets its disk cache at once (a folder, no
 * request). MapLibre is made by the screen ([MainActivity]), once idle after its first frame: the widgets' refresh never
 * pays for it.
 */
class VigieApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    Http.init(this)
    Lang.sync(this)
  }

  /** The phone's language changed: the words written in code follow it (a widget at its next drawing). */
  override fun onConfigurationChanged(newConfig: Configuration) {
    super.onConfigurationChanged(newConfig)
    val was = Lang.en
    Lang.sync(this)
    if (Lang.en != was) {
      VigieNotifications.refreshChannelsIfCreated(this)
      if (AppData.places(this).load().needsServer) PhoneBells.later(this)
    }
  }
}

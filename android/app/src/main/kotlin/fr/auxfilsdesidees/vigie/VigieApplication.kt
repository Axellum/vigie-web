package fr.auxfilsdesidees.vigie

import android.app.Application
import fr.auxfilsdesidees.vigie.data.Http

/**
 * The app's process, the screen's or the widgets' refresh: its HTTP client gets its disk cache at once (a folder, no
 * request). MapLibre is made by the screen ([MainActivity]), once idle after its first frame: the widgets' refresh never
 * pays for it.
 */
class VigieApplication : Application() {
  override fun onCreate() {
    super.onCreate()
    Http.init(this)
  }
}

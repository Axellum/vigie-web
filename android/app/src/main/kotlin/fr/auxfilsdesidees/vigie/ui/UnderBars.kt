package fr.auxfilsdesidees.vigie.ui

import android.app.Activity
import android.view.View

/**
 * The pages draw under the system's bars and keep off them by themselves (`WindowInsets`). The frame Android puts around the
 * content of a window can keep off them too: it must not. On a Xiaomi with Android 15, leaving the split screen turned that back on,
 * and two bands in the window's colour stayed above and below every page until the app was closed. Asking again with
 * `enableEdgeToEdge` changes nothing there: from Android 15 on the system takes the request for granted and does not read it.
 *
 * To call once the content is set.
 */
fun Activity.drawUnderBars() {
  (findViewById<View>(android.R.id.content)?.parent as? View)?.fitsSystemWindows = false
}

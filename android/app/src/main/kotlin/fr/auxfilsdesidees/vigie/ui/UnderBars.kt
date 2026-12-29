package fr.auxfilsdesidees.vigie.ui

import android.app.Activity
import android.view.View

/**
 * The pages draw under the system's bars and keep off them by themselves (`WindowInsets`). The frame Android puts around the
 * content of a window can keep off them too: it must not. The first Android 15 (15.0.0_r1, corrected in r2) turns that back on
 * when it makes the activity again in a window it keeps, as after a split screen: two bands in the window's colour then stay above
 * and below every page. Seen on a Xiaomi. Asking again with `enableEdgeToEdge` changes nothing there: an app that targets Android 15
 * or later has it by default, and the system does not read the request.
 *
 * To call once the content is set.
 */
fun Activity.drawUnderBars() {
  (findViewById<View>(android.R.id.content)?.parent as? View)?.fitsSystemWindows = false
}

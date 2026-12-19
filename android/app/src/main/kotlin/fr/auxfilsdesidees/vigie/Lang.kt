package fr.auxfilsdesidees.vigie

import android.content.Context

/**
 * The language of the words the app writes in code (the Accueil's, as the Home Assistant card writes them): English where
 * Android picks the English resources (`values-en`, the phone or the app's own language in English), French everywhere else,
 * as the resources. The pure functions of the screens read [en]; the app sets it when it starts and at each change of
 * configuration ([VigieApplication]), the screen when it is made ([MainActivity]). French until then, and in the tests that do
 * not set it.
 */
object Lang {
  @Volatile var en: Boolean = false

  /** Reads the language Android chose for the app's resources. */
  fun sync(context: Context) {
    en = context.getString(R.string.lang) == "en"
  }

  /** [fr] or [english], as the language. */
  fun <T> pick(fr: T, english: T): T = if (en) english else fr
}

package fr.auxfilsdesidees.vigie.crash

import android.content.Context
import android.content.pm.PackageManager
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

/** Firebase Crashlytics as [CrashReports] drives it, checked against the code of its version 21.0.1. */
internal class Crashlytics private constructor(private val sdk: FirebaseCrashlytics) : CrashTool {
  override val enabled: Boolean get() = sdk.isCrashlyticsCollectionEnabled

  /** Takes effect in the running app too: Crashlytics reads it again at each crash. */
  override fun enable(on: Boolean) = sdk.setCrashlyticsCollectionEnabled(on)

  companion object {
    /** Null where nothing can be sent: a build without the Firebase config, or not a release. */
    fun of(app: Context): Crashlytics? =
      runCatching {
          val data = app.packageManager.getApplicationInfo(app.packageName, PackageManager.GET_META_DATA).metaData
          if (data?.getBoolean(CrashReports.OFFERED) == true && FirebaseApp.getApps(app).isNotEmpty()) Crashlytics(FirebaseCrashlytics.getInstance()) else null
        }
        .getOrNull()
  }
}

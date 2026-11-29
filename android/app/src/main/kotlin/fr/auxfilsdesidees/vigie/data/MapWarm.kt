package fr.auxfilsdesidees.vigie.data

import android.content.Context
import androidx.core.content.edit
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers

/**
 * Reads what the sea map shows first before it is opened, so that it opens with its pins (`data/MapCopies.kt`): the
 * site's dark style when the phone has none read yet, the verdicts of every spot and the figures of their hour when their
 * copy is older than [STALE_MS], and the weather of the towns of the followed places. Once after the app is installed or
 * updated ([once], when the network is there), and with the widgets' half-hourly refresh. A read that fails is left for
 * the map to do when it opens.
 */
object MapWarm {
  private const val WORK = "vigie-map-warm"
  private const val PREFS = "map_warm"
  private const val DONE = "done_for"

  /** The copies of the pins are read again in the background when older than this (the map reads them after 10 minutes). */
  const val STALE_MS = 2 * 3_600_000L

  /** Asks the warm-up once per install or update of the app, when the phone has network. */
  fun once(context: Context) {
    val app = context.applicationContext
    val installed = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).lastUpdateTime }.getOrDefault(0L)
    val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    if (prefs.getLong(DONE, -1L) == installed) return
    val request =
      OneTimeWorkRequestBuilder<MapWarmWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
    WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, request)
    prefs.edit { putLong(DONE, installed) }
  }

  /** The reads, from the app's own folders; each failure is quiet. */
  suspend fun warm(context: Context, clock: () -> Long = System::currentTimeMillis) {
    val copies = AppData.mapCopies(context)
    val styles = AppData.mapStyles(context)
    val reader = SeaMapReader(styles = styles, io = Dispatchers.IO, copies = copies, clock = clock)
    warm(reader, copies, AppData.places(context).load(), styles.hasRead(MapStyles.DARK), clock)
  }

  /** What [warm] reads, given its parts (tested on the JVM). */
  internal suspend fun warm(reader: SeaMapReader, copies: MapCopies, choices: Choices, styleRead: Boolean, clock: () -> Long) {
    if (!styleRead) quietly { reader.style() }
    val overview = reader.keptOverview()
    if (overview == null || clock() - overview.at !in 0 until STALE_MS) {
      quietly { reader.overview() }
      reader.surf()
    }
    // The cells of the followed places: their towns' pills are on the map at once.
    val cells = choices.places.map { TownWeather.cellOf(it.place.lat, it.place.lon) }.distinct().take(TownWeather.PER_REQUEST)
    if (cells.isNotEmpty() && copies.towns().none { clock() - it.at in 0 until STALE_MS }) quietly { reader.towns(cells) }
  }

  private suspend fun quietly(read: suspend () -> Unit) {
    try {
      read()
    } catch (err: CancellationException) {
      throw err
    } catch (_: Exception) {
      // The map reads it when it opens.
    }
  }
}

class MapWarmWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    MapWarm.warm(applicationContext)
    return Result.success()
  }
}

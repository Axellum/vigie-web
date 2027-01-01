package fr.auxfilsdesidees.vigie.ui.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.Log
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import fr.auxfilsdesidees.vigie.ui.board.BoardPalette
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** A drawn place at an hour, as a picture that does not move. */
internal data class Still(val place: DrawnPlace, val ask: SceneAsk)

/** A place is drawn no wider than this for its height: past it its land would end inside the picture. */
private const val WIDEST = 7.0 / 4

/** The last pictures painted: a page that comes back has its own at once. A few only, of about 3 MB each. */
private val painted = LruCache<Still, ImageBitmap>(4)

/** One picture at a time: each needs up to 30 MB while it is painted, and the cards of a page, asked all at once, could fill what Android gives the app. */
private val one = Mutex()

/** Paints [still] once, on [width] × [height] pixels, and lets go of all it needed. Long: never on the thread of the screen. */
private fun paint(context: Context, still: Still, width: Int, height: Int, wanted: () -> Unit): ImageBitmap {
  val stage = open(context, still.place)
  try {
    val hour = stage.paintHour(still.ask, width, height, wanted = wanted)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale((width / hour.hour.w).toFloat(), (height / HEIGHT).toFloat())
    drawFrame(Pen(canvas), hour, hour, share = 1.0, seconds = 0.0)
    return bitmap.asImageBitmap()
  } finally {
    stage.close()
  }
}

/**
 * [still] in the room its page gives it, painted once out of the thread of the screen: nothing runs after that, and its room is the same
 * before and after. In a room wider than [WIDEST] it is painted higher, then cut above and below. The picture of an hour stays until the
 * next one of the same place is painted. [otherwise]: what is shown when it cannot be drawn.
 */
@Composable
internal fun StillPicture(still: Still, modifier: Modifier, otherwise: @Composable () -> Unit) {
  val context = LocalContext.current.applicationContext
  var size by remember { mutableStateOf(IntSize.Zero) }
  var shown by remember(still.place) { mutableStateOf(painted[still]) }
  var failed by remember(still.place) { mutableStateOf(false) }
  LaunchedEffect(still, size) {
    if (size.width == 0 || size.height == 0) return@LaunchedEffect
    val high = max(size.height, (size.width / WIDEST).roundToInt())
    try {
      shown =
        one.withLock {
          painted[still]?.takeIf { it.width == size.width && it.height == high }
            ?: withContext(Dispatchers.Default) { paint(context, still, size.width, high, wanted = { ensureActive() }) }.also { painted.put(still, it) }
        }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w("StillPicture", "${still.place.file}: not drawn", e)
      failed = true
    } catch (e: OutOfMemoryError) {
      Log.w("StillPicture", "${still.place.file}: not drawn", e)
      failed = true
    }
  }
  // Not a BoxWithConstraints: the block measures its row by what the words need, which such a box refuses, and the app would stop.
  Box(modifier.background(BoardPalette.current.text.copy(alpha = 0.05f)).onSizeChanged { size = it }) {
    val picture = shown
    if (failed) Box(Modifier.matchParentSize()) { otherwise() }
    else if (picture != null) Image(picture, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
  }
}

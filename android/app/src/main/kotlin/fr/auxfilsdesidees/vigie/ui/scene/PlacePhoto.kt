package fr.auxfilsdesidees.vigie.ui.scene

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import fr.auxfilsdesidees.vigie.data.PlacePhotos
import fr.auxfilsdesidees.vigie.data.PlacePicture
import fr.auxfilsdesidees.vigie.ui.Cover
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/*
 * The photo of the user over the Accueil of a place: read from the copy the app keeps, darkened under the words as much as its own light asks for.
 */

/** What the page has of a photo chosen. */
internal sealed interface PhotoState {
  data object Reading : PhotoState

  /** The copy is not on this phone: the choice came with Android's backup, which has no photo. */
  data object Missing : PhotoState

  /** [veil]: how dark the veil under the words is ([PhotoLight.veil]). */
  class Shown(val picture: ImageBitmap, val veil: Float) : PhotoState
}

/** How light a photo is where the words stand. Pure. */
internal object PhotoLight {
  /** The words stand on this much of the picture, from its top. */
  const val WORDS = 0.6f

  /** White words read on a ground this much darker than they are (WCAG, AA). */
  const val CONTRAST = 4.5

  /** A few bright points, a lamp or the glint of a wave, do not darken a whole photo. */
  private const val MOST = 0.95

  /** The veil stays the one of the drawings in between: never so light that the photo flickers under the words, never black. */
  private const val LEAST = 25
  private const val DARKEST = 80

  /** The ink of the veil (`CoverInk.Veil`). */
  private val INK = doubleArrayOf(0x06 / 255.0, 0x14 / 255.0, 0x2E / 255.0)

  private fun linear(c: Double) = if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)

  /** The contrast of white with [argb] under a veil of [alpha]. */
  fun contrast(argb: Int, alpha: Double): Double {
    fun c(shift: Int, i: Int) = linear((argb shr shift and 0xff) / 255.0 * (1 - alpha) + INK[i] * alpha)
    return 1.05 / (0.2126 * c(16, 0) + 0.7152 * c(8, 1) + 0.0722 * c(0, 2) + 0.05)
  }

  /** The lightest veil white words read on, over these [pixels]. */
  fun veil(pixels: IntArray): Float {
    if (pixels.isEmpty()) return Cover.WAITING_VEIL
    for (percent in LEAST until DARKEST) {
      val alpha = percent / 100.0
      if (pixels.count { contrast(it, alpha) >= CONTRAST } >= pixels.size * MOST) return percent / 100f
    }
    return DARKEST / 100f
  }
}

/** Where a photo stands under the frame it is cut to: the whole frame is always covered. In pixels of the screen. Pure. */
internal data class PhotoCrop(val imageW: Float, val imageH: Float, val frameW: Float, val frameH: Float, val zoom: Float = 1f, val x: Float = (frameW - imageW * max(frameW / imageW, frameH / imageH)) / 2, val y: Float = (frameH - imageH * max(frameW / imageW, frameH / imageH)) / 2) {
  /** The pixels of the screen in one of the photo. */
  val scale: Float
    get() = max(frameW / imageW, frameH / imageH) * zoom

  /** The fingers moved by [dx], [dy] and spread by [by] around a point of the frame. */
  fun moved(dx: Float, dy: Float, by: Float, aroundX: Float, aroundY: Float): PhotoCrop {
    val next = (zoom * by).coerceIn(1f, MOST)
    val k = next / zoom
    val grown = copy(zoom = next)
    return grown.copy(
      x = (aroundX - (aroundX - x) * k + dx).coerceIn(min(0f, frameW - imageW * grown.scale), 0f),
      y = (aroundY - (aroundY - y) * k + dy).coerceIn(min(0f, frameH - imageH * grown.scale), 0f),
    )
  }

  /** What is kept of the photo, in its own pixels: left, top, width, height. */
  fun kept(): IntArray {
    val w = (frameW / scale).roundToInt().coerceIn(1, imageW.toInt())
    val h = (frameH / scale).roundToInt().coerceIn(1, imageH.toInt())
    return intArrayOf((-x / scale).roundToInt().coerceIn(0, imageW.toInt() - w), (-y / scale).roundToInt().coerceIn(0, imageH.toInt() - h), w, h)
  }

  companion object {
    const val MOST = 5f
  }
}

/** The photos read lately, each of 5 to 7 MB, given back when the phone runs short or no longer shows the app. */
private object ReadPhotos {
  @Volatile private var kept: KeptPictures<String, PhotoState.Shown>? = null

  fun of(context: Context): KeptPictures<String, PhotoState.Shown> =
    kept
      ?: synchronized(this) {
        kept
          ?: KeptPictures<String, PhotoState.Shown>(16L shl 20) { it.picture.width * it.picture.height * 4L }.also {
            context.applicationContext.registerComponentCallbacks(Trim(it::clear))
            kept = it
          }
      }
}

/** The state of [photo]; null without one. */
@Composable
internal fun rememberPlacePhoto(photo: PlacePicture.Photo?): PhotoState? {
  val context = LocalContext.current.applicationContext
  var state by remember(photo) { mutableStateOf<PhotoState?>(photo?.let { ReadPhotos.of(context)[it.file] ?: PhotoState.Reading }) }
  LaunchedEffect(photo) {
    if (photo == null || state != PhotoState.Reading) return@LaunchedEffect
    state = withContext(Dispatchers.IO) { read(context, photo) }
  }
  return state
}

private fun read(context: Context, photo: PlacePicture.Photo): PhotoState =
  try {
    val bitmap = BitmapFactory.decodeFile(PlacePhotos(context).file(photo).path)
    if (bitmap == null) PhotoState.Missing else PhotoState.Shown(bitmap.asImageBitmap(), veilOf(bitmap)).also { ReadPhotos.of(context)[photo.file] = it }
  } catch (e: OutOfMemoryError) {
    Log.w("PlacePhoto", "not read", e)
    PhotoState.Missing
  }

private fun veilOf(bitmap: Bitmap): Float {
  val small = Bitmap.createScaledBitmap(bitmap, 32, 48, true)
  val rows = (small.height * PhotoLight.WORDS).toInt()
  return PhotoLight.veil(IntArray(small.width * rows).also { small.getPixels(it, 0, small.width, 0, 0, small.width, rows) })
}

/** The widest and highest a photo is opened to be cut, and the widest its copy is: no more than a phone shows. */
private const val OPENED = 2400
private const val KEPT_W = 1080

/** The photo at [uri], upright; null when it cannot be read. Long: never on the thread of the screen. */
internal fun openPhoto(context: Context, uri: Uri): Bitmap? =
  try {
    if (Build.VERSION.SDK_INT >= 28)
      ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val k = OPENED.toFloat() / max(info.size.width, info.size.height)
        if (k < 1) decoder.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
      }
    else openBefore28(context, uri)
  } catch (e: IOException) {
    null.also { Log.w("PlacePhoto", "not opened", e) }
  } catch (e: SecurityException) {
    null.also { Log.w("PlacePhoto", "not opened", e) }
  } catch (e: OutOfMemoryError) {
    null.also { Log.w("PlacePhoto", "not opened", e) }
  }

private fun openBefore28(context: Context, uri: Uri): Bitmap? {
  val files = context.contentResolver
  val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
  files.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, size) } ?: if (size.outWidth <= 0) return null else Unit
  var step = 1
  while (max(size.outWidth, size.outHeight) / step > OPENED) step *= 2
  val bitmap = files.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = step }) } ?: return null
  val turn =
    when (files.openInputStream(uri)?.use { ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0) }) {
      ExifInterface.ORIENTATION_ROTATE_90 -> 90f
      ExifInterface.ORIENTATION_ROTATE_180 -> 180f
      ExifInterface.ORIENTATION_ROTATE_270 -> 270f
      else -> return bitmap
    }
  return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(turn) }, true)
}

/** [bitmap] cut as [crop] says, and kept; null when it could not be. Long: never on the thread of the screen. */
internal fun keepPhoto(context: Context, bitmap: Bitmap, crop: PhotoCrop): PlacePicture.Photo? =
  try {
    val (x, y, w, h) = crop.kept()
    val k = min(1f, KEPT_W.toFloat() / w)
    PlacePhotos(context).keep(Bitmap.createBitmap(bitmap, x, y, w, h, Matrix().apply { setScale(k, k) }, true))
  } catch (e: IOException) {
    null.also { Log.w("PlacePhoto", "not kept", e) }
  } catch (e: OutOfMemoryError) {
    null.also { Log.w("PlacePhoto", "not kept", e) }
  }

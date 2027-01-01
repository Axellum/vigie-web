package fr.auxfilsdesidees.vigie.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * The photos chosen for the places: a copy of each, cut and made smaller, written again as a picture alone (neither the point nor the date of the
 * photo is in it). They stay on this phone: out of Android's backup, and sent nowhere. Never on the thread of the screen.
 */
class PlacePhotos(private val folder: File) {
  constructor(context: Context) : this(File(context.noBackupFilesDir, "place-photos"))

  fun file(photo: PlacePicture.Photo): File = File(folder, photo.file)

  /** Keeps [bitmap] under a new name. Written whole or not at all. */
  fun keep(bitmap: Bitmap): PlacePicture.Photo = keep { out -> if (!bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)) throw IOException("photo not written") }

  internal fun keep(write: (java.io.OutputStream) -> Unit): PlacePicture.Photo {
    if (!folder.isDirectory && !folder.mkdirs()) throw IOException("no folder for the photos")
    val photo = PlacePicture.Photo("${UUID.randomUUID()}.jpg")
    val part = File(folder, photo.file + ".part")
    try {
      part.outputStream().use(write)
      if (!part.renameTo(file(photo))) throw IOException("photo not kept")
    } finally {
      part.delete()
    }
    return photo
  }

  /**
   * Lets go of every photo but those [used]: the one of a place taken away, or of a choice given up. One kept within the hour stays: another window of the
   * app may be choosing it.
   */
  fun sweep(used: Set<String>, nowMs: Long = System.currentTimeMillis()) {
    folder.listFiles()?.forEach { if (it.name !in used && nowMs - it.lastModified() > RECENT_MS) it.delete() }
  }

  private companion object {
    const val QUALITY = 88
    const val RECENT_MS = 3_600_000L
  }
}

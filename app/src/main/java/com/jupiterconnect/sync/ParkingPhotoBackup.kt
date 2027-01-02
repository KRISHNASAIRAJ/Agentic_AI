package com.jupiterconnect.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.jupiterconnect.session.ParkingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Backs up the parking photo as a private Storage object and restores it to
 * app-private storage after reinstall. The rider-facing photo picker stores a
 * content/file URI; raw picker URIs are not portable, so the bytes themselves
 * are the cloud artifact.
 */
object ParkingPhotoBackup {
    private const val PREFS = "jupiter_parking_photo_cloud"
    private const val KEY_PATH = "cloud_path"
    private const val KEY_UPLOADED_URI = "uploaded_uri"
    private const val MAX_DIMENSION = 1280

    fun cachedCloudPath(context: Context): String =
        prefs(context).getString(KEY_PATH, "").orEmpty()

    /** Upload the current parking photo when it has not already been uploaded. */
    suspend fun sync(context: Context, token: String): String? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val photoUri = ParkingRepository.spot.value?.photoUri.orEmpty()
        val prefs = prefs(app)
        val cachedPath = prefs.getString(KEY_PATH, "").orEmpty()
        if (photoUri.isBlank()) return@withContext cachedPath.ifBlank { null }
        if (photoUri == prefs.getString(KEY_UPLOADED_URI, "") && cachedPath.isNotBlank()) {
            return@withContext cachedPath
        }
        val bytes = readJpeg(app, photoUri) ?: return@withContext cachedPath.ifBlank { null }
        val path = SupabaseClient.uploadParkingPhoto(bytes, token)
            ?: return@withContext cachedPath.ifBlank { null }
        prefs.edit()
            .putString(KEY_PATH, path)
            .putString(KEY_UPLOADED_URI, photoUri)
            .apply()
        path
    }

    /** Download the cloud photo into app-private storage and point the store at it. */
    suspend fun restore(context: Context, token: String, cloudPath: String?) {
        val path = cloudPath?.takeIf { it.isNotBlank() } ?: return
        val app = context.applicationContext
        val target = File(app.filesDir, "parking_photo.jpg")
        if (!target.exists() || target.length() == 0L) {
            val bytes = SupabaseClient.downloadParkingPhoto(path, token) ?: return
            target.parentFile?.mkdirs()
            target.writeBytes(bytes)
        }
        ParkingRepository.updateExtras(photoUri = Uri.fromFile(target).toString())
        prefs(app).edit().putString(KEY_PATH, path).apply()
    }

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun readJpeg(context: Context, photoUri: String): ByteArray? = runCatching {
        val raw = if (photoUri.startsWith("/")) File(photoUri).readBytes()
        else context.contentResolver.openInputStream(Uri.parse(photoUri))?.use { it.readBytes() }
        if (raw == null) return@runCatching null
        if (raw.size <= 4_500_000) return@runCatching raw

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(context, photoUri, bounds)
        var sample = 1
        val largest = maxOf(bounds.outWidth, bounds.outHeight)
        while (largest / sample > MAX_DIMENSION * 2) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = decode(context, photoUri, options) ?: return@runCatching raw
        val scaled = scaleIfNeeded(bitmap)
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 85, out)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        out.toByteArray()
    }.getOrNull()

    private fun decode(
        context: Context,
        photoUri: String,
        options: BitmapFactory.Options,
    ): Bitmap? = if (photoUri.startsWith("/")) {
        BitmapFactory.decodeFile(photoUri, options)
    } else {
        context.contentResolver.openInputStream(Uri.parse(photoUri))?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun scaleIfNeeded(source: Bitmap): Bitmap {
        val largest = maxOf(source.width, source.height)
        if (largest <= MAX_DIMENSION) return source
        val scale = MAX_DIMENSION.toFloat() / largest
        val w = (source.width * scale).toInt().coerceAtLeast(1)
        val h = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, w, h, true)
    }
}

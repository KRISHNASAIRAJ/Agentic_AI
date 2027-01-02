package com.jupiterconnect.session

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Rolling on-disk snapshots of the signal document.
 *
 * The cloud copy is only as good as the last successful upload, and
 * uninstalling the app wipes everything stored inside it. A snapshot in the
 * public Downloads folder survives both, so a lost cloud backup can always
 * be rebuilt from the phone. Kept small: only the newest [KEEP] files stay.
 */
object SignalSnapshot {
    const val FOLDER = "JupiterSignals"
    private const val KEEP = 20

    /** Write one snapshot of [doc]; failures are silent (best effort). */
    fun save(context: Context, doc: JSONObject) {
        runCatching {
            val name = "jupiter-signals-" +
                SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + ".json"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveToDownloads(context, name, doc)
            } else {
                saveToAppDir(context, name, doc)
            }
        }
    }

    /** Android 10+: public Downloads via MediaStore, no permission needed. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveToDownloads(context: Context, name: String, doc: JSONObject) {
        val resolver = context.contentResolver
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val relative = "Download/$FOLDER"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "application/json")
            put(MediaStore.Downloads.RELATIVE_PATH, relative)
        }
        val uri: Uri = resolver.insert(collection, values) ?: return
        resolver.openOutputStream(uri)?.use { it.write(doc.toString().toByteArray()) }
        pruneDownloads(resolver, collection, "$relative/")
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun pruneDownloads(
        resolver: android.content.ContentResolver,
        collection: Uri,
        relativePrefix: String,
    ) {
        val cursor = resolver.query(
            collection,
            arrayOf(MediaStore.Downloads._ID),
            "${MediaStore.Downloads.RELATIVE_PATH}=?",
            arrayOf(relativePrefix),
            "${MediaStore.Downloads.DATE_ADDED} DESC",
        ) ?: return
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(MediaStore.Downloads._ID)
            var index = 0
            while (it.moveToNext()) {
                if (index++ >= KEEP) {
                    runCatching {
                        resolver.delete(
                            Uri.withAppendedPath(collection, it.getLong(idCol).toString()), null, null)
                    }
                }
            }
        }
    }

    /** Android 8-9 fallback: app-specific external folder (no permission). */
    private fun saveToAppDir(context: Context, name: String, doc: JSONObject) {
        val dir = File(context.getExternalFilesDir(null), FOLDER) ?: return
        if (!dir.exists()) dir.mkdirs()
        File(dir, name).writeText(doc.toString())
        dir.listFiles()?.sortedByDescending { it.name }?.drop(KEEP)?.forEach { it.delete() }
    }
}

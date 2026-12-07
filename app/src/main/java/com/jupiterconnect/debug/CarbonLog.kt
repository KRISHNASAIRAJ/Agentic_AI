package com.jupiterconnect.debug

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/**
 * Appends the rider's locally estimated carbon saving to
 * Downloads/JupiterConnect/jupiter_carbon_log.txt.
 *
 * The same estimate is sent to the dash in the `0x9C` frame's byte 10
 * (U566 layout, device-verified) where the Carbon Emission card latches it.
 * This log remains the authoritative record of the value JupiterConnect
 * computes. Lines are flushed every time, so a kill or a lost BLE link
 * cannot lose the last value.
 */
object CarbonLog {
    private const val FILE = "jupiter_carbon_log.txt"
    private val lock = Any()
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)

    private var appContext: Context? = null
    private var lastKg: Double? = null
    private var lastAtMs = 0L

    fun init(context: Context) {
        appContext = context.applicationContext
        pruneDuplicateLogs(context.applicationContext)
    }

    /**
     * Older builds queried MediaStore by display name only, so every append
     * created a new "jupiter_carbon_log (n).txt". Delete those duplicates,
     * keeping the canonical file.
     */
    private fun pruneDuplicateLogs(ctx: Context) {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val uri = MediaStore.Downloads.EXTERNAL_CONTENT_URI
                ctx.contentResolver.query(
                    uri,
                    arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME),
                    "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND " +
                        "${MediaStore.MediaColumns.DISPLAY_NAME} != ?",
                    arrayOf("jupiter_carbon_log%.txt", FILE),
                    null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        ctx.contentResolver.delete(
                            android.content.ContentUris.withAppendedId(uri, c.getLong(0)),
                            null, null)
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "JupiterConnect")
                dir.listFiles { f ->
                    f.name.startsWith("jupiter_carbon_log") && f.name != FILE
                }?.forEach { it.delete() }
            }
        }
    }

    /**
     * Write when the value changes, and at least every five minutes even if it
     * is unchanged, so a long idle ride still leaves a heartbeat in the log.
     */
    fun record(kg: Double, source: String, force: Boolean = false) {
        val value = round(kg * 1000.0) / 1000.0
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val previous = lastKg
            if (!force && previous != null && abs(value - previous) < 0.001 &&
                now - lastAtMs < 300_000L
            ) return
            val ctx = appContext ?: return
            val line = "${stamp.format(Date())} kg=${"%.3f".format(Locale.US, value)} " +
                "source=$source"
            runCatching { append(ctx, line) }
            lastKg = value
            lastAtMs = now
        }
    }

    private fun append(ctx: Context, line: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = ctx.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, FILE)
                put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                put(MediaStore.Downloads.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DOWNLOADS}/JupiterConnect")
            }
            val uri = resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
                    "${MediaStore.MediaColumns.RELATIVE_PATH}=?",
                arrayOf(FILE, "${Environment.DIRECTORY_DOWNLOADS}/JupiterConnect"),
                null,
            )?.use { c ->
                if (c.moveToFirst()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                    android.content.ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                } else null
            } ?: resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return
            resolver.openOutputStream(uri, "wa")?.use { out ->
                out.write((line + "\n").toByteArray(Charsets.UTF_8))
                out.flush()
            }
        } else {
            @Suppress("DEPRECATION")
            val dir = File(ctx.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "JupiterConnect")
            dir.mkdirs()
            File(dir, FILE).appendText(line + "\n", Charsets.UTF_8)
        }
    }
}

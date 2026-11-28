package com.motionstudio.app

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * Saves every export (video, project JSON, docs) into a visible folder:
 * `Download/MotionStudio`.
 *
 * With "all files access" (MANAGE_EXTERNAL_STORAGE) the bytes are written straight
 * into the public folder file, which is the most reliable path on OEM builds and
 * gives a plain, shareable file path. Without it the same folder is used through
 * MediaStore (Downloads collection), then MediaStore.Files, and only if every
 * collection refuses, the app-specific external folder is used.
 */
class ExportSink(private val context: Context) {

    private var uri: Uri? = null
    private var out: OutputStream? = null
    private var file: File? = null
    private var displayName: String = ""
    private var relativePath: String = "$FOLDER"
    private var mimeType: String = "application/octet-stream"
    private var bytesWritten: Long = 0L

    fun begin(rawName: String, rawMime: String): String {
        abort()
        mimeType = rawMime.substringBefore(';').trim().ifBlank { "application/octet-stream" }
        displayName = sanitize(rawName, mimeType)
        relativePath = "$FOLDER"

        val errors = mutableListOf<String>()

        // 1. Direct public-storage write when the user granted all files access.
        if (hasPublicStorage(context)) {
            try {
                val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MotionStudio")
                if (!dir.exists() && !dir.mkdirs()) {
                    errors += "downloads: could not create ${dir.absolutePath}"
                } else {
                    val target = uniqueFile(dir, displayName)
                    displayName = target.name
                    val stream = FileOutputStream(target)
                    file = target
                    out = stream
                    bytesWritten = 0L
                    return JSONObject()
                        .put("ok", true)
                        .put("strategy", "downloads-folder")
                        .put("path", target.absolutePath)
                        .toString()
                }
            } catch (e: Exception) {
                errors += "downloads: ${e.javaClass.simpleName}: ${e.message}"
            }
        }

        // 2. MediaStore, still inside Download/MotionStudio (no permission needed).
        val collections = listOf(
            "downloads" to MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
            "files" to MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
        )
        for ((label, collection) in collections) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val pending = context.contentResolver.insert(collection, values)
                if (pending == null) {
                    errors += "$label: insert returned null"
                    continue
                }
                val stream = try {
                    context.contentResolver.openOutputStream(pending, "w")
                } catch (e: Exception) {
                    errors += "$label open: ${e.message}"
                    null
                }
                if (stream == null) {
                    try {
                        context.contentResolver.delete(pending, null, null)
                    } catch (ignored: Exception) {
                        // nothing to clean up
                    }
                    errors += "$label: openOutputStream returned null"
                    continue
                }
                uri = pending
                out = stream
                bytesWritten = 0L
                return JSONObject().put("ok", true).put("strategy", label).toString()
            } catch (e: Exception) {
                errors += "$label: ${e.javaClass.simpleName}: ${e.message}"
            }
        }

        // 3. Always writable fallback: app-specific external folder.
        try {
            val base = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            val dir = File(base, "MotionStudio")
            if (!dir.exists()) dir.mkdirs()
            val target = uniqueFile(dir, displayName)
            val stream = FileOutputStream(target)
            file = target
            out = stream
            bytesWritten = 0L
            return JSONObject()
                .put("ok", true)
                .put("strategy", "app-files")
                .put("path", target.absolutePath)
                .toString()
        } catch (e: Exception) {
            errors += "app-files: ${e.javaClass.simpleName}: ${e.message}"
        }

        out = null
        return JSONObject().put("ok", false).put("error", errors.joinToString(" | ")).toString()
    }

    fun append(base64Chunk: String): Boolean {
        val stream = out ?: return false
        return try {
            val data = Base64.decode(base64Chunk, Base64.DEFAULT)
            stream.write(data)
            bytesWritten += data.size
            true
        } catch (e: Exception) {
            false
        }
    }

    fun appendBytes(data: ByteArray): Boolean {
        val stream = out ?: return false
        return try {
            stream.write(data)
            bytesWritten += data.size
            true
        } catch (e: Exception) {
            false
        }
    }

    fun finish(): String {
        val pending = uri
        val local = file
        return try {
            out?.flush()
            out?.close()
            out = null
            if (pending != null) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                context.contentResolver.update(pending, values, null, null)
            }
            if (local != null) {
                try {
                    MediaScannerConnection.scanFile(context, arrayOf(local.absolutePath), arrayOf(mimeType), null)
                } catch (ignored: Exception) {
                    // indexing is best effort
                }
            }
            JSONObject()
                .put("ok", true)
                .put("path", local?.absolutePath ?: "$relativePath/$displayName")
                .put("uri", pending?.toString() ?: "")
                .put("bytes", bytesWritten)
                .put("strategy", if (pending != null) "mediastore" else "downloads-folder")
                .toString()
        } catch (e: Exception) {
            abort()
            JSONObject().put("ok", false).put("error", e.message ?: "write failed").toString()
        } finally {
            uri = null
            file = null
        }
    }

    fun abort() {
        try {
            out?.close()
        } catch (e: Exception) {
            // ignore
        }
        out = null
        uri?.let {
            try {
                context.contentResolver.delete(it, null, null)
            } catch (e: Exception) {
                // ignore
            }
        }
        uri = null
        file?.let {
            try {
                it.delete()
            } catch (e: Exception) {
                // ignore
            }
        }
        file = null
        bytesWritten = 0L
    }

    private fun uniqueFile(dir: File, name: String): File {
        val base = name.substringBeforeLast('.', name)
        val ext = if (name.contains('.')) name.substringAfterLast('.') else ""
        var candidate = File(dir, name)
        var index = 2
        while (candidate.exists()) {
            candidate = File(dir, if (ext.isBlank()) "$base-$index" else "$base-$index.$ext")
            index++
        }
        return candidate
    }

    private fun sanitize(name: String, mime: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]+"), "_").trim().ifBlank { "motionstudio-export" }
        if (Regex("\\.[A-Za-z0-9]{2,5}$").containsMatchIn(cleaned)) return cleaned
        val ext = when {
            mime.contains("mp4") -> "mp4"
            mime.contains("webm") -> "webm"
            mime.contains("json") -> "json"
            mime.contains("markdown") -> "md"
            mime.contains("html") -> "html"
            mime.contains("png") -> "png"
            else -> "bin"
        }
        return "$cleaned.$ext"
    }

    companion object {
        const val FOLDER = "Download/MotionStudio"

        /** All-files access on Android 11+, legacy write permission on Android 10. */
        fun hasPublicStorage(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                try {
                    Environment.isExternalStorageManager()
                } catch (e: Exception) {
                    false
                }
            } else {
                context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
    }
}

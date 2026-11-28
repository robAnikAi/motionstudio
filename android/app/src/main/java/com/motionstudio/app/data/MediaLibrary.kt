package com.motionstudio.app.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.motionstudio.app.model.Asset
import com.motionstudio.app.model.Scene
import java.io.File

/**
 * The project's media folder: every sound and image lives in
 * `files/media/<sceneId>/` and is referenced from the project JSON by file name,
 * so a project is a folder you can copy as a whole.
 */
object MediaLibrary {

    var root: File? = null

    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun projectDir(sceneId: String): File? {
        val base = root ?: return null
        return File(base, sceneId).apply { mkdirs() }
    }

    fun file(sceneId: String, asset: Asset): File? {
        if (asset.file.isBlank()) return null
        val dir = projectDir(sceneId) ?: return null
        val target = File(dir, asset.file)
        return if (target.exists()) target else null
    }

    fun file(scene: Scene, asset: Asset?): File? {
        if (asset == null) return null
        return file(scene.id, asset)
    }

    fun image(scene: Scene, asset: Asset?): Bitmap? {
        val source = file(scene, asset) ?: return null
        val key = source.absolutePath + ":" + source.lastModified()
        cache.get(key)?.let { return it }
        val bitmap = runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            var sample = 1
            // Keep decoded images under ~4 megapixels; the stage never needs more.
            while (bounds.outWidth / sample > 2600 || bounds.outHeight / sample > 2600) sample *= 2
            BitmapFactory.decodeFile(source.absolutePath, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull() ?: return null
        cache.put(key, bitmap)
        return bitmap
    }

    fun forget(sceneId: String) {
        cache.evictAll()
    }
}

package com.motionstudio.app.data

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.motionstudio.app.model.Asset
import com.motionstudio.app.model.Scene
import org.json.JSONObject
import java.io.File

/** Projects live as plain JSON files in the app sandbox, one file per scene. */
class ProjectStore(private val context: Context) {

    data class Entry(val id: String, val name: String, val updated: Long, val scene: Scene)

    private val dir: File = File(context.filesDir, "projects").apply { mkdirs() }

    init {
        MediaLibrary.root = File(context.filesDir, "media").apply { mkdirs() }
    }

    fun entries(): List<Entry> {
        val files = dir.listFiles { file -> file.isFile && file.name.endsWith(".json") } ?: return emptyList()
        return files.mapNotNull { file ->
            runCatching {
                val scene = Scene.fromProjectText(file.readText())
                Entry(file.nameWithoutExtension, scene.name, file.lastModified(), scene)
            }.getOrNull()
        }.sortedByDescending { it.updated }
    }

    fun save(scene: Scene): Boolean = runCatching {
        val target = File(dir, "${scene.id}.json")
        val temp = File(dir, "${scene.id}.json.tmp")
        temp.writeText(scene.toProjectString())
        if (target.exists()) target.delete()
        temp.renameTo(target)
        true
    }.getOrDefault(false)

    fun load(id: String): Scene? = runCatching {
        val file = File(dir, "$id.json")
        if (!file.exists()) return null
        Scene.fromProjectText(file.readText())
    }.getOrNull()

    fun delete(id: String): Boolean = runCatching {
        MediaLibrary.projectDir(id)?.deleteRecursively()
        MediaLibrary.forget(id)
        File(dir, "$id.json").delete()
    }.getOrDefault(false)

    /**
     * Copies a picked file into the project media folder and registers it as an
     * asset. The same asset can be dropped on the timeline any number of times.
     */
    fun importAsset(scene: Scene, uri: Uri, kind: String, fallbackName: String? = null): Asset? = runCatching {
        val folder = MediaLibrary.projectDir(scene.id) ?: error("Папка проекта недоступна")
        val display = displayName(uri) ?: fallbackName ?: "asset"
        var fileName = uniqueName(folder, sanitize(display))
        val target = File(folder, fileName)
        context.contentResolver.openInputStream(uri)?.use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        } ?: error("Не удалось открыть файл")

        val asset = Asset().apply {
            name = display.substringBeforeLast('.')
            this.kind = kind
            file = fileName
            if (kind == "audio") duration = audioDuration(uri, target) else Unit
            if (kind == "image") {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(target.absolutePath, bounds)
                width = bounds.outWidth.coerceAtLeast(0)
                height = bounds.outHeight.coerceAtLeast(0)
            }
        }
        scene.addAsset(asset)
        asset
    }.getOrNull()

    fun removeAsset(scene: Scene, asset: Asset): Boolean = runCatching {
        val file = MediaLibrary.file(scene, asset)
        file?.delete()
        scene.assets.removeAll { it.id == asset.id }
        scene.layers.removeAll { it.assetId == asset.id }
        save(scene)
        true
    }.getOrDefault(false)

    private fun audioDuration(uri: Uri, file: File): Double {
        val retriever = MediaMetadataRetriever()
        return runCatching {
            retriever.setDataSource(context, uri)
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
        }.recoverCatching {
            retriever.setDataSource(file.absolutePath)
            (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) / 1000.0
        }.getOrDefault(0.0).also { runCatching { retriever.release() } }
    }

    private fun displayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) cursor.getString(index) else null
        }
    }.getOrNull()

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[^\\p{L}\\p{N}._ -]+"), "_").trim().ifBlank { "asset" }
        return if (cleaned.contains('.')) cleaned else "$cleaned.bin"
    }

    private fun uniqueName(folder: File, name: String): String {
        if (!File(folder, name).exists()) return name
        val base = name.substringBeforeLast('.')
        val ext = name.substringAfterLast('.', "")
        var index = 2
        while (true) {
            val candidate = if (ext.isEmpty()) "$base-$index" else "$base-$index.$ext"
            if (!File(folder, candidate).exists()) return candidate
            index++
        }
    }

    fun importScene(text: String): Scene {
        val scene = Scene.fromProjectText(text)
        scene.id = "S" + System.currentTimeMillis().toString(36)
        save(scene)
        return scene
    }

    /** Adds a fresh copy so templates never overwrite an existing project. */
    fun createFrom(scene: Scene): Scene = scene.also {
        it.id = "S" + System.currentTimeMillis().toString(36)
        save(it)
    }

    fun duplicate(scene: Scene): Scene {
        val copy = Scene.fromProjectText(scene.toProjectString())
        copy.id = "S" + System.currentTimeMillis().toString(36)
        copy.name = "${scene.name} copy"
        // Assets are referenced by file name inside the project media folder.
        runCatching {
            val source = MediaLibrary.projectDir(scene.id)
            val target = MediaLibrary.projectDir(copy.id)
            if (source != null && target != null && source.exists()) {
                source.listFiles()?.forEach { file ->
                    if (file.isFile) file.copyTo(File(target, file.name), overwrite = true)
                }
            }
        }
        save(copy)
        return copy
    }

    fun exportText(scene: Scene): String = scene.toProjectString()

    fun importObject(obj: JSONObject): Scene = Scene.fromJson(obj)
}

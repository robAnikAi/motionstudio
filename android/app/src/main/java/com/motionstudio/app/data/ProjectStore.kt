package com.motionstudio.app.data

import android.content.Context
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import org.json.JSONObject
import java.io.File

/** Projects live as plain JSON files in the app sandbox, one file per scene. */
class ProjectStore(private val context: Context) {

    data class Entry(val id: String, val name: String, val updated: Long, val scene: Scene)

    private val dir: File = File(context.filesDir, "projects").apply { mkdirs() }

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

    fun delete(id: String): Boolean = runCatching { File(dir, "$id.json").delete() }.getOrDefault(false)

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

    fun duplicate(scene: Scene): Scene = scene.also {
        it.id = "S" + System.currentTimeMillis().toString(36)
        it.name = "${scene.name} copy"
        save(it)
    }

    fun exportText(scene: Scene): String = scene.toProjectString()

    fun importObject(obj: JSONObject): Scene = Scene.fromJson(obj)
}

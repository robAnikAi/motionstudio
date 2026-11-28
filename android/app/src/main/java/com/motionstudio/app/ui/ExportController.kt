package com.motionstudio.app.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.view.View
import android.widget.ArrayAdapter
import android.widget.ProgressBar
import android.widget.Spinner
import com.motionstudio.app.FfmpegVideoRenderer
import com.motionstudio.app.R
import com.motionstudio.app.model.Scene
import com.motionstudio.app.render.SceneRenderer
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/**
 * Renders the scene frame by frame and encodes it with FFmpeg.
 *
 * Frames are computed at their exact timestamps (never screen-recorded) and pushed
 * as JPEG into the encoder pipe, so a 10 second 1080p clip needs one bitmap of RAM.
 */
class ExportController(private val activity: Activity, private val scene: Scene) {

    private var cancelled = false
    private var progressDialog: AlertDialog? = null

    private val resolutions = listOf(
        "720p · 1280×720" to (1280 to 720),
        "1080p · 1920×1080" to (1920 to 1080),
        "1440p · 2560×1440" to (2560 to 1440),
        "4K · 3840×2160" to (3840 to 2160),
        "Как в сцене" to (scene.width to scene.height),
    )
    private val fpsChoices = listOf("24 fps" to 24, "30 fps" to 30, "60 fps" to 60)
    private val codecs = listOf(
        "Авто (лучший доступный)" to "auto",
        "H.264 · аппаратный" to "h264",
        "H.264 · программный" to "h264-sw",
        "H.265 · аппаратный" to "h265",
    )

    fun showOptions() {
        val view = activity.layoutInflater.inflate(R.layout.dialog_export, null)
        val spResolution = view.findViewById<Spinner>(R.id.sp_resolution)
        val spFps = view.findViewById<Spinner>(R.id.sp_fps)
        val spCodec = view.findViewById<Spinner>(R.id.sp_codec)
        bind(spResolution, resolutions.map { it.first }, 1)
        bind(spFps, fpsChoices.map { it.first }, 1)
        bind(spCodec, codecs.map { it.first }, 0)

        AlertDialog.Builder(activity)
            .setTitle("Экспорт видео")
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Рендерить") { _, _ ->
                val size = resolutions[spResolution.selectedItemPosition].second
                val fps = fpsChoices[spFps.selectedItemPosition].second
                val codec = codecs[spCodec.selectedItemPosition].second
                start(size.first, size.second, fps, codec)
            }
            .show()
    }

    private fun bind(spinner: Spinner, items: List<String>, selected: Int) {
        val adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(selected.coerceIn(0, items.size - 1))
    }

    private fun start(width: Int, height: Int, fps: Int, codec: String) {
        cancelled = false
        val evenWidth = (width / 2) * 2
        val evenHeight = (height / 2) * 2
        val frames = (scene.duration * fps).roundToInt().coerceAtLeast(1)
        val bitrate = (evenWidth.toDouble() * evenHeight * fps * 0.12 / 1000).roundToInt().coerceIn(2500, 40000)

        val dialog = activity.progressDialog("Подготовка FFmpeg…")
        dialog.show()
        progressDialog = dialog
        dialog.setButton(AlertDialog.BUTTON_NEGATIVE, "Отмена") { _, _ ->
            cancelled = true
            dialog.dismiss()
        }
        val bar = dialog.findViewById<ProgressBar>(android.R.id.progress)

        Thread {
            val encoder = FfmpegVideoRenderer(activity)
            try {
                val payload = JSONObject()
                    .put("width", evenWidth)
                    .put("height", evenHeight)
                    .put("fps", fps)
                    .put("frames", frames)
                    .put("codec", codec)
                    .put("bitrateKbps", bitrate)
                    .put("fileName", safeName() + ".mp4")
                val started = JSONObject(encoder.start(payload.toString()))
                if (!started.optBoolean("ok")) {
                    fail(started.optString("error", "FFmpeg не запустился"))
                    return@Thread
                }
                val renderer = SceneRenderer()
                var problem: String? = null
                for (index in 0 until frames) {
                    if (cancelled) break
                    val time = index.toDouble() / fps
                    val bitmap = renderer.renderBitmap(scene, time, evenWidth, evenHeight)
                    val buffer = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 92, buffer)
                    bitmap.recycle()
                    val frame = Base64.encodeToString(buffer.toByteArray(), Base64.NO_WRAP)
                    val pushed = JSONObject(encoder.pushFrame(frame))
                    if (!pushed.optBoolean("ok")) {
                        problem = pushed.optString("error", "кадр отклонён")
                        break
                    }
                    if (index % 2 == 0) {
                        val percent = (index * 100.0 / frames).roundToInt()
                        activity.runOnUiThread {
                            bar?.progress = percent
                        }
                    }
                }
                if (cancelled) {
                    encoder.cancel()
                    activity.runOnUiThread { dialog.dismiss() }
                    return@Thread
                }
                if (problem != null) {
                    encoder.cancel()
                    fail(problem)
                    return@Thread
                }
                activity.runOnUiThread { bar?.progress = 100 }
                val result = JSONObject(encoder.finish())
                activity.runOnUiThread {
                    dialog.dismiss()
                    progressDialog = null
                    showResult(result)
                }
            } catch (t: Throwable) {
                runCatching { encoder.cancel() }
                fail("${t.javaClass.simpleName}: ${t.message}")
            }
        }.start()
    }

    private fun fail(message: String) {
        activity.runOnUiThread {
            progressDialog?.dismiss()
            progressDialog = null
            AlertDialog.Builder(activity)
                .setTitle("Экспорт не удался")
                .setMessage(message)
                .setPositiveButton("Закрыть", null)
                .show()
        }
    }

    private fun showResult(result: JSONObject) {
        if (!result.optBoolean("ok")) {
            fail(result.optString("error", "неизвестная ошибка"))
            return
        }
        val path = result.optString("path")
        val uri = result.optString("uri")
        val bytes = result.optLong("bytes")
        val frames = result.optInt("frames")
        val encoder = result.optString("encoder")
        val seconds = result.optLong("elapsedMs") / 1000.0
        val message = buildString {
            append("Файл: ").append(path).append("\n\n")
            append("Размер: ").append(String.format("%.1f МБ", bytes / 1024.0 / 1024.0)).append("\n")
            append("Кадров: ").append(frames).append("\n")
            append("Кодек: ").append(encoder).append("\n")
            append("Время рендера: ").append(String.format("%.1f c", seconds))
            val note = result.optString("note")
            if (note.isNotBlank()) append("\n\n").append(note)
        }
        AlertDialog.Builder(activity)
            .setTitle("Готово")
            .setMessage(message)
            .setNegativeButton("Закрыть", null)
            .setPositiveButton("Открыть") { _, _ ->
                if (uri.isNotBlank()) {
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW).apply {
                            setDataAndType(Uri.parse(uri), "video/mp4")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        })
                    }.onFailure { activity.toast("Не нашлось приложения для просмотра видео") }
                } else {
                    activity.toast("Файл лежит в Download/MotionStudio")
                }
            }
            .show()
    }

    private fun safeName(): String =
        scene.name.replace(Regex("[^\\p{L}\\p{N}_ -]+"), "_").trim().ifBlank { "motionstudio" }
}

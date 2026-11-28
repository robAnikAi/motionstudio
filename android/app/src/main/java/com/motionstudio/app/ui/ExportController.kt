package com.motionstudio.app.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.Base64
import android.widget.ArrayAdapter
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import com.motionstudio.app.FfmpegVideoRenderer
import com.motionstudio.app.R
import com.motionstudio.app.data.MediaLibrary
import com.motionstudio.app.model.Scene
import com.motionstudio.app.render.SceneRenderer
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Renders the scene frame by frame and encodes it with FFmpeg.
 *
 * Frames are computed at their exact timestamps (never screen-recorded) and pushed
 * as JPEG into the encoder pipe, so a 10 second 1080p clip needs one bitmap of RAM.
 * The output resolution is always the project resolution: it is chosen once, when
 * the project is created, and the export can never change it.
 */
class ExportController(private val activity: Activity, private val scene: Scene) {

    private var cancelled = false
    private var progressDialog: AlertDialog? = null

    private val fpsChoices = listOf("24 fps" to 24, "30 fps" to 30, "60 fps" to 60)
    private val codecs = listOf(
        "Авто (лучший доступный)" to "auto",
        "H.264 · аппаратный" to "h264",
        "H.264 · программный" to "h264-sw",
        "H.265 · аппаратный" to "h265",
    )

    private var from = 0.0
    private var to = scene.duration

    fun showOptions() {
        val view = activity.layoutInflater.inflate(R.layout.dialog_export, null)
        val spFps = view.findViewById<Spinner>(R.id.sp_fps)
        val spCodec = view.findViewById<Spinner>(R.id.sp_codec)
        val tvResolution = view.findViewById<TextView>(R.id.tv_resolution)
        val sbStart = view.findViewById<SeekBar>(R.id.sb_start)
        val sbEnd = view.findViewById<SeekBar>(R.id.sb_end)
        val tvStart = view.findViewById<TextView>(R.id.tv_start)
        val tvEnd = view.findViewById<TextView>(R.id.tv_end)
        val tvLength = view.findViewById<TextView>(R.id.tv_length)

        tvResolution.text = "${scene.width}×${scene.height} · 🔒"
        bind(spFps, fpsChoices.map { it.first }, 1)
        bind(spCodec, codecs.map { it.first }, 0)

        from = 0.0
        to = scene.duration
        sbStart.progress = 0
        sbEnd.progress = 1000

        fun refresh() {
            tvStart.text = "Начало · ${formatTime(from)}"
            tvEnd.text = "Конец · ${formatTime(to)}"
            tvLength.text = "Длительность рендера: ${String.format("%.1f", to - from)} c · ${max(1, ((to - from) * scene.fps).roundToInt())} кадров при ${scene.fps} fps"
        }
        refresh()

        sbStart.setOnSeekBarChangeListener(object : SimpleSeek() {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                from = scene.duration * progress / 1000.0
                val minimumEnd = min(scene.duration, from + 0.2)
                if (to < minimumEnd) {
                    to = minimumEnd
                    sbEnd.progress = (to / scene.duration * 1000).roundToInt().coerceIn(0, 1000)
                }
                refresh()
            }
        })
        sbEnd.setOnSeekBarChangeListener(object : SimpleSeek() {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                to = scene.duration * progress / 1000.0
                val maximumStart = max(0.0, to - 0.2)
                if (from > maximumStart) {
                    from = maximumStart
                    sbStart.progress = (from / scene.duration * 1000).roundToInt().coerceIn(0, 1000)
                }
                refresh()
            }
        })

        AlertDialog.Builder(activity)
            .setTitle("Экспорт видео")
            .setView(view)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Рендерить") { _, _ ->
                val fps = fpsChoices[spFps.selectedItemPosition].second
                val codec = codecs[spCodec.selectedItemPosition].second
                start(from, to, fps, codec)
            }
            .show()
    }

    private fun bind(spinner: Spinner, items: List<String>, selected: Int) {
        val adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinner.adapter = adapter
        spinner.setSelection(selected.coerceIn(0, items.size - 1))
    }

    private fun formatTime(value: Double): String {
        val minutes = (value / 60).toInt()
        val seconds = value - minutes * 60
        return String.format("%02d:%04.1f", minutes, seconds)
    }

    private fun start(rangeFrom: Double, rangeTo: Double, fps: Int, codec: String) {
        cancelled = false
        // The project resolution is the only output size; nothing rescales it.
        val width = (scene.width / 2) * 2
        val height = (scene.height / 2) * 2
        val start = rangeFrom.coerceIn(0.0, scene.duration)
        val end = rangeTo.coerceIn(start + 0.1, scene.duration)
        val frames = ((end - start) * fps).roundToInt().coerceAtLeast(1)
        val bitrate = (width.toDouble() * height * fps * 0.12 / 1000).roundToInt().coerceIn(2500, 40000)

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
                    .put("width", width)
                    .put("height", height)
                    .put("fps", fps)
                    .put("frames", frames)
                    .put("codec", codec)
                    .put("bitrateKbps", bitrate)
                    .put("fileName", safeName() + ".mp4")
                    .put("audio", audioClips(start, end))
                val started = JSONObject(encoder.start(payload.toString()))
                if (!started.optBoolean("ok")) {
                    fail(started.optString("error", "FFmpeg не запустился"))
                    return@Thread
                }
                val renderer = SceneRenderer()
                var problem: String? = null
                for (index in 0 until frames) {
                    if (cancelled) break
                    val time = start + index.toDouble() / fps
                    val bitmap = renderer.renderBitmap(scene, time, width, height)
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

    /** Audio layers of the export window, trimmed to it, for FFmpeg's filter graph. */
    private fun audioClips(start: Double, end: Double): JSONArray {
        val clips = JSONArray()
        scene.layers.filter { it.type == "audio" && it.visible }.forEach { layer ->
            val (layerStart, layerEnd) = scene.audioRange(layer)
            val clipStart = max(start, layerStart)
            val clipEnd = min(end, layerEnd)
            if (clipEnd - clipStart < 0.05) return@forEach
            val file = MediaLibrary.file(scene, scene.assetFor(layer)) ?: return@forEach
            clips.put(
                JSONObject()
                    .put("path", file.absolutePath)
                    .put("delayMs", ((clipStart - start) * 1000).roundToInt().coerceAtLeast(0))
                    .put("sourceMs", ((clipStart - layerStart) * 1000).roundToInt().coerceAtLeast(0))
                    .put("durationMs", ((clipEnd - clipStart) * 1000).roundToInt().coerceAtLeast(60))
                    .put("volume", layer.num("volume", clipStart).coerceIn(0f, 1f))
                    .put("fadeIn", layer.num("fadeIn", clipStart).coerceAtLeast(0f))
                    .put("fadeOut", layer.num("fadeOut", clipStart).coerceAtLeast(0f)),
            )
        }
        return clips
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

    private abstract class SimpleSeek : SeekBar.OnSeekBarChangeListener {
        override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
        override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
    }
}

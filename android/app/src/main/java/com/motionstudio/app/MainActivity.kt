package com.motionstudio.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.motionstudio.app.data.ProjectStore
import com.motionstudio.app.data.Templates
import com.motionstudio.app.model.Gradient
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import com.motionstudio.app.model.Stop
import com.motionstudio.app.render.SceneRenderer
import com.motionstudio.app.ui.Palette
import com.motionstudio.app.ui.SheetItem
import com.motionstudio.app.ui.accentDrawable
import com.motionstudio.app.ui.askText
import com.motionstudio.app.ui.choose
import com.motionstudio.app.ui.dp
import com.motionstudio.app.ui.pickSheet
import com.motionstudio.app.ui.rounded
import com.motionstudio.app.ui.textView
import com.motionstudio.app.ui.toast
import java.io.File
import kotlin.math.min
import kotlin.math.roundToInt

/** Project browser: create, import, duplicate and open scenes. */
class MainActivity : Activity() {

    private lateinit var store: ProjectStore
    private lateinit var projectList: LinearLayout
    private lateinit var templateRow: LinearLayout
    private lateinit var emptyHint: TextView
    private val renderer = SceneRenderer()
    private val thumbCache = mutableMapOf<String, Bitmap>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_home)
        store = ProjectStore(this)
        projectList = findViewById(R.id.project_list)
        templateRow = findViewById(R.id.template_row)
        emptyHint = findViewById(R.id.empty_hint)

        findViewById<TextView>(R.id.version_chip).text = "v${BuildConfig.VERSION_NAME} · Kotlin native"
        findViewById<View>(R.id.btn_new_project).setOnClickListener { createProject() }
        findViewById<View>(R.id.btn_import_json).setOnClickListener { importProject() }
        findViewById<View>(R.id.btn_about).setOnClickListener { showAbout() }

        buildTemplates()
    }

    override fun onResume() {
        super.onResume()
        refreshProjects()
    }

    /* ------------------------------------------------------------- projects */

    private fun refreshProjects() {
        val entries = store.entries()
        projectList.removeAllViews()
        emptyHint.visibility = if (entries.isEmpty()) View.VISIBLE else View.GONE
        entries.forEach { entry ->
            projectList.addView(projectCard(entry))
        }
    }

    private fun projectCard(entry: ProjectStore.Entry): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Palette.SURFACE, dp(18f).toFloat(), Palette.LINE)
            setPadding(dp(10f), dp(10f), dp(14f), dp(10f))
            isClickable = true
            isLongClickable = true
            setOnClickListener { openEditor(entry.id) }
            setOnLongClickListener { projectMenu(entry); true }
        }
        val thumb = ImageView(this).apply {
            setImageBitmap(thumbFor(entry))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.BLACK, dp(12f).toFloat())
            clipToOutline = true
        }
        column.addView(thumb, LinearLayout.LayoutParams(dp(112f), dp(66f)))

        val textColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), 0, dp(8f), 0)
        }
        textColumn.addView(textView(entry.name, 15f, Palette.TEXT, bold = true))
        val meta = "${entry.scene.layers.size} сл. · ${String.format("%.1f", entry.scene.duration)} c · " +
            "${entry.scene.width}×${entry.scene.height}"
        textColumn.addView(textView(meta, 11f, Palette.MUTED))
        textColumn.addView(chipRow(entry.scene))
        column.addView(textColumn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        column.addView(textView("›", 22f, Palette.MUTED))
        val params = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(10f)
        column.layoutParams = params
        return column
    }

    private fun chipRow(scene: Scene): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6f), 0, 0)
        }
        val animated = scene.layers.count { it.hasAnimation() }
        row.addView(smallChip("${scene.fps} fps"))
        if (animated > 0) {
            val chip = smallChip("$animated анимир.")
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginStart = dp(6f)
            row.addView(chip, lp)
        }
        return row
    }

    private fun smallChip(label: String): TextView = TextView(this).apply {
        text = label
        textSize = 10f
        setTextColor(Palette.MUTED)
        setPadding(dp(7f), dp(2f), dp(7f), dp(2f))
        background = rounded(Palette.SURFACE_ALT, dp(99f).toFloat(), Palette.LINE)
    }

    private fun thumbFor(entry: ProjectStore.Entry): Bitmap =
        thumbCache.getOrPut(entry.id + entry.updated) {
            runCatching { renderer.thumbnail(entry.scene, dp(112f).coerceAtLeast(112), dp(66f).coerceAtLeast(66)) }
                .getOrElse { Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888) }
        }

    private fun projectMenu(entry: ProjectStore.Entry) {
        val actions = listOf("Открыть", "Переименовать", "Дублировать", "Экспорт JSON", "Удалить")
        AlertDialog.Builder(this)
            .setTitle(entry.name)
            .setItems(actions.toTypedArray()) { _, index ->
                when (index) {
                    0 -> openEditor(entry.id)
                    1 -> askText("Название проекта", entry.name) { value ->
                        if (value.isNotBlank()) {
                            entry.scene.name = value.trim()
                            store.save(entry.scene)
                            refreshProjects()
                        }
                    }
                    2 -> {
                        val copy = store.duplicate(entry.scene)
                        toast("Создана копия «${copy.name}»")
                        refreshProjects()
                    }
                    3 -> exportJson(entry.scene)
                    4 -> AlertDialog.Builder(this)
                        .setTitle("Удалить проект?")
                        .setMessage("«${entry.name}» будет удалён без возможности восстановления.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Удалить") { _, _ ->
                            store.delete(entry.id)
                            thumbCache.keys.removeAll { it.startsWith(entry.id) }
                            refreshProjects()
                        }
                        .show()
                }
            }
            .show()
    }

    private fun createProject() {
        askText("Название проекта", "Новый проект") { name ->
            val formats = listOf(
                Triple("16:9", "1920×1080 · YouTube", 1920 to 1080),
                Triple("9:16", "1080×1920 · Reels", 1080 to 1920),
                Triple("1:1", "1080×1080 · квадрат", 1080 to 1080),
                Triple("4:3", "1440×1080 · классика", 1440 to 1080),
            )
            val items = formats.map { format ->
                SheetItem(format.second, format.first, aspectPreview(format.third.first, format.third.second))
            }
            pickSheet(
                "Формат кадра",
                "Разрешение выбирается один раз — потом его нельзя изменить ни в редакторе, ни при экспорте.",
                items,
            ) { index ->
                val (width, height) = formats[index].third
                val durations = listOf(5.0, 8.0, 10.0, 15.0, 30.0)
                pickSheet(
                    "Длительность",
                    "Её всегда можно поменять в свойствах сцены.",
                    durations.map { seconds ->
                        SheetItem("${seconds.roundToInt()} секунд", "${(seconds * 60).roundToInt()} кадров", glyph = "⏱")
                    },
                ) { durationIndex ->
                    val scene = starterScene(
                        name.trim().ifBlank { "Без названия" },
                        width,
                        height,
                        durations[durationIndex],
                    )
                    store.createFrom(scene)
                    openEditor(scene.id)
                }
            }
        }
    }

    /** Small frame-outline picture for the format sheet. */
    private fun aspectPreview(width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(200, 116, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#07090E"))
        val scale = min(176f / width, 92f / height)
        val w = width * scale
        val h = height * scale
        val left = (200 - w) / 2f
        val top = (116 - h) / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.ACCENT
            style = Paint.Style.STROKE
            strokeWidth = 3f
        }
        canvas.drawRoundRect(RectF(left, top, left + w, top + h), 6f, 6f, paint)
        paint.style = Paint.Style.FILL
        paint.color = Color.argb(40, 110, 139, 255)
        canvas.drawRoundRect(RectF(left, top, left + w, top + h), 6f, 6f, paint)
        return bitmap
    }

    private fun starterScene(name: String, width: Int, height: Int, seconds: Double = 8.0): Scene {
        val scene = Scene.create(name, width, height, seconds, 60)
        scene.background = "#080A12"
        scene.backgroundGradient = Gradient(
            "linear", 120.0,
            mutableListOf(Stop("#131B36", 0.0), Stop("#080A12", 1.0)),
        )
        val title = Layer.create("text").apply {
            this.name = "Title"
            text = "YOUR TITLE"
            x = width / 2f
            y = height / 2f
            fontSize = width / 12f
            fill = "#FFFFFF"
            letterSpacing = 6f
            glowColor = "#5B8CFF"
            glowSize = 26f
        }
        title.setKeyframe("opacity", 0.0, 0.0, "easeOutCubic")
        title.setKeyframe("opacity", 0.8, 1.0, "easeOutCubic")
        title.setKeyframe("scaleX", 0.0, 0.92, "easeOutBack")
        title.setKeyframe("scaleX", 0.9, 1.0, "easeOutBack")
        title.setKeyframe("scaleY", 0.0, 0.92, "easeOutBack")
        title.setKeyframe("scaleY", 0.9, 1.0, "easeOutBack")
        scene.add(title)
        return scene
    }

    private fun importProject() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { startActivityForResult(intent, REQUEST_IMPORT) }
            .onFailure { toast("Не найдено приложение для выбора файла") }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_IMPORT || resultCode != RESULT_OK) return
        val uri: Uri = data?.data ?: return
        runCatching {
            val text = contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                ?: error("не удалось прочитать файл")
            val scene = store.importScene(text)
            toast("Импортирован «${scene.name}»")
            refreshProjects()
            openEditor(scene.id)
        }.onFailure { toast("Это не файл проекта MotionStudio: ${it.message}") }
    }

    private fun openEditor(sceneId: String) {
        startActivity(Intent(this, EditorActivity::class.java).putExtra(EditorActivity.EXTRA_SCENE_ID, sceneId))
    }

    private fun exportJson(scene: Scene) {
        runCatching {
            val sink = ExportSink(this)
            val name = scene.name.replace(Regex("[^\\p{L}\\p{N}_ -]+"), "_") + ".json"
            val begun = org.json.JSONObject(sink.begin(name, "application/json"))
            if (!begun.optBoolean("ok")) error(begun.optString("error"))
            sink.appendBytes(scene.toProjectString().toByteArray())
            val done = org.json.JSONObject(sink.finish())
            toast("Сохранено: ${done.optString("path")}")
        }.onFailure { toast("Не удалось сохранить: ${it.message}") }
    }

    private fun showAbout() {
        AlertDialog.Builder(this)
            .setTitle("MotionStudio ${BuildConfig.VERSION_NAME}")
            .setMessage(
                "Нативный редактор motion-графики для Android.\n\n" +
                    "• Сцены и keyframe-анимация на Kotlin\n" +
                    "• Папка проекта: звуки и картинки можно ставить на таймлайн много раз\n" +
                    "• 3D-объекты и 3D-камера на том же таймлайне, что и плоские слои\n" +
                    "• Разрешение выбирается при создании проекта и не меняется\n" +
                    "• Рендер на Canvas, экспорт MP4 со звуком через FFmpeg\n" +
                    "• Шаблоны, импорт JSON, тёмная тема\n" +
                    "• Файлы сохраняются в Download/MotionStudio\n\n" +
                    "Версия 2.0.0-build.",
            )
            .setPositiveButton("Закрыть", null)
            .show()
    }

    /* ------------------------------------------------------------ templates */

    private fun buildTemplates() {
        Templates.all().forEach { template ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = rounded(Palette.SURFACE, dp(18f).toFloat(), Palette.LINE)
                setPadding(dp(10f), dp(10f), dp(10f), dp(12f))
                isClickable = true
                setOnClickListener {
                    val scene = template.build()
                    store.createFrom(scene)
                    openEditor(scene.id)
                }
            }
            val preview = ImageView(this).apply {
                setImageBitmap(renderer.thumbnail(template.build(), dp(196f), dp(110f), 1.2))
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(Color.BLACK, dp(12f).toFloat())
                clipToOutline = true
            }
            card.addView(preview, LinearLayout.LayoutParams(dp(196f), dp(110f)))
            card.addView(textView(template.title, 14f, Palette.TEXT, bold = true).apply {
                setPadding(0, dp(8f), 0, 0)
            })
            card.addView(textView(template.subtitle, 11f, Palette.MUTED))
            val params = LinearLayout.LayoutParams(dp(216f), LinearLayout.LayoutParams.WRAP_CONTENT)
            params.marginEnd = dp(10f)
            card.layoutParams = params
            templateRow.addView(card)
        }
    }

    companion object {
        private const val REQUEST_IMPORT = 41
    }
}

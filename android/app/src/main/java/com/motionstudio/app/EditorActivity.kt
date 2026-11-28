package com.motionstudio.app

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.motionstudio.app.data.MediaLibrary
import com.motionstudio.app.data.ProjectStore
import com.motionstudio.app.model.Asset
import com.motionstudio.app.model.Colors
import com.motionstudio.app.model.Gradient
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import com.motionstudio.app.model.Stop
import com.motionstudio.app.render.Scene3D
import com.motionstudio.app.render.SceneRenderer
import com.motionstudio.app.ui.ExportController
import com.motionstudio.app.ui.Palette
import com.motionstudio.app.ui.SheetItem
import com.motionstudio.app.ui.StageView
import com.motionstudio.app.ui.TimelineRow
import com.motionstudio.app.ui.TimelineView
import com.motionstudio.app.ui.askText
import com.motionstudio.app.ui.choose
import com.motionstudio.app.ui.dp
import com.motionstudio.app.ui.pickColor
import com.motionstudio.app.ui.pickSheet
import com.motionstudio.app.ui.rounded
import com.motionstudio.app.ui.textView
import com.motionstudio.app.ui.toast
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** The editor: stage preview, layer list, media folder, property inspector and timeline. */
class EditorActivity : Activity() {

    companion object {
        const val EXTRA_SCENE_ID = "sceneId"
        private const val REQUEST_AUDIO = 51
        private const val REQUEST_IMAGE = 52
    }

    private lateinit var store: ProjectStore
    private lateinit var scene: Scene
    private lateinit var stage: StageView
    private lateinit var timeline: TimelineView
    private lateinit var layersList: LinearLayout
    private lateinit var propsList: LinearLayout
    private lateinit var mediaList: LinearLayout
    private lateinit var layersScroll: View
    private lateinit var propsScroll: View
    private lateinit var mediaScroll: View
    private lateinit var timelineHolder: View
    private lateinit var tvTitle: TextView
    private lateinit var tvSubtitle: TextView
    private lateinit var tvTime: TextView
    private lateinit var chipTime: TextView
    private lateinit var chipSize: TextView
    private lateinit var btnPlay: TextView
    private lateinit var tabLayers: TextView
    private lateinit var tabProps: TextView
    private lateinit var tabTimeline: TextView
    private lateinit var tabMedia: TextView

    private val renderer = SceneRenderer()
    private var selectedId: String? = null
    private var time = 0.0
    private var playing = false
    private var lastFrameNanos = 0L
    private var tab = 0

    private val audioPlayers = mutableListOf<MediaPlayer>()
    private var previewPlayer: MediaPlayer? = null

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (!playing) return
            if (lastFrameNanos == 0L) lastFrameNanos = frameTimeNanos
            val delta = (frameTimeNanos - lastFrameNanos) / 1_000_000_000.0
            lastFrameNanos = frameTimeNanos
            time += delta.coerceAtMost(0.1)
            if (time >= scene.duration) {
                time = scene.duration
                setPlaying(false)
            }
            syncStage()
            if (playing) Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ProjectStore(this)
        val id = intent.getStringExtra(EXTRA_SCENE_ID)
        val loaded = id?.let { store.load(it) }
        if (loaded == null) {
            toast("Проект не найден")
            finish()
            return
        }
        scene = loaded
        setContentView(R.layout.activity_editor)
        bindViews()
        selectedId = scene.layers.lastOrNull()?.id
        stage.scene = scene
        stage.selectedId = selectedId
        setTab(0)
        refreshAll()
    }

    override fun onPause() {
        super.onPause()
        setPlaying(false)
        stopPreview()
        store.save(scene)
    }

    override fun onDestroy() {
        super.onDestroy()
        stopTimelineAudio()
        stopPreview()
    }

    /* --------------------------------------------------------------- wiring */

    private fun bindViews() {
        stage = findViewById(R.id.stage_view)
        timeline = findViewById(R.id.timeline_view)
        layersList = findViewById(R.id.layers_list)
        propsList = findViewById(R.id.props_list)
        mediaList = findViewById(R.id.media_list)
        layersScroll = findViewById(R.id.layers_scroll)
        propsScroll = findViewById(R.id.props_scroll)
        mediaScroll = findViewById(R.id.media_scroll)
        timelineHolder = findViewById(R.id.timeline_holder)
        tvTitle = findViewById(R.id.tv_title)
        tvSubtitle = findViewById(R.id.tv_subtitle)
        tvTime = findViewById(R.id.tv_time)
        chipTime = findViewById(R.id.chip_time)
        chipSize = findViewById(R.id.chip_size)
        btnPlay = findViewById(R.id.btn_play)
        tabLayers = findViewById(R.id.tab_layers)
        tabProps = findViewById(R.id.tab_props)
        tabTimeline = findViewById(R.id.tab_timeline)
        tabMedia = findViewById(R.id.tab_media)

        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_export).setOnClickListener {
            setPlaying(false)
            ExportController(this, scene).showOptions()
        }
        findViewById<View>(R.id.btn_rewind).setOnClickListener { seek(0.0) }
        findViewById<View>(R.id.btn_forward).setOnClickListener { seek(scene.duration) }
        findViewById<View>(R.id.btn_keyframe).setOnClickListener { addKeyframesForTransform() }
        btnPlay.setOnClickListener { setPlaying(!playing) }
        findViewById<View>(R.id.btn_add_layer).setOnClickListener { addLayerSheet() }
        findViewById<View>(R.id.btn_duplicate).setOnClickListener { duplicateLayer() }
        findViewById<View>(R.id.btn_delete_layer).setOnClickListener { deleteLayer() }

        tabLayers.setOnClickListener { setTab(0) }
        tabProps.setOnClickListener { setTab(1) }
        tabTimeline.setOnClickListener { setTab(2) }
        tabMedia.setOnClickListener { setTab(3) }

        tvTitle.setOnClickListener {
            askText("Название сцены", scene.name) { value ->
                if (value.isNotBlank()) {
                    scene.name = value.trim()
                    store.save(scene)
                    updateHeader()
                }
            }
        }

        stage.onLayerTouched = { layer ->
            selectedId = layer?.id
            stage.selectedId = selectedId
            if (tab == 0) buildLayers() else if (tab == 1) buildProps()
            buildTimelineRows()
        }
        stage.onLayerDragged = {
            refreshTimelineRows()
            if (tab == 1) buildProps()
        }

        timeline.onSeek = { value -> seek(value) }
        timeline.onRowSelected = { row -> selectLayer(row.layerId) }
        timeline.onKeyframeTapped = { row, keyTime ->
            selectLayer(row.layerId)
            seek(keyTime)
            if (row.prop != null) setTab(1)
        }
        updateHeader()
    }

    private fun updateHeader() {
        tvTitle.text = scene.name
        val animated = scene.layers.count { it.hasAnimation() }
        val media = if (scene.assets.isEmpty()) "" else " · ${scene.assets.size} файлов"
        val threeD = if (Scene3D.has3D(scene)) " · 3D" else ""
        tvSubtitle.text = "${scene.layers.size} слоёв · $animated анимир.$media$threeD"
        chipSize.text = "${scene.width}×${scene.height} · 🔒"
    }

    private fun setTab(index: Int) {
        tab = index
        layersScroll.visibility = if (index == 0) View.VISIBLE else View.GONE
        propsScroll.visibility = if (index == 1) View.VISIBLE else View.GONE
        timelineHolder.visibility = if (index == 2) View.VISIBLE else View.GONE
        mediaScroll.visibility = if (index == 3) View.VISIBLE else View.GONE
        listOf(tabLayers, tabProps, tabTimeline, tabMedia).forEachIndexed { i, view ->
            val active = i == index
            view.setTextColor(if (active) Palette.TEXT else Palette.MUTED)
            view.setTypeface(view.typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            view.background = if (active) rounded(Palette.SURFACE, dp(10f).toFloat(), Palette.LINE) else null
        }
        when (index) {
            0 -> buildLayers()
            1 -> buildProps()
            2 -> buildTimelineRows()
            else -> buildMedia()
        }
    }

    private fun selectedLayer(): Layer? = scene.findLayer(selectedId)

    private fun selectLayer(id: String?) {
        selectedId = id
        stage.selectedId = id
        buildLayers()
        if (tab == 1) buildProps()
        if (tab == 2) buildTimelineRows()
    }

    /* ------------------------------------------------------------- playback */

    private fun setPlaying(value: Boolean) {
        if (value && time >= scene.duration - 0.001) time = 0.0
        playing = value
        lastFrameNanos = 0L
        btnPlay.text = if (value) "II" else "▶"
        if (value) {
            startTimelineAudio()
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } else {
            stopTimelineAudio()
        }
    }

    private fun seek(value: Double) {
        val wasPlaying = playing
        if (wasPlaying) setPlaying(false)
        time = value.coerceIn(0.0, scene.duration)
        syncStage()
        if (tab == 1) buildProps()
        if (wasPlaying) setPlaying(true)
    }

    private fun syncStage() {
        stage.time = time
        timeline.time = time
        chipTime.text = formatTime(time)
        tvTime.text = "${formatTime(time)} / ${formatTime(scene.duration)}"
    }

    private fun formatTime(value: Double): String {
        val minutes = (value / 60).toInt()
        val seconds = value - minutes * 60
        return String.format("%02d:%04.1f", minutes, seconds)
    }

    private fun refreshAll() {
        stage.scene = scene
        stage.time = time
        stage.selectedId = selectedId
        timeline.duration = scene.duration
        timeline.time = time
        updateHeader()
        syncStage()
        when (tab) {
            0 -> buildLayers()
            1 -> buildProps()
            2 -> buildTimelineRows()
            else -> buildMedia()
        }
    }

    /* ---------------------------------------------------------- audio preview */

    /** Plays the audio layers that are under the playhead while the timeline runs. */
    private fun startTimelineAudio() {
        stopTimelineAudio()
        scene.layers.filter { it.type == "audio" && it.visibleAt(time) }.forEach { layer ->
            val (start, end) = scene.audioRange(layer)
            if (time > end || end <= start) return@forEach
            val file = MediaLibrary.file(scene, scene.assetFor(layer)) ?: return@forEach
            runCatching {
                val player = MediaPlayer()
                player.setDataSource(file.absolutePath)
                player.prepare()
                player.seekTo(((time - start) * 1000).toInt().coerceAtLeast(0))
                val level = layer.num("volume", time).coerceIn(0f, 1f)
                player.setVolume(level, level)
                player.start()
                audioPlayers.add(player)
            }
        }
    }

    private fun stopTimelineAudio() {
        audioPlayers.forEach { player ->
            runCatching { player.stop() }
            runCatching { player.release() }
        }
        audioPlayers.clear()
    }

    private fun stopPreview() {
        runCatching { previewPlayer?.release() }
        previewPlayer = null
    }

    private fun previewAsset(asset: Asset) {
        stopPreview()
        previewPlayer = runCatching {
            val file = MediaLibrary.file(scene, asset) ?: error("файл не найден")
            MediaPlayer().apply {
                setDataSource(file.absolutePath)
                prepare()
                start()
            }
        }.getOrNull()
    }

    /* --------------------------------------------------------------- layers */

    private fun glyphFor(layer: Layer): String = when (layer.type) {
        "text" -> "T"
        "circle", "ellipse" -> "◯"
        "line" -> "─"
        "triangle" -> "▲"
        "particles" -> "✦"
        "group" -> "▤"
        "image" -> "▣"
        "audio" -> "♪"
        "cube" -> "◧"
        "sphere" -> "◍"
        "plane" -> "▱"
        "camera3d" -> "◉"
        else -> "▭"
    }

    /** Front-most layer first, like every other timeline editor. */
    private fun orderedForList(): List<Pair<Layer, Int>> = scene.orderedLayers().reversed()

    private fun buildLayers() {
        layersList.removeAllViews()
        if (scene.layers.isEmpty()) {
            layersList.addView(textView("Слоёв пока нет — добавьте текст, фигуру или 3D-объект кнопкой «＋ Слой».", 13f, Palette.MUTED))
            return
        }
        orderedForList().forEach { (layer, depth) -> layersList.addView(layerRow(layer, depth)) }
    }

    private fun layerRow(layer: Layer, depth: Int): View {
        val selected = layer.id == selectedId
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = if (selected) rounded(Palette.SURFACE, dp(12f).toFloat(), Palette.ACCENT) else rounded(Palette.SURFACE_ALT, dp(12f).toFloat(), Color.TRANSPARENT)
            setPadding(dp(8f), dp(8f), dp(4f), dp(8f))
            isClickable = true
            isLongClickable = true
            setOnClickListener { selectLayer(layer.id) }
            setOnLongClickListener { layerMenu(layer); true }
        }
        if (depth > 0) row.setPadding(dp(8f + 16f * depth), dp(8f), dp(4f), dp(8f))

        val glyph = TextView(this).apply {
            text = glyphFor(layer)
            textSize = 13f
            gravity = Gravity.CENTER
            setTextColor(Palette.ACCENT)
            background = rounded(Color.argb(30, 110, 139, 255), dp(9f).toFloat())
        }
        row.addView(glyph, LinearLayout.LayoutParams(dp(30f), dp(30f)))

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10f), 0, dp(6f), 0)
        }
        column.addView(textView(layer.name, 13f, if (layer.visible) Palette.TEXT else Palette.MUTED, bold = selected))
        val keyframes = layer.animatedProps().sumOf { layer.tracks[it]?.size ?: 0 }
        val meta = buildString {
            append(metaFor(layer))
            if (keyframes > 0) append(" · ◆ $keyframes")
            if (!layer.visible) append(" · скрыт")
        }
        column.addView(textView(meta, 10f, Palette.MUTED))
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        row.addView(reorderButton("▲", layer) { moveLayer(layer, 1) })
        row.addView(reorderButton("▼", layer) { moveLayer(layer, -1) })

        val eye = TextView(this).apply {
            text = if (layer.visible) "●" else "○"
            textSize = 15f
            setTextColor(if (layer.visible) Palette.ACCENT else Palette.MUTED)
            setPadding(dp(6f), dp(4f), dp(8f), dp(4f))
            setOnClickListener {
                layer.visible = !layer.visible
                store.save(scene)
                buildLayers()
                stage.invalidate()
            }
        }
        row.addView(eye)

        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(6f)
        row.layoutParams = params
        return row
    }

    private fun metaFor(layer: Layer): String = when (layer.type) {
        "audio" -> {
            val asset = scene.assetFor(layer)
            "звук · ${asset?.name ?: "нет файла"}"
        }
        "image" -> "картинка · ${scene.assetFor(layer)?.name ?: "нет файла"}"
        "camera3d" -> "3D камера · ${layer.num("fov", time).roundToInt()}°"
        else -> if (Scene3D.is3D(layer)) "3D · ${layer.type}" else layer.type
    }

    private fun reorderButton(label: String, layer: Layer, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(Palette.MUTED)
            gravity = Gravity.CENTER
            setPadding(dp(6f), dp(4f), dp(6f), dp(4f))
            setOnClickListener {
                onClick()
                toast("«${layer.name}»: ${if (label == "▲") "выше" else "ниже"}")
            }
        }

    /** Moves a layer forward ([delta] > 0) or backward among its siblings. */
    private fun moveLayer(layer: Layer, delta: Int) {
        val siblings = scene.layers.withIndex().filter { it.value.parentId == layer.parentId }.toMutableList()
        val position = siblings.indexOfFirst { it.value.id == layer.id }
        if (position < 0) return
        val target = position + delta
        if (target < 0 || target >= siblings.size) {
            toast(if (delta > 0) "Слой уже сверху" else "Слой уже снизу")
            return
        }
        val other = siblings[target].value
        val a = scene.layers.indexOfFirst { it.id == layer.id }
        val b = scene.layers.indexOfFirst { it.id == other.id }
        if (a < 0 || b < 0) return
        val tmp = scene.layers[a]
        scene.layers[a] = scene.layers[b]
        scene.layers[b] = tmp
        store.save(scene)
        refreshAll()
    }

    private fun layerMenu(layer: Layer) {
        val actions = listOf("Переименовать", "Выше", "Ниже", "Дублировать", "Сбросить анимацию", "Удалить")
        AlertDialog.Builder(this)
            .setTitle(layer.name)
            .setItems(actions.toTypedArray()) { _, index ->
                when (index) {
                    0 -> askText("Имя слоя", layer.name) { value ->
                        if (value.isNotBlank()) {
                            layer.name = value.trim()
                            buildLayers()
                            store.save(scene)
                        }
                    }
                    1 -> moveLayer(layer, 1)
                    2 -> moveLayer(layer, -1)
                    3 -> duplicateLayer(layer)
                    4 -> {
                        layer.tracks.clear()
                        refreshAll()
                        store.save(scene)
                    }
                    5 -> deleteLayer(layer)
                }
            }
            .show()
    }

    /* ------------------------------------------------------------ add layer */

    private val addTypes = listOf(
        "text", "rect", "circle", "line", "triangle", "particles",
        "cube", "sphere", "plane", "camera3d", "image", "audio",
    )

    private fun addLayerSheet() {
        val items = addTypes.map { type ->
            SheetItem(
                title = titleFor(type),
                subtitle = subtitleFor(type),
                preview = runCatching { layerPreview(type) }.getOrNull(),
                glyph = glyphForType(type),
            )
        }
        pickSheet("Что добавить?", "Картинки и звуки берутся из папки проекта — вкладка «Медиа».", items) { index ->
            val type = addTypes[index]
            when (type) {
                "camera3d" -> add3DCamera()
                "image" -> addAssetSheet("image")
                "audio" -> addAssetSheet("audio")
                else -> addLayer(type)
            }
        }
    }

    private fun titleFor(type: String): String = when (type) {
        "text" -> "Текст"
        "rect" -> "Прямоугольник"
        "circle" -> "Круг"
        "line" -> "Линия"
        "triangle" -> "Треугольник"
        "particles" -> "Частицы"
        "cube" -> "3D куб"
        "sphere" -> "3D сфера"
        "plane" -> "3D плоскость"
        "camera3d" -> "3D камера"
        "image" -> "Картинка"
        else -> "Звук"
    }

    private fun subtitleFor(type: String): String = when (type) {
        "cube", "sphere" -> "3D объект"
        "plane" -> "3D пол/стена"
        "camera3d" -> "двигать и вращать"
        "image", "audio" -> "из папки проекта"
        else -> ""
    }

    private fun glyphForType(type: String): String = when (type) {
        "audio" -> "♪"
        "camera3d" -> "◉"
        "image" -> "▣"
        else -> "◆"
    }

    /** Small rendered picture for the add sheet, drawn with the real renderer. */
    private fun layerPreview(type: String): Bitmap? {
        val mini = Scene.create("preview", 320, 180, 1.0, 30).also { it.background = "#07090E" }
        if (type == "camera3d") {
            val camera = Layer.create("camera3d").apply {
                x = 0f
                y = 0f
                z = -700f
                fov = 55f
            }
            mini.add(camera)
            val cube = Layer.create("cube").apply {
                x = 0f
                y = 0f
                z = 0f
                w = 150f
                ry = 30f
                rx = -15f
                fill = "#7C8BFF"
            }
            mini.add(cube)
            return renderer.thumbnail(mini, 200, 116)
        }
        val layer = Layer.create(type).apply {
            x = 160f
            y = 90f
            when (type) {
                "text" -> {
                    text = "Aa"
                    fontSize = 62f
                    w = 200f
                    h = 80f
                }
                "line" -> {
                    w = 200f
                    strokeWidth = 6f
                }
                "particles" -> {
                    w = 320f
                    h = 180f
                    count = 70
                    size = 3f
                }
                "cube" -> {
                    w = 110f
                    rx = -18f
                    ry = 32f
                }
                "sphere" -> {
                    w = 120f
                    ry = 25f
                }
                "plane" -> {
                    w = 200f
                    h = 120f
                    rx = -40f
                    ry = 20f
                    fill = "#3B4C7A"
                }
                "image" -> {
                    w = 210f
                    h = 118f
                }
                "audio" -> {
                    w = 0f
                    h = 0f
                }
                "triangle" -> {
                    w = 120f
                    h = 120f
                }
                "circle" -> {
                    w = 110f
                    h = 110f
                }
                "rect" -> {
                    w = 180f
                    h = 110f
                    radius = 20f
                }
            }
        }
        mini.add(layer)
        if (Scene3D.is3D(layer)) {
            // The 3D camera sees the scene centre, not scene pixels.
            layer.x = 0f
            layer.y = 0f
        }
        if (type == "audio") return waveformBitmap(220, 110)
        return renderer.thumbnail(mini, 200, 116)
    }

    private fun addLayer(type: String) {
        val layer = Layer.create(type).apply {
            if (!Scene3D.is3D(this)) {
                x = scene.width / 2f
                y = scene.height / 2f
            }
            if (type == "particles") {
                w = scene.width.toFloat()
                h = scene.height.toFloat()
                seed = (Math.random() * 999).toInt()
            }
            if (type == "image") {
                w = scene.width * 0.55f
                h = scene.height * 0.55f
            }
        }
        scene.add(layer)
        selectedId = layer.id
        stage.selectedId = layer.id
        setTab(1)
        refreshAll()
        store.save(scene)
        if (type == "image") pickImageFor(layer)
    }

    private fun add3DCamera() {
        if (scene.layers.any { it.type == "camera3d" }) {
            toast("В сцене уже есть 3D камера")
            val existing = scene.layers.first { it.type == "camera3d" }
            selectLayer(existing.id)
            setTab(1)
            return
        }
        val camera = Layer.create("camera3d").apply {
            z = -(maxOf(scene.width, scene.height) * 1.3f)
        }
        scene.add(camera)
        selectedId = camera.id
        stage.selectedId = camera.id
        setTab(1)
        refreshAll()
        store.save(scene)
        toast("3D камера добавлена: двигайте её и добавляйте 3D-объекты")
    }

    private fun duplicateLayer(layer: Layer? = selectedLayer()) {
        val source = layer ?: return toast("Сначала выберите слой")
        val copy = source.deepCopy().apply {
            id = Layer.newId()
            name = source.name + " copy"
            if (!Scene3D.is3D(this)) {
                x += dp(24f).toFloat()
                y += dp(24f).toFloat()
            } else {
                x += 80f
            }
            parentId = source.parentId
        }
        scene.layers.add(copy)
        selectedId = copy.id
        stage.selectedId = copy.id
        refreshAll()
        store.save(scene)
    }

    private fun deleteLayer(layer: Layer? = selectedLayer()) {
        val target = layer ?: return toast("Сначала выберите слой")
        AlertDialog.Builder(this)
            .setTitle("Удалить «${target.name}»?")
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton("Удалить") { _, _ ->
                val ids = mutableSetOf(target.id)
                var changed = true
                while (changed) {
                    changed = false
                    scene.layers.forEach { candidate ->
                        if (candidate.parentId in ids && ids.add(candidate.id)) changed = true
                    }
                }
                scene.layers.removeAll { it.id in ids }
                if (selectedId in ids) selectedId = scene.layers.lastOrNull()?.id
                stage.selectedId = selectedId
                refreshAll()
                store.save(scene)
            }
            .show()
    }

    /* ---------------------------------------------------------------- media */

    private fun buildMedia() {
        mediaList.removeAllViews()
        mediaList.addView(mediaActions())
        mediaList.addView(
            textView(
                "Папка проекта: ${scene.assets.size} файлов. Один и тот же звук или картинку можно ставить на таймлайн сколько угодно раз.",
                11f,
                Palette.MUTED,
            ).apply { setPadding(0, dp(10f), 0, dp(8f)) },
        )
        if (scene.assets.isEmpty()) {
            mediaList.addView(textView("Пока пусто. Добавьте звук или картинку — файлы скопируются в папку проекта.", 12f, Palette.MUTED))
            return
        }
        scene.assets.forEach { asset ->
            mediaList.addView(mediaRow(asset))
        }
        mediaList.addView(
            textView("Долгое нажатие на файл — удалить его из проекта вместе со слоями, которые его используют.", 10.5f, Palette.MUTED)
                .apply { setPadding(0, dp(12f), 0, 0) },
        )
    }

    private fun mediaActions(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(mediaAction("♪", "Добавить звук", "mp3, wav, m4a, ogg") { pickMedia("audio") },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(mediaAction("▣", "Добавить картинку", "png, jpg, webp") { pickMedia("image") },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = dp(8f) })
        return row
    }

    private fun mediaAction(glyph: String, title: String, subtitle: String, onClick: () -> Unit): View {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Palette.SURFACE, dp(14f).toFloat(), Palette.LINE)
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
            isClickable = true
            setOnClickListener { onClick() }
        }
        column.addView(textView(glyph, 20f, Palette.ACCENT))
        column.addView(textView(title, 12.5f, Palette.TEXT, bold = true).apply { setPadding(0, dp(6f), 0, 0) })
        column.addView(textView(subtitle, 9.5f, Palette.MUTED))
        return column
    }

    private fun mediaRow(asset: Asset): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Palette.SURFACE_ALT, dp(12f).toFloat(), Color.TRANSPARENT)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            isLongClickable = true
            setOnLongClickListener { assetMenu(asset); true }
        }
        val preview = android.widget.ImageView(this).apply {
            setImageBitmap(assetPreview(asset))
            scaleType = android.widget.ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.BLACK, dp(9f).toFloat())
            clipToOutline = true
        }
        row.addView(preview, LinearLayout.LayoutParams(dp(76f), dp(46f)))

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10f), 0, dp(6f), 0)
        }
        column.addView(textView(asset.name, 12.5f, Palette.TEXT, bold = true))
        val meta = buildString {
            append(if (asset.kind == "audio") "звук" else "картинка")
            if (asset.duration > 0.05) append(" · ${formatDuration(asset.duration)}")
            if (asset.width > 0) append(" · ${asset.width}×${asset.height}")
        }
        column.addView(textView(meta, 10f, Palette.MUTED))
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        if (asset.kind == "audio") {
            row.addView(iconButton("▶") { previewAsset(asset) })
        }
        row.addView(iconButton("＋") { addAssetLayer(asset) })

        val params = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        params.bottomMargin = dp(6f)
        row.layoutParams = params
        return row
    }

    private fun iconButton(label: String, onClick: () -> Unit): TextView = TextView(this).apply {
        text = label
        textSize = 14f
        gravity = Gravity.CENTER
        setTextColor(Palette.ACCENT)
        background = rounded(Color.argb(28, 110, 139, 255), dp(9f).toFloat())
        setPadding(dp(10f), dp(6f), dp(10f), dp(6f))
        setOnClickListener { onClick() }
    }

    private fun assetPreview(asset: Asset): Bitmap {
        if (asset.kind == "image") {
            MediaLibrary.image(scene, asset)?.let { return it }
        }
        return waveformBitmap(160, 96)
    }

    private fun waveformBitmap(width: Int, height: Int): Bitmap {
        val w = width.coerceAtLeast(2)
        val h = height.coerceAtLeast(2)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.parseColor("#0B0F17"))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Palette.ACCENT
            strokeWidth = 2f
            strokeCap = Paint.Cap.ROUND
        }
        val faded = Paint(paint).apply { color = Palette.ACCENT_2 }
        val random = Random(42)
        val middle = h / 2f
        var x = 4f
        while (x < w - 4f) {
            val amplitude = h * 0.10f + random.nextFloat() * h * 0.33f
            canvas.drawLine(x, middle - amplitude, x, middle + amplitude, if ((x / 5).toInt() % 3 == 0) faded else paint)
            x += 4f
        }
        return bitmap
    }

    private fun formatDuration(seconds: Double): String {
        val total = seconds.roundToInt()
        return String.format("%d:%02d", total / 60, total % 60)
    }

    private fun assetMenu(asset: Asset) {
        val used = scene.layers.count { it.assetId == asset.id }
        val actions = if (asset.kind == "audio") {
            listOf("Добавить на таймлайн", "Прослушать", "Удалить из проекта")
        } else {
            listOf("Добавить на таймлайн", "Удалить из проекта")
        }
        AlertDialog.Builder(this)
            .setTitle(asset.name)
            .setItems(actions.toTypedArray()) { _, index ->
                when {
                    index == 0 -> addAssetLayer(asset)
                    asset.kind == "audio" && index == 1 -> previewAsset(asset)
                    else -> AlertDialog.Builder(this)
                        .setTitle("Удалить «${asset.name}»?")
                        .setMessage(if (used > 0) "Будут удалены и $used слоёв, которые его используют." else "Файл будет удалён из папки проекта.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Удалить") { _, _ ->
                            stopPreview()
                            store.removeAsset(scene, asset)
                            refreshAll()
                        }
                        .show()
                }
            }
            .show()
    }

    private fun addAssetSheet(kind: String) {
        val assets = scene.assets.filter { it.kind == kind }
        if (assets.isEmpty()) {
            pickSheet(
                if (kind == "audio") "Звуков пока нет" else "Картинок пока нет",
                "Файл будет скопирован в папку проекта, после этого его можно ставить на таймлайн много раз.",
                listOf(SheetItem(if (kind == "audio") "Выбрать звук" else "Выбрать картинку", kind, glyph = if (kind == "audio") "♪" else "▣")),
            ) { pickMedia(kind) }
            return
        }
        val items = assets.map { asset ->
            SheetItem(asset.name, if (asset.duration > 0.05) formatDuration(asset.duration) else asset.kind, assetPreview(asset))
        } + SheetItem(if (kind == "audio") "Ещё звук" else "Ещё картинка", "из файлов", glyph = "＋")
        pickSheet(if (kind == "audio") "Какой звук?" else "Какая картинка?", "Файлы папки проекта", items) { index ->
            if (index == items.size - 1) pickMedia(kind)
            else addAssetLayer(assets[index])
        }
    }

    private fun pickMedia(kind: String) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (kind == "audio") "audio/*" else "image/*"
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val code = if (kind == "audio") REQUEST_AUDIO else REQUEST_IMAGE
        runCatching { startActivityForResult(intent, code) }
            .onFailure { toast("Не нашлось приложения для выбора файла") }
    }

    private fun pickImageFor(layer: Layer) {
        pendingImageLayerId = layer.id
        pickMedia("image")
    }

    private var pendingImageLayerId: String? = null
    private var pendingAudioLayerId: String? = null

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            pendingImageLayerId = null
            pendingAudioLayerId = null
            return
        }
        val uri: Uri = data?.data ?: return
        val kind = if (requestCode == REQUEST_AUDIO) "audio" else "image"
        if (requestCode != REQUEST_AUDIO && requestCode != REQUEST_IMAGE) return
        val asset = store.importAsset(scene, uri, kind)
        if (asset == null) {
            toast("Не удалось добавить файл")
            return
        }
        val pendingImage = pendingImageLayerId?.let { scene.findLayer(it) }
        val pendingAudio = pendingAudioLayerId?.let { scene.findLayer(it) }
        pendingImageLayerId = null
        pendingAudioLayerId = null
        when {
            pendingImage != null && pendingImage.type == "image" -> {
                pendingImage.assetId = asset.id
                fitImageLayer(pendingImage, asset)
            }
            pendingAudio != null && pendingAudio.type == "audio" -> {
                pendingAudio.assetId = asset.id
                if (pendingAudio.name.isBlank() || pendingAudio.name == "Audio") pendingAudio.name = asset.name.take(24)
                val length = if (asset.duration > 0.05) asset.duration else (scene.duration - pendingAudio.inTime)
                scene.duration = (pendingAudio.inTime + length).coerceAtMost(600.0)
                pendingAudio.outTime = (pendingAudio.inTime + length).coerceAtMost(scene.duration)
            }
            else -> addAssetLayer(asset)
        }
        store.save(scene)
        refreshAll()
        toast("Добавлено: ${asset.name}")
    }

    private fun fitImageLayer(layer: Layer, asset: Asset) {
        val aspect = if (asset.width > 0 && asset.height > 0) asset.width.toFloat() / asset.height else 16f / 9f
        val boxW = scene.width * 0.6f
        val boxH = scene.height * 0.6f
        if (boxW / aspect <= boxH) {
            layer.w = boxW
            layer.h = boxW / aspect
        } else {
            layer.h = boxH
            layer.w = boxH * aspect
        }
    }

    /** Puts an asset on the timeline at the playhead; can be repeated any time. */
    private fun addAssetLayer(asset: Asset) {
        if (asset.kind == "audio") {
            val layer = Layer.create("audio").apply {
                name = asset.name.take(24)
                assetId = asset.id
                inTime = time.coerceAtMost(scene.duration)
                val length = if (asset.duration > 0.05) asset.duration else (scene.duration - inTime)
                outTime = (inTime + length).coerceAtMost(scene.duration)
                if (outTime!! <= inTime + 0.1) outTime = null
            }
            if (layer.outTime == null && asset.duration > 0.05) {
                scene.duration = (layer.inTime + asset.duration).coerceAtMost(600.0)
                layer.outTime = layer.inTime + asset.duration
            }
            scene.add(layer)
            selectedId = layer.id
            stage.selectedId = layer.id
        } else {
            val layer = Layer.create("image").apply {
                name = asset.name.take(24)
                assetId = asset.id
                x = scene.width / 2f
                y = scene.height / 2f
                fitImageLayer(this, asset)
            }
            scene.add(layer)
            selectedId = layer.id
            stage.selectedId = layer.id
        }
        setTab(1)
        refreshAll()
        store.save(scene)
    }

    /* ----------------------------------------------------------- properties */

    private fun buildProps() {
        propsList.removeAllViews()
        val layer = selectedLayer()
        if (layer == null) {
            buildSceneProps()
            return
        }
        propsList.addView(sectionTitle("${layer.name} · ${layer.type}"))

        when (layer.type) {
            "audio" -> buildAudioProps(layer)
            "camera3d" -> buildCameraProps(layer)
            "image" -> buildImageProps(layer)
            else -> buildVisualProps(layer)
        }

        propsList.addView(sectionTitle("Анимация"))
        propsList.addView(numericRow(layer, "opacity", "Прозрачность", 0f, 1f, "", 2))
        if (!Scene3D.is3D(layer)) {
            propsList.addView(numericRow(layer, "rotation", "Поворот", -360f, 360f, "°"))
            propsList.addView(numericRow(layer, "scaleX", "Масштаб X", 0f, 4f, "", 2))
            propsList.addView(numericRow(layer, "scaleY", "Масштаб Y", 0f, 4f, "", 2))
        }
        propsList.addView(numericRow(layer, "glowSize", "Свечение", 0f, 200f, " px"))

        propsList.addView(sectionTitle("Тайминг"))
        propsList.addView(inTimeRow(layer))
        propsList.addView(note("◆ — поставить/снять ключ в текущей позиции плейхеда. Двигайте плейхед и значение: при включённой дорожке значение пишется в ключ."))
        propsList.addView(addButton("Сбросить анимацию слоя") {
            layer.tracks.clear()
            refreshAll()
            store.save(scene)
        })
    }

    private fun buildVisualProps(layer: Layer) {
        propsList.addView(numericRow(layer, "w", "Ширина", 0f, scene.width * 1.5f))
        propsList.addView(numericRow(layer, "h", "Высота", 0f, scene.height * 1.5f))

        if (Scene3D.is3D(layer)) {
            propsList.addView(sectionTitle("3D"))
            propsList.addView(numericRow(layer, "x", "Позиция X", -scene.width.toFloat(), scene.width.toFloat()))
            propsList.addView(numericRow(layer, "y", "Позиция Y", -scene.height.toFloat(), scene.height.toFloat()))
            propsList.addView(numericRow(layer, "z", "Глубина Z", -4000f, 4000f))
            propsList.addView(numericRow(layer, "rx", "Поворот X", -180f, 180f, "°"))
            propsList.addView(numericRow(layer, "ry", "Поворот Y", -180f, 180f, "°"))
            propsList.addView(numericRow(layer, "rz", "Поворот Z", -180f, 180f, "°"))
            propsList.addView(numericRow(layer, "scaleX", "Размер", 0.05f, 4f, "", 2))
            propsList.addView(note("3D-объект живёт в мировых координатах: 0,0 — центр кадра. Глубину Z и повороты можно анимировать ключами."))
            propsList.addView(colorRow(layer, "fill", "Заливка", layer.fill ?: "#7C8BFF"))
            propsList.addView(note("Без 3D камеры сцена смотрит из точки (0, 0, −1.3 × размер кадра)."))
            return
        }

        when (layer.type) {
            "text" -> {
                propsList.addView(textRow(layer))
                propsList.addView(numericRow(layer, "fontSize", "Размер шрифта", 6f, 400f, " px"))
                propsList.addView(numericRow(layer, "letterSpacing", "Трекинг", -10f, 120f, " px"))
                propsList.addView(numericRow(layer, "lineHeight", "Интерлиньяж", 0.6f, 2.5f, "", 2))
                propsList.addView(alignRow(layer))
                propsList.addView(colorRow(layer, "fill", "Цвет текста", layer.fill ?: "#FFFFFF"))
            }
            "line" -> {
                propsList.addView(colorRow(layer, "stroke", "Цвет линии", layer.stroke ?: "#FFFFFF"))
                propsList.addView(numericRow(layer, "strokeWidth", "Толщина", 0.5f, 60f, " px", 1))
                propsList.addView(numericRow(layer, "trimEnd", "Обрезка", 0f, 1f, "", 2))
            }
            "particles" -> {
                propsList.addView(numericRow(layer, "particleSpeed", "Скорость", 0f, 300f, "", 0))
                propsList.addView(colorRow(layer, "fill", "Цвет частиц", layer.fill ?: "#8AB4FF"))
                propsList.addView(colorRow(layer, "glowColor", "Цвет свечения", layer.glowColor ?: "#5B8CFF"))
                propsList.addView(countRow(layer))
                propsList.addView(shapeRow(layer))
            }
            else -> {
                propsList.addView(colorRow(layer, "fill", "Заливка", layer.fill ?: "#7C8BFF"))
                propsList.addView(numericRow(layer, "radius", "Скругление", 0f, 400f, " px"))
                propsList.addView(colorRow(layer, "stroke", "Обводка", layer.stroke ?: "#6E8BFF"))
                propsList.addView(numericRow(layer, "strokeWidth", "Толщина обводки", 0f, 40f, " px", 1))
            }
        }
    }

    private fun buildAudioProps(layer: Layer) {
        val asset = scene.assetFor(layer)
        propsList.addView(addButton("Файл: ${asset?.name ?: "не выбран"}") {
            if (asset == null) {
                pendingAudioLayerId = layer.id
                pickMedia("audio")
            } else {
                addAssetSheet("audio")
            }
        })
        if (asset != null) {
            propsList.addView(addButton("▶ Прослушать звук") { previewAsset(asset) })
        }
        propsList.addView(numericRow(layer, "volume", "Громкость", 0f, 1f, "", 2))
        propsList.addView(numericRow(layer, "fadeIn", "Плавное начало", 0f, 5f, " c", 1))
        propsList.addView(numericRow(layer, "fadeOut", "Плавный конец", 0f, 5f, " c", 1))
        propsList.addView(note("Звук звучит с ${formatTime(layer.inTime)} до ${layer.outTime?.let { formatTime(it) } ?: "конца сцены"}. В экспортированный MP4 звук попадает вместе с видео."))
    }

    private fun buildImageProps(layer: Layer) {
        val asset = scene.assetFor(layer)
        propsList.addView(addButton("Картинка: ${asset?.name ?: "не выбрана"}") { addAssetSheet("image") })
        if (layer.assetId == null) {
            propsList.addView(addButton("Выбрать файл") { pickImageFor(layer) })
        }
        if (asset != null) {
            propsList.addView(addButton("Подогнать под кадр") {
                fitImageLayer(layer, asset)
                refreshAll()
                store.save(scene)
            })
        }
        propsList.addView(numericRow(layer, "w", "Ширина", 20f, scene.width * 1.5f))
        propsList.addView(numericRow(layer, "h", "Высота", 20f, scene.height * 1.5f))
        propsList.addView(numericRow(layer, "radius", "Скругление", 0f, 400f, " px"))
    }

    private fun buildCameraProps(layer: Layer) {
        propsList.addView(note("Камера определяет, откуда видно 3D-объекты. Двигайте её и вращайте — или анимируйте ключами."))
        propsList.addView(numericRow(layer, "x", "Позиция X", -4000f, 4000f))
        propsList.addView(numericRow(layer, "y", "Позиция Y", -4000f, 4000f))
        propsList.addView(numericRow(layer, "z", "Позиция Z", -6000f, 6000f))
        propsList.addView(numericRow(layer, "rx", "Поворот X", -180f, 180f, "°"))
        propsList.addView(numericRow(layer, "ry", "Поворот Y", -180f, 180f, "°"))
        propsList.addView(numericRow(layer, "rz", "Поворот Z", -180f, 180f, "°"))
        propsList.addView(numericRow(layer, "fov", "Угол обзора", 12f, 120f, "°"))
        propsList.addView(addButton("Сбросить камеру") {
            layer.x = 0f
            layer.y = 0f
            layer.z = -(maxOf(scene.width, scene.height) * 1.3f)
            layer.rx = 0f
            layer.ry = 0f
            layer.rz = 0f
            layer.fov = 55f
            layer.tracks.clear()
            refreshAll()
            store.save(scene)
        })
        propsList.addView(addButton("Добавить 3D куб") { addLayer("cube") })
    }

    private fun buildSceneProps() {
        propsList.addView(sectionTitle("Сцена"))
        propsList.addView(textRow(scene))
        propsList.addView(durationRow())
        propsList.addView(fpsRow())
        propsList.addView(lockedSizeRow())
        propsList.addView(colorRow(scene))
        propsList.addView(addButton("Градиент фона") {
            choose("Фон", listOf("Тёмный градиент", "Синий градиент", "Фиолетовый", "Сплошной чёрный")) { index ->
                scene.backgroundGradient = when (index) {
                    0 -> Gradient("linear", 120.0, mutableListOf(Stop("#131B36", 0.0), Stop("#080A12", 1.0)))
                    1 -> Gradient("linear", 120.0, mutableListOf(Stop("#0A1E4F", 0.0), Stop("#05070F", 1.0)))
                    2 -> Gradient("linear", 135.0, mutableListOf(Stop("#2A1050", 0.0), Stop("#0A0714", 1.0)))
                    else -> null
                }
                if (index == 3) scene.background = "#000000"
                refreshAll()
                store.save(scene)
            }
        })
        propsList.addView(sectionTitle("3D"))
        propsList.addView(addButton(if (scene.layers.any { it.type == "camera3d" }) "Выбрать 3D камеру" else "Добавить 3D камеру") { add3DCamera() })
        propsList.addView(addButton("Добавить 3D куб") { addLayer("cube") })
        propsList.addView(addButton("Добавить 3D сферу") { addLayer("sphere") })
        propsList.addView(addButton("Добавить 3D плоскость") { addLayer("plane") })
        propsList.addView(sectionTitle("Медиа"))
        propsList.addView(addButton("Открыть папку проекта") { setTab(3) })
        propsList.addView(note("Выберите слой на сцене или в списке, чтобы редактировать его свойства. Здесь — параметры всей сцены."))
    }

    private fun lockedSizeRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        row.addView(textView("Формат кадра", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textView("${scene.width}×${scene.height} · 🔒", 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            toast("Разрешение выбирается при создании проекта и не меняется — экспорт всегда идёт в ${scene.width}×${scene.height}")
        }
        return row
    }

    /* ------------------------------------------------------------ row pieces */

    private fun sectionTitle(text: String): View = textView(text, 13f, Palette.TEXT, bold = true).apply {
        setPadding(0, dp(10f), 0, dp(6f))
    }

    private fun note(text: String): View = textView(text, 11f, Palette.MUTED).apply {
        setPadding(0, dp(10f), 0, dp(4f))
        setLineSpacing(dp(2f).toFloat(), 1.1f)
    }

    private fun addButton(label: String, onClick: () -> Unit): View = TextView(this).apply {
        text = label
        textSize = 12f
        gravity = Gravity.CENTER
        setTextColor(Palette.TEXT)
        background = rounded(Palette.SURFACE, dp(12f).toFloat(), Palette.LINE)
        setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        isClickable = true
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10f)
        }
    }

    private fun keyframeButton(layer: Layer, prop: String): TextView = TextView(this).apply {
        val track = layer.tracks[prop]
        val hasKey = layer.keyframeAt(prop, time) != null
        text = "◆"
        textSize = 14f
        setTextColor(
            when {
                hasKey -> Palette.ACCENT
                !track.isNullOrEmpty() -> Palette.MUTED
                else -> Color.parseColor("#3C4557")
            },
        )
        setPadding(dp(8f), dp(2f), dp(4f), dp(2f))
        setOnClickListener {
            if (!track.isNullOrEmpty() && layer.removeKeyframe(prop, time)) {
                if (layer.tracks[prop].isNullOrEmpty()) layer.tracks.remove(prop)
            } else {
                val value = layer.num(prop, time)
                layer.setKeyframe(prop, time, value.toDouble(), "easeInOut")
            }
            store.save(scene)
            refreshAll()
        }
    }

    private fun numericRow(
        layer: Layer,
        prop: String,
        label: String,
        min: Float,
        max: Float,
        unit: String = "",
        decimals: Int = 0,
    ): View {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4f), 0, dp(2f))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(textView(label, 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val valueView = textView("", 12f, Palette.TEXT, bold = true)
        valueView.gravity = Gravity.END
        header.addView(valueView)
        header.addView(keyframeButton(layer, prop))
        container.addView(header)

        val seek = SeekBar(this).apply {
            this.max = 1000
            progressTintList = ColorStateList.valueOf(Palette.ACCENT)
            thumbTintList = ColorStateList.valueOf(Palette.ACCENT)
            val current = layer.num(prop, time)
            progress = (((current - min) / (max - min)) * 1000).roundToInt().coerceIn(0, 1000)
        }
        valueView.text = format(layer.num(prop, time), decimals) + unit
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val value = min + (max - min) * progress / 1000f
                layer.applyProp(prop, time, value)
                valueView.text = format(value, decimals) + unit
                stage.invalidate()
                if (tab == 2) refreshTimelineRows()
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) {
                store.save(scene)
                updateHeader()
            }
        })
        container.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30f)))
        return container
    }

    private fun format(value: Float, decimals: Int): String =
        if (decimals <= 0) value.roundToInt().toString() else String.format("%.${decimals}f", value)

    private fun colorRow(layer: Layer, prop: String, label: String, initial: String): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
        }
        val swatch = View(this).apply {
            background = rounded(Colors.parse(initial), dp(8f).toFloat(), Palette.LINE)
        }
        row.addView(swatch, LinearLayout.LayoutParams(dp(22f), dp(22f)))
        row.addView(textView(label, 12f, Palette.MUTED).apply {
            setPadding(dp(10f), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(keyframeButton(layer, prop))
        row.isClickable = true
        row.setOnClickListener {
            pickColor(layer.color(prop, time) ?: initial, label) { hex ->
                if (layer.tracks[prop].isNullOrEmpty()) {
                    when (prop) {
                        "fill" -> layer.fill = hex
                        "stroke" -> layer.stroke = hex
                        "glowColor" -> layer.glowColor = hex
                    }
                } else {
                    layer.setKeyframeColor(prop, time, hex)
                }
                store.save(scene)
                refreshAll()
            }
        }
        return row
    }

    private fun textRow(layer: Layer): View = addButton("Текст: ${layer.text.replace("\n", " / ").take(34)}") {
        askText("Текст слоя", layer.text, multiLine = true) { value ->
            layer.text = value
            layer.w = maxOf(layer.w, layer.num("fontSize", time) * value.length.coerceAtLeast(1) * 0.6f)
            refreshAll()
            store.save(scene)
        }
    }

    private fun textRow(scene: Scene): View = addButton("Название: ${scene.name}") {
        askText("Название сцены", scene.name) { value ->
            if (value.isNotBlank()) {
                scene.name = value.trim()
                updateHeader()
                store.save(scene)
            }
        }
    }

    private fun colorRow(scene: Scene): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(View(this).apply { background = rounded(Colors.parse(scene.background), dp(8f).toFloat(), Palette.LINE) },
            LinearLayout.LayoutParams(dp(22f), dp(22f)))
        row.addView(textView("Цвет фона", 12f, Palette.MUTED).apply { setPadding(dp(10f), 0, 0, 0) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.setOnClickListener {
            pickColor(scene.background, "Фон сцены") { hex ->
                scene.background = hex
                scene.backgroundGradient = null
                refreshAll()
                store.save(scene)
            }
        }
        return row
    }

    private fun alignRow(layer: Layer): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(textView("Выравнивание", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textView(layer.align, 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            choose("Выравнивание", listOf("По центру", "Слева", "Справа")) { index ->
                layer.align = when (index) {
                    1 -> "left"
                    2 -> "right"
                    else -> "center"
                }
                refreshAll()
                store.save(scene)
            }
        }
        return row
    }

    private fun shapeRow(layer: Layer): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(textView("Форма частиц", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textView(layer.particleShape, 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            choose("Форма", listOf("Круг", "Квадрат", "Линия")) { index ->
                layer.particleShape = listOf("circle", "square", "line")[index]
                refreshAll()
                store.save(scene)
            }
        }
        return row
    }

    private fun countRow(layer: Layer): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(textView("Количество частиц", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textView(layer.count.toString(), 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            askText("Частиц (1–2000)", layer.count.toString()) { value ->
                value.toIntOrNull()?.let { amount ->
                    layer.count = amount.coerceIn(1, 2000)
                    refreshAll()
                    store.save(scene)
                }
            }
        }
        return row
    }

    private fun inTimeRow(layer: Layer): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(textView("Появление / исчезновение", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val out = layer.outTime
        row.addView(textView("${format(layer.inTime.toFloat(), 1)} / ${out?.let { format(it.toFloat(), 1) } ?: "—"}", 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            askText("Вход и выход, секунды (например «0 / 6»)", "${layer.inTime} / ${out ?: ""}") { value ->
                val parts = value.split("/").map { it.trim() }.filter { it.isNotEmpty() }
                parts.getOrNull(0)?.toDoubleOrNull()?.let { layer.inTime = it.coerceAtLeast(0.0) }
                layer.outTime = parts.getOrNull(1)?.toDoubleOrNull()
                refreshAll()
                store.save(scene)
            }
        }
        return row
    }

    private fun durationRow(): View {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(textView("Длительность", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val value = textView(String.format("%.1f c", scene.duration), 12f, Palette.TEXT, bold = true)
        header.addView(value)
        container.addView(header)
        val seek = SeekBar(this).apply {
            max = 590
            progress = ((scene.duration - 1) * 10).roundToInt().coerceIn(0, 590)
            progressTintList = ColorStateList.valueOf(Palette.ACCENT)
            thumbTintList = ColorStateList.valueOf(Palette.ACCENT)
        }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                scene.duration = 1.0 + progress / 10.0
                value.text = String.format("%.1f c", scene.duration)
                timeline.duration = scene.duration
                time = time.coerceAtMost(scene.duration)
                syncStage()
            }

            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) {
                store.save(scene)
                updateHeader()
            }
        })
        container.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(30f)))
        return container
    }

    private fun fpsRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(textView("Кадры в секунду", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textView("${scene.fps} fps", 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            choose("FPS", listOf("24", "30", "60")) { index ->
                scene.fps = listOf(24, 30, 60)[index]
                updateHeader()
                refreshAll()
                store.save(scene)
            }
        }
        return row
    }

    /* ------------------------------------------------------------- keyframes */

    private fun addKeyframesForTransform() {
        val layer = selectedLayer() ?: return toast("Выберите слой")
        var created = 0
        val transform = if (Scene3D.is3D(layer)) listOf("x", "y", "z", "rx", "ry", "rz") else listOf("x", "y", "scaleX", "scaleY", "opacity", "rotation")
        transform.forEach { prop ->
            val track = layer.tracks[prop]
            if (track != null && track.isNotEmpty()) {
                layer.setKeyframe(prop, time, layer.num(prop, time).toDouble(), "easeInOut")
                created++
            }
        }
        if (created == 0) {
            transform.take(3).forEach { prop ->
                layer.setKeyframe(prop, time, layer.num(prop, time).toDouble(), "easeInOut")
                created++
            }
        }
        store.save(scene)
        refreshAll()
        toast(if (created > 0) "Ключи поставлены на ${formatTime(time)}" else "Не удалось поставить ключи")
    }

    private fun buildTimelineRows() {
        timeline.duration = scene.duration
        timeline.selectedId = selectedId
        val rows = mutableListOf<TimelineRow>()
        scene.orderedLayers().forEach { (layer, depth) ->
            val times = sortedSetOf<Double>()
            layer.tracks.values.forEach { list -> list.forEach { times.add(it.t) } }
            val span = if (layer.type == "audio") {
                val (start, end) = scene.audioRange(layer)
                start to end
            } else {
                null
            }
            rows.add(TimelineRow(layer.name, layer.id, null, times.toList(), depth = depth, span = span))
            if (layer.id == selectedId) {
                layer.animatedProps().sorted().forEach { prop ->
                    val list = layer.tracks[prop] ?: return@forEach
                    rows.add(TimelineRow(prop, layer.id, prop, list.map { it.t }, Palette.ACCENT_2))
                }
            }
        }
        timeline.rows = rows
        timeline.invalidate()
    }

    private fun refreshTimelineRows() {
        if (tab == 2) buildTimelineRows()
    }
}

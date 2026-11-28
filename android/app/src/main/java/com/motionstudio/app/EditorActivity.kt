package com.motionstudio.app

import android.app.Activity
import android.app.AlertDialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.Choreographer
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import com.motionstudio.app.data.ProjectStore
import com.motionstudio.app.model.Colors
import com.motionstudio.app.model.Gradient
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import com.motionstudio.app.model.Stop
import com.motionstudio.app.render.SceneRenderer
import com.motionstudio.app.ui.ExportController
import com.motionstudio.app.ui.Palette
import com.motionstudio.app.ui.StageView
import com.motionstudio.app.ui.TimelineRow
import com.motionstudio.app.ui.TimelineView
import com.motionstudio.app.ui.askText
import com.motionstudio.app.ui.choose
import com.motionstudio.app.ui.dp
import com.motionstudio.app.ui.pickColor
import com.motionstudio.app.ui.rounded
import com.motionstudio.app.ui.textView
import com.motionstudio.app.ui.toast
import kotlin.math.abs
import kotlin.math.roundToInt

/** The editor: stage preview, layer list, property inspector and keyframe timeline. */
class EditorActivity : Activity() {

    companion object {
        const val EXTRA_SCENE_ID = "sceneId"
    }

    private lateinit var store: ProjectStore
    private lateinit var scene: Scene
    private lateinit var stage: StageView
    private lateinit var timeline: TimelineView
    private lateinit var layersList: LinearLayout
    private lateinit var propsList: LinearLayout
    private lateinit var layersScroll: View
    private lateinit var propsScroll: View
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

    private val renderer = SceneRenderer()
    private var selectedId: String? = null
    private var time = 0.0
    private var playing = false
    private var lastFrameNanos = 0L
    private var tab = 0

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
        store.save(scene)
    }

    /* --------------------------------------------------------------- wiring */

    private fun bindViews() {
        stage = findViewById(R.id.stage_view)
        timeline = findViewById(R.id.timeline_view)
        layersList = findViewById(R.id.layers_list)
        propsList = findViewById(R.id.props_list)
        layersScroll = findViewById(R.id.layers_scroll)
        propsScroll = findViewById(R.id.props_scroll)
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

        findViewById<View>(R.id.btn_back).setOnClickListener { finish() }
        findViewById<View>(R.id.btn_export).setOnClickListener {
            setPlaying(false)
            ExportController(this, scene).showOptions()
        }
        findViewById<View>(R.id.btn_rewind).setOnClickListener { seek(0.0) }
        findViewById<View>(R.id.btn_forward).setOnClickListener { seek(scene.duration) }
        findViewById<View>(R.id.btn_keyframe).setOnClickListener { addKeyframesForTransform() }
        btnPlay.setOnClickListener { setPlaying(!playing) }
        findViewById<View>(R.id.btn_add_layer).setOnClickListener { addLayer() }
        findViewById<View>(R.id.btn_duplicate).setOnClickListener { duplicateLayer() }
        findViewById<View>(R.id.btn_delete_layer).setOnClickListener { deleteLayer() }

        tabLayers.setOnClickListener { setTab(0) }
        tabProps.setOnClickListener { setTab(1) }
        tabTimeline.setOnClickListener { setTab(2) }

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

        timeline.onSeek = { value ->
            seek(value)
        }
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
        tvSubtitle.text = "${scene.layers.size} слоёв · $animated анимир. · автосохранение"
        chipSize.text = "${scene.width}×${scene.height}"
    }

    private fun setTab(index: Int) {
        tab = index
        layersScroll.visibility = if (index == 0) View.VISIBLE else View.GONE
        propsScroll.visibility = if (index == 1) View.VISIBLE else View.GONE
        timelineHolder.visibility = if (index == 2) View.VISIBLE else View.GONE
        listOf(tabLayers, tabProps, tabTimeline).forEachIndexed { i, view ->
            val active = i == index
            view.setTextColor(if (active) Palette.TEXT else Palette.MUTED)
            view.setTypeface(view.typeface, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            view.background = if (active) rounded(Palette.SURFACE, dp(10f).toFloat(), Palette.LINE) else null
        }
        when (index) {
            0 -> buildLayers()
            1 -> buildProps()
            2 -> buildTimelineRows()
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
        if (value) Choreographer.getInstance().postFrameCallback(frameCallback)
    }

    private fun seek(value: Double) {
        time = value.coerceIn(0.0, scene.duration)
        syncStage()
        if (tab == 1) buildProps()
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
            else -> buildTimelineRows()
        }
    }

    /* --------------------------------------------------------------- layers */

    private fun glyphFor(layer: Layer): String = when (layer.type) {
        "text" -> "T"
        "circle", "ellipse" -> "◯"
        "line" -> "─"
        "triangle" -> "▲"
        "particles" -> "✦"
        "group" -> "▤"
        else -> "▭"
    }

    private fun buildLayers() {
        layersList.removeAllViews()
        if (scene.layers.isEmpty()) {
            layersList.addView(textView("Слоёв пока нет — добавьте текст или фигуру кнопкой «＋ Слой».", 13f, Palette.MUTED))
            return
        }
        scene.orderedLayers().forEach { (layer, depth) ->
            layersList.addView(layerRow(layer, depth))
        }
    }

    private fun layerRow(layer: Layer, depth: Int): View {
        val selected = layer.id == selectedId
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = if (selected) rounded(Palette.SURFACE, dp(12f).toFloat(), Palette.ACCENT) else rounded(Palette.SURFACE_ALT, dp(12f).toFloat(), Color.TRANSPARENT)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
            isClickable = true
            isLongClickable = true
            setOnClickListener { selectLayer(layer.id) }
            setOnLongClickListener { layerMenu(layer); true }
        }
        if (depth > 0) row.setPadding(dp(8f + 16f * depth), dp(8f), dp(8f), dp(8f))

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
            append(layer.type)
            if (keyframes > 0) append(" · ◆ $keyframes")
            if (!layer.visible) append(" · скрыт")
        }
        column.addView(textView(meta, 10f, Palette.MUTED))
        row.addView(column, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val eye = TextView(this).apply {
            text = if (layer.visible) "●" else "○"
            textSize = 15f
            setTextColor(if (layer.visible) Palette.ACCENT else Palette.MUTED)
            setPadding(dp(8f), dp(4f), dp(8f), dp(4f))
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

    private fun layerMenu(layer: Layer) {
        val actions = listOf("Переименовать", "Дублировать", "Сбросить анимацию", "Удалить")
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
                    1 -> duplicateLayer(layer)
                    2 -> {
                        layer.tracks.clear()
                        refreshAll()
                        store.save(scene)
                    }
                    3 -> deleteLayer(layer)
                }
            }
            .show()
    }

    private fun addLayer() {
        val types = listOf("Текст", "Прямоугольник", "Круг", "Линия", "Треугольник", "Частицы")
        choose("Новый слой", types) { index ->
            val type = when (index) {
                0 -> "text"
                1 -> "rect"
                2 -> "circle"
                3 -> "line"
                4 -> "triangle"
                else -> "particles"
            }
            val layer = Layer.create(type).apply {
                x = scene.width / 2f
                y = scene.height / 2f
                if (type == "particles") {
                    w = scene.width.toFloat()
                    h = scene.height.toFloat()
                    seed = (Math.random() * 999).toInt()
                }
            }
            scene.add(layer)
            selectedId = layer.id
            stage.selectedId = layer.id
            setTab(1)
            refreshAll()
            store.save(scene)
        }
    }

    private fun duplicateLayer(layer: Layer? = selectedLayer()) {
        val source = layer ?: return toast("Сначала выберите слой")
        val copy = source.deepCopy().apply {
            id = Layer.newId()
            name = source.name + " copy"
            x += dp(24f).toFloat()
            y += dp(24f).toFloat()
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

    /* ----------------------------------------------------------- properties */

    private fun buildProps() {
        propsList.removeAllViews()
        val layer = selectedLayer()
        if (layer == null) {
            buildSceneProps()
            return
        }
        propsList.addView(sectionTitle("${layer.name} · ${layer.type}"))
        propsList.addView(numericRow(layer, "x", "Позиция X", -scene.width.toFloat(), scene.width * 2f))
        propsList.addView(numericRow(layer, "y", "Позиция Y", -scene.height.toFloat(), scene.height * 2f))
        propsList.addView(numericRow(layer, "w", "Ширина", 0f, scene.width * 1.5f))
        propsList.addView(numericRow(layer, "h", "Высота", 0f, scene.height * 1.5f))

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
                propsList.addView(numericRow(layer, "glowSize", "Свечение", 0f, 120f, " px"))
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

        propsList.addView(sectionTitle("Анимация"))
        propsList.addView(numericRow(layer, "opacity", "Прозрачность", 0f, 1f, "", 2))
        propsList.addView(numericRow(layer, "rotation", "Поворот", -360f, 360f, "°"))
        propsList.addView(numericRow(layer, "scaleX", "Масштаб X", 0f, 4f, "", 2))
        propsList.addView(numericRow(layer, "scaleY", "Масштаб Y", 0f, 4f, "", 2))
        propsList.addView(numericRow(layer, "glowSize", "Свечение", 0f, 200f, " px"))

        propsList.addView(sectionTitle("Тайминг"))
        propsList.addView(inTimeRow(layer))
        propsList.addView(note("◆ — поставить/снять ключ в текущей позиции плейхеда. Двигайте плейхед и 값: при включённой дорожке значение пишется в ключ."))
        propsList.addView(addButton("Сбросить анимацию слоя") {
            layer.tracks.clear()
            refreshAll()
            store.save(scene)
        })
    }

    private fun buildSceneProps() {
        propsList.addView(sectionTitle("Сцена"))
        propsList.addView(textRow(scene))
        propsList.addView(durationRow())
        propsList.addView(fpsRow())
        propsList.addView(aspectRow())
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
        propsList.addView(note("Выберите слой на сцене или в списке, чтобы редактировать его свойства. Здесь — параметры всей сцены."))
    }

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

    private fun aspectRow(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8f), 0, dp(8f))
            isClickable = true
        }
        row.addView(textView("Формат кадра", 12f, Palette.MUTED), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(textView("${scene.width}×${scene.height}", 12f, Palette.ACCENT, bold = true))
        row.setOnClickListener {
            choose("Формат кадра", listOf("16:9 · 1920×1080", "9:16 · 1080×1920", "1:1 · 1080×1080", "4:3 · 1440×1080")) { index ->
                val (w, h) = when (index) {
                    1 -> 1080 to 1920
                    2 -> 1080 to 1080
                    3 -> 1440 to 1080
                    else -> 1920 to 1080
                }
                scene.width = w
                scene.height = h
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
        listOf("x", "y", "scaleX", "scaleY", "opacity", "rotation").forEach { prop ->
            val track = layer.tracks[prop]
            if (track != null && track.isNotEmpty()) {
                layer.setKeyframe(prop, time, layer.num(prop, time).toDouble(), "easeInOut")
                created++
            }
        }
        if (created == 0) {
            listOf("x", "y", "opacity").forEach { prop ->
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
            rows.add(TimelineRow(layer.name, layer.id, null, times.toList(), depth = depth))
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

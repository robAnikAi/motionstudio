package com.motionstudio.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import com.motionstudio.app.render.Scene3D
import com.motionstudio.app.render.SceneRenderer
import kotlin.math.abs
import kotlin.math.min

/** Interactive preview: renders the scene fitted into the view and moves layers by drag. */
class StageView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val renderer = SceneRenderer()
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f
        color = Color.parseColor("#5B6BFF")
    }
    private val handles = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.WHITE
    }
    private val frame = RectF()
    private var scale = 1f
    private var offsetX = 0f
    private var offsetY = 0f

    var scene: Scene? = null
        set(value) {
            field = value
            invalidate()
        }

    var time: Double = 0.0
        set(value) {
            field = value
            invalidate()
        }

    var selectedId: String? = null
        set(value) {
            field = value
            invalidate()
        }

    var onLayerTouched: ((Layer?) -> Unit)? = null
    var onLayerDragged: ((Layer) -> Unit)? = null

    private var dragging: Layer? = null
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var layerStartX = 0f
    private var layerStartY = 0f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val current = scene ?: return
        val fit = min(width / current.width.toFloat(), height / current.height.toFloat()) * 0.94f
        scale = fit
        val drawW = current.width * fit
        val drawH = current.height * fit
        offsetX = (width - drawW) / 2f
        offsetY = (height - drawH) / 2f

        val save = canvas.save()
        canvas.translate(offsetX, offsetY)
        canvas.clipRect(0f, 0f, drawW, drawH)
        canvas.scale(fit, fit)
        renderer.draw(canvas, current, time)
        canvas.restoreToCount(save)

        frame.set(offsetX, offsetY, offsetX + drawW, offsetY + drawH)
        canvas.drawRoundRect(frame, 8f, 8f, border)

        val selected = current.findLayer(selectedId) ?: return
        if (!selected.visibleAt(time)) return
        if (selected.type == "audio") return
        val bounds = if (Scene3D.is3D(selected)) Scene3D.bounds(current, selected, time) else null
        val left: Float
        val top: Float
        val right: Float
        val bottom: Float
        if (bounds != null) {
            left = offsetX + bounds.left * fit
            top = offsetY + bounds.top * fit
            right = offsetX + bounds.right * fit
            bottom = offsetY + bounds.bottom * fit
        } else {
            left = offsetX + (selected.num("x", time) - abs(selected.num("w", time)) / 2f) * fit
            top = offsetY + (selected.num("y", time) - abs(selected.num("h", time)) / 2f) * fit
            right = offsetX + (selected.num("x", time) + abs(selected.num("w", time)) / 2f) * fit
            bottom = offsetY + (selected.num("y", time) + abs(selected.num("h", time)) / 2f) * fit
        }
        canvas.drawRect(left, top, right, bottom, border)
        val r = 5f
        listOf(left to top, right to top, left to bottom, right to bottom).forEach { (x, y) ->
            canvas.drawCircle(x, y, r, handles)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val current = scene ?: return false
        val sx = (event.x - offsetX) / scale
        val sy = (event.y - offsetY) / scale
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val hit = hitTest(current, sx, sy)
                selectedId = hit?.id
                dragging = hit
                dragStartX = sx
                dragStartY = sy
                layerStartX = hit?.num("x", time) ?: 0f
                layerStartY = hit?.num("y", time) ?: 0f
                onLayerTouched?.invoke(hit)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val layer = dragging ?: return true
                // World units per screen pixel: 3D objects live in another space.
                val factor = if (Scene3D.is3D(layer)) {
                    1f / Scene3D.screenScale(current, layer, time).coerceAtLeast(0.0001f)
                } else {
                    1f
                }
                val dx = (sx - dragStartX) * factor
                val dy = (sy - dragStartY) * factor
                layer.applyProp("x", time, layerStartX + dx)
                layer.applyProp("y", time, layerStartY + dy)
                onLayerDragged?.invoke(layer)
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = null
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun hitTest(scene: Scene, x: Float, y: Float): Layer? {
        val candidates = scene.orderedLayers()
        for (index in candidates.indices.reversed()) {
            val layer = candidates[index].first
            if (!layer.visibleAt(time)) continue
            if (layer.type == "group" || layer.type == "particles") continue
            if (layer.type == "audio" || layer.type == "camera3d") continue
            if (Scene3D.is3D(layer)) {
                val box = Scene3D.bounds(scene, layer, time) ?: continue
                if (box.contains(x, y)) return layer
                continue
            }
            val w = abs(layer.num("w", time)).coerceAtLeast(40f)
            val h = abs(layer.num("h", time)).coerceAtLeast(layer.num("fontSize", time))
            val cx = layer.num("x", time)
            val cy = layer.num("y", time)
            if (x >= cx - w / 2f && x <= cx + w / 2f && y >= cy - h / 2f && y <= cy + h / 2f) return layer
        }
        return null
    }
}

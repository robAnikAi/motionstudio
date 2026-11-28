package com.motionstudio.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.roundToInt

/** One timeline row: a layer (aggregated keyframes) or a single animated property. */
class TimelineRow(
    val label: String,
    val layerId: String,
    val prop: String?,
    val keyframes: List<Double>,
    val color: Int = Palette.ACCENT,
    val depth: Int = 0,
    /** Sound layers show where they play instead of keyframes. */
    val span: Pair<Double, Double>? = null,
)

/**
 * Canvas timeline: ruler, per-layer tracks, keyframe diamonds and a draggable playhead.
 * The whole duration always fits the width, which keeps scrubbing usable on a phone.
 */
class TimelineView(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    private val labelWidth = context.dp(96f).toFloat()
    private val rulerHeight = context.dp(22f).toFloat()
    private val rowHeight = context.dp(26f).toFloat()

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = context.dp(11f).toFloat() }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val diamond = Path()
    private val base = RectF()

    var rows: List<TimelineRow> = emptyList()
        set(value) {
            field = value
            requestLayout()
            invalidate()
        }

    var duration: Double = 10.0
        set(value) {
            field = value.coerceAtLeast(0.5)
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

    var onSeek: ((Double) -> Unit)? = null
    var onRowSelected: ((TimelineRow) -> Unit)? = null
    var onKeyframeTapped: ((TimelineRow, Double) -> Unit)? = null

    private var draggingHead = false

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val needed = (rulerHeight + rowHeight * rows.size + context.dp(10f)).toInt()
        val height = resolveSize(maxOf(needed, context.dp(120f)), heightMeasureSpec)
        setMeasuredDimension(width, height)
    }

    private fun trackLeft() = labelWidth
    private fun trackWidth() = (width - labelWidth).coerceAtLeast(1f)
    private fun timeToX(t: Double) = trackLeft() + (t / duration).toFloat().coerceIn(0f, 1f) * trackWidth()
    private fun xToTime(x: Float) = ((x - trackLeft()) / trackWidth()).coerceIn(0f, 1f) * duration

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.style = Paint.Style.FILL
        paint.color = Palette.SURFACE_ALT
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), context.dp(14f).toFloat(), context.dp(14f).toFloat(), paint)

        // Ruler
        paint.color = Color.parseColor("#0C1017")
        canvas.drawRoundRect(0f, 0f, width.toFloat(), rulerHeight, context.dp(14f).toFloat(), context.dp(14f).toFloat(), paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1f
        paint.color = Palette.LINE
        canvas.drawLine(0f, rulerHeight, width.toFloat(), rulerHeight, paint)

        val step = when {
            duration <= 6 -> 0.5
            duration <= 15 -> 1.0
            duration <= 40 -> 2.0
            else -> 5.0
        }
        var t = 0.0
        while (t <= duration + 0.001) {
            val x = timeToX(t)
            paint.color = Palette.LINE
            paint.style = Paint.Style.FILL
            canvas.drawRect(x, 0f, x + 1f, rulerHeight, paint)
            labelPaint.color = Palette.MUTED
            labelPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(formatTime(t), x + context.dp(3f), rulerHeight - context.dp(6f), labelPaint)
            t += step
        }

        // Rows
        rows.forEachIndexed { index, row ->
            val top = rulerHeight + index * rowHeight
            val selected = row.layerId == selectedId
            paint.style = Paint.Style.FILL
            if (selected) {
                paint.color = Color.parseColor("#18202F")
                canvas.drawRect(0f, top, width.toFloat(), top + rowHeight, paint)
            }
            if (row.prop != null) {
                labelPaint.color = Palette.MUTED
            } else {
                labelPaint.color = if (selected) Palette.TEXT else Color.parseColor("#C7CEDF")
            }
            labelPaint.textAlign = Paint.Align.LEFT
            val label = if (row.depth > 0 && row.prop == null) "  ".repeat(row.depth.coerceAtMost(2)) + row.label else row.label
            canvas.drawText(ellipsize(label, labelWidth - context.dp(10f)), context.dp(8f).toFloat(), top + rowHeight * 0.68f, labelPaint)

            paint.color = Palette.LINE
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1f
            canvas.drawLine(labelWidth, top + rowHeight, width.toFloat(), top + rowHeight, paint)
            paint.style = Paint.Style.FILL
            canvas.drawRect(labelWidth - 1f, top, labelWidth, top + rowHeight, paint)

            // Sound layers: a green bar from their first to their last second.
            row.span?.let { span ->
                val startX = timeToX(span.first)
                val endX = timeToX(span.second).coerceAtLeast(startX + 3f)
                paint.color = Color.argb(90, 57, 217, 138)
                base.set(startX, top + rowHeight * 0.26f, endX, top + rowHeight * 0.74f)
                canvas.drawRoundRect(base, 6f, 6f, paint)
                paint.color = Color.argb(210, 57, 217, 138)
                base.set(startX, top + rowHeight * 0.26f, startX + 2f, top + rowHeight * 0.74f)
                canvas.drawRoundRect(base, 2f, 2f, paint)
                base.set(endX - 2f, top + rowHeight * 0.26f, endX, top + rowHeight * 0.74f)
                canvas.drawRoundRect(base, 2f, 2f, paint)
            }

            // Track bar behind keyframes: shows the keyframe range.
            if (row.keyframes.isNotEmpty()) {
                val startX = timeToX(row.keyframes.first())
                val endX = timeToX(row.keyframes.last()).coerceAtLeast(startX + 2f)
                paint.color = Color.argb(38, Color.red(row.color), Color.green(row.color), Color.blue(row.color))
                base.set(startX, top + rowHeight * 0.35f, endX, top + rowHeight * 0.65f)
                canvas.drawRoundRect(base, 4f, 4f, paint)
                row.keyframes.forEach { key ->
                    val cx = timeToX(key)
                    val cy = top + rowHeight / 2f
                    val r = context.dp(5f).toFloat()
                    diamond.reset()
                    diamond.moveTo(cx, cy - r)
                    diamond.lineTo(cx + r, cy)
                    diamond.lineTo(cx, cy + r)
                    diamond.lineTo(cx - r, cy)
                    diamond.close()
                    paint.color = if (row.prop == null) row.color else Palette.ACCENT_2
                    canvas.drawPath(diamond, paint)
                    paint.color = Color.parseColor("#0A0C12")
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 1.5f
                    canvas.drawPath(diamond, paint)
                    paint.style = Paint.Style.FILL
                }
            }
        }

        // Playhead
        val headX = timeToX(time)
        paint.color = Palette.ACCENT
        paint.style = Paint.Style.FILL
        canvas.drawRect(headX - 1f, 0f, headX + 1f, height.toFloat(), paint)
        diamond.reset()
        diamond.moveTo(headX - context.dp(6f), 0f)
        diamond.lineTo(headX + context.dp(6f), 0f)
        diamond.lineTo(headX, context.dp(9f).toFloat())
        diamond.close()
        canvas.drawPath(diamond, paint)
    }

    private fun formatTime(t: Double): String {
        val total = t
        val minutes = (total / 60).toInt()
        val seconds = total - minutes * 60
        return if (minutes > 0) String.format("%d:%04.1f", minutes, seconds) else String.format("%.1fs", seconds)
    }

    private fun ellipsize(text: String, maxWidth: Float): String {
        if (labelPaint.measureText(text) <= maxWidth) return text
        var result = text
        while (result.length > 1 && labelPaint.measureText("$result…") > maxWidth) {
            result = result.dropLast(1)
        }
        return "$result…"
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                if (event.x <= labelWidth && event.y > rulerHeight) {
                    val index = ((event.y - rulerHeight) / rowHeight).toInt()
                    rows.getOrNull(index)?.let { onRowSelected?.invoke(it) }
                    return true
                }
                val index = ((event.y - rulerHeight) / rowHeight).toInt()
                val row = rows.getOrNull(index)
                if (row != null && event.x > labelWidth) {
                    val hit = row.keyframes.firstOrNull { abs(timeToX(it) - event.x) < context.dp(10f) }
                    if (hit != null) onKeyframeTapped?.invoke(row, hit)
                }
                draggingHead = true
                onSeek?.invoke(xToTime(event.x))
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (draggingHead) onSeek?.invoke(xToTime(event.x))
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                draggingHead = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }
}

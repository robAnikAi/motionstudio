package com.motionstudio.app.render

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.motionstudio.app.data.MediaLibrary
import com.motionstudio.app.model.Colors
import com.motionstudio.app.model.Gradient
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Draws a [Scene] on an Android canvas in scene coordinates.
 *
 * The same code paints the interactive preview, the project thumbnails and every
 * exported video frame, so what the editor shows is what the file contains.
 */
class SceneRenderer {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()

    fun draw(canvas: Canvas, scene: Scene, time: Double) {
        paintBackground(canvas, scene)
        scene.orderedLayers()
            .filter { it.first.parentId == null }
            .forEach { (layer, _) ->
                // One broken layer must never blank the whole frame.
                runCatching { drawLayer(canvas, scene, layer, time) }
            }
    }

    /** Renders one frame at [width] x [height] pixels. */
    fun renderBitmap(scene: Scene, time: Double, width: Int, height: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(width / scene.width.toFloat(), height / scene.height.toFloat())
        draw(canvas, scene, time)
        return bitmap
    }

    /* ------------------------------------------------------------ background */

    private fun paintBackground(canvas: Canvas, scene: Scene) {
        val w = scene.width.toFloat()
        val h = scene.height.toFloat()
        val gradient = scene.backgroundGradient
        fill.shader = null
        fill.style = Paint.Style.FILL
        fill.alpha = 255
        fill.color = Colors.parse(scene.background, Color.BLACK)
        if (gradient != null && gradient.stops.isNotEmpty()) {
            fill.shader = shaderFor(gradient, w, h, w / 2f, h / 2f)
        }
        canvas.drawRect(0f, 0f, w, h, fill)
        fill.shader = null
    }

    private fun shaderFor(gradient: Gradient, w: Float, h: Float, cx: Float, cy: Float): Shader? {
        val stops = gradient.stops
        if (stops.isEmpty()) return null
        val colors = IntArray(stops.size)
        val positions = FloatArray(stops.size)
        stops.forEachIndexed { index, stop ->
            colors[index] = Colors.parse(stop.c)
            positions[index] = stop.o.toFloat().coerceIn(0f, 1f)
        }
        if (colors.size == 1) return null
        return if (gradient.type == "radial") {
            RadialGradient(cx, cy, max(w, h) * 0.75f, colors, positions, Shader.TileMode.CLAMP)
        } else {
            val angle = Math.toRadians(gradient.angle)
            val dx = cos(angle).toFloat() * w * 0.5f
            val dy = sin(angle).toFloat() * h * 0.5f
            LinearGradient(cx - dx, cy - dy, cx + dx, cy + dy, colors, positions, Shader.TileMode.CLAMP)
        }
    }

    private fun layerShader(gradient: Gradient?, w: Float, h: Float): Shader? {
        if (gradient == null || gradient.stops.isEmpty()) return null
        val stops = gradient.stops
        val colors = IntArray(stops.size)
        val positions = FloatArray(stops.size)
        stops.forEachIndexed { index, stop ->
            colors[index] = Colors.parse(stop.c)
            positions[index] = stop.o.toFloat().coerceIn(0f, 1f)
        }
        if (colors.size == 1) return null
        return if (gradient.type == "radial") {
            RadialGradient(0f, 0f, max(w, h) / 2f, colors, positions, Shader.TileMode.CLAMP)
        } else {
            val angle = Math.toRadians(gradient.angle)
            val radius = max(w, h) / 2f
            LinearGradient(
                -cos(angle).toFloat() * radius,
                -sin(angle).toFloat() * radius,
                cos(angle).toFloat() * radius,
                sin(angle).toFloat() * radius,
                colors, positions, Shader.TileMode.CLAMP,
            )
        }
    }

    /* ----------------------------------------------------------------- layer */

    private fun drawLayer(canvas: Canvas, scene: Scene, layer: Layer, time: Double) {
        if (!layer.visibleAt(time)) return
        val opacity = layer.num("opacity", time).coerceIn(0f, 1f)
        if (opacity <= 0.002f) return
        // Sound and the camera have no pixels of their own.
        if (layer.type == "audio" || layer.type == "camera3d") return
        if (Scene3D.is3D(layer)) {
            runCatching { Scene3D.draw(canvas, scene, layer, time, fill) }
            return
        }

        val save = canvas.save()
        canvas.translate(layer.num("x", time), layer.num("y", time))
        val rotation = layer.num("rotation", time)
        if (rotation != 0f) canvas.rotate(rotation)
        val sx = layer.num("scaleX", time).let { if (it == 0f) 0.0001f else it }
        val sy = layer.num("scaleY", time).let { if (it == 0f) 0.0001f else it }
        if (sx != 1f || sy != 1f) canvas.scale(sx, sy)

        val w = layer.num("w", time)
        val h = layer.num("h", time)
        configurePaints(layer, time, opacity)

        when (layer.type) {
            "text" -> drawText(canvas, layer, time, w, h)
            "particles" -> drawParticles(canvas, layer, time)
            "image" -> drawImage(canvas, scene, layer, time, w, h, opacity)
            "group" -> Unit
            "line" -> drawLine(canvas, layer, time, w)
            "circle", "ellipse" -> {
                rect.set(-abs(w) / 2f, -abs(h) / 2f, abs(w) / 2f, abs(h) / 2f)
                canvas.drawOval(rect, fill)
                if (layer.color("stroke", time) != null && layer.num("strokeWidth", time) > 0f) {
                    canvas.drawOval(rect, stroke)
                }
            }
            "triangle" -> {
                path.reset()
                path.moveTo(0f, -h / 2f)
                path.lineTo(w / 2f, h / 2f)
                path.lineTo(-w / 2f, h / 2f)
                path.close()
                canvas.drawPath(path, fill)
                if (layer.color("stroke", time) != null && layer.num("strokeWidth", time) > 0f) {
                    canvas.drawPath(path, stroke)
                }
            }
            else -> {
                val radius = layer.num("radius", time)
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                canvas.drawRoundRect(rect, radius, radius, fill)
                if (layer.color("stroke", time) != null && layer.num("strokeWidth", time) > 0f) {
                    canvas.drawRoundRect(rect, radius, radius, stroke)
                }
            }
        }

        scene.layers.filter { it.parentId == layer.id }.forEach { child ->
            runCatching { drawLayer(canvas, scene, child, time) }
        }
        canvas.restoreToCount(save)
    }

    private fun configurePaints(layer: Layer, time: Double, opacity: Float) {
        val fillColor = layer.color("fill", time)
        val strokeColor = layer.color("stroke", time)
        val width = layer.num("w", time)
        val height = layer.num("h", time)

        fill.reset()
        fill.isAntiAlias = true
        fill.style = Paint.Style.FILL
        fill.color = Colors.parse(fillColor ?: "#FFFFFF")
        fill.alpha = (Color.alpha(fill.color) * opacity).toInt().coerceIn(0, 255)
        fill.shader = layerShader(layer.gradient, width, height)
        fill.maskFilter = null

        val glowSize = layer.num("glowSize", time)
        val glowColor = layer.color("glowColor", time)
        val shadowColor = layer.shadowColor
        val shadowBlur = layer.shadowBlur
        val blur = layer.num("blur", time)
        when {
            glowSize > 0f && glowColor != null -> {
                fill.setShadowLayer(glowSize, 0f, 0f, Colors.withAlpha(Colors.parse(glowColor), opacity))
            }
            shadowColor != null && shadowBlur > 0f -> {
                fill.setShadowLayer(shadowBlur, layer.shadowX, layer.shadowY, Colors.withAlpha(Colors.parse(shadowColor), opacity))
            }
            blur > 0f -> fill.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }

        stroke.reset()
        stroke.isAntiAlias = true
        stroke.style = Paint.Style.STROKE
        stroke.strokeCap = Paint.Cap.ROUND
        stroke.strokeJoin = Paint.Join.ROUND
        stroke.strokeWidth = max(0.5f, layer.num("strokeWidth", time))
        stroke.color = Colors.parse(strokeColor ?: "#FFFFFF")
        stroke.alpha = (Color.alpha(stroke.color) * opacity).toInt().coerceIn(0, 255)
    }

    /* ----------------------------------------------------------------- image */

    private fun drawImage(canvas: Canvas, scene: Scene, layer: Layer, time: Double, w: Float, h: Float, opacity: Float) {
        val boxW = abs(w).coerceAtLeast(1f)
        val boxH = abs(h).coerceAtLeast(1f)
        val bitmap = MediaLibrary.image(scene, scene.assetFor(layer))
        if (bitmap == null) {
            fill.reset()
            fill.isAntiAlias = true
            fill.style = Paint.Style.STROKE
            fill.strokeWidth = 2f
            fill.color = Color.argb((90 * opacity).toInt(), 138, 147, 169)
            rect.set(-boxW / 2f, -boxH / 2f, boxW / 2f, boxH / 2f)
            canvas.drawRoundRect(rect, 14f, 14f, fill)
            return
        }
        val scale = min(boxW / bitmap.width, boxH / bitmap.height)
        val drawW = bitmap.width * scale
        val drawH = bitmap.height * scale
        rect.set(-drawW / 2f, -drawH / 2f, drawW / 2f, drawH / 2f)
        fill.reset()
        fill.isAntiAlias = true
        fill.isFilterBitmap = true
        fill.alpha = (255 * opacity).toInt().coerceIn(0, 255)
        canvas.drawBitmap(bitmap, null, rect, fill)
    }

    /* ------------------------------------------------------------------ text */

    private fun typefaceFor(layer: Layer): Typeface {
        val family = layer.fontFamily.lowercase()
        val base = when {
            family.contains("serif") && !family.contains("sans") -> Typeface.SERIF
            family.contains("courier") || family.contains("mono") -> Typeface.MONOSPACE
            family.contains("condensed") -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
            family.contains("georgia") || family.contains("times") -> Typeface.SERIF
            else -> Typeface.SANS_SERIF
        }
        val style = when {
            layer.fontWeight >= 600 && layer.italic -> Typeface.BOLD_ITALIC
            layer.fontWeight >= 600 -> Typeface.BOLD
            layer.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }
        return Typeface.create(base, style)
    }

    private fun drawText(canvas: Canvas, layer: Layer, time: Double, w: Float, h: Float) {
        val content = layer.text.ifBlank { "Text" }
        val size = layer.num("fontSize", time).coerceAtLeast(1f)
        val tracking = layer.num("letterSpacing", time)
        textPaint.reset()
        textPaint.isAntiAlias = true
        textPaint.textSize = size
        textPaint.typeface = typefaceFor(layer)
        textPaint.textAlign = when (layer.align) {
            "left" -> Paint.Align.LEFT
            "right" -> Paint.Align.RIGHT
            else -> Paint.Align.CENTER
        }
        textPaint.letterSpacing = if (size > 0f) tracking / size else 0f

        val paintColor = Colors.parse(layer.color("fill", time) ?: "#FFFFFF")
        textPaint.color = paintColor
        textPaint.shader = layerShader(layer.gradient, w, h)
        val glowSize = layer.num("glowSize", time)
        val glowColor = layer.color("glowColor", time)
        if (glowSize > 0f && glowColor != null) {
            textPaint.setShadowLayer(glowSize, 0f, 0f, Colors.parse(glowColor))
        }

        val lines = content.split("\n")
        val lineHeight = size * layer.num("lineHeight", time).coerceAtLeast(0.2f)
        val total = lineHeight * lines.size
        val anchorX = when (layer.align) {
            "left" -> -w / 2f
            "right" -> w / 2f
            else -> 0f
        }
        val metrics = textPaint.fontMetrics
        lines.forEachIndexed { index, line ->
            val centerY = -total / 2f + lineHeight * index + lineHeight / 2f
            val baseline = centerY - (metrics.ascent + metrics.descent) / 2f
            textPaint.alpha = (Color.alpha(paintColor) * layer.num("opacity", time).coerceIn(0f, 1f)).toInt().coerceIn(0, 255)
            canvas.drawText(line, anchorX, baseline, textPaint)
        }
        textPaint.shader = null
        textPaint.clearShadowLayer()
    }

    /* -------------------------------------------------------------- particles */

    private fun drawParticles(canvas: Canvas, layer: Layer, time: Double) {
        val count = layer.count.coerceIn(1, 4000)
        val random = Random((layer.seed * 2654435761L).toInt())
        val w = layer.num("w", time)
        val h = layer.num("h", time)
        val speed = layer.num("particleSpeed", time)
        val size = layer.size
        val shape = layer.particleShape
        val save = canvas.save()

        val particle = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Colors.parse(layer.color("fill", time) ?: "#8AB4FF")
            style = Paint.Style.FILL
            val glow = layer.num("glowSize", time)
            val glowColor = layer.color("glowColor", time)
            if (glow > 0f && glowColor != null) setShadowLayer(glow, 0f, 0f, Colors.parse(glowColor))
        }

        repeat(count) {
            val baseX = random.nextFloat() * w - w / 2f
            val baseY = random.nextFloat() * h - h / 2f
            val vx = (random.nextFloat() - 0.5f) * 2f
            val vy = -random.nextFloat() * 1.4f - 0.2f
            val sizeJitter = size * (0.4f + random.nextFloat() * 1.2f)
            val phase = random.nextFloat() * (Math.PI * 2).toFloat()
            val sway = sin((time * 0.8 + phase).toFloat()) * 14f
            var x = baseX + vx * speed * time.toFloat() + sway
            var y = baseY + vy * speed * time.toFloat()
            x = ((x + w / 2f) % w + w) % w - w / 2f
            y = ((y + h / 2f) % h + h) % h - h / 2f
            particle.alpha = (255 * (0.25f + 0.75f * abs(sin((time * 1.3 + phase).toFloat())))).toInt().coerceIn(0, 255)
            when (shape) {
                "line" -> canvas.drawRect(x, y, x + 1.6f, y + sizeJitter * 3f, particle)
                "square" -> canvas.drawRect(x - sizeJitter / 2f, y - sizeJitter / 2f, x + sizeJitter / 2f, y + sizeJitter / 2f, particle)
                else -> canvas.drawCircle(x, y, sizeJitter / 2f, particle)
            }
        }
        canvas.restoreToCount(save)
    }

    /* ------------------------------------------------------------------ line */

    private fun drawLine(canvas: Canvas, layer: Layer, time: Double, w: Float) {
        val trim = layer.num("trimEnd", time).coerceIn(0f, 1f)
        if (trim <= 0f) return
        canvas.drawLine(-w / 2f, 0f, -w / 2f + w * trim, 0f, stroke)
    }

    /** Small poster frame used by the project cards. */
    fun thumbnail(scene: Scene, width: Int, height: Int, time: Double = 0.0): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val scale = min(width / scene.width.toFloat(), height / scene.height.toFloat())
        val matrix = Matrix()
        matrix.postScale(scale, scale)
        matrix.postTranslate((width - scene.width * scale) / 2f, (height - scene.height * scale) / 2f)
        canvas.concat(matrix)
        canvas.clipRect(0f, 0f, scene.width.toFloat(), scene.height.toFloat())
        draw(canvas, scene, time)
        return bitmap
    }
}

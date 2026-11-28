package com.motionstudio.app.render

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.motionstudio.app.model.Colors
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tan

/**
 * A small software 3D renderer for the "3D" layer types.
 *
 * Objects are normal scene layers, so they appear and disappear on the timeline
 * exactly like flat layers: a project can be 2D, turn into a 3D scene and go back
 * to 2D. Geometry is projected with a pinhole camera and painted back to front
 * (painter's algorithm) with a simple directional light.
 */
object Scene3D {

    private const val NEAR = 24f

    /** Camera used for the frame at [time]: the visible "camera3d" layer, or a default one. */
    class Camera(
        val x: Float,
        val y: Float,
        val z: Float,
        val rx: Float,
        val ry: Float,
        val rz: Float,
        val fov: Float,
    )

    fun is3D(layer: Layer): Boolean =
        layer.type == "cube" || layer.type == "sphere" || layer.type == "plane"

    fun has3D(scene: Scene): Boolean = scene.layers.any { is3D(it) || it.type == "camera3d" }

    fun camera(scene: Scene, time: Double): Camera {
        val layer = scene.layers.firstOrNull { it.type == "camera3d" && it.visibleAt(time) }
        if (layer != null) {
            return Camera(
                layer.num("x", time),
                layer.num("y", time),
                layer.num("z", time),
                layer.num("rx", time),
                layer.num("ry", time),
                layer.num("rz", time),
                layer.num("fov", time).coerceIn(12f, 120f),
            )
        }
        return Camera(0f, 0f, -(max(scene.width, scene.height) * 1.3f), 0f, 0f, 0f, 55f)
    }

    private fun focal(scene: Scene, cam: Camera): Float =
        (scene.height / 2f) / tan(cam.fov * Math.PI.toFloat() / 360f).coerceAtLeast(0.05f)

    /* ---------------------------------------------------------------- math */

    private fun rotateX(v: FloatArray, degrees: Float): FloatArray {
        if (degrees == 0f) return v
        val a = degrees * Math.PI.toFloat() / 180f
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(v[0], v[1] * c - v[2] * s, v[1] * s + v[2] * c)
    }

    private fun rotateY(v: FloatArray, degrees: Float): FloatArray {
        if (degrees == 0f) return v
        val a = degrees * Math.PI.toFloat() / 180f
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(v[0] * c + v[2] * s, v[1], -v[0] * s + v[2] * c)
    }

    private fun rotateZ(v: FloatArray, degrees: Float): FloatArray {
        if (degrees == 0f) return v
        val a = degrees * Math.PI.toFloat() / 180f
        val c = cos(a)
        val s = sin(a)
        return floatArrayOf(v[0] * c - v[1] * s, v[0] * s + v[1] * c, v[2])
    }

    /** World space to camera space: move the camera to the origin, then undo its rotation. */
    private fun toCamera(cam: Camera, world: FloatArray): FloatArray {
        val local = floatArrayOf(world[0] - cam.x, world[1] - cam.y, world[2] - cam.z)
        val v = rotateX(local, -cam.rx)
        val y = rotateY(v, -cam.ry)
        return rotateZ(y, -cam.rz)
    }

    private fun worldPoint(layer: Layer, local: FloatArray, time: Double, scale: Float): FloatArray {
        val p = rotateX(local, layer.num("rx", time))
        val q = rotateY(p, layer.num("ry", time))
        val r = rotateZ(q, layer.num("rz", time))
        return floatArrayOf(
            r[0] * scale + layer.num("x", time),
            r[1] * scale + layer.num("y", time),
            r[2] * scale + layer.num("z", time),
        )
    }

    private fun project(v: FloatArray, cam: Camera, focal: Float, scene: Scene): FloatArray {
        val depth = if (v[2] < NEAR) NEAR else v[2]
        return floatArrayOf(
            scene.width / 2f + focal * v[0] / depth,
            scene.height / 2f + focal * v[1] / depth,
            depth,
        )
    }

    private fun normal(a: FloatArray, b: FloatArray, c: FloatArray): FloatArray {
        val ux = b[0] - a[0]
        val uy = b[1] - a[1]
        val uz = b[2] - a[2]
        val vx = c[0] - a[0]
        val vy = c[1] - a[1]
        val vz = c[2] - a[2]
        val nx = uy * vz - uz * vy
        val ny = uz * vx - ux * vz
        val nz = ux * vy - uy * vx
        val length = kotlin.math.sqrt(nx * nx + ny * ny + nz * nz)
        if (length < 0.0001f) return floatArrayOf(0f, 0f, 0f)
        return floatArrayOf(nx / length, ny / length, nz / length)
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    /* ------------------------------------------------------------ geometry */

    private fun quads(layer: Layer, time: Double): List<Array<FloatArray>> {
        val size = layer.num("w", time).let { if (abs(it) < 1f) 300f else abs(it) }
        return when (layer.type) {
            "cube" -> {
                val s = size / 2f
                fun v(x: Float, y: Float, z: Float) = floatArrayOf(x * s, y * s, z * s)
                listOf(
                    arrayOf(v(-1f, -1f, 1f), v(1f, -1f, 1f), v(1f, 1f, 1f), v(-1f, 1f, 1f)),
                    arrayOf(v(1f, -1f, -1f), v(-1f, -1f, -1f), v(-1f, 1f, -1f), v(1f, 1f, -1f)),
                    arrayOf(v(-1f, -1f, -1f), v(-1f, -1f, 1f), v(-1f, 1f, 1f), v(-1f, 1f, -1f)),
                    arrayOf(v(1f, -1f, 1f), v(1f, -1f, -1f), v(1f, 1f, -1f), v(1f, 1f, 1f)),
                    arrayOf(v(-1f, -1f, -1f), v(1f, -1f, -1f), v(1f, -1f, 1f), v(-1f, -1f, 1f)),
                    arrayOf(v(-1f, 1f, 1f), v(1f, 1f, 1f), v(1f, 1f, -1f), v(-1f, 1f, -1f)),
                )
            }
            "sphere" -> {
                val radius = size / 2f
                val latSegments = 9
                val lonSegments = 14
                val out = ArrayList<Array<FloatArray>>(latSegments * lonSegments)
                fun point(lat: Int, lon: Int): FloatArray {
                    val theta = Math.PI * lat / latSegments
                    val phi = 2 * Math.PI * lon / lonSegments
                    return floatArrayOf(
                        (radius * sin(theta) * cos(phi)).toFloat(),
                        (-radius * cos(theta)).toFloat(),
                        (radius * sin(theta) * sin(phi)).toFloat(),
                    )
                }
                for (lat in 0 until latSegments) {
                    for (lon in 0 until lonSegments) {
                        out.add(
                            arrayOf(
                                point(lat, lon),
                                point(lat, lon + 1),
                                point(lat + 1, lon + 1),
                                point(lat + 1, lon),
                            ),
                        )
                    }
                }
                out
            }
            else -> {
                val w = layer.num("w", time).let { if (abs(it) < 1f) 900f else abs(it) } / 2f
                val h = layer.num("h", time).let { if (abs(it) < 1f) 540f else abs(it) } / 2f
                listOf(
                    arrayOf(
                        floatArrayOf(-w, -h, 0f),
                        floatArrayOf(w, -h, 0f),
                        floatArrayOf(w, h, 0f),
                        floatArrayOf(-w, h, 0f),
                    ),
                )
            }
        }
    }

    /* --------------------------------------------------------------- paint */

    fun draw(canvas: Canvas, scene: Scene, layer: Layer, time: Double, paint: Paint) {
        val opacity = layer.num("opacity", time).coerceIn(0f, 1f)
        if (opacity <= 0.004f) return
        val cam = camera(scene, time)
        val focal = focal(scene, cam)
        val scale = layer.num("scaleX", time).let { if (abs(it) < 0.01f) 0.01f else it }
        val data = build(scene, layer, time, cam, focal, scale) ?: return
        if (data.faces.isEmpty()) return

        val base = Colors.parse(layer.color("fill", time) ?: "#7C8BFF")
        val stroke = layer.color("stroke", time)
        val strokeWidth = layer.num("strokeWidth", time)

        val path = Path()
        paint.reset()
        paint.isAntiAlias = true
        paint.style = Paint.Style.FILL
        data.faces.forEach { face ->
            path.reset()
            face.points.forEachIndexed { index, point ->
                if (index == 0) path.moveTo(point[0], point[1]) else path.lineTo(point[0], point[1])
            }
            path.close()
            paint.color = Color.argb(
                (Color.alpha(base) * opacity).toInt().coerceIn(0, 255),
                (Color.red(base) * face.shade).toInt().coerceIn(0, 255),
                (Color.green(base) * face.shade).toInt().coerceIn(0, 255),
                (Color.blue(base) * face.shade).toInt().coerceIn(0, 255),
            )
            canvas.drawPath(path, paint)
            // Hairline with the same colour closes gaps between neighbouring quads.
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 1.2f
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
        }

        if (stroke != null && strokeWidth > 0f) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = strokeWidth
            paint.color = Colors.withAlpha(Colors.parse(stroke), opacity)
            data.faces.forEach { face ->
                path.reset()
                face.points.forEachIndexed { index, point ->
                    if (index == 0) path.moveTo(point[0], point[1]) else path.lineTo(point[0], point[1])
                }
                path.close()
                canvas.drawPath(path, paint)
            }
        }
    }

    private class Face(val points: List<FloatArray>, val depth: Float, val shade: Float)

    private class Mesh(val faces: List<Face>, val bounds: RectF)

    /** Builds the projected, depth-sorted mesh of one 3D layer. */
    private fun build(
        scene: Scene,
        layer: Layer,
        time: Double,
        cam: Camera,
        focal: Float,
        scale: Float,
    ): Mesh? {
        val closed = layer.type != "plane"
        val centerCam = toCamera(
            cam,
            floatArrayOf(layer.num("x", time), layer.num("y", time), layer.num("z", time)),
        )
        // Direction towards the light: above, left and slightly behind the viewer.
        // A direction is rotated with the camera but not moved by its position.
        val light = rotateZ(rotateY(rotateX(floatArrayOf(-0.42f, -0.62f, -0.66f), -cam.rx), -cam.ry), -cam.rz)

        val faces = ArrayList<Face>()
        val bounds = RectF(Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE)
        var projectedAny = false

        quads(layer, time).forEach { quad ->
            val camPoints = quad.map { local -> toCamera(cam, worldPoint(layer, local, time, scale)) }
            if (camPoints.any { it[2] < NEAR }) return@forEach
            var n = normal(camPoints[0], camPoints[1], camPoints[2])
            if (n[0] == 0f && n[1] == 0f && n[2] == 0f) return@forEach
            val centroid = floatArrayOf(
                (camPoints[0][0] + camPoints[1][0] + camPoints[2][0] + camPoints[3][0]) / 4f,
                (camPoints[0][1] + camPoints[1][1] + camPoints[2][1] + camPoints[3][1]) / 4f,
                (camPoints[0][2] + camPoints[1][2] + camPoints[2][2] + camPoints[3][2]) / 4f,
            )
            if (closed) {
                // Point the normal outwards, then drop faces turned away from the camera.
                val outward = floatArrayOf(
                    centroid[0] - centerCam[0],
                    centroid[1] - centerCam[1],
                    centroid[2] - centerCam[2],
                )
                if (dot(n, outward) < 0f) n = floatArrayOf(-n[0], -n[1], -n[2])
                if (dot(n, centroid) >= 0f) return@forEach
            } else if (dot(n, centroid) > 0f) {
                n = floatArrayOf(-n[0], -n[1], -n[2])
            }

            val shade = 0.34f + 0.66f * max(0f, dot(n, light)).coerceAtMost(1f)
            val points = camPoints.map { project(it, cam, focal, scene) }
            points.forEach { point ->
                projectedAny = true
                if (point[0] < bounds.left) bounds.left = point[0]
                if (point[1] < bounds.top) bounds.top = point[1]
                if (point[0] > bounds.right) bounds.right = point[0]
                if (point[1] > bounds.bottom) bounds.bottom = point[1]
            }
            faces.add(Face(points, centroid[2], shade))
        }

        if (!projectedAny) return null
        faces.sortByDescending { it.depth }
        return Mesh(faces, bounds)
    }

    /** Screen-space box of a 3D layer, used for selection and hit testing. */
    fun bounds(scene: Scene, layer: Layer, time: Double): RectF? {
        val cam = camera(scene, time)
        val scale = layer.num("scaleX", time).let { if (abs(it) < 0.01f) 0.01f else it }
        val mesh = build(scene, layer, time, cam, focal(scene, cam), scale) ?: return null
        if (mesh.bounds.width() <= 0f || mesh.bounds.height() <= 0f) return null
        return mesh.bounds
    }

    /** Scene pixels per world unit at the object depth, used to drag 3D objects. */
    fun screenScale(scene: Scene, layer: Layer, time: Double): Float {
        val cam = camera(scene, time)
        val depth = max(NEAR, layer.num("z", time) - cam.z)
        return focal(scene, cam) / depth
    }
}

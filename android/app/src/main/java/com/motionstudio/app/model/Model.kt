package com.motionstudio.app.model

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

/* ------------------------------------------------------------------ easing */

/** Easing curves are pure functions on t in [0,1] and match the JS runtime. */
object Easing {
    val NAMES = listOf(
        "linear", "easeIn", "easeOut", "easeInOut",
        "easeInQuad", "easeOutQuad", "easeInOutQuad",
        "easeInCubic", "easeOutCubic", "easeInOutCubic",
        "easeInExpo", "easeOutExpo", "easeInOutExpo",
        "easeInSine", "easeOutSine", "easeInOutSine",
        "easeInBack", "easeOutBack", "easeInOutBack",
        "easeOutElastic", "easeOutBounce",
    )

    fun apply(name: String?, raw: Double): Double {
        val t = raw.coerceIn(0.0, 1.0)
        return when (name) {
            null, "", "linear" -> t
            "easeIn", "easeInCubic" -> t * t * t
            "easeOut", "easeOutCubic" -> 1 - (1 - t).pow(3)
            "easeInOut", "easeInOutCubic" -> if (t < 0.5) 4 * t * t * t else 1 - (-2 * t + 2).pow(3) / 2
            "easeInQuad" -> t * t
            "easeOutQuad" -> 1 - (1 - t) * (1 - t)
            "easeInOutQuad" -> if (t < 0.5) 2 * t * t else 1 - (-2 * t + 2).pow(2) / 2
            "easeInExpo" -> if (t <= 0.0) 0.0 else 2.0.pow(10 * t - 10)
            "easeOutExpo" -> if (t >= 1.0) 1.0 else 1 - 2.0.pow(-10 * t)
            "easeInOutExpo" -> when {
                t <= 0.0 -> 0.0
                t >= 1.0 -> 1.0
                t < 0.5 -> 2.0.pow(20 * t - 10) / 2
                else -> (2 - 2.0.pow(-20 * t + 10)) / 2
            }
            "easeInSine" -> 1 - kotlin.math.cos(t * Math.PI / 2)
            "easeOutSine" -> kotlin.math.sin(t * Math.PI / 2)
            "easeInOutSine" -> -(kotlin.math.cos(Math.PI * t) - 1) / 2
            "easeInBack" -> {
                val c1 = 1.70158
                (c1 + 1) * t * t * t - c1 * t * t
            }
            "easeOutBack" -> {
                val c1 = 1.70158
                val c3 = c1 + 1
                1 + c3 * (t - 1).pow(3) + c1 * (t - 1).pow(2)
            }
            "easeInOutBack" -> {
                val c1 = 1.70158
                val c2 = c1 * 1.525
                if (t < 0.5) {
                    (2 * t).pow(2) * ((c2 + 1) * 2 * t - c2) / 2
                } else {
                    ((2 * t - 2).pow(2) * ((c2 + 1) * (t * 2 - 2) + c2) + 2) / 2
                }
            }
            "easeOutElastic" -> {
                val c4 = 2 * Math.PI / 3
                when {
                    t <= 0.0 -> 0.0
                    t >= 1.0 -> 1.0
                    else -> 2.0.pow(-10 * t) * kotlin.math.sin((t * 10 - 0.75) * c4) + 1
                }
            }
            "easeOutBounce" -> bounce(t)
            else -> t
        }
    }

    private fun bounce(t: Double): Double {
        val n1 = 7.5625
        val d1 = 2.75
        var x = t
        return when {
            x < 1 / d1 -> n1 * x * x
            x < 2 / d1 -> { x -= 1.5 / d1; n1 * x * x + 0.75 }
            x < 2.5 / d1 -> { x -= 2.25 / d1; n1 * x * x + 0.9375 }
            else -> { x -= 2.625 / d1; n1 * x * x + 0.984375 }
        }
    }
}

/* ------------------------------------------------------------------- color */

/** ARGB helpers; project colors are stored as "#rgb", "#rrggbb" or "rgba(r,g,b,a)". */
object Colors {
    fun parse(value: String?, fallback: Int = 0xFFFFFFFF.toInt()): Int {
        val text = value?.trim().orEmpty()
        if (text.isEmpty()) return fallback
        if (text.startsWith("#")) {
            var hex = text.substring(1)
            if (hex.length == 3) hex = hex.map { "$it$it" }.joinToString("")
            val rgb = hex.take(6).toLongOrNull(16) ?: return fallback
            val alpha = if (hex.length >= 8) hex.substring(6, 8).toIntOrNull(16) ?: 255 else 255
            return ((alpha and 0xFF) shl 24) or (rgb.toInt() and 0xFFFFFF)
        }
        val match = Regex("rgba?\\(([^)]+)\\)").find(text) ?: return fallback
        val parts = match.groupValues[1].split(Regex("[,/\\s]+")).filter { it.isNotBlank() }
        val r = parts.getOrNull(0)?.toFloatOrNull()?.toInt() ?: 255
        val g = parts.getOrNull(1)?.toFloatOrNull()?.toInt() ?: 255
        val b = parts.getOrNull(2)?.toFloatOrNull()?.toInt() ?: 255
        val a = parts.getOrNull(3)?.toFloatOrNull() ?: 1f
        return ((a.coerceIn(0f, 1f) * 255).toInt() shl 24) or
            ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
    }

    fun red(color: Int) = (color shr 16) and 0xFF
    fun green(color: Int) = (color shr 8) and 0xFF
    fun blue(color: Int) = color and 0xFF
    fun alpha(color: Int) = (color ushr 24) and 0xFF

    fun mix(a: String, b: String, t: Double): String {
        val c1 = parse(a)
        val c2 = parse(b)
        val p = t.coerceIn(0.0, 1.0)
        fun channel(x: Int, y: Int) = (x + (y - x) * p).toInt().coerceIn(0, 255)
        return "rgba(${channel(red(c1), red(c2))},${channel(green(c1), green(c2))}," +
            "${channel(blue(c1), blue(c2))},${alpha(c1) / 255.0 + (alpha(c2) - alpha(c1)) / 255.0 * p})"
    }

    fun withAlpha(color: Int, factor: Float): Int {
        val a = (alpha(color) * factor).toInt().coerceIn(0, 255)
        return (a shl 24) or (color and 0xFFFFFF)
    }

    fun toHex(color: Int): String =
        String.format("#%02X%02X%02X", red(color), green(color), blue(color)).lowercase()
}

/* -------------------------------------------------------------------- data */

data class Stop(var c: String = "#000000", var o: Double = 0.0)

data class Gradient(
    var type: String = "linear",
    var angle: Double = 90.0,
    var stops: MutableList<Stop> = mutableListOf(),
) {
    fun toJson(): JSONObject {
        val arr = JSONArray()
        stops.forEach { arr.put(JSONObject().put("c", it.c).put("o", it.o)) }
        return JSONObject().put("type", type).put("angle", angle).put("stops", arr)
    }

    companion object {
        fun fromJson(obj: JSONObject?): Gradient? {
            if (obj == null) return null
            val raw = obj.optJSONArray("stops") ?: return null
            val stops = mutableListOf<Stop>()
            for (i in 0 until raw.length()) {
                val item = raw.optJSONObject(i) ?: continue
                val c = item.optString("c").ifBlank { item.optString("color") }
                if (c.isBlank()) continue
                val offset = if (item.has("o")) item.optDouble("o") else item.optDouble("offset", 0.0)
                stops.add(Stop(c, offset))
            }
            if (stops.isEmpty()) return null
            return Gradient(
                type = if (obj.optString("type") == "radial") "radial" else "linear",
                angle = obj.optDouble("angle", 90.0),
                stops = stops,
            )
        }
    }
}

data class Keyframe(var t: Double, var v: Double, var color: String? = null, var easing: String = "easeInOut")

/** A layer of the scene. Numbers stay as floats; animated values live in [tracks]. */
class Layer {
    var id: String = newId()
    var type: String = "rect"
    var name: String = "Layer"
    var x: Float = 0f
    var y: Float = 0f
    var w: Float = 240f
    var h: Float = 240f
    var rotation: Float = 0f
    var scaleX: Float = 1f
    var scaleY: Float = 1f
    var opacity: Float = 1f
    var fill: String? = "#7C8BFF"
    var stroke: String? = null
    var strokeWidth: Float = 0f
    var radius: Float = 0f
    var blur: Float = 0f
    var gradient: Gradient? = null
    var glowColor: String? = null
    var glowSize: Float = 0f
    var shadowColor: String? = null
    var shadowBlur: Float = 0f
    var shadowX: Float = 0f
    var shadowY: Float = 0f

    var text: String = ""
    var fontFamily: String = "sans"
    var fontSize: Float = 84f
    var fontWeight: Int = 700
    var italic: Boolean = false
    var letterSpacing: Float = 0f
    var lineHeight: Float = 1.15f
    var align: String = "center"

    var count: Int = 120
    var seed: Int = 7
    var size: Float = 4f
    var particleSpeed: Float = 40f
    var particleShape: String = "circle"

    /* --- media -------------------------------------------------------------- */

    /** Asset of the project media folder used by "image" and "audio" layers. */
    var assetId: String? = null
    var volume: Float = 1f
    var fadeIn: Float = 0f
    var fadeOut: Float = 0f

    /* --- 3D ----------------------------------------------------------------- */

    /** World Z for 3D objects and the camera; 0 for flat layers. */
    var z: Float = 0f
    var rx: Float = 0f
    var ry: Float = 0f
    var rz: Float = 0f
    var fov: Float = 55f

    var trimEnd: Float = 1f
    var visible: Boolean = true
    var inTime: Double = 0.0
    var outTime: Double? = null
    var parentId: String? = null
    var tracks: MutableMap<String, MutableList<Keyframe>> = linkedMapOf()

    /* ------------------------------------------------------------- helpers */

    fun animatedProps(): List<String> = tracks.keys.filter { (tracks[it]?.size ?: 0) > 0 }

    fun hasAnimation(): Boolean = animatedProps().isNotEmpty()

    fun base(prop: String): Any? = when (prop) {
        "x" -> x
        "y" -> y
        "w" -> w
        "h" -> h
        "rotation" -> rotation
        "scaleX" -> scaleX
        "scaleY" -> scaleY
        "opacity" -> opacity
        "fill" -> fill
        "stroke" -> stroke
        "strokeWidth" -> strokeWidth
        "radius" -> radius
        "blur" -> blur
        "fontSize" -> fontSize
        "letterSpacing" -> letterSpacing
        "lineHeight" -> lineHeight
        "glowSize" -> glowSize
        "glowColor" -> glowColor
        "trimEnd" -> trimEnd
        "particleSpeed" -> particleSpeed
        "z" -> z
        "rx" -> rx
        "ry" -> ry
        "rz" -> rz
        "fov" -> fov
        "volume" -> volume
        "fadeIn" -> fadeIn
        "fadeOut" -> fadeOut
        else -> null
    }

    fun num(prop: String, time: Double): Float {
        val track = tracks[prop]
        if (track.isNullOrEmpty()) return (base(prop) as? Number)?.toFloat() ?: 0f
        return sampleNumber(track, time) ?: (base(prop) as? Number)?.toFloat() ?: 0f
    }

    fun color(prop: String, time: Double): String? {
        val track = tracks[prop]
        if (track.isNullOrEmpty()) return base(prop) as? String
        return sampleColor(track, time) ?: (base(prop) as? String)
    }

    fun visibleAt(time: Double): Boolean {
        if (!visible) return false
        if (time < inTime) return false
        val out = outTime
        if (out != null && time > out) return false
        return true
    }

    fun keyframeAt(prop: String, time: Double): Keyframe? =
        tracks[prop]?.firstOrNull { kotlin.math.abs(it.t - time) < 0.02 }

    fun setKeyframe(prop: String, time: Double, value: Double, easing: String = "easeInOut", color: String? = null) {
        val track = tracks.getOrPut(prop) { mutableListOf() }
        val snapped = (time * 1000).toInt() / 1000.0
        val existing = track.firstOrNull { kotlin.math.abs(it.t - snapped) < 0.02 }
        if (existing != null) {
            existing.v = value
            existing.color = color
            existing.easing = easing
        } else {
            track.add(Keyframe(snapped, value, color, easing))
        }
        track.sortBy { it.t }
    }

    fun setKeyframeColor(prop: String, time: Double, color: String, easing: String = "easeInOut") {
        setKeyframe(prop, time, 0.0, easing, color)
    }

    fun removeKeyframe(prop: String, time: Double): Boolean {
        val track = tracks[prop] ?: return false
        val hit = track.firstOrNull { kotlin.math.abs(it.t - time) < 0.02 } ?: return false
        track.remove(hit)
        if (track.isEmpty()) tracks.remove(prop)
        return true
    }

    /** Writes a property, or a keyframe when that property is already animated. */
    fun applyProp(prop: String, time: Double, value: Float) {
        val track = tracks[prop]
        if (!track.isNullOrEmpty()) setKeyframe(prop, time, value.toDouble(), track.last().easing) else setNumber(prop, value)
    }

    fun setNumber(prop: String, value: Float) {
        when (prop) {
            "x" -> x = value
            "y" -> y = value
            "w" -> w = value
            "h" -> h = value
            "rotation" -> rotation = value
            "scaleX" -> scaleX = value
            "scaleY" -> scaleY = value
            "opacity" -> opacity = value
            "strokeWidth" -> strokeWidth = value
            "radius" -> radius = value
            "blur" -> blur = value
            "fontSize" -> fontSize = value
            "letterSpacing" -> letterSpacing = value
            "lineHeight" -> lineHeight = value
            "glowSize" -> glowSize = value
            "trimEnd" -> trimEnd = value
            "particleSpeed" -> particleSpeed = value
            "z" -> z = value
            "rx" -> rx = value
            "ry" -> ry = value
            "rz" -> rz = value
            "fov" -> fov = value
            "volume" -> volume = value
            "fadeIn" -> fadeIn = value
            "fadeOut" -> fadeOut = value
        }
    }

    fun deepCopy(): Layer = fromJson(toJson())

    fun toJson(): JSONObject {
        val obj = JSONObject()
        obj.put("id", id)
        obj.put("type", type)
        obj.put("name", name)
        obj.put("x", x.toDouble())
        obj.put("y", y.toDouble())
        obj.put("w", w.toDouble())
        obj.put("h", h.toDouble())
        obj.put("rotation", rotation.toDouble())
        obj.put("scaleX", scaleX.toDouble())
        obj.put("scaleY", scaleY.toDouble())
        obj.put("opacity", opacity.toDouble())
        obj.put("fill", fill ?: JSONObject.NULL)
        obj.put("stroke", stroke ?: JSONObject.NULL)
        obj.put("strokeWidth", strokeWidth.toDouble())
        obj.put("radius", radius.toDouble())
        obj.put("blur", blur.toDouble())
        obj.put("gradient", gradient?.toJson() ?: JSONObject.NULL)
        obj.put("glowColor", glowColor ?: JSONObject.NULL)
        obj.put("glowSize", glowSize.toDouble())
        obj.put("shadowColor", shadowColor ?: JSONObject.NULL)
        obj.put("shadowBlur", shadowBlur.toDouble())
        obj.put("shadowX", shadowX.toDouble())
        obj.put("shadowY", shadowY.toDouble())
        obj.put("text", text)
        obj.put("fontFamily", fontFamily)
        obj.put("fontSize", fontSize.toDouble())
        obj.put("fontWeight", fontWeight)
        obj.put("italic", italic)
        obj.put("letterSpacing", letterSpacing.toDouble())
        obj.put("lineHeight", lineHeight.toDouble())
        obj.put("align", align)
        obj.put("count", count)
        obj.put("seed", seed)
        obj.put("size", size.toDouble())
        obj.put("particleSpeed", particleSpeed.toDouble())
        obj.put("shape", particleShape)
        obj.put("assetId", assetId ?: JSONObject.NULL)
        obj.put("volume", volume.toDouble())
        obj.put("fadeIn", fadeIn.toDouble())
        obj.put("fadeOut", fadeOut.toDouble())
        obj.put("z", z.toDouble())
        obj.put("rx", rx.toDouble())
        obj.put("ry", ry.toDouble())
        obj.put("rz", rz.toDouble())
        obj.put("fov", fov.toDouble())
        obj.put("trimEnd", trimEnd.toDouble())
        obj.put("visible", visible)
        obj.put("inTime", inTime)
        obj.put("outTime", outTime ?: JSONObject.NULL)
        obj.put("parentId", parentId ?: JSONObject.NULL)
        obj.put("tracks", tracksJson())
        return obj
    }

    private fun tracksJson(): JSONObject {
        val out = JSONObject()
        tracks.forEach { (prop, list) ->
            if (list.isEmpty()) return@forEach
            val arr = JSONArray()
            list.forEach { k ->
                val item = JSONObject().put("t", k.t)
                if (k.color != null) item.put("v", k.color) else item.put("v", k.v)
                item.put("easing", k.easing)
                arr.put(item)
            }
            out.put(prop, arr)
        }
        return out
    }

    companion object {
        fun newId(): String = "L" + System.currentTimeMillis().toString(36) + Random.nextInt(1000, 9999)

        fun create(type: String): Layer {
            val layer = Layer()
            layer.type = type
            layer.name = when (type) {
                "text" -> "Text"
                "circle" -> "Circle"
                "ellipse" -> "Ellipse"
                "triangle" -> "Triangle"
                "line" -> "Line"
                "particles" -> "Particles"
                "group" -> "Group"
                "rect" -> "Rectangle"
                "image" -> "Image"
                "audio" -> "Audio"
                "cube" -> "Cube 3D"
                "sphere" -> "Sphere 3D"
                "plane" -> "Plane 3D"
                "camera3d" -> "Camera 3D"
                else -> type.replaceFirstChar { it.uppercase() }
            }
            when (type) {
                "text" -> {
                    layer.text = "Your text here"
                    layer.fill = "#FFFFFF"
                    layer.fontSize = 84f
                    layer.w = 900f
                    layer.h = 120f
                }
                "line" -> {
                    layer.w = 500f
                    layer.h = 0f
                    layer.fill = null
                    layer.stroke = "#FFFFFF"
                    layer.strokeWidth = 4f
                }
                "circle", "ellipse" -> {
                    layer.w = 300f
                    layer.h = 300f
                }
                "particles" -> {
                    layer.fill = "#8AB4FF"
                    layer.opacity = 0.85f
                    layer.w = 1920f
                    layer.h = 1080f
                    layer.glowColor = "#5B8CFF"
                    layer.glowSize = 18f
                }
                "group" -> {
                    layer.fill = null
                    layer.w = 0f
                    layer.h = 0f
                }
                "image" -> {
                    layer.fill = null
                    layer.w = 800f
                    layer.h = 450f
                }
                "audio" -> {
                    layer.fill = null
                    layer.stroke = null
                    layer.w = 0f
                    layer.h = 0f
                }
                "cube", "sphere" -> {
                    layer.fill = "#7C8BFF"
                    layer.w = 400f
                }
                "plane" -> {
                    layer.fill = "#2A3550"
                    layer.w = 900f
                    layer.h = 540f
                }
                "camera3d" -> {
                    layer.fill = null
                    layer.w = 0f
                    layer.h = 0f
                    layer.z = -1400f
                    layer.fov = 55f
                }
            }
            return layer
        }

        fun fromJson(obj: JSONObject): Layer {
            val layer = Layer()
            layer.id = obj.optString("id").ifBlank { newId() }
            layer.type = obj.optString("type", "rect")
            layer.name = obj.optString("name", layer.type)
            layer.x = obj.optDouble("x", 0.0).toFloat()
            layer.y = obj.optDouble("y", 0.0).toFloat()
            layer.w = obj.optDouble("w", 240.0).toFloat()
            layer.h = obj.optDouble("h", 240.0).toFloat()
            layer.rotation = obj.optDouble("rotation", 0.0).toFloat()
            layer.scaleX = obj.optDouble("scaleX", 1.0).toFloat()
            layer.scaleY = obj.optDouble("scaleY", 1.0).toFloat()
            layer.opacity = obj.optDouble("opacity", 1.0).toFloat()
            layer.fill = obj.optStringOrNull("fill")
            layer.stroke = obj.optStringOrNull("stroke")
            layer.strokeWidth = obj.optDouble("strokeWidth", 0.0).toFloat()
            layer.radius = obj.optDouble("radius", 0.0).toFloat()
            layer.blur = obj.optDouble("blur", 0.0).toFloat()
            layer.gradient = Gradient.fromJson(obj.optJSONObject("gradient"))
            layer.glowColor = obj.optStringOrNull("glowColor")
            layer.glowSize = obj.optDouble("glowSize", 0.0).toFloat()
            layer.shadowColor = obj.optStringOrNull("shadowColor")
            layer.shadowBlur = obj.optDouble("shadowBlur", 0.0).toFloat()
            layer.shadowX = obj.optDouble("shadowX", 0.0).toFloat()
            layer.shadowY = obj.optDouble("shadowY", 0.0).toFloat()
            layer.text = obj.optString("text", "")
            layer.fontFamily = obj.optString("fontFamily", "sans")
            layer.fontSize = obj.optDouble("fontSize", 84.0).toFloat()
            layer.fontWeight = obj.optInt("fontWeight", 700)
            layer.italic = obj.optBoolean("italic", false)
            layer.letterSpacing = obj.optDouble("letterSpacing", 0.0).toFloat()
            layer.lineHeight = obj.optDouble("lineHeight", 1.15).toFloat()
            layer.align = obj.optString("align", "center")
            layer.count = obj.optInt("count", 120)
            layer.seed = obj.optInt("seed", 7)
            layer.size = obj.optDouble("size", 4.0).toFloat()
            layer.particleSpeed = obj.optDouble("particleSpeed", 40.0).toFloat()
            layer.particleShape = obj.optString("shape", "circle")
            layer.assetId = obj.optStringOrNull("assetId")
            layer.volume = obj.optDouble("volume", 1.0).toFloat()
            layer.fadeIn = obj.optDouble("fadeIn", 0.0).toFloat()
            layer.fadeOut = obj.optDouble("fadeOut", 0.0).toFloat()
            layer.z = obj.optDouble("z", 0.0).toFloat()
            layer.rx = obj.optDouble("rx", 0.0).toFloat()
            layer.ry = obj.optDouble("ry", 0.0).toFloat()
            layer.rz = obj.optDouble("rz", 0.0).toFloat()
            layer.fov = obj.optDouble("fov", 55.0).toFloat()
            layer.trimEnd = obj.optDouble("trimEnd", 1.0).toFloat()
            layer.visible = obj.optBoolean("visible", true)
            layer.inTime = obj.optDouble("inTime", 0.0)
            layer.outTime = if (obj.isNull("outTime")) null else obj.optDouble("outTime")
            layer.parentId = obj.optStringOrNull("parentId")
            val tracks = obj.optJSONObject("tracks")
            if (tracks != null) {
                val keys = tracks.keys()
                while (keys.hasNext()) {
                    val prop = keys.next()
                    val arr = tracks.optJSONArray(prop) ?: continue
                    val list = mutableListOf<Keyframe>()
                    for (i in 0 until arr.length()) {
                        val k = arr.optJSONObject(i) ?: continue
                        val value = k.opt("v")
                        val list2 = if (value is Number) {
                            Keyframe(k.optDouble("t", 0.0), value.toDouble(), null, k.optString("easing", "easeInOut"))
                        } else if (value is String) {
                            Keyframe(k.optDouble("t", 0.0), 0.0, value, k.optString("easing", "easeInOut"))
                        } else {
                            continue
                        }
                        list.add(list2)
                    }
                    if (list.isNotEmpty()) layer.tracks[prop] = list.sortedBy { it.t }.toMutableList()
                }
            }
            return layer
        }
    }
}

/** Samples a numeric track; values hold before the first and after the last keyframe. */
fun sampleNumber(track: List<Keyframe>, time: Double): Float? {
    if (track.isEmpty()) return null
    if (track.size == 1) return track[0].v.toFloat()
    if (time <= track.first().t) return track.first().v.toFloat()
    if (time >= track.last().t) return track.last().v.toFloat()
    var index = 0
    while (index < track.size - 1 && track[index + 1].t <= time) index++
    val a = track[index]
    val b = track[index + 1]
    val span = b.t - a.t
    if (span <= 0.0) return b.v.toFloat()
    val p = Easing.apply(a.easing, (time - a.t) / span)
    return (a.v + (b.v - a.v) * p).toFloat()
}

fun sampleColor(track: List<Keyframe>, time: Double): String? {
    if (track.isEmpty()) return null
    if (track.size == 1) return track[0].color
    if (time <= track.first().t) return track.first().color
    if (time >= track.last().t) return track.last().color
    var index = 0
    while (index < track.size - 1 && track[index + 1].t <= time) index++
    val a = track[index]
    val b = track[index + 1]
    val span = b.t - a.t
    val ca = a.color ?: return b.color
    val cb = b.color ?: return ca
    if (span <= 0.0) return cb
    val p = Easing.apply(a.easing, (time - a.t) / span)
    return Colors.mix(ca, cb, p)
}

/* ------------------------------------------------------------------- assets */

/**
 * One file of the project media folder. [file] is a file name inside the
 * project's media directory, so a project folder is self-contained.
 */
class Asset {
    var id: String = "A" + System.currentTimeMillis().toString(36) + Random.nextInt(100, 999)
    var name: String = "asset"
    var kind: String = "audio"
    var file: String = ""
    var duration: Double = 0.0
    var width: Int = 0
    var height: Int = 0

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("kind", kind)
        .put("file", file)
        .put("duration", duration)
        .put("width", width)
        .put("height", height)

    companion object {
        fun fromJson(obj: JSONObject): Asset = Asset().apply {
            id = obj.optString("id").ifBlank { id }
            name = obj.optString("name", "asset")
            kind = obj.optString("kind", "audio")
            file = obj.optString("file", "")
            duration = obj.optDouble("duration", 0.0)
            width = obj.optInt("width", 0)
            height = obj.optInt("height", 0)
        }
    }
}

/* ------------------------------------------------------------------- scene */

class Scene {
    var id: String = "S" + System.currentTimeMillis().toString(36)
    var name: String = "Untitled scene"
    var width: Int = 1920
    var height: Int = 1080
    var duration: Double = 10.0
    var fps: Int = 60
    var background: String = "#080A12"
    var backgroundGradient: Gradient? = null
    var layers: MutableList<Layer> = mutableListOf()
    var assets: MutableList<Asset> = mutableListOf()

    fun findAsset(id: String?): Asset? = assets.firstOrNull { it.id == id }

    fun assetFor(layer: Layer): Asset? = findAsset(layer.assetId)

    fun addAsset(asset: Asset): Asset {
        assets.add(asset)
        return asset
    }

    /** Length of an audio layer on the timeline, clamped to the scene. */
    fun audioRange(layer: Layer): Pair<Double, Double> {
        val asset = assetFor(layer)
        val length = asset?.duration?.takeIf { it > 0.05 } ?: (duration - layer.inTime)
        val start = layer.inTime
        val end = layer.outTime ?: (start + length)
        return start to end.coerceAtMost(duration)
    }

    fun findLayer(id: String?): Layer? = layers.firstOrNull { it.id == id }

    fun add(layer: Layer): Layer {
        layers.add(layer)
        return layer
    }

    /** Parents followed by their children, which is also the paint order. */
    fun orderedLayers(): List<Pair<Layer, Int>> {
        val out = mutableListOf<Pair<Layer, Int>>()
        val used = mutableSetOf<String>()
        fun walk(layer: Layer, depth: Int) {
            if (!used.add(layer.id)) return
            out.add(layer to depth)
            layers.filter { it.parentId == layer.id }.forEach { walk(it, depth + 1) }
        }
        layers.filter { it.parentId == null || findLayer(it.parentId) == null }.forEach { walk(it, 0) }
        layers.forEach { if (!used.contains(it.id)) walk(it, 0) }
        return out
    }

    fun keyframeTimes(): List<Double> {
        val set = sortedSetOf<Double>()
        layers.forEach { layer -> layer.tracks.values.forEach { list -> list.forEach { set.add(it.t) } } }
        return set.toList()
    }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("name", name)
        .put("width", width)
        .put("height", height)
        .put("duration", duration)
        .put("fps", fps)
        .put("background", background)
        .put("backgroundGradient", backgroundGradient?.toJson() ?: JSONObject.NULL)
        .put("assets", JSONArray().also { arr -> assets.forEach { arr.put(it.toJson()) } })
        .put("layers", JSONArray().also { arr -> layers.forEach { arr.put(it.toJson()) } })

    fun toProjectJson(): JSONObject = JSONObject()
        .put("format", "motionstudio-project")
        .put("version", 1)
        .put("scene", toJson())

    fun toProjectString(): String = toProjectJson().toString(2)

    companion object {
        fun create(name: String = "Untitled scene", width: Int = 1920, height: Int = 1080, duration: Double = 10.0, fps: Int = 60): Scene {
            val scene = Scene()
            scene.name = name
            scene.width = width
            scene.height = height
            scene.duration = duration
            scene.fps = fps
            return scene
        }

        fun fromJson(obj: JSONObject): Scene {
            val scene = Scene()
            scene.id = obj.optString("id").ifBlank { scene.id }
            scene.name = obj.optString("name", "Untitled scene")
            scene.width = obj.optInt("width", 1920).coerceAtLeast(16)
            scene.height = obj.optInt("height", 1080).coerceAtLeast(16)
            scene.duration = obj.optDouble("duration", 10.0).coerceIn(0.5, 600.0)
            scene.fps = obj.optInt("fps", 60).coerceIn(1, 120)
            scene.background = obj.optString("background", "#080A12")
            scene.backgroundGradient = Gradient.fromJson(obj.optJSONObject("backgroundGradient"))
            val assets = obj.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val item = assets.optJSONObject(i) ?: continue
                    scene.assets.add(Asset.fromJson(item))
                }
            }
            val arr = obj.optJSONArray("layers") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val layer = arr.optJSONObject(i) ?: continue
                scene.layers.add(Layer.fromJson(layer))
            }
            return scene
        }

        /** Accepts a full project file, a bare scene, or the {"scene": …} wrapper. */
        fun fromProjectText(text: String): Scene {
            val trimmed = text.trim()
            val root = if (trimmed.startsWith("{")) JSONObject(trimmed) else JSONObject("{\"scene\":$trimmed}")
            val sceneObj = root.optJSONObject("scene") ?: root
            return fromJson(sceneObj)
        }
    }
}

fun JSONObject.optStringOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }

fun clamp(value: Float, low: Float, high: Float): Float = max(low, min(high, value))

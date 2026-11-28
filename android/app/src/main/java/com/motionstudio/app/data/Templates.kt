package com.motionstudio.app.data

import com.motionstudio.app.model.Gradient
import com.motionstudio.app.model.Layer
import com.motionstudio.app.model.Scene
import com.motionstudio.app.model.Stop

/** Ready-made scenes shown on the home screen. Everything stays editable. */
object Templates {

    data class Template(val id: String, val title: String, val subtitle: String, val build: () -> Scene)

    fun all(): List<Template> = listOf(
        Template("neon", "Neon Intro", "Титры с частицами и свечением", ::neonIntro),
        Template("kinetic", "Kinetic Type", "Квадрат 1:1 для соцсетей", ::kineticType),
        Template("product", "Product Card", "Промо-карточка с градиентом", ::productCard),
        Template("vertical", "Vertical Story", "Сторис 9:16 с фигурами", ::verticalStory),
        Template("lower", "Lower Third", "Плашка с именем и ролью", ::lowerThird),
    )

    private fun background(scene: Scene, colors: List<String>) {
        scene.backgroundGradient = Gradient(
            type = "linear",
            angle = 120.0,
            stops = colors.mapIndexed { index, color ->
                Stop(color, index.toDouble() / (colors.size - 1).coerceAtLeast(1))
            }.toMutableList(),
        )
    }

    private fun textLayer(
        name: String,
        content: String,
        x: Float,
        y: Float,
        size: Float,
        color: String,
        weight: Int = 800,
        tracking: Float = 0f,
        glow: String? = null,
        glowSize: Float = 0f,
    ): Layer = Layer.create("text").apply {
        this.name = name
        text = content
        this.x = x
        this.y = y
        fontSize = size
        fill = color
        fontWeight = weight
        letterSpacing = tracking
        glowColor = glow
        this.glowSize = glowSize
        w = size * content.length.coerceAtLeast(1) * 0.62f
        h = size * 1.6f
    }

    private fun neonIntro(): Scene {
        val scene = Scene.create("Neon Intro", 1920, 1080, 8.0, 60)
        scene.background = "#05070F"
        background(scene, listOf("#05070F", "#0B1430", "#05070F"))

        scene.add(Layer.create("particles").apply {
            name = "Dust"
            x = 960f; y = 540f; w = 1920f; h = 1080f
            count = 160
            seed = 21
            size = 3.2f
            particleSpeed = 26f
            fill = "#8AB4FF"
            glowColor = "#4E7CFF"
            glowSize = 14f
            opacity = 0.7f
        })

        val halo = scene.add(Layer.create("circle").apply {
            name = "Halo"
            x = 960f; y = 540f; w = 1100f; h = 1100f
            fill = "rgba(56,88,255,0.10)"
            glowColor = "#3D5BFF"
            glowSize = 140f
            opacity = 0f
        })
        halo.setKeyframe("opacity", 0.2, 0.0, "easeOutCubic")
        halo.setKeyframe("opacity", 1.4, 1.0, "easeOutCubic")
        halo.setKeyframe("scaleX", 0.2, 0.4, "easeOutCubic")
        halo.setKeyframe("scaleX", 1.6, 1.0, "easeOutCubic")
        halo.setKeyframe("scaleY", 0.2, 0.4, "easeOutCubic")
        halo.setKeyframe("scaleY", 1.6, 1.0, "easeOutCubic")

        val title = scene.add(textLayer("Title", "MOTION", 960f, 470f, 168f, "#FFFFFF", 800, 14f, "#5B8CFF", 48f))
        title.opacity = 0f
        title.setKeyframe("opacity", 0.5, 0.0, "easeOutExpo")
        title.setKeyframe("opacity", 1.5, 1.0, "easeOutExpo")
        title.setKeyframe("scaleX", 0.5, 0.82, "easeOutExpo")
        title.setKeyframe("scaleX", 2.1, 1.0, "easeOutExpo")
        title.setKeyframe("scaleY", 0.5, 0.82, "easeOutExpo")
        title.setKeyframe("scaleY", 2.1, 1.0, "easeOutExpo")
        title.setKeyframe("letterSpacing", 0.5, 52.0, "easeOutExpo")
        title.setKeyframe("letterSpacing", 2.1, 14.0, "easeOutExpo")

        val studio = scene.add(textLayer("Subtitle", "STUDIO", 960f, 620f, 76f, "#9FB4FF", 500, 40f))
        studio.opacity = 0f
        studio.setKeyframe("opacity", 1.5, 0.0)
        studio.setKeyframe("opacity", 2.3, 1.0)
        studio.setKeyframe("y", 1.5, 660.0, "easeOutCubic")
        studio.setKeyframe("y", 2.3, 620.0, "easeOutCubic")

        val divider = scene.add(Layer.create("line").apply {
            name = "Divider"
            x = 960f; y = 712f; stroke = "#7C8BFF"; strokeWidth = 2f
            glowColor = "#7C8BFF"; glowSize = 18f
            w = 0f
        })
        divider.setKeyframe("w", 2.4, 0.0, "easeInOutCubic")
        divider.setKeyframe("w", 3.4, 520.0, "easeInOutCubic")

        listOf("60 FPS", "4K READY", "AI IMPORT").forEachIndexed { index, label ->
            val x = 720f + index * 260f
            val chipBg = scene.add(Layer.create("rect").apply {
                name = "Chip $label"
                this.x = x; y = 790f; w = 232f; h = 54f
                radius = 27f
                fill = "rgba(20,28,54,0.9)"
                stroke = "rgba(124,139,255,0.55)"
                strokeWidth = 1.5f
                opacity = 0f
            })
            val chipText = scene.add(textLayer("Chip text $label", label, x, 790f, 20f, "#C9D4FF", 600, 3f))
            chipText.opacity = 0f
            val start = 3.0 + index * 0.18
            chipBg.setKeyframe("opacity", start, 0.0, "easeOutBack")
            chipBg.setKeyframe("opacity", start + 0.6, 1.0, "easeOutBack")
            chipText.setKeyframe("opacity", start + 0.12, 0.0)
            chipText.setKeyframe("opacity", start + 0.55, 1.0)
        }

        val fade = scene.add(Layer.create("rect").apply {
            name = "Fade out"
            x = 960f; y = 540f; w = 1920f; h = 1080f
            fill = "#000000"
            opacity = 0f
        })
        fade.setKeyframe("opacity", 6.8, 0.0, "easeInCubic")
        fade.setKeyframe("opacity", 7.9, 1.0, "easeInCubic")
        return scene
    }

    private fun kineticType(): Scene {
        val scene = Scene.create("Kinetic Type", 1080, 1080, 5.0, 60)
        scene.background = "#0B0D12"
        background(scene, listOf("#101322", "#0B0D12"))

        val words = listOf("MAKE" to "#FFFFFF", "IT" to "#6E8BFF", "MOVE" to "#A86BFF")
        words.forEachIndexed { index, (word, color) ->
            val layer = scene.add(textLayer("Word $word", word, 540f, 500f, 190f, color, 800, 4f, color, 30f))
            layer.opacity = 0f
            val start = index * 0.9
            layer.setKeyframe("opacity", start, 0.0, "easeOutExpo")
            layer.setKeyframe("opacity", start + 0.35, 1.0, "easeOutExpo")
            layer.setKeyframe("opacity", start + 0.85, 1.0, "easeInExpo")
            layer.setKeyframe("opacity", start + 1.15, 0.0, "easeInExpo")
            layer.setKeyframe("y", start, 620.0, "easeOutExpo")
            layer.setKeyframe("y", start + 0.5, 500.0, "easeOutExpo")
            layer.setKeyframe("y", start + 1.15, 380.0, "easeInExpo")
            layer.setKeyframe("scaleX", start, 0.9, "easeOutExpo")
            layer.setKeyframe("scaleX", start + 0.5, 1.0, "easeOutExpo")
            layer.setKeyframe("scaleY", start, 0.9, "easeOutExpo")
            layer.setKeyframe("scaleY", start + 0.5, 1.0, "easeOutExpo")
        }

        scene.add(Layer.create("rect").apply {
            name = "Frame"
            x = 540f; y = 540f; w = 900f; h = 900f
            radius = 40f
            fill = null
            stroke = "rgba(110,139,255,0.35)"
            strokeWidth = 2f
        })
        return scene
    }

    private fun productCard(): Scene {
        val scene = Scene.create("Product Card", 1920, 1080, 7.0, 60)
        scene.background = "#070A12"
        background(scene, listOf("#0C1226", "#070A12", "#0A0F1E"))

        scene.add(Layer.create("circle").apply {
            name = "Glow"
            x = 1450f; y = 380f; w = 760f; h = 760f
            fill = "rgba(108,92,255,0.16)"
            glowColor = "#7C6BFF"
            glowSize = 160f
        })

        val card = scene.add(Layer.create("rect").apply {
            name = "Card"
            x = 780f; y = 540f; w = 900f; h = 560f
            radius = 44f
            fill = "rgba(19,24,38,0.96)"
            stroke = "rgba(110,139,255,0.3)"
            strokeWidth = 1.5f
            glowColor = "#243056"
            glowSize = 60f
        })
        card.setKeyframe("scaleX", 0.0, 0.92, "easeOutBack")
        card.setKeyframe("scaleX", 0.8, 1.0, "easeOutBack")
        card.setKeyframe("scaleY", 0.0, 0.92, "easeOutBack")
        card.setKeyframe("scaleY", 0.8, 1.0, "easeOutBack")

        val title = scene.add(textLayer("Title", "MOTION\nSTUDIO", 780f, 380f, 96f, "#FFFFFF", 800, 2f, "#5B8CFF", 26f))
        title.lineHeight = 1.05f
        title.opacity = 0f
        title.setKeyframe("opacity", 0.4, 0.0, "easeOutCubic")
        title.setKeyframe("opacity", 1.2, 1.0, "easeOutCubic")

        val subtitle = scene.add(textLayer("Subtitle", "AI-first motion design", 780f, 530f, 40f, "#9AA6C8", 400))
        subtitle.opacity = 0f
        subtitle.setKeyframe("opacity", 1.0, 0.0)
        subtitle.setKeyframe("opacity", 1.8, 1.0)

        val button = scene.add(Layer.create("rect").apply {
            name = "Button"
            x = 780f; y = 700f; w = 320f; h = 76f
            radius = 38f
            gradient = Gradient("linear", 90.0, mutableListOf(Stop("#6E8BFF", 0.0), Stop("#A86BFF", 1.0)))
            opacity = 0f
        })
        button.setKeyframe("opacity", 1.8, 0.0, "easeOutCubic")
        button.setKeyframe("opacity", 2.4, 1.0, "easeOutCubic")

        val buttonText = scene.add(textLayer("Button text", "TRY IT", 780f, 700f, 26f, "#FFFFFF", 700, 6f))
        buttonText.opacity = 0f
        buttonText.setKeyframe("opacity", 2.0, 0.0)
        buttonText.setKeyframe("opacity", 2.5, 1.0)
        return scene
    }

    private fun verticalStory(): Scene {
        val scene = Scene.create("Vertical Story", 1080, 1920, 9.0, 60)
        scene.background = "#0A0714"
        background(scene, listOf("#1A1040", "#0A0714", "#08060F"))

        val colors = listOf("#6E8BFF", "#A86BFF", "#4ED8FF")
        colors.forEachIndexed { index, color ->
            val circle = scene.add(Layer.create("circle").apply {
                name = "Orb ${index + 1}"
                x = 540f; y = 760f
                w = 420f; h = 420f
                fill = "rgba(${if (color == "#6E8BFF") "110,139,255" else if (color == "#A86BFF") "168,107,255" else "78,216,255"},0.16)"
                glowColor = color
                glowSize = 90f
                opacity = 0f
            })
            val start = index * 0.7
            circle.setKeyframe("opacity", start, 0.0, "easeOutCubic")
            circle.setKeyframe("opacity", start + 0.8, 0.9, "easeOutCubic")
            circle.setKeyframe("x", 0.0, 540.0, "easeInOutSine")
            circle.setKeyframe("x", 9.0, 540.0 + (index - 1) * 160.0, "easeInOutSine")
            circle.setKeyframe("y", 0.0, 700.0 + index * 120.0, "easeInOutSine")
            circle.setKeyframe("y", 9.0, 640.0 + index * 80.0, "easeInOutSine")
        }

        val title = scene.add(textLayer("Title", "START\nCREATING", 540f, 960f, 132f, "#FFFFFF", 800, 2f, "#8E7BFF", 40f))
        title.lineHeight = 1.05f
        title.opacity = 0f
        title.setKeyframe("opacity", 1.2, 0.0, "easeOutCubic")
        title.setKeyframe("opacity", 2.2, 1.0, "easeOutCubic")
        title.setKeyframe("y", 1.2, 1020.0, "easeOutCubic")
        title.setKeyframe("y", 2.4, 960.0, "easeOutCubic")

        val sub = scene.add(textLayer("Subtitle", "SWIPE UP", 540f, 1200f, 34f, "#B9C3E0", 500, 12f))
        sub.opacity = 0f
        sub.setKeyframe("opacity", 2.6, 0.0)
        sub.setKeyframe("opacity", 3.4, 1.0)
        return scene
    }

    private fun lowerThird(): Scene {
        val scene = Scene.create("Lower Third", 1920, 1080, 6.0, 60)
        scene.background = "#060810"
        background(scene, listOf("#0B1020", "#060810"))

        val bar = scene.add(Layer.create("rect").apply {
            name = "Bar"
            x = 0f; y = 860f; w = 760f; h = 120f
            radius = 0f
            fill = "rgba(12,18,34,0.94)"
            stroke = "rgba(110,139,255,0.45)"
            strokeWidth = 1.5f
        })
        bar.setKeyframe("x", 0.3, -420.0, "easeOutExpo")
        bar.setKeyframe("x", 1.1, 380.0, "easeOutExpo")

        val accent = scene.add(Layer.create("rect").apply {
            name = "Accent"
            x = 40f; y = 860f; w = 8f; h = 120f
            radius = 4f
            fill = "#6E8BFF"
            glowColor = "#6E8BFF"
            glowSize = 24f
        })
        accent.setKeyframe("x", 0.3, -380.0, "easeOutExpo")
        accent.setKeyframe("x", 1.1, 24.0, "easeOutExpo")

        val name = scene.add(textLayer("Name", "Алексей Иванов", 90f, 838f, 46f, "#FFFFFF", 700, 0.5f))
        name.align = "left"
        name.opacity = 0f
        name.setKeyframe("opacity", 1.0, 0.0, "easeOutCubic")
        name.setKeyframe("opacity", 1.6, 1.0, "easeOutCubic")

        val role = scene.add(textLayer("Role", "Motion designer · MotionStudio", 90f, 890f, 26f, "#93A0C2", 400))
        role.align = "left"
        role.opacity = 0f
        role.setKeyframe("opacity", 1.3, 0.0)
        role.setKeyframe("opacity", 1.9, 1.0)
        return scene
    }
}

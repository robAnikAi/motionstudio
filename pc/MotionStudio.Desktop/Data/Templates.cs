using MotionStudio.Model;

namespace MotionStudio.Data;

/// <summary>Editable demo scenes, identical in structure to the Android templates.</summary>
public static class Templates
{
    public sealed record Template(string Id, string Title, string Subtitle, Func<Scene> Build);

    public static List<Template> All() => new()
    {
        new Template("neon", "Neon Intro", "Титры с частицами и свечением", NeonIntro),
        new Template("kinetic", "Kinetic Type", "Квадрат 1:1 для соцсетей", KineticType),
        new Template("product", "Product Card", "Промо-карточка с градиентом", ProductCard),
        new Template("vertical", "Vertical Story", "Сторис 9:16 с фигурами", VerticalStory),
        new Template("lower", "Lower Third", "Плашка с именем и ролью", LowerThird),
    };

    private static void Background(Scene scene, params string[] colors)
    {
        var gradient = new Gradient { Type = "linear", Angle = 120 };
        for (var i = 0; i < colors.Length; i++)
        {
            gradient.Stops.Add(new GradientStop { C = colors[i], O = i / (double)Math.Max(1, colors.Length - 1) });
        }
        scene.BackgroundGradient = gradient;
    }

    private static Layer TextLayer(string name, string content, double x, double y, double size, string color,
        int weight = 800, double tracking = 0, string? glow = null, double glowSize = 0)
    {
        var layer = Layer.Create("text");
        layer.Name = name;
        layer.Text = content;
        layer.X = x;
        layer.Y = y;
        layer.FontSize = size;
        layer.Fill = color;
        layer.FontWeight = weight;
        layer.LetterSpacing = tracking;
        layer.GlowColor = glow;
        layer.GlowSize = glowSize;
        layer.W = size * Math.Max(1, content.Length) * 0.62;
        layer.H = size * 1.6;
        return layer;
    }

    private static Scene NeonIntro()
    {
        var scene = Scene.Create("Neon Intro", 1920, 1080, 8, 60);
        scene.Background = "#05070F";
        Background(scene, "#05070F", "#0B1430", "#05070F");

        var dust = Layer.Create("particles");
        dust.Name = "Dust";
        dust.X = 960; dust.Y = 540; dust.W = 1920; dust.H = 1080;
        dust.Count = 160; dust.Seed = 21; dust.Size = 3.2; dust.ParticleSpeed = 26;
        dust.Fill = "#8AB4FF"; dust.GlowColor = "#4E7CFF"; dust.GlowSize = 14; dust.Opacity = 0.7;
        scene.Add(dust);

        var halo = Layer.Create("circle");
        halo.Name = "Halo";
        halo.X = 960; halo.Y = 540; halo.W = 1100; halo.H = 1100;
        halo.Fill = "rgba(56,88,255,0.10)"; halo.GlowColor = "#3D5BFF"; halo.GlowSize = 140; halo.Opacity = 0;
        halo.SetKeyframe("opacity", 0.2, 0);
        halo.SetKeyframe("opacity", 1.4, 1, "easeOutCubic");
        halo.SetKeyframe("scaleX", 0.2, 0.4, "easeOutCubic");
        halo.SetKeyframe("scaleX", 1.6, 1, "easeOutCubic");
        halo.SetKeyframe("scaleY", 0.2, 0.4, "easeOutCubic");
        halo.SetKeyframe("scaleY", 1.6, 1, "easeOutCubic");
        scene.Add(halo);

        var title = TextLayer("Title", "MOTION", 960, 470, 168, "#FFFFFF", 800, 14, "#5B8CFF", 48);
        title.Opacity = 0;
        title.SetKeyframe("opacity", 0.5, 0, "easeOutExpo");
        title.SetKeyframe("opacity", 1.5, 1, "easeOutExpo");
        title.SetKeyframe("scaleX", 0.5, 0.82, "easeOutExpo");
        title.SetKeyframe("scaleX", 2.1, 1, "easeOutExpo");
        title.SetKeyframe("scaleY", 0.5, 0.82, "easeOutExpo");
        title.SetKeyframe("scaleY", 2.1, 1, "easeOutExpo");
        title.SetKeyframe("letterSpacing", 0.5, 52, "easeOutExpo");
        title.SetKeyframe("letterSpacing", 2.1, 14, "easeOutExpo");
        scene.Add(title);

        var studio = TextLayer("Subtitle", "STUDIO", 960, 620, 76, "#9FB4FF", 500, 40);
        studio.Opacity = 0;
        studio.SetKeyframe("opacity", 1.5, 0);
        studio.SetKeyframe("opacity", 2.3, 1);
        studio.SetKeyframe("y", 1.5, 660, "easeOutCubic");
        studio.SetKeyframe("y", 2.3, 620, "easeOutCubic");
        scene.Add(studio);

        var divider = Layer.Create("line");
        divider.Name = "Divider";
        divider.X = 960; divider.Y = 712; divider.Stroke = "#7C8BFF"; divider.StrokeWidth = 2;
        divider.GlowColor = "#7C8BFF"; divider.GlowSize = 18; divider.W = 0;
        divider.SetKeyframe("w", 2.4, 0, "easeInOutCubic");
        divider.SetKeyframe("w", 3.4, 520, "easeInOutCubic");
        scene.Add(divider);

        var labels = new[] { "60 FPS", "4K READY", "AI IMPORT" };
        for (var i = 0; i < labels.Length; i++)
        {
            var x = 720 + i * 260;
            var chip = Layer.Create("rect");
            chip.Name = "Chip " + labels[i];
            chip.X = x; chip.Y = 790; chip.W = 232; chip.H = 54;
            chip.Radius = 27;
            chip.Fill = "rgba(20,28,54,0.9)";
            chip.Stroke = "rgba(124,139,255,0.55)";
            chip.StrokeWidth = 1.5;
            chip.Opacity = 0;
            var start = 3.0 + i * 0.18;
            chip.SetKeyframe("opacity", start, 0, "easeOutBack");
            chip.SetKeyframe("opacity", start + 0.6, 1, "easeOutBack");
            scene.Add(chip);

            var label = TextLayer("Chip text " + labels[i], labels[i], x, 790, 20, "#C9D4FF", 600, 3);
            label.Opacity = 0;
            label.SetKeyframe("opacity", start + 0.12, 0);
            label.SetKeyframe("opacity", start + 0.55, 1);
            scene.Add(label);
        }

        var fade = Layer.Create("rect");
        fade.Name = "Fade out";
        fade.X = 960; fade.Y = 540; fade.W = 1920; fade.H = 1080; fade.Fill = "#000000"; fade.Opacity = 0;
        fade.SetKeyframe("opacity", 6.8, 0, "easeInCubic");
        fade.SetKeyframe("opacity", 7.9, 1, "easeInCubic");
        scene.Add(fade);
        return scene;
    }

    private static Scene KineticType()
    {
        var scene = Scene.Create("Kinetic Type", 1080, 1080, 5, 60);
        scene.Background = "#0B0D12";
        Background(scene, "#101322", "#0B0D12");

        var words = new[] { ("MAKE", "#FFFFFF"), ("IT", "#6E8BFF"), ("MOVE", "#A86BFF") };
        for (var i = 0; i < words.Length; i++)
        {
            var (word, color) = words[i];
            var layer = TextLayer("Word " + word, word, 540, 500, 190, color, 800, 4, color, 30);
            layer.Opacity = 0;
            var start = i * 0.9;
            layer.SetKeyframe("opacity", start, 0, "easeOutExpo");
            layer.SetKeyframe("opacity", start + 0.35, 1, "easeOutExpo");
            layer.SetKeyframe("opacity", start + 0.85, 1, "easeInExpo");
            layer.SetKeyframe("opacity", start + 1.15, 0, "easeInExpo");
            layer.SetKeyframe("y", start, 620, "easeOutExpo");
            layer.SetKeyframe("y", start + 0.5, 500, "easeOutExpo");
            layer.SetKeyframe("y", start + 1.15, 380, "easeInExpo");
            layer.SetKeyframe("scaleX", start, 0.9, "easeOutExpo");
            layer.SetKeyframe("scaleX", start + 0.5, 1, "easeOutExpo");
            layer.SetKeyframe("scaleY", start, 0.9, "easeOutExpo");
            layer.SetKeyframe("scaleY", start + 0.5, 1, "easeOutExpo");
            scene.Add(layer);
        }

        var frame = Layer.Create("rect");
        frame.Name = "Frame";
        frame.X = 540; frame.Y = 540; frame.W = 900; frame.H = 900; frame.Radius = 40;
        frame.Fill = null; frame.Stroke = "rgba(110,139,255,0.35)"; frame.StrokeWidth = 2;
        scene.Add(frame);
        return scene;
    }

    private static Scene ProductCard()
    {
        var scene = Scene.Create("Product Card", 1920, 1080, 7, 60);
        scene.Background = "#070A12";
        Background(scene, "#0C1226", "#070A12", "#0A0F1E");

        var glow = Layer.Create("circle");
        glow.Name = "Glow";
        glow.X = 1450; glow.Y = 380; glow.W = 760; glow.H = 760;
        glow.Fill = "rgba(108,92,255,0.16)"; glow.GlowColor = "#7C6BFF"; glow.GlowSize = 160;
        scene.Add(glow);

        var card = Layer.Create("rect");
        card.Name = "Card";
        card.X = 780; card.Y = 540; card.W = 900; card.H = 560; card.Radius = 44;
        card.Fill = "rgba(19,24,38,0.96)"; card.Stroke = "rgba(110,139,255,0.3)"; card.StrokeWidth = 1.5;
        card.GlowColor = "#243056"; card.GlowSize = 60;
        card.SetKeyframe("scaleX", 0, 0.92, "easeOutBack");
        card.SetKeyframe("scaleX", 0.8, 1, "easeOutBack");
        card.SetKeyframe("scaleY", 0, 0.92, "easeOutBack");
        card.SetKeyframe("scaleY", 0.8, 1, "easeOutBack");
        scene.Add(card);

        var title = TextLayer("Title", "MOTION\nSTUDIO", 780, 380, 96, "#FFFFFF", 800, 2, "#5B8CFF", 26);
        title.LineHeight = 1.05;
        title.Opacity = 0;
        title.SetKeyframe("opacity", 0.4, 0, "easeOutCubic");
        title.SetKeyframe("opacity", 1.2, 1, "easeOutCubic");
        scene.Add(title);

        var subtitle = TextLayer("Subtitle", "AI-first motion design", 780, 530, 40, "#9AA6C8", 400);
        subtitle.Opacity = 0;
        subtitle.SetKeyframe("opacity", 1.0, 0);
        subtitle.SetKeyframe("opacity", 1.8, 1);
        scene.Add(subtitle);

        var button = Layer.Create("rect");
        button.Name = "Button";
        button.X = 780; button.Y = 700; button.W = 320; button.H = 76; button.Radius = 38;
        button.GradientFill = new Gradient
        {
            Type = "linear", Angle = 90,
            Stops = { new GradientStop { C = "#6E8BFF", O = 0 }, new GradientStop { C = "#A86BFF", O = 1 } },
        };
        button.Opacity = 0;
        button.SetKeyframe("opacity", 1.8, 0, "easeOutCubic");
        button.SetKeyframe("opacity", 2.4, 1, "easeOutCubic");
        scene.Add(button);

        var buttonText = TextLayer("Button text", "TRY IT", 780, 700, 26, "#FFFFFF", 700, 6);
        buttonText.Opacity = 0;
        buttonText.SetKeyframe("opacity", 2.0, 0);
        buttonText.SetKeyframe("opacity", 2.5, 1);
        scene.Add(buttonText);
        return scene;
    }

    private static Scene VerticalStory()
    {
        var scene = Scene.Create("Vertical Story", 1080, 1920, 9, 60);
        scene.Background = "#0A0714";
        Background(scene, "#1A1040", "#0A0714", "#08060F");

        var colors = new[] { ("#6E8BFF", "110,139,255"), ("#A86BFF", "168,107,255"), ("#4ED8FF", "78,216,255") };
        for (var i = 0; i < colors.Length; i++)
        {
            var (hex, rgb) = colors[i];
            var orb = Layer.Create("circle");
            orb.Name = $"Orb {i + 1}";
            orb.X = 540; orb.Y = 760; orb.W = 420; orb.H = 420;
            orb.Fill = $"rgba({rgb},0.16)";
            orb.GlowColor = hex; orb.GlowSize = 90; orb.Opacity = 0;
            var start = i * 0.7;
            orb.SetKeyframe("opacity", start, 0, "easeOutCubic");
            orb.SetKeyframe("opacity", start + 0.8, 0.9, "easeOutCubic");
            orb.SetKeyframe("x", 0, 540, "easeInOutSine");
            orb.SetKeyframe("x", 9, 540 + (i - 1) * 160, "easeInOutSine");
            orb.SetKeyframe("y", 0, 700 + i * 120, "easeInOutSine");
            orb.SetKeyframe("y", 9, 640 + i * 80, "easeInOutSine");
            scene.Add(orb);
        }

        var title = TextLayer("Title", "START\nCREATING", 540, 960, 132, "#FFFFFF", 800, 2, "#8E7BFF", 40);
        title.LineHeight = 1.05;
        title.Opacity = 0;
        title.SetKeyframe("opacity", 1.2, 0, "easeOutCubic");
        title.SetKeyframe("opacity", 2.2, 1, "easeOutCubic");
        title.SetKeyframe("y", 1.2, 1020, "easeOutCubic");
        title.SetKeyframe("y", 2.4, 960, "easeOutCubic");
        scene.Add(title);

        var sub = TextLayer("Subtitle", "SWIPE UP", 540, 1200, 34, "#B9C3E0", 500, 12);
        sub.Opacity = 0;
        sub.SetKeyframe("opacity", 2.6, 0);
        sub.SetKeyframe("opacity", 3.4, 1);
        scene.Add(sub);
        return scene;
    }

    private static Scene LowerThird()
    {
        var scene = Scene.Create("Lower Third", 1920, 1080, 6, 60);
        scene.Background = "#060810";
        Background(scene, "#0B1020", "#060810");

        var bar = Layer.Create("rect");
        bar.Name = "Bar";
        bar.X = 0; bar.Y = 860; bar.W = 760; bar.H = 120;
        bar.Fill = "rgba(12,18,34,0.94)"; bar.Stroke = "rgba(110,139,255,0.45)"; bar.StrokeWidth = 1.5;
        bar.SetKeyframe("x", 0.3, -420, "easeOutExpo");
        bar.SetKeyframe("x", 1.1, 380, "easeOutExpo");
        scene.Add(bar);

        var accent = Layer.Create("rect");
        accent.Name = "Accent";
        accent.X = 40; accent.Y = 860; accent.W = 8; accent.H = 120; accent.Radius = 4;
        accent.Fill = "#6E8BFF"; accent.GlowColor = "#6E8BFF"; accent.GlowSize = 24;
        accent.SetKeyframe("x", 0.3, -380, "easeOutExpo");
        accent.SetKeyframe("x", 1.1, 24, "easeOutExpo");
        scene.Add(accent);

        var name = TextLayer("Name", "Алексей Иванов", 90, 838, 46, "#FFFFFF", 700, 0.5);
        name.Align = "left";
        name.Opacity = 0;
        name.SetKeyframe("opacity", 1.0, 0, "easeOutCubic");
        name.SetKeyframe("opacity", 1.6, 1, "easeOutCubic");
        scene.Add(name);

        var role = TextLayer("Role", "Motion designer · MotionStudio", 90, 890, 26, "#93A0C2", 400);
        role.Align = "left";
        role.Opacity = 0;
        role.SetKeyframe("opacity", 1.3, 0);
        role.SetKeyframe("opacity", 1.9, 1);
        scene.Add(role);
        return scene;
    }
}

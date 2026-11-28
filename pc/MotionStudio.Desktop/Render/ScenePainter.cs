using System.Globalization;
using Avalonia;
using Avalonia.Media;
using MotionStudio.Model;

namespace MotionStudio.Render;

/// <summary>
/// Paints a scene with Avalonia primitives. The same code draws the live preview,
/// the project thumbnails and every exported video frame.
/// </summary>
public static class ScenePainter
{
    private const string DefaultFamily = "avares://Avalonia.Fonts.Inter/Assets#Inter";

    public static void Draw(DrawingContext ctx, Scene scene, double time)
    {
        ctx.FillRectangle(BackgroundBrush(scene), new Rect(0, 0, scene.Width, scene.Height));
        foreach (var (layer, _) in scene.OrderedLayers())
        {
            if (layer.ParentId != null) continue;
            try
            {
                DrawLayer(ctx, scene, layer, time);
            }
            catch
            {
                // One malformed layer must never blank the whole frame.
            }
        }
    }

    /* ---------------------------------------------------------- background */

    private static IBrush BackgroundBrush(Scene scene)
    {
        var gradient = scene.BackgroundGradient;
        if (gradient is { Stops.Count: > 0 })
        {
            if (gradient.Type == "radial")
            {
                var radial = new RadialGradientBrush
                {
                    Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                    GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                    Radius = 0.9,
                };
                foreach (var stop in gradient.Stops)
                {
                    radial.GradientStops.Add(new Avalonia.Media.GradientStop(ColorUtil.Parse(stop.C), stop.O));
                }
                return radial;
            }
            var angle = gradient.Angle * Math.PI / 180;
            var dx = Math.Cos(angle) * 0.5;
            var dy = Math.Sin(angle) * 0.5;
            var linear = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0.5 - dx, 0.5 - dy, RelativeUnit.Relative),
                EndPoint = new RelativePoint(0.5 + dx, 0.5 + dy, RelativeUnit.Relative),
            };
            foreach (var stop in gradient.Stops)
            {
                linear.GradientStops.Add(new Avalonia.Media.GradientStop(ColorUtil.Parse(stop.C), stop.O));
            }
            return linear;
        }
        return new SolidColorBrush(ColorUtil.Parse(scene.Background, Colors.Black));
    }

    private static IBrush? FillBrush(Layer layer, double time)
    {
        var gradient = layer.GradientFill;
        if (gradient is { Stops.Count: > 0 })
        {
            if (gradient.Type == "radial")
            {
                var radial = new RadialGradientBrush
                {
                    Center = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                    GradientOrigin = new RelativePoint(0.5, 0.5, RelativeUnit.Relative),
                    Radius = 0.75,
                };
                foreach (var stop in gradient.Stops)
                {
                    radial.GradientStops.Add(new Avalonia.Media.GradientStop(ColorUtil.Parse(stop.C), stop.O));
                }
                return radial;
            }
            var angle = gradient.Angle * Math.PI / 180;
            var dx = Math.Cos(angle) * 0.5;
            var dy = Math.Sin(angle) * 0.5;
            var linear = new LinearGradientBrush
            {
                StartPoint = new RelativePoint(0.5 - dx, 0.5 - dy, RelativeUnit.Relative),
                EndPoint = new RelativePoint(0.5 + dx, 0.5 + dy, RelativeUnit.Relative),
            };
            foreach (var stop in gradient.Stops)
            {
                linear.GradientStops.Add(new Avalonia.Media.GradientStop(ColorUtil.Parse(stop.C), stop.O));
            }
            return linear;
        }
        var fill = layer.BaseColor("fill") != null ? layer.ColorAt("fill", time) : (Color?)null;
        if (fill is null) return null;
        if (layer.Tracks.ContainsKey("fill")) fill = layer.ColorAt("fill", time);
        return new SolidColorBrush(fill.Value);
    }

    /* --------------------------------------------------------------- layer */

    private static void DrawLayer(DrawingContext ctx, Scene scene, Layer layer, double time)
    {
        if (!layer.VisibleAt(time)) return;
        var opacity = Math.Clamp(layer.Num("opacity", time), 0, 1);
        if (opacity <= 0.002) return;
        // Sound and the camera have no pixels of their own.
        if (layer.Type is "audio" or "camera3d") return;
        if (Scene3D.Is3D(layer))
        {
            try
            {
                Scene3D.Draw(ctx, scene, layer, time);
            }
            catch
            {
                // one broken 3D layer must not blank the frame
            }
            return;
        }

        var x = layer.Num("x", time);
        var y = layer.Num("y", time);
        var rotation = layer.Num("rotation", time) * Math.PI / 180;
        var scaleX = layer.Num("scaleX", time);
        var scaleY = layer.Num("scaleY", time);
        if (Math.Abs(scaleX) < 0.0001) scaleX = 0.0001;
        if (Math.Abs(scaleY) < 0.0001) scaleY = 0.0001;

        var w = layer.Num("w", time);
        var h = layer.Num("h", time);
        var fill = FillBrush(layer, time);
        var strokeBrush = layer.BaseColor("stroke") != null
            ? new SolidColorBrush(layer.ColorAt("stroke", time))
            : null;
        var strokeWidth = layer.Num("strokeWidth", time);
        var pen = strokeBrush != null && strokeWidth > 0 ? new Pen(strokeBrush, strokeWidth) : null;

        using (ctx.PushOpacity(opacity))
        using (ctx.PushTransform(Matrix.CreateTranslation(x, y)))
        using (ctx.PushTransform(Matrix.CreateRotation(rotation)))
        using (ctx.PushTransform(Matrix.CreateScale(scaleX, scaleY)))
        {
            switch (layer.Type)
            {
                case "text":
                    DrawText(ctx, layer, time, w, h);
                    break;
                case "particles":
                    DrawParticles(ctx, layer, time, w, h);
                    break;
                case "group":
                    break;
                case "line":
                    DrawLine(ctx, layer, time, w, pen);
                    break;
                case "image":
                    DrawImage(ctx, scene, layer, w, h);
                    break;
                case "circle":
                case "ellipse":
                    DrawEllipse(ctx, layer, time, w, h, fill, pen);
                    break;
                case "triangle":
                    DrawTriangle(ctx, w, h, fill, pen);
                    break;
                default:
                    DrawRectangle(ctx, layer, time, w, h, fill, pen);
                    break;
            }

            foreach (var child in scene.Layers.Where(l => l.ParentId == layer.Id).ToList())
            {
                try
                {
                    DrawLayer(ctx, scene, child, time);
                }
                catch
                {
                    // ignore a single failing child
                }
            }
        }
    }

    private static void DrawRectangle(DrawingContext ctx, Layer layer, double time, double w, double h, IBrush? fill, IPen? pen)
    {
        if (fill is null && pen is null) return;
        var rect = new Rect(-w / 2, -h / 2, Math.Abs(w), Math.Abs(h));
        var radius = Math.Max(0, layer.Num("radius", time));
        if (glowBrush(layer, time) is { } glow)
        {
            ctx.DrawRectangle(glow, null, rect.Inflate(Math.Max(layer.Num("glowSize", time) / 4, 0)), radius, radius);
        }
        ctx.DrawRectangle(fill, pen, rect, radius, radius);
    }

    private static void DrawEllipse(DrawingContext ctx, Layer layer, double time, double w, double h, IBrush? fill, IPen? pen)
    {
        if (fill is null && pen is null) return;
        if (glowBrush(layer, time) is { } glow)
        {
            var grow = Math.Max(layer.Num("glowSize", time) / 4, 0);
            ctx.DrawEllipse(glow, null, new Point(0, 0), Math.Abs(w) / 2 + grow, Math.Abs(h) / 2 + grow);
        }
        ctx.DrawEllipse(fill, pen, new Point(0, 0), Math.Abs(w) / 2, Math.Abs(h) / 2);
    }

    private static void DrawTriangle(DrawingContext ctx, double w, double h, IBrush? fill, IPen? pen)
    {
        if (fill is null && pen is null) return;
        var geometry = new StreamGeometry();
        using (var stream = geometry.Open())
        {
            stream.BeginFigure(new Point(0, -h / 2), fill is not null);
            stream.LineTo(new Point(w / 2, h / 2));
            stream.LineTo(new Point(-w / 2, h / 2));
            stream.EndFigure(true);
        }
        ctx.DrawGeometry(fill, pen, geometry);
    }

    private static void DrawLine(DrawingContext ctx, Layer layer, double time, double w, IPen? pen)
    {
        var trim = Math.Clamp(layer.Num("trimEnd", time), 0, 1);
        if (trim <= 0 || pen is null) return;
        ctx.DrawLine(pen, new Point(-w / 2, 0), new Point(-w / 2 + w * trim, 0));
    }

    private static void DrawImage(DrawingContext ctx, Scene scene, Layer layer, double w, double h)
    {
        var boxWidth = Math.Max(1, Math.Abs(w));
        var boxHeight = Math.Max(1, Math.Abs(h));
        var bitmap = MediaStore.Image(scene, scene.AssetFor(layer));
        if (bitmap is null)
        {
            var pen = new Pen(new SolidColorBrush(Color.FromArgb(90, 138, 147, 169)), 2);
            ctx.DrawRectangle(null, pen, new Rect(-boxWidth / 2, -boxHeight / 2, boxWidth, boxHeight), 14, 14);
            return;
        }
        var scale = Math.Min(boxWidth / bitmap.PixelSize.Width, boxHeight / bitmap.PixelSize.Height);
        var drawWidth = bitmap.PixelSize.Width * scale;
        var drawHeight = bitmap.PixelSize.Height * scale;
        ctx.DrawImage(bitmap, new Rect(-drawWidth / 2, -drawHeight / 2, drawWidth, drawHeight));
    }

    private static IBrush? glowBrush(Layer layer, double time)
    {
        if (!layer.Tracks.ContainsKey("glowSize") && layer.GlowSize <= 0) return null;
        var size = layer.Num("glowSize", time);
        if (size <= 0) return null;
        var color = layer.ColorAt("glowColor", time);
        return new SolidColorBrush(ColorUtil.WithAlpha(color, 0.35));
    }

    /* ----------------------------------------------------------------- text */

    private static void DrawText(DrawingContext ctx, Layer layer, double time, double w, double h)
    {
        var content = string.IsNullOrEmpty(layer.Text) ? "Text" : layer.Text;
        var size = Math.Max(1, layer.Num("fontSize", time));
        var tracking = layer.Num("letterSpacing", time);
        var family = layer.FontFamily.ToLowerInvariant();
        var familyName = family.Contains("courier") || family.Contains("mono")
            ? "Consolas, Inter, monospace"
            : family.Contains("serif") ? "Georgia, Times New Roman, Inter" : "Inter, Segoe UI, sans-serif";
        var typeface = new Typeface(
            new FontFamily(familyName),
            layer.Italic ? FontStyle.Italic : FontStyle.Normal,
            layer.FontWeight >= 600 ? FontWeight.Bold : FontWeight.Normal);

        var brush = FillBrush(layer, time);
        if (brush is null) brush = new SolidColorBrush(ColorUtil.Parse("#FFFFFF"));

        var glowSize = layer.Num("glowSize", time);
        var glowColor = layer.ColorAt("glowColor", time);
        var lines = content.Split('\n');
        var lineHeight = size * Math.Max(0.2, layer.Num("lineHeight", time));
        var total = lineHeight * lines.Length;
        var anchorX = layer.Align switch
        {
            "left" => -w / 2,
            "right" => w / 2,
            _ => 0.0,
        };

        for (var i = 0; i < lines.Length; i++)
        {
            var line = lines[i];
            if (line.Length == 0) continue;
            var widths = line.Select(ch => Measure(ch.ToString(), typeface, size)).ToArray();
            var lineWidth = widths.Sum() + tracking * (line.Length - 1);
            var startX = layer.Align switch
            {
                "left" => anchorX,
                "right" => anchorX - lineWidth,
                _ => anchorX - lineWidth / 2,
            };
            var centerY = -total / 2 + lineHeight * i + lineHeight / 2;
            var probe = new FormattedText(line, CultureInfo.CurrentCulture, FlowDirection.LeftToRight, typeface, size, Brushes.White);
            var originY = centerY - probe.Height / 2;

            if (glowSize > 0)
            {
                // Avalonia has no blur effect on raw drawing, so the glow is built from
                // a few faint, progressively wider rings of the same glyphs.
                for (var ring = 1; ring <= 3; ring++)
                {
                    var spread = glowSize * ring / 7.0;
                    var ringBrush = new SolidColorBrush(ColorUtil.WithAlpha(glowColor, 0.13 / ring));
                    for (var a = 0; a < 12; a++)
                    {
                        var angle = Math.PI * 2 * a / 12;
                        DrawChars(ctx, line, widths, startX + Math.Cos(angle) * spread,
                            originY + Math.Sin(angle) * spread, tracking, typeface, size, ringBrush);
                    }
                }
                DrawChars(ctx, line, widths, startX, originY, tracking, typeface, size,
                    new SolidColorBrush(ColorUtil.WithAlpha(glowColor, 0.18)));
            }
            DrawChars(ctx, line, widths, startX, originY, tracking, typeface, size, brush);
        }
    }

    private static void DrawChars(
        DrawingContext ctx,
        string line,
        double[] widths,
        double startX,
        double y,
        double tracking,
        Typeface typeface,
        double size,
        IBrush brush,
        double verticalOffset = 0)
    {
        var cursor = startX;
        for (var i = 0; i < line.Length; i++)
        {
            var ch = line[i].ToString();
            if (ch != " ")
            {
                var text = new FormattedText(ch, CultureInfo.CurrentCulture, FlowDirection.LeftToRight, typeface, size, brush);
                ctx.DrawText(text, new Point(cursor, y + verticalOffset));
            }
            cursor += widths[i] + tracking;
        }
    }

    private static double Measure(string text, Typeface typeface, double size) =>
        string.IsNullOrWhiteSpace(text)
            ? size * 0.3
            : new FormattedText(text, CultureInfo.CurrentCulture, FlowDirection.LeftToRight, typeface, size, Brushes.White).Width;

    /* ------------------------------------------------------------ particles */

    private static void DrawParticles(DrawingContext ctx, Layer layer, double time, double w, double h)
    {
        var count = Math.Clamp(layer.Count, 1, 4000);
        var random = new Random(layer.Seed * 7919 + 17);
        var speed = layer.Num("particleSpeed", time);
        var size = layer.Size;
        var color = layer.ColorAt("fill", time);
        var brush = new SolidColorBrush(color);
        var glow = layer.Num("glowSize", time);
        var glowBrush = glow > 0 ? new SolidColorBrush(ColorUtil.WithAlpha(layer.ColorAt("glowColor", time), 0.18)) : null;

        for (var i = 0; i < count; i++)
        {
            var baseX = random.NextDouble() * w - w / 2;
            var baseY = random.NextDouble() * h - h / 2;
            var vx = (random.NextDouble() - 0.5) * 2;
            var vy = -random.NextDouble() * 1.4 - 0.2;
            var jitter = size * (0.4 + random.NextDouble() * 1.2);
            var phase = random.NextDouble() * Math.PI * 2;
            var sway = Math.Sin(time * 0.8 + phase) * 14;
            var x = baseX + vx * speed * time + sway;
            var y = baseY + vy * speed * time;
            x = ((x + w / 2) % w + w) % w - w / 2;
            y = ((y + h / 2) % h + h) % h - h / 2;
            var alpha = 0.25 + 0.75 * Math.Abs(Math.Sin(time * 1.3 + phase));

            var local = new Point(x, y);
            switch (layer.ParticleShape)
            {
                case "line":
                    ctx.FillRectangle(new SolidColorBrush(ColorUtil.WithAlpha(color, alpha)), new Rect(x, y, 1.6, jitter * 3));
                    break;
                case "square":
                    ctx.FillRectangle(new SolidColorBrush(ColorUtil.WithAlpha(color, alpha)),
                        new Rect(x - jitter / 2, y - jitter / 2, jitter, jitter));
                    break;
                default:
                    if (glowBrush is not null)
                    {
                        ctx.DrawEllipse(new SolidColorBrush(ColorUtil.WithAlpha(layer.ColorAt("glowColor", time), alpha * 0.35)),
                            null, local, jitter, jitter);
                    }
                    ctx.DrawEllipse(new SolidColorBrush(ColorUtil.WithAlpha(color, alpha)), null, local, jitter / 2, jitter / 2);
                    break;
            }
            _ = brush;
        }
    }
}

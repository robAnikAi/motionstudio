using System.Globalization;
using System.Text.Json.Nodes;
using Avalonia.Media;

namespace MotionStudio.Model;

/* ------------------------------------------------------------------ easing */

public static class Easing
{
    public static readonly string[] Names =
    {
        "linear", "easeIn", "easeOut", "easeInOut",
        "easeInQuad", "easeOutQuad", "easeInOutQuad",
        "easeInCubic", "easeOutCubic", "easeInOutCubic",
        "easeInExpo", "easeOutExpo", "easeInOutExpo",
        "easeInSine", "easeOutSine", "easeInOutSine",
        "easeInBack", "easeOutBack", "easeInOutBack",
        "easeOutElastic", "easeOutBounce",
    };

    public static double Apply(string? name, double raw)
    {
        var t = Math.Clamp(raw, 0, 1);
        var c1 = 1.70158;
        var c2 = c1 * 1.525;
        var c3 = c1 + 1;
        var c4 = 2 * Math.PI / 3;
        switch (name)
        {
            case null:
            case "":
            case "linear":
                return t;
            case "easeIn":
            case "easeInCubic":
                return t * t * t;
            case "easeOut":
            case "easeOutCubic":
                return 1 - Math.Pow(1 - t, 3);
            case "easeInOut":
            case "easeInOutCubic":
                return t < 0.5 ? 4 * t * t * t : 1 - Math.Pow(-2 * t + 2, 3) / 2;
            case "easeInQuad":
                return t * t;
            case "easeOutQuad":
                return 1 - (1 - t) * (1 - t);
            case "easeInOutQuad":
                return t < 0.5 ? 2 * t * t : 1 - Math.Pow(-2 * t + 2, 2) / 2;
            case "easeInExpo":
                return t <= 0 ? 0 : Math.Pow(2, 10 * t - 10);
            case "easeOutExpo":
                return t >= 1 ? 1 : 1 - Math.Pow(2, -10 * t);
            case "easeInOutExpo":
                if (t <= 0) return 0;
                if (t >= 1) return 1;
                return t < 0.5 ? Math.Pow(2, 20 * t - 10) / 2 : (2 - Math.Pow(2, -20 * t + 10)) / 2;
            case "easeInSine":
                return 1 - Math.Cos(t * Math.PI / 2);
            case "easeOutSine":
                return Math.Sin(t * Math.PI / 2);
            case "easeInOutSine":
                return -(Math.Cos(Math.PI * t) - 1) / 2;
            case "easeInBack":
                return c3 * t * t * t - c1 * t * t;
            case "easeOutBack":
                return 1 + c3 * Math.Pow(t - 1, 3) + c1 * Math.Pow(t - 1, 2);
            case "easeInOutBack":
                return t < 0.5
                    ? Math.Pow(2 * t, 2) * ((c2 + 1) * 2 * t - c2) / 2
                    : (Math.Pow(2 * t - 2, 2) * ((c2 + 1) * (t * 2 - 2) + c2) + 2) / 2;
            case "easeOutElastic":
                if (t <= 0) return 0;
                if (t >= 1) return 1;
                return Math.Pow(2, -10 * t) * Math.Sin((t * 10 - 0.75) * c4) + 1;
            case "easeOutBounce":
                return Bounce(t);
            default:
                return t;
        }
    }

    private static double Bounce(double t)
    {
        const double n1 = 7.5625;
        const double d1 = 2.75;
        if (t < 1 / d1) return n1 * t * t;
        if (t < 2 / d1) { t -= 1.5 / d1; return n1 * t * t + 0.75; }
        if (t < 2.5 / d1) { t -= 2.25 / d1; return n1 * t * t + 0.9375; }
        t -= 2.625 / d1;
        return n1 * t * t + 0.984375;
    }
}

/* ------------------------------------------------------------------- color */

public static class ColorUtil
{
    public static Color Parse(string? value, Color fallback = default)
    {
        if (fallback == default) fallback = Colors.White;
        if (string.IsNullOrWhiteSpace(value)) return fallback;
        var text = value.Trim();
        if (text.StartsWith('#'))
        {
            var hex = text[1..];
            if (hex.Length == 3) hex = string.Concat(hex.Select(c => $"{c}{c}"));
            try
            {
                var rgb = Convert.ToUInt32(hex.Length >= 6 ? hex[..6] : "FFFFFF", 16);
                var a = hex.Length >= 8 ? Convert.ToByte(hex[6..8], 16) : (byte)255;
                return Color.FromArgb(a, (byte)((rgb >> 16) & 0xFF), (byte)((rgb >> 8) & 0xFF), (byte)(rgb & 0xFF));
            }
            catch
            {
                return fallback;
            }
        }
        var match = System.Text.RegularExpressions.Regex.Match(text, "rgba?\\(([^)]+)\\)");
        if (!match.Success) return fallback;
        var parts = match.Groups[1].Value.Split(new[] { ',', '/', ' ' }, StringSplitOptions.RemoveEmptyEntries);
        byte Channel(int index, byte dflt) =>
            parts.Length > index && double.TryParse(parts[index], NumberStyles.Float, CultureInfo.InvariantCulture, out var v)
                ? (byte)Math.Clamp(v, 0, 255) : dflt;
        var alpha = parts.Length > 3 && double.TryParse(parts[3], NumberStyles.Float, CultureInfo.InvariantCulture, out var av)
            ? (byte)Math.Clamp(av * 255, 0, 255) : (byte)255;
        return Color.FromArgb(alpha, Channel(0, 255), Channel(1, 255), Channel(2, 255));
    }

    public static Color Mix(Color a, Color b, double t)
    {
        var p = Math.Clamp(t, 0, 1);
        byte C(byte x, byte y) => (byte)Math.Clamp(x + (y - x) * p, 0, 255);
        return Color.FromArgb(C(a.A, b.A), C(a.R, b.R), C(a.G, b.G), C(a.B, b.B));
    }

    public static Color WithAlpha(Color color, double factor) =>
        Color.FromArgb((byte)Math.Clamp(color.A * factor, 0, 255), color.R, color.G, color.B);

    public static string ToHex(Color color) => $"#{color.R:X2}{color.G:X2}{color.B:X2}".ToLowerInvariant();
}

/* -------------------------------------------------------------------- data */

public sealed class Keyframe
{
    public double T { get; set; }
    public double V { get; set; }
    public string? Color { get; set; }
    public string EasingName { get; set; } = "easeInOut";
}

public sealed class GradientStop
{
    public string C { get; set; } = "#000000";
    public double O { get; set; }
}

public sealed class Gradient
{
    public string Type { get; set; } = "linear";
    public double Angle { get; set; } = 90;
    public List<GradientStop> Stops { get; set; } = new();

    public JsonObject ToJson()
    {
        var stops = new JsonArray();
        foreach (var stop in Stops)
        {
            stops.Add(new JsonObject { ["c"] = stop.C, ["o"] = stop.O });
        }
        return new JsonObject { ["type"] = Type, ["angle"] = Angle, ["stops"] = stops };
    }

    public static Gradient? FromJson(JsonNode? node)
    {
        if (node is not JsonObject obj) return null;
        if (obj["stops"] is not JsonArray stopsArray) return null;
        var gradient = new Gradient
        {
            Type = obj["type"]?.GetValue<string>() == "radial" ? "radial" : "linear",
            Angle = obj["angle"]?.GetValue<double>() ?? 90,
        };
        foreach (var item in stopsArray)
        {
            if (item is not JsonObject stop) continue;
            var color = stop["c"]?.GetValue<string>() ?? stop["color"]?.GetValue<string>();
            if (string.IsNullOrWhiteSpace(color)) continue;
            var offset = stop["o"]?.GetValue<double>() ?? stop["offset"]?.GetValue<double>() ?? 0;
            gradient.Stops.Add(new GradientStop { C = color, O = offset });
        }
        return gradient.Stops.Count == 0 ? null : gradient;
    }
}

public sealed class Layer
{
    public string Id { get; set; } = NewId();
    public string Type { get; set; } = "rect";
    public string Name { get; set; } = "Layer";
    public double X { get; set; }
    public double Y { get; set; }
    public double W { get; set; } = 240;
    public double H { get; set; } = 240;
    public double Rotation { get; set; }
    public double ScaleX { get; set; } = 1;
    public double ScaleY { get; set; } = 1;
    public double Opacity { get; set; } = 1;
    public string? Fill { get; set; } = "#7C8BFF";
    public string? Stroke { get; set; }
    public double StrokeWidth { get; set; }
    public double Radius { get; set; }
    public double Blur { get; set; }
    public Gradient? GradientFill { get; set; }
    public string? GlowColor { get; set; }
    public double GlowSize { get; set; }
    public string? ShadowColor { get; set; }
    public double ShadowBlur { get; set; }
    public double ShadowX { get; set; }
    public double ShadowY { get; set; }

    public string Text { get; set; } = "";
    public string FontFamily { get; set; } = "sans";
    public double FontSize { get; set; } = 84;
    public int FontWeight { get; set; } = 700;
    public bool Italic { get; set; }
    public double LetterSpacing { get; set; }
    public double LineHeight { get; set; } = 1.15;
    public string Align { get; set; } = "center";

    public int Count { get; set; } = 120;
    public int Seed { get; set; } = 7;
    public double Size { get; set; } = 4;
    public double ParticleSpeed { get; set; } = 40;
    public string ParticleShape { get; set; } = "circle";

    /* --- media ---------------------------------------------------------- */

    /// <summary>Asset of the project media folder used by "image" and "audio" layers.</summary>
    public string? AssetId { get; set; }
    public double Volume { get; set; } = 1;
    public double FadeIn { get; set; }
    public double FadeOut { get; set; }

    /* --- 3D -------------------------------------------------------------- */

    /// <summary>World Z for 3D objects and the camera; 0 for flat layers.</summary>
    public double Z { get; set; }
    public double Rx { get; set; }
    public double Ry { get; set; }
    public double Rz { get; set; }
    public double Fov { get; set; } = 55;

    public double TrimEnd { get; set; } = 1;
    public bool Visible { get; set; } = true;
    public double InTime { get; set; }
    public double? OutTime { get; set; }
    public string? ParentId { get; set; }
    public Dictionary<string, List<Keyframe>> Tracks { get; set; } = new();

    public IEnumerable<string> AnimatedProps() => Tracks.Where(t => t.Value.Count > 0).Select(t => t.Key);

    public bool HasAnimation() => Tracks.Any(t => t.Value.Count > 0);

    public double BaseNumber(string prop) => prop switch
    {
        "x" => X,
        "y" => Y,
        "w" => W,
        "h" => H,
        "rotation" => Rotation,
        "scaleX" => ScaleX,
        "scaleY" => ScaleY,
        "opacity" => Opacity,
        "strokeWidth" => StrokeWidth,
        "radius" => Radius,
        "blur" => Blur,
        "fontSize" => FontSize,
        "letterSpacing" => LetterSpacing,
        "lineHeight" => LineHeight,
        "glowSize" => GlowSize,
        "trimEnd" => TrimEnd,
        "particleSpeed" => ParticleSpeed,
        "z" => Z,
        "rx" => Rx,
        "ry" => Ry,
        "rz" => Rz,
        "fov" => Fov,
        "volume" => Volume,
        "fadeIn" => FadeIn,
        "fadeOut" => FadeOut,
        _ => 0,
    };

    public string? BaseColor(string prop) => prop switch
    {
        "fill" => Fill,
        "stroke" => Stroke,
        "glowColor" => GlowColor,
        _ => null,
    };

    public double Num(string prop, double time)
    {
        if (!Tracks.TryGetValue(prop, out var track) || track.Count == 0) return BaseNumber(prop);
        return Sample(track, time) ?? BaseNumber(prop);
    }

    public Color ColorAt(string prop, double time)
    {
        var fallback = ColorUtil.Parse(BaseColor(prop), Colors.White);
        if (!Tracks.TryGetValue(prop, out var track) || track.Count == 0) return fallback;
        if (track.Count == 1) return ColorUtil.Parse(track[0].Color, fallback);
        if (time <= track[0].T) return ColorUtil.Parse(track[0].Color, fallback);
        if (time >= track[^1].T) return ColorUtil.Parse(track[^1].Color, fallback);
        var index = 0;
        while (index < track.Count - 1 && track[index + 1].T <= time) index++;
        var a = track[index];
        var b = track[index + 1];
        var span = b.T - a.T;
        var ca = ColorUtil.Parse(a.Color, fallback);
        var cb = ColorUtil.Parse(b.Color, ca);
        if (span <= 0) return cb;
        return ColorUtil.Mix(ca, cb, Easing.Apply(a.EasingName, (time - a.T) / span));
    }

    private static double? Sample(List<Keyframe> track, double time)
    {
        if (track.Count == 1) return track[0].V;
        if (time <= track[0].T) return track[0].V;
        if (time >= track[^1].T) return track[^1].V;
        var index = 0;
        while (index < track.Count - 1 && track[index + 1].T <= time) index++;
        var a = track[index];
        var b = track[index + 1];
        var span = b.T - a.T;
        if (span <= 0) return b.V;
        var p = Easing.Apply(a.EasingName, (time - a.T) / span);
        return a.V + (b.V - a.V) * p;
    }

    public bool VisibleAt(double time) =>
        Visible && time >= InTime && (OutTime is null || time <= OutTime.Value);

    public Keyframe? KeyframeAt(string prop, double time) =>
        Tracks.TryGetValue(prop, out var track) ? track.FirstOrDefault(k => Math.Abs(k.T - time) < 0.02) : null;

    public void SetKeyframe(string prop, double time, double value, string easing = "easeInOut", string? color = null)
    {
        if (!Tracks.TryGetValue(prop, out var track))
        {
            track = new List<Keyframe>();
            Tracks[prop] = track;
        }
        var snapped = Math.Round(time, 3);
        var existing = track.FirstOrDefault(k => Math.Abs(k.T - snapped) < 0.02);
        if (existing is null)
        {
            track.Add(new Keyframe { T = snapped, V = value, EasingName = easing, Color = color });
            track.Sort((a, b) => a.T.CompareTo(b.T));
        }
        else
        {
            existing.V = value;
            existing.EasingName = easing;
            existing.Color = color;
        }
    }

    public void SetKeyframeColor(string prop, double time, string color, string easing = "easeInOut")
    {
        if (!Tracks.TryGetValue(prop, out var track))
        {
            track = new List<Keyframe>();
            Tracks[prop] = track;
        }
        var snapped = Math.Round(time, 3);
        var existing = track.FirstOrDefault(k => Math.Abs(k.T - snapped) < 0.02);
        if (existing is null)
        {
            track.Add(new Keyframe { T = snapped, V = 0, Color = color, EasingName = easing });
            track.Sort((a, b) => a.T.CompareTo(b.T));
        }
        else
        {
            existing.Color = color;
            existing.EasingName = easing;
        }
    }

    public bool RemoveKeyframe(string prop, double time)
    {
        if (!Tracks.TryGetValue(prop, out var track)) return false;
        var hit = track.FirstOrDefault(k => Math.Abs(k.T - time) < 0.02);
        if (hit is null) return false;
        track.Remove(hit);
        if (track.Count == 0) Tracks.Remove(prop);
        return true;
    }

    public void ApplyProp(string prop, double time, double value)
    {
        if (Tracks.TryGetValue(prop, out var track) && track.Count > 0)
        {
            SetKeyframe(prop, time, value, track[^1].EasingName);
            return;
        }
        SetNumber(prop, value);
    }

    public void SetNumber(string prop, double value)
    {
        switch (prop)
        {
            case "x": X = value; break;
            case "y": Y = value; break;
            case "w": W = value; break;
            case "h": H = value; break;
            case "rotation": Rotation = value; break;
            case "scaleX": ScaleX = value; break;
            case "scaleY": ScaleY = value; break;
            case "opacity": Opacity = value; break;
            case "strokeWidth": StrokeWidth = value; break;
            case "radius": Radius = value; break;
            case "blur": Blur = value; break;
            case "fontSize": FontSize = value; break;
            case "letterSpacing": LetterSpacing = value; break;
            case "lineHeight": LineHeight = value; break;
            case "glowSize": GlowSize = value; break;
            case "trimEnd": TrimEnd = value; break;
            case "particleSpeed": ParticleSpeed = value; break;
            case "z": Z = value; break;
            case "rx": Rx = value; break;
            case "ry": Ry = value; break;
            case "rz": Rz = value; break;
            case "fov": Fov = value; break;
            case "volume": Volume = value; break;
            case "fadeIn": FadeIn = value; break;
            case "fadeOut": FadeOut = value; break;
        }
    }

    public Layer DeepCopy() => FromJson(ToJson());

    public JsonObject ToJson()
    {
        var tracks = new JsonObject();
        foreach (var (prop, list) in Tracks)
        {
            if (list.Count == 0) continue;
            var array = new JsonArray();
            foreach (var key in list)
            {
                var item = new JsonObject { ["t"] = key.T };
                if (key.Color is not null) item["v"] = key.Color;
                else item["v"] = key.V;
                item["easing"] = key.EasingName;
                array.Add(item);
            }
            tracks[prop] = array;
        }

        return new JsonObject
        {
            ["id"] = Id,
            ["type"] = Type,
            ["name"] = Name,
            ["x"] = X,
            ["y"] = Y,
            ["w"] = W,
            ["h"] = H,
            ["rotation"] = Rotation,
            ["scaleX"] = ScaleX,
            ["scaleY"] = ScaleY,
            ["opacity"] = Opacity,
            ["fill"] = Fill,
            ["stroke"] = Stroke,
            ["strokeWidth"] = StrokeWidth,
            ["radius"] = Radius,
            ["blur"] = Blur,
            ["gradient"] = GradientFill?.ToJson(),
            ["glowColor"] = GlowColor,
            ["glowSize"] = GlowSize,
            ["shadowColor"] = ShadowColor,
            ["shadowBlur"] = ShadowBlur,
            ["shadowX"] = ShadowX,
            ["shadowY"] = ShadowY,
            ["text"] = Text,
            ["fontFamily"] = FontFamily,
            ["fontSize"] = FontSize,
            ["fontWeight"] = FontWeight,
            ["italic"] = Italic,
            ["letterSpacing"] = LetterSpacing,
            ["lineHeight"] = LineHeight,
            ["align"] = Align,
            ["count"] = Count,
            ["seed"] = Seed,
            ["size"] = Size,
            ["particleSpeed"] = ParticleSpeed,
            ["shape"] = ParticleShape,
            ["assetId"] = AssetId,
            ["volume"] = Volume,
            ["fadeIn"] = FadeIn,
            ["fadeOut"] = FadeOut,
            ["z"] = Z,
            ["rx"] = Rx,
            ["ry"] = Ry,
            ["rz"] = Rz,
            ["fov"] = Fov,
            ["trimEnd"] = TrimEnd,
            ["visible"] = Visible,
            ["inTime"] = InTime,
            ["outTime"] = OutTime,
            ["parentId"] = ParentId,
            ["tracks"] = tracks,
        };
    }

    public static Layer FromJson(JsonObject obj)
    {
        var layer = new Layer
        {
            Id = GetString(obj, "id") ?? NewId(),
            Type = GetString(obj, "type") ?? "rect",
            Name = GetString(obj, "name") ?? "Layer",
            X = GetDouble(obj, "x"),
            Y = GetDouble(obj, "y", 240),
            W = GetDouble(obj, "w", 240),
            H = GetDouble(obj, "h", 240),
            Rotation = GetDouble(obj, "rotation"),
            ScaleX = GetDouble(obj, "scaleX", 1),
            ScaleY = GetDouble(obj, "scaleY", 1),
            Opacity = GetDouble(obj, "opacity", 1),
            Fill = GetString(obj, "fill"),
            Stroke = GetString(obj, "stroke"),
            StrokeWidth = GetDouble(obj, "strokeWidth"),
            Radius = GetDouble(obj, "radius"),
            Blur = GetDouble(obj, "blur"),
            GradientFill = Gradient.FromJson(obj["gradient"]),
            GlowColor = GetString(obj, "glowColor"),
            GlowSize = GetDouble(obj, "glowSize"),
            ShadowColor = GetString(obj, "shadowColor"),
            ShadowBlur = GetDouble(obj, "shadowBlur"),
            ShadowX = GetDouble(obj, "shadowX"),
            ShadowY = GetDouble(obj, "shadowY"),
            Text = GetString(obj, "text") ?? "",
            FontFamily = GetString(obj, "fontFamily") ?? "sans",
            FontSize = GetDouble(obj, "fontSize", 84),
            FontWeight = (int)GetDouble(obj, "fontWeight", 700),
            Italic = obj["italic"]?.GetValue<bool>() ?? false,
            LetterSpacing = GetDouble(obj, "letterSpacing"),
            LineHeight = GetDouble(obj, "lineHeight", 1.15),
            Align = GetString(obj, "align") ?? "center",
            Count = (int)GetDouble(obj, "count", 120),
            Seed = (int)GetDouble(obj, "seed", 7),
            Size = GetDouble(obj, "size", 4),
            ParticleSpeed = GetDouble(obj, "particleSpeed", 40),
            ParticleShape = GetString(obj, "shape") ?? "circle",
            AssetId = GetString(obj, "assetId"),
            Volume = GetDouble(obj, "volume", 1),
            FadeIn = GetDouble(obj, "fadeIn"),
            FadeOut = GetDouble(obj, "fadeOut"),
            Z = GetDouble(obj, "z"),
            Rx = GetDouble(obj, "rx"),
            Ry = GetDouble(obj, "ry"),
            Rz = GetDouble(obj, "rz"),
            Fov = GetDouble(obj, "fov", 55),
            TrimEnd = GetDouble(obj, "trimEnd", 1),
            Visible = obj["visible"]?.GetValue<bool>() ?? true,
            InTime = GetDouble(obj, "inTime"),
            OutTime = obj["outTime"] is null ? null : GetDouble(obj, "outTime"),
            ParentId = GetString(obj, "parentId"),
        };

        if (obj["tracks"] is JsonObject tracks)
        {
            foreach (var (prop, node) in tracks)
            {
                if (node is not JsonArray array) continue;
                var list = new List<Keyframe>();
                foreach (var item in array)
                {
                    if (item is not JsonObject key) continue;
                    var k = new Keyframe
                    {
                        T = GetDouble(key, "t"),
                        EasingName = GetString(key, "easing") ?? "easeInOut",
                    };
                    var value = key["v"];
                    if (value is JsonValue jv)
                    {
                        if (jv.TryGetValue<double>(out var number)) k.V = number;
                        else if (jv.TryGetValue<string>(out var text)) k.Color = text;
                        else continue;
                    }
                    else continue;
                    list.Add(k);
                }
                if (list.Count > 0)
                {
                    list.Sort((a, b) => a.T.CompareTo(b.T));
                    layer.Tracks[prop] = list;
                }
            }
        }
        return layer;
    }

    public static Layer Create(string type)
    {
        var layer = new Layer
        {
            Type = type,
            Name = type switch
            {
                "text" => "Text",
                "circle" => "Circle",
                "ellipse" => "Ellipse",
                "triangle" => "Triangle",
                "line" => "Line",
                "particles" => "Particles",
                "group" => "Group",
                "rect" => "Rectangle",
                "image" => "Image",
                "audio" => "Audio",
                "cube" => "Cube 3D",
                "sphere" => "Sphere 3D",
                "plane" => "Plane 3D",
                "camera3d" => "Camera 3D",
                _ => type,
            },
        };
        switch (type)
        {
            case "text":
                layer.Text = "Your text here";
                layer.Fill = "#FFFFFF";
                layer.FontSize = 84;
                layer.W = 900;
                layer.H = 120;
                break;
            case "line":
                layer.W = 500;
                layer.H = 0;
                layer.Fill = null;
                layer.Stroke = "#FFFFFF";
                layer.StrokeWidth = 4;
                break;
            case "circle":
            case "ellipse":
                layer.W = 300;
                layer.H = 300;
                break;
            case "particles":
                layer.Fill = "#8AB4FF";
                layer.Opacity = 0.85;
                layer.W = 1920;
                layer.H = 1080;
                layer.GlowColor = "#5B8CFF";
                layer.GlowSize = 18;
                break;
            case "group":
                layer.Fill = null;
                layer.W = 0;
                layer.H = 0;
                break;
            case "image":
                layer.Fill = null;
                layer.W = 800;
                layer.H = 450;
                break;
            case "audio":
                layer.Fill = null;
                layer.Stroke = null;
                layer.W = 0;
                layer.H = 0;
                break;
            case "cube":
            case "sphere":
                layer.Fill = "#7C8BFF";
                layer.W = 400;
                layer.H = 400;
                break;
            case "plane":
                layer.Fill = "#2A3550";
                layer.W = 900;
                layer.H = 540;
                break;
            case "camera3d":
                layer.Fill = null;
                layer.W = 0;
                layer.H = 0;
                layer.Z = -1400;
                layer.Fov = 55;
                break;
        }
        return layer;
    }

    public static string NewId() => "L" + Guid.NewGuid().ToString("N")[..8];

    internal static string? GetString(JsonObject obj, string key) =>
        obj[key] is JsonValue value && value.TryGetValue<string>(out var text) && !string.IsNullOrWhiteSpace(text) ? text : null;

    internal static double GetDouble(JsonObject obj, string key, double fallback = 0) =>
        obj[key] is JsonValue value && value.TryGetValue<double>(out var number) ? number : fallback;
}

/// <summary>
/// One file of the project media folder. <see cref="File"/> is a name inside the
/// project media directory, so a project folder is self-contained.
/// </summary>
public sealed class Asset
{
    public string Id { get; set; } = "A" + Guid.NewGuid().ToString("N")[..8];
    public string Name { get; set; } = "asset";
    public string Kind { get; set; } = "audio";
    public string File { get; set; } = "";
    public double Duration { get; set; }
    public int Width { get; set; }
    public int Height { get; set; }

    public JsonObject ToJson() => new()
    {
        ["id"] = Id,
        ["name"] = Name,
        ["kind"] = Kind,
        ["file"] = File,
        ["duration"] = Duration,
        ["width"] = Width,
        ["height"] = Height,
    };

    public static Asset FromJson(JsonObject obj) => new()
    {
        Id = Layer.GetString(obj, "id") ?? "A" + Guid.NewGuid().ToString("N")[..8],
        Name = Layer.GetString(obj, "name") ?? "asset",
        Kind = Layer.GetString(obj, "kind") ?? "audio",
        File = Layer.GetString(obj, "file") ?? "",
        Duration = Layer.GetDouble(obj, "duration"),
        Width = (int)Layer.GetDouble(obj, "width"),
        Height = (int)Layer.GetDouble(obj, "height"),
    };
}

public sealed class Scene
{
    public string Id { get; set; } = "S" + Guid.NewGuid().ToString("N")[..8];
    public string Name { get; set; } = "Untitled scene";
    public int Width { get; set; } = 1920;
    public int Height { get; set; } = 1080;
    public double Duration { get; set; } = 10;
    public int Fps { get; set; } = 60;
    public string Background { get; set; } = "#080A12";
    public Gradient? BackgroundGradient { get; set; }
    public List<Layer> Layers { get; set; } = new();
    public List<Asset> Assets { get; set; } = new();

    public Layer? FindLayer(string? id) => Layers.FirstOrDefault(l => l.Id == id);

    public Asset? FindAsset(string? id) => Assets.FirstOrDefault(a => a.Id == id);

    public Asset? AssetFor(Layer layer) => FindAsset(layer.AssetId);

    public Asset AddAsset(Asset asset)
    {
        Assets.Add(asset);
        return asset;
    }

    /// <summary>Where an audio layer plays on the timeline.</summary>
    public (double Start, double End) AudioRange(Layer layer)
    {
        var asset = AssetFor(layer);
        var length = asset is { Duration: > 0.05 } ? asset.Duration : Duration - layer.InTime;
        var start = layer.InTime;
        var end = layer.OutTime ?? (start + length);
        return (start, Math.Min(end, Duration));
    }

    public Layer Add(Layer layer)
    {
        Layers.Add(layer);
        return layer;
    }

    public IEnumerable<(Layer Layer, int Depth)> OrderedLayers()
    {
        var output = new List<(Layer, int)>();
        var used = new HashSet<string>();
        void Walk(Layer layer, int depth)
        {
            if (!used.Add(layer.Id)) return;
            output.Add((layer, depth));
            foreach (var child in Layers.Where(l => l.ParentId == layer.Id).ToList()) Walk(child, depth + 1);
        }
        foreach (var root in Layers.Where(l => l.ParentId is null || FindLayer(l.ParentId) is null).ToList()) Walk(root, 0);
        foreach (var orphan in Layers) Walk(orphan, 0);
        return output;
    }

    public List<double> KeyframeTimes()
    {
        var set = new SortedSet<double>();
        foreach (var layer in Layers)
            foreach (var track in layer.Tracks.Values)
                foreach (var key in track)
                    set.Add(key.T);
        return set.ToList();
    }

    public JsonObject ToJson()
    {
        var layers = new JsonArray();
        foreach (var layer in Layers) layers.Add(layer.ToJson());
        return new JsonObject
        {
            ["id"] = Id,
            ["name"] = Name,
            ["width"] = Width,
            ["height"] = Height,
            ["duration"] = Duration,
            ["fps"] = Fps,
            ["background"] = Background,
            ["backgroundGradient"] = BackgroundGradient?.ToJson(),
            ["assets"] = new JsonArray(Assets.Select(a => (JsonNode)a.ToJson()).ToArray()),
            ["layers"] = layers,
        };
    }

    public string ToProjectString() => new JsonObject
    {
        ["format"] = "motionstudio-project",
        ["version"] = 1,
        ["scene"] = ToJson(),
    }.ToJsonString(new System.Text.Json.JsonSerializerOptions { WriteIndented = true });

    public static Scene FromJson(JsonObject obj)
    {
        var scene = new Scene
        {
            Id = Layer.GetString(obj, "id") ?? Guid.NewGuid().ToString("N"),
            Name = Layer.GetString(obj, "name") ?? "Untitled scene",
            Width = Math.Max(16, (int)Layer.GetDouble(obj, "width", 1920)),
            Height = Math.Max(16, (int)Layer.GetDouble(obj, "height", 1080)),
            Duration = Math.Clamp(Layer.GetDouble(obj, "duration", 10), 0.5, 600),
            Fps = Math.Clamp((int)Layer.GetDouble(obj, "fps", 60), 1, 120),
            Background = Layer.GetString(obj, "background") ?? "#080A12",
            BackgroundGradient = Gradient.FromJson(obj["backgroundGradient"]),
        };
        if (obj["assets"] is JsonArray assets)
        {
            foreach (var item in assets)
            {
                if (item is JsonObject asset) scene.Assets.Add(Asset.FromJson(asset));
            }
        }
        if (obj["layers"] is JsonArray layers)
        {
            foreach (var item in layers)
            {
                if (item is JsonObject layer) scene.Layers.Add(Layer.FromJson(layer));
            }
        }
        return scene;
    }

    public static Scene FromProjectText(string text)
    {
        var node = JsonNode.Parse(text) ?? throw new InvalidOperationException("Пустой файл проекта");
        var sceneNode = node["scene"] ?? node;
        if (sceneNode is not JsonObject obj) throw new InvalidOperationException("Нет объекта scene");
        return FromJson(obj);
    }

    public static Scene Create(string name, int width = 1920, int height = 1080, double duration = 10, int fps = 60) => new()
    {
        Name = name,
        Width = width,
        Height = height,
        Duration = duration,
        Fps = fps,
    };
}

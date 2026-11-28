using Avalonia;
using Avalonia.Media;
using MotionStudio.Model;

namespace MotionStudio.Render;

/// <summary>
/// A small software 3D renderer for the "3D" layer types.
///
/// Objects are normal scene layers, so they appear and disappear on the timeline
/// exactly like flat layers: a project can be 2D, turn into a 3D scene and go back
/// to 2D. Geometry is projected with a pinhole camera and painted back to front
/// (painter's algorithm) with a simple directional light.
/// </summary>
public static class Scene3D
{
    private const double Near = 24;

    public sealed record Camera(double X, double Y, double Z, double Rx, double Ry, double Rz, double Fov);

    public static bool Is3D(Layer layer) => layer.Type is "cube" or "sphere" or "plane";

    public static bool Has3D(Scene scene) => scene.Layers.Any(l => Is3D(l) || l.Type == "camera3d");

    /// <summary>The visible "camera3d" layer for this frame, or a default camera.</summary>
    public static Camera CameraFor(Scene scene, double time)
    {
        var layer = scene.Layers.FirstOrDefault(l => l.Type == "camera3d" && l.VisibleAt(time));
        if (layer is not null)
        {
            return new Camera(
                layer.Num("x", time),
                layer.Num("y", time),
                layer.Num("z", time),
                layer.Num("rx", time),
                layer.Num("ry", time),
                layer.Num("rz", time),
                Math.Clamp(layer.Num("fov", time), 12, 120));
        }
        return new Camera(0, 0, -Math.Max(scene.Width, scene.Height) * 1.3, 0, 0, 0, 55);
    }

    private static double Focal(Scene scene, Camera cam) =>
        scene.Height / 2.0 / Math.Max(0.05, Math.Tan(cam.Fov * Math.PI / 360.0));

    private static double[] RotateX(double[] v, double degrees)
    {
        if (degrees == 0) return v;
        var a = degrees * Math.PI / 180;
        var c = Math.Cos(a);
        var s = Math.Sin(a);
        return new[] { v[0], v[1] * c - v[2] * s, v[1] * s + v[2] * c };
    }

    private static double[] RotateY(double[] v, double degrees)
    {
        if (degrees == 0) return v;
        var a = degrees * Math.PI / 180;
        var c = Math.Cos(a);
        var s = Math.Sin(a);
        return new[] { v[0] * c + v[2] * s, v[1], -v[0] * s + v[2] * c };
    }

    private static double[] RotateZ(double[] v, double degrees)
    {
        if (degrees == 0) return v;
        var a = degrees * Math.PI / 180;
        var c = Math.Cos(a);
        var s = Math.Sin(a);
        return new[] { v[0] * c - v[1] * s, v[0] * s + v[1] * c, v[2] };
    }

    /// <summary>World space to camera space: move the camera to the origin, then undo its rotation.</summary>
    private static double[] ToCamera(Camera cam, double[] world)
    {
        var local = new[] { world[0] - cam.X, world[1] - cam.Y, world[2] - cam.Z };
        return RotateZ(RotateY(RotateX(local, -cam.Rx), -cam.Ry), -cam.Rz);
    }

    private static double[] WorldPoint(Layer layer, double[] local, double time, double scale)
    {
        var p = RotateX(local, layer.Num("rx", time));
        var q = RotateY(p, layer.Num("ry", time));
        var r = RotateZ(q, layer.Num("rz", time));
        return new[]
        {
            r[0] * scale + layer.Num("x", time),
            r[1] * scale + layer.Num("y", time),
            r[2] * scale + layer.Num("z", time),
        };
    }

    private static (double X, double Y, double Depth) Project(double[] v, Camera cam, double focal, Scene scene)
    {
        var depth = Math.Max(Near, v[2]);
        return (scene.Width / 2.0 + focal * v[0] / depth, scene.Height / 2.0 + focal * v[1] / depth, depth);
    }

    private static double[] Normal(double[] a, double[] b, double[] c)
    {
        double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        double vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        var nx = uy * vz - uz * vy;
        var ny = uz * vx - ux * vz;
        var nz = ux * vy - uy * vx;
        var length = Math.Sqrt(nx * nx + ny * ny + nz * nz);
        return length < 0.0001 ? new double[] { 0, 0, 0 } : new[] { nx / length, ny / length, nz / length };
    }

    private static double Dot(double[] a, double[] b) => a[0] * b[0] + a[1] * b[1] + a[2] * b[2];

    /* -------------------------------------------------------------- geometry */

    private static List<double[][]> Quads(Layer layer, double time)
    {
        var size = Math.Abs(layer.Num("w", time)) < 1 ? 300 : Math.Abs(layer.Num("w", time));
        switch (layer.Type)
        {
            case "cube":
            {
                var s = size / 2;
                double[] V(double x, double y, double z) => new[] { x * s, y * s, z * s };
                return new List<double[][]>
                {
                    new[] { V(-1, -1, 1), V(1, -1, 1), V(1, 1, 1), V(-1, 1, 1) },
                    new[] { V(1, -1, -1), V(-1, -1, -1), V(-1, 1, -1), V(1, 1, -1) },
                    new[] { V(-1, -1, -1), V(-1, -1, 1), V(-1, 1, 1), V(-1, 1, -1) },
                    new[] { V(1, -1, 1), V(1, -1, -1), V(1, 1, -1), V(1, 1, 1) },
                    new[] { V(-1, -1, -1), V(1, -1, -1), V(1, -1, 1), V(-1, -1, 1) },
                    new[] { V(-1, 1, 1), V(1, 1, 1), V(1, 1, -1), V(-1, 1, -1) },
                };
            }
            case "sphere":
            {
                var radius = size / 2;
                const int latSegments = 9;
                const int lonSegments = 14;
                var quads = new List<double[][]>(latSegments * lonSegments);
                double[] Point(int lat, int lon)
                {
                    var theta = Math.PI * lat / latSegments;
                    var phi = 2 * Math.PI * lon / lonSegments;
                    return new[]
                    {
                        radius * Math.Sin(theta) * Math.Cos(phi),
                        -radius * Math.Cos(theta),
                        radius * Math.Sin(theta) * Math.Sin(phi),
                    };
                }
                for (var lat = 0; lat < latSegments; lat++)
                {
                    for (var lon = 0; lon < lonSegments; lon++)
                    {
                        quads.Add(new[] { Point(lat, lon), Point(lat, lon + 1), Point(lat + 1, lon + 1), Point(lat + 1, lon) });
                    }
                }
                return quads;
            }
            default:
            {
                var w = (Math.Abs(layer.Num("w", time)) < 1 ? 900 : Math.Abs(layer.Num("w", time))) / 2;
                var h = (Math.Abs(layer.Num("h", time)) < 1 ? 540 : Math.Abs(layer.Num("h", time))) / 2;
                return new List<double[][]>
                {
                    new[]
                    {
                        new[] { -w, -h, 0.0 }, new[] { w, -h, 0.0 }, new[] { w, h, 0.0 }, new[] { -w, h, 0.0 },
                    },
                };
            }
        }
    }

    /* ---------------------------------------------------------------- paint */

    private sealed record Face(Point[] Points, double Depth, double Shade);

    private sealed record Mesh(List<Face> Faces, Rect Bounds);

    public static void Draw(DrawingContext ctx, Scene scene, Layer layer, double time)
    {
        var opacity = Math.Clamp(layer.Num("opacity", time), 0, 1);
        if (opacity <= 0.004) return;
        var cam = CameraFor(scene, time);
        var focal = Focal(scene, cam);
        var scale = Math.Abs(layer.Num("scaleX", time)) < 0.01 ? 0.01 : layer.Num("scaleX", time);
        var mesh = Build(scene, layer, time, cam, focal, scale);
        if (mesh is null || mesh.Faces.Count == 0) return;

        var baseColor = ColorUtil.Parse(layer.BaseColor("fill"), Color.Parse("#7C8BFF"));
        foreach (var face in mesh.Faces)
        {
            var geometry = new StreamGeometry();
            using (var stream = geometry.Open())
            {
                stream.BeginFigure(face.Points[0], true);
                for (var i = 1; i < face.Points.Length; i++) stream.LineTo(face.Points[i]);
                stream.EndFigure(true);
            }
            var color = Color.FromArgb(
                (byte)Math.Clamp(baseColor.A * opacity, 0, 255),
                (byte)Math.Clamp(baseColor.R * face.Shade, 0, 255),
                (byte)Math.Clamp(baseColor.G * face.Shade, 0, 255),
                (byte)Math.Clamp(baseColor.B * face.Shade, 0, 255));
            var brush = new SolidColorBrush(color);
            // Filling and stroking with the same colour closes seams between quads.
            ctx.DrawGeometry(brush, new Pen(brush, 1.2), geometry);
        }
    }

    private static Mesh? Build(Scene scene, Layer layer, double time, Camera cam, double focal, double scale)
    {
        var closed = layer.Type != "plane";
        var centerCam = ToCamera(cam, new[] { layer.Num("x", time), layer.Num("y", time), layer.Num("z", time) });
        // Direction towards the light: above, left and slightly behind the viewer.
        // A direction is rotated with the camera but not moved by its position.
        var light = RotateZ(RotateY(RotateX(new[] { -0.42, -0.62, -0.66 }, -cam.Rx), -cam.Ry), -cam.Rz);

        var faces = new List<Face>();
        var minX = double.MaxValue;
        var minY = double.MaxValue;
        var maxX = double.MinValue;
        var maxY = double.MinValue;
        var any = false;

        foreach (var quad in Quads(layer, time))
        {
            var camPoints = quad.Select(local => ToCamera(cam, WorldPoint(layer, local, time, scale))).ToArray();
            if (camPoints.Any(p => p[2] < Near)) continue;
            var normal = Normal(camPoints[0], camPoints[1], camPoints[2]);
            if (normal[0] == 0 && normal[1] == 0 && normal[2] == 0) continue;
            var centroid = new[]
            {
                camPoints.Average(p => p[0]),
                camPoints.Average(p => p[1]),
                camPoints.Average(p => p[2]),
            };
            if (closed)
            {
                // Point the normal outwards, then drop faces turned away from the camera.
                var outward = new[] { centroid[0] - centerCam[0], centroid[1] - centerCam[1], centroid[2] - centerCam[2] };
                if (Dot(normal, outward) < 0) normal = new[] { -normal[0], -normal[1], -normal[2] };
                if (Dot(normal, centroid) >= 0) continue;
            }
            else if (Dot(normal, centroid) > 0)
            {
                normal = new[] { -normal[0], -normal[1], -normal[2] };
            }

            var shade = 0.34 + 0.66 * Math.Clamp(Dot(normal, light), 0, 1);
            var points = new Point[camPoints.Length];
            for (var i = 0; i < camPoints.Length; i++)
            {
                var (x, y, _) = Project(camPoints[i], cam, focal, scene);
                points[i] = new Point(x, y);
                any = true;
                minX = Math.Min(minX, x);
                minY = Math.Min(minY, y);
                maxX = Math.Max(maxX, x);
                maxY = Math.Max(maxY, y);
            }
            faces.Add(new Face(points, centroid[2], shade));
        }

        if (!any) return null;
        faces.Sort((a, b) => b.Depth.CompareTo(a.Depth));
        return new Mesh(faces, new Rect(minX, minY, Math.Max(0, maxX - minX), Math.Max(0, maxY - minY)));
    }

    /// <summary>Screen-space box of a 3D layer, used for selection and hit testing.</summary>
    public static Rect? Bounds(Scene scene, Layer layer, double time)
    {
        var cam = CameraFor(scene, time);
        var scale = Math.Abs(layer.Num("scaleX", time)) < 0.01 ? 0.01 : layer.Num("scaleX", time);
        var mesh = Build(scene, layer, time, cam, Focal(scene, cam), scale);
        if (mesh is null || mesh.Bounds.Width <= 0 || mesh.Bounds.Height <= 0) return null;
        return mesh.Bounds;
    }

    /// <summary>Scene pixels per world unit at the object depth, used to drag 3D objects.</summary>
    public static double ScreenScale(Scene scene, Layer layer, double time)
    {
        var cam = CameraFor(scene, time);
        var depth = Math.Max(Near, layer.Num("z", time) - cam.Z);
        return Focal(scene, cam) / depth;
    }
}

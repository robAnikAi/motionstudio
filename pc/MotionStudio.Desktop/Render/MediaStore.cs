using System.Diagnostics;
using System.Globalization;
using System.Text.RegularExpressions;
using Avalonia.Media.Imaging;
using MotionStudio.Model;

namespace MotionStudio.Render;

/// <summary>
/// The project media folder: every sound and image lives in
/// <c>%APPDATA%/MotionStudio/media/&lt;sceneId&gt;/</c> and the project JSON only
/// stores file names, so a project is a folder you can copy as a whole.
/// </summary>
public static class MediaStore
{
    public static string? Root { get; set; }

    private static readonly Dictionary<string, (DateTime Stamp, Bitmap Bitmap)> Images = new();

    public static string ProjectDirectory(string sceneId)
    {
        var root = Root ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MotionStudio", "media");
        var directory = Path.Combine(root, sceneId);
        Directory.CreateDirectory(directory);
        return directory;
    }

    public static string? PathFor(Scene scene, Asset? asset)
    {
        if (asset is null || string.IsNullOrWhiteSpace(asset.File)) return null;
        var path = Path.Combine(ProjectDirectory(scene.Id), asset.File);
        return File.Exists(path) ? path : null;
    }

    public static Bitmap? Image(Scene scene, Asset? asset)
    {
        var path = PathFor(scene, asset);
        if (path is null) return null;
        var stamp = File.GetLastWriteTimeUtc(path);
        lock (Images)
        {
            if (Images.TryGetValue(path, out var cached) && cached.Stamp == stamp) return cached.Bitmap;
            try
            {
                var bitmap = new Bitmap(path);
                Images[path] = (stamp, bitmap);
                return bitmap;
            }
            catch
            {
                return null;
            }
        }
    }

    /// <summary>Pixel size of an image file, or 0×0 when it cannot be read.</summary>
    public static (int Width, int Height) ImageSize(string path)
    {
        try
        {
            using var bitmap = new Bitmap(path);
            return (bitmap.PixelSize.Width, bitmap.PixelSize.Height);
        }
        catch
        {
            return (0, 0);
        }
    }

    /// <summary>
    /// Reads the length of a sound file from FFmpeg's banner. Without FFmpeg the
    /// length stays 0 and the audio layer simply plays to the end of the scene.
    /// </summary>
    public static double DurationOf(string path)
    {
        var ffmpeg = Export.ExportWindow.FindFfmpeg();
        if (ffmpeg is null) return 0;
        try
        {
            var info = new ProcessStartInfo(ffmpeg)
            {
                RedirectStandardError = true,
                RedirectStandardOutput = true,
                UseShellExecute = false,
                CreateNoWindow = true,
            };
            info.ArgumentList.Add("-hide_banner");
            info.ArgumentList.Add("-i");
            info.ArgumentList.Add(path);
            using var process = Process.Start(info);
            if (process is null) return 0;
            var text = process.StandardError.ReadToEnd();
            process.WaitForExit();

            var match = Regex.Match(text, @"Duration:\s*(\d+):(\d+):(\d+\.?\d*)");
            if (!match.Success) return 0;
            return int.Parse(match.Groups[1].Value) * 3600 +
                   int.Parse(match.Groups[2].Value) * 60 +
                   double.Parse(match.Groups[3].Value, CultureInfo.InvariantCulture);
        }
        catch
        {
            return 0;
        }
    }

    public static void Forget(string sceneId)
    {
        lock (Images)
        {
            var directory = ProjectDirectory(sceneId);
            foreach (var key in Images.Keys.Where(k => k.StartsWith(directory, StringComparison.Ordinal)).ToList())
            {
                Images.Remove(key);
            }
        }
    }
}

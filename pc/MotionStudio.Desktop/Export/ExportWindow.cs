using System.Diagnostics;
using System.Text;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Threading;
using MotionStudio.Model;
using MotionStudio.Render;
using MotionStudio.UI;

namespace MotionStudio.Export;

/// <summary>
/// Renders every frame with the same painter as the preview and pipes PNGs into
/// FFmpeg (ffmpeg.exe next to the app, or one found on PATH).
/// Without FFmpeg the frames are written as a PNG sequence instead of failing silently.
/// </summary>
public sealed class ExportWindow : Window
{
    private static readonly (string Label, int W, int H)[] Resolutions =
    {
        ("720p · 1280×720", 1280, 720),
        ("1080p · 1920×1080", 1920, 1080),
        ("1440p · 2560×1440", 2560, 1440),
        ("4K · 3840×2160", 3840, 2160),
    };

    private static readonly int[] FrameRates = { 24, 30, 60 };

    private readonly Scene _scene;
    private readonly ComboBox _resolution;
    private readonly ComboBox _frameRate;
    private readonly ProgressBar _progress = new() { Minimum = 0, Maximum = 100, Height = 6 };
    private readonly TextBlock _status = Skin.Text("Готов к рендеру.", 11.5, Skin.MutedBrush, wrap: true);
    private readonly Button _start;
    private readonly string _folder;
    private CancellationTokenSource? _cancellation;
    private bool _running;

    public ExportWindow(Scene scene)
    {
        _scene = scene;
        Title = "Экспорт видео";
        Width = 540;
        Height = 460;
        CanResize = false;
        Background = new SolidColorBrush(Skin.Bg);
        WindowStartupLocation = WindowStartupLocation.CenterOwner;

        _resolution = new ComboBox
        {
            ItemsSource = Resolutions.Select(r => r.Label).ToList(),
            SelectedIndex = 1,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            Margin = new Thickness(0, 4, 0, 10),
        };
        _frameRate = new ComboBox
        {
            ItemsSource = FrameRates.Select(f => $"{f} fps").ToList(),
            SelectedIndex = Array.IndexOf(FrameRates, Math.Clamp(scene.Fps, 24, 60) == 60 ? 60 : scene.Fps > 30 ? 60 : 30),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            Margin = new Thickness(0, 4, 0, 10),
        };

        _folder = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyVideos), "MotionStudio");
        Directory.CreateDirectory(_folder);

        _start = Skin.PrimaryButton("Рендерить", () => _ = StartAsync());
        var openFolder = Skin.GhostButton("Открыть папку", OpenFolder);
        var close = Skin.GhostButton("Закрыть", Close);

        var buttons = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 10,
            Margin = new Thickness(0, 16, 0, 0),
        };
        buttons.Children.Add(_start);
        buttons.Children.Add(openFolder);
        buttons.Children.Add(close);

        var ffmpeg = FindFfmpeg();
        Content = new StackPanel
        {
            Margin = new Thickness(24),
            Spacing = 2,
            Children =
            {
                Skin.Text("Экспорт видео", 19, bold: true),
                Skin.Text("Каждый кадр рисуется в точной временной точке и отправляется в FFmpeg.", 11.5, Skin.MutedBrush, wrap: true),
                Skin.Text("Разрешение", 11, Skin.MutedBrush).Also(t => t.Margin = new Thickness(0, 16, 0, 0)),
                _resolution,
                Skin.Text("Кадров в секунду", 11, Skin.MutedBrush),
                _frameRate,
                Skin.Text(
                    ffmpeg is null
                        ? "FFmpeg не найден: будет сохранена последовательность PNG-кадров."
                        : $"FFmpeg: {ffmpeg}",
                    11, ffmpeg is null ? new SolidColorBrush(Skin.Danger) : Skin.MutedBrush, wrap: true),
                _progress.Also(p => p.Margin = new Thickness(0, 18, 0, 8)),
                _status,
                Skin.Text($"Файлы сохраняются в {_folder}", 10.5, Skin.MutedBrush, wrap: true).Also(t => t.Margin = new Thickness(0, 8, 0, 0)),
                buttons,
            },
        };
    }

    private async Task StartAsync()
    {
        if (_running)
        {
            _cancellation?.Cancel();
            return;
        }

        var resolution = Resolutions[Math.Max(0, _resolution.SelectedIndex)];
        var fps = FrameRates[Math.Max(0, _frameRate.SelectedIndex)];
        var width = (resolution.W / 2) * 2;
        var height = (resolution.H / 2) * 2;
        _running = true;
        _start.Content = "Отмена";
        _progress.Value = 0;
        _cancellation = new CancellationTokenSource();
        var token = _cancellation.Token;
        var ffmpeg = FindFfmpeg();
        var output = Path.Combine(_folder, SafeName(_scene.Name) + ".mp4");

        try
        {
            if (ffmpeg is null) await ExportFramesAsync(width, height, fps, token);
            else await ExportVideoAsync(ffmpeg, output, width, height, fps, token);
        }
        catch (OperationCanceledException)
        {
            _status.Text = "Отменено.";
        }
        catch (Exception error)
        {
            _status.Text = "Ошибка: " + error.Message;
        }
        finally
        {
            _running = false;
            _start.Content = "Рендерить";
            _cancellation?.Dispose();
            _cancellation = null;
        }
    }

    private async Task ExportVideoAsync(string ffmpeg, string output, int width, int height, int fps, CancellationToken token)
    {
        var arguments = new List<string>
        {
            "-y", "-hide_banner", "-f", "image2pipe", "-framerate", fps.ToString(),
            "-c:v", "png", "-i", "pipe:0",
            "-vf", $"scale={width}:{height},format=yuv420p",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
            "-movflags", "+faststart", output,
        };
        var info = new ProcessStartInfo(ffmpeg)
        {
            RedirectStandardInput = true,
            RedirectStandardError = true,
            UseShellExecute = false,
            CreateNoWindow = true,
        };
        foreach (var argument in arguments) info.ArgumentList.Add(argument);

        using var process = Process.Start(info) ?? throw new InvalidOperationException("FFmpeg не запустился");
        var errors = new StringBuilder();
        process.ErrorDataReceived += (_, e) =>
        {
            if (e.Data is null) return;
            lock (errors)
            {
                if (errors.Length < 4000) errors.AppendLine(e.Data);
            }
        };
        process.BeginErrorReadLine();

        var frames = Math.Max(1, (int)Math.Round(_scene.Duration * fps));
        var stdin = process.StandardInput.BaseStream;
        for (var index = 0; index < frames; index++)
        {
            token.ThrowIfCancellationRequested();
            var png = RenderFrame(width, height, index / (double)fps);
            await stdin.WriteAsync(png, token);
            if (index % 3 == 0 || index == frames - 1)
            {
                _progress.Value = index * 100.0 / frames;
                _status.Text = $"Рендер: кадр {index + 1} из {frames}…";
                await Dispatcher.UIThread.InvokeAsync(() => { }, DispatcherPriority.Background);
            }
        }
        await stdin.FlushAsync(token);
        process.StandardInput.Close();
        await process.WaitForExitAsync(token);

        if (process.ExitCode != 0)
        {
            string tail;
            lock (errors) tail = errors.ToString();
            throw new InvalidOperationException($"FFmpeg завершился с кодом {process.ExitCode}. " +
                string.Join(" | ", tail.Split('\n').TakeLast(4).Select(l => l.Trim()).Where(l => l.Length > 0)));
        }

        _progress.Value = 100;
        _status.Text = $"Готово: {output}";
    }

    private async Task ExportFramesAsync(int width, int height, int fps, CancellationToken token)
    {
        var target = Path.Combine(_folder, SafeName(_scene.Name) + "-frames");
        Directory.CreateDirectory(target);
        var frames = Math.Max(1, (int)Math.Round(_scene.Duration * fps));
        for (var index = 0; index < frames; index++)
        {
            token.ThrowIfCancellationRequested();
            var png = RenderFrame(width, height, index / (double)fps);
            await File.WriteAllBytesAsync(Path.Combine(target, $"frame-{index:0000}.png"), png, token);
            if (index % 3 == 0)
            {
                _progress.Value = index * 100.0 / frames;
                _status.Text = $"PNG: {index + 1} из {frames}…";
                await Dispatcher.UIThread.InvokeAsync(() => { }, DispatcherPriority.Background);
            }
        }
        _progress.Value = 100;
        _status.Text = $"Кадры сохранены в {target}. Установите FFmpeg рядом с exe, чтобы получать сразу MP4.";
    }

    private byte[] RenderFrame(int width, int height, double time)
    {
        using var bitmap = new RenderTargetBitmap(new PixelSize(width, height), new Vector(96, 96));
        using (var context = bitmap.CreateDrawingContext())
        using (context.PushTransform(Matrix.CreateScale(width / (double)_scene.Width, height / (double)_scene.Height)))
        {
            ScenePainter.Draw(context, _scene, time);
        }
        using var stream = new MemoryStream();
        bitmap.Save(stream);
        return stream.ToArray();
    }

    private void OpenFolder()
    {
        try
        {
            if (OperatingSystem.IsWindows())
            {
                Process.Start(new ProcessStartInfo("explorer.exe", $"\"{_folder}\"") { UseShellExecute = true });
            }
            else
            {
                Process.Start(new ProcessStartInfo("xdg-open", $"\"{_folder}\"") { UseShellExecute = true });
            }
        }
        catch
        {
            _status.Text = _folder;
        }
    }

    public static string? FindFfmpeg()
    {
        var name = OperatingSystem.IsWindows() ? "ffmpeg.exe" : "ffmpeg";
        var local = Path.Combine(AppContext.BaseDirectory, name);
        if (File.Exists(local)) return local;
        var path = Environment.GetEnvironmentVariable("PATH") ?? "";
        foreach (var directory in path.Split(Path.PathSeparator))
        {
            if (string.IsNullOrWhiteSpace(directory)) continue;
            try
            {
                var candidate = Path.Combine(directory.Trim(), name);
                if (File.Exists(candidate)) return candidate;
            }
            catch
            {
                // ignore invalid PATH entries
            }
        }
        return null;
    }

    private static string SafeName(string name)
    {
        var invalid = Path.GetInvalidFileNameChars();
        var cleaned = new string(name.Select(c => invalid.Contains(c) ? '_' : c).ToArray()).Trim();
        return string.IsNullOrWhiteSpace(cleaned) ? "motionstudio" : cleaned;
    }
}

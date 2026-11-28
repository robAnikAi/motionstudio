using System.Diagnostics;
using System.Globalization;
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
/// FFmpeg (ffmpeg.exe next to the app, or one found on PATH), mixing the project
/// audio layers into the same file.
///
/// The output resolution is always the project resolution: it is chosen when the
/// project is created and never changes, not in the editor and not here.
/// Without FFmpeg the frames are written as a PNG sequence instead of failing.
/// </summary>
public sealed class ExportWindow : Window
{
    private static readonly int[] FrameRates = { 24, 30, 60 };

    private sealed record AudioClip(string Path, int DelayMs, int SourceMs, int DurationMs, double Volume, double FadeIn, double FadeOut);

    private readonly Scene _scene;
    private readonly ComboBox _frameRate;
    private readonly Slider _from;
    private readonly Slider _to;
    private readonly TextBlock _rangeLabel = Skin.Text("", 11, Skin.MutedBrush, wrap: true);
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
        Width = 560;
        Height = 540;
        CanResize = false;
        Background = new SolidColorBrush(Skin.Bg);
        WindowStartupLocation = WindowStartupLocation.CenterOwner;

        _frameRate = new ComboBox
        {
            ItemsSource = FrameRates.Select(f => $"{f} fps").ToList(),
            SelectedIndex = Math.Max(0, Array.IndexOf(FrameRates, scene.Fps is 24 or 30 or 60 ? scene.Fps : 30)),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            Margin = new Thickness(0, 4, 0, 10),
        };

        _from = new Slider { Minimum = 0, Maximum = Math.Max(0.2, scene.Duration), Value = 0, Margin = new Thickness(0, -4, 0, -6) };
        _to = new Slider { Minimum = 0, Maximum = Math.Max(0.2, scene.Duration), Value = scene.Duration, Margin = new Thickness(0, -4, 0, -6) };
        _from.PropertyChanged += (_, e) =>
        {
            if (e.Property != Slider.ValueProperty) return;
            if (_to.Value < _from.Value + 0.2) _to.Value = Math.Min(scene.Duration, _from.Value + 0.2);
            UpdateRange();
        };
        _to.PropertyChanged += (_, e) =>
        {
            if (e.Property != Slider.ValueProperty) return;
            if (_from.Value > _to.Value - 0.2) _from.Value = Math.Max(0, _to.Value - 0.2);
            UpdateRange();
        };
        UpdateRange();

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
        var audioLayers = scene.Layers.Count(l => l.Type == "audio" && l.Visible);
        Content = new StackPanel
        {
            Margin = new Thickness(24),
            Spacing = 2,
            Children =
            {
                Skin.Text("Экспорт видео", 19, bold: true),
                Skin.Text("Каждый кадр рисуется в точной временной точке и отправляется в FFmpeg.", 11.5, Skin.MutedBrush, wrap: true),
                Skin.Text($"Разрешение проекта · {scene.Width}×{scene.Height} · зафиксировано", 11, Skin.MutedBrush)
                    .Also(t => t.Margin = new Thickness(0, 16, 0, 0)),
                Skin.Text($"{scene.Width}×{scene.Height}", 15, Skin.TextBrush, bold: true),
                Skin.Text("Разрешение фиксируется при создании проекта и не меняется при экспорте.", 10.5, Skin.MutedBrush, wrap: true),
                Skin.Text("Кадров в секунду", 11, Skin.MutedBrush).Also(t => t.Margin = new Thickness(0, 12, 0, 0)),
                _frameRate,
                Skin.Text("Начало", 11, Skin.MutedBrush),
                _from,
                Skin.Text("Конец", 11, Skin.MutedBrush),
                _to,
                _rangeLabel,
                Skin.Text(
                    audioLayers > 0
                        ? $"Звуковых слоёв: {audioLayers}. Они будут смикшированы в MP4 вместе с видео."
                        : "Звуковых слоёв нет: видео будет без звука.",
                    11, Skin.MutedBrush, wrap: true).Also(t => t.Margin = new Thickness(0, 10, 0, 0)),
                Skin.Text(
                    ffmpeg is null
                        ? "FFmpeg не найден: будет сохранена последовательность PNG-кадров без звука."
                        : $"FFmpeg: {ffmpeg}",
                    11, ffmpeg is null ? new SolidColorBrush(Skin.Danger) : Skin.MutedBrush, wrap: true)
                    .Also(t => t.Margin = new Thickness(0, 8, 0, 0)),
                _progress.Also(p => p.Margin = new Thickness(0, 14, 0, 8)),
                _status,
                Skin.Text($"Файлы сохраняются в {_folder}", 10.5, Skin.MutedBrush, wrap: true).Also(t => t.Margin = new Thickness(0, 8, 0, 0)),
                buttons,
            },
        };
    }

    private void UpdateRange()
    {
        var length = Math.Max(0.1, _to.Value - _from.Value);
        var fps = FrameRates[Math.Max(0, _frameRate.SelectedIndex)];
        _rangeLabel.Text = $"Рендерим {FormatTime(_from.Value)} – {FormatTime(_to.Value)} · {length:0.0} c · {Math.Max(1, Math.Round(length * fps)):0} кадров";
    }

    private static string FormatTime(double value)
    {
        var minutes = (int)(value / 60);
        var seconds = value - minutes * 60;
        return string.Format(CultureInfo.InvariantCulture, "{0:00}:{1:00.0}", minutes, seconds);
    }

    private async Task StartAsync()
    {
        if (_running)
        {
            _cancellation?.Cancel();
            return;
        }

        // The project resolution is the only output size; nothing rescales it.
        var width = (_scene.Width / 2) * 2;
        var height = (_scene.Height / 2) * 2;
        var fps = FrameRates[Math.Max(0, _frameRate.SelectedIndex)];
        var start = Math.Clamp(_from.Value, 0, _scene.Duration);
        var end = Math.Clamp(_to.Value, Math.Min(_scene.Duration, start + 0.1), _scene.Duration);
        _running = true;
        _start.Content = "Отмена";
        _progress.Value = 0;
        _cancellation = new CancellationTokenSource();
        var token = _cancellation.Token;
        var ffmpeg = FindFfmpeg();
        var output = Path.Combine(_folder, SafeName(_scene.Name) + ".mp4");
        var clips = AudioClips(start, end);

        try
        {
            if (ffmpeg is null) await ExportFramesAsync(width, height, fps, start, end, token);
            else await ExportVideoAsync(ffmpeg, output, width, height, fps, start, end, clips, token);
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

    /// <summary>Audio layers of the export window, trimmed to it.</summary>
    private List<AudioClip> AudioClips(double start, double end)
    {
        var clips = new List<AudioClip>();
        foreach (var layer in _scene.Layers.Where(l => l.Type == "audio" && l.Visible))
        {
            var (layerStart, layerEnd) = _scene.AudioRange(layer);
            var clipStart = Math.Max(start, layerStart);
            var clipEnd = Math.Min(end, layerEnd);
            if (clipEnd - clipStart < 0.05) continue;
            var path = MediaStore.PathFor(_scene, _scene.AssetFor(layer));
            if (path is null) continue;
            clips.Add(new AudioClip(
                path,
                (int)Math.Max(0, Math.Round((clipStart - start) * 1000)),
                (int)Math.Max(0, Math.Round((clipStart - layerStart) * 1000)),
                (int)Math.Max(60, Math.Round((clipEnd - clipStart) * 1000)),
                Math.Clamp(layer.Num("volume", clipStart), 0, 4),
                Math.Max(0, layer.Num("fadeIn", clipStart)),
                Math.Max(0, layer.Num("fadeOut", clipStart))));
        }
        return clips;
    }

    private async Task ExportVideoAsync(string ffmpeg, string output, int width, int height, int fps, double start, double end, List<AudioClip> clips, CancellationToken token)
    {
        var arguments = new List<string>
        {
            "-y", "-hide_banner", "-f", "image2pipe", "-framerate", fps.ToString(),
            "-c:v", "png", "-i", "pipe:0",
        };
        foreach (var clip in clips) arguments.AddRange(new[] { "-i", clip.Path });
        if (clips.Count > 0)
        {
            arguments.AddRange(new[] { "-filter_complex", AudioGraph(clips) });
            arguments.AddRange(new[] { "-map", "0:v:0", "-map", "[aout]" });
        }
        else
        {
            arguments.AddRange(new[] { "-map", "0:v:0" });
        }
        arguments.AddRange(new[]
        {
            "-vf", $"scale={width}:{height},format=yuv420p",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "20",
        });
        if (clips.Count > 0) arguments.AddRange(new[] { "-c:a", "aac", "-b:a", "192k", "-ar", "44100", "-ac", "2", "-shortest" });
        arguments.AddRange(new[] { "-movflags", "+faststart", output });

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

        var frames = Math.Max(1, (int)Math.Round((end - start) * fps));
        var stdin = process.StandardInput.BaseStream;
        for (var index = 0; index < frames; index++)
        {
            token.ThrowIfCancellationRequested();
            var png = RenderFrame(width, height, start + index / (double)fps);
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
        _status.Text = clips.Count > 0 ? $"Готово: {output} (со звуком)" : $"Готово: {output}";
    }

    /// <summary>Trim, fade, delay and mix every audio layer into one [aout] track.</summary>
    private static string AudioGraph(List<AudioClip> clips)
    {
        var chains = new List<string>();
        for (var index = 0; index < clips.Count; index++)
        {
            var clip = clips[index];
            var beginning = clip.SourceMs / 1000.0;
            var ending = (clip.SourceMs + clip.DurationMs) / 1000.0;
            var length = clip.DurationMs / 1000.0;
            var chain = new StringBuilder();
            chain.Append("atrim=start=").Append(Seconds(beginning)).Append(":end=").Append(Seconds(ending));
            chain.Append(",asetpts=PTS-STARTPTS");
            if (clip.Volume < 0.999) chain.Append(",volume=").Append(Seconds(clip.Volume));
            if (clip.FadeIn > 0.02) chain.Append(",afade=t=in:st=0:d=").Append(Seconds(Math.Min(clip.FadeIn, length)));
            var fadeOutStart = length - clip.FadeOut;
            if (clip.FadeOut > 0.02 && fadeOutStart > 0.02)
            {
                chain.Append(",afade=t=out:st=").Append(Seconds(fadeOutStart));
                chain.Append(":d=").Append(Seconds(Math.Min(clip.FadeOut, fadeOutStart)));
            }
            if (clip.DelayMs > 5) chain.Append(",adelay=").Append(clip.DelayMs).Append('|').Append(clip.DelayMs);
            chain.Append(",aformat=sample_rates=44100:channel_layouts=stereo");
            chains.Add($"[{index + 1}:a]{chain}[a{index}]");
        }
        var mix = clips.Count == 1
            ? "[a0]anull[aout]"
            : string.Concat(Enumerable.Range(0, clips.Count).Select(i => $"[a{i}]")) +
              $"amix=inputs={clips.Count}:normalize=0:dropout_transition=0[aout]";
        chains.Add(mix);
        return string.Join(";", chains);
    }

    private static string Seconds(double value) => value.ToString("0.###", CultureInfo.InvariantCulture);

    private async Task ExportFramesAsync(int width, int height, int fps, double start, double end, CancellationToken token)
    {
        var target = Path.Combine(_folder, SafeName(_scene.Name) + "-frames");
        Directory.CreateDirectory(target);
        var frames = Math.Max(1, (int)Math.Round((end - start) * fps));
        for (var index = 0; index < frames; index++)
        {
            token.ThrowIfCancellationRequested();
            var png = RenderFrame(width, height, start + index / (double)fps);
            await File.WriteAllBytesAsync(Path.Combine(target, $"frame-{index:0000}.png"), png, token);
            if (index % 3 == 0)
            {
                _progress.Value = index * 100.0 / frames;
                _status.Text = $"PNG: {index + 1} из {frames}…";
                await Dispatcher.UIThread.InvokeAsync(() => { }, DispatcherPriority.Background);
            }
        }
        _progress.Value = 100;
        _status.Text = $"Кадры сохранены в {target}. Установите FFmpeg рядом с exe, чтобы получать сразу MP4 со звуком.";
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

using Avalonia;
using Avalonia.Headless;
using Avalonia.Media;
using Avalonia.Media.Imaging;

namespace MotionStudio;

internal static class Program
{
    [STAThread]
    public static int Main(string[] args)
    {
        if (args.Length > 0 && args[0] == "--shot")
        {
            return Screenshots.Run(args.Length > 1 ? args[1] : "shots");
        }
        if (args.Length >= 3 && args[0] == "--render")
        {
            return Screenshots.RenderProject(args[1], args[2], args.Length > 3 ? double.Parse(args[3]) : 1.0);
        }
        BuildAvaloniaApp().StartWithClassicDesktopLifetime(args);
        return 0;
    }

    public static AppBuilder BuildAvaloniaApp() =>
        AppBuilder.Configure<App>()
            .UsePlatformDetect()
            .UseSkia()
            .WithInterFont()
            .With(new FontManagerOptions { DefaultFamilyName = "avares://Avalonia.Fonts.Inter/Assets#Inter" })
            .LogToTrace();
}

/// <summary>
/// Headless helpers: they render the real UI and the real scene painter to PNG files,
/// which is how the README screenshots are produced without a display.
/// </summary>
internal static class Screenshots
{
    private static void SetupHeadless()
    {
        AppBuilder.Configure<App>()
            .UseSkia()
            .UseHeadless(new AvaloniaHeadlessPlatformOptions { UseHeadlessDrawing = false })
            .WithInterFont()
            .With(new FontManagerOptions { DefaultFamilyName = "avares://Avalonia.Fonts.Inter/Assets#Inter" })
            .SetupWithoutStarting();
    }

    public static int Run(string directory)
    {
        SetupHeadless();
        Directory.CreateDirectory(directory);

        var home = new UI.MainWindow(demo: true);
        home.Show();
        Avalonia.Threading.Dispatcher.UIThread.RunJobs();
        Capture(home, Path.Combine(directory, "01-home.png"));

        var editor = new UI.MainWindow(demo: true);
        editor.Show();
        editor.OpenDemoProject();
        editor.ShowTimeline(2.4);
        Avalonia.Threading.Dispatcher.UIThread.RunJobs();
        Capture(editor, Path.Combine(directory, "02-editor.png"));

        var timeline = new UI.MainWindow(demo: true);
        timeline.Show();
        timeline.OpenDemoProject();
        timeline.ShowTimeline(5.2);
        Avalonia.Threading.Dispatcher.UIThread.RunJobs();
        Capture(timeline, Path.Combine(directory, "03-timeline.png"));
        return 0;
    }

    public static int RenderProject(string projectPath, string outputPath, double time)
    {
        SetupHeadless();
        var scene = Model.Scene.FromProjectText(File.ReadAllText(projectPath));
        var bitmap = new RenderTargetBitmap(new PixelSize(scene.Width, scene.Height), new Vector(96, 96));
        using (var context = bitmap.CreateDrawingContext())
        {
            Render.ScenePainter.Draw(context, scene, time);
        }
        using var stream = File.Create(outputPath);
        bitmap.Save(stream);
        return 0;
    }

    private static void Capture(UI.MainWindow window, string path)
    {
        var frame = window.CaptureRenderedFrame();
        if (frame is null)
        {
            Console.Error.WriteLine($"Could not capture {path}");
            return;
        }
        using var stream = File.Create(path);
        frame.Save(stream);
    }
}

using Avalonia.Controls;
using Avalonia.Media;
using MotionStudio.Data;
using MotionStudio.Model;

namespace MotionStudio.UI;

public sealed class MainWindow : Window
{
    private readonly ProjectStore _store;
    private EditorView? _editor;

    public MainWindow(bool demo = false)
    {
        Title = "MotionStudio 2.0.0-build";
        Width = 1280;
        Height = 820;
        MinWidth = 1040;
        MinHeight = 680;
        Background = new SolidColorBrush(Skin.Bg);
        _store = new ProjectStore(demo ? Path.Combine(Path.GetTempPath(), "motionstudio-demo") : null);
        ShowHome();
    }

    public void ShowHome()
    {
        _editor = null;
        var home = new HomeView(_store, OpenProject);
        Content = home;
        home.Refresh();
    }

    public void OpenProject(string id)
    {
        var scene = _store.Load(id);
        if (scene is null)
        {
            ShowHome();
            return;
        }
        OpenScene(scene);
    }

    public void OpenScene(Scene scene)
    {
        _editor = new EditorView(scene, _store, ShowHome);
        Content = _editor;
    }

    /// <summary>Opens the neon template, used by the headless screenshot mode.</summary>
    public void OpenDemoProject()
    {
        OpenScene(Templates.All()[0].Build());
    }

    public void ShowTimeline(double time = 2.4) => _editor?.ShowTimelineDemo(time);

    public void SeekDemo(double time) => _editor?.SeekDemo(time);
}

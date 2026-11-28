using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Platform.Storage;
using MotionStudio.Data;
using MotionStudio.Model;
using MotionStudio.Render;

namespace MotionStudio.UI;

/// <summary>Project browser: recent projects, built-in templates and JSON import.</summary>
public sealed class HomeView : UserControl
{
    private readonly ProjectStore _store;
    private readonly Action<string> _openProject;
    private readonly StackPanel _projectList = new() { Spacing = 10 };
    private readonly WrapPanel _templateList = new() { Orientation = Orientation.Horizontal };
    private readonly TextBlock _status = Skin.Text("", 11.5, Skin.MutedBrush, wrap: true);
    private readonly TextBlock _empty = Skin.Text(
        "Пока пусто. Создайте проект или начните с шаблона ниже — каждая сцена остаётся редактируемой.",
        13, Skin.MutedBrush, wrap: true);

    public HomeView(ProjectStore store, Action<string> openProject)
    {
        _store = store;
        _openProject = openProject;
        Content = new ScrollViewer { Content = BuildPage() };
        Refresh();
    }

    private Control BuildPage()
    {
        var content = new StackPanel
        {
            Margin = new Thickness(30, 26, 30, 30),
            Spacing = 18,
        };
        content.Children.Add(BuildHero());
        content.Children.Add(Header("Проекты", "Двойной щелчок или «Открыть»"));
        content.Children.Add(_projectList);
        content.Children.Add(_empty);
        content.Children.Add(Header("Шаблоны", "Готовые сцены с keyframe-анимацией"));
        content.Children.Add(new ScrollViewer
        {
            Content = _templateList,
            HorizontalScrollBarVisibility = Avalonia.Controls.Primitives.ScrollBarVisibility.Auto,
            VerticalScrollBarVisibility = Avalonia.Controls.Primitives.ScrollBarVisibility.Disabled,
        });
        content.Children.Add(_status);
        content.Children.Add(Skin.Text(
            "Проекты хранятся как JSON: один и тот же файл открывается и на Android, и на ПК. " +
            "Экспорт видео идёт через FFmpeg — кадры рисует нативный рендерер.",
            11, Skin.MutedBrush, wrap: true));
        return content;
    }

    private Control BuildHero()
    {
        var gradient = new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0, RelativeUnit.Relative),
            EndPoint = new RelativePoint(1, 1, RelativeUnit.Relative),
        };
        gradient.GradientStops.Add(new Avalonia.Media.GradientStop(Color.Parse("#1E2A57"), 0));
        gradient.GradientStops.Add(new Avalonia.Media.GradientStop(Color.Parse("#161D31"), 0.55));
        gradient.GradientStops.Add(new Avalonia.Media.GradientStop(Color.Parse("#101422"), 1));

        var pills = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        pills.Children.Add(Skin.Pill("v2.0.0-build", new SolidColorBrush(Color.Parse("#A9B8FF"))));
        pills.Children.Add(Skin.Pill("Kotlin · Android"));
        pills.Children.Add(Skin.Pill("C# · Windows"));
        pills.Children.Add(Skin.Pill("3D · звук"));
        pills.Children.Add(Skin.Pill("FFmpeg"));

        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, Margin = new Thickness(0, 6, 0, 0) };
        buttons.Children.Add(Skin.PrimaryButton("Новый проект", CreateProject));
        buttons.Children.Add(Skin.GhostButton("Импорт JSON", ImportJson));
        buttons.Children.Add(Skin.GhostButton("О программе", ShowAbout));

        var column = new StackPanel { Spacing = 10 };
        column.Children.Add(Skin.Text("MotionStudio", 34, Brushes.White, bold: true));
        column.Children.Add(Skin.Text("Нативный редактор motion-графики: сцены, keyframe-анимация, 3D-объекты, звук и экспорт MP4.",
            13.5, new SolidColorBrush(Color.Parse("#AEB9DA"))));
        column.Children.Add(pills);
        column.Children.Add(buttons);

        return new Border
        {
            Background = gradient,
            BorderBrush = new SolidColorBrush(Color.Parse("#2C3860")),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(24),
            Padding = new Thickness(26, 24),
            Child = column,
        };
    }

    private static Control Header(string title, string subtitle)
    {
        var column = new StackPanel { Spacing = 2 };
        column.Children.Add(Skin.Text(title, 18, bold: true));
        column.Children.Add(Skin.Text(subtitle, 11.5, Skin.MutedBrush));
        return new Grid
        {
            Margin = new Thickness(0, 8, 0, 0),
            Children = { column },
        };
    }

    /* --------------------------------------------------------------- actions */

    public void Refresh()
    {
        _projectList.Children.Clear();
        var entries = _store.Entries();
        _empty.IsVisible = entries.Count == 0;
        foreach (var entry in entries) _projectList.Children.Add(ProjectCard(entry));

        _templateList.Children.Clear();
        foreach (var template in Templates.All()) _templateList.Children.Add(TemplateCard(template));
    }

    private Control ProjectCard(ProjectStore.Entry entry)
    {
        var thumb = new Image
        {
            Source = Thumbnails.Render(entry.Scene, 240, 135, Math.Min(1.0, entry.Scene.Duration / 3)),
            Stretch = Stretch.UniformToFill,
            Width = 148,
            Height = 84,
        };
        var thumbBorder = new Border
        {
            CornerRadius = new CornerRadius(12),
            ClipToBounds = true,
            Background = Brushes.Black,
            Child = thumb,
        };

        var name = Skin.Text(entry.Name, 14.5, bold: true);
        var meta = Skin.Text(
            $"{entry.Scene.Layers.Count} слоёв · {entry.Scene.Duration:0.#} c · {entry.Scene.Width}×{entry.Scene.Height} · {entry.Scene.Fps} fps",
            11, Skin.MutedBrush);
        var animated = entry.Scene.Layers.Count(l => l.HasAnimation());
        var chips = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 6, Margin = new Thickness(0, 4, 0, 0) };
        chips.Children.Add(Skin.Pill($"{entry.Scene.Layers.Count} слоёв"));
        if (animated > 0) chips.Children.Add(Skin.Pill($"{animated} анимир.", Skin.AccentBrush));

        var info = new StackPanel { Spacing = 2, VerticalAlignment = VerticalAlignment.Center };
        info.Children.Add(name);
        info.Children.Add(meta);
        info.Children.Add(chips);

        var open = Skin.GhostButton("Открыть", () => _openProject(entry.Id), 12);
        var remove = Skin.GhostButton("✕", () => ConfirmDelete(entry), 12);
        remove.Foreground = new SolidColorBrush(Skin.Danger);
        var buttons = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 8,
            VerticalAlignment = VerticalAlignment.Center,
        };
        buttons.Children.Add(open);
        buttons.Children.Add(remove);

        var grid = new Grid
        {
            ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto"),
        };
        grid.Children.Add(thumbBorder);
        Grid.SetColumn(info, 1);
        info.Margin = new Thickness(16, 0, 16, 0);
        grid.Children.Add(info);
        Grid.SetColumn(buttons, 2);
        grid.Children.Add(buttons);

        var card = new Border
        {
            Background = Skin.SurfaceBrush,
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(16),
            Padding = new Thickness(12),
            Child = grid,
            Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
        };
        card.PointerPressed += (_, _) => _openProject(entry.Id);
        return card;
    }

    private void ConfirmDelete(ProjectStore.Entry entry)
    {
        _store.Delete(entry.Id);
        _status.Text = $"Удалён «{entry.Name}».";
        Refresh();
    }

    private Control TemplateCard(Templates.Template template)
    {
        var scene = template.Build();
        var preview = new Border
        {
            CornerRadius = new CornerRadius(12),
            ClipToBounds = true,
            Background = Brushes.Black,
            Child = new Image
            {
                Source = Thumbnails.Render(scene, 420, 236, 1.2),
                Stretch = Stretch.UniformToFill,
                Width = 232,
                Height = 130,
            },
        };
        var column = new StackPanel { Spacing = 4 };
        column.Children.Add(preview);
        column.Children.Add(Skin.Text(template.Title, 13.5, bold: true).Also(t => t.Margin = new Thickness(0, 8, 0, 0)));
        column.Children.Add(Skin.Text(template.Subtitle, 11, Skin.MutedBrush, wrap: true));

        var card = new Border
        {
            Background = Skin.SurfaceBrush,
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(16),
            Padding = new Thickness(10),
            Margin = new Thickness(0, 0, 12, 12),
            Width = 254,
            Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
            Child = column,
        };
        card.PointerPressed += (_, _) =>
        {
            var created = _store.CreateFrom(template.Build());
            _openProject(created.Id);
        };
        return card;
    }

    private async void CreateProject()
    {
        var owner = TopLevel.GetTopLevel(this) as Window;
        if (owner is null) return;

        var formats = new (string Title, string Subtitle, int Width, int Height)[]
        {
            ("16:9", "1920×1080 · YouTube", 1920, 1080),
            ("9:16", "1080×1920 · Reels", 1080, 1920),
            ("1:1", "1080×1080 · квадрат", 1080, 1080),
            ("4:3", "1440×1080 · классика", 1440, 1080),
        };
        var durations = new[] { 5.0, 8.0, 10.0, 15.0, 30.0 };
        var selected = 0;
        var cancelled = false;

        var dialog = new Window
        {
            Title = "Новый проект",
            Width = 660,
            Height = 520,
            CanResize = false,
            Background = new SolidColorBrush(Skin.Bg),
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
        };

        var nameBox = new TextBox { Text = "Новый проект", Margin = new Thickness(0, 4, 0, 12), Padding = new Thickness(9, 6) };
        var duration = new ComboBox
        {
            ItemsSource = durations.Select(d => $"{d:0} секунд").ToList(),
            SelectedIndex = 1,
            HorizontalAlignment = HorizontalAlignment.Stretch,
            Margin = new Thickness(0, 4, 0, 0),
        };

        var tiles = new WrapPanel { Orientation = Orientation.Horizontal };
        var tileButtons = new List<Button>();
        void Select(int index)
        {
            selected = index;
            for (var i = 0; i < tileButtons.Count; i++)
            {
                tileButtons[i].BorderBrush = i == selected ? Skin.AccentBrush : Skin.LineBrush;
                tileButtons[i].Background = new SolidColorBrush(i == selected ? Color.Parse("#1D2637") : Skin.Surface);
            }
        }
        for (var i = 0; i < formats.Length; i++)
        {
            var position = i;
            var format = formats[i];
            var column = new StackPanel { Spacing = 2 };
            column.Children.Add(new Border
            {
                Height = 86,
                CornerRadius = new CornerRadius(10),
                ClipToBounds = true,
                Child = new Image { Source = AspectPreview(format.Width, format.Height), Stretch = Stretch.UniformToFill },
            });
            column.Children.Add(Skin.Text(format.Title, 13, Skin.TextBrush, bold: true).Also(t => t.Margin = new Thickness(0, 8, 0, 0)));
            column.Children.Add(Skin.Text(format.Subtitle, 10, Skin.MutedBrush));
            var button = new Button
            {
                Content = column,
                Width = 146,
                Margin = new Thickness(0, 0, 8, 0),
                Padding = new Thickness(7),
                CornerRadius = new CornerRadius(12),
                BorderThickness = new Thickness(1),
                Background = new SolidColorBrush(Skin.Surface),
                BorderBrush = Skin.LineBrush,
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
            };
            button.Click += (_, _) => Select(position);
            tileButtons.Add(button);
            tiles.Children.Add(button);
        }
        Select(0);

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 10, Margin = new Thickness(0, 18, 0, 0) };
        actions.Children.Add(Skin.PrimaryButton("Создать", () => dialog.Close()));
        actions.Children.Add(Skin.GhostButton("Отмена", () => { cancelled = true; dialog.Close(); }));

        var panel = new StackPanel { Margin = new Thickness(22), Spacing = 3 };
        panel.Children.Add(Skin.Text("Новый проект", 19, bold: true));
        panel.Children.Add(Skin.Text("Разрешение выбирается один раз — потом его нельзя изменить ни в редакторе, ни при экспорте.",
            11.5, Skin.MutedBrush, wrap: true));
        panel.Children.Add(Skin.Text("Название", 11, Skin.MutedBrush).Also(t => t.Margin = new Thickness(0, 14, 0, 0)));
        panel.Children.Add(nameBox);
        panel.Children.Add(Skin.Text("Формат кадра", 11, Skin.MutedBrush));
        panel.Children.Add(tiles);
        panel.Children.Add(Skin.Text("Длительность (её всегда можно поменять)", 11, Skin.MutedBrush).Also(t => t.Margin = new Thickness(0, 12, 0, 0)));
        panel.Children.Add(duration);
        panel.Children.Add(actions);
        dialog.Content = new ScrollViewer { Content = panel };

        await dialog.ShowDialog(owner);
        if (cancelled) return;

        var chosen = formats[Math.Clamp(selected, 0, formats.Length - 1)];
        var scene = BuildStarterScene(
            string.IsNullOrWhiteSpace(nameBox.Text) ? "Новый проект" : nameBox.Text!.Trim(),
            chosen.Width,
            chosen.Height,
            durations[Math.Clamp(duration.SelectedIndex, 0, durations.Length - 1)]);
        var created = _store.CreateFrom(scene);
        _openProject(created.Id);
    }

    private static Bitmap AspectPreview(int width, int height)
    {
        var bitmap = new RenderTargetBitmap(new PixelSize(160, 100), new Vector(96, 96));
        using (var context = bitmap.CreateDrawingContext())
        {
            context.FillRectangle(new SolidColorBrush(Color.Parse("#07090E")), new Rect(0, 0, 160, 100));
            var scale = Math.Min(128.0 / width, 72.0 / height);
            var w = width * scale;
            var h = height * scale;
            var rect = new Rect((160 - w) / 2, (100 - h) / 2, w, h);
            context.DrawRectangle(
                new SolidColorBrush(Color.FromArgb(60, 110, 139, 255)),
                new Pen(new SolidColorBrush(Skin.Accent), 2),
                rect, 4, 4);
        }
        return bitmap;
    }

    private static Scene BuildStarterScene(string name, int width, int height, double seconds)
    {
        var scene = Scene.Create(name, width, height, seconds, 60);
        scene.BackgroundGradient = new Gradient
        {
            Type = "linear",
            Angle = 120,
            Stops = { new MotionStudio.Model.GradientStop { C = "#131B36", O = 0 }, new MotionStudio.Model.GradientStop { C = "#080A12", O = 1 } },
        };
        var title = Layer.Create("text");
        title.Name = "Title";
        title.Text = "YOUR TITLE";
        title.X = 960;
        title.Y = 540;
        title.FontSize = 160;
        title.Fill = "#FFFFFF";
        title.LetterSpacing = 6;
        title.GlowColor = "#5B8CFF";
        title.GlowSize = 26;
        title.SetKeyframe("opacity", 0, 0, "easeOutCubic");
        title.SetKeyframe("opacity", 0.8, 1, "easeOutCubic");
        title.SetKeyframe("scaleX", 0, 0.92, "easeOutBack");
        title.SetKeyframe("scaleX", 0.9, 1, "easeOutBack");
        title.SetKeyframe("scaleY", 0, 0.92, "easeOutBack");
        title.SetKeyframe("scaleY", 0.9, 1, "easeOutBack");
        scene.Add(title);
        return scene;
    }

    private async void ImportJson()
    {
        try
        {
            var top = TopLevel.GetTopLevel(this);
            if (top is null) return;
            var files = await top.StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions
            {
                Title = "Открыть файл проекта MotionStudio",
                AllowMultiple = false,
                FileTypeFilter = new[] { new FilePickerFileType("MotionStudio project") { Patterns = new[] { "*.json" } } },
            });
            if (files.Count == 0) return;
            await using var stream = await files[0].OpenReadAsync();
            using var reader = new StreamReader(stream);
            var text = await reader.ReadToEndAsync();
            var scene = _store.Import(text);
            _status.Text = $"Импортирован «{scene.Name}».";
            Refresh();
            _openProject(scene.Id);
        }
        catch (Exception error)
        {
            _status.Text = "Не удалось прочитать файл: " + error.Message;
        }
    }

    private void ShowAbout()
    {
        var panel = new StackPanel { Spacing = 8, Margin = new Thickness(24), Width = 420 };
        panel.Children.Add(Skin.Text("MotionStudio 2.0.0-build", 20, bold: true));
        panel.Children.Add(Skin.Text(
            "Нативный редактор motion-графики.\n\n" +
            "• Android-версия написана на Kotlin: Canvas-рендер, свой таймлайн и инспектор, экспорт через FFmpeg.\n" +
            "• ПК-версия написана на C# (Avalonia) и использует тот же формат проекта.\n" +
            "• Папка проекта: звуки и картинки, которые можно ставить на таймлайн много раз.\n" +
            "• 3D-объекты и 3D-камера в одном таймлайне с плоскими слоями.\n" +
            "• Звук попадает в MP4, разрешение фиксируется при создании проекта.\n\n" +
            "Версия 2.0.0-build.", 12.5, wrap: true));
        panel.Children.Add(Skin.GhostButton("Закрыть", () => (panel.Parent as Window)?.Close()));
        var window = new Window
        {
            Title = "О программе",
            Width = 500,
            Height = 360,
            Background = new SolidColorBrush(Skin.Bg),
            Content = panel,
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
        };
        var owner = TopLevel.GetTopLevel(this) as Window;
        if (owner is not null) _ = window.ShowDialog(owner);
        else window.Show();
    }
}

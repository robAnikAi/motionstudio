using System.Diagnostics;
using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Media.Imaging;
using Avalonia.Platform.Storage;
using Avalonia.Threading;
using MotionStudio.Data;
using MotionStudio.Export;
using MotionStudio.Model;
using MotionStudio.Render;

namespace MotionStudio.UI;

/// <summary>Desktop editor: layers and media on the left, stage in the middle, inspector right, timeline below.</summary>
public sealed class EditorView : UserControl
{
    private readonly Scene _scene;
    private readonly ProjectStore _store;
    private readonly Action _back;

    private readonly StageControl _stage = new();
    private readonly TimelineControl _timeline = new();
    private readonly StackPanel _layers = new() { Spacing = 5 };
    private readonly StackPanel _media = new() { Spacing = 6 };
    private readonly StackPanel _inspector = new() { Spacing = 2 };
    private readonly TextBlock _title = Skin.Text("", 15.5, bold: true);
    private readonly TextBlock _subtitle = Skin.Text("", 11, Skin.MutedBrush);
    private readonly TextBlock _timeLabel = Skin.Text("00:00.0 / 00:00.0", 11.5, Skin.MutedBrush);
    private readonly TextBlock _frameLabel = Skin.Text("", 11, Skin.MutedBrush);
    private readonly Button _playButton;
    private readonly DispatcherTimer _timer;

    private double _time;
    private bool _playing;
    private string? _selectedId;

    public EditorView(Scene scene, ProjectStore store, Action back)
    {
        _scene = scene;
        _store = store;
        _back = back;
        _selectedId = scene.Layers.LastOrDefault()?.Id;

        _playButton = Skin.PrimaryButton("▶", TogglePlayback, 15);
        _playButton.Width = 46;
        _playButton.Height = 40;

        _timer = new DispatcherTimer(TimeSpan.FromMilliseconds(16), DispatcherPriority.Render, (_, _) => Tick());

        _stage.Time = _time;
        _stage.SelectedId = _selectedId;
        _timeline.Seek += Seek;
        _timeline.RowSelected += row => SelectLayer(row.LayerId);
        _timeline.KeyframeTapped += (row, key) =>
        {
            SelectLayer(row.LayerId);
            Seek(key);
        };
        _stage.LayerTouched += layer =>
        {
            _selectedId = layer?.Id;
            _stage.SelectedId = _selectedId;
            RefreshLayers();
            RefreshInspector();
            RefreshTimeline();
        };
        _stage.LayerDragged += _ =>
        {
            RefreshInspector();
            RefreshTimeline();
        };

        Content = BuildLayout();
        RefreshAll();
    }

    /* ---------------------------------------------------------------- layout */

    private Control BuildLayout()
    {
        var root = new Grid { RowDefinitions = new RowDefinitions("64,*,256") };
        root.Children.Add(BuildTopBar());

        var content = new Grid { ColumnDefinitions = new ColumnDefinitions("296,*,338") };
        Grid.SetRow(content, 1);
        content.Children.Add(BuildLeftPanel());

        var center = BuildStageColumn();
        Grid.SetColumn(center, 1);
        content.Children.Add(center);

        var inspector = BuildInspectorPanel();
        Grid.SetColumn(inspector, 2);
        content.Children.Add(inspector);
        root.Children.Add(content);

        var timeline = new Border
        {
            Background = new SolidColorBrush(Skin.SurfaceAlt),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(0, 1, 0, 0),
            Child = new ScrollViewer
            {
                Content = _timeline,
                VerticalScrollBarVisibility = Avalonia.Controls.Primitives.ScrollBarVisibility.Auto,
                HorizontalScrollBarVisibility = Avalonia.Controls.Primitives.ScrollBarVisibility.Disabled,
            },
        };
        Grid.SetRow(timeline, 2);
        root.Children.Add(timeline);
        return root;
    }

    private Control BuildTopBar()
    {
        var titleColumn = new StackPanel { Spacing = 1, VerticalAlignment = VerticalAlignment.Center };
        titleColumn.Children.Add(_title);
        titleColumn.Children.Add(_subtitle);

        var right = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 10,
            VerticalAlignment = VerticalAlignment.Center,
        };
        right.Children.Add(Skin.Pill($"{_scene.Width}×{_scene.Height} · фикс."));
        right.Children.Add(Skin.GhostButton("Сохранить", () => { Save(); Flash("Сохранено"); }, 12));
        right.Children.Add(Skin.PrimaryButton("Экспорт видео", Export, 12.5));

        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        var back = Skin.GhostButton("← Проекты", Back, 12);
        back.Margin = new Thickness(0, 0, 16, 0);
        grid.Children.Add(back);
        Grid.SetColumn(titleColumn, 1);
        grid.Children.Add(titleColumn);
        Grid.SetColumn(right, 2);
        grid.Children.Add(right);

        return new Border
        {
            Background = new SolidColorBrush(Skin.BgSoft),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(0, 0, 0, 1),
            Padding = new Thickness(16, 0),
            Child = grid,
        };
    }

    private Control BuildLeftPanel()
    {
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        header.Children.Add(Skin.Text("Слои", 13.5, bold: true));
        var addButton = Skin.GhostButton("+ Слой", () => _ = ShowAddLayerAsync(), 11.5);
        addButton.Padding = new Thickness(10, 4);
        Grid.SetColumn(addButton, 1);
        header.Children.Add(addButton);

        var footer = new Grid { ColumnDefinitions = new ColumnDefinitions("*,*"), Margin = new Thickness(0, 6, 0, 0) };
        var duplicate = Skin.GhostButton("Копия", DuplicateLayer, 11.5);
        var remove = Skin.GhostButton("Удалить", DeleteLayer, 11.5);
        remove.Foreground = new SolidColorBrush(Skin.Danger);
        remove.Margin = new Thickness(6, 0, 0, 0);
        footer.Children.Add(duplicate);
        Grid.SetColumn(remove, 1);
        footer.Children.Add(remove);

        var layersLayout = new Grid { RowDefinitions = new RowDefinitions("Auto,*,Auto"), Margin = new Thickness(12, 12, 12, 8) };
        layersLayout.Children.Add(header);
        var layerScroll = new ScrollViewer { Content = _layers, Margin = new Thickness(0, 8, 0, 0) };
        Grid.SetRow(layerScroll, 1);
        layersLayout.Children.Add(layerScroll);
        Grid.SetRow(footer, 2);
        layersLayout.Children.Add(footer);

        var mediaPanel = BuildMediaPanel();

        var left = new Grid { RowDefinitions = new RowDefinitions("*,Auto") };
        left.Children.Add(new Border
        {
            Background = new SolidColorBrush(Skin.SurfaceAlt),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(0, 0, 1, 0),
            Child = layersLayout,
        });
        Grid.SetRow(mediaPanel, 1);
        left.Children.Add(mediaPanel);
        return left;
    }

    private Control BuildMediaPanel()
    {
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto,Auto") };
        header.Children.Add(Skin.Text("Медиа проекта", 12.5, bold: true));
        var sound = Skin.GhostButton("♪ Звук", () => _ = ImportAssetAsync("audio"), 10.5);
        sound.Padding = new Thickness(8, 4);
        sound.Margin = new Thickness(4, 0, 0, 0);
        Grid.SetColumn(sound, 1);
        header.Children.Add(sound);
        var picture = Skin.GhostButton("▣ Фото", () => _ = ImportAssetAsync("image"), 10.5);
        picture.Padding = new Thickness(8, 4);
        picture.Margin = new Thickness(4, 0, 0, 0);
        Grid.SetColumn(picture, 2);
        header.Children.Add(picture);

        var layout = new Grid { RowDefinitions = new RowDefinitions("Auto,Auto"), Margin = new Thickness(12, 10, 12, 10) };
        layout.Children.Add(header);
        var scroll = new ScrollViewer
        {
            Content = _media,
            MaxHeight = 140,
            Margin = new Thickness(0, 8, 0, 0),
        };
        Grid.SetRow(scroll, 1);
        layout.Children.Add(scroll);

        return new Border
        {
            Background = new SolidColorBrush(Color.Parse("#0D1118")),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(0, 1, 1, 0),
            Child = layout,
        };
    }

    private Control BuildStageColumn()
    {
        var stageBorder = new Border
        {
            Background = new SolidColorBrush(Color.Parse("#07090E")),
            CornerRadius = new CornerRadius(16),
            ClipToBounds = true,
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            Margin = new Thickness(16, 16, 16, 10),
            Child = _stage,
        };

        var transport = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 8,
            HorizontalAlignment = HorizontalAlignment.Center,
            Margin = new Thickness(0, 0, 0, 12),
        };
        transport.Children.Add(Skin.GhostButton("«", () => Seek(0), 13));
        transport.Children.Add(Skin.GhostButton("‹", () => Seek(_time - 1.0 / _scene.Fps), 12));
        transport.Children.Add(_playButton);
        transport.Children.Add(Skin.GhostButton("›", () => Seek(_time + 1.0 / _scene.Fps), 12));
        transport.Children.Add(Skin.GhostButton("»", () => Seek(_scene.Duration), 13));
        _timeLabel.Margin = new Thickness(10, 0, 10, 0);
        _timeLabel.VerticalAlignment = VerticalAlignment.Center;
        transport.Children.Add(_timeLabel);
        transport.Children.Add(Skin.GhostButton("◆ Ключ", AddKeyframes, 11.5));
        _frameLabel.Margin = new Thickness(10, 0, 0, 0);
        _frameLabel.VerticalAlignment = VerticalAlignment.Center;
        transport.Children.Add(_frameLabel);

        var grid = new Grid { RowDefinitions = new RowDefinitions("*,Auto") };
        grid.Children.Add(stageBorder);
        Grid.SetRow(transport, 1);
        grid.Children.Add(transport);
        return grid;
    }

    private Control BuildInspectorPanel()
    {
        var header = new StackPanel { Spacing = 1 };
        header.Children.Add(Skin.Text("Свойства", 13.5, bold: true));
        header.Children.Add(Skin.Text("Выберите слой на сцене или в списке", 10.5, Skin.MutedBrush));

        var layout = new Grid { RowDefinitions = new RowDefinitions("Auto,*"), Margin = new Thickness(14) };
        layout.Children.Add(header);
        var scroll = new ScrollViewer { Content = _inspector, Margin = new Thickness(0, 8, 0, 0) };
        Grid.SetRow(scroll, 1);
        layout.Children.Add(scroll);

        return new Border
        {
            Background = new SolidColorBrush(Skin.SurfaceAlt),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1, 0, 0, 0),
            Child = layout,
        };
    }

    /* --------------------------------------------------------------- refresh */

    public void RefreshAll()
    {
        var media = _scene.Assets.Count == 0 ? "" : $" · {_scene.Assets.Count} файлов";
        var threeD = Scene3D.Has3D(_scene) ? " · 3D" : "";
        _title.Text = _scene.Name;
        _subtitle.Text = $"{_scene.Layers.Count} слоёв · {_scene.Width}×{_scene.Height} · {_scene.Fps} fps · {_scene.Duration:0.#} c{media}{threeD}";
        _timeline.Duration = _scene.Duration;
        _stage.Scene = _scene;
        _stage.SelectedId = _selectedId;
        RefreshLayers();
        RefreshMedia();
        RefreshInspector();
        RefreshTimeline();
        Sync();
    }

    private void RefreshLayers()
    {
        _layers.Children.Clear();
        if (_scene.Layers.Count == 0)
        {
            _layers.Children.Add(Skin.Text("Слоёв нет — нажмите «+ Слой».", 11.5, Skin.MutedBrush, wrap: true));
            return;
        }
        // Front-most layer first, like every other timeline editor.
        foreach (var (layer, depth) in _scene.OrderedLayers().Reverse())
        {
            _layers.Children.Add(LayerRow(layer, depth));
        }
    }

    private Control LayerRow(Layer layer, int depth)
    {
        var selected = layer.Id == _selectedId;
        var glyph = new Border
        {
            Width = 26,
            Height = 26,
            CornerRadius = new CornerRadius(8),
            Background = new SolidColorBrush(Color.FromArgb(40, Skin.Accent.R, Skin.Accent.G, Skin.Accent.B)),
            Child = Skin.Text(GlyphFor(layer), 12, Skin.AccentBrush, align: TextAlignment.Center),
        };

        var name = Skin.Text(layer.Name, 12.5, selected ? Skin.TextBrush : new SolidColorBrush(Color.Parse("#C7CEDF")), bold: selected);
        var keys = layer.Tracks.Values.Sum(list => list.Count);
        var meta = Skin.Text(
            keys > 0 ? $"{MetaFor(layer)} · ◆ {keys}" : MetaFor(layer), 10, Skin.MutedBrush);
        var info = new StackPanel { Spacing = 0, Margin = new Thickness(7, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
        info.Children.Add(name);
        info.Children.Add(meta);

        var up = TinyButton("↑", () => MoveLayer(layer, 1));
        var down = TinyButton("↓", () => MoveLayer(layer, -1));
        var eye = new Button
        {
            Content = layer.Visible ? "●" : "○",
            FontSize = 12.5,
            Width = 24,
            Height = 24,
            Padding = new Thickness(0),
            Background = Brushes.Transparent,
            BorderThickness = new Thickness(0),
            Foreground = layer.Visible ? Skin.AccentBrush : Skin.MutedBrush,
        };
        eye.Click += (_, _) =>
        {
            layer.Visible = !layer.Visible;
            Save();
            RefreshAll();
        };

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 0 };
        actions.Children.Add(up);
        actions.Children.Add(down);
        actions.Children.Add(eye);

        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        if (depth > 0) grid.Margin = new Thickness(depth * 14, 0, 0, 0);
        grid.Children.Add(glyph);
        Grid.SetColumn(info, 1);
        grid.Children.Add(info);
        Grid.SetColumn(actions, 2);
        grid.Children.Add(actions);

        var border = new Border
        {
            Background = selected ? new SolidColorBrush(Color.Parse("#1D2637")) : Brushes.Transparent,
            BorderBrush = selected ? Skin.AccentBrush : Brushes.Transparent,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(6),
            Child = grid,
            Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
        };
        border.PointerPressed += (_, _) => SelectLayer(layer.Id);
        return border;
    }

    private Control TinyButton(string text, Action click)
    {
        var button = new Button
        {
            Content = text,
            FontSize = 10.5,
            Width = 20,
            Height = 24,
            Padding = new Thickness(0),
            Background = Brushes.Transparent,
            BorderThickness = new Thickness(0),
            Foreground = Skin.MutedBrush,
        };
        button.Click += (_, _) => click();
        return button;
    }

    private void RefreshMedia()
    {
        _media.Children.Clear();
        if (_scene.Assets.Count == 0)
        {
            _media.Children.Add(Skin.Text(
                "Папка проекта пуста. Добавьте звук или картинку — файл скопируется в проект.",
                10.5, Skin.MutedBrush, wrap: true));
            return;
        }
        foreach (var asset in _scene.Assets) _media.Children.Add(MediaRow(asset));
    }

    private Control MediaRow(Asset asset)
    {
        Control preview;
        if (asset.Kind == "image" && MediaStore.Image(_scene, asset) is { } bitmap)
        {
            preview = new Border
            {
                Width = 54,
                Height = 34,
                CornerRadius = new CornerRadius(7),
                ClipToBounds = true,
                Child = new Image { Source = bitmap, Stretch = Stretch.UniformToFill },
            };
        }
        else
        {
            preview = new Border
            {
                Width = 54,
                Height = 34,
                CornerRadius = new CornerRadius(7),
                Background = new SolidColorBrush(Color.Parse("#0B0F17")),
                Child = Skin.Text("♪", 15, Skin.AccentBrush, align: TextAlignment.Center),
            };
        }

        var info = new StackPanel { Spacing = 0, Margin = new Thickness(7, 0, 4, 0), VerticalAlignment = VerticalAlignment.Center };
        info.Children.Add(Skin.Text(asset.Name, 11.5, Skin.TextBrush));
        var meta = asset.Kind == "audio"
            ? (asset.Duration > 0.05 ? $"звук · {asset.Duration:0.0} c" : "звук")
            : $"картинка · {asset.Width}×{asset.Height}";
        info.Children.Add(Skin.Text(meta, 9.5, Skin.MutedBrush));

        var add = TinyButton("＋", () => AddAssetLayer(asset));
        var play = TinyButton("▶", () => OpenInPlayer(asset));
        var remove = TinyButton("✕", () => _ = RemoveAssetAsync(asset));

        var actions = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 0, VerticalAlignment = VerticalAlignment.Center };
        actions.Children.Add(add);
        actions.Children.Add(play);
        actions.Children.Add(remove);

        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        grid.Children.Add(preview);
        Grid.SetColumn(info, 1);
        grid.Children.Add(info);
        Grid.SetColumn(actions, 2);
        grid.Children.Add(actions);

        return new Border
        {
            Background = new SolidColorBrush(Skin.Surface),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(9),
            Padding = new Thickness(5),
            Child = grid,
        };
    }

    private void RefreshInspector()
    {
        _inspector.Children.Clear();
        var layer = _scene.FindLayer(_selectedId);
        if (layer is null) BuildSceneInspector();
        else BuildLayerInspector(layer);
    }

    private void BuildSceneInspector()
    {
        _inspector.Children.Add(SectionTitle("Сцена"));
        _inspector.Children.Add(TextField("Название", _scene.Name, value =>
        {
            _scene.Name = value;
            _title.Text = value;
            Save();
        }));
        _inspector.Children.Add(SliderRow("Длительность, с", 1, 600, _scene.Duration, value =>
        {
            _scene.Duration = value;
            _timeline.Duration = value;
            if (_time > value) _time = value;
            Save();
        }));
        _inspector.Children.Add(ChoiceRow("Кадры в секунду", $"{_scene.Fps} fps", () =>
        {
            _scene.Fps = _scene.Fps switch { 24 => 30, 30 => 60, _ => 24 };
            RefreshAll();
            Save();
        }));
        _inspector.Children.Add(InfoRow("Формат кадра", $"{_scene.Width}×{_scene.Height} · фикс."));
        _inspector.Children.Add(Hint("Разрешение выбирается один раз при создании проекта: ни в редакторе, ни при экспорте его нельзя изменить."));
        _inspector.Children.Add(ColorRow("Цвет фона", _scene.BackgroundGradient is null ? _scene.Background : "#0B1430", color =>
        {
            _scene.Background = color;
            _scene.BackgroundGradient = null;
            RefreshAll();
            Save();
        }));
        _inspector.Children.Add(ChoiceRow("Градиент фона", _scene.BackgroundGradient is null ? "нет" : "есть", () =>
        {
            _scene.BackgroundGradient = _scene.BackgroundGradient is null
                ? new Gradient
                {
                    Type = "linear", Angle = 120,
                    Stops =
                    {
                        new MotionStudio.Model.GradientStop { C = "#131B36", O = 0 },
                        new MotionStudio.Model.GradientStop { C = "#080A12", O = 1 },
                    },
                }
                : null;
            RefreshAll();
            Save();
        }));

        _inspector.Children.Add(SectionTitle("3D"));
        _inspector.Children.Add(Skin.GhostButton(
            _scene.Layers.Any(l => l.Type == "camera3d") ? "Выбрать 3D камеру" : "Добавить 3D камеру",
            Add3DCamera));
        var row = new Grid { ColumnDefinitions = new ColumnDefinitions("*,*,*"), Margin = new Thickness(0, 6, 0, 0) };
        var cube = Skin.GhostButton("Куб", () => AddLayer("cube"), 11);
        var sphere = Skin.GhostButton("Сфера", () => AddLayer("sphere"), 11);
        var plane = Skin.GhostButton("Плоскость", () => AddLayer("plane"), 11);
        sphere.Margin = new Thickness(5, 0, 5, 0);
        row.Children.Add(cube);
        Grid.SetColumn(sphere, 1);
        row.Children.Add(sphere);
        Grid.SetColumn(plane, 2);
        row.Children.Add(plane);
        _inspector.Children.Add(row);

        _inspector.Children.Add(SectionTitle("Медиа"));
        _inspector.Children.Add(Hint("Звуки и картинки лежат в папке проекта и доступны слева, в блоке «Медиа проекта»."));
        _inspector.Children.Add(Hint("Выберите слой, чтобы править его свойства. Ключи ставятся кнопкой ◆ в текущей позиции плейхеда."));
    }

    private void BuildLayerInspector(Layer layer)
    {
        _inspector.Children.Add(SectionTitle($"{layer.Name} · {layer.Type}"));
        _inspector.Children.Add(TextField("Имя слоя", layer.Name, value =>
        {
            layer.Name = value;
            RefreshLayers();
            Save();
        }));

        switch (layer.Type)
        {
            case "audio":
                BuildAudioInspector(layer);
                break;
            case "camera3d":
                BuildCameraInspector(layer);
                break;
            case "image":
                BuildImageInspector(layer);
                break;
            default:
                BuildVisualInspector(layer);
                break;
        }

        _inspector.Children.Add(SectionTitle("Анимация"));
        _inspector.Children.Add(NumericRow(layer, "opacity", "Прозрачность", 0, 1, 2));
        if (!Scene3D.Is3D(layer))
        {
            _inspector.Children.Add(NumericRow(layer, "rotation", "Поворот", -360, 360, 0, "°"));
            _inspector.Children.Add(NumericRow(layer, "scaleX", "Масштаб X", 0, 4, 2));
            _inspector.Children.Add(NumericRow(layer, "scaleY", "Масштаб Y", 0, 4, 2));
        }
        _inspector.Children.Add(NumericRow(layer, "glowSize", "Свечение", 0, 200, 0, " px"));

        _inspector.Children.Add(SectionTitle("Тайминг"));
        _inspector.Children.Add(TimingRow(layer));
        _inspector.Children.Add(Hint("◆ добавляет или снимает ключ. При включённой дорожке изменение значения пишется в ключ."));
        _inspector.Children.Add(Skin.GhostButton("Сбросить анимацию слоя", () =>
        {
            layer.Tracks.Clear();
            RefreshAll();
            Save();
        }));
    }

    private void BuildVisualInspector(Layer layer)
    {
        _inspector.Children.Add(NumericRow(layer, "w", "Ширина", 0, _scene.Width * 1.5));
        _inspector.Children.Add(NumericRow(layer, "h", "Высота", 0, _scene.Height * 1.5));

        if (Scene3D.Is3D(layer))
        {
            _inspector.Children.Add(SectionTitle("3D"));
            _inspector.Children.Add(NumericRow(layer, "x", "Позиция X", -_scene.Width, _scene.Width));
            _inspector.Children.Add(NumericRow(layer, "y", "Позиция Y", -_scene.Height, _scene.Height));
            _inspector.Children.Add(NumericRow(layer, "z", "Глубина Z", -4000, 4000));
            _inspector.Children.Add(NumericRow(layer, "rx", "Поворот X", -180, 180, 0, "°"));
            _inspector.Children.Add(NumericRow(layer, "ry", "Поворот Y", -180, 180, 0, "°"));
            _inspector.Children.Add(NumericRow(layer, "rz", "Поворот Z", -180, 180, 0, "°"));
            _inspector.Children.Add(NumericRow(layer, "scaleX", "Размер", 0.05, 4, 2));
            _inspector.Children.Add(ColorRow("Заливка", layer.Fill ?? "#7C8BFF", color => { layer.Fill = color; RefreshAll(); Save(); }));
            _inspector.Children.Add(Hint("3D-объект живёт в мировых координатах: 0,0 — центр кадра. Глубину Z и повороты можно анимировать ключами."));
            return;
        }

        switch (layer.Type)
        {
            case "text":
                _inspector.Children.Add(MultilineField("Текст", layer.Text, value =>
                {
                    layer.Text = value;
                    _stage.InvalidateVisual();
                    Save();
                }));
                _inspector.Children.Add(NumericRow(layer, "fontSize", "Размер шрифта", 6, 400, 0, " px"));
                _inspector.Children.Add(NumericRow(layer, "letterSpacing", "Трекинг", -10, 120, 0, " px"));
                _inspector.Children.Add(NumericRow(layer, "lineHeight", "Интерлиньяж", 0.6, 2.5, 2));
                _inspector.Children.Add(ChoiceRow("Выравнивание", layer.Align, () =>
                {
                    layer.Align = layer.Align switch { "center" => "left", "left" => "right", _ => "center" };
                    RefreshInspector();
                    _stage.InvalidateVisual();
                    Save();
                }));
                _inspector.Children.Add(ColorRow("Цвет текста", layer.Fill ?? "#FFFFFF", color => { layer.Fill = color; RefreshAll(); Save(); }));
                break;
            case "line":
                _inspector.Children.Add(ColorRow("Цвет линии", layer.Stroke ?? "#FFFFFF", color => { layer.Stroke = color; RefreshAll(); Save(); }));
                _inspector.Children.Add(NumericRow(layer, "strokeWidth", "Толщина", 0.5, 60, 1, " px"));
                _inspector.Children.Add(NumericRow(layer, "trimEnd", "Обрезка", 0, 1, 2));
                break;
            case "particles":
                _inspector.Children.Add(NumericRow(layer, "particleSpeed", "Скорость", 0, 300));
                _inspector.Children.Add(ColorRow("Цвет частиц", layer.Fill ?? "#8AB4FF", color => { layer.Fill = color; RefreshAll(); Save(); }));
                _inspector.Children.Add(NumericRow(layer, "glowSize", "Свечение", 0, 120, 0, " px"));
                _inspector.Children.Add(ChoiceRow("Форма", layer.ParticleShape, () =>
                {
                    layer.ParticleShape = layer.ParticleShape switch { "circle" => "square", "square" => "line", _ => "circle" };
                    RefreshInspector();
                    _stage.InvalidateVisual();
                    Save();
                }));
                break;
            default:
                _inspector.Children.Add(ColorRow("Заливка", layer.Fill ?? "#7C8BFF", color => { layer.Fill = color; RefreshAll(); Save(); }));
                _inspector.Children.Add(NumericRow(layer, "radius", "Скругление", 0, 400, 0, " px"));
                _inspector.Children.Add(ColorRow("Обводка", layer.Stroke ?? "#6E8BFF", color => { layer.Stroke = color; RefreshAll(); Save(); }));
                _inspector.Children.Add(NumericRow(layer, "strokeWidth", "Толщина обводки", 0, 40, 1, " px"));
                break;
        }
    }

    private void BuildAudioInspector(Layer layer)
    {
        var asset = _scene.AssetFor(layer);
        _inspector.Children.Add(Skin.GhostButton($"Файл: {asset?.Name ?? "не выбран"}",
            () => _ = ImportAssetAsync("audio", asset is null ? layer : null)));
        if (asset is not null)
        {
            _inspector.Children.Add(Skin.GhostButton("▶ Открыть в проигрывателе", () => OpenInPlayer(asset)));
        }
        _inspector.Children.Add(NumericRow(layer, "volume", "Громкость", 0, 1, 2));
        _inspector.Children.Add(NumericRow(layer, "fadeIn", "Плавное начало", 0, 5, 1, " c"));
        _inspector.Children.Add(NumericRow(layer, "fadeOut", "Плавный конец", 0, 5, 1, " c"));
        var (start, end) = _scene.AudioRange(layer);
        _inspector.Children.Add(InfoRow("Звучит", $"{start:0.0} – {end:0.0} c"));
        _inspector.Children.Add(Hint("Звук попадает в экспортированный MP4 вместе с видео (FFmpeg микширует все звуковые слои)."));
    }

    private void BuildImageInspector(Layer layer)
    {
        var asset = _scene.AssetFor(layer);
        _inspector.Children.Add(Skin.GhostButton($"Картинка: {asset?.Name ?? "не выбрана"}",
            () => _ = ImportAssetAsync("image", layer.AssetId is null ? layer : null)));
        if (asset is not null)
        {
            _inspector.Children.Add(Skin.GhostButton("Подогнать под кадр", () =>
            {
                FitImage(layer, asset);
                RefreshAll();
                Save();
            }));
        }
        _inspector.Children.Add(NumericRow(layer, "w", "Ширина", 20, _scene.Width * 1.5));
        _inspector.Children.Add(NumericRow(layer, "h", "Высота", 20, _scene.Height * 1.5));
        _inspector.Children.Add(NumericRow(layer, "radius", "Скругление", 0, 400, 0, " px"));
    }

    private void BuildCameraInspector(Layer layer)
    {
        _inspector.Children.Add(Hint("Камера определяет, откуда видно 3D-объекты. Двигайте её и вращайте — или анимируйте ключами."));
        _inspector.Children.Add(NumericRow(layer, "x", "Позиция X", -4000, 4000));
        _inspector.Children.Add(NumericRow(layer, "y", "Позиция Y", -4000, 4000));
        _inspector.Children.Add(NumericRow(layer, "z", "Позиция Z", -6000, 6000));
        _inspector.Children.Add(NumericRow(layer, "rx", "Поворот X", -180, 180, 0, "°"));
        _inspector.Children.Add(NumericRow(layer, "ry", "Поворот Y", -180, 180, 0, "°"));
        _inspector.Children.Add(NumericRow(layer, "rz", "Поворот Z", -180, 180, 0, "°"));
        _inspector.Children.Add(NumericRow(layer, "fov", "Угол обзора", 12, 120, 0, "°"));
        _inspector.Children.Add(Skin.GhostButton("Сбросить камеру", () =>
        {
            layer.X = 0;
            layer.Y = 0;
            layer.Z = -Math.Max(_scene.Width, _scene.Height) * 1.3;
            layer.Rx = 0;
            layer.Ry = 0;
            layer.Rz = 0;
            layer.Fov = 55;
            layer.Tracks.Clear();
            RefreshAll();
            Save();
        }));
        _inspector.Children.Add(Skin.GhostButton("Добавить 3D куб", () => AddLayer("cube")));
    }

    private Control TimingRow(Layer layer)
    {
        var inBox = new TextBox
        {
            Text = layer.InTime.ToString("0.0", CultureInfo.InvariantCulture),
            Width = 64,
            Padding = new Thickness(6, 3),
        };
        var outBox = new TextBox
        {
            Text = layer.OutTime?.ToString("0.0", CultureInfo.InvariantCulture) ?? "",
            Width = 64,
            Padding = new Thickness(6, 3),
            Watermark = "конец",
        };
        void Apply()
        {
            if (double.TryParse(inBox.Text, NumberStyles.Float, CultureInfo.InvariantCulture, out var startValue))
            {
                layer.InTime = Math.Max(0, startValue);
            }
            layer.OutTime = double.TryParse(outBox.Text, NumberStyles.Float, CultureInfo.InvariantCulture, out var endValue)
                ? endValue
                : null;
            Save();
            RefreshAll();
        }
        inBox.LostFocus += (_, _) => Apply();
        outBox.LostFocus += (_, _) => Apply();

        var row = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,Auto,*,Auto"), Margin = new Thickness(0, 4, 0, 0) };
        row.Children.Add(Skin.Text("с", 10.5, Skin.MutedBrush));
        Grid.SetColumn(inBox, 1);
        inBox.Margin = new Thickness(5, 0, 10, 0);
        row.Children.Add(inBox);
        Grid.SetColumn(outBox, 2);
        outBox.HorizontalAlignment = HorizontalAlignment.Right;
        row.Children.Add(outBox);
        var endLabel = Skin.Text("по", 10.5, Skin.MutedBrush);
        Grid.SetColumn(endLabel, 3);
        row.Children.Add(endLabel);
        return row;
    }

    private void FitImage(Layer layer, Asset asset)
    {
        var aspect = asset is { Width: > 0, Height: > 0 } ? asset.Width / (double)asset.Height : 16.0 / 9.0;
        var boxWidth = _scene.Width * 0.6;
        var boxHeight = _scene.Height * 0.6;
        if (boxWidth / aspect <= boxHeight)
        {
            layer.W = boxWidth;
            layer.H = boxWidth / aspect;
        }
        else
        {
            layer.H = boxHeight;
            layer.W = boxHeight * aspect;
        }
    }

    /* ------------------------------------------------------------- row pieces */

    private Control SectionTitle(string text) => Skin.Text(text, 12.5, bold: true).Also(t => t.Margin = new Thickness(0, 12, 0, 4));

    private Control Hint(string text) => Skin.Text(text, 10.5, Skin.MutedBrush, wrap: true).Also(t => t.Margin = new Thickness(0, 8, 0, 0));

    private Control InfoRow(string label, string value) => new Button
    {
        Background = new SolidColorBrush(Skin.Surface),
        BorderBrush = Skin.LineBrush,
        BorderThickness = new Thickness(1),
        CornerRadius = new CornerRadius(10),
        Padding = new Thickness(10, 7),
        Margin = new Thickness(0, 4, 0, 0),
        HorizontalAlignment = HorizontalAlignment.Stretch,
        HorizontalContentAlignment = HorizontalAlignment.Stretch,
        Content = new Grid
        {
            ColumnDefinitions = new ColumnDefinitions("*,Auto"),
            Children =
            {
                Skin.Text(label, 11.5, Skin.MutedBrush),
                Skin.Text(value, 11.5, Skin.AccentBrush, bold: true).Also(t => Grid.SetColumn(t, 1)),
            },
        },
    }.Also(button => button.Click += (_, _) => Flash($"{label}: {value}"));

    private Control NumericRow(Layer layer, string prop, string label, double min, double max, int decimals = 0, string unit = "")
    {
        var valueText = Skin.Text(Format(layer.Num(prop, _time), decimals) + unit, 11.5, bold: true);
        var key = KeyframeButton(layer, prop);
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto,Auto") };
        header.Children.Add(Skin.Text(label, 11.5, Skin.MutedBrush));
        valueText.Margin = new Thickness(6, 0, 4, 0);
        Grid.SetColumn(valueText, 1);
        header.Children.Add(valueText);
        Grid.SetColumn(key, 2);
        header.Children.Add(key);

        var slider = new Slider
        {
            Minimum = min,
            Maximum = max,
            Value = Math.Clamp(layer.Num(prop, _time), min, max),
            Margin = new Thickness(0, -4, 0, -8),
        };
        slider.ValueChanged += (_, e) =>
        {
            layer.ApplyProp(prop, _time, e.NewValue);
            valueText.Text = Format(e.NewValue, decimals) + unit;
            _stage.InvalidateVisual();
            RefreshTimeline();
        };

        var panel = new StackPanel { Spacing = 0, Margin = new Thickness(0, 3, 0, 0) };
        panel.Children.Add(header);
        panel.Children.Add(slider);
        return panel;
    }

    private Control SliderRow(string label, double min, double max, double value, Action<double> onChange)
    {
        var valueText = Skin.Text(Format(value, value < 10 ? 1 : 0), 11.5, bold: true);
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        header.Children.Add(Skin.Text(label, 11.5, Skin.MutedBrush));
        Grid.SetColumn(valueText, 1);
        header.Children.Add(valueText);
        var slider = new Slider { Minimum = min, Maximum = max, Value = value, Margin = new Thickness(0, -4, 0, -8) };
        slider.ValueChanged += (_, e) =>
        {
            valueText.Text = Format(e.NewValue, e.NewValue < 10 ? 1 : 0);
            onChange(e.NewValue);
        };
        var panel = new StackPanel { Spacing = 0, Margin = new Thickness(0, 3, 0, 0) };
        panel.Children.Add(header);
        panel.Children.Add(slider);
        return panel;
    }

    private Control TextField(string label, string value, Action<string> onChange)
    {
        var box = new TextBox { Text = value, Margin = new Thickness(0, 3, 0, 0), Padding = new Thickness(9, 6) };
        box.LostFocus += (_, _) => onChange(box.Text ?? "");
        box.KeyDown += (_, e) =>
        {
            if (e.Key == Avalonia.Input.Key.Enter) onChange(box.Text ?? "");
        };
        var panel = new StackPanel { Spacing = 2, Margin = new Thickness(0, 4, 0, 2) };
        panel.Children.Add(Skin.Text(label, 11, Skin.MutedBrush));
        panel.Children.Add(box);
        return panel;
    }

    private Control MultilineField(string label, string value, Action<string> onChange)
    {
        var box = new TextBox
        {
            Text = value,
            AcceptsReturn = true,
            MinHeight = 58,
            Margin = new Thickness(0, 3, 0, 0),
            Padding = new Thickness(9, 6),
            TextWrapping = TextWrapping.Wrap,
        };
        box.TextChanged += (_, _) => onChange(box.Text ?? "");
        var panel = new StackPanel { Spacing = 2, Margin = new Thickness(0, 4, 0, 2) };
        panel.Children.Add(Skin.Text(label, 11, Skin.MutedBrush));
        panel.Children.Add(box);
        return panel;
    }

    private Control ChoiceRow(string label, string value, Action onClick)
    {
        var button = new Button
        {
            Background = new SolidColorBrush(Skin.Surface),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(10, 7),
            Margin = new Thickness(0, 4, 0, 0),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Left,
            Content = new Grid
            {
                ColumnDefinitions = new ColumnDefinitions("*,Auto"),
                Children =
                {
                    Skin.Text(label, 11.5, Skin.MutedBrush),
                    Skin.Text(value, 11.5, Skin.AccentBrush, bold: true).Also(t => Grid.SetColumn(t, 1)),
                },
            },
        };
        button.Click += (_, _) => onClick();
        return button;
    }

    private Control ColorRow(string label, string initial, Action<string> onChange)
    {
        var swatch = new Border
        {
            Width = 18,
            Height = 18,
            CornerRadius = new CornerRadius(6),
            Background = new SolidColorBrush(ColorUtil.Parse(initial)),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
        };
        var content = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        content.Children.Add(swatch);
        var text = Skin.Text(label, 11.5, Skin.MutedBrush);
        text.Margin = new Thickness(9, 0, 0, 0);
        Grid.SetColumn(text, 1);
        content.Children.Add(text);
        Grid.SetColumn(Skin.Text(ColorUtil.ToHex(ColorUtil.Parse(initial)), 11, Skin.AccentBrush), 2);
        var button = new Button
        {
            Content = content,
            Background = new SolidColorBrush(Skin.Surface),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(10, 7),
            Margin = new Thickness(0, 4, 0, 0),
            HorizontalAlignment = HorizontalAlignment.Stretch,
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
        };
        button.Click += async (_, _) =>
        {
            if (TopLevel.GetTopLevel(this) is Window owner)
            {
                var picked = await ColorDialog.PickAsync(owner, initial);
                if (!string.IsNullOrWhiteSpace(picked)) onChange(picked.Trim());
            }
        };
        return button;
    }

    private Control KeyframeButton(Layer layer, string prop)
    {
        var hasTrack = layer.Tracks.TryGetValue(prop, out var list) && list.Count > 0;
        var hasKey = hasTrack && layer.KeyframeAt(prop, _time) is not null;
        var button = new Button
        {
            Content = "◆",
            FontSize = 10.5,
            Width = 24,
            Height = 22,
            Padding = new Thickness(0),
            Background = Brushes.Transparent,
            BorderThickness = new Thickness(0),
            Foreground = hasKey ? Skin.AccentBrush : hasTrack ? Skin.MutedBrush : new SolidColorBrush(Color.Parse("#3C4557")),
        };
        button.Click += (_, _) =>
        {
            if (layer.Tracks.TryGetValue(prop, out var track) && track.Count > 0 && layer.RemoveKeyframe(prop, _time))
            {
                if (layer.Tracks.TryGetValue(prop, out var after) && after.Count == 0) layer.Tracks.Remove(prop);
            }
            else
            {
                layer.SetKeyframe(prop, _time, layer.Num(prop, _time), "easeInOut");
            }
            Save();
            RefreshAll();
        };
        return button;
    }

    /* -------------------------------------------------------------- behaviour */

    private void AddKeyframes()
    {
        var layer = _scene.FindLayer(_selectedId);
        if (layer is null) return;
        var animated = layer.AnimatedProps().ToList();
        var transform = Scene3D.Is3D(layer)
            ? new List<string> { "x", "y", "z", "rx", "ry", "rz" }
            : new List<string> { "x", "y", "scaleX", "scaleY", "opacity", "rotation" };
        var props = animated.Count > 0 ? animated : transform.Take(3).ToList();
        foreach (var prop in props) layer.SetKeyframe(prop, _time, layer.Num(prop, _time), "easeInOut");
        Save();
        RefreshAll();
    }

    private void AddLayer(string type)
    {
        var layer = Layer.Create(type);
        if (!Scene3D.Is3D(layer))
        {
            layer.X = _scene.Width / 2.0;
            layer.Y = _scene.Height / 2.0;
        }
        if (type == "particles")
        {
            layer.W = _scene.Width;
            layer.H = _scene.Height;
            layer.Seed = Random.Shared.Next(1, 999);
        }
        if (type == "image")
        {
            layer.W = _scene.Width * 0.55;
            layer.H = _scene.Height * 0.55;
        }
        _scene.Add(layer);
        _selectedId = layer.Id;
        RefreshAll();
        Save();
        if (type == "image") _ = ImportAssetAsync("image", layer);
    }

    private void Add3DCamera()
    {
        var existing = _scene.Layers.FirstOrDefault(l => l.Type == "camera3d");
        if (existing is not null)
        {
            SelectLayer(existing.Id);
            Flash("В сцене уже есть 3D камера");
            return;
        }
        var camera = Layer.Create("camera3d");
        camera.Z = -Math.Max(_scene.Width, _scene.Height) * 1.3;
        _scene.Add(camera);
        _selectedId = camera.Id;
        RefreshAll();
        Save();
        Flash("3D камера добавлена");
    }

    private void MoveLayer(Layer layer, int delta)
    {
        var siblings = new List<(int Index, Layer Item)>();
        for (var i = 0; i < _scene.Layers.Count; i++)
        {
            if (_scene.Layers[i].ParentId == layer.ParentId) siblings.Add((i, _scene.Layers[i]));
        }
        var position = siblings.FindIndex(entry => entry.Item.Id == layer.Id);
        if (position < 0) return;
        var target = position + delta;
        if (target < 0 || target >= siblings.Count)
        {
            Flash(delta > 0 ? "Слой уже сверху" : "Слой уже снизу");
            return;
        }
        var otherIndex = siblings[target].Index;
        var ownIndex = siblings[position].Index;
        (_scene.Layers[ownIndex], _scene.Layers[otherIndex]) = (_scene.Layers[otherIndex], _scene.Layers[ownIndex]);
        Save();
        RefreshAll();
    }

    private void DuplicateLayer()
    {
        var source = _scene.FindLayer(_selectedId);
        if (source is null) return;
        var copy = source.DeepCopy();
        copy.Id = Layer.NewId();
        copy.Name = source.Name + " copy";
        if (Scene3D.Is3D(copy)) copy.X += 80;
        else
        {
            copy.X += 24;
            copy.Y += 24;
        }
        _scene.Layers.Add(copy);
        _selectedId = copy.Id;
        RefreshAll();
        Save();
    }

    private void DeleteLayer()
    {
        var target = _scene.FindLayer(_selectedId);
        if (target is null) return;
        var ids = new HashSet<string> { target.Id };
        bool changed;
        do
        {
            changed = false;
            foreach (var candidate in _scene.Layers)
            {
                if (candidate.ParentId is not null && ids.Contains(candidate.ParentId) && ids.Add(candidate.Id)) changed = true;
            }
        } while (changed);
        _scene.Layers.RemoveAll(l => ids.Contains(l.Id));
        _selectedId = _scene.Layers.LastOrDefault()?.Id;
        RefreshAll();
        Save();
    }

    private void SelectLayer(string id)
    {
        _selectedId = id;
        _stage.SelectedId = id;
        RefreshLayers();
        RefreshInspector();
        RefreshTimeline();
    }

    private void RefreshTimeline()
    {
        var rows = new List<TimelineRow>();
        foreach (var (layer, depth) in _scene.OrderedLayers())
        {
            var times = layer.Tracks.Values.SelectMany(list => list.Select(k => k.T)).Distinct().OrderBy(t => t).ToList();
            var span = layer.Type == "audio" ? _scene.AudioRange(layer) : ((double, double)?)null;
            rows.Add(new TimelineRow
            {
                Label = layer.Name,
                LayerId = layer.Id,
                Keyframes = times,
                Depth = depth,
                Color = Skin.Accent,
                Span = span,
            });
            if (layer.Id != _selectedId) continue;
            foreach (var prop in layer.AnimatedProps().OrderBy(p => p))
            {
                rows.Add(new TimelineRow
                {
                    Label = prop,
                    LayerId = layer.Id,
                    Prop = prop,
                    Keyframes = layer.Tracks[prop].Select(k => k.T).ToList(),
                    Color = Skin.Accent2,
                });
            }
        }
        _timeline.Rows = rows;
        _timeline.SelectedId = _selectedId;
        _timeline.Height = 26 + rows.Count * 30;
        _timeline.InvalidateVisual();
    }

    /* ---------------------------------------------------------------- media */

    private async Task ImportAssetAsync(string kind, Layer? pending = null)
    {
        var top = TopLevel.GetTopLevel(this);
        if (top is null) return;
        var filter = kind == "audio"
            ? new[] { new FilePickerFileType("Звук") { Patterns = new[] { "*.mp3", "*.wav", "*.m4a", "*.aac", "*.ogg", "*.flac" } } }
            : new[] { new FilePickerFileType("Картинка") { Patterns = new[] { "*.png", "*.jpg", "*.jpeg", "*.webp", "*.bmp", "*.gif" } } };
        var files = await top.StorageProvider.OpenFilePickerAsync(new FilePickerOpenOptions
        {
            Title = kind == "audio" ? "Добавить звук в проект" : "Добавить картинку в проект",
            AllowMultiple = false,
            FileTypeFilter = filter,
        });
        if (files.Count == 0) return;
        var path = files[0].TryGetLocalPath();
        if (path is null) return;
        var asset = _store.ImportAsset(_scene, path, kind);
        if (asset is null)
        {
            Flash("Не удалось добавить файл");
            return;
        }
        if (pending is not null && pending.Type == "image" && pending.AssetId is null)
        {
            pending.AssetId = asset.Id;
            FitImage(pending, asset);
        }
        else if (pending is not null && pending.Type == "audio" && pending.AssetId is null)
        {
            pending.AssetId = asset.Id;
            if (string.IsNullOrWhiteSpace(pending.Name) || pending.Name == "Audio") pending.Name = asset.Name;
            var length = asset.Duration > 0.05 ? asset.Duration : _scene.Duration - pending.InTime;
            _scene.Duration = Math.Min(600, pending.InTime + length);
            pending.OutTime = Math.Min(_scene.Duration, pending.InTime + length);
        }
        else
        {
            AddAssetLayer(asset);
        }
        Save();
        RefreshAll();
        Flash($"Добавлено: {asset.Name}");
    }

    private void AddAssetLayer(Asset asset)
    {
        if (asset.Kind == "audio")
        {
            var layer = Layer.Create("audio");
            layer.Name = asset.Name.Length > 24 ? asset.Name[..24] : asset.Name;
            layer.AssetId = asset.Id;
            layer.InTime = Math.Min(_time, _scene.Duration);
            var length = asset.Duration > 0.05 ? asset.Duration : _scene.Duration - layer.InTime;
            var end = Math.Min(_scene.Duration, layer.InTime + length);
            if (end <= layer.InTime + 0.1 && asset.Duration > 0.05)
            {
                _scene.Duration = Math.Min(600, layer.InTime + asset.Duration);
                end = layer.InTime + asset.Duration;
            }
            layer.OutTime = end;
            _scene.Add(layer);
            _selectedId = layer.Id;
        }
        else
        {
            var layer = Layer.Create("image");
            layer.Name = asset.Name.Length > 24 ? asset.Name[..24] : asset.Name;
            layer.AssetId = asset.Id;
            layer.X = _scene.Width / 2.0;
            layer.Y = _scene.Height / 2.0;
            FitImage(layer, asset);
            _scene.Add(layer);
            _selectedId = layer.Id;
        }
        RefreshAll();
        Save();
    }

    private void OpenInPlayer(Asset asset)
    {
        var path = MediaStore.PathFor(_scene, asset);
        if (path is null)
        {
            Flash("Файл не найден");
            return;
        }
        try
        {
            Process.Start(new ProcessStartInfo(path) { UseShellExecute = true });
        }
        catch
        {
            Flash(path);
        }
    }

    private async Task RemoveAssetAsync(Asset asset)
    {
        var used = _scene.Layers.Count(l => l.AssetId == asset.Id);
        var message = used > 0
            ? $"«{asset.Name}» будет удалён вместе с {used} слоями, которые его используют."
            : $"«{asset.Name}» будет удалён из папки проекта.";
        if (!await ConfirmAsync("Удалить файл?", message)) return;
        _store.RemoveAsset(_scene, asset);
        RefreshAll();
    }

    private async Task<bool> ConfirmAsync(string title, string message)
    {
        var owner = TopLevel.GetTopLevel(this) as Window;
        if (owner is null) return false;
        var dialog = new Window
        {
            Title = title,
            Width = 440,
            Height = 210,
            CanResize = false,
            Background = new SolidColorBrush(Skin.Bg),
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
        };
        var panel = new StackPanel { Margin = new Thickness(22), Spacing = 14 };
        panel.Children.Add(Skin.Text(message, 12.5, wrap: true));
        var buttons = new StackPanel { Orientation = Orientation.Horizontal, Spacing = 8 };
        buttons.Children.Add(Skin.PrimaryButton("Удалить", () => dialog.Close(true)));
        buttons.Children.Add(Skin.GhostButton("Отмена", () => dialog.Close(false)));
        panel.Children.Add(buttons);
        dialog.Content = panel;
        return await dialog.ShowDialog<bool>(owner);
    }

    /* ----------------------------------------------------------- add dialog */

    private static readonly (string Type, string Title, string Subtitle)[] AddTypes =
    {
        ("text", "Текст", "заголовок или подпись"),
        ("rect", "Прямоугольник", "фигура"),
        ("circle", "Круг", "фигура"),
        ("line", "Линия", "фигура"),
        ("triangle", "Треугольник", "фигура"),
        ("particles", "Частицы", "фон"),
        ("cube", "3D куб", "3D объект"),
        ("sphere", "3D сфера", "3D объект"),
        ("plane", "3D плоскость", "пол или стена"),
        ("camera3d", "3D камера", "двигать и вращать"),
        ("image", "Картинка", "из папки проекта"),
        ("audio", "Звук", "из папки проекта"),
    };

    private async Task ShowAddLayerAsync()
    {
        var owner = TopLevel.GetTopLevel(this) as Window;
        if (owner is null) return;
        var dialog = new Window
        {
            Title = "Что добавить?",
            Width = 660,
            Height = 560,
            CanResize = false,
            Background = new SolidColorBrush(Skin.Bg),
            WindowStartupLocation = WindowStartupLocation.CenterOwner,
        };
        var tiles = new WrapPanel { Orientation = Orientation.Horizontal, Margin = new Thickness(14) };
        foreach (var (type, title, subtitle) in AddTypes)
        {
            tiles.Children.Add(AddTile(type, title, subtitle, () =>
            {
                dialog.Close();
                switch (type)
                {
                    case "camera3d":
                        Add3DCamera();
                        break;
                    case "image":
                        _ = ImportAssetAsync("image", null);
                        break;
                    case "audio":
                        _ = ImportAssetAsync("audio", null);
                        break;
                    default:
                        AddLayer(type);
                        break;
                }
            }));
        }
        dialog.Content = new ScrollViewer { Content = tiles };
        await dialog.ShowDialog(owner);
    }

    private Control AddTile(string type, string title, string subtitle, Action click)
    {
        var preview = new Border
        {
            Height = 74,
            CornerRadius = new CornerRadius(10),
            ClipToBounds = true,
            Background = new SolidColorBrush(Color.Parse("#07090E")),
        };
        var bitmap = PreviewFor(type);
        if (bitmap is not null)
        {
            preview.Child = new Image { Source = bitmap, Stretch = Stretch.UniformToFill };
        }
        else
        {
            preview.Child = Skin.Text(type is "audio" ? "♪" : "◉", 26, Skin.AccentBrush, align: TextAlignment.Center);
        }

        var column = new StackPanel { Spacing = 2 };
        column.Children.Add(preview);
        column.Children.Add(Skin.Text(title, 12, Skin.TextBrush, bold: true).Also(t => t.Margin = new Thickness(0, 7, 0, 0)));
        column.Children.Add(Skin.Text(subtitle, 9.5, Skin.MutedBrush, wrap: true));

        var button = new Button
        {
            Content = column,
            Background = new SolidColorBrush(Skin.Surface),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(12),
            Padding = new Thickness(7),
            Width = 148,
            Margin = new Thickness(0, 0, 8, 8),
            HorizontalContentAlignment = HorizontalAlignment.Stretch,
        };
        button.Click += (_, _) => click();
        return button;
    }

    /// <summary>Small rendered picture for the add dialog, drawn with the real painter.</summary>
    private Bitmap? PreviewFor(string type)
    {
        if (type == "audio") return null;
        var mini = Scene.Create("preview", 320, 180, 1, 30);
        mini.Background = "#07090E";
        if (type == "camera3d")
        {
            var camera = Layer.Create("camera3d");
            camera.Z = -700;
            mini.Add(camera);
            var cube = Layer.Create("cube");
            cube.W = 150;
            cube.Ry = 30;
            cube.Rx = -15;
            mini.Add(cube);
            return Thumbnails.Render(mini, 140, 80);
        }
        var layer = Layer.Create(type);
        layer.X = 160;
        layer.Y = 90;
        switch (type)
        {
            case "text":
                layer.Text = "Aa";
                layer.FontSize = 62;
                layer.W = 200;
                layer.H = 80;
                break;
            case "line":
                layer.W = 200;
                layer.StrokeWidth = 6;
                break;
            case "particles":
                layer.W = 320;
                layer.H = 180;
                layer.Count = 70;
                layer.Size = 3;
                break;
            case "cube":
                layer.W = 110;
                layer.Rx = -18;
                layer.Ry = 32;
                break;
            case "sphere":
                layer.W = 120;
                layer.Ry = 25;
                break;
            case "plane":
                layer.W = 200;
                layer.H = 120;
                layer.Rx = -40;
                layer.Ry = 20;
                layer.Fill = "#3B4C7A";
                break;
            case "image":
                layer.W = 210;
                layer.H = 118;
                break;
            case "triangle":
                layer.W = 120;
                layer.H = 120;
                break;
            case "circle":
                layer.W = 110;
                layer.H = 110;
                break;
            case "rect":
                layer.W = 180;
                layer.H = 110;
                layer.Radius = 20;
                break;
        }
        mini.Add(layer);
        if (Scene3D.Is3D(layer))
        {
            layer.X = 0;
            layer.Y = 0;
        }
        return Thumbnails.Render(mini, 140, 80);
    }

    /* -------------------------------------------------------------- playback */

    private void Tick()
    {
        if (!_playing) return;
        _time += 0.016;
        if (_time >= _scene.Duration)
        {
            _time = _scene.Duration;
            StopPlayback();
        }
        Sync();
    }

    private void TogglePlayback()
    {
        if (_playing) StopPlayback();
        else StartPlayback();
    }

    private void StartPlayback()
    {
        if (_time >= _scene.Duration - 0.001) _time = 0;
        _playing = true;
        _playButton.Content = "II";
        _timer.Start();
    }

    private void StopPlayback()
    {
        _playing = false;
        _playButton.Content = "▶";
        _timer.Stop();
    }

    private void Seek(double time)
    {
        _time = Math.Clamp(time, 0, _scene.Duration);
        Sync();
    }

    private void Sync()
    {
        _stage.Time = _time;
        _timeline.Time = _time;
        _timeLabel.Text = $"{FormatTime(_time)} / {FormatTime(_scene.Duration)}";
        _frameLabel.Text = $"кадр {_time * _scene.Fps:0} / {_scene.Duration * _scene.Fps:0}";
        _stage.InvalidateVisual();
        _timeline.InvalidateVisual();
    }

    private static string FormatTime(double value)
    {
        var minutes = (int)(value / 60);
        var seconds = value - minutes * 60;
        return string.Format(CultureInfo.InvariantCulture, "{0:00}:{1:00.0}", minutes, seconds);
    }

    private static string Format(double value, int decimals) =>
        decimals <= 0 ? Math.Round(value).ToString("0", CultureInfo.InvariantCulture) : value.ToString("F" + decimals, CultureInfo.InvariantCulture);

    private static string MetaFor(Layer layer) => layer.Type switch
    {
        "audio" => "звук",
        "image" => "картинка",
        "camera3d" => "3D камера",
        _ => Scene3D.Is3D(layer) ? $"3D · {layer.Type}" : layer.Type,
    };

    private static string GlyphFor(Layer layer) => layer.Type switch
    {
        "text" => "T",
        "circle" or "ellipse" => "◯",
        "line" => "─",
        "triangle" => "▲",
        "particles" => "✦",
        "group" => "▤",
        "image" => "▣",
        "audio" => "♪",
        "cube" => "◧",
        "sphere" => "◍",
        "plane" => "▱",
        "camera3d" => "◉",
        _ => "▭",
    };

    private void Export()
    {
        var window = TopLevel.GetTopLevel(this) as Window;
        if (window is null) return;
        new ExportWindow(_scene).ShowDialog(window);
    }

    private void Back()
    {
        Save();
        StopPlayback();
        _back();
    }

    public void Save() => _store.Save(_scene);

    private void Flash(string message)
    {
        _subtitle.Text = message;
        DispatcherTimer.RunOnce(() =>
        {
            var media = _scene.Assets.Count == 0 ? "" : $" · {_scene.Assets.Count} файлов";
            var threeD = Scene3D.Has3D(_scene) ? " · 3D" : "";
            _subtitle.Text = $"{_scene.Layers.Count} слоёв · {_scene.Width}×{_scene.Height} · {_scene.Fps} fps · {_scene.Duration:0.#} c{media}{threeD}";
        }, TimeSpan.FromSeconds(2));
    }

    /// <summary>Used by the screenshot mode to show the timeline with a selected animated layer.</summary>
    public void ShowTimelineDemo(double time = 2.4)
    {
        var layer = _scene.Layers.FirstOrDefault(l => l.HasAnimation());
        if (layer is not null) _selectedId = layer.Id;
        _time = Math.Min(time, _scene.Duration);
        _stage.SelectedId = _selectedId;
        RefreshAll();
    }

    public void SeekDemo(double time)
    {
        _time = Math.Clamp(time, 0, _scene.Duration);
        Sync();
    }
}

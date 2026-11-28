using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using Avalonia.Threading;
using MotionStudio.Data;
using MotionStudio.Export;
using MotionStudio.Model;

namespace MotionStudio.UI;

/// <summary>Desktop editor: layers on the left, stage in the middle, inspector on the right, timeline below.</summary>
public sealed class EditorView : UserControl
{
    private readonly Scene _scene;
    private readonly ProjectStore _store;
    private readonly Action _back;

    private readonly StageControl _stage = new();
    private readonly TimelineControl _timeline = new();
    private readonly StackPanel _layers = new() { Spacing = 5 };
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

        var content = new Grid { ColumnDefinitions = new ColumnDefinitions("254,*,338") };
        Grid.SetRow(content, 1);
        content.Children.Add(BuildLayersPanel());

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

    private Control BuildLayersPanel()
    {
        var header = new Grid { ColumnDefinitions = new ColumnDefinitions("*,Auto") };
        header.Children.Add(Skin.Text("Слои", 13.5, bold: true));
        var addButton = Skin.GhostButton("+ Слой", AddLayer, 11.5);
        addButton.Padding = new Thickness(10, 4);
        Grid.SetColumn(addButton, 1);
        header.Children.Add(addButton);

        var footer = new Grid { ColumnDefinitions = new ColumnDefinitions("*,*"), Margin = new Thickness(0, 8, 0, 0) };
        var duplicate = Skin.GhostButton("Копия", DuplicateLayer, 11.5);
        var remove = Skin.GhostButton("Удалить", DeleteLayer, 11.5);
        remove.Foreground = new SolidColorBrush(Skin.Danger);
        remove.Margin = new Thickness(6, 0, 0, 0);
        footer.Children.Add(duplicate);
        Grid.SetColumn(remove, 1);
        footer.Children.Add(remove);

        var layout = new Grid { RowDefinitions = new RowDefinitions("Auto,*,Auto"), Margin = new Thickness(12) };
        layout.Children.Add(header);
        var scroll = new ScrollViewer { Content = _layers, Margin = new Thickness(0, 10, 0, 0) };
        Grid.SetRow(scroll, 1);
        layout.Children.Add(scroll);
        Grid.SetRow(footer, 2);
        layout.Children.Add(footer);

        return new Border
        {
            Background = new SolidColorBrush(Skin.SurfaceAlt),
            BorderBrush = Skin.LineBrush,
            BorderThickness = new Thickness(0, 0, 1, 0),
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
        _title.Text = _scene.Name;
        _subtitle.Text = $"{_scene.Layers.Count} слоёв · {_scene.Width}×{_scene.Height} · {_scene.Fps} fps · {_scene.Duration:0.#} c";
        _timeline.Duration = _scene.Duration;
        _stage.Scene = _scene;
        _stage.SelectedId = _selectedId;
        RefreshLayers();
        RefreshInspector();
        RefreshTimeline();
        Sync();
    }

    private void RefreshLayers()
    {
        _layers.Children.Clear();
        foreach (var (layer, depth) in _scene.OrderedLayers())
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
            keys > 0 ? $"{layer.Type} · ◆ {keys}" : layer.Type, 10, Skin.MutedBrush);
        var info = new StackPanel { Spacing = 0, Margin = new Thickness(8, 0, 0, 0), VerticalAlignment = VerticalAlignment.Center };
        info.Children.Add(name);
        info.Children.Add(meta);

        var eye = new Button
        {
            Content = layer.Visible ? "●" : "○",
            FontSize = 13,
            Width = 28,
            Height = 26,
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

        var grid = new Grid { ColumnDefinitions = new ColumnDefinitions("Auto,*,Auto") };
        if (depth > 0) grid.Margin = new Thickness(depth * 14, 0, 0, 0);
        grid.Children.Add(glyph);
        Grid.SetColumn(info, 1);
        grid.Children.Add(info);
        Grid.SetColumn(eye, 2);
        grid.Children.Add(eye);

        var border = new Border
        {
            Background = selected ? new SolidColorBrush(Color.Parse("#1D2637")) : Brushes.Transparent,
            BorderBrush = selected ? Skin.AccentBrush : Brushes.Transparent,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(10),
            Padding = new Thickness(7),
            Child = grid,
            Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
        };
        border.PointerPressed += (_, _) => SelectLayer(layer.Id);
        return border;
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
        _inspector.Children.Add(SliderRow("Длительность, с", 1, 120, _scene.Duration, value =>
        {
            _scene.Duration = value;
            _timeline.Duration = value;
            if (_time > value) _time = value;
            _subtitle.Text = $"{_scene.Layers.Count} слоёв · {_scene.Width}×{_scene.Height} · {_scene.Fps} fps · {_scene.Duration:0.#} c";
            Sync();
            Save();
        }));
        _inspector.Children.Add(ChoiceRow("Кадры в секунду", $"{_scene.Fps} fps", () =>
        {
            _scene.Fps = _scene.Fps switch { 24 => 30, 30 => 60, _ => 24 };
            RefreshAll();
            Save();
        }));
        _inspector.Children.Add(ChoiceRow("Формат кадра", $"{_scene.Width}×{_scene.Height}", () =>
        {
            switch (_scene.Width)
            {
                case 1920: _scene.Width = 1080; _scene.Height = 1920; break;
                case 1080 when _scene.Height == 1920: _scene.Width = 1080; _scene.Height = 1080; break;
                case 1080: _scene.Width = 1440; _scene.Height = 1080; break;
                default: _scene.Width = 1920; _scene.Height = 1080; break;
            }
            RefreshAll();
            Save();
        }));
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
                    Stops = { new MotionStudio.Model.GradientStop { C = "#131B36", O = 0 }, new MotionStudio.Model.GradientStop { C = "#080A12", O = 1 } },
                }
                : null;
            RefreshAll();
            Save();
        }));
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

        _inspector.Children.Add(NumericRow(layer, "x", "Позиция X", -_scene.Width, _scene.Width * 2.0));
        _inspector.Children.Add(NumericRow(layer, "y", "Позиция Y", -_scene.Height, _scene.Height * 2.0));
        _inspector.Children.Add(NumericRow(layer, "w", "Ширина", 0, _scene.Width * 1.5));
        _inspector.Children.Add(NumericRow(layer, "h", "Высота", 0, _scene.Height * 1.5));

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

        _inspector.Children.Add(SectionTitle("Анимация"));
        _inspector.Children.Add(NumericRow(layer, "opacity", "Прозрачность", 0, 1, 2));
        _inspector.Children.Add(NumericRow(layer, "rotation", "Поворот", -360, 360, 0, "°"));
        _inspector.Children.Add(NumericRow(layer, "scaleX", "Масштаб X", 0, 4, 2));
        _inspector.Children.Add(NumericRow(layer, "scaleY", "Масштаб Y", 0, 4, 2));
        _inspector.Children.Add(Hint("◆ добавляет или снимает ключ. При включённой дорожке изменение значения пишется в ключ."));
        _inspector.Children.Add(Skin.GhostButton("Сбросить анимацию слоя", () =>
        {
            layer.Tracks.Clear();
            RefreshAll();
            Save();
        }));
    }

    /* ------------------------------------------------------------- row pieces */

    private Control SectionTitle(string text) => Skin.Text(text, 12.5, bold: true).Also(t => t.Margin = new Thickness(0, 12, 0, 4));

    private Control Hint(string text) => Skin.Text(text, 10.5, Skin.MutedBrush, wrap: true).Also(t => t.Margin = new Thickness(0, 8, 0, 0));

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
        var props = animated.Count > 0 ? animated : new List<string> { "x", "y", "opacity" };
        foreach (var prop in props) layer.SetKeyframe(prop, _time, layer.Num(prop, _time), "easeInOut");
        Save();
        RefreshAll();
    }

    private void AddLayer()
    {
        var types = new[] { "text", "rect", "circle", "line", "triangle", "particles" };
        var index = Array.IndexOf(types, "text");
        var layer = Layer.Create(types[index]);
        layer.X = _scene.Width / 2;
        layer.Y = _scene.Height / 2;
        _scene.Add(layer);
        _selectedId = layer.Id;
        RefreshAll();
        Save();
    }

    private void DuplicateLayer()
    {
        var source = _scene.FindLayer(_selectedId);
        if (source is null) return;
        var copy = source.DeepCopy();
        copy.Id = Layer.NewId();
        copy.Name = source.Name + " copy";
        copy.X += 24;
        copy.Y += 24;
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
            rows.Add(new TimelineRow
            {
                Label = layer.Name,
                LayerId = layer.Id,
                Keyframes = times,
                Depth = depth,
                Color = Skin.Accent,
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
        return string.Format("{0:00}:{1:00.0}", minutes, seconds);
    }

    private static string Format(double value, int decimals) =>
        decimals <= 0 ? Math.Round(value).ToString("0") : value.ToString("F" + decimals);

    private static string GlyphFor(Layer layer) => layer.Type switch
    {
        "text" => "T",
        "circle" or "ellipse" => "◯",
        "line" => "─",
        "triangle" => "▲",
        "particles" => "✦",
        "group" => "▤",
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
            _subtitle.Text = $"{_scene.Layers.Count} слоёв · {_scene.Width}×{_scene.Height} · {_scene.Fps} fps · {_scene.Duration:0.#} c";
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

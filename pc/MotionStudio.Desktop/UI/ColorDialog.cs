using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using MotionStudio.Model;

namespace MotionStudio.UI;

/// <summary>Palette + hex input, used by the inspector for every color property.</summary>
public sealed class ColorDialog : Window
{
    private static readonly string[] Swatches =
    {
        "#FFFFFF", "#E9EDF8", "#8A93A9", "#6E8BFF", "#A86BFF", "#4ED8FF",
        "#39D98A", "#FFD166", "#FF8A5C", "#FF5D6C", "#0A0C12", "#151A24",
    };

    private readonly TextBox _hex;
    private string? _result;

    public ColorDialog(string initial)
    {
        Title = "Цвет";
        Width = 420;
        Height = 240;
        CanResize = false;
        Background = new SolidColorBrush(Skin.Bg);
        WindowStartupLocation = WindowStartupLocation.CenterOwner;

        _hex = new TextBox
        {
            Text = initial,
            Margin = new Thickness(0, 12, 0, 0),
            Padding = new Thickness(10, 8),
        };

        var grid = new WrapPanel { Orientation = Orientation.Horizontal };
        foreach (var hex in Swatches)
        {
            var swatch = new Border
            {
                Width = 40,
                Height = 40,
                Margin = new Thickness(0, 0, 8, 8),
                CornerRadius = new CornerRadius(10),
                Background = new SolidColorBrush(ColorUtil.Parse(hex)),
                BorderBrush = new SolidColorBrush(Color.Parse("#2A3244")),
                BorderThickness = new Thickness(1),
                Cursor = new Avalonia.Input.Cursor(Avalonia.Input.StandardCursorType.Hand),
            };
            swatch.PointerPressed += (_, _) => _hex.Text = hex;
            grid.Children.Add(swatch);
        }

        var buttons = new StackPanel
        {
            Orientation = Orientation.Horizontal,
            Spacing = 10,
            HorizontalAlignment = HorizontalAlignment.Right,
            Margin = new Thickness(0, 14, 0, 0),
        };
        buttons.Children.Add(Skin.GhostButton("Отмена", () => { _result = null; Close(); }));
        buttons.Children.Add(Skin.PrimaryButton("Готово", () => { _result = _hex.Text; Close(); }));

        Content = new StackPanel
        {
            Margin = new Thickness(22),
            Spacing = 4,
            Children =
            {
                Skin.Text("Выберите цвет или введите #RRGGBB", 12, Skin.MutedBrush),
                grid,
                _hex,
                buttons,
            },
        };
    }

    public static async Task<string?> PickAsync(Window owner, string initial)
    {
        var dialog = new ColorDialog(initial);
        await dialog.ShowDialog(owner);
        return dialog._result;
    }
}

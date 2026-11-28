using Avalonia;
using Avalonia.Controls;
using Avalonia.Layout;
using Avalonia.Media;
using MotionStudio.Model;

namespace MotionStudio.UI;

/// <summary>Colors, brushes and small control factories for the dark UI.</summary>
public static class Skin
{
    public static readonly Color Bg = Color.Parse("#0A0C12");
    public static readonly Color BgSoft = Color.Parse("#0E1119");
    public static readonly Color Surface = Color.Parse("#151A24");
    public static readonly Color SurfaceAlt = Color.Parse("#11151E");
    public static readonly Color Line = Color.Parse("#242B3A");
    public static readonly Color TextColor = Color.Parse("#E9EDF8");
    public static readonly Color Muted = Color.Parse("#8A93A9");
    public static readonly Color Accent = Color.Parse("#6E8BFF");
    public static readonly Color Accent2 = Color.Parse("#A86BFF");
    public static readonly Color Danger = Color.Parse("#FF5D6C");
    public static readonly Color Ok = Color.Parse("#39D98A");

    public static readonly IBrush TextBrush = new SolidColorBrush(TextColor);
    public static readonly IBrush MutedBrush = new SolidColorBrush(Muted);
    public static readonly IBrush AccentBrush = new SolidColorBrush(Accent);
    public static readonly IBrush SurfaceBrush = new SolidColorBrush(Surface);
    public static readonly IBrush LineBrush = new SolidColorBrush(Line);

    public static readonly LinearGradientBrush AccentGradient = BuildAccentGradient();

    private static LinearGradientBrush BuildAccentGradient()
    {
        var brush = new LinearGradientBrush
        {
            StartPoint = new RelativePoint(0, 0.5, RelativeUnit.Relative),
            EndPoint = new RelativePoint(1, 0.5, RelativeUnit.Relative),
        };
        brush.GradientStops.Add(new Avalonia.Media.GradientStop(Accent, 0));
        brush.GradientStops.Add(new Avalonia.Media.GradientStop(Accent2, 1));
        return brush;
    }

    public static TextBlock Text(string text, double size = 13, IBrush? foreground = null, bool bold = false,
        TextAlignment align = TextAlignment.Left, bool wrap = false)
    {
        return new TextBlock
        {
            Text = text,
            FontSize = size,
            Foreground = foreground ?? TextBrush,
            FontWeight = bold ? FontWeight.SemiBold : FontWeight.Normal,
            TextAlignment = align,
            TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap,
            VerticalAlignment = VerticalAlignment.Center,
        };
    }

    public static Border Card(Control child, double padding = 16, double radius = 16, IBrush? background = null,
        IBrush? border = null)
    {
        return new Border
        {
            Background = background ?? SurfaceBrush,
            BorderBrush = border ?? LineBrush,
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(radius),
            Padding = new Thickness(padding),
            Child = child,
        };
    }

    public static Button PrimaryButton(string text, Action? click = null, double fontSize = 13)
    {
        return new Button
        {
            Content = text,
            Background = AccentGradient,
            Foreground = Brushes.White,
            FontWeight = FontWeight.SemiBold,
            FontSize = fontSize,
            Padding = new Thickness(18, 9),
            CornerRadius = new CornerRadius(12),
            BorderThickness = new Thickness(0),
            HorizontalContentAlignment = HorizontalAlignment.Center,
            Command = null,
        }.Also(button =>
        {
            if (click is not null) button.Click += (_, _) => click();
        });
    }

    public static Button GhostButton(string text, Action? click = null, double fontSize = 13)
    {
        return new Button
        {
            Content = text,
            Background = new SolidColorBrush(Color.Parse("#1A2130")),
            Foreground = TextBrush,
            FontSize = fontSize,
            Padding = new Thickness(14, 8),
            CornerRadius = new CornerRadius(12),
            BorderThickness = new Thickness(1),
            BorderBrush = new SolidColorBrush(Color.Parse("#2A3244")),
            HorizontalContentAlignment = HorizontalAlignment.Center,
        }.Also(button =>
        {
            if (click is not null) button.Click += (_, _) => click();
        });
    }

    public static Border Pill(string text, IBrush? foreground = null, IBrush? background = null)
    {
        return new Border
        {
            Background = background ?? new SolidColorBrush(Color.Parse("#1B2231")),
            BorderBrush = new SolidColorBrush(Color.Parse("#2A3244")),
            BorderThickness = new Thickness(1),
            CornerRadius = new CornerRadius(99),
            Padding = new Thickness(9, 3),
            Child = Text(text, 11, foreground ?? MutedBrush),
            VerticalAlignment = VerticalAlignment.Center,
        };
    }

    public static T Also<T>(this T value, Action<T> action)
    {
        action(value);
        return value;
    }

    public static IBrush BrushFor(string? hex, IBrush? fallback = null) =>
        hex is null ? fallback ?? Brushes.White : new SolidColorBrush(ColorUtil.Parse(hex));
}

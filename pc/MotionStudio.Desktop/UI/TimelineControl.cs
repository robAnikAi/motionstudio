using System.Globalization;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Media;
using MotionStudio.Model;

namespace MotionStudio.UI;

public sealed class TimelineRow
{
    public string Label { get; init; } = "";
    public string LayerId { get; init; } = "";
    public string? Prop { get; init; }
    public List<double> Keyframes { get; init; } = new();
    public Color Color { get; init; } = Skin.Accent;
    public int Depth { get; init; }

    /// <summary>Sound layers show where they play instead of keyframes.</summary>
    public (double Start, double End)? Span { get; init; }
}

/// <summary>Ruler + per-layer keyframe tracks with a draggable playhead.</summary>
public sealed class TimelineControl : Control
{
    private const double LabelWidth = 200;
    private const double RulerHeight = 26;
    private const double RowHeight = 30;

    private readonly IBrush _panel = new SolidColorBrush(Skin.SurfaceAlt);
    private readonly IBrush _ruler = new SolidColorBrush(Color.Parse("#0C1017"));
    private readonly Pen _linePen = new(new SolidColorBrush(Skin.Line), 1);
    private readonly Pen _playheadPen = new(new SolidColorBrush(Skin.Accent), 1.5);

    private bool _dragging;

    public List<TimelineRow> Rows { get; set; } = new();
    public double Duration { get; set; } = 10;
    public double Time { get; set; }
    public string? SelectedId { get; set; }

    public event Action<double>? Seek;
    public event Action<TimelineRow>? RowSelected;
    public event Action<TimelineRow, double>? KeyframeTapped;

    public TimelineControl()
    {
        ClipToBounds = true;
    }

    private double TrackLeft => LabelWidth;
    private double TrackWidth => Math.Max(1, Bounds.Width - LabelWidth);
    private double TimeToX(double time) => TrackLeft + Math.Clamp(time / Math.Max(0.001, Duration), 0, 1) * TrackWidth;
    private double XToTime(double x) => Math.Clamp((x - TrackLeft) / TrackWidth, 0, 1) * Duration;

    public override void Render(DrawingContext context)
    {
        var height = Bounds.Height;
        context.FillRectangle(_panel, new Rect(0, 0, Bounds.Width, height));
        context.FillRectangle(_ruler, new Rect(0, 0, Bounds.Width, RulerHeight));
        context.DrawLine(_linePen, new Point(0, RulerHeight), new Point(Bounds.Width, RulerHeight));

        var step = Duration <= 6 ? 0.5 : Duration <= 15 ? 1 : Duration <= 40 ? 2 : 5;
        for (var t = 0.0; t <= Duration + 0.001; t += step)
        {
            var x = TimeToX(t);
            context.DrawLine(_linePen, new Point(x, 0), new Point(x, RulerHeight));
            DrawText(context, FormatTime(t), x + 4, 4, 10.5, Skin.MutedBrush);
        }

        for (var index = 0; index < Rows.Count; index++)
        {
            var row = Rows[index];
            var top = RulerHeight + index * RowHeight;
            if (top > height) break;
            var selected = row.LayerId == SelectedId;
            if (selected)
            {
                context.FillRectangle(new SolidColorBrush(Color.Parse("#18202F")), new Rect(0, top, Bounds.Width, RowHeight));
            }
            var labelBrush = row.Prop is not null ? Skin.MutedBrush : selected ? Skin.TextBrush : new SolidColorBrush(Color.Parse("#C7CEDF"));
            var indent = row.Prop is null ? new string(' ', Math.Min(2, row.Depth) * 2) : "   ";
            DrawText(context, indent + row.Label, 14, top + 8, 11.5, labelBrush);
            context.DrawLine(_linePen, new Point(LabelWidth, top + RowHeight), new Point(Bounds.Width, top + RowHeight));
            context.DrawLine(_linePen, new Point(LabelWidth, top), new Point(LabelWidth, top + RowHeight));

            if (row.Span is { } span)
            {
                var spanStart = TimeToX(span.Start);
                var spanEnd = Math.Max(spanStart + 3, TimeToX(span.End));
                context.DrawRectangle(new SolidColorBrush(Color.FromArgb(90, 57, 217, 138)), null,
                    new Rect(spanStart, top + RowHeight * 0.26, spanEnd - spanStart, RowHeight * 0.48), 6, 6);
                context.DrawRectangle(new SolidColorBrush(Color.FromArgb(210, 57, 217, 138)), null,
                    new Rect(spanStart, top + RowHeight * 0.26, 2, RowHeight * 0.48));
                context.DrawRectangle(new SolidColorBrush(Color.FromArgb(210, 57, 217, 138)), null,
                    new Rect(spanEnd - 2, top + RowHeight * 0.26, 2, RowHeight * 0.48));
            }

            if (row.Keyframes.Count > 0)
            {
                var startX = TimeToX(row.Keyframes[0]);
                var endX = Math.Max(startX + 2, TimeToX(row.Keyframes[^1]));
                context.DrawRectangle(new SolidColorBrush(Color.FromArgb(38, row.Color.R, row.Color.G, row.Color.B)), null,
                    new Rect(startX, top + RowHeight * 0.35, endX - startX, RowHeight * 0.3), 4, 4);

                foreach (var key in row.Keyframes)
                {
                    var cx = TimeToX(key);
                    var cy = top + RowHeight / 2;
                    var geometry = new StreamGeometry();
                    using (var stream = geometry.Open())
                    {
                        stream.BeginFigure(new Point(cx, cy - 5), true);
                        stream.LineTo(new Point(cx + 5, cy));
                        stream.LineTo(new Point(cx, cy + 5));
                        stream.LineTo(new Point(cx - 5, cy));
                        stream.EndFigure(true);
                    }
                    context.DrawGeometry(new SolidColorBrush(row.Prop is null ? row.Color : Skin.Accent2), null, geometry);
                }
            }
        }

        var headX = TimeToX(Time);
        context.DrawLine(_playheadPen, new Point(headX, 0), new Point(headX, height));
        var head = new StreamGeometry();
        using (var stream = head.Open())
        {
            stream.BeginFigure(new Point(headX - 6, 0), true);
            stream.LineTo(new Point(headX + 6, 0));
            stream.LineTo(new Point(headX, 10));
            stream.EndFigure(true);
        }
        context.DrawGeometry(new SolidColorBrush(Skin.Accent), null, head);
    }

    private static string FormatTime(double value)
    {
        var minutes = (int)(value / 60);
        var seconds = value - minutes * 60;
        return minutes > 0
            ? string.Format(CultureInfo.InvariantCulture, "{0}:{1:00.0}", minutes, seconds)
            : string.Format(CultureInfo.InvariantCulture, "{0:0.0}s", seconds);
    }

    private static void DrawText(DrawingContext context, string text, double x, double y, double size, IBrush brush)
    {
        var formatted = new FormattedText(text, CultureInfo.InvariantCulture, FlowDirection.LeftToRight,
            new Typeface("avares://Avalonia.Fonts.Inter/Assets#Inter"), size, brush);
        context.DrawText(formatted, new Point(x, y));
    }

    protected override void OnPointerPressed(PointerPressedEventArgs e)
    {
        base.OnPointerPressed(e);
        var point = e.GetPosition(this);
        if (point.X <= LabelWidth && point.Y > RulerHeight)
        {
            var index = (int)((point.Y - RulerHeight) / RowHeight);
            if (index >= 0 && index < Rows.Count) RowSelected?.Invoke(Rows[index]);
            return;
        }
        var rowIndex = (int)((point.Y - RulerHeight) / RowHeight);
        if (rowIndex >= 0 && rowIndex < Rows.Count && point.X > LabelWidth)
        {
            var row = Rows[rowIndex];
            foreach (var key in row.Keyframes)
            {
                if (Math.Abs(TimeToX(key) - point.X) < 8)
                {
                    KeyframeTapped?.Invoke(row, key);
                    return;
                }
            }
        }
        _dragging = true;
        Seek?.Invoke(XToTime(point.X));
    }

    protected override void OnPointerMoved(PointerEventArgs e)
    {
        base.OnPointerMoved(e);
        if (!_dragging) return;
        Seek?.Invoke(XToTime(e.GetPosition(this).X));
    }

    protected override void OnPointerReleased(PointerReleasedEventArgs e)
    {
        base.OnPointerReleased(e);
        _dragging = false;
    }
}

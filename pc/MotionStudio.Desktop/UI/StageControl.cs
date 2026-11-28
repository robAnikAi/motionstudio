using Avalonia;
using Avalonia.Controls;
using Avalonia.Input;
using Avalonia.Media;
using MotionStudio.Model;
using MotionStudio.Render;

namespace MotionStudio.UI;

/// <summary>Renders the scene fitted to the control and lets the user drag layers.</summary>
public sealed class StageControl : Control
{
    private readonly Pen _borderPen = new(new SolidColorBrush(Color.Parse("#2C3860")), 1.5);
    private readonly Pen _selectionPen = new(new SolidColorBrush(Skin.Accent), 1.5, new DashStyle(new double[] { 4, 3 }, 0));
    private readonly IBrush _handleBrush = new SolidColorBrush(Colors.White);

    private double _scale = 1;
    private double _offsetX;
    private double _offsetY;

    private Layer? _dragLayer;
    private Point _dragStart;
    private double _startX;
    private double _startY;

    public Scene? Scene { get; set; }
    public double Time { get; set; }
    public string? SelectedId { get; set; }

    public event Action<Layer?>? LayerTouched;
    public event Action<Layer>? LayerDragged;

    public StageControl()
    {
        ClipToBounds = true;
        Focusable = true;
    }

    public override void Render(DrawingContext context)
    {
        var scene = Scene;
        if (scene is null) return;

        var fit = Math.Min(Bounds.Width / scene.Width, Bounds.Height / scene.Height) * 0.94;
        if (fit <= 0) return;
        _scale = fit;
        var drawWidth = scene.Width * fit;
        var drawHeight = scene.Height * fit;
        _offsetX = (Bounds.Width - drawWidth) / 2;
        _offsetY = (Bounds.Height - drawHeight) / 2;

        using (context.PushClip(new Rect(0, 0, Bounds.Width, Bounds.Height)))
        using (context.PushTransform(Matrix.CreateTranslation(_offsetX, _offsetY)))
        using (context.PushTransform(Matrix.CreateScale(fit, fit)))
        using (context.PushClip(new Rect(0, 0, scene.Width, scene.Height)))
        {
            ScenePainter.Draw(context, scene, Time);
        }

        var frame = new Rect(_offsetX, _offsetY, drawWidth, drawHeight);
        context.DrawRectangle(null, _borderPen, frame, 8, 8);

        var selected = scene.FindLayer(SelectedId);
        if (selected is null || !selected.VisibleAt(Time)) return;
        var w = Math.Abs(selected.Num("w", Time));
        var h = Math.Abs(selected.Num("h", Time));
        var left = _offsetX + (selected.Num("x", Time) - w / 2) * _scale;
        var top = _offsetY + (selected.Num("y", Time) - h / 2) * _scale;
        var selection = new Rect(left, top, Math.Max(4, w * _scale), Math.Max(4, h * _scale));
        context.DrawRectangle(null, _selectionPen, selection);
        foreach (var point in new[]
                 {
                     selection.TopLeft, selection.TopRight, selection.BottomLeft, selection.BottomRight,
                 })
        {
            context.DrawEllipse(_handleBrush, null, point, 4, 4);
        }
    }

    protected override void OnPointerPressed(PointerPressedEventArgs e)
    {
        base.OnPointerPressed(e);
        var scene = Scene;
        if (scene is null) return;
        var point = e.GetPosition(this);
        var scenePoint = new Point((point.X - _offsetX) / _scale, (point.Y - _offsetY) / _scale);
        var hit = HitTest(scene, scenePoint);
        SelectedId = hit?.Id;
        _dragLayer = hit;
        _dragStart = scenePoint;
        _startX = hit?.Num("x", Time) ?? 0;
        _startY = hit?.Num("y", Time) ?? 0;
        LayerTouched?.Invoke(hit);
        InvalidateVisual();
    }

    protected override void OnPointerMoved(PointerEventArgs e)
    {
        base.OnPointerMoved(e);
        if (_dragLayer is null || e.GetCurrentPoint(this).Properties.IsLeftButtonPressed == false) return;
        var point = e.GetPosition(this);
        var scenePoint = new Point((point.X - _offsetX) / _scale, (point.Y - _offsetY) / _scale);
        _dragLayer.ApplyProp("x", Time, _startX + scenePoint.X - _dragStart.X);
        _dragLayer.ApplyProp("y", Time, _startY + scenePoint.Y - _dragStart.Y);
        LayerDragged?.Invoke(_dragLayer);
        InvalidateVisual();
    }

    protected override void OnPointerReleased(PointerReleasedEventArgs e)
    {
        base.OnPointerReleased(e);
        _dragLayer = null;
    }

    private Layer? HitTest(Scene scene, Point point)
    {
        var ordered = scene.OrderedLayers().ToList();
        for (var i = ordered.Count - 1; i >= 0; i--)
        {
            var layer = ordered[i].Layer;
            if (!layer.VisibleAt(Time)) continue;
            if (layer.Type is "group" or "particles") continue;
            var w = Math.Max(40, Math.Abs(layer.Num("w", Time)));
            var h = Math.Max(Math.Abs(layer.Num("h", Time)), layer.Num("fontSize", Time));
            var x = layer.Num("x", Time);
            var y = layer.Num("y", Time);
            if (point.X >= x - w / 2 && point.X <= x + w / 2 && point.Y >= y - h / 2 && point.Y <= y + h / 2)
            {
                return layer;
            }
        }
        return null;
    }
}

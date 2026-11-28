using Avalonia;
using Avalonia.Media.Imaging;
using MotionStudio.Model;

namespace MotionStudio.Render;

public static class Thumbnails
{
    public static RenderTargetBitmap Render(Scene scene, int width, int height, double time = 0)
    {
        var bitmap = new RenderTargetBitmap(new PixelSize(Math.Max(2, width), Math.Max(2, height)), new Vector(96, 96));
        using (var context = bitmap.CreateDrawingContext())
        {
            var scale = Math.Min(width / (double)scene.Width, height / (double)scene.Height);
            var offsetX = (width - scene.Width * scale) / 2;
            var offsetY = (height - scene.Height * scale) / 2;
            using (context.PushClip(new Rect(0, 0, width, height)))
            using (context.PushTransform(Matrix.CreateTranslation(offsetX, offsetY)))
            using (context.PushTransform(Matrix.CreateScale(scale, scale)))
            {
                ScenePainter.Draw(context, scene, time);
            }
        }
        return bitmap;
    }
}

using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace YelvDesktop.Controls;

/// <summary>
/// Renders a Material Symbols geometry from Themes/Icons.xaml.
/// Colours follow the inherited Foreground brush so icons sit inside any
/// Button/Chip/TextBlock context without extra wiring.
/// </summary>
public sealed class Icon : Control
{
    public static readonly DependencyProperty DataProperty = DependencyProperty.Register(
        nameof(Data), typeof(Geometry), typeof(Icon),
        new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    /// <summary>Source viewBox side of the geometry (Material Symbols use 960).</summary>
    public static readonly DependencyProperty BoxProperty = DependencyProperty.Register(
        nameof(Box), typeof(double), typeof(Icon),
        new FrameworkPropertyMetadata(960.0, FrameworkPropertyMetadataOptions.AffectsRender));

    static Icon()
    {
        ForegroundProperty.OverrideMetadata(typeof(Icon), new FrameworkPropertyMetadata(Brushes.White));
    }

    public Icon()
    {
        Focusable = false;
        IsTabStop = false;
        SnapsToDevicePixels = true;
        UseLayoutRounding = true;
    }

    public Geometry? Data
    {
        get => (Geometry?)GetValue(DataProperty);
        set => SetValue(DataProperty, value);
    }

    public double Box
    {
        get => (double)GetValue(BoxProperty);
        set => SetValue(BoxProperty, value);
    }

    protected override Size MeasureOverride(Size availableSize)
    {
        var w = double.IsNaN(Width) ? 20 : Width;
        var h = double.IsNaN(Height) ? 20 : Height;
        return new Size(w, h);
    }

    protected override void OnRender(DrawingContext dc)
    {
        var geometry = Data;
        var brush = Foreground;
        if (geometry == null || brush == null) return;
        var side = Math.Min(RenderSize.Width, RenderSize.Height);
        if (side <= 0) return;
        var scale = side / Math.Max(1, Box);
        var ox = (RenderSize.Width - side) / 2;
        var oy = (RenderSize.Height - side) / 2;
        var transform = new TransformGroup();
        transform.Children.Add(new TranslateTransform(0, Box));
        transform.Children.Add(new ScaleTransform(scale, scale));
        transform.Children.Add(new TranslateTransform(ox, oy));
        dc.PushTransform(transform);
        dc.DrawGeometry(brush, null, geometry);
        dc.Pop();
    }
}

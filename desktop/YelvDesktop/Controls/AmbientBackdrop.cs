using System.Windows;
using System.Windows.Media;

namespace YelvDesktop.Controls;

/// <summary>
/// Page backdrop: near-black base plus a colour wash at the top that fades
/// into the background. Tint is normally the accent colour or the dominant
/// colour of the cover, mirroring the phone UI.
/// </summary>
public sealed class AmbientBackdrop : FrameworkElement
{
    public static readonly DependencyProperty TintProperty = DependencyProperty.Register(
        nameof(Tint), typeof(Color), typeof(AmbientBackdrop),
        new FrameworkPropertyMetadata(Color.FromRgb(0x12, 0x12, 0x12), FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty IntensityProperty = DependencyProperty.Register(
        nameof(Intensity), typeof(double), typeof(AmbientBackdrop),
        new FrameworkPropertyMetadata(1.0, FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty BaseColorProperty = DependencyProperty.Register(
        nameof(BaseColor), typeof(Color), typeof(AmbientBackdrop),
        new FrameworkPropertyMetadata(Color.FromRgb(0x12, 0x12, 0x12), FrameworkPropertyMetadataOptions.AffectsRender));

    public Color Tint
    {
        get => (Color)GetValue(TintProperty);
        set => SetValue(TintProperty, value);
    }

    public double Intensity
    {
        get => (double)GetValue(IntensityProperty);
        set => SetValue(IntensityProperty, value);
    }

    public Color BaseColor
    {
        get => (Color)GetValue(BaseColorProperty);
        set => SetValue(BaseColorProperty, value);
    }

    protected override void OnRender(DrawingContext dc)
    {
        var w = ActualWidth;
        var h = ActualHeight;
        if (w <= 0 || h <= 0) return;
        var rect = new Rect(0, 0, w, h);
        var baseBrush = new SolidColorBrush(BaseColor);
        baseBrush.Freeze();
        dc.DrawRectangle(baseBrush, null, rect);

        var strength = Math.Clamp(Intensity, 0, 1.6);
        if (strength <= 0.01 || Tint.A == 0) return;

        var baseColor = Color.FromRgb((byte)(Tint.R * 0.78), (byte)(Tint.G * 0.78), (byte)(Tint.B * 0.78));
        var top = baseColor;
        top.A = (byte)Math.Clamp(58 * strength, 0, 255);
        var glow = baseColor;
        glow.A = (byte)Math.Clamp(20 * strength, 0, 255);
        var wide = baseColor;
        wide.A = 0;

        var vertical = new LinearGradientBrush
        {
            StartPoint = new Point(0, 0),
            EndPoint = new Point(0, 1),
            GradientStops =
            {
                new GradientStop(top, 0),
                new GradientStop(glow, 0.3),
                new GradientStop(wide, 0.66),
            },
        };
        vertical.Freeze();
        dc.DrawRectangle(vertical, null, rect);

        var radial = new RadialGradientBrush
        {
            Center = new Point(0.18, -0.08),
            GradientOrigin = new Point(0.18, -0.08),
            RadiusX = 0.62,
            RadiusY = 0.5,
            GradientStops =
            {
                new GradientStop(glow, 0),
                new GradientStop(wide, 1),
            },
        };
        radial.Freeze();
        dc.DrawRectangle(radial, null, rect);
    }
}

using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace YelvDesktop.Controls;

/// <summary>
/// Rounded album art. Paints the bitmap as the Border background so the
/// corner radius stays antialiased (a clipped child Image would not be).
/// Falls back to a soft gradient tile when the track has no artwork.
/// </summary>
public sealed class CoverImage : Border
{
    public static readonly DependencyProperty SourceProperty = DependencyProperty.Register(
        nameof(Source), typeof(ImageSource), typeof(CoverImage),
        new FrameworkPropertyMetadata(null, OnVisualChanged));

    public static readonly DependencyProperty SourceRadiusProperty = DependencyProperty.Register(
        nameof(SourceRadius), typeof(CornerRadius), typeof(CoverImage),
        new FrameworkPropertyMetadata(new CornerRadius(8), OnRadiusChanged));

    static readonly LinearGradientBrush Placeholder = CreatePlaceholder();

    static LinearGradientBrush CreatePlaceholder()
    {
        var brush = new LinearGradientBrush(Color.FromRgb(0x35, 0x35, 0x35), Color.FromRgb(0x1A, 0x1A, 0x1A), 45);
        brush.Freeze();
        return brush;
    }

    public CoverImage()
    {
        SnapsToDevicePixels = true;
        UseLayoutRounding = true;
        CornerRadius = new CornerRadius(8);
        Background = Placeholder;
    }

    protected override Size ArrangeOverride(Size finalSize)
    {
        var size = base.ArrangeOverride(finalSize);
        ApplyChildVisibility();
        return size;
    }

    public ImageSource? Source
    {
        get => (ImageSource?)GetValue(SourceProperty);
        set => SetValue(SourceProperty, value);
    }

    public CornerRadius SourceRadius
    {
        get => (CornerRadius)GetValue(SourceRadiusProperty);
        set => SetValue(SourceRadiusProperty, value);
    }

    static void OnRadiusChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        ((CoverImage)d).CornerRadius = (CornerRadius)e.NewValue;
    }

    static void OnChildChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
        => ((CoverImage)d).ApplyChildVisibility();

    void ApplyChildVisibility()
    {
        if (Child is not UIElement element) return;
        var target = Source == null ? Visibility.Visible : Visibility.Collapsed;
        if (element.Visibility != target) element.Visibility = target;
    }

    static void OnVisualChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        var cover = (CoverImage)d;
        var source = (ImageSource?)e.NewValue;
        if (source == null)
        {
            cover.Background = Placeholder;
            cover.ApplyChildVisibility();
            return;
        }
        var brush = new ImageBrush(source)
        {
            Stretch = Stretch.UniformToFill,
            AlignmentX = AlignmentX.Center,
            AlignmentY = AlignmentY.Center,
        };
        RenderOptions.SetBitmapScalingMode(brush, BitmapScalingMode.HighQuality);
        brush.Freeze();
        cover.Background = brush;
        cover.ApplyChildVisibility();
    }
}

using System.Windows;
using System.Windows.Media;
using System.Windows.Threading;

namespace YelvDesktop.Controls;

/// <summary>Four bouncing bars that mark the currently playing row.</summary>
public sealed class PlayingBars : FrameworkElement
{
    public static readonly DependencyProperty FillProperty = DependencyProperty.Register(
        nameof(Fill), typeof(Brush), typeof(PlayingBars),
        new FrameworkPropertyMetadata(Brushes.White, FrameworkPropertyMetadataOptions.AffectsRender));

    public static readonly DependencyProperty PlayingProperty = DependencyProperty.Register(
        nameof(Playing), typeof(bool), typeof(PlayingBars),
        new FrameworkPropertyMetadata(true, OnPlayingChanged));

    readonly DispatcherTimer _timer;
    readonly double[] _phases = { 0.0, 1.9, 3.4, 5.1 };
    double _time;

    public PlayingBars()
    {
        Width = 16;
        Height = 15;
        IsHitTestVisible = false;
        _timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(60) };
        _timer.Tick += (_, _) =>
        {
            _time += 0.06;
            InvalidateVisual();
        };
        Loaded += (_, _) => Sync();
        Unloaded += (_, _) => _timer.Stop();
        IsVisibleChanged += (_, _) => Sync();
    }

    public Brush Fill
    {
        get => (Brush)GetValue(FillProperty);
        set => SetValue(FillProperty, value);
    }

    public bool Playing
    {
        get => (bool)GetValue(PlayingProperty);
        set => SetValue(PlayingProperty, value);
    }

    static void OnPlayingChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
        => ((PlayingBars)d).Sync();

    void Sync()
    {
        if (Playing && IsLoaded && IsVisible) _timer.Start();
        else _timer.Stop();
        InvalidateVisual();
    }

    protected override void OnRender(DrawingContext dc)
    {
        if (ActualWidth <= 0 || ActualHeight <= 0 || Fill == null) return;
        const int bars = 4;
        var gap = ActualWidth * 0.16;
        var barWidth = (ActualWidth - gap * (bars - 1)) / bars;
        var radius = barWidth / 2;
        for (var i = 0; i < bars; i++)
        {
            var min = 0.22;
            var max = 1.0;
            var level = Playing
                ? min + (max - min) * (0.5 + 0.5 * Math.Sin(_time * 6.2 + _phases[i]))
                : min;
            var barHeight = Math.Max(barWidth, ActualHeight * level);
            var x = i * (barWidth + gap);
            var y = ActualHeight - barHeight;
            dc.DrawRoundedRectangle(Fill, null, new Rect(x, y, barWidth, barHeight), radius, radius);
        }
    }
}

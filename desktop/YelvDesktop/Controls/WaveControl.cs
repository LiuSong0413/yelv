using System.Windows;
using System.Windows.Media;

namespace YelvDesktop;

/// Mirrors the phone's bar visualizer: rounded bars, mirrored around the centre line.
/// Animation is driven by CompositionTarget.Rendering so it tracks the display refresh rate
/// instead of a background-priority DispatcherTimer.
public sealed class WaveControl : FrameworkElement
{
    public static readonly DependencyProperty LevelsProperty = DependencyProperty.Register(
        nameof(Levels), typeof(float[]), typeof(WaveControl),
        new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    public float[]? Levels
    {
        get => (float[]?)GetValue(LevelsProperty);
        set => SetValue(LevelsProperty, value);
    }

    public static readonly DependencyProperty PlayingProperty = DependencyProperty.Register(
        nameof(Playing), typeof(bool), typeof(WaveControl),
        new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsRender));

    public bool Playing
    {
        get => (bool)GetValue(PlayingProperty);
        set => SetValue(PlayingProperty, value);
    }

    public static readonly DependencyProperty AccentProperty = DependencyProperty.Register(
        nameof(Accent), typeof(Brush), typeof(WaveControl),
        new FrameworkPropertyMetadata(Brushes.LimeGreen, FrameworkPropertyMetadataOptions.AffectsRender));

    public Brush Accent
    {
        get => (Brush)GetValue(AccentProperty);
        set => SetValue(AccentProperty, value);
    }

    readonly float[] _display = new float[WaveAnalyzer.Bars];
    bool _rendering;
    TimeSpan _lastFrame;
    double _simTime;
    double _lastDrawn = double.NaN;

    public WaveControl()
    {
        Loaded += (_, _) => StartRendering();
        Unloaded += (_, _) => StopRendering();
        IsVisibleChanged += (_, _) =>
        {
            if (IsVisible) StartRendering();
            else StopRendering();
        };
    }

    void StartRendering()
    {
        if (_rendering) return;
        _rendering = true;
        _lastFrame = TimeSpan.Zero;
        CompositionTarget.Rendering += OnFrame;
    }

    void StopRendering()
    {
        if (!_rendering) return;
        _rendering = false;
        CompositionTarget.Rendering -= OnFrame;
    }

    void OnFrame(object? sender, EventArgs e)
    {
        if (!_rendering) return;
        var now = e is RenderingEventArgs args ? args.RenderingTime : TimeSpan.Zero;
        var dt = _lastFrame == TimeSpan.Zero ? 1.0 / 60.0 : Math.Min(0.1, (now - _lastFrame).TotalSeconds);
        _lastFrame = now;

        var source = Levels;
        var energy = source == null ? 0f : source.Max();
        var silent = energy < 0.02f;
        var gravity = (float)Math.Max(0.0001, 1 - Math.Exp(-10 * dt));
        var attack = (float)Math.Max(0.0001, 1 - Math.Exp(-42 * dt));
        var changed = false;
        for (var i = 0; i < _display.Length; i++)
        {
            float goal;
            if (!Playing) goal = 0;
            else if (source != null && !silent) goal = source[i];
            else
            {
                _simTime += dt;
                var x = i / (float)(_display.Length - 1);
                var env = Math.Sin(Math.PI * x);
                var a = Math.Sin(_simTime * 3.1 + x * 9.2);
                var b = Math.Sin(_simTime * 5.4 - x * 14);
                var beat = 0.62 + 0.38 * Math.Max(0, Math.Sin(_simTime * 2.4 * Math.PI));
                goal = (float)Math.Clamp(env * (0.42 + 0.33 * a + 0.25 * b) * beat, 0.04, 1);
            }
            var before = _display[i];
            _display[i] += (goal - _display[i]) * (goal > _display[i] ? attack : gravity);
            if (Math.Abs(before - _display[i]) > 0.002) changed = true;
        }
        var sum = 0.0;
        foreach (var v in _display) sum += v;
        if (changed || Math.Abs(sum - _lastDrawn) > 0.01)
        {
            _lastDrawn = sum;
            InvalidateVisual();
        }
    }

    protected override void OnRender(DrawingContext dc)
    {
        var w = ActualWidth;
        var h = ActualHeight;
        if (w <= 0 || h <= 0) return;
        var n = _display.Length;
        var slot = w / n;
        var barW = slot * 0.46;
        var gap = (slot - barW) / 2;
        var mid = h / 2;
        var maxHalf = h * 0.44;
        var radius = barW / 2;
        var brush = Accent;
        for (var i = 0; i < n; i++)
        {
            var level = Math.Clamp(_display[i], 0f, 1f);
            var half = Math.Max(barW * 0.55, level * maxHalf);
            dc.DrawRoundedRectangle(brush, null,
                new Rect(i * slot + gap, mid - half, barW, half * 2), radius, radius);
        }
    }
}

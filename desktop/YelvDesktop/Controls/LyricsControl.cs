using System.Globalization;
using System.Windows;
using System.Windows.Input;
using System.Windows.Media;

namespace YelvDesktop;

/// Distance-faded lyric lines with an optional translation under each, auto-centred on the active cue.
/// Rendering is driven by CompositionTarget.Rendering so scrolling stays smooth at the display refresh rate;
/// FormattedText instances are cached because laying out every visible line on every frame was the main
/// source of the low frame rate.
public sealed class LyricsControl : FrameworkElement
{
    public static readonly DependencyProperty LinesProperty = DependencyProperty.Register(
        nameof(Lines), typeof(List<LyricLine>), typeof(LyricsControl),
        new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender, OnLinesChanged));

    public List<LyricLine>? Lines
    {
        get => (List<LyricLine>?)GetValue(LinesProperty);
        set => SetValue(LinesProperty, value);
    }

    public static readonly DependencyProperty PositionMsProperty = DependencyProperty.Register(
        nameof(PositionMs), typeof(double), typeof(LyricsControl),
        new FrameworkPropertyMetadata(0.0, FrameworkPropertyMetadataOptions.AffectsRender));

    public double PositionMs
    {
        get => (double)GetValue(PositionMsProperty);
        set => SetValue(PositionMsProperty, value);
    }

    public static readonly DependencyProperty CompactProperty = DependencyProperty.Register(
        nameof(Compact), typeof(bool), typeof(LyricsControl),
        new FrameworkPropertyMetadata(false, FrameworkPropertyMetadataOptions.AffectsRender));

    public bool Compact
    {
        get => (bool)GetValue(CompactProperty);
        set => SetValue(CompactProperty, value);
    }

    public Action<long>? Seek { get; set; }

    public static readonly DependencyProperty AccentProperty = DependencyProperty.Register(
        nameof(Accent), typeof(Brush), typeof(LyricsControl),
        new FrameworkPropertyMetadata(Brushes.LimeGreen, FrameworkPropertyMetadataOptions.AffectsRender));

    public Brush Accent
    {
        get => (Brush)GetValue(AccentProperty);
        set => SetValue(AccentProperty, value);
    }

    readonly List<(Rect Rect, long Time)> _hits = new();
    readonly Dictionary<TextKey, FormattedText> _texts = new();
    readonly Dictionary<int, SolidColorBrush> _faded = new();
    static readonly Typeface Face = new(new FontFamily("Microsoft YaHei UI, Segoe UI"), FontStyles.Normal, FontWeights.Normal, FontStretches.Normal);
    static readonly Typeface BoldFace = new(new FontFamily("Microsoft YaHei UI, Segoe UI"), FontStyles.Normal, FontWeights.Bold, FontStretches.Normal);

    double _offset;
    double _lastDrawnOffset = double.NaN;
    int _lastActive = -2;
    double _cacheWidth = -1;
    bool _rendering;
    TimeSpan _lastFrame;

    readonly record struct TextKey(string Text, int Size, bool Bold, int Width);

    public LyricsControl()
    {
        ClipToBounds = true;
        Loaded += (_, _) => StartRendering();
        Unloaded += (_, _) => StopRendering();
        IsVisibleChanged += (_, _) =>
        {
            if (IsVisible) StartRendering();
            else StopRendering();
        };
        MouseLeftButtonDown += OnClick;
    }

    static void OnLinesChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        var control = (LyricsControl)d;
        control._texts.Clear();
        control._offset = 0;
        control._lastDrawnOffset = double.NaN;
        control._lastActive = -2;
        control.InvalidateVisual();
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

        var active = ActiveIndex();
        var target = ScrollTarget(active);
        if (double.IsNaN(target)) return;
        // Exponential follow, framerate independent.
        var k = 1 - Math.Exp(-11 * dt);
        _offset += (target - _offset) * k;
        if (Math.Abs(target - _offset) < 0.12) _offset = target;

        if (active != _lastActive || Math.Abs(_offset - _lastDrawnOffset) > 0.08)
        {
            _lastActive = active;
            _lastDrawnOffset = _offset;
            InvalidateVisual();
        }
    }

    int ActiveIndex()
    {
        var lines = Lines;
        if (lines == null || lines.Count == 0 || lines[0].TimeMs < 0) return -1;
        var idx = -1;
        for (var i = 0; i < lines.Count; i++)
            if (lines[i].TimeMs <= PositionMs) idx = i;
        return Math.Max(0, idx);
    }

    double LineHeight(int i, int active)
    {
        // Measured, not estimated: wrapped lines are taller than one line box and
        // estimating here is what made neighbouring lines overlap.
        var size = SizeFor(i, active);
        var line = Lines![i];
        var h = TextOf(line.Text, size, i == active).Height + (i == active ? 26 : 14);
        if (line.Translation.Length > 0)
            h += TextOf(line.Translation, size * 0.66, i == active).Height + 3 + (i == active ? 9 : 0);
        return h;
    }

    double SizeFor(int i, int active)
    {
        var baseSize = Compact ? 26.0 : 38.0;
        if (i == active) return baseSize;
        var d = Math.Abs(i - active);
        return d switch { 1 => baseSize * 0.64, 2 => baseSize * 0.56, _ => baseSize * 0.5 };
    }

    double ScrollTarget(int active)
    {
        var lines = Lines;
        if (lines == null || active < 0) return _offset;
        var y = 0.0;
        for (var i = 0; i < active; i++) y += LineHeight(i, active);
        return y - ActualHeight * 0.36;
    }

    void OnClick(object sender, MouseButtonEventArgs e)
    {
        var p = e.GetPosition(this);
        foreach (var (rect, time) in _hits)
            if (rect.Contains(p) && time >= 0) { Seek?.Invoke(time); return; }
    }

    FormattedText TextOf(string text, double size, bool bold)
    {
        var width = (int)Math.Round(Math.Max(40, ActualWidth - 56));
        var key = new TextKey(text, (int)Math.Round(size * 2), bold, width);
        if (_texts.TryGetValue(key, out var cached)) return cached;
        var ft = new FormattedText(text, CultureInfo.CurrentCulture, FlowDirection.LeftToRight,
            bold ? BoldFace : Face, size, Brushes.White, 1.0)
        {
            MaxTextWidth = width,
            TextAlignment = TextAlignment.Center,
        };
        if (_texts.Count > 800) _texts.Clear();
        _texts[key] = ft;
        return ft;
    }

    SolidColorBrush Faded(double alpha)
    {
        var key = (int)Math.Round(alpha * 255);
        if (_faded.TryGetValue(key, out var brush)) return brush;
        brush = new SolidColorBrush(Color.FromArgb((byte)key, 255, 255, 255));
        brush.Freeze();
        _faded[key] = brush;
        return brush;
    }

    protected override void OnRender(DrawingContext dc)
    {
        _hits.Clear();
        var w = ActualWidth;
        var h = ActualHeight;
        if (w <= 0 || h <= 0) return;
        if (Math.Abs(w - _cacheWidth) > 0.5)
        {
            _cacheWidth = w;
            _texts.Clear();
        }
        var lines = Lines;
        if (lines == null || lines.Count == 0)
        {
            DrawCentered(dc, "暂无歌词", w / 2, h / 2, 18, Brushes.White, 0.45);
            return;
        }
        var active = ActiveIndex();
        var y = -_offset + (Compact ? 28 : 96);
        for (var i = 0; i < lines.Count; i++)
        {
            var line = lines[i];
            var lh = LineHeight(i, active);
            if (y + lh < -40) { y += lh; continue; }
            if (y > h) break;
            var size = SizeFor(i, active);
            var isActive = i == active;
            var alpha = isActive ? 1.0 : Math.Abs(i - active) switch { 1 => 0.62, 2 => 0.34, _ => 0.16 };
            var text = line.Text;
            if (text.Length > 0)
            {
                var ft = TextOf(text, size, isActive);
                // Dim the whole line, then draw it; cached brushes keep this allocation free.
                dc.PushOpacity(alpha);
                dc.DrawText(ft, new Point(28, y));
                dc.Pop();
                _hits.Add((new Rect(0, y, w, ft.Height + 8), line.TimeMs));
                var ty = y + ft.Height + 3;
                if (line.Translation.Length > 0)
                {
                    var tsize = size * 0.66;
                    var tft = TextOf(line.Translation, tsize, isActive);
                    var brush = isActive ? Accent : Faded(alpha * 0.75);
                    dc.DrawText(tft, new Point(36, ty));
                }
                if (isActive)
                {
                    var barY = ty + (line.Translation.Length > 0 ? TextOf(line.Translation, size * 0.66, true).Height + 3 : 0) + 6;
                    dc.DrawRoundedRectangle(Accent, null, new Rect(w / 2 - 11, barY, 22, 3), 1.5, 1.5);
                }
            }
            y += lh;
        }
    }

    static void DrawCentered(DrawingContext dc, string text, double x, double y, double size, Brush brush, double opacity)
    {
        var ft = new FormattedText(text, CultureInfo.CurrentCulture, FlowDirection.LeftToRight, Face, size, brush, 1.0);
        ft.TextAlignment = TextAlignment.Center;
        dc.PushOpacity(opacity);
        dc.DrawText(ft, new Point(x - ft.Width / 2, y - ft.Height / 2));
        dc.Pop();
    }
}

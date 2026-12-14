using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Threading;

namespace YelvDesktop.Views;

public partial class PlayerBar : UserControl
{
    readonly DispatcherTimer _timer;
    bool _dragging;
    double _holdMs = double.NaN;
    DateTime _holdUntil;
    DateTime _lastSeek;

    public PlayerBar()
    {
        InitializeComponent();
        _timer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(200) };
        _timer.Tick += (_, _) => Tick();
        Loaded += (_, _) => { _timer.Start(); Tick(); };
        Unloaded += (_, _) => _timer.Stop();
        DataContextChanged += (_, _) =>
        {
            if (DataContext is MainVm vm)
            {
                vm.PropertyChanged += OnVmChanged;
                UpdateCoverState();
            }
        };
        Progress.AddHandler(PreviewMouseLeftButtonDownEvent, new MouseButtonEventHandler(OnProgressDown), true);
        Progress.AddHandler(PreviewMouseMoveEvent, new MouseEventHandler(OnProgressMove), true);
        Progress.AddHandler(MouseLeftButtonUpEvent, new MouseButtonEventHandler(OnProgressUp), true);
        Progress.LostMouseCapture += (_, _) =>
        {
            if (_dragging && Mouse.LeftButton == MouseButtonState.Pressed)
            {
                Progress.CaptureMouse();
                return;
            }
            _dragging = false;
        };
        BarRoot.PreviewMouseLeftButtonDown += (s, e) => { if (e.ClickCount == 2) OnBarDoubleClick(s, e); };
        CoverHost.MouseEnter += (_, _) => CoverHover.Visibility = Visibility.Visible;
        CoverHost.MouseLeave += (_, _) => CoverHover.Visibility = Visibility.Collapsed;
    }

    MainVm? Vm => DataContext as MainVm;

    void OnVmChanged(object? sender, System.ComponentModel.PropertyChangedEventArgs e)
    {
        if (e.PropertyName is nameof(MainVm.Current) or "" or nameof(MainVm.IsPlaying)) UpdateCoverState();
    }

    void UpdateCoverState()
    {
        var vm = Vm;
        if (vm == null) return;
        var has = vm.Current != null;
        CoverHost.Opacity = has ? 1 : 0.4;
    }

    void Tick()
    {
        var vm = Vm;
        if (vm == null) return;
        var holding = _dragging || (!double.IsNaN(_holdMs) && DateTime.UtcNow <= _holdUntil
            && Math.Abs(vm.PositionMs - _holdMs) >= 800);
        if (!holding)
        {
            _holdMs = double.NaN;
            Progress.Maximum = Math.Max(1, vm.DurationMs);
            Progress.Value = vm.PositionMs;
        }
        var has = vm.Current != null;
        var shown = holding ? Progress.Value : vm.PositionMs;
        PosText.Text = has ? Format.Duration((long)shown) : "0:00";
        DurText.Text = !has ? "0:00"
            : vm.DurationMs > 0 ? Format.Duration((long)vm.DurationMs)
            : "直播";
    }

    void OnProgressDown(object sender, MouseButtonEventArgs e)
    {
        if (Vm is not { DurationMs: > 0 }) return;
        _dragging = true;
        Progress.CaptureMouse();
        ApplySeek(e.GetPosition(Progress).X, force: true);
        // 吃掉点击，避免轨道的 RepeatButton 按步进把进度推走。
        e.Handled = true;
    }

    void OnProgressMove(object sender, MouseEventArgs e)
    {
        if (!_dragging || e.LeftButton != MouseButtonState.Pressed) return;
        ApplySeek(e.GetPosition(Progress).X, force: false);
    }

    void OnProgressUp(object sender, MouseButtonEventArgs e)
    {
        if (!_dragging) return;
        ApplySeek(e.GetPosition(Progress).X, force: true);
        EndDrag();
    }

    void EndDrag()
    {
        _dragging = false;
        if (Progress.IsMouseCaptured) Progress.ReleaseMouseCapture();
    }

    void ApplySeek(double x, bool force)
    {
        var vm = Vm;
        if (vm == null || vm.DurationMs <= 0) return;
        var ms = Math.Clamp(x / Math.Max(1, Progress.ActualWidth), 0, 1) * vm.DurationMs;
        _holdMs = ms;
        _holdUntil = DateTime.UtcNow.AddMilliseconds(700);
        Progress.Maximum = Math.Max(1, vm.DurationMs);
        Progress.Value = ms;
        PosText.Text = Format.Duration((long)ms);
        var now = DateTime.UtcNow;
        if (!force && (now - _lastSeek).TotalMilliseconds < 40) return;
        _lastSeek = now;
        vm.SeekCommand.Execute(ms);
    }

    void OnOpenPlayer(object sender, RoutedEventArgs e) => Vm?.OpenPlayerCommand.Execute(null);

    /// 双击播放条空白处开关播放页；点在按钮/滑条上时不触发。
    void OnBarDoubleClick(object sender, MouseButtonEventArgs e)
    {
        var src = e.OriginalSource as DependencyObject;
        while (src != null && src != BarRoot)
        {
            if (src is System.Windows.Controls.Primitives.ButtonBase or System.Windows.Controls.Slider or System.Windows.Controls.TextBox)
                return;
            src = System.Windows.Media.VisualTreeHelper.GetParent(src);
        }
        var vm = Vm;
        if (vm == null) return;
        if (vm.PlayerOpen) vm.ClosePlayerCommand.Execute(null);
        else vm.OpenPlayerCommand.Execute(null);
    }
}

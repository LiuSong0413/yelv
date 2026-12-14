using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Threading;

namespace YelvDesktop.Views;

public partial class PlayerBar : UserControl
{
    readonly DispatcherTimer _timer;
    bool _dragging;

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
        Progress.AddHandler(MouseLeftButtonUpEvent, new RoutedEventHandler(OnSeekEnd), true);
        Progress.PreviewMouseLeftButtonDown += (_, _) => _dragging = true;
        Progress.ValueChanged += OnSeek;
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
        if (!_dragging)
        {
            Progress.Maximum = Math.Max(1, vm.DurationMs);
            Progress.Value = vm.PositionMs;
        }
        var has = vm.Current != null;
        PosText.Text = has ? Format.Duration((long)vm.PositionMs) : "0:00";
        DurText.Text = !has ? "0:00"
            : vm.DurationMs > 0 ? Format.Duration((long)vm.DurationMs)
            : "直播";
    }

    void OnSeek(object sender, RoutedPropertyChangedEventArgs<double> e)
    {
        if (_dragging) Vm?.SeekCommand.Execute(e.NewValue);
    }

    void OnSeekEnd(object sender, RoutedEventArgs e)
    {
        _dragging = false;
        Vm?.SeekCommand.Execute(Progress.Value);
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

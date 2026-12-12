using System.ComponentModel;
using System.Globalization;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Media;

namespace YelvDesktop.Views;

public partial class ProfileView : UserControl
{
    /// <summary>排行榜一行：名次 + 歌曲 + 播放次数 / 累计收听。</summary>
    public sealed class RankRow
    {
        public int Index { get; set; }
        public Song Song { get; set; } = null!;
        public int Count { get; set; }
        public long ListenMs { get; set; }
        public string ListenText => "累计收听 " + Format.Listen(ListenMs);
    }

    MainVm? _vm;
    List<RankRow> _rows = new();
    string _signature = "";
    bool _built;

    public ProfileView()
    {
        InitializeComponent();
        Loaded += (_, _) => Attach();
        Unloaded += (_, _) => Detach();
        DataContextChanged += (_, _) => Attach();
    }

    MainVm? Vm => DataContext as MainVm;

    void Attach()
    {
        var vm = Vm;
        if (vm == null) return;
        if (!ReferenceEquals(vm, _vm))
        {
            Detach();
            _vm = vm;
            vm.PropertyChanged += OnVmChanged;
            vm.State.Changed += OnStateChanged;
        }
        Rebuild();
    }

    void Detach()
    {
        if (_vm == null) return;
        _vm.PropertyChanged -= OnVmChanged;
        _vm.State.Changed -= OnStateChanged;
        _vm = null;
    }

    void OnVmChanged(object? sender, PropertyChangedEventArgs e)
    {
        // 统计数字由卡片直接绑定；这里只在整库刷新（PropertyName 为空）时重建排行。
        if (e.PropertyName is "")
            Dispatcher.BeginInvoke(new Action(Rebuild));
    }

    void OnStateChanged() => Dispatcher.BeginInvoke(new Action(Rebuild));

    /// <summary>汇总数字由顶部统计卡直接绑定，这里只刷新排行与空状态。</summary>
    void Rebuild()
    {
        var vm = _vm;
        if (vm == null) return;

        var rows = vm.State.Ranking(vm.Lib)
            .Select((r, i) => new RankRow
            {
                Index = i + 1,
                Song = r.Song,
                Count = r.Count,
                ListenMs = r.ListenMs,
            })
            .ToList();

        // 播放中的收听时长每秒都在涨，只有名次/次数变化时才重建列表，避免 hover 被打断。
        var signature = string.Join("|", rows.Select(r => r.Song.Id + ":" + r.Count));
        if (_built && signature == _signature) return;
        _built = true;
        _signature = signature;
        _rows = rows;

        Rank.ItemsSource = rows;
        RankCount.Text = rows.Count == 0 ? "" : "共 " + rows.Count + " 首";
        RankSection.Visibility = rows.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        EmptyPanel.Visibility = rows.Count == 0 ? Visibility.Visible : Visibility.Collapsed;
    }

    void OnPlayRow(object sender, RoutedEventArgs e)
    {
        var vm = _vm;
        if (vm == null) return;
        if (sender is not FrameworkElement { DataContext: RankRow row }) return;
        if (row.Index < 1 || row.Index > _rows.Count) return;
        // 排行榜即播放队列，保留下标对齐（不因「不喜欢」过滤而错位）
        vm.PlaySongs(_rows.Select(r => r.Song).ToList(), row.Index - 1, includeDisliked: true);
    }
}

/// <summary>名次颜色：前三名品牌绿，其余三级灰。</summary>
public sealed class RankBrushConverter : IValueConverter
{
    public object Convert(object value, Type targetType, object parameter, CultureInfo culture)
    {
        var rank = value is int i ? i : 0;
        if (rank is >= 1 and <= 3)
            return Application.Current?.TryFindResource("AccentBrush") as Brush ?? Brushes.LimeGreen;
        return Application.Current?.TryFindResource("TextTertiaryBrush") as Brush ?? Brushes.Gray;
    }

    public object ConvertBack(object value, Type targetType, object parameter, CultureInfo culture) =>
        throw new NotSupportedException();
}

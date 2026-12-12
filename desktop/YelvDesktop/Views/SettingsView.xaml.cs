using System.ComponentModel;
using System.Diagnostics;
using System.IO;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Media;

namespace YelvDesktop.Views;

/// <summary>
/// 设置页：曲库目录、扫描过滤、主题色、两端同步与用户身份。
/// 行为沿用旧版 code-behind（直接读写 MainVm / Library），提示统一走 Dialogs。
/// </summary>
public partial class SettingsView : UserControl
{
    /// <summary>主题色圆点的一项：索引对应 MainVm.Accents。</summary>
    public sealed record AccentOption(int Index, string Hex, string Name);

    static readonly string[] AccentNames = { "品牌绿", "声波蓝", "暮光紫", "日落橙", "警示红", "霓虹粉" };

    MainVm? _hooked;

    public SettingsView()
    {
        InitializeComponent();
        Loaded += (_, _) => Hook();
        DataContextChanged += (_, _) => Hook();
    }

    MainVm? Vm => DataContext as MainVm;
    Window? Owner => Window.GetWindow(this);

    // ==================== 初始化 ====================

    void Hook()
    {
        var vm = Vm;
        if (vm == null) return;

        if (!ReferenceEquals(_hooked, vm))
        {
            if (_hooked != null) _hooked.PropertyChanged -= OnVmPropertyChanged;
            _hooked = vm;
            vm.PropertyChanged += OnVmPropertyChanged;
        }

        RootBox.Text = vm.Lib.Root;
        MinDur.Text = vm.Lib.MinDurationSec.ToString();
        MinSize.Text = vm.Lib.MinSizeKb.ToString();
        UserBox.Text = vm.UserId;
        if (AccentDots.ItemsSource == null) BuildAccentDots();
        Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Loaded, new Action(SyncAccentDots));
        UpdateSyncText();
        UpdateAvatar();
        if (!_deviceChecked) { _deviceChecked = true; vm.DetectDeviceCommand.Execute(null); }
        RootHint.Text = "";
        FilterHint.Text = "";
        UserHint.Text = "";
    }

    bool _deviceChecked;

    void BuildAccentDots()
    {
        AccentDots.ItemsSource = MainVm.Accents
            .Select((hex, i) => new AccentOption(i, hex, i < AccentNames.Length ? AccentNames[i] : $"主题色 {i + 1}"))
            .ToList();
    }

    void OnVmPropertyChanged(object? sender, PropertyChangedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        switch (e.PropertyName)
        {
            case nameof(MainVm.AccentIndex):
                Dispatcher.BeginInvoke(System.Windows.Threading.DispatcherPriority.Loaded, new Action(SyncAccentDots));
                break;
            case nameof(MainVm.SyncStatus):
            case nameof(MainVm.Syncing):
                Dispatcher.BeginInvoke(new Action(UpdateSyncText));
                break;
            case nameof(MainVm.SyncLog):
                Dispatcher.BeginInvoke(new Action(() =>
                {
                    SyncLogBox.ScrollToEnd();
                }));
                break;
        }
    }

    void UpdateSyncText()
    {
        var vm = Vm;
        if (vm == null) return;
        SyncText.Text = string.IsNullOrWhiteSpace(vm.SyncStatus)
            ? (vm.Syncing ? "正在同步…" : "尚未同步")
            : vm.SyncStatus;
    }

    void UpdateAvatar()
    {
        var text = UserBox.Text.Trim();
        AvatarGlyph.Text = text.Length > 0 ? text[..1].ToUpperInvariant() : "夜";
    }

    void OnUserTextChanged(object sender, TextChangedEventArgs e) => UpdateAvatar();

    // ==================== 主题色 ====================

    void SyncAccentDots()
    {
        var vm = Vm;
        if (vm == null) return;
        if (AccentDots.ItemsSource != null) AccentDots.UpdateLayout();
        for (var i = 0; i < AccentDots.Items.Count; i++)
        {
            var container = AccentDots.ItemContainerGenerator.ContainerFromIndex(i);
            if (container == null) continue;
            var dot = FindDescendant<ToggleButton>(container);
            if (dot != null) dot.IsChecked = i == vm.AccentIndex;
        }
    }

    static T? FindDescendant<T>(DependencyObject root) where T : DependencyObject
    {
        if (root is T hit) return hit;
        var count = VisualTreeHelper.GetChildrenCount(root);
        for (var i = 0; i < count; i++)
        {
            if (FindDescendant<T>(VisualTreeHelper.GetChild(root, i)) is { } found) return found;
        }
        return null;
    }

    void OnAccentClick(object sender, RoutedEventArgs e)
    {
        if (sender is ToggleButton { Tag: int index })
            Vm?.SetAccentCommand.Execute(index.ToString());
        SyncAccentDots();
    }

    // ==================== 音乐库 ====================

    void OnApplyRoot(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        var root = RootBox.Text.Trim();
        if (root.Length == 0)
        {
            Dialogs.Info(Owner, "目录不能为空", "请填写曲库目录，例如 D:\\Music\\MusicFile。");
            return;
        }
        if (!Directory.Exists(root))
        {
            Dialogs.Info(Owner, "目录不存在", $"找不到「{root}」。\n请检查路径后重试。");
            return;
        }
        vm.Lib.Root = root;
        vm.Refresh();
        RootHint.Text = $"已应用并扫描：{vm.Lib.Songs.Count} 首";
    }

    void OnOpenRoot(object sender, RoutedEventArgs e)
    {
        var root = RootBox.Text.Trim();
        if (root.Length == 0 || !Directory.Exists(root))
        {
            Dialogs.Info(Owner, "目录不存在", $"找不到「{root}」。\n请先把共用目录填好并点击「应用目录」。");
            return;
        }
        try
        {
            Process.Start(new ProcessStartInfo("explorer.exe", $"\"{root}\"") { UseShellExecute = true });
        }
        catch (Exception ex)
        {
            Dialogs.Info(Owner, "无法打开目录", ex.Message);
        }
    }

    void OnRescan(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        vm.Refresh();
        RootHint.Text = $"扫描完成：{vm.Lib.Songs.Count} 首";
    }

    // ==================== 扫描过滤 ====================

    void OnApplyFilter(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        if (!int.TryParse(MinDur.Text.Trim(), out var duration) || duration < 0)
        {
            Dialogs.Info(Owner, "时长格式不对", "「最短时长」请填写不小于 0 的整数（单位：秒）。");
            return;
        }
        if (!long.TryParse(MinSize.Text.Trim(), out var size) || size < 0)
        {
            Dialogs.Info(Owner, "体积格式不对", "「最小体积」请填写不小于 0 的整数（单位：KB）。");
            return;
        }
        vm.Lib.MinDurationSec = duration;
        vm.Lib.MinSizeKb = size;
        vm.Refresh();
        FilterHint.Text = $"已应用：≥ {duration} 秒 · ≥ {size} KB";
    }

    // ==================== 用户 ====================

    void OnSaveUser(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        vm.UserId = UserBox.Text.Trim();
        UserHint.Text = "已保存";
    }
}

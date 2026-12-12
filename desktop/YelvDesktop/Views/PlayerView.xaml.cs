using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using YelvDesktop.Controls;

namespace YelvDesktop.Views;

public partial class PlayerView : UserControl
{
    bool _hooked;

    public PlayerView()
    {
        InitializeComponent();
        Loaded += (_, _) => Hook();
        DataContextChanged += (_, _) => Hook();
        LyricsBody.Seek = ms => Vm?.SeekCommand.Execute((double)ms);
        ImmersiveLyrics.Seek = ms => Vm?.SeekCommand.Execute((double)ms);
    }

    MainVm? Vm => DataContext as MainVm;

    void Hook()
    {
        if (_hooked) return;
        var vm = Vm;
        if (vm == null) return;
        _hooked = true;
        vm.PropertyChanged += (_, e) =>
        {
            if (e.PropertyName is nameof(MainVm.PlayerMode) or nameof(MainVm.BlurCover) or "")
                Dispatcher.BeginInvoke(ApplyMode);
            if (e.PropertyName is nameof(MainVm.Current) or "")
                Dispatcher.BeginInvoke(OnCurrentChanged);
            if (e.PropertyName is nameof(MainVm.QueueOpen) or nameof(MainVm.InfoOpen) or "")
                Dispatcher.BeginInvoke(ApplyPanels);
            if (e.PropertyName is nameof(MainVm.IsFavorite) or nameof(MainVm.IsDisliked) or "")
                Dispatcher.BeginInvoke(ApplyMode);
        };
        vm.Wave.Published += levels => Dispatcher.BeginInvoke(() => WaveBody.Levels = levels);
        QueueList.ItemsSource = vm.QueueView;
        OnCurrentChanged();
        ApplyMode();
        ApplyPanels();
    }

    void OnCurrentChanged()
    {
        var vm = Vm;
        if (vm == null) return;
        var song = vm.Current;
        var art = song == null ? null : ArtCache.For(song, "", 900);
        BgImage.Source = art;
        CoverGlow.Source = art;
        var tint = song == null ? vm.AccentColor : Palette.Of(song, vm.Lib.SidecarDir);
        Backdrop.Tint = tint;
        var halo = new RadialGradientBrush
        {
            Center = new Point(0.5, 0.5),
            GradientOrigin = new Point(0.5, 0.5),
            RadiusX = 0.5,
            RadiusY = 0.5,
            GradientStops =
            {
                new GradientStop(Color.FromArgb(0x55, tint.R, tint.G, tint.B), 0),
                new GradientStop(Color.FromArgb(0x22, tint.R, tint.G, tint.B), 0.45),
                new GradientStop(Color.FromArgb(0, tint.R, tint.G, tint.B), 1),
            },
        };
        halo.Freeze();
        CoverHalo.Background = halo;
        BuildInfo(song);
    }

    void ApplyMode()
    {
        var vm = Vm;
        if (vm == null) return;
        var mode = vm.PlayerMode;
        CoverStage.Visibility = mode == 0 ? Visibility.Visible : Visibility.Collapsed;
        LyricsStage.Visibility = mode == 1 ? Visibility.Visible : Visibility.Collapsed;
        WaveStage.Visibility = mode == 2 ? Visibility.Visible : Visibility.Collapsed;
        ImmersiveStage.Visibility = mode == 3 ? Visibility.Visible : Visibility.Collapsed;
        ImmersiveBg.Visibility = mode == 3 ? Visibility.Visible : Visibility.Collapsed;
        CoverGlow.Visibility = mode == 0 && vm.BlurCover ? Visibility.Visible : Visibility.Collapsed;
        Mode0.IsChecked = mode == 0;
        Mode1.IsChecked = mode == 1;
        Mode2.IsChecked = mode == 2;
        Mode3.IsChecked = mode == 3;
    }

    void ApplyPanels()
    {
        var vm = Vm;
        if (vm == null) return;
        QueuePanel.Visibility = vm.QueueOpen ? Visibility.Visible : Visibility.Collapsed;
        InfoPanel.Visibility = vm.InfoOpen ? Visibility.Visible : Visibility.Collapsed;
    }

    void BuildInfo(Song? s)
    {
        InfoBody.Children.Clear();
        if (s == null)
        {
            InfoBody.Children.Add(Text("没有正在播放的歌曲", 13, "TextSecondaryBrush"));
            return;
        }
        InfoBody.Children.Add(Text(s.Title, 19, "TextPrimaryBrush", FontWeights.Bold));
        InfoBody.Children.Add(Text(s.Artist + (s.Album.Length > 0 ? " · " + s.Album : ""), 13, "TextSecondaryBrush", margin: new Thickness(0, 4, 0, 16)));

        void Row(string label, string value)
        {
            if (string.IsNullOrWhiteSpace(value)) return;
            var grid = new Grid { Margin = new Thickness(0, 0, 0, 10) };
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(86) });
            grid.ColumnDefinitions.Add(new ColumnDefinition { Width = new GridLength(1, GridUnitType.Star) });
            grid.Children.Add(Text(label, 12, "TextTertiaryBrush"));
            var val = Text(value, 12.5, "TextPrimaryBrush");
            val.TextWrapping = TextWrapping.Wrap;
            val.MaxWidth = 220;
            Grid.SetColumn(val, 1);
            grid.Children.Add(val);
            InfoBody.Children.Add(grid);
        }

        Row("专辑", s.Album);
        Row("年份", s.Year > 0 ? s.Year.ToString() : "");
        Row("风格", s.Genre);
        Row("厂牌", s.Label);
        Row("来源", s.Source);
        Row("ISRC", s.Isrc);
        Row("时长", Format.Duration(s.DurationMs));
        Row("文件", s.Path);

        if (s.Intro.Length > 0)
        {
            InfoBody.Children.Add(Hairline());
            InfoBody.Children.Add(Text("简介", 12, "TextTertiaryBrush", margin: new Thickness(0, 12, 0, 6)));
            InfoBody.Children.Add(Text(s.Intro, 12.5, "TextSecondaryBrush", wrap: true));
        }
        if (s.ArtistBio.Length > 0)
        {
            InfoBody.Children.Add(Hairline());
            InfoBody.Children.Add(Text("艺人", 12, "TextTertiaryBrush", margin: new Thickness(0, 12, 0, 6)));
            InfoBody.Children.Add(Text(s.ArtistBio, 12.5, "TextSecondaryBrush", wrap: true));
        }
        if (s.Copyright.Length > 0)
        {
            InfoBody.Children.Add(Hairline());
            InfoBody.Children.Add(Text(s.Copyright, 11, "TextTertiaryBrush", margin: new Thickness(0, 12, 0, 0), wrap: true));
        }
    }

    static TextBlock Text(string value, double size, string brushKey, FontWeight? weight = null, Thickness? margin = null, bool wrap = false)
    {
        var text = new TextBlock
        {
            Text = value,
            FontSize = size,
            TextWrapping = wrap ? TextWrapping.Wrap : TextWrapping.NoWrap,
            TextTrimming = wrap ? TextTrimming.None : TextTrimming.CharacterEllipsis,
            Margin = margin ?? new Thickness(0),
        };
        if (Application.Current.TryFindResource(brushKey) is Brush brush) text.Foreground = brush;
        if (weight.HasValue) text.FontWeight = weight.Value;
        return text;
    }

    static Border Hairline() => new()
    {
        Height = 1,
        Background = (Brush)Application.Current.FindResource("DividerBrush"),
        Margin = new Thickness(0, 8, 0, 0),
    };

    void OnMode0(object sender, RoutedEventArgs e) => Vm?.SetModeCommand.Execute("0");
    void OnMode1(object sender, RoutedEventArgs e) => Vm?.SetModeCommand.Execute("1");
    void OnMode2(object sender, RoutedEventArgs e) => Vm?.SetModeCommand.Execute("2");
    void OnMode3(object sender, RoutedEventArgs e) => Vm?.SetModeCommand.Execute("3");

    void OnClosePanel(object sender, RoutedEventArgs e) => Vm?.ToggleQueueCommand.Execute(null);
    void OnCloseInfo(object sender, RoutedEventArgs e) => Vm?.ToggleInfoPanelCommand.Execute(null);

    void OnTimer(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        var owner = Window.GetWindow(this);
        var input = Dialogs.Prompt(owner, "睡眠定时", "30", "分钟数，填 0 取消");
        if (input == null) return;
        if (!int.TryParse(input, out var minutes)) return;
        SleepTimer.Set(minutes, () => vm.Player.Pause());
        Dialogs.Info(owner, "睡眠定时", minutes <= 0 ? "已取消睡眠定时。" : $"将在 {minutes} 分钟后暂停播放。");
    }

    void OnQueueRemove(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null || sender is not Button btn) return;
        DependencyObject? node = btn;
        while (node != null && node is not ListBoxItem) node = VisualTreeHelper.GetParent(node);
        if (node is not ListBoxItem item) return;
        var index = QueueList.ItemContainerGenerator.IndexFromContainer(item);
        vm.Player.RemoveFromQueue(index);
        vm.QueueView.Clear();
        foreach (var s in vm.Player.Queue) vm.QueueView.Add(s);
    }
}

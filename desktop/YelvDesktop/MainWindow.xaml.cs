using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Media.Animation;
using System.Windows.Threading;
using YelvDesktop.Views;

namespace YelvDesktop;

public partial class MainWindow : Window
{
    readonly Dictionary<Page, UserControl> _pages = new();
    readonly Stack<(Page Page, string Arg)> _history = new();
    (Page Page, string Arg) _current = (Page.Home, "");

    public MainWindow()
    {
        InitializeComponent();
        DataContextChanged += (_, _) =>
        {
            if (DataContext is MainVm vm) Hook(vm);
        };
        Loaded += (_, _) =>
        {
            UpdateMaxGlyph();
            if (DataContext is MainVm vm) ShowPage(vm);
            // 空闲时预建各页的 XAML，避免第一次点媒体库/设置时现解析造成卡顿。
            Dispatcher.BeginInvoke(DispatcherPriority.ApplicationIdle, new Action(PreloadPages));
        };
        StateChanged += (_, _) => UpdateMaxGlyph();
        PreviewKeyDown += OnPreviewKey;
        MouseDown += OnMouseDown;
    }

    MainVm? Vm => DataContext as MainVm;

    void Hook(MainVm vm)
    {
        PlayerPage.DataContext = vm;
        vm.PropertyChanged += (_, e) =>
        {
            if (e.PropertyName is nameof(MainVm.Page) or nameof(MainVm.PageArg) or "")
                Dispatcher.BeginInvoke(() => ShowPage(vm));
            if (e.PropertyName is nameof(MainVm.PlayerOpen) or nameof(MainVm.QueueOpen))
                Dispatcher.BeginInvoke(() => ShowPage(vm));
            if (e.PropertyName is nameof(MainVm.Playlists) or nameof(MainVm.FavoriteSongs) or nameof(MainVm.DislikedSongs))
                Dispatcher.BeginInvoke(RebuildSidebar);
        };
        vm.State.Changed += () => Dispatcher.BeginInvoke(RebuildSidebar);
        QueueList.ItemsSource = vm.QueueView;
        RebuildSidebar();
        ShowPage(vm);
    }

    UserControl PageFor(Page p)
    {
        if (_pages.TryGetValue(p, out var hit)) return hit;
        UserControl view = p switch
        {
            Page.Home => new HomeView(),
            Page.Search => new SearchView(),
            Page.Discover => new DiscoverView(),
            Page.Library => new LibraryView(),
            Page.Settings => new SettingsView(),
            Page.Profile => new ProfileView(),
            _ => new DetailPage(),
        };
        _pages[p] = view;
        return view;
    }

    void PreloadPages()
    {
        foreach (var page in new[] { Page.Home, Page.Search, Page.Discover, Page.Library, Page.Settings, Page.Profile, Page.Album, Page.Smart })
        {
            try { _ = PageFor(page); }
            catch { }
        }
    }

    void ShowPage(MainVm vm)
    {
        if (!ReferenceEquals(Host.Content, PageFor(vm.Page)))
            Host.Content = PageFor(vm.Page);

        var playerOpen = vm.PlayerOpen;
        var playerWasOpen = PlayerPage.Visibility == Visibility.Visible;
        Host.Visibility = playerOpen ? Visibility.Collapsed : Visibility.Visible;
        PlayerPage.Visibility = playerOpen ? Visibility.Visible : Visibility.Collapsed;
        QueuePanel.Visibility = vm.QueueOpen ? Visibility.Visible : Visibility.Collapsed;
        QueuePanel.Margin = new Thickness(0, playerOpen ? 92 : 0, 0, 0);
        if (playerOpen != playerWasOpen)
        {
            if (playerOpen) FadeIn(PlayerPage);
            else FadeIn(Host);
        }

        UpdateNav(vm);

        var target = (vm.Page, vm.PageArg);
        if (target != _current)
        {
            if (vm.Page is not Page.Album and not Page.Artist and not Page.Genre and not Page.Folder
                and not Page.Smart and not Page.Playlist and not Page.Dislike)
                _history.Clear();
            else if (_current.Page != Page.Home && _current.Page != Page.Library)
                _history.Push(_current);
            _current = target;
        }
    }

    static void FadeIn(UIElement element)
    {
        // 只做很短的淡入：更长或更明显的动画会被当成“正在加载”。
        element.BeginAnimation(OpacityProperty,
            new DoubleAnimation(0.78, 1, TimeSpan.FromMilliseconds(90))
            {
                EasingFunction = new CubicEase { EasingMode = EasingMode.EaseOut },
            });
    }

    void UpdateNav(MainVm vm)
    {
        var page = vm.Page;
        NavHome.IsChecked = page == Page.Home || page == Page.Smart;
        NavSearch.IsChecked = page == Page.Search;
        NavDiscover.IsChecked = page == Page.Discover;
        NavLibrary.IsChecked = page is Page.Library or Page.Album or Page.Artist or Page.Genre or Page.Folder;
        if (page is Page.Settings or Page.Profile or Page.Playlist or Page.Dislike)
        {
            NavHome.IsChecked = false;
            NavSearch.IsChecked = false;
            NavDiscover.IsChecked = false;
            NavLibrary.IsChecked = false;
        }
    }

    void RebuildSidebar()
    {
        var vm = Vm;
        if (vm == null) return;
        SidePlaylists.Children.Clear();
        foreach (var playlist in vm.Playlists.Take(40))
        {
            var item = new Button
            {
                Style = (Style)FindResource("BtnRow"),
                Padding = new Thickness(11, 7, 11, 7),
                HorizontalContentAlignment = HorizontalAlignment.Stretch,
                Tag = playlist,
                ToolTip = playlist.Name,
            };
            var row = new StackPanel { Orientation = Orientation.Horizontal };
            row.Children.Add(new Controls.Icon
            {
                Data = (Geometry)FindResource("Ico.Note"),
                Width = 16,
                Height = 16,
                Foreground = (Brush)FindResource("TextTertiaryBrush"),
                VerticalAlignment = VerticalAlignment.Center,
            });
            row.Children.Add(new TextBlock
            {
                Text = playlist.Name,
                Margin = new Thickness(11, 0, 0, 0),
                FontSize = 13,
                Foreground = (Brush)FindResource("TextSecondaryBrush"),
                TextTrimming = TextTrimming.CharacterEllipsis,
                VerticalAlignment = VerticalAlignment.Center,
            });
            item.Content = row;
            item.Click += (_, _) => Vm?.NavigateCommand.Execute("Playlist|" + playlist.Id);
            SidePlaylists.Children.Add(item);
        }
        if (SidePlaylists.Children.Count == 0)
        {
            SidePlaylists.Children.Add(new TextBlock
            {
                Text = "还没有歌单",
                Margin = new Thickness(11, 4, 0, 0),
                FontSize = 12,
                Foreground = (Brush)FindResource("TextTertiaryBrush"),
            });
        }
    }

    void UpdateMaxGlyph()
    {
        MaxGlyph.Data = WindowState == WindowState.Maximized
            ? Geometry.Parse("M2.5,2.5 H7.5 V7.5 H2.5 Z M0.5,5.5 H2.5 M5.5,0.5 V2.5")
            : Geometry.Parse("M0.5,0.5 H9.5 V9.5 H0.5 Z");
        MaxBtn.ToolTip = WindowState == WindowState.Maximized ? "还原" : "最大化";
    }

    void OnPreviewKey(object sender, KeyEventArgs e)
    {
        var editing = Keyboard.FocusedElement is TextBoxBase;
        var ctrl = Keyboard.Modifiers.HasFlag(ModifierKeys.Control);
        if (editing)
        {
            if (e.Key == Key.Escape) { Focus(); e.Handled = true; }
            return;
        }
        var vm = Vm;
        if (vm == null) return;
        switch (e.Key)
        {
            case Key.Space:
                vm.TogglePlayPauseCommand.Execute(null);
                e.Handled = true;
                break;
            case Key.F when ctrl:
                vm.NavigateCommand.Execute("Search");
                Dispatcher.BeginInvoke(() => FocusSearch());
                e.Handled = true;
                break;
            case Key.Left when ctrl:
                vm.PreviousCommand.Execute(null);
                e.Handled = true;
                break;
            case Key.Right when ctrl:
                vm.NextCommand.Execute(null);
                e.Handled = true;
                break;
            case Key.Up when ctrl:
                vm.Volume = Math.Min(1, vm.Volume + 0.05);
                e.Handled = true;
                break;
            case Key.Down when ctrl:
                vm.Volume = Math.Max(0, vm.Volume - 0.05);
                e.Handled = true;
                break;
            case Key.Escape:
                if (vm.QueueOpen) vm.ToggleQueueCommand.Execute(null);
                else if (vm.InfoOpen) vm.ToggleInfoPanelCommand.Execute(null);
                else if (vm.PlayerOpen) vm.ClosePlayerCommand.Execute(null);
                else break;
                e.Handled = true;
                break;
        }
    }

    void FocusSearch()
    {
        if (Host.Content is not DependencyObject root) return;
        var box = FindChild<TextBox>(root);
        box?.Focus();
    }

    static T? FindChild<T>(DependencyObject root) where T : DependencyObject
    {
        for (var i = 0; i < VisualTreeHelper.GetChildrenCount(root); i++)
        {
            var child = VisualTreeHelper.GetChild(root, i);
            if (child is T hit) return hit;
            var nested = FindChild<T>(child);
            if (nested != null) return nested;
        }
        return null;
    }

    void OnMouseDown(object sender, MouseButtonEventArgs e)
    {
        if (e.ChangedButton != MouseButton.XButton1 || _history.Count == 0) return;
        var (page, arg) = _history.Pop();
        Vm?.NavigateCommand.Execute(string.IsNullOrEmpty(arg) ? page.ToString() : page + "|" + arg);
        e.Handled = true;
    }

    void OnMinimize(object sender, RoutedEventArgs e) => WindowState = WindowState.Minimized;
    void OnMaximize(object sender, RoutedEventArgs e) =>
        WindowState = WindowState == WindowState.Maximized ? WindowState.Normal : WindowState.Maximized;
    void OnClose(object sender, RoutedEventArgs e) => Close();

    void OnNavHome(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Home");
    void OnNavSearch(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Search");
    void OnNavDiscover(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Discover");
    void OnNavLibrary(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Library");
    void OnFavorites(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Playlist|fav");
    void OnDisliked(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Dislike");
    void OnProfile(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Profile");
    void OnSettings(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Settings");

    void OnNewPlaylist(object sender, RoutedEventArgs e)
    {
        var name = Dialogs.Prompt(this, "新建歌单", "", "给歌单起个名字");
        if (name == null) return;
        Vm?.CreatePlaylistCommand.Execute(name);
        RebuildSidebar();
    }

    void OnCloseQueue(object sender, RoutedEventArgs e) => Vm?.ToggleQueueCommand.Execute(null);

    void OnQueuePlay(object sender, MouseButtonEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        DependencyObject? node = e.OriginalSource as DependencyObject;
        while (node != null && node is not ListBoxItem)
        {
            if (node is Button) return;
            node = VisualTreeHelper.GetParent(node);
        }
        if (node is not ListBoxItem item) return;
        var index = QueueList.ItemContainerGenerator.IndexFromContainer(item);
        if (index < 0 && item.DataContext is Song song)
            index = vm.Player.Queue.FindIndex(s => s.Id == song.Id);
        if (index < 0) return;
        vm.Player.PlayAt(index);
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

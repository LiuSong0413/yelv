using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Threading;

namespace YelvDesktop.Views;

public partial class LibraryView : UserControl
{
    int _tab;
    bool _building;
    bool _dirty;
    string? _builtSignature;

    public LibraryView()
    {
        InitializeComponent();
        DataContextChanged += (_, _) => Hook();
        Loaded += (_, _) =>
        {
            if (Vm == null) return;
            SelectTab(Vm.LibraryTab, rebuild: false);
            SyncModes();
            if (_builtSignature == null)
                Dispatcher.BeginInvoke(new Action(() => Rebuild()), DispatcherPriority.Background);
        };
        IsVisibleChanged += (_, _) =>
        {
            if (!IsVisible || !_dirty) return;
            _dirty = false;
            // 先让页面本身出现，列表在下一帧再填，切换观感更即时。
            Dispatcher.BeginInvoke(new Action(() => Rebuild()), DispatcherPriority.Background);
        };
    }

    MainVm? Vm => DataContext as MainVm;

    void Hook()
    {
        var vm = Vm;
        if (vm == null) return;
        vm.PropertyChanged += (_, e) =>
        {
            if (e.PropertyName is "" or nameof(MainVm.Shuffle))
                Dispatcher.BeginInvoke(SyncModes);
            if (e.PropertyName is "" or nameof(MainVm.Playlists) or nameof(MainVm.FavoriteSongs) or nameof(MainVm.DislikedSongs))
                Dispatcher.BeginInvoke(() =>
                {
                    // 页面不可见时先记脏，等重新显示再重建，避免在别的页面里做无用功。
                    if (!IsVisible) { _dirty = true; return; }
                    Rebuild();
                });
        };
        SyncModes();
        SelectTab(vm.LibraryTab, rebuild: false);
        if (IsVisible)
            Dispatcher.BeginInvoke(new Action(() => Rebuild()), DispatcherPriority.Background);
        else
            _dirty = true;
    }

    void OnTabSongs(object sender, RoutedEventArgs e) => SelectTab(0);
    void OnTabAlbums(object sender, RoutedEventArgs e) => SelectTab(1);
    void OnTabArtists(object sender, RoutedEventArgs e) => SelectTab(2);
    void OnTabGenres(object sender, RoutedEventArgs e) => SelectTab(3);
    void OnTabFolders(object sender, RoutedEventArgs e) => SelectTab(4);
    void OnTabPlaylists(object sender, RoutedEventArgs e) => SelectTab(5);

    void SelectTab(int index, bool rebuild = true)
    {
        _tab = Math.Clamp(index, 0, 5);
        if (Vm != null) Vm.LibraryTab = _tab;
        TabSongs.IsChecked = _tab == 0;
        TabAlbums.IsChecked = _tab == 1;
        TabArtists.IsChecked = _tab == 2;
        TabGenres.IsChecked = _tab == 3;
        TabFolders.IsChecked = _tab == 4;
        TabPlaylists.IsChecked = _tab == 5;
        if (rebuild) Rebuild(force: true);
    }

    void Rebuild(bool force = false)
    {
        var vm = Vm;
        if (vm == null || _building) return;
        var signature = Signature(vm);
        if (!force && signature == _builtSignature) return;
        _building = true;
        try
        {
            _builtSignature = signature;
            var lib = vm.Lib;
            SubText.Text = $"{lib.Songs.Count} 首歌曲 · {lib.Albums.Count} 张专辑 · {lib.Artists.Count} 位艺人";

            var songsTab = _tab == 0;
            SongList.Visibility = songsTab ? Visibility.Visible : Visibility.Collapsed;
            GridScroller.Visibility = songsTab ? Visibility.Collapsed : Visibility.Visible;
            // 离开某个分页时释放它生成的元素，避免两套列表同时占内存。
            if (songsTab) List.ItemsSource = null;
            else SongList.ItemsSource = null;

            PlayBar.Visibility = songsTab ? Visibility.Visible : Visibility.Collapsed;
            OtherBar.Visibility = _tab is 2 or 3 or 4 or 5 ? Visibility.Visible : Visibility.Collapsed;
            NewPlaylistBtn.Visibility = _tab == 5 ? Visibility.Visible : Visibility.Collapsed;

            var count = songsTab ? lib.Songs.Count : 0;
            if (songsTab)
            {
                SongList.ItemsSource = lib.Songs;
            }
            else
            {
                List.ItemsPanel = new ItemsPanelTemplate(new FrameworkElementFactory(typeof(WrapPanel)));
                List.ItemTemplate = (DataTemplate)FindResource(_tab switch
                {
                    1 => "AlbumTemplate",
                    2 => "ArtistTemplate",
                    3 => "GenreTemplate",
                    4 => "FolderTemplate",
                    _ => "PlaylistTemplate",
                });
                switch (_tab)
                {
                    case 1:
                        List.ItemsSource = lib.Albums;
                        count = lib.Albums.Count;
                        break;
                    case 2:
                        List.ItemsSource = lib.Artists;
                        count = lib.Artists.Count;
                        break;
                    case 3:
                        List.ItemsSource = lib.Genres;
                        count = lib.Genres.Count;
                        break;
                    case 4:
                        List.ItemsSource = lib.Folders;
                        count = lib.Folders.Count;
                        break;
                    case 5:
                        var items = new List<Playlist>
                        {
                            new() { Id = -1, Name = "我喜欢的音乐", Songs = Enumerable.Repeat("", vm.FavoriteSongs.Count).ToList() },
                            new() { Id = -2, Name = "不喜欢", Songs = Enumerable.Repeat("", vm.DislikedSongs.Count).ToList() },
                        };
                        items.AddRange(vm.Playlists);
                        List.ItemsSource = items;
                        count = items.Count;
                        break;
                }
            }
            EmptyHint.Visibility = count == 0 ? Visibility.Visible : Visibility.Collapsed;
            EmptyHint.Text = _tab switch
            {
                1 => "曲库里还没有专辑",
                2 => "曲库里还没有艺人信息",
                3 => "曲库里还没有风格标签",
                4 => "没有扫描到文件夹",
                5 => "还没有创建歌单",
                _ => "曲库是空的。把音乐放进共用目录，或到设置里换个目录。",
            };
        }
        finally
        {
            _building = false;
        }
    }

    /// <summary>分页 + 数据版本；重复进入媒体库时签名不变就直接跳过，避免每次导航都重建列表。</summary>
    string Signature(MainVm vm)
    {
        var lib = vm.Lib;
        var data = _tab switch
        {
            1 => lib.Albums.Count + ":" + lib.Albums.GetHashCode(),
            2 => lib.Artists.Count + ":" + lib.Artists.GetHashCode(),
            3 => lib.Genres.Count + ":" + lib.Genres.GetHashCode(),
            4 => lib.Folders.Count + ":" + lib.Folders.GetHashCode(),
            5 => string.Join("|", vm.Playlists.Select(p => p.Id + ":" + p.Name + ":" + p.Songs.Count))
                 + ":" + vm.FavoriteSongs.Count + ":" + vm.DislikedSongs.Count,
            _ => lib.Songs.Count + ":" + lib.Songs.GetHashCode(),
        };
        return _tab + "|" + data;
    }

    void OnPlayAll(object sender, RoutedEventArgs e) => Vm?.PlaySongs(Vm.Lib.Songs, sequential: true);
    void OnShuffleAll(object sender, RoutedEventArgs e) => Vm?.PlayShuffled(Vm.Lib.Songs);

    void SyncModes()
    {
        if (!IsLoaded || Vm == null) return;
        OrderModeButtons.Sync(PlayAllButton, ShuffleAllButton, Vm.Shuffle);
    }
    void OnRescan(object sender, RoutedEventArgs e) => Vm?.Refresh();

    void OnAlbum(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is Album a) Vm?.NavigateCommand.Execute("Album|" + a.Key);
    }

    void OnArtist(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is Artist a) Vm?.NavigateCommand.Execute("Artist|" + a.Key);
    }

    void OnGenre(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is MusicFolder f) Vm?.NavigateCommand.Execute("Genre|" + f.Path);
    }

    void OnFolder(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is MusicFolder f) Vm?.NavigateCommand.Execute("Folder|" + f.Path);
    }

    void OnPlaylist(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is not Playlist p) return;
        if (p.Id == -1) Vm?.NavigateCommand.Execute("Playlist|fav");
        else if (p.Id == -2) Vm?.NavigateCommand.Execute("Dislike");
        else Vm?.NavigateCommand.Execute("Playlist|" + p.Id);
    }

    void OnNewPlaylist(object sender, RoutedEventArgs e)
    {
        var name = Dialogs.Prompt(Window.GetWindow(this), "新建歌单", "", "给歌单起个名字");
        if (name == null) return;
        Vm?.CreatePlaylistCommand.Execute(name);
        Rebuild();
    }
}

/// <summary>顺序播放与随机播放互斥：同一时间只有一个是实心选中态。</summary>
static class OrderModeButtons
{
    public static void Sync(Button order, Button shuffle, bool shuffled)
    {
        var primary = (Style)order.FindResource("BtnPrimary");
        var secondary = (Style)order.FindResource("BtnSecondary");
        order.Style = shuffled ? secondary : primary;
        shuffle.Style = shuffled ? primary : secondary;
    }
}

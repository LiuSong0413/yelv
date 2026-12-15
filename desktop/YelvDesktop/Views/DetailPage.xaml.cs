using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;

namespace YelvDesktop.Views;

public partial class DetailPage : UserControl
{
    public DetailPage()
    {
        InitializeComponent();
        DataContextChanged += (_, _) => Hook();
        Loaded += (_, _) => { Rebuild(); SyncModes(); };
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
            if (e.PropertyName is nameof(MainVm.Page) or nameof(MainVm.PageArg) or "" or
                nameof(MainVm.FavoriteSongs) or nameof(MainVm.DislikedSongs) or nameof(MainVm.Playlists) or nameof(MainVm.Smart))
                Dispatcher.BeginInvoke(Rebuild);
        };
    }

    List<Song> Songs()
    {
        var vm = Vm!;
        return vm.Page switch
        {
            Page.Album => vm.Lib.SongsOfAlbum(vm.PageArg),
            Page.Artist => vm.Lib.SongsOfArtist(vm.PageArg),
            Page.Genre => vm.Lib.SongsOfGenre(vm.PageArg),
            Page.Folder => vm.Lib.SongsInFolder(vm.PageArg),
            Page.Dislike => vm.DislikedSongs,
            Page.Playlist when vm.PageArg == "fav" => vm.FavoriteSongs,
            Page.Playlist => vm.State.Resolve(vm.State.Playlists.FirstOrDefault(p => p.Id.ToString() == vm.PageArg)?.Songs ?? new(), vm.Lib),
            Page.Smart => vm.Smart.FirstOrDefault(s => s.Key == vm.PageArg)?.Songs ?? new(),
            _ => new(),
        };
    }

    void Rebuild()
    {
        var vm = Vm;
        if (vm == null) return;
        var songs = Songs();
        List.ItemsSource = songs;
        EmptyText.Visibility = songs.Count == 0 ? Visibility.Visible : Visibility.Collapsed;

        var total = TimeSpan.FromMilliseconds(songs.Sum(s => (double)s.DurationMs));
        var lengthText = total.TotalHours >= 1
            ? $"{(int)total.TotalHours} 小时 {total.Minutes} 分钟"
            : $"{(int)Math.Round(total.TotalMinutes)} 分钟";
        CountText.Text = songs.Count == 0 ? "" : $"{songs.Count} 首 · {lengthText}";

        string title, sub, kind;
        Geometry icon = Ico.Get("Album")!;
        var tint = vm.AccentColor;
        var round = false;
        ImageSource? art = null;

        switch (vm.Page)
        {
            case Page.Album:
            {
                var al = vm.Lib.Albums.FirstOrDefault(a => a.Key == vm.PageArg);
                title = al?.Title ?? "专辑";
                var year = al?.Year > 0 ? " · " + al.Year : "";
                sub = (al?.Artist ?? "") + year;
                kind = "专辑";
                art = ArtCache.For(al?.First, "", 500);
                icon = Ico.Get("Album")!;
                tint = Palette.Of(al?.First);
                break;
            }
            case Page.Artist:
            {
                var ar = vm.Lib.Artists.FirstOrDefault(a => a.Key == vm.PageArg);
                title = ar?.Name ?? "艺人";
                sub = $"{songs.Count} 首歌曲 · {ar?.AlbumCount ?? 0} 张专辑";
                kind = "艺人";
                art = ArtCache.Artist(ar?.Name ?? "", songs.Select(s => s.Path));
                icon = Ico.Get("Person")!;
                round = true;
                break;
            }
            case Page.Genre:
                title = vm.PageArg;
                sub = "按风格归类";
                kind = "风格";
                icon = Ico.Get("Wave")!;
                break;
            case Page.Folder:
                title = System.IO.Path.GetFileName(vm.PageArg);
                sub = vm.PageArg;
                kind = "文件夹";
                icon = Ico.Get("Folder")!;
                break;
            case Page.Dislike:
                title = "不喜欢";
                sub = "这里的歌不会进入随机播放与自动续播";
                kind = "列表";
                icon = Ico.Get("ThumbDown")!;
                tint = Color.FromRgb(0x7A, 0x2A, 0x2A);
                break;
            case Page.Playlist when vm.PageArg == "fav":
                title = "我喜欢的音乐";
                sub = "你收藏的所有歌曲";
                kind = "歌单";
                icon = Ico.Get("Heart.Fill")!;
                tint = Color.FromRgb(0x6B, 0x2A, 0xC9);
                break;
            case Page.Playlist:
            {
                var pl = vm.State.Playlists.FirstOrDefault(p => p.Id.ToString() == vm.PageArg);
                title = pl?.Name ?? "歌单";
                sub = "自建歌单";
                kind = "歌单";
                icon = Ico.Get("Note")!;
                break;
            }
            case Page.Smart:
            {
                var sm = vm.Smart.FirstOrDefault(s => s.Key == vm.PageArg);
                title = sm?.Title ?? "自动歌单";
                sub = string.IsNullOrWhiteSpace(sm?.Subtitle) ? "随曲库自动更新" : sm!.Subtitle;
                kind = sm == null ? "自动歌单" : SmartTones.KindLabel(sm.Kind);
                icon = Ico.Get("Wave")!;
                tint = SmartTones.ColorOf(sm?.Tone ?? 0);
                break;
            }
            default:
                title = "";
                sub = "";
                kind = "";
                break;
        }

        DeleteAllButton.Visibility = vm.Page == Page.Dislike && Songs().Count > 0
            ? Visibility.Visible : Visibility.Collapsed;
        TitleText.Text = title;
        SubText.Text = sub;
        KindText.Text = kind;
        HeroArt.Source = art;
        HeroArt.SourceRadius = round ? new CornerRadius(95) : new CornerRadius(14);
        HeroArt.CornerRadius = HeroArt.SourceRadius;
        HeroIcon.Data = icon;
        Backdrop.Tint = tint;
        Backdrop.Intensity = vm.Page is Page.Album or Page.Artist ? 1.15 : 0.95;
        SyncModes();
    }

    void SyncModes()
    {
        if (!IsLoaded || Vm == null) return;
        OrderModeButtons.Sync(PlayButton, ShuffleButton, Vm.Shuffle);
    }

    void OnBack(object sender, RoutedEventArgs e)
    {
        var vm = Vm;
        if (vm == null) return;
        var back = vm.Page is Page.Album or Page.Artist or Page.Genre or Page.Folder ? "Library" : "Home";
        vm.NavigateCommand.Execute(back);
    }

    void OnPlayAll(object sender, RoutedEventArgs e) => Vm?.PlaySongs(Songs(), sequential: true);
    void OnShuffle(object sender, RoutedEventArgs e) => Vm?.PlayShuffled(Songs());
    void OnDeleteAll(object sender, RoutedEventArgs e) => Vm?.DeleteDislikedCommand.Execute(null);
}

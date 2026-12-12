using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;

namespace YelvDesktop.Views;

public partial class SearchView : UserControl
{
    public SearchView()
    {
        InitializeComponent();
        Loaded += OnLoaded;
    }

    MainVm? Vm => DataContext as MainVm;

    void OnLoaded(object sender, RoutedEventArgs e)
    {
        Run();
        Query.Focus();
    }

    void OnQuery(object sender, TextChangedEventArgs e) => Run();

    void OnKey(object sender, KeyEventArgs e)
    {
        if (e.Key != Key.Enter) return;
        Run();
        e.Handled = true;
    }

    void OnClear(object sender, RoutedEventArgs e)
    {
        Query.Text = "";
        Query.Focus();
    }

    /// <summary>输入即搜：同时刷新三个结果区与空状态。</summary>
    void Run()
    {
        var vm = Vm;
        if (vm == null) return;

        var text = Query.Text.Trim();
        vm.SearchQuery = text;

        var songs = vm.SearchSongs;
        var albums = vm.SearchAlbums;
        var artists = vm.SearchArtists;
        var total = songs.Count + albums.Count + artists.Count;

        Songs.ItemsSource = songs;
        Albums.ItemsSource = albums;
        Artists.ItemsSource = artists;

        SongsSection.Visibility = songs.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        AlbumsSection.Visibility = albums.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        ArtistsSection.Visibility = artists.Count > 0 ? Visibility.Visible : Visibility.Collapsed;

        SongsCount.Text = songs.Count > 0 ? songs.Count + " 首" : "";
        AlbumsCount.Text = albums.Count > 0 ? albums.Count + " 张" : "";
        ArtistsCount.Text = artists.Count > 0 ? artists.Count + " 位" : "";

        // 专辑网格自身带 20px 底部留白，紧跟其后的艺人与之歌之间保留 34px 视觉间距
        ArtistsSection.Margin = albums.Count > 0 ? new Thickness(0, 14, 0, 0) : new Thickness(0, 34, 0, 0);

        ClearBtn.Visibility = Query.Text.Length > 0 ? Visibility.Visible : Visibility.Collapsed;

        if (text.Length == 0)
        {
            EmptyTitle.Text = "搜索你的音乐";
            EmptySub.Text = "输入歌名、艺人或专辑，边打边搜";
            EmptyPanel.Visibility = Visibility.Visible;
            var recent = vm.RecentSongs.Take(6).ToList();
            RecentList.ItemsSource = recent;
            RecentPanel.Visibility = recent.Count > 0 ? Visibility.Visible : Visibility.Collapsed;
        }
        else if (total == 0)
        {
            EmptyTitle.Text = "没有匹配「" + text + "」的结果";
            EmptySub.Text = "换个关键词试试，或到设置里确认音乐目录已扫描";
            EmptyPanel.Visibility = Visibility.Visible;
            RecentPanel.Visibility = Visibility.Collapsed;
        }
        else
        {
            EmptyPanel.Visibility = Visibility.Collapsed;
            RecentPanel.Visibility = Visibility.Collapsed;
        }
    }

    void OnAlbum(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.DataContext is Album album)
            Vm?.NavigateCommand.Execute("Album|" + album.Key);
    }

    void OnArtist(object sender, RoutedEventArgs e)
    {
        if ((sender as FrameworkElement)?.DataContext is Artist artist)
            Vm?.NavigateCommand.Execute("Artist|" + artist.Key);
    }
}

using System.Windows;
using System.Windows.Controls;

namespace YelvDesktop.Views;

public partial class HomeView : UserControl
{
    public HomeView()
    {
        InitializeComponent();
        Loaded += (_, _) => SyncFilterChips();
    }

    MainVm? Vm => DataContext as MainVm;

    void OnCardPlay(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is Song s) Vm?.PlaySongCommand.Execute(s);
    }

    void OnSmart(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is SmartPlaylist p) Vm?.NavigateCommand.Execute("Smart|" + p.Key);
    }

    void OnPlaylist(object sender, RoutedEventArgs e)
    {
        if (((Button)sender).Tag is Playlist p) Vm?.NavigateCommand.Execute("Playlist|" + p.Id);
    }

    void OnFavorites(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Playlist|fav");
    void OnAllSongs(object sender, RoutedEventArgs e) { if (Vm != null) Vm.LibraryTab = 0; Vm?.NavigateCommand.Execute("Library"); }
    void OnProfile(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Profile");
    void OnSettings(object sender, RoutedEventArgs e) => Vm?.NavigateCommand.Execute("Settings");
    void OnRescan(object sender, RoutedEventArgs e) => Vm?.Refresh();
    void OnShuffleAll(object sender, RoutedEventArgs e) => Vm?.PlayShuffled(Vm.Lib.Songs);

    void OnNewPlaylist(object sender, RoutedEventArgs e)
    {
        var name = Dialogs.Prompt(Window.GetWindow(this), "新建歌单", "", "给歌单起个名字");
        if (name == null) return;
        Vm?.CreatePlaylistCommand.Execute(name);
    }

    void OnFilterAll(object sender, RoutedEventArgs e) => SetFilter(null);
    void OnFilterMood(object sender, RoutedEventArgs e) => SetFilter("Mood");
    void OnFilterArtist(object sender, RoutedEventArgs e) => SetFilter("Artist");
    void OnFilterGenre(object sender, RoutedEventArgs e) => SetFilter("Genre");
    void OnFilterEra(object sender, RoutedEventArgs e) => SetFilter("Era");

    void SetFilter(string? kind)
    {
        Vm?.SetSmartFilter(kind);
        SyncFilterChips(kind);
    }

    void SyncFilterChips(string? kind = null)
    {
        if (Vm == null) return;
        var current = kind ?? Vm.SmartFilter;
        FilterAll.IsChecked = current == null;
        FilterMood.IsChecked = current == "Mood";
        FilterArtist.IsChecked = current == "Artist";
        FilterGenre.IsChecked = current == "Genre";
        FilterEra.IsChecked = current == "Era";
    }
}

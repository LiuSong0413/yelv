using System.Windows;
using System.Windows.Controls;

namespace YelvDesktop.Views;

public partial class SongRow : UserControl
{
    public SongRow() => InitializeComponent();

    MainVm? Vm => DataContext as MainVm ?? (DataContext as Song != null ? FindVm() : null);

    MainVm? FindVm()
    {
        var w = Window.GetWindow(this);
        return w?.DataContext as MainVm;
    }

    Song? Song => DataContext as Song;

    void OnPlay(object sender, RoutedEventArgs e)
    {
        var vm = FindVm();
        var s = Song;
        if (vm == null || s == null) return;
        vm.PlaySongCommand.Execute(s);
    }

    void OnMenu(object sender, RoutedEventArgs e)
    {
        var vm = FindVm();
        var s = Song;
        if (vm == null || s == null) return;
        var menu = new ContextMenu();
        void Item(string header, Action act)
        {
            var mi = new MenuItem { Header = header };
            mi.Click += (_, _) => act();
            menu.Items.Add(mi);
        }
        Item("下一首播放", () => vm.Player.PlayNext(s));
        Item("添加到播放队列", () => vm.Player.AddToQueue(s));
        Item(vm.State.IsFavorite(s.Id) ? "取消收藏" : "收藏", () => vm.State.ToggleFavorite(s.Id));
        Item(vm.State.IsDisliked(s.Id) ? "移出不喜欢" : "不喜欢", () => vm.State.ToggleDislike(s.Id));
        foreach (var p in vm.State.Playlists)
        {
            var id = p.Id;
            Item("添加到「" + p.Name + "」", () => vm.State.AddToPlaylist(id, new[] { s.Id }));
        }
        Item("删除歌曲", () => vm.DeleteSongCommand.Execute(s));
        menu.PlacementTarget = (UIElement)sender;
        menu.Placement = System.Windows.Controls.Primitives.PlacementMode.Bottom;
        menu.IsOpen = true;
    }
}

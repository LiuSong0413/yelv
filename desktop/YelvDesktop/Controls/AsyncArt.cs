using System.Runtime.CompilerServices;
using System.Windows;
using System.Windows.Media;
using System.Windows.Threading;

namespace YelvDesktop.Controls;

/// <summary>
/// Loads cover art on a background thread and drops it into a <see cref="CoverImage"/>.
/// Binding 121 rows through a synchronous converter meant all TagLib reads and image
/// decodes happened on the UI thread the first time the library opened.
/// </summary>
public static class AsyncArt
{
    static readonly SemaphoreSlim Gate = new(4, 4);
    static readonly ConditionalWeakTable<CoverImage, Request> Requests = new();

    sealed class Request
    {
        public int Generation;
    }

    public static readonly DependencyProperty SongProperty = DependencyProperty.RegisterAttached(
        "Song", typeof(Song), typeof(AsyncArt), new PropertyMetadata(null, OnSongChanged));

    public static void SetSong(DependencyObject element, Song? value) => element.SetValue(SongProperty, value);
    public static Song? GetSong(DependencyObject element) => (Song?)element.GetValue(SongProperty);

    public static readonly DependencyProperty AlbumProperty = DependencyProperty.RegisterAttached(
        "Album", typeof(Album), typeof(AsyncArt), new PropertyMetadata(null, OnAlbumChanged));

    public static void SetAlbum(DependencyObject element, Album? value) => element.SetValue(AlbumProperty, value);
    public static Album? GetAlbum(DependencyObject element) => (Album?)element.GetValue(AlbumProperty);

    public static readonly DependencyProperty ArtistProperty = DependencyProperty.RegisterAttached(
        "Artist", typeof(Artist), typeof(AsyncArt), new PropertyMetadata(null, OnArtistChanged));

    public static void SetArtist(DependencyObject element, Artist? value) => element.SetValue(ArtistProperty, value);
    public static Artist? GetArtist(DependencyObject element) => (Artist?)element.GetValue(ArtistProperty);

    public static readonly DependencyProperty DecodePxProperty = DependencyProperty.RegisterAttached(
        "DecodePx", typeof(int), typeof(AsyncArt), new PropertyMetadata(320));

    public static void SetDecodePx(DependencyObject element, int value) => element.SetValue(DecodePxProperty, value);
    public static int GetDecodePx(DependencyObject element) => (int)element.GetValue(DecodePxProperty);

    static void OnSongChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        if (d is not CoverImage cover) return;
        LoadSong(cover, e.NewValue as Song);
    }

    static void OnAlbumChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        if (d is not CoverImage cover) return;
        LoadSong(cover, (e.NewValue as Album)?.First);
    }

    static void OnArtistChanged(DependencyObject d, DependencyPropertyChangedEventArgs e)
    {
        if (d is not CoverImage cover) return;
        var artist = e.NewValue as Artist;
        var request = Requests.GetOrCreateValue(cover);
        var generation = ++request.Generation;
        cover.Source = null;
        if (artist == null) return;
        var songs = ResolveArtistSongs(artist);
        if (songs.Count == 0) return;
        Queue(cover, generation, () => ArtCache.Artist(artist.Name, songs));
    }

    static void LoadSong(CoverImage cover, Song? song)
    {
        var request = Requests.GetOrCreateValue(cover);
        var generation = ++request.Generation;
        cover.Source = null;
        if (song == null) return;
        var px = Math.Clamp(GetDecodePx(cover), 32, 1024);
        if (ArtCache.TryGet(song, px, out var cached))
        {
            cover.Source = cached;
            return;
        }
        Queue(cover, generation, () => ArtCache.For(song, "", px));
    }

    static List<string> ResolveArtistSongs(Artist artist)
    {
        try
        {
            var vm = Application.Current?.MainWindow?.DataContext as MainVm;
            return vm?.Lib.SongsOfArtist(artist.Key).Select(s => s.Path).ToList() ?? new List<string>();
        }
        catch
        {
            return new List<string>();
        }
    }

    static async void Queue(CoverImage cover, int generation, Func<ImageSource?> loader)
    {
        await Gate.WaitAsync().ConfigureAwait(false);
        try
        {
            var image = await Task.Run(loader).ConfigureAwait(false);
            var request = Requests.GetOrCreateValue(cover);
            if (request.Generation != generation || cover.Dispatcher.HasShutdownStarted) return;
            await cover.Dispatcher.InvokeAsync(() =>
            {
                if (request.Generation == generation) cover.Source = image;
            }, DispatcherPriority.Background);
        }
        catch
        {
            // A missing cover simply keeps the gradient placeholder.
        }
        finally
        {
            Gate.Release();
        }
    }
}

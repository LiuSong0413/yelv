using System.Windows;
using System.Windows.Media;

namespace YelvDesktop.Controls;

/// Cover layer for smart-playlist cards: artist photo for artist collections,
/// a 2x2 collage of the collection's album art for mood/genre/era collections.
public sealed class SmartArt : FrameworkElement
{
    public static readonly DependencyProperty PlaylistProperty = DependencyProperty.Register(
        nameof(Playlist), typeof(SmartPlaylist), typeof(SmartArt),
        new FrameworkPropertyMetadata(null, FrameworkPropertyMetadataOptions.AffectsRender));

    public SmartPlaylist? Playlist
    {
        get => (SmartPlaylist?)GetValue(PlaylistProperty);
        set => SetValue(PlaylistProperty, value);
    }

    protected override void OnRender(DrawingContext dc)
    {
        var w = ActualWidth;
        var h = ActualHeight;
        var pl = Playlist;
        if (w <= 0 || h <= 0 || pl == null) return;
        var rect = new Rect(0, 0, w, h);
        dc.PushClip(new RectangleGeometry(rect, 14, 14));
        if (pl.Kind == SmartKind.Artist)
        {
            var img = ArtCache.Artist(pl.Title, pl.Songs.Select(s => s.Path));
            if (img != null)
            {
                dc.DrawImage(img, rect);
                dc.Pop();
                return;
            }
        }
        var picks = pl.Songs.Take(4).ToList();
        var half = new Size(w / 2, h / 2);
        for (var i = 0; i < 4; i++)
        {
            var cell = new Rect((i % 2) * half.Width, (i / 2) * half.Height, half.Width, half.Height);
            var song = i < picks.Count ? picks[i] : null;
            var img = song == null ? null : ArtCache.For(song, "", 168);
            if (img != null) dc.DrawImage(img, cell);
            else dc.DrawRectangle(SmartTones.Brush(pl.Tone), null, cell);
        }
        dc.Pop();
    }
}

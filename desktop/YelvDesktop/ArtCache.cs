using System.IO;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace YelvDesktop;

public static class ArtCache
{
    static readonly Dictionary<string, ImageSource?> Cache = new();
    static readonly Dictionary<string, ImageSource?> ArtistCache = new();
    static readonly object Gate = new();

    public static ImageSource? For(Song? song, string sidecarDir = "", int decodePx = 0)
    {
        if (song == null) return null;
        var key = song.Id + "|" + decodePx;
        lock (Gate)
        {
            if (Cache.TryGetValue(key, out var hit)) return hit;
        }
        ImageSource? img = null;
        var side = Sidecar.CoverFile(song.Path, sidecarDir);
        if (side != null) img = Load(side, decodePx);
        if (img == null) img = Embedded(song.Path, decodePx);
        lock (Gate) Cache[key] = img;
        return img;
    }

    /// <summary>Cache-only lookup, used before scheduling a background load.</summary>
    public static bool TryGet(Song? song, int decodePx, out ImageSource? image)
    {
        image = null;
        if (song == null) return false;
        lock (Gate) return Cache.TryGetValue(song.Id + "|" + decodePx, out image);
    }

    public static ImageSource? Artist(string name, IEnumerable<string> songPaths, string sidecarDir = "")
    {
        var key = name + "|" + sidecarDir;
        lock (Gate)
        {
            if (ArtistCache.TryGetValue(key, out var hit)) return hit;
        }
        var file = Sidecar.ArtistImage(name, songPaths, sidecarDir);
        var img = file == null ? null : Load(file, 256);
        lock (Gate) ArtistCache[key] = img;
        return img;
    }

    static ImageSource? Load(string path, int decodePx)
    {
        try
        {
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.UriSource = new Uri(path);
            if (decodePx > 0) bmp.DecodePixelWidth = decodePx;
            bmp.EndInit();
            bmp.Freeze();
            return bmp;
        }
        catch { return null; }
    }

    static ImageSource? Embedded(string path, int decodePx)
    {
        try
        {
            using var tag = TagLib.File.Create(path);
            var pic = tag.Tag.Pictures.FirstOrDefault();
            if (pic == null) return null;
            using var ms = new MemoryStream(pic.Data.Data);
            var bmp = new BitmapImage();
            bmp.BeginInit();
            bmp.CacheOption = BitmapCacheOption.OnLoad;
            bmp.StreamSource = ms;
            if (decodePx > 0) bmp.DecodePixelWidth = decodePx;
            bmp.EndInit();
            bmp.Freeze();
            return bmp;
        }
        catch { return null; }
    }

    public static void Clear()
    {
        lock (Gate)
        {
            Cache.Clear();
            ArtistCache.Clear();
        }
    }
}

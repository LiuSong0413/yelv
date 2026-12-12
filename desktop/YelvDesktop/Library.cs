using System.IO;
using System.Text.Json;

namespace YelvDesktop;

public sealed class Library
{
    /// <summary>专辑键的内部分隔符；不能用 |，导航参数以 | 分隔页面与参数。</summary>
    public const string AlbumKeySeparator = "\u001F";

    public List<Song> Songs { get; private set; } = new();
    public List<Album> Albums { get; private set; } = new();
    public List<Artist> Artists { get; private set; } = new();
    public List<MusicFolder> Folders { get; private set; } = new();
    public List<MusicFolder> Genres { get; private set; } = new();
    public Dictionary<string, Song> ById { get; private set; } = new();
    public bool Scanned { get; private set; }

    public string Root { get; set; } = DefaultRoot();
    public int MinDurationSec { get; set; } = 30;
    public long MinSizeKb { get; set; } = 100;
    public string SidecarDir { get; set; } = "";

    static readonly HashSet<string> AudioExts = new(StringComparer.OrdinalIgnoreCase)
        { ".mp3", ".m4a", ".flac", ".aac", ".ogg", ".oga", ".opus", ".wav", ".wma", ".aiff", ".aif", ".dsf", ".dff", ".ape", ".mpc", ".mka", ".m4b" };

    public static string DefaultRoot()
    {
        var shared = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.MyMusic), "MusicFile");
        if (Directory.Exists(shared)) return shared;
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir != null)
        {
            var candidate = Path.Combine(dir.FullName, "MusicFile");
            if (Directory.Exists(candidate) && Directory.Exists(Path.Combine(dir.FullName, "app")))
                return candidate;
            dir = dir.Parent;
        }
        return shared;
    }

    public void Refresh()
    {
        var songs = new List<Song>();
        if (Directory.Exists(Root))
        {
            foreach (var file in Directory.EnumerateFiles(Root, "*", SearchOption.AllDirectories))
            {
                if (!AudioExts.Contains(Path.GetExtension(file))) continue;
                var info = new FileInfo(file);
                if (info.Length < MinSizeKb * 1024) continue;
                var song = ReadTags(file);
                if (song.DurationMs < MinDurationSec * 1000L) continue;
                song.Size = info.Length;
                song.DateAdded = new DateTimeOffset(info.CreationTimeUtc).ToUnixTimeSeconds();
                songs.Add(MergeInfo(song));
            }
        }
        Songs = songs.OrderBy(s => s.Title, StringComparer.CurrentCultureIgnoreCase).ToList();
        ById = Songs.ToDictionary(s => s.Id);

        Albums = Songs.GroupBy(s => s.Album + AlbumKeySeparator + s.Artist)
            .Select(g => new Album
            {
                Key = g.Key,
                Title = g.First().Album,
                Artist = g.First().Artist,
                SongCount = g.Count(),
                Year = g.Max(s => s.Year),
                First = g.First(),
            })
            .OrderBy(a => a.Title, StringComparer.CurrentCultureIgnoreCase).ToList();

        Artists = Songs.SelectMany(s => Names.ArtistNames(s.Artist).Select(n => (Name: n, Song: s)))
            .GroupBy(p => Names.ArtistKey(p.Name))
            .Select(g => new Artist
            {
                Key = g.Key,
                Name = g.First().Name,
                SongCount = g.Count(),
                AlbumCount = g.Select(p => p.Song.Album).Distinct().Count(),
            })
            .OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase).ToList();

        Folders = Songs.GroupBy(s => s.Folder)
            .Select(g => new MusicFolder { Path = g.Key, Name = Path.GetFileName(g.Key), SongCount = g.Count() })
            .OrderBy(f => f.Name, StringComparer.CurrentCultureIgnoreCase).ToList();

        Genres = Songs.GroupBy(s => Names.GenreName(s.Genre))
            .Select(g => new MusicFolder { Path = g.Key, Name = g.Key, SongCount = g.Count() })
            .OrderBy(f => f.Name, StringComparer.CurrentCultureIgnoreCase).ToList();

        Scanned = true;
    }

    public List<Song> SongsOfAlbum(string key) =>
        Songs.Where(s => s.Album + AlbumKeySeparator + s.Artist == key).OrderBy(s => s.Track).ThenBy(s => s.Title).ToList();

    public List<Song> SongsOfArtist(string key) =>
        Songs.Where(s => Names.ArtistNames(s.Artist).Any(n => Names.ArtistKey(n) == key))
            .OrderBy(s => s.Album).ThenBy(s => s.Track).ThenBy(s => s.Title).ToList();

    public List<Song> SongsOfGenre(string name) =>
        Songs.Where(s => Names.GenreName(s.Genre) == name)
            .OrderBy(s => s.Artist).ThenBy(s => s.Album).ThenBy(s => s.Track).ThenBy(s => s.Title).ToList();

    public List<Song> SongsInFolder(string path) => Songs.Where(s => s.Folder == path).ToList();

    static Song ReadTags(string file)
    {
        var song = new Song { Id = Path.GetFullPath(file), Path = Path.GetFullPath(file), Title = Path.GetFileNameWithoutExtension(file), Artist = "未知艺人", Album = "未知专辑" };
        try
        {
            using var tag = TagLib.File.Create(file);
            var t = tag.Tag;
            if (!string.IsNullOrWhiteSpace(t.Title)) song.Title = t.Title;
            if (!string.IsNullOrWhiteSpace(t.FirstPerformer)) song.Artist = t.FirstPerformer;
            if (!string.IsNullOrWhiteSpace(t.Album)) song.Album = t.Album;
            if (!string.IsNullOrWhiteSpace(t.FirstGenre)) song.Genre = t.FirstGenre;
            song.Track = (int)t.Track;
            song.Year = (int)t.Year;
            song.DurationMs = (long)tag.Properties.Duration.TotalMilliseconds;
        }
        catch { /* unreadable tag: filename fallback below still applies */ }
        return song;
    }

    Song MergeInfo(Song s)
    {
        s = FillFromFileName(s);
        var file = Sidecar.InfoFile(s.Path, SidecarDir);
        if (file == null) return s;
        try
        {
            using var doc = JsonDocument.Parse(File.ReadAllText(file));
            var j = doc.RootElement;
            string Str(string k) => j.TryGetProperty(k, out var v) && v.ValueKind == JsonValueKind.String ? v.GetString() ?? "" : "";
            if (Unknown(s.Artist) && Str("artist").Length > 0) s.Artist = Str("artist");
            if (Unknown(s.Album) && Str("album").Length > 0) s.Album = Str("album");
            if (s.Year == 0 && j.TryGetProperty("year", out var y) && y.ValueKind == JsonValueKind.Number) s.Year = y.GetInt32();
            if (Str("genre").Length > 0) s.Genre = Str("genre");
            s.Intro = Str("intro");
            s.Credits = Str("credits");
            s.ArtistBio = Str("artistBio");
            s.Label = Str("label");
            s.Copyright = Str("copyright");
            s.Isrc = Str("isrc");
            s.Source = Str("source");
        }
        catch { }
        return s;
    }

    static bool Unknown(string v) =>
        string.IsNullOrWhiteSpace(v) || v.Equals("<unknown>", StringComparison.OrdinalIgnoreCase) ||
        v.Equals("unknown", StringComparison.OrdinalIgnoreCase) || v == "未知艺人" ||
        v.Equals(Sidecar.Music, StringComparison.OrdinalIgnoreCase);

    static Song FillFromFileName(Song s)
    {
        var artistMissing = Unknown(s.Artist);
        var titleMissing = string.IsNullOrWhiteSpace(s.Title) || s.Title == "未知曲目" ||
            s.Title.Equals(Path.GetFileNameWithoutExtension(s.Path), StringComparison.OrdinalIgnoreCase);
        if (!artistMissing && !titleMissing) return s;
        var parts = new System.Text.RegularExpressions.Regex(@"\s+[-–—]\s+").Split(Path.GetFileNameWithoutExtension(s.Path), 2);
        if (parts.Length != 2) return s;
        var artist = parts[0].Trim();
        var title = parts[1].Trim();
        if (artist.Length == 0 || title.Length == 0) return s;
        if (artistMissing) s.Artist = artist;
        if (titleMissing) s.Title = title;
        return s;
    }
}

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

        Albums = Songs.GroupBy(Names.AlbumGroupKey)
            .Select(g =>
            {
                var list = g.ToList();
                var ordered = list.OrderBy(s => s.Track).ThenBy(s => s.Title, StringComparer.CurrentCultureIgnoreCase).ToList();
                return new Album
                {
                    Key = g.Key,
                    Title = MostCommon(list.Select(s => s.Album), "未知专辑"),
                    Artist = AlbumArtist(list),
                    SongCount = list.Count,
                    Year = list.Max(s => s.Year),
                    First = ordered.FirstOrDefault(),
                };
            })
            .OrderBy(a => a.Title, StringComparer.CurrentCultureIgnoreCase).ToList();

        Artists = Songs.SelectMany(s => Names.ArtistNames(s.Artist).Select(n => (Name: n, Song: s)))
            .GroupBy(p => Names.ArtistKey(p.Name))
            .Select(g =>
            {
                var pairs = g.ToList();
                return new Artist
                {
                    Key = g.Key,
                    Name = MostCommon(pairs.Select(p => p.Name), "未知艺人"),
                    SongCount = pairs.Count,
                    AlbumCount = pairs.Select(p => Names.AlbumGroupKey(p.Song)).Distinct().Count(),
                };
            })
            .OrderBy(a => a.Name, StringComparer.CurrentCultureIgnoreCase).ToList();

        Folders = Songs.GroupBy(s => s.Folder)
            .Select(g => new MusicFolder { Path = g.Key, Name = Path.GetFileName(g.Key), SongCount = g.Count() })
            .OrderBy(f => f.Name, StringComparer.CurrentCultureIgnoreCase).ToList();

        Genres = Songs.GroupBy(s => Names.GenreKey(s.Genre))
            .Select(g =>
            {
                var label = g.GroupBy(s => Names.GenreName(s.Genre)).OrderByDescending(x => x.Count()).First().Key;
                return new MusicFolder { Path = label, Name = label, SongCount = g.Count() };
            })
            .OrderBy(f => f.Name, StringComparer.CurrentCultureIgnoreCase).ToList();

        Scanned = true;
    }

    public List<Song> SongsOfAlbum(string key) =>
        Songs.Where(s => Names.AlbumGroupKey(s) == key).OrderBy(s => s.Track).ThenBy(s => s.Title).ToList();

    /// <summary>出现次数最多的写法（并列取先出现），用于专辑标题与艺人显示名。</summary>
    static string MostCommon(IEnumerable<string> values, string fallback)
    {
        var counts = new Dictionary<string, int>();
        var order = new Dictionary<string, int>();
        var i = 0;
        foreach (var raw in values)
        {
            var v = string.IsNullOrWhiteSpace(raw) ? fallback : raw.Trim();
            if (!counts.ContainsKey(v)) { counts[v] = 0; order[v] = i++; }
            counts[v]++;
        }
        return counts.Count == 0
            ? fallback
            : counts.OrderByDescending(kv => kv.Value).ThenBy(kv => order[kv.Key]).First().Key;
    }

    /// <summary>专辑艺人：出现次数超过歌曲数一半的艺人（合辑则显示群星）。</summary>
    static string AlbumArtist(List<Song> songs)
    {
        var counts = new Dictionary<string, int>(StringComparer.OrdinalIgnoreCase);
        var display = new Dictionary<string, List<string>>(StringComparer.OrdinalIgnoreCase);
        var first = new Dictionary<string, int>(StringComparer.OrdinalIgnoreCase);
        var i = 0;
        foreach (var song in songs)
        {
            foreach (var name in Names.ArtistNames(song.Artist))
            {
                var key = Names.ArtistKey(name);
                if (!first.ContainsKey(key)) first[key] = i++;
                counts[key] = counts.GetValueOrDefault(key) + 1;
                if (!display.TryGetValue(key, out var list)) display[key] = list = new List<string>();
                list.Add(name);
            }
        }
        var picked = counts.Where(kv => kv.Value * 2 > songs.Count)
            .OrderByDescending(kv => kv.Value).ThenBy(kv => first[kv.Key])
            .Select(kv => MostCommon(display[kv.Key], kv.Key))
            .ToList();
        return picked.Count == 0 ? "群星" : string.Join(", ", picked);
    }

    public List<Song> SongsOfArtist(string key) =>
        Songs.Where(s => Names.ArtistNames(s.Artist).Any(n => Names.ArtistKey(n) == key))
            .OrderBy(s => s.Album).ThenBy(s => s.Track).ThenBy(s => s.Title).ToList();

    public List<Song> SongsOfGenre(string name) =>
        Songs.Where(s => Names.GenreKey(s.Genre) == Names.GenreKey(name))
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
            // TagLib 会把 "A/B" 这类多艺人标签拆成多个 Performers；FirstPerformer 只有第一个，会丢合作艺人。
            var performers = t.Performers?.Where(p => !string.IsNullOrWhiteSpace(p)).ToArray();
            if (performers is { Length: > 0 }) song.Artist = string.Join(" / ", performers);
            else if (!string.IsNullOrWhiteSpace(t.FirstPerformer)) song.Artist = t.FirstPerformer;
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
            s.AlbumGroup = Str("albumGroup");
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
        v.Equals("unknown", StringComparison.OrdinalIgnoreCase) || v == "未知艺人" || v == "未知专辑" ||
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
        // 文件名里的合作标记 "A _ B" 显示成顿号，和标签里的多艺人写法一致。
        artist = System.Text.RegularExpressions.Regex.Replace(artist, @"\s+_\s+", "、");
        if (artistMissing) s.Artist = artist;
        if (titleMissing && (artistMissing || artist.Equals(s.Artist, StringComparison.OrdinalIgnoreCase))) s.Title = title;
        return s;
    }
}

using System.IO;
using System.Text.RegularExpressions;

namespace YelvDesktop;

public sealed class Song
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public string Artist { get; set; } = "";
    public string Album { get; set; } = "";
    /// <summary>可选：info.json 里的 albumGroup，用来区分同名但不同发行版的专辑（如两首单曲都叫 Orion）。</summary>
    public string AlbumGroup { get; set; } = "";
    public string Genre { get; set; } = "";
    public string Intro { get; set; } = "";
    public string Credits { get; set; } = "";
    public string ArtistBio { get; set; } = "";
    public string Label { get; set; } = "";
    public string Copyright { get; set; } = "";
    public string Isrc { get; set; } = "";
    public string Source { get; set; } = "";
    public long DurationMs { get; set; }
    public int Track { get; set; }
    public int Year { get; set; }
    public string Path { get; set; } = "";
    public long Size { get; set; }
    public long DateAdded { get; set; }
    public string Folder => System.IO.Path.GetDirectoryName(Path) ?? "";
}

public sealed class Album
{
    public string Key { get; set; } = "";
    public string Title { get; set; } = "";
    public string Artist { get; set; } = "";
    public int SongCount { get; set; }
    public int Year { get; set; }
    public Song? First { get; set; }
}

public sealed class Artist
{
    public string Key { get; set; } = "";
    public string Name { get; set; } = "";
    public int SongCount { get; set; }
    public int AlbumCount { get; set; }
}

public sealed class MusicFolder
{
    public string Path { get; set; } = "";
    public string Name { get; set; } = "";
    public int SongCount { get; set; }
}

public sealed class LyricLine
{
    public long TimeMs { get; set; }
    public string Text { get; set; } = "";
    public string Translation { get; set; } = "";
}

public enum SmartKind { Mood, Artist, Genre, Era }

public sealed class SmartPlaylist
{
    public string Key { get; set; } = "";
    public string Title { get; set; } = "";
    public string Subtitle { get; set; } = "";
    public SmartKind Kind { get; set; }
    public int Tone { get; set; }
    public List<Song> Songs { get; set; } = new();
}

/// <summary>
/// 歌单。Id 是本机自增编号（只用于界面导航）；同步身份是 <see cref="SyncId"/>（uuid），
/// 与手机共享的 profile.json 里歌单的 <c>id</c> 就是它。<see cref="Deleted"/> 是删除墓碑，
/// 界面只显示未删除的歌单。<see cref="Songs"/> 保存 MusicFile 相对 key（/ 分隔）；
/// 不在 MusicFile 里的歌曲（在线歌曲等）只在歌单里保留本机绝对 id / URL，不写进共享文件。
/// </summary>
public sealed class Playlist
{
    public long Id { get; set; }
    public string SyncId { get; set; } = "";
    public string Name { get; set; } = "";
    public long CreatedAt { get; set; }
    public long UpdatedAt { get; set; }
    public bool Deleted { get; set; }
    public List<string> Songs { get; set; } = new();
    /// <summary>每首歌加入歌单的时间（key → 毫秒）；缺省时用 UpdatedAt 兜底。</summary>
    public Dictionary<string, long> AddedAt { get; set; } = new();
}

public static class Names
{
    /// <summary>名字里本身带分隔符、但不能拆开的乐队/组合。</summary>
    static readonly string[] ProtectedArtists =
    {
        "Above & Beyond", "Dok & Martin", "King Gizzard & The Lizard Wizard",
        "Earth, Wind & Fire", "Tyler, The Creator", "Simon & Garfunkel", "R!N/Gemie",
    };

    // 空白可选的硬分隔符：/ ／ 、 , ， & ×；x / feat. / ft. / featuring / with / vs. 以及下划线只在两侧有空白时才算分隔符。
    static readonly Regex ArtistSplit = new(
        @"\s*(?:[/／、,，&×])\s*|\s+(?:[xX]|feat\.?|ft\.?|featuring|with|vs\.?)\s+|\s+_\s+",
        RegexOptions.IgnoreCase | RegexOptions.Compiled);

    static readonly Regex ExplicitTail = new(@"\s*[\(（\[]\s*Explicit\s*[\)）\]]\s*$", RegexOptions.IgnoreCase | RegexOptions.Compiled);
    static readonly Regex Spaces = new(@"\s+", RegexOptions.Compiled);

    public static List<string> ArtistNames(string raw)
    {
        if (string.IsNullOrWhiteSpace(raw)) return new List<string> { "未知艺人" };
        var s = raw;
        for (var i = 0; i < ProtectedArtists.Length; i++)
        {
            var name = ProtectedArtists[i];
            if (s.IndexOf(name, StringComparison.OrdinalIgnoreCase) < 0) continue;
            s = Regex.Replace(s, Regex.Escape(name), "\u0001" + i + "\u0002", RegexOptions.IgnoreCase);
        }
        var seen = new HashSet<string>(StringComparer.OrdinalIgnoreCase);
        var result = new List<string>();
        foreach (var rawPart in ArtistSplit.Split(s))
        {
            var part = Regex.Replace(rawPart, "\u0001(\\d+)\u0002", m => ProtectedArtists[int.Parse(m.Groups[1].Value)]).Trim();
            if (part.Length > 0 && seen.Add(part)) result.Add(part);
        }
        if (result.Count == 0) result.Add(raw.Trim());
        return result;
    }

    public static string GenreName(string raw) => string.IsNullOrWhiteSpace(raw) ? "未分类" : raw.Trim();

    public static string GenreKey(string raw) => GenreName(raw).ToLowerInvariant();

    public static string ArtistKey(string name) => name.Trim().ToLowerInvariant();

    /// <summary>专辑标题归一化：去掉末尾的 (Explicit)/[Explicit]，合并空白、转小写；空标题归入未知专辑。</summary>
    public static string AlbumTitleKey(string raw)
    {
        var s = ExplicitTail.Replace((raw ?? "").Trim(), "").Trim();
        s = Spaces.Replace(s, " ").Trim();
        return s.Length == 0 ? "未知专辑" : s.ToLowerInvariant();
    }

    /// <summary>专辑聚合键：优先用 info.json 的 albumGroup，否则按归一化标题；这样同一张合辑里不同艺人的歌会归到一张专辑。</summary>
    public static string AlbumGroupKey(Song song) =>
        string.IsNullOrWhiteSpace(song.AlbumGroup) ? "t:" + AlbumTitleKey(song.Album) : "g:" + song.AlbumGroup.Trim().ToLowerInvariant();
}

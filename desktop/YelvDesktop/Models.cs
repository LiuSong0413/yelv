using System.IO;

namespace YelvDesktop;

public sealed class Song
{
    public string Id { get; set; } = "";
    public string Title { get; set; } = "";
    public string Artist { get; set; } = "";
    public string Album { get; set; } = "";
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
    public static List<string> ArtistNames(string raw)
    {
        var parts = System.Text.RegularExpressions.Regex.Split(raw ?? "", @"\s*[/／]\s*")
            .Select(p => p.Trim()).Where(p => p.Length > 0).ToList();
        if (parts.Count == 0) parts.Add(string.IsNullOrWhiteSpace(raw) ? "未知艺人" : raw.Trim());
        return parts;
    }

    public static string GenreName(string raw) => string.IsNullOrWhiteSpace(raw) ? "未分类" : raw.Trim();

    public static string ArtistKey(string name) => name.Trim().ToLowerInvariant();
}

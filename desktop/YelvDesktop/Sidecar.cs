using System.IO;

namespace YelvDesktop;

/// Same lookup order as the phone: beside the audio, then the library's typed folders.
public static class Sidecar
{
    public static readonly string[] ImageExts = { "jpg", "jpeg", "png", "webp" };
    public const string Music = "music", Lyrics = "lyrics", Covers = "covers", Artists = "artists", Info = "info", Playlists = "playlists";

    public static List<string> Roots(string audioPath, string sidecarDir = "")
    {
        var roots = new List<string>();
        void Add(string? p)
        {
            if (string.IsNullOrWhiteSpace(p)) return;
            var full = Path.GetFullPath(p);
            if (!roots.Contains(full)) roots.Add(full);
        }
        var dir = Path.GetDirectoryName(Path.GetFullPath(audioPath));
        Add(dir);
        Add(dir == null ? null : Path.GetDirectoryName(dir));
        if (!string.IsNullOrWhiteSpace(sidecarDir))
        {
            Add(sidecarDir);
            Add(Path.GetDirectoryName(Path.GetFullPath(sidecarDir)));
        }
        return roots;
    }

    static string? FirstReadable(IEnumerable<string> roots, Func<string, IEnumerable<string>> candidates)
    {
        foreach (var root in roots)
            foreach (var f in candidates(root))
                if (File.Exists(f)) return f;
        return null;
    }

    /// 这首歌自己的文件：音频，以及同名歌词、简介、封面。不包含艺人照片和文件夹封面。
    public static List<string> OwnedFiles(string audioPath)
    {
        var found = new List<string>();
        if (File.Exists(audioPath)) found.Add(audioPath);
        var baseName = Path.GetFileNameWithoutExtension(audioPath);
        var dirs = new List<string>();
        var parent = Path.GetDirectoryName(audioPath);
        if (!string.IsNullOrEmpty(parent)) dirs.Add(parent);
        var root = string.IsNullOrEmpty(parent) ? null : Path.GetDirectoryName(parent);
        if (!string.IsNullOrEmpty(root))
        {
            dirs.Add(root);
            dirs.Add(Path.Combine(root, Lyrics));
            dirs.Add(Path.Combine(root, Covers));
            dirs.Add(Path.Combine(root, Info));
        }
        var names = new List<string> { baseName + ".lrc", baseName + ".zh.lrc", baseName + ".tr.lrc", baseName + ".info.json" };
        foreach (var ext in new[] { "jpg", "jpeg", "png", "webp" }) names.Add(baseName + "." + ext);
        foreach (var dir in dirs.Distinct(StringComparer.OrdinalIgnoreCase))
        {
            foreach (var name in names)
            {
                var path = Path.Combine(dir, name);
                if (!File.Exists(path)) continue;
                if (found.Any(p => string.Equals(p, path, StringComparison.OrdinalIgnoreCase))) continue;
                found.Add(path);
            }
        }
        return found;
    }

    public static string? InfoFile(string audioPath, string sidecarDir)
    {
        var b = Path.GetFileNameWithoutExtension(audioPath);
        return FirstReadable(Roots(audioPath, sidecarDir), r => new[] { Path.Combine(r, b + ".info.json"), Path.Combine(r, Info, b + ".info.json") });
    }

    public static string? LrcFile(string audioPath, string sidecarDir)
    {
        var b = Path.GetFileNameWithoutExtension(audioPath);
        return FirstReadable(Roots(audioPath, sidecarDir), r => new[] { Path.Combine(r, b + ".lrc"), Path.Combine(r, Lyrics, b + ".lrc") });
    }

    public static string? TranslationFile(string audioPath, string sidecarDir)
    {
        var b = Path.GetFileNameWithoutExtension(audioPath);
        return FirstReadable(Roots(audioPath, sidecarDir), r => new[]
        {
            Path.Combine(r, Lyrics, b + ".zh.lrc"), Path.Combine(r, b + ".zh.lrc"),
            Path.Combine(r, Lyrics, b + ".tr.lrc"), Path.Combine(r, b + ".tr.lrc"),
        });
    }

    public static string? CoverFile(string audioPath, string sidecarDir)
    {
        var b = Path.GetFileNameWithoutExtension(audioPath);
        var hit = FirstReadable(Roots(audioPath, sidecarDir), r =>
            ImageExts.Select(e => Path.Combine(r, b + "." + e))
                .Concat(ImageExts.Select(e => Path.Combine(r, Covers, b + "." + e))));
        if (hit != null) return hit;
        var dir = Path.GetDirectoryName(Path.GetFullPath(audioPath));
        if (dir == null) return null;
        return FirstReadable(new[] { dir }, r => new[] { "folder.jpg", "cover.jpg", "folder.png", "cover.png" }.Select(n => Path.Combine(r, n)));
    }

    public static List<string> ArtistKeys(string name)
    {
        var exact = ArtistFileKey(name);
        var parts = System.Text.RegularExpressions.Regex.Split(name, @"\s*[/／&、,]\s*|\s+_|_\s+|\s+feat\.?\s+",
                System.Text.RegularExpressions.RegexOptions.IgnoreCase)
            .Select(ArtistFileKey)
            .Where(p => p.Length > 0 && !p.Equals(exact, StringComparison.OrdinalIgnoreCase))
            .Distinct().ToList();
        parts.Insert(0, exact);
        return parts;
    }

    public static string ArtistFileKey(string name)
    {
        var cleaned = System.Text.RegularExpressions.Regex.Replace(name.Trim(), @"[\\/:*?""<>|]", "");
        return cleaned.Length == 0 ? "unknown" : cleaned;
    }

    public static string? ArtistImage(string name, IEnumerable<string> songPaths, string sidecarDir = "")
    {
        var keys = ArtistKeys(name).Select(k => k.ToLowerInvariant()).ToList();
        var roots = new List<string>();
        foreach (var p in songPaths)
            foreach (var r in Roots(p, sidecarDir))
                if (!roots.Contains(r)) roots.Add(r);
        foreach (var root in roots)
        {
            var dir = Path.Combine(root, Artists);
            if (!Directory.Exists(dir)) continue;
            var index = Directory.EnumerateFiles(dir).ToDictionary(f => Path.GetFileName(f).ToLowerInvariant(), f => f);
            foreach (var key in keys)
                foreach (var ext in ImageExts)
                    if (index.TryGetValue(key + "." + ext, out var f)) return f;
            foreach (var key in keys)
            {
                if (key.Length < 4) continue;
                var hit = index.FirstOrDefault(kv =>
                {
                    var stem = Path.GetFileNameWithoutExtension(kv.Key);
                    return stem.StartsWith(key + " ") || stem.StartsWith(key + "-") || stem.StartsWith(key + "_");
                }).Value;
                if (hit != null) return hit;
            }
        }
        return null;
    }
}

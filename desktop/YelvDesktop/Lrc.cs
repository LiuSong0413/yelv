using System.IO;
using System.Text.RegularExpressions;

namespace YelvDesktop;

public static class Lrc
{
    static readonly Regex TimeTag = new(@"\[(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?]", RegexOptions.Compiled);
    static readonly Regex WordTag = new(@"<\d{1,2}:\d{1,2}(?:[.:]\d{1,3})?>", RegexOptions.Compiled);
    static readonly Regex OffsetTag = new(@"\[offset:\s*(-?\d+)\s*\]", RegexOptions.Compiled);

    public static List<LyricLine> Parse(string content)
    {
        var offset = 0L;
        var m = OffsetTag.Match(content);
        if (m.Success) long.TryParse(m.Groups[1].Value, out offset);
        var lines = new List<LyricLine>();
        foreach (var raw in content.Replace("\r\n", "\n").Replace("\r", "\n").Split('\n'))
        {
            var matches = TimeTag.Matches(raw);
            if (matches.Count == 0) continue;
            var owned = new List<(Match Tag, string Text)>();
            for (var i = 0; i < matches.Count; i++)
            {
                var start = matches[i].Index + matches[i].Length;
                var end = i + 1 < matches.Count ? matches[i + 1].Index : raw.Length;
                var piece = WordTag.Replace(raw[start..end], "").Trim();
                if (piece.Length > 0) owned.Add((matches[i], piece));
            }
            if (owned.Count == 0) continue;
            if (owned.Count == 1)
                foreach (Match match in matches) lines.Add(new LyricLine { TimeMs = Stamp(match) - offset, Text = owned[0].Text });
            else
                foreach (var (tag, piece) in owned) lines.Add(new LyricLine { TimeMs = Stamp(tag) - offset, Text = piece });
        }
        var sorted = lines.OrderBy(l => l.TimeMs).ToList();
        if (sorted.Count == 0 && content.Trim().Length > 0)
        {
            return content.Split('\n').Select(l => l.Trim())
                .Where(l => l.Length > 0 && !l.StartsWith('['))
                .Select(l => new LyricLine { TimeMs = -1, Text = l }).ToList();
        }
        return sorted;
    }

    static List<LyricLine> Embedded(string path)
    {
        try
        {
            using var file = TagLib.File.Create(path);
            var text = file.Tag.Lyrics;
            if (string.IsNullOrWhiteSpace(text)) return new();
            return Parse(text);
        }
        catch { return new(); }
    }

    static long Stamp(Match m)
    {
        var min = long.Parse(m.Groups[1].Value);
        var sec = long.Parse(m.Groups[2].Value);
        var fracStr = m.Groups[3].Value;
        var frac = fracStr.Length switch { 1 => long.Parse(fracStr) * 100, 2 => long.Parse(fracStr) * 10, 3 => long.Parse(fracStr), _ => 0 };
        return min * 60000 + sec * 1000 + frac;
    }

    public static List<LyricLine> Load(Song song, string sidecarDir)
    {
        var file = Sidecar.LrcFile(song.Path, sidecarDir);
        var lines = file != null ? Parse(File.ReadAllText(file)) : new List<LyricLine>();
        if (lines.Count == 0) lines = Embedded(song.Path);
        if (lines.Count == 0) return lines;
        var trFile = Sidecar.TranslationFile(song.Path, sidecarDir);
        if (trFile == null) return lines;
        var tr = Parse(File.ReadAllText(trFile)).Where(l => l.TimeMs >= 0 && l.Text.Length > 0).ToList();
        if (tr.Count == 0) return lines;
        var used = new HashSet<int>();
        foreach (var line in lines)
        {
            if (line.TimeMs < 0) continue;
            var best = -1;
            var bestGap = long.MaxValue;
            for (var i = 0; i < tr.Count; i++)
            {
                if (used.Contains(i)) continue;
                var gap = Math.Abs(tr[i].TimeMs - line.TimeMs);
                if (gap < bestGap) { bestGap = gap; best = i; }
            }
            if (best >= 0 && bestGap <= 900)
            {
                used.Add(best);
                line.Translation = tr[best].Text;
            }
        }
        return lines;
    }
}

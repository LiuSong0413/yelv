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
            var text = WordTag.Replace(raw[(matches[^1].Index + matches[^1].Length)..], "").Trim();
            if (text.Length == 0) continue;
            foreach (Match match in matches)
                lines.Add(new LyricLine { TimeMs = Stamp(match) - offset, Text = text });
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
        if (lines.Count == 0) return lines;
        var trFile = Sidecar.TranslationFile(song.Path, sidecarDir);
        if (trFile == null) return lines;
        var tr = Parse(File.ReadAllText(trFile)).Where(l => l.TimeMs >= 0 && l.Text.Length > 0).ToList();
        if (tr.Count == 0) return lines;
        foreach (var line in lines)
        {
            if (line.TimeMs < 0) continue;
            var best = tr.OrderBy(t => Math.Abs(t.TimeMs - line.TimeMs)).FirstOrDefault();
            if (best != null && Math.Abs(best.TimeMs - line.TimeMs) <= 900) line.Translation = best.Text;
        }
        return lines;
    }
}

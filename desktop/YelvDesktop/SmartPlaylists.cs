namespace YelvDesktop;

/// Collections derived from the tags already on the files — same rules as the phone.
public static class SmartPlaylists
{
    const int MinMood = 3, MinGroup = 3, MinEra = 4;

    record Mood(string Key, string Title, string Subtitle, string[] Words);

    static readonly Mood[] Moods =
    {
        new("night", "深夜电台", "低语、氛围与慢拍", new[]{"ambient","氛围","downtempo","chill","lo-fi","lofi","jazz","爵士","soul","灵魂","r&b","dream pop","trip-hop","bedroom"}),
        new("pulse", "心跳加速", "电子、舞曲与高能节拍", new[]{"house","techno","trance","electro","电子","dance","舞曲","edm","drum","bass","garage","breakbeat","club","rave","hardcore"}),
        new("soft", "温柔时刻", "抒情、民谣与原声", new[]{"ballad","抒情","folk","民谣","acoustic","原声","piano","钢琴","singer","唱作","治愈","温柔","ballade"}),
        new("focus", "专注心流", "纯音乐与长线条", new[]{"instrumental","纯音乐","post-rock","后摇","classical","古典","soundtrack","原声带","score","配乐","ambient","氛围","minimal"}),
        new("urban", "街头律动", "嘻哈、说唱与节奏", new[]{"hip-hop","hiphop","rap","说唱","嘻哈","trap","grime","urban","节奏布鲁斯","funk","放克"}),
        new("retro", "复古回声", "老歌与旧日音色", new[]{"oldies","复古","retro","disco","motown","经典","怀旧","city pop","昭和"}),
    };

    public static List<SmartPlaylist> Build(IEnumerable<Song> songs, ISet<string> blocked)
    {
        var pool = songs.Where(s => !blocked.Contains(s.Id)).ToList();
        if (pool.Count == 0) return new();
        var outList = new List<SmartPlaylist>();

        for (var i = 0; i < Moods.Length; i++)
        {
            var mood = Moods[i];
            var hits = pool.Where(s => Matches(s, mood)).ToList();
            if (hits.Count < MinMood) continue;
            outList.Add(new SmartPlaylist
            {
                Key = "mood:" + mood.Key,
                Title = mood.Title,
                Subtitle = mood.Subtitle,
                Kind = SmartKind.Mood,
                Tone = i,
                Songs = hits.OrderBy(s => s.Artist).ThenBy(s => s.Title).ToList(),
            });
        }

        foreach (var g in pool.SelectMany(s => Names.ArtistNames(s.Artist).Select(n => (Name: n, Song: s)))
                     .GroupBy(p => Names.ArtistKey(p.Name))
                     .Select(g => (Name: g.First().Name, List: g.Select(p => p.Song).ToList()))
                     .Where(x => x.List.Count >= MinGroup)
                     .OrderByDescending(x => x.List.Count).ThenBy(x => x.Name).Take(6))
        {
            outList.Add(new SmartPlaylist
            {
                Key = "artist:" + g.Name,
                Title = g.Name,
                Subtitle = g.List.Count + " 首 · 这位歌手的全部",
                Kind = SmartKind.Artist,
                Tone = 6,
                Songs = g.List.OrderBy(s => s.Album).ThenBy(s => s.Track).ThenBy(s => s.Title).ToList(),
            });
        }

        foreach (var g in pool.Where(s => s.Genre.Length > 0).GroupBy(s => Names.GenreKey(s.Genre))
                     .Where(g => g.Count() >= MinGroup)
                     .OrderByDescending(g => g.Count()).ThenBy(g => g.Key).Take(6))
        {
            outList.Add(new SmartPlaylist
            {
                Key = "genre:" + g.GroupBy(s => Names.GenreName(s.Genre)).OrderByDescending(x => x.Count()).First().Key,
                Title = g.GroupBy(s => Names.GenreName(s.Genre)).OrderByDescending(x => x.Count()).First().Key,
                Subtitle = g.Count() + " 首 · 同一种声音",
                Kind = SmartKind.Genre,
                Tone = 7,
                Songs = g.OrderBy(s => s.Artist).ThenBy(s => s.Album).ThenBy(s => s.Title).ToList(),
            });
        }

        foreach (var g in pool.Where(s => s.Year > 0).GroupBy(s => s.Year / 10 * 10)
                     .Where(g => g.Count() >= MinEra)
                     .OrderByDescending(g => g.Key).Take(4))
        {
            outList.Add(new SmartPlaylist
            {
                Key = "era:" + g.Key,
                Title = g.Key + " 年代",
                Subtitle = g.Count() + " 首 · " + g.Key + "–" + (g.Key + 9),
                Kind = SmartKind.Era,
                Tone = 8,
                Songs = g.OrderBy(s => s.Year).ThenBy(s => s.Artist).ThenBy(s => s.Title).ToList(),
            });
        }

        return outList;
    }

    static bool Matches(Song s, Mood mood)
    {
        var text = (s.Genre + " " + s.Album + " " + s.Title + " " + s.Intro).ToLowerInvariant();
        return mood.Words.Any(w => WordHit(text, w));
    }

    static bool WordHit(string text, string word)
    {
        if (word.Any(c => c > 127)) return text.Contains(word);
        return System.Text.RegularExpressions.Regex.IsMatch(
            text, @"(?<![a-z0-9])" + System.Text.RegularExpressions.Regex.Escape(word) + @"(?![a-z0-9])");
    }
}

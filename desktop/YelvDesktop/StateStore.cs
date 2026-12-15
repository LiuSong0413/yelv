using System.IO;
using System.Text;
using System.Text.Encodings.Web;
using System.Text.Json;
using System.Text.Json.Nodes;

namespace YelvDesktop;

/// <summary>
/// 用户数据：收藏 / 不喜欢 / 最近播放 / 听歌记录 / 歌单 / 部分设置。
///
/// 权威数据是 <c>MusicFile/user/&lt;user&gt;/profile.json</c>（结构见 docs/sync.md），
/// 本机 <c>%LOCALAPPDATA%\YelvDesktop\state*.json</c> 既当缓存也当旧版 state.json 的迁移来源。
/// 对外仍以 <see cref="Song.Id"/>（绝对路径）操作，内部按 MusicFile 下的相对 key 保存；
/// 不在 MusicFile 里的歌曲只留在本机缓存，不写进共享文件。
/// 每次写操作都会尝试双写 profile.json 与本机缓存（临时文件 + 原子替换），内容没变化时不落盘。
/// </summary>
public sealed class StateStore
{
    /// <summary>收藏 / 不喜欢 / 最近播放的一条记录。</summary>
    public sealed class Entry
    {
        /// <summary>MusicFile 下的相对 key（/ 分隔）；本机独有歌曲为空。</summary>
        public string Key { get; set; } = "";
        /// <summary>不在 MusicFile 内的歌曲 id（本机独有，不写进共享文件）。</summary>
        public string LocalId { get; set; } = "";
        /// <summary>收藏 / 不喜欢的墓碑：false 表示取消，其 At 参与比较。</summary>
        public bool On { get; set; } = true;
        public long At { get; set; }
        public int Count { get; set; }
        public long ListenMs { get; set; }
    }

    /// <summary>一次播放的历史记录；按条存储，合并时按 Id 取并集。</summary>
    public sealed class HistoryRow
    {
        public string Id { get; set; } = "";
        public string Key { get; set; } = "";
        public string LocalId { get; set; } = "";
        public long At { get; set; }
        public long ListenMs { get; set; }
    }

    /// <summary>共享设置里的一项：值 + 最后修改时间（毫秒）。</summary>
    public sealed class Setting
    {
        public JsonElement Value { get; set; }
        public long At { get; set; }
    }

    /// <summary>一份 profile.json / 本机缓存的完整内容，用于读取与合并。</summary>
    sealed class Snapshot
    {
        public List<Entry> Favorites { get; set; } = new();
        public List<Entry> Dislikes { get; set; } = new();
        public List<Entry> Recent { get; set; } = new();
        public List<HistoryRow> History { get; set; } = new();
        public List<Playlist> Playlists { get; set; } = new();
        public Dictionary<string, Setting> Settings { get; set; } = new(StringComparer.Ordinal);
        /// <summary>未知的顶层字段（例如手机的 searchHistory），原样保留。</summary>
        public JsonObject? Extra { get; set; }
        public long NextPlaylistId { get; set; } = 1;
        public long UpdatedAt { get; set; }
    }

    public event Action? Changed;

    Snapshot _data = new();

    public List<Entry> Favorites => _data.Favorites;
    public List<Entry> Dislikes => _data.Dislikes;
    public List<Entry> Recent => _data.Recent;
    public List<HistoryRow> History => _data.History;
    /// <summary>未删除的歌单（删除墓碑留在内部，不显示）。</summary>
    public List<Playlist> Playlists => _data.Playlists.Where(p => !p.Deleted).ToList();
    public long NextPlaylistId { get => _data.NextPlaylistId; private set => _data.NextPlaylistId = value; }

    /// <summary>当前用户目录名（空用户为 default）。</summary>
    public string ActiveUser => _userDir;
    public string Root => _root;
    public string ProfilePath => _profilePath;

    readonly string _dir;
    readonly string _legacyStatePath;
    string _root = "";
    string _userDir = "default";
    string _profilePath = "";
    string _cachePath = "";
    bool _loaded;
    long _profileUpdatedAt;
    long _cacheUpdatedAt;
    string? _lastProfileText;
    string? _lastCacheText;
    SongIndex? _songIndex;

    static readonly UTF8Encoding Utf8NoBom = new(false);

    static readonly HashSet<string> KnownProfileKeys = new(StringComparer.Ordinal)
    {
        "version", "updatedAt", "favorites", "dislikes", "recent", "history",
        "playlists", "settings", "nextPlaylistId",
    };

    /// <param name="localDataDir">本机缓存目录；默认 %LOCALAPPDATA%\YelvDesktop（测试时可指定临时目录）。</param>
    public StateStore(string? localDataDir = null)
    {
        _dir = string.IsNullOrWhiteSpace(localDataDir)
            ? Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "YelvDesktop")
            : localDataDir;
        _legacyStatePath = Path.Combine(_dir, "state.json");
        Directory.CreateDirectory(_dir);
    }

    // ==================== 挂载 / 读取 ====================

    /// <summary>
    /// 指向 MusicFile 根目录与用户；启动、换目录、同步完成后都调用一次：重新读取 profile + 本机缓存，
    /// 按 docs/sync.md 合并后把结果写回。目录没变时也重新读取，因为同步脚本会改文件。
    /// </summary>
    public void Attach(string root, string userId)
    {
        _root = root ?? "";
        _userDir = NormalizeUser(userId);
        _profilePath = _root.Length == 0 ? "" : Path.Combine(_root, "user", _userDir, "profile.json");
        _cachePath = CachePathFor(_userDir);
        _songIndex = null;
        Reload();
    }

    /// <summary>用户 ID 变化：立即切到新用户目录（旧用户数据在每次写操作时已落盘，不会丢）。</summary>
    public void SetUser(string userId)
    {
        var dir = NormalizeUser(userId);
        if (dir == _userDir) return;
        _userDir = dir;
        _cachePath = CachePathFor(dir);
        if (_root.Length > 0) _profilePath = Path.Combine(_root, "user", dir, "profile.json");
        _songIndex = null;
        if (_loaded)
        {
            Reload();
            Changed?.Invoke();
        }
    }

    /// <summary>用户 ID → 目录名：与 Android 端一致（trim、非法字符换 _、空则 default、最多 64 字符）。</summary>
    public static string NormalizeUser(string? user)
    {
        if (string.IsNullOrWhiteSpace(user)) return "default";
        var builder = new StringBuilder(user.Length);
        foreach (var ch in user.Trim())
        {
            var invalid = ch is '\\' or '/' or ':' or '*' or '?' or '"' or '<' or '>' or '|' or '\n' or '\r' or '\t';
            builder.Append(invalid ? '_' : ch);
        }
        var result = builder.ToString().Trim().Trim('.').Trim();
        if (result.Length == 0) return "default";
        return result.Length > 64 ? result[..64].Trim().Trim('.').Trim() : result;
    }

    string CachePathFor(string userDir) =>
        userDir == "default" ? _legacyStatePath : Path.Combine(_dir, "state." + userDir + ".json");

    void Reload()
    {
        var merged = new Snapshot();
        _lastProfileText = null;
        _lastCacheText = null;
        _profileUpdatedAt = 0;
        _cacheUpdatedAt = 0;

        if (_profilePath.Length > 0 && File.Exists(_profilePath))
        {
            var snapshot = TryReadSnapshot(_profilePath, out _);
            if (snapshot == null) ArchiveCorrupt(_profilePath);
            else
            {
                _profileUpdatedAt = snapshot.UpdatedAt;
                _lastProfileText = BuildProfileText(snapshot, snapshot.UpdatedAt);
                MergeSnapshot(merged, snapshot);
            }
        }

        if (File.Exists(_cachePath))
        {
            var snapshot = TryReadSnapshot(_cachePath, out var nativeFormat);
            if (snapshot == null) ArchiveCorrupt(_cachePath);
            else
            {
                if (nativeFormat)
                {
                    _cacheUpdatedAt = snapshot.UpdatedAt;
                    _lastCacheText = BuildCacheText(snapshot, snapshot.UpdatedAt);
                }
                MergeSnapshot(merged, snapshot);
            }
        }

        // 不把「默认用户的缓存」当其它用户的旧数据迁移；旧版 state.json（无 version）才迁移一次，
        // 迁移后归档成 .bak，避免以后重复并入。
        if (!PathEquals(_cachePath, _legacyStatePath) && File.Exists(_legacyStatePath))
        {
            var legacy = TryReadSnapshot(_legacyStatePath, out var nativeFormat);
            if (legacy != null && !nativeFormat)
            {
                MergeSnapshot(merged, legacy);
                ArchiveLegacy(_legacyStatePath);
            }
        }

        Normalize(merged);
        _data = merged;
        _loaded = true;
        Save();
    }

    // ==================== 写入 ====================

    /// <summary>把当前数据写回 profile.json 与本机缓存；内容没变化时不写、不触发 Changed。</summary>
    public void Save()
    {
        if (!_loaded) return;
        var changed = false;
        try
        {
            if (_profilePath.Length > 0 && Directory.Exists(_root))
            {
                var text = BuildProfileText(_data, _profileUpdatedAt);
                if (!string.Equals(text, _lastProfileText, StringComparison.Ordinal))
                {
                    _profileUpdatedAt = NextTimestamp(_profileUpdatedAt);
                    text = BuildProfileText(_data, _profileUpdatedAt);
                    if (WriteAtomic(_profilePath, text))
                    {
                        _lastProfileText = text;
                        changed = true;
                    }
                }
            }

            var cacheText = BuildCacheText(_data, _cacheUpdatedAt);
            if (!string.Equals(cacheText, _lastCacheText, StringComparison.Ordinal))
            {
                _cacheUpdatedAt = NextTimestamp(_cacheUpdatedAt);
                cacheText = BuildCacheText(_data, _cacheUpdatedAt);
                if (WriteAtomic(_cachePath, cacheText))
                {
                    _lastCacheText = cacheText;
                    changed = true;
                }
            }
        }
        catch
        {
            // 磁盘暂时不可写（U 盘拔出、被同步脚本占用等）时保留内存数据，下次写操作再试。
        }
        if (changed) Changed?.Invoke();
    }

    static bool WriteAtomic(string path, string text)
    {
        try
        {
            var directory = Path.GetDirectoryName(path);
            if (!string.IsNullOrEmpty(directory)) Directory.CreateDirectory(directory);
            var temp = path + ".tmp-" + Guid.NewGuid().ToString("N");
            File.WriteAllText(temp, text, Utf8NoBom);
            try
            {
                File.Move(temp, path, overwrite: true);
            }
            catch
            {
                try { File.Delete(temp); } catch { }
                throw;
            }
            return true;
        }
        catch
        {
            return false;
        }
    }

    static void ArchiveCorrupt(string path)
    {
        try
        {
            if (!File.Exists(path)) return;
            File.Move(path, path + "." + DateTime.Now.ToString("yyyyMMddHHmmss") + ".bad", overwrite: true);
        }
        catch { }
    }

    static void ArchiveLegacy(string path)
    {
        try
        {
            if (File.Exists(path)) File.Move(path, path + ".bak", overwrite: true);
        }
        catch { }
    }

    static bool PathEquals(string a, string b) =>
        string.Equals(SafeFullPath(a), SafeFullPath(b), StringComparison.OrdinalIgnoreCase);

    static string? SafeFullPath(string path)
    {
        try { return string.IsNullOrEmpty(path) ? null : Path.GetFullPath(path); } catch { return null; }
    }

    static long Now() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

    static long NextTimestamp(long previous) => Math.Max(Now(), previous + 1);

    // ==================== 收藏 / 不喜欢 / 最近 / 听歌记录 ====================

    static string EntryIdentity(Entry entry) =>
        entry.Key.Length > 0 ? "k:" + entry.Key :
        entry.LocalId.Length > 0 ? "l:" + entry.LocalId : "";

    static string RowRef(HistoryRow row) =>
        row.Key.Length > 0 ? "k:" + row.Key :
        row.LocalId.Length > 0 ? "l:" + row.LocalId : "";

    static Entry CloneEntry(Entry entry) => new()
    {
        Key = entry.Key,
        LocalId = entry.LocalId,
        On = entry.On,
        At = entry.At,
        Count = entry.Count,
        ListenMs = entry.ListenMs,
    };

    static HistoryRow CloneRow(HistoryRow row) => new()
    {
        Id = row.Id,
        Key = row.Key,
        LocalId = row.LocalId,
        At = row.At,
        ListenMs = row.ListenMs,
    };

    static Entry? FindEntry(List<Entry> list, string identity) =>
        list.FirstOrDefault(e => EntryIdentity(e) == identity);

    public bool IsFavorite(string id) => FindEntry(Favorites, RefForSongId(id)) is { On: true };
    public bool IsDisliked(string id) => FindEntry(Dislikes, RefForSongId(id)) is { On: true };

    public ISet<string> DislikedIds => Dislikes
        .Where(d => d.On)
        .Select(d => d.Key.Length > 0 ? IdForKey(d.Key) : d.LocalId)
        .Where(id => id.Length > 0)
        .ToHashSet(StringComparer.OrdinalIgnoreCase);

    string RefForSongId(string id)
    {
        if (string.IsNullOrEmpty(id)) return "";
        var key = KeyForSongId(id);
        return key != null ? "k:" + key : "l:" + id;
    }

    public void ToggleFavorite(string id)
    {
        var reference = RefForSongId(id);
        if (reference.Length == 0) return;
        var key = KeyForSongId(id) ?? "";
        var at = Now();
        var favorite = FindEntry(Favorites, reference);
        if (favorite == null)
            Favorites.Add(new Entry { Key = key, LocalId = key.Length > 0 ? "" : id, On = true, At = at });
        else
        {
            favorite.On = !favorite.On;
            favorite.At = at;
        }
        var dislike = FindEntry(Dislikes, reference);
        if (dislike is { On: true })
        {
            dislike.On = false;
            dislike.At = at;
        }
        Save();
    }

    public void ToggleDislike(string id)
    {
        var reference = RefForSongId(id);
        if (reference.Length == 0) return;
        var key = KeyForSongId(id) ?? "";
        var at = Now();
        var dislike = FindEntry(Dislikes, reference);
        if (dislike == null)
            Dislikes.Add(new Entry { Key = key, LocalId = key.Length > 0 ? "" : id, On = true, At = at });
        else
        {
            dislike.On = !dislike.On;
            dislike.At = at;
        }
        var favorite = FindEntry(Favorites, reference);
        if (favorite is { On: true })
        {
            favorite.On = false;
            favorite.At = at;
        }
        Save();
    }

    public void RecordPlay(string id)
    {
        if (string.IsNullOrEmpty(id)) return;
        var key = KeyForSongId(id) ?? "";
        var reference = key.Length > 0 ? "k:" + key : "l:" + id;
        var at = Now();
        var recent = FindEntry(Recent, reference);
        if (recent == null)
            Recent.Add(new Entry { Key = key, LocalId = key.Length > 0 ? "" : id, At = at, Count = 1 });
        else
        {
            recent.At = at;
            recent.Count++;
        }
        History.Add(new HistoryRow
        {
            Id = NewUniqueHistoryId(at),
            Key = key,
            LocalId = key.Length > 0 ? "" : id,
            At = at,
        });
        Save();
    }

    string NewUniqueHistoryId(long at)
    {
        for (var attempt = 0; attempt < 8; attempt++)
        {
            var id = NewHistoryId(at);
            if (!_data.History.Any(h => h.Id == id)) return id;
        }
        return "h-" + at + "-" + Guid.NewGuid().ToString("N")[..6];
    }

    public void AddListen(string id, long deltaMs)
    {
        if (deltaMs <= 0 || string.IsNullOrEmpty(id)) return;
        var reference = RefForSongId(id);
        var row = History.Where(h => RowRef(h) == reference).OrderByDescending(h => h.At).FirstOrDefault();
        if (row == null) return;
        row.ListenMs += Math.Min(deltaMs, 15_000);
        Save();
    }

    /// <summary>历史记录 id：<c>"h-" + at + "-" + 随机短串</c>（见 docs/sync.md）。</summary>
    static string NewHistoryId(long at) => "h-" + at + "-" + RandomShort(4);

    static string RandomShort(int length)
    {
        const string alphabet = "0123456789abcdef";
        var buffer = new char[length];
        for (var i = 0; i < length; i++) buffer[i] = alphabet[Random.Shared.Next(alphabet.Length)];
        return new string(buffer);
    }

    public void Purge(string id)
    {
        if (PurgeCore(id)) Save();
    }

    public void PurgeMany(IEnumerable<string> ids)
    {
        var changed = false;
        foreach (var id in ids)
            if (PurgeCore(id)) changed = true;
        if (changed) Save();
    }

    bool PurgeCore(string id)
    {
        if (string.IsNullOrEmpty(id)) return false;
        var key = KeyForSongId(id);
        var reference = key != null ? "k:" + key : "l:" + id;
        var at = Now();

        var favorite = FindEntry(Favorites, reference);
        if (favorite != null)
        {
            if (key != null) { favorite.On = false; favorite.At = at; }
            else Favorites.Remove(favorite);
        }
        var dislike = FindEntry(Dislikes, reference);
        if (dislike != null)
        {
            if (key != null) { dislike.On = false; dislike.At = at; }
            else Dislikes.Remove(dislike);
        }
        Recent.RemoveAll(e => EntryIdentity(e) == reference);
        History.RemoveAll(h => RowRef(h) == reference);

        var song = key ?? id;
        foreach (var playlist in _data.Playlists)
        {
            if (!playlist.Songs.Contains(song)) continue;
            playlist.Songs.RemoveAll(s => s == song);
            playlist.AddedAt.Remove(song);
            playlist.UpdatedAt = at;
        }
        return true;
    }

    // ==================== 歌单 ====================

    public long CreatePlaylist(string name)
    {
        var at = Now();
        var playlist = new Playlist
        {
            Id = NextPlaylistId++,
            SyncId = Guid.NewGuid().ToString(),
            Name = name,
            CreatedAt = at,
            UpdatedAt = at,
            Songs = new List<string>(),
            AddedAt = new Dictionary<string, long>(),
        };
        _data.Playlists.Insert(0, playlist);
        Save();
        return playlist.Id;
    }

    public void RenamePlaylist(long id, string name)
    {
        var playlist = _data.Playlists.FirstOrDefault(p => p.Id == id && !p.Deleted);
        if (playlist == null || playlist.Name == name) return;
        playlist.Name = name;
        playlist.UpdatedAt = Now();
        Save();
    }

    public void DeletePlaylist(long id)
    {
        var playlist = _data.Playlists.FirstOrDefault(p => p.Id == id && !p.Deleted);
        if (playlist == null) return;
        playlist.Deleted = true;
        playlist.UpdatedAt = Now();
        Save();
    }

    public void AddToPlaylist(long id, IEnumerable<string> songIds)
    {
        var playlist = _data.Playlists.FirstOrDefault(p => p.Id == id && !p.Deleted);
        if (playlist == null) return;
        var at = Now();
        var changed = false;
        foreach (var input in songIds)
        {
            var song = PlaylistSongRef(input);
            if (song.Length == 0 || playlist.Songs.Contains(song)) continue;
            playlist.Songs.Add(song);
            if (!IsAbsoluteSongId(song)) playlist.AddedAt[song] = at;
            changed = true;
        }
        if (!changed) return;
        playlist.UpdatedAt = at;
        Save();
    }

    public void RemoveFromPlaylist(long id, string songId)
    {
        var playlist = _data.Playlists.FirstOrDefault(p => p.Id == id && !p.Deleted);
        if (playlist == null) return;
        var song = PlaylistSongRef(songId);
        var removed = playlist.Songs.RemoveAll(s => s == song) > 0;
        playlist.AddedAt.Remove(song);
        if (!removed) return;
        playlist.UpdatedAt = Now();
        Save();
    }

    public void ReorderPlaylist(long id, List<string> songIds)
    {
        var playlist = _data.Playlists.FirstOrDefault(p => p.Id == id && !p.Deleted);
        if (playlist == null) return;
        var ordered = songIds.Select(PlaylistSongRef)
            .Where(s => s.Length > 0 && playlist.Songs.Contains(s))
            .Distinct(StringComparer.Ordinal)
            .ToList();
        if (ordered.Count == playlist.Songs.Count && ordered.SequenceEqual(playlist.Songs, StringComparer.Ordinal)) return;
        playlist.Songs = ordered;
        playlist.UpdatedAt = Now();
        Save();
    }

    /// <summary>把界面传来的 Song.Id 换成歌单里保存的引用（MusicFile key，或本机独有歌曲的绝对 id）。</summary>
    string PlaylistSongRef(string songOrKey)
    {
        if (string.IsNullOrEmpty(songOrKey)) return "";
        if (!IsAbsoluteSongId(songOrKey)) return songOrKey.Replace('\\', '/');
        return KeyForSongId(songOrKey) ?? songOrKey;
    }

    // ==================== 查询 ====================

    public List<Song> Resolve(IEnumerable<string> refs, Library lib)
    {
        var songs = new List<Song>();
        if (lib == null) return songs;
        foreach (var item in refs)
        {
            if (string.IsNullOrEmpty(item)) continue;
            // 内部引用带 k:（MusicFile key）/ l:（本机绝对路径）前缀，查询时先还原。
            Song? song;
            if (item.StartsWith("k:", StringComparison.Ordinal)) song = SongByKey(lib, item[2..]);
            else if (item.StartsWith("l:", StringComparison.Ordinal)) song = SongById(lib, item[2..]);
            else song = IsAbsoluteSongId(item) ? SongById(lib, item) : SongByKey(lib, item);
            if (song != null) songs.Add(song);
        }
        return songs;
    }

    public List<Song> FavoriteSongs(Library lib) =>
        Resolve(Favorites.Where(f => f.On).OrderByDescending(f => f.At).Select(EntryIdentity), lib);

    public List<Song> DislikedSongs(Library lib) =>
        Resolve(Dislikes.Where(d => d.On).OrderByDescending(d => d.At).Select(EntryIdentity), lib);

    public List<Song> RecentSongs(Library lib, int limit = 20) =>
        Resolve(Recent.OrderByDescending(r => r.At).Take(limit).Select(EntryIdentity), lib);

    public (long Plays, long Songs, long ListenMs) Summary(long since = 0)
    {
        var rows = History.Where(h => h.At >= since).ToList();
        return (
            rows.Count,
            rows.Select(RowRef).Distinct(StringComparer.Ordinal).Count(),
            rows.Sum(h => h.ListenMs));
    }

    public List<(Song Song, int Count, long ListenMs)> Ranking(Library lib, long since = 0) =>
        History.Where(h => h.At >= since)
            .GroupBy(RowRef, StringComparer.Ordinal)
            .Select(g => (Song: ResolveRef(lib, g.Key), Count: g.Count(), ListenMs: g.Sum(x => x.ListenMs)))
            .Where(x => x.Song != null)
            .OrderByDescending(x => x.Count)
            .ThenByDescending(x => x.ListenMs)
            .Take(100)
            .Select(x => (x.Song!, x.Count, x.ListenMs))
            .ToList();

    Song? ResolveRef(Library lib, string reference)
    {
        if (reference.StartsWith("k:", StringComparison.Ordinal)) return SongByKey(lib, reference[2..]);
        if (reference.StartsWith("l:", StringComparison.Ordinal)) return SongById(lib, reference[2..]);
        return null;
    }

    Song? SongByKey(Library lib, string key)
    {
        var index = Index(lib);
        if (key.Length == 0) return null;
        if (index.ByKey.TryGetValue(key, out var song)) return song;
        if (key.IndexOf('\\') >= 0 && index.ByKey.TryGetValue(key.Replace('\\', '/'), out song)) return song;
        return null;
    }

    Song? SongById(Library lib, string id)
    {
        var index = Index(lib);
        if (index.ById.TryGetValue(id, out var song)) return song;
        var full = SafeFullPath(id);
        if (full != null && index.ById.TryGetValue(full, out song)) return song;
        return null;
    }

    SongIndex Index(Library lib)
    {
        var cached = _songIndex;
        if (cached != null && ReferenceEquals(cached.Source, lib.Songs)) return cached;
        var index = new SongIndex { Source = lib.Songs };
        var rootFull = SafeFullPath(_root);
        var prefix = rootFull == null
            ? ""
            : rootFull.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar) + Path.DirectorySeparatorChar;
        foreach (var song in lib.Songs)
        {
            if (!string.IsNullOrEmpty(song.Id)) index.ById[song.Id] = song;
            if (prefix.Length > 0 && song.Path.Length > prefix.Length &&
                song.Path.StartsWith(prefix, StringComparison.OrdinalIgnoreCase))
            {
                index.ByKey[song.Path[prefix.Length..].Replace('\\', '/')] = song;
            }
        }
        _songIndex = index;
        return index;
    }

    sealed class SongIndex
    {
        public List<Song> Source { get; init; } = new();
        public Dictionary<string, Song> ById { get; } = new(StringComparer.OrdinalIgnoreCase);
        public Dictionary<string, Song> ByKey { get; } = new(StringComparer.OrdinalIgnoreCase);
    }

    // ==================== 设置白名单 ====================

    public bool TryGetLongSetting(string name, out long value, out long at)
    {
        value = 0;
        at = 0;
        if (!_data.Settings.TryGetValue(name, out var setting)) return false;
        at = setting.At;
        var element = setting.Value;
        if (element.ValueKind == JsonValueKind.Number && element.TryGetInt64(out value)) return true;
        if (element.ValueKind == JsonValueKind.String && long.TryParse(element.GetString(), out value)) return true;
        return false;
    }

    public bool TryGetBoolSetting(string name, out bool value, out long at)
    {
        value = false;
        at = 0;
        if (!_data.Settings.TryGetValue(name, out var setting)) return false;
        at = setting.At;
        var element = setting.Value;
        if (element.ValueKind is JsonValueKind.True or JsonValueKind.False)
        {
            value = element.GetBoolean();
            return true;
        }
        if (element.ValueKind == JsonValueKind.String && bool.TryParse(element.GetString(), out value)) return true;
        return false;
    }

    public void SetLongSetting(string name, long value) =>
        SetSettingValue(name, JsonSerializer.SerializeToElement(value));

    public void SetBoolSetting(string name, bool value) =>
        SetSettingValue(name, JsonSerializer.SerializeToElement(value));

    void SetSettingValue(string name, JsonElement value)
    {
        _data.Settings[name] = new Setting { Value = value.Clone(), At = Now() };
        Save();
    }

    // ==================== 合并 ====================

    static void MergeSnapshot(Snapshot target, Snapshot source)
    {
        MergeEntries(target.Favorites, source.Favorites, recent: false);
        MergeEntries(target.Dislikes, source.Dislikes, recent: false);
        MergeEntries(target.Recent, source.Recent, recent: true);
        MergeHistory(target.History, source.History);
        MergePlaylists(target.Playlists, source.Playlists);
        MergeSettings(target.Settings, source.Settings);
        if (target.Extra == null && source.Extra != null)
            target.Extra = (JsonObject)source.Extra.DeepClone();
        target.NextPlaylistId = Math.Max(target.NextPlaylistId, source.NextPlaylistId);
    }

    static void MergeEntries(List<Entry> target, List<Entry> source, bool recent)
    {
        foreach (var entry in source)
        {
            var identity = EntryIdentity(entry);
            if (identity.Length == 0) continue;
            var existing = FindEntry(target, identity);
            if (existing == null)
            {
                target.Add(CloneEntry(entry));
                continue;
            }
            if (recent)
            {
                if (entry.At > existing.At || (entry.At == existing.At && entry.Count > existing.Count))
                {
                    existing.At = entry.At;
                    existing.Count = entry.Count;
                }
            }
            else if (entry.At > existing.At || (entry.At == existing.At && !entry.On && existing.On))
            {
                existing.At = entry.At;
                existing.On = entry.On;
            }
        }
    }

    static void MergeHistory(List<HistoryRow> target, List<HistoryRow> source)
    {
        var map = new Dictionary<string, HistoryRow>(StringComparer.Ordinal);
        foreach (var row in target)
            if (row.Id.Length > 0) map[row.Id] = row;
        foreach (var row in source)
        {
            if (row.Id.Length == 0) continue;
            if (!map.TryGetValue(row.Id, out var existing))
            {
                var clone = CloneRow(row);
                target.Add(clone);
                map[row.Id] = clone;
                continue;
            }
            // 同一次播放两端都累计过时取较大值，避免相加重复计数。
            if (row.ListenMs > existing.ListenMs) existing.ListenMs = row.ListenMs;
            if (row.At > existing.At) existing.At = row.At;
            if (existing.Key.Length == 0) existing.Key = row.Key;
            if (existing.LocalId.Length == 0) existing.LocalId = row.LocalId;
        }
    }

    static void MergePlaylists(List<Playlist> target, List<Playlist> source)
    {
        foreach (var playlist in source)
        {
            var match = target.FirstOrDefault(t =>
                (playlist.SyncId.Length > 0 && t.SyncId == playlist.SyncId) ||
                (playlist.SyncId.Length == 0 && t.Name == playlist.Name && t.CreatedAt == playlist.CreatedAt));
            if (match == null) target.Add(ClonePlaylist(playlist));
            else MergePlaylistPair(match, playlist);
        }
    }

    static void MergePlaylistPair(Playlist target, Playlist source)
    {
        var localSongs = target.Songs.Concat(source.Songs)
            .Where(IsAbsoluteSongId)
            .Distinct(StringComparer.Ordinal)
            .ToList();
        var sourceWins = source.UpdatedAt > target.UpdatedAt
            || (source.UpdatedAt == target.UpdatedAt && source.Deleted && !target.Deleted);
        if (sourceWins)
        {
            target.SyncId = source.SyncId.Length > 0 ? source.SyncId : target.SyncId;
            target.Name = source.Name;
            if (source.CreatedAt > 0) target.CreatedAt = source.CreatedAt;
            target.UpdatedAt = source.UpdatedAt;
            target.Deleted = source.Deleted;
            target.Songs = new List<string>(source.Songs);
            target.AddedAt = new Dictionary<string, long>(source.AddedAt);
        }
        foreach (var pair in source.AddedAt)
            if (!target.AddedAt.ContainsKey(pair.Key)) target.AddedAt[pair.Key] = pair.Value;
        // 本机独有歌曲不在共享文件里，换远端版本时保留。
        if (!target.Deleted)
            foreach (var song in localSongs)
                if (!target.Songs.Contains(song)) target.Songs.Add(song);
        if (target.Id <= 0) target.Id = source.Id;
        DedupeSongs(target);
    }

    static void MergeSettings(Dictionary<string, Setting> target, Dictionary<string, Setting> source)
    {
        foreach (var (name, sourceSetting) in source)
        {
            if (!target.TryGetValue(name, out var current))
            {
                target[name] = new Setting { Value = sourceSetting.Value.Clone(), At = sourceSetting.At };
                continue;
            }
            if (sourceSetting.At > current.At)
                target[name] = new Setting { Value = sourceSetting.Value.Clone(), At = sourceSetting.At };
            else if (sourceSetting.At == current.At)
            {
                // 同毫秒不同值：取字典序小的那个，保证两端（C# / Python）结果一致。
                if (string.CompareOrdinal(sourceSetting.Value.GetRawText(), current.Value.GetRawText()) < 0)
                    target[name] = new Setting { Value = sourceSetting.Value.Clone(), At = sourceSetting.At };
            }
        }
    }

    static Playlist ClonePlaylist(Playlist playlist) => new()
    {
        Id = playlist.Id,
        SyncId = playlist.SyncId,
        Name = playlist.Name,
        CreatedAt = playlist.CreatedAt,
        UpdatedAt = playlist.UpdatedAt,
        Deleted = playlist.Deleted,
        Songs = new List<string>(playlist.Songs),
        AddedAt = new Dictionary<string, long>(playlist.AddedAt),
    };

    static void DedupeSongs(Playlist playlist)
    {
        var seen = new HashSet<string>(StringComparer.Ordinal);
        var songs = new List<string>(playlist.Songs.Count);
        foreach (var song in playlist.Songs)
            if (song.Length > 0 && seen.Add(song)) songs.Add(song);
        playlist.Songs = songs;
    }

    // ==================== 规范化 ====================

    void Normalize(Snapshot snapshot)
    {
        snapshot.Favorites = CleanEntries(snapshot.Favorites, recent: false);
        snapshot.Dislikes = CleanEntries(snapshot.Dislikes, recent: false);
        snapshot.Recent = CleanEntries(snapshot.Recent, recent: true);
        snapshot.History = CleanHistory(snapshot.History);
        NormalizePlaylists(snapshot);
    }

    static List<Entry> CleanEntries(List<Entry> source, bool recent)
    {
        var map = new Dictionary<string, Entry>(StringComparer.Ordinal);
        foreach (var entry in source)
        {
            var identity = EntryIdentity(entry);
            if (identity.Length == 0) continue;
            if (!map.TryGetValue(identity, out var current))
            {
                map[identity] = entry;
                continue;
            }
            if (recent)
            {
                if (entry.At > current.At || (entry.At == current.At && entry.Count > current.Count))
                {
                    current.At = entry.At;
                    current.Count = entry.Count;
                }
            }
            else if (entry.At > current.At || (entry.At == current.At && !entry.On && current.On))
            {
                current.At = entry.At;
                current.On = entry.On;
            }
        }
        var list = map.Values.Where(e => e.Key.Length > 0 || e.LocalId.Length > 0).ToList();
        if (recent)
            list.Sort((a, b) =>
            {
                var byAt = b.At.CompareTo(a.At);
                return byAt != 0 ? byAt : string.CompareOrdinal(EntryIdentity(a), EntryIdentity(b));
            });
        else
            list.Sort((a, b) => string.CompareOrdinal(EntryIdentity(a), EntryIdentity(b)));
        return list;
    }

    List<HistoryRow> CleanHistory(List<HistoryRow> source)
    {
        var map = new Dictionary<string, HistoryRow>(StringComparer.Ordinal);
        foreach (var row in source)
        {
            if (row.Id.Length == 0)
            {
                do { row.Id = NewHistoryId(row.At > 0 ? row.At : Now()); }
                while (map.ContainsKey(row.Id));
            }
            if (!map.TryGetValue(row.Id, out var current))
            {
                map[row.Id] = row;
                continue;
            }
            current.ListenMs = Math.Max(current.ListenMs, row.ListenMs);
            if (row.At > current.At) current.At = row.At;
            if (current.Key.Length == 0) current.Key = row.Key;
            if (current.LocalId.Length == 0) current.LocalId = row.LocalId;
        }
        var list = map.Values.Where(h => h.Key.Length > 0 || h.LocalId.Length > 0).ToList();
        list.Sort((a, b) =>
        {
            var byAt = b.At.CompareTo(a.At);
            return byAt != 0 ? byAt : string.CompareOrdinal(a.Id, b.Id);
        });
        return list;
    }

    void NormalizePlaylists(Snapshot snapshot)
    {
        var map = new Dictionary<string, Playlist>(StringComparer.Ordinal);
        foreach (var playlist in snapshot.Playlists)
        {
            if (playlist.SyncId.Length == 0) playlist.SyncId = Guid.NewGuid().ToString();
            if (playlist.CreatedAt <= 0) playlist.CreatedAt = playlist.UpdatedAt > 0 ? playlist.UpdatedAt : Now();
            if (playlist.UpdatedAt <= 0) playlist.UpdatedAt = playlist.CreatedAt;
            DedupeSongs(playlist);
            foreach (var song in playlist.Songs)
                if (!IsAbsoluteSongId(song) && !playlist.AddedAt.ContainsKey(song))
                    playlist.AddedAt[song] = playlist.UpdatedAt;
            if (!map.TryGetValue(playlist.SyncId, out var existing)) map[playlist.SyncId] = playlist;
            else MergePlaylistPair(existing, playlist);
        }

        var list = map.Values.ToList();
        var assigned = new HashSet<long>();
        var next = Math.Max(snapshot.NextPlaylistId, 1);
        foreach (var playlist in list)
            if (playlist.Id > 0) next = Math.Max(next, playlist.Id + 1);
        foreach (var playlist in list)
        {
            if (playlist.Id > 0 && assigned.Add(playlist.Id)) continue;
            while (!assigned.Add(next)) next++;
            playlist.Id = next++;
        }
        snapshot.NextPlaylistId = next;
        list.Sort((a, b) =>
        {
            var byCreated = b.CreatedAt.CompareTo(a.CreatedAt);
            return byCreated != 0 ? byCreated : string.CompareOrdinal(a.SyncId, b.SyncId);
        });
        snapshot.Playlists = list;
    }

    // ==================== 读取解析 ====================

    Snapshot? TryReadSnapshot(string path, out bool nativeFormat)
    {
        nativeFormat = false;
        if (!File.Exists(path)) return null;
        for (var attempt = 0; attempt < 3; attempt++)
        {
            try
            {
                var text = File.ReadAllText(path, Encoding.UTF8);
                if (text.Trim().Length == 0) return null;
                var snapshot = ParseSnapshot(text, out var versioned);
                if (snapshot != null) nativeFormat = versioned;
                return snapshot;
            }
            catch (JsonException) { Thread.Sleep(40); }
            catch (IOException) { Thread.Sleep(60); }
            catch (UnauthorizedAccessException) { return null; }
        }
        return null;
    }

    Snapshot? ParseSnapshot(string text, out bool nativeFormat)
    {
        nativeFormat = false;
        using var document = JsonDocument.Parse(text, new JsonDocumentOptions
        {
            AllowTrailingCommas = true,
            CommentHandling = JsonCommentHandling.Skip,
        });
        var root = document.RootElement;
        if (root.ValueKind != JsonValueKind.Object) return null;

        if (!TryProp(root, "version", out _)) return ParseLegacy(root);
        nativeFormat = true;
        var snapshot = new Snapshot
        {
            UpdatedAt = Num(root, "updatedAt"),
            NextPlaylistId = Math.Max(Num(root, "nextPlaylistId"), 1),
        };
        foreach (var item in ArrayItems(root, "favorites")) snapshot.Favorites.Add(ParseEntry(item, recent: false));
        foreach (var item in ArrayItems(root, "dislikes")) snapshot.Dislikes.Add(ParseEntry(item, recent: false));
        foreach (var item in ArrayItems(root, "recent")) snapshot.Recent.Add(ParseEntry(item, recent: true));
        foreach (var item in ArrayItems(root, "history")) snapshot.History.Add(ParseRow(item));
        foreach (var item in ArrayItems(root, "playlists")) snapshot.Playlists.Add(ParsePlaylist(item));
        ParseSettings(root, snapshot.Settings);
        foreach (var property in root.EnumerateObject())
        {
            if (KnownProfileKeys.Contains(property.Name)) continue;
            snapshot.Extra ??= new JsonObject();
            snapshot.Extra[property.Name] = JsonNode.Parse(property.Value.GetRawText());
        }
        return snapshot;
    }

    /// <summary>旧版 %LOCALAPPDATA%\YelvDesktop\state.json：id 是歌曲绝对路径。</summary>
    Snapshot ParseLegacy(JsonElement root)
    {
        var snapshot = new Snapshot
        {
            NextPlaylistId = Math.Max(Num(root, "nextPlaylistId"), 1),
        };
        foreach (var item in ArrayItems(root, "favorites")) snapshot.Favorites.Add(ParseLegacyEntry(item));
        foreach (var item in ArrayItems(root, "dislikes")) snapshot.Dislikes.Add(ParseLegacyEntry(item));
        foreach (var item in ArrayItems(root, "recent")) snapshot.Recent.Add(ParseLegacyEntry(item));
        foreach (var item in ArrayItems(root, "history"))
        {
            var at = Num(item, "at");
            var id = Str(item, "id");
            var key = KeyForSongId(id);
            string rowId;
            do { rowId = NewHistoryId(at > 0 ? at : Now()); }
            while (snapshot.History.Any(h => h.Id == rowId));
            snapshot.History.Add(new HistoryRow
            {
                Id = rowId,
                Key = key ?? "",
                LocalId = key == null ? id : "",
                At = at,
                ListenMs = Num(item, "listenMs"),
            });
        }
        foreach (var item in ArrayItems(root, "playlists"))
        {
            var createdAt = Num(item, "createdAt");
            var updatedAt = createdAt > 0 ? createdAt : Now();
            var playlist = new Playlist
            {
                Id = Num(item, "id"),
                SyncId = Guid.NewGuid().ToString(),
                Name = Str(item, "name"),
                CreatedAt = updatedAt,
                UpdatedAt = updatedAt,
                Songs = new List<string>(),
                AddedAt = new Dictionary<string, long>(),
            };
            foreach (var song in ArrayItems(item, "songs"))
            {
                if (song.ValueKind != JsonValueKind.String) continue;
                var value = song.GetString() ?? "";
                if (value.Length == 0) continue;
                var key = KeyForSongId(value);
                playlist.Songs.Add(key ?? value);
                if (key != null) playlist.AddedAt[key] = updatedAt;
            }
            snapshot.Playlists.Add(playlist);
        }
        return snapshot;
    }

    static Entry ParseEntry(JsonElement element, bool recent)
    {
        var entry = new Entry
        {
            Key = Str(element, "key"),
            LocalId = Str(element, "path"),
            At = Num(element, "at"),
            Count = (int)Math.Clamp(Num(element, "count"), int.MinValue, int.MaxValue),
            ListenMs = Num(element, "listenMs"),
            On = recent || !TryProp(element, "on", out var on) || on.ValueKind != JsonValueKind.False,
        };
        return entry;
    }

    Entry ParseLegacyEntry(JsonElement element)
    {
        var id = Str(element, "id");
        var key = KeyForSongId(id);
        return new Entry
        {
            Key = key ?? "",
            LocalId = key == null ? id : "",
            On = true,
            At = Num(element, "at"),
            Count = (int)Math.Clamp(Num(element, "count"), int.MinValue, int.MaxValue),
            ListenMs = Num(element, "listenMs"),
        };
    }

    static HistoryRow ParseRow(JsonElement element) => new()
    {
        Id = Str(element, "id"),
        Key = Str(element, "key"),
        LocalId = Str(element, "path"),
        At = Num(element, "at"),
        ListenMs = Num(element, "listenMs"),
    };

    Playlist ParsePlaylist(JsonElement element)
    {
        var playlist = new Playlist
        {
            Id = Num(element, "lid"),
            SyncId = Str(element, "id"),
            Name = Str(element, "name"),
            CreatedAt = Num(element, "createdAt"),
            UpdatedAt = Num(element, "updatedAt"),
            Deleted = Bool(element, "deleted"),
            Songs = new List<string>(),
            AddedAt = new Dictionary<string, long>(),
        };
        foreach (var song in ArrayItems(element, "songs"))
        {
            if (song.ValueKind == JsonValueKind.String)
            {
                var value = song.GetString() ?? "";
                if (value.Length > 0) playlist.Songs.Add(value);
                continue;
            }
            if (song.ValueKind != JsonValueKind.Object) continue;
            var key = Str(song, "key");
            if (key.Length > 0)
            {
                playlist.Songs.Add(key);
                playlist.AddedAt[key] = Num(song, "addedAt");
            }
            else
            {
                var path = Str(song, "path");
                if (path.Length > 0) playlist.Songs.Add(path);
            }
        }
        return playlist;
    }

    static void ParseSettings(JsonElement root, Dictionary<string, Setting> settings)
    {
        if (!TryProp(root, "settings", out var element) || element.ValueKind != JsonValueKind.Object) return;
        foreach (var property in element.EnumerateObject())
        {
            if (property.Value.ValueKind == JsonValueKind.Object &&
                TryProp(property.Value, "v", out var value))
            {
                settings[property.Name] = new Setting
                {
                    Value = value.Clone(),
                    At = Num(property.Value, "at"),
                };
            }
            else
            {
                settings[property.Name] = new Setting { Value = property.Value.Clone(), At = 0 };
            }
        }
    }

    static IEnumerable<JsonElement> ArrayItems(JsonElement element, string name) =>
        TryProp(element, name, out var value) && value.ValueKind == JsonValueKind.Array
            ? value.EnumerateArray()
            : Enumerable.Empty<JsonElement>();

    static string Str(JsonElement element, string name) =>
        TryProp(element, name, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString() ?? ""
            : "";

    static long Num(JsonElement element, string name) =>
        TryProp(element, name, out var value) && value.ValueKind == JsonValueKind.Number && value.TryGetInt64(out var number)
            ? number
            : 0;

    static bool Bool(JsonElement element, string name) =>
        TryProp(element, name, out var value) && value.ValueKind == JsonValueKind.True;

    /// <summary>
    /// 旧版 state.json 用默认的 PascalCase 属性名（Favorites / History / NextPlaylistId…），
    /// 共享 profile 用 camelCase，这里统一按不区分大小写读取。
    /// </summary>
    static bool TryProp(JsonElement element, string name, out JsonElement value)
    {
        if (element.ValueKind == JsonValueKind.Object)
        {
            if (element.TryGetProperty(name, out value)) return true;
            foreach (var property in element.EnumerateObject())
            {
                if (string.Equals(property.Name, name, StringComparison.OrdinalIgnoreCase))
                {
                    value = property.Value;
                    return true;
                }
            }
        }
        value = default;
        return false;
    }

    // ==================== 序列化 ====================

    static string SerializeDocument(Action<Utf8JsonWriter> write)
    {
        using var stream = new MemoryStream();
        using (var writer = new Utf8JsonWriter(stream, new JsonWriterOptions
        {
            Indented = true,
            Encoder = JavaScriptEncoder.UnsafeRelaxedJsonEscaping,
        }))
        {
            writer.WriteStartObject();
            write(writer);
            writer.WriteEndObject();
        }
        return Encoding.UTF8.GetString(stream.ToArray()) + "\n";
    }

    string BuildProfileText(Snapshot snapshot, long updatedAt) => SerializeDocument(writer =>
    {
        writer.WriteNumber("version", 1);
        writer.WriteNumber("updatedAt", updatedAt);
        WriteEntries(writer, "favorites", snapshot.Favorites, recent: false, includeLocal: false);
        WriteEntries(writer, "dislikes", snapshot.Dislikes, recent: false, includeLocal: false);
        WriteEntries(writer, "recent", snapshot.Recent, recent: true, includeLocal: false);
        WriteHistory(writer, snapshot.History, includeLocal: false);
        WritePlaylists(writer, snapshot.Playlists, includeLocal: false);
        WriteSettings(writer, snapshot.Settings);
        WriteExtra(writer, snapshot.Extra);
    });

    string BuildCacheText(Snapshot snapshot, long updatedAt) => SerializeDocument(writer =>
    {
        writer.WriteNumber("version", 1);
        writer.WriteNumber("updatedAt", updatedAt);
        writer.WriteNumber("nextPlaylistId", snapshot.NextPlaylistId);
        WriteEntries(writer, "favorites", snapshot.Favorites, recent: false, includeLocal: true);
        WriteEntries(writer, "dislikes", snapshot.Dislikes, recent: false, includeLocal: true);
        WriteEntries(writer, "recent", snapshot.Recent, recent: true, includeLocal: true);
        WriteHistory(writer, snapshot.History, includeLocal: true);
        WritePlaylists(writer, snapshot.Playlists, includeLocal: true);
        WriteSettings(writer, snapshot.Settings);
        WriteExtra(writer, snapshot.Extra);
    });

    static void WriteEntries(Utf8JsonWriter writer, string name, List<Entry> entries, bool recent, bool includeLocal)
    {
        writer.WriteStartArray(name);
        foreach (var entry in entries.OrderBy(EntryIdentity, StringComparer.Ordinal))
        {
            if (entry.Key.Length == 0 && (!includeLocal || entry.LocalId.Length == 0)) continue;
            writer.WriteStartObject();
            if (entry.Key.Length > 0) writer.WriteString("key", entry.Key);
            else writer.WriteString("path", entry.LocalId);
            if (recent)
            {
                writer.WriteNumber("at", entry.At);
                writer.WriteNumber("count", entry.Count);
            }
            else
            {
                writer.WriteBoolean("on", entry.On);
                writer.WriteNumber("at", entry.At);
            }
            writer.WriteEndObject();
        }
        writer.WriteEndArray();
    }

    static void WriteHistory(Utf8JsonWriter writer, List<HistoryRow> rows, bool includeLocal)
    {
        writer.WriteStartArray("history");
        foreach (var row in rows.OrderByDescending(r => r.At).ThenBy(r => r.Id, StringComparer.Ordinal))
        {
            if (row.Key.Length == 0 && (!includeLocal || row.LocalId.Length == 0)) continue;
            writer.WriteStartObject();
            writer.WriteString("id", row.Id);
            if (row.Key.Length > 0) writer.WriteString("key", row.Key);
            else writer.WriteString("path", row.LocalId);
            writer.WriteNumber("at", row.At);
            writer.WriteNumber("listenMs", row.ListenMs);
            writer.WriteEndObject();
        }
        writer.WriteEndArray();
    }

    static void WritePlaylists(Utf8JsonWriter writer, List<Playlist> playlists, bool includeLocal)
    {
        writer.WriteStartArray("playlists");
        foreach (var playlist in playlists.OrderByDescending(p => p.CreatedAt).ThenBy(p => p.SyncId, StringComparer.Ordinal))
        {
            writer.WriteStartObject();
            writer.WriteString("id", playlist.SyncId);
            if (includeLocal) writer.WriteNumber("lid", playlist.Id);
            writer.WriteString("name", playlist.Name);
            writer.WriteNumber("createdAt", playlist.CreatedAt);
            writer.WriteNumber("updatedAt", playlist.UpdatedAt);
            writer.WriteBoolean("deleted", playlist.Deleted);
            writer.WriteStartArray("songs");
            var seen = new HashSet<string>(StringComparer.Ordinal);
            foreach (var song in playlist.Songs)
            {
                if (!seen.Add(song)) continue;
                var local = IsAbsoluteSongId(song);
                if (local && !includeLocal) continue;
                writer.WriteStartObject();
                writer.WriteString(local ? "path" : "key", song);
                if (!local)
                    writer.WriteNumber("addedAt", playlist.AddedAt.TryGetValue(song, out var addedAt) ? addedAt : playlist.UpdatedAt);
                writer.WriteEndObject();
            }
            writer.WriteEndArray();
            writer.WriteEndObject();
        }
        writer.WriteEndArray();
    }

    static void WriteSettings(Utf8JsonWriter writer, Dictionary<string, Setting> settings)
    {
        writer.WriteStartObject("settings");
        foreach (var pair in settings.OrderBy(p => p.Key, StringComparer.Ordinal))
        {
            writer.WriteStartObject(pair.Key);
            writer.WritePropertyName("v");
            pair.Value.Value.WriteTo(writer);
            writer.WriteNumber("at", pair.Value.At);
            writer.WriteEndObject();
        }
        writer.WriteEndObject();
    }

    static void WriteExtra(Utf8JsonWriter writer, JsonObject? extra)
    {
        if (extra == null) return;
        foreach (var pair in extra)
        {
            if (KnownProfileKeys.Contains(pair.Key)) continue;
            writer.WritePropertyName(pair.Key);
            if (pair.Value == null) writer.WriteNullValue();
            else pair.Value.WriteTo(writer);
        }
    }

    // ==================== 路径与 key ====================

    /// <summary>把 Song.Id / 歌曲路径映射成 MusicFile 下的相对 key；不在 MusicFile 内的返回 null。</summary>
    public string? KeyForSongId(string id)
    {
        if (string.IsNullOrEmpty(id)) return null;
        if (!IsAbsoluteSongId(id)) return id;
        if (_root.Length == 0) return null;
        var full = SafeFullPath(id);
        var rootFull = SafeFullPath(_root);
        if (full == null || rootFull == null) return null;
        var prefix = rootFull.TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar)
                     + Path.DirectorySeparatorChar;
        if (full.Length <= prefix.Length || !full.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) return null;
        return full[prefix.Length..].Replace('\\', '/');
    }

    /// <summary>key → 本机绝对路径（仅用于需要 Song.Id 的场合）。</summary>
    public string IdForKey(string key)
    {
        if (_root.Length == 0 || key.Length == 0) return "";
        return SafeFullPath(Path.Combine(_root, key.Replace('/', Path.DirectorySeparatorChar))) ?? "";
    }

    /// <summary>歌单 / 历史里保存的是否是本机绝对路径或 URL（即不在 MusicFile 内的歌曲）。</summary>
    public static bool IsAbsoluteSongId(string value)
    {
        if (string.IsNullOrEmpty(value)) return false;
        if (value.Contains("://", StringComparison.Ordinal)) return true;
        if (Path.IsPathRooted(value)) return true;
        return value.Length >= 3 && char.IsLetter(value[0]) && value[1] == ':' &&
               (value[2] == '\\' || value[2] == '/');
    }
}

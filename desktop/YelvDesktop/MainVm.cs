using System.Collections.ObjectModel;
using System.IO;
using System.Windows;
using System.Windows.Media;
using System.Windows.Threading;
using CommunityToolkit.Mvvm.ComponentModel;
using CommunityToolkit.Mvvm.Input;
using YelvDesktop.Views;

namespace YelvDesktop;

public enum Page { Home, Search, Discover, Library, Settings, Album, Artist, Genre, Folder, Playlist, Smart, Dislike, Profile }

public partial class MainVm : ObservableObject
{
    public Library Lib { get; } = new();
    public StateStore State { get; } = new();
    public AudioPlayer Player { get; } = new();
    public WaveAnalyzer Wave { get; } = new();

    [ObservableProperty] Page page = Page.Home;
    [ObservableProperty] string pageArg = "";
    [ObservableProperty] bool playerOpen;
    [ObservableProperty] bool queueOpen;
    [ObservableProperty] bool infoOpen;
    [ObservableProperty] int libraryTab;
    [ObservableProperty] string searchQuery = "";
    [ObservableProperty] int playerMode;
    [ObservableProperty] bool blurCover;
    [ObservableProperty] int accentIndex;
    [ObservableProperty] double volume = 0.85;
    [ObservableProperty] bool muted;
    [ObservableProperty] string userId = "";
    [ObservableProperty] string syncStatus = "";
    [ObservableProperty] bool syncing;

    public static readonly string[] Accents = { "#1DB954", "#509BF5", "#B49BC8", "#FF6437", "#E91429", "#E1338C" };

    public ObservableCollection<Song> QueueView { get; } = new();
    public List<LyricLine> Lyrics { get; private set; } = new();
    public List<SmartPlaylist> Smart { get; private set; } = new();
    public string? SmartFilter { get; set; }

    public Song? Current => Player.Current;
    public bool IsPlaying => Player.IsPlaying;
    public bool Shuffle => Player.Shuffle;
    public RepeatMode Repeat => Player.Repeat;
    public bool RepeatOn => Player.Repeat != RepeatMode.Off;
    public string RepeatTip => Repeat switch
    {
        RepeatMode.All => "列表循环",
        RepeatMode.One => "单曲循环",
        _ => "顺序播放",
    };
    public double PositionMs => Player.Position.TotalMilliseconds;
    public double DurationMs => Player.Duration.TotalMilliseconds;
    public bool IsFavorite => Current != null && State.IsFavorite(Current.Id);
    public bool IsDisliked => Current != null && State.IsDisliked(Current.Id);

    public List<Song> FavoriteSongs => State.FavoriteSongs(Lib);
    public List<Song> DislikedSongs => State.DislikedSongs(Lib);
    public List<Song> RecentSongs => State.RecentSongs(Lib, 12);
    public List<Playlist> Playlists => State.Playlists;
    public (long Plays, long Songs, long ListenMs) Summary => State.Summary();
    public long SummaryPlays => Summary.Plays;
    public long SummarySongs => Summary.Songs;
    public string SummaryListen => Format.Listen(Summary.ListenMs);
    public string Greeting
    {
        get
        {
            var h = DateTime.Now.Hour;
            return h is >= 5 and <= 10 ? "早上好" : h is >= 11 and <= 13 ? "中午好" : h is >= 14 and <= 17 ? "下午好" : "晚上好";
        }
    }

    readonly DispatcherTimer _uiTimer;

    sealed class Prefs
    {
        public string Root { get; set; } = "";
        public int MinDurationSec { get; set; } = 30;
        public long MinSizeKb { get; set; } = 100;
        public bool BlurCover { get; set; }
        public string UserId { get; set; } = "";
        public int AccentIndex { get; set; }
        public double Volume { get; set; } = 0.85;
    }

    // 与手机共享的设置白名单（docs/sync.md）；root / volume / userId 属于设备或身份，不同步。
    const string SettingAccentIndex = "accentIndex";
    const string SettingBlurCover = "blurCover";
    const string SettingMinDurationSec = "minDurationSec";
    const string SettingMinSizeKb = "minSizeKb";

    readonly Dictionary<string, long> _sharedSettingAt = new(StringComparer.Ordinal);
    bool _skippingDisliked;
    bool _listenSave;
    string _sharedSettingsUser = "";
    bool _savingPrefs;

    static string PrefsPath => System.IO.Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "YelvDesktop", "prefs.json");

    void LoadPrefs()
    {
        try
        {
            if (!System.IO.File.Exists(PrefsPath)) return;
            var p = System.Text.Json.JsonSerializer.Deserialize<Prefs>(System.IO.File.ReadAllText(PrefsPath));
            if (p == null) return;
            if (p.Root.Length > 0 && System.IO.Directory.Exists(p.Root)) Lib.Root = p.Root;
            Lib.MinDurationSec = p.MinDurationSec;
            Lib.MinSizeKb = p.MinSizeKb;
            BlurCover = p.BlurCover;
            UserId = p.UserId;
            AccentIndex = p.AccentIndex;
            Volume = p.Volume;
        }
        catch { }
    }

    void SavePrefs()
    {
        if (_savingPrefs) return;
        _savingPrefs = true;
        try
        {
            // 先应用远端较新的设置字段，再把本机与设备相关的字段写进 prefs.json。
            SyncSharedSettings();
            var p = new Prefs
            {
                Root = Lib.Root,
                MinDurationSec = Lib.MinDurationSec,
                MinSizeKb = Lib.MinSizeKb,
                BlurCover = BlurCover,
                UserId = UserId,
                AccentIndex = AccentIndex,
                Volume = Volume,
            };
            System.IO.File.WriteAllText(PrefsPath, System.Text.Json.JsonSerializer.Serialize(p));
        }
        catch { }
        finally { _savingPrefs = false; }
    }

    /// <summary>
    /// 按 docs/sync.md 合并设置白名单：profile 里某字段的 at 比本机已应用的新，就采用远端的值；
    /// 本机值变了（或 profile 里还没有这个字段）就用当前时间写回 profile。
    /// 启动、保存设置、同步完成后（Refresh）都会走这里。
    /// </summary>
    void SyncSharedSettings()
    {
        var user = State.ActiveUser;
        if (!string.Equals(user, _sharedSettingsUser, StringComparison.Ordinal))
        {
            // 换用户 / 换目录后重新按 at 比较，避免继承上一个用户的已应用时间。
            _sharedSettingsUser = user;
            _sharedSettingAt.Clear();
        }

        SyncLongSetting(SettingAccentIndex,
            () => AccentIndex,
            value => AccentIndex = (int)Math.Clamp(value, 0, Accents.Length - 1));
        SyncBoolSetting(SettingBlurCover,
            () => BlurCover,
            value => BlurCover = value);
        SyncLongSetting(SettingMinDurationSec,
            () => Lib.MinDurationSec,
            value => Lib.MinDurationSec = (int)Math.Clamp(value, 0, int.MaxValue));
        SyncLongSetting(SettingMinSizeKb,
            () => Lib.MinSizeKb,
            value => Lib.MinSizeKb = Math.Max(0, value));
    }

    void SyncLongSetting(string name, Func<long> local, Action<long> applyRemote)
    {
        if (State.TryGetLongSetting(name, out var remote, out var at) && at > SharedSettingAt(name))
        {
            if (remote != local()) ApplySharedValue(() => applyRemote(remote));
            MarkSharedSetting(name, at);
            return;
        }
        if (State.TryGetLongSetting(name, out var stored, out _) && stored == local()) return;
        State.SetLongSetting(name, local());
        MarkSharedSetting(name, SharedNow());
    }

    void SyncBoolSetting(string name, Func<bool> local, Action<bool> applyRemote)
    {
        if (State.TryGetBoolSetting(name, out var remote, out var at) && at > SharedSettingAt(name))
        {
            if (remote != local()) ApplySharedValue(() => applyRemote(remote));
            MarkSharedSetting(name, at);
            return;
        }
        if (State.TryGetBoolSetting(name, out var stored, out _) && stored == local()) return;
        State.SetBoolSetting(name, local());
        MarkSharedSetting(name, SharedNow());
    }

    /// <summary>应用远端值时设置属性会再次触发 SavePrefs，用 _savingPrefs 抑制嵌套保存。</summary>
    void ApplySharedValue(Action apply)
    {
        var previous = _savingPrefs;
        _savingPrefs = true;
        try { apply(); }
        finally { _savingPrefs = previous; }
    }

    long SharedSettingAt(string name) => _sharedSettingAt.TryGetValue(name, out var at) ? at : 0;
    void MarkSharedSetting(string name, long at) => _sharedSettingAt[name] = at;
    static long SharedNow() => DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();

    public MainVm()
    {
        LoadPrefs();
        ApplyAccent();
        Player.Volume = Muted ? 0 : (float)Volume;
        PropertyChanged += (_, e) =>
        {
            if (e.PropertyName is nameof(BlurCover) or nameof(UserId) or nameof(AccentIndex) or nameof(Volume)) SavePrefs();
        };
        Player.TrackChanged += OnTrackChanged;
        Player.StateChanged += () => RaisePlayer();
        Player.PositionChanged += () => OnPropertyChanged(nameof(PositionMs));
        Player.ListenTick += (id, ms) =>
        {
            _listenSave = true;
            try { State.AddListen(id, ms); }
            finally { _listenSave = false; }
        };
        State.Changed += () =>
        {
            OnPropertyChanged(nameof(FavoriteSongs));
            OnPropertyChanged(nameof(DislikedSongs));
            OnPropertyChanged(nameof(RecentSongs));
            OnPropertyChanged(nameof(Playlists));
            OnPropertyChanged(nameof(Summary));
            OnPropertyChanged(nameof(SummaryPlays));
            OnPropertyChanged(nameof(SummarySongs));
            OnPropertyChanged(nameof(SummaryListen));
            OnPropertyChanged(nameof(IsFavorite));
            OnPropertyChanged(nameof(IsDisliked));
            RebuildSmart();
            if (!_listenSave) RebuildSmart();
            RefreshQueue();
            SkipDisliked();
        };
        _uiTimer = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) };
        _uiTimer.Tick += (_, _) => { OnPropertyChanged(nameof(Summary)); OnPropertyChanged(nameof(SummaryPlays)); OnPropertyChanged(nameof(SummarySongs)); OnPropertyChanged(nameof(SummaryListen)); };
        _uiTimer.Start();
        Refresh();
        Wave.Start();
    }

    public void Refresh()
    {
        // 同步脚本 / 手机可能改过 profile.json：重新读取并按 docs/sync.md 合并，再应用远端设置。
        State.Attach(Lib.Root, UserId);
        SavePrefs();
        Lib.Refresh();
        ArtCache.Clear();
        Palette.Clear();
        RebuildSmart();
        OnPropertyChanged(string.Empty);
    }

    public Color AccentColor
    {
        get
        {
            try { return (Color)ColorConverter.ConvertFromString(Accents[Math.Clamp(AccentIndex, 0, Accents.Length - 1)])!; }
            catch { return Palette.Accent; }
        }
    }

    public Color AccentHoverColor => Palette.Blend(AccentColor, Colors.White, 0.25);

    public void ApplyAccent()
    {
        var accent = AccentColor;
        var hover = AccentHoverColor;
        var resources = Application.Current.Resources;
        resources["AccentColor"] = accent;
        resources["AccentHoverColor"] = hover;
        var accentBrush = new SolidColorBrush(accent);
        accentBrush.Freeze();
        var hoverBrush = new SolidColorBrush(hover);
        hoverBrush.Freeze();
        resources["AccentBrush"] = accentBrush;
        resources["AccentHoverBrush"] = hoverBrush;
        OnPropertyChanged(nameof(AccentColor));
        OnPropertyChanged(nameof(AccentHoverColor));
    }

    partial void OnAccentIndexChanged(int value) => ApplyAccent();

    /// <summary>用户 ID 变化：切到 MusicFile/user/&lt;新用户&gt;/profile.json；旧用户数据在每次写操作时已落盘。</summary>
    partial void OnUserIdChanged(string value) => State.SetUser(value);

    partial void OnVolumeChanged(double value)
    {
        Player.Volume = Muted ? 0 : (float)Math.Clamp(value, 0, 1);
    }

    partial void OnMutedChanged(bool value)
    {
        Player.Volume = value ? 0 : (float)Math.Clamp(Volume, 0, 1);
        OnPropertyChanged(nameof(VolumeGlyphMuted));
    }

    public bool VolumeGlyphMuted => Muted || Volume <= 0.001;

    [RelayCommand]
    void SetAccent(string index)
    {
        if (int.TryParse(index, out var i)) AccentIndex = i;
    }

    [RelayCommand]
    void ToggleMute() => Muted = !Muted;

    void RebuildSmart()
    {
        Smart = SmartPlaylists.Build(Lib.Songs, State.DislikedIds);
        OnPropertyChanged(nameof(Smart));
        // Warm the cover cache off the UI thread so card collages paint instantly.
        var warm = Smart;
        System.Threading.Tasks.Task.Run(() =>
        {
            foreach (var pl in warm)
            {
                if (pl.Kind == SmartKind.Artist) ArtCache.Artist(pl.Title, pl.Songs.Select(s => s.Path));
                foreach (var s in pl.Songs.Take(4)) ArtCache.For(s, "", 168);
            }
        });
    }

    public List<SmartPlaylist> SmartShown =>
        SmartFilter == null ? Smart : Smart.Where(s => s.Kind.ToString() == SmartFilter).ToList();

    public void SetSmartFilter(string? kind)
    {
        SmartFilter = kind;
        OnPropertyChanged(nameof(SmartShown));
    }

    void OnTrackChanged()
    {
        Lyrics = Current == null ? new() : Lrc.Load(Current, Lib.SidecarDir);
        OnPropertyChanged(nameof(Lyrics));
        OnPropertyChanged(nameof(Current));
        if (Current != null && !State.IsDisliked(Current.Id)) State.RecordPlay(Current.Id);
        RefreshQueue();
        RaisePlayer();
    }

    void RefreshQueue()
    {
        if (QueueView.Count == Player.Queue.Count)
        {
            var same = true;
            for (var i = 0; i < QueueView.Count; i++)
                if (QueueView[i].Id != Player.Queue[i].Id) { same = false; break; }
            if (same) return;
        }
        QueueView.Clear();
        foreach (var s in Player.Queue) QueueView.Add(s);
    }

    void SkipDisliked()
    {
        if (_skippingDisliked || Current == null || !State.IsDisliked(Current.Id) || !Player.IsPlaying) return;
        _skippingDisliked = true;
        try
        {
            var spins = 0;
            while (Current != null && State.IsDisliked(Current.Id) && Player.IsPlaying && spins++ < Player.Queue.Count)
            {
                var before = Player.Index;
                Player.Next(auto: true);
                if (!Player.IsPlaying || Player.Index == before) break;
            }
        }
        finally { _skippingDisliked = false; }
    }

    void RaisePlayer()
    {
        OnPropertyChanged(nameof(Current));
        OnPropertyChanged(nameof(IsPlaying));
        OnPropertyChanged(nameof(Shuffle));
        OnPropertyChanged(nameof(Repeat));
        OnPropertyChanged(nameof(RepeatOn));
        OnPropertyChanged(nameof(RepeatTip));
        OnPropertyChanged(nameof(DurationMs));
        OnPropertyChanged(nameof(IsFavorite));
        OnPropertyChanged(nameof(IsDisliked));
    }

    public void PlaySongs(List<Song> songs, int index = 0, bool includeDisliked = false, bool sequential = false) =>
        Player.SetQueue(songs, index, includeDisliked ? null : State.DislikedIds, sequential ? false : null);

    public void PlayShuffled(List<Song> songs) => Player.PlayShuffled(songs, State.DislikedIds);

    [RelayCommand] void TogglePlayPause() => Player.TogglePlayPause();
    [RelayCommand] void Next() => Player.Next();
    [RelayCommand] void Previous() => Player.Previous();
    [RelayCommand] void ToggleShuffle() => Player.ToggleShuffle();
    [RelayCommand] void CycleRepeat() => Player.CycleRepeat();
    [RelayCommand] void OpenPlayer() { PlayerOpen = true; }
    [RelayCommand] void ClosePlayer() { PlayerOpen = false; InfoOpen = false; }

    [RelayCommand]
    void ToggleQueue()
    {
        QueueOpen = !QueueOpen;
        if (QueueOpen) InfoOpen = false;
    }

    [RelayCommand]
    void ToggleInfoPanel()
    {
        InfoOpen = !InfoOpen;
        if (InfoOpen) QueueOpen = false;
        if (InfoOpen) PlayerOpen = true;
    }

    [RelayCommand]
    void ToggleFavorite(Song? s)
    {
        if (s == null) return;
        State.ToggleFavorite(s.Id);
    }

    [RelayCommand]
    void ToggleDislike(Song? s)
    {
        if (s == null) return;
        State.ToggleDislike(s.Id);
    }

    [RelayCommand]
    void PlaySong(Song? s)
    {
        if (s == null) return;
        var list = CurrentListFor(s);
        PlaySongs(list, Math.Max(0, list.FindIndex(x => x.Id == s.Id)), includeDisliked: Page == Page.Dislike);
    }

    List<Song> CurrentListFor(Song s)
    {
        return Page switch
        {
            Page.Album => Lib.SongsOfAlbum(PageArg),
            Page.Artist => Lib.SongsOfArtist(PageArg),
            Page.Genre => Lib.SongsOfGenre(PageArg),
            Page.Folder => Lib.SongsInFolder(PageArg),
            Page.Dislike => DislikedSongs,
            Page.Search => SearchHits(),
            Page.Home when RecentSongs.Any(x => x.Id == s.Id) => RecentSongs,
            Page.Playlist when PageArg == "fav" => FavoriteSongs,
            Page.Playlist => State.Resolve(State.Playlists.FirstOrDefault(p => p.Id.ToString() == PageArg)?.Songs ?? new(), Lib),
            Page.Smart => Smart.FirstOrDefault(x => x.Key == PageArg)?.Songs ?? Lib.Songs,
            _ => Lib.Songs,
        };
    }

    List<Song> SearchHits() => string.IsNullOrWhiteSpace(SearchQuery)
        ? new()
        : Lib.Songs.Where(s => s.Title.Contains(SearchQuery, StringComparison.OrdinalIgnoreCase)
                            || s.Artist.Contains(SearchQuery, StringComparison.OrdinalIgnoreCase)
                            || s.Album.Contains(SearchQuery, StringComparison.OrdinalIgnoreCase)).ToList();

    [RelayCommand]
    void Navigate(string target)
    {
        var parts = target.Split('|');
        PageArg = parts.Length > 1 ? parts[1] : "";
        Page = Enum.Parse<Page>(parts[0]);
        PlayerOpen = false;
        OnPropertyChanged(string.Empty);
    }

    [RelayCommand]
    void SetMode(string m) => PlayerMode = int.Parse(m);

    [RelayCommand]
    void Seek(double ms) => Player.Seek(TimeSpan.FromMilliseconds(ms));

    [RelayCommand]
    void ToggleBlur()
    {
        BlurCover = !BlurCover;
        OnPropertyChanged(nameof(BlurCover));
    }

    [RelayCommand]
    void CreatePlaylist(string name)
    {
        if (string.IsNullOrWhiteSpace(name)) return;
        State.CreatePlaylist(name.Trim());
    }

    [RelayCommand]
    void AddToPlaylist(string arg)
    {
        var parts = arg.Split('|');
        if (parts.Length < 2) return;
        if (long.TryParse(parts[0], out var id)) State.AddToPlaylist(id, new[] { parts[1] });
    }

    [RelayCommand]
    void DeleteDisliked()
    {
        var songs = DislikedSongs.ToList();
        if (songs.Count == 0) return;
        var owner = Application.Current?.MainWindow;
        if (!Dialogs.Confirm(owner, "删除全部",
                $"将不喜欢列表里的 {songs.Count} 首从电脑彻底删除，歌词和封面一并移除。下次同步时，手机会删掉同一份文件。此操作不可恢复。",
                "删除全部", danger: true)) return;
        Player.DropIds(songs.Select(s => s.Id).ToHashSet(StringComparer.OrdinalIgnoreCase));
        var failed = new List<string>();
        var rels = new List<string>();
        var purged = new List<string>();
        foreach (var song in songs)
        {
            var songRels = new List<string>();
            string? error = null;
            foreach (var path in Sidecar.OwnedFiles(song.Path))
            {
                try
                {
                    File.Delete(path);
                    var rel = RelativeLibraryPath(path);
                    if (rel != null) songRels.Add(rel);
                }
                catch (Exception e) { error = e.Message; }
            }
            if (error == null)
            {
                rels.AddRange(songRels);
                purged.Add(song.Id);
            }
            else failed.Add(song.Title + "：" + error);
        }
        RememberRemoved(rels);
        State.PurgeMany(purged);
        Refresh();
        if (failed.Count > 0)
            Dialogs.Info(owner, "有文件没删掉", string.Join("\n", failed.Take(8)));
    }

    string? RelativeLibraryPath(string full)
    {
        var root = Path.GetFullPath(Lib.Root).TrimEnd(Path.DirectorySeparatorChar, Path.AltDirectorySeparatorChar);
        var path = Path.GetFullPath(full);
        var prefix = root + Path.DirectorySeparatorChar;
        if (!path.StartsWith(prefix, StringComparison.OrdinalIgnoreCase)) return null;
        var rel = path[prefix.Length..].Replace('\\', '/');
        if (rel.Length == 0 || rel.Split('/').Any(p => p is "" or "." or "..")) return null;
        return rel;
    }

    void RememberRemoved(IEnumerable<string> rels)
    {
        var incoming = rels.Where(r => !string.IsNullOrWhiteSpace(r)).Distinct(StringComparer.OrdinalIgnoreCase).ToList();
        if (incoming.Count == 0) return;
        var file = Path.Combine(Lib.Root, ".yelv-sync", "removed.txt");
        Directory.CreateDirectory(Path.GetDirectoryName(file)!);
        var existing = File.Exists(file) ? File.ReadAllLines(file) : Array.Empty<string>();
        var merged = existing.Select(l => l.Trim()).Where(l => l.Length > 0 && !l.StartsWith('#'))
            .Concat(incoming)
            .Distinct(StringComparer.OrdinalIgnoreCase);
        File.WriteAllLines(file, merged);
    }

    [RelayCommand]
    void DeleteSong(Song? s)
    {
        if (s == null) return;
        var owner = Application.Current?.MainWindow;
        if (!Dialogs.Confirm(owner, "删除歌曲", $"将「{s.Title}」从设备删除？文件会被移除，不可恢复。", "删除", danger: true)) return;
        try
        {
            File.Delete(s.Path);
            State.Purge(s.Id);
            Refresh();
        }
        catch (Exception e)
        {
            Dialogs.Info(owner, "删除失败", e.Message);
        }
    }

    public List<Song> SearchSongs => SearchHits();

    public List<Album> SearchAlbums => string.IsNullOrWhiteSpace(SearchQuery)
        ? new()
        : Lib.Albums.Where(a => a.Title.Contains(SearchQuery, StringComparison.OrdinalIgnoreCase)
                             || a.Artist.Contains(SearchQuery, StringComparison.OrdinalIgnoreCase)).Take(20).ToList();

    public List<Artist> SearchArtists => string.IsNullOrWhiteSpace(SearchQuery)
        ? new()
        : Lib.Artists.Where(a => a.Name.Contains(SearchQuery, StringComparison.OrdinalIgnoreCase)).Take(20).ToList();

    [RelayCommand]
    void DoSearch()
    {
        OnPropertyChanged(nameof(SearchSongs));
        OnPropertyChanged(nameof(SearchAlbums));
        OnPropertyChanged(nameof(SearchArtists));
    }

    public string SyncLog
    {
        get { lock (_syncLog) return _syncLog.ToString(); }
    }
    readonly System.Text.StringBuilder _syncLog = new();
    [ObservableProperty] string deviceStatus = "尚未检测手机";
    System.Diagnostics.Process? _syncProc;
    CancellationTokenSource? _syncCts;

    void Log(string line)
    {
        lock (_syncLog)
        {
            _syncLog.AppendLine(line);
            if (_syncLog.Length > 60000) _syncLog.Remove(0, _syncLog.Length - 40000);
        }
        OnPropertyChanged(nameof(SyncLog));
    }

    /// <summary>adb 可能不在 PATH 里：按 SDK 常见位置与 local.properties 找。</summary>
    public static string? FindAdb()
    {
        var candidates = new List<string>();
        foreach (var env in new[] { "ANDROID_HOME", "ANDROID_SDK_ROOT" })
        {
            var v = Environment.GetEnvironmentVariable(env);
            if (!string.IsNullOrWhiteSpace(v)) candidates.Add(Path.Combine(v, "platform-tools", "adb.exe"));
        }
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir != null)
        {
            var lp = Path.Combine(dir.FullName, "local.properties");
            if (File.Exists(lp))
            {
                foreach (var line in File.ReadAllLines(lp))
                {
                    if (!line.StartsWith("sdk.dir=")) continue;
                    var sdk = line["sdk.dir=".Length..].Replace("\\:", ":").Replace("\\\\", "\\");
                    candidates.Add(Path.Combine(sdk, "platform-tools", "adb.exe"));
                }
            }
            candidates.Add(Path.Combine(dir.FullName, "platform-tools", "adb.exe"));
            dir = dir.Parent;
        }
        candidates.Add(Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Android", "Sdk", "platform-tools", "adb.exe"));
        candidates.Add(@"D:\Android\platform-tools\adb.exe");
        foreach (var c in candidates) if (File.Exists(c)) return c;
        return null;
    }

    public static string? RepoRoot()
    {
        var dir = new DirectoryInfo(AppContext.BaseDirectory);
        while (dir != null)
        {
            if (File.Exists(Path.Combine(dir.FullName, "scripts", "sync-music.ps1"))) return dir.FullName;
            dir = dir.Parent;
        }
        // Installed away from the repo: the shared library's parent is the repo root.
        try
        {
            var prefs = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "YelvDesktop", "prefs.json");
            if (File.Exists(prefs))
            {
                using var doc = System.Text.Json.JsonDocument.Parse(File.ReadAllText(prefs));
                if (doc.RootElement.TryGetProperty("Root", out var root))
                {
                    var parent = Directory.GetParent(root.GetString() ?? "");
                    if (parent != null && File.Exists(Path.Combine(parent.FullName, "scripts", "sync-music.ps1")))
                        return parent.FullName;
                }
            }
        }
        catch { }
        return null;
    }

    [RelayCommand]
    async Task DetectDevice()
    {
        var adb = FindAdb();
        if (adb == null) { DeviceStatus = "找不到 adb，请安装 Android SDK 或把 platform-tools 加入 PATH"; return; }
        try
        {
            var psi = new System.Diagnostics.ProcessStartInfo(adb, "devices")
            { RedirectStandardOutput = true, UseShellExecute = false, CreateNoWindow = true };
            using var proc = System.Diagnostics.Process.Start(psi)!;
            var text = await proc.StandardOutput.ReadToEndAsync();
            await proc.WaitForExitAsync();
            var devices = text.Split('\n').Select(l => l.Trim()).Where(l => l.EndsWith("\tdevice")).ToList();
            DeviceStatus = devices.Count == 0
                ? "未检测到手机：连 USB 并开启 USB 调试后点「重新检测」"
                : "已连接 " + devices.Count + " 台：" + string.Join("、", devices.Select(d => d.Split('	')[0]));
        }
        catch (Exception e) { DeviceStatus = "检测失败：" + e.Message; }
    }

    [RelayCommand]
    void CancelSync()
    {
        _syncCts?.Cancel();
        try { _syncProc?.Kill(true); } catch { }
    }

    [RelayCommand]
    async Task Sync()
    {
        if (Syncing) return;
        var root = RepoRoot();
        if (root == null) { SyncStatus = "找不到 scripts/sync-music.ps1"; return; }
        var adb = FindAdb();
        if (adb == null) { SyncStatus = "同步失败：找不到 adb.exe"; return; }
        Syncing = true;
        SyncStatus = "正在同步…";
        _syncLog.Clear();
        OnPropertyChanged(nameof(SyncLog));
        _syncCts = new CancellationTokenSource();
        var stderr = new System.Collections.Concurrent.ConcurrentQueue<string>();
        try
        {
            var psi = new System.Diagnostics.ProcessStartInfo("powershell",
                $"-NoProfile -ExecutionPolicy Bypass -File \"{Path.Combine(root, "scripts", "sync-music.ps1")}\"")
            {
                WorkingDirectory = root,
                RedirectStandardOutput = true,
                RedirectStandardError = true,
                StandardOutputEncoding = System.Text.Encoding.UTF8,
                StandardErrorEncoding = System.Text.Encoding.UTF8,
                UseShellExecute = false,
                CreateNoWindow = true,
            };
            var path = Environment.GetEnvironmentVariable("PATH") ?? "";
            psi.Environment["PATH"] = Path.GetDirectoryName(adb) + Path.PathSeparator + path;
            _syncProc = System.Diagnostics.Process.Start(psi)!;
            var outTask = ReadLines(_syncProc.StandardOutput, Log);
            var errTask = ReadLines(_syncProc.StandardError, l => { stderr.Enqueue(l); Log(l); });
            await Task.WhenAll(outTask, errTask);
            await _syncProc.WaitForExitAsync();
            var code = _syncProc.ExitCode;
            if (_syncCts.IsCancellationRequested) SyncStatus = "已取消同步";
            else if (code == 0)
            {
                SyncStatus = "同步完成";
                Refresh();
                _ = DetectDevice();
            }
            else
            {
                var reason = stderr.FirstOrDefault(l => l.Trim().Length > 0 && !IsTransferNoise(l)) ?? "脚本退出码 " + code;
                SyncStatus = "同步失败：" + reason.Trim();
            }
        }
        catch (Exception e)
        {
            SyncStatus = "同步失败：" + e.Message;
        }
        finally
        {
            _syncProc = null;
            _syncCts = null;
            Syncing = false;
        }
    }

    // adb 把传输进度写在 stderr，那不是错误。
    static bool IsTransferNoise(string l) =>
        l.Contains("file pushed") || l.Contains("file pulled") || l.Contains("bytes in") || l.Contains("skipped.");

    static async Task ReadLines(System.IO.StreamReader reader, Action<string> onLine)
    {
        while (await reader.ReadLineAsync() is { } line) onLine(line);
    }
}

using System.Collections.Generic;
using System.ComponentModel;
using System.IO;
using System.Net.Http;
using System.Text.Json;
using System.Text.RegularExpressions;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace YelvDesktop.Views;

/// <summary>
/// 发现页：SomaFM 在线电台列表。频道数据、台标都来自 somafm.com，
/// 网络不可用时展示空状态而不是空白页。
/// </summary>
public partial class DiscoverView : UserControl
{
    public sealed class Channel : INotifyPropertyChanged
    {
        public string Id { get; init; } = "";
        public string Title { get; init; } = "";
        public string Description { get; init; } = "";
        public string Dj { get; init; } = "";
        public string Genre { get; init; } = "";
        public int Listeners { get; init; }
        public string ImageUrl { get; init; } = "";
        public string LargeImageUrl { get; init; } = "";
        public string PlaylistUrl { get; init; } = "";

        /// <summary>解析后的直链（.pls 会在第一次播放时展开）。</summary>
        public string StreamUrl { get; set; } = "";

        public string Initial =>
            Title.Length == 0 ? "电" : Title[..1].ToUpperInvariant();

        public string GenreLabel
        {
            get
            {
                var parts = Genre.Split(new[] { '|', '/', ',' }, StringSplitOptions.RemoveEmptyEntries);
                if (parts.Length == 0) return "精选频道";
                var names = parts
                    .Select(p => GenreNames.TryGetValue(p.Trim(), out var n) ? n : p.Trim())
                    .Where(n => n.Length > 0)
                    .Take(2)
                    .ToList();
                return names.Count == 0 ? "精选频道" : string.Join(" · ", names);
            }
        }

        public string ListenersText => Listeners > 0 ? $"{Listeners:N0} 人在听" : "正在直播";

        public string Subtitle => GenreLabel + " · " + ListenersText;

        ImageSource? _image;
        public ImageSource? Image
        {
            get => _image;
            set
            {
                if (ReferenceEquals(_image, value)) return;
                _image = value;
                PropertyChanged?.Invoke(this, new PropertyChangedEventArgs(nameof(Image)));
            }
        }

        public event PropertyChangedEventHandler? PropertyChanged;
    }

    static readonly Dictionary<string, string> GenreNames = new(StringComparer.OrdinalIgnoreCase)
    {
        ["ambient"] = "氛围",
        ["electronic"] = "电子",
        ["downtempo"] = "缓拍",
        ["jazz"] = "爵士",
        ["lounge"] = "沙发",
        ["world"] = "世界音乐",
        ["folk"] = "民谣",
        ["metal"] = "金属",
        ["alternative"] = "另类",
        ["hiphop"] = "嘻哈",
        ["oldies"] = "老歌",
        ["holiday"] = "节日",
        ["specials"] = "专题",
        ["live"] = "现场",
        ["news"] = "新闻",
        ["spoken"] = "人声",
        ["eclectic"] = "杂食",
        ["tiki"] = "提基",
        ["celtic"] = "凯尔特",
        ["industrial"] = "工业",
        ["bossanova"] = "波萨诺瓦",
        ["americana"] = "美式",
        ["rock"] = "摇滚",
        ["chill"] = "放松",
        ["pop"] = "流行",
        ["blues"] = "蓝调",
        ["funk"] = "放克",
        ["soul"] = "灵魂",
        ["country"] = "乡村",
        ["punk"] = "朋克",
        ["reggae"] = "雷鬼",
        ["soundtrack"] = "原声",
        ["classical"] = "古典",
        ["dubstep"] = "回响",
    };

    const string ChannelsUrl = "https://somafm.com/channels.json";

    static readonly HttpClient Http = CreateHttp();
    static readonly Regex PlsFile = new(@"^\s*File1\s*=\s*(\S+)\s*$",
        RegexOptions.IgnoreCase | RegexOptions.Multiline | RegexOptions.Compiled);

    bool _loading;
    bool _loaded;
    int _generation;
    Channel? _featured;

    public DiscoverView()
    {
        InitializeComponent();
        Skeleton.ItemsSource = new[] { 1, 2, 3, 4, 5, 6, 7, 8 };
        Loaded += async (_, _) => await Load();
    }

    MainVm? Vm => DataContext as MainVm;

    static HttpClient CreateHttp()
    {
        var http = new HttpClient { Timeout = TimeSpan.FromSeconds(18) };
        try { http.DefaultRequestHeaders.Add("User-Agent", "YelvDesktop/1.0 (WPF)"); } catch { }
        return http;
    }

    // ==================== 数据加载 ====================

    async Task Load()
    {
        if (_loading || _loaded) return;
        _loading = true;
        var gen = ++_generation;
        ShowLoading();
        try
        {
            var json = await Http.GetStringAsync(ChannelsUrl);
            var list = ParseChannels(json);
            if (list.Count == 0) throw new InvalidOperationException("频道列表为空");
            if (gen != _generation) return;
            Channels.ItemsSource = list;
            _loaded = true;
            ShowList(list);
            SetupHero(list);
            _ = LoadArtworkAsync(list, gen);
        }
        catch (Exception e)
        {
            if (gen == _generation) ShowEmpty(e);
        }
        finally
        {
            if (gen == _generation) _loading = false;
        }
    }

    static List<Channel> ParseChannels(string json)
    {
        var result = new List<Channel>();
        using var doc = JsonDocument.Parse(json);
        if (!doc.RootElement.TryGetProperty("channels", out var channels) ||
            channels.ValueKind != JsonValueKind.Array)
            return result;

        foreach (var ch in channels.EnumerateArray())
        {
            if (ch.ValueKind != JsonValueKind.Object) continue;
            var title = Str(ch, "title");
            var playlist = PickPlaylist(ch);
            if (title.Length == 0 || playlist.Length == 0) continue;

            int.TryParse(Str(ch, "listeners"), out var listeners);
            result.Add(new Channel
            {
                Id = Str(ch, "id"),
                Title = title,
                Description = Str(ch, "description"),
                Dj = Str(ch, "dj"),
                Genre = Str(ch, "genre"),
                Listeners = listeners,
                ImageUrl = Str(ch, "image"),
                LargeImageUrl = Str(ch, "largeimage"),
                PlaylistUrl = playlist,
            });
        }

        // 收听人数高的排在前面，和手机端「热门电台」的观感一致
        return result.OrderByDescending(c => c.Listeners).ThenBy(c => c.Title, StringComparer.CurrentCultureIgnoreCase).ToList();
    }

    static string Str(JsonElement obj, string name) =>
        obj.TryGetProperty(name, out var value) && value.ValueKind == JsonValueKind.String
            ? value.GetString() ?? ""
            : "";

    /// <summary>SomaFM 的 playlists 现在给的是 .pls 播放列表，优先选 mp3 最高质量。</summary>
    static string PickPlaylist(JsonElement channel)
    {
        if (!channel.TryGetProperty("playlists", out var playlists) ||
            playlists.ValueKind != JsonValueKind.Array)
            return "";

        string best = "";
        var bestScore = -1;
        foreach (var p in playlists.EnumerateArray())
        {
            if (p.ValueKind != JsonValueKind.Object) continue;
            var url = Str(p, "url");
            if (url.Length == 0) continue;
            var format = Str(p, "format").ToLowerInvariant();
            var quality = Str(p, "quality").ToLowerInvariant();
            var score = format switch { "mp3" => 200, "aac" => 100, _ => 0 };
            score += quality switch { "highest" => 20, "high" => 10, _ => 0 };
            if (score > bestScore) { best = url; bestScore = score; }
        }
        return best;
    }

    // ==================== 页面状态 ====================

    void ShowLoading()
    {
        Loading.Visibility = Visibility.Visible;
        Channels.Visibility = Visibility.Collapsed;
        Empty.Visibility = Visibility.Collapsed;
        HeroCard.Visibility = Visibility.Collapsed;
        RefreshBtn.IsEnabled = false;
        ListMeta.Text = "正在加载";
    }

    void ShowList(List<Channel> list)
    {
        Loading.Visibility = Visibility.Collapsed;
        Channels.Visibility = Visibility.Visible;
        Empty.Visibility = Visibility.Collapsed;
        RefreshBtn.IsEnabled = true;
        ListMeta.Text = $"{list.Count} 个频道 · 按实时收听人数排序";
    }

    void ShowEmpty(Exception error)
    {
        Loading.Visibility = Visibility.Collapsed;
        Channels.Visibility = Visibility.Collapsed;
        HeroCard.Visibility = Visibility.Collapsed;
        Empty.Visibility = Visibility.Visible;
        RefreshBtn.IsEnabled = true;
        ListMeta.Text = "";
        _loaded = false;
        EmptyHint.Text = error is HttpRequestException or TaskCanceledException
            ? "频道列表来自 somafm.com，当前网络不可用。检查连接后点下面的按钮重试。"
            : "加载频道时出了点问题，可以稍后重试。";
        // 具体异常只放在 ToolTip 里，界面上保持体面的空状态
        Empty.ToolTip = error.Message;
    }

    void SetupHero(List<Channel> list)
    {
        _featured = list.FirstOrDefault(c => c.Id == "groovesalad") ?? list[0];
        HeroStation.Text = _featured.Title;
        HeroDesc.Text = _featured.Description.Length > 0
            ? _featured.Description
            : "来自旧金山的独立网络电台，全天候不间断地播放音乐。";
        HeroMeta.Text = _featured.Subtitle;
        HeroInitial.Text = _featured.Initial;
        HeroCard.Visibility = Visibility.Visible;
    }

    // ==================== 台标 ====================

    async Task LoadArtworkAsync(List<Channel> list, int gen)
    {
        using var gate = new SemaphoreSlim(5);
        var tasks = new List<Task>(list.Count);
        foreach (var channel in list)
        {
            if (channel.ImageUrl.Length == 0) continue;
            tasks.Add(LoadImageAsync(channel.ImageUrl, 120, bmp =>
            {
                if (gen != _generation) return;
                channel.Image = bmp;
                if (ReferenceEquals(channel, _featured) && HeroArt.Source == null)
                    HeroArt.Source = bmp;
            }, gate));
        }

        var featured = _featured;
        if (featured != null && featured.LargeImageUrl.Length > 0)
        {
            tasks.Add(LoadImageAsync(featured.LargeImageUrl, 232, bmp =>
            {
                if (gen != _generation) return;
                HeroArt.Source = bmp;
            }, gate));
        }

        await Task.WhenAll(tasks);
        if (gen == _generation && HeroArt.Source == null && featured?.Image != null)
            HeroArt.Source = featured.Image;
    }

    async Task LoadImageAsync(string url, int decodeWidth, Action<BitmapImage> apply, SemaphoreSlim gate)
    {
        await gate.WaitAsync().ConfigureAwait(false);
        try
        {
            var bytes = await Http.GetByteArrayAsync(url).ConfigureAwait(false);
            if (bytes.Length == 0) return;
            var bitmap = CreateBitmap(bytes, decodeWidth);
            await Dispatcher.InvokeAsync(() => apply(bitmap));
        }
        catch
        {
            // 台标失败就保留 CoverImage 的渐变占位
        }
        finally
        {
            gate.Release();
        }
    }

    static BitmapImage CreateBitmap(byte[] bytes, int decodeWidth)
    {
        var bitmap = new BitmapImage();
        bitmap.BeginInit();
        bitmap.CacheOption = BitmapCacheOption.OnLoad;
        bitmap.CreateOptions = BitmapCreateOptions.IgnoreColorProfile;
        bitmap.DecodePixelWidth = decodeWidth;
        bitmap.StreamSource = new MemoryStream(bytes);
        bitmap.EndInit();
        bitmap.Freeze();
        return bitmap;
    }

    // ==================== 交互 ====================

    async void OnPlay(object sender, RoutedEventArgs e)
    {
        if (sender is Button { Tag: Channel channel }) await PlayAsync(channel);
    }

    async void OnLucky(object sender, RoutedEventArgs e)
    {
        var list = Channels.ItemsSource as List<Channel>;
        if (list == null || list.Count == 0) return;
        await PlayAsync(list[Random.Shared.Next(list.Count)]);
    }

    async Task PlayAsync(Channel channel)
    {
        var vm = Vm;
        if (vm == null) return;
        try
        {
            var url = await ResolveStreamAsync(channel);
            var song = new Song
            {
                Id = "radio:" + (channel.Id.Length > 0 ? channel.Id : channel.Title),
                Path = url,
                Title = channel.Title,
                Artist = channel.Dj.Length > 0 ? channel.Dj : "SomaFM",
                Album = "网络电台",
            };
            vm.Player.SetQueue(new List<Song> { song }, 0);
            vm.PlayerOpen = true;
        }
        catch (Exception e)
        {
            Dialogs.Info(Window.GetWindow(this), "无法播放这个电台",
                $"「{channel.Title}」暂时无法播放。\n请检查网络连接，或稍后再试。\n\n{e.Message}");
        }
    }

    /// <summary>把 Somafm 的 .pls 播放列表展开成媒体直链，并记住结果。</summary>
    async Task<string> ResolveStreamAsync(Channel channel)
    {
        if (channel.StreamUrl.Length > 0) return channel.StreamUrl;
        var url = channel.PlaylistUrl;
        if (url.EndsWith(".pls", StringComparison.OrdinalIgnoreCase))
        {
            var text = await Http.GetStringAsync(url);
            var match = PlsFile.Match(text);
            if (!match.Success) throw new InvalidOperationException("播放列表返回的内容无法解析。");
            url = match.Groups[1].Value.Trim();
        }
        if (url.Length == 0) throw new InvalidOperationException("没有找到可用的流地址。");
        channel.StreamUrl = url;
        return url;
    }

    void OnReload(object sender, RoutedEventArgs e)
    {
        if (_loading) return;
        _loaded = false;
        _generation++;
        Channels.ItemsSource = null;
        _ = Load();
    }

    void OnSourceSoma(object sender, RoutedEventArgs e)
    {
        // SomaFM 是当前唯一接通的来源，保持选中状态即可
        if (sender is System.Windows.Controls.Primitives.ToggleButton chip) chip.IsChecked = true;
    }

    void OnSourceSoon(object sender, RoutedEventArgs e)
    {
        if (sender is System.Windows.Controls.Primitives.ToggleButton chip)
        {
            chip.IsChecked = false;
            var name = chip.Tag as string ?? "这个来源";
            Dialogs.Info(Window.GetWindow(this), name + " 尚未移植",
                "手机端的这个来源还没有搬到桌面版，接口和缓存策略都还需要单独适配。\n" +
                "现在可以先用 SomaFM 电台，共 30 多个频道，全天候直播。");
        }
    }
}

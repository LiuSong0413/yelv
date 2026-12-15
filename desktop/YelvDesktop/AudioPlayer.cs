using System.IO;
using System.Windows.Threading;
using NAudio.Wave;
using NAudio.Vorbis;

namespace YelvDesktop;

public enum RepeatMode { Off, All, One }

public sealed class AudioPlayer : IDisposable
{
    public List<Song> Queue { get; private set; } = new();
    public int Index { get; private set; } = -1;
    public bool Shuffle { get; private set; }
    public RepeatMode Repeat { get; private set; } = RepeatMode.Off;
    public bool IsPlaying { get; private set; }
    public Song? Current => Index >= 0 && Index < Queue.Count ? Queue[Index] : null;
    public TimeSpan Position => _stream?.CurrentTime ?? TimeSpan.Zero;
    public TimeSpan Duration => _stream?.TotalTime ?? TimeSpan.Zero;
    public float Volume
    {
        get => _volume;
        set
        {
            _volume = Math.Clamp(value, 0f, 1f);
            // Gain lives in our own pipeline: WasapiOut.Volume writes the SYSTEM master volume.
            if (_gain != null) _gain.Volume = _volume;
        }
    }

    public event Action? TrackChanged;
    public event Action? StateChanged;
    public event Action? PositionChanged;

    WaveStream? _stream;
    IWavePlayer? _out;
    NAudio.Wave.SampleProviders.VolumeSampleProvider? _gain;
    float _volume = 1f;
    readonly DispatcherTimer _timer;
    List<int> _shuffleOrder = new();
    long _listenAccum;
    string? _listenFor;
    DateTime _lastTick = DateTime.UtcNow;
    readonly Dispatcher _ui;
    int _playGen;
    bool _armEnd = true;
    bool _suppressEnd;

    public AudioPlayer()
    {
        _ui = Dispatcher.CurrentDispatcher;
        _timer = new DispatcherTimer(DispatcherPriority.Render) { Interval = TimeSpan.FromMilliseconds(100) };
        _timer.Tick += (_, _) => Tick();
        _timer.Start();
    }

    void Tick()
    {
        var now = DateTime.UtcNow;
        var delta = (long)(now - _lastTick).TotalMilliseconds;
        _lastTick = now;
        if (IsPlaying && Current != null)
        {
            if (_listenFor != null && _listenFor != Current.Id) CommitListen();
            _listenFor = Current.Id;
            _listenAccum += delta;
            if (_listenAccum >= 5000) CommitListen();
        }
        if (IsPlaying && _stream != null && _stream.CurrentTime.TotalSeconds >= 2) _armEnd = true;
        if (_stream != null && IsPlaying && _armEnd && _stream.Position >= _stream.Length)
        {
            _armEnd = false;
            OnEnded();
            return;
        }
        PositionChanged?.Invoke();
    }

    public event Action<string, long>? ListenTick;

    void CommitListen()
    {
        var id = _listenFor;
        var ms = _listenAccum;
        _listenAccum = 0;
        if (ms > 0 && id != null) ListenTick?.Invoke(id, ms);
    }

    void OnEnded()
    {
        if (Repeat == RepeatMode.One) { Seek(TimeSpan.Zero); Play(); return; }
        Next(auto: true);
    }

    /// <param name="shuffle">
    /// true 切到随机播放，false 切到顺序播放。两者互斥；null 表示沿用当前模式（点某一首时）。
    /// </param>
    public void SetQueue(List<Song> songs, int startIndex, ISet<string>? blocked = null, bool? shuffle = null)
    {
        if (songs.Count == 0) return;
        var kept = songs.Where((s, i) => i == startIndex || blocked == null || !blocked.Contains(s.Id)).ToList();
        if (kept.Count == 0) return;
        var startId = songs[Math.Clamp(startIndex, 0, songs.Count - 1)].Id;
        Queue = kept;
        Index = Math.Max(0, kept.FindIndex(s => s.Id == startId));
        if (shuffle.HasValue)
        {
            Shuffle = shuffle.Value;
            if (Shuffle) Repeat = RepeatMode.Off;
        }
        RebuildShuffle();
        LoadCurrent();
        Play();
    }

    public void PlayShuffled(List<Song> songs, ISet<string>? blocked = null)
    {
        if (songs.Count == 0) return;
        SetQueue(songs, new Random().Next(songs.Count), blocked, shuffle: true);
    }

    void RebuildShuffle()
    {
        _shuffleOrder = Enumerable.Range(0, Queue.Count).ToList();
        if (Shuffle)
        {
            var rnd = new Random();
            for (var i = _shuffleOrder.Count - 1; i > 0; i--)
            {
                var j = rnd.Next(i + 1);
                (_shuffleOrder[i], _shuffleOrder[j]) = (_shuffleOrder[j], _shuffleOrder[i]);
            }
            _shuffleOrder.Remove(Index);
            _shuffleOrder.Insert(0, Index);
        }
    }

    void LoadCurrent()
    {
        CommitListen();
        StopStream();
        var song = Current;
        _listenFor = song?.Id;
        if (song == null) return;
        var gen = ++_playGen;
        try
        {
            var ext = Path.GetExtension(song.Path).ToLowerInvariant();
            _stream = ext is ".ogg" or ".oga" ? new VorbisWaveReader(song.Path) : new MediaFoundationReader(song.Path);
            _gain = new NAudio.Wave.SampleProviders.VolumeSampleProvider(_stream.ToSampleProvider()) { Volume = _volume };
            _out = new WasapiOut(NAudio.CoreAudioApi.AudioClientShareMode.Shared, 200);
            _out.Init(_gain.ToWaveProvider());
            _suppressEnd = false;
            _armEnd = true;
            _out.PlaybackStopped += (_, _) => _ui.BeginInvoke(() =>
            {
                // 主动切歌会先停掉输出；只有这一首自己放完才往下走。
                if (gen != _playGen || _suppressEnd || !IsPlaying || !_armEnd) return;
                _armEnd = false;
                OnEnded();
            });
        }
        catch
        {
            _stream = null;
            _out = null;
        }
        TrackChanged?.Invoke();
        StateChanged?.Invoke();
    }

    void StopStream()
    {
        _suppressEnd = true;
        try { _out?.Stop(); } catch { }
        _out?.Dispose();
        _stream?.Dispose();
        _out = null;
        _stream = null;
        _gain = null;
        IsPlaying = false;
    }

    public void Play()
    {
        if (_out == null) return;
        _out.Play();
        IsPlaying = true;
        _lastTick = DateTime.UtcNow;
        StateChanged?.Invoke();
    }

    /// <summary>Jump to a row in the current queue and start it. The same song, already loaded, just resumes.</summary>
    public void PlayAt(int index)
    {
        if (index < 0 || index >= Queue.Count) return;
        if (index == Index && _out != null)
        {
            if (!IsPlaying) Play();
            return;
        }
        Index = index;
        LoadCurrent();
        Play();
    }

    public void Pause()
    {
        _out?.Pause();
        IsPlaying = false;
        StateChanged?.Invoke();
    }

    public void TogglePlayPause()
    {
        if (IsPlaying) Pause();
        else if (_out != null) Play();
        else if (Queue.Count > 0) { LoadCurrent(); Play(); }
    }

    public void Seek(TimeSpan t)
    {
        if (_stream == null) return;
        _stream.CurrentTime = TimeSpan.FromMilliseconds(Math.Clamp(t.TotalMilliseconds, 0, _stream.TotalTime.TotalMilliseconds));
        PositionChanged?.Invoke();
    }

    public void Next(bool auto = false)
    {
        if (Queue.Count == 0) return;
        if (Shuffle)
        {
            var pos = _shuffleOrder.IndexOf(Index);
            var nextPos = pos + 1;
            if (nextPos >= _shuffleOrder.Count)
            {
                if (Repeat == RepeatMode.Off && auto) { Pause(); Seek(TimeSpan.Zero); return; }
                if (Queue.Count <= 1)
                {
                    Index = 0;
                }
                else
                {
                    // 重新洗牌后当前这首在最前，手动下一首从第二首开始，避免又放同一首。
                    RebuildShuffle();
                    Index = _shuffleOrder.Count > 1 ? _shuffleOrder[1] : _shuffleOrder[0];
                    LoadCurrent();
                    Play();
                    return;
                }
            }
            else Index = _shuffleOrder[nextPos];
        }
        else
        {
            var next = Index + 1;
            if (next >= Queue.Count)
            {
                if (Repeat == RepeatMode.Off && auto) { Pause(); Seek(TimeSpan.Zero); return; }
                next = 0;
            }
            Index = next;
        }
        LoadCurrent();
        Play();
    }

    /// 从队列拿掉这些歌。正在放的如果被拿掉，就停在剩下的第一首，不再自动播。
    public void DropIds(ISet<string> ids)
    {
        if (ids.Count == 0 || Queue.Count == 0) return;
        var keep = Queue.Where(s => !ids.Contains(s.Id)).ToList();
        if (keep.Count == Queue.Count) return;
        var currentId = Current?.Id;
        var wasPlayingRemoved = IsPlaying && currentId != null && ids.Contains(currentId);
        CommitListen();
        Queue = keep;
        if (keep.Count == 0)
        {
            Index = -1;
            _listenFor = null;
            StopStream();
            TrackChanged?.Invoke();
            StateChanged?.Invoke();
            return;
        }
        if (currentId != null && keep.Any(s => s.Id == currentId))
        {
            Index = keep.FindIndex(s => s.Id == currentId);
            RebuildShuffle();
            StateChanged?.Invoke();
            return;
        }
        Index = 0;
        LoadCurrent();
        if (wasPlayingRemoved) Pause();
    }

    public void Previous()
    {
        if (Queue.Count == 0) return;
        if (Position.TotalSeconds > 3) { Seek(TimeSpan.Zero); return; }
        if (Shuffle && _shuffleOrder.Count == Queue.Count)
        {
            var pos = _shuffleOrder.IndexOf(Index);
            Index = pos > 0 ? _shuffleOrder[pos - 1] : _shuffleOrder[^1];
        }
        else Index = Index <= 0 ? Queue.Count - 1 : Index - 1;
        LoadCurrent();
        Play();
    }

    public void PlayNext(Song s)
    {
        if (Queue.Count == 0) { SetQueue(new List<Song> { s }, 0); return; }
        var currentId = Index >= 0 && Index < Queue.Count ? Queue[Index].Id : null;
        Queue.RemoveAll(x => x.Id == s.Id);
        if (currentId != null)
        {
            var at = Queue.FindIndex(x => x.Id == currentId);
            if (at >= 0) Index = at;
        }
        Queue.Insert(Math.Min(Index + 1, Queue.Count), s);
        if (currentId != null)
        {
            var at = Queue.FindIndex(x => x.Id == currentId);
            if (at >= 0) Index = at;
        }
        RebuildShuffle();
        var nextAt = Queue.FindIndex(x => x.Id == s.Id);
        if (Shuffle && nextAt > 0)
        {
            _shuffleOrder.Remove(nextAt);
            _shuffleOrder.Insert(1, nextAt);
        }
        StateChanged?.Invoke();
    }

    public void AddToQueue(Song s)
    {
        if (Queue.Count == 0) { SetQueue(new List<Song> { s }, 0); return; }
        if (Queue.Any(x => x.Id == s.Id)) return;
        Queue.Add(s);
        if (_shuffleOrder.Count == Queue.Count - 1) _shuffleOrder.Add(Queue.Count - 1);
        else _shuffleOrder = Enumerable.Range(0, Queue.Count).ToList();
        StateChanged?.Invoke();
    }

    public void RemoveFromQueue(int i)
    {
        if (i < 0 || i >= Queue.Count) return;
        var wasCurrent = i == Index;
        Queue.RemoveAt(i);
        if (wasCurrent) { Index = Math.Min(Index, Queue.Count - 1); LoadCurrent(); if (Queue.Count > 0) Play(); }
        else if (i < Index) Index--;
        RebuildShuffle();
        StateChanged?.Invoke();
    }

    public void ToggleShuffle()
    {
        Shuffle = !Shuffle;
        if (Shuffle) Repeat = RepeatMode.Off;
        RebuildShuffle();
        StateChanged?.Invoke();
    }

    public void CycleRepeat()
    {
        Repeat = Repeat switch { RepeatMode.Off => RepeatMode.All, RepeatMode.All => RepeatMode.One, _ => RepeatMode.Off };
        if (Repeat != RepeatMode.Off) Shuffle = false;
        StateChanged?.Invoke();
    }

    public void Dispose()
    {
        _timer.Stop();
        CommitListen();
        StopStream();
    }
}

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
    DateTime _lastTick = DateTime.UtcNow;

    public AudioPlayer()
    {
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
            _listenAccum += delta;
            if (_listenAccum >= 5000)
            {
                ListenTick?.Invoke(Current.Id, _listenAccum);
                _listenAccum = 0;
            }
        }
        if (_stream != null && IsPlaying && _stream.Position >= _stream.Length)
        {
            OnEnded();
            return;
        }
        PositionChanged?.Invoke();
    }

    public event Action<string, long>? ListenTick;

    void OnEnded()
    {
        if (Repeat == RepeatMode.One) { Seek(TimeSpan.Zero); Play(); return; }
        Next(auto: true);
    }

    public void SetQueue(List<Song> songs, int startIndex, ISet<string>? blocked = null)
    {
        if (songs.Count == 0) return;
        var kept = songs.Where((s, i) => i == startIndex || blocked == null || !blocked.Contains(s.Id)).ToList();
        if (kept.Count == 0) return;
        var startId = songs[Math.Clamp(startIndex, 0, songs.Count - 1)].Id;
        Queue = kept;
        Index = Math.Max(0, kept.FindIndex(s => s.Id == startId));
        RebuildShuffle();
        LoadCurrent();
        Play();
    }

    public void PlayShuffled(List<Song> songs, ISet<string>? blocked = null)
    {
        Shuffle = true;
        SetQueue(songs, new Random().Next(songs.Count), blocked);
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
        StopStream();
        var song = Current;
        if (song == null) return;
        try
        {
            var ext = Path.GetExtension(song.Path).ToLowerInvariant();
            _stream = ext is ".ogg" or ".oga" ? new VorbisWaveReader(song.Path) : new MediaFoundationReader(song.Path);
            _gain = new NAudio.Wave.SampleProviders.VolumeSampleProvider(_stream.ToSampleProvider()) { Volume = _volume };
            _out = new WasapiOut(NAudio.CoreAudioApi.AudioClientShareMode.Shared, 200);
            _out.Init(_gain.ToWaveProvider());
            _out.PlaybackStopped += (_, _) => { };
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
                RebuildShuffle();
                nextPos = 0;
            }
            Index = _shuffleOrder[nextPos];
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

    public void Previous()
    {
        if (Queue.Count == 0) return;
        if (Position.TotalSeconds > 3) { Seek(TimeSpan.Zero); return; }
        Index = Index <= 0 ? Queue.Count - 1 : Index - 1;
        LoadCurrent();
        Play();
    }

    public void PlayNext(Song s)
    {
        if (Queue.Count == 0) { SetQueue(new List<Song> { s }, 0); return; }
        Queue.RemoveAll(x => x.Id == s.Id);
        Queue.Insert(Math.Min(Index + 1, Queue.Count), s);
        RebuildShuffle();
        StateChanged?.Invoke();
    }

    public void AddToQueue(Song s)
    {
        if (Queue.Count == 0) { SetQueue(new List<Song> { s }, 0); return; }
        if (!Queue.Any(x => x.Id == s.Id)) Queue.Add(s);
        RebuildShuffle();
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
        RebuildShuffle();
        StateChanged?.Invoke();
    }

    public void CycleRepeat()
    {
        Repeat = Repeat switch { RepeatMode.Off => RepeatMode.All, RepeatMode.All => RepeatMode.One, _ => RepeatMode.Off };
        StateChanged?.Invoke();
    }

    public void Dispose()
    {
        _timer.Stop();
        StopStream();
    }
}

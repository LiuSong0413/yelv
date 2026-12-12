using NAudio.CoreAudioApi;
using NAudio.Wave;

namespace YelvDesktop;

/// Same 36-band log-spaced DFT and smoothing as the phone, fed by WASAPI loopback.
public sealed class WaveAnalyzer : IDisposable
{
    public const int Bars = 36;
    const int Fft = 256;

    public float[] Levels { get; private set; } = new float[Bars];
    public event Action<float[]>? Published;

    WasapiLoopbackCapture? _capture;
    readonly float[] _window = new float[Fft];
    readonly float[] _raw = new float[Bars];
    int _filled;
    int _rate = 44100;
    DateTime _lastPublish = DateTime.MinValue;
    readonly object _gate = new();
    bool _running;

    public void Start()
    {
        if (_running) return;
        try
        {
            _capture = new WasapiLoopbackCapture();
            _rate = _capture.WaveFormat.SampleRate;
            _capture.DataAvailable += OnData;
            _capture.StartRecording();
            _running = true;
        }
        catch
        {
            _capture = null;
        }
    }

    void OnData(object? sender, WaveInEventArgs e)
    {
        var fmt = _capture!.WaveFormat;
        var channels = fmt.Channels;
        var bytesPerSample = fmt.BitsPerSample / 8;
        var floats = fmt.Encoding == WaveFormatEncoding.IeeeFloat;
        lock (_gate)
        {
            for (var offset = 0; offset + bytesPerSample * channels <= e.BytesRecorded; offset += bytesPerSample * channels)
            {
                float sum = 0;
                for (var c = 0; c < channels; c++)
                {
                    var p = offset + c * bytesPerSample;
                    sum += floats
                        ? BitConverter.ToSingle(e.Buffer, p)
                        : BitConverter.ToInt16(e.Buffer, p) / 32768f;
                }
                _window[_filled++] = sum / channels;
                if (_filled == Fft)
                {
                    _filled = 0;
                    Publish();
                }
            }
        }
    }

    void Publish()
    {
        var now = DateTime.UtcNow;
        if ((now - _lastPublish).TotalMilliseconds < 16) return;
        _lastPublish = now;
        var rate = Math.Max(_rate, 8000);
        for (var b = 0; b < Bars; b++)
        {
            var t = (b + 0.5) / Bars;
            var freq = 55.0 * Math.Pow(14000.0 / 55.0, t);
            var w = 2.0 * Math.PI * freq / rate;
            double re = 0, im = 0;
            for (var i = 0; i < Fft; i += 2)
            {
                var s = _window[i];
                re += s * Math.Cos(w * i);
                im -= s * Math.Sin(w * i);
            }
            _raw[b] = (float)Math.Clamp(Math.Sqrt(Math.Sqrt(re * re + im * im) / 12.0), 0, 1);
        }
        var levels = new float[Bars];
        for (var b = 0; b < Bars; b++)
        {
            var left = b == 0 ? _raw[b] : _raw[b - 1];
            var right = b == Bars - 1 ? _raw[b] : _raw[b + 1];
            var level = left * 0.2f + _raw[b] * 0.6f + right * 0.2f;
            var prev = Levels[b];
            var follow = level > prev ? 0.65f : 0.22f;
            levels[b] = prev + (level - prev) * follow;
        }
        Levels = levels;
        Published?.Invoke(levels);
    }

    public void Dispose()
    {
        try { _capture?.StopRecording(); } catch { }
        _capture?.Dispose();
        _capture = null;
        _running = false;
    }
}

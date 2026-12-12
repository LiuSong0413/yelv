using System.Windows.Threading;

namespace YelvDesktop.Views;

/// <summary>分钟级的睡眠定时，到点暂停播放。</summary>
public static class SleepTimer
{
    static DispatcherTimer? _timer;
    public static bool Active => _timer?.IsEnabled == true;

    public static void Set(int minutes, Action onDone)
    {
        _timer?.Stop();
        _timer = null;
        if (minutes <= 0) return;
        var left = TimeSpan.FromMinutes(minutes);
        _timer = new DispatcherTimer { Interval = TimeSpan.FromSeconds(1) };
        _timer.Tick += (_, _) =>
        {
            left -= TimeSpan.FromSeconds(1);
            if (left > TimeSpan.Zero) return;
            _timer!.Stop();
            _timer = null;
            onDone();
        };
        _timer.Start();
    }
}

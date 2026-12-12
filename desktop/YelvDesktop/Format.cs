namespace YelvDesktop;

public static class Format
{
    public static string Duration(long ms)
    {
        if (ms <= 0) return "0:00";
        var ts = TimeSpan.FromMilliseconds(ms);
        return ts.TotalHours >= 1 ? ts.ToString(@"h\:mm\:ss") : ts.ToString(@"m\:ss");
    }

    public static string Listen(long ms)
    {
        var ts = TimeSpan.FromMilliseconds(ms);
        if (ts.TotalHours >= 1) return $"{(int)ts.TotalHours} 小时 {(int)ts.Minutes} 分";
        if (ts.TotalMinutes >= 1) return $"{(int)ts.TotalMinutes} 分";
        return $"{(int)ts.TotalSeconds} 秒";
    }
}

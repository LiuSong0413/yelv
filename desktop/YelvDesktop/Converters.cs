using System.Globalization;
using System.Windows;
using System.Windows.Data;
using System.Windows.Media;
using YelvDesktop.Controls;

namespace YelvDesktop;

public sealed class SongArtConverter : IValueConverter
{
    public object? Convert(object value, Type t, object p, CultureInfo c) =>
        value is Song s ? ArtCache.For(s, "", 320) : null;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class SongArtLargeConverter : IValueConverter
{
    public object? Convert(object value, Type t, object p, CultureInfo c) =>
        value is Song s ? ArtCache.For(s, "", 900) : null;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class ArtistArtConverter : IValueConverter
{
    public object? Convert(object value, Type t, object p, CultureInfo c)
    {
        if (value is not Artist a) return null;
        var vm = Application.Current.MainWindow?.DataContext as MainVm;
        if (vm == null) return null;
        return ArtCache.Artist(a.Name, vm.Lib.SongsOfArtist(a.Key).Select(s => s.Path));
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class NullToVisibilityConverter : IValueConverter
{
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        value == null ? Visibility.Collapsed : Visibility.Visible;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class InverseBoolConverter : IValueConverter
{
    public object Convert(object value, Type t, object p, CultureInfo c) => value is bool b ? !b : value;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => v is bool b ? !b : v;
}

public sealed class BoolToVisibilityConverter : IValueConverter
{
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        value is bool b && b ? Visibility.Visible : Visibility.Collapsed;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class DurationConverter : IValueConverter
{
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var ms = value switch { double d => (long)d, long l => l, _ => 0L };
        if (ms <= 0) return "0:00";
        var ts = TimeSpan.FromMilliseconds(ms);
        return ts.TotalHours >= 1 ? ts.ToString(@"h\:mm\:ss") : ts.ToString(@"m\:ss");
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class PlayGlyphConverter : IValueConverter
{
    public static readonly PlayGlyphConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) => value is bool b && b ? "⏸" : "▶";
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class ToneBrushConverter : IValueConverter
{
    public static readonly ToneBrushConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        SmartTones.Brush(value is int i ? i : 0);
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class KindLabelConverter : IValueConverter
{
    public static readonly KindLabelConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        value is SmartKind k ? SmartTones.KindLabel(k) : "";
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public static class SmartTones
{
    static readonly (Color A, Color B)[] Tones =
    {
        (Color.FromRgb(0x14,0x14,0x33), Color.FromRgb(0x5B,0x34,0xA8)),
        (Color.FromRgb(0xFF,0x2D,0x95), Color.FromRgb(0x2B,0x4B,0xFF)),
        (Color.FromRgb(0xF7,0xB2,0x67), Color.FromRgb(0xD9,0x5D,0x8A)),
        (Color.FromRgb(0x0F,0xBF,0xA8), Color.FromRgb(0x12,0x46,0x3F)),
        (Color.FromRgb(0xB6,0xFF,0x3C), Color.FromRgb(0x16,0x6B,0x34)),
        (Color.FromRgb(0xFF,0xB0,0x20), Color.FromRgb(0xB3,0x30,0x0C)),
        (Color.FromRgb(0x2E,0x6B,0xFF), Color.FromRgb(0x21,0xD4,0xFD)),
        (Color.FromRgb(0x8B,0x5C,0xF6), Color.FromRgb(0xEC,0x48,0x99)),
        (Color.FromRgb(0x3B,0x4A,0x6B), Color.FromRgb(0x93,0xA9,0xD1)),
    };

    public static LinearGradientBrush Brush(int tone)
    {
        var (a, b) = Tones[Math.Clamp(tone, 0, Tones.Length - 1)];
        return new LinearGradientBrush(a, b, 45);
    }

    public static Color ColorOf(int tone) => Tones[Math.Clamp(tone, 0, Tones.Length - 1)].A;

    public static string KindLabel(SmartKind k) => k switch
    {
        SmartKind.Mood => "情绪",
        SmartKind.Artist => "歌手",
        SmartKind.Genre => "流派",
        _ => "年代",
    };
}

/// <summary>Returns a Geometry from the merged Icons.xaml dictionary.</summary>
public static class Ico
{
    public static Geometry? Get(string key) => Application.Current?.TryFindResource("Ico." + key) as Geometry;
}

public sealed class PlayIconConverter : IValueConverter
{
    public static readonly PlayIconConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        Ico.Get(value is bool b && b ? "Pause" : "Play")!;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class HeartIconConverter : IValueConverter
{
    public static readonly HeartIconConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        Ico.Get(value is bool b && b ? "Heart.Fill" : "Heart")!;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class ThumbIconConverter : IValueConverter
{
    public static readonly ThumbIconConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        Ico.Get(value is bool b && b ? "ThumbDown.Fill" : "ThumbDown")!;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class RepeatIconConverter : IValueConverter
{
    public static readonly RepeatIconConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        Ico.Get(value is RepeatMode.One ? "RepeatOne" : "Repeat")!;
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class AccentWhenTrueConverter : IValueConverter
{
    public static readonly AccentWhenTrueConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var on = value is bool b && b;
        if (on && p is string key && Application.Current.TryFindResource(key) is Brush onBrush) return onBrush;
        return on ? Application.Current.FindResource("AccentBrush") : Application.Current.FindResource("TextSecondaryBrush");
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class VolumeIconConverter : IMultiValueConverter
{
    public static readonly VolumeIconConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c)
    {
        var muted = values.Length > 1 && values[1] is bool b && b;
        var volume = values.Length > 0 && values[0] is double d ? d : 1;
        return Ico.Get(muted || volume <= 0.001 ? "VolumeOff" : "Volume")!;
    }
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class IsCurrentSongConverter : IMultiValueConverter
{
    public static readonly IsCurrentSongConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c) =>
        values.Length > 1 && values[0] is Song a && values[1] is Song b && a.Id == b.Id;
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class CurrentPlayingConverter : IMultiValueConverter
{
    public static readonly CurrentPlayingConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c)
    {
        var same = values.Length > 1 && values[0] is Song a && values[1] is Song b && a.Id == b.Id;
        return same && values.Length > 2 && values[2] is bool playing && playing;
    }
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class CurrentRowBrushConverter : IMultiValueConverter
{
    public static readonly CurrentRowBrushConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c)
    {
        var same = values.Length > 1 && values[0] is Song a && values[1] is Song b && a.Id == b.Id;
        if (!same) return Brushes.Transparent;
        var accent = Application.Current.TryFindResource("AccentColor") is Color color ? color : Palette.Accent;
        return new SolidColorBrush(Color.FromArgb(0x1F, accent.R, accent.G, accent.B));
    }
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class TitleBrushConverter : IMultiValueConverter
{
    public static readonly TitleBrushConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c)
    {
        var same = values.Length > 1 && values[0] is Song a && values[1] is Song b && a.Id == b.Id;
        return same ? Application.Current.FindResource("AccentBrush") : Brushes.White;
    }
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class TruthyVisibilityConverter : IValueConverter
{
    public static readonly TruthyVisibilityConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var visible = value switch
        {
            null => false,
            bool b => b,
            int i => i > 0,
            string s => !string.IsNullOrWhiteSpace(s),
            _ => true,
        };
        if (p is string mode && mode == "inverse") visible = !visible;
        return visible ? Visibility.Visible : Visibility.Collapsed;
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class InitialConverter : IValueConverter
{
    public static readonly InitialConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var s = value as string ?? "";
        s = s.Trim();
        return s.Length == 0 ? "夜" : s.Substring(0, 1).ToUpperInvariant();
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class ToneColorConverter : IValueConverter
{
    public static readonly ToneColorConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) =>
        SmartTones.ColorOf(value is int i ? i : 0);
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

/// <summary>黑/白前景色，按背景色亮度挑对比度更高的那个。</summary>
public sealed class ContrastBrushConverter : IValueConverter
{
    public static readonly ContrastBrushConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var color = value switch
        {
            SolidColorBrush brush => brush.Color,
            Color direct => direct,
            _ => Colors.Black,
        };
        var luminance = 0.2126 * color.R + 0.7152 * color.G + 0.0722 * color.B;
        return luminance > 132 ? Brushes.Black : Brushes.White;
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class BoolToThicknessConverter : IValueConverter
{
    public static readonly BoolToThicknessConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c) => value is bool b && b ? new Thickness(1) : new Thickness(0);
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class CurrentPlayingVisibilityConverter : IMultiValueConverter
{
    public static readonly CurrentPlayingVisibilityConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c)
    {
        var playing = CurrentPlayingConverter.Instance.Convert(values, t, p, c) is true;
        return playing ? Visibility.Visible : Visibility.Collapsed;
    }
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class PlaylistIconConverter : IValueConverter
{
    public static readonly PlaylistIconConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var id = value is long l ? l : 0;
        return Ico.Get(id == -1 ? "Heart.Fill" : id == -2 ? "ThumbDown" : "Note")!;
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class PlaylistBrushConverter : IValueConverter
{
    public static readonly PlaylistBrushConverter Instance = new();
    public object Convert(object value, Type t, object p, CultureInfo c)
    {
        var id = value is long l ? l : 0;
        return id == -1
            ? new LinearGradientBrush(Color.FromRgb(0x45, 0x0A, 0xF5), Color.FromRgb(0x8E, 0x8E, 0xE5), 45)
            : id == -2
                ? new LinearGradientBrush(Color.FromRgb(0x4A, 0x1C, 0x1C), Color.FromRgb(0x7A, 0x2A, 0x2A), 45)
                : new LinearGradientBrush(Color.FromRgb(0x2A, 0x2A, 0x2A), Color.FromRgb(0x1A, 0x1A, 0x1A), 45);
    }
    public object ConvertBack(object v, Type t, object p, CultureInfo c) => throw new NotSupportedException();
}

public sealed class SongCountTextConverter : IMultiValueConverter
{
    public static readonly SongCountTextConverter Instance = new();
    public object Convert(object[] values, Type t, object p, CultureInfo c)
    {
        var count = values.Length > 0 && values[0] is int i ? i : 0;
        var unit = p as string ?? "首歌曲";
        return count + " " + unit;
    }
    public object[] ConvertBack(object v, Type[] t, object p, CultureInfo c) => throw new NotSupportedException();
}

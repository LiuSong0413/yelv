using System.Windows;
using System.Windows.Media;
using System.Windows.Media.Imaging;

namespace YelvDesktop;

/// <summary>Dominant cover colour, used for the ambient page gradient.</summary>
public static class Palette
{
    static readonly Dictionary<string, Color> Cache = new();
    static readonly object Gate = new();
    public static readonly Color Accent = Color.FromRgb(0x1D, 0xB9, 0x54);

    public static Color Of(Song? song, string sidecarDir = "")
    {
        if (song == null) return Accent;
        lock (Gate)
        {
            if (Cache.TryGetValue(song.Id, out var hit)) return hit;
        }
        var color = Compute(song, sidecarDir);
        lock (Gate) Cache[song.Id] = color;
        return color;
    }

    public static void Clear()
    {
        lock (Gate) Cache.Clear();
    }

    static Color Compute(Song song, string sidecarDir)
    {
        try
        {
            if (ArtCache.For(song, sidecarDir, 48) is not BitmapSource source) return Accent;
            var converted = new FormatConvertedBitmap(source, PixelFormats.Bgra32, null, 0);
            var stride = converted.PixelWidth * 4;
            var pixels = new byte[stride * converted.PixelHeight];
            converted.CopyPixels(pixels, stride, 0);

            var buckets = new Dictionary<int, (double Weight, double R, double G, double B)>();
            for (var i = 0; i < pixels.Length; i += 4)
            {
                var b = pixels[i] / 255.0;
                var g = pixels[i + 1] / 255.0;
                var r = pixels[i + 2] / 255.0;
                ToHsv(r, g, b, out var h, out var s, out var v);
                if (v < 0.08 || v > 0.97) continue;
                var weight = (0.25 + s * 1.4) * (0.35 + v * 0.8);
                var key = ((int)(r * 12) << 8) | ((int)(g * 12) << 4) | (int)(b * 12);
                var entry = buckets.TryGetValue(key, out var old) ? old : default;
                buckets[key] = (entry.Weight + weight, entry.R + r * weight, entry.G + g * weight, entry.B + b * weight);
            }
            if (buckets.Count == 0) return Accent;
            var best = buckets.Values.OrderByDescending(x => x.Weight).First();
            var total = Math.Max(0.0001, best.Weight);
            var color = Color.FromRgb(
                (byte)Math.Clamp(best.R / total * 255, 0, 255),
                (byte)Math.Clamp(best.G / total * 255, 0, 255),
                (byte)Math.Clamp(best.B / total * 255, 0, 255));

            ToHsv(color.R / 255.0, color.G / 255.0, color.B / 255.0, out var hue, out var sat, out var val);
            if (sat < 0.22) return Blend(Accent, color, 0.35);
            // Keep the wash readable on top of the near-black page.
            sat = Math.Clamp(sat, 0.45, 0.85);
            val = Math.Clamp(val, 0.34, 0.6);
            return FromHsv(hue, sat, val);
        }
        catch
        {
            return Accent;
        }
    }

    public static Color WithAlpha(Color color, byte alpha) => Color.FromArgb(alpha, color.R, color.G, color.B);

    public static Color Darken(Color color, double amount) => Blend(Color.FromRgb(0, 0, 0), color, 1 - amount);

    public static Color Blend(Color a, Color b, double t)
    {
        t = Math.Clamp(t, 0, 1);
        return Color.FromRgb(
            (byte)(a.R + (b.R - a.R) * t),
            (byte)(a.G + (b.G - a.G) * t),
            (byte)(a.B + (b.B - a.B) * t));
    }

    static void ToHsv(double r, double g, double b, out double h, out double s, out double v)
    {
        var max = Math.Max(r, Math.Max(g, b));
        var min = Math.Min(r, Math.Min(g, b));
        var delta = max - min;
        h = 0;
        if (delta > 0.00001)
        {
            if (Math.Abs(max - r) < 0.00001) h = 60 * (((g - b) / delta) % 6);
            else if (Math.Abs(max - g) < 0.00001) h = 60 * (((b - r) / delta) + 2);
            else h = 60 * (((r - g) / delta) + 4);
        }
        if (h < 0) h += 360;
        s = max <= 0 ? 0 : delta / max;
        v = max;
    }

    static Color FromHsv(double h, double s, double v)
    {
        var c = v * s;
        var x = c * (1 - Math.Abs(((h / 60) % 2) - 1));
        var m = v - c;
        double r, g, b;
        switch ((int)((h % 360 + 360) % 360 / 60))
        {
            case 0: r = c; g = x; b = 0; break;
            case 1: r = x; g = c; b = 0; break;
            case 2: r = 0; g = c; b = x; break;
            case 3: r = 0; g = x; b = c; break;
            case 4: r = x; g = 0; b = c; break;
            default: r = c; g = 0; b = x; break;
        }
        return Color.FromRgb(
            (byte)Math.Clamp((r + m) * 255, 0, 255),
            (byte)Math.Clamp((g + m) * 255, 0, 255),
            (byte)Math.Clamp((b + m) * 255, 0, 255));
    }
}

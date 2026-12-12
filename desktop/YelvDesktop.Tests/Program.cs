using System.IO;
using System.Reflection;
using YelvDesktop;

// Regression: volume/mute must survive output-device recreation on every track change.
// Locate the shared library relative to the repo, so the test runs on any clone.
var dir = new DirectoryInfo(AppContext.BaseDirectory);
string? musicDir = null;
while (dir != null)
{
    var candidate = Path.Combine(dir.FullName, "MusicFile", "music");
    if (Directory.Exists(candidate)) { musicDir = candidate; break; }
    dir = dir.Parent;
}
if (musicDir == null)
{
    Console.WriteLine("SKIP: MusicFile/music not found next to the repo");
    return 0;
}
var files = Directory.EnumerateFiles(musicDir, "*.mp3").OrderBy(f => f).Take(2).ToList();
if (files.Count < 2)
{
    Console.WriteLine("SKIP: need at least two mp3 files in MusicFile/music");
    return 0;
}
var player = new AudioPlayer();
var songs = files.Select(f => new Song { Id = f, Path = f, Title = Path.GetFileNameWithoutExtension(f) }).ToList();
var gainField = typeof(AudioPlayer).GetField("_gain", BindingFlags.NonPublic | BindingFlags.Instance)!;
float OutVol() => gainField.GetValue(player) is NAudio.Wave.SampleProviders.VolumeSampleProvider g ? g.Volume : -1f;

var enumerator = new NAudio.CoreAudioApi.MMDeviceEnumerator();
var endpoint = enumerator.GetDefaultAudioEndpoint(NAudio.CoreAudioApi.DataFlow.Render, NAudio.CoreAudioApi.Role.Multimedia);
float SysVol() => endpoint.AudioEndpointVolume.MasterVolumeLevelScalar;
var sysBefore = SysVol();
player.Volume = 0.2f;
player.SetQueue(songs, 0);
var sysAfterSet = SysVol();
var loaded = OutVol();
player.Next();
var afterNext = OutVol();
player.Volume = 0f;
player.Next();
var afterMuteNext = OutVol();
player.Volume = 0.7f;
var afterUnmute = OutVol();
player.Dispose();

var sysEnd = SysVol();
Console.WriteLine($"loaded={loaded:F2} afterNext={afterNext:F2} afterMuteNext={afterMuteNext:F2} afterUnmute={afterUnmute:F2}");
Console.WriteLine($"system before={sysBefore:F2} afterSet={sysAfterSet:F2} end={sysEnd:F2}");
var ok = Math.Abs(loaded - 0.2f) < 1e-4 && Math.Abs(afterNext - 0.2f) < 1e-4
         && Math.Abs(afterMuteNext) < 1e-4 && Math.Abs(afterUnmute - 0.7f) < 1e-4
         && Math.Abs(sysEnd - sysBefore) < 1e-4;
Console.WriteLine(ok ? "PASS" : "FAIL");
return ok ? 0 : 1;

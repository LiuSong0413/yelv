using System.Reflection;
using YelvDesktop;

// Regression: volume/mute must survive output-device recreation on every track change.
var player = new AudioPlayer();
var songs = new List<Song>
{
    new() { Id = "a", Path = @"D:\MusicApp\MusicFile\music\陶喆 - Melody.mp3", Title = "Melody" },
    new() { Id = "b", Path = @"D:\MusicApp\MusicFile\music\陶喆 - 就是爱妳.mp3", Title = "就是爱妳" },
};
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

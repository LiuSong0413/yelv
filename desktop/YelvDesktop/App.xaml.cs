using System.IO;
using System.Windows;
using System.Windows.Threading;

namespace YelvDesktop;

public partial class App : Application
{
    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        DispatcherUnhandledException += OnDispatcherUnhandledException;
        AppDomain.CurrentDomain.UnhandledException += (_, args) => Log(args.ExceptionObject as Exception);
        var vm = new MainVm();
        if (e.Args.Contains("--sync"))
        {
            _ = RunHeadlessSync(vm);
            return;
        }
        var window = new MainWindow { DataContext = vm };
        MainWindow = window;
        window.Show();
        if (e.Args.Contains("--settings")) vm.NavigateCommand.Execute("Settings");
        if (e.Args.Contains("--play"))
        {
            var first = vm.Lib.Songs.FirstOrDefault();
            if (first != null)
            {
                vm.PlaySongs(vm.Lib.Songs, 0);
                vm.OpenPlayerCommand.Execute(null);
            }
        }
    }

    /// <summary>命令行同步：跑完把日志与结果写盘后退出，便于脚本/排障调用。</summary>
    async Task RunHeadlessSync(MainVm vm)
    {
        var outPath = Path.Combine(Path.GetTempPath(), "yelv-sync-cli.log");
        try
        {
            await vm.DetectDeviceCommand.ExecuteAsync(null);
            await vm.SyncCommand.ExecuteAsync(null);
            File.WriteAllText(outPath, vm.DeviceStatus + "\n" + vm.SyncStatus + "\n\n" + vm.SyncLog);
        }
        catch (Exception ex)
        {
            File.WriteAllText(outPath, "异常：" + ex);
        }
        finally
        {
            Shutdown();
        }
    }

    static void OnDispatcherUnhandledException(object sender, DispatcherUnhandledExceptionEventArgs e)
    {
        Log(e.Exception);
        e.Handled = true;
    }

    static void Log(Exception? error)
    {
        if (error == null) return;
        try
        {
            var dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "YelvDesktop");
            Directory.CreateDirectory(dir);
            File.AppendAllText(Path.Combine(dir, "error.log"),
                $"[{DateTime.Now:yyyy-MM-dd HH:mm:ss}] {error}\n\n");
        }
        catch { }
    }
}

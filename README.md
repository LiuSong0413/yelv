<div align="center">

<img src="docs/icon.png" width="220" alt="夜律">

# 夜律

深色界面的本地音乐播放器。手机端使用 Kotlin + Compose，桌面端使用 .NET 10 + WPF，两端共用同一份曲库与同一套设计语言。当前版本 1.16。

[下载手机安装包](https://github.com/LiuSong0413/yelv/releases/download/v1.16/Yelv-1.16-android.apk) · [下载 Windows 版](https://github.com/LiuSong0413/yelv/releases/download/v1.16/Yelv-1.16-win-x64.exe)

[![MIT](https://img.shields.io/badge/license-MIT-1DB954)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0+-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![WPF](https://img.shields.io/badge/Windows-.NET%208%20%2B%20WPF-512BD4?logo=dotnet&logoColor=white)](https://learn.microsoft.com/dotnet/desktop/wpf)

收藏、歌单、听歌记录与可同步设置放在共用曲库的 `MusicFile/user/`，两端合并；
曲库目录、音量等设备相关设置只保存在本机。

</div>

## 界面

### 手机端

夜律 1.15 在真机上的界面。封面和曲目属于各自权利人。

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/home.png" width="220" alt="首页"><br><sub>首页</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/player.png" width="220" alt="正在播放"><br><sub>正在播放</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/library.png" width="220" alt="媒体库"><br><sub>媒体库</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/albums.png" width="220" alt="专辑"><br><sub>专辑</sub></td>
    <td align="center"><img src="docs/screenshots/discover.png" width="220" alt="发现"><br><sub>发现</sub></td>
    <td align="center"><img src="docs/screenshots/settings.png" width="220" alt="设置"><br><sub>设置</sub></td>
  </tr>
</table>

### PC 端

桌面端沿用手机端的 Lato 字体、近黑底、品牌绿、大标题与封面取色渐变，但按桌面习惯重新排版：自绘标题栏、左侧导航、常驻播放条，播放页用左右分栏承载封面与歌词/音浪。设计规范见 [docs/pc-design.md](docs/pc-design.md)。

发布与安装（单文件、依赖框架）：

```bat
cd desktop\YelvDesktop
dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:EnableCompressionInSingleFile=true -o ..\publish
```

产物是**自包含单文件**（内置 .NET 10 运行时，目标机器无需安装任何运行时），
把 `desktop\publish\YelvDesktop.exe` 放到任意目录即可运行（本机装在
`%LOCALAPPDATA%\Programs\YelvDesktop`，桌面有「夜律」快捷方式）。
命令行：`--sync` 无界面同步并写日志到 `%TEMP%\yelv-sync-cli.log`；`--settings` 直达设置；
`--play` 播放曲库第一首并打开播放页（自检用）。
音量只作用于本应用增益，不会改系统主音量（回归测试在 `desktop\YelvDesktop.Tests`）。

<table>
  <tr>
    <td align="center" width="33%"><img src="docs/screenshots/pc/home.png" width="420" alt="PC 首页"><br><sub>首页</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/pc/player.png" width="420" alt="PC 播放页"><br><sub>播放页 · 封面</sub></td>
    <td align="center" width="33%"><img src="docs/screenshots/pc/lyrics.png" width="420" alt="PC 歌词页"><br><sub>播放页 · 歌词</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/pc/library.png" width="420" alt="PC 媒体库"><br><sub>媒体库</sub></td>
    <td align="center"><img src="docs/screenshots/pc/album.png" width="420" alt="PC 专辑"><br><sub>专辑详情</sub></td>
    <td align="center"><img src="docs/screenshots/pc/discover.png" width="420" alt="PC 发现"><br><sub>发现</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/pc/search.png" width="420" alt="PC 搜索"><br><sub>搜索</sub></td>
    <td align="center"><img src="docs/screenshots/pc/settings.png" width="420" alt="PC 设置"><br><sub>设置</sub></td>
    <td align="center"><img src="docs/screenshots/pc/profile.png" width="420" alt="PC 听歌记录"><br><sub>听歌记录</sub></td>
  </tr>
</table>

## 功能

| 功能 | 说明 |
| --- | --- |
| 曲库 | 扫描本机音乐，按专辑、艺人、文件夹浏览。支持搜索、收藏、不喜欢、自建歌单和听歌排行。 |
| 自动歌单 | 首页按情绪、歌手、流派、年代自动分类，随曲库变化，不需要手动维护。 |
| 播放 | 封面、歌词、音浪、沉浸四种模式，可滑动或点选切换；播放队列、切歌淡入淡出、均衡器、睡眠定时、封面取色。 |
| 横屏 | 播放页横屏时分栏布局，首页与媒体库自动增加列数。 |
| 设备 | 蓝牙耳机电量（设备需上报电量），耳机连接后可以继续播放。 |
| 共用曲库 | 电脑与手机共用一套 `MusicFile` 结构，在线下载也落进同一目录，位移后收藏和记录会跟着文件走。 |
| 两端数据 | 收藏、不喜欢、歌单、听歌记录与可同步设置存在 `MusicFile/user/`，同步时逐条取最新版本合并，手机和电脑的改动都不会被覆盖。 |
| PC 端体验 | 自绘标题栏与深色滚动条、左侧导航、常驻播放条、封面取色的环境渐变、6 套强调色、播放队列与歌曲信息侧栏，以及完整的键盘快捷键。 |

### PC 端快捷键

| 按键 | 行为 |
| --- | --- |
| 空格 | 播放 / 暂停 |
| Ctrl + ← / → | 上一首 / 下一首 |
| Ctrl + ↑ / ↓ | 调高 / 调低音量 |
| Ctrl + F | 跳到搜索并聚焦输入框 |
| Esc | 收起播放页或关闭侧栏；在输入框里按 Esc 取消焦点 |
| 鼠标侧键（后退） | 返回上一级列表 |

## 在线源

在线音频属于各来源方，受其各自许可约束。本仓库不包含曲目文件。

| 来源 | 内容 |
| --- | --- |
| [Internet Archive](https://archive.org) | 现场录音、CC 厂牌、公共领域 78 转等馆藏 |
| [ccMixter](http://ccmixter.org) | CC 授权曲目，可搜索、可播放 |
| [SomaFM](https://somafm.com) | 网络电台 |
| 国内公开直播流 | 公开直播地址 |
| [Jamendo](https://dev.jamendo.com) | 在「设置 → 在线」填入自己的 client id 后使用 |

## 共用音乐库

电脑和手机共用 `MusicFile` 目录，不再按来源分文件夹：

```
MusicFile/
  music/      所有音频
  lyrics/     .lrc 歌词
  covers/     单曲封面
  artists/    艺人头像
  info/       每首歌的 .info.json
  playlists/  导出的 .m3u8
  user/       收藏、歌单、听歌记录与可同步设置（每个用户一份 profile.json）
```

手机路径是 `/sdcard/Music/MusicFile`。整理和同步用 `scripts/reorganize-music.ps1`、
`scripts/sync-music.ps1`，细节见 [MusicFile/README.md](MusicFile/README.md)。

补歌词与艺人头像用 `python scripts/enrich-library.py`（lrclib / TheAudioDB，中文回退网易云），
之后跑一次同步脚本推到手机。

### 两端数据同步

`MusicFile/user/<用户 ID>/profile.json` 保存收藏、不喜欢、最近播放、逐条听歌记录、歌单和部分设置
（结构、key 规则与合并规则见 [docs/sync.md](docs/sync.md)）。两端启动时导入，改动后写回；同步脚本会先把手机上的
`user/` 拉到电脑，逐用户合并（同一条记录取时间戳更新的那份），再把合并结果推回手机。音频、歌词、封面仍以电脑为准，
手机只补电脑没有的文件；用户数据则是双向合并，没有哪一端会覆盖另一端的改动。

需要注意：

- 在设置里填写「听歌身份」后，数据会写到 `user/<ID>/`；留空使用 `user/default/`，两端 ID 要保持一致才能同步到同一份。
- Android 端写这份文件需要「所有文件访问」权限；没有权限时读取仍可用，改动只留在本机数据库。
- 目前「清空最近播放」和「清空搜索历史」没有删除墓碑，下一次合并可能被另一端的旧数据带回。

## PC 端（WPF）

`desktop/YelvDesktop` 是 .NET 10 + WPF 的桌面端（自包含单文件发布），和手机端读同一份 `MusicFile`、同一套边车约定与自动歌单规则。

界面采用与手机端一致的设计令牌（`#121212` 近黑、`#1DB954` 品牌绿、Lato 字体、大标题、圆角卡片、封面取色渐变），
但重新设计成桌面排版：无系统边框的自绘标题栏、左侧导航栏、底部常驻播放条，播放页用左右分栏展示封面与歌词/音浪。
主题色有 6 套可选，切换后按钮、选中态与页面渐变立即跟随；歌曲封面会取主色，作为页面顶部的环境光。

功能：首页自动歌单、媒体库六个分页、搜索（含最近播放）、播放页四模式（封面/歌词/音浪/沉浸）、
歌词中英对照、收藏/不喜欢、歌单、听歌排行、睡眠定时、播放队列侧栏、歌曲信息侧栏、发现页 SomaFM 电台（带台标与实时收听人数），
以及设置里的「立即同步」（调用 `scripts/sync-music.ps1`，音频与用户数据一起同步）。
音浪用 WASAPI loopback 做和手机端相同的 36 段对数 DFT。

```bat
cd desktop\YelvDesktop
dotnet run
```

构建需要 .NET 10 SDK；运行不需要任何运行时（自包含）。收藏、歌单、听歌记录与可同步设置写在 `MusicFile/user/`；
曲库目录、音量等设备相关设置存在 `%LOCALAPPDATA%\YelvDesktop`。
Archive / ccMixter / Jamendo 的搜索下载尚未移植，发现页目前只有 SomaFM 电台。
界面设计规范见 [docs/pc-design.md](docs/pc-design.md)，两端数据格式见 [docs/sync.md](docs/sync.md)。

## 技术栈

| 模块 | 内容 |
| --- | --- |
| 界面 | 手机：Kotlin、Jetpack Compose、Material 3、Lato；PC：.NET 10、WPF、自绘窗口与控件 |
| 播放 | Media3 ExoPlayer，含 HLS；PC 端 NAudio / WASAPI |
| 数据 | Hilt、Room、DataStore、Navigation、Coil；PC 端 JSON 状态存储 |
| 系统 | 手机最低 Android 8.0（API 26）、编译 SDK 35；桌面 Windows 10+，自包含 .NET 10 |

## 构建

需要 JDK 17 和 Android SDK 35。用 Android Studio 打开工程后，Studio 会生成本机的 `local.properties`，这个文件不要提交。

```bat
git clone https://github.com/LiuSong0413/yelv.git
cd yelv
gradlew.bat :app:assembleDebug
```

macOS 和 Linux 把最后一行换成 `./gradlew :app:assembleDebug`。

正式包：`gradlew.bat :app:assembleRelease`。release 沿用 debug 签名（个人 sideload 约定），
任何机器都能直接出包，覆盖安装不丢数据。

调试包在 `app/build/outputs/apk/debug/`。依赖先走阿里云镜像，失败后再用 Google 与 Maven Central。Gradle 发行包从腾讯云镜像下载。

## 许可

代码以 [MIT 许可证](LICENSE) 发布。第三方库、封面、歌词和在线音频不在此许可之内。

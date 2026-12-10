# 夜律

Android 本地音乐播放器。扫描本机曲库，带歌词、均衡器、播放队列和睡眠定时，并接入若干可以合法收听的在线源。界面是深色 Material 3，当前版本 **1.11**。

应用内数据只留在本机：播放记录、歌单、设置都存在本地，不上传账号。

## 界面

夜律 1.11 在真机上的界面。封面和曲目属于各自权利人。

<p>
  <img src="docs/screenshots/home.png" width="180" alt="首页" />
  <img src="docs/screenshots/player.png" width="180" alt="正在播放" />
  <img src="docs/screenshots/library.png" width="180" alt="媒体库" />
</p>
<p>
  <img src="docs/screenshots/albums.png" width="180" alt="专辑" />
  <img src="docs/screenshots/discover.png" width="180" alt="发现" />
  <img src="docs/screenshots/settings.png" width="180" alt="设置" />
</p>

## 功能

- 扫描本机音乐，按专辑、艺人、文件夹浏览，支持搜索、收藏、自建歌单和听歌排行
- 播放队列、切歌淡入淡出、均衡器、睡眠定时、封面取色
- 读取同目录或指定目录下的 `.lrc` 歌词
- 蓝牙耳机电量（设备需上报）和耳机连接后续播
- 发现页在线源：
  - [Internet Archive](https://archive.org) 馆藏（现场录音、CC 厂牌、公共领域 78 转等）
  - [ccMixter](http://ccmixter.org)
  - [SomaFM](https://somafm.com) 电台
  - 国内公开直播流
  - [Jamendo](https://dev.jamendo.com)：需要在「设置 → 在线」填入自己的 client id

在线音频仍属于各来源方，并受其各自许可约束。本仓库不包含任何曲目文件。

## 技术栈

- Kotlin、Jetpack Compose、Material 3
- Media3 ExoPlayer（含 HLS）
- Hilt、Room、DataStore、Navigation、Coil
- 最低 Android 8.0（API 26），编译 SDK 35

## 构建

需要 JDK 17 和 Android SDK 35。用 Android Studio 打开工程即可；Studio 会生成 `local.properties`（其中是本机 SDK 路径），这个文件不要提交。

命令行：

```bat
gradlew.bat :app:assembleDebug
```

```bash
./gradlew :app:assembleDebug
```

调试包在 `app/build/outputs/apk/debug/`。依赖仓库优先走阿里云镜像，解析失败时回退到 Google 与 Maven Central。Gradle 发行包从腾讯云镜像下载。

## 许可

本仓库代码以 [MIT 许可证](LICENSE) 发布。第三方库、封面、歌词和在线音频不在此许可之内。

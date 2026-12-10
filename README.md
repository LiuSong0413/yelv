<div align="center">

<img src="docs/icon.png" width="220" alt="夜律">

# 夜律

深色界面的 Android 本地音乐播放器。当前版本 1.13。

[![MIT](https://img.shields.io/badge/license-MIT-1DB954)](LICENSE)
[![Android](https://img.shields.io/badge/Android-8.0+-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Compose](https://img.shields.io/badge/Compose-Material%203-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)

播放记录、歌单和设置只保存在本机。

</div>

## 界面

夜律 1.13 在真机上的界面。封面和曲目属于各自权利人。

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

## 功能

| 功能 | 说明 |
| --- | --- |
| 曲库 | 扫描本机音乐，按专辑、艺人、文件夹浏览。支持搜索、收藏、自建歌单和听歌排行。 |
| 播放 | 播放队列、切歌淡入淡出、均衡器、睡眠定时、封面取色。读取同目录或指定目录下的 `.lrc` 歌词。 |
| 设备 | 蓝牙耳机电量（设备需上报电量），耳机连接后可以继续播放。 |

## 在线源

在线音频属于各来源方，受其各自许可约束。本仓库不包含曲目文件。

| 来源 | 内容 |
| --- | --- |
| [Internet Archive](https://archive.org) | 现场录音、CC 厂牌、公共领域 78 转等馆藏 |
| [ccMixter](http://ccmixter.org) | CC 授权曲目，可搜索、可播放 |
| [SomaFM](https://somafm.com) | 网络电台 |
| 国内公开直播流 | 公开直播地址 |
| [Jamendo](https://dev.jamendo.com) | 在「设置 → 在线」填入自己的 client id 后使用 |

## 技术栈

| 模块 | 内容 |
| --- | --- |
| 界面 | Kotlin、Jetpack Compose、Material 3 |
| 播放 | Media3 ExoPlayer，含 HLS |
| 数据 | Hilt、Room、DataStore、Navigation、Coil |
| 系统 | 最低 Android 8.0（API 26），编译 SDK 35 |

## 构建

需要 JDK 17 和 Android SDK 35。用 Android Studio 打开工程后，Studio 会生成本机的 `local.properties`，这个文件不要提交。

```bat
git clone https://github.com/LiuSong0413/yelv.git
cd yelv
gradlew.bat :app:assembleDebug
```

macOS 和 Linux 把最后一行换成 `./gradlew :app:assembleDebug`。

调试包在 `app/build/outputs/apk/debug/`。依赖先走阿里云镜像，失败后再用 Google 与 Maven Central。Gradle 发行包从腾讯云镜像下载。

## 许可

代码以 [MIT 许可证](LICENSE) 发布。第三方库、封面、歌词和在线音频不在此许可之内。

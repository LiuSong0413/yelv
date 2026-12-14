# 共用音乐库

这是电脑和手机共用的音乐目录：音频、歌词、封面、歌手头像、`.info.json` 边车，以及两端的用户数据。

不要把这些音频或个人数据提交到 Git。仓库只保留这份说明。

电脑路径：`D:\MusicApp\MusicFile`  
手机路径：`/sdcard/Music/MusicFile`

```
MusicFile/
  music/      所有音频
  lyrics/     .lrc 歌词（<歌曲>.zh.lrc 是翻译）
  covers/     单曲封面
  artists/    艺人头像
  info/       每首歌的 .info.json
  playlists/  导出的 .m3u8
  user/       收藏、歌单、听歌记录与可同步设置
```

两端有增删后，在项目根目录运行：

```bat
powershell -ExecutionPolicy Bypass -File scripts\sync-music.ps1
```

手机需要用数据线连上并打开 USB 调试。

脚本做两件事：

- 音频与边车文件按内容补全，电脑端内容优先，手机只补电脑没有的文件；
- `user/<用户>/profile.json` 双向合并：收藏、不喜欢、歌单、听歌记录与可同步设置逐条取时间戳更新的版本，
  合并结果同时写回电脑和手机。数据格式见 [docs/sync.md](../docs/sync.md)。

`scripts/removed-files.txt` 是删除清单：整理曲库时从 `MusicFile` 移走的文件写进这里（每行一个相对路径），
下次同步会先在电脑和手机上一起删掉，避免被手机端旧文件补回来；全部同步成功后清单自动清空。

`info/<歌曲>.info.json` 里可选写 `"albumGroup"`：同名但不同发行版的专辑（例如两首单曲都叫 Orion）
用不同的 `albumGroup` 区分；不写时两端都按归一化后的专辑标题归并（忽略末尾 `(Explicit)`、合并空白）。
多艺人标签（`、`、`,`、`/`、`&`、` x `、` _ ` 等）在两端显示与归类时都会拆开，像 Above & Beyond、
Dok & Martin、R!N/Gemie 这类名字本身带分隔符的会保留原样。

Android 端写 `user/` 需要「所有文件访问」权限；没有权限时仍能读取，改动只留在手机本地。
「清空最近播放 / 搜索历史」暂不同步删除，下一次合并可能被另一端的旧数据带回。

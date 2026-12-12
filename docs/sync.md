# 两端共享数据（听歌记录 / 歌单 / 收藏 / 设置）

手机和电脑除了同步音频与边车文件，也同步用户数据。用户数据统一放在共用目录里，
两端读取同一份文件，冲突按「每条记录取最新」合并，任何一端都不会因为同步丢失另一端的改动。

## 位置

```
MusicFile/
  user/
    <user>/profile.json     # 一个用户一份
```

`<user>` 取设置里的用户 ID（`userId`）：去掉空白后用于目录名；为空时用 `default`。
用户 ID 只作为目录名，不写进同步内容之外的身份字段。

## 结构

```json
{
  "version": 1,
  "updatedAt": 1797087503909,
  "favorites": [
    { "key": "music/Chicane - Saltwater.mp3", "on": true, "at": 1797086137625 }
  ],
  "dislikes": [
    { "key": "music/xxx.mp3", "on": false, "at": 1797086137999 }
  ],
  "recent": [
    { "key": "music/xxx.mp3", "at": 1797087503909, "count": 7 }
  ],
  "history": [
    { "id": "h-1797085616125-b6a1", "key": "music/xxx.mp3", "at": 1797085616125, "listenMs": 10235 }
  ],
  "playlists": [
    {
      "id": "8d0f8f1e-2d0d-4c2a-9a1e-7f3a3a3a3a3a",
      "name": "深夜循环",
      "createdAt": 1797087000000,
      "updatedAt": 1797087100000,
      "deleted": false,
      "songs": [
        { "key": "music/xxx.mp3", "addedAt": 1797087000000 }
      ]
    }
  ],
  "settings": {
    "accentIndex": { "v": 0, "at": 1797087000000 },
    "blurCover": { "v": false, "at": 1797087000000 }
  },
  "searchHistory": [
    { "v": "chicane", "at": 1797087000000 }
  ]
}
```

字段约定：

- `key`：歌曲在 `MusicFile` 下的相对路径，统一使用 `/` 分隔。不在 `MusicFile` 里的歌曲不写进共享文件（只留在本机）。
- `at` / `updatedAt`：毫秒时间戳；合并时**每条记录取 `at` 更大的那份**。
- 收藏 / 不喜欢使用 `on` 布尔值做墓碑：`on: false` 表示「取消」，其 `at` 参与比较，用来把删除动作同步到另一端。
- `history` 按 `id` 去重取并集（两台设备各自的收听记录都保留）；`id` 由 `"h-" + at + "-" + 随机短串` 生成。
- `recent` 按 key 取 `at` 更新的一条；`count` 采用该条的数值（不跨端相加）。
- `playlists` 按 `id` 合并：`updatedAt` 大的整份生效；`deleted: true` 作为删除墓碑。
- `settings` 按字段合并，每个字段独立取 `at` 大的值；只同步与设备无关的设置，见下。

### 同步的设置字段

两端都同步、**两端都会应用**：`accentIndex`、`blurCover`、`minDurationSec`、`minSizeKb`。

两端都保存、手机端应用：`sortOrder`、`crossfadeSec`、`eqEnabled`、`eqPreset`、`eqBands`、`bassStrength`、
`autoResumeBt`、`jamendoClientId`、`auddToken`。电脑端暂时没有对应的界面，但合并时会原样保留这些字段，不会被电脑端写丢。

不同步（随设备变化，或属于身份）：桌面 `root`、`volume`；手机 `sidecarDir`、`scanFolders`、`userId`、`avatarIndex`、`session`。

## 合并规则

1. 读取远端 `profile.json` 与本机数据；
2. 按上面的规则生成合并结果；
3. 用合并结果更新本机（数据库 / 状态文件），再原子写回 `profile.json`；
4. 内容没有变化时不写文件。

时间戳来源：

- 收藏 / 不喜欢：记录添加或取消的时间；
- 最近播放：最近一次播放时间；
- 听歌记录：每次播放的 `at` 和该次累计的 `listenMs`；
- 歌单：创建、改名、增删歌曲、排序都会更新 `updatedAt`；
- 设置：每次修改该字段时更新其 `at`；从远端导入的字段不算本机修改。

### 合并细节（两端与 `scripts/merge-user-profile.py` 保持一致）

两端在同一毫秒改同一项、或同一条记录出现多次时的取舍：

- 收藏 / 不喜欢：`at` 相同时 `on: false`（取消）优先，保证删除动作能传过去；
- `recent`：`at` 相同时取 `count` 大的那条；
- `history`：同一个 `id` 出现多次时 `listenMs` 取较大值（同一次播放在两端各自累计时不重复相加）、
  `at` 取较大值；
- `settings`：`at` 相同时取值的 JSON 字典序小的一份（结果确定，两端不会来回改）；
- `playlists`：`updatedAt` 相同时删除墓碑优先，否则保留电脑端那份；
- `searchHistory`：按 `v` 合并，每个值取 `at` 大的，按 `at` 倒序；没有该字段时不凭空创建；
- 未知的顶层字段：有就原样保留，电脑端不会因为重写 profile 丢掉手机新加的字段；
- 顶层 `updatedAt`：取两个输入的最大值。

输出保持稳定的数组顺序（收藏 / 不喜欢按 `key`、`recent` / `history` 按 `at` 倒序、
歌单按 `createdAt` 倒序），已经一致的文件不会被改写。同一个播放事件（`history` 的 `id`）
只由产生它的那次播放生成；`listenMs` 累积值以较大者为准。

## 电脑与手机之间

`scripts/sync-music.ps1` 负责把 `MusicFile/user/` 与音频一样双向同步：

1. 把手机 `MusicFile/user/` 拉到电脑临时目录；
2. 用 `scripts/merge-user-profile.py` 把电脑与手机的同名 profile 合并（规则同上）；
3. 合并结果写回电脑 `MusicFile/user/`，再推送同名文件到手机；
4. 手机下次启动（或退出前台后的定时刷新）读取合并后的文件并按新数据更新本机数据库。

`user/` **不参与**音频 / 边车那种「电脑内容优先、缺什么补什么」的逐文件同步，也不能被
`reorganize-music.ps1` / `device-migrate.sh` 当成普通 json 挪进 `info/`（两端脚本都已排除）。
手机没有 `user/` 目录时会创建；电脑端还没有某个用户的目录时，合并结果会先写到电脑再推给手机。

合并脚本可以重复执行：对已经一致的 profile 不产生变化，也不会把旧时间戳写回去。

## 电脑端入口

设置页「两端同步」卡片提供：设备检测（`adb devices`，显示已连接设备）、立即同步、取消、
以及实时日志窗口。同步命令以 UTF-8 逐行读取脚本的 stdout/stderr；adb 的传输进度写在
stderr，不算错误；失败时取第一条非传输进度的 stderr 作为原因展示。

也可以不开界面直接跑：`YelvDesktop.exe --sync`，结果与完整日志写到
`%TEMP%\yelv-sync-cli.log` 后退出；`--settings` 启动时直接落在设置页。

注意：`scripts/*.ps1` 含中文，必须保存为 **UTF-8 with BOM**，否则 Windows PowerShell 5.1
按 ANSI 读取会在解析阶段报错（表现为同步失败且没有输出）。

## 排障记录

- 两端用户 ID 不一致（例如手机「东东」、电脑留空 default）时，各自写各自的目录，看起来像
  「没同步」。设置页的用户 ID 必须两端一致；换 ID 前先把旧目录的 profile 合并进新目录
  （`python scripts/merge-user-profile.py 旧/新 ...`），否则旧记录会留在旧身份里。
- Windows 上 `adb pull <目录>` 会用本地码页转换远端中文名，报 `Illegal byte sequence`。
  同步脚本因此先用 UTF-8 的 `find` 清单再逐文件 pull 到显式本地路径；新增拉取逻辑时照此办理。
- `run-as com.musicapp` 的 SELinux 上下文写不了 /sdcard（Permission denied），但这不代表应用
  本体没有权限；判断写入权限要看应用自己的日志（SharedProfileSync 的 wrote/failed）。
- 早期 adb 整目录传输曾把个别文件名转码转坏（如「硯」变「蟲」），在 profile 里留下两端都
  不存在的路径键，表现为「差几条记录永远合不拢」。清理办法：把 profile 里 basename 不在
  两端 music/ 目录并集里的 recent/history 条目删掉再同步。逐文件 pull/push 修复后不会再产生。
- 手机 Room 里指向已消失 MediaStore id 的收藏/记录导不出也显示不出，会让两端计数不同；
  `IdentityStore.purgeOrphans` 在每次扫描后清理，且同时要求「不在 MediaStore 也不在本次曲库」
  才删，避免扫描中途的不完整视图误删。
- 不在 MusicFile 里的播放（电台/在线流）按约定只留本机，不进 profile；因此两端「听歌记录」
  次数可能相差本机在线收听的那几条，属预期。

## 已知限制

- 「清空最近播放」与「清空搜索历史」目前没有墓碑：清空后另一端仍持有旧记录时，下一次合并会把它们带回来。
  要彻底解决需要在 `recent` / `searchHistory` 里增加删除时间或在合并规则里加 prune 策略。
- Android 端写入 `MusicFile/user/` 需要「所有文件访问」权限（MANAGE_EXTERNAL_STORAGE）。没有权限时仍能读取，
  本机改动只会留在本地数据库，等拿到权限后再写回。
- 听歌记录按条累积，暂未做数量或时间窗口上限；记录很多时 profile.json 会变大，但合并逻辑是按条处理，不影响正确性。
- 用户目录名两端采用同一套规则：ID 先 `trim`，把 `\/:*?"<>|`、换行与制表符替换成 `_`，去掉首尾 `.`，
  仍为空则用 `default`，最长 64 个字符。

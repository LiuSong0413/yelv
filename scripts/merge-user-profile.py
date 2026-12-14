#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""按 docs/sync.md 合并两端共享用户数据（profile.json）。

用法：
    python merge-user-profile.py <电脑 profile> <手机 profile> [--out <输出文件>]
                                   [--prune-missing <MusicFile 根目录>]

规则（与 desktop/YelvDesktop/StateStore.cs 保持一致）：
- favorites / dislikes：按 key 取 at 更大的 `on` 状态；同毫秒时取消（on=false）优先。
- recent：按 key 取 at 更大的那条（count 采用该条的数值，不跨端相加）；
  同毫秒时取 count 大的。
- history：按 id 取并集；同一 id 的 listenMs 取较大值（避免重复计数）。
- playlists：按 id（uuid）合并，updatedAt 大的整份生效；deleted 是删除墓碑；
  同 updatedAt 时以删除墓碑优先，否则保留第一个输入（电脑）。
- settings：每个字段独立取 at 大的值；同毫秒取 JSON 字典序小的值（两端一致）。
- searchHistory 与其它未知顶层字段：searchHistory 按 v 合并取 at 大的；其余未知字段
  第一个输入里有就保留第一个输入的值。
- 顶层 updatedAt 取两个输入的最大值。
- 给了 --prune-missing 时，合并完成后再删掉 favorites / dislikes / recent / history 与
  playlists[].songs 中 key 指向的本地文件已经不存在的条目（key 是 MusicFile 下的相对路径）。
  URL、绝对路径或其它非本地路径形式的 key 原样保留；不传该参数时行为完全不变。
  顶层 updatedAt 仍取两个输入的最大值，不额外抬高：内容变化由 --out 的字节比较和
  sync-music.ps1 的 Files-Equal 判断触发写回/推送，不会让两端来回改写。

输出：
- 如果合并结果在语义上等于第一个输入（电脑已经是超集），原样输出第一个输入的内容，
  保证对已一致的 profile 重复执行不会改变文件；
- 否则输出规范化的合并结果（UTF-8 无 BOM，2 空格缩进）。
- 给了 --out 时原子写入（临时文件 + os.replace），内容没变化不写。

退出码：0 成功；1 参数错误；2 输入 JSON 无法解析；3 两个输入都不存在；
        4 --prune-missing 指定的 MusicFile 根目录不存在或不是目录。
"""

import json
import os
import sys
import tempfile

KNOWN_KEYS = (
    "version",
    "updatedAt",
    "favorites",
    "dislikes",
    "recent",
    "history",
    "playlists",
    "settings",
    "searchHistory",
)


def _as_int(value):
    try:
        return int(value)
    except (TypeError, ValueError):
        return 0


def read_profile(path):
    """返回 (dict 或 None, 原始字节或 None)。文件不存在返回 (None, None)。"""
    if not path or not os.path.isfile(path):
        return None, None
    with open(path, "rb") as handle:
        raw = handle.read()
    if not raw.strip():
        return None, raw
    text = raw.decode("utf-8-sig")
    try:
        data = json.loads(text)
    except Exception as error:  # noqa: BLE001 - 明确报告哪个文件坏了
        raise ValueError("无法解析 %s：%s" % (path, error))
    if not isinstance(data, dict):
        raise ValueError("无法解析 %s：顶层不是 JSON 对象" % path)
    return data, raw


def _flag_entries(source):
    result = {}
    for item in source or []:
        if not isinstance(item, dict):
            continue
        key = item.get("key")
        if not isinstance(key, str) or not key:
            continue
        entry = {
            "key": key,
            "on": bool(item.get("on", True)),
            "at": _as_int(item.get("at")),
        }
        current = result.get(key)
        if current is None:
            result[key] = entry
        elif entry["at"] > current["at"] or (
            entry["at"] == current["at"] and not entry["on"] and current["on"]
        ):
            result[key] = entry
    return sorted(result.values(), key=lambda entry: entry["key"])


def _recent_entries(source):
    result = {}
    for item in source or []:
        if not isinstance(item, dict):
            continue
        key = item.get("key")
        if not isinstance(key, str) or not key:
            continue
        entry = {
            "key": key,
            "at": _as_int(item.get("at")),
            "count": _as_int(item.get("count")),
        }
        current = result.get(key)
        if current is None:
            result[key] = entry
        elif entry["at"] > current["at"] or (
            entry["at"] == current["at"] and entry["count"] > current["count"]
        ):
            result[key] = entry
    return sorted(result.values(), key=lambda entry: (-entry["at"], entry["key"]))


def _history_rows(source):
    result = {}
    for item in source or []:
        if not isinstance(item, dict):
            continue
        key = item.get("key")
        if not isinstance(key, str) or not key:
            continue
        at = _as_int(item.get("at"))
        row = {
            "id": item.get("id") if isinstance(item.get("id"), str) and item.get("id") else None,
            "key": key,
            "at": at,
            "listenMs": _as_int(item.get("listenMs")),
        }
        if not row["id"]:
            # 没有 id 的旧数据：用 key/at/listenMs 组合出一个稳定 id，便于去重。
            row["id"] = "auto-%s-%d-%d" % (key, at, row["listenMs"])
        current = result.get(row["id"])
        if current is None:
            result[row["id"]] = row
            continue
        if row["listenMs"] > current["listenMs"]:
            current["listenMs"] = row["listenMs"]
        if row["at"] > current["at"]:
            current["at"] = row["at"]
    return sorted(result.values(), key=lambda row: (-row["at"], row["id"]))


def _playlist_songs(source):
    songs = []
    seen = set()
    for item in source or []:
        if isinstance(item, str):
            key, added_at = item, 0
        elif isinstance(item, dict):
            key = item.get("key")
            added_at = _as_int(item.get("addedAt"))
        else:
            continue
        if not isinstance(key, str) or not key or key in seen:
            continue
        seen.add(key)
        songs.append({"key": key, "addedAt": added_at})
    return songs


def _playlists(source):
    result = {}
    for item in source or []:
        if not isinstance(item, dict):
            continue
        playlist_id = item.get("id")
        if not isinstance(playlist_id, str) or not playlist_id:
            continue
        playlist = {
            "id": playlist_id,
            "name": item.get("name") if isinstance(item.get("name"), str) else "",
            "createdAt": _as_int(item.get("createdAt")),
            "updatedAt": _as_int(item.get("updatedAt")),
            "deleted": bool(item.get("deleted", False)),
            "songs": _playlist_songs(item.get("songs")),
        }
        current = result.get(playlist_id)
        if current is None:
            result[playlist_id] = playlist
        elif playlist["updatedAt"] > current["updatedAt"] or (
            playlist["updatedAt"] == current["updatedAt"]
            and playlist["deleted"]
            and not current["deleted"]
        ):
            result[playlist_id] = playlist
    return sorted(result.values(), key=lambda playlist: (-playlist["createdAt"], playlist["id"]))


def _setting_entries(source):
    result = {}
    if not isinstance(source, dict):
        return result
    for name, item in source.items():
        if isinstance(item, dict) and "v" in item:
            result[name] = {"v": item.get("v"), "at": _as_int(item.get("at"))}
        else:
            result[name] = {"v": item, "at": 0}
    return result


def _settings(*sources):
    result = {}
    for source in sources:
        for name, entry in _setting_entries(source).items():
            current = result.get(name)
            if current is None:
                result[name] = entry
                continue
            if entry["at"] > current["at"]:
                result[name] = entry
            elif entry["at"] == current["at"]:
                # 同毫秒：值小的一方胜出，和 StateStore.cs 的取舍一致。
                if _value_text(entry["v"]) < _value_text(current["v"]):
                    result[name] = entry
    return {name: result[name] for name in sorted(result)}


def _value_text(value):
    return json.dumps(value, ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def _search_history(*sources):
    result = {}
    for source in sources:
        if not isinstance(source, list):
            continue
        for item in source:
            if not isinstance(item, dict):
                continue
            value = item.get("v")
            if not isinstance(value, str) or not value:
                continue
            at = _as_int(item.get("at"))
            current = result.get(value)
            if current is None or at > current["at"]:
                result[value] = {"v": value, "at": at}
    if not result:
        return []
    return sorted(result.values(), key=lambda entry: (-entry["at"], entry["v"]))


def merge(a, b):
    a = a or {}
    b = b or {}
    merged = {
        "version": 1,
        "updatedAt": max(_as_int(a.get("updatedAt")), _as_int(b.get("updatedAt"))),
        "favorites": _flag_entries(list(a.get("favorites") or []) + list(b.get("favorites") or [])),
        "dislikes": _flag_entries(list(a.get("dislikes") or []) + list(b.get("dislikes") or [])),
        "recent": _recent_entries(list(a.get("recent") or []) + list(b.get("recent") or [])),
        "history": _history_rows(list(a.get("history") or []) + list(b.get("history") or [])),
        "playlists": _playlists(list(a.get("playlists") or []) + list(b.get("playlists") or [])),
        "settings": _settings(a.get("settings"), b.get("settings")),
    }
    if "searchHistory" in a or "searchHistory" in b:
        merged["searchHistory"] = _search_history(a.get("searchHistory"), b.get("searchHistory"))
    for key in a:
        if key in KNOWN_KEYS or key in merged:
            continue
        merged[key] = a[key]
    for key in b:
        if key in KNOWN_KEYS or key in merged:
            continue
        merged[key] = b[key]
    return merged


def _local_path_for_key(root, key):
    """key 是 MusicFile 下的本地相对路径时返回绝对路径，否则返回 None（保留该 key）。

    共享 profile 里的 key 约定是相对 MusicFile、用 / 分隔的路径（见 docs/sync.md）。
    URL、带 scheme 的 key（如 radio:xxx）、绝对路径、盘符路径、含 . / .. 或空段的
    key 都不算本地路径，原样保留，避免误删或把 key 当路径解析到 MusicFile 之外。
    """
    if not isinstance(key, str):
        return None
    value = key.strip()
    if not value:
        return None
    if ":" in value or value.startswith(("/", "\\")):
        return None
    parts = value.replace("\\", "/").split("/")
    if any(part in ("", ".", "..") for part in parts):
        return None
    candidate = os.path.normpath(os.path.join(root, *parts))
    try:
        if os.path.commonpath([root, candidate]) != root:
            return None
    except ValueError:
        return None
    return candidate


def _key_is_missing(root, entry):
    if not isinstance(entry, dict):
        return False
    key = entry.get("key")
    if not isinstance(key, str) or not key.strip():
        return False
    path = _local_path_for_key(root, key)
    if path is None:
        return False
    return not os.path.isfile(path)


def prune_missing(merged, root):
    """删除 key 指向的本地文件已不存在的条目；保持原有数组顺序与其余语义不变。"""
    root = os.path.normpath(os.path.abspath(root))
    for name in ("favorites", "dislikes", "recent", "history"):
        entries = merged.get(name)
        if isinstance(entries, list):
            merged[name] = [entry for entry in entries if not _key_is_missing(root, entry)]
    playlists = merged.get("playlists")
    if isinstance(playlists, list):
        pruned = []
        for playlist in playlists:
            if isinstance(playlist, dict) and isinstance(playlist.get("songs"), list):
                songs = [song for song in playlist["songs"] if not _key_is_missing(root, song)]
                if len(songs) != len(playlist["songs"]):
                    playlist = dict(playlist)
                    playlist["songs"] = songs
            pruned.append(playlist)
        merged["playlists"] = pruned
    return merged


def semantic_text(data):
    """规范化的语义表示，用来判断两个 profile 内容是否等价。"""
    return json.dumps(merge(data, {}), ensure_ascii=False, sort_keys=True, separators=(",", ":"))


def render(data):
    return json.dumps(data, ensure_ascii=False, indent=2) + "\n"


def write_atomic(path, data):
    directory = os.path.dirname(os.path.abspath(path))
    os.makedirs(directory, exist_ok=True)
    handle, temp = tempfile.mkstemp(prefix=".merge-", suffix=".tmp", dir=directory)
    try:
        with os.fdopen(handle, "wb") as stream:
            stream.write(data)
        os.replace(temp, path)
    except Exception:
        try:
            os.unlink(temp)
        except OSError:
            pass
        raise


def main(argv):
    if len(argv) < 3:
        sys.stderr.write(
            "用法: python merge-user-profile.py <电脑 profile> <手机 profile> [--out <文件>] "
            "[--prune-missing <MusicFile根目录>]\n"
        )
        return 1
    path_a, path_b = argv[1], argv[2]
    out_path = None
    prune_root = None
    index = 3
    while index < len(argv):
        option = argv[index]
        if option == "--out" and index + 1 < len(argv):
            out_path = argv[index + 1]
        elif option == "--prune-missing" and index + 1 < len(argv):
            prune_root = argv[index + 1]
        else:
            sys.stderr.write("无法识别的参数：%s\n" % " ".join(argv[index:]))
            return 1
        index += 2

    if prune_root is not None and not os.path.isdir(prune_root):
        sys.stderr.write("--prune-missing 指定的 MusicFile 根目录不存在或不是目录：%s\n" % prune_root)
        return 4

    try:
        data_a, raw_a = read_profile(path_a)
        data_b, raw_b = read_profile(path_b)
    except ValueError as error:
        sys.stderr.write(str(error) + "\n")
        return 2

    if data_a is None and data_b is None:
        sys.stderr.write("两个 profile 都不存在：%s / %s\n" % (path_a, path_b))
        return 3

    merged = merge(data_a, data_b)
    if prune_root is not None:
        prune_missing(merged, prune_root)
    merged_semantic = semantic_text(merged)

    if data_a is not None and semantic_text(data_a) == merged_semantic:
        payload = raw_a
        if payload is None:
            payload = render(merged).encode("utf-8")
    elif data_b is not None and semantic_text(data_b) == merged_semantic:
        payload = raw_b
        if payload is None:
            payload = render(merged).encode("utf-8")
    else:
        payload = render(merged).encode("utf-8")

    if out_path:
        if os.path.isfile(out_path):
            with open(out_path, "rb") as handle:
                if handle.read() == payload:
                    return 0
        write_atomic(out_path, payload)
        return 0

    sys.stdout.buffer.write(payload)
    sys.stdout.buffer.flush()
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))

#!/system/bin/sh
# Mirrors scripts/reorganize-music.ps1 on the device: one music/ folder plus typed
# sidecar folders. Renames only, so nothing is copied or dropped.
ROOT="$1"
if [ -z "$ROOT" ]; then
  echo "用法: device-migrate.sh <音乐库路径>"
  exit 1
fi

mkdir -p "$ROOT/music" "$ROOT/lyrics" "$ROOT/covers" "$ROOT/artists" "$ROOT/info" "$ROOT/playlists"

LIST=/data/local/tmp/musicfile-list.txt
find "$ROOT" -type f > "$LIST"
moved=0
while read -r f; do
  [ -f "$f" ] || continue
  if [ ! -s "$f" ]; then rm -f "$f"; continue; fi
  d=$(dirname "$f")
  b=$(basename "$f")
  case "$d" in
    "$ROOT/music"|"$ROOT/lyrics"|"$ROOT/covers"|"$ROOT/artists"|"$ROOT/info"|"$ROOT/playlists") continue ;;
    # 共享用户数据（user/<user>/profile.json）由 sync-music.ps1 单独合并，不参与结构迁移。
    "$ROOT/user"|"$ROOT/user/"*) continue ;;
  esac
  [ "$b" = "README.md" ] && continue
  ext=${b##*.}
  dest=""
  case "$ext" in
    mp3|m4a|flac|aac|ogg|oga|opus|wav|wma|aiff|aif|dsf|dff|ape|mpc|ncm|mka|m4b) dest="$ROOT/music" ;;
    lrc) dest="$ROOT/lyrics" ;;
    json) dest="$ROOT/info" ;;
    jpg|jpeg|png|webp|gif|bmp)
      if [ "$(basename "$d")" = "artists" ]; then dest="$ROOT/artists"; else dest="$ROOT/covers"; fi ;;
    m3u|m3u8) dest="$ROOT/playlists" ;;
  esac
  [ -n "$dest" ] || continue
  t="$dest/$b"
  if [ -e "$t" ]; then
    if cmp -s "$t" "$f"; then rm -f "$f"; continue; fi
    stem=${b%.*}
    suffix=".${b##*.}"
    i=2
    while [ -e "$dest/$stem ($i)$suffix" ]; do i=$((i + 1)); done
    t="$dest/$stem ($i)$suffix"
  fi
  mv "$f" "$t" && moved=$((moved + 1))
done < "$LIST"
rm -f "$LIST"

for pass in 1 2 3; do
  find "$ROOT" -mindepth 1 -type d -empty -delete 2>/dev/null
done

echo "手机音乐库已统一：移动 $moved 个文件到 $ROOT"

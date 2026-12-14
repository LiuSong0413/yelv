#!/system/bin/sh
# Mirrors scripts/reorganize-music.ps1 on the device: one music/ folder plus typed
# sidecar folders. Renames only, so nothing is copied or dropped.
# Files already in those folders are not visited. Walking every file and spawning
# basename/dirname for each one took tens of seconds once the library grew.
ROOT="$1"
if [ -z "$ROOT" ]; then
  echo "用法: device-migrate.sh <音乐库路径>"
  exit 1
fi

mkdir -p "$ROOT/music" "$ROOT/lyrics" "$ROOT/covers" "$ROOT/artists" "$ROOT/info" "$ROOT/playlists" >/dev/null

find "$ROOT" -type f -empty \
  ! -path "$ROOT/user/*" ! -path "$ROOT/.yelv-sync/*" \
  -delete 2>/dev/null

LIST=/data/local/tmp/musicfile-list.txt
: > "$LIST"
# Nested files (music/album/song.mp3 and anything left in old folders).
find "$ROOT" -mindepth 3 -type f \
  ! -path "$ROOT/user/*" ! -path "$ROOT/.yelv-sync/*" >> "$LIST"
# A direct child of some other folder (not music/ lyrics/ ...).
find "$ROOT" -mindepth 2 -maxdepth 2 -type f \
  ! -path "$ROOT/music/*" \
  ! -path "$ROOT/lyrics/*" \
  ! -path "$ROOT/covers/*" \
  ! -path "$ROOT/artists/*" \
  ! -path "$ROOT/info/*" \
  ! -path "$ROOT/playlists/*" \
  ! -path "$ROOT/user/*" \
  ! -path "$ROOT/.yelv-sync/*" >> "$LIST"

moved=0
while IFS= read -r f; do
  [ -n "$f" ] && [ -f "$f" ] || continue
  [ -s "$f" ] || { rm -f "$f"; continue; }
  d=${f%/*}
  b=${f##*/}
  case "$d" in
    "$ROOT/music"|"$ROOT/lyrics"|"$ROOT/covers"|"$ROOT/artists"|"$ROOT/info"|"$ROOT/playlists") continue ;;
    "$ROOT/user"|"$ROOT/user/"*) continue ;;
    "$ROOT/.yelv-sync"|"$ROOT/.yelv-sync/"*) continue ;;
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
  find "$ROOT" -mindepth 1 -type d -empty \
    ! -path "$ROOT/user" ! -path "$ROOT/user/*" \
    ! -path "$ROOT/.yelv-sync" ! -path "$ROOT/.yelv-sync/*" \
    -delete 2>/dev/null
done

echo "手机音乐库已统一：移动 $moved 个文件到 $ROOT"

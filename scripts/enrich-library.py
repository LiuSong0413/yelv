"""Fills the shared library's gaps: missing lyrics, Chinese translations, and
artist portraits, then normalises every .lrc it touches.

Sources: lrclib (lyrics + any stored translation), NetEase Cloud Music (lyrics,
`tlyric` translations, artist photos), TheAudioDB (artist portraits), and finally
iTunes album artwork as an artist-picture stand-in.

    python scripts/enrich-library.py --dry-run
    python scripts/enrich-library.py

Writes MusicFile/lyrics/<base>.lrc, MusicFile/lyrics/<base>.zh.lrc and
MusicFile/artists/<name>.jpg. Run scripts/sync-music.ps1 afterwards.
"""
import argparse
import io
import json
import os
import re
import sys
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "MusicFile")
MUSIC, LYRICS, ARTISTS, INFO = (os.path.join(ROOT, d) for d in ("music", "lyrics", "artists", "info"))
UA = {"User-Agent": "MusicApp/1.14 (library enrichment)"}
# NetEase answers POST /api/search/get but returns nothing for the GET variant.
NE_HEADERS = dict(UA, Referer="https://music.163.com/", **{"Content-Type": "application/x-www-form-urlencoded"})
TIME_TAG = re.compile(r"\[(\d{1,2}):(\d{1,2})(?:[.:](\d{1,3}))?]")
WORD_TAG = re.compile(r"<\d{1,2}:\d{1,2}(?:[.:]\d{1,3})?>")
OFFSET_TAG = re.compile(r"\[offset:\s*(-?\d+)\s*]")
BAD_CHARS = re.compile(r'[\\/:*?"<>|]')


def http(url, data=None, timeout=25, tries=3, headers=None):
    for attempt in range(tries):
        try:
            req = urllib.request.Request(url, data=data, headers=headers or UA)
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return r.read()
        except Exception:
            if attempt == tries - 1:
                raise
            time.sleep(1.2 * (attempt + 1))


def http_json(url, **kw):
    return json.loads(http(url, **kw).decode("utf-8", "replace"))


def ne_search(term, kind, limit=8):
    body = urllib.parse.urlencode({"s": term, "type": kind, "limit": limit, "offset": 0}).encode()
    return http_json("https://music.163.com/api/search/get", data=body, headers=NE_HEADERS, timeout=20)


def clean_name(name):
    return BAD_CHARS.sub("", name).strip() or "unknown"


def load_info(base):
    p = os.path.join(INFO, base + ".info.json")
    if os.path.isfile(p):
        try:
            return json.load(open(p, encoding="utf-8"))
        except Exception:
            pass
    return {}


def split_artist_title(base, meta):
    artist = (meta.get("artist") or "").strip()
    title = (meta.get("title") or "").strip()
    if not artist or not title:
        parts = re.split(r"\s+[-–—]\s+", base, maxsplit=1)
        if len(parts) == 2:
            artist = artist or parts[0].strip()
            title = title or parts[1].strip()
    return artist, title or base


def core(s):
    return re.split(r"[(（\[]", s.lower())[0].strip()


def normalise_lrc(text):
    """One timestamp per line, word-sync tags and offset folded in, sorted, deduped."""
    offset = 0
    m = OFFSET_TAG.search(text)
    if m:
        offset = int(m.group(1))
    meta, rows = [], []
    for line in text.replace("\r\n", "\n").replace("\r", "\n").split("\n"):
        tags = TIME_TAG.findall(line)
        if not tags:
            s = line.strip()
            if s.startswith("[") and not s.startswith("[offset"):
                meta.append(s)
            continue
        body = WORD_TAG.sub("", TIME_TAG.sub("", line)).strip()
        if not body:
            continue
        for mm, ss, frac in tags:
            frac = (frac or "0").ljust(3, "0")[:3]
            ms = int(mm) * 60000 + int(ss) * 1000 + int(frac) - offset
            rows.append((max(0, ms), body))
    rows = sorted(set(rows))
    out = meta + ["[%02d:%02d.%03d]%s" % (ms // 60000, ms // 1000 % 60, ms % 1000, body) for ms, body in rows]
    return "\n".join(out) + "\n", len(rows)


def timed_rows(text):
    rows = []
    for line in text.split("\n"):
        m = TIME_TAG.search(line)
        if not m:
            continue
        body = WORD_TAG.sub("", TIME_TAG.sub("", line)).strip()
        if not body:
            continue
        mm, ss, frac = m.groups()
        frac = (frac or "0").ljust(3, "0")[:3]
        rows.append((int(mm) * 60000 + int(ss) * 1000 + int(frac), body))
    return sorted(rows)


def pick_lyrics(items, title, duration):
    best, best_score = None, 10 ** 9
    for it in items or []:
        c, t = core(it.get("trackName") or it.get("name") or ""), core(title)
        if not c or not (c == t or c.startswith(t) or t.startswith(c)):
            continue
        got = it.get("duration") or 0
        delta = abs(got - duration) if got > 0 and duration > 0 else 5
        if delta > 12:
            continue
        synced = (it.get("syncedLyrics") or "").strip()
        plain = (it.get("plainLyrics") or "").strip()
        if not synced and not plain:
            continue
        score = delta + (0 if synced else 20)
        if score < best_score:
            best, best_score = it, score
    return best


def lrclib_hit(artist, title, duration):
    q = urllib.parse.urlencode({"artist_name": artist, "track_name": title})
    try:
        items = http_json("https://lrclib.net/api/search?" + q)
    except Exception:
        return None
    hit = pick_lyrics(items, title, duration)
    if hit:
        try:
            full = http_json("https://lrclib.net/api/get?" + urllib.parse.urlencode({
                "track_name": hit["trackName"], "artist_name": hit["artistName"],
                "album_name": hit.get("albumName") or "", "duration": int(hit.get("duration") or 0)}))
            return full or hit
        except Exception:
            return hit
    first = re.split(r"\s*[/／、&,]\s*", artist)[0].strip()
    if first and first != artist:
        try:
            items = http_json("https://lrclib.net/api/search?" + urllib.parse.urlencode(
                {"artist_name": first, "track_name": title}))
            return pick_lyrics(items, title, duration)
        except Exception:
            return None
    return None


def netease_song(artist, title, duration):
    try:
        songs = (ne_search((artist + " " + title).strip(), 1).get("result") or {}).get("songs") or []
    except Exception:
        return None
    best, best_score = None, 10 ** 9
    for song in songs:
        c, t = core(song.get("name") or ""), core(title)
        if not c or not (c == t or c.startswith(t) or t.startswith(c)):
            continue
        names = " ".join((a.get("name") or "") for a in song.get("artists") or []).lower()
        parts = [core(x) for x in re.split(r"\s*[/／、&,]\s*", artist) if x.strip()]
        if artist and parts and not any(p and p in names for p in parts):
            continue
        got = (song.get("duration") or 0) / 1000
        delta = abs(got - duration) if got > 0 and duration > 0 else 5
        if delta > 15:
            continue
        if delta < best_score:
            best, best_score = song, delta
    return best


def netease_lyric(song_id):
    try:
        data = http_json("https://music.163.com/api/song/lyric?id=%d&lv=1&kv=1&tv=-1" % song_id,
                         headers=NE_HEADERS)
    except Exception:
        return "", ""
    return ((data.get("lrc") or {}).get("lyric") or "").strip(), ((data.get("tlyric") or {}).get("lyric") or "").strip()


def fetch_lyrics(base):
    """Returns (lyrics, translation, how)."""
    meta = load_info(base)
    artist, title = split_artist_title(base, meta)
    duration = int((meta.get("durationMs") or 0) / 1000)
    hit = lrclib_hit(artist, title, duration)
    if hit:
        text = (hit.get("syncedLyrics") or hit.get("plainLyrics") or "").strip()
        if text:
            return text, (hit.get("translatedLyrics") or "").strip(), "lrclib"
    song = netease_song(artist, title, duration)
    if song:
        lrc, trl = netease_lyric(song["id"])
        if lrc:
            return lrc, trl, "netease"
    return "", "", "miss"


def candidates(name):
    return [name] + [p.strip() for p in re.split(r"\s*[/／、&,]\s*|\s+feat\.?\s+", name) if p.strip()]


def theaudiodb_image(name):
    for cand in candidates(name):
        try:
            data = http_json("https://www.theaudiodb.com/api/v1/json/123/search.php?s=" + urllib.parse.quote(cand))
        except Exception:
            continue
        for a in data.get("artists") or []:
            spellings = {(a.get(k) or "").strip().lower() for k in
                         ("strArtist", "strArtistAlternate", "strArtistStripped")}
            if cand.strip().lower() not in spellings:
                continue
            for field in ("strArtistThumb", "strArtistFanart", "strArtistWideThumb", "strArtistLogo"):
                url = a.get(field)
                if not url:
                    continue
                try:
                    blob = http(url, timeout=30)
                except Exception:
                    continue
                if len(blob) > 2000:
                    return blob, "audiodb"
    return None, None


def netease_artist_image(name):
    for cand in candidates(name):
        try:
            artists = (ne_search(cand, 100, limit=5).get("result") or {}).get("artists") or []
        except Exception:
            continue
        for a in artists:
            spellings = {(a.get("name") or "").strip().lower()} | {x.strip().lower() for x in a.get("alias") or []}
            if cand.strip().lower() not in spellings:
                continue
            url = a.get("img1v1Url") or a.get("picUrl")
            if not url:
                continue
            try:
                blob = http(url, timeout=30)
            except Exception:
                continue
            if len(blob) > 2000:
                return blob, "netease"
    return None, None


def itunes_album_image(name):
    """Last resort: the artist's top album cover, so the row is not a bare letter."""
    for cand in candidates(name):
        try:
            data = http_json("https://itunes.apple.com/search?" + urllib.parse.urlencode(
                {"term": cand, "entity": "album", "limit": 1}))
        except Exception:
            continue
        results = data.get("results") or []
        if not results:
            continue
        url = (results[0].get("artworkUrl100") or "").replace("100x100bb", "600x600bb")
        if not url:
            continue
        try:
            blob = http(url, timeout=30)
        except Exception:
            continue
        if len(blob) > 2000:
            return blob, "itunes-album"
    return None, None


def to_square_jpg(blob, size=800):
    from PIL import Image
    im = Image.open(io.BytesIO(blob)).convert("RGB")
    w, h = im.size
    side = min(w, h)
    im = im.crop(((w - side) // 2, (h - side) // 2, (w - side) // 2 + side, (h - side) // 2 + side))
    im = im.resize((size, size), Image.LANCZOS)
    buf = io.BytesIO()
    im.save(buf, "JPEG", quality=88)
    return buf.getvalue()


def merge_translation(original, translated):
    """NetEase tlyric timestamps drift, so each original line takes the nearest cue."""
    src = timed_rows(original)
    tr = timed_rows(translated)
    if not src or not tr:
        return ""
    used, out = set(), []
    for ms, _body in src:
        best, best_gap = None, 2000
        for i, (tms, _tbody) in enumerate(tr):
            if i in used or tms < ms - 1500 or tms > ms + 2000:
                continue
            if abs(tms - ms) < best_gap:
                best, best_gap = i, abs(tms - ms)
        if best is not None:
            used.add(best)
            out.append((ms, tr[best][1]))
    lines = ["[%02d:%02d.%03d]%s" % (ms // 60000, ms // 1000 % 60, ms % 1000, body) for ms, body in out]
    return "\n".join(lines) + "\n" if lines else ""


def main():
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--workers", type=int, default=4)
    ap.add_argument("--skip-translations", action="store_true")
    args = ap.parse_args()

    bases = []
    for f in sorted(os.listdir(MUSIC)):
        b = os.path.splitext(f)[0]
        if b not in bases:
            bases.append(b)
    have = {os.path.splitext(f)[0] for f in os.listdir(LYRICS) if not f.lower().endswith(".zh.lrc")}
    tr_have = {os.path.splitext(f)[0][:-3] for f in os.listdir(LYRICS) if f.lower().endswith(".zh.lrc")}
    artists_have = {os.path.splitext(f)[0].lower() for f in os.listdir(ARTISTS)}

    todo = [b for b in bases if b not in have]
    need_tr = [b for b in bases if b in have and b not in tr_have]
    names = {}
    for b in bases:
        artist, _ = split_artist_title(b, load_info(b))
        for n in re.split(r"\s*[/／、&]\s*|\s+feat\.?\s+", artist):
            n = n.strip()
            if n and clean_name(n).lower() not in artists_have:
                names.setdefault(clean_name(n), n)

    print("missing lyrics: %d, lyrics without translation: %d, missing artist icons: %d"
          % (len(todo), len(need_tr), len(names)))
    if args.dry_run:
        return

    stats = {"lyrics": 0, "lyrics_miss": 0, "translations": 0, "translations_miss": 0,
             "icons": 0, "icons_fallback": 0, "icons_miss": 0}

    def do_lyric(b):
        return b, fetch_lyrics(b)

    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for b, (text, trl, how) in pool.map(do_lyric, todo):
            if not text:
                stats["lyrics_miss"] += 1
                print("  lyrics miss: %s" % b)
                continue
            fixed, n = normalise_lrc(text)
            open(os.path.join(LYRICS, b + ".lrc"), "w", encoding="utf-8", newline="\n").write(
                fixed if n else text.strip() + "\n")
            stats["lyrics"] += 1
            if trl:
                merged = merge_translation(text, trl)
                if merged:
                    open(os.path.join(LYRICS, b + ".zh.lrc"), "w", encoding="utf-8", newline="\n").write(merged)
                    stats["translations"] += 1
                else:
                    stats["translations_miss"] += 1
            else:
                stats["translations_miss"] += 1

    if not args.skip_translations:
        def do_tr(b):
            meta = load_info(b)
            artist, title = split_artist_title(b, meta)
            song = netease_song(artist, title, int((meta.get("durationMs") or 0) / 1000))
            if not song:
                return b, "", ""
            lrc, trl = netease_lyric(song["id"])
            return b, lrc, trl

        with ThreadPoolExecutor(max_workers=args.workers) as pool:
            for b, lrc, trl in pool.map(do_tr, need_tr):
                merged = merge_translation(lrc, trl) if trl else ""
                if not merged:
                    stats["translations_miss"] += 1
                    continue
                open(os.path.join(LYRICS, b + ".zh.lrc"), "w", encoding="utf-8", newline="\n").write(merged)
                stats["translations"] += 1

    def do_icon(item):
        key, name = item
        blob, how = theaudiodb_image(name)
        if not blob:
            blob, how = netease_artist_image(name)
        if not blob:
            blob, how = itunes_album_image(name)
        if not blob:
            return key, None, how
        try:
            return key, to_square_jpg(blob), how
        except Exception:
            return key, None, how

    with ThreadPoolExecutor(max_workers=args.workers) as pool:
        for key, jpg, how in pool.map(do_icon, list(names.items())):
            if not jpg:
                stats["icons_miss"] += 1
                print("  icon miss: %s" % key)
                continue
            open(os.path.join(ARTISTS, key + ".jpg"), "wb").write(jpg)
            if how == "itunes-album":
                stats["icons_fallback"] += 1
            else:
                stats["icons"] += 1

    print(json.dumps(stats, ensure_ascii=False))


if __name__ == "__main__":
    sys.exit(main())

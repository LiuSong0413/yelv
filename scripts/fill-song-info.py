"""Fills MusicFile/info sidecars from the audio file plus public catalogues.

Local tags supply title, artist, album and duration. Deezer supplies year, genre,
label and ISRC; NetEase covers Chinese catalogue gaps; iTunes is the fallback.
Existing
sidecars keep any field that is already filled. Artist bios already written for
someone in the library are copied onto their other songs.

    python scripts/fill-song-info.py --dry-run
    python scripts/fill-song-info.py --limit 20
    python scripts/fill-song-info.py

Does not invent credits, ISRCs or song introductions.
"""
import argparse
import json
import os
import re
import sys
import threading
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "MusicFile")
MUSIC = os.path.join(ROOT, "music")
INFO = os.path.join(ROOT, "info")
CACHE = os.path.join(os.environ.get("TEMP") or os.environ.get("TMP") or ".", "yelv-song-info-cache.json")
UA = {"User-Agent": "MusicApp/1.14 (song info)"}
NE_HEADERS = dict(UA, Referer="https://music.163.com/", **{"Content-Type": "application/x-www-form-urlencoded"})

FILE_SPLIT = re.compile(r"\s+[-–—]\s+")
ARTIST_SPLIT = re.compile(
    r"\s*[/／、,，&×]\s*|\s+(?:featuring|feat\.?|ft\.?|with|vs\.?|[xX_])\s+",
    re.IGNORECASE,
)
EXPLICIT = re.compile(r"(?i)(?:\s*[（(\[【]\s*explicit\s*[)）\]】])+\s*$")
SPACES = re.compile(r"\s+")
VARIANT = ("live", "remix", "sped", "slowed", "karaoke", "instrumental", "extended",
           "acoustic", "cover", "reimagined", "wedding", "radio edit", "伴奏", "翻唱", "纯享", "纯音乐")
UNKNOWN = {"", "unknown", "<unknown>", "未知艺人", "未知专辑", "未知曲目", "music"}
# ID3v1 genre 0 is Blues. A lot of otherwise untagged files inherited it.
UNTRUSTED_TAG_GENRES = {"blues", "other", "unknown", "未分类"}
ORDER = ["title", "artist", "album", "year", "genre", "track", "credits", "intro", "artistBio",
         "label", "copyright", "durationMs", "coverUrl", "itunesId", "isrc", "mbId", "albumGroup", "source"]

GENRE_MAP = {
    "pop": "流行", "music": "流行", "mandopop": "华语流行", "c-pop": "华语流行", "cantopop": "粤语流行",
    "k-pop": "流行", "j-pop": "流行", "singer/songwriter": "流行", "singer-songwriter": "流行",
    "adult contemporary": "流行", "hip-hop/rap": "嘻哈", "hip hop": "嘻哈", "hip-hop": "嘻哈", "rap": "嘻哈",
    "r&b/soul": "R&B / 灵魂乐", "r&b": "R&B / 灵魂乐", "soul": "R&B / 灵魂乐", "dance": "舞曲",
    "edm": "电子", "electronic": "电子", "techno": "电子", "electronica": "Electronica", "house": "House",
    "trance": "Trance", "uk garage": "UK Garage", "breakbeat": "Breakbeat", "downtempo": "电子",
    "ambient": "氛围", "alternative": "另类", "indie": "另类", "indie pop": "另类", "rock": "摇滚",
    "alternative rock": "摇滚", "latin": "拉丁", "urbano latino": "拉丁", "reggaeton": "拉丁",
    "gospel": "福音", "christian": "福音", "christian & gospel": "福音", "soundtrack": "原声",
    "electro": "电子", "soul & funk": "R&B / 灵魂乐", "rap/hip hop": "嘻哈", "films/games": "原声",
    "jazz": "爵士", "blues": "布鲁斯", "country": "乡村", "classical": "古典", "folk": "民谣",
    "metal": "金属", "punk": "摇滚", "reggae": "雷鬼", "world": "世界音乐", "afrobeats": "非洲节拍",
    "afro-beat": "非洲节拍", "brazilian": "拉丁", "mpb": "拉丁",
    "華語流行樂": "华语流行", "国语流行乐": "华语流行", "國語流行樂": "华语流行", "华语流行": "华语流行",
    "粤语流行乐": "粤语流行", "粵語流行樂": "粤语流行", "粤语流行": "粤语流行", "流行": "流行",
    "电子": "电子", "電子": "电子", "嘻哈": "嘻哈", "说唱": "嘻哈", "說唱": "嘻哈",
    "節奏藍調": "R&B / 灵魂乐", "节奏布鲁斯": "R&B / 灵魂乐", "節奏布魯斯": "R&B / 灵魂乐",
    "摇滚": "摇滚", "搖滾": "摇滚", "拉丁": "拉丁", "爵士": "爵士", "古典": "古典", "民谣": "民谣",
    "民歌": "民谣", "原声": "原声", "影视原声": "原声", "世界音乐": "世界音乐", "轻音乐": "轻音乐",
    "新世纪": "轻音乐", "新世紀": "轻音乐", "マンドポップ": "流行", "ポップ": "流行",
    "r&b / 灵魂乐": "R&B / 灵魂乐", "氛围": "氛围", "福音": "福音", "另类": "另类", "舞曲": "舞曲",
    "布鲁斯": "布鲁斯", "乡村": "乡村", "金属": "金属", "雷鬼": "雷鬼", "非洲节拍": "非洲节拍",
}


def http(url, data=None, timeout=25, tries=3, headers=None):
    for attempt in range(tries):
        try:
            req = urllib.request.Request(url, data=data, headers=headers or UA)
            with urllib.request.urlopen(req, timeout=timeout) as response:
                return response.read()
        except urllib.error.HTTPError as error:
            if error.code == 429 or attempt == tries - 1:
                raise
            time.sleep(0.8 * (attempt + 1))
        except Exception:
            if attempt == tries - 1:
                raise
            time.sleep(0.8 * (attempt + 1))


def http_json(url, **kwargs):
    return json.loads(http(url, **kwargs).decode("utf-8", "replace"))


class Gate:
    """Spaces requests to one host across all worker threads."""

    def __init__(self, interval):
        self.interval = interval
        self.lock = threading.Lock()
        self.next_at = 0.0

    def wait(self):
        with self.lock:
            now = time.time()
            start = max(now, self.next_at)
            self.next_at = start + self.interval
            delay = start - now
        if delay:
            time.sleep(delay)


DEEZER_GATE = Gate(0.35)
NETEASE_GATE = Gate(0.25)


class Cache:
    def __init__(self, path):
        self.path = path
        self.lock = threading.Lock()
        self.data = {}
        if os.path.isfile(path):
            try:
                self.data = json.load(open(path, encoding="utf-8"))
            except Exception:
                self.data = {}
        self.dirty = 0

    def get(self, key):
        with self.lock:
            return self.data.get(key)

    def put(self, key, value):
        with self.lock:
            self.data[key] = value
            self.dirty += 1
            dirty = self.dirty
        if dirty >= 25:
            self.save()

    def save(self):
        with self.lock:
            payload = dict(self.data)
            self.dirty = 0
        tmp = self.path + ".tmp"
        json.dump(payload, open(tmp, "w", encoding="utf-8"), ensure_ascii=False)
        os.replace(tmp, self.path)


def has_cjk(text):
    return any("\u4e00" <= ch <= "\u9fff" for ch in text or "")


def clean(text):
    return SPACES.sub(" ", EXPLICIT.sub("", (text or "").replace("\u3000", " "))).strip()


def core(text):
    return re.split(r"[(（\[]", clean(text).lower())[0].strip()


def search_title(title):
    """Catalogue queries choke on mix notes that are not part of the work title."""
    text = re.split(r"[(（\[]", clean(title))[0]
    text = re.sub(r"(?i)\s*[-–—]?\s*(original|extended|radio|club|dub)\s+mix\s*$", "", text)
    return SPACES.sub(" ", text).strip() or clean(title)


def unknown(text):
    return clean(text).lower() in UNKNOWN


# Band names that contain a separator. Same set the apps refuse to split.
PROTECTED_ARTISTS = (
    "Above & Beyond",
    "Dok & Martin",
    "King Gizzard & The Lizard Wizard",
    "Earth, Wind & Fire",
    "Tyler, The Creator",
    "Simon & Garfunkel",
    "R!N/Gemie",
)


def artist_parts(name):
    text = name or ""
    shields = []
    for protected in PROTECTED_ARTISTS:
        pattern = re.compile(re.escape(protected), re.IGNORECASE)
        while True:
            match = pattern.search(text)
            if not match:
                break
            token = "\uE000%d\uE001" % len(shields)
            shields.append(match.group(0))
            text = text[:match.start()] + token + text[match.end():]
    parts = []
    for part in ARTIST_SPLIT.split(text):
        restored = re.sub(r"\uE000(\d+)\uE001", lambda item: shields[int(item.group(1))], part).strip()
        if restored:
            parts.append(restored)
    return parts


def fold_name(text):
    text = unicodedata.normalize("NFKD", text or "")
    text = "".join(ch for ch in text if not unicodedata.combining(ch))
    text = core(text)
    return re.sub(r"^the\s+", "", text).strip()


def artists_match(parts, catalogue_name):
    if not parts:
        return True
    names = fold_name(catalogue_name)
    if not names:
        return False
    for part in parts:
        folded = fold_name(part)
        if folded and (folded in names or names in folded):
            return True
    return False


def same_title(left, right):
    a, b = core(left), core(right)
    if not a or not b:
        return False
    if a == b or a.startswith(b) or b.startswith(a):
        return True
    if len(a) == len(b) and len(a) <= 24:
        differ = sum(1 for x, y in zip(a, b) if x != y)
        if differ / len(a) <= 0.34:
            return True
    return False


def has_variant(text, word):
    if re.search(r"[a-z]", word):
        return re.search(r"(?<![a-z0-9])" + re.escape(word) + r"(?![a-z0-9])", text) is not None
    return word in text


SOFT_EDITION = ("anniversary", "deluxe", "remaster", "remastered")


def variant_penalty(candidate, query):
    cand, src = candidate.lower(), query.lower()
    penalty = sum(50 for word in VARIANT if has_variant(cand, word) and not has_variant(src, word))
    penalty += sum(4 for word in SOFT_EDITION if has_variant(cand, word) and not has_variant(src, word))
    return penalty


def map_genre(raw):
    key = clean(raw)
    if not key:
        return ""
    if key in GENRE_MAP:
        return GENRE_MAP[key]
    low = key.lower()
    if low in GENRE_MAP:
        return GENRE_MAP[low]
    if low in UNTRUSTED_TAG_GENRES:
        return ""
    for name, mapped in GENRE_MAP.items():
        if name.lower() in low:
            return mapped
    return ""


def first_text(audio, key):
    values = audio.get(key) if audio else None
    if not values:
        return ""
    if isinstance(values, str):
        return clean(values)
    return clean(str(values[0]))


def joined_artists(audio):
    values = audio.get("artist") if audio else None
    if not values:
        return ""
    if isinstance(values, str):
        values = [values]
    names = []
    for value in values:
        for part in artist_parts(str(value)):
            part = clean(part)
            if part and part.lower() not in UNKNOWN and part not in names:
                names.append(part)
    return "、".join(names)


def year_of(text):
    match = re.search(r"(19|20)\d{2}", text or "")
    if not match:
        return 0
    year = int(match.group(0))
    return year if 1950 <= year <= 2030 else 0


def read_audio(path, base):
    from mutagen import File
    file_artist, file_title = "", base
    parts = FILE_SPLIT.split(base, maxsplit=1)
    if len(parts) == 2 and parts[0].strip() and parts[1].strip():
        file_artist = clean(re.sub(r"\s+_\s+", "、", parts[0]))
        file_title = clean(parts[1])
    duration_ms, album, year, genre, title, artist = 0, "", 0, "", "", ""
    try:
        audio = File(path, easy=True)
    except Exception:
        audio = None
    if audio is not None:
        duration_ms = int(round((getattr(audio.info, "length", 0) or 0) * 1000))
        title = first_text(audio, "title")
        artist = joined_artists(audio)
        album = first_text(audio, "album")
        year = year_of(first_text(audio, "date"))
        genre = map_genre(first_text(audio, "genre"))
        if first_text(audio, "genre").lower() in UNTRUSTED_TAG_GENRES:
            genre = ""
    if unknown(title) or title.lower() == base.lower():
        title = file_title
    if unknown(artist):
        artist = file_artist
    if unknown(album):
        album = ""
    return {
        "title": clean(title) or file_title or base,
        "artist": clean(artist),
        "album": clean(album),
        "year": year,
        "genre": genre,
        "durationMs": duration_ms,
    }


def load_info(base):
    path = os.path.join(INFO, base + ".info.json")
    if not os.path.isfile(path):
        return None
    try:
        return json.load(open(path, encoding="utf-8"))
    except Exception:
        return None


def project(data):
    ordered = {}
    for key in ORDER:
        if key not in data:
            continue
        value = data[key]
        if value in ("", None, [], {}) or value == 0:
            continue
        ordered[key] = value
    for key, value in data.items():
        if key not in ordered and value not in ("", None, [], {}, 0):
            ordered[key] = value
    return ordered


def dump_info(base, data):
    path = os.path.join(INFO, base + ".info.json")
    with open(path, "w", encoding="utf-8", newline="\n") as handle:
        json.dump(project(data), handle, ensure_ascii=False, indent=2)
        handle.write("\n")


def itunes_search(cache, term, country):
    if itunes_search.disabled:
        return []
    key = "itunes\t%s\t%s" % (country, term)
    hit = cache.get(key)
    if hit is not None:
        return hit
    query = urllib.parse.urlencode({"term": term, "entity": "song", "limit": 8, "country": country})
    try:
        data = http_json("https://itunes.apple.com/search?" + query, timeout=20)
        songs = data.get("results") or []
    except urllib.error.HTTPError as error:
        if error.code == 429:
            itunes_search.disabled = True
        return []
    except Exception:
        return []
    cache.put(key, songs)
    return songs


itunes_search.disabled = False


def pick_itunes(songs, title, artist, duration_ms):
    best, best_score = None, 10 ** 9
    parts = [core(part) for part in artist_parts(artist)]
    for song in songs:
        if not same_title(song.get("trackName") or "", title):
            continue
        if not artists_match(parts, song.get("artistName") or ""):
            continue
        got = song.get("trackTimeMillis") or 0
        delta = abs(got - duration_ms) / 1000 if got and duration_ms else 5
        if delta > 12:
            continue
        penalty = variant_penalty(song.get("trackName") or "", title)
        score = delta + penalty
        if score < best_score:
            best, best_score = song, score
    if best is not None and best_score <= 12:
        return best
    return None


def artwork(url):
    return (url or "").replace("100x100bb", "1000x1000bb").replace("60x60bb", "1000x1000bb")


def apply_itunes(record, song):
    if not song:
        return False
    if not record.get("album"):
        record["album"] = clean(song.get("collectionName") or "")
    if not record.get("year"):
        record["year"] = year_of(song.get("releaseDate") or "")
    if not record.get("genre"):
        record["genre"] = map_genre(song.get("primaryGenreName") or "")
    if not record.get("coverUrl"):
        record["coverUrl"] = artwork(song.get("artworkUrl100") or "")
    if not record.get("itunesId") and song.get("trackId"):
        record["itunesId"] = song["trackId"]
    if record.get("genre") == "流行" and has_cjk(record.get("title", "")) and has_cjk(record.get("artist", "")):
        record["genre"] = "华语流行"
    return True


def ne_search(cache, term):
    key = "netease\t" + term
    hit = cache.get(key)
    if hit is not None:
        return hit
    NETEASE_GATE.wait()
    body = urllib.parse.urlencode({"s": term, "type": 1, "limit": 8, "offset": 0}).encode()
    try:
        data = http_json("https://music.163.com/api/search/get", data=body, headers=NE_HEADERS, timeout=20)
        songs = ((data.get("result") or {}).get("songs") or [])
    except Exception:
        return []
    cache.put(key, songs)
    return songs


def pick_netease(songs, title, artist, duration_ms):
    best, best_score = None, 10 ** 9
    parts = [core(part) for part in artist_parts(artist)]
    for song in songs:
        if not same_title(song.get("name") or "", title):
            continue
        names = " ".join((item.get("name") or "") for item in song.get("artists") or [])
        if not artists_match(parts, names):
            continue
        got = song.get("duration") or 0
        delta = abs(got - duration_ms) / 1000 if got and duration_ms else 5
        if delta > 8:
            continue
        score = delta + variant_penalty(song.get("name") or "", title)
        if score < best_score:
            best, best_score = song, score
    return best if best is not None and best_score <= 8 else None


def ne_detail(cache, song_id):
    key = "netease-detail\t%d" % song_id
    hit = cache.get(key)
    if hit is not None:
        return hit
    NETEASE_GATE.wait()
    try:
        data = http_json("https://music.163.com/api/song/detail?ids=[%d]" % song_id, headers=NE_HEADERS, timeout=20)
        songs = data.get("songs") or []
        detail = songs[0] if songs else {}
    except Exception:
        detail = {}
    cache.put(key, detail)
    return detail


def apply_netease(record, detail):
    if not detail:
        return False
    album = detail.get("album") or {}
    if not record.get("album"):
        record["album"] = clean(album.get("name") or "")
    if not record.get("year"):
        stamp = album.get("publishTime") or detail.get("publishTime") or 0
        year = 0
        if stamp and stamp > 10 ** 11:
            year = time.gmtime(stamp / 1000).tm_year
        elif isinstance(stamp, int) and 1950 <= stamp <= 2030:
            year = int(stamp)
        if 1950 <= year <= 2030:
            record["year"] = year
    if not record.get("label"):
        record["label"] = clean(album.get("company") or "")
    if not record.get("coverUrl"):
        record["coverUrl"] = album.get("picUrl") or ""
    if not record.get("artist"):
        names = [clean(item.get("name") or "") for item in detail.get("artists") or []]
        record["artist"] = "、".join(name for name in names if name)
    return True


def lookup_query(artist, title):
    return (artist + " " + (search_title(title) or title)).strip()


def mb_search(cache, query):
    key = "mb\t" + query
    hit = cache.get(key)
    if hit is not None:
        return hit
    # MusicBrainz asks for about one request a second per client.
    with mb_search.lock:
        wait = 1.1 - (time.time() - mb_search.last)
        if wait > 0:
            time.sleep(wait)
        mb_search.last = time.time()
        url = "https://musicbrainz.org/ws/2/recording/?fmt=json&limit=5&query=" + urllib.parse.quote(query)
        try:
            data = http_json(url, timeout=20, headers={
                "User-Agent": "MusicApp/1.14 (song info)",
                "Accept": "application/json",
            })
            songs = data.get("recordings") or []
        except Exception:
            return []
    cache.put(key, songs)
    return songs


mb_search.lock = threading.Lock()
mb_search.last = 0.0
USE_MB = False


def pick_mb(songs, title, artist, duration_ms):
    best, best_score = None, 10 ** 9
    parts = [core(part) for part in artist_parts(artist)]
    for song in songs:
        if not same_title(song.get("title") or "", title):
            continue
        names = " ".join((item.get("name") or "") for item in song.get("artist-credit") or [])
        if not artists_match(parts, names):
            continue
        got = song.get("length") or 0
        delta = abs(got - duration_ms) / 1000 if got and duration_ms else 5
        if delta > 12:
            continue
        score = delta + variant_penalty(song.get("title") or "", title)
        if score < best_score:
            best, best_score = song, score
    return best if best is not None and best_score <= 12 else None


def apply_mb(record, song):
    if not song:
        return False
    releases = song.get("releases") or []
    release = releases[0] if releases else {}
    if not record.get("album"):
        record["album"] = clean(release.get("title") or "")
    if not record.get("year"):
        record["year"] = year_of(release.get("date") or "")
    if not record.get("mbId"):
        record["mbId"] = song.get("id") or ""
    return bool(record.get("year") or record.get("album"))


def deezer_search(cache, term):
    key = "deezer\t" + term
    hit = cache.get(key)
    if hit is not None:
        return hit
    DEEZER_GATE.wait()
    query = urllib.parse.urlencode({"q": term, "limit": 8})
    try:
        data = http_json("https://api.deezer.com/search?" + query, timeout=20)
        if data.get("error"):
            return []
        songs = data.get("data") or []
    except urllib.error.HTTPError as error:
        if error.code == 429:
            deezer_search.disabled = True
        return []
    except Exception:
        return []
    cache.put(key, songs)
    return songs


deezer_search.disabled = False


def pick_deezer(songs, title, artist, duration_ms):
    best, best_score = None, 10 ** 9
    parts = [core(part) for part in artist_parts(artist)]
    for song in songs:
        label = " ".join(bit for bit in (song.get("title") or "", song.get("title_version") or "") if bit)
        if not same_title(song.get("title") or "", title):
            continue
        names = (song.get("artist") or {}).get("name") or ""
        if not artists_match(parts, names):
            continue
        got = (song.get("duration") or 0) * 1000
        delta = abs(got - duration_ms) / 1000 if got and duration_ms else 5
        if delta > 12:
            continue
        penalty = variant_penalty(label, title)
        score = delta + penalty
        if score < best_score:
            best, best_score = song, score
    return best if best is not None and best_score <= 12 else None


def deezer_album(cache, album_id):
    key = "deezer-album\t%s" % album_id
    hit = cache.get(key)
    if hit is not None:
        return hit
    DEEZER_GATE.wait()
    try:
        album = http_json("https://api.deezer.com/album/%s" % album_id, timeout=20)
    except Exception:
        album = {}
    cache.put(key, album)
    return album


def apply_deezer(record, song, album):
    if not song:
        return False
    album = album or {}
    if not record.get("album"):
        record["album"] = clean(album.get("title") or (song.get("album") or {}).get("title") or "")
    if not record.get("year"):
        record["year"] = year_of(album.get("release_date") or "")
    if not record.get("genre"):
        for item in (album.get("genres") or {}).get("data") or []:
            name = item.get("name") or ""
            mapped = "电子" if name.lower() == "dance" else map_genre(name)
            if mapped:
                record["genre"] = mapped
                break
    if not record.get("label"):
        record["label"] = clean(album.get("label") or "")
    if not record.get("coverUrl"):
        record["coverUrl"] = album.get("cover_xl") or album.get("cover_big") or ""
    if not record.get("isrc"):
        record["isrc"] = song.get("isrc") or ""
    if record.get("genre") == "流行" and has_cjk(record.get("title", "")) and has_cjk(record.get("artist", "")):
        record["genre"] = "华语流行"
    return True


def lookup(cache, record):
    """Returns the catalogue names that actually filled something."""
    title, artist = record.get("title") or "", record.get("artist") or ""
    duration = record.get("durationMs") or 0
    sources = []
    if has_cjk(title) or has_cjk(artist):
        query = lookup_query(artist, title)
        chosen = pick_netease(ne_search(cache, query), title, artist, duration)
        if not chosen:
            first = artist_parts(artist)[:1]
            if first and first[0] != artist:
                chosen = pick_netease(ne_search(cache, lookup_query(first[0], title)), title, artist, duration)
        if chosen and apply_netease(record, ne_detail(cache, chosen["id"])):
            sources.append("NetEase")
    need = not record.get("year") or not record.get("genre") or not record.get("album")
    if need and not deezer_search.disabled:
        query = lookup_query(artist, title)
        songs = deezer_search(cache, query)
        chosen = pick_deezer(songs, title, artist, duration)
        if not chosen:
            first = artist_parts(artist)[:1]
            if first and first[0] != artist:
                chosen = pick_deezer(deezer_search(cache, lookup_query(first[0], title)), title, artist, duration)
        if chosen:
            album_id = (chosen.get("album") or {}).get("id")
            album = deezer_album(cache, album_id) if album_id else {}
            if apply_deezer(record, chosen, album):
                sources.append("Deezer")
    # A second store is worth it for Chinese catalogue gaps. For everything else,
    # a non-empty miss in the US store is usually the same miss in Taiwan.
    countries = ("tw", "us") if (has_cjk(title) or has_cjk(artist)) else ("us",)
    need = not record.get("year") or not record.get("genre") or not record.get("album")
    if need:
        cjk = has_cjk(title) or has_cjk(artist)
        for country in countries:
            query = lookup_query(artist, title)
            songs = itunes_search(cache, query, country)
            chosen = pick_itunes(songs, title, artist, duration)
            if not chosen:
                first = artist_parts(artist)[:1]
                if first and first[0] != artist:
                    more = itunes_search(cache, lookup_query(first[0], title), country)
                    songs = songs or more
                    chosen = pick_itunes(more, title, artist, duration)
            if chosen and apply_itunes(record, chosen):
                sources.append("iTunes")
                break
            if songs and not cjk:
                break
    if USE_MB and (not record.get("year") or not record.get("album")):
        quoted = 'recording:"%s" AND artist:"%s"' % (search_title(title).replace('"', ""), artist.replace('"', ""))
        chosen = pick_mb(mb_search(cache, quoted), title, artist, duration)
        if chosen and apply_mb(record, chosen):
            sources.append("MusicBrainz")
    return sources


def blank(data, key):
    return data.get(key) in (None, "", 0)


def bios_from(infos):
    found = {}
    for data in infos:
        bio = (data.get("artistBio") or "").strip()
        if not bio:
            continue
        for name in artist_parts(data.get("artist") or "")[:1]:
            key = name.lower()
            if key not in found or len(bio) > len(found[key]):
                found[key] = bio
    return found


def inherit_genre(record, genres):
    if record.get("genre"):
        return
    for name in artist_parts(record.get("artist") or "")[:1]:
        genre = genres.get(name.lower())
        if genre:
            record["genre"] = genre
            record["genreInherited"] = True
            return


def genres_from(infos):
    buckets = {}
    for data in infos:
        genre = (data.get("genre") or "").strip()
        if not genre:
            continue
        for name in artist_parts(data.get("artist") or "")[:1]:
            buckets.setdefault(name.lower(), {}).setdefault(genre, 0)
            buckets[name.lower()][genre] += 1
    chosen = {}
    for name, counts in buckets.items():
        chosen[name] = max(counts.items(), key=lambda item: item[1])[0]
    return chosen


def album_key(name):
    return core(name).lower()


def assign_album_groups(rows):
    """Split same-titled albums whose artist groups were released in different years.

    A compilation stays together: every artist component has to be a real shared
    group, and the split only happens for two or three groups whose years differ.
    """
    groups = {}
    for base, data in rows:
        key = album_key(data.get("album") or "")
        if key:
            groups.setdefault(key, []).append((base, data))
    changes = []
    for items in groups.values():
        if len(items) < 2 or any((item[1].get("albumGroup") or "").strip() for item in items):
            continue
        parent = list(range(len(items)))

        def find(index):
            while parent[index] != index:
                parent[index] = parent[parent[index]]
                index = parent[index]
            return index

        def unite(left, right):
            parent[find(left)] = find(right)

        tokens = [set(part.lower() for part in artist_parts(data.get("artist") or "")) for _, data in items]
        for left in range(len(items)):
            for right in range(left + 1, len(items)):
                if tokens[left] & tokens[right]:
                    unite(left, right)
        members = {}
        for index in range(len(items)):
            members.setdefault(find(index), []).append(index)
        album_title = items[0][1].get("album") or ""
        if re.search(r"best|greatest|compilation|soundtrack|various|精选|全集|合集", album_title, re.I):
            continue
        if not 2 <= len(members) <= 3:
            continue
        years = []
        for indexes in members.values():
            got = [items[index][1].get("year") or 0 for index in indexes]
            got = [year for year in got if year]
            years.append(min(got) if got else 0)
        if len(set(years)) < 2 or any(year == 0 for year in years):
            continue
        # One year apart is usually the same release. Orion is two years apart.
        if max(years) - min(years) < 2:
            continue
        for indexes in members.values():
            names = []
            for index in indexes:
                names.extend(artist_parts(items[index][1].get("artist") or "")[:1])
            primary = max(set(names), key=names.count) if names else "unknown"
            slug = SPACES.sub("-", clean(primary).lower())
            album = album_key(items[indexes[0]][1].get("album") or "")
            group = "%s-%s" % (album, slug)
            for index in indexes:
                base, data = items[index]
                if (data.get("albumGroup") or "") != group:
                    data["albumGroup"] = group
                    changes.append(base)
    return changes


def needs_lookup(record):
    return blank(record, "year") or blank(record, "genre") or blank(record, "album")


def merge_existing(local, existing):
    """Existing non-empty fields win. Local duration fills a hole."""
    merged = dict(existing)
    for key in ("title", "artist", "album", "genre"):
        if blank(merged, key) and local.get(key):
            merged[key] = local[key]
    if blank(merged, "year") and local.get("year"):
        merged["year"] = local["year"]
    if blank(merged, "durationMs") and local.get("durationMs"):
        merged["durationMs"] = local["durationMs"]
    if blank(merged, "genre") and local.get("genre"):
        merged["genre"] = local["genre"]
    return merged


def main():
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except Exception:
            pass
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("--limit", type=int, default=0)
    parser.add_argument("--workers", type=int, default=6)
    parser.add_argument("--musicbrainz", action="store_true",
                        help="also ask MusicBrainz when year or album is still missing; one request per second")
    args = parser.parse_args()
    global USE_MB
    USE_MB = args.musicbrainz

    audio_files = {}
    for name in sorted(os.listdir(MUSIC)):
        if name.startswith("."):
            continue
        base, _ext = os.path.splitext(name)
        audio_files.setdefault(base, name)
    bases = list(audio_files)
    info_names = {name[:-len(".info.json")] for name in os.listdir(INFO) if name.endswith(".info.json")}
    orphan = sorted(info_names.difference(bases))

    existing_rows = []
    for base in sorted(info_names):
        data = load_info(base)
        if data:
            existing_rows.append(data)
    bios = bios_from(existing_rows)
    known_genres = genres_from(existing_rows)

    jobs = []
    for base in bases:
        path = os.path.join(MUSIC, audio_files[base])
        local = read_audio(path, base)
        existing = load_info(base)
        if existing is None:
            jobs.append((base, local, None))
        else:
            merged = merge_existing(local, existing)
            if needs_lookup(merged) or blank(merged, "durationMs") or (
                blank(merged, "artistBio") and artist_parts(merged.get("artist") or "")[:1]
                and bios.get(artist_parts(merged.get("artist") or "")[0].lower())
            ):
                jobs.append((base, local, existing))
    if args.limit:
        jobs = jobs[:args.limit]

    print("audio %d, sidecars %d, orphan sidecars %d, to update %d" % (
        len(bases), len(info_names), len(orphan), len(jobs)))
    if orphan:
        print("orphan: " + " | ".join(orphan[:8]))
    if args.dry_run:
        for base, local, existing in jobs[:30]:
            print(("gap " if existing else "new ") + base)
        return 0

    cache = Cache(CACHE)
    stats = {"wrote": 0, "lookup": 0, "miss": 0, "bio": 0}

    def work(job):
        base, local, existing = job
        record = merge_existing(local, existing) if existing else dict(local)
        looked = []
        if needs_lookup(record):
            looked = lookup(cache, record)
        inherit_genre(record, known_genres)
        primary = artist_parts(record.get("artist") or "")[:1]
        if blank(record, "artistBio") and primary and bios.get(primary[0].lower()):
            record["artistBio"] = bios[primary[0].lower()]
        if looked:
            parts = [part.strip() for part in (record.get("source") or "").split("+")]
            parts = [part for part in parts if part and part not in ("文件标签", "文件名")]
            record["source"] = " + ".join(dict.fromkeys(parts + looked))
        elif not record.get("source"):
            record["source"] = "文件标签" if local.get("album") or local.get("year") or local.get("genre") else "文件名"
        record.pop("genreInherited", None)
        return base, record, bool(looked), bool(record.get("year") or record.get("genre") or record.get("album"))

    pending = []
    with ThreadPoolExecutor(max_workers=max(1, args.workers)) as pool:
        for index, (base, record, looked, ok) in enumerate(pool.map(work, jobs), 1):
            if looked:
                stats["lookup"] += 1
            if not ok and not record.get("title"):
                stats["miss"] += 1
                print("  miss: %s" % base)
                continue
            if not record.get("year") and not record.get("genre"):
                stats["miss"] += 1
            pending.append((base, record))
            if index % 40 == 0:
                print("  %d/%d" % (index, len(jobs)))
    cache.save()

    learned = genres_from([record for _base, record in pending])
    for name, genre in learned.items():
        known_genres.setdefault(name, genre)
    for _base, record in pending:
        if blank(record, "genre"):
            inherit_genre(record, known_genres)
            record.pop("genreInherited", None)

    existing_by_base = {base: data for base, _local, data in jobs}
    for base, record in pending:
        previous = existing_by_base.get(base)
        if previous is not None and project(previous) == project(record):
            continue
        if record.get("artistBio") and (previous is None or blank(previous, "artistBio")):
            stats["bio"] += 1
        dump_info(base, record)
        stats["wrote"] += 1

    stats["albumGroup"] = 0
    if not args.limit:
        rows = []
        for name in os.listdir(INFO):
            if not name.endswith(".info.json"):
                continue
            base = name[:-len(".info.json")]
            data = load_info(base)
            if data:
                rows.append((base, data))
        grouped = set(assign_album_groups(rows))
        for base, data in rows:
            if base in grouped:
                dump_info(base, data)
        stats["albumGroup"] = len(grouped)
    print(json.dumps(stats, ensure_ascii=False))
    return 0


if __name__ == "__main__":
    sys.exit(main())

"""
Zero-dependency Spotify Now Playing detector for LowCore Client [PRO].

Detects the active track on Windows (Spotify Desktop via Win32 window/process
inspection, plus Spotify Web Player browser tabs) and Linux (MPRIS via
playerctl or gdbus) with no Spotify API credentials required.
"""
import os
import re
import shutil
import subprocess
import sys
from typing import Optional, Dict

_IDLE_TITLES = frozenset({
    "",
    "spotify",
    "spotify free",
    "spotify premium",
    "spotify - web player",
    "spotify – web player",
    "advertisement",
})

_BROWSER_EXES = frozenset({
    "chrome.exe",
    "msedge.exe",
    "brave.exe",
    "firefox.exe",
    "opera.exe",
    "opera_gx.exe",
    "vivaldi.exe",
    "arc.exe",
})


def _parse_song_parts(artist: str, title: str) -> Optional[Dict[str, str]]:
    a = re.sub(r"\s+", " ", (artist or "").strip())
    t = re.sub(r"\s+", " ", (title or "").strip())
    if not t and not a:
        return None
    if t.lower() in _IDLE_TITLES or a.lower() in _IDLE_TITLES:
        return None
    if a and t:
        song = f"{t} — {a}"
    else:
        song = t or a
    return {"artist": a, "title": t or a, "song": song}


def _parse_window_title(raw_title: str) -> Optional[Dict[str, str]]:
    txt = (raw_title or "").strip()
    if not txt or txt.lower() in _IDLE_TITLES:
        return None
    if " - " in txt:
        artist, title = txt.split(" - ", 1)
        return _parse_song_parts(artist, title)
    return None


def _parse_browser_spotify_title(raw_title: str) -> Optional[Dict[str, str]]:
    txt = (raw_title or "").strip()
    if not txt:
        return None
    # Strip trailing browser suffix first (e.g. "Song · Artist - Google Chrome")
    for suffix in (
        " - Google Chrome",
        " - Microsoft Edge",
        " - Brave",
        " - Opera",
        " - Vivaldi",
        " — Mozilla Firefox",
        " - Mozilla Firefox",
    ):
        if txt.endswith(suffix):
            txt = txt[: -len(suffix)].strip()
            break

    low = txt.lower()
    if low in _IDLE_TITLES or not (low.endswith("spotify") or "spotify" in low):
        return None

    # Common Spotify Web Player titles:
    #   "Artist - Track - Spotify"
    #   "Track · Artist - Spotify"
    #   "Track - song and lyrics by Artist | Spotify"
    for tail in (" - Spotify", " – Spotify", " | Spotify"):
        if txt.endswith(tail):
            txt = txt[: -len(tail)].strip()
            break
    else:
        return None

    if txt.lower() in _IDLE_TITLES:
        return None

    m = re.match(r"^(.+?)\s+-\s+song and lyrics by\s+(.+)$", txt, flags=re.IGNORECASE)
    if m:
        return _parse_song_parts(m.group(2), m.group(1))
    if " · " in txt:
        title, artist = txt.split(" · ", 1)
        return _parse_song_parts(artist, title)
    if " - " in txt:
        artist, title = txt.split(" - ", 1)
        return _parse_song_parts(artist, title)
    return _parse_song_parts("", txt)


_WIN_SPOTIFY_API = None
_PID_EXE_CACHE: Dict[int, str] = {}


def _get_win_spotify_api():
    """Initialize Win32 ctypes DLLs & signatures once (eliminates repeated allocations every poll)."""
    global _WIN_SPOTIFY_API
    if _WIN_SPOTIFY_API is not None:
        return _WIN_SPOTIFY_API
    if sys.platform != "win32":
        _WIN_SPOTIFY_API = False
        return False
    try:
        import ctypes
        from ctypes import wintypes

        user32 = ctypes.WinDLL("user32", use_last_error=False)
        kernel32 = ctypes.WinDLL("kernel32", use_last_error=False)
        kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
        kernel32.OpenProcess.restype = wintypes.HANDLE
        kernel32.QueryFullProcessImageNameW.argtypes = [
            wintypes.HANDLE,
            wintypes.DWORD,
            wintypes.LPWSTR,
            ctypes.POINTER(wintypes.DWORD),
        ]
        kernel32.QueryFullProcessImageNameW.restype = wintypes.BOOL
        kernel32.CloseHandle.argtypes = [wintypes.HANDLE]
        kernel32.CloseHandle.restype = wintypes.BOOL

        user32.IsWindowVisible.argtypes = [wintypes.HWND]
        user32.IsWindowVisible.restype = wintypes.BOOL
        user32.GetWindowTextLengthW.argtypes = [wintypes.HWND]
        user32.GetWindowTextLengthW.restype = ctypes.c_int
        user32.GetWindowTextW.argtypes = [wintypes.HWND, wintypes.LPWSTR, ctypes.c_int]
        user32.GetWindowTextW.restype = ctypes.c_int
        user32.GetWindowThreadProcessId.argtypes = [wintypes.HWND, ctypes.POINTER(wintypes.DWORD)]
        user32.GetWindowThreadProcessId.restype = wintypes.DWORD

        enum_proc_type = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
        user32.EnumWindows.argtypes = [enum_proc_type, wintypes.LPARAM]
        user32.EnumWindows.restype = wintypes.BOOL

        _WIN_SPOTIFY_API = (ctypes, wintypes, user32, kernel32, enum_proc_type)
    except Exception:
        _WIN_SPOTIFY_API = False
    return _WIN_SPOTIFY_API


def _detect_windows() -> Optional[Dict[str, str]]:
    api = _get_win_spotify_api()
    if not api:
        return None
    ctypes, wintypes, user32, kernel32, EnumWindowsProc = api
    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000

    spotify_hits = []
    browser_hits = []
    spotify_open = [False]
    name_buf = ctypes.create_unicode_buffer(512)
    exe_buf = ctypes.create_unicode_buffer(512)
    pid_out = wintypes.DWORD(0)

    def _exe_name(pid: int) -> str:
        cached = _PID_EXE_CACHE.get(pid)
        if cached is not None:
            return cached
        handle = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
        if not handle:
            return ""
        try:
            size = wintypes.DWORD(512)
            if kernel32.QueryFullProcessImageNameW(handle, 0, exe_buf, ctypes.byref(size)):
                name = os.path.basename(exe_buf.value).lower()
                if len(_PID_EXE_CACHE) >= 128:
                    _PID_EXE_CACHE.clear()
                _PID_EXE_CACHE[pid] = name
                return name
            return ""
        finally:
            kernel32.CloseHandle(handle)

    def _callback(hwnd, _lparam):
        if not user32.IsWindowVisible(hwnd):
            return True
        length = user32.GetWindowTextLengthW(hwnd)
        if length <= 0 or length >= 512:
            return True
        user32.GetWindowTextW(hwnd, name_buf, length + 1)
        title = name_buf.value
        if not title:
            return True
        # Fast pre-filter: skip OpenProcess for 95%+ of unrelated Windows apps!
        low_title = title.lower()
        if " - " not in title and "spotify" not in low_title:
            return True

        pid_out.value = 0
        user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid_out))
        if not pid_out.value:
            return True
        exe = _exe_name(pid_out.value)
        if exe == "spotify.exe":
            spotify_open[0] = True
            parsed = _parse_window_title(title)
            if parsed:
                parsed["paused"] = False
                spotify_hits.append(parsed)
                return False
        elif exe in _BROWSER_EXES and "spotify" in low_title:
            spotify_open[0] = True
            parsed = _parse_browser_spotify_title(title)
            if parsed:
                parsed["paused"] = False
                browser_hits.append(parsed)
        return True

    user32.EnumWindows(EnumWindowsProc(_callback), 0)
    if spotify_hits:
        return spotify_hits[0]
    if browser_hits:
        return browser_hits[0]
    if spotify_open[0]:
        return {"paused": True, "artist": "", "title": "", "song": ""}
    return None


def _linux_clean_env() -> dict:
    try:
        from core.optimization import OptimizationEngine
        return OptimizationEngine.clean_subprocess_env()
    except Exception:
        return dict(os.environ)


def _detect_linux() -> Optional[Dict[str, str]]:
    clean_env = _linux_clean_env()
    playerctl = shutil.which("playerctl")
    if playerctl:
        try:
            proc = subprocess.run(
                [playerctl, "--player=spotify,spotifyd,ncspot", "metadata", "--format", "{{status}}|{{artist}}|{{title}}|{{mpris:artUrl}}"],
                capture_output=True,
                text=True,
                timeout=1.5,
                env=clean_env,
            )
            if proc.returncode == 0 and proc.stdout.strip():
                parts = proc.stdout.strip().split("|", 3)
                st_low = parts[0].strip().lower() if parts else ""
                if len(parts) >= 3 and st_low in ("playing", "paused"):
                    res = _parse_song_parts(parts[1], parts[2])
                    if res is not None:
                        res["paused"] = (st_low != "playing")
                        if len(parts) == 4 and parts[3].strip():
                            res["art_url"] = parts[3].strip()
                        return res
                    if st_low == "paused":
                        return {"paused": True, "artist": "", "title": "", "song": ""}
        except Exception:
            pass

    gdbus = shutil.which("gdbus")
    if gdbus:
        try:
            st = subprocess.run(
                [
                    gdbus, "call", "--session",
                    "--dest", "org.mpris.MediaPlayer2.spotify",
                    "--object-path", "/org/mpris/MediaPlayer2",
                    "--method", "org.freedesktop.DBus.Properties.Get",
                    "org.mpris.MediaPlayer2.Player", "PlaybackStatus",
                ],
                capture_output=True,
                text=True,
                timeout=1.5,
                env=clean_env,
            )
            if st.returncode == 0 and "Playing" in st.stdout:
                md = subprocess.run(
                    [
                        gdbus, "call", "--session",
                        "--dest", "org.mpris.MediaPlayer2.spotify",
                        "--object-path", "/org/mpris/MediaPlayer2",
                        "--method", "org.freedesktop.DBus.Properties.Get",
                        "org.mpris.MediaPlayer2.Player", "Metadata",
                    ],
                    capture_output=True,
                    text=True,
                    timeout=1.5,
                    env=clean_env,
                )
                if md.returncode == 0:
                    raw = md.stdout
                    t_m = re.search(r"'xesam:title':\s*<'([^']*)'>", raw)
                    a_m = re.search(r"'xesam:artist':\s*<\[(?:'([^']*)')?", raw)
                    art_m = re.search(r"'mpris:artUrl':\s*<'([^']*)'>", raw)
                    title = t_m.group(1) if t_m else ""
                    artist = (a_m.group(1) or "") if a_m else ""
                    res = _parse_song_parts(artist, title)
                    if res is not None and art_m and art_m.group(1):
                        res["art_url"] = art_m.group(1).strip()
                    return res
        except Exception:
            pass
    return None


def get_spotify_now_playing() -> Optional[Dict[str, str]]:
    """Return {'artist', 'title', 'song', optional 'art_url'} for active Spotify playback, or None."""
    try:
        if sys.platform == "win32":
            return _detect_windows()
        if sys.platform.startswith("linux"):
            return _detect_linux()
    except Exception:
        return None
    return None


_ART_CACHE: Dict[str, Optional[bytes]] = {}
_ART_CACHE_ORDER: list = []


def fetch_spotify_artwork_bytes(artist: str, title: str, art_url: str = "") -> Optional[bytes]:
    """Fetch square album cover thumbnail bytes for the active track (zero API keys, tiny 8-entry cache)."""
    key = f"{(artist or '').strip().lower()}|{(title or '').strip().lower()}|{(art_url or '').strip()}"
    if not key.strip("|"):
        return None
    if key in _ART_CACHE:
        return _ART_CACHE[key]

    data: Optional[bytes] = None
    try:
        import urllib.parse
        import urllib.request
        import json as _json

        def _download(url: str, timeout: float = 2.6) -> Optional[bytes]:
            if not url:
                return None
            if url.startswith("file://"):
                fpath = urllib.parse.unquote(url[7:])
                if os.path.isfile(fpath):
                    with open(fpath, "rb") as fh:
                        return fh.read()
                return None
            req = urllib.request.Request(url, headers={"User-Agent": "LowCoreLauncher/1.3"})
            with urllib.request.urlopen(req, timeout=timeout) as resp:
                if getattr(resp, "status", 200) == 200:
                    raw = resp.read(2_000_000)
                    return raw if raw else None
            return None

        # 1. Direct art URL (Linux MPRIS)
        if art_url:
            data = _download(art_url)

        # 2. Public iTunes Search API (fast, free, high-res 300x300 official album art)
        query = " ".join(p for p in ((artist or "").strip(), (title or "").strip()) if p).strip()
        if data is None and query:
            qs = urllib.parse.urlencode({"term": query, "entity": "song", "limit": "1"})
            req = urllib.request.Request(
                f"https://itunes.apple.com/search?{qs}",
                headers={"User-Agent": "LowCoreLauncher/1.3"},
            )
            with urllib.request.urlopen(req, timeout=2.6) as resp:
                payload = _json.loads(resp.read().decode("utf-8", errors="ignore"))
                results = payload.get("results") or []
                if results:
                    u = str(results[0].get("artworkUrl100") or results[0].get("artworkUrl60") or "")
                    if u:
                        u = u.replace("100x100bb", "300x300bb").replace("60x60bb", "300x300bb")
                        data = _download(u)

        # 3. Fallback: Public Deezer Track Search
        if data is None and query:
            qs = urllib.parse.urlencode({"q": query, "limit": "1"})
            req = urllib.request.Request(
                f"https://api.deezer.com/search?{qs}",
                headers={"User-Agent": "LowCoreLauncher/1.3"},
            )
            with urllib.request.urlopen(req, timeout=2.6) as resp:
                payload = _json.loads(resp.read().decode("utf-8", errors="ignore"))
                items = payload.get("data") or []
                if items:
                    alb = items[0].get("album") or {}
                    u = str(alb.get("cover_medium") or alb.get("cover_big") or alb.get("cover") or "")
                    if u:
                        data = _download(u)
    except Exception:
        data = None

    _ART_CACHE[key] = data
    _ART_CACHE_ORDER.append(key)
    while len(_ART_CACHE_ORDER) > 4:
        old = _ART_CACHE_ORDER.pop(0)
        _ART_CACHE.pop(old, None)
    return data


def send_spotify_media_key(action: str) -> bool:
    """Send Prev / Play-Pause / Next media command on Windows or Linux."""
    act = (action or "").strip().lower()
    try:
        if sys.platform == "win32":
            import ctypes

            vk_map = {"prev": 0xB1, "play_pause": 0xB3, "next": 0xB0}
            vk = vk_map.get(act)
            if vk is None:
                return False
            user32 = ctypes.WinDLL("user32", use_last_error=False)
            KEYEVENTF_EXTENDEDKEY = 0x0001
            KEYEVENTF_KEYUP = 0x0002
            user32.keybd_event(vk, 0, KEYEVENTF_EXTENDEDKEY, 0)
            user32.keybd_event(vk, 0, KEYEVENTF_EXTENDEDKEY | KEYEVENTF_KEYUP, 0)
            return True
        if sys.platform.startswith("linux"):
            playerctl = shutil.which("playerctl")
            cmd_map = {"prev": "previous", "play_pause": "play-pause", "next": "next"}
            cmd = cmd_map.get(act)
            if playerctl and cmd:
                subprocess.Popen(
                    [playerctl, "--player=spotify,spotifyd,ncspot", cmd],
                    stdout=subprocess.DEVNULL,
                    stderr=subprocess.DEVNULL,
                    env=_linux_clean_env(),
                )
                return True
    except Exception:
        return False
    return False


def format_spotify_rpc_state(track: Optional[Dict[str, str]], playing_mc: bool = False) -> str:
    """Format a compact Discord RPC line (<= 128 chars) for active Spotify playback."""
    if not track or track.get("paused"):
        return ""
    title = (track.get("title") or "").strip()
    artist = (track.get("artist") or "").strip()
    if title and artist:
        song = f"{title} by {artist}"
    else:
        song = title or artist
    if not song:
        return ""

    suffix = " while playing LowCore MC" if playing_mc else ""
    prefix = "🎵 Listening to "
    max_song = max(12, 128 - len(prefix) - len(suffix))
    if len(song) > max_song:
        song = song[: max_song - 1].rstrip() + "…"
    return f"{prefix}{song}{suffix}"

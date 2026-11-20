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


def _detect_windows() -> Optional[Dict[str, str]]:
    import ctypes
    from ctypes import wintypes

    user32 = ctypes.WinDLL("user32", use_last_error=False)
    kernel32 = ctypes.WinDLL("kernel32", use_last_error=False)
    PROCESS_QUERY_LIMITED_INFORMATION = 0x1000

    kernel32.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    kernel32.OpenProcess.restype = wintypes.HANDLE
    kernel32.QueryFullProcessImageNameW.argtypes = [wintypes.HANDLE, wintypes.DWORD, wintypes.LPWSTR, ctypes.POINTER(wintypes.DWORD)]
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

    EnumWindowsProc = ctypes.WINFUNCTYPE(wintypes.BOOL, wintypes.HWND, wintypes.LPARAM)
    user32.EnumWindows.argtypes = [EnumWindowsProc, wintypes.LPARAM]
    user32.EnumWindows.restype = wintypes.BOOL
    spotify_hits = []
    browser_hits = []

    def _exe_name(pid: int) -> str:
        handle = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid)
        if not handle:
            return ""
        try:
            buf = ctypes.create_unicode_buffer(512)
            size = wintypes.DWORD(512)
            if kernel32.QueryFullProcessImageNameW(handle, 0, buf, ctypes.byref(size)):
                return os.path.basename(buf.value).lower()
            return ""
        finally:
            kernel32.CloseHandle(handle)

    def _callback(hwnd, _lparam):
        if not user32.IsWindowVisible(hwnd):
            return True
        length = user32.GetWindowTextLengthW(hwnd)
        if length <= 0 or length > 512:
            return True
        buf = ctypes.create_unicode_buffer(length + 1)
        user32.GetWindowTextW(hwnd, buf, length + 1)
        title = buf.value
        if not title:
            return True

        pid = wintypes.DWORD(0)
        user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))
        if not pid.value:
            return True
        exe = _exe_name(pid.value)
        if exe == "spotify.exe":
            parsed = _parse_window_title(title)
            if parsed:
                spotify_hits.append(parsed)
                return False
        elif exe in _BROWSER_EXES and "spotify" in title.lower():
            parsed = _parse_browser_spotify_title(title)
            if parsed:
                browser_hits.append(parsed)
        return True

    user32.EnumWindows(EnumWindowsProc(_callback), 0)
    if spotify_hits:
        return spotify_hits[0]
    if browser_hits:
        return browser_hits[0]
    return None


def _detect_linux() -> Optional[Dict[str, str]]:
    playerctl = shutil.which("playerctl")
    if playerctl:
        try:
            proc = subprocess.run(
                [playerctl, "--player=spotify,spotifyd,ncspot", "metadata", "--format", "{{status}}|{{artist}}|{{title}}"],
                capture_output=True,
                text=True,
                timeout=1.5,
            )
            if proc.returncode == 0 and proc.stdout.strip():
                parts = proc.stdout.strip().split("|", 2)
                if len(parts) == 3 and parts[0].strip().lower() == "playing":
                    return _parse_song_parts(parts[1], parts[2])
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
                )
                if md.returncode == 0:
                    raw = md.stdout
                    t_m = re.search(r"'xesam:title':\s*<'([^']*)'>", raw)
                    a_m = re.search(r"'xesam:artist':\s*<\[(?:'([^']*)')?", raw)
                    title = t_m.group(1) if t_m else ""
                    artist = (a_m.group(1) or "") if a_m else ""
                    return _parse_song_parts(artist, title)
        except Exception:
            pass
    return None


def get_spotify_now_playing() -> Optional[Dict[str, str]]:
    """Return {'artist', 'title', 'song'} for active Spotify playback, or None."""
    try:
        if sys.platform == "win32":
            return _detect_windows()
        if sys.platform.startswith("linux"):
            return _detect_linux()
    except Exception:
        return None
    return None


def format_spotify_rpc_state(track: Optional[Dict[str, str]], playing_mc: bool = False) -> str:
    """Format a compact Discord RPC line (<= 128 chars) for Spotify playback."""
    if not track:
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

import sys
import os
import platform
import getpass
import faulthandler
import tempfile
import traceback
from datetime import datetime
from typing import Optional

_CRASH_LOG_FH = None
_CRASH_LOG_PATH = ""
_WIN_MEM_FUNCS = None


def _ensure_std_streams() -> None:
    """GUI-subsystem Windows EXEs (--windows-console-mode=disable) start with sys.stdout/sys.stderr as None."""
    try:
        if sys.stdout is None:
            sys.stdout = open(os.devnull, "w", encoding="utf-8", errors="replace")
        if sys.stderr is None:
            sys.stderr = open(os.devnull, "w", encoding="utf-8", errors="replace")
    except Exception:
        pass


def _boot_log(msg: str) -> None:
    """Write timestamped boot diagnostics to launcher_crash.log for startup triage."""
    try:
        if _CRASH_LOG_FH is not None:
            _CRASH_LOG_FH.write(f"[boot {datetime.now().strftime('%H:%M:%S')}] {msg}\n")
            _CRASH_LOG_FH.flush()
    except Exception:
        pass


def _ensure_safe_cwd() -> None:
    """Ensure working directory is not Windows System32/SysWOW64/Temp or an unwritable directory."""
    try:
        cur = os.path.abspath(os.getcwd())
    except Exception:
        cur = ""
    low = cur.lower().replace("/", "\\")
    bad_cwd = (not cur) or ("\\system32" in low) or ("\\syswow64" in low)
    if not bad_cwd:
        return
    for cand in (
        os.path.dirname(os.path.realpath(sys.executable)),
        os.path.dirname(os.path.realpath(sys.argv[0])) if sys.argv else "",
        os.path.dirname(os.path.abspath(__file__)),
    ):
        if cand and os.path.isdir(cand):
            try:
                os.chdir(cand)
                return
            except Exception:
                pass


def _install_crash_handlers() -> str:
    """Record native segfaults and uncaught Python exceptions to ~/.lowcorelauncher/launcher_crash.log."""
    global _CRASH_LOG_FH, _CRASH_LOG_PATH
    if _CRASH_LOG_FH is not None:
        return _CRASH_LOG_PATH

    candidates = []
    try:
        home_dir = os.path.expanduser("~")
        if home_dir and home_dir != "~":
            candidates.append(os.path.join(home_dir, ".lowcorelauncher", "launcher_crash.log"))
    except Exception:
        pass
    if platform.system() == "Windows":
        for env_k in ("LOCALAPPDATA", "APPDATA"):
            val = str(os.environ.get(env_k) or "").strip()
            if val:
                candidates.append(os.path.join(val, "LowCoreLauncher", "launcher_crash.log"))
    candidates.append(os.path.join(tempfile.gettempdir(), "lowcore_launcher_crash.log"))

    for log_path in candidates:
        try:
            os.makedirs(os.path.dirname(log_path), exist_ok=True)
            _CRASH_LOG_FH = open(log_path, "a", encoding="utf-8", errors="replace")
            _CRASH_LOG_PATH = log_path
            try:
                faulthandler.enable(file=_CRASH_LOG_FH, all_threads=True)
            except Exception:
                pass
            break
        except Exception:
            _CRASH_LOG_FH = None
            continue

    prev_hook = sys.excepthook

    def _hook(exc_type, exc_val, exc_tb):
        try:
            if _CRASH_LOG_FH is not None:
                _CRASH_LOG_FH.write(f"\n=== Uncaught Exception ({datetime.now().isoformat()}) ===\n")
                traceback.print_exception(exc_type, exc_val, exc_tb, file=_CRASH_LOG_FH)
                _CRASH_LOG_FH.flush()
        except Exception:
            pass
        if prev_hook:
            try:
                prev_hook(exc_type, exc_val, exc_tb)
            except Exception:
                pass

    sys.excepthook = _hook
    return _CRASH_LOG_PATH


def _log_startup_error(title: str, exc: BaseException) -> str:
    log_path = _install_crash_handlers()
    try:
        if _CRASH_LOG_FH is not None:
            _CRASH_LOG_FH.write(f"\n=== {title} ({datetime.now().isoformat()}) ===\n")
            traceback.print_exception(type(exc), exc, exc.__traceback__, file=_CRASH_LOG_FH)
            _CRASH_LOG_FH.flush()
    except Exception:
        pass
    return log_path


def _show_fatal_startup_error(title: str, message: str, exc: Optional[BaseException] = None) -> None:
    log_path = _CRASH_LOG_PATH or os.path.join(os.path.expanduser("~"), ".lowcorelauncher", "launcher_crash.log")
    detail = str(exc or message or "").strip()
    extra_hint = ""
    low = detail.lower()
    if platform.system() == "Windows" and ("dll load failed" in low or "126" in low or ("qt" in low and "plugin" in low)):
        extra_hint = (
            "\n\nTip: If Windows is missing Qt/C++ runtime libraries, install Microsoft Visual C++ "
            "2015-2022 Redistributable (x64) or re-run LowCoreClientSetup.exe."
        )
    elif platform.system() == "Linux" and ("xcb" in low or "plugin" in low):
        extra_hint = (
            "\n\nTip: Install missing Qt6 XCB libraries in Terminal (without 'sudo apt update &&'):\n"
            "  sudo apt install -y libxcb-cursor0 libxcb-xinerama0 libxcb-icccm4 libxcb-image0 "
            "libxcb-keysyms1 libxcb-render-util0 libxcb-shape0 libxcb-util1 libxkbcommon-x11-0 libegl1 libgl1"
        )
    full_msg = f"{message}{extra_hint}\n\nCrash log:\n{log_path}"

    if platform.system() == "Windows":
        try:
            import ctypes
            from ctypes import wintypes
            u32 = ctypes.WinDLL("user32", use_last_error=False)
            u32.MessageBoxW.argtypes = [wintypes.HWND, wintypes.LPCWSTR, wintypes.LPCWSTR, wintypes.UINT]
            u32.MessageBoxW.restype = ctypes.c_int
            # MB_OK (0x0) | MB_ICONERROR (0x10) | MB_SETFOREGROUND (0x10000)
            u32.MessageBoxW(None, full_msg, title, 0x00010010)
            return
        except Exception:
            pass
    try:
        from PyQt6.QtWidgets import QApplication, QMessageBox
        if QApplication.instance() is not None:
            QMessageBox.critical(None, title, full_msg)
            return
    except Exception:
        pass
    try:
        sys.stderr.write(f"{title}: {full_msg}\n")
    except Exception:
        pass


def _configure_linux_qt_bootstrap() -> None:
    """
    Before importing PyQt6 on Linux:
      1. Preserve original LD_LIBRARY_PATH so child processes (Java/Minecraft/xdg-open) get a clean env.
      2. If any required Qt6 XCB shared library is missing on minimal distros (Mint/Ubuntu/Debian/etc.),
         append bundled ./xcb_fallback_libs and re-exec once so the dynamic linker loads them (even on direct binary runs).
      3. Select safe Wayland/X11 platform & software Qt defaults while recording defaulted keys.
    """
    if "LOWCORE_HAD_LD_LIBRARY_PATH" not in os.environ:
        orig_ld = os.environ.get("LD_LIBRARY_PATH")
        os.environ["LOWCORE_HAD_LD_LIBRARY_PATH"] = "1" if orig_ld is not None else "0"
        if orig_ld is not None:
            os.environ["LOWCORE_ORIG_LD_LIBRARY_PATH"] = orig_ld

    if os.environ.get("LOWCORE_XCB_REEXEC") != "1" and os.environ.get("LOWCORE_XCB_FALLBACK_ACTIVE") != "1":
        fallback_dir = ""
        for base in (
            getattr(sys, "_MEIPASS", None),
            os.path.dirname(os.path.realpath(sys.executable)),
            os.path.dirname(os.path.realpath(sys.argv[0])),
            os.path.dirname(os.path.abspath(__file__)),
        ):
            if base:
                cand = os.path.join(base, "xcb_fallback_libs")
                if os.path.isdir(cand):
                    fallback_dir = cand
                    break

        if fallback_dir:
            try:
                import ctypes
                required_xcb = (
                    "libxcb-cursor.so.0",
                    "libxcb-icccm.so.4",
                    "libxcb-image.so.0",
                    "libxcb-keysyms.so.1",
                    "libxcb-render-util.so.0",
                    "libxcb-xinerama.so.0",
                    "libxcb-shape.so.0",
                    "libxcb-util.so.1",
                    "libxcb-xkb.so.1",
                    "libxcb-randr.so.0",
                    "libxcb-xfixes.so.0",
                    "libxcb-sync.so.1",
                    "libxcb-render.so.0",
                    "libxcb-shm.so.0",
                    "libxkbcommon-x11.so.0",
                    "libxkbcommon.so.0",
                )
                missing_xcb = False
                for lib_name in required_xcb:
                    try:
                        ctypes.CDLL(lib_name)
                    except OSError:
                        missing_xcb = True
                        break
                if missing_xcb:
                    cur_ld = os.environ.get("LD_LIBRARY_PATH", "")
                    parts = [p for p in cur_ld.split(":") if p]
                    if fallback_dir not in parts:
                        parts.append(fallback_dir)
                    os.environ["LD_LIBRARY_PATH"] = ":".join(parts)
                    os.environ["LOWCORE_XCB_FALLBACK_ACTIVE"] = "1"
                    os.environ["LOWCORE_XCB_REEXEC"] = "1"
                    if sys.argv and os.path.realpath(sys.argv[0]) == os.path.realpath(sys.executable):
                        argv = [sys.executable] + sys.argv[1:]
                    else:
                        argv = [sys.executable] + sys.argv
                    os.execv(sys.executable, argv)
            except Exception:
                pass

    defaulted = {k.strip() for k in os.environ.get("LOWCORE_DEFAULTED_QT_ENV", "").split(",") if k.strip()}

    def _qt_default(key: str, val: str) -> None:
        if key not in os.environ:
            os.environ[key] = val
            defaulted.add(key)

    # Prevent Intel HD 2000/3000 & legacy Mesa XCB GLX/EGL drivers from crashing Qt6 on X11/XFCE.
    # Affects only the Qt launcher GUI — Minecraft/Java/LWJGL keeps full hardware OpenGL.
    _qt_default("QT_XCB_GL_INTEGRATION", "none")
    if "QT_QPA_PLATFORM" not in os.environ:
        if os.environ.get("WAYLAND_DISPLAY") and not os.environ.get("DISPLAY"):
            _qt_default("QT_QPA_PLATFORM", "wayland;xcb")
        elif os.environ.get("DISPLAY"):
            _qt_default("QT_QPA_PLATFORM", "xcb;wayland")
        elif os.environ.get("WAYLAND_DISPLAY"):
            _qt_default("QT_QPA_PLATFORM", "wayland;xcb")

    _qt_default("QT_OPENGL", "software")
    _qt_default("QT_QUICK_BACKEND", "software")
    _qt_default("QT_ENABLE_HIGHDPI_SCALING", "1")
    _qt_default("QT_AUTO_SCREEN_SCALE_FACTOR", "1")
    if defaulted:
        os.environ["LOWCORE_DEFAULTED_QT_ENV"] = ",".join(sorted(defaulted))


def _configure_windows_qt_bootstrap() -> None:
    """Isolate Windows Qt plugin/GL environment before importing PyQt6 so 3rd-party Qt installs never break startup."""
    try:
        import ctypes
        _ucrt = ctypes.CDLL("ucrtbase")
        if hasattr(_ucrt, "_set_FMA3_enable"):
            _ucrt._set_FMA3_enable.argtypes = [ctypes.c_int]
            _ucrt._set_FMA3_enable.restype = ctypes.c_int
            _ucrt._set_FMA3_enable(0)
    except Exception:
        pass

    # Clear system-wide Qt overrides left behind by other apps (Anaconda, OBS, Wireshark, etc.)
    for stale_key in (
        "QT_PLUGIN_PATH",
        "QT_QPA_PLATFORM_PLUGIN_PATH",
        "QML_IMPORT_PATH",
        "QML2_IMPORT_PATH",
        "QT_QPA_PLATFORMTHEME",
        "QT_STYLE_OVERRIDE",
        # Clear user-global QT_OPENGL/QSG_RHI_BACKEND if pointing to missing software opengl32sw.dll
        "QT_OPENGL",
        "QT_QUICK_BACKEND",
        "QSG_RHI_BACKEND",
    ):
        os.environ.pop(stale_key, None)

    qpa = str(os.environ.get("QT_QPA_PLATFORM") or "").strip().lower()
    if qpa and qpa not in ("windows", "offscreen", "minimal"):
        os.environ.pop("QT_QPA_PLATFORM", None)

    # Pin bundled Qt6 plugins when running as a compiled/portable folder so non-ASCII paths or shortcuts never miss qwindows.dll
    for base in (
        getattr(sys, "_MEIPASS", None),
        os.path.dirname(os.path.realpath(sys.executable)),
        os.path.dirname(os.path.abspath(__file__)),
    ):
        if not base:
            continue
        for rel in (
            os.path.join("PyQt6", "Qt6", "plugins"),
            os.path.join("qt6", "plugins"),
            "plugins",
        ):
            pdir = os.path.join(base, rel)
            if os.path.isdir(pdir) and os.path.isfile(os.path.join(pdir, "platforms", "qwindows.dll")):
                os.environ["QT_PLUGIN_PATH"] = pdir
                break
        if "QT_PLUGIN_PATH" in os.environ:
            break

    # Pure QWidget/Fusion uses Qt's built-in CPU raster backing store without needing opengl32sw.dll
    os.environ.setdefault("QT_ENABLE_HIGHDPI_SCALING", "1")
    os.environ.setdefault("QT_AUTO_SCREEN_SCALE_FACTOR", "1")
    # Prevent DirectWrite warnings from Windows legacy raster .FON fonts (e.g. 8514oem / Fixedsys)
    _existing_rules = str(os.environ.get("QT_LOGGING_RULES") or "").strip()
    _font_rules = "qt.qpa.fonts=false;qt.qpa.fonts.warning=false"
    if _existing_rules:
        if "qt.qpa.fonts" not in _existing_rules:
            os.environ["QT_LOGGING_RULES"] = f"{_existing_rules};{_font_rules}"
    else:
        os.environ["QT_LOGGING_RULES"] = _font_rules


_ensure_std_streams()
_ensure_safe_cwd()
_install_crash_handlers()

if "--safe-window" in sys.argv:
    os.environ["LOWCORE_SAFE_WINDOW"] = "1"
_FORCE_NEW_INSTANCE = ("--new-instance" in sys.argv) or (os.environ.get("LOWCORE_NEW_INSTANCE") == "1")
_boot_log(f"Booting LowCore on {platform.system()} {platform.release()} ({platform.machine()}), py={platform.python_version()}")

if platform.system() == "Windows":
    _configure_windows_qt_bootstrap()
elif platform.system() == "Linux":
    _configure_linux_qt_bootstrap()
else:
    os.environ.setdefault("QT_ENABLE_HIGHDPI_SCALING", "1")
    os.environ.setdefault("QT_AUTO_SCREEN_SCALE_FACTOR", "1")

import gc
try:
    from PyQt6.QtCore import Qt, QTimer, qInstallMessageHandler
    from PyQt6.QtWidgets import QApplication
    from PyQt6.QtGui import QFont, QIcon, QImage, QPixmap, QPixmapCache
    from PyQt6.QtNetwork import QLocalServer, QLocalSocket
    from core.config import ConfigManager
except Exception as _boot_exc:
    _log_startup_error("Top-Level Import Failure", _boot_exc)
    _show_fatal_startup_error(
        "LowCore Client — Startup Error",
        f"LowCore Client failed while loading required components:\n\n{_boot_exc}",
        _boot_exc,
    )
    sys.exit(1)


def _get_win_mem_funcs():
    """Initialize properly-typed 64-bit Windows memory trim functions once."""
    global _WIN_MEM_FUNCS
    if _WIN_MEM_FUNCS is not None:
        return _WIN_MEM_FUNCS
    if platform.system() != "Windows":
        _WIN_MEM_FUNCS = False
        return False
    try:
        import ctypes
        from ctypes import wintypes
        k32 = ctypes.WinDLL("kernel32", use_last_error=False)
        k32.GetCurrentProcess.argtypes = []
        k32.GetCurrentProcess.restype = wintypes.HANDLE
        k32.SetProcessWorkingSetSize.argtypes = [wintypes.HANDLE, ctypes.c_size_t, ctypes.c_size_t]
        k32.SetProcessWorkingSetSize.restype = wintypes.BOOL
        empty_ws = getattr(k32, "K32EmptyWorkingSet", None)
        if empty_ws is None:
            try:
                psapi = ctypes.WinDLL("psapi", use_last_error=False)
                empty_ws = getattr(psapi, "EmptyWorkingSet", None)
            except Exception:
                empty_ws = None
        if empty_ws is not None:
            empty_ws.argtypes = [wintypes.HANDLE]
            empty_ws.restype = wintypes.BOOL
        _WIN_MEM_FUNCS = (k32, empty_ws)
    except Exception:
        _WIN_MEM_FUNCS = False
    return _WIN_MEM_FUNCS


def _trim_ram_windows(empty_working_set: bool = True):
    try:
        gc.collect()
        QPixmapCache.clear()
        if platform.system() == "Windows":
            import ctypes
            funcs = _get_win_mem_funcs()
            if funcs:
                k32, empty_ws = funcs
                h = k32.GetCurrentProcess()
                k32.SetProcessWorkingSetSize(h, ctypes.c_size_t(-1), ctypes.c_size_t(-1))
                if empty_working_set and empty_ws is not None:
                    empty_ws(h)
        elif sys.platform.startswith("linux"):
            try:
                import ctypes
                libc = ctypes.CDLL("libc.so.6")
                if hasattr(libc, "malloc_trim"):
                    libc.malloc_trim(0)
            except Exception:
                pass
    except Exception:
        pass


def instance_key() -> str:
    """Per-user ASCII-safe name of the local socket used to detect an already-running launcher."""
    try:
        user = getpass.getuser()
    except Exception:
        user = "user"
    safe = "".join(c for c in user if c.isascii() and (c.isalnum() or c in "-_")) or "user"
    return f"lowcore-launcher-{safe}"


def notify_running_instance(key: str) -> bool:
    """If a healthy launcher instance is already running, ask it to show itself and return True."""
    try:
        sock = QLocalSocket()
        sock.connectToServer(key)
        if not sock.waitForConnected(150):
            return False

        if platform.system() == "Windows":
            try:
                import ctypes
                from ctypes import wintypes
                u32 = ctypes.WinDLL("user32", use_last_error=False)
                u32.AllowSetForegroundWindow.argtypes = [wintypes.DWORD]
                u32.AllowSetForegroundWindow.restype = wintypes.BOOL
                # ASFW_ANY = 0xFFFFFFFF — let the running launcher take foreground cleanly on 32/64-bit Windows
                u32.AllowSetForegroundWindow(0xFFFFFFFF)
            except Exception:
                pass

        sock.write(b"show")
        sock.flush()
        sock.waitForBytesWritten(250)
        got_reply = sock.waitForReadyRead(350) and (b"ok" in bytes(sock.readAll()))
        sock.waitForDisconnected(200)
        sock.abort()
        if got_reply:
            return True
        if _CRASH_LOG_FH is not None:
            try:
                _CRASH_LOG_FH.write(
                    f"\n=== Single-instance socket unresponsive ({datetime.now().isoformat()}) ===\n"
                )
                _CRASH_LOG_FH.flush()
            except Exception:
                pass
        return False
    except Exception:
        return False


def main():
    _install_crash_handlers()
    _boot_log("Entering main()")

    def _qt_msg_handler(msg_type, _ctx, msg_text):
        try:
            text = str(msg_text or "").strip()
            if not text:
                return
            low = text.lower()
            if "qt.qpa.fonts" in low or "directwrite" in low or "opengl" in low:
                return
            _boot_log(f"[Qt] {text}")
        except Exception:
            pass

    try:
        qInstallMessageHandler(_qt_msg_handler)
    except Exception:
        pass

    # Keep the official App ID so Windows binds the taskbar icon cleanly
    if platform.system() == "Windows":
        try:
            import ctypes
            from ctypes import wintypes
            sh32 = ctypes.WinDLL("shell32", use_last_error=False)
            sh32.SetCurrentProcessExplicitAppUserModelID.argtypes = [wintypes.LPCWSTR]
            sh32.SetCurrentProcessExplicitAppUserModelID.restype = ctypes.c_long
            sh32.SetCurrentProcessExplicitAppUserModelID("lowcore.launcher.client")
        except Exception:
            pass

    try:
        QApplication.setHighDpiScaleFactorRoundingPolicy(
            Qt.HighDpiScaleFactorRoundingPolicy.PassThrough
        )
    except Exception:
        pass

    try:
        app = QApplication(sys.argv)
        app.setStyle("Fusion")
        if platform.system() == "Windows":
            _default_font = QFont("Segoe UI", 9)
            _default_font.setStyleHint(QFont.StyleHint.SansSerif)
            _default_font.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
            app.setFont(_default_font)
        app.setQuitOnLastWindowClosed(False)
        QPixmapCache.setCacheLimit(2048)  # 2 MB cap keeps low-CPU PCs smooth without excessive RAM use
        _boot_log(f"QApplication created (platform={app.platformName()})")
    except Exception as exc:
        _log_startup_error("Qt Application Initialization Failure", exc)
        _show_fatal_startup_error(
            "LowCore Client — Qt Startup Error",
            f"Failed to initialize the LowCore interface:\n\n{exc}",
            exc,
        )
        sys.exit(1)

    # ---- Single instance: a second launch just brings the first window back ----
    key = instance_key()
    if not _FORCE_NEW_INSTANCE and notify_running_instance(key):
        _boot_log("Signaled existing launcher instance; exiting cleanly.")
        sys.exit(0)

    state = {"window": None, "pending_show": False}
    server = QLocalServer()
    server.setSocketOptions(QLocalServer.SocketOption.UserAccessOption)
    QLocalServer.removeServer(key)  # clears a stale socket left behind by a crash

    def show_existing_window():
        window = state["window"]
        if window is None:
            state["pending_show"] = True  # still starting up: show as soon as it exists
        else:
            window.show_from_tray()

    def on_new_connection():
        conn = server.nextPendingConnection()
        if conn is None:
            return
        try:
            if conn.waitForReadyRead(60):
                conn.readAll()
        except Exception:
            pass
        try:
            conn.write(b"ok")
            conn.flush()
            conn.waitForBytesWritten(300)
        except Exception:
            pass
        QTimer.singleShot(0, show_existing_window)
        conn.disconnected.connect(conn.deleteLater)
        conn.disconnectFromServer()

    server.newConnection.connect(on_new_connection)
    if not server.listen(key):
        try:
            QLocalServer.removeServer(key)
            server.listen(key)
        except Exception as srv_exc:
            _boot_log(f"QLocalServer listen warning: {srv_exc}")
    app._lowcore_instance_server = server  # type: ignore[attr-defined]
    app._lowcore_instance_key = key  # type: ignore[attr-defined]

    def _release_instance_server():
        try:
            server.close()
        except Exception:
            pass
        try:
            QLocalServer.removeServer(key)
        except Exception:
            pass

    def _on_about_to_quit():
        win = state.get("window")
        if win is not None and hasattr(win, "_shutdown_all_threads"):
            try:
                win._shutdown_all_threads()
            except Exception:
                pass
        _release_instance_server()

    app.aboutToQuit.connect(_on_about_to_quit)

    candidate_roots = [
        getattr(sys, "_MEIPASS", None),
        os.path.dirname(os.path.realpath(sys.executable)),
        os.path.dirname(os.path.realpath(sys.argv[0])),
        os.path.dirname(os.path.abspath(__file__)),
    ]
    try:
        config = ConfigManager()
        _startup_theme = str(config.get("theme_name") or config.get("theme") or "Dark Mode")
    except Exception:
        config = None
        _startup_theme = "Dark Mode"
    try:
        from core.theme_manager import ThemeManager as _TM
        _use_xmas_icon = _TM.should_use_christmas_logo(_startup_theme)
    except Exception:
        _use_xmas_icon = False

    target_icon = ""
    _icon_names = ("christmaslowcore.png", "logo.png", "logo.ico") if _use_xmas_icon else ("logo.png", "logo.ico")
    for root in candidate_roots:
        if not root:
            continue
        for fname in _icon_names:
            p = os.path.join(root, "assets", fname)
            if os.path.isfile(p):
                target_icon = p
                break
        if target_icon:
            break

    def _build_full_window_icon(path_str: str) -> QIcon:
        ico = QIcon()
        if not path_str or not os.path.isfile(path_str):
            return ico
        try:
            st = os.stat(path_str)
            cache_dir = os.path.join(
                getattr(config, "config_dir", os.path.join(os.path.expanduser("~"), ".lowcorelauncher")),
                "cache",
            )
            os.makedirs(cache_dir, exist_ok=True)
            base_tag = os.path.basename(path_str).replace(".", "_")
            cache_png = os.path.join(cache_dir, f"icon_{base_tag}_{int(st.st_mtime)}_{st.st_size}.png")
        except Exception:
            cache_png = ""

        argb = QImage(cache_png) if (cache_png and os.path.isfile(cache_png)) else QImage()
        if argb.isNull():
            img = QImage(path_str)
            if img.isNull():
                return QIcon(path_str)
            # Downscale oversized PNGs in C++ first so trimming/scaling is instant
            if max(img.width(), img.height()) > 256:
                img = img.scaled(256, 256, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation)
            argb = img.convertToFormat(QImage.Format.Format_ARGB32)
            iw, ih = argb.width(), argb.height()
            if iw > 0 and ih > 0:
                bpl = argb.bytesPerLine()
                buf = argb.constBits()
                buf.setsize(bpl * ih)
                raw = bytes(buf)
                min_x, min_y = iw, ih
                max_x, max_y = -1, -1
                # Little-endian ARGB32 stores alpha at offset +3 of every 4-byte pixel
                for yy in range(ih):
                    row_off = yy * bpl
                    alphas = raw[row_off + 3 : row_off + iw * 4 : 4]
                    if max(alphas) <= 18:
                        continue
                    if yy < min_y:
                        min_y = yy
                    max_y = yy
                    for xx in range(iw):
                        if alphas[xx] > 18:
                            if xx < min_x:
                                min_x = xx
                            break
                    for xx in range(iw - 1, -1, -1):
                        if alphas[xx] > 18:
                            if xx > max_x:
                                max_x = xx
                            break
                if max_x >= min_x and max_y >= min_y:
                    bw = max_x - min_x + 1
                    bh = max_y - min_y + 1
                    if bw > 12 and bh > 12:
                        cropped = argb.copy(min_x, min_y, bw, bh)
                        side = max(bw, bh)
                        sq = QImage(side, side, QImage.Format.Format_ARGB32)
                        sq.fill(0)
                        from PyQt6.QtGui import QPainter
                        p = QPainter(sq)
                        p.drawImage((side - bw) // 2, (side - bh) // 2, cropped)
                        p.end()
                        argb = sq
            if cache_png:
                try:
                    argb.save(cache_png, "PNG")
                except Exception:
                    pass
        for sz in (16, 24, 32, 48, 64, 128, 256):
            scaled = argb.scaled(sz, sz, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.SmoothTransformation)
            ico.addPixmap(QPixmap.fromImage(scaled))
        return ico

    startup_qicon = _build_full_window_icon(target_icon) if target_icon else QIcon()
    if not startup_qicon.isNull():
        app.setWindowIcon(startup_qicon)

    try:
        if config is None:
            config = ConfigManager()
        from ui.lowcore_shell import LowCoreShellWindow
        _boot_log("Constructing LowCoreShellWindow")
        window = LowCoreShellWindow(config)
        state["window"] = window

        if window.windowIcon().isNull() and not startup_qicon.isNull():
            window.setWindowIcon(startup_qicon)

        window.show()
        _boot_log(f"Window shown (translucent={getattr(window, '_supports_translucent', True)})")
        if hasattr(window, "ensure_visible_on_screen"):
            QTimer.singleShot(150, window.ensure_visible_on_screen)
        if state["pending_show"]:
            window.show_from_tray()
    except Exception as exc:
        traceback.print_exc()
        _log_startup_error("Startup Exception", exc)
        _show_fatal_startup_error(
            "LowCore Client — Startup Error",
            f"Failed to start LowCore Client:\n\n{exc}",
            exc,
        )
        sys.exit(1)

    # Gentle GC trim after initial boot without forcing active pages to slow low-space pagefiles
    QTimer.singleShot(2600, lambda: _trim_ram_windows(empty_working_set=False))
    exit_code = app.exec()
    if state.get("window") is not None and hasattr(state["window"], "_shutdown_all_threads"):
        try:
            state["window"]._shutdown_all_threads()
        except Exception:
            pass
    sys.exit(exit_code)


if __name__ == "__main__":
    main()

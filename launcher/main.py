import sys
import os
import platform
import getpass
import faulthandler
import traceback
from datetime import datetime

if platform.system() == "Windows":
    try:
        import ctypes
        _ucrt = ctypes.CDLL("ucrtbase")
        if hasattr(_ucrt, "_set_FMA3_enable"):
            _ucrt._set_FMA3_enable.argtypes = [ctypes.c_int]
            _ucrt._set_FMA3_enable.restype = ctypes.c_int
            _ucrt._set_FMA3_enable(0)
    except Exception:
        pass
elif platform.system() == "Linux":
    # Prevent Intel HD 2000/3000 & legacy Mesa XCB GLX/EGL drivers from crashing Qt6 on XFCE/X11.
    # Affects only the Qt launcher GUI — Minecraft/Java/LWJGL keeps full hardware OpenGL.
    os.environ.setdefault("QT_XCB_GL_INTEGRATION", "none")
    if os.environ.get("DISPLAY") and not os.environ.get("QT_QPA_PLATFORM"):
        os.environ.setdefault("QT_QPA_PLATFORM", "xcb;wayland")

# Prevent broken legacy Intel/AMD OpenGL drivers from crashing Qt on old Windows & Linux PCs
os.environ.setdefault("QT_OPENGL", "software")
os.environ.setdefault("QT_QUICK_BACKEND", "software")
os.environ.setdefault("QT_ENABLE_HIGHDPI_SCALING", "1")
os.environ.setdefault("QT_AUTO_SCREEN_SCALE_FACTOR", "1")

import gc
from PyQt6.QtCore import Qt, QTimer
from PyQt6.QtWidgets import QApplication
from PyQt6.QtGui import QIcon, QPixmapCache
from PyQt6.QtNetwork import QLocalServer, QLocalSocket
from core.config import ConfigManager

_CRASH_LOG_FH = None
_WIN_MEM_FUNCS = None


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


def _install_crash_handlers():
    """Record native segfaults and uncaught Python exceptions to ~/.lowcorelauncher/launcher_crash.log."""
    global _CRASH_LOG_FH
    try:
        log_dir = os.path.join(os.path.expanduser("~"), ".lowcorelauncher")
        os.makedirs(log_dir, exist_ok=True)
        log_path = os.path.join(log_dir, "launcher_crash.log")
        _CRASH_LOG_FH = open(log_path, "a", encoding="utf-8", errors="replace")
        faulthandler.enable(file=_CRASH_LOG_FH, all_threads=True)

        prev_hook = sys.excepthook

        def _hook(exc_type, exc_val, exc_tb):
            try:
                _CRASH_LOG_FH.write(f"\n=== Uncaught Exception ({datetime.now().isoformat()}) ===\n")
                traceback.print_exception(exc_type, exc_val, exc_tb, file=_CRASH_LOG_FH)
                _CRASH_LOG_FH.flush()
            except Exception:
                pass
            if prev_hook:
                prev_hook(exc_type, exc_val, exc_tb)

        sys.excepthook = _hook
    except Exception:
        pass


def instance_key() -> str:
    """Per-user name of the local socket used to detect an already-running launcher."""
    try:
        user = getpass.getuser()
    except Exception:
        user = "user"
    safe = "".join(c for c in user if c.isalnum() or c in "-_") or "user"
    return f"lowcore-launcher-{safe}"


def notify_running_instance(key: str) -> bool:
    """If a launcher is already running, ask it to show itself and return True."""
    sock = QLocalSocket()
    sock.connectToServer(key)
    if not sock.waitForConnected(100):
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
    sock.waitForBytesWritten(500)
    # The running launcher closes the connection after it has raised its window.
    sock.waitForDisconnected(1500)
    return True


def main():
    _install_crash_handlers()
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

    app = QApplication(sys.argv)
    app.setStyle("Fusion")
    app.setQuitOnLastWindowClosed(False)
    QPixmapCache.setCacheLimit(32)  # Keep Qt internal pixmap cache ultra-lean!

    # ---- Single instance: a second launch just brings the first window back ----
    key = instance_key()
    if notify_running_instance(key):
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
        show_existing_window()
        conn.disconnected.connect(conn.deleteLater)
        conn.disconnectFromServer()

    server.newConnection.connect(on_new_connection)
    server.listen(key)

    candidate_roots = [
        getattr(sys, "_MEIPASS", None),
        os.path.dirname(os.path.realpath(sys.executable)),
        os.path.dirname(os.path.realpath(sys.argv[0])),
        os.path.dirname(os.path.abspath(__file__)),
    ]
    target_icon = ""
    for root in candidate_roots:
        if not root:
            continue
        for fname in ("logo.png", "logo.ico"):
            p = os.path.join(root, "assets", fname)
            if os.path.isfile(p):
                target_icon = p
                break
        if target_icon:
            break
    if target_icon:
        app.setWindowIcon(QIcon(target_icon))

    try:
        config = ConfigManager()
        from ui.lowcore_shell import LowCoreShellWindow
        window = LowCoreShellWindow(config)
        state["window"] = window

        if window.windowIcon().isNull() and os.path.exists(target_icon):
            window.setWindowIcon(QIcon(target_icon))

        window.show()
        if state["pending_show"]:
            window.show_from_tray()
    except Exception as exc:
        traceback.print_exc()
        if _CRASH_LOG_FH is not None:
            try:
                _CRASH_LOG_FH.write(f"\n=== Startup Exception ({datetime.now().isoformat()}) ===\n")
                traceback.print_exc(file=_CRASH_LOG_FH)
                _CRASH_LOG_FH.flush()
            except Exception:
                pass
        try:
            from PyQt6.QtWidgets import QMessageBox
            QMessageBox.critical(None, "LowCore Client — Startup Error", f"Failed to start LowCore Client:\n\n{exc}")
        except Exception:
            pass
        sys.exit(1)

    # Single clean post-boot working-set trim once initial frame & imports settle (zero repeated foreground thrashing)
    QTimer.singleShot(2600, lambda: _trim_ram_windows(empty_working_set=True))
    sys.exit(app.exec())


if __name__ == "__main__":
    main()

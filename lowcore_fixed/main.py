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

from PyQt6.QtWidgets import QApplication
from PyQt6.QtGui import QIcon
from PyQt6.QtNetwork import QLocalServer, QLocalSocket
from core.config import ConfigManager

_CRASH_LOG_FH = None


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
    if not sock.waitForConnected(500):
        return False

    if platform.system() == "Windows":
        try:
            import ctypes
            # Let the running launcher take the foreground (Windows blocks background focus steals).
            ctypes.windll.user32.AllowSetForegroundWindow(-1)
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
            ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID("lowcore.launcher.client")
        except Exception:
            pass

    app = QApplication(sys.argv)
    app.setStyle("Fusion")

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

    config = ConfigManager()
    use_classic = "--classic" in sys.argv
    if use_classic:
        from ui.main_window import MainWindow
        window = MainWindow(config)
    else:
        from ui.lowcore_shell import LowCoreShellWindow
        window = LowCoreShellWindow(config)
    state["window"] = window

    if window.windowIcon().isNull() and os.path.exists(target_icon):
        window.setWindowIcon(QIcon(target_icon))

    window.show()
    if state["pending_show"]:
        window.show_from_tray()

    sys.exit(app.exec())


if __name__ == "__main__":
    main()

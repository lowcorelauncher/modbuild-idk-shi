"""
LowCore Launcher — Redesigned Ultra-Lightweight Desktop Shell (PyQt6)

Complete feature parity with LowCore Client + modern Obsidian UI:
- Official LowCore logo + crisp anti-aliased QPainter vector icons (zero bland text buttons).
- Full-bleed artwork hero & rounded instance cards with gorgeous procedural voxel fallback.
- Smooth finite 140–220ms hover/crossfade animations (zero idle CPU, zero offscreen blur framebuffers).
- Strictly bounded LeanPixmapCache + OS working-set trim (targets < 60–80 MB idle RAM).
- Full feature set: Microsoft Device-Code & Offline accounts + live 2D Minecraft skin avatar,
  all Mojang Minecraft versions fetched live, Import Instances (Prism/MultiMC/Modrinth/CurseForge/Lunar/Vanilla),
  1-Click Full FPS Optimizer with Safe Multiplayer Mode, v1.3.3 Risky Mod Scanner & Cleanup,
  Mod Hub (Mods / Shaders / Resource Packs) with Ban-Risk Warning, Kill Running Process,
  Multicore/GC/Hardware Auto-Tune, Quick-Play Server + Live Ping, Discord Rich Presence + Privacy,
  Horizon (Rust) bridge, LowCore Pro / Experimental license redemption, Proxy settings, and In-Place Auto-Updater.
"""

from __future__ import annotations

import ctypes
import gc
import json
import math
import os
import shutil
import subprocess
import sys
import threading
import time
import webbrowser
from collections import OrderedDict
from typing import Any, Dict, List, Optional, Tuple

import requests
from PyQt6.QtCore import (
    QEasingCurve,
    QEvent,
    QPoint,
    QPointF,
    QRect,
    QRectF,
    Qt,
    QThread,
    QTimer,
    QVariantAnimation,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QAction,
    QColor,
    QFont,
    QIcon,
    QImage,
    QLinearGradient,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
    QPolygonF,
    QRadialGradient,
)
from PyQt6.QtWidgets import (
    QApplication,
    QFileDialog,
    QFrame,
    QGridLayout,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QMainWindow,
    QMenu,
    QPlainTextEdit,
    QProgressBar,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QStackedWidget,
    QSystemTrayIcon,
    QVBoxLayout,
    QWidget,
)

from ui.main_tabs_views import ConsoleTabView, DonationsTabView, PremiumTabView
from ui.settings_view import BuiltInSettingsView, RAM_PRESETS
from ui.shell_overlays import (
    AnimatedDropdown,
    InAppModalOverlay,
    InAppToast,
    NotificationsDrawer,
    RoundedShellFrame,
    SmoothAnimatedStack,
)
from ui.wardrobe_view import WardrobeView

from core.auth_service import AuthService
from core.avatar_service import AvatarService
from core.config import ConfigManager
from core.full_optimizer import (
    apply_full_optimization,
    get_server_risk_warning,
    remove_risky_mods_from_instances,
    scan_instances_for_risky_mods,
)
from core.game_launcher import GameLauncher, ping_minecraft_server
from core.instance_manager import InstanceManager
from core.java_manager import JavaManager
from core.modrinth_service import MODRINTH_API, ModrinthService
from core.optimization import OptimizationEngine
from core.stats_tracker import StatsTracker
from core.theme_manager import ThemeManager
from core.version import APP_VERSION, UPDATE_MANIFEST_URL
from core.version_downloader import MANIFEST_URL, VersionDownloader

THEMES = ThemeManager.THEMES

try:
    from core import horizon_bridge
except Exception:
    horizon_bridge = None

try:
    from core import importer as core_importer
except Exception:
    core_importer = None

try:
    from core import updater as core_updater
except Exception:
    core_updater = None

try:
    from core.discord_rpc import DiscordRPCManager
except Exception:
    DiscordRPCManager = None

try:
    from core.license import LicenseManager
except Exception:
    LicenseManager = None

try:
    from core import i18n as core_i18n
except Exception:
    core_i18n = None


V133_CHANGELOG = (
    f"LowCore Client v{APP_VERSION} — What's New\n"
    "• Redesigned Obsidian Desktop Shell with full-bleed artwork, vector icons, and <80 MB idle memory.\n"
    "• Safe Multiplayer Mode: optimization installs skip anticheat-risky mods (Debugify, BadOptimizations, etc.) by default.\n"
    "• Added Multiplayer Ban-Risk confirmation warnings when installing potentially bannable mods.\n"
    "• Added 1-Click Risky Mod Scanner & Cleanup so existing instances can safely remove risky mods from earlier updates.\n"
    "• All classic LowCore tools integrated: Instance Importer, Full FPS Optimizer, Discord RPC, Horizon Bridge, Proxy, and Auto-Updater."
)


# ---------------------------------------------------------------------------
# OS Memory Trim & Asset Path Resolution
# ---------------------------------------------------------------------------

def trim_process_memory() -> None:
    """Release Python heap + hint OS to trim unused pages on Windows/Linux."""
    gc.collect()
    try:
        if sys.platform == "win32":
            k32 = ctypes.windll.kernel32
            handle = k32.GetCurrentProcess()
            k32.SetProcessWorkingSetSize(handle, ctypes.c_size_t(-1), ctypes.c_size_t(-1))
        elif sys.platform.startswith("linux"):
            libc = ctypes.CDLL("libc.so.6")
            if hasattr(libc, "malloc_trim"):
                libc.malloc_trim(0)
    except Exception:
        pass


def _candidate_asset_roots() -> List[str]:
    here = os.path.dirname(os.path.abspath(__file__))
    launcher_root = os.path.dirname(here)
    raw = [
        getattr(sys, "_MEIPASS", None),
        os.path.dirname(os.path.realpath(sys.executable)),
        os.path.dirname(os.path.realpath(sys.argv[0])) if sys.argv else None,
        os.path.dirname(os.path.abspath(sys.argv[0])) if sys.argv else None,
        launcher_root,
        os.path.join(launcher_root, "launcher"),
        os.getcwd(),
    ]
    out: List[str] = []
    for d in raw:
        if d and os.path.isdir(d) and d not in out:
            out.append(d)
    return out


def find_asset_file(*rel_parts: str) -> Optional[str]:
    for root in _candidate_asset_roots():
        cand = os.path.join(root, *rel_parts)
        if os.path.isfile(cand):
            return cand
    return None


ART_FILENAMES = [
    "hero_1214.jpg",
    "world_trial.jpg",
    "world_cherry.jpg",
    "world_warped.jpg",
]


# ---------------------------------------------------------------------------
# Config Account Compatibility Helpers (Dict Schema in ConfigManager)
# ---------------------------------------------------------------------------

def _cfg_get_accounts_dict(cfg: ConfigManager) -> Dict[str, dict]:
    raw = cfg.data.get("accounts")
    if isinstance(raw, dict):
        return raw
    if isinstance(raw, list):
        converted: Dict[str, dict] = {}
        for acc in raw:
            if isinstance(acc, dict):
                aid = str(acc.get("id") or acc.get("name") or "")
                if aid:
                    converted[aid] = acc
        cfg.data["accounts"] = converted
        return converted
    cfg.data["accounts"] = {}
    return cfg.data["accounts"]


def _cfg_get_active_account(cfg: ConfigManager) -> Optional[dict]:
    accounts = _cfg_get_accounts_dict(cfg)
    active_raw = cfg.data.get("active_account")
    if isinstance(active_raw, dict):
        aid = str(active_raw.get("id") or active_raw.get("name") or "")
        if aid and aid in accounts:
            return accounts[aid]
        return active_raw
    if isinstance(active_raw, str) and active_raw:
        if active_raw in accounts:
            return accounts[active_raw]
        for acc in accounts.values():
            if acc.get("name") == active_raw:
                return acc
    if accounts:
        first_id = next(iter(accounts))
        cfg.data["active_account"] = first_id
        return accounts[first_id]
    return None


def _cfg_save(cfg: ConfigManager) -> None:
    if hasattr(cfg, "_save"):
        cfg._save(cfg.data)
    elif hasattr(cfg, "save"):
        cfg.save()


def _cfg_put_account(cfg: ConfigManager, acc: dict, set_active: bool = True) -> None:
    accounts = _cfg_get_accounts_dict(cfg)
    acc_copy = dict(acc)
    if acc_copy.get("type") == "microsoft":
        acc_copy["type"] = "ms"
    aid = str(acc_copy.get("id") or acc_copy.get("name") or "")
    if not aid:
        return
    acc_copy["id"] = aid
    accounts[aid] = acc_copy
    cfg.data["accounts"] = accounts
    if set_active:
        cfg.data["active_account"] = aid
    _cfg_save(cfg)


def _cfg_remove_account(cfg: ConfigManager, acc_id: str) -> None:
    accounts = _cfg_get_accounts_dict(cfg)
    accounts.pop(acc_id, None)
    cfg.data["accounts"] = accounts
    if cfg.data.get("active_account") == acc_id:
        cfg.data["active_account"] = next(iter(accounts), "")
    _cfg_save(cfg)


def _apply_proxy_env(cfg: ConfigManager) -> None:
    mode = str(cfg.data.get("proxy_mode", "none") or "none").lower()
    host = str(cfg.data.get("proxy_host", "") or "").strip()
    port = str(cfg.data.get("proxy_port", "") or "").strip()
    if mode in ("http", "socks5") and host and port:
        scheme = "socks5h" if mode == "socks5" else "http"
        url = f"{scheme}://{host}:{port}"
        os.environ["HTTP_PROXY"] = url
        os.environ["HTTPS_PROXY"] = url
    else:
        os.environ.pop("HTTP_PROXY", None)
        os.environ.pop("HTTPS_PROXY", None)


# ---------------------------------------------------------------------------
# Color & Typography Utilities
# ---------------------------------------------------------------------------

def _hex_to_qcolor(hex_str: str, alpha: int = 255) -> QColor:
    c = QColor(hex_str)
    if not c.isValid():
        c = QColor("#10B981")
    c.setAlpha(max(0, min(255, alpha)))
    return c


def _rgba_css(hex_str: str, alpha_float: float) -> str:
    c = _hex_to_qcolor(hex_str)
    return f"rgba({c.red()}, {c.green()}, {c.blue()}, {alpha_float:.3f})"


def _resolve_companion_accent(theme: Dict[str, Any]) -> str:
    explicit = theme.get("accent_secondary")
    if isinstance(explicit, str) and explicit.startswith("#"):
        return explicit
    base = QColor(theme.get("accent", "#10B981"))
    if not base.isValid():
        return "#06B6D4"
    h, s, v, _ = base.getHsv()
    if h < 0:
        return "#CBD5E1"
    h2 = (h + 18) % 360
    s2 = max(35, min(255, int(s * 0.88)))
    v2 = min(255, int(v * 1.16) + 12)
    return QColor.fromHsv(h2, s2, v2).name()


def _contrast_ink(hex_str: str) -> str:
    c = _hex_to_qcolor(hex_str)
    luma = 0.299 * c.red() + 0.587 * c.green() + 0.114 * c.blue()
    return "#06110E" if luma >= 148 else "#F8FAFC"


def _make_font(size_pt: int, weight: int = 500, letter_spacing: float = 0.0) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Sans Serif"])
    f.setPointSize(size_pt)
    f.setWeight(QFont.Weight(weight))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    if letter_spacing:
        f.setLetterSpacing(QFont.SpacingType.AbsoluteSpacing, letter_spacing)
    return f


def _format_duration_compact(seconds: int) -> str:
    s = max(0, int(seconds))
    if s < 60:
        return f"{s}s"
    mins = s // 60
    if mins < 60:
        return f"{mins}m"
    hrs = mins // 60
    rem_m = mins % 60
    return f"{hrs}h {rem_m}m" if rem_m else f"{hrs}h"


def _format_downloads(n: int) -> str:
    val = int(n or 0)
    if val >= 1_000_000:
        return f"{val / 1_000_000:.1f}M"
    if val >= 1_000:
        return f"{val / 1_000:.1f}K"
    return str(val)


# ---------------------------------------------------------------------------
# Crisp Anti-Aliased Vector Icon Factory
# ---------------------------------------------------------------------------

def make_vector_pixmap(kind: str, color: str = "#E2E8F0", size: int = 18) -> QPixmap:
    dpr = 2
    px = size * dpr
    img = QImage(px, px, QImage.Format.Format_ARGB32_Premultiplied)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.scale(dpr, dpr)

    c = QColor(color)
    pen = QPen(c, 1.75, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin)
    p.setPen(pen)
    p.setBrush(Qt.BrushStyle.NoBrush)
    m = float(size) / 18.0

    if kind == "bell":
        path = QPainterPath()
        path.moveTo(4.5 * m, 12.8 * m)
        path.lineTo(13.5 * m, 12.8 * m)
        path.lineTo(12.6 * m, 10.6 * m)
        path.lineTo(12.6 * m, 7.6 * m)
        path.cubicTo(12.6 * m, 5.2 * m, 11.1 * m, 3.6 * m, 9.0 * m, 3.6 * m)
        path.cubicTo(6.9 * m, 3.6 * m, 5.4 * m, 5.2 * m, 5.4 * m, 7.6 * m)
        path.lineTo(5.4 * m, 10.6 * m)
        path.closeSubpath()
        p.drawPath(path)
        p.drawArc(QRectF(7.4 * m, 13.0 * m, 3.2 * m, 2.5 * m), 200 * 16, 140 * 16)

    elif kind == "gear":
        # Authentic precision-machined 6-tooth Lucide mechanical gear (zero emoji look)
        cx, cy = 9.0 * m, 9.0 * m
        path = QPainterPath()
        teeth = 6
        r_outer = 6.9 * m
        r_inner = 5.1 * m
        pts = []
        for i in range(teeth):
            a0 = math.radians(i * (360.0 / teeth) - 12.0)
            a1 = math.radians(i * (360.0 / teeth) + 12.0)
            a2 = math.radians(i * (360.0 / teeth) + 21.0)
            a3 = math.radians((i + 1) * (360.0 / teeth) - 21.0)
            pts.extend([
                QPointF(cx + math.cos(a0) * r_outer, cy + math.sin(a0) * r_outer),
                QPointF(cx + math.cos(a1) * r_outer, cy + math.sin(a1) * r_outer),
                QPointF(cx + math.cos(a2) * r_inner, cy + math.sin(a2) * r_inner),
                QPointF(cx + math.cos(a3) * r_inner, cy + math.sin(a3) * r_inner),
            ])
        path.moveTo(pts[0])
        for pt in pts[1:]:
            path.lineTo(pt)
        path.closeSubpath()
        p.drawPath(path)
        p.drawEllipse(QPointF(cx, cy), 2.35 * m, 2.35 * m)

    elif kind == "sliders":
        for y, knob_x in ((5.2, 6.5), (9.0, 12.2), (12.8, 7.8)):
            p.drawLine(QPointF(3.2 * m, y * m), QPointF(14.8 * m, y * m))
            p.setBrush(c)
            p.drawEllipse(QPointF(knob_x * m, y * m), 1.6 * m, 1.6 * m)
            p.setBrush(Qt.BrushStyle.NoBrush)

    elif kind == "play":
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(c)
        p.drawPolygon(QPolygonF([QPointF(5.4 * m, 3.8 * m), QPointF(14.4 * m, 9.0 * m), QPointF(5.4 * m, 14.2 * m)]))

    elif kind == "stop":
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(c)
        p.drawRoundedRect(QRectF(4.6 * m, 4.6 * m, 8.8 * m, 8.8 * m), 1.8 * m, 1.8 * m)

    elif kind == "grid":
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(c)
        for gy in (4.5, 9.0, 13.5):
            for gx in (4.5, 9.0, 13.5):
                p.drawEllipse(QPointF(gx * m, gy * m), 1.45 * m, 1.45 * m)

    elif kind == "cards":
        for x, y in ((3.2, 3.2), (10.0, 3.2), (3.2, 10.0), (10.0, 10.0)):
            p.drawRoundedRect(QRectF(x * m, y * m, 4.8 * m, 4.8 * m), 1.2 * m, 1.2 * m)

    elif kind == "list":
        for y in (5.0, 9.0, 13.0):
            p.drawLine(QPointF(6.5 * m, y * m), QPointF(14.8 * m, y * m))
            p.setBrush(c)
            p.drawEllipse(QPointF(3.8 * m, y * m), 1.0 * m, 1.0 * m)
            p.setBrush(Qt.BrushStyle.NoBrush)

    elif kind == "folder":
        path = QPainterPath()
        path.moveTo(2.8 * m, 5.2 * m)
        path.lineTo(7.2 * m, 5.2 * m)
        path.lineTo(8.7 * m, 6.8 * m)
        path.lineTo(15.2 * m, 6.8 * m)
        path.lineTo(15.2 * m, 13.8 * m)
        path.lineTo(2.8 * m, 13.8 * m)
        path.closeSubpath()
        p.drawPath(path)

    elif kind == "import":
        p.drawLine(QPointF(9.0 * m, 3.2 * m), QPointF(9.0 * m, 11.4 * m))
        p.drawLine(QPointF(5.8 * m, 8.4 * m), QPointF(9.0 * m, 11.4 * m))
        p.drawLine(QPointF(12.2 * m, 8.4 * m), QPointF(9.0 * m, 11.4 * m))
        p.drawLine(QPointF(3.6 * m, 14.4 * m), QPointF(14.4 * m, 14.4 * m))

    elif kind == "back":
        p.drawLine(QPointF(14.0 * m, 9.0 * m), QPointF(4.2 * m, 9.0 * m))
        p.drawLine(QPointF(8.2 * m, 5.0 * m), QPointF(4.2 * m, 9.0 * m))
        p.drawLine(QPointF(8.2 * m, 13.0 * m), QPointF(4.2 * m, 9.0 * m))

    elif kind == "search":
        p.drawEllipse(QPointF(8.0 * m, 8.0 * m), 4.4 * m, 4.4 * m)
        p.drawLine(QPointF(11.3 * m, 11.3 * m), QPointF(14.8 * m, 14.8 * m))

    elif kind == "plus":
        p.drawLine(QPointF(9.0 * m, 4.0 * m), QPointF(9.0 * m, 14.0 * m))
        p.drawLine(QPointF(4.0 * m, 9.0 * m), QPointF(14.0 * m, 9.0 * m))

    elif kind == "trash":
        p.drawLine(QPointF(3.6 * m, 5.2 * m), QPointF(14.4 * m, 5.2 * m))
        p.drawLine(QPointF(7.0 * m, 3.4 * m), QPointF(11.0 * m, 3.4 * m))
        p.drawRoundedRect(QRectF(5.0 * m, 5.2 * m, 8.0 * m, 9.4 * m), 1.2 * m, 1.2 * m)
        p.drawLine(QPointF(7.5 * m, 7.8 * m), QPointF(7.5 * m, 12.2 * m))
        p.drawLine(QPointF(10.5 * m, 7.8 * m), QPointF(10.5 * m, 12.2 * m))

    elif kind == "shield":
        poly = QPolygonF([
            QPointF(9.0 * m, 2.8 * m),
            QPointF(14.4 * m, 5.0 * m),
            QPointF(13.8 * m, 11.4 * m),
            QPointF(9.0 * m, 15.2 * m),
            QPointF(4.2 * m, 11.4 * m),
            QPointF(3.6 * m, 5.0 * m),
        ])
        p.drawPolygon(poly)

    elif kind == "clock":
        p.drawEllipse(QPointF(9.0 * m, 9.0 * m), 5.8 * m, 5.8 * m)
        p.drawLine(QPointF(9.0 * m, 5.6 * m), QPointF(9.0 * m, 9.2 * m))
        p.drawLine(QPointF(9.0 * m, 9.2 * m), QPointF(11.8 * m, 10.8 * m))

    elif kind == "calendar":
        p.drawRoundedRect(QRectF(3.4 * m, 4.4 * m, 11.2 * m, 10.4 * m), 1.6 * m, 1.6 * m)
        p.drawLine(QPointF(3.4 * m, 7.8 * m), QPointF(14.6 * m, 7.8 * m))
        p.drawLine(QPointF(6.5 * m, 2.8 * m), QPointF(6.5 * m, 5.2 * m))
        p.drawLine(QPointF(11.5 * m, 2.8 * m), QPointF(11.5 * m, 5.2 * m))

    elif kind == "globe":
        p.drawEllipse(QPointF(9.0 * m, 9.0 * m), 5.8 * m, 5.8 * m)
        p.drawEllipse(QPointF(9.0 * m, 9.0 * m), 2.8 * m, 5.8 * m)
        p.drawLine(QPointF(3.4 * m, 9.0 * m), QPointF(14.6 * m, 9.0 * m))

    elif kind == "bolt":
        p.drawPolygon(QPolygonF([
            QPointF(10.2 * m, 2.8 * m),
            QPointF(4.4 * m, 10.0 * m),
            QPointF(8.8 * m, 10.0 * m),
            QPointF(7.8 * m, 15.2 * m),
            QPointF(13.6 * m, 8.0 * m),
            QPointF(9.2 * m, 8.0 * m),
        ]))

    elif kind == "win_min":
        p.drawLine(QPointF(4.0 * m, 9.5 * m), QPointF(14.0 * m, 9.5 * m))

    elif kind == "win_max":
        p.drawRoundedRect(QRectF(4.4 * m, 4.4 * m, 9.2 * m, 9.2 * m), 1.6 * m, 1.6 * m)

    elif kind == "win_close":
        p.drawLine(QPointF(4.8 * m, 4.8 * m), QPointF(13.2 * m, 13.2 * m))
        p.drawLine(QPointF(13.2 * m, 4.8 * m), QPointF(4.8 * m, 13.2 * m))

    elif kind == "crown":
        path = QPainterPath()
        path.moveTo(2.8 * m, 13.5 * m)
        path.lineTo(3.6 * m, 6.0 * m)
        path.lineTo(6.8 * m, 9.2 * m)
        path.lineTo(9.0 * m, 4.4 * m)
        path.lineTo(11.2 * m, 9.2 * m)
        path.lineTo(14.4 * m, 6.0 * m)
        path.lineTo(15.2 * m, 13.5 * m)
        path.closeSubpath()
        p.drawPath(path)

    elif kind == "heart":
        path = QPainterPath()
        path.moveTo(9.0 * m, 14.8 * m)
        path.cubicTo(3.2 * m, 11.2 * m, 2.4 * m, 6.2 * m, 5.4 * m, 4.4 * m)
        path.cubicTo(7.2 * m, 3.4 * m, 8.6 * m, 4.7 * m, 9.0 * m, 5.8 * m)
        path.cubicTo(9.4 * m, 4.7 * m, 10.8 * m, 3.4 * m, 12.6 * m, 4.4 * m)
        path.cubicTo(15.6 * m, 6.2 * m, 14.8 * m, 11.2 * m, 9.0 * m, 14.8 * m)
        p.drawPath(path)

    elif kind == "user":
        p.drawEllipse(QPointF(9.0 * m, 6.0 * m), 2.8 * m, 2.8 * m)
        path = QPainterPath()
        path.moveTo(3.6 * m, 14.8 * m)
        path.cubicTo(3.6 * m, 11.6 * m, 6.0 * m, 10.4 * m, 9.0 * m, 10.4 * m)
        path.cubicTo(12.0 * m, 10.4 * m, 14.4 * m, 11.6 * m, 14.4 * m, 14.8 * m)
        p.drawPath(path)

    elif kind == "globe":
        p.drawEllipse(QPointF(9.0 * m, 9.0 * m), 6.0 * m, 6.0 * m)
        p.drawEllipse(QPointF(9.0 * m, 9.0 * m), 2.8 * m, 6.0 * m)
        p.drawLine(QPointF(3.2 * m, 9.0 * m), QPointF(14.8 * m, 9.0 * m))

    elif kind == "refresh":
        p.drawArc(QRectF(3.5 * m, 3.5 * m, 11.0 * m, 11.0 * m), 35 * 16, 290 * 16)
        p.drawLine(QPointF(13.8 * m, 4.0 * m), QPointF(14.4 * m, 7.2 * m))
        p.drawLine(QPointF(11.2 * m, 6.6 * m), QPointF(14.4 * m, 7.2 * m))

    elif kind == "sparkles":
        path = QPainterPath()
        path.moveTo(9.0 * m, 2.5 * m)
        path.quadTo(9.4 * m, 8.6 * m, 15.5 * m, 9.0 * m)
        path.quadTo(9.4 * m, 9.4 * m, 9.0 * m, 15.5 * m)
        path.quadTo(8.6 * m, 9.4 * m, 2.5 * m, 9.0 * m)
        path.quadTo(8.6 * m, 8.6 * m, 9.0 * m, 2.5 * m)
        p.drawPath(path)

    elif kind == "cape":
        path = QPainterPath()
        path.moveTo(5.2 * m, 3.0 * m)
        path.lineTo(12.8 * m, 3.0 * m)
        path.lineTo(14.2 * m, 15.0 * m)
        path.lineTo(9.0 * m, 12.8 * m)
        path.lineTo(3.8 * m, 15.0 * m)
        path.closeSubpath()
        p.drawPath(path)

    elif kind == "image":
        p.drawRoundedRect(QRectF(2.8 * m, 3.4 * m, 12.4 * m, 11.2 * m), 2.0 * m, 2.0 * m)
        p.drawEllipse(QPointF(6.5 * m, 6.8 * m), 1.2 * m, 1.2 * m)
        p.drawLine(QPointF(3.4 * m, 13.4 * m), QPointF(7.8 * m, 9.4 * m))
        p.drawLine(QPointF(7.8 * m, 9.4 * m), QPointF(11.0 * m, 12.0 * m))
        p.drawLine(QPointF(10.0 * m, 11.2 * m), QPointF(12.4 * m, 8.8 * m))
        p.drawLine(QPointF(12.4 * m, 8.8 * m), QPointF(14.8 * m, 13.4 * m))

    elif kind == "terminal":
        p.drawRoundedRect(QRectF(2.6 * m, 3.6 * m, 12.8 * m, 10.8 * m), 2.0 * m, 2.0 * m)
        p.drawLine(QPointF(5.2 * m, 7.2 * m), QPointF(7.6 * m, 9.2 * m))
        p.drawLine(QPointF(7.6 * m, 9.2 * m), QPointF(5.2 * m, 11.2 * m))
        p.drawLine(QPointF(9.2 * m, 11.2 * m), QPointF(12.8 * m, 11.2 * m))

    elif kind == "logo_fallback":
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor("#D14D52"))
        p.drawPolygon(QPolygonF([
            QPointF(9.0 * m, 1.5 * m), QPointF(15.6 * m, 4.8 * m), QPointF(14.6 * m, 12.6 * m),
            QPointF(9.0 * m, 16.5 * m), QPointF(3.4 * m, 12.6 * m), QPointF(2.4 * m, 4.8 * m),
        ]))
        p.setBrush(QColor("#090C10"))
        p.drawPolygon(QPolygonF([
            QPointF(9.0 * m, 3.4 * m), QPointF(13.7 * m, 5.8 * m), QPointF(12.9 * m, 11.6 * m),
            QPointF(9.0 * m, 14.3 * m), QPointF(5.1 * m, 11.6 * m), QPointF(4.3 * m, 5.8 * m),
        ]))
        p.setBrush(QColor("#992930"))
        p.drawPolygon(QPolygonF([
            QPointF(5.6 * m, 6.2 * m), QPointF(8.2 * m, 8.0 * m), QPointF(9.0 * m, 11.4 * m),
            QPointF(9.8 * m, 8.0 * m), QPointF(12.4 * m, 6.2 * m), QPointF(10.2 * m, 12.2 * m),
            QPointF(7.8 * m, 12.2 * m),
        ]))

    p.end()
    pm = QPixmap.fromImage(img)
    pm.setDevicePixelRatio(dpr)
    return pm


def make_vector_icon(kind: str, color: str = "#E2E8F0", size: int = 18) -> QIcon:
    return QIcon(make_vector_pixmap(kind, color, size))


def load_lowcore_logo(size: int = 28) -> QPixmap:
    path = find_asset_file("assets", "logo.png")
    if path:
        pm = QPixmap(path)
        if not pm.isNull():
            dpr = 2
            scaled = pm.scaled(
                size * dpr,
                size * dpr,
                Qt.AspectRatioMode.KeepAspectRatio,
                Qt.TransformationMode.SmoothTransformation,
            )
            scaled.setDevicePixelRatio(dpr)
            return scaled
    return make_vector_pixmap("logo_fallback", "#D14D52", size)


# ---------------------------------------------------------------------------
# Procedural Voxel Landscape Generator (Guarantees Zero Blank Cards)
# ---------------------------------------------------------------------------

_PROCEDURAL_PALETTES = [
    ("#07131B", "#0E2D38", "#10B981", "#06B6D4", "#0C212A", "#09151C"),
    ("#160E10", "#38211C", "#F59E0B", "#E07A3A", "#22171B", "#140E13"),
    ("#130E21", "#2F1D44", "#F472B6", "#38BDF8", "#1D1631", "#100D1E"),
    ("#08161A", "#123A3B", "#14B8A6", "#34D399", "#0D2428", "#071418"),
]


def render_procedural_backdrop(variant_idx: int, width: int, height: int) -> QPixmap:
    w = max(64, int(width))
    h = max(48, int(height))
    sky_top, sky_mid, glow_a, glow_b, hill_far, hill_near = _PROCEDURAL_PALETTES[
        variant_idx % len(_PROCEDURAL_PALETTES)
    ]

    img = QImage(w, h, QImage.Format.Format_RGB32)
    p = QPainter(img)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)

    sky = QLinearGradient(0, 0, w * 0.25, h)
    sky.setColorAt(0.0, QColor(sky_top))
    sky.setColorAt(0.55, QColor(sky_mid))
    sky.setColorAt(1.0, QColor("#090C10"))
    p.fillRect(0, 0, w, h, sky)

    sun_x = w * (0.68 if variant_idx % 2 == 0 else 0.74)
    sun_y = h * 0.34
    rad = QRadialGradient(QPointF(sun_x, sun_y), max(w, h) * 0.56)
    c_a = QColor(glow_a)
    c_a.setAlpha(135)
    c_b = QColor(glow_b)
    c_b.setAlpha(60)
    c_0 = QColor(glow_b)
    c_0.setAlpha(0)
    rad.setColorAt(0.0, c_a)
    rad.setColorAt(0.45, c_b)
    rad.setColorAt(1.0, c_0)
    p.fillRect(0, 0, w, h, rad)

    p.setPen(Qt.PenStyle.NoPen)
    for idx_beam in range(3):
        beam_grad = QLinearGradient(w * (0.42 + idx_beam * 0.14), 0, w * (0.62 + idx_beam * 0.12), h * 0.78)
        bc = QColor(glow_b if idx_beam % 2 == 0 else glow_a)
        bc.setAlpha(32)
        bc_end = QColor(glow_a)
        bc_end.setAlpha(0)
        beam_grad.setColorAt(0.0, bc)
        beam_grad.setColorAt(1.0, bc_end)
        p.setBrush(beam_grad)
        p.drawPolygon(QPolygonF([
            QPointF(w * (0.36 + idx_beam * 0.15), 0),
            QPointF(w * (0.48 + idx_beam * 0.15), 0),
            QPointF(w * (0.76 + idx_beam * 0.12), h * 0.85),
            QPointF(w * (0.60 + idx_beam * 0.12), h * 0.85),
        ]))

    block = max(6, int(min(w, h) / 22))
    cloud_col = QColor("#E2F5F8")
    cloud_col.setAlpha(28)
    p.setBrush(cloud_col)
    for cx_f, cy_f, cw_b in ((0.18, 0.16, 4), (0.56, 0.12, 5), (0.78, 0.22, 3), (0.38, 0.25, 3)):
        p.drawRect(int(w * cx_f), int(h * cy_f), cw_b * block, int(block * 0.75))

    far_pts: List[QPointF] = [QPointF(0, h)]
    steps = 16
    seed = (variant_idx + 1) * 7
    for i in range(steps + 1):
        x = (w * i) / steps
        wave = 0.50 + 0.15 * math.sin((i + seed) * 0.65) + 0.08 * math.cos((i * 1.4) + variant_idx)
        y = h * max(0.28, min(0.76, wave))
        if i > 0:
            far_pts.append(QPointF(x, far_pts[-1].y()))
        far_pts.append(QPointF(x, y))
    far_pts.append(QPointF(w, h))
    far_c = QColor(hill_far)
    far_c.setAlpha(225)
    p.setBrush(far_c)
    p.drawPolygon(QPolygonF(far_pts))

    spire_x = int(w * (0.64 if variant_idx % 2 == 0 else 0.58))
    spire_w = max(block * 4, int(w * 0.14))
    spire_y = int(h * 0.34)
    p.setBrush(QColor(hill_near))
    p.drawRect(spire_x, spire_y, spire_w, h - spire_y)
    p.drawRect(spire_x - int(spire_w * 0.42), spire_y + block * 2, int(spire_w * 0.45), h - spire_y)
    p.drawRect(spire_x + spire_w - 2, spire_y + block * 3, int(spire_w * 0.55), h - spire_y)

    win_c = QColor(glow_a)
    win_c.setAlpha(215)
    p.setBrush(win_c)
    for wy in range(spire_y + block, int(h * 0.72), block * 2):
        p.drawRect(spire_x + block, wy, max(4, block // 2), max(4, block // 2))
        if spire_w >= block * 4:
            p.drawRect(spire_x + block * 2 + 2, wy + block // 2, max(4, block // 2), max(4, block // 2))

    near_pts: List[QPointF] = [QPointF(0, h)]
    steps_n = 12
    for i in range(steps_n + 1):
        x = (w * i) / steps_n
        wave = 0.72 + 0.10 * math.cos((i + variant_idx * 3) * 0.85)
        y = h * max(0.58, min(0.88, wave))
        if i > 0:
            near_pts.append(QPointF(x, near_pts[-1].y()))
        near_pts.append(QPointF(x, y))
    near_pts.append(QPointF(w, h))
    p.setBrush(QColor("#0B1119"))
    p.drawPolygon(QPolygonF(near_pts))

    p.setBrush(QColor(glow_b))
    for k in range(10):
        px_f = ((k * 37 + variant_idx * 19) % 88 + 6) / 100.0
        py_f = ((k * 23 + variant_idx * 13) % 52 + 18) / 100.0
        r = max(1.5, block * 0.16)
        p.drawEllipse(QPointF(w * px_f, h * py_f), r, r)

    p.end()
    return QPixmap.fromImage(img)


# ---------------------------------------------------------------------------
# Bounded Lean Pixmap Cache
# ---------------------------------------------------------------------------

MOJANG_PATCH_NOTES_URL = "https://launchercontent.mojang.com/v2/javaPatchNotes.json"


def _version_art_cache_dir() -> str:
    d = os.path.join(os.path.expanduser("~"), ".lowcorelauncher", "version_art")
    os.makedirs(d, exist_ok=True)
    return d


def _normalize_ver_key(ver: str) -> str:
    v = re.sub(r"[^0-9A-Za-z._-]", "", str(ver or "").strip())
    return v


def _find_version_art_path(mc_version: str) -> Optional[str]:
    v = _normalize_ver_key(mc_version)
    if not v:
        return None
    cache_dir = _version_art_cache_dir()
    # 1. Exact or major.minor match in downloaded Mojang release art cache
    parts = v.split(".")
    candidates = [v]
    if len(parts) >= 2:
        candidates.append(f"{parts[0]}.{parts[1]}")
    for c in candidates:
        for ext in (".jpg", ".png", ".webp"):
            p = os.path.join(cache_dir, f"{c}{ext}")
            if os.path.isfile(p) and os.path.getsize(p) > 2048:
                return p
    # 2. Bundled official Mojang release art (e.g. 1.21.11 Mounts of Mayhem)
    for c in candidates:
        safe = c.replace(".", "_")
        for ext in (".png", ".jpg"):
            bundled = find_asset_file("assets", "art", f"ver_{safe}{ext}")
            if bundled:
                return bundled
    return None


class MojangVersionArtWorker(QThread):
    """Fetches official Mojang Java Edition release cover artwork from Mojang's official launcher feed."""

    art_updated = pyqtSignal()

    def __init__(self, versions: List[str], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.versions = list(dict.fromkeys(_normalize_ver_key(v) for v in versions if v))

    def run(self) -> None:
        if not self.versions:
            return
        cache_dir = _version_art_cache_dir()
        needed = [v for v in self.versions if not _find_version_art_path(v)]
        if not needed:
            return
        try:
            r = requests.get(MOJANG_PATCH_NOTES_URL, timeout=10)
            if r.status_code != 200:
                return
            entries = r.json().get("entries") or []
            url_by_ver: Dict[str, str] = {}
            for ent in entries:
                ev = _normalize_ver_key(str(ent.get("version") or ""))
                img_obj = ent.get("image") or {}
                iurl = str(img_obj.get("url") or "").strip()
                if ev and iurl:
                    if iurl.startswith("/"):
                        iurl = "https://launchercontent.mojang.com" + iurl
                    url_by_ver.setdefault(ev, iurl)
                    parts = ev.split(".")
                    if len(parts) >= 2:
                        url_by_ver.setdefault(f"{parts[0]}.{parts[1]}", iurl)

            changed = False
            for v in needed:
                parts = v.split(".")
                iurl = url_by_ver.get(v) or (url_by_ver.get(f"{parts[0]}.{parts[1]}") if len(parts) >= 2 else None)
                if not iurl:
                    continue
                try:
                    ir = requests.get(iurl, timeout=10)
                    if ir.status_code == 200 and len(ir.content) > 2048:
                        ext = ".png" if ir.content.startswith(b"\x89PNG") else ".jpg"
                        dst = os.path.join(cache_dir, f"{v}{ext}")
                        with open(dst, "wb") as f:
                            f.write(ir.content)
                        changed = True
                except Exception:
                    continue
            if changed:
                self.art_updated.emit()
        except Exception:
            pass


class LeanPixmapCache:
    def __init__(self, max_entries: int = 32):
        self._max = max_entries
        self._store: "OrderedDict[Tuple[str, str, int, int], QPixmap]" = OrderedDict()

    def get(self, scope: str, key: str, w: int, h: int) -> Optional[QPixmap]:
        ck = (scope, key, w, h)
        pm = self._store.get(ck)
        if pm is not None:
            self._store.move_to_end(ck)
        return pm

    def put(self, scope: str, key: str, w: int, h: int, pm: QPixmap) -> None:
        ck = (scope, key, w, h)
        self._store[ck] = pm
        self._store.move_to_end(ck)
        while len(self._store) > self._max:
            self._store.popitem(last=False)

    def load_artwork(
        self,
        scope: str,
        variant_idx: int,
        w: int,
        h: int,
        custom_path: str = "",
        mc_version: str = "",
    ) -> QPixmap:
        w = max(64, int(w))
        h = max(48, int(h))

        disk_path: Optional[str] = None
        cache_key = ""
        if custom_path and os.path.isfile(custom_path):
            disk_path = custom_path
            try:
                mt = int(os.path.getmtime(custom_path))
            except OSError:
                mt = 0
            cache_key = f"custom:{custom_path}:{mt}"
        if disk_path is None and mc_version:
            vp = _find_version_art_path(mc_version)
            if vp:
                disk_path = vp
                cache_key = f"ver:{vp}"
        if disk_path is None:
            fname = ART_FILENAMES[variant_idx % len(ART_FILENAMES)]
            disk_path = find_asset_file("assets", "art", fname)
            cache_key = f"art:{fname}"

        cached = self.get(scope, cache_key, w, h)
        if cached is not None and not cached.isNull():
            return cached

        pm: Optional[QPixmap] = None
        if disk_path:
            raw = QPixmap(disk_path)
            if not raw.isNull():
                pm = raw.scaled(
                    w,
                    h,
                    Qt.AspectRatioMode.KeepAspectRatioByExpanding,
                    Qt.TransformationMode.SmoothTransformation,
                )
                if pm.width() > w or pm.height() > h:
                    cx = max(0, (pm.width() - w) // 2)
                    cy = max(0, (pm.height() - h) // 2)
                    pm = pm.copy(cx, cy, w, h)

        if pm is None or pm.isNull():
            pm = render_procedural_backdrop(variant_idx, w, h)

        self.put(scope, cache_key, w, h, pm)
        return pm

    def purge_scope(self, scope: str) -> None:
        for k in [k for k in self._store if k[0] == scope]:
            self._store.pop(k, None)

    def clear_all(self) -> None:
        self._store.clear()


# ---------------------------------------------------------------------------
# Background Workers (All Garbage-Collected on Finish)
# ---------------------------------------------------------------------------

class LaunchWorker(QThread):
    progress = pyqtSignal(str, int)
    log_line = pyqtSignal(str)
    launched = pyqtSignal(object, float)
    refreshed_account = pyqtSignal(dict)
    finished_session = pyqtSignal(str, int)
    error = pyqtSignal(str)

    def __init__(
        self,
        base_dir: str,
        instance: Dict[str, Any],
        account: Dict[str, Any],
        config: Dict[str, Any],
        is_premium: bool = False,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.base_dir = base_dir
        self.instance = dict(instance)
        self.account = dict(account)
        self.config = dict(config)
        self.is_premium = is_premium
        self._proc: Any = None

    def kill_game(self) -> bool:
        try:
            if self._proc is not None and hasattr(self._proc, "terminate"):
                self._proc.terminate()
                return True
        except Exception:
            pass
        return False

    def run(self) -> None:
        inst_name = self.instance.get("name", "Instance")
        inst_path = self.instance.get("path", "")
        mc_version = str(self.instance.get("version", "1.21.4"))
        loader = str(self.instance.get("loader", "Fabric"))

        try:
            # 1. Horizon (Rust) instance bridge
            if horizon_bridge and horizon_bridge.is_horizon_instance(self.instance):
                self.progress.emit("Locating Horizon runtime...", 25)
                launcher_bin = horizon_bridge.find_launcher(self.config.get("horizon_launcher_path", ""))
                if not launcher_bin:
                    raise RuntimeError(
                        "Horizon launcher executable was not found. Configure its path in Settings → Horizon & Pro."
                    )
                self.progress.emit(f"Starting Horizon ({inst_name})...", 75)
                t0 = time.time()
                proc = horizon_bridge.start_play(
                    launcher_bin,
                    inst_name,
                    log_cb=lambda msg: self.log_line.emit(str(msg)),
                )
                self._proc = proc
                self.progress.emit("Running Horizon", 100)
                self.launched.emit(proc, t0)
                if proc is not None and hasattr(proc, "wait"):
                    proc.wait()
                self.finished_session.emit(inst_name, max(1, int(time.time() - t0)))
                return

            # 2. Refresh Microsoft token if needed
            acct = dict(self.account)
            if acct.get("type") in ("ms", "microsoft") and acct.get("refresh_token"):
                try:
                    self.progress.emit("Refreshing Microsoft session...", 10)
                    refreshed = AuthService.refresh_microsoft_token(acct["refresh_token"])
                    if refreshed and refreshed.get("access_token"):
                        acct.update(refreshed)
                        self.refreshed_account.emit(acct)
                except Exception as exc:
                    self.log_line.emit(f"[AUTH] Token refresh note: {exc}")

            # 3. Ensure Java runtime
            self.progress.emit(f"Checking Java runtime for MC {mc_version}...", 22)
            java_bin = JavaManager.ensure_java_runtime(
                mc_version,
                self.base_dir,
                status_cb=lambda msg, cur=0, tot=100: self.progress.emit(
                    str(msg), max(22, min(42, 22 + int((cur / max(1, tot)) * 20)))
                ),
            )

            # 4. Prepare loader profile
            self.progress.emit(f"Preparing {loader} for {mc_version}...", 45)
            im = InstanceManager(self.base_dir)
            version_id = im.prepare_instance_loader(
                inst_path,
                mc_version,
                loader,
                status_cb=lambda msg, cur=0, tot=100: self.progress.emit(
                    str(msg), max(45, min(62, 45 + int((cur / max(1, tot)) * 17)))
                ),
                java_bin=java_bin,
            )

            # 5. Verify/download Minecraft assets & libraries
            self.progress.emit(f"Verifying game files ({version_id})...", 64)
            downloader = VersionDownloader(
                self.base_dir,
                progress_callback=lambda msg, cur, tot: self.progress.emit(
                    str(msg), max(64, min(88, 64 + int((cur / max(1, tot)) * 24)))
                ),
            )
            downloader.install_version(version_id)

            # 6. Build tuned JVM args
            self.progress.emit("Applying LowCore JVM optimization flags...", 90)
            ram_mb = int(
                self.instance.get("ram_mb")
                or self.config.get("allocated_ram_mb")
                or self.config.get("ram_mb")
                or 4096
            )
            multicore = bool(self.config.get("multicore_enabled", True))
            cpu_threads = int(self.config.get("cpu_threads", 0) or 0)
            cpu_cores = int(self.config.get("cpu_cores", 0) or 0)
            gc_mode = str(self.config.get("gc_mode", "auto") or "auto")
            jvm_args = OptimizationEngine.build_high_tier_jvm_args(
                ram_mb=ram_mb,
                multicore_enabled=multicore,
                cpu_threads=cpu_threads,
                cpu_cores=cpu_cores,
                gc_mode=gc_mode,
                java_bin=java_bin,
            )

            # Custom resolution & Quick-Play server
            custom_res = None
            if self.config.get("custom_res_enabled"):
                custom_res = {
                    "width": int(self.config.get("res_width", 1280) or 1280),
                    "height": int(self.config.get("res_height", 720) or 720),
                }
            qp_server = None
            if self.config.get("quickplay_enabled") and self.config.get("quickplay_server"):
                qp_server = str(self.config.get("quickplay_server")).strip()

            # 7. Launch game process
            self.progress.emit(f"Launching {inst_name}...", 96)
            launcher = GameLauncher(self.base_dir, log_callback=lambda line: self.log_line.emit(str(line)))
            t0 = time.time()
            proc = launcher.launch(
                version_id=version_id,
                account=acct,
                jvm_args=jvm_args,
                instance_dir=inst_path,
                java_bin=java_bin,
                custom_res=custom_res,
                multicore_enabled=multicore,
                cpu_cores=cpu_cores,
                is_premium=self.is_premium,
                quickplay_server=qp_server,
            )
            self._proc = proc
            self.progress.emit("Game Running", 100)
            self.launched.emit(proc, t0)
            if proc is not None:
                proc.wait()
            self.finished_session.emit(inst_name, max(1, int(time.time() - t0)))
        except Exception as exc:
            self.error.emit(str(exc))


class VersionsFetchWorker(QThread):
    """Fetches ALL Mojang Minecraft versions from version_manifest_v2.json."""

    ready = pyqtSignal(list, list)  # (releases, all_versions)

    def run(self) -> None:
        try:
            r = requests.get(MANIFEST_URL, timeout=10)
            r.raise_for_status()
            vers = r.json().get("versions") or []
            releases = [v["id"] for v in vers if v.get("type") == "release" and v.get("id")]
            all_v = [v["id"] for v in vers if v.get("id")]
            self.ready.emit(releases, all_v)
        except Exception:
            fallback = ["1.21.4", "1.21.1", "1.21.5", "1.21.8", "1.21.11", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.16.5", "1.8.9"]
            self.ready.emit(fallback, fallback)


class FullOptimizeWorker(QThread):
    """Runs LowCore 1-Click Full FPS Optimization on an instance."""

    progress = pyqtSignal(str, int)
    done = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def __init__(
        self,
        base_dir: str,
        instance: dict,
        include_risky: bool = False,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.base_dir = base_dir
        self.instance = dict(instance)
        self.include_risky = include_risky

    def run(self) -> None:
        try:
            im = InstanceManager(self.base_dir)
            res = apply_full_optimization(
                root_dir=self.base_dir,
                instance_dir=self.instance.get("path", ""),
                mc_version=str(self.instance.get("version", "1.21.4")),
                loader=str(self.instance.get("loader", "Fabric")),
                inst_mgr=im,
                upgrade_vanilla_to_fabric=True,
                include_risky_mods=self.include_risky,
                progress_cb=lambda msg, cur, tot: self.progress.emit(
                    str(msg), int((cur / max(1, tot)) * 100)
                ),
            )
            self.done.emit(res or {})
        except Exception as exc:
            self.failed.emit(str(exc))


class ModHubFetchWorker(QThread):
    results_ready = pyqtSignal(list, int, bool)
    failed = pyqtSignal(str)

    def __init__(
        self,
        query: str,
        category: str,
        mc_version: str,
        loader: str,
        project_type: str = "mod",
        offset: int = 0,
        limit: int = 12,
        append: bool = False,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.query = query.strip()
        self.category = category
        self.mc_version = mc_version
        self.loader = (loader or "fabric").lower()
        self.project_type = project_type
        self.offset = offset
        self.limit = limit
        self.append = append

    def run(self) -> None:
        try:
            facets: List[List[str]] = [[f"project_type:{self.project_type}"]]
            if self.mc_version:
                facets.append([f"versions:{self.mc_version}"])
            if self.project_type == "mod" and self.loader and self.loader not in ("vanilla", "horizon"):
                facets.append([f"categories:{self.loader}"])
            cat_map = {
                "Optimization": "optimization",
                "Library": "library",
                "PvP": "combat",
                "Visuals": "decoration",
                "Utility": "utility",
                "World Gen": "worldgen",
            }
            cat_slug = cat_map.get(self.category) if self.project_type == "mod" else None
            if cat_slug:
                facets.append([f"categories:{cat_slug}"])

            params = {
                "query": self.query,
                "limit": self.limit,
                "offset": self.offset,
                "index": "relevance" if self.query else "downloads",
                "facets": json.dumps(facets),
            }
            resp = requests.get(
                f"{MODRINTH_API}/search",
                params=params,
                headers=ModrinthService._headers(),
                timeout=10,
            )
            resp.raise_for_status()
            payload = resp.json()
            lean_hits = [
                {
                    "project_id": h.get("project_id", ""),
                    "slug": h.get("slug", ""),
                    "title": h.get("title", "Untitled"),
                    "author": h.get("author", "Community"),
                    "description": h.get("description", ""),
                    "downloads": int(h.get("downloads", 0) or 0),
                    "icon_url": h.get("icon_url", "") or "",
                    "project_type": h.get("project_type", self.project_type),
                }
                for h in (payload.get("hits") or [])
            ]
            self.results_ready.emit(lean_hits, int(payload.get("total_hits", len(lean_hits))), self.append)
        except Exception as exc:
            self.failed.emit(str(exc))


class ModInstallWorker(QThread):
    status = pyqtSignal(str)
    done = pyqtSignal(str, list)
    failed = pyqtSignal(str, str)

    def __init__(
        self,
        project_id: str,
        mc_version: str,
        loader: str,
        target_dir: str,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.project_id = project_id
        self.mc_version = mc_version
        self.loader = loader
        self.target_dir = target_dir

    def run(self) -> None:
        try:
            files = ModrinthService.download_with_dependencies(
                self.project_id,
                self.mc_version,
                self.loader,
                self.target_dir,
                progress_cb=lambda msg: self.status.emit(str(msg)),
            )
            self.done.emit(self.project_id, files)
        except Exception as exc:
            self.failed.emit(self.project_id, str(exc))


class IconDownloadWorker(QThread):
    ready = pyqtSignal(str, QImage)

    def __init__(self, key: str, url: str, target_px: int = 42, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.key = key
        self.url = url
        self.target_px = target_px

    def run(self) -> None:
        try:
            r = requests.get(self.url, headers=ModrinthService._headers(), timeout=7)
            if r.status_code == 200 and r.content:
                img = QImage.fromData(r.content)
                if not img.isNull():
                    scaled = img.scaled(
                        self.target_px,
                        self.target_px,
                        Qt.AspectRatioMode.KeepAspectRatioByExpanding,
                        Qt.TransformationMode.SmoothTransformation,
                    )
                    self.ready.emit(self.key, scaled)
        except Exception:
            pass


class DeviceCodeLoginWorker(QThread):
    code_ready = pyqtSignal(str, str)
    status = pyqtSignal(str)
    succeeded = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._cancel = threading.Event()

    def cancel(self) -> None:
        self._cancel.set()

    def run(self) -> None:
        try:
            self.status.emit("Requesting Microsoft sign-in code...")
            flow = AuthService.start_device_code_flow()
            self.code_ready.emit(flow.get("user_code", ""), flow.get("verification_uri", "https://www.microsoft.com/link"))
            account = AuthService.poll_for_login(
                flow["device_code"],
                int(flow.get("interval", 5)),
                int(flow.get("expires_in", 900)),
                status_cb=lambda msg: self.status.emit(str(msg)),
                cancel_event=self._cancel,
            )
            if account:
                self.succeeded.emit(account)
        except Exception as exc:
            if not self._cancel.is_set():
                self.failed.emit(str(exc))


class UpdateCheckWorker(QThread):
    ready = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def run(self) -> None:
        try:
            if not core_updater or not UPDATE_MANIFEST_URL:
                self.ready.emit({"update_available": False, "latest_version": APP_VERSION})
                return
            info = core_updater.check_for_update(UPDATE_MANIFEST_URL, APP_VERSION)
            self.ready.emit(info or {})
        except Exception as exc:
            self.failed.emit(str(exc))


class UpdateApplyWorker(QThread):
    progress = pyqtSignal(str, int)
    done = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def __init__(self, info: dict, app_dir: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.info = dict(info)
        self.app_dir = app_dir

    def run(self) -> None:
        try:
            res = core_updater.apply_in_place_update(
                self.info,
                self.app_dir,
                progress_cb=lambda msg, cur, tot: self.progress.emit(str(msg), int((cur / max(1, tot)) * 100)),
            )
            self.done.emit(res or {})
        except Exception as exc:
            self.failed.emit(str(exc))


# ---------------------------------------------------------------------------
# Smooth Custom Widgets (Finite Hover/Crossfade Animations Only)
# ---------------------------------------------------------------------------

class SmoothNavTab(QPushButton):
    def __init__(self, text: str, accent: str, parent: Optional[QWidget] = None):
        super().__init__(text, parent)
        self._accent = accent
        self._text_col = "#F8FAFC"
        self._sub_col = "#8B98A9"
        self._active = False
        self._underline = 0.0
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(170)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFont(_make_font(9, 600))
        self.setFixedHeight(38)
        self.setFlat(True)
        self.setStyleSheet("background: transparent; border: none; padding: 0 9px;")

    def set_theme_accent(self, accent: str, text_col: str = "#F8FAFC", sub_col: str = "#8B98A9") -> None:
        self._accent = accent
        self._text_col = text_col
        self._sub_col = sub_col
        self.update()

    def set_active(self, active: bool) -> None:
        if self._active == active:
            return
        self._active = active
        self._anim.stop()
        self._anim.setStartValue(self._underline)
        self._anim.setEndValue(1.0 if active else 0.0)
        self._anim.start()
        self.update()

    def _on_anim(self, val: Any) -> None:
        self._underline = float(val)
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = self.rect()
        if self.underMouse() and not self._active:
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(_hex_to_qcolor(self._text_col, 16))
            p.drawRoundedRect(r.adjusted(1, 5, -1, -5), 8, 8)
        col = QColor(self._text_col) if (self._active or self.underMouse()) else QColor(self._sub_col)
        p.setPen(col)
        p.setFont(_make_font(9, 700 if self._active else 600))
        p.drawText(r, Qt.AlignmentFlag.AlignCenter, self.text())
        if self._underline > 0.01:
            bar_w = max(12.0, (r.width() - 16) * self._underline)
            x0 = (r.width() - bar_w) / 2.0
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(_hex_to_qcolor(self._accent))
            p.drawRoundedRect(QRectF(x0, r.height() - 3.2, bar_w, 2.6), 1.3, 1.3)
        p.end()


class IconTileButton(QPushButton):
    def __init__(
        self,
        icon_kind: str,
        tooltip: str = "",
        size: int = 34,
        icon_px: int = 16,
        danger_hover: bool = False,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._kind = icon_kind
        self._icon_px = icon_px
        self._danger = danger_hover
        self._accent = "#10B981"
        self._hover_t = 0.0
        self._dot = False
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(140)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self.setFixedSize(size, size)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        if tooltip:
            self.setToolTip(tooltip)
        self.setStyleSheet("background: transparent; border: none;")

    def set_accent(self, accent: str) -> None:
        self._accent = accent
        self.update()

    def set_dot(self, show: bool) -> None:
        self._dot = show
        self.update()

    def _on_anim(self, val: Any) -> None:
        self._hover_t = float(val)
        self.update()

    def enterEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(1.0)
        self._anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(0.0)
        self._anim.start()
        super().leaveEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = self.rect().adjusted(1, 1, -1, -1)
        if self._hover_t > 0.01:
            if self._danger:
                bg = QColor(239, 68, 68, int(210 * self._hover_t))
                bd = QColor(248, 113, 113, int(230 * self._hover_t))
            else:
                bg = QColor(255, 255, 255, int(22 * self._hover_t))
                bd = QColor(255, 255, 255, int(42 * self._hover_t))
            p.setBrush(bg)
            p.setPen(QPen(bd, 1.0))
            p.drawRoundedRect(QRectF(r), 8.0, 8.0)

        col = "#FFFFFF" if (self._hover_t > 0.4 or (self._danger and self._hover_t > 0.1)) else "#C4CFDD"
        pm = make_vector_pixmap(self._kind, col, self._icon_px)
        p.drawPixmap((self.width() - self._icon_px) // 2, (self.height() - self._icon_px) // 2, pm)
        if self._dot:
            p.setPen(QPen(QColor("#090C10"), 1.5))
            p.setBrush(_hex_to_qcolor(self._accent))
            p.drawEllipse(QPointF(self.width() - 8.5, 8.5), 3.4, 3.4)
        p.end()


class HeroLaunchButton(QPushButton):
    def __init__(self, text: str = "Launch", parent: Optional[QWidget] = None):
        super().__init__(text, parent)
        self._accent = "#10B981"
        self._companion = "#06B6D4"
        self._hover_t = 0.0
        self._pressed = False
        self._busy = False
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(165)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFixedHeight(48)
        self.setMinimumWidth(158)
        self.setStyleSheet("background: transparent; border: none;")

    def set_colors(self, accent: str, companion: str) -> None:
        self._accent = accent
        self._companion = companion
        self.update()

    def set_busy(self, busy: bool, label: str = "Launching...") -> None:
        self._busy = busy
        self.setEnabled(not busy)
        self.setText(label if busy else "Launch")
        self.update()

    def _on_anim(self, val: Any) -> None:
        self._hover_t = float(val)
        self.update()

    def enterEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(1.0)
        self._anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._pressed = False
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(0.0)
        self._anim.start()
        super().leaveEvent(event)

    def mousePressEvent(self, event) -> None:
        self._pressed = True
        self.update()
        super().mousePressEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        self._pressed = False
        self.update()
        super().mouseReleaseEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        press_dy = 1.5 if self._pressed else 0.0
        r = QRectF(self.rect()).adjusted(3.0, 3.0 + press_dy, -3.0, -3.0 + press_dy)

        # Painted soft outer ambient halo on hover
        if self.isEnabled():
            halo_alpha = int(38 + 68 * self._hover_t)
            p.setPen(QPen(_hex_to_qcolor(self._accent, halo_alpha), 4.0))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawRoundedRect(r.adjusted(-0.5, -0.5, 0.5, 0.5), 11.0, 11.0)

        c1 = _hex_to_qcolor(self._accent)
        c2 = _hex_to_qcolor(self._companion)
        if self._hover_t > 0.01 and self.isEnabled():
            c1 = c1.lighter(100 + int(15 * self._hover_t))
            c2 = c2.lighter(100 + int(15 * self._hover_t))
        if not self.isEnabled():
            c1.setAlpha(155)
            c2.setAlpha(155)

        grad = QLinearGradient(r.topLeft(), r.bottomRight())
        grad.setColorAt(0.0, c1)
        grad.setColorAt(1.0, c2)
        p.setPen(QPen(QColor(255, 255, 255, int(52 + 45 * self._hover_t)), 1.0))
        p.setBrush(grad)
        p.drawRoundedRect(r, 10.0, 10.0)

        sheen = QLinearGradient(r.topLeft(), QPointF(r.left(), r.top() + r.height() * 0.55))
        sheen.setColorAt(0.0, QColor(255, 255, 255, int(58 + 26 * self._hover_t)))
        sheen.setColorAt(1.0, QColor(255, 255, 255, 0))
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(sheen)
        p.drawRoundedRect(r.adjusted(1, 1, -1, -r.height() * 0.42), 9.0, 9.0)

        ink = _contrast_ink(self._accent)
        p.setPen(QColor(ink))
        p.setFont(_make_font(11, 700))
        txt = self.text()
        txt_w = p.fontMetrics().horizontalAdvance(txt)
        icon_sz = 14 if not self._busy else 0
        gap = 7 if icon_sz else 0
        start_x = (self.width() - (icon_sz + gap + txt_w)) / 2.0
        if icon_sz:
            p.drawPixmap(int(start_x), int((self.height() - icon_sz) / 2.0 + press_dy), make_vector_pixmap("play", ink, icon_sz))
        p.drawText(
            QRectF(start_x + icon_sz + gap, press_dy, txt_w + 4, self.height()),
            Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft,
            txt,
        )
        p.end()


class HeroBackdropCanvas(QWidget):
    """Full-bleed Minecraft artwork backdrop with ZERO-LAG pre-baked ambient lights & smooth crossfade."""

    def __init__(self, cache: LeanPixmapCache, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._cache = cache
        self._variant = 0
        self._custom_image = ""
        self._mc_version = ""
        self._accent = "#10B981"
        self._companion = "#06B6D4"
        self._bg_hex = "#090C10"
        self._corner_radius = 16.0
        self._prev_pm: Optional[QPixmap] = None
        self._curr_pm: Optional[QPixmap] = None
        self._fade = 1.0

        self._anim = QVariantAnimation(self)
        self._anim.setDuration(240)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_fade)
        self._anim.finished.connect(self._on_fade_done)

    def set_ambient_colors(self, accent: str, companion: str, bg_hex: str = "#090C10") -> None:
        changed = (accent != self._accent or companion != self._companion or bg_hex != self._bg_hex)
        self._accent = accent
        self._companion = companion
        self._bg_hex = bg_hex
        if changed:
            self._reload_pixmap()
            self.update()

    def set_corner_radius(self, radius: float) -> None:
        self._corner_radius = float(radius)
        self.update()

    def set_ambient_active(self, active: bool) -> None:
        # Static pre-baked ambient lighting uses 0% idle CPU — nothing to start/stop!
        pass

    def set_instance(self, variant_idx: int, custom_image: str = "", mc_version: str = "", animate: bool = True) -> None:
        if (
            variant_idx == self._variant
            and custom_image == self._custom_image
            and mc_version == self._mc_version
            and self._curr_pm is not None
        ):
            return
        self._prev_pm = self._curr_pm
        self._variant = variant_idx
        self._custom_image = custom_image or ""
        self._mc_version = mc_version or ""
        self._reload_pixmap()
        if animate and self._prev_pm is not None:
            self._anim.stop()
            self._fade = 0.0
            self._anim.setStartValue(0.0)
            self._anim.setEndValue(1.0)
            self._anim.start()
        else:
            self._prev_pm = None
            self._fade = 1.0
            self.update()

    def set_variant(self, variant_idx: int, animate: bool = True) -> None:
        self.set_instance(variant_idx, self._custom_image, self._mc_version, animate=animate)

    def _bake_hero_pixmap(self, base_pm: QPixmap, w: int, h: int) -> QPixmap:
        """Pre-bakes cinematic scrim + layered ambient light blooms ONCE into a single QPixmap (0% idle CPU!)."""
        baked = QPixmap(w, h)
        bg = _hex_to_qcolor(self._bg_hex)
        baked.fill(bg)
        p = QPainter(baked)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        p.drawPixmap(0, 0, w, h, base_pm)

        # Cinematic dark vignette scrims blended into active theme base color
        left_scrim = QLinearGradient(0, 0, w * 0.72, 0)
        left_scrim.setColorAt(0.0, QColor(bg.red(), bg.green(), bg.blue(), 224))
        left_scrim.setColorAt(0.42, QColor(bg.red(), bg.green(), bg.blue(), 132))
        left_scrim.setColorAt(1.0, QColor(bg.red(), bg.green(), bg.blue(), 34))
        p.fillRect(0, 0, w, h, left_scrim)

        vert_scrim = QLinearGradient(0, 0, 0, h)
        vert_scrim.setColorAt(0.0, QColor(bg.red(), bg.green(), bg.blue(), 115))
        vert_scrim.setColorAt(0.32, QColor(bg.red(), bg.green(), bg.blue(), 18))
        vert_scrim.setColorAt(0.68, QColor(bg.red(), bg.green(), bg.blue(), 155))
        vert_scrim.setColorAt(1.0, QColor(bg.red(), bg.green(), bg.blue(), 250))
        p.fillRect(0, 0, w, h, vert_scrim)

        # Authentic pre-baked ambient light blooms (zero lag!)
        p.setCompositionMode(QPainter.CompositionMode.CompositionMode_Screen)
        b1 = QRadialGradient(QPointF(w * 0.14, h * 0.48), max(w, h) * 0.42)
        b1.setColorAt(0.0, _hex_to_qcolor(self._accent, 78))
        b1.setColorAt(0.45, _hex_to_qcolor(self._accent, 28))
        b1.setColorAt(1.0, _hex_to_qcolor(self._accent, 0))
        p.fillRect(0, 0, w, h, b1)

        b2 = QRadialGradient(QPointF(w * 0.80, h * 0.24), max(w, h) * 0.36)
        b2.setColorAt(0.0, _hex_to_qcolor(self._companion, 58))
        b2.setColorAt(0.5, _hex_to_qcolor(self._companion, 18))
        b2.setColorAt(1.0, _hex_to_qcolor(self._companion, 0))
        p.fillRect(0, 0, w, h, b2)

        b3 = QRadialGradient(QPointF(w * 0.22 + (self._variant % 3) * (w * 0.25), h * 0.96), w * 0.34)
        b3.setColorAt(0.0, _hex_to_qcolor(self._accent, 72))
        b3.setColorAt(0.55, _hex_to_qcolor(self._companion, 22))
        b3.setColorAt(1.0, _hex_to_qcolor(self._accent, 0))
        p.fillRect(0, 0, w, h, b3)
        p.end()
        return baked

    def _reload_pixmap(self) -> None:
        w = max(640, min(1440, self.width() or 1180))
        h = max(360, min(860, self.height() or 680))
        raw = self._cache.load_artwork(
            "hero",
            self._variant,
            w,
            h,
            custom_path=self._custom_image,
            mc_version=self._mc_version,
        )
        self._curr_pm = self._bake_hero_pixmap(raw, w, h)

    def _on_fade(self, val: Any) -> None:
        self._fade = float(val)
        self.update()

    def _on_fade_done(self) -> None:
        self._prev_pm = None
        self.update()

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self._reload_pixmap()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        r = self.rect()

        if self._corner_radius > 0.5:
            rad = self._corner_radius
            clip = QPainterPath()
            clip.moveTo(0, 0)
            clip.lineTo(r.width(), 0)
            clip.lineTo(r.width(), r.height() - rad)
            clip.quadTo(r.width(), r.height(), r.width() - rad, r.height())
            clip.lineTo(rad, r.height())
            clip.quadTo(0, r.height(), 0, r.height() - rad)
            clip.closeSubpath()
            p.setClipPath(clip)

        p.fillRect(r, _hex_to_qcolor(self._bg_hex))
        if self._curr_pm is None:
            self._reload_pixmap()
        if self._prev_pm is not None and self._fade < 0.99:
            p.drawPixmap(r, self._prev_pm, self._prev_pm.rect())
            p.setOpacity(self._fade)
        if self._curr_pm is not None:
            p.drawPixmap(r, self._curr_pm, self._curr_pm.rect())
        p.setOpacity(1.0)
        p.end()


class ArtworkInstanceCard(QWidget):
    clicked = pyqtSignal(int)
    double_clicked = pyqtSignal(int)

    def __init__(
        self,
        index: int,
        title: str,
        subtitle: str,
        loader: str,
        variant_idx: int,
        cache: LeanPixmapCache,
        cache_scope: str = "dock",
        accent: str = "#10B981",
        selected: bool = False,
        height: int = 122,
        custom_image: str = "",
        mc_version: str = "",
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.index = index
        self.title = title
        self.subtitle = subtitle
        self.loader = loader
        self.variant_idx = variant_idx
        self._custom_image = custom_image or ""
        self._mc_version = mc_version or ""
        self._cache = cache
        self._scope = cache_scope
        self._accent = accent
        self._selected = selected
        self._hover_t = 0.0
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(175)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)

        self.setFixedHeight(height + 6)
        self.setMinimumWidth(190)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

    def _on_anim(self, val: Any) -> None:
        self._hover_t = float(val)
        self.update()

    def enterEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(1.0)
        self._anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(0.0)
        self._anim.start()
        super().leaveEvent(event)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self.clicked.emit(self.index)
        super().mousePressEvent(event)

    def mouseDoubleClickEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self.double_clicked.emit(self.index)
        super().mouseDoubleClickEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)

        lift = 3.5 * self._hover_t
        rect = QRectF(self.rect()).adjusted(2.0, 4.5 - lift, -2.0, -2.5 - lift)
        radius = 13.0

        # Subtle painted glow rim when selected or hovered
        if self._selected or self._hover_t > 0.05:
            g_alpha = int(75 if self._selected else 55 * self._hover_t)
            p.setPen(QPen(_hex_to_qcolor(self._accent, g_alpha), 3.2))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawRoundedRect(rect.adjusted(-0.5, -0.5, 0.5, 0.5), radius + 0.5, radius + 0.5)

        clip = QPainterPath()
        clip.addRoundedRect(rect, radius, radius)
        p.save()
        p.setClipPath(clip)

        pm = self._cache.load_artwork(
            self._scope,
            self.variant_idx,
            max(240, int(rect.width())),
            max(120, int(rect.height())),
            custom_path=self._custom_image,
            mc_version=self._mc_version,
        )
        zoom = 1.0 + 0.06 * self._hover_t
        zw = rect.width() * zoom
        zh = rect.height() * zoom
        p.drawPixmap(
            QRectF(rect.left() - (zw - rect.width()) / 2.0, rect.top() - (zh - rect.height()) / 2.0, zw, zh),
            pm,
            QRectF(pm.rect()),
        )

        scrim = QLinearGradient(rect.left(), rect.top(), rect.left(), rect.bottom())
        scrim.setColorAt(0.0, QColor(9, 12, 16, 18))
        scrim.setColorAt(0.45, QColor(9, 12, 16, 72))
        scrim.setColorAt(1.0, QColor(9, 12, 16, 232))
        p.fillRect(rect, scrim)

        # Diagonal glass sheen sweep on hover
        if self._hover_t > 0.04:
            sheen_x = rect.left() + rect.width() * (0.15 + 0.65 * self._hover_t)
            sheen = QRadialGradient(QPointF(sheen_x, rect.top() + 10), rect.width() * 0.45)
            sheen.setColorAt(0.0, QColor(255, 255, 255, int(36 * self._hover_t)))
            sheen.setColorAt(1.0, QColor(255, 255, 255, 0))
            p.fillRect(rect, sheen)

        if self._selected:
            glow = QLinearGradient(rect.left(), rect.bottom() - 40, rect.left(), rect.bottom())
            glow.setColorAt(0.0, _hex_to_qcolor(self._accent, 0))
            glow.setColorAt(1.0, _hex_to_qcolor(self._accent, 66))
            p.fillRect(QRectF(rect.left(), rect.bottom() - 40, rect.width(), 40), glow)

        loader_txt = self.loader.strip() or "Fabric"
        p.setFont(_make_font(8, 700))
        bw = p.fontMetrics().horizontalAdvance(loader_txt) + 18
        bh = 22
        bx = rect.right() - bw - 12
        by = rect.bottom() - bh - 12
        badge_rect = QRectF(bx, by, bw, bh)
        p.setPen(QPen(_hex_to_qcolor(self._accent, 155 if self._selected else 80), 1.0))
        p.setBrush(QColor(12, 18, 29, 215))
        p.drawRoundedRect(badge_rect, 7.0, 7.0)
        p.setPen(_hex_to_qcolor(self._accent) if self._selected else QColor("#CBD5E1"))
        p.drawText(badge_rect, Qt.AlignmentFlag.AlignCenter, loader_txt)

        text_right = bx - 10
        p.setFont(_make_font(12, 700))
        elided_title = p.fontMetrics().elidedText(
            self.title, Qt.TextElideMode.ElideRight, max(40, int(text_right - rect.left() - 14))
        )
        p.setPen(QColor("#F8FAFC"))
        p.drawText(
            QRectF(rect.left() + 14, rect.bottom() - 48, text_right - rect.left() - 14, 24),
            Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft,
            elided_title,
        )

        p.setFont(_make_font(9, 500))
        p.setPen(_hex_to_qcolor(self._accent) if self._selected else QColor("#94A3B8"))
        p.drawText(
            QRectF(rect.left() + 14, rect.bottom() - 26, text_right - rect.left() - 14, 18),
            Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft,
            self.subtitle,
        )
        p.restore()

        if self._selected:
            pen = QPen(_hex_to_qcolor(self._accent), 2.0)
        elif self._hover_t > 0.05:
            pen = QPen(_hex_to_qcolor(self._accent, int(95 + 125 * self._hover_t)), 1.5)
        else:
            pen = QPen(QColor(255, 255, 255, 36), 1.0)
        p.setPen(pen)
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawRoundedRect(rect, radius, radius)
        p.end()


class AllInstancesTile(QWidget):
    clicked = pyqtSignal()

    def __init__(self, accent: str = "#10B981", height: int = 122, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._accent = accent
        self._hover_t = 0.0
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(150)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self.setFixedSize(88, height + 6)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setToolTip("All Instances")

    def _on_anim(self, val: Any) -> None:
        self._hover_t = float(val)
        self.update()

    def enterEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(1.0)
        self._anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._anim.stop()
        self._anim.setStartValue(self._hover_t)
        self._anim.setEndValue(0.0)
        self._anim.start()
        super().leaveEvent(event)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self.clicked.emit()
        super().mousePressEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        lift = 6.0 - 3.5 * self._hover_t
        r = QRectF(1.5, lift + 1.0, self.width() - 3.0, self.height() - 6.0 - 2.0)
        bg = QColor(20, 26, 37, int(195 + 45 * self._hover_t))
        bd = _hex_to_qcolor(self._accent, int(185 * self._hover_t)) if self._hover_t > 0.1 else QColor(255, 255, 255, 34)
        p.setBrush(bg)
        p.setPen(QPen(bd, 1.35 if self._hover_t > 0.1 else 1.0))
        p.drawRoundedRect(r, 13.0, 13.0)
        col = "#FFFFFF" if self._hover_t > 0.35 else "#CBD5E1"
        icon_y = int(r.center().y() - 12)
        p.drawPixmap((self.width() - 24) // 2, icon_y, make_vector_pixmap("grid", col, 24))
        p.end()


class ArtworkBannerPreview(QWidget):
    def __init__(self, cache: LeanPixmapCache, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._cache = cache
        self._variant = 0
        self._custom_image = ""
        self._mc_version = ""
        self.setFixedHeight(144)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)

    def set_instance(self, variant_idx: int, custom_image: str = "", mc_version: str = "") -> None:
        self._variant = variant_idx
        self._custom_image = custom_image or ""
        self._mc_version = mc_version or ""
        self.update()

    def set_variant(self, variant_idx: int) -> None:
        self._variant = variant_idx
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        r = QRectF(self.rect()).adjusted(0.5, 0.5, -0.5, -0.5)
        clip = QPainterPath()
        clip.addRoundedRect(r, 11.0, 11.0)
        p.save()
        p.setClipPath(clip)
        pm = self._cache.load_artwork(
            "inspector",
            self._variant,
            max(280, int(r.width())),
            int(r.height()),
            custom_path=self._custom_image,
            mc_version=self._mc_version,
        )
        p.drawPixmap(r, pm, QRectF(pm.rect()))
        scrim = QLinearGradient(r.left(), r.top(), r.left(), r.bottom())
        scrim.setColorAt(0.0, QColor(9, 12, 16, 15))
        scrim.setColorAt(1.0, QColor(9, 12, 16, 155))
        p.fillRect(r, scrim)
        p.restore()
        p.setPen(QPen(QColor(255, 255, 255, 26), 1.0))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawRoundedRect(r, 11.0, 11.0)
        p.end()


class MiniBarChart(QWidget):
    def __init__(self, accent: str = "#10B981", companion: str = "#06B6D4", parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._accent = accent
        self._companion = companion
        self._labels: List[str] = []
        self._values: List[int] = []
        self._hover_idx: int = -1
        self._grow_t: float = 1.0
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(260)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_grow)
        self.setMinimumHeight(175)
        self.setMouseTracking(True)

    def _on_grow(self, val: Any) -> None:
        self._grow_t = float(val)
        self.update()

    def set_colors(self, accent: str, companion: str) -> None:
        self._accent = accent
        self._companion = companion
        self.update()

    def set_series(self, labels: List[str], values: List[int]) -> None:
        self._labels = list(labels)
        self._values = [max(0, int(v)) for v in values]
        self._hover_idx = -1
        self._anim.stop()
        self._grow_t = 0.0
        self._anim.setStartValue(0.0)
        self._anim.setEndValue(1.0)
        self._anim.start()

    def mouseMoveEvent(self, event) -> None:
        if not self._values:
            return
        plot_l, plot_r = 44, self.width() - 14
        span = max(1, plot_r - plot_l)
        rel_x = event.position().x() - plot_l
        idx = int((rel_x / span) * len(self._values))
        if 0 <= idx < len(self._values) and rel_x >= 0:
            if idx != self._hover_idx:
                self._hover_idx = idx
                self.update()
        elif self._hover_idx != -1:
            self._hover_idx = -1
            self.update()

    def leaveEvent(self, event) -> None:
        if self._hover_idx != -1:
            self._hover_idx = -1
            self.update()
        super().leaveEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        w, h = self.width(), self.height()
        pl, pt, pr, pb = 42, 24, 12, 26
        pw = max(20, w - pl - pr)
        ph = max(20, h - pt - pb)
        scale_max = max(60, max(self._values) if self._values else 0)

        p.setFont(_make_font(8, 500))
        for step in (0, 0.5, 1.0):
            y = pt + ph - int(ph * step)
            p.setPen(QPen(QColor(255, 255, 255, 18), 1.0))
            p.drawLine(pl, y, pl + pw, y)
            p.setPen(QColor("#64748B"))
            p.drawText(
                QRect(0, y - 8, pl - 6, 16),
                Qt.AlignmentFlag.AlignRight | Qt.AlignmentFlag.AlignVCenter,
                _format_duration_compact(int(scale_max * step)),
            )

        n = len(self._values)
        if n == 0:
            p.setPen(QColor("#64748B"))
            p.drawText(self.rect(), Qt.AlignmentFlag.AlignCenter, "Play a session to populate analytics")
            p.end()
            return

        slot_w = pw / float(n)
        bar_w = max(8.0, min(32.0, slot_w * 0.56))
        peak_val = max(self._values)

        for i, val in enumerate(self._values):
            cx = pl + slot_w * (i + 0.5)
            bh = max(3.0, (val / float(scale_max)) * ph * self._grow_t) if val > 0 else 2.5
            bx = cx - bar_w / 2.0
            by = pt + ph - bh

            is_hi = (i == self._hover_idx) or (self._hover_idx == -1 and val > 0 and val == peak_val)
            if val <= 0:
                p.setBrush(QColor(30, 41, 59, 150))
            elif is_hi:
                grad = QLinearGradient(bx, by, bx, pt + ph)
                grad.setColorAt(0.0, _hex_to_qcolor(self._companion))
                grad.setColorAt(1.0, _hex_to_qcolor(self._accent))
                p.setBrush(grad)
            else:
                p.setBrush(_hex_to_qcolor(self._accent, 115))

            p.setPen(Qt.PenStyle.NoPen)
            p.drawRoundedRect(QRectF(bx, by, bar_w, bh), 5.0, 5.0)

            stride = 1 if n <= 10 else max(2, n // 7)
            if i % stride == 0 or i == n - 1:
                p.setPen(QColor("#94A3B8") if is_hi else QColor("#64748B"))
                p.setFont(_make_font(8, 600 if is_hi else 500))
                p.drawText(
                    QRectF(cx - 24, pt + ph + 5, 48, 18),
                    Qt.AlignmentFlag.AlignCenter,
                    self._labels[i] if i < len(self._labels) else "",
                )

        if 0 <= self._hover_idx < n:
            tip = f"{self._labels[self._hover_idx]}  ·  {_format_duration_compact(self._values[self._hover_idx])}"
            p.setFont(_make_font(8, 700))
            tw = p.fontMetrics().horizontalAdvance(tip) + 22
            cx = pl + slot_w * (self._hover_idx + 0.5)
            tx = max(pl, min(w - tw - 6, cx - tw / 2.0))
            tip_rect = QRectF(tx, 2, tw, 22)
            p.setPen(QPen(_hex_to_qcolor(self._accent, 155), 1.0))
            p.setBrush(QColor(15, 23, 36, 240))
            p.drawRoundedRect(tip_rect, 8.0, 8.0)
            p.setPen(QColor("#F8FAFC"))
            p.drawText(tip_rect, Qt.AlignmentFlag.AlignCenter, tip)
        p.end()


# Old sharp-edged QDialog popups have been replaced by BuiltInSettingsView,
# WardrobeView, InAppModalOverlay, NotificationsDrawer, and InAppToast.


# ---------------------------------------------------------------------------
# Main Redesigned LowCore Shell Window
# ---------------------------------------------------------------------------

class LowCoreShellWindow(QMainWindow):
    def __init__(self, config_mgr: Optional[ConfigManager] = None):
        super().__init__()
        self.cfg = config_mgr or ConfigManager()
        _apply_proxy_env(self.cfg)
        self.base_dir = self.cfg.get("game_dir") or os.path.join(os.path.expanduser("~"), ".lowcoreclient")
        os.makedirs(self.base_dir, exist_ok=True)
        self.instance_mgr = InstanceManager(self.base_dir)
        self.stats = StatsTracker(self.base_dir)
        self.pix_cache = LeanPixmapCache(max_entries=24)

        self._drag_pos: Optional[QPoint] = None
        self._instances: List[Dict[str, Any]] = []
        self._selected_idx: int = 0
        self._detail_inst_idx: int = 0
        self._launch_worker: Optional[LaunchWorker] = None
        self._opt_worker: Optional[FullOptimizeWorker] = None
        self._log_lines: List[str] = []
        self._notifications: List[str] = [
            f"LowCore Launcher v{APP_VERSION} active — ultra-lightweight Obsidian shell.",
            "Safe Multiplayer Mode is enabled: risky optimization mods require confirmation.",
        ]

        # Mod Hub state
        self._mod_worker: Optional[ModHubFetchWorker] = None
        self._mod_install_workers: List[ModInstallWorker] = []
        self._icon_workers: List[IconDownloadWorker] = []
        self._mod_hits: List[Dict[str, Any]] = []
        self._mod_total_hits: int = 0
        self._mod_offset: int = 0
        self._mod_category: str = "Optimization"
        self._mod_source: str = "Modrinth"
        self._mod_type: str = "mod"
        self._mod_view_mode: str = "grid"
        self._mod_icon_labels: Dict[str, QLabel] = {}
        self._mod_loaded_once: bool = False

        # Analytics toggle state
        self._activity_mode: str = "Day"
        self._trend_range: str = "2W"

        self._theme = self._resolve_theme()
        self._accent = self._theme.get("accent", "#10B981")
        self._companion = _resolve_companion_accent(self._theme)

        self._setup_window()
        self._load_instances()
        self._build_ui()
        self._setup_tray()
        self._apply_theme_styles()
        self._refresh_all_views(animate_hero=False)
        self._sync_discord_menu_rpc()

        # Deferred non-blocking startup checks (v1.3.3 risky-mod check & silent update check)
        QTimer.singleShot(1800, self._post_startup_checks)

    # ------------------------------------------------------------------ Public Single-Instance API

    def show_from_tray(self) -> None:
        """Called by main.py QLocalServer when a second launcher instance is invoked."""
        self._restore_from_tray()

    # ------------------------------------------------------------------ Setup

    def _resolve_theme(self) -> Dict[str, Any]:
        name = self.cfg.data.get("theme_name", "LowCore Obsidian")
        return THEMES.get(name) or THEMES.get("LowCore Obsidian") or next(iter(THEMES.values()))

    def _setup_window(self) -> None:
        self.setWindowTitle(f"LowCore Launcher v{APP_VERSION}")
        self.setWindowFlags(Qt.WindowType.FramelessWindowHint | Qt.WindowType.Window)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setMouseTracking(True)
        self.setMinimumSize(1060, 640)
        self.resize(1260, 760)
        self.setFont(_make_font(10, 500))
        logo_pm = load_lowcore_logo(32)
        if not logo_pm.isNull():
            self.setWindowIcon(QIcon(logo_pm))
        self._resize_margin = 7
        self._resize_edges = Qt.Edge(0)
        self._resize_start_pos: Optional[QPoint] = None
        self._resize_start_geom: Optional[QRect] = None
        self._prev_tab_before_settings: int = 0
        app = QApplication.instance()
        if app is not None:
            app.installEventFilter(self)

    def _setup_tray(self) -> None:
        self.tray: Optional[QSystemTrayIcon] = None
        if not QSystemTrayIcon.isSystemTrayAvailable():
            return
        self.tray = QSystemTrayIcon(self.windowIcon(), self)
        self.tray.setToolTip("LowCore Launcher")
        menu = QMenu()
        act_show = QAction("Open LowCore", self)
        act_show.triggered.connect(self._restore_from_tray)
        act_quit = QAction("Quit", self)
        act_quit.triggered.connect(QApplication.instance().quit)
        menu.addAction(act_show)
        menu.addAction(act_quit)
        self.tray.setContextMenu(menu)
        self.tray.activated.connect(
            lambda reason: self._restore_from_tray()
            if reason == QSystemTrayIcon.ActivationReason.DoubleClick
            else None
        )
        self.tray.show()

    def _restore_from_tray(self) -> None:
        self.showNormal()
        self.activateWindow()
        self.raise_()

    def _load_instances(self) -> None:
        self._instances = self.instance_mgr.list_instances()
        if not self._instances:
            default_inst = self.instance_mgr.create_instance("1.21.4 Fabric", "1.21.4", "Fabric")
            self._instances = [default_inst]
        self._selected_idx = max(0, min(self._selected_idx, len(self._instances) - 1))

    def _current_instance(self) -> Dict[str, Any]:
        if not self._instances:
            self._load_instances()
        return self._instances[max(0, min(self._selected_idx, len(self._instances) - 1))]

    def _count_mods(self, inst: Dict[str, Any]) -> int:
        mods_dir = os.path.join(inst.get("path", ""), "mods")
        if not os.path.isdir(mods_dir):
            return 0
        return sum(1 for f in os.listdir(mods_dir) if f.lower().endswith(".jar"))

    def _sync_discord_menu_rpc(self) -> None:
        if not DiscordRPCManager:
            return
        try:
            if not self.cfg.data.get("discord_rpc_enabled", True):
                DiscordRPCManager.shutdown()
                return
            rpc = DiscordRPCManager.get_instance()
            priv = self.cfg.data.get("rpc_privacy") or {}
            rpc_priv = {
                "rpc_show_username": priv.get("show_username", True),
                "rpc_show_instance": priv.get("show_instance", True),
            }
            acc = _cfg_get_active_account(self.cfg) or {}
            is_pro = bool(LicenseManager(self.cfg).is_unlocked()) if LicenseManager else False
            rpc.set_menu_presence(
                custom_state=self.cfg.data.get("custom_rpc_status", "") or "",
                is_premium=is_pro,
                spotify_enabled=bool(self.cfg.data.get("pro_spotify_enabled", False)),
                player_name=acc.get("name", ""),
                player_uuid=acc.get("id", ""),
                account_type=acc.get("type", "offline"),
                privacy=rpc_priv,
            )
        except Exception:
            pass

    def _post_startup_checks(self) -> None:
        # 1. One-time v1.3.3 risky-mod migration prompt if user hasn't dismissed it yet
        if self.cfg.data.get("v133_risk_checked") != APP_VERSION:
            self.cfg.data["v133_risk_checked"] = APP_VERSION
            _cfg_save(self.cfg)
            hits = scan_instances_for_risky_mods(self._instances)
            if hits:
                self._prompt_risky_mod_cleanup(hits)

        # 2. Optional silent update check
        if self.cfg.data.get("auto_update_check", True) and core_updater and UPDATE_MANIFEST_URL:
            self._bg_upd = UpdateCheckWorker(self)
            self._bg_upd.ready.connect(self._on_silent_update_found)
            self._bg_upd.finished.connect(self._bg_upd.deleteLater)
            self._bg_upd.start()

        # 3. Background fetch of official Mojang release cover artwork for installed versions
        vers = sorted({str(it.get("version") or "").strip() for it in self._instances if it.get("version")})
        if vers:
            self._art_worker = MojangVersionArtWorker(vers, self)
            self._art_worker.art_updated.connect(self._on_mojang_art_updated)
            self._art_worker.finished.connect(self._art_worker.deleteLater)
            self._art_worker.start()

    def _on_mojang_art_updated(self, _mc_version: str) -> None:
        for sc in ("hero", "dock", "grid", "inspector"):
            self.pix_cache.purge_scope(sc)
        self._refresh_home(animate_hero=False)
        if self.stack.currentIndex() == 1:
            self._refresh_instances_view()
        elif self.stack.currentIndex() == 4:
            self._refresh_detail_view()

    def _on_silent_update_found(self, info: dict) -> None:
        if info.get("update_available"):
            ver = info.get("latest_version", "new")
            self._notifications.insert(0, f"Update available: LowCore v{ver} — open Settings → Updates to install.")
            self.btn_alerts.set_dot(True)

    # ------------------------------------------------------------------ UI Shell

    def _build_ui(self) -> None:
        self.shell_frame = RoundedShellFrame()
        self.setCentralWidget(self.shell_frame)

        outer = QVBoxLayout(self.shell_frame)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.setSpacing(0)

        self.title_bar = self._build_title_bar()
        outer.addWidget(self.title_bar)

        self.stack = SmoothAnimatedStack()
        self.home_page = self._build_home_view()
        self.instances_page = self._build_instances_view()
        self.modhub_page = self._build_modhub_view()
        self.wardrobe_page = WardrobeView(
            get_active_account=lambda: _cfg_get_active_account(self.cfg),
            get_active_instance=self._current_instance,
            cfg_mgr=self.cfg,
            save_cfg_cb=lambda: _cfg_save(self.cfg),
            accent=self._accent,
        )
        self.wardrobe_page.toast_requested.connect(self._show_toast)
        self.wardrobe_page.account_refreshed.connect(lambda acc: _cfg_put_account(self.cfg, acc, set_active=True))

        self.detail_page = self._build_detail_view()

        self.console_page = ConsoleTabView(theme=self._theme, icon_fn=make_vector_pixmap)
        self.console_page.kill_game_requested.connect(self._kill_running_game)
        self.console_page.toast_requested.connect(self._show_toast)

        self.premium_page = PremiumTabView(
            cfg_mgr=self.cfg,
            theme=self._theme,
            icon_fn=make_vector_pixmap,
            save_cfg_fn=_cfg_save,
        )
        self.premium_page.settings_saved.connect(self._on_settings_saved)
        self.premium_page.toast_requested.connect(self._show_toast)
        self.premium_page.open_wardrobe_requested.connect(lambda: self._switch_tab(3))
        self.premium_page.open_donations_requested.connect(lambda: self._switch_tab(7))

        self.donations_page = DonationsTabView(theme=self._theme, icon_fn=make_vector_pixmap)
        self.donations_page.open_premium_requested.connect(lambda: self._switch_tab(6))

        self.settings_page = BuiltInSettingsView(
            cfg_mgr=self.cfg,
            base_dir=self.base_dir,
            theme=self._theme,
            changelog_text=V133_CHANGELOG,
            icon_fn=make_vector_pixmap,
            helpers={
                "get_accounts": _cfg_get_accounts_dict,
                "get_active": _cfg_get_active_account,
                "save_cfg": _cfg_save,
                "put_account": _cfg_put_account,
                "remove_account": _cfg_remove_account,
                "apply_proxy": _apply_proxy_env,
            },
            worker_classes={
                "device_login": DeviceCodeLoginWorker,
                "update_check": UpdateCheckWorker,
                "update_apply": UpdateApplyWorker,
            },
        )
        self.settings_page.back_requested.connect(lambda: self._switch_tab(self._prev_tab_before_settings))
        self.settings_page.settings_saved.connect(self._on_settings_saved)
        self.settings_page.accounts_changed.connect(self._on_accounts_updated)
        self.settings_page.open_classic_requested.connect(self._spawn_classic_window)
        self.settings_page.scan_risky_requested.connect(self._scan_and_clean_risky_mods)
        self.settings_page.toast_requested.connect(self._show_toast)

        # Indices: 0=Home, 1=Instances, 2=Mod Hub, 3=Wardrobe, 4=Stats, 5=Console, 6=Premium, 7=Donations, 8=Settings
        self.stack.addWidget(self.home_page)
        self.stack.addWidget(self.instances_page)
        self.stack.addWidget(self.modhub_page)
        self.stack.addWidget(self.wardrobe_page)
        self.stack.addWidget(self.detail_page)
        self.stack.addWidget(self.console_page)
        self.stack.addWidget(self.premium_page)
        self.stack.addWidget(self.donations_page)
        self.stack.addWidget(self.settings_page)
        outer.addWidget(self.stack, 1)

        # Built-in Rounded Overlays (NO separate OS popups!)
        self.modal = InAppModalOverlay(self.shell_frame, make_vector_pixmap)
        self.notif_drawer = NotificationsDrawer(self.shell_frame, make_vector_pixmap)
        self.notif_drawer.scan_risky_clicked.connect(self._scan_and_clean_risky_mods)
        self.notif_drawer.open_updates_clicked.connect(lambda: self._open_settings("updates"))
        self.toast = InAppToast(self.shell_frame)

        self._switch_tab(0, animate=False)

    def _build_title_bar(self) -> QWidget:
        bar = QFrame()
        bar.setObjectName("titleBar")
        bar.setFixedHeight(56)
        lay = QHBoxLayout(bar)
        lay.setContentsMargins(16, 0, 12, 0)
        lay.setSpacing(6)

        brand_wrap = QWidget()
        brand_l = QHBoxLayout(brand_wrap)
        brand_l.setContentsMargins(0, 0, 0, 0)
        brand_l.setSpacing(8)

        self.logo_lbl = QLabel()
        self.logo_lbl.setFixedSize(26, 26)
        self.logo_lbl.setPixmap(load_lowcore_logo(26))
        brand_l.addWidget(self.logo_lbl)

        self.wordmark_lbl = QLabel("LOWCORE")
        self.wordmark_lbl.setFont(_make_font(11, 800, letter_spacing=2.2))
        self.wordmark_lbl.setStyleSheet("color: #F8FAFC; background: transparent;")
        brand_l.addWidget(self.wordmark_lbl)
        lay.addWidget(brand_wrap)

        lay.addStretch(1)

        self.nav_tabs: List[SmoothNavTab] = []
        for idx, label in enumerate(("Home", "Instances", "Mod Hub", "Wardrobe", "Stats", "Console", "Premium", "Donations")):
            tab = SmoothNavTab(label, self._accent)
            tab.clicked.connect(lambda _chk=False, i=idx: self._switch_tab(i))
            self.nav_tabs.append(tab)
            lay.addWidget(tab)

        lay.addStretch(1)

        self.btn_alerts = IconTileButton("bell", "Notifications & Changelog", size=34, icon_px=16)
        self.btn_alerts.set_dot(True)
        self.btn_alerts.clicked.connect(self._show_notifications)
        lay.addWidget(self.btn_alerts)

        self.btn_settings = IconTileButton("gear", "Settings", size=34, icon_px=16)
        self.btn_settings.clicked.connect(lambda: self._open_settings("general"))
        lay.addWidget(self.btn_settings)

        self.profile_chip = QFrame()
        self.profile_chip.setObjectName("profileChip")
        self.profile_chip.setCursor(Qt.CursorShape.PointingHandCursor)
        self.profile_chip.setFixedHeight(34)
        self.profile_chip.mousePressEvent = lambda _e: self._open_accounts()
        pc_l = QHBoxLayout(self.profile_chip)
        pc_l.setContentsMargins(6, 3, 12, 3)
        pc_l.setSpacing(8)

        self.avatar_lbl = QLabel()
        self.avatar_lbl.setFixedSize(24, 24)
        self.avatar_lbl.setStyleSheet("border-radius: 5px; background: #1E293B;")
        pc_l.addWidget(self.avatar_lbl)

        self.profile_name_lbl = QLabel("Sign In")
        self.profile_name_lbl.setFont(_make_font(9, 700))
        self.profile_name_lbl.setStyleSheet("color: #F8FAFC; background: transparent;")
        pc_l.addWidget(self.profile_name_lbl)

        self.profile_badge_lbl = QLabel("")
        self.profile_badge_lbl.setFont(_make_font(8, 600))
        self.profile_badge_lbl.setStyleSheet("color: #94A3B8; background: transparent;")
        pc_l.addWidget(self.profile_badge_lbl)
        lay.addWidget(self.profile_chip)

        sep = QFrame()
        sep.setFixedSize(1, 20)
        sep.setStyleSheet("background: rgba(255,255,255,0.12);")
        lay.addWidget(sep)

        self.btn_min = IconTileButton("win_min", "Minimize", size=30, icon_px=14)
        self.btn_min.clicked.connect(self.showMinimized)
        self.btn_max = IconTileButton("win_max", "Maximize / Restore", size=30, icon_px=13)
        self.btn_max.clicked.connect(self._toggle_maximize)
        self.btn_close = IconTileButton("win_close", "Close", size=30, icon_px=14, danger_hover=True)
        self.btn_close.clicked.connect(self.close)
        lay.addWidget(self.btn_min)
        lay.addWidget(self.btn_max)
        lay.addWidget(self.btn_close)
        return bar

    # ------------------------------------------------------------------ A. Home View

    def _build_home_view(self) -> QWidget:
        self.hero_canvas = HeroBackdropCanvas(self.pix_cache)
        lay = QVBoxLayout(self.hero_canvas)
        lay.setContentsMargins(42, 26, 42, 28)
        lay.setSpacing(0)

        lay.addStretch(2)

        pill_row = QHBoxLayout()
        self.hero_pill = QLabel("LowCore Engine  •  Fabric 1.21.4")
        self.hero_pill.setObjectName("heroPill")
        self.hero_pill.setFont(_make_font(9, 700))
        pill_row.addWidget(self.hero_pill)
        pill_row.addStretch()
        lay.addLayout(pill_row)

        lay.addSpacing(12)

        self.hero_title = QLabel("1.21.4 Fabric")
        self.hero_title.setFont(_make_font(34, 800, letter_spacing=-0.6))
        self.hero_title.setStyleSheet("color: #FFFFFF; background: transparent;")
        lay.addWidget(self.hero_title)

        lay.addSpacing(6)

        self.hero_sub = QLabel("4096 MB RAM  •  0 Mods  •  Safe Multiplayer Mode")
        self.hero_sub.setFont(_make_font(10, 500))
        self.hero_sub.setStyleSheet("color: #CBD5E1; background: transparent;")
        lay.addWidget(self.hero_sub)

        lay.addSpacing(20)

        cta_row = QHBoxLayout()
        cta_row.setSpacing(10)
        self.hero_launch_btn = HeroLaunchButton("Launch")
        self.hero_launch_btn.clicked.connect(self._launch_selected)
        cta_row.addWidget(self.hero_launch_btn)

        self.hero_kill_btn = IconTileButton("stop", "Kill Running Minecraft Process", size=44, icon_px=17, danger_hover=True)
        self.hero_kill_btn.hide()
        self.hero_kill_btn.clicked.connect(self._kill_running_game)
        cta_row.addWidget(self.hero_kill_btn)

        self.hero_opt_btn = IconTileButton("bolt", "1-Click Full FPS Optimizer (Safe Multiplayer Mode)", size=44, icon_px=19)
        self.hero_opt_btn.clicked.connect(self._optimize_selected_instance)
        cta_row.addWidget(self.hero_opt_btn)

        self.hero_cfg_btn = IconTileButton("sliders", "Configure Instance", size=44, icon_px=19)
        self.hero_cfg_btn.clicked.connect(lambda: self._open_instance_detail(self._selected_idx))
        cta_row.addWidget(self.hero_cfg_btn)

        cta_row.addStretch()
        lay.addLayout(cta_row)

        lay.addSpacing(12)
        self.launch_progress_wrap = QWidget()
        lp_l = QVBoxLayout(self.launch_progress_wrap)
        lp_l.setContentsMargins(0, 0, 0, 0)
        lp_l.setSpacing(5)
        self.launch_status_lbl = QLabel("")
        self.launch_status_lbl.setFont(_make_font(9, 600))
        self.launch_status_lbl.setStyleSheet("color: #E2E8F0; background: transparent;")
        self.launch_bar = QProgressBar()
        self.launch_bar.setFixedHeight(6)
        self.launch_bar.setFixedWidth(360)
        self.launch_bar.setTextVisible(False)
        lp_l.addWidget(self.launch_status_lbl)
        lp_l.addWidget(self.launch_bar)
        self.launch_progress_wrap.hide()
        lay.addWidget(self.launch_progress_wrap)

        lay.addStretch(3)

        self.dock_row = QHBoxLayout()
        self.dock_row.setSpacing(14)
        lay.addLayout(self.dock_row)

        return self.hero_canvas

    # ------------------------------------------------------------------ B. Instances View

    def _build_instances_view(self) -> QWidget:
        page = QWidget()
        page.setObjectName("pageBg")
        root = QVBoxLayout(page)
        root.setContentsMargins(32, 18, 32, 24)
        root.setSpacing(14)

        top = QHBoxLayout()
        back_btn = QPushButton(" Back to Home")
        back_btn.setObjectName("ghostBtn")
        back_btn.setIcon(make_vector_icon("back", "#94A3B8", 14))
        back_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        back_btn.clicked.connect(lambda: self._switch_tab(0))
        top.addWidget(back_btn)
        top.addStretch()

        imp_btn = QPushButton(" Import")
        imp_btn.setObjectName("secondaryBtn")
        imp_btn.setIcon(make_vector_icon("import", "#E2E8F0", 14))
        imp_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        imp_btn.clicked.connect(self._open_importer)
        top.addWidget(imp_btn)

        new_btn = QPushButton(" New Instance")
        new_btn.setObjectName("accentBtn")
        new_btn.setIcon(make_vector_icon("plus", _contrast_ink(self._accent), 14))
        new_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        new_btn.clicked.connect(self._create_new_instance)
        self.new_inst_btn = new_btn
        top.addWidget(new_btn)
        root.addLayout(top)

        hdr = QLabel("Instances")
        hdr.setFont(_make_font(22, 800))
        hdr.setStyleSheet("color: #F8FAFC;")
        root.addWidget(hdr)

        split = QHBoxLayout()
        split.setSpacing(20)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setStyleSheet("background: transparent;")
        self.inst_grid_host = QWidget()
        self.inst_grid_host.setStyleSheet("background: transparent;")
        self.inst_grid = QGridLayout(self.inst_grid_host)
        self.inst_grid.setContentsMargins(0, 0, 8, 0)
        self.inst_grid.setSpacing(14)
        scroll.setWidget(self.inst_grid_host)
        split.addWidget(scroll, 7)

        inspector = QFrame()
        inspector.setObjectName("glassCard")
        inspector.setFixedWidth(335)
        ins_l = QVBoxLayout(inspector)
        ins_l.setContentsMargins(16, 16, 16, 16)
        ins_l.setSpacing(10)

        self.insp_banner = ArtworkBannerPreview(self.pix_cache)
        ins_l.addWidget(self.insp_banner)

        self.insp_title = QLabel("Instance Name")
        self.insp_title.setFont(_make_font(16, 800))
        self.insp_title.setStyleSheet("color: #F8FAFC;")
        ins_l.addWidget(self.insp_title)

        self.insp_tags_row = QHBoxLayout()
        self.insp_tags_row.setSpacing(6)
        ins_l.addLayout(self.insp_tags_row)

        self.insp_desc = QLabel(
            "Isolated profile tuned for low-end PCs with fast startup, Safe Multiplayer optimization, and clean memory limits."
        )
        self.insp_desc.setWordWrap(True)
        self.insp_desc.setFont(_make_font(9, 500))
        self.insp_desc.setStyleSheet("color: #94A3B8;")
        ins_l.addWidget(self.insp_desc)

        spec_frame = QFrame()
        spec_frame.setObjectName("subCard")
        sf_l = QHBoxLayout(spec_frame)
        sf_l.setContentsMargins(12, 10, 12, 10)
        self.insp_ram_lbl = QLabel("4096 MB")
        self.insp_java_lbl = QLabel("Java 21")
        self.insp_mods_lbl = QLabel("0 Mods")
        for lbl in (self.insp_ram_lbl, self.insp_java_lbl, self.insp_mods_lbl):
            lbl.setFont(_make_font(9, 700))
            lbl.setStyleSheet("color: #E2E8F0;")
            lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            sf_l.addWidget(lbl)
        ins_l.addWidget(spec_frame)

        ver_row = QHBoxLayout()
        vl = QLabel("Version")
        vl.setStyleSheet("color: #94A3B8; font-size: 12px;")
        self.insp_ver_pill = QLabel("1.21.4 · Fabric")
        self.insp_ver_pill.setObjectName("subCard")
        self.insp_ver_pill.setFont(_make_font(9, 700))
        self.insp_ver_pill.setStyleSheet("color: #F8FAFC; padding: 5px 10px; border-radius: 7px;")
        ver_row.addWidget(vl)
        ver_row.addStretch()
        ver_row.addWidget(self.insp_ver_pill)
        ins_l.addLayout(ver_row)

        # Quick tools row: Optimize FPS + Edit
        tool_row = QHBoxLayout()
        tool_row.setSpacing(8)
        btn_opt = QPushButton(" Optimize FPS")
        btn_opt.setObjectName("secondaryBtn")
        btn_opt.setIcon(make_vector_icon("bolt", "#E2E8F0", 14))
        btn_opt.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_opt.clicked.connect(self._optimize_selected_instance)
        btn_edit = QPushButton("Edit")
        btn_edit.setObjectName("secondaryBtn")
        btn_edit.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_edit.clicked.connect(self._edit_selected_instance)
        tool_row.addWidget(btn_opt, 1)
        tool_row.addWidget(btn_edit)
        ins_l.addLayout(tool_row)

        ins_l.addStretch()

        act_row = QHBoxLayout()
        act_row.setSpacing(10)
        self.insp_launch_btn = HeroLaunchButton("Launch")
        self.insp_launch_btn.setFixedHeight(40)
        self.insp_launch_btn.setMinimumWidth(130)
        self.insp_launch_btn.clicked.connect(self._launch_selected)

        self.insp_cfg_btn = QPushButton("Configure →")
        self.insp_cfg_btn.setObjectName("secondaryBtn")
        self.insp_cfg_btn.setFixedHeight(40)
        self.insp_cfg_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.insp_cfg_btn.clicked.connect(lambda: self._open_instance_detail(self._selected_idx))

        act_row.addWidget(self.insp_launch_btn, 1)
        act_row.addWidget(self.insp_cfg_btn, 1)
        ins_l.addLayout(act_row)

        split.addWidget(inspector, 3)
        root.addLayout(split, 1)
        return page

    # ------------------------------------------------------------------ C. Mod Hub View

    def _build_modhub_view(self) -> QWidget:
        page = QWidget()
        page.setObjectName("pageBg")
        root = QVBoxLayout(page)
        root.setContentsMargins(32, 18, 32, 22)
        root.setSpacing(14)

        ctrl = QHBoxLayout()
        ctrl.setSpacing(8)

        title = QLabel("Mod Hub")
        title.setFont(_make_font(20, 800))
        title.setStyleSheet("color: #F8FAFC;")
        ctrl.addWidget(title)

        self.mod_target_pill = QLabel("for 1.21.4 Fabric")
        self.mod_target_pill.setObjectName("heroPill")
        self.mod_target_pill.setFont(_make_font(9, 700))
        ctrl.addWidget(self.mod_target_pill)

        # Content type selector (Mods / Shaders / Resource Packs)
        self._type_btns: Dict[str, QPushButton] = {}
        for ptype, label in (("mod", "Mods"), ("shader", "Shaders"), ("resourcepack", "Packs")):
            b = QPushButton(label)
            b.setObjectName("segBtnActive" if ptype == self._mod_type else "segBtn")
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.clicked.connect(lambda _c=False, pt=ptype: self._set_mod_type(pt))
            self._type_btns[ptype] = b
            ctrl.addWidget(b)

        ctrl.addStretch()

        self.mod_search_in = QLineEdit()
        self.mod_search_in.setPlaceholderText("Search optimization, PvP, shaders...")
        self.mod_search_in.setFixedWidth(230)
        self.mod_search_in.returnPressed.connect(lambda: self._fetch_mods(reset=True))
        ctrl.addWidget(self.mod_search_in)

        btn_go = IconTileButton("search", "Search Modrinth", size=34, icon_px=16)
        btn_go.clicked.connect(lambda: self._fetch_mods(reset=True))
        ctrl.addWidget(btn_go)

        self.btn_src_modrinth = QPushButton("Modrinth")
        self.btn_src_modrinth.setObjectName("segBtnActive")
        self.btn_src_modrinth.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_src_modrinth.clicked.connect(lambda: self._set_mod_source("Modrinth"))

        self.btn_src_cf = QPushButton("CurseForge")
        self.btn_src_cf.setObjectName("segBtn")
        self.btn_src_cf.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_src_cf.clicked.connect(lambda: self._set_mod_source("CurseForge"))
        ctrl.addWidget(self.btn_src_modrinth)
        ctrl.addWidget(self.btn_src_cf)

        self.btn_view_grid = IconTileButton("cards", "Grid View", size=34, icon_px=15)
        self.btn_view_grid.clicked.connect(lambda: self._set_mod_view("grid"))
        self.btn_view_list = IconTileButton("list", "List View", size=34, icon_px=15)
        self.btn_view_list.clicked.connect(lambda: self._set_mod_view("list"))
        ctrl.addWidget(self.btn_view_grid)
        ctrl.addWidget(self.btn_view_list)
        root.addLayout(ctrl)

        body = QHBoxLayout()
        body.setSpacing(18)

        cat_box = QFrame()
        cat_box.setObjectName("glassCard")
        cat_box.setFixedWidth(182)
        cat_l = QVBoxLayout(cat_box)
        cat_l.setContentsMargins(10, 12, 10, 12)
        cat_l.setSpacing(4)

        cat_hdr = QLabel("CATEGORIES")
        cat_hdr.setFont(_make_font(8, 700, letter_spacing=1.2))
        cat_hdr.setStyleSheet("color: #64748B; padding: 4px 8px;")
        cat_l.addWidget(cat_hdr)

        self._cat_buttons: Dict[str, QPushButton] = {}
        for cat in ("All", "Optimization", "Library", "PvP", "Visuals", "Utility", "World Gen"):
            b = QPushButton(cat)
            b.setObjectName("catBtnActive" if cat == self._mod_category else "catBtn")
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.clicked.connect(lambda _chk=False, c=cat: self._select_mod_category(c))
            self._cat_buttons[cat] = b
            cat_l.addWidget(b)
        cat_l.addStretch()
        body.addWidget(cat_box)

        right_col = QVBoxLayout()
        right_col.setSpacing(10)

        self.mod_status_lbl = QLabel("Loading curated Modrinth catalog...")
        self.mod_status_lbl.setStyleSheet("color: #94A3B8; font-size: 12px;")
        right_col.addWidget(self.mod_status_lbl)

        self.mod_scroll = QScrollArea()
        self.mod_scroll.setWidgetResizable(True)
        self.mod_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.mod_scroll.setStyleSheet("background: transparent;")
        self.mod_grid_host = QWidget()
        self.mod_grid_host.setStyleSheet("background: transparent;")
        self.mod_grid = QGridLayout(self.mod_grid_host)
        self.mod_grid.setContentsMargins(0, 0, 8, 0)
        self.mod_grid.setSpacing(12)
        self.mod_scroll.setWidget(self.mod_grid_host)
        right_col.addWidget(self.mod_scroll, 1)

        load_row = QHBoxLayout()
        load_row.addStretch()
        self.btn_load_more = QPushButton("Load More")
        self.btn_load_more.setObjectName("secondaryBtn")
        self.btn_load_more.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_load_more.clicked.connect(lambda: self._fetch_mods(reset=False))
        self.btn_load_more.hide()
        load_row.addWidget(self.btn_load_more)
        load_row.addStretch()
        right_col.addLayout(load_row)

        body.addLayout(right_col, 1)
        root.addLayout(body, 1)
        return page

    # ------------------------------------------------------------------ D. Instance Detail & Analytics View

    def _build_detail_view(self) -> QWidget:
        page = QWidget()
        page.setObjectName("pageBg")
        root = QVBoxLayout(page)
        root.setContentsMargins(32, 16, 32, 22)
        root.setSpacing(14)

        top = QHBoxLayout()
        back_btn = QPushButton(" Back")
        back_btn.setObjectName("ghostBtn")
        back_btn.setIcon(make_vector_icon("back", "#94A3B8", 14))
        back_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        back_btn.clicked.connect(lambda: self._switch_tab(1))
        top.addWidget(back_btn)
        top.addStretch()
        root.addLayout(top)

        head = QHBoxLayout()
        head.setSpacing(10)
        title_col = QVBoxLayout()
        title_col.setSpacing(3)
        self.det_title = QLabel("1.21.4 Fabric")
        self.det_title.setFont(_make_font(22, 800))
        self.det_title.setStyleSheet("color: #F8FAFC;")
        self.det_sub = QLabel("Play history, installed mods, and isolated settings")
        self.det_sub.setFont(_make_font(10, 500))
        self.det_sub.setStyleSheet("color: #94A3B8;")
        title_col.addWidget(self.det_title)
        title_col.addWidget(self.det_sub)
        head.addLayout(title_col, 1)

        self.det_opt_btn = IconTileButton("bolt", "1-Click Full FPS Optimizer", size=40, icon_px=18)
        self.det_opt_btn.clicked.connect(self._optimize_selected_instance)
        head.addWidget(self.det_opt_btn)

        self.det_folder_btn = IconTileButton("folder", "Open Instance Folder", size=40, icon_px=18)
        self.det_folder_btn.clicked.connect(self._open_detail_folder)
        head.addWidget(self.det_folder_btn)

        self.det_launch_btn = HeroLaunchButton("Launch")
        self.det_launch_btn.setFixedHeight(40)
        self.det_launch_btn.setMinimumWidth(136)
        self.det_launch_btn.clicked.connect(self._launch_selected)
        head.addWidget(self.det_launch_btn)
        root.addLayout(head)

        sub_bar = QFrame()
        sub_bar.setObjectName("subCard")
        sb_l = QHBoxLayout(sub_bar)
        sb_l.setContentsMargins(8, 4, 8, 4)
        sb_l.setSpacing(4)
        self.detail_sub_tabs: List[SmoothNavTab] = []
        for idx, name in enumerate(("Overview", "Mods", "Shaders", "Resource Packs", "Logs", "Settings")):
            t = SmoothNavTab(name, self._accent)
            t.setFixedHeight(34)
            t.clicked.connect(lambda _c=False, i=idx: self._switch_detail_subtab(i))
            self.detail_sub_tabs.append(t)
            sb_l.addWidget(t)
        sb_l.addStretch()
        root.addWidget(sub_bar)

        self.detail_stack = QStackedWidget()
        self.detail_stack.addWidget(self._build_overview_subtab())
        self.detail_stack.addWidget(self._build_folder_list_subtab("mods"))
        self.detail_stack.addWidget(self._build_folder_list_subtab("shaderpacks"))
        self.detail_stack.addWidget(self._build_folder_list_subtab("resourcepacks"))
        self.detail_stack.addWidget(self._build_logs_subtab())
        self.detail_stack.addWidget(self._build_inst_settings_subtab())
        root.addWidget(self.detail_stack, 1)

        self._switch_detail_subtab(0)
        return page

    def _build_overview_subtab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 6, 0, 0)
        lay.setSpacing(14)

        kpi_row = QHBoxLayout()
        kpi_row.setSpacing(12)
        self._kpi_values: Dict[str, QLabel] = {}
        specs = [
            ("playtime", "Total Playtime", "clock"),
            ("sessions", "Sessions", "play"),
            ("avg", "Avg / Session", "bolt"),
            ("days", "Active Days", "calendar"),
            ("servers", "Servers Joined", "globe"),
        ]
        for key, label, icon_kind in specs:
            card = QFrame()
            card.setObjectName("glassCard")
            cl = QVBoxLayout(card)
            cl.setContentsMargins(16, 14, 16, 14)
            cl.setSpacing(8)
            top_r = QHBoxLayout()
            top_r.setSpacing(6)
            ic = QLabel()
            ic.setPixmap(make_vector_pixmap(icon_kind, "#94A3B8", 14))
            lbl = QLabel(label)
            lbl.setFont(_make_font(9, 600))
            lbl.setStyleSheet("color: #94A3B8;")
            top_r.addWidget(ic)
            top_r.addWidget(lbl)
            top_r.addStretch()
            cl.addLayout(top_r)

            val = QLabel("0m")
            val.setFont(_make_font(18, 800))
            val.setStyleSheet("color: #F8FAFC;")
            self._kpi_values[key] = val
            cl.addWidget(val)
            kpi_row.addWidget(card, 1)
        lay.addLayout(kpi_row)

        charts = QHBoxLayout()
        charts.setSpacing(14)

        c_left = QFrame()
        c_left.setObjectName("glassCard")
        cl_l = QVBoxLayout(c_left)
        cl_l.setContentsMargins(18, 16, 18, 14)
        cl_l.setSpacing(10)
        lh = QHBoxLayout()
        lt = QLabel("Activity by Day / Hour")
        lt.setFont(_make_font(12, 700))
        lt.setStyleSheet("color: #F8FAFC;")
        lh.addWidget(lt)
        lh.addStretch()
        self.btn_act_day = QPushButton("Day")
        self.btn_act_day.setObjectName("segBtnActive")
        self.btn_act_day.clicked.connect(lambda: self._set_activity_mode("Day"))
        self.btn_act_hr = QPushButton("Hour")
        self.btn_act_hr.setObjectName("segBtn")
        self.btn_act_hr.clicked.connect(lambda: self._set_activity_mode("Hour"))
        lh.addWidget(self.btn_act_day)
        lh.addWidget(self.btn_act_hr)
        cl_l.addLayout(lh)
        self.chart_activity = MiniBarChart(self._accent, self._companion)
        cl_l.addWidget(self.chart_activity, 1)
        charts.addWidget(c_left, 1)

        c_right = QFrame()
        c_right.setObjectName("glassCard")
        cr_l = QVBoxLayout(c_right)
        cr_l.setContentsMargins(18, 16, 18, 14)
        cr_l.setSpacing(10)
        rh = QHBoxLayout()
        rt = QLabel("Playtime Trend")
        rt.setFont(_make_font(12, 700))
        rt.setStyleSheet("color: #F8FAFC;")
        rh.addWidget(rt)
        rh.addStretch()
        self._range_btns: Dict[str, QPushButton] = {}
        for rng in ("2W", "1M", "3M"):
            b = QPushButton(rng)
            b.setObjectName("segBtnActive" if rng == self._trend_range else "segBtn")
            b.clicked.connect(lambda _c=False, r=rng: self._set_trend_range(r))
            self._range_btns[rng] = b
            rh.addWidget(b)
        cr_l.addLayout(rh)
        self.chart_trend = MiniBarChart(self._accent, self._companion)
        cr_l.addWidget(self.chart_trend, 1)
        charts.addWidget(c_right, 1)

        lay.addLayout(charts, 1)
        return w

    def _build_folder_list_subtab(self, folder_name: str) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 6, 0, 0)
        lay.setSpacing(10)

        top = QHBoxLayout()
        info = QLabel(f"Installed files in /{folder_name}")
        info.setStyleSheet("color: #94A3B8; font-size: 12px;")
        top.addWidget(info)
        top.addStretch()

        if folder_name == "mods":
            btn_scan = QPushButton(" Clean Risky Mods")
            btn_scan.setObjectName("secondaryBtn")
            btn_scan.setIcon(make_vector_icon("shield", "#FBBF24", 14))
            btn_scan.clicked.connect(self._scan_and_clean_risky_mods)
            top.addWidget(btn_scan)

            btn_add = QPushButton(" Browse Mod Hub")
            btn_add.setObjectName("accentBtn")
            btn_add.setIcon(make_vector_icon("plus", _contrast_ink(self._accent), 14))
            btn_add.clicked.connect(lambda: self._switch_tab(2))
            top.addWidget(btn_add)

        btn_open = QPushButton(" Open Folder")
        btn_open.setObjectName("secondaryBtn")
        btn_open.setIcon(make_vector_icon("folder", "#E2E8F0", 14))
        btn_open.clicked.connect(lambda: self._open_detail_folder(folder_name))
        top.addWidget(btn_open)
        lay.addLayout(top)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setStyleSheet("background: transparent;")
        host = QWidget()
        host.setStyleSheet("background: transparent;")
        v = QVBoxLayout(host)
        v.setContentsMargins(0, 0, 6, 0)
        v.setSpacing(8)
        scroll.setWidget(host)
        lay.addWidget(scroll, 1)

        if not hasattr(self, "_folder_lists"):
            self._folder_lists: Dict[str, QVBoxLayout] = {}
        self._folder_lists[folder_name] = v
        return w

    def _build_logs_subtab(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 6, 0, 0)
        lay.setSpacing(8)

        bar = QHBoxLayout()
        bar.addStretch()
        btn_copy = QPushButton("Copy Log")
        btn_copy.setObjectName("secondaryBtn")
        btn_copy.clicked.connect(lambda: QApplication.clipboard().setText(self.logs_view.toPlainText()))
        btn_save = QPushButton("Save Log...")
        btn_save.setObjectName("secondaryBtn")
        btn_save.clicked.connect(self._save_logs_file)
        bar.addWidget(btn_copy)
        bar.addWidget(btn_save)
        lay.addLayout(bar)

        self.logs_view = QPlainTextEdit()
        self.logs_view.setReadOnly(True)
        self.logs_view.setMaximumBlockCount(500)
        self.logs_view.setPlaceholderText("Launch this instance to stream live game logs here...")
        self.logs_view.setStyleSheet(
            "background: #0D121C; border: 1px solid #1F2937; border-radius: 10px; "
            "color: #CBD5E1; font-family: 'Cascadia Mono', 'Consolas', monospace; font-size: 11px; padding: 10px;"
        )
        lay.addWidget(self.logs_view, 1)
        return w

    def _build_inst_settings_subtab(self) -> QWidget:
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setStyleSheet("background: transparent;")

        w = QWidget()
        w.setStyleSheet("background: transparent;")
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 8, 6, 12)
        lay.setSpacing(14)

        # Card 1: Instance RAM Override (AnimatedDropdown Presets) & Profile Actions
        card = QFrame()
        card.setObjectName("glassCard")
        cl = QVBoxLayout(card)
        cl.setContentsMargins(20, 18, 20, 18)
        cl.setSpacing(12)

        self.inst_ram_lbl = QLabel("Instance Memory Allocation (RAM Override)")
        self.inst_ram_lbl.setFont(_make_font(11, 700))
        cl.addWidget(self.inst_ram_lbl)

        ram_row = QHBoxLayout()
        ram_row.setSpacing(10)
        self.inst_ram_cb = AnimatedDropdown(self._theme)
        self.inst_ram_cb.addItem("Use Global Launcher Default", 0)
        for label, mb in RAM_PRESETS:
            if mb > 0:
                self.inst_ram_cb.addItem(label, mb)
        self.inst_ram_cb.setMinimumWidth(300)
        ram_row.addWidget(self.inst_ram_cb, 1)

        btn_save_ram = QPushButton("Save Instance RAM")
        btn_save_ram.setObjectName("accentBtn")
        btn_save_ram.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_save_ram.clicked.connect(self._save_instance_ram)
        ram_row.addWidget(btn_save_ram)
        cl.addLayout(ram_row)

        row = QHBoxLayout()
        row.setSpacing(10)
        btn_edit = QPushButton("Rename / Change Version")
        btn_edit.setObjectName("secondaryBtn")
        btn_edit.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_edit.clicked.connect(self._edit_selected_instance)

        btn_delete = QPushButton(" Delete Instance")
        btn_delete.setObjectName("dangerBtn")
        btn_delete.setIcon(make_vector_icon("trash", "#FCA5A5", 14))
        btn_delete.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_delete.clicked.connect(self._delete_detail_instance)

        row.addWidget(btn_edit)
        row.addStretch()
        row.addWidget(btn_delete)
        cl.addLayout(row)
        lay.addWidget(card)

        # Card 2: Instance Cover Artwork (Official Mojang Version Art + Custom Image Upload)
        art_card = QFrame()
        art_card.setObjectName("glassCard")
        al = QVBoxLayout(art_card)
        al.setContentsMargins(20, 18, 20, 18)
        al.setSpacing(12)

        art_title = QLabel("Instance Cover Artwork")
        art_title.setFont(_make_font(11, 700))
        al.addWidget(art_title)

        art_sub = QLabel(
            "By default, LowCore displays the official Mojang release artwork for this Minecraft version "
            "(such as 1.21.11 Mounts of Mayhem). You can also upload any custom PNG, JPG, or WEBP banner."
        )
        art_sub.setWordWrap(True)
        art_sub.setFont(_make_font(9, 500))
        al.addWidget(art_sub)

        art_body = QHBoxLayout()
        art_body.setSpacing(16)
        self.det_cover_preview = ArtworkBannerPreview(self.pix_cache)
        self.det_cover_preview.setFixedSize(290, 146)
        art_body.addWidget(self.det_cover_preview)

        art_btns = QVBoxLayout()
        art_btns.setSpacing(10)
        self.det_cover_status = QLabel("Source: Official Mojang Release Artwork")
        self.det_cover_status.setFont(_make_font(9, 600))
        art_btns.addWidget(self.det_cover_status)

        btn_pick_art = QPushButton(" Choose Custom Image...")
        btn_pick_art.setObjectName("accentBtn")
        btn_pick_art.setIcon(make_vector_icon("image", _contrast_ink(self._accent), 14))
        btn_pick_art.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_pick_art.clicked.connect(self._pick_instance_cover_image)
        self.btn_pick_cover_art = btn_pick_art
        art_btns.addWidget(btn_pick_art)

        btn_reset_art = QPushButton("Reset to Mojang Default")
        btn_reset_art.setObjectName("secondaryBtn")
        btn_reset_art.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_reset_art.clicked.connect(self._reset_instance_cover_image)
        art_btns.addWidget(btn_reset_art)
        art_btns.addStretch()
        art_body.addLayout(art_btns, 1)
        al.addLayout(art_body)
        lay.addWidget(art_card)

        lay.addStretch()
        scroll.setWidget(w)
        return scroll

    # ------------------------------------------------------------------ Theme & Styling

    def _apply_theme_styles(self) -> None:
        self._theme = self._resolve_theme()
        t = self._theme
        self._accent = t.get("accent", "#10B981")
        self._companion = _resolve_companion_accent(t)
        bg = t.get("bg", "#090C10")
        card_bg = t.get("card_bg", "#121721")
        border = t.get("border", "#1F2937")
        text = t.get("text", "#F8FAFC")
        text_sub = t.get("text_sub", "#94A3B8")
        pill_bg = t.get("pill_bg", "#161D29")
        pill_hover = t.get("pill_hover", "#1E293B")
        input_bg = t.get("input_bg", "#0D1117")
        accent_hover = t.get("accent_hover", _hex_to_qcolor(self._accent).lighter(112).name())
        ink = t.get("accent_text") or _contrast_ink(self._accent)
        rad = 0 if self.isMaximized() else 16

        self.shell_frame.set_radius(rad)
        self.shell_frame.set_theme(t)
        self.hero_canvas.set_ambient_colors(self._accent, self._companion, bg)
        self.hero_canvas.set_corner_radius(rad)

        self.wardrobe_page.set_theme(t)
        self.console_page.set_theme(t)
        self.premium_page.set_theme(t)
        self.donations_page.set_theme(t)
        self.settings_page.set_theme(t)
        self.modal.set_theme(t)
        self.notif_drawer.set_theme(t)
        self.toast.set_theme(t)
        if hasattr(self, "inst_ram_cb"):
            self.inst_ram_cb.set_theme(t)

        for tab in self.nav_tabs:
            tab.set_theme_accent(self._accent, text, text_sub)
        for tab in self.detail_sub_tabs:
            tab.set_theme_accent(self._accent, text, text_sub)
        for btn in (self.btn_alerts, self.btn_settings, self.hero_cfg_btn, self.hero_opt_btn, self.det_opt_btn, self.det_folder_btn):
            btn.set_accent(self._accent)
        self.hero_launch_btn.set_colors(self._accent, self._companion)
        self.insp_launch_btn.set_colors(self._accent, self._companion)
        self.det_launch_btn.set_colors(self._accent, self._companion)
        self.chart_activity.set_colors(self._accent, self._companion)
        self.chart_trend.set_colors(self._accent, self._companion)
        if hasattr(self, "new_inst_btn"):
            self.new_inst_btn.setIcon(make_vector_icon("plus", ink, 14))
        if hasattr(self, "btn_pick_cover_art"):
            self.btn_pick_cover_art.setIcon(make_vector_icon("image", ink, 14))

        # Sync dynamic labels with active theme palette (Royal Gold warm cream/gold, Light Mode dark text, etc.)
        self.wordmark_lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.profile_name_lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.profile_badge_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.avatar_lbl.setStyleSheet(f"border-radius: 5px; background: {pill_bg};")
        self.insp_title.setStyleSheet(f"color: {text}; background: transparent;")
        self.insp_desc.setStyleSheet(f"color: {text_sub}; background: transparent;")
        for lbl in (self.insp_ram_lbl, self.insp_java_lbl, self.insp_mods_lbl):
            lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.insp_ver_pill.setStyleSheet(
            f"background: {input_bg}; border: 1px solid {border}; color: {text}; padding: 5px 10px; border-radius: 7px;"
        )
        self.det_title.setStyleSheet(f"color: {text}; background: transparent;")
        self.det_sub.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.logs_view.setStyleSheet(
            f"background: {input_bg}; border: 1px solid {border}; border-radius: 10px; "
            f"color: {text}; font-family: 'Cascadia Mono', 'Consolas', monospace; font-size: 11px; padding: 10px;"
        )
        if hasattr(self, "det_cover_status"):
            self.det_cover_status.setStyleSheet(f"color: {text_sub}; background: transparent;")

        title_bg = _rgba_css(bg, 0.96)
        self.setStyleSheet(f"""
            QWidget#lowcoreRoot {{ background-color: transparent; color: {text}; }}
            QWidget#pageBg {{
                background-color: {bg};
                border-bottom-left-radius: {rad}px;
                border-bottom-right-radius: {rad}px;
            }}
            QFrame#titleBar {{
                background-color: {title_bg};
                border-bottom: 1px solid {border};
                border-top-left-radius: {rad}px;
                border-top-right-radius: {rad}px;
            }}
            QFrame#profileChip {{ background-color: {pill_bg}; border: 1px solid {border}; border-radius: 9px; }}
            QFrame#profileChip:hover {{ background-color: {pill_hover}; border-color: {self._accent}; }}
            QLabel {{ color: {text}; }}
            QLabel#heroPill {{
                background-color: {_rgba_css(card_bg, 0.86)};
                border: 1px solid {_rgba_css(self._accent, 0.55)};
                border-radius: 14px;
                padding: 5px 14px;
                color: {self._accent};
            }}
            QFrame#glassCard {{ background-color: {card_bg}; border: 1px solid {border}; border-radius: 14px; }}
            QFrame#subCard {{ background-color: {input_bg}; border: 1px solid {border}; border-radius: 10px; }}
            QPushButton#accentBtn {{ background-color: {self._accent}; color: {ink}; border: none; border-radius: 9px; padding: 8px 16px; font-weight: 700; }}
            QPushButton#accentBtn:hover {{ background-color: {accent_hover}; }}
            QPushButton#secondaryBtn {{ background-color: {pill_bg}; color: {text}; border: 1px solid {border}; border-radius: 9px; padding: 8px 14px; font-weight: 600; }}
            QPushButton#secondaryBtn:hover {{ background-color: {pill_hover}; border-color: {self._accent}; }}
            QPushButton#ghostBtn {{ background-color: transparent; color: {text_sub}; border: none; padding: 6px 10px; font-weight: 600; }}
            QPushButton#ghostBtn:hover {{ color: {text}; }}
            QPushButton#dangerBtn {{ background-color: rgba(239, 68, 68, 0.14); color: #FCA5A5; border: 1px solid rgba(239, 68, 68, 0.42); border-radius: 9px; padding: 8px 16px; font-weight: 700; }}
            QPushButton#dangerBtn:hover {{ background-color: rgba(239, 68, 68, 0.28); }}
            QPushButton#segBtn {{ background-color: {card_bg}; color: {text_sub}; border: 1px solid {border}; border-radius: 8px; padding: 6px 12px; font-weight: 600; }}
            QPushButton#segBtn:hover {{ color: {text}; border-color: {self._accent}; }}
            QPushButton#segBtnActive {{ background-color: {_rgba_css(self._accent, 0.22)}; color: {self._accent}; border: 1px solid {_rgba_css(self._accent, 0.65)}; border-radius: 8px; padding: 6px 12px; font-weight: 700; }}
            QPushButton#catBtn {{ background: transparent; color: {text_sub}; border: none; border-radius: 9px; padding: 9px 12px; text-align: left; font-weight: 600; }}
            QPushButton#catBtn:hover {{ background-color: {pill_hover}; color: {text}; }}
            QPushButton#catBtnActive {{ background-color: {_rgba_css(self._accent, 0.18)}; color: {self._accent}; border: 1px solid {_rgba_css(self._accent, 0.45)}; border-radius: 9px; padding: 9px 12px; text-align: left; font-weight: 700; }}
            QLineEdit, QSpinBox {{ background-color: {input_bg}; border: 1px solid {border}; border-radius: 9px; padding: 7px 12px; color: {text}; }}
            QLineEdit:focus, QSpinBox:focus {{ border-color: {self._accent}; }}
            QCheckBox {{ color: {text}; spacing: 8px; }}
            QProgressBar {{ background-color: {_rgba_css(border, 0.7)}; border: none; border-radius: 3px; }}
            QProgressBar::chunk {{ background: qlineargradient(x1:0, y1:0, x2:1, y2:0, stop:0 {self._accent}, stop:1 {self._companion}); border-radius: 3px; }}
            QScrollBar:vertical {{ background: transparent; width: 7px; margin: 2px; }}
            QScrollBar::handle:vertical {{ background: {border}; border-radius: 3px; min-height: 28px; }}
            QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{ height: 0; }}
        """)

    # ------------------------------------------------------------------ Navigation & Memory Hygiene

    def _show_toast(self, msg: str) -> None:
        self.toast.show_toast(msg, accent=self._accent)

    def _switch_tab(self, index: int, animate: bool = True) -> None:
        self.notif_drawer.close_drawer()
        prev = self.stack.currentIndex()
        if prev == 2 and index != 2:
            self.pix_cache.purge_scope("modhub")
            trim_process_memory()
        if prev == 1 and index != 1:
            self.pix_cache.purge_scope("grid")

        if 0 <= index < len(self.nav_tabs):
            self._prev_tab_before_settings = index
        for i, tab in enumerate(self.nav_tabs):
            tab.set_active(i == index)

        self.stack.setCurrentIndex(index, animate=animate)

        if index == 0:
            self._refresh_home(animate_hero=False)
        elif index == 1:
            self._refresh_instances_view()
        elif index == 2:
            inst = self._current_instance()
            self.mod_target_pill.setText(f"for {inst.get('version', '1.21.4')} {inst.get('loader', 'Fabric')}")
            if not self._mod_loaded_once:
                self._mod_loaded_once = True
                self._fetch_mods(reset=True)
        elif index == 3:
            self.wardrobe_page.refresh_profile(force=False)
        elif index == 4:
            self._detail_inst_idx = self._selected_idx
            self._refresh_detail_view()
        elif index == 6:
            self.premium_page.sync_from_config()
        elif index == 8:
            self.settings_page.sync_from_config()

    def _open_instance_detail(self, idx: int) -> None:
        self._selected_idx = max(0, min(idx, len(self._instances) - 1))
        self._detail_inst_idx = self._selected_idx
        self._switch_tab(4)

    def _switch_detail_subtab(self, idx: int) -> None:
        for i, t in enumerate(self.detail_sub_tabs):
            t.set_active(i == idx)
        self.detail_stack.setCurrentIndex(idx)
        if idx == 1:
            self._populate_folder_list("mods")
        elif idx == 2:
            self._populate_folder_list("shaderpacks")
        elif idx == 3:
            self._populate_folder_list("resourcepacks")

    # ------------------------------------------------------------------ Refresh Views

    def _refresh_all_views(self, animate_hero: bool = True) -> None:
        self._refresh_profile_chip()
        self._refresh_home(animate_hero=animate_hero)
        self._refresh_instances_view()
        self._refresh_detail_view()
        self._sync_discord_menu_rpc()

    def _refresh_profile_chip(self) -> None:
        acc = _cfg_get_active_account(self.cfg)
        if not acc:
            self.profile_name_lbl.setText("Sign In")
            self.profile_badge_lbl.setText("Add Account")
            self.avatar_lbl.setPixmap(load_lowcore_logo(22))
            return

        name = acc.get("name", "Player")
        atype = "Microsoft" if acc.get("type") in ("ms", "microsoft") else "Offline"
        self.profile_name_lbl.setText(name)
        self.profile_badge_lbl.setText(f"· {atype}")

        def _on_avatar(pm: QPixmap) -> None:
            if pm and not pm.isNull():
                self.avatar_lbl.setPixmap(
                    pm.scaled(24, 24, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.FastTransformation)
                )

        try:
            pm = AvatarService.get_avatar(acc, size=24, on_ready=_on_avatar, blocking=False)
            if pm and not pm.isNull():
                _on_avatar(pm)
        except Exception:
            pass

    def _refresh_home(self, animate_hero: bool = True) -> None:
        inst = self._current_instance()
        name = inst.get("name", "Instance")
        ver = str(inst.get("version", "1.21.4"))
        loader = inst.get("loader", "Fabric")
        custom_img = str(inst.get("custom_image") or "")
        ram_mb = int(inst.get("ram_mb") or self.cfg.data.get("allocated_ram_mb") or self.cfg.data.get("ram_mb") or 4096)
        mods_cnt = self._count_mods(inst)

        self.hero_canvas.set_instance(self._selected_idx, custom_image=custom_img, mc_version=ver, animate=animate_hero)
        self.hero_pill.setText(f"LowCore Engine  •  {loader} {ver}")
        self.hero_title.setText(name)
        self.hero_sub.setText(f"{ram_mb} MB RAM  •  {mods_cnt} Mods  •  Safe Multiplayer Mode")

        while self.dock_row.count():
            item = self.dock_row.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        for idx, it in enumerate(self._instances[:3]):
            card = ArtworkInstanceCard(
                index=idx,
                title=it.get("name", "Instance"),
                subtitle=f"{it.get('version', '1.21.4')} · {self._count_mods(it)} mods",
                loader=it.get("loader", "Fabric"),
                variant_idx=idx,
                cache=self.pix_cache,
                cache_scope="dock",
                accent=self._accent,
                selected=(idx == self._selected_idx),
                height=124,
                custom_image=str(it.get("custom_image") or ""),
                mc_version=str(it.get("version") or ""),
            )
            card.clicked.connect(self._on_dock_select)
            card.double_clicked.connect(self._open_instance_detail)
            self.dock_row.addWidget(card, 1)

        all_tile = AllInstancesTile(accent=self._accent, height=124)
        all_tile.clicked.connect(lambda: self._switch_tab(1))
        self.dock_row.addWidget(all_tile)

    def _on_dock_select(self, idx: int) -> None:
        self._selected_idx = idx
        self._refresh_home(animate_hero=True)
        self._sync_discord_menu_rpc()

    def _refresh_instances_view(self) -> None:
        while self.inst_grid.count():
            item = self.inst_grid.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        for idx, inst in enumerate(self._instances):
            card = ArtworkInstanceCard(
                index=idx,
                title=inst.get("name", "Instance"),
                subtitle=f"Minecraft {inst.get('version', '1.21.4')} · {self._count_mods(inst)} mods",
                loader=inst.get("loader", "Fabric"),
                variant_idx=idx,
                cache=self.pix_cache,
                cache_scope="grid",
                accent=self._accent,
                selected=(idx == self._selected_idx),
                height=148,
                custom_image=str(inst.get("custom_image") or ""),
                mc_version=str(inst.get("version") or ""),
            )
            card.clicked.connect(self._on_grid_select)
            card.double_clicked.connect(self._open_instance_detail)
            self.inst_grid.addWidget(card, idx // 2, idx % 2)

        self.inst_grid.setRowStretch((len(self._instances) + 1) // 2 + 1, 1)
        self._refresh_inspector()

    def _on_grid_select(self, idx: int) -> None:
        self._selected_idx = idx
        self._refresh_instances_view()

    def _refresh_inspector(self) -> None:
        inst = self._current_instance()
        ver = str(inst.get("version", "1.21.4"))
        loader = inst.get("loader", "Fabric")
        custom_img = str(inst.get("custom_image") or "")
        ram_mb = int(inst.get("ram_mb") or self.cfg.data.get("allocated_ram_mb") or self.cfg.data.get("ram_mb") or 4096)
        mods_cnt = self._count_mods(inst)

        self.insp_banner.set_instance(self._selected_idx, custom_image=custom_img, mc_version=ver)
        self.insp_title.setText(inst.get("name", "Instance"))
        self.insp_ram_lbl.setText(f"{ram_mb} MB")
        self.insp_java_lbl.setText("Java 21" if ver >= "1.20.5" else "Java 17")
        self.insp_mods_lbl.setText(f"{mods_cnt} Mods")
        self.insp_ver_pill.setText(f"{ver}  ·  {loader}")

        while self.insp_tags_row.count():
            item = self.insp_tags_row.takeAt(0)
            if item.widget():
                item.widget().deleteLater()
        for tag in ("Low-End Boost", loader, "Isolated"):
            lbl = QLabel(tag)
            lbl.setFont(_make_font(8, 700))
            lbl.setStyleSheet(
                f"background: {_rgba_css(self._accent, 0.14)}; color: {self._accent}; "
                f"border: 1px solid {_rgba_css(self._accent, 0.35)}; border-radius: 6px; padding: 3px 8px;"
            )
            self.insp_tags_row.addWidget(lbl)
        self.insp_tags_row.addStretch()

    def _refresh_detail_view(self) -> None:
        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]
        name = inst.get("name", "Instance")
        ver = str(inst.get("version", "1.21.4"))
        loader = inst.get("loader", "Fabric")
        custom_img = str(inst.get("custom_image") or "")

        self.det_title.setText(name)
        self.det_sub.setText(f"{loader} {ver}  •  Isolated instance telemetry, mods, and runtime tuning")

        summary = self.stats.summarize(name)
        self._kpi_values["playtime"].setText(_format_duration_compact(int(summary.get("total_seconds", 0))))
        self._kpi_values["sessions"].setText(str(summary.get("sessions", 0)))
        self._kpi_values["avg"].setText(_format_duration_compact(int(summary.get("avg_seconds", 0))))
        self._kpi_values["days"].setText(str(summary.get("active_days", 0)))
        self._kpi_values["servers"].setText(str(summary.get("servers_joined", 0)))

        if self._activity_mode == "Day":
            by_day = list(summary.get("by_day") or [0] * 7)
            day_labels = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"]
            self.chart_activity.set_series(day_labels, [int(m) * 60 for m in by_day[:7]])
        else:
            hrs_data = list(summary.get("by_hour") or [0] * 24)
            b_labels = ["12a", "3a", "6a", "9a", "12p", "3p", "6p", "9p"]
            b_vals = [int(sum(hrs_data[i * 3 : (i + 1) * 3])) * 60 for i in range(8)]
            self.chart_activity.set_series(b_labels, b_vals)

        days_map = {"2W": 14, "1M": 30, "3M": 90}
        trend = self.stats.daily_series(instance_name=name, days=days_map.get(self._trend_range, 14))
        self.chart_trend.set_series([t[0] for t in trend], [int(t[1]) * 60 for t in trend])

        inst_ram = int(inst.get("ram_mb") or 0)
        matched_idx = self.inst_ram_cb.findData(inst_ram)
        if matched_idx < 0 and inst_ram > 0:
            # Snap to closest preset
            best_i, best_diff = 0, 10**9
            for i in range(self.inst_ram_cb.count()):
                v = int(self.inst_ram_cb.itemData(i) or 0)
                if v > 0 and abs(v - inst_ram) < best_diff:
                    best_diff = abs(v - inst_ram)
                    best_i = i
            matched_idx = best_i
        self.inst_ram_cb.setCurrentIndex(max(0, matched_idx))

        self.det_cover_preview.set_instance(self._detail_inst_idx, custom_image=custom_img, mc_version=ver)
        if custom_img and os.path.isfile(custom_img):
            self.det_cover_status.setText(f"Source: Custom Image ({os.path.basename(custom_img)})")
        else:
            self.det_cover_status.setText(f"Source: Official Mojang Artwork (MC {ver})")

        cur_sub = self.detail_stack.currentIndex()
        if cur_sub == 1:
            self._populate_folder_list("mods")
        elif cur_sub == 2:
            self._populate_folder_list("shaderpacks")
        elif cur_sub == 3:
            self._populate_folder_list("resourcepacks")

    def _set_activity_mode(self, mode: str) -> None:
        self._activity_mode = mode
        self.btn_act_day.setObjectName("segBtnActive" if mode == "Day" else "segBtn")
        self.btn_act_hr.setObjectName("segBtnActive" if mode == "Hour" else "segBtn")
        self._apply_theme_styles()
        self._refresh_detail_view()

    def _set_trend_range(self, rng: str) -> None:
        self._trend_range = rng
        for k, b in self._range_btns.items():
            b.setObjectName("segBtnActive" if k == rng else "segBtn")
        self._apply_theme_styles()
        self._refresh_detail_view()

    def _populate_folder_list(self, folder_name: str) -> None:
        lay = self._folder_lists.get(folder_name)
        if lay is None:
            return
        while lay.count():
            item = lay.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]
        target_dir = os.path.join(inst.get("path", ""), folder_name)
        os.makedirs(target_dir, exist_ok=True)
        files = sorted(
            f for f in os.listdir(target_dir)
            if os.path.isfile(os.path.join(target_dir, f)) and not f.startswith(".")
        )

        if not files:
            empty = QLabel(f"No files in /{folder_name} yet.")
            empty.setStyleSheet("color: #64748B; padding: 24px;")
            empty.setAlignment(Qt.AlignmentFlag.AlignCenter)
            lay.addWidget(empty)
            lay.addStretch()
            return

        for fname in files:
            row_card = QFrame()
            row_card.setObjectName("glassCard")
            rl = QHBoxLayout(row_card)
            rl.setContentsMargins(14, 10, 14, 10)
            rl.setSpacing(10)

            is_disabled = fname.lower().endswith(".disabled")
            clean_name = fname[:-9] if is_disabled else fname

            name_lbl = QLabel(clean_name)
            name_lbl.setFont(_make_font(10, 600))
            name_lbl.setStyleSheet("color: #64748B;" if is_disabled else "color: #F1F5F9;")
            rl.addWidget(name_lbl, 1)

            if folder_name == "mods":
                risk = get_server_risk_warning(clean_name, clean_name)
                if risk:
                    warn = QLabel("Server Risk")
                    warn.setToolTip(risk)
                    warn.setFont(_make_font(8, 700))
                    warn.setStyleSheet(
                        "background: rgba(245,158,11,0.18); color: #FBBF24; "
                        "border: 1px solid rgba(245,158,11,0.45); border-radius: 6px; padding: 2px 8px;"
                    )
                    rl.addWidget(warn)

                tog = QPushButton("Disabled" if is_disabled else "Enabled")
                tog.setObjectName("segBtn" if is_disabled else "segBtnActive")
                tog.setCursor(Qt.CursorShape.PointingHandCursor)
                tog.clicked.connect(lambda _c=False, fn=fname, td=target_dir: self._toggle_mod_file(td, fn))
                rl.addWidget(tog)

            rm = IconTileButton("trash", "Remove File", size=30, icon_px=14, danger_hover=True)
            rm.clicked.connect(lambda _c=False, fn=fname, td=target_dir, fld=folder_name: self._delete_folder_file(td, fn, fld))
            rl.addWidget(rm)
            lay.addWidget(row_card)

        lay.addStretch()

    def _toggle_mod_file(self, folder: str, fname: str) -> None:
        src = os.path.join(folder, fname)
        dst = src[:-9] if fname.lower().endswith(".disabled") else src + ".disabled"
        try:
            os.replace(src, dst)
        except Exception as exc:
            self.modal.show_message("Toggle Failed", str(exc), icon_kind="shield", tone="danger")
        self._populate_folder_list("mods")
        self._refresh_home(animate_hero=False)

    def _delete_folder_file(self, folder: str, fname: str, folder_name: str) -> None:
        try:
            os.remove(os.path.join(folder, fname))
            self._show_toast(f"Removed {fname}")
        except Exception as exc:
            self.modal.show_message("Delete Failed", str(exc), icon_kind="trash", tone="danger")
        self._populate_folder_list(folder_name)
        self._refresh_home(animate_hero=False)

    # ------------------------------------------------------------------ Real Mod Hub (Mods / Shaders / Packs)

    def _set_mod_type(self, ptype: str) -> None:
        self._mod_type = ptype
        for k, b in self._type_btns.items():
            b.setObjectName("segBtnActive" if k == ptype else "segBtn")
        self._apply_theme_styles()
        self._fetch_mods(reset=True)

    def _select_mod_category(self, cat: str) -> None:
        self._mod_category = cat
        for k, b in self._cat_buttons.items():
            b.setObjectName("catBtnActive" if k == cat else "catBtn")
        self._apply_theme_styles()
        self._fetch_mods(reset=True)

    def _set_mod_source(self, src: str) -> None:
        self._mod_source = src
        self.btn_src_modrinth.setObjectName("segBtnActive" if src == "Modrinth" else "segBtn")
        self.btn_src_cf.setObjectName("segBtnActive" if src == "CurseForge" else "segBtn")
        self._apply_theme_styles()
        if src == "CurseForge":
            self.mod_status_lbl.setText("CurseForge requires an external API key — switch to Modrinth for instant 1-click installs.")
            self._clear_mod_grid()
            self.btn_load_more.hide()
        else:
            self._fetch_mods(reset=True)

    def _set_mod_view(self, mode: str) -> None:
        self._mod_view_mode = mode
        self._render_mod_hits()

    def _clear_mod_grid(self) -> None:
        self._mod_icon_labels.clear()
        while self.mod_grid.count():
            item = self.mod_grid.takeAt(0)
            if item.widget():
                item.widget().deleteLater()

    @staticmethod
    def _is_worker_running(worker: Any) -> bool:
        if worker is None:
            return False
        try:
            return bool(worker.isRunning())
        except RuntimeError:
            return False

    def _fetch_mods(self, reset: bool = True) -> None:
        if self._mod_source != "Modrinth":
            return
        if self._is_worker_running(self._mod_worker):
            return
        self._mod_worker = None
        if reset:
            self._mod_offset = 0
            self._mod_hits = []
            self._clear_mod_grid()
            self.mod_status_lbl.setText("Searching Modrinth...")
            self.btn_load_more.hide()

        inst = self._current_instance()
        w = ModHubFetchWorker(
            query=self.mod_search_in.text(),
            category=self._mod_category,
            mc_version=str(inst.get("version", "1.21.4")),
            loader=str(inst.get("loader", "Fabric")),
            project_type=self._mod_type,
            offset=self._mod_offset,
            limit=12,
            append=(not reset),
            parent=self,
        )
        self._mod_worker = w
        w.results_ready.connect(self._on_mods_ready)
        w.failed.connect(lambda err: self.mod_status_lbl.setText(f"Modrinth search failed: {err}"))

        def _cleanup_mod_worker(worker=w) -> None:
            if self._mod_worker is worker:
                self._mod_worker = None
            worker.deleteLater()

        w.finished.connect(_cleanup_mod_worker)
        w.start()

    def _on_mods_ready(self, hits: List[Dict[str, Any]], total: int, append: bool) -> None:
        if append:
            self._mod_hits.extend(hits)
        else:
            self._mod_hits = list(hits)
        self._mod_total_hits = total
        self._mod_offset = len(self._mod_hits)
        self.mod_status_lbl.setText(f"Showing {len(self._mod_hits)} of {_format_downloads(total)} compatible items")
        self.btn_load_more.setVisible(self._mod_offset < total)
        self._render_mod_hits()

    def _target_subfolder_for_type(self) -> str:
        return {"mod": "mods", "shader": "shaderpacks", "resourcepack": "resourcepacks"}.get(self._mod_type, "mods")

    def _render_mod_hits(self) -> None:
        self._clear_mod_grid()
        inst = self._current_instance()
        sub_dir = os.path.join(inst.get("path", ""), self._target_subfolder_for_type())
        installed_names = (
            {f.lower() for f in os.listdir(sub_dir) if os.path.isfile(os.path.join(sub_dir, f))}
            if os.path.isdir(sub_dir)
            else set()
        )

        cols = 1 if self._mod_view_mode == "list" else 3
        for idx, hit in enumerate(self._mod_hits):
            slug = hit.get("slug", "")
            pid = hit.get("project_id", "")
            title = hit.get("title", "Item")
            author = hit.get("author", "Author")
            desc = hit.get("description", "")
            dls = _format_downloads(hit.get("downloads", 0))
            is_installed = any(slug.lower() in fn for fn in installed_names if slug)

            card = QFrame()
            card.setObjectName("glassCard")
            cl = QVBoxLayout(card)
            cl.setContentsMargins(14, 14, 14, 14)
            cl.setSpacing(8)

            top = QHBoxLayout()
            top.setSpacing(10)

            icon_lbl = QLabel()
            icon_lbl.setFixedSize(42, 42)
            icon_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            icon_lbl.setStyleSheet("background: #172030; border: 1px solid #263348; border-radius: 10px;")
            icon_lbl.setPixmap(make_vector_pixmap("bolt", self._accent, 20))
            top.addWidget(icon_lbl)

            if hit.get("icon_url"):
                cached = self.pix_cache.get("modhub", pid, 42, 42)
                if cached:
                    icon_lbl.setPixmap(cached)
                else:
                    self._mod_icon_labels[pid] = icon_lbl
                    iw = IconDownloadWorker(pid, hit["icon_url"], 42, self)
                    iw.ready.connect(self._on_mod_icon_ready)

                    def _cleanup_iw(worker=iw) -> None:
                        if worker in self._icon_workers:
                            self._icon_workers.remove(worker)
                        worker.deleteLater()

                    iw.finished.connect(_cleanup_iw)
                    self._icon_workers.append(iw)
                    iw.start()

            meta = QVBoxLayout()
            meta.setSpacing(2)
            t_lbl = QLabel(title)
            t_lbl.setFont(_make_font(11, 700))
            t_lbl.setStyleSheet("color: #F8FAFC;")
            a_lbl = QLabel(f"by {author}")
            a_lbl.setFont(_make_font(8, 500))
            a_lbl.setStyleSheet("color: #64748B;")
            meta.addWidget(t_lbl)
            meta.addWidget(a_lbl)
            top.addLayout(meta, 1)
            cl.addLayout(top)

            d_lbl = QLabel(desc[:105] + ("…" if len(desc) > 105 else ""))
            d_lbl.setWordWrap(True)
            d_lbl.setFont(_make_font(9, 500))
            d_lbl.setStyleSheet("color: #94A3B8;")
            d_lbl.setMinimumHeight(34)
            cl.addWidget(d_lbl)

            foot = QHBoxLayout()
            dl_lbl = QLabel(f"{dls} downloads")
            dl_lbl.setFont(_make_font(8, 600))
            dl_lbl.setStyleSheet("color: #64748B;")
            foot.addWidget(dl_lbl)
            foot.addStretch()

            if slug:
                web_btn = IconTileButton("globe", "Open on Modrinth", size=28, icon_px=13)
                ptype_url = self._mod_type
                web_btn.clicked.connect(lambda _c=False, s=slug, pt=ptype_url: webbrowser.open(f"https://modrinth.com/{pt}/{s}"))
                foot.addWidget(web_btn)

            act = QPushButton("Installed" if is_installed else "+ Install")
            act.setObjectName("segBtnActive" if is_installed else "accentBtn")
            act.setEnabled(not is_installed)
            act.setCursor(Qt.CursorShape.PointingHandCursor)
            act.clicked.connect(lambda _c=False, h=hit, btn=act: self._install_mod(h, btn))
            foot.addWidget(act)
            cl.addLayout(foot)

            self.mod_grid.addWidget(card, idx // cols, idx % cols)

    def _on_mod_icon_ready(self, pid: str, img: QImage) -> None:
        pm = QPixmap.fromImage(img)
        self.pix_cache.put("modhub", pid, 42, 42, pm)
        lbl = self._mod_icon_labels.get(pid)
        if lbl is not None:
            try:
                lbl.setPixmap(pm)
            except RuntimeError:
                pass

    def _install_mod(self, hit: Dict[str, Any], btn: QPushButton) -> None:
        slug = hit.get("slug", "")
        title = hit.get("title", "Item")
        if self._mod_type == "mod":
            risk = get_server_risk_warning(slug, title)
            if risk:
                self.modal.show_message(
                    title="Multiplayer Ban-Risk Advisory",
                    body=(
                        f"{title} may be disallowed or flagged by anticheats on some multiplayer servers:\n\n"
                        f"• {risk}\n\nWould you still like to install this mod?"
                    ),
                    icon_kind="shield",
                    tone="warn",
                    buttons=[
                        ("Cancel", "secondary", lambda: None),
                        ("Install Anyway", "danger", lambda: self._begin_mod_install(hit, btn)),
                    ],
                )
                return
        self._begin_mod_install(hit, btn)

    def _begin_mod_install(self, hit: Dict[str, Any], btn: QPushButton) -> None:
        title = hit.get("title", "Item")
        pid = hit.get("project_id", "")
        inst = self._current_instance()
        target_dir = os.path.join(inst.get("path", ""), self._target_subfolder_for_type())
        try:
            btn.setEnabled(False)
            btn.setText("Installing...")
        except RuntimeError:
            return

        w = ModInstallWorker(
            project_id=pid,
            mc_version=str(inst.get("version", "1.21.4")),
            loader=str(inst.get("loader", "Fabric")),
            target_dir=target_dir,
            parent=self,
        )
        w.status.connect(lambda m: self.mod_status_lbl.setText(m))
        w.done.connect(lambda _pid, files, b=btn: self._on_mod_installed(b, title, files))
        w.failed.connect(lambda _pid, err, b=btn: self._on_mod_install_err(b, title, err))

        def _cleanup_install_w(worker=w) -> None:
            if worker in self._mod_install_workers:
                self._mod_install_workers.remove(worker)
            worker.deleteLater()

        w.finished.connect(_cleanup_install_w)
        self._mod_install_workers.append(w)
        w.start()

    def _on_mod_installed(self, btn: QPushButton, title: str, files: list) -> None:
        try:
            btn.setText("Installed")
            btn.setObjectName("segBtnActive")
            btn.setEnabled(False)
            self._apply_theme_styles()
        except RuntimeError:
            pass
        self.mod_status_lbl.setText(f"Installed {title} ({len(files)} file(s)).")
        self._show_toast(f"Installed {title}")
        self._refresh_home(animate_hero=False)

    def _on_mod_install_err(self, btn: QPushButton, title: str, err: str) -> None:
        try:
            btn.setText("+ Install")
            btn.setEnabled(True)
        except RuntimeError:
            pass
        self.mod_status_lbl.setText(f"Failed to install {title}: {err}")

    # ------------------------------------------------------------------ Full Optimizer & Risky Mod Cleanup

    def _optimize_selected_instance(self) -> None:
        if self._is_worker_running(self._opt_worker):
            return
        self._opt_worker = None
        inst = self._current_instance()
        if horizon_bridge and horizon_bridge.is_horizon_instance(inst):
            self.modal.show_message(
                "Horizon Native Runtime",
                "Horizon (Rust) runs natively and does not use Java FPS optimization mods.",
                icon_kind="bolt",
                tone="info",
            )
            return

        self.modal.show_message(
            title="LowCore 1-Click FPS Optimizer",
            body=(
                f"Install LowCore's curated optimization suite into '{inst.get('name', 'Instance')}' "
                f"(MC {inst.get('version', '1.21.4')} {inst.get('loader', 'Fabric')})?\n\n"
                "Safe Multiplayer Mode (Recommended) skips mods like Debugify & BadOptimizations "
                "that can trigger strict server anticheats."
            ),
            icon_kind="bolt",
            tone="accent",
            width=520,
            buttons=[
                ("Cancel", "secondary", lambda: None),
                ("Include Singleplayer Mods", "danger", lambda: self._start_full_optimize(inst, True)),
                ("Safe Multiplayer Boost", "primary", lambda: self._start_full_optimize(inst, False)),
            ],
        )

    def _start_full_optimize(self, inst: dict, include_risky: bool) -> None:
        self.launch_progress_wrap.show()
        self.launch_bar.setValue(5)
        self.launch_status_lbl.setText("Running LowCore FPS Optimizer...")

        w = FullOptimizeWorker(self.base_dir, inst, include_risky=include_risky, parent=self)
        self._opt_worker = w
        w.progress.connect(lambda m, pct: (self.launch_status_lbl.setText(m), self.launch_bar.setValue(pct)))
        w.done.connect(self._on_opt_done)
        w.failed.connect(self._on_opt_err)

        def _cleanup_opt_w(worker=w) -> None:
            if self._opt_worker is worker:
                self._opt_worker = None
            worker.deleteLater()

        w.finished.connect(_cleanup_opt_w)
        w.start()

    def _on_opt_done(self, res: dict) -> None:
        self.launch_progress_wrap.hide()
        added = len(res.get("installed") or [])
        skipped = len(res.get("already_present") or [])
        self._load_instances()
        self._refresh_all_views(animate_hero=False)
        self.modal.show_message(
            "Optimization Complete",
            f"Installed {added} new optimization mod(s) ({skipped} already installed, zero duplicates).",
            icon_kind="bolt",
            tone="accent",
        )

    def _on_opt_err(self, err: str) -> None:
        self.launch_progress_wrap.hide()
        self.modal.show_message("Optimization Failed", err, icon_kind="shield", tone="danger")

    def _scan_and_clean_risky_mods(self) -> None:
        hits = scan_instances_for_risky_mods(self._instances)
        if not hits:
            self._show_toast("All clear — no anticheat-risky mods found!")
            return
        self._prompt_risky_mod_cleanup(hits)

    def _prompt_risky_mod_cleanup(self, hits: List[dict]) -> None:
        lines: List[str] = []
        for h in hits[:12]:
            inst_nm = h.get("instance_name") or "Instance"
            mod_nm = h.get("mod_name") or h.get("slug") or ""
            file_nm = h.get("file_name") or h.get("filename") or ""
            if mod_nm and file_nm and mod_nm.lower() not in file_nm.lower():
                label = f"{mod_nm} ({file_nm})"
            else:
                label = mod_nm or file_nm or "Unknown Mod"
            reason = h.get("reason") or "May trigger strict multiplayer anticheats."
            lines.append(f"• {inst_nm}: {label} — {reason}")
        if len(hits) > 12:
            lines.append(f"...and {len(hits) - 12} more.")

        def _do_remove() -> None:
            removed = remove_risky_mods_from_instances(hits)
            self._refresh_all_views(animate_hero=False)
            self._show_toast(f"Safely removed {removed} risky mod file(s)!")

        self.modal.show_message(
            title="Multiplayer Ban-Risk Mod Cleanup (v1.3.3)",
            body=(
                "Some older LowCore updates installed optimization mods that may trigger "
                "anticheats on certain multiplayer servers:\n\n"
                + "\n".join(lines)
                + "\n\nWould you like LowCore to safely remove these mods now?"
            ),
            icon_kind="shield",
            tone="warn",
            width=540,
            buttons=[
                ("Keep Mods", "secondary", lambda: None),
                ("Remove Safely", "primary", _do_remove),
            ],
        )

    # ------------------------------------------------------------------ Launching & Instance Actions

    def _launch_selected(self) -> None:
        if self._is_worker_running(self._launch_worker):
            return
        self._launch_worker = None
        account = _cfg_get_active_account(self.cfg)
        if not account:
            self.modal.show_message(
                "Account Required",
                "Sign in with Microsoft or add an Offline profile before launching Minecraft.",
                icon_kind="shield",
                tone="info",
                buttons=[
                    ("Later", "secondary", lambda: None),
                    ("Open Accounts", "primary", self._open_accounts),
                ],
            )
            return

        inst = self._current_instance()
        is_pro = bool(LicenseManager(self.cfg).is_unlocked()) if LicenseManager else False
        self.hero_launch_btn.set_busy(True, "Starting...")
        self.insp_launch_btn.set_busy(True, "Starting...")
        self.det_launch_btn.set_busy(True, "Starting...")
        self.launch_progress_wrap.show()
        self.launch_bar.setValue(6)
        self.launch_status_lbl.setText(f"Preparing {inst.get('name', 'Instance')}...")

        w = LaunchWorker(self.base_dir, inst, account, self.cfg.data, is_premium=is_pro, parent=self)
        self._launch_worker = w
        w.progress.connect(self._on_launch_progress)
        w.log_line.connect(self._on_log_line)
        w.refreshed_account.connect(lambda acc: _cfg_put_account(self.cfg, acc, set_active=True))
        w.launched.connect(self._on_game_started)
        w.finished_session.connect(self._on_game_exited)
        w.error.connect(self._on_launch_error)

        def _cleanup_launch_w(worker=w) -> None:
            if self._launch_worker is worker:
                self._launch_worker = None
            worker.deleteLater()

        w.finished.connect(_cleanup_launch_w)
        w.start()

    def _kill_running_game(self) -> None:
        if self._launch_worker is None:
            return
        try:
            if self._launch_worker.kill_game():
                self.launch_status_lbl.setText("Terminating game process...")
                self._show_toast("Terminating running Minecraft process...")
        except RuntimeError:
            self._launch_worker = None

    def _on_launch_progress(self, msg: str, pct: int) -> None:
        self.launch_status_lbl.setText(msg)
        self.launch_bar.setValue(max(0, min(100, pct)))

    def _on_log_line(self, line: str) -> None:
        self._log_lines.append(line)
        if len(self._log_lines) > 500:
            self._log_lines = self._log_lines[-350:]
        self.logs_view.appendPlainText(line)
        self.console_page.append_line(line)

    def _on_game_started(self, _proc: Any, _t0: float) -> None:
        self.hero_launch_btn.set_busy(True, "Running")
        self.insp_launch_btn.set_busy(True, "Running")
        self.det_launch_btn.set_busy(True, "Running")
        self.hero_kill_btn.show()

        if DiscordRPCManager and self.cfg.data.get("discord_rpc_enabled", True):
            try:
                inst = self._current_instance()
                acc = _cfg_get_active_account(self.cfg) or {}
                priv = self.cfg.data.get("rpc_privacy") or {}
                rpc_priv = {
                    "rpc_show_username": priv.get("show_username", True),
                    "rpc_show_instance": priv.get("show_instance", True),
                }
                is_pro = bool(LicenseManager(self.cfg).is_unlocked()) if LicenseManager else False
                DiscordRPCManager.get_instance().set_game_presence(
                    version=inst.get("version", ""),
                    loader=inst.get("loader", ""),
                    instance_name=inst.get("name", ""),
                    custom_state=self.cfg.data.get("custom_rpc_status", "") or "",
                    is_premium=is_pro,
                    spotify_enabled=bool(self.cfg.data.get("pro_spotify_enabled", False)),
                    player_name=acc.get("name", ""),
                    player_uuid=acc.get("id", ""),
                    account_type=acc.get("type", "offline"),
                    privacy=rpc_priv,
                )
            except Exception:
                pass

        behavior = self.cfg.data.get("on_launch_behavior", "minimize_to_tray")
        if behavior == "close":
            self.hero_canvas.set_ambient_active(False)
            self.pix_cache.clear_all()
            trim_process_memory()
            QTimer.singleShot(400, QApplication.instance().quit)
        elif behavior == "minimize_to_tray" and self.tray:
            self.hero_canvas.set_ambient_active(False)
            self.pix_cache.clear_all()
            trim_process_memory()
            self.hide()

    def _on_game_exited(self, inst_name: str, elapsed_sec: int) -> None:
        self.stats.record_session(inst_name, elapsed_sec)
        self.hero_launch_btn.set_busy(False)
        self.insp_launch_btn.set_busy(False)
        self.det_launch_btn.set_busy(False)
        self.hero_kill_btn.hide()
        self.launch_progress_wrap.hide()
        if not self.isVisible():
            self._restore_from_tray()
        self._refresh_detail_view()
        self._sync_discord_menu_rpc()

    def _on_launch_error(self, err: str) -> None:
        self.hero_launch_btn.set_busy(False)
        self.insp_launch_btn.set_busy(False)
        self.det_launch_btn.set_busy(False)
        self.hero_kill_btn.hide()
        self.launch_progress_wrap.hide()
        self.modal.show_message("Launch Failed", err, icon_kind="shield", tone="danger")

    def _create_new_instance(self) -> None:
        def _on_create(name: str, ver: str, loader: str) -> None:
            self.instance_mgr.create_instance(name, ver, loader)
            self._load_instances()
            self._selected_idx = len(self._instances) - 1
            self._refresh_all_views(animate_hero=True)
            self._show_toast(f"Created instance '{name}'")

        self.modal.show_instance_editor(None, VersionsFetchWorker, _on_create)

    def _edit_selected_instance(self) -> None:
        inst = self._current_instance()

        def _on_save(name: str, ver: str, loader: str) -> None:
            try:
                self.instance_mgr.update_instance(inst.get("path", ""), name, ver, loader)
                self._load_instances()
                self._refresh_all_views(animate_hero=False)
                self._show_toast(f"Updated '{name}'")
            except Exception as exc:
                self.modal.show_message("Edit Failed", str(exc), icon_kind="shield", tone="danger")

        self.modal.show_instance_editor(inst, VersionsFetchWorker, _on_save)

    def _open_importer(self) -> None:
        self.modal.show_importer(self.instance_mgr, core_importer, self._on_imported_instances)

    def _on_imported_instances(self, created: list) -> None:
        self._load_instances()
        self._refresh_all_views(animate_hero=False)
        self._show_toast(f"Imported {len(created)} instance(s) into LowCore!")

    def _save_instance_ram(self) -> None:
        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]
        val = int(self.inst_ram_cb.currentData() or 0)
        if val <= 0:
            inst.pop("ram_mb", None)
            toast_msg = "Instance RAM reset to Global Launcher Default"
        else:
            inst["ram_mb"] = val
            toast_msg = f"Instance RAM set to {val} MB"
        cfg_file = os.path.join(inst.get("path", ""), "instance.json")
        try:
            with open(cfg_file, "w", encoding="utf-8") as f:
                json.dump(inst, f, indent=4)
            self._show_toast(toast_msg)
            self._refresh_all_views(animate_hero=False)
        except Exception as exc:
            self.modal.show_message("Save Failed", str(exc), icon_kind="shield", tone="danger")

    def _pick_instance_cover_image(self) -> None:
        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]
        path, _ = QFileDialog.getOpenFileName(
            self,
            "Choose Custom Instance Cover Artwork",
            "",
            "Images (*.png *.jpg *.jpeg *.webp)",
        )
        if not path or not os.path.isfile(path):
            return
        ext = os.path.splitext(path)[1].lower() or ".png"
        dest = os.path.join(inst.get("path", ""), f"lowcore_cover{ext}")
        try:
            os.makedirs(inst.get("path", ""), exist_ok=True)
            shutil.copy2(path, dest)
            inst["custom_image"] = dest
            cfg_file = os.path.join(inst.get("path", ""), "instance.json")
            with open(cfg_file, "w", encoding="utf-8") as f:
                json.dump(inst, f, indent=4)
            for sc in ("hero", "dock", "grid", "inspector"):
                self.pix_cache.purge_scope(sc)
            self._refresh_all_views(animate_hero=False)
            self._show_toast("Custom instance cover artwork saved!")
        except Exception as exc:
            self.modal.show_message("Cover Image Error", str(exc), icon_kind="shield", tone="danger")

    def _reset_instance_cover_image(self) -> None:
        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]
        inst.pop("custom_image", None)
        cfg_file = os.path.join(inst.get("path", ""), "instance.json")
        try:
            with open(cfg_file, "w", encoding="utf-8") as f:
                json.dump(inst, f, indent=4)
            for sc in ("hero", "dock", "grid", "inspector"):
                self.pix_cache.purge_scope(sc)
            self._refresh_all_views(animate_hero=False)
            self._show_toast("Reset cover artwork to official Mojang release default.")
        except Exception as exc:
            self.modal.show_message("Reset Failed", str(exc), icon_kind="shield", tone="danger")

    def _delete_detail_instance(self) -> None:
        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]

        def _confirm_del() -> None:
            self.instance_mgr.delete_instance(inst.get("path", ""))
            self._load_instances()
            self._selected_idx = 0
            self._switch_tab(1)
            self._refresh_all_views(animate_hero=False)
            self._show_toast("Instance deleted.")

        self.modal.show_message(
            title="Delete Instance",
            body=f"Permanently delete '{inst.get('name', 'Instance')}' along with its mods, configs, and worlds?",
            icon_kind="trash",
            tone="danger",
            buttons=[
                ("Cancel", "secondary", lambda: None),
                ("Delete Permanently", "danger", _confirm_del),
            ],
        )

    def _open_detail_folder(self, sub: str = "") -> None:
        inst = self._instances[max(0, min(self._detail_inst_idx, len(self._instances) - 1))]
        path = os.path.join(inst.get("path", ""), sub) if sub else inst.get("path", "")
        os.makedirs(path, exist_ok=True)
        try:
            if sys.platform == "win32":
                os.startfile(path)
            elif sys.platform == "darwin":
                subprocess.Popen(["open", path])
            else:
                subprocess.Popen(["xdg-open", path])
        except Exception:
            pass

    def _save_logs_file(self) -> None:
        path, _ = QFileDialog.getSaveFileName(self, "Save Launch Log", "lowcore_log.txt", "Text Files (*.txt)")
        if path:
            try:
                with open(path, "w", encoding="utf-8") as f:
                    f.write(self.logs_view.toPlainText())
                self._show_toast("Launch log saved!")
            except Exception as exc:
                self.modal.show_message("Save Failed", str(exc), icon_kind="shield", tone="danger")

    def _open_accounts(self) -> None:
        self._open_settings("accounts")

    def _open_settings(self, section: str = "general") -> None:
        if self.stack.currentIndex() == 8 and section == "general":
            self._switch_tab(self._prev_tab_before_settings)
            return
        self.settings_page.select_section(section)
        self._switch_tab(8)

    def _on_accounts_updated(self) -> None:
        self._refresh_profile_chip()
        self.wardrobe_page.refresh_profile(force=True)
        self._sync_discord_menu_rpc()

    def _on_settings_saved(self) -> None:
        self.base_dir = self.cfg.get("game_dir") or self.base_dir
        self.instance_mgr = InstanceManager(self.base_dir)
        self._load_instances()
        self._apply_theme_styles()
        self._refresh_all_views(animate_hero=False)

    def _spawn_classic_window(self) -> None:
        try:
            from ui.main_window import MainWindow
            self._classic_win = MainWindow(self.cfg)
            self._classic_win.show()
        except Exception as exc:
            self.modal.show_message("Classic UI", f"Could not open Classic UI: {exc}", icon_kind="shield", tone="danger")

    def _show_notifications(self) -> None:
        self.btn_alerts.set_dot(False)
        anchor_x = self.btn_alerts.mapTo(self.shell_frame, QPoint(self.btn_alerts.width(), 0)).x()
        self.notif_drawer.toggle(self._notifications, V133_CHANGELOG, anchor_x)

    # ------------------------------------------------------------------ Frameless Rounded Resizable Window & Lifecycle

    def _toggle_maximize(self) -> None:
        if self.isMaximized():
            self.showNormal()
        else:
            self.showMaximized()

    def _detect_resize_edges(self, local_pos: QPoint) -> Qt.Edge:
        if self.isMaximized():
            return Qt.Edge(0)
        m = self._resize_margin
        x, y, w, h = local_pos.x(), local_pos.y(), self.width(), self.height()
        edges = Qt.Edge(0)
        if x <= m:
            edges |= Qt.Edge.LeftEdge
        elif x >= w - m:
            edges |= Qt.Edge.RightEdge
        if y <= m:
            edges |= Qt.Edge.TopEdge
        elif y >= h - m:
            edges |= Qt.Edge.BottomEdge
        return edges

    def _cursor_for_edges(self, edges: Qt.Edge) -> Qt.CursorShape:
        left = bool(edges & Qt.Edge.LeftEdge)
        right = bool(edges & Qt.Edge.RightEdge)
        top = bool(edges & Qt.Edge.TopEdge)
        bottom = bool(edges & Qt.Edge.BottomEdge)
        if (left and top) or (right and bottom):
            return Qt.CursorShape.SizeFDiagCursor
        if (right and top) or (left and bottom):
            return Qt.CursorShape.SizeBDiagCursor
        if left or right:
            return Qt.CursorShape.SizeHorCursor
        if top or bottom:
            return Qt.CursorShape.SizeVerCursor
        return Qt.CursorShape.ArrowCursor

    def eventFilter(self, watched: Any, event: Any) -> bool:
        try:
            if not self.isVisible() or self.isMaximized():
                return super().eventFilter(watched, event)
            et = event.type()
            if et == QEvent.Type.MouseMove and isinstance(watched, QWidget) and watched.window() is self:
                if self._resize_edges == Qt.Edge(0) and not (event.buttons() & Qt.MouseButton.LeftButton):
                    gpos = event.globalPosition().toPoint()
                    lpos = self.mapFromGlobal(gpos)
                    edges = self._detect_resize_edges(lpos)
                    if edges != Qt.Edge(0):
                        self.setCursor(self._cursor_for_edges(edges))
                    elif self.cursor().shape() in (
                        Qt.CursorShape.SizeHorCursor,
                        Qt.CursorShape.SizeVerCursor,
                        Qt.CursorShape.SizeFDiagCursor,
                        Qt.CursorShape.SizeBDiagCursor,
                    ):
                        self.unsetCursor()
            elif et == QEvent.Type.MouseButtonPress and isinstance(watched, QWidget) and watched.window() is self:
                if event.button() == Qt.MouseButton.LeftButton:
                    gpos = event.globalPosition().toPoint()
                    lpos = self.mapFromGlobal(gpos)
                    edges = self._detect_resize_edges(lpos)
                    if edges != Qt.Edge(0):
                        wh = self.windowHandle()
                        if wh is not None and wh.startSystemResize(edges):
                            return True
                        self._resize_edges = edges
                        self._resize_start_pos = gpos
                        self._resize_start_geom = self.geometry()
                        return True
        except Exception:
            pass
        return super().eventFilter(watched, event)

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        if hasattr(self, "modal"):
            self.modal.sync_bounds()

    def changeEvent(self, event) -> None:
        super().changeEvent(event)
        et = event.type()
        if et == QEvent.Type.WindowStateChange:
            self._apply_theme_styles()
            self.hero_canvas.set_ambient_active(self.stack.currentIndex() == 0 and not self.isMinimized() and self.isActiveWindow())
        elif et == QEvent.Type.ActivationChange:
            self.hero_canvas.set_ambient_active(self.stack.currentIndex() == 0 and self.isActiveWindow() and self.isVisible())

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            pos = event.position().toPoint()
            edges = self._detect_resize_edges(pos)
            if edges != Qt.Edge(0):
                wh = self.windowHandle()
                if wh is not None and wh.startSystemResize(edges):
                    return
                self._resize_edges = edges
                self._resize_start_pos = event.globalPosition().toPoint()
                self._resize_start_geom = self.geometry()
                return
            if pos.y() <= 56:
                self._drag_pos = event.globalPosition().toPoint() - self.frameGeometry().topLeft()
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:
        if self._resize_edges != Qt.Edge(0) and self._resize_start_pos is not None and self._resize_start_geom is not None:
            delta = event.globalPosition().toPoint() - self._resize_start_pos
            g = QRect(self._resize_start_geom)
            min_w, min_h = self.minimumWidth(), self.minimumHeight()
            if self._resize_edges & Qt.Edge.LeftEdge:
                new_l = min(g.right() - min_w, g.left() + delta.x())
                g.setLeft(new_l)
            if self._resize_edges & Qt.Edge.RightEdge:
                g.setRight(max(g.left() + min_w, g.right() + delta.x()))
            if self._resize_edges & Qt.Edge.TopEdge:
                new_t = min(g.bottom() - min_h, g.top() + delta.y())
                g.setTop(new_t)
            if self._resize_edges & Qt.Edge.BottomEdge:
                g.setBottom(max(g.top() + min_h, g.bottom() + delta.y()))
            self.setGeometry(g)
            return

        if self._drag_pos is not None and event.buttons() & Qt.MouseButton.LeftButton:
            if self.isMaximized():
                ratio = event.position().x() / max(1, self.width())
                self.showNormal()
                self._drag_pos = QPoint(int(self.width() * ratio), 24)
            self.move(event.globalPosition().toPoint() - self._drag_pos)
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        self._drag_pos = None
        self._resize_edges = Qt.Edge(0)
        self._resize_start_pos = None
        self._resize_start_geom = None
        super().mouseReleaseEvent(event)

    def mouseDoubleClickEvent(self, event) -> None:
        if event.position().y() <= 56:
            self._toggle_maximize()
        super().mouseDoubleClickEvent(event)

    def closeEvent(self, event) -> None:
        self.hero_canvas.set_ambient_active(False)
        app = QApplication.instance()
        if app is not None:
            try:
                app.removeEventFilter(self)
            except Exception:
                pass
        if DiscordRPCManager:
            try:
                DiscordRPCManager.shutdown()
            except Exception:
                pass
        super().closeEvent(event)

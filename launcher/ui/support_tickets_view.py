"""
LowCore In-App Support Bot & Live Discord Support Tickets View (PyQt6)

Modern high-DPI support experience matching LowCore's Obsidian/glass aesthetic:
- Crisp @2x circular LowCore Mage avatar (bot/staff) & Minecraft head/initial avatar (user)
- Grouped message bubbles with 12px 16px padding, max 72% width, asymmetric 16px/4px corners, and 1px hairline borders
- Smooth scroll-to-bottom animation + subtle animated "LowCore Support Bot is typing..." indicator
- Guided Bot Flow: Issue Category -> Minecraft Username (IGN) -> MC Version & System Check -> Tailored Tips -> Solve Check -> Auto-Attach Logs + 10 MB Media + "Are you sure?" + 3-Hour Cooldown -> Live Discord Staff Chat
"""

from __future__ import annotations

import base64
import datetime
import json
import mimetypes
import os
import platform
import re
import sys
import threading
import time
from functools import lru_cache
from typing import Any, Callable, Dict, List, Optional, Tuple

import requests
from PyQt6.QtCore import (
    QEasingCurve,
    QEvent,
    QPointF,
    QPropertyAnimation,
    QRect,
    QRectF,
    QSize,
    Qt,
    QThread,
    QTimer,
    QUrl,
    QVariantAnimation,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QColor,
    QDesktopServices,
    QFont,
    QFontMetrics,
    QIcon,
    QImage,
    QLinearGradient,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
)
from PyQt6.QtWidgets import (
    QApplication,
    QFileDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QStackedWidget,
    QVBoxLayout,
    QWidget,
)

from core.config import _resolve_config_dir
from core.optimization import OptimizationEngine
from core.version import APP_VERSION
from ui.shell_overlays import AnimatedToggleSwitch

# Single easy-to-edit endpoint constant for the FastAPI Discord ticket bridge
TICKET_API_URL = "http://127.0.0.1:8000"

REQUEST_TIMEOUT_SEC = 60
COOLDOWN_SECONDS = 3 * 60 * 60  # 3 hours
POLL_INTERVAL_MS = 5000
MAX_DESCRIPTION_CHARS = 2000
MAX_ATTACHMENT_BYTES = 10 * 1024 * 1024  # 10 MB strict Discord cap
ALLOWED_ATTACHMENT_EXTS = (
    ".png",
    ".jpg",
    ".jpeg",
    ".webp",
    ".gif",
    ".mp4",
    ".mov",
    ".webm",
    ".mkv",
)

ISSUE_CATEGORIES = (
    "Game Crash / Exit Code",
    "Low FPS / Lag",
    "Login / Account",
    "Mods / Modpack",
    "Other",
)

MC_VERSION_CHIPS = [
    "1.21.11",
    "1.21.8",
    "1.21.5",
    "1.21.4",
    "1.21.1",
    "1.20.4",
    "1.8.9",
    "26.3",
]

_MIME_FALLBACKS = {
    ".png": "image/png",
    ".jpg": "image/jpeg",
    ".jpeg": "image/jpeg",
    ".webp": "image/webp",
    ".gif": "image/gif",
    ".mp4": "video/mp4",
    ".mov": "video/quicktime",
    ".webm": "video/webm",
    ".mkv": "video/x-matroska",
}

_MAGE_AVATAR_CACHE: Dict[Tuple[str, str], QPixmap] = {}


@lru_cache(maxsize=64)
def _sfont(pt: int, weight: int = 500, letter_spacing: float = 0.0) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Arial", "Noto Sans"])
    f.setStyleHint(QFont.StyleHint.SansSerif)
    f.setPointSize(pt)
    f.setWeight(QFont.Weight(weight))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    if letter_spacing:
        f.setLetterSpacing(QFont.SpacingType.AbsoluteSpacing, letter_spacing)
    return f


def _col(hex_c: str, alpha: int = 255) -> QColor:
    c = QColor(hex_c)
    if not c.isValid():
        c = QColor("#10B981")
    c.setAlpha(max(0, min(255, int(alpha))))
    return c


def _rgba(hex_c: str, alpha: float) -> str:
    c = _col(hex_c)
    return f"rgba({c.red()}, {c.green()}, {c.blue()}, {max(0.0, min(1.0, alpha)):.3f})"


def _soft_tint(hex_c: str, is_light: bool) -> QColor:
    """Blends theme accent softly with neutral slate so bubbles never have harsh red/pink neon outlines."""
    ac = _col(hex_c)
    base = QColor("#2563EB") if is_light else QColor("#38BDF8")
    r = int(ac.red() * 0.65 + base.red() * 0.35)
    g = int(ac.green() * 0.65 + base.green() * 0.35)
    b = int(ac.blue() * 0.65 + base.blue() * 0.35)
    return QColor(r, g, b)


def _format_bytes(n: int) -> str:
    if n >= 1024 * 1024:
        return f"{n / (1024.0 * 1024.0):.2f} MB"
    if n >= 1024:
        return f"{n / 1024.0:.1f} KB"
    return f"{n} B"


def _format_cooldown_duration(rem_sec: int) -> str:
    rem = max(1, int(rem_sec))
    hrs = rem // 3600
    mins = (rem % 3600) // 60
    secs = rem % 60
    if hrs > 0:
        return f"{hrs}h {mins:02d}m {secs:02d}s"
    if mins > 0:
        return f"{mins}m {secs:02d}s"
    return f"{secs}s"


_PROFANITY_LEET_MAP = str.maketrans({
    "@": "a",
    "4": "a",
    "0": "o",
    "1": "i",
    "!": "i",
    "3": "e",
    "$": "s",
    "5": "s",
    "7": "t",
    "+": "t",
})

_PROFANITY_REGEX = re.compile(
    r"\b(?:"
    r"f+u+c+k+(?:e+r+|i+n+g*|e+d+|s+)?|"
    r"m+o+t+h+e+r+f+u+c+k+(?:e+r+)?|"
    r"s+h+i+t+(?:t+y+|h+e+a+d+|s+)?|"
    r"b+i+t+c+h+(?:e+s+|y+|i+n+g+)?|"
    r"a+s+s+h+o+l+e+s*|"
    r"b+a+s+t+a+r+d+s*|"
    r"c+u+n+t+s*|"
    r"d+i+c+k+(?:h+e+a+d+|s+)?|"
    r"p+u+s+s+(?:y+|i+e+s+)|"
    r"w+h+o+r+e+s*|"
    r"s+l+u+t+s*|"
    r"f+a+g+(?:g+o+t+)?s*|"
    r"r+e+t+a+r+d+(?:e+d+|s+)?|"
    r"n+i+g+g+(?:a+|e+r+)s*|"
    r"d+u+m+b+a+s+s+|"
    r"j+a+c+k+a+s+s+|"
    r"b+u+l+l+s+h+i+t+|"
    r"s+t+f+u+|"
    r"k+y+s+|"
    r"s+u+c+k+\s+m+y|"
    r"f+\*+c*k+|"
    r"s+h+\*+t+|"
    r"b+\*+t+c+h+"
    r")\b",
    re.IGNORECASE,
)


def _contains_profanity(text: str) -> bool:
    raw = str(text or "").strip()
    if not raw:
        return False
    if _PROFANITY_REGEX.search(raw):
        return True
    # Check normalized leetspeak & collapsed repeated characters (e.g. "b1tch", "f u c k", "biiiitch")
    norm = raw.lower().translate(_PROFANITY_LEET_MAP)
    norm_clean = re.sub(r"[^a-z0-9\s]", "", norm)
    if _PROFANITY_REGEX.search(norm_clean):
        return True
    collapsed = re.sub(r"(.)\1{2,}", r"\1", norm_clean)
    if _PROFANITY_REGEX.search(collapsed):
        return True
    # Also check obfuscated spaced single letters like "f u c k" or "b i t c h"
    despaced = re.sub(r"\b([a-z])\s+(?=[a-z]\b)", r"\1", norm_clean)
    if _PROFANITY_REGEX.search(despaced):
        return True
    return False


_NON_ISSUE_FILLERS = {
    "hi", "hii", "hey", "hello", "yo", "sup", "hola", "ok", "okay", "k", "kk",
    "yes", "yeah", "yep", "no", "nope", "nah", "idk", "dunno", "maybe",
    "test", "testing", "lol", "lmao", "rofl", "bruh", "bro", "none", "nothing",
    "stuff", "thing", "help", "pls", "please", "why", "what", "hmm", "uh",
}

_GIBBERISH_MASH = re.compile(r"^(?:asdf+|qwer+|zxcv+|hjkl+|jkl+|wasd+|[a-z]{1,2})$", re.IGNORECASE)


def _is_valid_issue_description(text: str) -> bool:
    s = " ".join(str(text or "").split())
    if len(s) < 3:
        return False
    letters = re.findall(r"[A-Za-z]", s)
    if len(letters) < 3:
        return False
    low = s.lower().strip(".,!? ")
    if low in _NON_ISSUE_FILLERS:
        return False
    if _GIBBERISH_MASH.match(low):
        return False
    # Reject single repetitive token like "aaaaaa" or "xxxxxx"
    if " " not in low and len(set(low)) <= 2 and len(low) >= 4:
        return False
    # Reject obvious consonant-only keyboard mash (6+ consecutive consonants with zero vowels)
    if " " not in low and len(low) >= 6 and not re.search(r"[aeiouy]", low):
        return False
    return True


def _extract_valid_ign(text: str) -> Optional[str]:
    s = " ".join(str(text or "").split())
    if not s:
        return None
    s = re.sub(r"^(?:my\s+(?:mc\s+)?(?:ign|username|name)\s*(?:is|:)?\s*|ign\s*[:\-]?\s*)", "", s, flags=re.IGNORECASE).strip()
    if not re.fullmatch(r"[A-Za-z0-9_]{3,16}", s):
        return None
    if s.lower() in {"yes", "yeah", "yep", "nope", "nah", "idk", "okay", "none", "nothing", "help", "hello", "test"}:
        return None
    return s


def _extract_valid_mc_version(text: str) -> Optional[str]:
    s = " ".join(str(text or "").split())
    if not s:
        return None
    s_strip = re.sub(r"^(?:mc|minecraft|version|ver|v)\s*[:\-]?\s*", "", s, flags=re.IGNORECASE).strip()
    if s_strip in MC_VERSION_CHIPS:
        return s_strip
    m = re.search(r"\b((?:1\.\d{1,2}(?:\.\d{1,2})?|26\.\d{1,2}(?:\.\d{1,2})?|\d{2}w\d{2}[a-z])(?:-(?:pre|rc)\d+)?)\b", s_strip, re.IGNORECASE)
    if m:
        return m.group(1)
    return None


def _classify_step4_reply(text: str) -> str:
    s = " ".join(str(text or "").split()).lower().strip(".,!? ")
    if not s:
        return "invalid"
    fixed_terms = {
        "yes", "yeah", "yep", "yup", "fixed", "solved", "worked",
        "it worked", "that worked", "that fixed it", "it works", "all good",
        "yes fixed", "yes that fixed it", "thanks it worked", "fixed it",
    }
    escalate_terms = {
        "no", "nope", "nah", "didnt work", "didn't work", "not fixed",
        "still broken", "still crashing", "still lagging", "same issue",
        "real person", "human", "staff", "support", "still need a real person",
        "contact support", "open ticket", "ticket",
    }
    if s in fixed_terms or any(k in s for k in ("fixed it", "that fixed", "it worked", "that worked")):
        return "fixed"
    if s in escalate_terms or any(k in s for k in ("real person", "talk to staff", "didn't work", "didnt work", "not fixed", "still broken", "still crashing", "still lagging")):
        return "escalate"
    if _is_valid_issue_description(s) and len(s) >= 5:
        return "note"
    return "invalid"


def _find_mage_logo_asset() -> str:
    """Locates assets/logo.png cleanly across dev & packaged Nuitka layouts."""
    here = os.path.dirname(os.path.abspath(__file__))
    candidates = [
        os.path.normpath(os.path.join(here, "..", "assets", "logo.png")),
        os.path.normpath(os.path.join(os.getcwd(), "assets", "logo.png")),
        os.path.normpath(os.path.join(os.getcwd(), "launcher", "assets", "logo.png")),
    ]
    if getattr(sys, "frozen", False):
        exe_dir = os.path.dirname(os.path.abspath(sys.executable))
        candidates.insert(0, os.path.join(exe_dir, "assets", "logo.png"))
        meipass = getattr(sys, "_MEIPASS", "")
        if meipass:
            candidates.insert(0, os.path.join(meipass, "assets", "logo.png"))
    for p in candidates:
        if p and os.path.isfile(p):
            return p
    return ""


def build_mage_avatar_pixmap(
    display_px: int = 32,
    accent: str = "#10B981",
    ring_hex: str = "#334155",
    logo_fn: Optional[Callable[..., QPixmap]] = None,
) -> QPixmap:
    """Renders a crisp @2x circular LowCore Mage avatar (64x64 DPR=2 for 32x32 UI)."""
    ck = (f"{display_px}:{accent.lower()}", ring_hex.lower())
    cached = _MAGE_AVATAR_CACHE.get(ck)
    if cached is not None and not cached.isNull():
        return cached

    dpr = 2
    px = display_px * dpr
    out = QPixmap(px, px)
    out.fill(Qt.GlobalColor.transparent)

    p = QPainter(out)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)

    circle = QPainterPath()
    circle.addEllipse(QRectF(1.5, 1.5, px - 3.0, px - 3.0))

    # Subtle dark glass backing behind the circular Mage emblem
    bg_grad = QLinearGradient(0.0, 0.0, float(px), float(px))
    bg_grad.setColorAt(0.0, QColor(20, 26, 38, 245))
    bg_grad.setColorAt(1.0, QColor(12, 16, 24, 245))
    p.fillPath(circle, bg_grad)

    # Clip to circle and composite assets/logo.png at full 2x crispness
    p.save()
    p.setClipPath(circle)

    src_pm: Optional[QPixmap] = None
    asset_path = _find_mage_logo_asset()
    if asset_path:
        img = QImage(asset_path)
        if not img.isNull():
            pad_px = px - 10
            scaled_img = img.scaled(
                pad_px,
                pad_px,
                Qt.AspectRatioMode.KeepAspectRatio,
                Qt.TransformationMode.SmoothTransformation,
            )
            src_pm = QPixmap.fromImage(scaled_img)
    if (src_pm is None or src_pm.isNull()) and callable(logo_fn):
        try:
            cand = logo_fn(display_px - 4, christmas=False)
            if cand is not None and not cand.isNull():
                src_pm = cand
        except Exception:
            src_pm = None

    if src_pm is not None and not src_pm.isNull():
        target = px - 10
        dx = (px - target) / 2.0
        dy = (px - target) / 2.0
        p.drawPixmap(QRectF(dx, dy, target, target), src_pm, QRectF(src_pm.rect()))
    else:
        # Crisp custom-painted Mage diamond/hat emblem fallback if asset is absent
        ac_c = _col(accent)
        emblem = QPainterPath()
        cx, cy = px * 0.5, px * 0.52
        emblem.moveTo(cx, cy - px * 0.28)
        emblem.lineTo(cx + px * 0.22, cy + px * 0.14)
        emblem.lineTo(cx, cy + px * 0.24)
        emblem.lineTo(cx - px * 0.22, cy + px * 0.14)
        emblem.closeSubpath()
        p.fillPath(emblem, ac_c)
        p.setPen(QPen(QColor(255, 255, 255, 220), 2.2, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
        p.drawPath(emblem)

    p.restore()

    # Crisp 1px hairline ring border
    ring_c = _col(ring_hex, 190)
    p.setBrush(Qt.BrushStyle.NoBrush)
    p.setPen(QPen(ring_c, 2.0))
    p.drawEllipse(QRectF(1.5, 1.5, px - 3.0, px - 3.0))
    p.end()

    out.setDevicePixelRatio(float(dpr))
    _MAGE_AVATAR_CACHE[ck] = out
    return out


def build_user_avatar_pixmap(
    username: str,
    account: Optional[Dict[str, Any]] = None,
    display_px: int = 32,
    accent: str = "#10B981",
    ring_hex: str = "#334155",
    on_ready: Optional[Callable[[], None]] = None,
) -> QPixmap:
    """Renders a crisp @2x circular Minecraft head avatar or clean monogram initial badge."""
    dpr = 2
    px = display_px * dpr

    head_pm: Optional[QPixmap] = None
    try:
        from core.avatar_service import AvatarService

        acc = dict(account) if isinstance(account, dict) else None
        if not acc and username:
            acc = {"name": username, "type": "offline"}
        if acc and acc.get("name"):
            cand = AvatarService.get_avatar(acc, size=px, on_ready=on_ready, blocking=False)
            if cand is not None and not cand.isNull():
                head_pm = cand
    except Exception:
        head_pm = None

    out = QPixmap(px, px)
    out.fill(Qt.GlobalColor.transparent)
    p = QPainter(out)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)

    circle = QPainterPath()
    circle.addEllipse(QRectF(1.5, 1.5, px - 3.0, px - 3.0))

    if head_pm is not None and not head_pm.isNull():
        p.save()
        p.setClipPath(circle)
        scaled = head_pm.scaled(
            px,
            px,
            Qt.AspectRatioMode.KeepAspectRatioByExpanding,
            Qt.TransformationMode.SmoothTransformation,
        )
        p.drawPixmap(QRectF(0.0, 0.0, px, px), scaled, QRectF(scaled.rect()))
        p.restore()
    else:
        tint = _soft_tint(accent, is_light=False)
        grad = QLinearGradient(0.0, 0.0, float(px), float(px))
        grad.setColorAt(0.0, QColor(tint.red(), tint.green(), tint.blue(), 220))
        grad.setColorAt(1.0, QColor(24, 32, 48, 240))
        p.fillPath(circle, grad)

        initial = (str(username or "P").strip()[:1] or "P").upper()
        p.setPen(QColor("#F8FAFC"))
        f = _sfont(13, 800)
        p.setFont(f)
        p.drawText(QRectF(0.0, 0.0, float(px), float(px)), Qt.AlignmentFlag.AlignCenter, initial)

    p.setBrush(Qt.BrushStyle.NoBrush)
    p.setPen(QPen(_col(ring_hex, 190), 2.0))
    p.drawEllipse(QRectF(1.5, 1.5, px - 3.0, px - 3.0))
    p.end()

    out.setDevicePixelRatio(float(dpr))
    return out


class _SmoothPillButton(QPushButton):
    """Crisp @2x anti-aliased rounded button with smooth hover & press animation (zero choppy QSS borders)."""

    def __init__(
        self,
        text: str = "",
        variant: str = "secondary",
        radius: float = 11.0,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(text, parent)
        self._variant = variant  # "accent" | "secondary" | "ghost" | "pill"
        self._radius = float(radius)
        self._theme: Dict[str, Any] = {}
        self._hover_t = 0.0
        self._press_t = 0.0
        self._hover_anim = QVariantAnimation(self)
        self._hover_anim.setDuration(140)
        self._hover_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._hover_anim.valueChanged.connect(self._on_hover_val)

        self._press_anim = QVariantAnimation(self)
        self._press_anim.setDuration(90)
        self._press_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._press_anim.valueChanged.connect(self._on_press_val)

        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setAutoDefault(False)
        self.setDefault(False)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setStyleSheet("")

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = dict(theme or {})
        self.update()

    def _on_hover_val(self, val: Any) -> None:
        self._hover_t = float(val)
        self.update()

    def _on_press_val(self, val: Any) -> None:
        self._press_t = float(val)
        self.update()

    def enterEvent(self, event) -> None:
        if self.isEnabled():
            self._hover_anim.stop()
            self._hover_anim.setStartValue(self._hover_t)
            self._hover_anim.setEndValue(1.0)
            self._hover_anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._hover_anim.stop()
        self._hover_anim.setStartValue(self._hover_t)
        self._hover_anim.setEndValue(0.0)
        self._hover_anim.start()
        if self._press_t > 0.0:
            self._press_anim.stop()
            self._press_anim.setStartValue(self._press_t)
            self._press_anim.setEndValue(0.0)
            self._press_anim.start()
        super().leaveEvent(event)

    def mousePressEvent(self, event) -> None:
        if self.isEnabled() and event.button() == Qt.MouseButton.LeftButton:
            self._press_anim.stop()
            self._press_anim.setStartValue(self._press_t)
            self._press_anim.setEndValue(1.0)
            self._press_anim.start()
        super().mousePressEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        self._press_anim.stop()
        self._press_anim.setStartValue(self._press_t)
        self._press_anim.setEndValue(0.0)
        self._press_anim.start()
        super().mouseReleaseEvent(event)

    def sizeHint(self) -> QSize:
        fm = QFontMetrics(self.font())
        txt = self.text().replace("&&", "&")
        tw = fm.horizontalAdvance(txt) if txt else 0
        ico_w = (self.iconSize().width() + 7) if not self.icon().isNull() else 0
        pad_x = 30 if self._variant == "accent" else 26
        return QSize(max(super().sizeHint().width(), tw + ico_w + pad_x), max(24, self.height() or 34))

    def paintEvent(self, event) -> None:
        t = self._theme
        is_light = bool(t.get("is_light", False))
        ac = _col(t.get("accent", "#10B981"))
        ac_hov = _col(t.get("accent_hover", "#059669"))
        ink = _col(t.get("accent_text", "#04130D"))
        text_c = _col(t.get("text", "#F8FAFC"))
        sub_c = _col(t.get("text_sub", "#94A3B8"))
        enabled = self.isEnabled()

        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        p.setRenderHint(QPainter.RenderHint.TextAntialiasing, True)

        inset = 1.0 + 0.5 * self._press_t
        rect = QRectF(self.rect()).adjusted(inset, inset, -inset, -inset)
        if rect.width() <= 4 or rect.height() <= 4:
            p.end()
            return

        hov = self._hover_t if enabled else 0.0
        prs = self._press_t if enabled else 0.0

        def _lerp_col(c1: QColor, c2: QColor, k: float) -> QColor:
            k = max(0.0, min(1.0, k))
            return QColor(
                int(c1.red() + (c2.red() - c1.red()) * k),
                int(c1.green() + (c2.green() - c1.green()) * k),
                int(c1.blue() + (c2.blue() - c1.blue()) * k),
                int(c1.alpha() + (c2.alpha() - c1.alpha()) * k),
            )

        if self._variant == "accent":
            base_bg = QColor(ac)
            base_bg.setAlpha(245 if enabled else 95)
            hov_bg = QColor(ac_hov)
            hov_bg.setAlpha(255)
            fill = _lerp_col(base_bg, hov_bg, hov)
            if prs > 0.01:
                fill = fill.darker(108)
            bd_base = QColor(255, 255, 255, 58 if not is_light else 42)
            bd_hov = QColor(ink.red(), ink.green(), ink.blue(), 170)
            bd = _lerp_col(bd_base, bd_hov, hov)
            fg = QColor(ink.red(), ink.green(), ink.blue(), 255 if enabled else 145)
        elif self._variant == "ghost":
            base_bg = QColor(0, 0, 0, 0)
            hov_bg = QColor(15, 23, 42, 18) if is_light else QColor(255, 255, 255, 20)
            fill = _lerp_col(base_bg, hov_bg, hov)
            bd_base = QColor(15, 23, 42, 24) if is_light else QColor(255, 255, 255, 24)
            bd_hov = QColor(ac.red(), ac.green(), ac.blue(), 125)
            bd = _lerp_col(bd_base, bd_hov, hov)
            fg = _lerp_col(sub_c, text_c, hov)
            if not enabled:
                fg.setAlpha(110)
        else:
            # "secondary" or "pill"
            base_bg = QColor(15, 23, 42, 16 if self._variant == "pill" else 14) if is_light else QColor(255, 255, 255, 16 if self._variant == "pill" else 18)
            hov_bg = QColor(15, 23, 42, 30) if is_light else QColor(255, 255, 255, 32)
            fill = _lerp_col(base_bg, hov_bg, hov)
            if prs > 0.01:
                fill = _lerp_col(fill, QColor(ac.red(), ac.green(), ac.blue(), 48), prs * 0.6)
            bd_base = QColor(15, 23, 42, 32) if is_light else QColor(255, 255, 255, 34)
            bd_hov = QColor(ac.red(), ac.green(), ac.blue(), 165)
            bd = _lerp_col(bd_base, bd_hov, hov)
            if not enabled:
                fill.setAlpha(max(8, fill.alpha() // 2))
                bd.setAlpha(max(12, bd.alpha() // 2))
            fg = QColor(text_c.red(), text_c.green(), text_c.blue(), 255 if enabled else 115)

        rad = min(self._radius, rect.height() * 0.45)
        path = QPainterPath()
        path.addRoundedRect(rect, rad, rad)
        p.fillPath(path, fill)
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.setPen(QPen(bd, 1.0))
        p.drawPath(path)

        # Draw icon + centered crisp text
        txt = self.text().replace("&&", "&")
        p.setFont(self.font())
        p.setPen(fg)
        fm = QFontMetrics(self.font())
        tw = fm.horizontalAdvance(txt)
        has_ico = not self.icon().isNull()
        isz = self.iconSize() if has_ico else QSize(0, 0)
        gap = 7 if (has_ico and txt) else 0
        total_w = (isz.width() if has_ico else 0) + gap + tw
        start_x = rect.center().x() - total_w / 2.0

        if has_ico:
            pm = self.icon().pixmap(isz)
            iy = rect.center().y() - isz.height() / 2.0
            p.drawPixmap(QRectF(start_x, iy, float(isz.width()), float(isz.height())), pm, QRectF(pm.rect()))
            start_x += isz.width() + gap
        if txt:
            tx_rect = QRectF(start_x, rect.y(), tw + 2.0, rect.height())
            p.drawText(tx_rect, Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, txt)
        p.end()


class _ChatBubbleFrame(QFrame):
    """Anti-aliased asymmetric rounded chat bubble (16px/4px corners + 1px hairline border + smooth reveal)."""

    def __init__(
        self,
        is_user: bool,
        fill_col: QColor,
        border_col: QColor,
        animate_in: bool = False,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._is_user = bool(is_user)
        self._fill = QColor(fill_col)
        self._border = QColor(border_col)
        self._reveal = 0.0 if animate_in else 1.0
        self._reveal_anim: Optional[QVariantAnimation] = None
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        if animate_in:
            anim = QVariantAnimation(self)
            anim.setDuration(180)
            anim.setStartValue(0.0)
            anim.setEndValue(1.0)
            anim.setEasingCurve(QEasingCurve.Type.OutCubic)
            anim.valueChanged.connect(self._on_reveal)
            self._reveal_anim = anim
            anim.start()

    def _on_reveal(self, val: Any) -> None:
        self._reveal = float(val)
        self.update()

    def update_colors(self, fill_col: QColor, border_col: QColor) -> None:
        self._fill = QColor(fill_col)
        self._border = QColor(border_col)
        self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)

        k = max(0.0, min(1.0, self._reveal))
        p.setOpacity(0.25 + 0.75 * k)
        slide_y = (1.0 - k) * 4.0

        r = QRectF(self.rect()).adjusted(0.75, 0.75 + slide_y, -0.75, -0.75 + slide_y)
        w, h = r.width(), r.height()
        if w <= 4 or h <= 4:
            p.end()
            return

        # Asymmetric corners: 16px everywhere except 4px on speaker tail corner
        tl = 16.0
        tr = 16.0
        br = 4.0 if self._is_user else 16.0
        bl = 16.0 if self._is_user else 4.0

        x, y = r.x(), r.y()
        path = QPainterPath()
        path.moveTo(x + tl, y)
        path.lineTo(x + w - tr, y)
        path.quadTo(x + w, y, x + w, y + tr)
        path.lineTo(x + w, y + h - br)
        path.quadTo(x + w, y + h, x + w - br, y + h)
        path.lineTo(x + bl, y + h)
        path.quadTo(x, y + h, x, y + h - bl)
        path.lineTo(x, y + tl)
        path.quadTo(x, y, x + tl, y)
        path.closeSubpath()

        p.fillPath(path, self._fill)
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.setPen(QPen(self._border, 1.0))
        p.drawPath(path)
        p.end()


def _detect_cpu_name() -> str:
    try:
        if sys.platform == "win32":
            import winreg

            with winreg.OpenKey(
                winreg.HKEY_LOCAL_MACHINE,
                r"HARDWARE\DESCRIPTION\System\CentralProcessor\0",
            ) as k:
                val, _ = winreg.QueryValueEx(k, "ProcessorNameString")
                if val:
                    return " ".join(str(val).split())
        elif sys.platform.startswith("linux") and os.path.isfile("/proc/cpuinfo"):
            with open("/proc/cpuinfo", "r", encoding="utf-8", errors="ignore") as f:
                for line in f:
                    if line.lower().startswith("model name"):
                        _, rhs = line.split(":", 1)
                        name = " ".join(rhs.strip().split())
                        if name:
                            return name
    except Exception:
        pass
    proc = platform.processor() or platform.machine() or "CPU"
    return " ".join(str(proc).split())


def detect_system_specs_detailed() -> Tuple[str, Dict[str, Any]]:
    """Returns (summary_string, structured_hardware_dict) dynamically."""
    sys_name = platform.system() or "OS"
    rel = platform.release() or ""
    if sys_name == "Windows":
        try:
            ver = sys.getwindowsversion()
            if getattr(ver, "build", 0) >= 22000:
                rel = "11"
        except Exception:
            pass
    os_str = f"{sys_name} {rel}".strip()

    cpu_name = _detect_cpu_name()
    threads = OptimizationEngine.detect_cpu_count()
    cpu_str = f"{cpu_name} ({threads}T)"

    ram_gb = 8.0
    ram_str = "Unknown RAM"
    try:
        total_mb, _ = OptimizationEngine._memory_info()
        if total_mb and total_mb > 0:
            ram_gb = total_mb / 1024.0
            ram_str = f"{ram_gb:.1f} GB RAM" if ram_gb < 10 else f"{int(round(ram_gb))} GB RAM"
    except Exception:
        pass

    gpu_str = ""
    try:
        if sys.platform == "win32":
            gpus = OptimizationEngine._windows_gpu_descriptions()
            if gpus:
                gpu_str = gpus[0]
        if not gpu_str:
            gpu_str = OptimizationEngine.detect_discrete_gpu() or ""
    except Exception:
        gpu_str = ""

    parts = [os_str, cpu_str, ram_str]
    if gpu_str:
        parts.append(gpu_str)
    meta = {
        "os": os_str,
        "cpu": cpu_name,
        "threads": threads,
        "ram_gb": round(ram_gb, 1),
        "gpu": gpu_str,
    }
    return " | ".join(parts), meta


def detect_system_specs_summary() -> str:
    summary, _ = detect_system_specs_detailed()
    return summary


def _read_log_tail(path: str, max_lines: int = 32, max_chars: int = 1200) -> str:
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as f:
            lines = f.readlines()
        tail = "".join(lines[-max_lines:]).strip()
        if len(tail) > max_chars:
            tail = "...\n" + tail[-max_chars:]
        return tail
    except Exception:
        return ""


def _newest_file_in_dirs(
    dirs: List[str],
    exts: Tuple[str, ...] = (".log", ".txt"),
) -> Optional[Dict[str, Any]]:
    candidates: List[Tuple[float, str]] = []
    seen_dirs: set[str] = set()
    for d in dirs:
        if not d:
            continue
        nd = os.path.normpath(d)
        if nd in seen_dirs or not os.path.isdir(nd):
            continue
        seen_dirs.add(nd)
        try:
            for entry in os.scandir(nd):
                if entry.is_file() and entry.name.lower().endswith(exts):
                    try:
                        st = entry.stat()
                        if st.st_size > 0:
                            candidates.append((st.st_mtime, entry.path))
                    except OSError:
                        pass
        except OSError:
            pass
    if not candidates:
        return None
    candidates.sort(key=lambda item: item[0], reverse=True)
    best_path = candidates[0][1]
    try:
        sz = os.path.getsize(best_path)
    except OSError:
        sz = 0
    return {
        "path": best_path,
        "name": os.path.basename(best_path),
        "size": int(sz),
        "snippet": _read_log_tail(best_path),
    }


def find_latest_launcher_crash_log(data_dir: str, base_dir: str) -> Optional[Dict[str, Any]]:
    search_dirs: List[str] = []
    for root in (data_dir, base_dir, os.getcwd()):
        if root:
            search_dirs.append(os.path.join(root, "crash-reports"))
            search_dirs.append(os.path.join(root, "logs"))
    crash_dirs = [d for d in search_dirs if os.path.basename(d) == "crash-reports"]
    res = _newest_file_in_dirs(crash_dirs, (".txt", ".log"))
    if res is not None:
        return res
    log_dirs = [d for d in search_dirs if os.path.basename(d) == "logs"]
    return _newest_file_in_dirs(log_dirs, (".log", ".txt"))


def find_latest_mc_crash_log(
    get_active_instance: Optional[Callable[[], Dict[str, Any]]],
    get_instances: Optional[Callable[[], List[Dict[str, Any]]]],
    base_dir: str,
) -> Optional[Dict[str, Any]]:
    inst_paths: List[str] = []
    if callable(get_active_instance):
        try:
            inst = get_active_instance() or {}
            p = str(inst.get("path") or "").strip()
            if p and os.path.isdir(p):
                inst_paths.append(p)
        except Exception:
            pass
    if callable(get_instances):
        try:
            for inst in get_instances() or []:
                if isinstance(inst, dict):
                    p = str(inst.get("path") or "").strip()
                    if p and os.path.isdir(p) and p not in inst_paths:
                        inst_paths.append(p)
        except Exception:
            pass
    inst_root = os.path.join(base_dir, "instances") if base_dir else ""
    if inst_root and os.path.isdir(inst_root):
        try:
            sub_dirs = [
                (entry.stat().st_mtime, entry.path)
                for entry in os.scandir(inst_root)
                if entry.is_dir()
            ]
            sub_dirs.sort(key=lambda x: x[0], reverse=True)
            for _mt, sp in sub_dirs:
                if sp not in inst_paths:
                    inst_paths.append(sp)
        except OSError:
            pass

    crash_dirs = [os.path.join(p, "crash-reports") for p in inst_paths]
    crash_hit = _newest_file_in_dirs(crash_dirs, (".txt", ".log"))
    if crash_hit is not None:
        return crash_hit

    for p in inst_paths:
        latest = os.path.join(p, "logs", "latest.log")
        if os.path.isfile(latest) and os.path.getsize(latest) > 0:
            return {
                "path": latest,
                "name": "latest.log",
                "size": int(os.path.getsize(latest)),
                "snippet": _read_log_tail(latest),
            }
    log_dirs = [os.path.join(p, "logs") for p in inst_paths]
    return _newest_file_in_dirs(log_dirs, (".log", ".txt"))


def _generate_tailored_tips(
    category: str,
    issue_text: str,
    mc_ver: str,
    specs_meta: Dict[str, Any],
) -> List[str]:
    low = f"{category} {issue_text}".lower()
    ram_gb = float(specs_meta.get("ram_gb") or 8.0)
    gpu = str(specs_meta.get("gpu") or "").strip()
    is_intel_igpu = ("intel" in gpu.lower()) or ("hd graphics" in gpu.lower()) or ("uhd" in gpu.lower())
    ram_rec = "2–3 GB (2048–3072 MB)" if ram_gb <= 8.5 else "2–4 GB (2048–4096 MB)"

    tips: List[str] = []
    if "login" in low or "account" in low or "auth" in low or "microsoft" in low or "token" in low:
        tips.append(
            "Open the Profile menu in the top-right, remove your Microsoft account, and sign in again with Device Code Login to refresh Xbox Live / Minecraft tokens."
        )
        tips.append(
            "Make sure Windows 'Set time automatically' is ON — even a small system clock mismatch rejects Microsoft OAuth sessions."
        )
        tips.append(
            "If you use a VPN or custom Proxy in Settings, temporarily turn it off and test launching again."
        )
    elif "fps" in low or "lag" in low or "stutter" in low or "freeze" in low:
        tips.append(
            f"Allocate {ram_rec} RAM instead of maxing it out — your system has {ram_gb:.1f} GB RAM, and over-allocating starves Windows and causes heavy GC lag spikes."
        )
        tips.append(
            f"Run LowCore's 1-Click Optimizer and verify Sodium, Lithium, FerriteCore, and EntityCulling are enabled in the Mods tab for MC {mc_ver}."
        )
        if is_intel_igpu and gpu:
            tips.append(
                f"On {gpu}, keep shaders OFF, cap Render/Simulation Distance at 6–8 chunks, and update your graphics drivers to prevent frame drops."
            )
        else:
            tips.append(
                "Update your GPU drivers, disable heavy shaders while testing, and match Fullscreen / VSync to your monitor refresh rate."
            )
    elif "mod" in low or "modpack" in low or "fabric" in low or "sodium" in low or "optifine" in low:
        tips.append(
            f"Verify every mod jar in your instance matches MC {mc_ver} and Fabric — mismatched mod versions are the #1 cause of startup failures."
        )
        tips.append(
            "Check LowCore's Optimizer / Risky Mods scanner (in Notifications or Settings) and remove duplicate optimization mods (like OptiFine alongside Sodium)."
        )
        tips.append(
            f"Keep allocated RAM at {ram_rec} in Instance Settings and verify Sodium, Lithium, and EntityCulling aren't duplicated."
        )
    elif "crash" in low or "exit" in low or "code" in low or "launch" in low:
        java_hint = "Java 8" if mc_ver.startswith("1.8") else "Java 21"
        tips.append(
            f"Verify your Java runtime in Settings — Minecraft {mc_ver} expects {java_hint}, and a mismatched Java build causes instant Exit Code 1 crashes."
        )
        tips.append(
            f"Keep RAM allocation at {ram_rec} (out of your {ram_gb:.1f} GB total) instead of maxing it out, and check Sodium/Lithium/EntityCulling in the Optimizer/Mods tab."
        )
        if gpu:
            tips.append(
                f"Update your GPU drivers ({gpu}) and close conflicting overlays (OBS / RivaTuner) if the crash happens on launch."
            )
        else:
            tips.append(
                "Update your GPU drivers and test toggling recently added mods in your instance's Mods tab."
            )
    else:
        tips.append(
            f"Check your instance RAM setting — allocating {ram_rec} (rather than maxing out {ram_gb:.1f} GB) keeps Minecraft smooth and prevents memory crashes."
        )
        tips.append(
            f"Check Sodium, Lithium, and EntityCulling in the Optimizer/Mods tab for MC {mc_ver}, and verify your Java version in Settings."
        )
        tips.append(
            "Make sure your GPU drivers are up to date and test a clean instance if a modpack change triggered the issue."
        )
    return tips[:3]


class _TicketHttpWorker(QThread):
    """Non-blocking HTTP worker for all FastAPI ticket bridge calls (60s timeout)."""

    succeeded = pyqtSignal(dict)
    failed = pyqtSignal(str, int)

    def __init__(
        self,
        method: str,
        url: str,
        headers: Optional[Dict[str, str]] = None,
        json_body: Optional[Dict[str, Any]] = None,
        attachment_path: Optional[str] = None,
        attachment_name: Optional[str] = None,
        attachment_size: Optional[int] = None,
        timeout: int = REQUEST_TIMEOUT_SEC,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._method = method.upper()
        self._url = url
        self._headers = dict(headers or {})
        self._json_body = dict(json_body) if json_body is not None else None
        self._attachment_path = attachment_path
        self._attachment_name = attachment_name
        self._attachment_size = attachment_size
        self._timeout = timeout

    def run(self) -> None:
        try:
            payload = dict(self._json_body) if self._json_body is not None else None
            resolved_att_url: Optional[str] = None
            if payload is not None and self._attachment_path:
                if not os.path.isfile(self._attachment_path):
                    self.failed.emit("Selected attachment file no longer exists.", 0)
                    return
                actual_size = os.path.getsize(self._attachment_path)
                if actual_size > MAX_ATTACHMENT_BYTES:
                    self.failed.emit("File exceeds the 10 MB Discord limit", 0)
                    return
                ext = os.path.splitext(self._attachment_path)[1].lower()
                mime = _MIME_FALLBACKS.get(ext) or mimetypes.guess_type(self._attachment_path)[0] or "application/octet-stream"
                fname = self._attachment_name or os.path.basename(self._attachment_path)

                # Prefer an explicit multipart upload endpoint if the bridge exposes /upload
                if "/tickets/" in self._url:
                    api_root = self._url.split("/tickets/", 1)[0].rstrip("/")
                    upload_candidates = [f"{api_root}/upload"]
                else:
                    upload_candidates = []
                for up_url in upload_candidates:
                    try:
                        with open(self._attachment_path, "rb") as uf:
                            up_resp = requests.post(
                                up_url,
                                headers=self._headers,
                                files={"file": (fname, uf, mime)},
                                timeout=min(15, self._timeout),
                            )
                        if 200 <= int(up_resp.status_code) < 300:
                            up_data = up_resp.json() if up_resp.content else {}
                            if isinstance(up_data, dict):
                                raw_u = str(
                                    up_data.get("attachment_url")
                                    or up_data.get("url")
                                    or up_data.get("file_url")
                                    or ""
                                ).strip()
                                if raw_u:
                                    if raw_u.startswith("/"):
                                        raw_u = f"{api_root}{raw_u}"
                                    resolved_att_url = raw_u
                                    break
                    except Exception:
                        pass

                if not resolved_att_url:
                    with open(self._attachment_path, "rb") as f:
                        raw = f.read()
                    b64 = base64.b64encode(raw).decode("ascii")
                    resolved_att_url = f"data:{mime};base64,{b64}"

                payload["attachment_url"] = resolved_att_url
                payload["attachment_name"] = fname
                payload["attachment_size"] = int(self._attachment_size or actual_size)

            resp = requests.request(
                self._method,
                self._url,
                headers=self._headers,
                json=payload,
                timeout=self._timeout,
            )
            status = int(resp.status_code)
            try:
                data = resp.json() if resp.content else {}
            except Exception:
                data = {"detail": resp.text.strip()}

            if not isinstance(data, dict):
                data = {"messages": data} if isinstance(data, list) else {"detail": str(data)}

            if status >= 400:
                detail = str(
                    data.get("detail")
                    or data.get("error")
                    or data.get("message")
                    or f"Server returned HTTP {status}"
                )
                self.failed.emit(detail, status)
                return

            if resolved_att_url and not resolved_att_url.startswith("data:"):
                data["_resolved_attachment_url"] = resolved_att_url
            self.succeeded.emit(data)
        except requests.Timeout:
            self.failed.emit("Support server request timed out after 60s. Please try again.", 0)
        except requests.ConnectionError:
            self.failed.emit("Could not connect to the support server right now.", 0)
        except Exception as exc:
            self.failed.emit(f"Support request error: {exc}", 0)


class SupportTicketsView(QWidget):
    """Unified guided Support Bot -> Live Discord Staff Chat inside Contact Us."""

    toast_requested = pyqtSignal(str)
    support_email_requested = pyqtSignal()
    unread_count_changed = pyqtSignal(int)
    staff_reply_notification = pyqtSignal(str, str)
    _user_avatar_fetched = pyqtSignal()

    def __init__(
        self,
        cfg_mgr: Any = None,
        theme: Optional[Dict[str, Any]] = None,
        icon_fn: Optional[Callable[[str, str, int], Any]] = None,
        logo_fn: Optional[Callable[..., QPixmap]] = None,
        get_active_account: Optional[Callable[[], Optional[Dict[str, Any]]]] = None,
        get_active_instance: Optional[Callable[[], Dict[str, Any]]] = None,
        get_instances: Optional[Callable[[], List[Dict[str, Any]]]] = None,
        base_dir: str = "",
        show_modal_fn: Optional[Callable[..., None]] = None,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.cfg_mgr = cfg_mgr
        self._theme = dict(theme or {})
        self._icon_fn = icon_fn
        self._logo_fn = logo_fn
        self._get_active_account = get_active_account
        self._get_active_instance = get_active_instance
        self._get_instances = get_instances
        self._base_dir = str(base_dir or "")
        self._show_modal_fn = show_modal_fn
        self._data_dir = str(getattr(cfg_mgr, "config_dir", "") or _resolve_config_dir())
        self._active_ticket_file = os.path.join(self._data_dir, "active_ticket.json")
        self._cooldown_file = os.path.join(self._data_dir, "ticket_cooldown.json")
        self._history_file = os.path.join(self._data_dir, "ticket_history.json")
        self._io_lock = threading.Lock()

        self._tab_active = False
        self._is_creating = False
        self._is_sending = False
        self._is_polling = False

        # Persisted live ticket state & history
        self._active_ticket: Optional[Dict[str, Any]] = None
        self._messages: List[Dict[str, Any]] = []
        self._seen_msg_ids: set[str] = set()
        self._last_message_id: Optional[str] = None
        self._unread_staff_count: int = 0
        self._history_tickets: List[Dict[str, Any]] = []
        self._selected_history_id: str = ""
        self._pending_attachment: Optional[Dict[str, Any]] = None
        self._workers: List[QThread] = []
        self._bubble_frames: List[_ChatBubbleFrame] = []
        self._smooth_buttons: List[_SmoothPillButton] = []
        self._quick_buttons: List[_SmoothPillButton] = []
        self._scroll_anim: Optional[QPropertyAnimation] = None
        self._scroll_req_id: int = 0
        self._last_manual_scroll_ts: float = 0.0
        self._should_animate_new_bubbles: bool = True

        # Interactive Bot State (Steps 1=Issue, 2=IGN, 3=MC Ver+Specs, 4=Tips+Solve Check, 5=Escalation)
        self._bot_step: int = 1
        self._bot_issue_cat: str = ""
        self._bot_issue_text: str = ""
        self._bot_notes: List[str] = []
        self._bot_mc_username: str = ""
        self._bot_mc_ver: str = "1.21.4"
        self._bot_lc_ver: str = f"v{APP_VERSION}"
        self._bot_specs_str: str = ""
        self._bot_specs_meta: Dict[str, Any] = {}
        self._bot_tips: List[str] = []
        self._found_launcher_log: Optional[Dict[str, Any]] = None
        self._found_mc_log: Optional[Dict[str, Any]] = None
        self._attach_launcher_enabled: bool = False
        self._attach_mc_enabled: bool = False

        # Animated typing indicator state
        self._typing_seq: int = 0
        self._typing_dot_step: int = 0
        self._typing_row_widget: Optional[QWidget] = None
        self._typing_dot_timer = QTimer(self)
        self._typing_dot_timer.setInterval(260)
        self._typing_dot_timer.timeout.connect(self._tick_typing_dots)

        self._cooldown_timer = QTimer(self)
        self._cooldown_timer.setInterval(1000)
        self._cooldown_timer.timeout.connect(self._update_cooldown_ui)

        self._poll_timer = QTimer(self)
        self._poll_timer.setInterval(POLL_INTERVAL_MS)
        self._poll_timer.timeout.connect(self._poll_messages)

        self._user_avatar_fetched.connect(self._on_user_avatar_ready)

        self._build_ui()
        self._load_persisted_state()
        self.set_theme(self._theme)

    # ------------------------------------------------------------------ Persistence

    def _read_json(self, path: str) -> Optional[Dict[str, Any]]:
        try:
            if not os.path.isfile(path):
                return None
            with open(path, "r", encoding="utf-8") as f:
                obj = json.load(f)
            return obj if isinstance(obj, dict) else None
        except Exception:
            return None

    def _write_json(self, path: str, data: Dict[str, Any]) -> None:
        with self._io_lock:
            os.makedirs(os.path.dirname(path), exist_ok=True)
            tmp = f"{path}.{threading.get_ident()}.tmp"
            try:
                with open(tmp, "w", encoding="utf-8") as f:
                    json.dump(data, f, indent=2)
                    f.flush()
                    os.fsync(f.fileno())
                os.replace(tmp, path)
            finally:
                if os.path.exists(tmp):
                    try:
                        os.remove(tmp)
                    except OSError:
                        pass

    def _remove_file_safe(self, path: str) -> None:
        with self._io_lock:
            try:
                if os.path.exists(path):
                    os.remove(path)
            except OSError:
                pass

    def _cooldown_remaining_sec(self) -> int:
        obj = self._read_json(self._cooldown_file)
        if not obj:
            return 0
        raw_ts = str(obj.get("last_ticket_created_at") or "").strip()
        if not raw_ts:
            return 0
        try:
            iso = raw_ts[:-1] + "+00:00" if raw_ts.endswith("Z") else raw_ts
            dt = datetime.datetime.fromisoformat(iso)
            if dt.tzinfo is None:
                dt = dt.replace(tzinfo=datetime.timezone.utc)
            elapsed = (datetime.datetime.now(datetime.timezone.utc) - dt).total_seconds()
            return max(0, int(round(COOLDOWN_SECONDS - elapsed)))
        except Exception:
            return 0

    def _record_cooldown_now(self) -> None:
        now_iso = datetime.datetime.now(datetime.timezone.utc).isoformat()
        self._write_json(self._cooldown_file, {"last_ticket_created_at": now_iso})

    @staticmethod
    def _sanitize_messages_for_storage(msgs: List[Dict[str, Any]]) -> List[Dict[str, Any]]:
        cleaned: List[Dict[str, Any]] = []
        for m in msgs[-200:]:
            if not isinstance(m, dict):
                continue
            item = dict(m)
            raw_url = str(item.get("attachment_url") or "")
            if raw_url.startswith("data:") and len(raw_url) > 2048:
                item["attachment_url"] = None
            cleaned.append(item)
        return cleaned

    def _save_active_ticket_state(self) -> None:
        if not self._active_ticket:
            return
        payload = dict(self._active_ticket)
        payload["messages"] = self._sanitize_messages_for_storage(self._messages)
        payload["last_message_id"] = self._last_message_id
        payload["unread_staff_count"] = int(self._unread_staff_count)
        self._write_json(self._active_ticket_file, payload)

    def _load_ticket_history(self) -> List[Dict[str, Any]]:
        raw = self._read_json(self._history_file)
        items = raw.get("tickets") if isinstance(raw, dict) else None
        if not isinstance(items, list):
            return []
        valid = [dict(it) for it in items if isinstance(it, dict) and it.get("ticket_id")]
        return valid[:50]

    def _archive_ticket_to_history(self, mark_closed: bool = False) -> None:
        if not self._active_ticket:
            return
        tid = str(self._active_ticket.get("ticket_id") or "").strip()
        if not tid:
            return
        now_iso = datetime.datetime.now(datetime.timezone.utc).isoformat()
        status = "closed" if mark_closed else str(self._active_ticket.get("status") or "archived").lower()
        entry = {
            "ticket_id": tid,
            "mc_username": str(self._active_ticket.get("mc_username") or "Unknown"),
            "mc_version": str(self._active_ticket.get("mc_version") or "—"),
            "lowcore_version": str(self._active_ticket.get("lowcore_version") or f"v{APP_VERSION}"),
            "system_specs": str(self._active_ticket.get("system_specs") or ""),
            "status": status,
            "created_at": str(self._active_ticket.get("created_at") or now_iso),
            "updated_at": now_iso,
            "closed_at": now_iso if status == "closed" else str(self._active_ticket.get("closed_at") or ""),
            "messages": self._sanitize_messages_for_storage(self._messages),
        }
        history = [h for h in self._load_ticket_history() if str(h.get("ticket_id") or "") != tid]
        history.insert(0, entry)
        self._history_tickets = history[:50]
        self._write_json(self._history_file, {"tickets": self._history_tickets})
        self._update_history_button_label()

    def _load_persisted_state(self) -> None:
        self._history_tickets = self._load_ticket_history()
        self._update_history_button_label()
        saved = self._read_json(self._active_ticket_file)
        if saved and saved.get("ticket_id") and saved.get("secret_token"):
            self._active_ticket = saved
            self._unread_staff_count = max(0, int(saved.get("unread_staff_count") or 0))
            self._bot_mc_username = str(saved.get("mc_username") or self._detect_active_mc_username() or "").strip()
            self._messages = []
            self._seen_msg_ids.clear()
            self._last_message_id = saved.get("last_message_id")
            for m in saved.get("messages") or []:
                if isinstance(m, dict):
                    self._ingest_message(m, append_ui=False, scroll_mode="none")
            self._enter_live_ticket_mode()
            self.unread_count_changed.emit(self._unread_staff_count)
        else:
            self._active_ticket = None
            self._unread_staff_count = 0
            self._messages = []
            self._seen_msg_ids.clear()
            self._last_message_id = None
            self._start_bot_session()
            self.unread_count_changed.emit(0)

    # ------------------------------------------------------------------ UI Construction

    def _build_ui(self) -> None:
        self.setObjectName("pageBg")
        root = QVBoxLayout(self)
        root.setContentsMargins(30, 16, 30, 20)
        root.setSpacing(12)

        # Page Header
        hdr = QHBoxLayout()
        hdr.setSpacing(12)

        hdr_text = QVBoxLayout()
        hdr_text.setSpacing(2)
        self.title_lbl = QLabel("Contact Us & Support")
        self.title_lbl.setFont(_sfont(19, 800, 0.2))
        hdr_text.addWidget(self.title_lbl)

        self.subtitle_lbl = QLabel(
            "Chat with LowCore Support Bot for instant troubleshooting, or escalate directly to live Discord staff."
        )
        self.subtitle_lbl.setFont(_sfont(10, 500))
        hdr_text.addWidget(self.subtitle_lbl)
        hdr.addLayout(hdr_text, 1)

        self.status_chip = QLabel("")
        self.status_chip.setFont(_sfont(8, 700, 0.2))
        self.status_chip.setFixedHeight(30)
        self.status_chip.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.status_chip.hide()
        hdr.addWidget(self.status_chip)

        # Official support email remains hidden until user clicks Support Email
        self.email_btn = _SmoothPillButton("Support Email", variant="secondary", radius=11.0)
        self.email_btn.setFixedHeight(34)
        self._smooth_buttons.append(self.email_btn)
        hdr.addWidget(self.email_btn)
        self.email_btn.clicked.connect(self.support_email_requested.emit)
        root.addLayout(hdr)

        # Cooldown Banner
        self.cooldown_banner = QFrame()
        self.cooldown_banner.setObjectName("supportCooldownBanner")
        cb_l = QHBoxLayout(self.cooldown_banner)
        cb_l.setContentsMargins(14, 9, 14, 9)
        cb_l.setSpacing(10)
        self.cooldown_ico = QLabel()
        self.cooldown_ico.setFixedSize(16, 16)
        cb_l.addWidget(self.cooldown_ico)
        self.cooldown_lbl = QLabel("")
        self.cooldown_lbl.setFont(_sfont(9, 700))
        self.cooldown_lbl.setWordWrap(True)
        cb_l.addWidget(self.cooldown_lbl, 1)
        self.cooldown_banner.hide()
        root.addWidget(self.cooldown_banner)

        # Celebration Banner
        self.solved_banner = QFrame()
        self.solved_banner.setObjectName("supportSolvedBanner")
        sb_l = QHBoxLayout(self.solved_banner)
        sb_l.setContentsMargins(14, 9, 14, 9)
        sb_l.setSpacing(10)
        self.solved_lbl = QLabel("Glad that helped! No Discord ticket was opened and no cooldown was triggered.")
        self.solved_lbl.setFont(_sfont(9, 700))
        self.solved_lbl.setWordWrap(True)
        sb_l.addWidget(self.solved_lbl, 1)
        self.solved_banner.hide()
        root.addWidget(self.solved_banner)

        # Ticket / Bot Status Header Card with 32x32 @2x Mage Avatar
        self.chat_hdr_card = QFrame()
        self.chat_hdr_card.setObjectName("supportHeaderCard")
        ch_l = QHBoxLayout(self.chat_hdr_card)
        ch_l.setContentsMargins(16, 11, 16, 11)
        ch_l.setSpacing(12)

        self.hdr_mage_avatar = QLabel()
        self.hdr_mage_avatar.setFixedSize(32, 32)
        self.hdr_mage_avatar.setAlignment(Qt.AlignmentFlag.AlignCenter)
        ch_l.addWidget(self.hdr_mage_avatar)

        self.chat_ticket_lbl = QLabel("LowCore Support Bot")
        self.chat_ticket_lbl.setFont(_sfont(12, 800, 0.15))
        ch_l.addWidget(self.chat_ticket_lbl)

        self.chat_info_pill = QLabel("Step 1 • Issue Triage")
        self.chat_info_pill.setFont(_sfont(8, 700, 0.2))
        ch_l.addWidget(self.chat_info_pill)

        self.chat_state_pill = QLabel("BOT GUIDE")
        self.chat_state_pill.setFont(_sfont(8, 800, 0.4))
        self.chat_state_pill.setFixedHeight(24)
        self.chat_state_pill.setAlignment(Qt.AlignmentFlag.AlignCenter)
        ch_l.addWidget(self.chat_state_pill)

        ch_l.addStretch(1)

        self.chat_conn_lbl = QLabel("")
        self.chat_conn_lbl.setFont(_sfont(8, 600))
        ch_l.addWidget(self.chat_conn_lbl)

        self.btn_history = _SmoothPillButton("Previous Tickets", variant="secondary", radius=10.0)
        self.btn_history.setFixedHeight(30)
        self._smooth_buttons.append(self.btn_history)
        self.btn_history.clicked.connect(self._toggle_history_view)
        ch_l.addWidget(self.btn_history)

        self.btn_header_action = _SmoothPillButton("Restart Chat", variant="secondary", radius=10.0)
        self.btn_header_action.setFixedHeight(30)
        self._smooth_buttons.append(self.btn_header_action)
        self.btn_header_action.clicked.connect(self._on_header_action_clicked)
        ch_l.addWidget(self.btn_header_action)
        root.addWidget(self.chat_hdr_card)

        # Closed Banner
        self.closed_banner = QFrame()
        self.closed_banner.setObjectName("supportClosedBanner")
        cl_l = QHBoxLayout(self.closed_banner)
        cl_l.setContentsMargins(14, 10, 14, 10)
        cl_l.setSpacing(12)
        self.closed_lbl = QLabel("Ticket closed by support")
        self.closed_lbl.setFont(_sfont(10, 700))
        cl_l.addWidget(self.closed_lbl, 1)
        self.start_new_btn = _SmoothPillButton("Start New Ticket", variant="accent", radius=10.0)
        self.start_new_btn.setFixedHeight(32)
        self._smooth_buttons.append(self.start_new_btn)
        self.start_new_btn.clicked.connect(self._on_start_new_ticket)
        cl_l.addWidget(self.start_new_btn)
        self.closed_banner.hide()
        root.addWidget(self.closed_banner)

        # Main Unified Chat & Transcripts Stack Surface
        self.chat_card = QFrame()
        self.chat_card.setObjectName("supportChatCard")
        outer_cc_l = QVBoxLayout(self.chat_card)
        outer_cc_l.setContentsMargins(0, 0, 0, 0)
        outer_cc_l.setSpacing(0)

        self.view_stack = QStackedWidget()
        outer_cc_l.addWidget(self.view_stack, 1)

        self.chat_page_widget = QWidget()
        self.chat_page_widget.setStyleSheet("background: transparent;")
        cc_l = QVBoxLayout(self.chat_page_widget)
        cc_l.setContentsMargins(16, 14, 16, 14)
        cc_l.setSpacing(10)

        # Automated Support Bot Disclaimer Banner
        self.disclaimer_banner = QFrame()
        self.disclaimer_banner.setObjectName("supportDisclaimerBanner")
        db_l = QHBoxLayout(self.disclaimer_banner)
        db_l.setContentsMargins(12, 8, 12, 8)
        db_l.setSpacing(8)
        self.disclaimer_ico = QLabel()
        self.disclaimer_ico.setFixedSize(15, 15)
        db_l.addWidget(self.disclaimer_ico)
        self.disclaimer_lbl = QLabel(
            "Disclaimer: LowCore Support Bot gives automated guidance based on your system setup and cannot view private account data. "
            "Please use respectful language and never share passwords, session tokens, or payment info."
        )
        self.disclaimer_lbl.setFont(_sfont(8, 600))
        self.disclaimer_lbl.setWordWrap(True)
        db_l.addWidget(self.disclaimer_lbl, 1)
        cc_l.addWidget(self.disclaimer_banner)

        self.msg_scroll = QScrollArea()
        self.msg_scroll.setWidgetResizable(True)
        self.msg_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.msg_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.msg_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self.msg_scroll.viewport().setAutoFillBackground(False)
        self.msg_scroll.installEventFilter(self)
        self.msg_scroll.viewport().installEventFilter(self)
        sb = self.msg_scroll.verticalScrollBar()
        if sb is not None:
            sb.sliderPressed.connect(self._on_user_manual_scroll)
            sb.installEventFilter(self)

        self.msg_host = QWidget()
        self.msg_host.setObjectName("supportMsgHost")
        self.msg_host.setStyleSheet("QWidget#supportMsgHost { background: transparent; }")
        self.msg_lay = QVBoxLayout(self.msg_host)
        self.msg_lay.setContentsMargins(6, 6, 10, 6)
        self.msg_lay.setSpacing(0)
        self.msg_lay.addStretch(1)
        self.msg_scroll.setWidget(self.msg_host)
        cc_l.addWidget(self.msg_scroll, 1)

        # Quick-Reply Pill Bar
        self.quick_bar = QFrame()
        self.quick_bar.setObjectName("supportQuickBar")
        self.quick_bar.setStyleSheet("QFrame#supportQuickBar { background: transparent; border: none; }")
        self.quick_bar_lay = QVBoxLayout(self.quick_bar)
        self.quick_bar_lay.setContentsMargins(2, 2, 2, 2)
        self.quick_bar_lay.setSpacing(6)
        cc_l.addWidget(self.quick_bar)

        # Step 5 Escalation & Confirmation Card
        self.step5_card = QFrame()
        self.step5_card.setObjectName("supportStep5Card")
        s5_l = QVBoxLayout(self.step5_card)
        s5_l.setContentsMargins(16, 14, 16, 14)
        s5_l.setSpacing(10)

        self.s5_title_lbl = QLabel("Are you sure you want to open a real Discord ticket?")
        self.s5_title_lbl.setFont(_sfont(11, 800, 0.1))
        s5_l.addWidget(self.s5_title_lbl)

        logs_row = QHBoxLayout()
        logs_row.setSpacing(10)

        self.launcher_log_card = QFrame()
        self.launcher_log_card.setObjectName("supportLogCard")
        llc_l = QHBoxLayout(self.launcher_log_card)
        llc_l.setContentsMargins(12, 8, 12, 8)
        llc_l.setSpacing(8)
        self.launcher_log_toggle = AnimatedToggleSwitch("Auto-attach Launcher Crash Log", self._theme)
        self.launcher_log_toggle.toggled.connect(self._on_crash_log_toggled)
        llc_l.addWidget(self.launcher_log_toggle, 1)
        self.launcher_log_badge = QLabel("None found")
        self.launcher_log_badge.setFont(_sfont(8, 700))
        llc_l.addWidget(self.launcher_log_badge)
        logs_row.addWidget(self.launcher_log_card, 1)

        self.mc_log_card = QFrame()
        self.mc_log_card.setObjectName("supportLogCard")
        mlc_l = QHBoxLayout(self.mc_log_card)
        mlc_l.setContentsMargins(12, 8, 12, 8)
        mlc_l.setSpacing(8)
        self.mc_log_toggle = AnimatedToggleSwitch("Auto-attach Minecraft Crash Log", self._theme)
        self.mc_log_toggle.toggled.connect(self._on_crash_log_toggled)
        mlc_l.addWidget(self.mc_log_toggle, 1)
        self.mc_log_badge = QLabel("None found")
        self.mc_log_badge.setFont(_sfont(8, 700))
        mlc_l.addWidget(self.mc_log_badge)
        logs_row.addWidget(self.mc_log_card, 1)

        s5_l.addLayout(logs_row)

        self.s5_summary_lbl = QLabel("")
        self.s5_summary_lbl.setFont(_sfont(8, 600))
        self.s5_summary_lbl.setWordWrap(True)
        s5_l.addWidget(self.s5_summary_lbl)

        s5_btn_row = QHBoxLayout()
        s5_btn_row.setSpacing(10)
        self.s5_note_lbl = QLabel(
            "Support staff will be notified on Discord (3-hour cooldown applies after opening)."
        )
        self.s5_note_lbl.setFont(_sfont(8, 600))
        self.s5_note_lbl.setWordWrap(True)
        s5_btn_row.addWidget(self.s5_note_lbl, 1)

        self.s5_cancel_btn = _SmoothPillButton("Cancel", variant="secondary", radius=11.0)
        self.s5_cancel_btn.setFixedHeight(34)
        self._smooth_buttons.append(self.s5_cancel_btn)
        self.s5_cancel_btn.clicked.connect(self._on_step5_cancel)
        s5_btn_row.addWidget(self.s5_cancel_btn)

        self.s5_confirm_btn = _SmoothPillButton("Yes, Open Real Ticket", variant="accent", radius=11.0)
        self.s5_confirm_btn.setFixedHeight(34)
        self.s5_confirm_btn.setMinimumWidth(176)
        self._smooth_buttons.append(self.s5_confirm_btn)
        self.s5_confirm_btn.clicked.connect(self._send_create_ticket_request)
        s5_btn_row.addWidget(self.s5_confirm_btn)
        s5_l.addLayout(s5_btn_row)

        self.step5_card.hide()
        cc_l.addWidget(self.step5_card)

        # Pending Media Attachment Chip
        self.attach_chip = QFrame()
        self.attach_chip.setObjectName("supportAttachChip")
        ac_l = QHBoxLayout(self.attach_chip)
        ac_l.setContentsMargins(12, 6, 12, 6)
        ac_l.setSpacing(8)
        self.attach_chip_lbl = QLabel("")
        self.attach_chip_lbl.setFont(_sfont(8, 700))
        ac_l.addWidget(self.attach_chip_lbl, 1)
        self.attach_remove_btn = _SmoothPillButton("Remove", variant="ghost", radius=8.0)
        self.attach_remove_btn.setFixedHeight(24)
        self._smooth_buttons.append(self.attach_remove_btn)
        self.attach_remove_btn.clicked.connect(self._clear_pending_attachment)
        ac_l.addWidget(self.attach_remove_btn)
        self.attach_chip.hide()
        cc_l.addWidget(self.attach_chip)

        # Inline Chat Warning Label
        self.chat_warn_lbl = QLabel("")
        self.chat_warn_lbl.setFont(_sfont(8, 700))
        self.chat_warn_lbl.setWordWrap(True)
        self.chat_warn_lbl.hide()
        cc_l.addWidget(self.chat_warn_lbl)

        # Composer Bar
        comp_row = QHBoxLayout()
        comp_row.setSpacing(8)

        self.attach_btn = _SmoothPillButton("Attach Image/Video", variant="secondary", radius=11.0)
        self.attach_btn.setFixedHeight(38)
        self._smooth_buttons.append(self.attach_btn)
        self.attach_btn.clicked.connect(self._on_pick_attachment)
        comp_row.addWidget(self.attach_btn)

        self.reply_in = QLineEdit()
        self.reply_in.setObjectName("supportReplyInput")
        self.reply_in.setPlaceholderText("Describe your issue or pick a category above...")
        self.reply_in.setFixedHeight(38)
        self.reply_in.setMaxLength(MAX_DESCRIPTION_CHARS)
        self.reply_in.setFont(_sfont(9, 500))
        self.reply_in.returnPressed.connect(self._on_composer_send)
        comp_row.addWidget(self.reply_in, 1)

        self.send_btn = _SmoothPillButton("Send", variant="accent", radius=11.0)
        self.send_btn.setFixedHeight(38)
        self.send_btn.setMinimumWidth(96)
        self._smooth_buttons.append(self.send_btn)
        self.send_btn.clicked.connect(self._on_composer_send)
        comp_row.addWidget(self.send_btn)

        cc_l.addLayout(comp_row)
        self.view_stack.addWidget(self.chat_page_widget)

        # Page 1 inside chat_card: Previous Ticket Transcripts Viewer
        self.history_page_widget = QWidget()
        self.history_page_widget.setStyleSheet("background: transparent;")
        hp_l = QVBoxLayout(self.history_page_widget)
        hp_l.setContentsMargins(16, 14, 16, 14)
        hp_l.setSpacing(12)

        hp_top = QHBoxLayout()
        hp_top.setSpacing(10)
        hp_title_col = QVBoxLayout()
        hp_title_col.setSpacing(2)
        self.hist_title_lbl = QLabel("Previous Ticket Transcripts")
        self.hist_title_lbl.setFont(_sfont(13, 800, 0.15))
        hp_title_col.addWidget(self.hist_title_lbl)
        self.hist_sub_lbl = QLabel("Archived support conversations saved locally on your PC.")
        self.hist_sub_lbl.setFont(_sfont(9, 500))
        hp_title_col.addWidget(self.hist_sub_lbl)
        hp_top.addLayout(hp_title_col, 1)

        self.btn_history_back = _SmoothPillButton("Back to Chat", variant="secondary", radius=10.0)
        self.btn_history_back.setFixedHeight(32)
        self._smooth_buttons.append(self.btn_history_back)
        self.btn_history_back.clicked.connect(lambda: self._show_history_page(False))
        hp_top.addWidget(self.btn_history_back)
        hp_l.addLayout(hp_top)

        hp_split = QHBoxLayout()
        hp_split.setSpacing(12)

        self.hist_list_scroll = QScrollArea()
        self.hist_list_scroll.setWidgetResizable(True)
        self.hist_list_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.hist_list_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.hist_list_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self.hist_list_host = QWidget()
        self.hist_list_host.setStyleSheet("background: transparent;")
        self.hist_list_lay = QVBoxLayout(self.hist_list_host)
        self.hist_list_lay.setContentsMargins(0, 0, 4, 0)
        self.hist_list_lay.setSpacing(8)
        self.hist_list_lay.addStretch(1)
        self.hist_list_scroll.setWidget(self.hist_list_host)
        hp_split.addWidget(self.hist_list_scroll, 36)

        self.hist_detail_card = QFrame()
        self.hist_detail_card.setObjectName("supportHistDetailCard")
        hdc_l = QVBoxLayout(self.hist_detail_card)
        hdc_l.setContentsMargins(14, 12, 14, 12)
        hdc_l.setSpacing(10)

        hd_hdr = QHBoxLayout()
        hd_hdr.setSpacing(10)
        hd_meta_col = QVBoxLayout()
        hd_meta_col.setSpacing(2)
        self.hist_detail_title = QLabel("Select a ticket")
        self.hist_detail_title.setFont(_sfont(11, 800))
        hd_meta_col.addWidget(self.hist_detail_title)
        self.hist_detail_meta = QLabel("")
        self.hist_detail_meta.setFont(_sfont(8, 600))
        self.hist_detail_meta.setWordWrap(True)
        hd_meta_col.addWidget(self.hist_detail_meta)
        hd_hdr.addLayout(hd_meta_col, 1)

        self.btn_copy_transcript = _SmoothPillButton("Copy Transcript", variant="accent", radius=10.0)
        self.btn_copy_transcript.setFixedHeight(32)
        self._smooth_buttons.append(self.btn_copy_transcript)
        self.btn_copy_transcript.clicked.connect(self._copy_selected_transcript)
        hd_hdr.addWidget(self.btn_copy_transcript)
        hdc_l.addLayout(hd_hdr)

        self.hist_msgs_scroll = QScrollArea()
        self.hist_msgs_scroll.setWidgetResizable(True)
        self.hist_msgs_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self.hist_msgs_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self.hist_msgs_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self.hist_msgs_host = QWidget()
        self.hist_msgs_host.setStyleSheet("background: transparent;")
        self.hist_msgs_lay = QVBoxLayout(self.hist_msgs_host)
        self.hist_msgs_lay.setContentsMargins(2, 2, 6, 2)
        self.hist_msgs_lay.setSpacing(8)
        self.hist_msgs_lay.addStretch(1)
        self.hist_msgs_scroll.setWidget(self.hist_msgs_host)
        hdc_l.addWidget(self.hist_msgs_scroll, 1)

        hp_split.addWidget(self.hist_detail_card, 64)
        hp_l.addLayout(hp_split, 1)

        self.view_stack.addWidget(self.history_page_widget)
        self.view_stack.setCurrentIndex(0)
        root.addWidget(self.chat_card, 1)

    # ------------------------------------------------------------------ Helpers & Avatars

    def _detect_active_mc_username(self) -> str:
        if callable(self._get_active_account):
            try:
                acc = self._get_active_account()
                if isinstance(acc, dict) and acc.get("name"):
                    return str(acc["name"]).strip()
            except Exception:
                pass
        return ""

    def _detect_bot_defaults(self) -> None:
        mc_ver = "1.21.4"
        if callable(self._get_active_instance):
            try:
                inst = self._get_active_instance() or {}
                if inst.get("version"):
                    mc_ver = str(inst["version"]).strip()
            except Exception:
                pass
        self._bot_mc_ver = mc_ver
        self._bot_lc_ver = f"v{APP_VERSION}"
        self._bot_mc_username = self._detect_active_mc_username()
        self._bot_specs_str, self._bot_specs_meta = detect_system_specs_detailed()

    def _get_mage_avatar(self) -> QPixmap:
        t = self._theme
        return build_mage_avatar_pixmap(
            display_px=32,
            accent=t.get("accent", "#10B981"),
            ring_hex=t.get("border", "#334155"),
            logo_fn=self._logo_fn,
        )

    def _get_user_avatar(self) -> QPixmap:
        t = self._theme
        acc = self._get_active_account() if callable(self._get_active_account) else None
        uname = self._bot_mc_username or (str(acc.get("name") or "") if isinstance(acc, dict) else "") or "Player"
        return build_user_avatar_pixmap(
            username=uname,
            account=acc,
            display_px=32,
            accent=t.get("accent", "#10B981"),
            ring_hex=t.get("border", "#334155"),
            on_ready=self._user_avatar_fetched.emit,
        )

    def _on_user_avatar_ready(self) -> None:
        self._rebuild_message_bubbles(animate_scroll=False)

    # ------------------------------------------------------------------ Typing Indicator

    def _remove_typing_indicator(self) -> None:
        if self._typing_dot_timer.isActive():
            self._typing_dot_timer.stop()
        if self._typing_row_widget is not None:
            try:
                self.msg_lay.removeWidget(self._typing_row_widget)
                self._typing_row_widget.deleteLater()
            except Exception:
                pass
            self._typing_row_widget = None

    def _tick_typing_dots(self) -> None:
        if self._typing_row_widget is None:
            self._typing_dot_timer.stop()
            return
        self._typing_dot_step = (self._typing_dot_step + 1) % 4
        dots = "." * (self._typing_dot_step or 1)
        lbl = self._typing_row_widget.findChild(QLabel, "typingStatusLbl")
        if lbl is not None:
            lbl.setText(f"LowCore Support Bot is typing{dots}")

    def _show_typing_then(self, delay_ms: int, callback: Callable[[], None]) -> None:
        self._typing_seq += 1
        seq = self._typing_seq
        self._remove_typing_indicator()

        t = self._theme
        is_light = bool(t.get("is_light", False))
        text_sub = t.get("text_sub", "#94A3B8")
        border_hex = "rgba(15, 23, 42, 0.10)" if is_light else "rgba(255, 255, 255, 0.09)"
        fill_c = QColor(255, 255, 255, 225) if is_light else QColor(24, 30, 42, 215)
        border_c = QColor(15, 23, 42, 26) if is_light else QColor(255, 255, 255, 24)
        _ = border_hex

        row_w = QWidget()
        row_w.setStyleSheet("background: transparent;")
        rl = QHBoxLayout(row_w)
        rl.setContentsMargins(0, 10, 0, 2)
        rl.setSpacing(10)

        av_lbl = QLabel()
        av_lbl.setFixedSize(32, 32)
        av_lbl.setPixmap(self._get_mage_avatar())
        rl.addWidget(av_lbl, 0, Qt.AlignmentFlag.AlignTop)

        bubble = _ChatBubbleFrame(False, fill_c, border_c)
        bl = QHBoxLayout(bubble)
        bl.setContentsMargins(14, 10, 14, 10)
        bl.setSpacing(6)
        tl = QLabel("LowCore Support Bot is typing...")
        tl.setObjectName("typingStatusLbl")
        tl.setFont(_sfont(9, 600))
        tl.setStyleSheet(f"color: {text_sub}; background: transparent; border: none;")
        bl.addWidget(tl)
        rl.addWidget(bubble)
        rl.addStretch(1)

        should_scroll = self._is_near_bottom(48)
        insert_pos = max(0, self.msg_lay.count() - 1)
        self.msg_lay.insertWidget(insert_pos, row_w)
        self._typing_row_widget = row_w
        self._typing_dot_step = 0
        self._typing_dot_timer.start()
        if should_scroll:
            self._schedule_scroll_to_bottom(animate=True, force=False)

        def _finish() -> None:
            if seq != self._typing_seq or self._active_ticket is not None:
                return
            self._remove_typing_indicator()
            callback()

        QTimer.singleShot(max(120, delay_ms), _finish)

    # ------------------------------------------------------------------ Guided Bot Flow

    def _clear_quick_bar(self) -> None:
        self._quick_buttons.clear()
        while self.quick_bar_lay.count():
            it = self.quick_bar_lay.takeAt(0)
            if it.widget() is not None:
                it.widget().deleteLater()
            elif it.layout() is not None:
                sub = it.layout()
                while sub.count():
                    sit = sub.takeAt(0)
                    if sit.widget() is not None:
                        sit.widget().deleteLater()
        self.quick_bar.hide()

    def _set_quick_pills(
        self,
        rows: List[List[Tuple[str, Callable[[], None], bool]]],
    ) -> None:
        self._clear_quick_bar()
        if not rows:
            return
        for row_items in rows:
            hl = QHBoxLayout()
            hl.setContentsMargins(0, 0, 0, 0)
            hl.setSpacing(8)
            for label, cb, is_primary in row_items:
                btn = _SmoothPillButton(
                    label.replace("&", "&&"),
                    variant="accent" if is_primary else "pill",
                    radius=11.0,
                )
                btn.setFixedHeight(33)
                btn.setFont(_sfont(8, 700, 0.15))
                btn.set_theme(self._theme)
                btn.clicked.connect(lambda _chk=False, fn=cb: fn())
                self._quick_buttons.append(btn)
                hl.addWidget(btn)
            hl.addStretch(1)
            self.quick_bar_lay.addLayout(hl)
        self.quick_bar.show()

    def _start_bot_session(self, keep_solved_banner: bool = False) -> None:
        self._typing_seq += 1
        self._remove_typing_indicator()
        if self._poll_timer.isActive():
            self._poll_timer.stop()
        self._active_ticket = None
        self._bot_step = 1
        self._bot_issue_cat = ""
        self._bot_issue_text = ""
        self._bot_notes = []
        self._bot_tips = []
        self._detect_bot_defaults()
        self._found_launcher_log = None
        self._found_mc_log = None
        self._attach_launcher_enabled = False
        self._attach_mc_enabled = False

        self._messages = []
        self._seen_msg_ids.clear()
        self._last_message_id = None
        self._clear_pending_attachment()
        self._set_chat_warning("")
        self.closed_banner.hide()
        self.step5_card.hide()
        self.disclaimer_banner.show()
        if not keep_solved_banner:
            self.solved_banner.hide()

        self.chat_ticket_lbl.setText("LowCore Support Bot")
        self.chat_info_pill.setText("Step 1 • Issue Triage")
        ac = self._theme.get("accent", "#10B981")
        self.chat_state_pill.setText("BOT GUIDE")
        self.chat_state_pill.setStyleSheet(
            f"background: {_rgba(ac, 0.16)}; color: {ac}; "
            f"border: 1px solid {_rgba(ac, 0.30)}; border-radius: 8px; padding: 0 10px;"
        )
        self.btn_header_action.setText("Restart Chat")
        self.chat_conn_lbl.setText("")

        self.attach_btn.setEnabled(False)
        self.attach_btn.setToolTip("You can attach images/videos during escalation (Step 5) or in live chat.")
        self.reply_in.setEnabled(True)
        self.send_btn.setEnabled(True)
        self.reply_in.setPlaceholderText("Describe your issue or pick a category above...")

        self._rebuild_message_bubbles(animate_scroll=False)
        self._append_bot_message("Hey! What issue are you running into with LowCore Client?")
        self._render_step1_pills()
        self._update_cooldown_ui()

    def _render_step1_pills(self) -> None:
        row1 = [
            (cat, (lambda c=cat: self._on_step1_choice(c, c)), False)
            for cat in ISSUE_CATEGORIES[:3]
        ]
        row2 = [
            (cat, (lambda c=cat: self._on_step1_choice(c, c)), False)
            for cat in ISSUE_CATEGORIES[3:]
        ]
        self._set_quick_pills([row1, row2])

    def _render_step2_pills(self) -> None:
        if self._bot_mc_username:
            self._set_quick_pills([
                [
                    (f"Confirm {self._bot_mc_username}", lambda u=self._bot_mc_username: self._on_step2_ign_selected(u), True),
                ]
            ])
        else:
            self._clear_quick_bar()

    def _render_step3_pills(self) -> None:
        chips = list(MC_VERSION_CHIPS)
        if self._bot_mc_ver and self._bot_mc_ver not in chips:
            chips.insert(0, self._bot_mc_ver)
        row1 = [
            (v, (lambda ver=v: self._on_step3_mc_selected(ver)), v == self._bot_mc_ver)
            for v in chips[:5]
        ]
        row2 = [
            (v, (lambda ver=v: self._on_step3_mc_selected(ver)), v == self._bot_mc_ver)
            for v in chips[5:]
        ]
        self._set_quick_pills([r for r in (row1, row2) if r])

    def _render_step4_pills(self) -> None:
        self._set_quick_pills([
            [
                ("Yes, that fixed it!", self._on_step4_fixed, True),
                ("Still need a real person", self._on_step4_escalate, False),
            ]
        ])

    def _re_render_current_step_pills(self) -> None:
        if self._active_ticket is not None:
            return
        if self._bot_step == 1:
            self._render_step1_pills()
        elif self._bot_step == 2:
            self._render_step2_pills()
        elif self._bot_step == 3:
            self._render_step3_pills()
        elif self._bot_step == 4:
            self._render_step4_pills()

    def _append_bot_message(self, content: str, force_scroll: Optional[bool] = None) -> None:
        self._ingest_message(
            {
                "id": f"bot-{len(self._messages) + 1}",
                "sender": "bot",
                "content": content,
                "created_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
            },
            append_ui=True,
            scroll_mode="force" if force_scroll else "auto",
        )

    def _append_local_user_message(self, content: str, att: Optional[Dict[str, Any]] = None) -> None:
        self._ingest_message(
            {
                "id": f"local-user-{len(self._messages) + 1}",
                "sender": "user",
                "content": content,
                "created_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                "attachment_name": att.get("name") if att else None,
                "attachment_size": att.get("size") if att else None,
                "attachment_local_path": att.get("path") if att else None,
            },
            append_ui=True,
            scroll_mode="force",
        )

    def _on_step1_choice(self, category: str, text: str) -> None:
        self.solved_banner.hide()
        self._set_chat_warning("")
        self._clear_quick_bar()
        self._bot_issue_cat = category
        self._bot_issue_text = text.strip()
        self._append_local_user_message(text.strip())
        self._show_typing_then(360, self._advance_to_step2_username)

    def _advance_to_step2_username(self) -> None:
        self._bot_step = 2
        self._detect_bot_defaults()
        self.chat_info_pill.setText("Step 2 • Minecraft Username")

        if self._bot_mc_username:
            self._append_bot_message(
                f"Got it! What's your Minecraft Username (IGN) so staff can look up your account if needed?\n\n"
                f"Detected active LowCore profile: {self._bot_mc_username}"
            )
            self.reply_in.setPlaceholderText(f"Confirm {self._bot_mc_username} or type a different IGN...")
            self._render_step2_pills()
        else:
            self._append_bot_message(
                "Got it! What's your Minecraft Username (IGN) so staff know who they're helping?"
            )
            self.reply_in.setPlaceholderText("Enter your Minecraft Username (IGN)...")
            self._clear_quick_bar()
            self.reply_in.setFocus()

    def _on_step2_ign_selected(self, username: str) -> None:
        clean_ign = username.strip() or self._bot_mc_username or "Unknown"
        self._bot_mc_username = clean_ign
        self._set_chat_warning("")
        self._clear_quick_bar()
        self._append_local_user_message(f"IGN: {clean_ign}")
        self._show_typing_then(360, self._advance_to_step3_setup)

    def _advance_to_step3_setup(self) -> None:
        self._bot_step = 3
        self.chat_info_pill.setText(f"Step 3 • MC Version & Setup ({self._bot_lc_ver})")
        self.reply_in.setPlaceholderText("Type a custom MC version (e.g. 1.21.4) or click a chip above...")

        self._append_bot_message(
            f"Thanks, {self._bot_mc_username}! Quick setup check — which Minecraft version are you playing?\n\n"
            f"Auto-detected setup:\n"
            f"• LowCore: {self._bot_lc_ver}\n"
            f"• System Specs: {self._bot_specs_str}"
        )

        self._render_step3_pills()

    def _on_step3_mc_selected(self, mc_ver: str) -> None:
        clean_mc = mc_ver.strip() or self._bot_mc_ver or "1.21.4"
        self._bot_mc_ver = clean_mc
        self._set_chat_warning("")
        self._clear_quick_bar()
        self._append_local_user_message(
            f"MC {clean_mc}  •  {self._bot_lc_ver}  •  {self._bot_specs_str}"
        )
        self._show_typing_then(420, self._advance_to_step4_tips)

    def _advance_to_step4_tips(self) -> None:
        self._bot_step = 4
        self.chat_info_pill.setText(f"Step 4 • Troubleshooting (MC {self._bot_mc_ver})")
        self._bot_tips = _generate_tailored_tips(
            self._bot_issue_cat,
            self._bot_issue_text,
            self._bot_mc_ver,
            self._bot_specs_meta,
        )
        tips_body = "\n".join(f"{i + 1}. {tip}" for i, tip in enumerate(self._bot_tips))
        self._append_bot_message(
            f"Here are troubleshooting steps tailored to your setup ({self._bot_specs_str}):\n\n{tips_body}"
        )
        self._append_bot_message(
            "Did that fix your issue, or do you still need to talk to a real support person?"
        )
        self.reply_in.setPlaceholderText("Add any extra details, or choose one of the buttons above...")
        self._render_step4_pills()

    def _on_step4_fixed(self) -> None:
        self.toast_requested.emit("Glad that helped!")
        self._start_bot_session(keep_solved_banner=True)
        self.solved_banner.show()

    def _on_step4_escalate(self) -> None:
        self._clear_quick_bar()
        self._append_local_user_message("Still need a real person")
        rem = self._cooldown_remaining_sec()
        if rem > 0:
            wait_str = _format_cooldown_duration(rem)
            msg = f"You're on cooldown for {wait_str}. Please make a ticket later once your cooldown expires."
            self._set_chat_warning(msg)
            self.toast_requested.emit(f"You're on cooldown for {wait_str}. Please make a ticket later.")
            self._update_cooldown_ui()

            def _reply_cooldown() -> None:
                self._append_bot_message(msg, force_scroll=True)
                self._render_step4_pills()

            self._show_typing_then(320, _reply_cooldown)
            return
        self._show_typing_then(360, self._advance_to_step5_escalation)

    def _advance_to_step5_escalation(self) -> None:
        self._bot_step = 5
        self._clear_quick_bar()
        self.chat_info_pill.setText(f"Step 5 • Escalate ({self._bot_mc_username} • MC {self._bot_mc_ver})")
        self.reply_in.setPlaceholderText("Optional: add extra notes for support staff...")

        self._found_launcher_log = find_latest_launcher_crash_log(self._data_dir, self._base_dir)
        self._found_mc_log = find_latest_mc_crash_log(
            self._get_active_instance,
            self._get_instances,
            self._base_dir,
        )

        self.launcher_log_toggle.blockSignals(True)
        if self._found_launcher_log is not None:
            self._attach_launcher_enabled = True
            self.launcher_log_toggle.setChecked(True)
            self.launcher_log_toggle.setEnabled(True)
            self.launcher_log_badge.setText(
                f"{self._found_launcher_log['name']} ({_format_bytes(self._found_launcher_log['size'])})"
            )
        else:
            self._attach_launcher_enabled = False
            self.launcher_log_toggle.setChecked(False)
            self.launcher_log_toggle.setEnabled(False)
            self.launcher_log_badge.setText("None found")
        self.launcher_log_toggle.blockSignals(False)

        self.mc_log_toggle.blockSignals(True)
        if self._found_mc_log is not None:
            self._attach_mc_enabled = True
            self.mc_log_toggle.setChecked(True)
            self.mc_log_toggle.setEnabled(True)
            self.mc_log_badge.setText(
                f"{self._found_mc_log['name']} ({_format_bytes(self._found_mc_log['size'])})"
            )
        else:
            self._attach_mc_enabled = False
            self.mc_log_toggle.setChecked(False)
            self.mc_log_toggle.setEnabled(False)
            self.mc_log_badge.setText("None found")
        self.mc_log_toggle.blockSignals(False)

        self.attach_btn.setEnabled(True)
        self.attach_btn.setToolTip("Attach image or video (10 MB max)")
        self._append_bot_message(
            "No problem — I scanned your PC for crash logs below so staff get everything upfront. "
            "You can also attach a screenshot or video (10 MB max) below, then confirm to open your real ticket."
        )
        should_scroll = self._is_near_bottom(48)
        self._refresh_step5_summary()
        self.step5_card.show()
        self._update_cooldown_ui()
        if should_scroll:
            self._schedule_scroll_to_bottom(animate=True, force=False)

    def _on_crash_log_toggled(self, _checked: bool = False) -> None:
        self._attach_launcher_enabled = (
            self._found_launcher_log is not None and self.launcher_log_toggle.isChecked()
        )
        self._attach_mc_enabled = (
            self._found_mc_log is not None and self.mc_log_toggle.isChecked()
        )
        self._refresh_step5_summary()

    def _refresh_step5_summary(self) -> None:
        attached_parts: List[str] = []
        if self._attach_launcher_enabled and self._found_launcher_log:
            attached_parts.append(
                f"Launcher ({self._found_launcher_log['name']}, {_format_bytes(self._found_launcher_log['size'])})"
            )
        if self._attach_mc_enabled and self._found_mc_log:
            attached_parts.append(
                f"MC ({self._found_mc_log['name']}, {_format_bytes(self._found_mc_log['size'])})"
            )
        logs_desc = ", ".join(attached_parts) if attached_parts else "None"
        media_desc = (
            f"{self._pending_attachment['name']} ({_format_bytes(self._pending_attachment['size'])})"
            if self._pending_attachment
            else "None"
        )
        ign = self._bot_mc_username or "Unknown"
        self.s5_summary_lbl.setText(
            f"IGN: {ign}   •   MC Version: {self._bot_mc_ver}   •   LowCore: {self._bot_lc_ver}\n"
            f"Specs: {self._bot_specs_str}\n"
            f"Crash Logs: {logs_desc}   •   Media: {media_desc}"
        )

    def _on_step5_cancel(self) -> None:
        self.step5_card.hide()
        self._clear_pending_attachment()
        self.attach_btn.setEnabled(False)
        self._bot_step = 4
        self.chat_info_pill.setText(f"Step 4 • Troubleshooting (MC {self._bot_mc_ver})")
        self._append_bot_message(
            "Ticket creation cancelled. Did the tips help, or would you still like to talk to a real person?"
        )
        self._set_quick_pills([
            [
                ("Yes, that fixed it!", self._on_step4_fixed, True),
                ("Still need a real person", self._on_step4_escalate, False),
            ]
        ])

    def _on_header_action_clicked(self) -> None:
        self._show_history_page(False)
        if self._active_ticket is not None:
            self._poll_messages(force_status=True)
        else:
            self._start_bot_session()

    # ------------------------------------------------------------------ Cooldown UI

    def _update_cooldown_ui(self) -> None:
        rem = self._cooldown_remaining_sec()
        on_cd = rem > 0
        if on_cd and self._active_ticket is None:
            hrs = rem // 3600
            mins = (rem % 3600) // 60
            secs = rem % 60
            self.cooldown_lbl.setText(
                f"Anti-Raid Cooldown Active: You can create another ticket in {hrs}h {mins:02d}m {secs:02d}s."
            )
            self.cooldown_banner.show()
            if self._tab_active and not self._cooldown_timer.isActive():
                self._cooldown_timer.start()
        else:
            self.cooldown_banner.hide()
            if self._cooldown_timer.isActive():
                self._cooldown_timer.stop()

        if self._bot_step == 5 and self._active_ticket is None:
            can_open = (not on_cd) and (not self._is_creating)
            self.s5_confirm_btn.setEnabled(can_open)
            self.s5_cancel_btn.setEnabled(not self._is_creating)
            if self._is_creating:
                self.s5_note_lbl.setText("Connecting to support server...")
            elif on_cd:
                self.s5_note_lbl.setText(
                    "Ticket creation is locked until the 3-hour anti-raid cooldown finishes."
                )
            else:
                self.s5_note_lbl.setText(
                    "Support staff will be notified on Discord (3-hour cooldown applies after opening)."
                )

    # ------------------------------------------------------------------ Escalation to Live Ticket

    def _compose_escalation_message(self) -> str:
        sections: List[str] = []
        issue_hdr = self._bot_issue_text or self._bot_issue_cat or "Support request"
        if self._bot_issue_cat and self._bot_issue_cat != self._bot_issue_text:
            sections.append(f"Category: {self._bot_issue_cat}\nIssue: {issue_hdr}")
        else:
            sections.append(f"Issue: {issue_hdr}")

        if self._bot_mc_username:
            sections.append(f"Minecraft Username (IGN): {self._bot_mc_username}")

        if self._bot_notes:
            sections.append("Additional Notes:\n" + "\n".join(f"- {n}" for n in self._bot_notes))

        if self._bot_tips:
            sections.append(
                "Self-Help Tips Shown:\n" + "\n".join(f"- {tip}" for tip in self._bot_tips)
            )

        if self._attach_launcher_enabled and self._found_launcher_log:
            snip = self._found_launcher_log.get("snippet") or "(empty file)"
            sections.append(
                f"[Launcher Crash Log: {self._found_launcher_log['name']} "
                f"({_format_bytes(self._found_launcher_log['size'])})]\n{snip}"
            )
        if self._attach_mc_enabled and self._found_mc_log:
            snip = self._found_mc_log.get("snippet") or "(empty file)"
            sections.append(
                f"[Minecraft Crash Log: {self._found_mc_log['name']} "
                f"({_format_bytes(self._found_mc_log['size'])})]\n{snip}"
            )

        full = "\n\n".join(sections).strip()
        if len(full) > 3800:
            full = full[:3780].rstrip() + "\n...(truncated)"
        return full

    def _send_create_ticket_request(self) -> None:
        if self._is_creating or self._active_ticket is not None:
            return
        rem = self._cooldown_remaining_sec()
        if rem > 0:
            wait_str = _format_cooldown_duration(rem)
            msg = f"You're on cooldown for {wait_str}. Please make a ticket later once your cooldown expires."
            self._set_chat_warning(msg)
            self.toast_requested.emit(f"You're on cooldown for {wait_str}. Please make a ticket later.")
            self._update_cooldown_ui()
            return

        extra_note = self.reply_in.text().strip()
        if extra_note:
            if _contains_profanity(extra_note):
                warn = "Please use respectful language — remove offensive wording before submitting your ticket."
                self._set_chat_warning(warn)
                self.toast_requested.emit("Please use respectful language.")
                return
            self._bot_notes.append(extra_note)
            self._append_local_user_message(extra_note)
            self.reply_in.clear()

        ign = self._bot_mc_username or self._detect_active_mc_username() or "Unknown"
        mc_ver = self._bot_mc_ver or "1.21.4"
        lc_ver = self._bot_lc_ver or f"v{APP_VERSION}"
        specs = self._bot_specs_str or detect_system_specs_summary()
        launcher_info = f"IGN: {ign} | MC: {mc_ver} | LowCore: {lc_ver} | Specs: {specs}"
        message_payload = self._compose_escalation_message()
        pending_media = dict(self._pending_attachment) if self._pending_attachment else None

        self._is_creating = True
        self._set_chat_warning("")
        self._set_connection_status("Connecting to support server...")
        self.chat_conn_lbl.setText("Connecting to support server...")
        self._update_cooldown_ui()

        worker = _TicketHttpWorker(
            "POST",
            f"{TICKET_API_URL.rstrip('/')}/tickets/create",
            json_body={
                "message": message_payload,
                "launcher_info": launcher_info,
            },
            timeout=REQUEST_TIMEOUT_SEC,
            parent=self,
        )

        def _on_ok(data: Dict[str, Any]) -> None:
            self._is_creating = False
            self._set_connection_status("")
            self.chat_conn_lbl.setText("")
            ticket_id = data.get("ticket_id") or data.get("id")
            token = data.get("secret_token") or data.get("token")
            if not ticket_id or not token:
                self._set_chat_warning("Support server returned an incomplete ticket response.")
                self._update_cooldown_ui()
                return

            self._record_cooldown_now()
            self._active_ticket = {
                "ticket_id": str(ticket_id),
                "secret_token": str(token),
                "mc_username": ign,
                "mc_version": mc_ver,
                "lowcore_version": lc_ver,
                "system_specs": specs,
                "status": str(data.get("status") or "open").lower(),
                "created_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
            }

            initial_msgs = data.get("messages")
            if isinstance(initial_msgs, list) and initial_msgs:
                for m in initial_msgs:
                    if isinstance(m, dict):
                        self._ingest_message(m, append_ui=True, scroll_mode="force")
            else:
                self._ingest_message(
                    {
                        "id": str(data.get("message_id") or "initial-user-msg"),
                        "sender": "bot",
                        "content": (
                            f"Escalated to live Discord support (Ticket #{ticket_id}). "
                            "Staff can see your IGN, system setup, and crash logs — feel free to send more details below."
                        ),
                        "created_at": self._active_ticket["created_at"],
                    },
                    append_ui=True,
                    scroll_mode="force",
                )

            self._unread_staff_count = 0
            self.unread_count_changed.emit(0)
            self._save_active_ticket_state()
            self._enter_live_ticket_mode(rebuild_bubbles=False)
            self.toast_requested.emit(f"Support ticket #{ticket_id} opened!")

            if pending_media is not None:
                self._upload_pending_attachment_to_ticket(pending_media)

            self._poll_messages(initial=True)

        def _on_err(err: str, code: int) -> None:
            self._is_creating = False
            self._set_connection_status("")
            self.chat_conn_lbl.setText("")
            low_err = str(err or "").lower()
            if code == 429 or "cooldown" in low_err or "rate limit" in low_err:
                rem_srv = self._cooldown_remaining_sec()
                if rem_srv <= 0:
                    m_sec = re.search(r"(\d+)\s*(?:s|sec|second)", low_err)
                    m_min = re.search(r"(\d+)\s*(?:m|min|minute)", low_err)
                    m_hr = re.search(r"(\d+)\s*(?:h|hr|hour)", low_err)
                    est = 0
                    if m_hr:
                        est += int(m_hr.group(1)) * 3600
                    if m_min:
                        est += int(m_min.group(1)) * 60
                    if m_sec:
                        est += int(m_sec.group(1))
                    rem_srv = est if est > 0 else COOLDOWN_SECONDS
                wait_str = _format_cooldown_duration(rem_srv)
                cd_msg = f"You're on cooldown for {wait_str}. Please make a ticket later."
                self._set_chat_warning(cd_msg)
                self._append_bot_message(cd_msg, force_scroll=True)
                self._update_cooldown_ui()
                self.toast_requested.emit(cd_msg)
                return
            self._set_chat_warning(err)
            self._update_cooldown_ui()
            self.toast_requested.emit(err)

        worker.succeeded.connect(_on_ok)
        worker.failed.connect(_on_err)
        self._track_and_start_worker(worker)

    def _enter_live_ticket_mode(self, rebuild_bubbles: bool = True) -> None:
        self._typing_seq += 1
        self._remove_typing_indicator()
        self._clear_quick_bar()
        self.step5_card.hide()
        self.disclaimer_banner.hide()
        self.solved_banner.hide()
        if self._cooldown_timer.isActive():
            self._cooldown_timer.stop()
        self.cooldown_banner.hide()

        tk = self._active_ticket or {}
        tid = str(tk.get("ticket_id") or "—")
        ign = str(tk.get("mc_username") or self._bot_mc_username or "").strip()
        mc_v = str(tk.get("mc_version") or "—")
        lc_v = str(tk.get("lowcore_version") or f"v{APP_VERSION}")
        status = str(tk.get("status") or "open").lower()

        self.chat_ticket_lbl.setText(f"Ticket #{tid}")
        ign_part = f"IGN {ign}  •  " if ign else ""
        self.chat_info_pill.setText(f"{ign_part}MC {mc_v}  •  LowCore {lc_v}")
        self.btn_header_action.setText("Refresh")
        self.reply_in.setPlaceholderText("Type your reply to support...")
        self.attach_btn.setToolTip("Attach image or video (10 MB max)")

        if rebuild_bubbles:
            self._rebuild_message_bubbles(animate_scroll=False, force_scroll=True)
        self._apply_ticket_status_ui(status)

        if status != "closed":
            if not self._poll_timer.isActive():
                self._poll_timer.start()

    def _apply_ticket_status_ui(self, status: str) -> None:
        is_closed = (str(status or "").lower() == "closed")
        if self._active_ticket is not None:
            prev_status = str(self._active_ticket.get("status") or "open").lower()
            self._active_ticket["status"] = "closed" if is_closed else "open"
            if is_closed and prev_status != "closed":
                self._archive_ticket_to_history(mark_closed=True)

        if is_closed:
            self.chat_state_pill.setText("CLOSED")
            self.chat_state_pill.setStyleSheet(
                "background: rgba(239, 68, 68, 0.14); color: #FCA5A5; "
                "border: 1px solid rgba(239, 68, 68, 0.30); border-radius: 8px; padding: 0 10px;"
            )
            self.closed_banner.show()
            self.reply_in.setEnabled(False)
            self.attach_btn.setEnabled(False)
            self.send_btn.setEnabled(False)
            if self._poll_timer.isActive():
                self._poll_timer.stop()
        else:
            ac = self._theme.get("accent", "#10B981")
            self.chat_state_pill.setText("OPEN")
            self.chat_state_pill.setStyleSheet(
                f"background: {_rgba(ac, 0.16)}; color: {ac}; "
                f"border: 1px solid {_rgba(ac, 0.32)}; border-radius: 8px; padding: 0 10px;"
            )
            self.closed_banner.hide()
            self.reply_in.setEnabled(True)
            self.attach_btn.setEnabled(True)
            self.send_btn.setEnabled(not self._is_sending)

    # ------------------------------------------------------------------ Composer & Chat Messages

    def _on_composer_send(self) -> None:
        if self._active_ticket is not None:
            self._on_send_live_reply()
            return

        txt = self.reply_in.text().strip()
        if not txt:
            return
        self.reply_in.clear()
        self.solved_banner.hide()
        self._set_chat_warning("")

        # 1. Profanity / Bad Language Check across all Bot Steps
        if _contains_profanity(txt):
            self._clear_quick_bar()
            self._append_local_user_message(txt)
            self.toast_requested.emit("Please use respectful language.")

            def _reply_respectful() -> None:
                re_prompt = {
                    1: "Please use respectful language so I can help you properly.\n\nWhat issue are you running into with LowCore Client?",
                    2: "Please use respectful language so I can help you properly.\n\nWhat's your Minecraft Username (IGN)?",
                    3: "Please use respectful language so I can help you properly.\n\nWhich Minecraft version are you playing?",
                    4: "Please use respectful language so I can help you properly.\n\nDid the steps fix your issue, or do you still need a real person?",
                    5: "Please use respectful language — keep notes respectful for support staff.",
                }.get(self._bot_step, "Please use respectful language so I can help you properly.")
                self._append_bot_message(re_prompt, force_scroll=True)
                self._re_render_current_step_pills()

            self._show_typing_then(300, _reply_respectful)
            return

        # 2. Step-specific answer validation (make sure it actually replies to the question!)
        if self._bot_step == 1:
            if not _is_valid_issue_description(txt):
                self._clear_quick_bar()
                self._append_local_user_message(txt)

                def _ask_real_issue() -> None:
                    self._append_bot_message(
                        "Please describe the actual issue you're running into with LowCore Client "
                        "(for example: game crashing on launch, low FPS, mod errors, or login trouble), "
                        "or pick one of the categories below.",
                        force_scroll=True,
                    )
                    self._render_step1_pills()

                self._show_typing_then(300, _ask_real_issue)
                return
            self._on_step1_choice("Custom Issue", txt)

        elif self._bot_step == 2:
            low = txt.lower().strip(".,!? ")
            if self._bot_mc_username and low in ("yes", "yeah", "yep", "confirm", "ok", "okay"):
                self._on_step2_ign_selected(self._bot_mc_username)
                return
            valid_ign = _extract_valid_ign(txt)
            if not valid_ign:
                self._clear_quick_bar()
                self._append_local_user_message(txt)

                def _ask_real_ign() -> None:
                    hint = (
                        f" or click Confirm {self._bot_mc_username} below."
                        if self._bot_mc_username
                        else "."
                    )
                    self._append_bot_message(
                        f"That doesn't look like a valid Minecraft Username (IGN). "
                        f"Please enter 3–16 letters, numbers, or underscores{hint}",
                        force_scroll=True,
                    )
                    self._render_step2_pills()

                self._show_typing_then(300, _ask_real_ign)
                return
            self._on_step2_ign_selected(valid_ign)

        elif self._bot_step == 3:
            valid_ver = _extract_valid_mc_version(txt)
            if not valid_ver:
                self._clear_quick_bar()
                self._append_local_user_message(txt)

                def _ask_real_ver() -> None:
                    self._append_bot_message(
                        "Please reply with a valid Minecraft version (such as 1.21.11, 1.21.4, 1.20.4, 1.8.9, or 26.3), "
                        "or click one of the version chips below.",
                        force_scroll=True,
                    )
                    self._render_step3_pills()

                self._show_typing_then(300, _ask_real_ver)
                return
            self._on_step3_mc_selected(valid_ver)

        elif self._bot_step == 4:
            intent = _classify_step4_reply(txt)
            if intent == "fixed":
                self._on_step4_fixed()
                return
            if intent == "escalate":
                self._on_step4_escalate()
                return
            if intent == "invalid":
                self._clear_quick_bar()
                self._append_local_user_message(txt)

                def _ask_step4_clear() -> None:
                    self._append_bot_message(
                        "Please let me know if those troubleshooting steps worked ('Yes' / 'Fixed') "
                        "or if you still need staff ('No' / 'Real person'), or click one of the buttons below.",
                        force_scroll=True,
                    )
                    self._render_step4_pills()

                self._show_typing_then(300, _ask_step4_clear)
                return
            self._bot_notes.append(txt)
            self._append_local_user_message(txt)

            def _saved_note() -> None:
                self._append_bot_message(
                    "Got it — saved that note! Did the tips fix your issue, or do you still need a real person?",
                    force_scroll=True,
                )
                self._render_step4_pills()

            self._show_typing_then(320, _saved_note)

        elif self._bot_step == 5:
            if not _is_valid_issue_description(txt):
                self._set_chat_warning("Please write a clear note for support staff, or click 'Yes, Open Real Ticket'.")
                return
            self._bot_notes.append(txt)
            self._append_local_user_message(txt)

    def _normalize_message(self, raw: Dict[str, Any]) -> Dict[str, Any]:
        msg_id = raw.get("id")
        if msg_id is None:
            msg_id = raw.get("message_id")
        sender = str(raw.get("sender") or raw.get("role") or raw.get("author_type") or "").strip().lower()
        if not sender:
            if raw.get("is_staff") is True or raw.get("from_staff") is True:
                sender = "staff"
            elif raw.get("is_staff") is False:
                sender = "user"
            else:
                sender = "staff"
        if sender not in ("user", "staff", "bot"):
            sender = "user" if sender in ("client", "player", "you") else "staff"

        content = str(raw.get("content") or raw.get("message") or raw.get("text") or "").strip()
        created = str(raw.get("created_at") or raw.get("timestamp") or "").strip()
        return {
            "id": str(msg_id) if msg_id is not None else "",
            "sender": sender,
            "content": content,
            "created_at": created,
            "attachment_url": raw.get("attachment_url"),
            "attachment_name": raw.get("attachment_name"),
            "attachment_size": raw.get("attachment_size"),
            "attachment_local_path": raw.get("attachment_local_path"),
        }

    def _ingest_message(
        self,
        raw: Dict[str, Any],
        append_ui: bool = True,
        scroll_mode: str = "auto",
    ) -> Optional[Dict[str, Any]]:
        m = self._normalize_message(raw)
        mid = m["id"]
        if mid and mid in self._seen_msg_ids:
            return None
        if not mid:
            dedup_key = f"{m['sender']}|{m['created_at']}|{m['content']}|{m.get('attachment_name') or ''}"
            if dedup_key in self._seen_msg_ids:
                return None
            self._seen_msg_ids.add(dedup_key)
        else:
            self._seen_msg_ids.add(mid)
            if not mid.startswith(("bot-", "local-user-", "initial-user-msg")):
                self._last_message_id = mid

        prev_sender = self._messages[-1]["sender"] if self._messages else None
        is_first_in_group = (m["sender"] != prev_sender)
        was_near_bottom = self._is_near_bottom(48) if append_ui else False
        self._messages.append(m)
        if append_ui:
            self._append_message_bubble(m, is_first_in_group=is_first_in_group, animate_in=self._should_animate_new_bubbles)
            if scroll_mode == "force":
                self._schedule_scroll_to_bottom(animate=True, force=True)
            elif scroll_mode == "auto" and was_near_bottom:
                self._schedule_scroll_to_bottom(animate=True, force=False)
        return m

    def _rebuild_message_bubbles(self, animate_scroll: bool = False, force_scroll: bool = False) -> None:
        was_near_bottom = self._is_near_bottom(48)
        self._bubble_frames.clear()
        while self.msg_lay.count() > 1:
            it = self.msg_lay.takeAt(0)
            w = it.widget()
            if w is not None and w is not self._typing_row_widget:
                w.deleteLater()
        prev_sender: Optional[str] = None
        for m in self._messages:
            first_in_group = (m.get("sender") != prev_sender)
            self._append_message_bubble(m, is_first_in_group=first_in_group, animate_in=False)
            prev_sender = m.get("sender")
        if force_scroll or was_near_bottom:
            self._schedule_scroll_to_bottom(animate=animate_scroll, force=force_scroll)

    def _is_near_bottom(self, threshold_px: int = 44) -> bool:
        try:
            sb = self.msg_scroll.verticalScrollBar()
            if sb is None:
                return True
            return (sb.maximum() - sb.value()) <= threshold_px
        except Exception:
            return True

    def _stop_scroll_anim(self) -> None:
        if self._scroll_anim is not None:
            try:
                self._scroll_anim.stop()
            except Exception:
                pass
            self._scroll_anim = None

    def _on_user_manual_scroll(self) -> None:
        self._last_manual_scroll_ts = time.monotonic()
        self._scroll_req_id += 1
        self._stop_scroll_anim()

    def eventFilter(self, obj, event) -> bool:  # type: ignore[override]
        try:
            if hasattr(self, "msg_scroll") and obj in (
                self.msg_scroll,
                self.msg_scroll.viewport(),
                self.msg_scroll.verticalScrollBar(),
            ):
                et = event.type()
                if et == QEvent.Type.Wheel:
                    self._on_user_manual_scroll()
                elif et == QEvent.Type.MouseButtonPress and obj is self.msg_scroll.verticalScrollBar():
                    self._on_user_manual_scroll()
        except Exception:
            pass
        return super().eventFilter(obj, event)

    def _schedule_scroll_to_bottom(self, animate: bool = True, force: bool = False) -> None:
        self._scroll_req_id += 1
        req_id = self._scroll_req_id
        QTimer.singleShot(20, lambda: self._run_scheduled_scroll(req_id, animate, force))

    def _run_scheduled_scroll(self, req_id: int, animate: bool, force: bool) -> None:
        if req_id != self._scroll_req_id:
            return
        if not force and (time.monotonic() - self._last_manual_scroll_ts) < 0.35:
            return
        self._scroll_chat_to_bottom(animate=animate)

    def _scroll_chat_to_bottom(self, animate: bool = True) -> None:
        try:
            sb = self.msg_scroll.verticalScrollBar()
            if sb is None:
                return
            target = sb.maximum()
            if target <= sb.value():
                return
            self._stop_scroll_anim()
            if not animate:
                sb.setValue(target)
                return
            anim = QPropertyAnimation(sb, b"value", self)
            anim.setDuration(200)
            anim.setStartValue(sb.value())
            anim.setEndValue(target)
            anim.setEasingCurve(QEasingCurve.Type.OutCubic)
            self._scroll_anim = anim
            anim.start()
        except Exception:
            pass

    def _bubble_max_width(self) -> int:
        try:
            vp_w = self.msg_scroll.viewport().width()
            if vp_w > 240:
                return max(260, int(vp_w * 0.72))
        except Exception:
            pass
        return 580

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        max_w = self._bubble_max_width()
        for bf in list(self._bubble_frames):
            try:
                bf.setMaximumWidth(max_w)
            except RuntimeError:
                pass

    def _append_message_bubble(
        self,
        msg: Dict[str, Any],
        is_first_in_group: bool = True,
        animate_in: bool = False,
    ) -> None:
        sender = msg.get("sender")
        is_user = (sender == "user")
        is_bot = (sender == "bot")

        t = self._theme
        is_light = bool(t.get("is_light", False))
        ac = t.get("accent", "#10B981")
        text = t.get("text", "#F8FAFC")
        text_sub = t.get("text_sub", "#94A3B8")

        if is_user:
            tint = _soft_tint(ac, is_light)
            fill_c = QColor(tint.red(), tint.green(), tint.blue(), 34 if not is_light else 26)
            border_c = QColor(255, 255, 255, 34) if not is_light else QColor(15, 23, 42, 30)
        else:
            fill_c = QColor(255, 255, 255, 226) if is_light else QColor(22, 28, 39, 215)
            border_c = QColor(15, 23, 42, 26) if is_light else QColor(255, 255, 255, 22)

        row_w = QWidget()
        row_w.setStyleSheet("background: transparent;")
        row_l = QHBoxLayout(row_w)
        top_pad = 12 if is_first_in_group else 4
        row_l.setContentsMargins(0, top_pad, 0, 0)
        row_l.setSpacing(10)

        # Build bubble card with asymmetric 16px/4px corners & 12px 16px padding
        bubble = _ChatBubbleFrame(is_user=is_user, fill_col=fill_c, border_col=border_c, animate_in=animate_in)
        bubble.setMaximumWidth(self._bubble_max_width())
        bubble.setSizePolicy(QSizePolicy.Policy.Maximum, QSizePolicy.Policy.Preferred)
        self._bubble_frames.append(bubble)

        bl = QVBoxLayout(bubble)
        bl.setContentsMargins(16, 12, 16, 12)
        bl.setSpacing(5)

        if is_first_in_group:
            meta_row = QHBoxLayout()
            meta_row.setSpacing(8)
            if is_user:
                ign = self._bot_mc_username
                who_text = f"You ({ign})" if ign else "You"
                who_color = text
            elif is_bot:
                who_text = "LowCore Support Bot"
                who_color = text
            else:
                who_text = "LowCore Staff"
                who_color = "#60A5FA"
            who_lbl = QLabel(who_text)
            who_lbl.setFont(_sfont(8, 800, 0.2))
            who_lbl.setStyleSheet(f"color: {who_color}; background: transparent; border: none;")
            meta_row.addWidget(who_lbl)

            ts_raw = str(msg.get("created_at") or "").strip()
            ts_short = ts_raw[11:16] if len(ts_raw) >= 16 and "T" in ts_raw else ts_raw
            if ts_short:
                ts_lbl = QLabel(ts_short)
                ts_lbl.setFont(_sfont(7, 600))
                ts_lbl.setStyleSheet(f"color: {text_sub}; background: transparent; border: none;")
                meta_row.addWidget(ts_lbl)
            meta_row.addStretch(1)
            bl.addLayout(meta_row)

        content_txt = str(msg.get("content") or "").strip()
        if content_txt:
            body_lbl = QLabel(content_txt)
            body_lbl.setFont(_sfont(9, 500))
            body_lbl.setWordWrap(True)
            body_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
            body_lbl.setStyleSheet(f"color: {text}; background: transparent; border: none;")
            bl.addWidget(body_lbl)

        att_name = str(msg.get("attachment_name") or "").strip()
        att_size = msg.get("attachment_size")
        att_url = str(msg.get("attachment_url") or "").strip()
        att_local = str(msg.get("attachment_local_path") or "").strip()
        if att_name or att_url:
            thumb_pm = self._resolve_attachment_thumbnail(att_local, att_url, att_name)
            if thumb_pm is not None and not thumb_pm.isNull():
                img_lbl = QLabel()
                img_lbl.setPixmap(thumb_pm)
                img_lbl.setStyleSheet("background: transparent; border: none; padding-top: 4px;")
                bl.addWidget(img_lbl)

            disp_name = att_name or os.path.basename(att_url.split("?")[0]) or "attachment"
            sz_part = f" ({_format_bytes(int(att_size))})" if att_size else ""
            link_target = att_url if att_url.startswith(("http://", "https://")) else (att_local if att_local and os.path.isfile(att_local) else "")
            if link_target:
                att_btn = QPushButton(f"Attachment: {disp_name}{sz_part}")
                att_btn.setFocusPolicy(Qt.FocusPolicy.NoFocus)
                att_btn.setCursor(Qt.CursorShape.PointingHandCursor)
                att_btn.setFont(_sfont(8, 700))
                att_btn.setStyleSheet(
                    f"QPushButton {{ color: {ac}; background: transparent; border: none; "
                    f"text-align: left; padding: 2px 0; }}"
                    f"QPushButton:hover {{ text-decoration: underline; }}"
                )
                att_btn.clicked.connect(lambda _chk=False, u=link_target: self._open_attachment_target(u))
                bl.addWidget(att_btn)
            else:
                att_lbl = QLabel(f"Attachment: {disp_name}{sz_part}")
                att_lbl.setFont(_sfont(8, 700))
                att_lbl.setStyleSheet(f"color: {ac}; background: transparent; border: none; padding-top: 2px;")
                bl.addWidget(att_lbl)

        # Left/Right Avatar or Aligned Gutter Spacer
        if is_user:
            row_l.addStretch(1)
            row_l.addWidget(bubble)
            if is_first_in_group:
                av = QLabel()
                av.setFixedSize(32, 32)
                av.setPixmap(self._get_user_avatar())
                row_l.addWidget(av, 0, Qt.AlignmentFlag.AlignTop)
            else:
                gutter = QWidget()
                gutter.setFixedSize(32, 1)
                row_l.addWidget(gutter)
        else:
            if is_first_in_group:
                av = QLabel()
                av.setFixedSize(32, 32)
                av.setPixmap(self._get_mage_avatar())
                row_l.addWidget(av, 0, Qt.AlignmentFlag.AlignTop)
            else:
                gutter = QWidget()
                gutter.setFixedSize(32, 1)
                row_l.addWidget(gutter)
            row_l.addWidget(bubble)
            row_l.addStretch(1)

        insert_pos = max(0, self.msg_lay.count() - 1)
        if self._typing_row_widget is not None:
            idx_typing = self.msg_lay.indexOf(self._typing_row_widget)
            if idx_typing >= 0:
                insert_pos = idx_typing
        self.msg_lay.insertWidget(insert_pos, row_w)

    def _set_chat_warning(self, msg: str) -> None:
        if not msg:
            self.chat_warn_lbl.hide()
            self.chat_warn_lbl.setText("")
            return
        self.chat_warn_lbl.setStyleSheet("color: #FCA5A5; background: transparent;")
        self.chat_warn_lbl.setText(msg)
        self.chat_warn_lbl.show()

    def _on_pick_attachment(self) -> None:
        self._set_chat_warning("")
        fpath, _ = QFileDialog.getOpenFileName(
            self,
            "Select Image or Video (Max 10 MB)",
            "",
            "Images & Videos (*.png *.jpg *.jpeg *.webp *.gif *.mp4 *.mov *.webm *.mkv);;All Files (*)",
        )
        if not fpath:
            return
        ext = os.path.splitext(fpath)[1].lower()
        if ext not in ALLOWED_ATTACHMENT_EXTS:
            warn = "Unsupported format. Allowed: .png, .jpg, .jpeg, .webp, .gif, .mp4, .mov, .webm, .mkv (10 MB max)."
            self._set_chat_warning(warn)
            self.toast_requested.emit(warn)
            return
        try:
            size = os.path.getsize(fpath)
        except OSError:
            self._set_chat_warning("Could not read selected file.")
            return
        if size > MAX_ATTACHMENT_BYTES:
            warn = "File exceeds the 10 MB Discord limit"
            self._set_chat_warning(warn)
            self.toast_requested.emit(warn)
            return

        name = os.path.basename(fpath)
        self._pending_attachment = {
            "path": fpath,
            "name": name,
            "size": int(size),
        }
        self.attach_chip_lbl.setText(f"Attached: {name} ({_format_bytes(size)})")
        self.attach_chip.show()
        if self._bot_step == 5 and self._active_ticket is None:
            self._refresh_step5_summary()

    def _clear_pending_attachment(self) -> None:
        self._pending_attachment = None
        self.attach_chip.hide()
        self.attach_chip_lbl.setText("")
        if self._bot_step == 5 and self._active_ticket is None:
            self._refresh_step5_summary()

    @staticmethod
    def _resolve_attachment_thumbnail(
        local_path: str,
        att_url: str,
        att_name: str,
    ) -> Optional[QPixmap]:
        ext = os.path.splitext((att_name or local_path or att_url.split("?")[0]).lower())[1]
        is_img = ext in (".png", ".jpg", ".jpeg", ".webp", ".gif") or att_url.startswith("data:image/")
        if not is_img:
            return None
        img = QImage()
        if local_path and os.path.isfile(local_path):
            img.load(local_path)
        elif att_url.startswith("data:image/") and ";base64," in att_url:
            try:
                b64 = att_url.split(";base64,", 1)[1]
                raw = base64.b64decode(b64)
                img.loadFromData(raw)
            except Exception:
                img = QImage()
        if img.isNull():
            return None
        dpr = 2
        max_w, max_h = 260 * dpr, 170 * dpr
        scaled = img.scaled(
            max_w,
            max_h,
            Qt.AspectRatioMode.KeepAspectRatio,
            Qt.TransformationMode.SmoothTransformation,
        )
        pm = QPixmap.fromImage(scaled)
        pm.setDevicePixelRatio(float(dpr))
        return pm

    @staticmethod
    def _open_attachment_target(target: str) -> None:
        if not target:
            return
        if target.startswith(("http://", "https://")):
            QDesktopServices.openUrl(QUrl(target))
        elif os.path.isfile(target):
            QDesktopServices.openUrl(QUrl.fromLocalFile(target))

    def _upload_pending_attachment_to_ticket(self, att: Dict[str, Any]) -> None:
        if not self._active_ticket:
            return
        tid = str(self._active_ticket["ticket_id"])
        token = str(self._active_ticket["secret_token"])
        fallback_content = f"[Attachment: {att['name']}]"
        worker = _TicketHttpWorker(
            "POST",
            f"{TICKET_API_URL.rstrip('/')}/tickets/{tid}/message",
            headers={"X-Ticket-Token": token},
            json_body={
                "content": fallback_content,
                "attachment_name": att["name"],
                "attachment_size": int(att["size"]),
            },
            attachment_path=att["path"],
            attachment_name=att["name"],
            attachment_size=int(att["size"]),
            timeout=REQUEST_TIMEOUT_SEC,
            parent=self,
        )

        def _on_att_ok(data: Dict[str, Any]) -> None:
            resolved_url = data.pop("_resolved_attachment_url", None)
            self._clear_pending_attachment()
            sent_msg = data.get("message") if isinstance(data.get("message"), dict) else None
            if sent_msg is not None:
                m_copy = dict(sent_msg)
                if not m_copy.get("attachment_url") and resolved_url:
                    m_copy["attachment_url"] = resolved_url
                m_copy["attachment_local_path"] = att["path"]
                self._ingest_message(m_copy, append_ui=True, scroll_mode="force")
            else:
                self._ingest_message(
                    {
                        "id": str(data.get("message_id") or data.get("id") or ""),
                        "sender": "user",
                        "content": fallback_content,
                        "created_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                        "attachment_url": resolved_url or data.get("attachment_url"),
                        "attachment_name": att["name"],
                        "attachment_size": int(att["size"]),
                        "attachment_local_path": att["path"],
                    },
                    append_ui=True,
                    scroll_mode="force",
                )
            self._save_active_ticket_state()

        def _on_att_err(err: str, _code: int) -> None:
            self._set_chat_warning(err)
            self.toast_requested.emit(err)

        worker.succeeded.connect(_on_att_ok)
        worker.failed.connect(_on_att_err)
        self._track_and_start_worker(worker)

    def _on_send_live_reply(self) -> None:
        if not self._active_ticket or self._is_sending:
            return
        if str(self._active_ticket.get("status") or "").lower() == "closed":
            return
        raw_text = self.reply_in.text().strip()
        att = dict(self._pending_attachment) if self._pending_attachment else None
        if not raw_text and not att:
            return
        if raw_text and _contains_profanity(raw_text):
            warn = "Please use respectful language when messaging support staff."
            self._set_chat_warning(warn)
            self.toast_requested.emit("Please use respectful language.")
            return
        if att is not None:
            try:
                sz = os.path.getsize(att["path"])
            except OSError:
                self._set_chat_warning("Attached file could not be read.")
                return
            if sz > MAX_ATTACHMENT_BYTES:
                warn = "File exceeds the 10 MB Discord limit"
                self._set_chat_warning(warn)
                self.toast_requested.emit(warn)
                return

        # Prevent Pydantic string_too_short 422 when sending media without caption text
        content = raw_text if raw_text else f"[Attachment: {att['name']}]"

        self._set_chat_warning("")
        self._is_sending = True
        self.send_btn.setEnabled(False)
        self.reply_in.setEnabled(False)
        self.attach_btn.setEnabled(False)
        self.chat_conn_lbl.setText("Sending...")

        tid = str(self._active_ticket["ticket_id"])
        token = str(self._active_ticket["secret_token"])
        body: Dict[str, Any] = {"content": content}
        if att is not None:
            body["attachment_name"] = att["name"]
            body["attachment_size"] = int(att["size"])

        worker = _TicketHttpWorker(
            "POST",
            f"{TICKET_API_URL.rstrip('/')}/tickets/{tid}/message",
            headers={"X-Ticket-Token": token},
            json_body=body,
            attachment_path=att["path"] if att else None,
            attachment_name=att["name"] if att else None,
            attachment_size=int(att["size"]) if att else None,
            timeout=REQUEST_TIMEOUT_SEC,
            parent=self,
        )

        def _on_ok(data: Dict[str, Any]) -> None:
            resolved_url = data.pop("_resolved_attachment_url", None)
            self._is_sending = False
            self.chat_conn_lbl.setText("")
            self.reply_in.clear()
            self._clear_pending_attachment()

            new_status = str(data.get("status") or self._active_ticket.get("status") or "open").lower()
            sent_msg = data.get("message") if isinstance(data.get("message"), dict) else None
            if sent_msg is not None:
                m_copy = dict(sent_msg)
                if att is not None:
                    if not m_copy.get("attachment_url") and resolved_url:
                        m_copy["attachment_url"] = resolved_url
                    m_copy["attachment_local_path"] = att["path"]
                self._ingest_message(m_copy, append_ui=True, scroll_mode="force")
            else:
                self._ingest_message(
                    {
                        "id": str(data.get("message_id") or data.get("id") or ""),
                        "sender": "user",
                        "content": content,
                        "created_at": datetime.datetime.now(datetime.timezone.utc).isoformat(),
                        "attachment_url": resolved_url or data.get("attachment_url"),
                        "attachment_name": att["name"] if att else None,
                        "attachment_size": int(att["size"]) if att else None,
                        "attachment_local_path": att["path"] if att else None,
                    },
                    append_ui=True,
                    scroll_mode="force",
                )
            self._apply_ticket_status_ui(new_status)
            self._save_active_ticket_state()

        def _on_err(err: str, code: int) -> None:
            self._is_sending = False
            self.chat_conn_lbl.setText("")
            if code in (403, 409) and "closed" in err.lower():
                self._apply_ticket_status_ui("closed")
                self._save_active_ticket_state()
            else:
                self.reply_in.setEnabled(True)
                self.attach_btn.setEnabled(True)
                self.send_btn.setEnabled(True)
                self._set_chat_warning(err)
                self.toast_requested.emit(err)

        worker.succeeded.connect(_on_ok)
        worker.failed.connect(_on_err)
        self._track_and_start_worker(worker)

    # ------------------------------------------------------------------ Polling, Unread & Notifications

    def _is_chat_actively_viewed(self) -> bool:
        if not self._tab_active:
            return False
        if hasattr(self, "view_stack") and self.view_stack.currentIndex() != 0:
            return False
        win = self.window()
        if win is not None:
            return bool(win.isVisible() and not win.isMinimized() and win.isActiveWindow())
        return True

    def mark_staff_messages_read(self) -> None:
        if self._unread_staff_count != 0:
            self._unread_staff_count = 0
            self.unread_count_changed.emit(0)
            self._save_active_ticket_state()

    def on_window_activated(self) -> None:
        if self._tab_active and getattr(self, "view_stack", None) is not None and self.view_stack.currentIndex() == 0:
            self.mark_staff_messages_read()

    def _poll_messages(self, initial: bool = False, force_status: bool = False) -> None:
        if not self._active_ticket or self._is_polling:
            return
        if str(self._active_ticket.get("status") or "").lower() == "closed" and not force_status:
            return

        tid = str(self._active_ticket["ticket_id"])
        token = str(self._active_ticket["secret_token"])
        after_q = f"?after_id={self._last_message_id}" if self._last_message_id else ""
        url = f"{TICKET_API_URL.rstrip('/')}/tickets/{tid}/messages{after_q}"

        self._is_polling = True
        if initial or force_status:
            self._set_connection_status("Connecting to support server...")
            self.chat_conn_lbl.setText("Connecting to support server...")

        worker = _TicketHttpWorker(
            "GET",
            url,
            headers={"X-Ticket-Token": token},
            timeout=REQUEST_TIMEOUT_SEC,
            parent=self,
        )

        def _on_ok(data: Dict[str, Any]) -> None:
            self._is_polling = False
            self._set_connection_status("")
            self.chat_conn_lbl.setText("")
            if not self._active_ticket:
                return

            changed = False
            new_staff_msgs: List[Dict[str, Any]] = []
            msgs = data.get("messages")
            if isinstance(msgs, list):
                for item in msgs:
                    if isinstance(item, dict):
                        ingested = self._ingest_message(item, append_ui=True, scroll_mode="auto")
                        if ingested is not None:
                            changed = True
                            if ingested.get("sender") == "staff":
                                new_staff_msgs.append(ingested)

            status = str(data.get("status") or self._active_ticket.get("status") or "open").lower()
            if status != str(self._active_ticket.get("status") or "open").lower():
                changed = True
            self._apply_ticket_status_ui(status)

            if new_staff_msgs:
                latest_staff = new_staff_msgs[-1]
                preview = str(latest_staff.get("content") or "").strip()
                if not preview and latest_staff.get("attachment_name"):
                    preview = f"Sent attachment: {latest_staff['attachment_name']}"
                if len(preview) > 140:
                    preview = preview[:137].rstrip() + "..."
                if not preview:
                    preview = "New reply from LowCore Support staff."

                if not self._is_chat_actively_viewed():
                    self._unread_staff_count += len(new_staff_msgs)
                    self.unread_count_changed.emit(self._unread_staff_count)
                    self.staff_reply_notification.emit(f"LowCore Support • Ticket #{tid}", preview)
                changed = True

            if changed:
                self._save_active_ticket_state()
                if status == "closed":
                    self._archive_ticket_to_history(mark_closed=True)

        def _on_err(err: str, _code: int) -> None:
            self._is_polling = False
            self._set_connection_status("")
            self.chat_conn_lbl.setText("Offline / retrying..." if not force_status else err)

        worker.succeeded.connect(_on_ok)
        worker.failed.connect(_on_err)
        self._track_and_start_worker(worker)

    def _on_start_new_ticket(self) -> None:
        if self._poll_timer.isActive():
            self._poll_timer.stop()
        if self._active_ticket is not None:
            self._archive_ticket_to_history(mark_closed=(str(self._active_ticket.get("status") or "").lower() == "closed"))
        self._active_ticket = None
        self._unread_staff_count = 0
        self.unread_count_changed.emit(0)
        self._remove_file_safe(self._active_ticket_file)
        self._show_history_page(False)
        self._start_bot_session()

    # ------------------------------------------------------------------ Previous Ticket Transcripts

    def _update_history_button_label(self) -> None:
        if not hasattr(self, "btn_history"):
            return
        cnt = len(self._history_tickets)
        if getattr(self, "view_stack", None) is not None and self.view_stack.currentIndex() == 1:
            self.btn_history.setText("Back to Chat")
        else:
            self.btn_history.setText(f"Previous Tickets ({cnt})" if cnt > 0 else "Previous Tickets")

    def _toggle_history_view(self) -> None:
        show = self.view_stack.currentIndex() == 0
        self._show_history_page(show)

    def _show_history_page(self, show: bool) -> None:
        if show:
            self._history_tickets = self._load_ticket_history()
            self._render_history_list()
            self.view_stack.setCurrentIndex(1)
        else:
            self.view_stack.setCurrentIndex(0)
            if self._tab_active:
                self.mark_staff_messages_read()
        self._update_history_button_label()

    def _render_history_list(self) -> None:
        while self.hist_list_lay.count() > 1:
            it = self.hist_list_lay.takeAt(0)
            if it.widget() is not None:
                it.widget().deleteLater()

        t = self._theme
        is_light = bool(t.get("is_light", False))
        ac = t.get("accent", "#10B981")
        text = t.get("text", "#F8FAFC")
        text_sub = t.get("text_sub", "#94A3B8")
        hairline = "rgba(15, 23, 42, 0.10)" if is_light else "rgba(255, 255, 255, 0.09)"
        card_bg = "rgba(15, 23, 42, 0.04)" if is_light else "rgba(255, 255, 255, 0.04)"

        if not self._history_tickets:
            empty_lbl = QLabel("No previous tickets yet.\nClosed or archived tickets will appear here automatically.")
            empty_lbl.setFont(_sfont(9, 500))
            empty_lbl.setWordWrap(True)
            empty_lbl.setStyleSheet(f"color: {text_sub}; background: transparent; padding: 12px;")
            self.hist_list_lay.insertWidget(0, empty_lbl)
            self._render_history_detail(None)
            return

        if not self._selected_history_id or not any(
            str(h.get("ticket_id") or "") == self._selected_history_id for h in self._history_tickets
        ):
            self._selected_history_id = str(self._history_tickets[0].get("ticket_id") or "")

        selected_entry: Optional[Dict[str, Any]] = None
        for idx, h in enumerate(self._history_tickets):
            tid = str(h.get("ticket_id") or "")
            is_sel = (tid == self._selected_history_id)
            if is_sel:
                selected_entry = h

            btn = QPushButton()
            btn.setFocusPolicy(Qt.FocusPolicy.NoFocus)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            bd = _rgba(ac, 0.55) if is_sel else hairline
            bg = _rgba(ac, 0.14) if is_sel else card_bg
            btn.setStyleSheet(
                f"QPushButton {{ background: {bg}; border: 1px solid {bd}; "
                f"border-radius: 12px; text-align: left; padding: 10px 12px; }}"
                f"QPushButton:hover {{ border-color: {_rgba(ac, 0.45)}; }}"
            )
            bl = QVBoxLayout(btn)
            bl.setContentsMargins(10, 8, 10, 8)
            bl.setSpacing(3)

            top_row = QHBoxLayout()
            t_lbl = QLabel(f"Ticket #{tid}")
            t_lbl.setFont(_sfont(10, 800))
            t_lbl.setStyleSheet(f"color: {text}; background: transparent; border: none;")
            top_row.addWidget(t_lbl, 1)

            st_txt = str(h.get("status") or "closed").upper()
            st_lbl = QLabel(st_txt)
            st_lbl.setFont(_sfont(7, 800))
            st_lbl.setStyleSheet(
                "color: #FCA5A5; background: rgba(239, 68, 68, 0.14); "
                "border: 1px solid rgba(239, 68, 68, 0.28); border-radius: 6px; padding: 1px 6px;"
            )
            top_row.addWidget(st_lbl)
            bl.addLayout(top_row)

            ts_raw = str(h.get("created_at") or "").replace("T", " ")[:16]
            mc_v = str(h.get("mc_version") or "—")
            ign = str(h.get("mc_username") or "Unknown")
            msg_cnt = len(h.get("messages") or [])
            sub_lbl = QLabel(f"{ign}  •  MC {mc_v}  •  {msg_cnt} msgs\n{ts_raw}")
            sub_lbl.setFont(_sfont(8, 500))
            sub_lbl.setStyleSheet(f"color: {text_sub}; background: transparent; border: none;")
            bl.addWidget(sub_lbl)

            btn.clicked.connect(lambda _chk=False, sel_id=tid: self._select_history_ticket(sel_id))
            self.hist_list_lay.insertWidget(idx, btn)

        self._render_history_detail(selected_entry)

    def _select_history_ticket(self, ticket_id: str) -> None:
        self._selected_history_id = str(ticket_id or "")
        self._render_history_list()

    def _render_history_detail(self, entry: Optional[Dict[str, Any]]) -> None:
        while self.hist_msgs_lay.count() > 1:
            it = self.hist_msgs_lay.takeAt(0)
            if it.widget() is not None:
                it.widget().deleteLater()

        t = self._theme
        is_light = bool(t.get("is_light", False))
        ac = t.get("accent", "#10B981")
        text = t.get("text", "#F8FAFC")
        text_sub = t.get("text_sub", "#94A3B8")

        if entry is None:
            self.hist_detail_title.setText("No Ticket Selected")
            self.hist_detail_meta.setText("")
            self.btn_copy_transcript.setEnabled(False)
            return

        tid = str(entry.get("ticket_id") or "—")
        ign = str(entry.get("mc_username") or "Unknown")
        mc_v = str(entry.get("mc_version") or "—")
        lc_v = str(entry.get("lowcore_version") or "—")
        specs = str(entry.get("system_specs") or "")
        opened = str(entry.get("created_at") or "").replace("T", " ")[:19]
        self.hist_detail_title.setText(f"Ticket #{tid}  •  {str(entry.get('status') or 'closed').upper()}")
        self.hist_detail_meta.setText(f"IGN: {ign}  •  MC {mc_v}  •  LowCore {lc_v}  •  Opened {opened}\n{specs}".strip())
        self.btn_copy_transcript.setEnabled(True)

        msgs = entry.get("messages") or []
        if not msgs:
            none_lbl = QLabel("No messages recorded for this ticket.")
            none_lbl.setFont(_sfont(9, 500))
            none_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
            self.hist_msgs_lay.insertWidget(0, none_lbl)
            return

        for idx, m in enumerate(msgs):
            if not isinstance(m, dict):
                continue
            sender = str(m.get("sender") or "staff").lower()
            who = "You" if sender == "user" else ("LowCore Support Bot" if sender == "bot" else "LowCore Staff")
            who_col = text if sender == "user" else (ac if sender == "bot" else "#60A5FA")
            ts_raw = str(m.get("created_at") or "").replace("T", " ")[:16]

            card = QFrame()
            bg = "rgba(15, 23, 42, 0.04)" if is_light else "rgba(255, 255, 255, 0.04)"
            bd = "rgba(15, 23, 42, 0.08)" if is_light else "rgba(255, 255, 255, 0.07)"
            card.setStyleSheet(f"QFrame {{ background: {bg}; border: 1px solid {bd}; border-radius: 10px; }}")
            cl = QVBoxLayout(card)
            cl.setContentsMargins(12, 8, 12, 8)
            cl.setSpacing(4)

            hdr = QHBoxLayout()
            wl = QLabel(who)
            wl.setFont(_sfont(8, 800))
            wl.setStyleSheet(f"color: {who_col}; background: transparent; border: none;")
            hdr.addWidget(wl)
            if ts_raw:
                tl = QLabel(ts_raw)
                tl.setFont(_sfont(7, 600))
                tl.setStyleSheet(f"color: {text_sub}; background: transparent; border: none;")
                hdr.addWidget(tl)
            hdr.addStretch(1)
            cl.addLayout(hdr)

            body_txt = str(m.get("content") or "").strip()
            if body_txt:
                bl = QLabel(body_txt)
                bl.setFont(_sfont(9, 500))
                bl.setWordWrap(True)
                bl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
                bl.setStyleSheet(f"color: {text}; background: transparent; border: none;")
                cl.addWidget(bl)

            att_name = str(m.get("attachment_name") or "").strip()
            if att_name:
                al = QLabel(f"Attachment: {att_name}")
                al.setFont(_sfont(8, 700))
                al.setStyleSheet(f"color: {ac}; background: transparent; border: none;")
                cl.addWidget(al)

            self.hist_msgs_lay.insertWidget(idx, card)

    def _copy_selected_transcript(self) -> None:
        entry = next(
            (h for h in self._history_tickets if str(h.get("ticket_id") or "") == self._selected_history_id),
            None,
        )
        if not entry:
            return
        lines = [
            f"LowCore Support Ticket #{entry.get('ticket_id', '')}",
            f"Status: {str(entry.get('status') or 'closed').upper()}",
            f"IGN: {entry.get('mc_username', 'Unknown')} | MC: {entry.get('mc_version', '—')} | LowCore: {entry.get('lowcore_version', '—')}",
            f"Specs: {entry.get('system_specs', '')}",
            f"Opened: {entry.get('created_at', '')}",
            "-" * 48,
        ]
        for m in entry.get("messages") or []:
            if not isinstance(m, dict):
                continue
            sender = str(m.get("sender") or "staff").lower()
            who = "You" if sender == "user" else ("LowCore Support Bot" if sender == "bot" else "LowCore Staff")
            ts = str(m.get("created_at") or "").replace("T", " ")[:19]
            txt = str(m.get("content") or "").strip()
            att = str(m.get("attachment_name") or "").strip()
            lines.append(f"[{ts}] {who}: {txt}")
            if att:
                lines.append(f"  Attachment: {att}")
        cb = QApplication.clipboard()
        if cb is not None:
            cb.setText("\n".join(lines))
        self.toast_requested.emit("Transcript copied to clipboard!")

    def _set_connection_status(self, msg: str) -> None:
        if not msg:
            self.status_chip.hide()
            self.status_chip.setText("")
            return
        ac = self._theme.get("accent", "#10B981")
        self.status_chip.setStyleSheet(
            f"background: {_rgba(ac, 0.14)}; color: {ac}; "
            f"border: 1px solid {_rgba(ac, 0.28)}; border-radius: 10px; padding: 0 12px;"
        )
        self.status_chip.setText(msg)
        self.status_chip.show()

    def _track_and_start_worker(self, w: QThread) -> None:
        self._workers.append(w)

        def _cleanup() -> None:
            try:
                if w in self._workers:
                    self._workers.remove(w)
            except ValueError:
                pass
            try:
                w.deleteLater()
            except Exception:
                pass

        w.finished.connect(_cleanup)
        w.start()

    def set_tab_active(self, active: bool) -> None:
        self._tab_active = bool(active)
        if self._tab_active:
            if self._active_ticket is not None:
                status = str(self._active_ticket.get("status") or "open").lower()
                if getattr(self, "view_stack", None) is None or self.view_stack.currentIndex() == 0:
                    self.mark_staff_messages_read()
                if status != "closed":
                    self._poll_messages(initial=True)
                    if not self._poll_timer.isActive():
                        self._poll_timer.start()
            else:
                self._update_cooldown_ui()
        else:
            if self._cooldown_timer.isActive():
                self._cooldown_timer.stop()

    def shutdown_workers(self) -> None:
        self._typing_seq += 1
        self._remove_typing_indicator()
        self._stop_scroll_anim()
        try:
            if self._poll_timer.isActive():
                self._poll_timer.stop()
            if self._cooldown_timer.isActive():
                self._cooldown_timer.stop()
        except Exception:
            pass
        for w in list(self._workers):
            try:
                if w.isRunning():
                    w.requestInterruption()
                    w.quit()
                    w.wait(400)
            except Exception:
                pass
        self._workers.clear()

    # ------------------------------------------------------------------ Theme & Language

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = dict(theme or {})
        t = self._theme
        is_light = bool(t.get("is_light", False))
        ac = t.get("accent", "#10B981")
        text = t.get("text", "#F8FAFC")
        text_sub = t.get("text_sub", "#94A3B8")
        input_bg = "rgba(15, 23, 42, 0.04)" if is_light else "rgba(13, 17, 23, 0.72)"

        card_bg = "rgba(255, 255, 255, 0.86)" if is_light else "rgba(18, 22, 31, 0.76)"
        sub_bg = "rgba(241, 245, 249, 0.85)" if is_light else "rgba(255, 255, 255, 0.04)"
        hairline = "rgba(15, 23, 42, 0.10)" if is_light else "rgba(255, 255, 255, 0.09)"
        pill_bg = "rgba(15, 23, 42, 0.05)" if is_light else "rgba(255, 255, 255, 0.06)"

        self.chat_hdr_card.setStyleSheet(
            f"QFrame#supportHeaderCard {{ background-color: {card_bg}; "
            f"border: 1px solid {hairline}; border-radius: 14px; }}"
        )
        self.chat_card.setStyleSheet(
            f"QFrame#supportChatCard {{ background-color: {card_bg}; "
            f"border: 1px solid {hairline}; border-radius: 16px; }}"
        )
        self.hist_detail_card.setStyleSheet(
            f"QFrame#supportHistDetailCard {{ background-color: {sub_bg}; "
            f"border: 1px solid {hairline}; border-radius: 14px; }}"
        )
        self.hist_title_lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.hist_sub_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.hist_detail_title.setStyleSheet(f"color: {text}; background: transparent;")
        self.hist_detail_meta.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.step5_card.setStyleSheet(
            f"QFrame#supportStep5Card {{ background-color: {sub_bg}; "
            f"border: 1px solid {hairline}; border-radius: 14px; }}"
        )
        for lc in (self.launcher_log_card, self.mc_log_card):
            lc.setStyleSheet(
                f"QFrame#supportLogCard {{ background-color: {pill_bg}; "
                f"border: 1px solid {hairline}; border-radius: 12px; }}"
            )
        self.cooldown_banner.setStyleSheet(
            "QFrame#supportCooldownBanner { background-color: rgba(245, 158, 11, 0.11); "
            "border: 1px solid rgba(245, 158, 11, 0.28); border-radius: 12px; }"
        )
        self.solved_banner.setStyleSheet(
            f"QFrame#supportSolvedBanner {{ background-color: {_rgba(ac, 0.12)}; "
            f"border: 1px solid {_rgba(ac, 0.28)}; border-radius: 12px; }}"
        )
        self.closed_banner.setStyleSheet(
            "QFrame#supportClosedBanner { background-color: rgba(239, 68, 68, 0.10); "
            "border: 1px solid rgba(239, 68, 68, 0.26); border-radius: 12px; }"
        )
        disc_bg = "rgba(15, 23, 42, 0.04)" if is_light else "rgba(255, 255, 255, 0.04)"
        self.disclaimer_banner.setStyleSheet(
            f"QFrame#supportDisclaimerBanner {{ background-color: {disc_bg}; "
            f"border: 1px solid {hairline}; border-radius: 11px; }}"
        )
        self.disclaimer_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.attach_chip.setStyleSheet(
            f"QFrame#supportAttachChip {{ background-color: {pill_bg}; "
            f"border: 1px solid {hairline}; border-radius: 10px; }}"
        )
        self.reply_in.setStyleSheet(
            f"QLineEdit#supportReplyInput {{ background-color: {input_bg}; border: 1px solid {hairline}; "
            f"border-radius: 12px; padding: 0 14px; color: {text}; }}"
            f"QLineEdit#supportReplyInput:focus {{ border-color: {_rgba(ac, 0.60)}; }}"
        )

        self.title_lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.subtitle_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.cooldown_lbl.setStyleSheet("color: #FDE68A; background: transparent;")
        self.solved_lbl.setStyleSheet(f"color: {ac}; background: transparent;")
        self.chat_ticket_lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.chat_conn_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.closed_lbl.setStyleSheet("color: #FCA5A5; background: transparent;")
        self.attach_chip_lbl.setStyleSheet(f"color: {ac}; background: transparent;")
        self.s5_title_lbl.setStyleSheet(f"color: {text}; background: transparent;")
        self.s5_summary_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.s5_note_lbl.setStyleSheet(f"color: {text_sub}; background: transparent;")
        self.launcher_log_badge.setStyleSheet(f"color: {ac if self._found_launcher_log else text_sub}; background: transparent;")
        self.mc_log_badge.setStyleSheet(f"color: {ac if self._found_mc_log else text_sub}; background: transparent;")
        self.chat_info_pill.setStyleSheet(
            f"background: {pill_bg}; color: {text_sub}; border: 1px solid {hairline}; border-radius: 8px; padding: 3px 10px;"
        )

        self.hdr_mage_avatar.setPixmap(self._get_mage_avatar())
        if self._icon_fn is not None:
            self.email_btn.setIcon(QIcon(self._icon_fn("mail", text, 15)))
            self.cooldown_ico.setPixmap(self._icon_fn("clock", "#F59E0B", 16))
            self.disclaimer_ico.setPixmap(self._icon_fn("shield", ac, 15))
        self.launcher_log_toggle.set_theme(t)
        self.mc_log_toggle.set_theme(t)

        for sb in self._smooth_buttons:
            sb.set_theme(t)
        for qb in self._quick_buttons:
            qb.set_theme(t)

        if self._active_ticket is not None:
            self._apply_ticket_status_ui(str(self._active_ticket.get("status") or "open"))
        else:
            self.chat_state_pill.setStyleSheet(
                f"background: {_rgba(ac, 0.16)}; color: {ac}; "
                f"border: 1px solid {_rgba(ac, 0.30)}; border-radius: 8px; padding: 0 10px;"
            )
            self._re_render_current_step_pills()

        self._rebuild_message_bubbles(animate_scroll=False)
        if getattr(self, "view_stack", None) is not None and self.view_stack.currentIndex() == 1:
            self._render_history_list()

    def apply_language(self) -> None:
        pass

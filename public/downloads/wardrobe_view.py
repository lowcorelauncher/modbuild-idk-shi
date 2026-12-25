"""
LowCore Wardrobe — In-Launcher 3D & 2D Minecraft Skins & Capes Studio (PyQt6)

Features:
- Interactive 3D Minecraft character + 3D cape viewer by default (drag 360°, smooth Front/Back
  camera glide, outer hat/jacket/sleeve/pants 3D layers, directional lighting), with an instant
  3D / 2D toggle pill right at the top-right corner of the skin preview stage.
- Instant disk cache (~/.lowcorelauncher/wardrobe_cache/<account>/) + startup background pre-warm
  so opening Wardrobe displays your real Minecraft skin & capes immediately with zero Steve flash.
- AnimatedEquipButton with smooth hover glow, equipping pulse, and equipped checkmark transition,
  with scoped QSS so buttons are always razor-sharp and never hidden by parent frame styles.
- Change & upload your Minecraft skin directly from the launcher via Mojang API without ever
  opening minecraft.net, with automatic Microsoft token refresh.
- Import any player's skin by Minecraft username + Local Saved Skins Library.
- Equip/Hide official Mojang unlocked capes AND Custom LowCore Designer/Uploaded Capes.
"""

from __future__ import annotations

import base64
from collections import OrderedDict
from functools import lru_cache
import json
import math
import os
import re
import shutil
import struct
import time
import uuid
from typing import Any, Callable, Dict, List, Optional, Tuple

import requests
from PyQt6.QtCore import (
    QBuffer,
    QEasingCurve,
    QIODevice,
    QPoint,
    QPointF,
    QRect,
    QRectF,
    QSize,
    Qt,
    QThread,
    QTimer,
    QVariantAnimation,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QColor,
    QFont,
    QIcon,
    QImage,
    QImageReader,
    QLinearGradient,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
    QPolygonF,
    QRadialGradient,
    QTransform,
)
from PyQt6.QtWidgets import (
    QDialog,
    QFileDialog,
    QFrame,
    QGridLayout,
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

from core.auth_service import AuthService
from ui.shell_overlays import AnimatedDropdown, AnimatedToggleSwitch
try:
    from core.license import LicenseManager
except Exception:
    LicenseManager = None
try:
    from core.i18n import I18n
except Exception:
    I18n = None


def _wt(key: str, fallback: str) -> str:
    if I18n is not None:
        try:
            val = I18n.t(key)
            if val and val != key:
                return val
        except Exception:
            pass
    return fallback


def _bt(text: str) -> str:
    return str(text).replace("&", "&&")


MOJANG_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"
MOJANG_SKINS_URL = "https://api.minecraftservices.com/minecraft/profile/skins"
MOJANG_CAPE_URL = "https://api.minecraftservices.com/minecraft/profile/capes/active"


def _wardrobe_dir() -> str:
    d = os.path.join(os.path.expanduser("~"), ".lowcorelauncher", "wardrobe")
    os.makedirs(os.path.join(d, "skins"), exist_ok=True)
    os.makedirs(os.path.join(d, "capes"), exist_ok=True)
    os.makedirs(os.path.join(d, "presets"), exist_ok=True)
    return d


def _wardrobe_presets_dir() -> str:
    d = os.path.join(os.path.expanduser("~"), ".lowcorelauncher", "wardrobe", "presets")
    os.makedirs(d, exist_ok=True)
    return d


def _wardrobe_presets_manifest() -> str:
    return os.path.join(_wardrobe_presets_dir(), "presets.json")


def _sanitize_preset_name(raw: str, fallback: str = "My Look") -> str:
    cleaned = re.sub(r"\s+", " ", str(raw or "").strip())
    if len(cleaned) > 40:
        cleaned = cleaned[:40].strip()
    return cleaned or fallback


def _load_wardrobe_presets() -> List[Dict[str, Any]]:
    fp = _wardrobe_presets_manifest()
    if not os.path.isfile(fp):
        return []
    try:
        with open(fp, "r", encoding="utf-8") as f:
            data = json.load(f)
        if isinstance(data, list):
            return [x for x in data if isinstance(x, dict)]
    except Exception:
        pass
    return []


def _save_wardrobe_presets(presets: List[Dict[str, Any]]) -> None:
    d = _wardrobe_presets_dir()
    fp = os.path.join(d, "presets.json")
    tmp = os.path.join(d, "presets.json.tmp")
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(presets, f, indent=2)
    os.replace(tmp, fp)


class _PresetNameDialog(QDialog):
    """Compact themed modal dialog for naming or renaming a Wardrobe preset."""

    def __init__(
        self,
        title: str,
        prompt: str,
        default_name: str,
        theme: Dict[str, Any],
        confirm_label: str = "Save Preset",
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.setWindowTitle(title)
        self.setModal(True)
        self.setMinimumWidth(360)
        t = dict(theme or {})
        ac = str(t.get("accent", "#10B981"))
        ink = str(t.get("accent_text") or _contrast_ink(ac))
        bg = str(t.get("card_bg", "#111827"))
        border = str(t.get("border", "#243041"))
        text_col = str(t.get("text", "#F8FAFC"))
        sub_col = str(t.get("text_sub", "#94A3B8"))
        inp_bg = str(t.get("input_bg", "#0B111B"))
        pill_bg = str(t.get("pill_bg", "#1E293B"))

        self.setStyleSheet(
            f"QDialog {{ background: {bg}; border: 1px solid {border}; border-radius: 12px; }}"
            f"QLabel {{ color: {text_col}; background: transparent; }}"
            f"QLineEdit {{ background: {inp_bg}; color: {text_col}; border: 1.5px solid {_rgba_str(ac, 0.7)}; "
            f"border-radius: 8px; padding: 8px 11px; }}"
            f"QPushButton#dlgSave {{ background: {ac}; color: {ink}; border: none; border-radius: 8px; "
            f"padding: 7px 16px; font-weight: 800; }}"
            f"QPushButton#dlgCancel {{ background: {pill_bg}; color: {text_col}; border: 1px solid {border}; "
            f"border-radius: 8px; padding: 7px 14px; font-weight: 700; }}"
        )

        lay = QVBoxLayout(self)
        lay.setContentsMargins(18, 16, 18, 16)
        lay.setSpacing(10)

        hdr = QLabel(title)
        hdr.setFont(_wfont(11, 800))
        lay.addWidget(hdr)

        sub = QLabel(prompt)
        sub.setWordWrap(True)
        sub.setFont(_wfont(8, 500))
        sub.setStyleSheet(f"color: {sub_col}; background: transparent;")
        lay.addWidget(sub)

        self.name_edit = QLineEdit(default_name)
        self.name_edit.setMaxLength(40)
        self.name_edit.setPlaceholderText("Enter a preset name...")
        self.name_edit.selectAll()
        self.name_edit.returnPressed.connect(self.accept)
        lay.addWidget(self.name_edit)

        btn_row = QHBoxLayout()
        btn_row.setSpacing(8)
        btn_row.addStretch()
        cancel_btn = QPushButton("Cancel")
        cancel_btn.setObjectName("dlgCancel")
        cancel_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        cancel_btn.clicked.connect(self.reject)
        save_btn = QPushButton(confirm_label)
        save_btn.setObjectName("dlgSave")
        save_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        save_btn.setDefault(True)
        save_btn.clicked.connect(self.accept)
        btn_row.addWidget(cancel_btn)
        btn_row.addWidget(save_btn)
        lay.addLayout(btn_row)

    def preset_name(self, fallback: str = "My Look") -> str:
        return _sanitize_preset_name(self.name_edit.text(), fallback)


def _account_cache_dir(account: Optional[Dict[str, Any]]) -> str:
    raw_id = ""
    if isinstance(account, dict):
        raw_id = str(account.get("id") or account.get("name") or "default").strip()
    safe = re.sub(r"[^A-Za-z0-9._-]", "_", raw_id) or "default"
    d = os.path.join(os.path.expanduser("~"), ".lowcorelauncher", "wardrobe_cache", safe)
    os.makedirs(d, exist_ok=True)
    return d


_VALID_SKIN_DIMS = {(64, 32), (64, 64), (128, 64), (128, 128)}


def _is_valid_mc_skin_image(img: Optional[QImage]) -> bool:
    return (
        img is not None
        and not img.isNull()
        and (img.width(), img.height()) in _VALID_SKIN_DIMS
    )


def _quad_to_quad(src_poly: QPolygonF, dst_poly: QPolygonF) -> Optional[QTransform]:
    """PyQt6-safe QTransform.quadToQuad with strict convexity & projective singularity guards."""
    if len(src_poly) != 4 or len(dst_poly) != 4:
        return None
    pts = [dst_poly[i] for i in range(4)]
    for pt in pts:
        if not (math.isfinite(pt.x()) and math.isfinite(pt.y())):
            return None

    # Enforce strict 2D convexity (same winding sign at all 4 corners) & minimum edge/area
    p0, p1, p2, p3 = pts
    corners = (p0, p1, p2, p3)
    cross_signs = 0
    for idx in range(4):
        a = corners[idx]
        b = corners[(idx + 1) % 4]
        c = corners[(idx + 2) % 4]
        ex, ey = b.x() - a.x(), b.y() - a.y()
        if (ex * ex + ey * ey) < 0.36:
            return None
        cr = ex * (c.y() - b.y()) - ey * (c.x() - b.x())
        if abs(cr) < 1.5:
            return None
        sgn = 1 if cr > 0.0 else -1
        if cross_signs == 0:
            cross_signs = sgn
        elif sgn != cross_signs:
            return None

    dst_rect = dst_poly.boundingRect()
    if dst_rect.width() > 2400.0 or dst_rect.height() > 2400.0:
        return None

    xform: Optional[QTransform] = None
    try:
        res = QTransform.quadToQuad(src_poly, dst_poly)
        if isinstance(res, tuple):
            ok, cand = res
            xform = cand if ok else None
        elif isinstance(res, QTransform):
            xform = res
    except TypeError:
        cand = QTransform()
        try:
            if QTransform.quadToQuad(src_poly, dst_poly, cand):
                xform = cand
        except Exception:
            return None
    except Exception:
        return None

    if xform is None:
        return None

    # Guard against projective horizon line slicing inside src_poly (causes giant screen-wide wedge bursts!)
    if hasattr(xform, "m13") and hasattr(xform, "m23") and hasattr(xform, "m33"):
        m13 = float(xform.m13())
        m23 = float(xform.m23())
        m33 = float(xform.m33())
        ws = [m13 * src_poly[i].x() + m23 * src_poly[i].y() + m33 for i in range(4)]
        if not (all(w > 1e-4 for w in ws) or all(w < -1e-4 for w in ws)):
            return None
        abs_ws = [abs(w) for w in ws]
        if max(abs_ws) / min(abs_ws) > 6.0:
            return None

    return xform


@lru_cache(maxsize=1)
def _default_steve_skin_png_bytes() -> bytes:
    """Builds a crisp 64x64 classic Steve skin PNG in memory for offline/cracked fallback preview."""
    img = QImage(64, 64, QImage.Format.Format_ARGB32)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)

    hair = QColor("#2A1C14")
    skin = QColor("#B98563")
    skin_dark = QColor("#A56D4D")
    eye_w = QColor("#FFFFFF")
    eye_b = QColor("#2C397E")
    mouth = QColor("#5D3924")
    shirt = QColor("#00A8A8")
    shirt_dark = QColor("#008C8C")
    pants = QColor("#2C397E")
    pants_dark = QColor("#222C63")
    shoe = QColor("#4B5563")

    # Head base + faces
    p.fillRect(8, 0, 8, 8, hair)      # top
    p.fillRect(16, 0, 8, 8, skin)     # bottom
    p.fillRect(0, 8, 8, 8, skin)      # right
    p.fillRect(0, 8, 8, 2, hair)
    p.fillRect(16, 8, 8, 8, skin)     # left
    p.fillRect(16, 8, 8, 2, hair)
    p.fillRect(24, 8, 8, 8, hair)     # back
    p.fillRect(8, 8, 8, 8, skin)      # front
    p.fillRect(8, 8, 8, 2, hair)
    p.fillRect(8, 10, 1, 1, hair)
    p.fillRect(15, 10, 1, 1, hair)
    p.fillRect(9, 12, 1, 1, eye_w)
    p.fillRect(10, 12, 1, 1, eye_b)
    p.fillRect(13, 12, 1, 1, eye_b)
    p.fillRect(14, 12, 1, 1, eye_w)
    p.fillRect(11, 13, 2, 1, skin_dark)
    p.fillRect(10, 14, 4, 1, mouth)
    p.fillRect(11, 15, 2, 1, hair)

    # Torso (16,16)
    p.fillRect(20, 16, 8, 4, shirt)
    p.fillRect(28, 16, 8, 4, shirt_dark)
    p.fillRect(16, 20, 24, 12, shirt)
    p.fillRect(22, 20, 4, 1, skin)
    p.fillRect(23, 21, 2, 1, skin_dark)
    p.fillRect(20, 30, 8, 2, shirt_dark)

    # Right Arm (40,16) & Left Arm (32,48)
    for ax, ay in ((40, 16), (32, 48)):
        p.fillRect(ax + 4, ay, 4, 4, shirt)
        p.fillRect(ax + 8, ay, 4, 4, skin)
        p.fillRect(ax, ay + 4, 16, 4, shirt)
        p.fillRect(ax, ay + 8, 16, 8, skin)

    # Right Leg (0,16) & Left Leg (16,48)
    for lx, ly in ((0, 16), (16, 48)):
        p.fillRect(lx + 4, ly, 4, 4, pants)
        p.fillRect(lx + 8, ly, 4, 4, shoe)
        p.fillRect(lx, ly + 4, 16, 10, pants)
        p.fillRect(lx + 8, ly + 4, 4, 10, pants_dark)
        p.fillRect(lx, ly + 14, 16, 2, shoe)

    p.end()
    buf = QBuffer()
    buf.open(QIODevice.OpenModeFlag.WriteOnly)
    img.save(buf, "PNG")
    return bytes(buf.data())


def _load_disk_wardrobe_cache(account: Optional[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    if not isinstance(account, dict):
        return None
    cdir = _account_cache_dir(account)
    skin_fp = os.path.join(cdir, "skin.png")
    meta_fp = os.path.join(cdir, "meta.json")
    if not os.path.isfile(skin_fp):
        return None
    try:
        with open(skin_fp, "rb") as f:
            skin_bytes = f.read()
        test_img = QImage.fromData(skin_bytes)
        if test_img.isNull():
            return None
        meta: Dict[str, Any] = {}
        if os.path.isfile(meta_fp):
            with open(meta_fp, "r", encoding="utf-8") as f:
                meta = json.load(f)
        capes = list(meta.get("capes") or [])
        cape_textures: Dict[str, bytes] = {}
        active_cape_bytes = b""
        for cape in capes:
            cid = str(cape.get("id") or "")
            if not cid:
                continue
            cfp = os.path.join(cdir, f"cape_{re.sub(r'[^A-Za-z0-9_-]', '_', cid)}.png")
            if os.path.isfile(cfp):
                with open(cfp, "rb") as cf:
                    raw = cf.read()
                cape_textures[cid] = raw
                if cape.get("state") == "ACTIVE":
                    active_cape_bytes = raw
        return {
            "variant": str(meta.get("variant") or "classic").lower(),
            "skin_bytes": skin_bytes,
            "capes": capes,
            "cape_textures": cape_textures,
            "active_cape_bytes": active_cape_bytes,
            "custom_local_skin": bool(meta.get("custom_local_skin", False)),
            "from_cache": True,
        }
    except Exception:
        return None


def _save_disk_wardrobe_cache(account: Optional[Dict[str, Any]], data: Dict[str, Any]) -> None:
    if not isinstance(account, dict):
        return
    try:
        cdir = _account_cache_dir(account)
        sb = data.get("skin_bytes") or b""
        if sb:
            with open(os.path.join(cdir, "skin.png"), "wb") as f:
                f.write(sb)
        capes = list(data.get("capes") or [])
        cape_textures: Dict[str, bytes] = dict(data.get("cape_textures") or {})
        for cid, raw in cape_textures.items():
            if raw:
                cfp = os.path.join(cdir, f"cape_{re.sub(r'[^A-Za-z0-9_-]', '_', str(cid))}.png")
                with open(cfp, "wb") as cf:
                    cf.write(raw)
        meta: Dict[str, Any] = {
            "variant": str(data.get("variant") or "classic").lower(),
            "capes": capes,
            "cached_at": time.time(),
        }
        if "custom_local_skin" in data:
            meta["custom_local_skin"] = bool(data.get("custom_local_skin"))
        with open(os.path.join(cdir, "meta.json"), "w", encoding="utf-8") as f:
            json.dump(meta, f)
    except Exception:
        pass



@lru_cache(maxsize=64)
def _wfont(pt: int, wt: int = 500) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Arial", "Noto Sans"])
    f.setStyleHint(QFont.StyleHint.SansSerif)
    f.setPointSize(pt)
    f.setWeight(QFont.Weight(wt))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    return f


def _hex_col(h: str, a: int = 255) -> QColor:
    c = QColor(h)
    if not c.isValid():
        c = QColor("#10B981")
    c.setAlpha(max(0, min(255, a)))
    return c


def _rgba_str(h: str, a: float) -> str:
    c = _hex_col(h)
    return f"rgba({c.red()}, {c.green()}, {c.blue()}, {a:.3f})"


def _contrast_ink(h: str) -> str:
    c = _hex_col(h)
    return "#06110E" if (0.299 * c.red() + 0.587 * c.green() + 0.114 * c.blue()) >= 148 else "#F8FAFC"


# ---------------------------------------------------------------------------
# Built-in LowCore Designer Cape Generator (64x32 Standard Minecraft Cape PNG)
# ---------------------------------------------------------------------------

CAPE_PRESETS: List[Tuple[str, str, str, str]] = [
    ("obsidian_emerald", "Obsidian Emerald", "#090F14", "#10B981"),
    ("crimson_core", "Crimson Core", "#16090C", "#E11D48"),
    ("royal_gold", "Royal Gold", "#141008", "#F59E0B"),
    ("void_cyan", "Void Cyan", "#08121B", "#06B6D4"),
    ("amethyst_pulse", "Amethyst Pulse", "#120B1F", "#A855F7"),
]

PRO_ANIMATED_CAPE_PRESETS: List[Tuple[str, str, str]] = [
    ("pro_crimson_pulse", "Crimson Pulse (GIF)", "#E11D48"),
    ("pro_solar_crown", "Solar Crown (GIF)", "#F59E0B"),
    ("pro_cyber_matrix", "Cyber Matrix (GIF)", "#10B981"),
    ("pro_chroma_shimmer", "Chroma Shimmer (GIF)", "#A855F7"),
]


def _lzw_encode_gif(pixels: bytes, min_code_size: int = 4) -> bytes:
    """Standard variable-bit-width GIF LZW encoder with zero external dependencies."""
    clear_code = 1 << min_code_size
    eoi_code = clear_code + 1
    out = bytearray()
    bit_buf = 0
    bit_cnt = 0

    def emit(code: int, size: int) -> None:
        nonlocal bit_buf, bit_cnt
        bit_buf |= code << bit_cnt
        bit_cnt += size
        while bit_cnt >= 8:
            out.append(bit_buf & 0xFF)
            bit_buf >>= 8
            bit_cnt -= 8

    code_size = min_code_size + 1
    next_code = eoi_code + 1
    table: Dict[bytes, int] = {bytes([i]): i for i in range(clear_code)}
    emit(clear_code, code_size)

    buf = b""
    for b in pixels:
        nb = buf + bytes([b])
        if nb in table:
            buf = nb
        else:
            emit(table[buf], code_size)
            if next_code < 4096:
                table[nb] = next_code
                if next_code == (1 << code_size) and code_size < 12:
                    code_size += 1
                next_code += 1
            else:
                emit(clear_code, code_size)
                table = {bytes([i]): i for i in range(clear_code)}
                code_size = min_code_size + 1
                next_code = eoi_code + 1
            buf = bytes([b])

    if buf:
        emit(table[buf], code_size)
    emit(eoi_code, code_size)
    if bit_cnt > 0:
        out.append(bit_buf & 0xFF)
    return bytes(out)


def _encode_gif89a_frames(
    width: int,
    height: int,
    palette_rgb: List[Tuple[int, int, int]],
    frames_indices: List[bytes],
    delay_cs: int = 9,
) -> bytes:
    """Encode 64x32 indexed frames (16 colors, index 0 = transparent) into a looping GIF89a."""
    pal = list(palette_rgb[:16])
    while len(pal) < 16:
        pal.append((0, 0, 0))

    chunks = [bytearray(b"GIF89a")]
    # Logical Screen Descriptor: 16-color GCT (packed = 0xF3 -> GCT=1, 8-bit res, size=3)
    chunks.append(struct.pack("<HHBBB", width, height, 0xF3, 0, 0))
    gct = bytearray()
    for r, g, b in pal:
        gct.extend((r & 0xFF, g & 0xFF, b & 0xFF))
    chunks.append(gct)
    # Netscape 2.0 infinite loop application extension
    chunks.append(b"\x21\xFF\x0BNETSCAPE2.0\x03\x01\x00\x00\x00")

    for frame_px in frames_indices:
        # Graphic Control Extension: disposal=2 (restore background), transparent flag=1, index=0
        chunks.append(struct.pack("<BBBBHBB", 0x21, 0xF9, 4, 0x09, delay_cs, 0, 0))
        chunks.append(struct.pack("<BHHHHB", 0x2C, 0, 0, width, height, 0x00))
        chunks.append(b"\x04")  # LZW minimum code size = 4 (for 16 colors)
        lzw = _lzw_encode_gif(frame_px, 4)
        for pos in range(0, len(lzw), 255):
            blk = lzw[pos:pos + 255]
            chunks.append(bytes([len(blk)]) + blk)
        chunks.append(b"\x00")

    chunks.append(b"\x3B")
    return b"".join(chunks)


def generate_pro_animated_cape_gif(key: str, accent_hex: str) -> bytes:
    """Generate a 12-frame 64x32 animated Minecraft cape GIF using pure stdlib."""
    w, h = 64, 32
    chevron = {
        (2, 4), (7, 4),
        (2, 5), (3, 5), (6, 5), (7, 5),
        (3, 6), (4, 6), (5, 6), (6, 6),
        (4, 7), (5, 7),
        (4, 8), (5, 8),
        (3, 10), (6, 10),
        (4, 11), (5, 11),
    }

    if key == "pro_chroma_shimmer":
        palette = [
            (0, 0, 0),        # 0 transparent
            (11, 13, 22),     # 1 dark base
            (28, 33, 52),     # 2 trim
            (244, 63, 94),    # 3 rose
            (245, 158, 11),   # 4 amber
            (16, 185, 129),   # 5 emerald
            (6, 182, 212),    # 6 cyan
            (139, 92, 246),   # 7 violet
            (236, 72, 153),   # 8 pink
            (255, 255, 255),  # 9 specular
            (253, 224, 71),   # 10 crown gold
        ]
    else:
        ac = _hex_col(accent_hex)
        r0, g0, b0 = ac.red(), ac.green(), ac.blue()
        palette = [
            (0, 0, 0),  # 0 transparent
            (max(8, r0 // 16), max(8, g0 // 16), max(12, b0 // 16)),       # 1 deep base
            (max(24, r0 // 5), max(24, g0 // 5), max(30, b0 // 5)),        # 2 border trim
            (max(30, r0 // 3), max(30, g0 // 3), max(36, b0 // 3)),        # 3 dim accent
            (int(r0 * 0.68), int(g0 * 0.68), int(b0 * 0.68)),              # 4 mid accent
            (r0, g0, b0),                                                  # 5 core accent
            (min(255, r0 + 55), min(255, g0 + 55), min(255, b0 + 55)),     # 6 bright pulse
            (min(255, r0 + 110), min(255, g0 + 110), min(255, b0 + 110)),  # 7 peak glow
            (255, 240, 210),                                               # 8 spark white
        ]

    n_frames = 12
    frames: List[bytes] = []
    for f in range(n_frames):
        grid = bytearray(w * h)

        def put(px: int, py: int, idx: int) -> None:
            if 0 <= px < w and 0 <= py < h:
                grid[py * w + px] = idx

        # Standard cape top/left/right seam edges
        for x in range(1, 11):
            put(x, 0, 2)
        for y in range(1, 17):
            put(0, y, 2)
            put(11, y, 2)

        for ox in (1, 12):
            for ly in range(16):
                for lx in range(10):
                    border = (ly == 0 or lx == 0 or lx == 9)
                    col_idx = 2 if border else 1

                    if key == "pro_chroma_shimmer":
                        band = (lx + ly * 2 + f * 2) % 12
                        rainbow = 3 + (band // 2) % 6
                        if ly == 15:
                            col_idx = rainbow
                        elif (lx, ly) in chevron:
                            col_idx = 9 if ((ly + f) % 6 == 0) else 10
                        elif not border and ((lx + ly + f) % 5 == 0):
                            col_idx = rainbow
                    elif key == "pro_cyber_matrix":
                        wave = (ly - f) % 8
                        if ly == 15:
                            col_idx = 6 if (lx + f) % 3 == 0 else 5
                        elif (lx, ly) in chevron:
                            col_idx = 8 if abs(ly - 4 - (f % 8)) <= 1 else 6
                        elif not border and wave == 0 and (lx % 2 == (f % 2)):
                            col_idx = 5 if ox == 1 else 4
                        elif not border and wave == 1 and ((lx + 1) % 3 == 0):
                            col_idx = 3
                    elif key == "pro_solar_crown":
                        shimmer = (lx + ly - f) % 10
                        if ly == 15:
                            col_idx = 7 if (f % 4 == lx % 4) else 5
                        elif (lx, ly) in chevron:
                            col_idx = 8 if ((ly + f) % 5 == 0) else 7
                        elif not border and ly in (1, 2) and lx in (2, 4, 5, 7):
                            col_idx = 6 if (f % 3 == 0) else 5
                        elif not border and shimmer == 0:
                            col_idx = 4
                    else:
                        # Crimson Pulse
                        pulse_y = (f * 16) // n_frames
                        dist = min(abs(ly - pulse_y), 16 - abs(ly - pulse_y))
                        if ly == 15:
                            col_idx = 6 if (f % 2 == 0) else 5
                        elif (lx, ly) in chevron:
                            col_idx = 8 if dist <= 1 else (7 if dist <= 2 else 5)
                        elif not border and dist == 0:
                            col_idx = 4
                        elif not border and dist == 1:
                            col_idx = 3

                    put(ox + lx, 1 + ly, col_idx)
        frames.append(bytes(grid))

    return _encode_gif89a_frames(w, h, palette, frames, delay_cs=9)


def generate_preset_cape_image(key: str, bg_hex: str, accent_hex: str) -> QImage:
    """Create a crisp 64x32 Minecraft cape texture with a clean LowCore chevron emblem."""
    img = QImage(64, 32, QImage.Format.Format_ARGB32)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)
    bg = QColor(bg_hex)
    ac = QColor(accent_hex)
    ac_hi = ac.lighter(130)
    trim = QColor(bg).lighter(145)

    for ox in (1, 12):
        p.fillRect(ox, 1, 10, 16, bg)
        p.fillRect(ox, 1, 10, 1, trim)
        p.fillRect(ox, 16, 10, 1, ac)
        p.fillRect(ox, 1, 1, 16, trim)
        p.fillRect(ox + 9, 1, 1, 16, trim)
        p.fillRect(ox + 1, 14, 8, 2, ac.darker(155))
        if ox == 1:
            pixels = [
                (2, 4), (7, 4),
                (2, 5), (3, 5), (6, 5), (7, 5),
                (3, 6), (4, 6), (5, 6), (6, 6),
                (4, 7), (5, 7),
                (4, 8), (5, 8),
                (3, 10), (6, 10),
                (4, 11), (5, 11),
            ]
            for px, py in pixels:
                p.fillRect(ox + px, 1 + py, 1, 1, ac_hi if py <= 6 else ac)
    p.fillRect(1, 0, 10, 1, trim)
    p.fillRect(0, 1, 1, 16, trim)
    p.fillRect(11, 1, 1, 16, trim)
    p.end()
    return img


def ensure_default_cape_presets() -> List[Dict[str, Any]]:
    capes_dir = os.path.join(_wardrobe_dir(), "capes")
    os.makedirs(capes_dir, exist_ok=True)
    # Remove any legacy auto-generated preset_*.png / preset_*.gif files so only user-uploaded custom capes appear
    try:
        for fn in os.listdir(capes_dir):
            if fn.lower().startswith("preset_") and fn.lower().endswith((".png", ".gif")):
                try:
                    os.remove(os.path.join(capes_dir, fn))
                except OSError:
                    pass
    except OSError:
        pass
    return []


# ---------------------------------------------------------------------------
# Background Network Workers for Mojang Skins & Capes API
# ---------------------------------------------------------------------------

def _ensure_fresh_ms_token(account: Dict[str, Any]) -> Tuple[str, Optional[Dict[str, Any]]]:
    token = str(account.get("access_token") or "")
    ref = str(account.get("refresh_token") or "")
    if token:
        return token, None
    if ref:
        refreshed = AuthService.refresh_microsoft_token(ref)
        if refreshed and refreshed.get("access_token"):
            updated = dict(account)
            updated.update(refreshed)
            return str(updated["access_token"]), updated
    return "", None


def _fetch_elyby_skin(username: str) -> Optional[Tuple[bytes, str]]:
    """Fetch skin PNG bytes + ('slim'|'classic') variant from Ely.by Skin System."""
    uname = (username or "").strip()
    if not re.match(r"^[A-Za-z0-9_]{3,16}$", uname):
        return None
    tex_url = ""
    variant = "classic"
    try:
        tr = requests.get(f"https://skinsystem.ely.by/textures/{uname}", timeout=7)
        if tr.status_code == 200:
            data = tr.json()
            if isinstance(data, dict) and isinstance(data.get("SKIN"), dict):
                skin_info = data["SKIN"]
                cand = str(skin_info.get("url") or "").strip()
                if cand.startswith("http://skinsystem.ely.by/") or cand.startswith("https://skinsystem.ely.by/"):
                    tex_url = "https://" + cand[7:] if cand.startswith("http://") else cand
                meta = skin_info.get("metadata") or {}
                if isinstance(meta, dict) and str(meta.get("model", "")).lower() == "slim":
                    variant = "slim"
    except Exception:
        pass

    if not tex_url:
        tex_url = f"https://skinsystem.ely.by/skins/{uname}.png"

    try:
        sr = requests.get(tex_url, timeout=8)
        if sr.status_code == 200 and 64 <= len(sr.content) <= 4 * 1024 * 1024:
            if sr.content.startswith(b"\x89PNG\r\n\x1a\n"):
                return (sr.content, variant)
    except Exception:
        pass
    return None


def _fetch_profile_blocking(account: Dict[str, Any]) -> Dict[str, Any]:
    acct = dict(account)
    atype = acct.get("type", "offline")
    result: Dict[str, Any] = {
        "variant": "classic",
        "skin_bytes": b"",
        "capes": [],
        "cape_textures": {},
        "active_cape_bytes": b"",
        "refreshed_account": None,
    }

    if atype in ("ms", "microsoft"):
        token, refreshed = _ensure_fresh_ms_token(acct)
        if refreshed:
            result["refreshed_account"] = refreshed
        if token:
            r = requests.get(
                MOJANG_PROFILE_URL,
                headers={"Authorization": f"Bearer {token}"},
                timeout=10,
            )
            if r.status_code == 401 and acct.get("refresh_token"):
                ref_data = AuthService.refresh_microsoft_token(acct["refresh_token"])
                if ref_data and ref_data.get("access_token"):
                    acct.update(ref_data)
                    result["refreshed_account"] = acct
                    token = acct["access_token"]
                    r = requests.get(
                        MOJANG_PROFILE_URL,
                        headers={"Authorization": f"Bearer {token}"},
                        timeout=10,
                    )
            if r.status_code == 200:
                data = r.json()
                skins = data.get("skins") or []
                active_skin = next((s for s in skins if s.get("state") == "ACTIVE"), skins[0] if skins else None)
                if active_skin:
                    result["variant"] = str(active_skin.get("variant", "CLASSIC")).lower()
                    if active_skin.get("url"):
                        sr = requests.get(active_skin["url"], timeout=10)
                        if sr.status_code == 200:
                            result["skin_bytes"] = sr.content
                capes = data.get("capes") or []
                result["capes"] = capes
                cape_textures: Dict[str, bytes] = {}
                for cape in capes:
                    cid = str(cape.get("id") or "")
                    curl = str(cape.get("url") or "")
                    if cid and curl:
                        try:
                            cr = requests.get(curl, timeout=8)
                            if cr.status_code == 200:
                                cape_textures[cid] = cr.content
                                if cape.get("state") == "ACTIVE":
                                    result["active_cape_bytes"] = cr.content
                        except Exception:
                            pass
                result["cape_textures"] = cape_textures
                result["custom_local_skin"] = False
                _save_disk_wardrobe_cache(acct, result)
                return result

    if atype not in ("ms", "microsoft"):
        cached = _load_disk_wardrobe_cache(acct)
        if cached and cached.get("skin_bytes") and cached.get("custom_local_skin"):
            cached["from_offline_local"] = True
            return cached
        result["skin_bytes"] = _default_steve_skin_png_bytes()
        result["using_default_steve"] = True
        return result

    # Fallback if Microsoft profile token lookup could not fetch profile directly
    uname = str(acct.get("name") or "").strip()
    if uname:
        try:
            ur = requests.get(f"https://api.mojang.com/users/profiles/minecraft/{uname}", timeout=8)
            if ur.status_code == 200 and ur.json().get("id"):
                uid = ur.json()["id"]
                pr = requests.get(f"https://sessionserver.mojang.com/session/minecraft/profile/{uid}", timeout=8)
                if pr.status_code == 200:
                    props = pr.json().get("properties") or []
                    for prop in props:
                        if prop.get("name") == "textures" and prop.get("value"):
                            tex = json.loads(base64.b64decode(prop["value"]).decode("utf-8"))
                            skin_info = (tex.get("textures") or {}).get("SKIN") or {}
                            meta = skin_info.get("metadata") or {}
                            result["variant"] = "slim" if meta.get("model") == "slim" else "classic"
                            if skin_info.get("url"):
                                sr = requests.get(skin_info["url"], timeout=8)
                                if sr.status_code == 200:
                                    result["skin_bytes"] = sr.content
                            break
        except Exception:
            pass
    if result.get("skin_bytes"):
        result["custom_local_skin"] = False
        _save_disk_wardrobe_cache(acct, result)
    return result


class WardrobeProfileWorker(QThread):
    """Fetches active Mojang skin texture, variant, and unlocked capes and saves to disk cache."""

    loaded = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def __init__(self, account: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.account = dict(account)

    def run(self) -> None:
        try:
            if self.isInterruptionRequested():
                return
            res = _fetch_profile_blocking(self.account)
            if not self.isInterruptionRequested():
                self.loaded.emit(res)
        except Exception as exc:
            if not self.isInterruptionRequested():
                self.failed.emit(str(exc))


def prewarm_wardrobe_cache(account: Optional[Dict[str, Any]], parent: Optional[QWidget] = None) -> Optional[WardrobeProfileWorker]:
    """Silently pre-warms the Wardrobe skin & capes disk cache on launcher startup."""
    if not isinstance(account, dict) or not account.get("name"):
        return None
    w = WardrobeProfileWorker(account, parent)
    w.finished.connect(w.deleteLater)
    w.start()
    return w


class WardrobeSkinUploadWorker(QThread):
    """Uploads a local .png skin directly to Mojang Services API."""

    done = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def __init__(self, account: Dict[str, Any], png_bytes: bytes, variant: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.account = dict(account)
        self.png_bytes = png_bytes
        self.variant = "slim" if variant.lower() == "slim" else "classic"

    def run(self) -> None:
        try:
            acct = dict(self.account)
            token, refreshed = _ensure_fresh_ms_token(acct)
            if not token:
                raise RuntimeError("Sign in with a Microsoft account to upload skins to Minecraft.")
            if refreshed:
                acct = refreshed

            def _post(tok: str):
                return requests.post(
                    MOJANG_SKINS_URL,
                    headers={"Authorization": f"Bearer {tok}"},
                    data={"variant": self.variant},
                    files={"file": ("skin.png", self.png_bytes, "image/png")},
                    timeout=15,
                )

            r = _post(token)
            if r.status_code == 401 and acct.get("refresh_token"):
                ref_data = AuthService.refresh_microsoft_token(acct["refresh_token"])
                if ref_data and ref_data.get("access_token"):
                    acct.update(ref_data)
                    refreshed = acct
                    r = _post(acct["access_token"])

            if r.status_code not in (200, 201, 204):
                msg = r.text[:180] if r.text else f"HTTP {r.status_code}"
                raise RuntimeError(f"Mojang rejected skin upload ({r.status_code}): {msg}")

            # Update disk cache immediately with the newly uploaded skin
            _save_disk_wardrobe_cache(acct, {"variant": self.variant, "skin_bytes": self.png_bytes})
            self.done.emit({"variant": self.variant, "refreshed_account": refreshed})
        except Exception as exc:
            self.failed.emit(str(exc))


class WardrobeUsernameLookupWorker(QThread):
    """Imports a skin PNG from any Minecraft username."""

    found = pyqtSignal(str, bytes, str)
    failed = pyqtSignal(str)

    def __init__(self, username: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.username = username.strip()

    def run(self) -> None:
        try:
            ur = requests.get(f"https://api.mojang.com/users/profiles/minecraft/{self.username}", timeout=8)
            if ur.status_code == 200 and ur.json().get("id"):
                uid = ur.json().get("id")
                real_name = ur.json().get("name", self.username)
                pr = requests.get(f"https://sessionserver.mojang.com/session/minecraft/profile/{uid}", timeout=8)
                if pr.status_code == 200:
                    for prop in pr.json().get("properties") or []:
                        if prop.get("name") == "textures" and prop.get("value"):
                            tex = json.loads(base64.b64decode(prop["value"]).decode("utf-8"))
                            skin_info = (tex.get("textures") or {}).get("SKIN") or {}
                            url = skin_info.get("url")
                            variant = "slim" if (skin_info.get("metadata") or {}).get("model") == "slim" else "classic"
                            if url:
                                sr = requests.get(url, timeout=10)
                                sr.raise_for_status()
                                self.found.emit(real_name, sr.content, variant)
                                return

            raise RuntimeError(f"Player '{self.username}' was not found on Mojang.")
        except Exception as exc:
            self.failed.emit(str(exc))


class WardrobeCapeActionWorker(QThread):
    """Equips or hides an official Mojang cape via Mojang Services API."""

    done = pyqtSignal(str, object)
    failed = pyqtSignal(str)

    def __init__(self, account: Dict[str, Any], cape_id: Optional[str], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.account = dict(account)
        self.cape_id = cape_id

    def run(self) -> None:
        try:
            acct = dict(self.account)
            token, refreshed = _ensure_fresh_ms_token(acct)
            if not token:
                raise RuntimeError("Microsoft account required to change official Mojang capes.")

            def _req(tok: str):
                hdrs = {"Authorization": f"Bearer {tok}"}
                if self.cape_id:
                    return requests.put(MOJANG_CAPE_URL, headers=hdrs, json={"capeId": self.cape_id}, timeout=12)
                return requests.delete(MOJANG_CAPE_URL, headers=hdrs, timeout=12)

            r = _req(token)
            if r.status_code == 401 and acct.get("refresh_token"):
                ref_data = AuthService.refresh_microsoft_token(acct["refresh_token"])
                if ref_data and ref_data.get("access_token"):
                    acct.update(ref_data)
                    refreshed = acct
                    r = _req(acct["access_token"])

            if r.status_code not in (200, 201, 204):
                raise RuntimeError(f"Mojang cape update failed ({r.status_code}).")
            self.done.emit("Official cape updated!" if self.cape_id else "Official cape hidden.", refreshed)
        except Exception as exc:
            self.failed.emit(str(exc))


# ---------------------------------------------------------------------------
# Animated Equip Button (Always Visible, Gloss Sweep, Pulse, Equipped Check)
# ---------------------------------------------------------------------------

def _build_lock_pixmap(color: str = "#F59E0B", size: int = 15) -> QPixmap:
    dpr = 2
    img = QImage(size * dpr, size * dpr, QImage.Format.Format_ARGB32_Premultiplied)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.scale(dpr, dpr)
    m = float(size) / 18.0
    col = QColor(color)
    p.setBrush(Qt.BrushStyle.NoBrush)
    p.setPen(QPen(col, 1.7 * m, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
    p.drawArc(QRectF(5.5 * m, 2.4 * m, 7.0 * m, 6.8 * m), 0 * 16, 180 * 16)
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(col)
    p.drawRoundedRect(QRectF(3.6 * m, 7.6 * m, 10.8 * m, 8.2 * m), 2.0 * m, 2.0 * m)
    p.end()
    pm = QPixmap.fromImage(img)
    pm.setDevicePixelRatio(dpr)
    return pm


class AnimatedEquipButton(QPushButton):
    """Self-painted animated Equip/Equipped button immune to parent stylesheet cascade."""

    def __init__(
        self,
        is_equipped: bool = False,
        theme: Optional[Dict[str, Any]] = None,
        accent_override: Optional[str] = None,
        parent: Optional[QWidget] = None,
        locked: bool = False,
    ):
        super().__init__(parent)
        self._equipped = bool(is_equipped)
        self._locked = bool(locked)
        self._loading = False
        self._theme = dict(theme or {})
        self._accent_override = accent_override
        self._hover = 0.0
        self._sweep = -0.35
        self._pulse = 0.0

        self.setCursor(Qt.CursorShape.ArrowCursor if self._equipped else Qt.CursorShape.PointingHandCursor)
        self.setFixedHeight(34)
        self.setMinimumWidth(104 if self._locked else 96)
        self.setFont(_wfont(9, 800))

        self._h_anim = QVariantAnimation(self)
        self._h_anim.setDuration(180)
        self._h_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._h_anim.valueChanged.connect(self._on_hover_val)

        self._s_anim = QVariantAnimation(self)
        self._s_anim.setDuration(520)
        self._s_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._s_anim.valueChanged.connect(self._on_sweep_val)

        self._p_anim = QVariantAnimation(self)
        self._p_anim.setDuration(850)
        self._p_anim.setLoopCount(-1)
        self._p_anim.setStartValue(0.0)
        self._p_anim.setEndValue(1.0)
        self._p_anim.valueChanged.connect(self._on_pulse_val)

    def _on_hover_val(self, v: Any) -> None:
        self._hover = float(v)
        self.update()

    def _on_sweep_val(self, v: Any) -> None:
        self._sweep = float(v)
        self.update()

    def _on_pulse_val(self, v: Any) -> None:
        self._pulse = float(v)
        self.update()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = dict(theme)
        self.update()

    def set_loading(self, loading: bool) -> None:
        self._loading = loading
        self.setEnabled(not loading and not self._equipped)
        if loading:
            self._p_anim.start()
        else:
            self._p_anim.stop()
            self._pulse = 0.0
        self.update()

    def enterEvent(self, event) -> None:
        if not self._equipped and not self._loading:
            self._h_anim.stop()
            self._h_anim.setStartValue(self._hover)
            self._h_anim.setEndValue(1.0)
            self._h_anim.start()
            self._s_anim.stop()
            self._s_anim.setStartValue(-0.35)
            self._s_anim.setEndValue(1.35)
            self._s_anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._h_anim.stop()
        self._h_anim.setStartValue(self._hover)
        self._h_anim.setEndValue(0.0)
        self._h_anim.start()
        super().leaveEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(1.0, 1.0, -1.0, -1.0)

        ac = self._accent_override or str(self._theme.get("accent", "#10B981"))
        ac_col = _hex_col(ac)
        ink_col = QColor(_contrast_ink(ac))

        path = QPainterPath()
        path.addRoundedRect(r, 9.0, 9.0)

        if self._equipped:
            # Equipped active pill with crisp vector checkmark
            p.fillPath(path, _hex_col(ac, 36))
            p.setPen(QPen(_hex_col(ac, 160), 1.3))
            p.drawPath(path)

            # Vector checkmark
            p.setPen(QPen(ac_col, 2.0, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
            cy = r.center().y()
            cx = r.left() + 16.0
            p.drawLine(QPointF(cx - 4.0, cy), QPointF(cx - 1.0, cy + 3.2))
            p.drawLine(QPointF(cx - 1.0, cy + 3.2), QPointF(cx + 5.0, cy - 3.5))

            p.setPen(ac_col)
            p.setFont(_wfont(9, 800))
            p.drawText(r.adjusted(22, 0, -6, 0), Qt.AlignmentFlag.AlignCenter, _wt("ui_equipped", "Equipped"))
            p.end()
            return

        if self._loading:
            alpha = int(175 + 65 * math.sin(self._pulse * math.pi * 2.0))
            p.fillPath(path, _hex_col(ac, alpha))
            p.setPen(QPen(ink_col))
            p.setFont(_wfont(9, 800))
            dots = "." * (int(self._pulse * 3) + 1)
            p.drawText(r, Qt.AlignmentFlag.AlignCenter, f"Equipping{dots}")
            p.end()
            return

        # Primary high-contrast Equip button with hover gradient & light sheen sweep
        top_c = ac_col.lighter(int(104 + 14 * self._hover))
        bot_c = ac_col.darker(int(112 - 10 * self._hover))
        grad = QLinearGradient(r.topLeft(), r.bottomLeft())
        grad.setColorAt(0.0, top_c)
        grad.setColorAt(1.0, bot_c)
        p.fillPath(path, grad)

        # Diagonal gloss sweep on hover
        if -0.25 < self._sweep < 1.25:
            p.save()
            p.setClipPath(path)
            sx = r.left() + self._sweep * r.width()
            sheen = QLinearGradient(QPointF(sx - 24, r.top()), QPointF(sx + 24, r.bottom()))
            sheen.setColorAt(0.0, QColor(255, 255, 255, 0))
            sheen.setColorAt(0.5, QColor(255, 255, 255, 95))
            sheen.setColorAt(1.0, QColor(255, 255, 255, 0))
            p.fillRect(r, sheen)
            p.restore()

        # Crisp highlight border on hover
        if self._hover > 0.05:
            p.setPen(QPen(QColor(255, 255, 255, int(90 * self._hover)), 1.0))
            p.drawPath(path)

        if self._locked:
            p.fillPath(path, _hex_col("#F59E0B", 38 if self._hover > 0.2 else 24))
            p.setPen(QPen(_hex_col("#F59E0B", 180), 1.25))
            p.drawPath(path)
            lc = QColor("#F59E0B")
            cy = r.center().y()
            lx = r.left() + 12.0
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.setPen(QPen(lc, 1.5, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
            p.drawArc(QRectF(lx + 1.8, cy - 6.0, 6.4, 5.6), 0 * 16, 180 * 16)
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(lc)
            p.drawRoundedRect(QRectF(lx + 0.5, cy - 1.2, 9.0, 6.8), 1.6, 1.6)
            p.setPen(QColor("#FDE68A"))
            p.setFont(_wfont(9, 800))
            p.drawText(r.adjusted(22, 0, -6, 0), Qt.AlignmentFlag.AlignCenter, "PRO Lock")
            p.end()
            return

        p.setPen(ink_col)
        p.setFont(_wfont(9, 800))
        p.drawText(r, Qt.AlignmentFlag.AlignCenter, _wt("ui_equip", "Equip"))
        p.end()


# ---------------------------------------------------------------------------
# Pure-QPainter 3D + 2D Minecraft Character & Cape Preview Stage
# ---------------------------------------------------------------------------

def render_skin_head_icon(skin_img: QImage, size: int = 38) -> QPixmap:
    out = QImage(size, size, QImage.Format.Format_ARGB32)
    out.fill(Qt.GlobalColor.transparent)
    if skin_img.isNull() or skin_img.width() < 64 or skin_img.height() < 32:
        return QPixmap.fromImage(out)
    sc = max(1, skin_img.width() // 64)
    p = QPainter(out)
    face = skin_img.copy(8 * sc, 8 * sc, 8 * sc, 8 * sc).scaled(size, size, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
    p.drawImage(0, 0, face)
    if skin_img.height() >= 32 * sc:
        hat = skin_img.copy(40 * sc, 8 * sc, 8 * sc, 8 * sc).scaled(size, size, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
        p.drawImage(0, 0, hat)
    p.end()
    return QPixmap.fromImage(out)


def _extract_cape_rect(cape_img: QImage) -> QImage:
    if cape_img.isNull():
        return QImage()
    w, h = cape_img.width(), cape_img.height()
    if w >= 64 and h >= 32 and abs((w / float(h)) - 2.0) < 0.15:
        scale = w // 64
        return cape_img.copy(1 * scale, 1 * scale, 10 * scale, 16 * scale)
    return cape_img


def _box_faces_uv(u: int, v: int, w: int, h: int, d: int) -> Dict[str, Tuple[int, int, int, int]]:
    """Standard Minecraft skin box net UV rectangles: front, back, left(+x), right(-x), top, bottom."""
    return {
        "right": (u, v + d, d, h),
        "front": (u + d, v + d, w, h),
        "left": (u + d + w, v + d, d, h),
        "back": (u + d + w + d, v + d, w, h),
        "top": (u + d, v, w, d),
        "bottom": (u + d + w, v, w, d),
    }


class _ViewModePill(QWidget):
    """Compact floating 3D | 2D toggle pill positioned in the top-right corner of SkinStageWidget."""

    mode_changed = pyqtSignal(str)  # "3d" or "2d"

    def __init__(self, accent: str = "#10B981", parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._mode = "3d"
        self._accent = accent
        self._bg = "#121721"
        self._border = "#1F2937"
        self._text = "#F8FAFC"
        self._text_sub = "#94A3B8"
        self._slide = 0.0  # 0.0 = 3D, 1.0 = 2D
        self.setFixedSize(76, 28)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

        self._anim = QVariantAnimation(self)
        self._anim.setDuration(175)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_slide)

    def _on_slide(self, v: Any) -> None:
        self._slide = float(v)
        self.update()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._accent = str(theme.get("accent", self._accent))
        self._bg = str(theme.get("card_bg", "#121721"))
        self._border = str(theme.get("border", "#1F2937"))
        self._text = str(theme.get("text", "#F8FAFC"))
        self._text_sub = str(theme.get("text_sub", "#94A3B8"))
        self.update()

    def set_mode(self, mode: str, emit: bool = False) -> None:
        m = "2d" if mode.lower() == "2d" else "3d"
        if m == self._mode:
            return
        self._mode = m
        self._anim.stop()
        self._anim.setStartValue(self._slide)
        self._anim.setEndValue(1.0 if m == "2d" else 0.0)
        self._anim.start()
        if emit:
            self.mode_changed.emit(m)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self._is_pressed = True
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        was_pressed = getattr(self, "_is_pressed", False)
        self._is_pressed = False
        super().mouseReleaseEvent(event)
        if was_pressed and event.button() == Qt.MouseButton.LeftButton and self.rect().contains(event.position().toPoint()):
            target = "2d" if event.position().x() >= self.width() / 2.0 else "3d"
            self.set_mode(target, emit=True)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(0.5, 0.5, -0.5, -0.5)
        p.setBrush(_hex_col(self._bg, 232))
        p.setPen(QPen(_hex_col(self._border, 220), 1.0))
        p.drawRoundedRect(r, 9.0, 9.0)

        half_w = (r.width() - 6.0) / 2.0
        knob_x = r.left() + 3.0 + self._slide * half_w
        knob = QRectF(knob_x, r.top() + 3.0, half_w, r.height() - 6.0)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(_hex_col(self._accent, 235))
        p.drawRoundedRect(knob, 6.5, 6.5)

        ink = QColor(_contrast_ink(self._accent))
        sub = _hex_col(self._text_sub)
        p.setFont(_wfont(8, 800))
        p.setPen(ink if self._slide < 0.5 else sub)
        p.drawText(QRectF(r.left() + 3.0, r.top(), half_w, r.height()), Qt.AlignmentFlag.AlignCenter, "3D")
        p.setPen(ink if self._slide >= 0.5 else sub)
        p.drawText(QRectF(r.left() + 3.0 + half_w, r.top(), half_w, r.height()), Qt.AlignmentFlag.AlignCenter, "2D")
        p.end()


class _PoseModePill(QWidget):
    """Compact floating Walk | Pose toggle pill positioned in the top-left corner of SkinStageWidget."""

    pose_changed = pyqtSignal(str)  # "walk" or "pose"

    def __init__(self, accent: str = "#10B981", parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._mode = "walk"
        self._accent = accent
        self._bg = "#121721"
        self._border = "#1F2937"
        self._text_sub = "#94A3B8"
        self._slide = 0.0  # 0.0 = Walk, 1.0 = Pose
        self.setFixedSize(96, 28)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

        self._anim = QVariantAnimation(self)
        self._anim.setDuration(175)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_slide)

    def _on_slide(self, v: Any) -> None:
        self._slide = float(v)
        self.update()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._accent = str(theme.get("accent", self._accent))
        self._bg = str(theme.get("card_bg", "#121721"))
        self._border = str(theme.get("border", "#1F2937"))
        self._text_sub = str(theme.get("text_sub", "#94A3B8"))
        self.update()

    def set_mode(self, mode: str, emit: bool = False) -> None:
        m = "pose" if mode.lower() == "pose" else "walk"
        if m == self._mode:
            return
        self._mode = m
        self._anim.stop()
        self._anim.setStartValue(self._slide)
        self._anim.setEndValue(1.0 if m == "pose" else 0.0)
        self._anim.start()
        if emit:
            self.pose_changed.emit(m)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self._is_pressed = True
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        was_pressed = getattr(self, "_is_pressed", False)
        self._is_pressed = False
        super().mouseReleaseEvent(event)
        if was_pressed and event.button() == Qt.MouseButton.LeftButton and self.rect().contains(event.position().toPoint()):
            target = "pose" if event.position().x() >= self.width() / 2.0 else "walk"
            self.set_mode(target, emit=True)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(0.5, 0.5, -0.5, -0.5)
        p.setBrush(_hex_col(self._bg, 232))
        p.setPen(QPen(_hex_col(self._border, 220), 1.0))
        p.drawRoundedRect(r, 9.0, 9.0)

        half_w = (r.width() - 6.0) / 2.0
        knob_x = r.left() + 3.0 + self._slide * half_w
        knob = QRectF(knob_x, r.top() + 3.0, half_w, r.height() - 6.0)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(_hex_col(self._accent, 235))
        p.drawRoundedRect(knob, 6.5, 6.5)

        ink = QColor(_contrast_ink(self._accent))
        sub = _hex_col(self._text_sub)
        p.setFont(_wfont(8, 800))
        p.setPen(ink if self._slide < 0.5 else sub)
        p.drawText(QRectF(r.left() + 3.0, r.top(), half_w, r.height()), Qt.AlignmentFlag.AlignCenter, "Walk")
        p.setPen(ink if self._slide >= 0.5 else sub)
        p.drawText(QRectF(r.left() + 3.0 + half_w, r.top(), half_w, r.height()), Qt.AlignmentFlag.AlignCenter, "Pose")
        p.end()


class SkinStageWidget(QWidget):
    """Interactive 3D (default, zoomed-in animated walking) & 2D Minecraft character + cape preview stage."""

    def __init__(self, accent: str = "#10B981", parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._accent = accent
        self._bg_hex = "#0D1117"
        self._border_hex = "#1F2937"
        self._text_sub = "#94A3B8"
        self._skin: Optional[QImage] = None
        self._cape: Optional[QImage] = None
        self._variant = "classic"
        self._view_mode = "3d"  # Default: 3D!
        self._pose_mode = "walk"  # Default: smooth Minecraft walking animation ("walk" or frozen stride "pose")
        self._walk_phase = 0.78  # Mid-stride hero angle when frozen in "pose"
        self._show_back = False
        self._loading = False
        self._has_real_skin = False
        self._pro_cosmetic_3d: str = "None"
        self._pro_cosmetic_color: int = 0xFFF59E0B
        self._pro_elytra_sync: bool = True

        # 3D camera angles (degrees)
        self._yaw = -24.0
        self._pitch = 7.0
        self._dragging = False
        self._last_pos = QPointF()
        self._is_resizing = False
        self._window_active = True

        # Pre-cropped UV texture cache & quantized shaded face cache (LRU OrderedDict, zero GC bursts!)
        self._crop_cache: OrderedDict[Tuple[int, int, int, int, int], QImage] = OrderedDict()
        self._shaded_cache: OrderedDict[Tuple[int, int], QImage] = OrderedDict()
        self._stage_bg_pm: Optional[QPixmap] = None
        self._stage_bg_key: Optional[Tuple[int, int, str, str, str]] = None
        self._last_interaction_ts: float = time.monotonic()
        self._idle_paused: bool = False

        # Lightweight adaptive walking timer (18 FPS active, slows to 8 FPS idle, auto-pauses after 25s untouched)
        self._walk_timer = QTimer(self)
        self._walk_timer.setInterval(55)
        self._walk_timer.timeout.connect(self._on_walk_tick)

        # Animated GIF cape frames + timer
        self._cape_frames: List[Tuple[QImage, int]] = []
        self._cape_frame_idx: int = 0
        self._cape_timer = QTimer(self)
        self._cape_timer.setSingleShot(True)
        self._cape_timer.timeout.connect(self._on_cape_tick)

        # 2D flip & 3D smooth camera glide animations
        self._flip_t = 0.0
        self._flip_anim = QVariantAnimation(self)
        self._flip_anim.setDuration(240)
        self._flip_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._flip_anim.valueChanged.connect(self._on_flip)

        self._yaw_anim = QVariantAnimation(self)
        self._yaw_anim.setDuration(380)
        self._yaw_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._yaw_anim.valueChanged.connect(self._on_yaw_anim)

        # Floating Walk | Pose toggle pill at top-left, 3D | 2D toggle pill at top-right
        self.pose_pill = _PoseModePill(accent, self)
        self.pose_pill.pose_changed.connect(self.set_pose_mode)

        self.mode_pill = _ViewModePill(accent, self)
        self.mode_pill.mode_changed.connect(self.set_view_mode)

        self.setMinimumSize(240, 310)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self.setMouseTracking(True)
        self.setCursor(Qt.CursorShape.OpenHandCursor)

    def _bump_interaction(self) -> None:
        self._last_interaction_ts = time.monotonic()
        was_paused = self._idle_paused
        self._idle_paused = False
        if self._walk_timer.interval() != 55:
            self._walk_timer.setInterval(55)
        if was_paused:
            self._sync_walk_timer()

    def _sync_walk_timer(self) -> None:
        should_run = (
            self.isVisible()
            and self._window_active
            and not self._is_resizing
            and not self._idle_paused
            and self._view_mode == "3d"
            and self._pose_mode == "walk"
            and self._skin is not None
        )
        if should_run and not self._walk_timer.isActive():
            self._walk_timer.start()
        elif not should_run and self._walk_timer.isActive():
            self._walk_timer.stop()

        should_cape = (
            self.isVisible()
            and self._window_active
            and not self._is_resizing
            and not self._idle_paused
            and len(self._cape_frames) > 1
        )
        if should_cape and not self._cape_timer.isActive():
            _, delay_ms = self._cape_frames[self._cape_frame_idx % len(self._cape_frames)]
            self._cape_timer.start(max(40, delay_ms))
        elif not should_cape and self._cape_timer.isActive():
            self._cape_timer.stop()

    def set_resizing(self, active: bool) -> None:
        was = self._is_resizing
        self._is_resizing = bool(active)
        self._sync_walk_timer()
        if was and not self._is_resizing and self.isVisible():
            self._stage_bg_pm = None
            self.update()

    def set_window_active(self, active: bool) -> None:
        self._window_active = bool(active)
        if self._window_active:
            self._bump_interaction()
        self._sync_walk_timer()

    def _on_walk_tick(self) -> None:
        if not self.isVisible() or not self._window_active or self._is_resizing or self._view_mode != "3d" or self._pose_mode != "walk":
            self._walk_timer.stop()
            return
        idle_for = time.monotonic() - self._last_interaction_ts
        if idle_for >= 25.0:
            self._idle_paused = True
            self._walk_timer.stop()
            return
        if idle_for >= 8.0:
            if self._walk_timer.interval() != 120:
                self._walk_timer.setInterval(120)
            self._walk_phase = (self._walk_phase + 0.16) % (math.tau)
        else:
            if self._walk_timer.interval() != 55:
                self._walk_timer.setInterval(55)
            self._walk_phase = (self._walk_phase + 0.145) % (math.tau)
        self.update()

    def _on_cape_tick(self) -> None:
        if not self.isVisible() or not self._window_active or self._is_resizing or self._idle_paused or len(self._cape_frames) <= 1:
            return
        self._cape_frame_idx = (self._cape_frame_idx + 1) % len(self._cape_frames)
        frame_img, delay_ms = self._cape_frames[self._cape_frame_idx]
        self._cape = frame_img
        self.update()
        self._cape_timer.start(max(40, delay_ms))

    def showEvent(self, event) -> None:
        super().showEvent(event)
        win = self.window()
        if win is not None:
            self._window_active = bool(win.isActiveWindow())
        self._bump_interaction()
        self._sync_walk_timer()

    def hideEvent(self, event) -> None:
        super().hideEvent(event)
        if self._walk_timer.isActive():
            self._walk_timer.stop()
        if self._cape_timer.isActive():
            self._cape_timer.stop()
        self._stage_bg_pm = None
        self._crop_cache.clear()
        self._shaded_cache.clear()

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self.pose_pill.move(10, 10)
        self.mode_pill.move(max(8, self.width() - self.mode_pill.width() - 10), 10)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        new_ac = str(theme.get("accent", self._accent))
        new_bg = str(theme.get("input_bg", "#0D1117"))
        new_bd = str(theme.get("border", "#1F2937"))
        new_sub = str(theme.get("text_sub", "#94A3B8"))
        changed = (new_ac != self._accent or new_bg != self._bg_hex or new_bd != self._border_hex or new_sub != self._text_sub)
        self._accent = new_ac
        self._bg_hex = new_bg
        self._border_hex = new_bd
        self._text_sub = new_sub
        self.mode_pill.set_theme(theme)
        self.pose_pill.set_theme(theme)
        if changed:
            self._stage_bg_pm = None
            self.update()

    def set_accent(self, accent: str) -> None:
        if accent != self._accent:
            self._accent = accent
            self._stage_bg_pm = None
            self.update()

    def set_pose_mode(self, mode: str) -> None:
        self._pose_mode = "pose" if mode.lower() == "pose" else "walk"
        self.pose_pill.set_mode(self._pose_mode, emit=False)
        if self._pose_mode == "pose":
            self._walk_phase = 0.78  # Classic heroic mid-stride freeze pose
        self._bump_interaction()
        self._sync_walk_timer()
        self.update()

    def set_view_mode(self, mode: str) -> None:
        self._view_mode = "2d" if mode.lower() == "2d" else "3d"
        self.mode_pill.set_mode(self._view_mode, emit=False)
        self.pose_pill.setVisible(self._view_mode == "3d")
        self.setCursor(Qt.CursorShape.OpenHandCursor if self._view_mode == "3d" else Qt.CursorShape.ArrowCursor)
        self._bump_interaction()
        self._sync_walk_timer()
        self.update()

    def set_loading(self, loading: bool) -> None:
        self._loading = bool(loading)
        self.update()

    def set_skin_image(self, img: QImage, variant: str = "classic") -> None:
        if not img.isNull():
            self._skin = img.convertToFormat(QImage.Format.Format_ARGB32)
            self._has_real_skin = True
            self._loading = False
            self._crop_cache.clear()
            self._shaded_cache.clear()
        self._variant = "slim" if variant.lower() == "slim" else "classic"
        self._bump_interaction()
        self._sync_walk_timer()
        self.update()

    def set_variant(self, variant: str) -> None:
        new_var = "slim" if variant.lower() == "slim" else "classic"
        if new_var != self._variant:
            self._variant = new_var
            self._crop_cache.clear()
            self._shaded_cache.clear()
            self._bump_interaction()
            self.update()

    def set_cape_image(self, img: Optional[QImage]) -> None:
        self._cape_timer.stop()
        self._cape_frames.clear()
        self._cape_frame_idx = 0
        self._cape = img.convertToFormat(QImage.Format.Format_ARGB32) if (img and not img.isNull()) else None
        self._crop_cache.clear()
        self._shaded_cache.clear()
        self._bump_interaction()
        self.update()

    def set_pro_cosmetics_preview(self, cosmetic_3d: str, color_int: int, elytra_sync: bool) -> None:
        self._pro_cosmetic_3d = str(cosmetic_3d or "None")
        self._pro_cosmetic_color = int(color_int or 0xFFF59E0B) & 0xFFFFFFFF
        self._pro_elytra_sync = bool(elytra_sync)
        self._bump_interaction()
        self.update()

    def set_cape_file(self, cape_path: str) -> bool:
        self._cape_timer.stop()
        self._cape_frames.clear()
        self._cape_frame_idx = 0
        if not cape_path or not os.path.isfile(cape_path):
            return False
        if cape_path.lower().endswith(".gif"):
            try:
                reader = QImageReader(cape_path)
                n_img = reader.imageCount()
                if n_img > 1 or reader.supportsAnimation():
                    frames: List[Tuple[QImage, int]] = []
                    for _ in range(24):
                        fimg = reader.read()
                        if fimg.isNull():
                            break
                        delay = reader.nextImageDelay()
                        if delay <= 0:
                            delay = 90
                        frames.append((fimg.convertToFormat(QImage.Format.Format_ARGB32), delay))
                        if n_img > 0 and len(frames) >= n_img:
                            break
                    if frames:
                        self._cape_frames = frames
                        self._cape = frames[0][0]
                        self._crop_cache.clear()
                        self._shaded_cache.clear()
                        self._bump_interaction()
                        self._sync_walk_timer()
                        self.update()
                        return True
            except Exception:
                pass
        img = QImage(cape_path)
        if img.isNull():
            return False
        self.set_cape_image(img)
        return True

    def _get_cached_crop(self, tex_src: QImage, su: int, sv: int, sw: int, sh: int, uv_scale: int) -> Optional[QImage]:
        key = (id(tex_src), su * uv_scale, sv * uv_scale, sw * uv_scale, sh * uv_scale)
        crop = self._crop_cache.get(key)
        if crop is not None:
            self._crop_cache.move_to_end(key)
            return crop
        srect = QRect(key[1], key[2], key[3], key[4])
        if srect.right() >= tex_src.width() or srect.bottom() >= tex_src.height() or sw <= 0 or sh <= 0:
            return None
        crop = tex_src.copy(srect)
        self._crop_cache[key] = crop
        while len(self._crop_cache) > 280:
            self._crop_cache.popitem(last=False)
        return crop

    def _get_cosmetic_textures(self, c_argb: int) -> Dict[str, QImage]:
        cache = getattr(self, "_cos_tex_cache", None)
        if cache is None:
            cache = {}
            self._cos_tex_cache = cache
        rgb_key = int(c_argb) & 0xFFFFFF
        cached = cache.get(rgb_key)
        if cached is not None:
            return cached
        if len(cache) > 24:
            cache.clear()

        def _mix(a: Tuple[int, int, int], b: Tuple[int, int, int], t: float, alpha: int = 255) -> Tuple[int, int, int, int]:
            tt = max(0.0, min(1.0, t))
            rr = max(0, min(255, int(a[0] + (b[0] - a[0]) * tt)))
            gg = max(0, min(255, int(a[1] + (b[1] - a[1]) * tt)))
            bb = max(0, min(255, int(a[2] + (b[2] - a[2]) * tt)))
            return (rr, gg, bb, max(0, min(255, alpha)))

        def _col(r: int, g: int, b: int, a: int = 255) -> Tuple[int, int, int, int]:
            return (max(0, min(255, r)), max(0, min(255, g)), max(0, min(255, b)), max(0, min(255, a)))

        uc = ((rgb_key >> 16) & 0xFF, (rgb_key >> 8) & 0xFF, rgb_key & 0xFF)
        uc_bright = (min(255, int(uc[0] * 0.7 + 95)), min(255, int(uc[1] * 0.7 + 95)), min(255, int(uc[2] * 0.7 + 95)))
        uc_dark = (int(uc[0] * 0.42), int(uc[1] * 0.42), int(uc[2] * 0.42))
        uc_deep = _col(int(uc[0] * 0.22), int(uc[1] * 0.22), int(uc[2] * 0.22))

        class _PxBuf:
            __slots__ = ("w", "h", "buf")

            def __init__(self, w: int, h: int) -> None:
                self.w = w
                self.h = h
                self.buf = bytearray(w * h * 4)

            def put(self, x: int, y: int, rgba: Tuple[int, ...]) -> None:
                if 0 <= x < self.w and 0 <= y < self.h:
                    o = (y * self.w + x) * 4
                    self.buf[o] = rgba[0]
                    self.buf[o + 1] = rgba[1]
                    self.buf[o + 2] = rgba[2]
                    self.buf[o + 3] = rgba[3] if len(rgba) > 3 else 255

            def to_qimage(self, mult: float = 1.0) -> QImage:
                if abs(mult - 1.0) < 1e-3:
                    return QImage(bytes(self.buf), self.w, self.h, self.w * 4, QImage.Format.Format_RGBA8888).copy()
                out = bytearray(self.buf)
                for i in range(0, len(out), 4):
                    if out[i + 3] > 0:
                        out[i] = min(255, int(out[i] * mult))
                        out[i + 1] = min(255, int(out[i + 1] * mult))
                        out[i + 2] = min(255, int(out[i + 2] * mult))
                return QImage(bytes(out), self.w, self.h, self.w * 4, QImage.Format.Format_RGBA8888).copy()

        # 1) Royal Crown (rich gold filigree + crimson/accent velvet + inlaid multi-gems)
        crown_band = _PxBuf(16, 4)
        gold_outline = _col(116, 62, 12)
        gold_dark = _col(172, 102, 14)
        gold_mid = _col(234, 168, 28)
        gold_hi = _col(253, 224, 102)
        gold_spec = _col(255, 248, 200)
        gems = [
            (_col(239, 68, 68), _col(252, 165, 165)),
            (_col(16, 185, 129), _col(167, 243, 208)),
            (_col(56, 189, 248), _col(186, 230, 253)),
            (_mix(uc, uc_bright, 0.35), _mix(uc_bright, (255, 255, 255), 0.45)),
        ]
        for x in range(16):
            crown_band.put(x, 0, gold_hi if (x % 4 in (1, 2)) else gold_mid)
            crown_band.put(x, 1, gold_spec if x in (7, 8) else (gold_mid if (x + 1) % 3 else gold_hi))
            crown_band.put(x, 2, gold_dark if x % 2 == 0 else gold_mid)
            crown_band.put(x, 3, gold_outline if x % 4 in (0, 3) else gold_dark)
        for idx_g, gx in enumerate((2, 6, 9, 13)):
            g_col, g_hi = gems[3] if gx in (6, 9) else gems[idx_g % 3]
            crown_band.put(gx, 1, g_hi)
            crown_band.put(gx, 2, g_col)

        crown_spire = _PxBuf(3, 4)
        for yy in range(4):
            for xx in range(3):
                if yy == 0 and xx != 1:
                    continue
                if yy == 0:
                    crown_spire.put(xx, yy, gold_spec)
                elif yy == 1 and xx == 1:
                    crown_spire.put(xx, yy, _mix(uc, (255, 255, 255), 0.28))
                elif xx == 1:
                    crown_spire.put(xx, yy, gold_hi)
                else:
                    crown_spire.put(xx, yy, gold_dark if yy == 3 else gold_mid)

        crown_velvet = _PxBuf(8, 8)
        v_dark = _mix((76, 5, 25), uc_deep, 0.45)
        v_mid = _mix((127, 15, 45), uc_dark, 0.45)
        v_hi = _mix((168, 28, 66), uc, 0.40)
        for yy in range(8):
            for xx in range(8):
                if xx in (0, 7) or yy in (0, 7):
                    crown_velvet.put(xx, yy, gold_mid if (xx + yy) % 2 == 0 else gold_hi)
                elif 2 <= xx <= 5 and 2 <= yy <= 5:
                    crown_velvet.put(xx, yy, v_hi if (xx + yy) % 2 else v_mid)
                else:
                    crown_velvet.put(xx, yy, v_dark if (xx + yy) % 2 else v_mid)

        # 2) Dragon Wing Obsidian Bone + Veined Leather Membrane (24x24 scalloped silhouette)
        dragon_bone = _PxBuf(8, 4)
        for yy in range(4):
            for xx in range(8):
                if yy == 0:
                    dragon_bone.put(xx, yy, _col(68, 76, 102) if xx % 3 == 1 else _col(48, 54, 74))
                elif yy == 3:
                    dragon_bone.put(xx, yy, _col(12, 14, 20))
                else:
                    dragon_bone.put(xx, yy, _col(28, 32, 46) if (xx + yy) % 2 == 0 else _col(20, 23, 34))

        dragon_mem = _PxBuf(24, 24)
        for yy in range(24):
            for xx in range(24):
                t_x = xx / 23.0
                t_y = yy / 23.0
                scallop = 0.08 * abs(math.sin(t_x * math.pi * 2.5))
                if t_y > 0.94 - scallop - (1.0 - t_x) * 0.14:
                    continue
                if t_x < 0.06 and t_y > 0.72:
                    continue
                dist_top = t_y
                rib1 = abs(yy - int(xx * 0.48)) <= 0
                rib2 = abs(yy - int(xx * 0.88)) <= 0
                rib3 = abs(xx - 1) == 0 and yy < 18
                is_trim = t_y > 0.87 - scallop - (1.0 - t_x) * 0.14
                noise = ((xx * 17 + yy * 31) % 5) / 14.0
                if is_trim:
                    dragon_mem.put(xx, yy, _col(10, 11, 17, 245))
                elif rib1 or rib2 or rib3:
                    dragon_mem.put(xx, yy, _mix(uc, uc_bright, max(0.0, 0.75 - t_x * 0.5), 240))
                else:
                    base_mix = max(0.0, 0.65 - dist_top * 0.70 - noise * 0.35)
                    dark_leather = _mix((18, 21, 32), uc_dark, base_mix * 0.85, 224)
                    if base_mix > 0.25:
                        dark_leather = _mix((22, 24, 36), uc, (base_mix - 0.15) * 0.65, 228)
                    dragon_mem.put(xx, yy, dark_leather)

        # 3) Angel Wing Layered Feathers (24x24 primary flight sheet + 16x14 covert plume)
        angel_prim = _PxBuf(24, 24)
        for yy in range(24):
            for xx in range(24):
                t_x = xx / 23.0
                t_y = yy / 23.0
                feather_idx = xx // 4
                max_y_f = 0.96 - (feather_idx * 0.045 if xx < 12 else (23 - xx) * 0.025)
                if yy % 4 == 0 and t_y > max_y_f - 0.10:
                    continue
                if t_y > max_y_f:
                    continue
                if t_x > 0.88 and t_y > 0.55 - (t_x - 0.88) * 2.4:
                    continue
                quill = (xx % 4 == 1)
                edge_shadow = (xx % 4 == 3) or (t_y > max_y_f - 0.08)
                tip_glow = t_y > max_y_f - 0.18
                if quill and yy < 18:
                    angel_prim.put(xx, yy, _col(255, 255, 255, 248))
                elif tip_glow:
                    angel_prim.put(xx, yy, _mix((228, 238, 250), uc_bright, 0.35, 238))
                elif edge_shadow:
                    angel_prim.put(xx, yy, _col(168, 184, 208, 235))
                else:
                    angel_prim.put(xx, yy, _col(241, 246, 252, 244) if (xx + yy) % 2 == 0 else _col(226, 234, 246, 242))

        angel_cov = _PxBuf(16, 14)
        for yy in range(14):
            for xx in range(16):
                t_y = yy / 13.0
                step_cap = 0.92 - ((xx // 4) * 0.07)
                if t_y > step_cap:
                    continue
                if yy == 0:
                    angel_cov.put(xx, yy, _col(255, 255, 255, 250))
                elif t_y > step_cap - 0.16:
                    angel_cov.put(xx, yy, _mix((210, 224, 242), uc, 0.28, 240))
                elif xx % 4 == 3:
                    angel_cov.put(xx, yy, _col(176, 192, 214, 236))
                else:
                    angel_cov.put(xx, yy, _col(248, 251, 255, 246))

        # 4) Halo Ring Segment (8x4 glowing gold-core gradient) + Sparkle (5x5)
        halo_seg = _PxBuf(8, 4)
        for yy in range(4):
            for xx in range(8):
                if yy in (1, 2):
                    halo_seg.put(xx, yy, _mix((255, 252, 228), uc_bright, 0.35 if xx % 2 == 0 else 0.20, 250))
                else:
                    halo_seg.put(xx, yy, _mix(uc, uc_dark, 0.25, 235))

        halo_spark = _PxBuf(5, 5)
        for yy in range(5):
            for xx in range(5):
                dist = abs(xx - 2) + abs(yy - 2)
                if dist == 0:
                    halo_spark.put(xx, yy, _col(255, 255, 255, 255))
                elif dist == 1:
                    halo_spark.put(xx, yy, _mix(uc_bright, (255, 255, 255), 0.55, 230))
                elif dist == 2 and (xx == 2 or yy == 2):
                    halo_spark.put(xx, yy, _mix(uc, uc_bright, 0.3, 150))

        # 5) Shoulder Companion (8x8 Face, Side, Body, Mini-Wing)
        comp_face = _PxBuf(8, 8)
        for yy in range(8):
            for xx in range(8):
                is_rim = xx in (0, 7) or yy in (0, 7)
                if is_rim:
                    comp_face.put(xx, yy, _mix(uc_dark, uc, 0.45))
                else:
                    comp_face.put(xx, yy, _mix(uc, uc_bright, max(0.0, 0.42 - yy * 0.06)))
        eye_socket = _col(15, 20, 32)
        eye_glow = _col(224, 248, 255)
        eye_white = _col(255, 255, 255)
        for ex in (1, 5):
            comp_face.put(ex, 3, eye_white)
            comp_face.put(ex + 1, 3, eye_glow)
            comp_face.put(ex, 4, eye_glow)
            comp_face.put(ex + 1, 4, eye_socket)
        comp_face.put(1, 5, _mix(uc_bright, (255, 145, 175), 0.45))
        comp_face.put(6, 5, _mix(uc_bright, (255, 145, 175), 0.45))
        comp_face.put(3, 6, uc_deep)
        comp_face.put(4, 6, uc_deep)

        comp_side = _PxBuf(8, 8)
        for yy in range(8):
            for xx in range(8):
                comp_side.put(xx, yy, _mix(uc_dark, uc, 0.55 - yy * 0.04) if (xx + yy) % 2 == 0 else _mix(uc_dark, uc, 0.72 - yy * 0.04))

        comp_body = _PxBuf(6, 6)
        for yy in range(6):
            for xx in range(6):
                if xx in (2, 3) and yy in (1, 2, 3):
                    comp_body.put(xx, yy, _mix(uc_bright, (255, 255, 255), 0.35))
                else:
                    comp_body.put(xx, yy, _mix(uc, uc_dark, 0.35 if yy > 3 else 0.12))

        comp_wing = _PxBuf(8, 8)
        for yy in range(8):
            for xx in range(8):
                if xx + yy < 2 or yy > 6 or (xx > 5 and yy > 4):
                    continue
                comp_wing.put(xx, yy, _mix(uc_bright, (255, 255, 255), 0.65, 215 if yy < 5 else 185))

        # 6) Festive 3D Santa Hat Plush Fur Brim, Velvet Crimson Body & Pom-Pom
        santa_fur = _PxBuf(16, 4)
        for yy in range(4):
            for xx in range(16):
                noise_f = ((xx * 13 + yy * 7) % 5)
                if yy == 0:
                    santa_fur.put(xx, yy, _col(255, 255, 255) if noise_f != 0 else _col(241, 245, 249))
                elif yy == 3:
                    santa_fur.put(xx, yy, _col(203, 213, 225) if xx % 2 == 0 else _col(226, 232, 240))
                else:
                    santa_fur.put(xx, yy, _col(248, 250, 252) if noise_f > 1 else _col(229, 236, 244))

        santa_red = _PxBuf(12, 12)
        for yy in range(12):
            for xx in range(12):
                stripe = ((xx + yy * 2) % 6 == 0)
                if yy < 2:
                    santa_red.put(xx, yy, _col(239, 68, 68) if stripe else _col(220, 38, 38))
                elif yy > 9:
                    santa_red.put(xx, yy, _col(153, 27, 27))
                else:
                    santa_red.put(xx, yy, _col(220, 38, 38) if stripe else _col(185, 28, 28))

        santa_pom = _PxBuf(6, 6)
        for yy in range(6):
            for xx in range(6):
                edge = (xx in (0, 5) or yy in (0, 5))
                if edge:
                    santa_pom.put(xx, yy, _col(214, 222, 232))
                elif 1 <= xx <= 3 and 1 <= yy <= 3:
                    santa_pom.put(xx, yy, _col(255, 255, 255))
                else:
                    santa_pom.put(xx, yy, _col(241, 245, 249))

        d_mem_img = dragon_mem.to_qimage()
        d_mem_back_img = dragon_mem.to_qimage(0.72)
        a_prim_img = angel_prim.to_qimage()
        a_prim_back_img = angel_prim.to_qimage(0.80)
        a_cov_img = angel_cov.to_qimage()
        a_cov_back_img = angel_cov.to_qimage(0.82)
        c_wing_img = comp_wing.to_qimage()
        bundle = {
            "crown_band": crown_band.to_qimage(),
            "crown_spire": crown_spire.to_qimage(),
            "crown_velvet": crown_velvet.to_qimage(),
            "dragon_bone": dragon_bone.to_qimage(),
            "dragon_mem": d_mem_img,
            "dragon_mem_back": d_mem_back_img,
            "dragon_mem_mir": d_mem_img.mirrored(True, False),
            "dragon_mem_back_mir": d_mem_back_img.mirrored(True, False),
            "angel_prim": a_prim_img,
            "angel_prim_back": a_prim_back_img,
            "angel_prim_mir": a_prim_img.mirrored(True, False),
            "angel_prim_back_mir": a_prim_back_img.mirrored(True, False),
            "angel_cov": a_cov_img,
            "angel_cov_back": a_cov_back_img,
            "angel_cov_mir": a_cov_img.mirrored(True, False),
            "angel_cov_back_mir": a_cov_back_img.mirrored(True, False),
            "halo_seg": halo_seg.to_qimage(),
            "halo_spark": halo_spark.to_qimage(),
            "comp_face": comp_face.to_qimage(),
            "comp_side": comp_side.to_qimage(),
            "comp_body": comp_body.to_qimage(),
            "comp_wing": c_wing_img,
            "comp_wing_mir": c_wing_img.mirrored(True, False),
            "santa_fur": santa_fur.to_qimage(),
            "santa_red": santa_red.to_qimage(),
            "santa_pom": santa_pom.to_qimage(),
        }
        cache[rgb_key] = bundle
        return bundle

    def _get_stage_bg(self, w: int, h: int) -> QPixmap:
        key = (w, h, self._bg_hex, self._accent, self._border_hex)
        if self._stage_bg_pm is not None and self._stage_bg_key == key:
            return self._stage_bg_pm
        pm = QPixmap(max(1, w), max(1, h))
        pm.fill(Qt.GlobalColor.transparent)
        p = QPainter(pm)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(0.0, 0.0, float(w), float(h))
        path = QPainterPath()
        path.addRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 14.0, 14.0)
        p.fillPath(path, _hex_col(self._bg_hex))
        p.setClipPath(path)

        amb = QRadialGradient(QPointF(r.center().x(), r.center().y() * 0.90), max(r.width(), r.height()) * 0.56)
        amb.setColorAt(0.0, _hex_col(self._accent, 52))
        amb.setColorAt(0.55, _hex_col(self._accent, 14))
        amb.setColorAt(1.0, _hex_col(self._accent, 0))
        p.fillRect(r, amb)

        ped_y = r.bottom() - 34
        ped = QRadialGradient(QPointF(r.center().x(), ped_y), 78)
        ped.setColorAt(0.0, _hex_col(self._accent, 95))
        ped.setColorAt(1.0, _hex_col(self._accent, 0))
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(ped)
        p.drawEllipse(QPointF(r.center().x(), ped_y), 80, 14)
        p.end()
        self._stage_bg_pm = pm
        self._stage_bg_key = key
        return pm

    def set_show_back(self, back: bool) -> None:
        self._show_back = back
        self._bump_interaction()
        # Update 2D flip
        self._flip_anim.stop()
        self._flip_anim.setStartValue(self._flip_t)
        self._flip_anim.setEndValue(1.0 if back else 0.0)
        self._flip_anim.start()
        # Smoothly orbit 3D camera to front hero pose or back cape pose
        target_yaw = 156.0 if back else -24.0
        cur = self._yaw % 360.0
        if cur > 180.0:
            cur -= 360.0
        diff = ((target_yaw - cur + 180.0) % 360.0) - 180.0
        self._yaw_anim.stop()
        self._yaw_anim.setStartValue(cur)
        self._yaw_anim.setEndValue(cur + diff)
        self._yaw_anim.start()

    def _on_flip(self, val: Any) -> None:
        self._flip_t = float(val)
        self.update()

    def _on_yaw_anim(self, val: Any) -> None:
        self._yaw = float(val)
        self.update()

    # ---- Interactive 360° Drag Orbit in 3D Mode ----
    def enterEvent(self, event) -> None:
        self._bump_interaction()
        super().enterEvent(event)

    def mousePressEvent(self, event) -> None:
        self._bump_interaction()
        if self._view_mode == "3d" and event.button() == Qt.MouseButton.LeftButton:
            self._dragging = True
            self._yaw_anim.stop()
            self._last_pos = event.position()
            self.setCursor(Qt.CursorShape.ClosedHandCursor)
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:
        if self._idle_paused or (time.monotonic() - self._last_interaction_ts) > 2.0:
            self._bump_interaction()
        if self._dragging and self._view_mode == "3d":
            dx = event.position().x() - self._last_pos.x()
            dy = event.position().y() - self._last_pos.y()
            self._last_pos = event.position()
            self._yaw = (self._yaw + dx * 0.85) % 360.0
            self._pitch = max(-32.0, min(36.0, self._pitch + dy * 0.45))
            self.update()
            event.accept()
            return
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        if self._dragging:
            self._dragging = False
            self.setCursor(Qt.CursorShape.OpenHandCursor if self._view_mode == "3d" else Qt.CursorShape.ArrowCursor)
        try:
            grabber = QWidget.mouseGrabber()
            if grabber is not None:
                grabber.releaseMouse()
        except Exception:
            pass
        super().mouseReleaseEvent(event)

    # ---- 2D Helpers ----
    def _draw_part_2d(self, p: QPainter, src: QRect, dst: QRect) -> None:
        if self._skin is None:
            return
        scale = max(1, self._skin.width() // 64)
        s = QRect(src.x() * scale, src.y() * scale, src.width() * scale, src.height() * scale)
        if s.right() >= self._skin.width() or s.bottom() >= self._skin.height():
            return
        crop = self._skin.copy(s)
        scaled = crop.scaled(dst.width(), dst.height(), Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
        p.drawImage(dst.topLeft(), scaled)

    # ---- 3D Software Character + Cape Renderer (Zoomed-In + Walking Stride Animation) ----
    def _draw_3d_character(self, p: QPainter, r: QRectF) -> None:
        if self._skin is None:
            return
        skin = self._skin
        scale_uv = max(1, skin.width() // 64)
        is_modern = skin.height() >= 64
        arm_w = 3.0 if self._variant == "slim" else 4.0
        arm_wi = int(arm_w)

        yaw_r = math.radians(self._yaw)
        pitch_r = math.radians(self._pitch)
        cy, sy = math.cos(yaw_r), math.sin(yaw_r)
        cp, sp = math.cos(pitch_r), math.sin(pitch_r)

        # Zoomed-in hero framing so the 3D character fills ~68% of the stage height cleanly!
        cx = r.center().x()
        cy_screen = r.center().y() - 4.0
        cam_dist = 64.0
        focal = min(r.width() * 2.15, (r.height() - 48.0) * 1.54)

        # Walking stride kinematics
        phase = self._walk_phase
        swing = math.sin(phase)
        bob_y = -abs(math.cos(phase)) * 0.65 if self._pose_mode == "walk" else -0.35
        arm_swing = 30.0 * swing
        leg_swing = 28.0 * swing
        head_nod = 2.4 * math.sin(phase * 0.5) if self._pose_mode == "walk" else -2.0
        cape_billow = -16.0 - abs(swing) * 13.0

        def _xform_pt(x: float, y: float, z: float) -> Tuple[float, float, float]:
            py = (y + bob_y) - 16.0
            rx = x * cy + z * sy
            rz = -x * sy + z * cy
            ry2 = py * cp - rz * sp
            rz2 = py * sp + rz * cp
            return rx, ry2, rz2

        def _project(rx: float, ry: float, rz: float) -> QPointF:
            denom = max(16.0, cam_dist - rz)
            k = focal / denom
            return QPointF(cx + rx * k, cy_screen + ry * k)

        # Light direction in camera space (slight top-left key light)
        lx, ly, lz = -0.35, -0.55, 0.76

        # Collect renderable faces: (avg_z, layer_bias, quad_pts, tex_img, shade, is_cutout)
        faces_to_draw: List[Tuple[float, int, List[QPointF], QImage, float, bool]] = []

        def _rot_pt_pivot(
            vx: float, vy: float, vz: float,
            tilt_x_deg: float, tilt_z_deg: float,
            pivot: Optional[Tuple[float, float, float]],
        ) -> Tuple[float, float, float]:
            if pivot is None or (abs(tilt_x_deg) <= 0.01 and abs(tilt_z_deg) <= 0.01):
                return vx, vy, vz
            px0, py0, pz0 = pivot
            dx_p, dy_p, dz_p = vx - px0, vy - py0, vz - pz0
            if abs(tilt_z_deg) > 0.01:
                tz = math.radians(tilt_z_deg)
                ctz, stz = math.cos(tz), math.sin(tz)
                dx_p, dy_p = dx_p * ctz - dy_p * stz, dx_p * stz + dy_p * ctz
            if abs(tilt_x_deg) > 0.01:
                tx = math.radians(tilt_x_deg)
                ctx, stx = math.cos(tx), math.sin(tx)
                dy_p, dz_p = dy_p * ctx - dz_p * stx, dy_p * stx + dz_p * ctx
            return px0 + dx_p, py0 + dy_p, pz0 + dz_p

        def _add_cuboid(
            x0: float,
            y0: float,
            z0: float,
            w: float,
            h: float,
            d: float,
            uvs: Dict[str, Tuple[int, int, int, int]],
            tex_src: QImage,
            uv_scale: int = 1,
            layer_bias: int = 0,
            tilt_x_deg: float = 0.0,
            tilt_z_deg: float = 0.0,
            pivot: Optional[Tuple[float, float, float]] = None,
            only_back_and_front: bool = False,
        ) -> None:
            x1, y1, z1 = x0 + w, y0 + h, z0 + d
            corners = [
                (x0, y0, z1),  # 0: front-top-left
                (x1, y0, z1),  # 1: front-top-right
                (x1, y1, z1),  # 2: front-bot-right
                (x0, y1, z1),  # 3: front-bot-left
                (x0, y0, z0),  # 4: back-top-left
                (x1, y0, z0),  # 5: back-top-right
                (x1, y1, z0),  # 6: back-bot-right
                (x0, y1, z0),  # 7: back-bot-left
            ]
            if pivot is not None and (abs(tilt_x_deg) > 0.01 or abs(tilt_z_deg) > 0.01):
                corners = [_rot_pt_pivot(vx, vy, vz, tilt_x_deg, tilt_z_deg, pivot) for (vx, vy, vz) in corners]

            tc = [_xform_pt(vx, vy, vz) for (vx, vy, vz) in corners]

            face_defs = [
                ("front", (0, 1, 2, 3)),
                ("back", (5, 4, 7, 6)),
                ("right", (4, 0, 3, 7)),
                ("left", (1, 5, 6, 2)),
                ("top", (4, 5, 1, 0)),
                ("bottom", (3, 2, 6, 7)),
            ]

            for fname, (i0, i1, i2, i3) in face_defs:
                if only_back_and_front and fname not in ("front", "back"):
                    continue
                if fname not in uvs:
                    continue
                p0, p1, p2, p3 = tc[i0], tc[i1], tc[i2], tc[i3]
                q0 = _project(*p0)
                q1 = _project(*p1)
                q2 = _project(*p2)
                q3 = _project(*p3)
                area = (q1.x() - q0.x()) * (q2.y() - q0.y()) - (q1.y() - q0.y()) * (q2.x() - q0.x())
                if area <= 1.0:
                    continue

                ux, uy, uz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
                vx, vy, vz = p3[0] - p0[0], p3[1] - p0[1], p3[2] - p0[2]
                nx = -(uy * vz - uz * vy)
                ny = -(uz * vx - ux * vz)
                nz = -(ux * vy - uy * vx)
                nlen = math.sqrt(nx * nx + ny * ny + nz * nz) or 1.0
                dot = (nx * lx + ny * ly + nz * lz) / nlen
                shade = max(0.70, min(1.05, 0.84 + 0.22 * dot))

                su, sv, sw, sh = uvs[fname]
                crop = self._get_cached_crop(tex_src, su, sv, sw, sh, uv_scale)
                if crop is None or crop.isNull():
                    continue

                avg_z = (p0[2] + p1[2] + p2[2] + p3[2]) * 0.25
                faces_to_draw.append((avg_z, layer_bias, [q0, q1, q2, q3], crop, shade, False))

        def _add_tex_cuboid(
            x0: float,
            y0: float,
            z0: float,
            w: float,
            h: float,
            d: float,
            face_imgs: Dict[str, QImage],
            layer_bias: int = 2,
            tilt_x_deg: float = 0.0,
            tilt_z_deg: float = 0.0,
            pivot: Optional[Tuple[float, float, float]] = None,
            yaw_y_deg: float = 0.0,
            yaw_pivot: Optional[Tuple[float, float, float]] = None,
        ) -> None:
            x1, y1, z1 = x0 + w, y0 + h, z0 + d
            corners = [
                (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1),
                (x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),
            ]
            if yaw_pivot is not None and abs(yaw_y_deg) > 0.01:
                yr = math.radians(yaw_y_deg)
                cyr, syr = math.cos(yr), math.sin(yr)
                ypx, ypy, ypz = yaw_pivot
                corners = [
                    (
                        ypx + (vx - ypx) * cyr + (vz - ypz) * syr,
                        vy,
                        ypz - (vx - ypx) * syr + (vz - ypz) * cyr,
                    )
                    for (vx, vy, vz) in corners
                ]
            if pivot is not None and (abs(tilt_x_deg) > 0.01 or abs(tilt_z_deg) > 0.01):
                corners = [_rot_pt_pivot(vx, vy, vz, tilt_x_deg, tilt_z_deg, pivot) for (vx, vy, vz) in corners]
            tc = [_xform_pt(vx, vy, vz) for (vx, vy, vz) in corners]
            face_defs = (
                ("front", (0, 1, 2, 3)),
                ("back", (5, 4, 7, 6)),
                ("right", (4, 0, 3, 7)),
                ("left", (1, 5, 6, 2)),
                ("top", (4, 5, 1, 0)),
                ("bottom", (3, 2, 6, 7)),
            )
            for fname, (i0, i1, i2, i3) in face_defs:
                img = face_imgs.get(fname) or face_imgs.get("all")
                if img is None or img.isNull():
                    continue
                p0, p1, p2, p3 = tc[i0], tc[i1], tc[i2], tc[i3]
                q0, q1, q2, q3 = _project(*p0), _project(*p1), _project(*p2), _project(*p3)
                area = (q1.x() - q0.x()) * (q2.y() - q0.y()) - (q1.y() - q0.y()) * (q2.x() - q0.x())
                if area <= 1.0:
                    continue
                ux, uy, uz = p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]
                vx, vy, vz = p3[0] - p0[0], p3[1] - p0[1], p3[2] - p0[2]
                nx = -(uy * vz - uz * vy)
                ny = -(uz * vx - ux * vz)
                nz = -(ux * vy - uy * vx)
                nlen = math.sqrt(nx * nx + ny * ny + nz * nz) or 1.0
                dot = (nx * lx + ny * ly + nz * lz) / nlen
                shade = max(0.68, min(1.04, 0.85 + 0.22 * dot))
                avg_z = (p0[2] + p1[2] + p2[2] + p3[2]) * 0.25
                faces_to_draw.append((avg_z, layer_bias, [q0, q1, q2, q3], img, shade, False))

        def _add_double_quad(
            pts3: List[Tuple[float, float, float]],
            img_front: QImage,
            img_back: Optional[QImage] = None,
            layer_bias: int = 2,
            tilt_x_deg: float = 0.0,
            tilt_z_deg: float = 0.0,
            pivot: Optional[Tuple[float, float, float]] = None,
            is_cutout: bool = True,
            img_back_mir: Optional[QImage] = None,
        ) -> None:
            if pivot is not None and (abs(tilt_x_deg) > 0.01 or abs(tilt_z_deg) > 0.01):
                pts3 = [_rot_pt_pivot(vx, vy, vz, tilt_x_deg, tilt_z_deg, pivot) for (vx, vy, vz) in pts3]
            tc = [_xform_pt(vx, vy, vz) for (vx, vy, vz) in pts3]
            qs = [_project(*pt) for pt in tc]
            area = (qs[1].x() - qs[0].x()) * (qs[2].y() - qs[0].y()) - (qs[1].y() - qs[0].y()) * (qs[2].x() - qs[0].x())
            if abs(area) <= 1.2:
                return
            avg_z = (tc[0][2] + tc[1][2] + tc[2][2] + tc[3][2]) * 0.25
            if area > 0:
                faces_to_draw.append((avg_z, layer_bias, qs, img_front, 1.0, is_cutout))
            else:
                rev_img = img_back_mir if img_back_mir is not None else (img_back or img_front)
                faces_to_draw.append((avg_z, layer_bias, [qs[1], qs[0], qs[3], qs[2]], rev_img, 1.0 if is_cutout else 0.84, is_cutout))

        def _add_beam_3d(
            a: Tuple[float, float, float],
            b: Tuple[float, float, float],
            radius: float,
            tex: QImage,
            layer_bias: int = 3,
        ) -> None:
            dx_b, dy_b, dz_b = b[0] - a[0], b[1] - a[1], b[2] - a[2]
            blen = math.sqrt(dx_b * dx_b + dy_b * dy_b + dz_b * dz_b) or 1.0
            tx, ty, tz = dx_b / blen, dy_b / blen, dz_b / blen
            up = (0.0, 1.0, 0.0) if abs(ty) < 0.9 else (1.0, 0.0, 0.0)
            nx = ty * up[2] - tz * up[1]
            ny = tz * up[0] - tx * up[2]
            nz = tx * up[1] - ty * up[0]
            nl = math.sqrt(nx * nx + ny * ny + nz * nz) or 1.0
            nx, ny, nz = nx / nl, ny / nl, nz / nl
            bx = ty * nz - tz * ny
            by = tz * nx - tx * nz
            bz = tx * ny - ty * nx
            offsets = (
                ((nx + bx) * radius, (ny + by) * radius, (nz + bz) * radius),
                ((-nx + bx) * radius, (-ny + by) * radius, (-nz + bz) * radius),
                ((-nx - bx) * radius, (-ny - by) * radius, (-nz - bz) * radius),
                ((nx - bx) * radius, (ny - by) * radius, (nz - bz) * radius),
            )
            ring_a = [(a[0] + o[0], a[1] + o[1], a[2] + o[2]) for o in offsets]
            ring_b = [(b[0] + o[0], b[1] + o[1], b[2] + o[2]) for o in offsets]
            for idx_s in range(4):
                nxt = (idx_s + 1) % 4
                _add_double_quad([ring_a[idx_s], ring_b[idx_s], ring_b[nxt], ring_a[nxt]], tex, tex, layer_bias=layer_bias, is_cutout=False)

        # --- Articulated Character Cuboids (Walking / Hero Stride Pose) ---
        head_pivot = (0.0, 8.0, 0.0)
        _add_cuboid(-4, 0, -4, 8, 8, 8, _box_faces_uv(0, 0, 8, 8, 8), skin, scale_uv, 0, tilt_x_deg=head_nod, pivot=head_pivot)
        _add_cuboid(-4.45, -0.45, -4.45, 8.9, 8.9, 8.9, _box_faces_uv(32, 0, 8, 8, 8), skin, scale_uv, 1, tilt_x_deg=head_nod, pivot=head_pivot)

        # Torso
        _add_cuboid(-4, 8, -2, 8, 12, 4, _box_faces_uv(16, 16, 8, 12, 4), skin, scale_uv, 0)
        if is_modern:
            _add_cuboid(-4.28, 7.72, -2.28, 8.56, 12.56, 4.56, _box_faces_uv(16, 32, 8, 12, 4), skin, scale_uv, 1)

        # Right Arm (swings opposite to Right Leg)
        r_arm_piv = (-4.0 - arm_w * 0.5, 10.0, 0.0)
        _add_cuboid(-4.0 - arm_w, 8, -2, arm_w, 12, 4, _box_faces_uv(40, 16, arm_wi, 12, 4), skin, scale_uv, 0, tilt_x_deg=arm_swing, tilt_z_deg=3.5, pivot=r_arm_piv)
        if is_modern:
            _add_cuboid(-4.25 - arm_w, 7.75, -2.25, arm_w + 0.5, 12.5, 4.5, _box_faces_uv(40, 32, arm_wi, 12, 4), skin, scale_uv, 1, tilt_x_deg=arm_swing, tilt_z_deg=3.5, pivot=r_arm_piv)

        # Left Arm
        l_arm_piv = (4.0 + arm_w * 0.5, 10.0, 0.0)
        la_uv = _box_faces_uv(32, 48, arm_wi, 12, 4) if is_modern else _box_faces_uv(40, 16, arm_wi, 12, 4)
        _add_cuboid(4.0, 8, -2, arm_w, 12, 4, la_uv, skin, scale_uv, 0, tilt_x_deg=-arm_swing, tilt_z_deg=-3.5, pivot=l_arm_piv)
        if is_modern:
            _add_cuboid(3.75, 7.75, -2.25, arm_w + 0.5, 12.5, 4.5, _box_faces_uv(48, 48, arm_wi, 12, 4), skin, scale_uv, 1, tilt_x_deg=-arm_swing, tilt_z_deg=-3.5, pivot=l_arm_piv)

        # Right Leg
        r_leg_piv = (-2.0, 20.0, 0.0)
        _add_cuboid(-4, 20, -2, 4, 12, 4, _box_faces_uv(0, 16, 4, 12, 4), skin, scale_uv, 0, tilt_x_deg=-leg_swing, pivot=r_leg_piv)
        if is_modern:
            _add_cuboid(-4.24, 19.76, -2.24, 4.48, 12.48, 4.48, _box_faces_uv(0, 32, 4, 12, 4), skin, scale_uv, 1, tilt_x_deg=-leg_swing, pivot=r_leg_piv)

        # Left Leg
        l_leg_piv = (2.0, 20.0, 0.0)
        ll_uv = _box_faces_uv(16, 48, 4, 12, 4) if is_modern else _box_faces_uv(0, 16, 4, 12, 4)
        _add_cuboid(0, 20, -2, 4, 12, 4, ll_uv, skin, scale_uv, 0, tilt_x_deg=leg_swing, pivot=l_leg_piv)
        if is_modern:
            _add_cuboid(-0.24, 19.76, -2.24, 4.48, 12.48, 4.48, _box_faces_uv(0, 48, 4, 12, 4), skin, scale_uv, 1, tilt_x_deg=leg_swing, pivot=l_leg_piv)

        # --- 3D Dynamic Billowing Cape Behind Shoulders (hidden while Elytra Sync preview is active) ---
        if self._cape is not None and not self._cape.isNull() and not self._pro_elytra_sync:
            cw, ch = self._cape.width(), self._cape.height()
            is_std_cape = cw >= 64 and ch >= 32 and abs((cw / float(ch)) - 2.0) < 0.15
            if is_std_cape:
                cs = max(1, cw // 64)
                cape_uvs = {
                    "back": (1, 1, 10, 16),
                    "front": (12, 1, 10, 16),
                    "left": (11, 1, 1, 16),
                    "right": (0, 1, 1, 16),
                    "top": (1, 0, 10, 1),
                    "bottom": (11, 0, 10, 1),
                }
                _add_cuboid(
                    -5.0, 8.2, -3.2, 10.0, 16.0, 1.0,
                    cape_uvs, self._cape, cs, 0,
                    tilt_x_deg=cape_billow, pivot=(0.0, 8.2, -2.2),
                )
            else:
                cape_uvs = {
                    "back": (0, 0, cw, ch),
                    "front": (0, 0, cw, ch),
                }
                _add_cuboid(
                    -5.0, 8.2, -3.2, 10.0, 16.0, 1.0,
                    cape_uvs, self._cape, 1, 0,
                    tilt_x_deg=cape_billow, pivot=(0.0, 8.2, -2.2),
                    only_back_and_front=True,
                )

        # --- PRO 3D Cosmetics (True Depth-Sorted Pixel-Art Textured Geometry) ---
        cos_kind = self._pro_cosmetic_3d
        # 1) Elytra Sync: Cape-mapped 3D folded Elytra wings flanking the spine
        if self._pro_elytra_sync and self._cape is not None and not self._cape.isNull():
            cw, ch = self._cape.width(), self._cape.height()
            is_std_c = cw >= 64 and ch >= 32 and abs((cw / float(ch)) - 2.0) < 0.15
            if is_std_c:
                cs = max(1, cw // 64)
                wing_crop_l = self._get_cached_crop(self._cape, 1, 1, 5, 16, cs)
                wing_crop_r = self._get_cached_crop(self._cape, 6, 1, 5, 16, cs)
            else:
                wing_crop_l = self._get_cached_crop(self._cape, 0, 0, max(1, cw // 2), ch, 1)
                wing_crop_r = self._get_cached_crop(self._cape, max(0, cw // 2), 0, max(1, cw - cw // 2), ch, 1)
            if wing_crop_l is not None and wing_crop_r is not None:
                for side in (-1.0, 1.0):
                    wc = wing_crop_l if side < 0 else wing_crop_r
                    piv_e = (side * 1.4, 8.8, -2.8)
                    _add_tex_cuboid(
                        (side * 1.6) - (0.0 if side > 0 else 4.8),
                        8.8, -3.65, 4.8, 13.6, 0.75,
                        {"all": wc},
                        layer_bias=2,
                        tilt_x_deg=-10.0,
                        tilt_z_deg=-side * 12.0,
                        pivot=piv_e,
                    )

        # 2) Textured 3D Accessories synced into depth-sorted faces
        if cos_kind != "None":
            cos_tex = self._get_cosmetic_textures(self._pro_cosmetic_color)

            if cos_kind == "Royal Crown":
                c_band = cos_tex["crown_band"]
                c_spire = cos_tex["crown_spire"]
                c_velvet = cos_tex["crown_velvet"]
                _add_tex_cuboid(
                    -4.62, -1.35, -4.62, 9.24, 1.72, 9.24,
                    {"front": c_band, "back": c_band, "left": c_band, "right": c_band, "top": c_velvet, "bottom": c_velvet},
                    layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot,
                )
                spire_coords = [
                    (-4.65, -4.65, 1.45, True), (3.20, -4.65, 1.45, True),
                    (-4.65, 3.20, 1.45, True), (3.20, 3.20, 1.45, True),
                    (-0.78, -4.65, 1.56, False), (-0.78, 3.09, 1.56, False),
                    (-4.65, -0.78, 1.56, False), (3.09, -0.78, 1.56, False),
                ]
                for sx, sz, sw, is_corner in spire_coords:
                    sh = 2.05 if not is_corner else 1.72
                    _add_tex_cuboid(
                        sx, -1.35 - sh, sz, sw, sh, sw,
                        {"all": c_spire},
                        layer_bias=4, tilt_x_deg=head_nod, pivot=head_pivot,
                    )

            elif cos_kind == "Halo":
                h_seg = cos_tex["halo_seg"]
                bob_h = math.sin(phase * 1.6) * 0.25
                spin_h = (phase * 0.35) % math.tau
                r_in = 4.10
                r_out = 5.10
                y_top = -2.85 + bob_h
                y_bot = -1.95 + bob_h
                segs = 16
                for idx_h in range(segs):
                    a0 = (idx_h / float(segs)) * math.tau + spin_h
                    a1 = ((idx_h + 1) / float(segs)) * math.tau + spin_h
                    c0, s0 = math.cos(a0), math.sin(a0)
                    c1, s1 = math.cos(a1), math.sin(a1)
                    o0_t = (c0 * r_out, y_top, s0 * r_out)
                    o1_t = (c1 * r_out, y_top, s1 * r_out)
                    o1_b = (c1 * r_out, y_bot, s1 * r_out)
                    o0_b = (c0 * r_out, y_bot, s0 * r_out)
                    i0_t = (c0 * r_in, y_top, s0 * r_in)
                    i1_t = (c1 * r_in, y_top, s1 * r_in)
                    i1_b = (c1 * r_in, y_bot, s1 * r_in)
                    i0_b = (c0 * r_in, y_bot, s0 * r_in)
                    _add_double_quad([o0_t, o1_t, o1_b, o0_b], h_seg, h_seg, layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot, is_cutout=False)
                    _add_double_quad([i1_t, i0_t, i0_b, i1_b], h_seg, h_seg, layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot, is_cutout=False)
                    _add_double_quad([i0_t, i1_t, o1_t, o0_t], h_seg, h_seg, layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot, is_cutout=False)
                    _add_double_quad([o0_b, o1_b, i1_b, i0_b], h_seg, h_seg, layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot, is_cutout=False)
                h_spk = cos_tex["halo_spark"]
                for idx_s in range(4):
                    ang_s = (idx_s / 4.0) * math.tau - spin_h * 1.4
                    sx_s = math.cos(ang_s) * 5.95
                    sz_s = math.sin(ang_s) * 5.95
                    sy_s = -2.40 + bob_h + math.sin(phase * 2.2 + idx_s) * 0.30
                    pts_s = [
                        _rot_pt_pivot(sx_s - 0.55, sy_s - 0.55, sz_s, head_nod, 0.0, head_pivot),
                        _rot_pt_pivot(sx_s + 0.55, sy_s - 0.55, sz_s, head_nod, 0.0, head_pivot),
                        _rot_pt_pivot(sx_s + 0.55, sy_s + 0.55, sz_s, head_nod, 0.0, head_pivot),
                        _rot_pt_pivot(sx_s - 0.55, sy_s + 0.55, sz_s, head_nod, 0.0, head_pivot),
                    ]
                    _add_double_quad(pts_s, h_spk, h_spk, layer_bias=4, is_cutout=True)

            elif cos_kind == "Dragon Wings":
                d_bone = cos_tex["dragon_bone"]
                d_mem = cos_tex["dragon_mem"]
                d_mem_b = cos_tex["dragon_mem_back"]
                d_mem_bm = cos_tex["dragon_mem_back_mir"]
                flap = math.sin(phase * 1.4) * 1.35
                for side in (-1.0, 1.0):
                    sh_pt = (side * 2.1, 9.2, -2.4)
                    elb = (side * 6.8, 5.4 + flap * 0.45, -5.0)
                    tip = (side * 15.2, 4.1 + flap, -7.8)
                    mid_f = (side * 11.4, 15.8 + flap * 0.65, -6.5)
                    inn_f = (side * 6.8, 17.6 + flap * 0.3, -5.0)
                    root_l = (side * 2.1, 16.0, -2.4)
                    _add_beam_3d(sh_pt, elb, 0.56, d_bone, layer_bias=4)
                    _add_beam_3d(elb, tip, 0.44, d_bone, layer_bias=4)
                    _add_beam_3d(elb, mid_f, 0.32, d_bone, layer_bias=4)
                    _add_beam_3d(elb, inn_f, 0.30, d_bone, layer_bias=4)
                    _add_beam_3d(elb, (side * 7.1, 3.8 + flap * 0.5, -5.3), 0.34, d_bone, layer_bias=4)
                    _add_double_quad([sh_pt, elb, inn_f, root_l], d_mem, d_mem_b, layer_bias=3, is_cutout=True, img_back_mir=d_mem_bm)
                    _add_double_quad([elb, tip, mid_f, inn_f], d_mem, d_mem_b, layer_bias=3, is_cutout=True, img_back_mir=d_mem_bm)

            elif cos_kind == "Angel Wings":
                a_prim = cos_tex["angel_prim"]
                a_prim_b = cos_tex["angel_prim_back"]
                a_prim_bm = cos_tex["angel_prim_back_mir"]
                a_cov = cos_tex["angel_cov"]
                a_cov_b = cos_tex["angel_cov_back"]
                a_cov_bm = cos_tex["angel_cov_back_mir"]
                flap = math.sin(phase * 1.4) * 1.15
                for side in (-1.0, 1.0):
                    sh_pt = (side * 2.0, 9.1, -2.45)
                    up_out = (side * 13.8, 4.0 + flap, -7.2)
                    lo_out = (side * 12.6, 18.8 + flap * 0.55, -6.6)
                    lo_in = (side * 2.2, 17.2, -2.8)
                    _add_double_quad([sh_pt, up_out, lo_out, lo_in], a_prim, a_prim_b, layer_bias=3, is_cutout=True, img_back_mir=a_prim_bm)
                    c_sh = (side * 2.2, 8.6, -2.75)
                    c_out = (side * 9.8, 5.2 + flap * 0.65, -6.4)
                    c_lo = (side * 9.0, 13.2 + flap * 0.4, -5.8)
                    c_in = (side * 2.3, 12.6, -3.0)
                    _add_double_quad([c_sh, c_out, c_lo, c_in], a_cov, a_cov_b, layer_bias=4, is_cutout=True, img_back_mir=a_cov_bm)

            elif cos_kind == "Shoulder Companion":
                bob_c = math.sin(phase * 2.0) * 0.65
                cy_c = 4.6 + bob_c
                cx_c = -7.0
                cz_c = 0.3
                c_face = cos_tex["comp_face"]
                c_side = cos_tex["comp_side"]
                c_body = cos_tex["comp_body"]
                c_wing = cos_tex["comp_wing"]
                c_wing_m = cos_tex["comp_wing_mir"]
                _add_tex_cuboid(
                    cx_c - 1.8, cy_c - 1.8, cz_c - 1.8, 3.6, 3.6, 3.6,
                    {"front": c_face, "back": c_side, "left": c_side, "right": c_side, "top": c_side, "bottom": c_side},
                    layer_bias=3, yaw_y_deg=12.0, yaw_pivot=(cx_c, cy_c, cz_c),
                )
                for es in (-1.05, 0.35):
                    _add_tex_cuboid(
                        cx_c + es, cy_c - 2.6, cz_c - 0.35, 0.75, 0.9, 0.75,
                        {"all": c_side}, layer_bias=4, yaw_y_deg=12.0, yaw_pivot=(cx_c, cy_c, cz_c),
                    )
                _add_tex_cuboid(
                    cx_c - 1.15, cy_c + 1.85, cz_c - 0.95, 2.3, 2.6, 1.9,
                    {"all": c_body}, layer_bias=3, yaw_y_deg=12.0, yaw_pivot=(cx_c, cy_c, cz_c),
                )
                w_flap = math.sin(phase * 4.5) * 0.7
                for ws in (-1.0, 1.0):
                    p_w = [
                        (cx_c + ws * 0.5, cy_c + 1.9, cz_c - 1.0),
                        (cx_c + ws * 3.1, cy_c + 0.6 + w_flap, cz_c - 2.3),
                        (cx_c + ws * 2.8, cy_c + 3.6 + w_flap * 0.6, cz_c - 2.1),
                        (cx_c + ws * 0.6, cy_c + 3.8, cz_c - 1.0),
                    ]
                    _add_double_quad(p_w, c_wing, c_wing, layer_bias=4, is_cutout=True, img_back_mir=c_wing_m)

            elif cos_kind == "Santa Hat":
                s_fur = cos_tex["santa_fur"]
                s_red = cos_tex["santa_red"]
                s_pom = cos_tex["santa_pom"]
                # Plush white brim sitting cleanly around top of head & outer hat layer
                _add_tex_cuboid(
                    -4.85, -1.75, -4.85, 9.70, 2.15, 9.70,
                    {"all": s_fur},
                    layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot,
                )
                # Stepped red velvet tiers leaning back-right (-Z, +X)
                _add_tex_cuboid(
                    -4.15, -3.55, -4.15, 8.30, 1.85, 8.30,
                    {"all": s_red},
                    layer_bias=3, tilt_x_deg=head_nod, pivot=head_pivot,
                )
                _add_tex_cuboid(
                    -3.05, -5.25, -3.45, 6.50, 1.80, 6.50,
                    {"all": s_red},
                    layer_bias=4, tilt_x_deg=head_nod, pivot=head_pivot,
                )
                _add_tex_cuboid(
                    -1.75, -6.65, -3.20, 4.40, 1.55, 4.40,
                    {"all": s_red},
                    layer_bias=4, tilt_x_deg=head_nod, pivot=head_pivot,
                )
                # Drooping tail curving behind the right side of the head
                _add_tex_cuboid(
                    -0.10, -6.10, -4.80, 2.50, 2.30, 2.50,
                    {"all": s_red},
                    layer_bias=4, tilt_x_deg=head_nod, pivot=head_pivot,
                )
                # Fluffy white pom-pom
                _add_tex_cuboid(
                    0.20, -4.25, -5.85, 2.20, 2.20, 2.20,
                    {"all": s_pom},
                    layer_bias=5, tilt_x_deg=head_nod, pivot=head_pivot,
                )

        # Painter's algorithm: back-to-front by avg_z, then base layer before overlay
        faces_to_draw.sort(key=lambda item: (item[0], item[1]))

        shaded_cache = self._shaded_cache

        p.save()
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, False)
        for _az, _lb, pts, crop, shade, is_cutout in faces_to_draw:
            src_poly = QPolygonF([
                QPointF(0.0, 0.0),
                QPointF(float(crop.width()), 0.0),
                QPointF(float(crop.width()), float(crop.height())),
                QPointF(0.0, float(crop.height())),
            ])
            dst_poly = QPolygonF(pts)
            xform = _quad_to_quad(src_poly, dst_poly)
            if xform is None:
                continue
            tex_draw = crop
            if not is_cutout and shade < 0.99:
                dark_a = (int(min(95, (1.0 - shade) * 230)) // 8) * 8
                if dark_a >= 8:
                    s_key = (id(crop), dark_a)
                    cached_s = shaded_cache.get(s_key)
                    if cached_s is None:
                        cached_s = crop.copy()
                        sp = QPainter(cached_s)
                        sp.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceAtop)
                        sp.fillRect(0, 0, cached_s.width(), cached_s.height(), QColor(0, 0, 0, dark_a))
                        sp.end()
                        shaded_cache[s_key] = cached_s
                        while len(shaded_cache) > 220:
                            shaded_cache.popitem(last=False)
                    else:
                        shaded_cache.move_to_end(s_key)
                    tex_draw = cached_s
            p.save()
            p.setClipRect(dst_poly.boundingRect().adjusted(-1.0, -1.0, 1.0, 1.0), Qt.ClipOperation.IntersectClip)
            p.setTransform(xform, True)
            p.drawImage(0, 0, tex_draw)
            p.restore()
        p.restore()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        r = QRectF(self.rect())

        # During live window resize dragging, skip expensive radial gradients & 3D software rasterization!
        if self._is_resizing:
            if self._stage_bg_pm is not None:
                p.drawPixmap(self.rect(), self._stage_bg_pm, self._stage_bg_pm.rect())
            else:
                p.fillRect(r, _hex_col(self._bg_hex))
            p.setPen(QPen(_hex_col(self._border_hex, 210), 1.0))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 14.0, 14.0)
            p.end()
            return

        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        bg_pm = self._get_stage_bg(self.width(), self.height())
        p.drawPixmap(0, 0, bg_pm)

        path = QPainterPath()
        path.addRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 14.0, 14.0)
        p.save()
        p.setClipPath(path)

        if self._loading and not self._has_real_skin:
            # Sleek translucent silhouette placeholder — NO default Steve flash!
            cx = r.center().x()
            cy = r.center().y() - 12
            p.setBrush(_hex_col(self._accent, 28))
            p.setPen(QPen(_hex_col(self._accent, 90), 1.2))
            p.drawRoundedRect(QRectF(cx - 22, cy - 78, 44, 44), 6, 6)
            p.drawRoundedRect(QRectF(cx - 22, cy - 30, 44, 66), 6, 6)
            p.drawRoundedRect(QRectF(cx - 42, cy - 30, 18, 64), 5, 5)
            p.drawRoundedRect(QRectF(cx + 24, cy - 30, 18, 64), 5, 5)
            p.drawRoundedRect(QRectF(cx - 22, cy + 40, 20, 62), 5, 5)
            p.drawRoundedRect(QRectF(cx + 2, cy + 40, 20, 62), 5, 5)
            p.setPen(_hex_col(self._accent))
            p.setFont(_wfont(9, 700))
            p.drawText(QRectF(0, r.bottom() - 28, r.width(), 20), Qt.AlignmentFlag.AlignCenter, "Loading your skin...")
        elif self._skin is not None:
            if self._view_mode == "3d":
                self._draw_3d_character(p, r)
                p.setPen(_hex_col(self._text_sub, 165))
                p.setFont(_wfont(8, 600))
                p.drawText(QRectF(0, r.bottom() - 24, r.width(), 18), Qt.AlignmentFlag.AlignCenter, "Drag to rotate 360°")
            else:
                self._draw_2d_character(p, r)
        else:
            p.setPen(_hex_col(self._text_sub, 180))
            p.setFont(_wfont(9, 600))
            p.drawText(r, Qt.AlignmentFlag.AlignCenter, "Sign in to preview your skin")

        p.restore()
        p.setPen(QPen(_hex_col(self._border_hex, 210), 1.0))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 14.0, 14.0)
        p.end()

    def _draw_2d_character(self, p: QPainter, r: QRectF) -> None:
        if self._skin is None:
            return
        px = max(5, min(9, int((self.height() - 78) / 32)))
        cx = int(r.center().x())
        top_y = int((self.height() - 32 * px) / 2) - 4

        squash = max(0.25, abs(1.0 - 2.0 * self._flip_t))
        show_back_now = self._flip_t >= 0.5

        p.save()
        p.translate(cx, top_y + 16 * px)
        p.scale(squash, 1.0)
        p.translate(-cx, -(top_y + 16 * px))

        arm_w = 3 if self._variant == "slim" else 4
        is_modern = self._skin.height() >= 64

        head_r = QRect(cx - 4 * px, top_y, 8 * px, 8 * px)
        body_r = QRect(cx - 4 * px, top_y + 8 * px, 8 * px, 12 * px)
        l_arm_r = QRect(cx - (4 + arm_w) * px, top_y + 8 * px, arm_w * px, 12 * px)
        r_arm_r = QRect(cx + 4 * px, top_y + 8 * px, arm_w * px, 12 * px)
        l_leg_r = QRect(cx - 4 * px, top_y + 20 * px, 4 * px, 12 * px)
        r_leg_r = QRect(cx, top_y + 20 * px, 4 * px, 12 * px)

        if not show_back_now and self._cape is not None and not self._pro_elytra_sync:
            cape_tex = _extract_cape_rect(self._cape)
            if not cape_tex.isNull():
                cape_dst = QRect(cx - 5 * px, top_y + 9 * px, 10 * px, 16 * px)
                p.drawImage(
                    cape_dst.topLeft(),
                    cape_tex.scaled(cape_dst.width(), cape_dst.height(), Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation),
                )

        if not show_back_now:
            self._draw_part_2d(p, QRect(8, 8, 8, 8), head_r)
            self._draw_part_2d(p, QRect(40, 8, 8, 8), head_r)
            self._draw_part_2d(p, QRect(20, 20, 8, 12), body_r)
            if is_modern:
                self._draw_part_2d(p, QRect(20, 36, 8, 12), body_r)
            self._draw_part_2d(p, QRect(44, 20, arm_w, 12), l_arm_r)
            if is_modern:
                self._draw_part_2d(p, QRect(44, 36, arm_w, 12), l_arm_r)
                self._draw_part_2d(p, QRect(36, 52, arm_w, 12), r_arm_r)
                self._draw_part_2d(p, QRect(52, 52, arm_w, 12), r_arm_r)
                self._draw_part_2d(p, QRect(4, 20, 4, 12), l_leg_r)
                self._draw_part_2d(p, QRect(4, 36, 4, 12), l_leg_r)
                self._draw_part_2d(p, QRect(20, 52, 4, 12), r_leg_r)
                self._draw_part_2d(p, QRect(4, 52, 4, 12), r_leg_r)
            else:
                self._draw_part_2d(p, QRect(44, 20, arm_w, 12), r_arm_r)
                self._draw_part_2d(p, QRect(4, 20, 4, 12), l_leg_r)
                self._draw_part_2d(p, QRect(4, 20, 4, 12), r_leg_r)
        else:
            self._draw_part_2d(p, QRect(24, 8, 8, 8), head_r)
            self._draw_part_2d(p, QRect(56, 8, 8, 8), head_r)
            self._draw_part_2d(p, QRect(32, 20, 8, 12), body_r)
            if is_modern:
                self._draw_part_2d(p, QRect(32, 36, 8, 12), body_r)
                self._draw_part_2d(p, QRect(40 + arm_w, 52, arm_w, 12), l_arm_r)
                self._draw_part_2d(p, QRect(56 + arm_w, 52, arm_w, 12), l_arm_r)
                self._draw_part_2d(p, QRect(48 + arm_w, 20, arm_w, 12), r_arm_r)
                self._draw_part_2d(p, QRect(48 + arm_w, 36, arm_w, 12), r_arm_r)
                self._draw_part_2d(p, QRect(28, 52, 4, 12), l_leg_r)
                self._draw_part_2d(p, QRect(12, 52, 4, 12), l_leg_r)
                self._draw_part_2d(p, QRect(12, 20, 4, 12), r_leg_r)
                self._draw_part_2d(p, QRect(12, 36, 4, 12), r_leg_r)
            else:
                self._draw_part_2d(p, QRect(52, 20, arm_w, 12), l_arm_r)
                self._draw_part_2d(p, QRect(52, 20, arm_w, 12), r_arm_r)
                self._draw_part_2d(p, QRect(12, 20, 4, 12), l_leg_r)
                self._draw_part_2d(p, QRect(12, 20, 4, 12), r_leg_r)

            if self._cape is not None and not self._pro_elytra_sync:
                cape_tex = _extract_cape_rect(self._cape)
                if not cape_tex.isNull():
                    cape_dst = QRect(cx - 5 * px, top_y + 8 * px, 10 * px, 16 * px)
                    p.drawImage(
                        cape_dst.topLeft(),
                        cape_tex.scaled(cape_dst.width(), cape_dst.height(), Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation),
                    )
                    p.setPen(QPen(QColor(0, 0, 0, 85), 1.0))
                    p.setBrush(Qt.BrushStyle.NoBrush)
                    p.drawRect(cape_dst)
        # 2D Cosmetics badge/preview overlay so 2D stage also matches textured accessories
        cos_kind = self._pro_cosmetic_3d
        if cos_kind != "None":
            cos_tex = self._get_cosmetic_textures(self._pro_cosmetic_color)
            if cos_kind == "Dragon Wings" and (show_back_now or not show_back_now):
                w_img = cos_tex["dragon_mem"]
                w_px = int(8.5 * px)
                w_py = int(11.0 * px)
                p.drawImage(QRect(cx + 3 * px, top_y + 7 * px, w_px, w_py), w_img)
                p.drawImage(QRect(cx - 3 * px - w_px, top_y + 7 * px, w_px, w_py), w_img.mirrored(True, False))
            elif cos_kind == "Angel Wings":
                w_img = cos_tex["angel_prim"]
                w_px = int(8.5 * px)
                w_py = int(11.0 * px)
                p.drawImage(QRect(cx + 3 * px, top_y + 7 * px, w_px, w_py), w_img)
                p.drawImage(QRect(cx - 3 * px - w_px, top_y + 7 * px, w_px, w_py), w_img.mirrored(True, False))
            elif cos_kind == "Royal Crown":
                p.drawImage(QRect(cx - 4 * px, top_y - int(1.6 * px), 8 * px, int(2.2 * px)), cos_tex["crown_band"])
                for sx in (-4, -1, 2):
                    p.drawImage(QRect(cx + sx * px, top_y - int(3.2 * px), int(1.6 * px), int(1.8 * px)), cos_tex["crown_spire"])
            elif cos_kind == "Halo":
                p.save()
                p.setBrush(Qt.BrushStyle.NoBrush)
                hc = QColor(self._pro_cosmetic_color)
                glow_pen = QPen(QColor(hc.red(), hc.green(), hc.blue(), 190), max(2.2, 0.9 * px))
                core_pen = QPen(QColor(255, 252, 228, 245), max(1.1, 0.42 * px))
                p.setPen(glow_pen)
                halo_rect = QRectF(cx - 4.4 * px, top_y - 2.9 * px, 8.8 * px, 2.0 * px)
                p.drawEllipse(halo_rect)
                p.setPen(core_pen)
                p.drawEllipse(halo_rect)
                p.restore()
            elif cos_kind == "Shoulder Companion":
                cw_s = int(3.8 * px)
                p.drawImage(QRect(cx - (6 + 3) * px, top_y + int(3.6 * px), cw_s, cw_s), cos_tex["comp_face"])
            elif cos_kind == "Santa Hat":
                p.drawImage(QRect(cx - int(4.6 * px), top_y - int(1.6 * px), int(9.2 * px), int(2.0 * px)), cos_tex["santa_fur"])
                p.drawImage(QRect(cx - int(3.9 * px), top_y - int(3.5 * px), int(7.8 * px), int(2.0 * px)), cos_tex["santa_red"])
                p.drawImage(QRect(cx - int(2.4 * px), top_y - int(5.4 * px), int(5.4 * px), int(2.0 * px)), cos_tex["santa_red"])
                p.drawImage(QRect(cx + int(1.8 * px), top_y - int(4.5 * px), int(2.2 * px), int(2.2 * px)), cos_tex["santa_pom"])
        p.restore()


# ---------------------------------------------------------------------------
# Custom Obsidian Glass Color Picker Dialog (Replaces legacy Windows QColorDialog)
# ---------------------------------------------------------------------------

class _SVCanvas(QWidget):
    changed = pyqtSignal(float, float)

    def __init__(self, hue: float = 0.0, sat: float = 1.0, val: float = 1.0, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._hue = hue
        self._sat = sat
        self._val = val
        self.setFixedSize(256, 176)
        self.setCursor(Qt.CursorShape.CrossCursor)

    def set_hsv(self, hue: float, sat: float, val: float) -> None:
        self._hue = max(0.0, min(1.0, hue))
        self._sat = max(0.0, min(1.0, sat))
        self._val = max(0.0, min(1.0, val))
        self.update()

    def _pick_at(self, pos: QPointF) -> None:
        w = max(1, self.width() - 1)
        h = max(1, self.height() - 1)
        self._sat = max(0.0, min(1.0, pos.x() / w))
        self._val = max(0.0, min(1.0, 1.0 - (pos.y() / h)))
        self.update()
        self.changed.emit(self._sat, self._val)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self._pick_at(event.position())
            event.accept()

    def mouseMoveEvent(self, event) -> None:
        if event.buttons() & Qt.MouseButton.LeftButton:
            self._pick_at(event.position())
            event.accept()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(0.0, 0.0, float(self.width()), float(self.height()))
        clip = QPainterPath()
        clip.addRoundedRect(r, 10.0, 10.0)
        p.setClipPath(clip)

        base_hue = QColor.fromHsvF(self._hue, 1.0, 1.0)
        h_grad = QLinearGradient(r.topLeft(), r.topRight())
        h_grad.setColorAt(0.0, QColor(255, 255, 255))
        h_grad.setColorAt(1.0, base_hue)
        p.fillRect(r, h_grad)

        v_grad = QLinearGradient(r.topLeft(), r.bottomLeft())
        v_grad.setColorAt(0.0, QColor(0, 0, 0, 0))
        v_grad.setColorAt(1.0, QColor(0, 0, 0, 255))
        p.fillRect(r, v_grad)

        kx = self._sat * r.width()
        ky = (1.0 - self._val) * r.height()
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.setPen(QPen(QColor(0, 0, 0, 210), 3.0))
        p.drawEllipse(QPointF(kx, ky), 6.5, 6.5)
        p.setPen(QPen(QColor(255, 255, 255, 250), 1.8))
        p.drawEllipse(QPointF(kx, ky), 6.5, 6.5)

        p.setClipping(False)
        p.setPen(QPen(QColor(255, 255, 255, 38), 1.0))
        p.drawRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 10.0, 10.0)
        p.end()


class _SpectrumSlider(QWidget):
    changed = pyqtSignal(float)

    def __init__(self, mode: str = "hue", value: float = 0.0, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._mode = mode
        self._value = max(0.0, min(1.0, value))
        self._tint = QColor("#EF4444")
        self.setFixedSize(256, 18)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

    def set_value(self, val: float) -> None:
        self._value = max(0.0, min(1.0, val))
        self.update()

    def set_tint(self, col: QColor) -> None:
        self._tint = QColor(col.red(), col.green(), col.blue())
        self.update()

    def _pick_at(self, pos: QPointF) -> None:
        self._value = max(0.0, min(1.0, pos.x() / max(1, self.width() - 1)))
        self.update()
        self.changed.emit(self._value)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self._pick_at(event.position())
            event.accept()

    def mouseMoveEvent(self, event) -> None:
        if event.buttons() & Qt.MouseButton.LeftButton:
            self._pick_at(event.position())
            event.accept()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(0.0, 2.0, float(self.width()), float(self.height() - 4))
        clip = QPainterPath()
        clip.addRoundedRect(r, 7.0, 7.0)
        p.setClipPath(clip)

        if self._mode == "hue":
            grad = QLinearGradient(r.topLeft(), r.topRight())
            for i in range(7):
                grad.setColorAt(i / 6.0, QColor.fromHsvF(min(0.999, i / 6.0), 1.0, 1.0))
            p.fillRect(r, grad)
        else:
            for xx in range(0, self.width(), 6):
                for yy in range(0, self.height(), 6):
                    c = QColor("#2A3142") if ((xx // 6 + yy // 6) % 2 == 0) else QColor("#181D28")
                    p.fillRect(xx, yy, 6, 6, c)
            grad = QLinearGradient(r.topLeft(), r.topRight())
            grad.setColorAt(0.0, QColor(self._tint.red(), self._tint.green(), self._tint.blue(), 0))
            grad.setColorAt(1.0, QColor(self._tint.red(), self._tint.green(), self._tint.blue(), 255))
            p.fillRect(r, grad)

        p.setClipping(False)
        p.setPen(QPen(QColor(255, 255, 255, 36), 1.0))
        p.drawRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 7.0, 7.0)

        kx = max(6.0, min(float(self.width()) - 6.0, self._value * self.width()))
        p.setPen(QPen(QColor(0, 0, 0, 210), 1.5))
        p.setBrush(QColor("#FFFFFF"))
        p.drawRoundedRect(QRectF(kx - 4.0, 0.5, 8.0, float(self.height()) - 1.0), 4.0, 4.0)
        p.end()


class LowCoreColorPickerDialog(QDialog):
    """Sleek LowCore Obsidian Glass color picker replacing legacy OS QColorDialog."""

    SWATCHES = (
        "#EF4444", "#F59E0B", "#10B981", "#06B6D4",
        "#3B82F6", "#A855F7", "#EC4899", "#F8FAFC",
    )

    def __init__(
        self,
        initial: QColor,
        title: str,
        theme: Dict[str, Any],
        with_alpha: bool = False,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._with_alpha = bool(with_alpha)
        self._theme = theme
        self._drag_pos: Optional[QPoint] = None
        self._updating_hex = False

        h, s, v, a = initial.getHsvF()
        self._h = 0.0 if h < 0 else float(h)
        self._s = float(s)
        self._v = float(v)
        self._a = float(a) if self._with_alpha else 1.0

        self.setWindowFlags(Qt.WindowType.FramelessWindowHint | Qt.WindowType.Dialog)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setModal(True)

        bg = str(theme.get("card_bg", "#121721"))
        bd = str(theme.get("border", "#243044"))
        txt = str(theme.get("text", "#F8FAFC"))
        sub = str(theme.get("text_sub", "#94A3B8"))
        ac = str(theme.get("accent", "#EF4444"))
        ac_txt = _contrast_ink(ac)
        inp = str(theme.get("input_bg", "#0B0E14"))
        pill = str(theme.get("pill_bg", "#161D29"))

        outer = QVBoxLayout(self)
        outer.setContentsMargins(10, 10, 10, 10)

        shell = QFrame()
        shell.setObjectName("lcColorModal")
        shell.setStyleSheet(
            f"QFrame#lcColorModal {{ background: {bg}; border: 1px solid {bd}; border-radius: 16px; }}"
        )
        root = QVBoxLayout(shell)
        root.setContentsMargins(16, 14, 16, 16)
        root.setSpacing(12)

        # Custom draggable header
        hdr = QHBoxLayout()
        hdr.setSpacing(8)
        dot = QLabel("◆")
        dot.setFont(_wfont(10, 800))
        dot.setStyleSheet(f"color: {ac}; background: transparent; border: none;")
        hdr.addWidget(dot)

        title_lbl = QLabel(title or "Choose Color")
        title_lbl.setFont(_wfont(11, 800))
        title_lbl.setStyleSheet(f"color: {txt}; background: transparent; border: none;")
        hdr.addWidget(title_lbl, 1)

        btn_x = QPushButton("✕")
        btn_x.setFixedSize(26, 26)
        btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_x.setStyleSheet(
            f"QPushButton {{ background: {pill}; color: {sub}; border: 1px solid {bd}; border-radius: 13px; font-weight: 800; }}"
            f"QPushButton:hover {{ color: {txt}; border-color: {ac}; }}"
        )
        btn_x.clicked.connect(self.reject)
        hdr.addWidget(btn_x)
        root.addLayout(hdr)

        # SV Square + Hue + optional Alpha
        self._sv = _SVCanvas(self._h, self._s, self._v)
        self._sv.changed.connect(self._on_sv_changed)
        root.addWidget(self._sv)

        self._hue_bar = _SpectrumSlider("hue", self._h)
        self._hue_bar.changed.connect(self._on_hue_changed)
        root.addWidget(self._hue_bar)

        self._alpha_bar: Optional[_SpectrumSlider] = None
        if self._with_alpha:
            self._alpha_bar = _SpectrumSlider("alpha", self._a)
            self._alpha_bar.changed.connect(self._on_alpha_changed)
            root.addWidget(self._alpha_bar)

        # Quick curated presets
        sw_row = QHBoxLayout()
        sw_row.setSpacing(6)
        for sw_hex in self.SWATCHES:
            sb = QPushButton("")
            sb.setFixedSize(25, 22)
            sb.setCursor(Qt.CursorShape.PointingHandCursor)
            sb.setStyleSheet(
                f"QPushButton {{ background: {sw_hex}; border: 1px solid rgba(255,255,255,0.22); border-radius: 6px; }}"
                f"QPushButton:hover {{ border: 2px solid #FFFFFF; }}"
            )
            sb.clicked.connect(lambda _c=False, hx=sw_hex: self._apply_hex_str(hx))
            sw_row.addWidget(sb)
        sw_row.addStretch(1)
        root.addLayout(sw_row)

        # Live Swatch + Full-Width Hex Input + RGB Info
        meta_row = QHBoxLayout()
        meta_row.setSpacing(10)

        self._preview = QFrame()
        self._preview.setFixedSize(36, 36)
        meta_row.addWidget(self._preview)

        self._hex_edit = QLineEdit()
        self._hex_edit.setFixedHeight(36)
        self._hex_edit.setMinimumWidth(118)
        self._hex_edit.setFont(_wfont(10, 700))
        self._hex_edit.setStyleSheet(
            f"QLineEdit {{ background: {inp}; color: {txt}; border: 1px solid {bd}; "
            f"border-radius: 9px; padding: 0 10px; font-family: 'Consolas', monospace; }}"
            f"QLineEdit:focus {{ border-color: {ac}; }}"
        )
        self._hex_edit.textEdited.connect(self._on_hex_typed)
        meta_row.addWidget(self._hex_edit, 1)

        self._rgb_lbl = QLabel("")
        self._rgb_lbl.setFont(_wfont(8, 700))
        self._rgb_lbl.setStyleSheet(f"color: {sub}; background: transparent; border: none;")
        meta_row.addWidget(self._rgb_lbl)
        root.addLayout(meta_row)

        # Footer Cancel / Apply buttons
        foot = QHBoxLayout()
        foot.setSpacing(8)
        foot.addStretch(1)

        btn_cancel = QPushButton("Cancel")
        btn_cancel.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_cancel.setFixedHeight(34)
        btn_cancel.setStyleSheet(
            f"QPushButton {{ background: {pill}; color: {txt}; border: 1px solid {bd}; "
            f"border-radius: 9px; padding: 0 16px; font-weight: 700; }}"
            f"QPushButton:hover {{ border-color: {ac}; }}"
        )
        btn_cancel.clicked.connect(self.reject)
        foot.addWidget(btn_cancel)

        btn_ok = QPushButton("Apply Color")
        btn_ok.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_ok.setFixedHeight(34)
        btn_ok.setStyleSheet(
            f"QPushButton {{ background: {ac}; color: {ac_txt}; border: none; "
            f"border-radius: 9px; padding: 0 18px; font-weight: 800; }}"
        )
        btn_ok.clicked.connect(self.accept)
        foot.addWidget(btn_ok)
        root.addLayout(foot)

        outer.addWidget(shell)
        self._sync_displays(update_hex=True)

    def selected_color(self) -> QColor:
        c = QColor.fromHsvF(max(0.0, min(0.9999, self._h)), self._s, self._v)
        c.setAlphaF(self._a if self._with_alpha else 1.0)
        return c

    def _on_sv_changed(self, s: float, v: float) -> None:
        self._s, self._v = s, v
        self._sync_displays(update_hex=True)

    def _on_hue_changed(self, h: float) -> None:
        self._h = min(0.9999, h)
        self._sv.set_hsv(self._h, self._s, self._v)
        self._sync_displays(update_hex=True)

    def _on_alpha_changed(self, a: float) -> None:
        self._a = a
        self._sync_displays(update_hex=True)

    def _apply_hex_str(self, hx: str) -> None:
        c = QColor(hx)
        if not c.isValid():
            return
        h, s, v, _ = c.getHsvF()
        if h >= 0:
            self._h = float(h)
        self._s = float(s)
        self._v = float(v)
        self._sv.set_hsv(self._h, self._s, self._v)
        self._hue_bar.set_value(self._h)
        self._sync_displays(update_hex=True)

    def _on_hex_typed(self, text: str) -> None:
        raw = text.strip().lstrip("#")
        if len(raw) not in (6, 8):
            return
        try:
            int(raw, 16)
        except ValueError:
            return
        c = QColor("#" + raw)
        if not c.isValid():
            return
        self._updating_hex = True
        h, s, v, a = c.getHsvF()
        if h >= 0:
            self._h = float(h)
        self._s = float(s)
        self._v = float(v)
        if self._with_alpha and len(raw) == 8:
            self._a = float(a)
            if self._alpha_bar is not None:
                self._alpha_bar.set_value(self._a)
        self._sv.set_hsv(self._h, self._s, self._v)
        self._hue_bar.set_value(self._h)
        self._sync_displays(update_hex=False)
        self._updating_hex = False

    def _sync_displays(self, update_hex: bool) -> None:
        col = self.selected_color()
        bd = str(self._theme.get("border", "#243044"))
        if self._alpha_bar is not None:
            self._alpha_bar.set_tint(col)
        self._preview.setStyleSheet(
            f"background: rgba({col.red()},{col.green()},{col.blue()},{col.alpha()}); "
            f"border: 1px solid {bd}; border-radius: 9px;"
        )
        self._rgb_lbl.setText(f"{col.red()}, {col.green()}, {col.blue()}")
        if update_hex and not self._updating_hex:
            if self._with_alpha:
                self._hex_edit.setText(f"#{col.alpha():02X}{col.red():02X}{col.green():02X}{col.blue():02X}")
            else:
                self._hex_edit.setText(f"#{col.red():02X}{col.green():02X}{col.blue():02X}")

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton and event.position().y() <= 48:
            self._drag_pos = event.globalPosition().toPoint() - self.frameGeometry().topLeft()
            event.accept()

    def mouseMoveEvent(self, event) -> None:
        if self._drag_pos is not None and (event.buttons() & Qt.MouseButton.LeftButton):
            self.move(event.globalPosition().toPoint() - self._drag_pos)
            event.accept()

    def mouseReleaseEvent(self, event) -> None:
        self._drag_pos = None
        super().mouseReleaseEvent(event)


# ---------------------------------------------------------------------------
# Main Wardrobe View (Skins & Capes Studio)
# ---------------------------------------------------------------------------

class WardrobeView(QWidget):
    toast_requested = pyqtSignal(str)
    account_refreshed = pyqtSignal(dict)
    character_visual_changed = pyqtSignal(object, object, str)  # (skin_QImage_or_None, cape_QImage_or_None, variant)
    cosmetics_changed = pyqtSignal(str, int, bool)  # (cosmetic_3d, color_argb, elytra_sync)
    skin_changed = pyqtSignal()
    pro_feature_requested = pyqtSignal(str, str)
    christmas_promo_requested = pyqtSignal()

    def __init__(
        self,
        get_active_account: Callable[[], Optional[dict]],
        get_active_instance: Callable[[], dict],
        cfg_mgr: Any,
        save_cfg_cb: Callable[[], None],
        accent: str = "#10B981",
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.setObjectName("pageBg")
        self._get_account = get_active_account
        self._get_instance = get_active_instance
        self._cfg = cfg_mgr
        self._save_cfg = save_cfg_cb
        self._accent = accent
        self._theme: Dict[str, Any] = {
            "bg": "#090C10",
            "card_bg": "#121721",
            "border": "#1F2937",
            "text": "#F8FAFC",
            "text_sub": "#94A3B8",
            "accent": accent,
            "accent_hover": accent,
            "pill_bg": "#161D29",
            "pill_hover": "#1E293B",
            "input_bg": "#0D1117",
            "accent_text": _contrast_ink(accent),
        }
        self._variant = "classic"
        self._staged_skin_bytes: bytes = b""
        self._official_capes: List[dict] = []
        self._official_cape_textures: Dict[str, bytes] = {}
        self._official_equip_btns: Dict[str, AnimatedEquipButton] = {}
        self._workers: List[QThread] = []
        self._loaded_account_id: str = ""
        self._profile_seq: int = 0

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 18, 32, 22)
        root.setSpacing(14)

        hdr = QHBoxLayout()
        title_col = QVBoxLayout()
        title_col.setSpacing(2)
        self._title_lbl = QLabel("Wardrobe")
        self._title_lbl.setFont(_wfont(22, 800))
        self._sub_lbl = QLabel("Preview your character in 3D or 2D, upload skins directly to Minecraft, and equip official Mojang capes.")
        self._sub_lbl.setFont(_wfont(9, 500))
        title_col.addWidget(self._title_lbl)
        title_col.addWidget(self._sub_lbl)
        hdr.addLayout(title_col, 1)

        self.btn_refresh = QPushButton("Sync from Mojang")
        self.btn_refresh.setObjectName("secondaryBtn")
        self.btn_refresh.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_refresh.setFixedHeight(36)
        self.btn_refresh.clicked.connect(lambda: self.refresh_profile(force=True))
        hdr.addWidget(self.btn_refresh)
        root.addLayout(hdr)

        body = QHBoxLayout()
        body.setSpacing(20)

        # ---- Left Column: Character Stage (3D default with top-right 3D/2D pill) ----
        left_card = QFrame()
        left_card.setObjectName("glassCard")
        left_card.setFixedWidth(316)
        ll = QVBoxLayout(left_card)
        ll.setContentsMargins(16, 16, 16, 16)
        ll.setSpacing(10)

        self.stage = SkinStageWidget(self._accent)
        ll.addWidget(self.stage, 1)

        view_row = QHBoxLayout()
        view_row.setSpacing(6)
        self.btn_front = QPushButton("Front")
        self.btn_front.setObjectName("segBtnActive")
        self.btn_front.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_front.setFixedHeight(32)
        self.btn_front.clicked.connect(lambda: self._set_facing(False))
        self.btn_back = QPushButton("Back (Cape)")
        self.btn_back.setObjectName("segBtn")
        self.btn_back.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_back.setFixedHeight(32)
        self.btn_back.clicked.connect(lambda: self._set_facing(True))
        view_row.addWidget(self.btn_front, 1)
        view_row.addWidget(self.btn_back, 1)
        ll.addLayout(view_row)

        model_row = QHBoxLayout()
        model_row.setSpacing(6)
        self.btn_classic = QPushButton("Classic (Steve)")
        self.btn_classic.setObjectName("segBtnActive")
        self.btn_classic.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_classic.setFixedHeight(32)
        self.btn_classic.clicked.connect(lambda: self._on_user_variant_click("classic"))
        self.btn_slim = QPushButton("Slim (Alex)")
        self.btn_slim.setObjectName("segBtn")
        self.btn_slim.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_slim.setFixedHeight(32)
        self.btn_slim.clicked.connect(lambda: self._on_user_variant_click("slim"))
        model_row.addWidget(self.btn_classic, 1)
        model_row.addWidget(self.btn_slim, 1)
        ll.addLayout(model_row)

        self.player_meta_lbl = QLabel("Not signed in")
        self.player_meta_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.player_meta_lbl.setFont(_wfont(9, 600))
        ll.addWidget(self.player_meta_lbl)

        body.addWidget(left_card)

        # ---- Right Column: Unified Skins & Capes Studio (All in One Scrollable View!) ----
        right_col = QVBoxLayout()
        right_col.setSpacing(10)

        sub_row = QHBoxLayout()
        sub_row.setSpacing(8)
        self._studio_hdr = QLabel("Skins & Capes Studio")
        self._studio_hdr.setFont(_wfont(11, 800))
        sub_row.addWidget(self._studio_hdr)
        sub_row.addStretch()

        self.status_lbl = QLabel("Ready")
        self.status_lbl.setFont(_wfont(9, 600))
        sub_row.addWidget(self.status_lbl)
        right_col.addLayout(sub_row)

        right_col.addWidget(self._build_unified_panel(), 1)

        body.addLayout(right_col, 1)
        root.addLayout(body, 1)

        self._last_saved_skins_sig: Optional[Tuple[Any, ...]] = None
        self.set_theme(self._theme)
        self._reload_saved_skins_gallery(force=True)
        self._reload_cape_presets()
        self._reload_presets_gallery()
        self._reload_pro_cosmetics_ui()
        # Immediately hydrate from disk cache if already cached!
        self._hydrate_from_disk_cache()
        self._load_saved_custom_cape()
        self.apply_language()

    def _is_pro(self) -> bool:
        if LicenseManager is None or self._cfg is None:
            return False
        try:
            return bool(LicenseManager(self._cfg).is_unlocked())
        except Exception:
            return False

    def set_resizing(self, active: bool) -> None:
        self.stage.set_resizing(active)

    def set_window_active(self, active: bool) -> None:
        self.stage.set_window_active(active)
        if active:
            self._reload_presets_gallery()

    def set_tab_active(self, active: bool) -> None:
        self.stage.set_window_active(active)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        merged = dict(self._theme)
        merged.update(theme)
        sig = (
            str(merged.get("accent", "")),
            str(merged.get("bg", "")),
            str(merged.get("card_bg", "")),
            str(merged.get("border", "")),
            str(merged.get("text", "")),
            str(merged.get("text_sub", "")),
            str(merged.get("input_bg", "")),
            str(merged.get("pill_bg", "")),
        )
        if getattr(self, "_applied_theme_sig", None) == sig:
            return
        self._applied_theme_sig = sig
        self._theme = merged
        t = self._theme
        ac = str(t.get("accent", "#10B981"))
        self._accent = ac
        ink = str(t.get("accent_text") or _contrast_ink(ac))
        ac_hov = str(t.get("accent_hover") or ac)
        self.stage.set_theme(t)
        self._title_lbl.setStyleSheet(f"color: {t['text']}; background: transparent;")
        self._sub_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        self.player_meta_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        self.status_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        if hasattr(self, "_custom_capes_sub"):
            self._custom_capes_sub.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        if hasattr(self, "_presets_sub"):
            self._presets_sub.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        if hasattr(self, "_pro_cos_sub"):
            self._pro_cos_sub.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        if hasattr(self, "presets_grid"):
            self._reload_presets_gallery()
        if hasattr(self, "pro_cos3d_cb"):
            self.pro_cos3d_cb.set_theme(t)
        if hasattr(self, "pro_pop_fx_cb"):
            self.pro_pop_fx_cb.set_theme(t)
        for sw_attr in ("chk_pro_elytra", "chk_pro_hit_col", "chk_pro_glint", "chk_pro_glint_chroma"):
            if hasattr(self, sw_attr):
                getattr(self, sw_attr).set_theme(t)
        if hasattr(self, "btn_pro_cos_col"):
            self._refresh_pro_color_buttons()
        if hasattr(self, "_xmas_hat_card"):
            _d = getattr(self._cfg, "data", {}) or {}
            self._refresh_xmas_hat_card_ui(
                self._is_pro(),
                self._is_christmas_hat_unlocked(),
                str(_d.get("pro_cosmetic_3d", "None") or "None"),
            )
        outline_col = "rgba(15, 23, 42, 0.28)" if t.get("is_light") else "rgba(255, 255, 255, 0.34)"
        self.setStyleSheet(
            f"QWidget#pageBg {{ background: transparent; }}"
            f"QFrame#glassCard {{ background: {t['card_bg']}; border: 1px solid {t['border']}; border-radius: 14px; }}"
            f"QFrame#subCard {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 11px; }}"
            f"QFrame#capeRow {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 11px; }}"
            f"QFrame#capeRowActive {{ background: {_rgba_str(ac, 0.10)}; border: 1.5px solid {_rgba_str(ac, 0.72)}; border-radius: 11px; }}"
            f"QLabel {{ color: {t['text']}; background: transparent; }}"
            f"QLineEdit {{ background: {t['input_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 7px 12px; }}"
            f"QLineEdit:focus {{ border-color: {ac}; }}"
            f"QPushButton#accentBtn {{ background: {ac}; color: {ink}; border: 1.5px solid {outline_col}; border-radius: 9px; padding: 7px 15px; font-weight: 800; }}"
            f"QPushButton#accentBtn:hover {{ background: {ac_hov}; border-color: {ink}; }}"
            f"QPushButton#secondaryBtn {{ background: {t['pill_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 7px 14px; font-weight: 700; }}"
            f"QPushButton#secondaryBtn:hover {{ background: {t['pill_hover']}; border-color: {_rgba_str(ac, 0.45)}; }}"
            f"QPushButton#segBtn {{ background: {t['pill_bg']}; color: {t['text_sub']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 6px 12px; font-weight: 600; }}"
            f"QPushButton#segBtn:hover {{ background: {t['pill_hover']}; color: {t['text']}; }}"
            f"QPushButton#segBtnActive {{ background: {_rgba_str(ac, 0.18)}; color: {ac}; border: 1px solid {_rgba_str(ac, 0.55)}; border-radius: 9px; padding: 6px 12px; font-weight: 800; }}"
        )

    def set_accent(self, accent: str) -> None:
        self._theme["accent"] = accent
        self._theme["accent_text"] = _contrast_ink(accent)
        self.set_theme(self._theme)

    def _set_facing(self, back: bool) -> None:
        self.stage.set_show_back(back)
        self.btn_front.setObjectName("segBtn" if back else "segBtnActive")
        self.btn_back.setObjectName("segBtnActive" if back else "segBtn")
        self._repolish(self.btn_front, self.btn_back)

    def _set_variant(self, var: str) -> None:
        self._variant = "slim" if var == "slim" else "classic"
        self.stage.set_variant(self._variant)
        self.btn_classic.setObjectName("segBtnActive" if self._variant == "classic" else "segBtn")
        self.btn_slim.setObjectName("segBtnActive" if self._variant == "slim" else "segBtn")
        self._repolish(self.btn_classic, self.btn_slim)
        self._emit_character_visuals()

    def _on_user_variant_click(self, var: str) -> None:
        self._set_variant(var)
        acc = self._get_account()
        if acc and acc.get("type") not in ("ms", "microsoft"):
            cached = _load_disk_wardrobe_cache(acc)
            if cached and cached.get("custom_local_skin") and self._staged_skin_bytes:
                self._save_offline_skin_state(acc, self._staged_skin_bytes, self._variant)
                self.status_lbl.setText(f"Updated cracked model to {self._variant} & synced to instance!")

    def _emit_character_visuals(self) -> None:
        self.character_visual_changed.emit(self.stage._skin, self.stage._cape, self._variant)

    def get_current_visuals(self) -> Tuple[Optional[QImage], Optional[QImage], str]:
        return (self.stage._skin, self.stage._cape, self._variant)

    def _track_worker(self, w: QThread) -> None:
        self._workers.append(w)

        def _cleanup():
            try:
                if w in self._workers:
                    self._workers.remove(w)
            except Exception:
                pass
            try:
                w.deleteLater()
            except Exception:
                pass

        w.finished.connect(_cleanup)

    def shutdown_workers(self) -> None:
        for w in list(getattr(self, "_workers", []) or []):
            try:
                w.requestInterruption()
                w.quit()
                if w.isRunning():
                    w.wait(500)
            except RuntimeError:
                pass
        self._workers.clear()

    @staticmethod
    def _repolish(*widgets: QWidget) -> None:
        for w in widgets:
            w.style().unpolish(w)
            w.style().polish(w)

    # ------------------------------------------------------------------ Unified Skins & Capes Panel

    def _build_unified_panel(self) -> QWidget:
        w = QWidget()
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        scroll.viewport().setAutoFillBackground(False)

        inner = QWidget()
        inner.setObjectName("wardrobeScrollInner")
        inner.setStyleSheet("QWidget#wardrobeScrollInner { background: transparent; }")
        lay = QVBoxLayout(inner)
        lay.setContentsMargins(0, 0, 8, 12)
        lay.setSpacing(14)

        # 1. Change Your Minecraft Skin Directly
        up_card = QFrame()
        up_card.setObjectName("glassCard")
        ul = QVBoxLayout(up_card)
        ul.setContentsMargins(16, 14, 16, 14)
        ul.setSpacing(10)

        self._skin_card_hdr = QLabel("Change Your Minecraft Skin Directly")
        self._skin_card_hdr.setFont(_wfont(11, 700))
        ul.addWidget(self._skin_card_hdr)

        u_row = QHBoxLayout()
        u_row.setSpacing(8)
        self._btn_pick_skin = QPushButton("Upload .PNG Skin...")
        self._btn_pick_skin.setObjectName("secondaryBtn")
        self._btn_pick_skin.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_pick_skin.clicked.connect(self._pick_local_skin)

        self.btn_apply_skin = QPushButton("Apply Skin to Minecraft Account")
        self.btn_apply_skin.setObjectName("accentBtn")
        self.btn_apply_skin.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_apply_skin.clicked.connect(self._apply_staged_skin)
        self._btn_save_skin_preset = QPushButton("Save Preset...")
        self._btn_save_skin_preset.setObjectName("secondaryBtn")
        self._btn_save_skin_preset.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_save_skin_preset.clicked.connect(lambda: self._save_current_preset(include_skin=True, include_cape=True))

        u_row.addWidget(self._btn_pick_skin)
        u_row.addWidget(self.btn_apply_skin)
        u_row.addWidget(self._btn_save_skin_preset)
        u_row.addStretch()
        ul.addLayout(u_row)

        imp_row = QHBoxLayout()
        imp_row.setSpacing(8)
        self.uname_in = QLineEdit()
        self.uname_in.setPlaceholderText("Import skin from Minecraft username (e.g. Dream, Technoblade)...")
        self.uname_in.returnPressed.connect(self._lookup_username_skin)
        self._btn_fetch_skin = QPushButton("Fetch Skin")
        self._btn_fetch_skin.setObjectName("secondaryBtn")
        self._btn_fetch_skin.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_fetch_skin.clicked.connect(self._lookup_username_skin)
        imp_row.addWidget(self.uname_in, 1)
        imp_row.addWidget(self._btn_fetch_skin)
        ul.addLayout(imp_row)

        self._saved_skins_hdr = QLabel("SAVED SKINS LIBRARY")
        self._saved_skins_hdr.setFont(_wfont(8, 700))
        self._saved_skins_hdr.setStyleSheet("color: #64748B; margin-top: 4px;")
        ul.addWidget(self._saved_skins_hdr)

        self.skins_host = QWidget()
        self.skins_host.setObjectName("skinsHostInner")
        self.skins_host.setStyleSheet("QWidget#skinsHostInner { background: transparent; }")
        self.skins_grid = QGridLayout(self.skins_host)
        self.skins_grid.setContentsMargins(0, 0, 0, 0)
        self.skins_grid.setSpacing(10)
        self.skins_grid.setAlignment(Qt.AlignmentFlag.AlignTop)
        ul.addWidget(self.skins_host)
        lay.addWidget(up_card)

        # 2. Custom Capes (Syncs In-Game via LowCore)
        cape_card = QFrame()
        cape_card.setObjectName("glassCard")
        cl = QVBoxLayout(cape_card)
        cl.setContentsMargins(16, 14, 16, 14)
        cl.setSpacing(10)

        ch_row = QHBoxLayout()
        ch_row.setSpacing(8)
        self._custom_capes_hdr = QLabel("Custom Capes (Syncs In-Game)")
        self._custom_capes_hdr.setFont(_wfont(11, 700))
        ch_row.addWidget(self._custom_capes_hdr, 1)

        self._custom_capes_gif_badge = QLabel("PNG / JPG / GIF · Free for Everyone")
        self._custom_capes_gif_badge.setFont(_wfont(8, 700))
        self._custom_capes_gif_badge.setStyleSheet(
            "color: #10B981; background: rgba(16, 185, 129, 0.14); "
            "border: 1px solid rgba(16, 185, 129, 0.35); border-radius: 7px; padding: 3px 9px;"
        )
        ch_row.addWidget(self._custom_capes_gif_badge)
        cl.addLayout(ch_row)

        self._custom_capes_sub = QLabel(
            "Upload your own static .PNG/.JPG or animated .GIF cape — free for everyone and syncs straight into Minecraft."
        )
        self._custom_capes_sub.setWordWrap(True)
        self._custom_capes_sub.setFont(_wfont(8, 500))
        self._custom_capes_sub.setStyleSheet("color: #94A3B8; background: transparent;")
        cl.addWidget(self._custom_capes_sub)

        c_btn_row = QHBoxLayout()
        c_btn_row.setSpacing(8)
        self._btn_upload_cape = QPushButton("Upload Custom Cape...")
        self._btn_upload_cape.setObjectName("accentBtn")
        self._btn_upload_cape.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_upload_cape.clicked.connect(self._upload_custom_cape)
        c_btn_row.addWidget(self._btn_upload_cape)

        self._btn_remove_cape = QPushButton("Remove Custom Cape")
        self._btn_remove_cape.setObjectName("secondaryBtn")
        self._btn_remove_cape.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_remove_cape.clicked.connect(self._remove_custom_cape)
        c_btn_row.addWidget(self._btn_remove_cape)

        self._btn_save_cape_preset = QPushButton("Save Preset...")
        self._btn_save_cape_preset.setObjectName("secondaryBtn")
        self._btn_save_cape_preset.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_save_cape_preset.clicked.connect(lambda: self._save_current_preset(include_skin=True, include_cape=True))
        c_btn_row.addWidget(self._btn_save_cape_preset)

        c_btn_row.addStretch()
        cl.addLayout(c_btn_row)

        self.preset_capes_host = QWidget()
        self.preset_capes_host.setObjectName("capesHostInner")
        self.preset_capes_host.setStyleSheet("QWidget#capesHostInner { background: transparent; }")
        self.preset_capes_grid = QGridLayout(self.preset_capes_host)
        self.preset_capes_grid.setContentsMargins(0, 0, 0, 0)
        self.preset_capes_grid.setSpacing(10)
        self.preset_capes_grid.setAlignment(Qt.AlignmentFlag.AlignTop)
        cl.addWidget(self.preset_capes_host)
        lay.addWidget(cape_card)

        # 2a. Saved Wardrobe Presets (Nameable & Synced with In-Game)
        presets_card = QFrame()
        presets_card.setObjectName("glassCard")
        prl = QVBoxLayout(presets_card)
        prl.setContentsMargins(16, 14, 16, 14)
        prl.setSpacing(10)

        prh_row = QHBoxLayout()
        prh_row.setSpacing(8)
        self._presets_hdr = QLabel("Saved Wardrobe Presets")
        self._presets_hdr.setFont(_wfont(11, 700))
        prh_row.addWidget(self._presets_hdr, 1)

        self._presets_sync_badge = QLabel("Synced with In-Game")
        self._presets_sync_badge.setFont(_wfont(8, 700))
        self._presets_sync_badge.setStyleSheet(
            "color: #10B981; background: rgba(16, 185, 129, 0.14); "
            "border: 1px solid rgba(16, 185, 129, 0.35); border-radius: 7px; padding: 3px 9px;"
        )
        prh_row.addWidget(self._presets_sync_badge)

        self._btn_save_look_preset = QPushButton("+ Save Current Look...")
        self._btn_save_look_preset.setObjectName("accentBtn")
        self._btn_save_look_preset.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_save_look_preset.clicked.connect(lambda: self._save_current_preset(include_skin=True, include_cape=True))
        prh_row.addWidget(self._btn_save_look_preset)
        prl.addLayout(prh_row)

        self._presets_sub = QLabel(
            "Save, name, rename, and equip your custom skin + cape combinations. Presets saved inside Minecraft appear here automatically."
        )
        self._presets_sub.setWordWrap(True)
        self._presets_sub.setFont(_wfont(8, 500))
        self._presets_sub.setStyleSheet("color: #94A3B8; background: transparent;")
        prl.addWidget(self._presets_sub)

        self.presets_host = QWidget()
        self.presets_host.setObjectName("presetsHostInner")
        self.presets_host.setStyleSheet("QWidget#presetsHostInner { background: transparent; }")
        self.presets_grid = QVBoxLayout(self.presets_host)
        self.presets_grid.setContentsMargins(0, 0, 0, 0)
        self.presets_grid.setSpacing(8)
        prl.addWidget(self.presets_host)
        lay.addWidget(presets_card)

        # 2b. In-Game Cosmetics Studio (PRO ONLY)
        pro_card = QFrame()
        pro_card.setObjectName("glassCard")
        pl = QVBoxLayout(pro_card)
        pl.setContentsMargins(16, 14, 16, 14)
        pl.setSpacing(10)

        ph_row = QHBoxLayout()
        ph_row.setSpacing(8)
        self._pro_cos_hdr = QLabel("In-Game Cosmetics Studio (Syncs to Minecraft)")
        self._pro_cos_hdr.setFont(_wfont(11, 700))
        ph_row.addWidget(self._pro_cos_hdr, 1)

        self._pro_cos_badge = QLabel("PRO ONLY")
        self._pro_cos_badge.setFont(_wfont(8, 800))
        self._pro_cos_badge.setStyleSheet(
            "color: #F59E0B; background: rgba(245, 158, 11, 0.14); "
            "border: 1px solid rgba(245, 158, 11, 0.45); border-radius: 7px; padding: 3px 9px;"
        )
        ph_row.addWidget(self._pro_cos_badge)
        pl.addLayout(ph_row)

        self._pro_cos_sub = QLabel(
            "Equip Animated Elytra Sync, 3D Halo / Crown / Wings, Kill & Totem Pop FX, Custom Hit Flash Tint, and Chroma Enchant Glint in-game."
        )
        self._pro_cos_sub.setWordWrap(True)
        self._pro_cos_sub.setFont(_wfont(8, 500))
        self._pro_cos_sub.setStyleSheet("color: #94A3B8; background: transparent;")
        pl.addWidget(self._pro_cos_sub)

        # Limited-time 3D Christmas Hat promo card (GitHub Star unlock)
        self._xmas_hat_card = QFrame()
        self._xmas_hat_card.setObjectName("xmasHatPromoCard")
        self._xmas_hat_card.setStyleSheet(
            "QFrame#xmasHatPromoCard { background: rgba(220, 38, 38, 0.10); "
            "border: 1px solid rgba(248, 113, 113, 0.36); border-radius: 11px; }"
        )
        xh_row = QHBoxLayout(self._xmas_hat_card)
        xh_row.setContentsMargins(12, 9, 12, 9)
        xh_row.setSpacing(10)

        self._xmas_hat_icon = QLabel()
        self._xmas_hat_icon.setFixedSize(42, 42)
        self._xmas_hat_icon.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._xmas_hat_icon.setStyleSheet("background: transparent; border: none;")
        try:
            from ui.christmas_promo_modal import build_santa_hat_preview_pixmap
            self._xmas_hat_icon.setPixmap(build_santa_hat_preview_pixmap(38))
        except Exception:
            self._xmas_hat_icon.setText("🎄")
        xh_row.addWidget(self._xmas_hat_icon)

        xh_text_col = QVBoxLayout()
        xh_text_col.setSpacing(2)
        xh_title_row = QHBoxLayout()
        xh_title_row.setSpacing(6)
        self._xmas_hat_title = QLabel("3D Christmas Hat")
        self._xmas_hat_title.setFont(_wfont(9, 800))
        self._xmas_hat_title.setStyleSheet("color: #F8FAFC; background: transparent; border: none;")
        xh_title_row.addWidget(self._xmas_hat_title)

        self._xmas_hat_badge = QLabel("LOCKED")
        self._xmas_hat_badge.setFont(_wfont(7, 800))
        xh_title_row.addWidget(self._xmas_hat_badge)
        xh_title_row.addStretch()
        xh_text_col.addLayout(xh_title_row)

        self._xmas_hat_desc = QLabel(
            "Limited Christmas update cosmetic — star our GitHub repo by January 23, 2027 to unlock free forever."
        )
        self._xmas_hat_desc.setWordWrap(True)
        self._xmas_hat_desc.setFont(_wfont(8, 500))
        self._xmas_hat_desc.setStyleSheet("color: #CBD5E1; background: transparent; border: none;")
        xh_text_col.addWidget(self._xmas_hat_desc)
        xh_row.addLayout(xh_text_col, 1)

        self._btn_xmas_action = QPushButton("⭐ Star Repo to Unlock")
        self._btn_xmas_action.setFixedHeight(32)
        self._btn_xmas_action.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_xmas_action.setFont(_wfont(8, 800))
        self._btn_xmas_action.clicked.connect(self._on_xmas_hat_action_clicked)
        xh_row.addWidget(self._btn_xmas_action)
        pl.addWidget(self._xmas_hat_card)

        self.chk_pro_elytra = AnimatedToggleSwitch("Animated Elytra Sync (mirror custom cape onto Elytra wings)", self._theme)
        self.chk_pro_elytra.setFont(_wfont(9, 700))
        self.chk_pro_elytra.toggled.connect(lambda _c: self._on_pro_cosmetic_edited())
        pl.addWidget(self.chk_pro_elytra)

        cos3d_row = QHBoxLayout()
        cos3d_row.setSpacing(8)
        cos3d_lbl = QLabel("3D Accessory:")
        cos3d_lbl.setFont(_wfont(9, 700))
        cos3d_row.addWidget(cos3d_lbl)
        self.pro_cos3d_cb = AnimatedDropdown(self._theme)
        self.pro_cos3d_cb.addItems(["None", "Halo", "Royal Crown", "Dragon Wings", "Angel Wings", "Shoulder Companion", "Santa Hat"])
        self.pro_cos3d_cb.setFixedHeight(34)
        self.pro_cos3d_cb.currentIndexChanged.connect(lambda _i: self._on_pro_cosmetic_edited())
        cos3d_row.addWidget(self.pro_cos3d_cb, 1)

        self.btn_pro_cos_col = QPushButton("Accessory Color...")
        self.btn_pro_cos_col.setObjectName("secondaryBtn")
        self.btn_pro_cos_col.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_pro_cos_col.setFixedHeight(34)
        self.btn_pro_cos_col.clicked.connect(lambda: self._pick_pro_color("pro_cosmetic_color", "Choose 3D Accessory Color", False))
        cos3d_row.addWidget(self.btn_pro_cos_col)
        pl.addLayout(cos3d_row)

        pop_row = QHBoxLayout()
        pop_row.setSpacing(8)
        pop_lbl = QLabel("Kill & Totem Pop FX:")
        pop_lbl.setFont(_wfont(9, 700))
        pop_row.addWidget(pop_lbl)
        self.pro_pop_fx_cb = AnimatedDropdown(self._theme)
        self.pro_pop_fx_cb.addItems(["None", "Lightning Strike", "Firework Burst", "Ember Vortex", "Chroma Confetti"])
        self.pro_pop_fx_cb.setFixedHeight(34)
        self.pro_pop_fx_cb.currentIndexChanged.connect(lambda _i: self._on_pro_cosmetic_edited())
        pop_row.addWidget(self.pro_pop_fx_cb, 1)
        pl.addLayout(pop_row)

        hit_row = QHBoxLayout()
        hit_row.setSpacing(8)
        self.chk_pro_hit_col = AnimatedToggleSwitch("Custom Hurt / Hit Flash Color", self._theme)
        self.chk_pro_hit_col.setFont(_wfont(9, 700))
        self.chk_pro_hit_col.toggled.connect(lambda _c: self._on_pro_cosmetic_edited())
        hit_row.addWidget(self.chk_pro_hit_col, 1)

        self.btn_pro_hit_col = QPushButton("Hit Tint...")
        self.btn_pro_hit_col.setObjectName("secondaryBtn")
        self.btn_pro_hit_col.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_pro_hit_col.setFixedHeight(32)
        self.btn_pro_hit_col.clicked.connect(lambda: self._pick_pro_color("pro_hit_color", "Choose Hit Flash Tint", True))
        hit_row.addWidget(self.btn_pro_hit_col)
        pl.addLayout(hit_row)

        glint_row = QHBoxLayout()
        glint_row.setSpacing(8)
        self.chk_pro_glint = AnimatedToggleSwitch("Custom Enchant Glint", self._theme)
        self.chk_pro_glint.setFont(_wfont(9, 700))
        self.chk_pro_glint.toggled.connect(lambda _c: self._on_pro_cosmetic_edited())
        glint_row.addWidget(self.chk_pro_glint, 1)

        self.chk_pro_glint_chroma = AnimatedToggleSwitch("Chroma", self._theme)
        self.chk_pro_glint_chroma.setFont(_wfont(9, 700))
        self.chk_pro_glint_chroma.toggled.connect(lambda _c: self._on_pro_cosmetic_edited())
        glint_row.addWidget(self.chk_pro_glint_chroma)

        self.btn_pro_glint_col = QPushButton("Glint Color...")
        self.btn_pro_glint_col.setObjectName("secondaryBtn")
        self.btn_pro_glint_col.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_pro_glint_col.setFixedHeight(32)
        self.btn_pro_glint_col.clicked.connect(lambda: self._pick_pro_color("pro_glint_color", "Choose Enchant Glint Color", False))
        glint_row.addWidget(self.btn_pro_glint_col)
        pl.addLayout(glint_row)

        lay.addWidget(pro_card)

        # 3. Official Minecraft Capes
        off_card = QFrame()
        off_card.setObjectName("glassCard")
        ol = QVBoxLayout(off_card)
        ol.setContentsMargins(16, 14, 16, 14)
        ol.setSpacing(10)

        oh_row = QHBoxLayout()
        self._off_capes_hdr = QLabel("Official Minecraft Capes (Mojang Account)")
        self._off_capes_hdr.setFont(_wfont(11, 700))
        oh_row.addWidget(self._off_capes_hdr, 1)

        self._btn_hide_off = QPushButton("Hide Official Cape")
        self._btn_hide_off.setObjectName("secondaryBtn")
        self._btn_hide_off.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_hide_off.clicked.connect(lambda: self._set_official_cape(None))
        oh_row.addWidget(self._btn_hide_off)
        ol.addLayout(oh_row)

        self.official_capes_box = QVBoxLayout()
        self.official_capes_box.setSpacing(8)
        ol.addLayout(self.official_capes_box)
        lay.addWidget(off_card)

        lay.addStretch()
        scroll.setWidget(inner)

        outer = QVBoxLayout(w)
        outer.setContentsMargins(0, 0, 0, 0)
        outer.addWidget(scroll)
        return w

    def apply_language(self) -> None:
        self._title_lbl.setText(_wt("ui_wardrobe_title", "Wardrobe"))
        self._sub_lbl.setText(_wt("ui_wardrobe_sub", "Preview your character in 3D or 2D, upload skins & custom capes, and sync directly into Minecraft."))
        self.btn_refresh.setText(_bt(_wt("ui_sync_mojang", "Sync from Mojang")))
        self.btn_front.setText(_bt(_wt("ui_front", "Front")))
        self.btn_back.setText(_bt(_wt("ui_back_cape", "Back (Cape)")))
        self.btn_classic.setText(_bt(_wt("ui_classic_steve", "Classic (Steve)")))
        self.btn_slim.setText(_bt(_wt("ui_slim_alex", "Slim (Alex)")))
        self._studio_hdr.setText(_wt("ui_studio_hdr", "Skins & Capes Studio"))
        self._skin_card_hdr.setText(_wt("ui_change_skin_hdr", "Change Your Minecraft Skin Directly"))
        self._btn_pick_skin.setText(_bt(_wt("ui_upload_skin", "Upload .PNG Skin...")))
        self._sync_account_mode_labels()
        self.uname_in.setPlaceholderText(_wt("ui_fetch_skin_ph", "Import skin from any Minecraft username (e.g. Dream, Technoblade)..."))
        self._btn_fetch_skin.setText(_bt(_wt("ui_fetch_skin", "Fetch Skin")))
        self._saved_skins_hdr.setText(_wt("ui_saved_skins_hdr", "SAVED SKINS LIBRARY"))
        self._off_capes_hdr.setText(_wt("ui_official_capes_hdr", "Official Minecraft Capes (Mojang Account)"))
        self._btn_hide_off.setText(_bt(_wt("ui_hide_official_cape", "Hide Official Cape")))
        if hasattr(self, "_btn_save_skin_preset"):
            self._btn_save_skin_preset.setText(_bt(_wt("ui_save_preset", "Save Preset...")))
        if hasattr(self, "_btn_save_cape_preset"):
            self._btn_save_cape_preset.setText(_bt(_wt("ui_save_preset", "Save Preset...")))
        if hasattr(self, "_presets_hdr"):
            self._presets_hdr.setText(_wt("ui_saved_presets_hdr", "Saved Wardrobe Presets"))
        self._reload_saved_skins_gallery(force=True)
        self._reload_cape_presets()
        self._reload_presets_gallery()
        self._reload_pro_cosmetics_ui()
        self._render_official_capes(self._official_capes)
        self.stage.update()

    def _is_christmas_hat_unlocked(self) -> bool:
        data = getattr(self._cfg, "data", {}) or {}
        return bool(data.get("christmas_hat_unlocked", False))

    @staticmethod
    def _is_santa_hat_offer_active() -> bool:
        try:
            from ui.christmas_promo_modal import is_santa_hat_offer_active
            return bool(is_santa_hat_offer_active())
        except Exception:
            import datetime
            return datetime.date.today() <= datetime.date(2027, 1, 23)

    @staticmethod
    def _santa_hat_end_label() -> str:
        try:
            from ui.christmas_promo_modal import SANTA_HAT_OFFER_END_LABEL
            return str(SANTA_HAT_OFFER_END_LABEL)
        except Exception:
            return "January 23, 2027"

    def _on_xmas_hat_action_clicked(self) -> None:
        if self._is_christmas_hat_unlocked() or self._is_pro():
            idx = self.pro_cos3d_cb.findData("Santa Hat")
            if idx >= 0:
                if self.pro_cos3d_cb.currentIndex() == idx:
                    # Toggle off if already equipped
                    none_idx = self.pro_cos3d_cb.findData("None")
                    self.pro_cos3d_cb.setCurrentIndex(none_idx if none_idx >= 0 else 0)
                else:
                    self.pro_cos3d_cb.setCurrentIndex(idx)
            return
        if not self._is_santa_hat_offer_active():
            return
        self.christmas_promo_requested.emit()

    def _refresh_xmas_hat_card_ui(self, is_pro: bool, is_xmas_unlocked: bool, active_c3d: str) -> None:
        if not hasattr(self, "_xmas_hat_card"):
            return
        unlocked = bool(is_pro or is_xmas_unlocked)
        is_dark = not bool(self._theme.get("is_light", False)) if isinstance(self._theme, dict) else True
        title_col = "#F8FAFC" if is_dark else "#0F172A"
        desc_col = "#CBD5E1" if is_dark else "#475569"
        self._xmas_hat_title.setStyleSheet(f"color: {title_col}; background: transparent; border: none;")
        self._xmas_hat_desc.setStyleSheet(f"color: {desc_col}; background: transparent; border: none;")

        if unlocked:
            self._xmas_hat_card.setStyleSheet(
                "QFrame#xmasHatPromoCard { background: rgba(16, 185, 129, 0.10); "
                "border: 1px solid rgba(16, 185, 129, 0.38); border-radius: 11px; }"
            )
            self._xmas_hat_badge.setText("UNLOCKED")
            self._xmas_hat_badge.setStyleSheet(
                "color: #10B981; background: rgba(16, 185, 129, 0.16); "
                "border: 1px solid rgba(16, 185, 129, 0.45); border-radius: 5px; padding: 1px 6px;"
            )
            self._xmas_hat_desc.setText("Unlocked! Works in both the Launcher preview and in-game.")
            self._btn_xmas_action.setEnabled(True)
            if active_c3d == "Santa Hat":
                self._btn_xmas_action.setText("Equipped ✓")
                self._btn_xmas_action.setStyleSheet(
                    "QPushButton { background: rgba(16, 185, 129, 0.22); color: #10B981; "
                    "border: 1px solid rgba(16, 185, 129, 0.55); border-radius: 8px; padding: 0px 12px; }"
                    "QPushButton:hover { background: rgba(16, 185, 129, 0.32); }"
                )
            else:
                self._btn_xmas_action.setText("Equip 3D Hat")
                self._btn_xmas_action.setStyleSheet(
                    "QPushButton { background: #10B981; color: #052E16; "
                    "border: none; border-radius: 8px; padding: 0px 12px; }"
                    "QPushButton:hover { background: #34D399; }"
                )
        elif self._is_santa_hat_offer_active():
            end_lbl = self._santa_hat_end_label()
            self._xmas_hat_card.setStyleSheet(
                "QFrame#xmasHatPromoCard { background: rgba(220, 38, 38, 0.10); "
                "border: 1px solid rgba(248, 113, 113, 0.38); border-radius: 11px; }"
            )
            self._xmas_hat_badge.setText(f"ENDS {end_lbl.upper()}")
            self._xmas_hat_badge.setStyleSheet(
                "color: #FDE68A; background: rgba(220, 38, 38, 0.24); "
                "border: 1px solid rgba(248, 113, 113, 0.52); border-radius: 5px; padding: 1px 6px;"
            )
            self._xmas_hat_desc.setText(
                f"Limited holiday cosmetic — star our GitHub repo by {end_lbl} to unlock free forever."
            )
            self._btn_xmas_action.setEnabled(True)
            self._btn_xmas_action.setText("⭐ Star Repo to Unlock")
            self._btn_xmas_action.setStyleSheet(
                "QPushButton { background: #F59E0B; color: #0F172A; "
                "border: none; border-radius: 8px; padding: 0px 12px; }"
                "QPushButton:hover { background: #FBBF24; }"
            )
        else:
            end_lbl = self._santa_hat_end_label()
            self._xmas_hat_card.setStyleSheet(
                "QFrame#xmasHatPromoCard { background: rgba(148, 163, 184, 0.08); "
                "border: 1px solid rgba(148, 163, 184, 0.28); border-radius: 11px; }"
            )
            self._xmas_hat_badge.setText("OFFER ENDED")
            self._xmas_hat_badge.setStyleSheet(
                "color: #CBD5E1; background: rgba(100, 116, 139, 0.22); "
                "border: 1px solid rgba(148, 163, 184, 0.42); border-radius: 5px; padding: 1px 6px;"
            )
            self._xmas_hat_desc.setText(
                f"The GitHub star unlock offer ended on {end_lbl}. Existing unlocks remain active forever."
            )
            self._btn_xmas_action.setEnabled(False)
            self._btn_xmas_action.setText("Offer Ended")
            self._btn_xmas_action.setStyleSheet(
                "QPushButton { background: rgba(100, 116, 139, 0.26); color: #94A3B8; "
                "border: 1px solid rgba(148, 163, 184, 0.30); border-radius: 8px; padding: 0px 12px; }"
            )

    def _reload_pro_cosmetics_ui(self) -> None:
        """Load PRO In-Game Cosmetics Studio controls cleanly without triggering recursive saves."""
        if not hasattr(self, "chk_pro_elytra"):
            return
        self._pro_ui_loading = True
        try:
            data = getattr(self._cfg, "data", {}) or {}
            is_pro = self._is_pro()
            is_xmas_unlocked = self._is_christmas_hat_unlocked()
            ely = bool(data.get("pro_elytra_sync", True))
            c3d = str(data.get("pro_cosmetic_3d", "None") or "None")
            if c3d not in ("None", "Halo", "Royal Crown", "Dragon Wings", "Angel Wings", "Shoulder Companion", "Santa Hat"):
                c3d = "None"
            c_col = int(data.get("pro_cosmetic_color", 0xFFF59E0B)) & 0xFFFFFFFF
            pop_fx = str(data.get("pro_pop_effect", "None") or "None")
            if pop_fx not in ("None", "Lightning Strike", "Firework Burst", "Ember Vortex", "Chroma Confetti"):
                pop_fx = "None"
            hit_on = bool(data.get("pro_hit_color_enabled", False))
            glint_on = bool(data.get("pro_glint_enabled", False))
            glint_chroma = bool(data.get("pro_glint_chroma", False))

            lock_pm = _build_lock_pixmap("#F59E0B", 15)
            self.pro_cos3d_cb.clear()
            for opt in ("None", "Halo", "Royal Crown", "Dragon Wings", "Angel Wings", "Shoulder Companion", "Santa Hat"):
                if opt == "Santa Hat":
                    locked_opt = (not is_pro) and (not is_xmas_unlocked)
                    if locked_opt:
                        if self._is_santa_hat_offer_active():
                            lbl = f"{opt} (Star Repo by Jan 23, 2027)"
                        else:
                            lbl = f"{opt} (Offer Ended Jan 23, 2027)"
                    else:
                        lbl = opt
                else:
                    locked_opt = (not is_pro) and (opt != "None")
                    lbl = f"{opt} (PRO Locked)" if locked_opt else opt
                self.pro_cos3d_cb.addItem(
                    lbl,
                    opt,
                    icon=(lock_pm if locked_opt else None),
                )
            self.pro_pop_fx_cb.clear()
            for fx in ("None", "Lightning Strike", "Firework Burst", "Ember Vortex", "Chroma Confetti"):
                locked_fx = (not is_pro) and (fx != "None")
                self.pro_pop_fx_cb.addItem(
                    f"{fx} (PRO Locked)" if locked_fx else fx,
                    fx,
                    icon=(lock_pm if locked_fx else None),
                )

            self.chk_pro_elytra.setChecked(ely if is_pro else False)
            target_c3d = c3d if (is_pro or (is_xmas_unlocked and c3d == "Santa Hat")) else "None"
            ci = self.pro_cos3d_cb.findData(target_c3d)
            self.pro_cos3d_cb.setCurrentIndex(ci if ci >= 0 else 0)
            target_fx = pop_fx if is_pro else "None"
            fi = self.pro_pop_fx_cb.findData(target_fx)
            self.pro_pop_fx_cb.setCurrentIndex(fi if fi >= 0 else 0)
            self.chk_pro_hit_col.setChecked(hit_on if is_pro else False)
            self.chk_pro_glint.setChecked(glint_on if is_pro else False)
            self.chk_pro_glint_chroma.setChecked(glint_chroma if is_pro else False)

            for _tg in (self.chk_pro_elytra, self.chk_pro_hit_col, self.chk_pro_glint, self.chk_pro_glint_chroma):
                _tg.set_locked(not is_pro)
            for _btn in (self.btn_pro_cos_col, self.btn_pro_hit_col, self.btn_pro_glint_col):
                _btn.setIcon(QIcon() if is_pro else QIcon(lock_pm))
                _btn.setIconSize(QSize(14, 14))

            self._refresh_xmas_hat_card_ui(is_pro, is_xmas_unlocked, target_c3d)

            if is_pro:
                self._pro_cos_badge.setText("PRO ACTIVE")
                self._pro_cos_badge.setStyleSheet(
                    "color: #10B981; background: rgba(16, 185, 129, 0.14); "
                    "border: 1px solid rgba(16, 185, 129, 0.45); border-radius: 7px; padding: 3px 9px;"
                )
                self._pro_cos_sub.setText(
                    "Equip Animated Elytra Sync, 3D Halo / Crown / Wings / Santa Hat, Kill & Totem Pop FX, Custom Hit Flash Tint, and Chroma Enchant Glint in-game."
                )
                self.stage.set_pro_cosmetics_preview(c3d, c_col, ely)
                self.cosmetics_changed.emit(c3d, c_col, ely)
            elif is_xmas_unlocked:
                self._pro_cos_badge.setText("SANTA HAT UNLOCKED")
                self._pro_cos_badge.setStyleSheet(
                    "color: #FDE68A; background: rgba(225, 29, 72, 0.22); "
                    "border: 1px solid rgba(225, 29, 72, 0.52); border-radius: 7px; padding: 3px 9px;"
                )
                self._pro_cos_sub.setText(
                    "Your 3D Christmas Hat is unlocked forever (works in Launcher & In-Game)! Other 3D cosmetics, Elytra sync & FX require LowCore PRO."
                )
                free_c3d = "Santa Hat" if c3d == "Santa Hat" else "None"
                self.stage.set_pro_cosmetics_preview(free_c3d, c_col, False)
                self.cosmetics_changed.emit(free_c3d, c_col, False)
            else:
                self._pro_cos_badge.setText("LOCKED · PRO ONLY")
                self._pro_cos_badge.setStyleSheet(
                    "color: #F59E0B; background: rgba(245, 158, 11, 0.14); "
                    "border: 1px solid rgba(245, 158, 11, 0.45); border-radius: 7px; padding: 3px 9px;"
                )
                if self._is_santa_hat_offer_active():
                    self._pro_cos_sub.setText(
                        f"Star our GitHub repo by {self._santa_hat_end_label()} to unlock the 3D Christmas Hat free forever! Other 3D cosmetics, Elytra sync & FX require LowCore PRO."
                    )
                else:
                    self._pro_cos_sub.setText(
                        f"The 3D Christmas Hat offer ended on {self._santa_hat_end_label()}. 3D cosmetics, Elytra sync & FX require LowCore PRO."
                    )
                self.stage.set_pro_cosmetics_preview("None", c_col, False)
                self.cosmetics_changed.emit("None", c_col, False)

            self._refresh_pro_color_buttons()
        finally:
            self._pro_ui_loading = False

    def _refresh_pro_color_buttons(self) -> None:
        data = getattr(self._cfg, "data", {}) or {}
        pairs = (
            (self.btn_pro_cos_col, "Accessory Color...", int(data.get("pro_cosmetic_color", 0xFFF59E0B))),
            (self.btn_pro_hit_col, "Hit Tint...", int(data.get("pro_hit_color", 0x99EF4444))),
            (self.btn_pro_glint_col, "Glint Color...", int(data.get("pro_glint_color", 0xFFA855F7))),
        )
        t = self._theme
        for btn, label, argb in pairs:
            r, g, b = (argb >> 16) & 0xFF, (argb >> 8) & 0xFF, argb & 0xFF
            btn.setText(label)
            btn.setStyleSheet(
                f"QPushButton {{ background: {t['pill_bg']}; color: {t['text']}; "
                f"border: 1px solid {t['border']}; border-left: 6px solid rgb({r},{g},{b}); "
                f"border-radius: 9px; padding: 6px 12px; font-weight: 700; }}"
                f"QPushButton:hover {{ background: {t['pill_hover']}; }}"
            )

    def _pick_pro_color(self, cfg_key: str, title: str, with_alpha: bool) -> None:
        if not self._is_pro():
            self.pro_feature_requested.emit(
                title.replace("Choose ", ""),
                "Customizing 3D accessory, hit flash, and enchant glint colors requires LowCore Pro.",
            )
            return
        cur = int(self._cfg.data.get(cfg_key, 0xFFF59E0B)) & 0xFFFFFFFF
        init_c = QColor((cur >> 16) & 0xFF, (cur >> 8) & 0xFF, cur & 0xFF, (cur >> 24) & 0xFF if with_alpha else 255)
        dlg = LowCoreColorPickerDialog(init_c, title, self._theme, with_alpha=with_alpha, parent=self)
        if dlg.exec() != QDialog.DialogCode.Accepted:
            return
        chosen = dlg.selected_color()
        if not chosen.isValid():
            return
        alpha_val = chosen.alpha() if with_alpha else 255
        argb_val = ((alpha_val & 0xFF) << 24) | ((chosen.red() & 0xFF) << 16) | ((chosen.green() & 0xFF) << 8) | (chosen.blue() & 0xFF)
        self._cfg.data[cfg_key] = int(argb_val)
        self._save_cfg()
        self._refresh_pro_color_buttons()
        self._on_pro_cosmetic_edited()

    def _on_pro_cosmetic_edited(self) -> None:
        if getattr(self, "_pro_ui_loading", False):
            return
        is_pro = self._is_pro()
        is_xmas_unlocked = self._is_christmas_hat_unlocked()
        chosen_cos = str(self.pro_cos3d_cb.currentData() or self.pro_cos3d_cb.currentText() or "None")
        chosen_fx = str(self.pro_pop_fx_cb.currentData() or self.pro_pop_fx_cb.currentText() or "None")
        if not is_pro:
            if chosen_cos == "Santa Hat" and not is_xmas_unlocked:
                self._reload_pro_cosmetics_ui()
                if self._is_santa_hat_offer_active():
                    self.christmas_promo_requested.emit()
                return
            tried_pro_control = (
                bool(self.chk_pro_elytra.isChecked())
                or chosen_fx != "None"
                or bool(self.chk_pro_hit_col.isChecked())
                or bool(self.chk_pro_glint.isChecked())
                or bool(self.chk_pro_glint_chroma.isChecked())
                or (chosen_cos not in ("None", "Santa Hat"))
            )
            if tried_pro_control:
                self._reload_pro_cosmetics_ui()
                self.pro_feature_requested.emit(
                    "In-Game Cosmetics Studio",
                    (
                        "Animated Elytra Sync, 3D Halo/Crown/Wings, Kill & Totem Pop FX, Hit Tint, and Chroma Glint require LowCore Pro (your 3D Christmas Hat stays unlocked forever)."
                        if is_xmas_unlocked
                        else "Animated Elytra Sync, 3D Cosmetics, Kill & Totem Pop FX, Hit Tint, and Chroma Glint require LowCore Pro."
                    ),
                )
                return
            self._cfg.data["pro_cosmetic_3d"] = chosen_cos if is_xmas_unlocked else "None"
            self._save_cfg()
            c_col = int(self._cfg.data.get("pro_cosmetic_color", 0xFFF59E0B)) & 0xFFFFFFFF
            eff_cos = self._cfg.data["pro_cosmetic_3d"]
            self.stage.set_pro_cosmetics_preview(eff_cos, c_col, False)
            self.cosmetics_changed.emit(eff_cos, c_col, False)
            self._refresh_xmas_hat_card_ui(False, is_xmas_unlocked, eff_cos)
            inst = self._get_instance()
            inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
            acc = self._get_account()
            cfg_data = getattr(self._cfg, "data", None)
            synced_paths = set()
            try:
                from core.game_launcher import sync_cosmetics_to_instance
                if inst_path and os.path.isdir(inst_path):
                    norm_p = os.path.abspath(inst_path)
                    synced_paths.add(norm_p)
                    sync_cosmetics_to_instance(inst_path, account=acc, cfg_data=cfg_data, is_premium=False)
                from core.instance_manager import InstanceManager
                gdir = str((cfg_data or {}).get("game_dir") or os.path.join(os.path.expanduser("~"), ".lowcoreclient"))
                for other in InstanceManager(gdir).list_instances():
                    op = other.get("path", "") if isinstance(other, dict) else ""
                    if op and os.path.isdir(op):
                        nop = os.path.abspath(op)
                        if nop not in synced_paths:
                            synced_paths.add(nop)
                            sync_cosmetics_to_instance(op, account=acc, cfg_data=cfg_data, is_premium=False)
            except Exception:
                pass
            self.status_lbl.setText(
                "3D Santa Hat synced to Minecraft!" if eff_cos == "Santa Hat" else "3D accessory cleared."
            )
            return

        self._cfg.data["pro_elytra_sync"] = bool(self.chk_pro_elytra.isChecked())
        self._cfg.data["pro_cosmetic_3d"] = chosen_cos
        self._cfg.data["pro_pop_effect"] = chosen_fx
        self._cfg.data["pro_hit_color_enabled"] = bool(self.chk_pro_hit_col.isChecked())
        self._cfg.data["pro_glint_enabled"] = bool(self.chk_pro_glint.isChecked())
        self._cfg.data["pro_glint_chroma"] = bool(self.chk_pro_glint_chroma.isChecked())
        self._save_cfg()
        self._refresh_xmas_hat_card_ui(True, is_xmas_unlocked, chosen_cos)

        c_col = int(self._cfg.data.get("pro_cosmetic_color", 0xFFF59E0B)) & 0xFFFFFFFF
        self.stage.set_pro_cosmetics_preview(
            self._cfg.data["pro_cosmetic_3d"],
            c_col,
            self._cfg.data["pro_elytra_sync"],
        )
        self.cosmetics_changed.emit(
            self._cfg.data["pro_cosmetic_3d"],
            c_col,
            self._cfg.data["pro_elytra_sync"],
        )

        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        acc = self._get_account()
        cfg_data = getattr(self._cfg, "data", None)
        synced_paths = set()
        try:
            from core.game_launcher import sync_cosmetics_to_instance
            if inst_path and os.path.isdir(inst_path):
                norm_p = os.path.abspath(inst_path)
                synced_paths.add(norm_p)
                sync_cosmetics_to_instance(inst_path, account=acc, cfg_data=cfg_data, is_premium=True)
            from core.instance_manager import InstanceManager
            gdir = str((cfg_data or {}).get("game_dir") or os.path.join(os.path.expanduser("~"), ".lowcoreclient"))
            for other in InstanceManager(gdir).list_instances():
                op = other.get("path", "") if isinstance(other, dict) else ""
                if op and os.path.isdir(op):
                    nop = os.path.abspath(op)
                    if nop not in synced_paths:
                        synced_paths.add(nop)
                        sync_cosmetics_to_instance(op, account=acc, cfg_data=cfg_data, is_premium=True)
        except Exception:
            pass
        self.status_lbl.setText("PRO In-Game Cosmetics synced to Minecraft!")

    def _sync_account_mode_labels(self) -> None:
        acc = self._get_account()
        is_ms = bool(acc and acc.get("type") in ("ms", "microsoft"))
        if is_ms:
            self.btn_apply_skin.setText(_bt(_wt("ui_apply_skin", "Apply Skin to Minecraft Account")))
            self.btn_refresh.setText(_bt(_wt("ui_sync_mojang", "Sync from Mojang")))
        elif acc:
            self.btn_apply_skin.setText("Save & Equip Skin In-Game")
            self.btn_refresh.setText("Refresh Skin")
        else:
            self.btn_apply_skin.setText(_bt(_wt("ui_apply_skin", "Apply Skin to Minecraft Account")))
            self.btn_refresh.setText(_bt(_wt("ui_sync_mojang", "Sync from Mojang")))

    # ------------------------------------------------------------------ Instant Disk Cache & Sync

    def _hydrate_from_disk_cache(self) -> bool:
        acc = self._get_account()
        cached = _load_disk_wardrobe_cache(acc)
        if not cached and isinstance(acc, dict) and acc.get("type") not in ("ms", "microsoft"):
            aid = str(acc.get("id") or acc.get("name") or "").strip()
            off_map = self._cfg.data.get("offline_skins") if isinstance(getattr(self._cfg, "data", None), dict) else None
            entry = off_map.get(aid) if isinstance(off_map, dict) else None
            skin_fp = str((entry or {}).get("path") or self._cfg.data.get("offline_skin_path") or "")
            if skin_fp and os.path.isfile(skin_fp):
                try:
                    with open(skin_fp, "rb") as f:
                        sb = f.read()
                    if not QImage.fromData(sb).isNull():
                        cached = {
                            "variant": str((entry or {}).get("variant") or self._variant or "classic").lower(),
                            "skin_bytes": sb,
                            "capes": [],
                            "cape_textures": {},
                            "active_cape_bytes": b"",
                            "custom_local_skin": bool((entry or {}).get("custom_local_skin", True)),
                            "from_cache": True,
                        }
                except Exception:
                    cached = None
        if not cached:
            if isinstance(acc, dict) and acc.get("type") not in ("ms", "microsoft"):
                steve_bytes = _default_steve_skin_png_bytes()
                steve_img = QImage.fromData(steve_bytes)
                if not steve_img.isNull():
                    self._staged_skin_bytes = steve_bytes
                    self.stage.set_skin_image(steve_img, self._variant)
                    self._emit_character_visuals()
                    return True
            return False
        self._apply_profile_payload(cached, is_cache=True)
        return True

    def _apply_profile_payload(self, data: dict, is_cache: bool = False) -> None:
        if data.get("refreshed_account"):
            self.account_refreshed.emit(data["refreshed_account"])
        variant = data.get("variant", "classic")
        self._set_variant(variant)
        sb = data.get("skin_bytes") or b""
        if sb:
            img = QImage.fromData(sb)
            if not img.isNull():
                self._staged_skin_bytes = sb
                self.stage.set_skin_image(img, variant)
        if data.get("capes") is not None:
            self._official_capes = list(data.get("capes") or [])
            self._official_cape_textures = dict(data.get("cape_textures") or {})
            self._render_official_capes(self._official_capes)
        if data.get("active_cape_bytes"):
            cimg = QImage.fromData(data["active_cape_bytes"])
            if not cimg.isNull():
                self.stage.set_cape_image(cimg)
        elif data.get("capes") is not None:
            self.stage.set_cape_image(None)
        self._load_saved_custom_cape()
        if not is_cache:
            self.stage.set_loading(False)
            acc = self._get_account()
            is_ms = bool(acc and acc.get("type") in ("ms", "microsoft"))
            if not is_ms:
                if data.get("from_offline_local"):
                    self.status_lbl.setText("Using saved launcher skin (Wardrobe & in-game via LowCore)")
                elif data.get("using_default_steve"):
                    self.status_lbl.setText("Showing default Steve — upload a .PNG or fetch a skin below")
                elif sb:
                    self.status_lbl.setText("Loaded skin preview (click Save & Equip Skin In-Game to keep)")
                else:
                    self.status_lbl.setText("Ready (Launcher Skin Sync)")
            else:
                self.status_lbl.setText("Synced with Mojang")
            if sb and acc:
                try:
                    from core.avatar_service import AvatarService
                    AvatarService.invalidate_avatar(acc)
                except Exception:
                    pass
                self.skin_changed.emit()
        self._emit_character_visuals()

    def refresh_profile(self, force: bool = False) -> None:
        self._sync_account_mode_labels()
        self._reload_pro_cosmetics_ui()
        self._reload_presets_gallery()
        acc = self._get_account()
        if not acc:
            self._profile_seq += 1
            self._loaded_account_id = ""
            self.player_meta_lbl.setText("Sign in via Settings → Accounts")
            self.status_lbl.setText("No active account")
            self.stage.set_loading(False)
            self._render_official_capes([])
            return

        aid = str(acc.get("id") or acc.get("name") or "")
        is_ms = acc.get("type") in ("ms", "microsoft")
        atype = _wt("ui_microsoft", "Microsoft") if is_ms else _wt("ui_cracked", "Cracked")
        self.player_meta_lbl.setText(f"{acc.get('name', 'Player')}  ·  {atype}")

        if not force and aid and aid == self._loaded_account_id and self._staged_skin_bytes:
            self.status_lbl.setText(_wt("ui_ready", "Ready"))
            return

        # Always show cached skin & capes instantaneously (<5ms) — zero Steve flash!
        had_cache = self._hydrate_from_disk_cache()
        if not had_cache:
            self.stage.set_loading(True)

        if not force and aid == self._loaded_account_id and had_cache:
            self.status_lbl.setText(_wt("ui_ready", "Ready"))
            return

        self._loaded_account_id = aid
        self._profile_seq += 1
        req_seq = self._profile_seq
        req_aid = aid
        if is_ms:
            self.status_lbl.setText("Syncing with Mojang..." if not had_cache else "Refreshing in background...")
        else:
            cached = _load_disk_wardrobe_cache(acc)
            if cached and cached.get("custom_local_skin"):
                self.status_lbl.setText("Using saved cracked skin (local preview & avatar)")
                self.stage.set_loading(False)
                return
            self.status_lbl.setText("Checking username skin..." if not had_cache else "Checking username skin in background...")

        w = WardrobeProfileWorker(acc, self)

        def _on_loaded(d: dict) -> None:
            cur_acc = self._get_account()
            cur_aid = str((cur_acc or {}).get("id") or (cur_acc or {}).get("name") or "")
            if req_seq != self._profile_seq or cur_aid != req_aid:
                return
            self._apply_profile_payload(d, is_cache=False)

        def _on_failed(err: str) -> None:
            cur_acc = self._get_account()
            cur_aid = str((cur_acc or {}).get("id") or (cur_acc or {}).get("name") or "")
            if req_seq != self._profile_seq or cur_aid != req_aid:
                return
            self.stage.set_loading(False)
            self.status_lbl.setText(f"Sync note: {err[:70]}")

        w.loaded.connect(_on_loaded)
        w.failed.connect(_on_failed)
        self._track_worker(w)
        w.start()

    def _pick_local_skin(self) -> None:
        fp, _ = QFileDialog.getOpenFileName(self, "Choose Minecraft Skin (.PNG)", "", "PNG Skin (*.png)")
        if not fp:
            return
        try:
            with open(fp, "rb") as f:
                raw = f.read()
        except OSError as exc:
            self.status_lbl.setText(f"Could not read skin file: {exc}")
            return
        img = QImage.fromData(raw)
        if not _is_valid_mc_skin_image(img):
            self.status_lbl.setText("Skin must be a valid 64×64, 64×32, 128×64, or 128×128 PNG file.")
            return
        self._staged_skin_bytes = raw
        self.stage.set_skin_image(img, self._variant)
        self._emit_character_visuals()
        base = os.path.basename(fp)
        dst = os.path.join(_wardrobe_dir(), "skins", base)
        try:
            if os.path.abspath(fp) != os.path.abspath(dst):
                shutil.copy2(fp, dst)
        except Exception:
            pass
        self._reload_saved_skins_gallery()
        acc = self._get_account()
        if acc and acc.get("type") not in ("ms", "microsoft"):
            self.status_lbl.setText(f"Loaded '{base}' — click Save & Equip Cracked Skin!")
        else:
            self.status_lbl.setText(f"Loaded '{base}' — click Apply Skin to update Minecraft!")

    def _save_offline_skin_state(self, acc: Optional[Dict[str, Any]], skin_bytes: bytes, variant: str) -> None:
        clean_var = "slim" if str(variant).lower() == "slim" else "classic"
        _save_disk_wardrobe_cache(
            acc,
            {
                "variant": clean_var,
                "skin_bytes": skin_bytes,
                "capes": [],
                "custom_local_skin": True,
            },
        )
        cdir = _account_cache_dir(acc)
        per_acct_fp = os.path.join(cdir, "skin.png")
        dst = os.path.join(_wardrobe_dir(), "active_offline_skin.png")
        try:
            with open(dst, "wb") as f:
                f.write(skin_bytes)
        except OSError:
            pass
        aid = str((acc or {}).get("id") or (acc or {}).get("name") or "").strip()
        if isinstance(getattr(self._cfg, "data", None), dict):
            off_map = self._cfg.data.setdefault("offline_skins", {})
            if aid:
                off_map[aid] = {
                    "path": per_acct_fp if os.path.isfile(per_acct_fp) else dst,
                    "variant": clean_var,
                    "custom_local_skin": True,
                }
            self._cfg.data["offline_skin_path"] = per_acct_fp if os.path.isfile(per_acct_fp) else dst
            self._save_cfg()
        self._sync_cosmetics_everywhere(account=acc)
        try:
            from core.avatar_service import AvatarService
            AvatarService.invalidate_avatar(acc or {})
        except Exception:
            pass

    def _apply_staged_skin(self) -> None:
        if not self._staged_skin_bytes:
            self.status_lbl.setText("Upload or select a skin first.")
            return
        img = QImage.fromData(self._staged_skin_bytes)
        if not _is_valid_mc_skin_image(img):
            self.status_lbl.setText("Selected skin is invalid. Choose a 64×64, 64×32, 128×64, or 128×128 PNG.")
            return
        acc = self._get_account()
        if not acc or acc.get("type") not in ("ms", "microsoft"):
            self._save_offline_skin_state(acc, self._staged_skin_bytes, self._variant)
            self._emit_character_visuals()
            self.skin_changed.emit()
            name = str((acc or {}).get("name") or "Cracked")
            self.status_lbl.setText(f"Saved & equipped cracked skin for '{name}' — active in Wardrobe & in-game!")
            self.toast_requested.emit("Cracked skin saved & synced for in-game rendering!")
            return

        self.btn_apply_skin.setEnabled(False)
        self.status_lbl.setText("Uploading skin to Mojang...")
        w = WardrobeSkinUploadWorker(acc, self._staged_skin_bytes, self._variant, self)
        w.done.connect(self._on_skin_uploaded)
        w.failed.connect(self._on_skin_upload_err)
        self._track_worker(w)
        w.start()

    def _on_skin_uploaded(self, res: dict) -> None:
        self.btn_apply_skin.setEnabled(True)
        if res.get("refreshed_account"):
            self.account_refreshed.emit(res["refreshed_account"])
        acc = self._get_account()
        if acc and self._staged_skin_bytes:
            _save_disk_wardrobe_cache(
                acc,
                {
                    "variant": self._variant,
                    "skin_bytes": self._staged_skin_bytes,
                    "capes": self._official_capes,
                },
            )
            self._sync_cosmetics_everywhere(account=acc)
        try:
            from core.avatar_service import AvatarService
            if acc:
                AvatarService.invalidate_avatar(acc)
        except Exception:
            pass
        self._emit_character_visuals()
        self.skin_changed.emit()
        self.status_lbl.setText("Skin updated on your Minecraft account!")
        self.toast_requested.emit("Minecraft skin updated directly from LowCore!")

    def _on_skin_upload_err(self, err: str) -> None:
        self.btn_apply_skin.setEnabled(True)
        self.status_lbl.setText(err)

    def _lookup_username_skin(self) -> None:
        uname = self.uname_in.text().strip()
        if not uname:
            return
        self.status_lbl.setText(f"Fetching skin for '{uname}'...")
        w = WardrobeUsernameLookupWorker(uname, self)
        w.found.connect(self._on_username_skin_found)
        w.failed.connect(lambda err: self.status_lbl.setText(err))
        self._track_worker(w)
        w.start()

    def _on_username_skin_found(self, real_name: str, raw: bytes, variant: str) -> None:
        img = QImage.fromData(raw)
        if not _is_valid_mc_skin_image(img):
            self.status_lbl.setText("Fetched skin has unsupported image dimensions.")
            return
        self._staged_skin_bytes = raw
        self._set_variant(variant)
        self.stage.set_skin_image(img, variant)
        self._emit_character_visuals()
        safe_name = re.sub(r"[^A-Za-z0-9._-]", "_", real_name) or "imported_skin"
        dst = os.path.join(_wardrobe_dir(), "skins", f"{safe_name}.png")
        try:
            with open(dst, "wb") as f:
                f.write(raw)
        except OSError:
            pass
        self._reload_saved_skins_gallery()
        acc = self._get_account()
        if acc and acc.get("type") not in ("ms", "microsoft"):
            self.status_lbl.setText(f"Imported '{real_name}' — click Save & Equip Cracked Skin to apply!")
        else:
            self.status_lbl.setText(f"Imported '{real_name}' — click Apply Skin to equip!")
        self.toast_requested.emit(f"Imported skin for {real_name}")

    def _reload_saved_skins_gallery(self, force: bool = False) -> None:
        skins_dir = os.path.join(_wardrobe_dir(), "skins")
        files = sorted(f for f in os.listdir(skins_dir) if f.lower().endswith(".png")) if os.path.isdir(skins_dir) else []
        preview_txt = _bt(_wt("ui_preview", "Preview"))
        sig = (preview_txt, tuple((fn, int(os.path.getmtime(os.path.join(skins_dir, fn)))) for fn in files))
        if not force and sig == self._last_saved_skins_sig:
            return
        self._last_saved_skins_sig = sig

        self.skins_host.setUpdatesEnabled(False)
        try:
            while self.skins_grid.count():
                it = self.skins_grid.takeAt(0)
                if it.widget():
                    it.widget().deleteLater()

            if not files:
                empty = QLabel("Upload a .png skin or import one by Minecraft username to build your personal wardrobe.")
                empty.setWordWrap(True)
                empty.setStyleSheet("color: #64748B; padding: 18px;")
                self.skins_grid.addWidget(empty, 0, 0)
                return

            for idx, fn in enumerate(files):
                fp = os.path.join(skins_dir, fn)
                img = QImage(fp)
                tile = QFrame()
                tile.setObjectName("subCard")
                tl = QHBoxLayout(tile)
                tl.setContentsMargins(10, 8, 10, 8)
                tl.setSpacing(10)

                head = QLabel()
                head.setFixedSize(36, 36)
                head.setPixmap(render_skin_head_icon(img, 36))
                tl.addWidget(head)

                lbl = QLabel(os.path.splitext(fn)[0])
                lbl.setFont(_wfont(9, 700))
                tl.addWidget(lbl, 1)

                btn_use = QPushButton(preview_txt)
                btn_use.setObjectName("secondaryBtn")
                btn_use.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_use.clicked.connect(lambda _c=False, path=fp: self._preview_saved_skin(path))
                tl.addWidget(btn_use)

                btn_equip = QPushButton("Equip")
                btn_equip.setObjectName("accentBtn")
                btn_equip.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_equip.clicked.connect(lambda _c=False, path=fp: self._equip_saved_skin(path))
                tl.addWidget(btn_equip)
                self.skins_grid.addWidget(tile, idx // 2, idx % 2)
        finally:
            self.skins_host.setUpdatesEnabled(True)

    def _equip_saved_skin(self, fp: str) -> None:
        try:
            with open(fp, "rb") as f:
                raw = f.read()
            img = QImage.fromData(raw)
            if not _is_valid_mc_skin_image(img):
                self.status_lbl.setText("Invalid skin file dimensions (expected 64×64, 64×32, 128×64, or 128×128).")
                return
            self._staged_skin_bytes = raw
            self.stage.set_skin_image(img, self._variant)
            self._emit_character_visuals()
            self._apply_staged_skin()
        except Exception as exc:
            self.status_lbl.setText(f"Could not equip skin: {exc}")

    def _preview_saved_skin(self, fp: str) -> None:
        try:
            with open(fp, "rb") as f:
                raw = f.read()
            img = QImage.fromData(raw)
            if _is_valid_mc_skin_image(img):
                self._staged_skin_bytes = raw
                self.stage.set_skin_image(img, self._variant)
                self._emit_character_visuals()
                acc = self._get_account()
                if acc and acc.get("type") not in ("ms", "microsoft"):
                    self.status_lbl.setText(f"Previewing {os.path.basename(fp)} — click Save & Equip Skin In-Game.")
                else:
                    self.status_lbl.setText(f"Previewing {os.path.basename(fp)} — click Apply Skin to equip.")
            else:
                self.status_lbl.setText("Invalid skin file dimensions (expected 64×64, 64×32, 128×64, or 128×128).")
        except Exception:
            pass

    # ------------------------------------------------------------------ Capes Actions

    def _reload_cape_presets(self) -> None:
        if not hasattr(self, "preset_capes_grid") or self.preset_capes_grid is None:
            return
        while self.preset_capes_grid.count():
            it = self.preset_capes_grid.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        t = self._theme
        presets = ensure_default_cape_presets()
        capes_dir = os.path.join(_wardrobe_dir(), "capes")
        if os.path.isdir(capes_dir):
            for fn in sorted(os.listdir(capes_dir)):
                low = fn.lower()
                if (low.endswith(".png") or low.endswith(".gif")) and not low.startswith("preset_"):
                    presets.append({
                        "id": fn,
                        "label": os.path.splitext(fn)[0].replace("custom_", "Custom "),
                        "path": os.path.join(capes_dir, fn),
                        "accent": self._accent,
                        "is_gif": low.endswith(".gif"),
                    })

        active_custom = str(self._cfg.data.get("custom_cape_path") or "") if self._cfg.data.get("custom_cape_enabled", False) else ""
        for idx, pr in enumerate(presets):
            card = QFrame()
            is_gif = bool(pr.get("is_gif", False))
            is_sel = (os.path.abspath(pr["path"]) == os.path.abspath(active_custom)) if active_custom else False
            card.setObjectName("capeRowActive" if is_sel else "capeRow")
            cl = QHBoxLayout(card)
            cl.setContentsMargins(10, 8, 10, 8)
            cl.setSpacing(10)

            thumb = QLabel()
            thumb.setFixedSize(28, 44)
            tex = _extract_cape_rect(QImage(pr["path"]))
            if not tex.isNull():
                thumb.setPixmap(QPixmap.fromImage(tex.scaled(28, 44, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)))
            cl.addWidget(thumb)

            col = QVBoxLayout()
            col.setSpacing(2)
            nl = QLabel(pr["label"])
            nl.setFont(_wfont(9, 700))
            nl.setStyleSheet(f"color: {t['text']}; border: none; background: transparent;")
            sub_txt = "Active (In-Game)" if is_sel else ("Animated GIF · Free" if is_gif else "Static Cape · Free")
            sl = QLabel(sub_txt)
            sl.setFont(_wfont(8, 500))
            sl.setStyleSheet(f"color: {pr['accent'] if is_sel else t['text_sub']}; border: none; background: transparent;")
            col.addWidget(nl)
            col.addWidget(sl)
            cl.addLayout(col, 1)

            btn = AnimatedEquipButton(is_equipped=is_sel, theme=t, accent_override=pr["accent"], locked=False)
            if not is_sel:
                btn.clicked.connect(lambda _c=False, path=pr["path"], name=pr["label"]: self._equip_custom_cape(path, name))
            cl.addWidget(btn)
            self.preset_capes_grid.addWidget(card, idx // 2, idx % 2)
        self.preset_capes_host.setVisible(bool(presets))

    def _upload_custom_cape(self) -> None:
        filt = "Cape Images (*.png *.jpg *.jpeg *.gif)"
        fp, _ = QFileDialog.getOpenFileName(self, "Choose Custom Cape (.PNG / .JPG / .GIF)", "", filt)
        if not fp:
            return
        try:
            with open(fp, "rb") as f:
                head = f.read(16)
        except OSError as exc:
            self.status_lbl.setText(f"Could not read cape file: {exc}")
            return

        ext = os.path.splitext(fp)[1].lower()
        is_gif = (ext == ".gif") or head.startswith((b"GIF87a", b"GIF89a"))

        img = QImage(fp)
        if img.isNull() or img.width() <= 0 or img.height() <= 0:
            self.status_lbl.setText("Invalid cape image file.")
            return

        label = os.path.splitext(os.path.basename(fp))[0]
        if is_gif:
            dst = os.path.join(_wardrobe_dir(), "capes", f"custom_{int(time.time())}.gif")
            shutil.copy2(fp, dst)
        else:
            dst = os.path.join(_wardrobe_dir(), "capes", f"custom_{int(time.time())}.png")
            if ext == ".png":
                shutil.copy2(fp, dst)
            else:
                img.save(dst, "PNG")
        self._equip_custom_cape(dst, label)

    def _equip_custom_cape(self, cape_path: str, label: str) -> None:
        if not os.path.isfile(cape_path):
            return
        is_gif = cape_path.lower().endswith(".gif")
        if not self.stage.set_cape_file(cape_path):
            return
        self._set_facing(True)

        wdir = _wardrobe_dir()
        for old_name in ("custom_cape.png", "custom_cape.gif"):
            old_fp = os.path.join(wdir, old_name)
            if os.path.isfile(old_fp):
                try:
                    os.remove(old_fp)
                except Exception:
                    pass
        global_active = os.path.join(wdir, "custom_cape.gif" if is_gif else "custom_cape.png")
        try:
            shutil.copy2(cape_path, global_active)
        except Exception:
            pass
        self._cfg.data["custom_cape_path"] = cape_path
        self._cfg.data["custom_cape_enabled"] = True
        self._save_cfg()

        self._sync_cosmetics_everywhere()

        self._reload_cape_presets()
        self._emit_character_visuals()
        self.status_lbl.setText(f"Equipped custom cape '{label}' & synced to Minecraft!")
        self.toast_requested.emit(f"Custom cape '{label}' equipped & synced in-game!")

    def _get_active_official_cape_image(self) -> Optional[QImage]:
        """Returns the currently equipped official Mojang cape QImage (if any) from memory or disk cache."""
        for cape in self._official_capes:
            if cape.get("state") == "ACTIVE":
                cid = str(cape.get("id") or "")
                raw = self._official_cape_textures.get(cid)
                if raw:
                    img = QImage.fromData(raw)
                    if not img.isNull():
                        return img
        # Fallback to disk wardrobe cache if profile wasn't refreshed yet in this session
        cached = _load_disk_wardrobe_cache(self._get_account())
        if cached and cached.get("active_cape_bytes"):
            img = QImage.fromData(cached["active_cape_bytes"])
            if not img.isNull():
                return img
        return None

    def _remove_custom_cape(self) -> None:
        self._cfg.data["custom_cape_path"] = ""
        self._cfg.data["custom_cape_enabled"] = False
        self._save_cfg()
        wdir = _wardrobe_dir()
        for old_name in ("custom_cape.png", "custom_cape.gif"):
            old_fp = os.path.join(wdir, old_name)
            if os.path.isfile(old_fp):
                try:
                    os.remove(old_fp)
                except Exception:
                    pass
        # Preserve and restore the user's official Mojang cape instead of wiping it!
        official_img = self._get_active_official_cape_image()
        self.stage.set_cape_image(official_img)
        self._emit_character_visuals()
        self._sync_cosmetics_everywhere(clear_cape_files=True)
        self._reload_cape_presets()
        if official_img is not None:
            self.status_lbl.setText("Custom cape removed — restored your official Mojang cape.")
            self.toast_requested.emit("Custom cape removed (Mojang cape restored).")
        else:
            self.status_lbl.setText("Custom cape removed.")
            self.toast_requested.emit("Custom cape removed.")

    def _load_saved_custom_cape(self) -> None:
        if not self._cfg.data.get("custom_cape_enabled", False):
            return
        cp = str(self._cfg.data.get("custom_cape_path") or "")
        if cp and os.path.isfile(cp):
            if self.stage.set_cape_file(cp):
                self._emit_character_visuals()

    # ------------------------------------------------------------------ Saved Wardrobe Presets (Shared with In-Game)

    def _active_custom_cape_file(self) -> str:
        if self._cfg.data.get("custom_cape_enabled", False):
            cp = str(self._cfg.data.get("custom_cape_path") or "")
            if cp and os.path.isfile(cp):
                return cp
        wdir = _wardrobe_dir()
        for nm in ("custom_cape.gif", "custom_cape.png"):
            cand = os.path.join(wdir, nm)
            if os.path.isfile(cand):
                return cand
        return ""

    def _save_current_preset(self, include_skin: bool = True, include_cape: bool = True) -> None:
        skin_bytes = self._staged_skin_bytes if include_skin else b""
        if include_skin and not skin_bytes:
            cached = _load_disk_wardrobe_cache(self._get_account())
            if cached and cached.get("skin_bytes"):
                skin_bytes = bytes(cached["skin_bytes"])
        cape_src = self._active_custom_cape_file() if include_cape else ""

        if not skin_bytes and not cape_src:
            self.status_lbl.setText("Load a skin or custom cape first before saving a preset.")
            self.toast_requested.emit("Equip a skin or custom cape first!")
            return

        default_name = (
            "My Look" if (skin_bytes and cape_src) else ("My Skin" if skin_bytes else "My Cape")
        )
        dlg = _PresetNameDialog(
            title="Save Wardrobe Preset",
            prompt="Give this preset a name. It is stored in your Launcher Wardrobe and synced with Minecraft.",
            default_name=default_name,
            theme=self._theme,
            confirm_label="Save Preset",
            parent=self,
        )
        if dlg.exec() != QDialog.DialogCode.Accepted:
            return

        name = dlg.preset_name(default_name)
        now_sec = int(time.time())
        pid = f"preset_{now_sec}_{uuid.uuid4().hex[:6]}"
        pdir = _wardrobe_presets_dir()

        saved_skin_file = ""
        if skin_bytes:
            saved_skin_file = f"{pid}_skin.png"
            try:
                with open(os.path.join(pdir, saved_skin_file), "wb") as f:
                    f.write(skin_bytes)
            except OSError as exc:
                self.status_lbl.setText(f"Could not save preset skin: {exc}")
                return

        saved_cape_file = ""
        if cape_src and os.path.isfile(cape_src):
            ext = ".gif" if cape_src.lower().endswith(".gif") else ".png"
            saved_cape_file = f"{pid}_cape{ext}"
            try:
                shutil.copy2(cape_src, os.path.join(pdir, saved_cape_file))
            except OSError as exc:
                self.status_lbl.setText(f"Could not save preset cape: {exc}")
                return

        presets = _load_wardrobe_presets()
        presets.append({
            "id": pid,
            "name": name,
            "skin_file": saved_skin_file,
            "variant": "slim" if self._variant == "slim" else "classic",
            "cape_file": saved_cape_file,
            "cape_enabled": bool(saved_cape_file),
            "cape_fit": int(self._cfg.data.get("custom_cape_fit", 0) or 0),
            "cape_mirrored": bool(self._cfg.data.get("custom_cape_mirrored", False)),
            "elytra_sync": bool(self._cfg.data.get("pro_elytra_sync", True)),
            "created_at": now_sec,
            "source": "launcher",
        })
        try:
            _save_wardrobe_presets(presets)
        except OSError as exc:
            self.status_lbl.setText(f"Could not write presets.json: {exc}")
            return

        self._reload_presets_gallery()
        self.status_lbl.setText(f"Saved preset '{name}' to Wardrobe!")
        self.toast_requested.emit(f"Saved preset '{name}'!")

    def _reload_presets_gallery(self) -> None:
        if not hasattr(self, "presets_grid") or self.presets_grid is None:
            return
        self.presets_host.setUpdatesEnabled(False)
        try:
            while self.presets_grid.count():
                it = self.presets_grid.takeAt(0)
                if it.widget():
                    it.widget().deleteLater()

            t = self._theme
            pdir = _wardrobe_presets_dir()
            presets = list(reversed(_load_wardrobe_presets()))

            if not presets:
                empty = QLabel("No saved presets yet. Click 'Save Preset...' on a skin or cape (or in-game) to build your collection.")
                empty.setWordWrap(True)
                empty.setStyleSheet(f"color: {t['text_sub']}; padding: 14px 4px; background: transparent;")
                self.presets_grid.addWidget(empty)
                return

            for entry in presets:
                pid = str(entry.get("id") or "")
                pname = _sanitize_preset_name(str(entry.get("name") or "Preset"), "Preset")
                skin_fn = str(entry.get("skin_file") or "")
                cape_fn = str(entry.get("cape_file") or "")
                variant = "slim" if str(entry.get("variant") or "classic").lower() == "slim" else "classic"
                ely_sync = bool(entry.get("elytra_sync", True))
                skin_fp = os.path.join(pdir, skin_fn) if skin_fn else ""
                cape_fp = os.path.join(pdir, cape_fn) if cape_fn else ""
                has_skin = bool(skin_fp and os.path.isfile(skin_fp))
                has_cape = bool(cape_fp and os.path.isfile(cape_fp))

                row = QFrame()
                row.setObjectName("subCard")
                rl = QHBoxLayout(row)
                rl.setContentsMargins(10, 8, 10, 8)
                rl.setSpacing(10)

                if has_skin:
                    head = QLabel()
                    head.setFixedSize(36, 36)
                    simg = QImage(skin_fp)
                    if not simg.isNull():
                        head.setPixmap(render_skin_head_icon(simg, 36))
                    rl.addWidget(head)

                if has_cape:
                    cthumb = QLabel()
                    cthumb.setFixedSize(24, 38)
                    ctex = _extract_cape_rect(QImage(cape_fp))
                    if not ctex.isNull():
                        cthumb.setPixmap(
                            QPixmap.fromImage(
                                ctex.scaled(24, 38, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
                            )
                        )
                    rl.addWidget(cthumb)

                parts: List[str] = []
                if has_skin:
                    parts.append("Slim Skin" if variant == "slim" else "Classic Skin")
                if has_cape:
                    parts.append("GIF Cape" if cape_fn.lower().endswith(".gif") else "Cape")
                    if ely_sync:
                        parts.append("Elytra Sync")
                if entry.get("source") == "in_game":
                    parts.append("Saved In-Game")
                if not parts:
                    parts.append("Missing files")

                col = QVBoxLayout()
                col.setSpacing(2)
                nl = QLabel(pname)
                nl.setFont(_wfont(9, 800))
                nl.setStyleSheet(f"color: {t['text']}; border: none; background: transparent;")
                sl = QLabel(" · ".join(parts))
                sl.setFont(_wfont(8, 500))
                sl.setStyleSheet(f"color: {t['text_sub']}; border: none; background: transparent;")
                col.addWidget(nl)
                col.addWidget(sl)
                rl.addLayout(col, 1)

                btn_rename = QPushButton("Rename")
                btn_rename.setObjectName("secondaryBtn")
                btn_rename.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_rename.clicked.connect(lambda _c=False, _id=pid, _n=pname: self._rename_wardrobe_preset(_id, _n))
                rl.addWidget(btn_rename)

                btn_equip = QPushButton("Equip")
                btn_equip.setObjectName("accentBtn")
                btn_equip.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_equip.setEnabled(has_skin or has_cape)
                btn_equip.clicked.connect(lambda _c=False, _e=dict(entry): self._equip_wardrobe_preset(_e))
                rl.addWidget(btn_equip)

                btn_del = QPushButton("Delete")
                btn_del.setObjectName("secondaryBtn")
                btn_del.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_del.clicked.connect(lambda _c=False, _id=pid, _n=pname: self._delete_wardrobe_preset(_id, _n))
                rl.addWidget(btn_del)

                self.presets_grid.addWidget(row)
        finally:
            self.presets_host.setUpdatesEnabled(True)

    def _rename_wardrobe_preset(self, preset_id: str, current_name: str) -> None:
        dlg = _PresetNameDialog(
            title="Rename Preset",
            prompt="Choose a new name for this Wardrobe preset.",
            default_name=current_name,
            theme=self._theme,
            confirm_label="Rename",
            parent=self,
        )
        if dlg.exec() != QDialog.DialogCode.Accepted:
            return
        new_name = dlg.preset_name(current_name)
        presets = _load_wardrobe_presets()
        updated = False
        for item in presets:
            if str(item.get("id") or "") == preset_id:
                item["name"] = new_name
                updated = True
                break
        if not updated:
            return
        try:
            _save_wardrobe_presets(presets)
            self._reload_presets_gallery()
            self.status_lbl.setText(f"Renamed preset to '{new_name}'.")
            self.toast_requested.emit(f"Renamed preset to '{new_name}'")
        except OSError as exc:
            self.status_lbl.setText(f"Could not rename preset: {exc}")

    def _equip_wardrobe_preset(self, entry: Dict[str, Any]) -> None:
        pdir = _wardrobe_presets_dir()
        pname = _sanitize_preset_name(str(entry.get("name") or "Preset"), "Preset")
        variant = "slim" if str(entry.get("variant") or "classic").lower() == "slim" else "classic"
        skin_fn = str(entry.get("skin_file") or "")
        cape_fn = str(entry.get("cape_file") or "")
        skin_fp = os.path.join(pdir, skin_fn) if skin_fn else ""
        cape_fp = os.path.join(pdir, cape_fn) if cape_fn else ""

        equipped_parts: List[str] = []

        if "elytra_sync" in entry and isinstance(getattr(self._cfg, "data", None), dict):
            ely_val = bool(entry.get("elytra_sync", True))
            self._cfg.data["pro_elytra_sync"] = ely_val
            if hasattr(self, "chk_pro_elytra"):
                self.chk_pro_elytra.blockSignals(True)
                self.chk_pro_elytra.setChecked(ely_val)
                self.chk_pro_elytra.blockSignals(False)
            self._save_cfg()

        if cape_fp and os.path.isfile(cape_fp):
            ext = ".gif" if cape_fn.lower().endswith(".gif") else ".png"
            capes_dir = os.path.join(_wardrobe_dir(), "capes")
            os.makedirs(capes_dir, exist_ok=True)
            for old_nm in ("equipped_preset.png", "equipped_preset.gif"):
                old_fp = os.path.join(capes_dir, old_nm)
                if os.path.isfile(old_fp):
                    try:
                        os.remove(old_fp)
                    except OSError:
                        pass
            dst_cape = os.path.join(capes_dir, f"equipped_preset{ext}")
            try:
                shutil.copy2(cape_fp, dst_cape)
                self._equip_custom_cape(dst_cape, pname)
                equipped_parts.append("cape")
            except OSError as exc:
                self.status_lbl.setText(f"Could not equip preset cape: {exc}")

        if skin_fp and os.path.isfile(skin_fp):
            try:
                with open(skin_fp, "rb") as f:
                    raw = f.read()
                img = QImage.fromData(raw)
                if _is_valid_mc_skin_image(img):
                    self._set_variant(variant)
                    self._staged_skin_bytes = raw
                    self.stage.set_skin_image(img, variant)
                    self._emit_character_visuals()
                    self._apply_staged_skin()
                    equipped_parts.append("skin")
            except Exception as exc:
                self.status_lbl.setText(f"Could not equip preset skin: {exc}")

        if equipped_parts:
            self.status_lbl.setText(f"Equipped preset '{pname}' ({' + '.join(equipped_parts)})!")
            self.toast_requested.emit(f"Equipped preset '{pname}'!")
        else:
            self.status_lbl.setText(f"Preset '{pname}' has no valid skin or cape files on disk.")

    def _delete_wardrobe_preset(self, preset_id: str, name: str) -> None:
        pdir = _wardrobe_presets_dir()
        presets = _load_wardrobe_presets()
        keep: List[Dict[str, Any]] = []
        removed: Optional[Dict[str, Any]] = None
        for item in presets:
            if str(item.get("id") or "") == preset_id and removed is None:
                removed = item
            else:
                keep.append(item)
        if removed is None:
            return
        try:
            _save_wardrobe_presets(keep)
            for key in ("skin_file", "cape_file"):
                fn = str(removed.get(key) or "")
                if fn:
                    fp = os.path.join(pdir, fn)
                    if os.path.isfile(fp):
                        try:
                            os.remove(fp)
                        except OSError:
                            pass
            self._reload_presets_gallery()
            self.status_lbl.setText(f"Deleted preset '{name}'.")
            self.toast_requested.emit(f"Deleted preset '{name}'")
        except OSError as exc:
            self.status_lbl.setText(f"Could not delete preset: {exc}")

    def _preview_official_cape_bytes(self, cid: str, alias: str) -> None:
        raw = self._official_cape_textures.get(cid)
        if raw:
            img = QImage.fromData(raw)
            if not img.isNull():
                self.stage.set_cape_image(img)
                self._set_facing(True)
                self._emit_character_visuals()
                self.status_lbl.setText(f"Previewing official cape: {alias}")

    def _render_official_capes(self, capes: List[dict]) -> None:
        while self.official_capes_box.count():
            it = self.official_capes_box.takeAt(0)
            if it.widget():
                it.widget().deleteLater()
        self._official_equip_btns.clear()

        t = self._theme
        if not capes:
            msg = QLabel(_wt("ui_no_official_capes", "No unlocked Mojang capes found for the active account (or using a Cracked profile)."))
            msg.setWordWrap(True)
            msg.setStyleSheet(f"color: {t['text_sub']}; font-size: 12px;")
            self.official_capes_box.addWidget(msg)
            return

        for cape in capes:
            cid = str(cape.get("id", ""))
            alias = str(cape.get("alias", "Official Cape"))
            is_act = cape.get("state") == "ACTIVE"
            row = QFrame()
            # Scoped objectName ONLY — zero unscoped inline QSS cascade!
            row.setObjectName("capeRowActive" if is_act else "capeRow")
            rl = QHBoxLayout(row)
            rl.setContentsMargins(12, 8, 12, 8)
            rl.setSpacing(12)

            thumb = QLabel()
            thumb.setFixedSize(28, 44)
            thumb.setStyleSheet(f"background: {t['pill_bg']}; border: 1px solid {t['border']}; border-radius: 4px;")
            raw_tex = self._official_cape_textures.get(cid)
            if raw_tex:
                cimg = _extract_cape_rect(QImage.fromData(raw_tex))
                if not cimg.isNull():
                    thumb.setPixmap(QPixmap.fromImage(cimg.scaled(28, 44, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)))
            rl.addWidget(thumb)

            col = QVBoxLayout()
            col.setSpacing(2)
            lbl = QLabel(alias)
            lbl.setFont(_wfont(10, 800))
            lbl.setStyleSheet(f"color: {t['text']}; border: none; background: transparent;")
            sub = QLabel("Equipped on Mojang Account" if is_act else "Unlocked Official Mojang Cape")
            sub.setFont(_wfont(8, 500))
            sub.setStyleSheet(f"color: {self._accent if is_act else t['text_sub']}; border: none; background: transparent;")
            col.addWidget(lbl)
            col.addWidget(sub)
            rl.addLayout(col, 1)

            if raw_tex:
                btn_prev = QPushButton(_bt(_wt("ui_preview", "Preview")))
                btn_prev.setObjectName("secondaryBtn")
                btn_prev.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_prev.setFixedHeight(34)
                btn_prev.clicked.connect(lambda _c=False, c_id=cid, al=alias: self._preview_official_cape_bytes(c_id, al))
                rl.addWidget(btn_prev)

            btn = AnimatedEquipButton(is_equipped=is_act, theme=t)
            if not is_act:
                btn.clicked.connect(lambda _c=False, c_id=cid, al=alias, b=btn: self._equip_official_click(c_id, al, b))
            self._official_equip_btns[cid] = btn
            rl.addWidget(btn)
            self.official_capes_box.addWidget(row)

    def _equip_official_click(self, cid: str, alias: str, btn: AnimatedEquipButton) -> None:
        btn.set_loading(True)
        self._preview_official_cape_bytes(cid, alias)
        self._set_official_cape(cid)

    def _set_official_cape(self, cape_id: Optional[str]) -> None:
        acc = self._get_account()
        if not acc or acc.get("type") not in ("ms", "microsoft"):
            self.status_lbl.setText("Microsoft account required to manage official Mojang capes.")
            return
        self.status_lbl.setText("Updating official Mojang cape...")
        w = WardrobeCapeActionWorker(acc, cape_id, self)
        w.done.connect(self._on_official_cape_done)
        w.failed.connect(self._on_official_cape_failed)
        self._track_worker(w)
        w.start()

    def _on_official_cape_failed(self, err: str) -> None:
        for b in self._official_equip_btns.values():
            b.set_loading(False)
        self.status_lbl.setText(err)

    def _sync_cosmetics_everywhere(self, account: Optional[Dict[str, Any]] = None, clear_cape_files: bool = False) -> None:
        acc = account if account is not None else self._get_account()
        cfg_data = getattr(self._cfg, "data", None)
        is_pro = self._is_pro()
        synced_paths = set()
        targets = []
        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        if inst_path and os.path.isdir(inst_path):
            np = os.path.abspath(inst_path)
            synced_paths.add(np)
            targets.append(inst_path)
        try:
            from core.instance_manager import InstanceManager
            gdir = str((cfg_data or {}).get("game_dir") or os.path.join(os.path.expanduser("~"), ".lowcoreclient"))
            for other in InstanceManager(gdir).list_instances():
                op = other.get("path", "") if isinstance(other, dict) else ""
                if op and os.path.isdir(op):
                    nop = os.path.abspath(op)
                    if nop not in synced_paths:
                        synced_paths.add(nop)
                        targets.append(op)
        except Exception:
            pass
        try:
            from core.game_launcher import sync_cosmetics_to_instance
            for ip in targets:
                if clear_cape_files:
                    for cname in ("lowcore_cape.png", "lowcore_cape.gif"):
                        cp = os.path.join(ip, "config", cname)
                        if os.path.isfile(cp):
                            try:
                                os.remove(cp)
                            except OSError:
                                pass
                sync_cosmetics_to_instance(ip, account=acc, cfg_data=cfg_data, is_premium=is_pro)
        except Exception:
            pass

    def _on_official_cape_done(self, msg: str, refreshed: Any) -> None:
        if isinstance(refreshed, dict):
            self.account_refreshed.emit(refreshed)
        self._cfg.data["custom_cape_path"] = ""
        self._cfg.data["custom_cape_enabled"] = False
        self._save_cfg()
        self._sync_cosmetics_everywhere(clear_cape_files=True)
        self.status_lbl.setText(msg)
        self.toast_requested.emit(msg)
        self.refresh_profile(force=True)

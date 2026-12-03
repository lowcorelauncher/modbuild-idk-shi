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
from functools import lru_cache
import json
import math
import os
import re
import shutil
import struct
import time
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
    Qt,
    QThread,
    QTimer,
    QVariantAnimation,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QColor,
    QFont,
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
    QColorDialog,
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
    return d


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
    """PyQt6-safe wrapper around QTransform.quadToQuad (returns (ok, transform) in PyQt6)."""
    try:
        res = QTransform.quadToQuad(src_poly, dst_poly)
        if isinstance(res, tuple):
            ok, xform = res
            return xform if ok else None
        if isinstance(res, QTransform):
            return res
    except TypeError:
        xform = QTransform()
        try:
            if QTransform.quadToQuad(src_poly, dst_poly, xform):
                return xform
        except Exception:
            return None
    except Exception:
        return None
    return None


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
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Sans Serif"])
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
            res = _fetch_profile_blocking(self.account)
            self.loaded.emit(res)
        except Exception as exc:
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

class AnimatedEquipButton(QPushButton):
    """Self-painted animated Equip/Equipped button immune to parent stylesheet cascade."""

    def __init__(
        self,
        is_equipped: bool = False,
        theme: Optional[Dict[str, Any]] = None,
        accent_override: Optional[str] = None,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._equipped = bool(is_equipped)
        self._loading = False
        self._theme = dict(theme or {})
        self._accent_override = accent_override
        self._hover = 0.0
        self._sweep = -0.35
        self._pulse = 0.0

        self.setCursor(Qt.CursorShape.ArrowCursor if self._equipped else Qt.CursorShape.PointingHandCursor)
        self.setFixedHeight(34)
        self.setMinimumWidth(96)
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
            target = "2d" if event.position().x() >= self.width() / 2.0 else "3d"
            self.set_mode(target, emit=True)
            event.accept()
            return
        super().mousePressEvent(event)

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
            target = "pose" if event.position().x() >= self.width() / 2.0 else "walk"
            self.set_mode(target, emit=True)
            event.accept()
            return
        super().mousePressEvent(event)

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

        # Pre-cropped UV texture cache (eliminates ~1,500 QImage.copy() heap allocations/sec!)
        self._crop_cache: Dict[Tuple[int, int, int, int, int], QImage] = {}
        self._stage_bg_pm: Optional[QPixmap] = None
        self._stage_bg_key: Optional[Tuple[int, int, str, str, str]] = None

        # Lightweight walking timer (only runs while Wardrobe is visible, focused, not resizing & 3D Walk mode is active)
        self._walk_timer = QTimer(self)
        self._walk_timer.setInterval(48)  # ~21 FPS smooth walk with 33% less CPU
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
        self.setCursor(Qt.CursorShape.OpenHandCursor)

    def _sync_walk_timer(self) -> None:
        should_run = (
            self.isVisible()
            and self._window_active
            and not self._is_resizing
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
        self._sync_walk_timer()

    def _on_walk_tick(self) -> None:
        if not self.isVisible() or not self._window_active or self._is_resizing or self._view_mode != "3d" or self._pose_mode != "walk":
            self._walk_timer.stop()
            return
        self._walk_phase = (self._walk_phase + 0.145) % (math.tau)
        self.update()

    def _on_cape_tick(self) -> None:
        if not self.isVisible() or not self._window_active or self._is_resizing or len(self._cape_frames) <= 1:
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
        self._sync_walk_timer()

    def hideEvent(self, event) -> None:
        super().hideEvent(event)
        if self._walk_timer.isActive():
            self._walk_timer.stop()
        if self._cape_timer.isActive():
            self._cape_timer.stop()
        self._stage_bg_pm = None
        self._crop_cache.clear()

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
        self._sync_walk_timer()
        self.update()

    def set_view_mode(self, mode: str) -> None:
        self._view_mode = "2d" if mode.lower() == "2d" else "3d"
        self.mode_pill.set_mode(self._view_mode, emit=False)
        self.pose_pill.setVisible(self._view_mode == "3d")
        self.setCursor(Qt.CursorShape.OpenHandCursor if self._view_mode == "3d" else Qt.CursorShape.ArrowCursor)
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
        self._variant = "slim" if variant.lower() == "slim" else "classic"
        self._sync_walk_timer()
        self.update()

    def set_variant(self, variant: str) -> None:
        new_var = "slim" if variant.lower() == "slim" else "classic"
        if new_var != self._variant:
            self._variant = new_var
            self._crop_cache.clear()
            self.update()

    def set_cape_image(self, img: Optional[QImage]) -> None:
        self._cape_timer.stop()
        self._cape_frames.clear()
        self._cape_frame_idx = 0
        self._cape = img.convertToFormat(QImage.Format.Format_ARGB32) if (img and not img.isNull()) else None
        self._crop_cache.clear()
        self.update()

    def set_pro_cosmetics_preview(self, cosmetic_3d: str, color_int: int, elytra_sync: bool) -> None:
        self._pro_cosmetic_3d = str(cosmetic_3d or "None")
        self._pro_cosmetic_color = int(color_int or 0xFFF59E0B) & 0xFFFFFFFF
        self._pro_elytra_sync = bool(elytra_sync)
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
            return crop
        srect = QRect(key[1], key[2], key[3], key[4])
        if srect.right() >= tex_src.width() or srect.bottom() >= tex_src.height() or sw <= 0 or sh <= 0:
            return None
        crop = tex_src.copy(srect)
        if len(self._crop_cache) > 280:
            self._crop_cache.clear()
        self._crop_cache[key] = crop
        return crop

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
    def mousePressEvent(self, event) -> None:
        if self._view_mode == "3d" and event.button() == Qt.MouseButton.LeftButton:
            self._dragging = True
            self._yaw_anim.stop()
            self._last_pos = event.position()
            self.setCursor(Qt.CursorShape.ClosedHandCursor)
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:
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

        # Collect renderable faces: (avg_z, layer_bias, quad_pts, tex_img, shade)
        faces_to_draw: List[Tuple[float, int, List[QPointF], QImage, float]] = []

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
                tx = math.radians(tilt_x_deg)
                tz = math.radians(tilt_z_deg)
                ctx, stx = math.cos(tx), math.sin(tx)
                ctz, stz = math.cos(tz), math.sin(tz)
                px0, py0, pz0 = pivot
                rot_c = []
                for vx, vy, vz in corners:
                    dx_p = vx - px0
                    dy_p = vy - py0
                    dz_p = vz - pz0
                    # Rotate around Z (slight outward arm sway)
                    if abs(tilt_z_deg) > 0.01:
                        nx_z = dx_p * ctz - dy_p * stz
                        ny_z = dx_p * stz + dy_p * ctz
                        dx_p, dy_p = nx_z, ny_z
                    # Rotate around X (limb walking swing forward/back)
                    if abs(tilt_x_deg) > 0.01:
                        ny_x = dy_p * ctx - dz_p * stx
                        nz_x = dy_p * stx + dz_p * ctx
                        dy_p, dz_p = ny_x, nz_x
                    rot_c.append((px0 + dx_p, py0 + dy_p, pz0 + dz_p))
                corners = rot_c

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
                if area <= 0.15:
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
                faces_to_draw.append((avg_z, layer_bias, [q0, q1, q2, q3], crop, shade))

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

        # --- 3D Dynamic Billowing Cape Behind Shoulders ---
        if self._cape is not None and not self._cape.isNull():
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

        # Painter's algorithm: back-to-front by avg_z, then base layer before overlay
        faces_to_draw.sort(key=lambda item: (item[0], item[1]))

        p.save()
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, False)
        for _az, _lb, pts, crop, shade in faces_to_draw:
            src_poly = QPolygonF([
                QPointF(0.0, 0.0),
                QPointF(float(crop.width()), 0.0),
                QPointF(float(crop.width()), float(crop.height())),
                QPointF(0.0, float(crop.height())),
            ])
            dst_poly = QPolygonF(pts)
            xform = _quad_to_quad(src_poly, dst_poly)
            if xform is not None:
                p.save()
                p.setTransform(xform, True)
                p.drawImage(0, 0, crop)
                if shade < 0.99:
                    dark_a = int(min(95, (1.0 - shade) * 230))
                    if dark_a > 2:
                        p.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceAtop)
                        p.fillRect(0, 0, crop.width(), crop.height(), QColor(0, 0, 0, dark_a))
                p.restore()

        # --- PRO 3D Cosmetics Overlay Preview (Halo, Royal Crown, Wings, Shoulder Companion, Elytra Sync) ---
        cos_kind = self._pro_cosmetic_3d
        if cos_kind != "None" or (self._pro_elytra_sync and self._cape is not None and not self._cape.isNull()):
            c_argb = self._pro_cosmetic_color
            c_main = QColor((c_argb >> 16) & 0xFF, (c_argb >> 8) & 0xFF, c_argb & 0xFF, 235)
            c_fill = QColor(c_main.red(), c_main.green(), c_main.blue(), 110)

            def _head_xform(x: float, y: float, z: float) -> Tuple[float, float, float]:
                hx, hy, hz = head_pivot
                dy_h = y - hy
                dz_h = z - hz
                nr = math.radians(head_nod)
                cn, sn = math.cos(nr), math.sin(nr)
                ry_n = dy_h * cn - dz_h * sn + hy
                rz_n = dy_h * sn + dz_h * cn + hz
                return _xform_pt(x, ry_n, rz_n)

            if self._pro_elytra_sync and self._cape is not None and not self._cape.isNull():
                # Subtle twin elytra wing outlines peeking beside the cape when synced
                for side in (-1.0, 1.0):
                    w_pts_3d = [
                        _xform_pt(side * 1.2, 8.8, -2.5),
                        _xform_pt(side * 6.8, 11.4, -4.6),
                        _xform_pt(side * 7.4, 21.8, -6.4),
                        _xform_pt(side * 1.6, 20.5, -4.1),
                    ]
                    if all(pt[2] < 8.0 for pt in w_pts_3d):
                        p.setPen(QPen(_hex_col(self._accent, 150), 1.4))
                        p.setBrush(_hex_col(self._accent, 40))
                        p.drawPolygon(QPolygonF([_project(*pt) for pt in w_pts_3d]))

            if cos_kind == "Halo":
                ring_pts = []
                for idx_h in range(18):
                    ang = (idx_h / 18.0) * math.tau
                    ring_pts.append(_project(*_head_xform(math.cos(ang) * 4.8, -2.6, math.sin(ang) * 4.8)))
                p.setBrush(Qt.BrushStyle.NoBrush)
                p.setPen(QPen(QColor(c_main.red(), c_main.green(), c_main.blue(), 85), 5.0))
                p.drawPolygon(QPolygonF(ring_pts))
                p.setPen(QPen(c_main, 2.2))
                p.drawPolygon(QPolygonF(ring_pts))
            elif cos_kind == "Royal Crown":
                base_y, tip_y = -0.35, -2.15
                pts_2d = []
                for idx_c in range(16):
                    ang = (idx_c / 16.0) * math.tau
                    yy = tip_y if (idx_c % 2 == 0) else base_y
                    pts_2d.append(_project(*_head_xform(math.cos(ang) * 4.45, yy, math.sin(ang) * 4.45)))
                p.setPen(QPen(c_main, 2.0))
                p.setBrush(c_fill)
                p.drawPolygon(QPolygonF(pts_2d))
            elif cos_kind in ("Dragon Wings", "Angel Wings"):
                is_angel = (cos_kind == "Angel Wings")
                w_col = QColor(244, 247, 255, 225) if is_angel else c_main
                w_fill = QColor(226, 236, 255, 95) if is_angel else c_fill
                flap = math.sin(phase * 1.4) * 1.4
                for side in (-1.0, 1.0):
                    poly3 = [
                        _xform_pt(side * 2.0, 9.5, -2.6),
                        _xform_pt(side * 12.8, 4.4 + flap, -6.2),
                        _xform_pt(side * 15.2, 11.8 + flap * 0.7, -7.8),
                        _xform_pt(side * 11.4, 19.8, -6.0),
                        _xform_pt(side * 2.2, 16.2, -2.8),
                    ]
                    p.setPen(QPen(w_col, 2.0))
                    p.setBrush(w_fill)
                    p.drawPolygon(QPolygonF([_project(*pt) for pt in poly3]))
                    # Rib struts
                    root2 = _project(*poly3[0])
                    p.setPen(QPen(QColor(w_col.red(), w_col.green(), w_col.blue(), 160), 1.3))
                    p.drawLine(root2, _project(*poly3[2]))
                    p.drawLine(root2, _project(*poly3[3]))
            elif cos_kind == "Shoulder Companion":
                bob_c = math.sin(phase * 2.0) * 0.7
                comp_c = _project(*_xform_pt(-7.2, 4.8 + bob_c, 0.2))
                p.setPen(QPen(c_main, 2.0))
                p.setBrush(c_fill)
                p.drawRoundedRect(QRectF(comp_c.x() - 9.0, comp_c.y() - 9.0, 18.0, 18.0), 4.0, 4.0)
                p.setBrush(QColor("#FFFFFF"))
                p.setPen(Qt.PenStyle.NoPen)
                p.drawEllipse(QPointF(comp_c.x() - 3.2, comp_c.y() - 1.2), 2.0, 2.0)
                p.drawEllipse(QPointF(comp_c.x() + 3.2, comp_c.y() - 1.2), 2.0, 2.0)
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

        if not show_back_now and self._cape is not None:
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

            if self._cape is not None:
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
        p.restore()


# ---------------------------------------------------------------------------
# Main Wardrobe View (Skins & Capes Studio)
# ---------------------------------------------------------------------------

class WardrobeView(QWidget):
    toast_requested = pyqtSignal(str)
    account_refreshed = pyqtSignal(dict)
    character_visual_changed = pyqtSignal(object, object, str)  # (skin_QImage_or_None, cape_QImage_or_None, variant)
    skin_changed = pyqtSignal()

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
        if hasattr(self, "_pro_cos_sub"):
            self._pro_cos_sub.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        if hasattr(self, "pro_cos3d_cb"):
            self.pro_cos3d_cb.set_theme(t)
        if hasattr(self, "pro_pop_fx_cb"):
            self.pro_pop_fx_cb.set_theme(t)
        for sw_attr in ("chk_pro_elytra", "chk_pro_hit_col", "chk_pro_glint", "chk_pro_glint_chroma"):
            if hasattr(self, sw_attr):
                getattr(self, sw_attr).set_theme(t)
        if hasattr(self, "btn_pro_cos_col"):
            self._refresh_pro_color_buttons()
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
        u_row.addWidget(self._btn_pick_skin)
        u_row.addWidget(self.btn_apply_skin)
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

        self._custom_capes_gif_badge = QLabel("PNG/JPG Free · Animated GIF = PRO")
        self._custom_capes_gif_badge.setFont(_wfont(8, 700))
        self._custom_capes_gif_badge.setStyleSheet(
            "color: #F59E0B; background: rgba(245, 158, 11, 0.12); "
            "border: 1px solid rgba(245, 158, 11, 0.35); border-radius: 7px; padding: 3px 9px;"
        )
        ch_row.addWidget(self._custom_capes_gif_badge)
        cl.addLayout(ch_row)

        self._custom_capes_sub = QLabel(
            "Upload your own static .PNG or .JPG cape — syncs straight into Minecraft. Animated .GIF capes require LowCore PRO."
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
        self.pro_cos3d_cb.addItems(["None", "Halo", "Royal Crown", "Dragon Wings", "Angel Wings", "Shoulder Companion"])
        self.pro_cos3d_cb.setFixedHeight(34)
        self.pro_cos3d_cb.currentTextChanged.connect(lambda _t: self._on_pro_cosmetic_edited())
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
        self.pro_pop_fx_cb.currentTextChanged.connect(lambda _t: self._on_pro_cosmetic_edited())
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
        self._reload_saved_skins_gallery(force=True)
        self._reload_cape_presets()
        self._reload_pro_cosmetics_ui()
        self._render_official_capes(self._official_capes)
        self.stage.update()

    def _reload_pro_cosmetics_ui(self) -> None:
        """Load PRO In-Game Cosmetics Studio controls cleanly without triggering recursive saves."""
        if not hasattr(self, "chk_pro_elytra"):
            return
        self._pro_ui_loading = True
        try:
            data = getattr(self._cfg, "data", {}) or {}
            is_pro = self._is_pro()
            ely = bool(data.get("pro_elytra_sync", True))
            c3d = str(data.get("pro_cosmetic_3d", "None") or "None")
            if c3d not in ("None", "Halo", "Royal Crown", "Dragon Wings", "Angel Wings", "Shoulder Companion"):
                c3d = "None"
            c_col = int(data.get("pro_cosmetic_color", 0xFFF59E0B)) & 0xFFFFFFFF
            pop_fx = str(data.get("pro_pop_effect", "None") or "None")
            if pop_fx not in ("None", "Lightning Strike", "Firework Burst", "Ember Vortex", "Chroma Confetti"):
                pop_fx = "None"
            hit_on = bool(data.get("pro_hit_color_enabled", False))
            glint_on = bool(data.get("pro_glint_enabled", False))
            glint_chroma = bool(data.get("pro_glint_chroma", False))

            self.chk_pro_elytra.setChecked(ely)
            self.pro_cos3d_cb.setCurrentText(c3d)
            self.pro_pop_fx_cb.setCurrentText(pop_fx)
            self.chk_pro_hit_col.setChecked(hit_on)
            self.chk_pro_glint.setChecked(glint_on)
            self.chk_pro_glint_chroma.setChecked(glint_chroma)

            if is_pro:
                self._pro_cos_badge.setText("PRO ACTIVE")
                self._pro_cos_badge.setStyleSheet(
                    "color: #10B981; background: rgba(16, 185, 129, 0.14); "
                    "border: 1px solid rgba(16, 185, 129, 0.45); border-radius: 7px; padding: 3px 9px;"
                )
                self._pro_cos_sub.setText(
                    "Equip Animated Elytra Sync, 3D Halo / Crown / Wings, Kill & Totem Pop FX, Custom Hit Flash Tint, and Chroma Enchant Glint in-game."
                )
                self.stage.set_pro_cosmetics_preview(c3d, c_col, ely)
            else:
                self._pro_cos_badge.setText("PRO ONLY")
                self._pro_cos_badge.setStyleSheet(
                    "color: #F59E0B; background: rgba(245, 158, 11, 0.14); "
                    "border: 1px solid rgba(245, 158, 11, 0.45); border-radius: 7px; padding: 3px 9px;"
                )
                self._pro_cos_sub.setText(
                    "Requires LowCore PRO to sync in-game. Static capes & the Zero-Lag Replay Vault stay Free for everyone."
                )
                self.stage.set_pro_cosmetics_preview("None", c_col, False)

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
            self.toast_requested.emit("In-Game Cosmetics Studio requires LowCore PRO!")
            return
        cur = int(self._cfg.data.get(cfg_key, 0xFFF59E0B)) & 0xFFFFFFFF
        init_c = QColor((cur >> 16) & 0xFF, (cur >> 8) & 0xFF, cur & 0xFF, (cur >> 24) & 0xFF if with_alpha else 255)
        opts = QColorDialog.ColorDialogOption.ShowAlphaChannel if with_alpha else QColorDialog.ColorDialogOption(0)
        chosen = QColorDialog.getColor(init_c, self, title, opts)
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
        if not self._is_pro():
            self._reload_pro_cosmetics_ui()
            self.toast_requested.emit("In-Game Cosmetics Studio requires LowCore PRO — Zero-Lag Replay & Static Capes remain Free!")
            return
        self._cfg.data["pro_elytra_sync"] = bool(self.chk_pro_elytra.isChecked())
        self._cfg.data["pro_cosmetic_3d"] = str(self.pro_cos3d_cb.currentText() or "None")
        self._cfg.data["pro_pop_effect"] = str(self.pro_pop_fx_cb.currentText() or "None")
        self._cfg.data["pro_hit_color_enabled"] = bool(self.chk_pro_hit_col.isChecked())
        self._cfg.data["pro_glint_enabled"] = bool(self.chk_pro_glint.isChecked())
        self._cfg.data["pro_glint_chroma"] = bool(self.chk_pro_glint_chroma.isChecked())
        self._save_cfg()

        c_col = int(self._cfg.data.get("pro_cosmetic_color", 0xFFF59E0B)) & 0xFFFFFFFF
        self.stage.set_pro_cosmetics_preview(
            self._cfg.data["pro_cosmetic_3d"],
            c_col,
            self._cfg.data["pro_elytra_sync"],
        )

        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        if inst_path and os.path.isdir(inst_path):
            try:
                from core.game_launcher import sync_cosmetics_to_instance
                sync_cosmetics_to_instance(
                    inst_path,
                    account=self._get_account(),
                    cfg_data=getattr(self._cfg, "data", None),
                )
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
        try:
            inst = self._get_instance()
            inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
            if inst_path and os.path.isdir(inst_path):
                from core.game_launcher import sync_cosmetics_to_instance
                sync_cosmetics_to_instance(
                    inst_path,
                    account=acc,
                    cfg_data=getattr(self._cfg, "data", None),
                )
        except Exception:
            pass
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
            try:
                inst = self._get_instance()
                inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
                if inst_path and os.path.isdir(inst_path):
                    from core.game_launcher import sync_cosmetics_to_instance
                    sync_cosmetics_to_instance(
                        inst_path,
                        account=acc,
                        cfg_data=getattr(self._cfg, "data", None),
                    )
            except Exception:
                pass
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
        is_pro = self._is_pro()
        if os.path.isdir(capes_dir):
            for fn in sorted(os.listdir(capes_dir)):
                low = fn.lower()
                if (low.endswith(".png") or low.endswith(".gif")) and not low.startswith("preset_"):
                    presets.append({
                        "id": fn,
                        "label": os.path.splitext(fn)[0].replace("custom_", "Custom "),
                        "path": os.path.join(capes_dir, fn),
                        "accent": "#F59E0B" if low.endswith(".gif") else self._accent,
                        "is_gif": low.endswith(".gif"),
                    })

        active_custom = str(self._cfg.data.get("custom_cape_path") or "") if self._cfg.data.get("custom_cape_enabled", False) else ""
        for idx, pr in enumerate(presets):
            card = QFrame()
            is_gif = bool(pr.get("is_gif", False))
            locked_gif = is_gif and not is_pro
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
            sub_txt = "Active (In-Game)" if is_sel else ("Requires LowCore PRO (GIF)" if locked_gif else ("Animated GIF · PRO" if is_gif else "Static Cape · Free"))
            sl = QLabel(sub_txt)
            sl.setFont(_wfont(8, 500))
            sl.setStyleSheet(f"color: {'#F59E0B' if locked_gif else (pr['accent'] if is_sel else t['text_sub'])}; border: none; background: transparent;")
            col.addWidget(nl)
            col.addWidget(sl)
            cl.addLayout(col, 1)

            btn = AnimatedEquipButton(is_equipped=is_sel, theme=t, accent_override=pr["accent"])
            if locked_gif:
                btn.setText("PRO Only")
                btn.clicked.connect(lambda _c=False: self.toast_requested.emit("Animated .GIF capes require LowCore PRO — static .PNG capes are free!"))
            elif not is_sel:
                btn.clicked.connect(lambda _c=False, path=pr["path"], name=pr["label"]: self._equip_custom_cape(path, name))
            cl.addWidget(btn)
            self.preset_capes_grid.addWidget(card, idx // 2, idx % 2)
        self.preset_capes_host.setVisible(bool(presets))

    def _upload_custom_cape(self) -> None:
        is_pro = self._is_pro()
        filt = "Cape Images (*.png *.jpg *.jpeg *.gif)"
        fp, _ = QFileDialog.getOpenFileName(self, "Choose Custom Cape (.PNG / .JPG)", "", filt)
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
        if is_gif and not is_pro:
            self.status_lbl.setText("Animated .GIF capes require LowCore PRO — upload a static .PNG or .JPG cape!")
            self.toast_requested.emit("Animated .GIF capes require LowCore PRO — static .PNG/.JPG capes are free!")
            return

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
        if is_gif and not self._is_pro():
            self.status_lbl.setText("Animated .GIF capes require LowCore PRO — static .PNG/.JPG capes are free!")
            self.toast_requested.emit("Animated .GIF capes require LowCore PRO!")
            return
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

        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        if inst_path and os.path.isdir(inst_path):
            try:
                from core.game_launcher import sync_cosmetics_to_instance
                sync_cosmetics_to_instance(
                    inst_path,
                    account=self._get_account(),
                    cfg_data=getattr(self._cfg, "data", None),
                )
            except Exception:
                pass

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
        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        if inst_path and os.path.isdir(inst_path):
            for cname in ("lowcore_cape.png", "lowcore_cape.gif"):
                cp = os.path.join(inst_path, "config", cname)
                if os.path.isfile(cp):
                    try:
                        os.remove(cp)
                    except Exception:
                        pass
            try:
                from core.game_launcher import sync_cosmetics_to_instance
                sync_cosmetics_to_instance(
                    inst_path,
                    account=self._get_account(),
                    cfg_data=getattr(self._cfg, "data", None),
                )
            except Exception:
                pass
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
        if cp and cp.lower().endswith(".gif") and not self._is_pro():
            return
        if cp and os.path.isfile(cp):
            if self.stage.set_cape_file(cp):
                self._emit_character_visuals()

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

    def _on_official_cape_done(self, msg: str, refreshed: Any) -> None:
        if isinstance(refreshed, dict):
            self.account_refreshed.emit(refreshed)
        self._cfg.data["custom_cape_path"] = ""
        self._save_cfg()
        self.status_lbl.setText(msg)
        self.toast_requested.emit(msg)
        self.refresh_profile(force=True)

"""
LowCore Modern 1.21 Voxel 3D Minecraft Village Diorama + World-Integrated 3D Player (PyQt6)

Features:
- Authentic Modern Minecraft 1.21 (JAPPA) 16x16 pixel-art textures built via ultra-fast bytearray buffers (< 3ms/biome):
  * Rounded organic grey Cobblestone (zero dark brick grids)
  * Warm honey-golden Oak Planks with soft horizontal wood grain & staggered joints
  * Soft vertical Oak Log bark + pale creamy sapwood rings with crisp 1px outer bark rim
  * REAL 3D Cross-Hatched Tall Wheat & Carrot Crops rising out of moist furrowed farmland + 3D flowers & grass tufts
  * Clear Modern 1.21 translucent-look Glass Panes with crisp specular diagonal glints (warm lantern glow at night)
  * Golden straw Hay Bales with crisp red twine bands, shimmering modern Azure Water, lush dappled Foliage
- 100% Loaded Rolling Horizon (zero empty blue chunk cutoff!):
  * Sweeping terraced biome hills extending all the way back to z=26 with distant hillside cottages, forest trees,
    Minecraft blocky clouds, sun/moon, and authentic atmospheric Minecraft distance fog blending smoothly into sky_hor.
- True World-Space Integrated 3D Player Character:
  * Projected through the EXACT SAME `_VillageCamera` as the village blocks, standing flush at y=0.94 on the dirt path!
  * Confident living hero stance (contrapposto stride, expressive arms, lively head tilt/look-around, gentle breathing),
    full 64x64 modern skin 3D outer layers (hat, jacket, both sleeves, both pant legs), cape draped cleanly behind back,
    true 3D world-plane cast shadow on the dirt path, and biome-matched sunlight + warm lantern bounce!
"""

from __future__ import annotations

from functools import lru_cache
import math
import os
import re
from typing import Any, Dict, List, Optional, Tuple
import zipfile

from PyQt6.QtCore import QPointF, QRectF, Qt
from PyQt6.QtGui import (
    QColor,
    QFont,
    QFontMetricsF,
    QImage,
    QLinearGradient,
    QPainter,
    QPen,
    QPixmap,
    QPolygonF,
    QRadialGradient,
    QTransform,
)

BIOME_OPTIONS: List[Tuple[str, str]] = [
    ("Plains Village (3D)", "plains"),
    ("Snowy Village (3D)", "snowy"),
    ("Desert Village (3D)", "desert"),
    ("Taiga Village (3D)", "taiga"),
    ("Savanna Village (3D)", "savanna"),
    ("Cherry Grove Village (3D)", "cherry"),
    ("Instance Cover Art", "instance_art"),
]


BIOME_THEMES: Dict[str, Dict[str, Any]] = {
    "plains": {
        "sky_top": "#5696F5",
        "sky_mid": "#8AC2FA",
        "sky_hor": "#C8E5FF",
        "fog_rgb": (196, 226, 252),
        "cloud_col": "#FFFFFF",
        # Modern 1.21 JAPPA Oak Planks (warm honey-gold, soft contrast!)
        "planks": ((186, 148, 92), (168, 132, 80), (200, 163, 106), (134, 102, 58)),
        # Clean Plains Village Oak Roof Stairs (distinct warm golden-amber oak)
        "roof": ((166, 128, 76), (149, 113, 64), (182, 144, 90), (118, 86, 46)),
        # Modern 1.21 Oak Log bark & creamy sapwood rings
        "log_bark": ((116, 91, 59), (98, 75, 47), (132, 105, 70)),
        "log_end": ((196, 159, 104), (174, 138, 88), (104, 80, 50)),
        "ground": "grass",
        "ground_side": "grass_dirt",
        "path": "dirt_path",
        "foundation": "cobble",
        "roof_trim": "cobble",
        "fountain_liq": "water",
        "leaves": ((82, 148, 52), (58, 114, 36), (108, 176, 68), None),
        "wool_a": (244, 206, 54),
        "wool_b": (246, 246, 244),
        "light_dir": (-0.46, 0.84, -0.29),
        "ambient": 0.76,
        "lantern_glow": "#FFC15E",
        "sun_tint": (255, 246, 224),
        "is_night": False,
    },
    "snowy": {
        "sky_top": "#14223F",
        "sky_mid": "#2A4572",
        "sky_hor": "#6589B4",
        "fog_rgb": (101, 137, 180),
        "cloud_col": "#DCEBFF",
        # Modern 1.21 Spruce Planks (rich smooth warm cocoa-spruce)
        "planks": ((124, 88, 52), (108, 75, 43), (138, 100, 62), (82, 55, 30)),
        "roof": ((104, 72, 42), (90, 61, 34), (118, 84, 50), (68, 45, 24)),
        "log_bark": ((74, 50, 32), (58, 38, 24), (88, 62, 40)),
        "log_end": ((142, 104, 66), (118, 84, 50), (68, 45, 28)),
        "ground": "snow",
        "ground_side": "snow_dirt",
        "path": "snow_path",
        "foundation": "cobble",
        "roof_trim": "cobble",
        "fountain_liq": "ice",
        "leaves": ((52, 92, 74), (36, 68, 54), (72, 116, 96), (232, 244, 255)),
        "wool_a": (72, 152, 220),
        "wool_b": (242, 249, 255),
        "light_dir": (-0.50, 0.80, -0.33),
        "ambient": 0.68,
        "lantern_glow": "#FFA842",
        "sun_tint": (205, 225, 255),
        "is_night": True,
    },
    "desert": {
        "sky_top": "#4486DE",
        "sky_mid": "#8FC2F0",
        "sky_hor": "#F2DBB3",
        "fog_rgb": (240, 219, 179),
        "cloud_col": "#FFF9F0",
        # Modern 1.21 Smooth Sandstone
        "planks": ((226, 208, 156), (212, 192, 140), (238, 222, 174), (186, 166, 116)),
        "roof": ((210, 122, 68), (190, 104, 54), (226, 140, 86), (156, 82, 40)),
        "log_bark": ((214, 194, 142), (196, 176, 124), (228, 210, 160)),
        "log_end": ((234, 216, 166), (212, 192, 140), (176, 156, 108)),
        "ground": "sand",
        "ground_side": "sandstone",
        "path": "sandstone",
        "foundation": "sandstone",
        "roof_trim": "sandstone",
        "fountain_liq": "water",
        "leaves": ((78, 138, 58), (58, 110, 44), (102, 164, 78), None),
        "wool_a": (218, 116, 52),
        "wool_b": (250, 236, 196),
        "light_dir": (-0.54, 0.78, -0.32),
        "ambient": 0.78,
        "lantern_glow": "#FFBA52",
        "sun_tint": (255, 240, 206),
        "is_night": False,
    },
    "taiga": {
        "sky_top": "#395D7E",
        "sky_mid": "#7296B2",
        "sky_hor": "#B4CBDC",
        "fog_rgb": (180, 203, 220),
        "cloud_col": "#EDF3F8",
        "planks": ((122, 86, 50), (106, 73, 41), (136, 98, 60), (80, 54, 29)),
        "roof": ((94, 64, 36), (78, 52, 28), (108, 76, 44), (60, 40, 20)),
        "log_bark": ((70, 48, 30), (54, 36, 22), (84, 58, 38)),
        "log_end": ((136, 98, 62), (112, 78, 48), (64, 42, 26)),
        "ground": "podzol",
        "ground_side": "podzol_dirt",
        "path": "cobble",
        "foundation": "moss_cobble",
        "roof_trim": "moss_cobble",
        "fountain_liq": "water",
        "leaves": ((48, 92, 60), (34, 68, 44), (66, 114, 78), None),
        "wool_a": (182, 66, 56),
        "wool_b": (238, 234, 226),
        "light_dir": (-0.48, 0.80, -0.35),
        "ambient": 0.70,
        "lantern_glow": "#FFA43B",
        "sun_tint": (236, 242, 248),
        "is_night": False,
    },
    "savanna": {
        "sky_top": "#4A74B8",
        "sky_mid": "#A8909C",
        "sky_hor": "#F2B87D",
        "fog_rgb": (242, 184, 125),
        "cloud_col": "#FFF0DF",
        # Modern 1.21 Acacia Planks
        "planks": ((188, 102, 54), (168, 88, 44), (204, 118, 68), (134, 66, 30)),
        "roof": ((166, 84, 42), (146, 70, 34), (184, 98, 54), (116, 54, 24)),
        "log_bark": ((112, 106, 98), (94, 88, 80), (128, 122, 112)),
        "log_end": ((186, 98, 52), (156, 78, 40), (102, 96, 88)),
        "ground": "savanna_grass",
        "ground_side": "savanna_dirt",
        "path": "dirt_path",
        "foundation": "cobble",
        "roof_trim": "cobble",
        "fountain_liq": "water",
        "leaves": ((124, 148, 56), (98, 118, 42), (146, 172, 70), None),
        "wool_a": (222, 96, 46),
        "wool_b": (248, 232, 192),
        "light_dir": (-0.52, 0.78, -0.34),
        "ambient": 0.75,
        "lantern_glow": "#FFB048",
        "sun_tint": (255, 228, 192),
        "is_night": False,
    },
    "cherry": {
        "sky_top": "#5E88E2",
        "sky_mid": "#A8B8F2",
        "sky_hor": "#FCD6E4",
        "fog_rgb": (250, 214, 228),
        "cloud_col": "#FFF7FA",
        # Modern 1.21 Cherry Planks
        "planks": ((230, 184, 194), (214, 166, 178), (242, 200, 210), (178, 128, 140)),
        "roof": ((186, 96, 124), (164, 78, 104), (204, 114, 142), (132, 58, 82)),
        "log_bark": ((70, 38, 50), (54, 28, 38), (86, 50, 64)),
        "log_end": ((226, 178, 190), (196, 142, 156), (66, 36, 48)),
        "ground": "cherry_grass",
        "ground_side": "grass_dirt",
        "path": "dirt_path",
        "foundation": "cobble",
        "roof_trim": "cobble",
        "fountain_liq": "water",
        "leaves": ((246, 162, 194), (224, 134, 170), (255, 202, 224), None),
        "wool_a": (242, 148, 184),
        "wool_b": (254, 248, 252),
        "light_dir": (-0.46, 0.82, -0.33),
        "ambient": 0.77,
        "lantern_glow": "#FFD47A",
        "sun_tint": (255, 240, 246),
        "is_night": False,
    },
}


def _hex(h: str, alpha: int = 255) -> QColor:
    c = QColor(h)
    c.setAlpha(max(0, min(255, alpha)))
    return c


def _h2(x: int, y: int, seed: int = 0) -> int:
    n = (x * 374761393 + y * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return (n ^ (n >> 16)) & 0xFF


def _clamp(v: int) -> int:
    return 0 if v < 0 else (255 if v > 255 else v)


def _jrgb(rgb: Tuple[int, int, int], hv: int, amp: int) -> Tuple[int, int, int]:
    d = ((hv - 128) * amp) >> 7
    return (_clamp(rgb[0] + d), _clamp(rgb[1] + d), _clamp(rgb[2] + d))


def _lerp_rgb(a: Tuple[int, int, int], b: Tuple[int, int, int], t: float) -> Tuple[int, int, int]:
    it = 1.0 - t
    return (
        _clamp(int(a[0] * it + b[0] * t)),
        _clamp(int(a[1] * it + b[1] * t)),
        _clamp(int(a[2] * it + b[2] * t)),
    )


def _buf_to_qimage(buf: bytearray) -> QImage:
    return QImage(bytes(buf), 16, 16, 64, QImage.Format.Format_RGBA8888).copy()


# ---------------------------------------------------------------------------
# Authentic Modern Minecraft 1.21 (JAPPA) 16x16 Block Textures (< 4ms/biome!)
# ---------------------------------------------------------------------------

def _tex_planks(cols: Tuple[Tuple[int, int, int], ...], seed: int) -> QImage:
    """Modern 1.21 JAPPA Planks: 4 smooth horizontal boards, gentle grain, only 1 subtle vertical joint/row."""
    base, dark, hi, seam = cols
    joints = (4, 11, 2, 13)  # Authentic Minecraft staggered plank joints (1 per row!)
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        row = y >> 2
        ly = y & 3
        jx = joints[row]
        for x in range(16):
            h = _h2(x, y, seed)
            # Smooth horizontal wood grain (runs horizontally in 3-4px bands)
            grain = _h2(x >> 2, y, seed + 31)
            if ly == 3:
                # Soft modern plank groove (blended, never harsh black)
                c = _lerp_rgb(seam, dark, 0.35 if grain > 120 else 0.15)
            elif x == jx:
                # Subtle single vertical end-joint per plank
                c = _lerp_rgb(seam, dark, 0.42)
            elif ly == 0:
                # Gentle sunlit top bevel along each plank board
                c = hi if grain > 90 else base
            elif ly == 1:
                c = hi if grain > 185 else (dark if grain < 65 else base)
            else:
                c = dark if grain < 115 else base
            r, g, b = _jrgb(c, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_log_bark(cols: Tuple[Tuple[int, int, int], ...], seed: int) -> QImage:
    """Modern 1.21 JAPPA Log Bark: organic vertical fibrous bark ribbons (zero harsh barcode stripes)."""
    base, dark, hi = cols
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            # Wavy organic vertical bark streak
            warp = 1 if _h2(x >> 1, y >> 2, seed + 5) > 150 else 0
            streak = _h2((x + warp) & 15, y >> 2, seed + 13)
            h = _h2(x, y, seed)
            if streak < 72:
                c = dark
            elif streak > 185:
                c = hi
            else:
                c = base
            r, g, b = _jrgb(c, h, 5)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_log_end(cols: Tuple[Tuple[int, int, int], ...], seed: int) -> QImage:
    """Modern 1.21 JAPPA Log Top: creamy warm sapwood rings with crisp 1px outer bark border."""
    inner, mid, bark = cols
    hi_wood = (_clamp(inner[0] + 12), _clamp(inner[1] + 10), _clamp(inner[2] + 8))
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        dy = abs(y - 7.5)
        for x in range(16):
            dx = abs(x - 7.5)
            d_box = max(dx, dy)
            d_rad = math.sqrt(dx * dx + dy * dy)
            h = _h2(x, y, seed)
            if x == 0 or x == 15 or y == 0 or y == 15:
                c = bark  # Thin authentic 1px outer bark rim
            elif d_box > 5.8:
                c = mid
            elif 4.1 < d_rad < 5.0 or 2.0 < d_rad < 2.8:
                c = mid
            elif d_rad < 1.8:
                c = hi_wood
            else:
                c = inner if h > 70 else mid
            r, g, b = _jrgb(c, h, 5)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_cobble(mossy: bool, seed: int) -> QImage:
    """Modern 1.21 JAPPA Cobblestone: soft rounded organic irregular light-grey stones (NOT dark bricks!)."""
    # Hand-tuned 16x16 JAPPA-style cobblestone height/stone map (0=crevice, 1=dark edge, 2=body, 3=light stone, 4=highlight)
    pattern = (
        "1233321012332101",
        "2344332123433212",
        "2333322123332212",
        "1222210012221001",
        "0111001221100122",
        "2210123443212343",
        "3321234433212332",
        "2211233322101221",
        "1001122211012210",
        "1221001101234321",
        "3432123321233321",
        "3332124432122210",
        "2221013322100111",
        "0110122210123321",
        "2321234321234321",
        "1210122210122210",
    )
    palette = (
        (104, 106, 110),  # 0: soft warm crevice (never harsh black!)
        (124, 126, 130),  # 1: stone bevel edge
        (146, 148, 152),  # 2: classic modern cobblestone body
        (164, 166, 170),  # 3: sunlit stone face
        (180, 182, 186),  # 4: crisp top highlight
    )
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        row_s = pattern[y]
        for x in range(16):
            lv = int(row_s[x])
            h = _h2(x, y, seed)
            c = palette[lv]
            if mossy and ((lv <= 1 and h > 110) or (lv == 2 and h > 195)):
                c = (94, 134, 66) if lv >= 1 else (70, 108, 48)
            r, g, b = _jrgb(c, h, 5)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_grass_modern(base: Tuple[int, int, int], dark: Tuple[int, int, int], hi: Tuple[int, int, int], seed: int) -> QImage:
    """Modern 1.21 JAPPA Grass / Dirt Path / Sand: soft painterly organic 2x2 clusters (no 1.2 static!)."""
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            # Blend coarse organic cluster + subtle fine dither
            cl = _h2(x >> 1, y >> 1, seed + 17)
            h = _h2(x, y, seed)
            v = (cl * 3 + h) >> 2
            if v < 82:
                c = dark
            elif v > 186:
                c = hi
            else:
                c = base
            r, g, b = _jrgb(c, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_grass_side(top_rgb: Tuple[int, int, int], top_alt: Tuple[int, int, int], dirt_rgb: Tuple[int, int, int], seed: int) -> QImage:
    dirt_dk = (_clamp(dirt_rgb[0] - 18), _clamp(dirt_rgb[1] - 14), _clamp(dirt_rgb[2] - 10))
    dirt_hi = (_clamp(dirt_rgb[0] + 14), _clamp(dirt_rgb[1] + 11), _clamp(dirt_rgb[2] + 8))
    drips = (4, 5, 4, 3, 4, 6, 5, 4, 3, 5, 6, 4, 3, 4, 5, 4)
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            h = _h2(x, y, seed + 2)
            cl = _h2(x >> 1, y >> 1, seed + 9)
            if y < drips[x]:
                c = top_rgb if (y < drips[x] - 1 and cl > 75) else top_alt
                r, g, b = _jrgb(c, h, 4)
            else:
                c = dirt_dk if cl < 78 else (dirt_hi if cl > 192 else dirt_rgb)
                r, g, b = _jrgb(c, h, 5)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_water_modern(seed: int) -> QImage:
    """Modern 1.21 shimmering Azure Water with gentle flowing horizontal wave highlights."""
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            wave = math.sin((x * 0.55 + y * 0.9) * 0.7) + math.cos((x * 0.8 - y * 0.45) * 0.6)
            h = _h2(x, y, seed)
            if wave > 1.05:
                c = (104, 178, 248)
            elif wave > 0.25:
                c = (68, 144, 232)
            elif wave < -0.75:
                c = (44, 108, 198)
            else:
                c = (56, 128, 218)
            r, g, b = _jrgb(c, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_farmland(seed: int) -> QImage:
    """Moist dark tilled Minecraft 1.21 farmland soil with clean horizontal irrigation furrows."""
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        furrow = (y & 3)
        for x in range(16):
            h = _h2(x, y, seed)
            if furrow == 0:
                c = (64, 38, 22)   # Deep moist soil groove
            elif furrow == 1:
                c = (94, 58, 34)   # Sunlit ridge edge
            else:
                c = (80, 48, 28)   # Moist tilled soil body
            r, g, b = _jrgb(c, h, 5)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_wheat_sprite(ripe_gold: bool, seed: int) -> QImage:
    """TRUE transparent 16x16 Modern 1.21 3D Wheat / Carrot stalk sprite rendered on crossed vertical planes!"""
    buf = bytearray(1024)
    # 5 organic vertical stalks across 16px width with swaying golden wheat heads / leafy carrot fronds
    stalk_cols = (2, 5, 8, 11, 14)
    stalk_heights = (13, 15, 14, 15, 12)
    for idx_s, sx in enumerate(stalk_cols):
        sh = stalk_heights[idx_s]
        for row_from_bot in range(sh):
            y = 15 - row_from_bot
            # Slight organic sway near top
            sway = (1 if (idx_s & 1) == 0 else -1) if row_from_bot > sh - 4 else 0
            cx = max(0, min(15, sx + sway))
            h = _h2(cx, y, seed + idx_s)
            if ripe_gold:
                if row_from_bot >= sh - 5:
                    # Plump golden Minecraft 1.21 wheat ear!
                    c_main = (232, 198, 72) if (row_from_bot & 1) == 0 else (208, 170, 50)
                    c_side = (246, 218, 98) if row_from_bot >= sh - 3 else (188, 154, 48)
                    for dx in (-1, 0, 1):
                        px = cx + dx
                        if 0 <= px < 16 and (dx == 0 or row_from_bot < sh - 1):
                            r, g, b = _jrgb(c_main if dx == 0 else c_side, h, 6)
                            o = (y * 16 + px) * 4
                            buf[o] = r; buf[o + 1] = g; buf[o + 2] = b; buf[o + 3] = 255
                else:
                    # Lush green-to-olive wheat stem
                    c_stem = (116, 152, 52) if row_from_bot > 4 else (74, 124, 42)
                    r, g, b = _jrgb(c_stem, h, 5)
                    o = (y * 16 + cx) * 4
                    buf[o] = r; buf[o + 1] = g; buf[o + 2] = b; buf[o + 3] = 255
                    # Small side blade leaf midway up
                    if row_from_bot in (4, 5, 7):
                        lx = max(0, min(15, cx + (1 if (idx_s & 1) == 0 else -1)))
                        o2 = (y * 16 + lx) * 4
                        buf[o2] = _clamp(r + 12); buf[o2 + 1] = _clamp(g + 16); buf[o2 + 2] = b; buf[o2 + 3] = 255
            else:
                # Lush vibrant Minecraft carrot/potato leafy tops + peeking orange carrot crown at soil!
                if row_from_bot <= 2:
                    c_car = (234, 126, 36) if row_from_bot == 1 else (204, 102, 26)
                    for dx in (0, 1 if idx_s % 2 == 0 else -1):
                        px = max(0, min(15, cx + dx))
                        o = (y * 16 + px) * 4
                        buf[o] = c_car[0]; buf[o + 1] = c_car[1]; buf[o + 2] = c_car[2]; buf[o + 3] = 255
                elif row_from_bot <= 10:
                    c_leaf = (92, 174, 54) if row_from_bot >= 7 else (64, 138, 42)
                    span = (-1, 0, 1) if 4 <= row_from_bot <= 8 else (0,)
                    for dx in span:
                        px = cx + dx
                        if 0 <= px < 16:
                            r, g, b = _jrgb(c_leaf, _h2(px, y, seed), 7)
                            o = (y * 16 + px) * 4
                            buf[o] = r; buf[o + 1] = g; buf[o + 2] = b; buf[o + 3] = 255
    return _buf_to_qimage(buf)


def _tex_flower_sprite(petal_rgb: Tuple[int, int, int], center_rgb: Tuple[int, int, int], seed: int) -> QImage:
    """Transparent 16x16 3D Minecraft Poppy / Dandelion crossed-plane sprite."""
    buf = bytearray(1024)
    # Green stem & leaves
    for y in range(7, 16):
        o = (y * 16 + 7) * 4
        buf[o] = 62; buf[o + 1] = 132; buf[o + 2] = 42; buf[o + 3] = 255
        if y in (11, 12):
            o2 = (y * 16 + 8) * 4
            buf[o2] = 84; buf[o2 + 1] = 158; buf[o2 + 2] = 52; buf[o2 + 3] = 255
        if y in (12, 13):
            o3 = (y * 16 + 6) * 4
            buf[o3] = 74; buf[o3 + 1] = 148; buf[o3 + 2] = 46; buf[o3 + 3] = 255
    # Crisp pixel blossom head
    for y in range(4, 9):
        for x in range(5, 10):
            if (x in (5, 9) and y in (4, 8)):
                continue
            c = center_rgb if (6 <= x <= 8 and 5 <= y <= 7 and (x == 7 or y == 6)) else petal_rgb
            r, g, b = _jrgb(c, _h2(x, y, seed), 5)
            o = (y * 16 + x) * 4
            buf[o] = r; buf[o + 1] = g; buf[o + 2] = b; buf[o + 3] = 255
    return _buf_to_qimage(buf)


def _tex_hay_bale(seed: int) -> QImage:
    """Modern 1.21 Hay Bale: smooth golden vertical straw + two crisp red twine bands."""
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        is_band = y in (4, 11)
        for x in range(16):
            h = _h2(x, y, seed)
            if is_band:
                c = (188, 50, 38) if (x & 1) == 0 else (162, 40, 30)
            else:
                st = _h2(x, y >> 2, seed + 7)
                c = (232, 198, 72) if st > 175 else ((196, 160, 48) if st < 75 else (216, 180, 58))
            r, g, b = _jrgb(c, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_window(frame_rgb: Tuple[int, int, int], night: bool) -> QImage:
    """Modern 1.21 Glass Pane: clean thin frame + clear luminous sky glass with diagonal specular streaks."""
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            if x == 0 or x == 15 or y == 0 or y == 15:
                r, g, b = _jrgb(frame_rgb, _h2(x, y, 41), 4)
            elif x == 1 or x == 14 or y == 1 or y == 14:
                # Delicate modern glass inner rim
                r, g, b = (214, 236, 250) if not night else (255, 220, 134)
            elif night:
                d = abs(x - 7.5) + abs(y - 7.5)
                r, g, b = (255, 236, 162) if d < 4.5 else (246, 178, 66)
            else:
                # Modern 1.21 crisp glass specular streaks (clean open pane, NO chunky cross-bars!)
                glint = ((x + y) in (7, 8) and 2 <= x <= 6) or ((x + y) in (19, 20) and 9 <= x <= 13)
                r, g, b = (242, 251, 255) if glint else (172, 214, 240)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_door_top(cols: Tuple[Tuple[int, int, int], ...], night: bool = False) -> QImage:
    """Modern 1.21 Oak/Spruce Door Upper Half: 4 recessed window panes over cozy dark interior + iron hinges."""
    base, dark, hi, seam = cols
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            h = _h2(x, y, 52)
            if x in (0, 15) or y == 0:
                r, g, b = _jrgb(seam, h, 4)
            elif (3 <= y <= 6 or 8 <= y <= 11) and (3 <= x <= 6 or 9 <= x <= 12):
                if night:
                    r, g, b = (242, 182, 74)
                else:
                    r, g, b = (62, 52, 46) if (x + y) % 5 != 0 else (98, 114, 126)
            elif y in (2, 7, 12) or x in (2, 7, 8, 13):
                r, g, b = _jrgb(dark, h, 4)
            elif 13 <= y <= 14 and 12 <= x <= 13:
                r, g, b = (196, 204, 214)  # iron handle
            else:
                r, g, b = _jrgb(hi if (x & 3) == 1 else base, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_door_bottom(cols: Tuple[Tuple[int, int, int], ...]) -> QImage:
    """Modern 1.21 Oak/Spruce Door Lower Half: solid recessed vertical wood panels & iron hinge."""
    base, dark, hi, seam = cols
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            h = _h2(x, y, 53)
            if x in (0, 15) or y == 15:
                r, g, b = _jrgb(seam, h, 4)
            elif 1 <= y <= 2 and 12 <= x <= 13:
                r, g, b = (196, 204, 214)  # latch plate
            elif (3 <= y <= 12) and (x in (2, 7, 8, 13) or y in (3, 12)):
                r, g, b = _jrgb(dark, h, 4)
            elif (4 <= y <= 11) and (3 <= x <= 6 or 9 <= x <= 12):
                r, g, b = _jrgb(dark if (x & 1) == 0 else base, h, 4)
            else:
                r, g, b = _jrgb(hi if (x & 3) == 1 else base, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_lantern() -> QImage:
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            border = x <= 2 or x >= 13 or y <= 2 or y >= 13
            if border or (x in (5, 10) and (y <= 4 or y >= 11)):
                r, g, b = (78, 92, 110) if (x == 2 or y == 2) else (48, 58, 74)
            else:
                d = abs(x - 7.5) + abs(y - 7.5)
                r, g, b = (255, 248, 206) if d < 4.2 else (255, 178, 56)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_leaves(cols: Tuple[Any, ...], seed: int) -> QImage:
    """Modern 1.21 lush dappled foliage clusters (distinct sunlit leaf clusters + deep pockets)."""
    cb, cd, ch, frost = cols
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            cl = _h2(x >> 1, y >> 1, seed + 11)
            h = _h2(x, y, seed)
            if frost is not None and y < 5 and (cl > 95 or h > 165):
                c = frost
            elif cl < 72 or h < 45:
                c = cd
            elif cl > 180 or (h > 205 and y < 12):
                c = ch
            else:
                c = cb
            r, g, b = _jrgb(c, h, 5)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


def _tex_ice() -> QImage:
    buf = bytearray(1024)
    idx = 0
    for y in range(16):
        for x in range(16):
            h = _h2(x, y, 61)
            diag = (x + y) & 7
            c = (190, 224, 255) if (diag == 1 and (x % 5 < 3)) else ((108, 162, 226) if diag == 5 else (142, 192, 244))
            r, g, b = _jrgb(c, h, 4)
            buf[idx] = r; buf[idx + 1] = g; buf[idx + 2] = b; buf[idx + 3] = 255
            idx += 4
    return _buf_to_qimage(buf)


# ---------------------------------------------------------------------------
# Real Minecraft 1.21 Texture Extractor (Auto-reads installed MC .jar or assets/village_pack.zip!)
# ---------------------------------------------------------------------------

_CACHED_TEX_SOURCE: Optional[Tuple[str, str]] = None  # ("dir"|"zip", path) or ("none", "")


def _parse_mc_version_tuple(path: str) -> Tuple[int, int, int]:
    """Extracts semantic Minecraft version (e.g. '1.21.11' -> (1, 21, 11)) so 1.21+ always beats 1.8.9!"""
    name = os.path.basename(path)
    m = re.search(r"(\d+)\.(\d+)(?:\.(\d+))?", name)
    if not m:
        parent = os.path.basename(os.path.dirname(path))
        m = re.search(r"(\d+)\.(\d+)(?:\.(\d+))?", parent)
    if m:
        return (int(m.group(1)), int(m.group(2)), int(m.group(3) or 0))
    return (0, 0, 0)


def _find_texture_pack_source() -> Tuple[str, str]:
    """Finds custom assets/village_pack(.zip) first, then highest-version Minecraft 1.21+ client .jar (< 5ms)."""
    global _CACHED_TEX_SOURCE
    if _CACHED_TEX_SOURCE is not None:
        return _CACHED_TEX_SOURCE

    base = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    # Priority 1: Custom resource pack dropped by user in assets/village_pack/ or assets/village_pack.zip
    pack_dir = os.path.join(base, "assets", "village_pack")
    if os.path.isdir(os.path.join(pack_dir, "assets", "minecraft", "textures", "block")):
        _CACHED_TEX_SOURCE = ("dir", pack_dir)
        return _CACHED_TEX_SOURCE
    for zname in ("village_pack.zip", "texture_pack.zip", "resource_pack.zip"):
        zp = os.path.join(base, "assets", zname)
        if os.path.isfile(zp):
            try:
                with zipfile.ZipFile(zp, "r") as zf:
                    if any(n.endswith("textures/block/oak_planks.png") for n in zf.namelist()):
                        _CACHED_TEX_SOURCE = ("zip", zp)
                        return _CACHED_TEX_SOURCE
            except Exception:
                pass

    # Priority 2: Auto-detect highest-version Minecraft client .jar (1.21.11 > 1.21.9 > 1.20 > 1.14)
    home = os.path.expanduser("~")
    cand_roots = [
        os.path.join(base, "versions"),
        os.path.join(base, "instances"),
        os.path.join(home, ".lowcoreclient", "versions"),
        os.path.join(home, ".lowcoreclient", "instances"),
        os.path.join(home, ".lowcorelauncher", "versions"),
        os.path.join(home, ".lowcorelauncher", "instances"),
        os.path.join(home, ".minecraft", "versions"),
    ]
    appdata = os.environ.get("APPDATA", "")
    if appdata:
        cand_roots.append(os.path.join(appdata, ".minecraft", "versions"))

    jar_candidates: List[Tuple[Tuple[int, int, int], float, str]] = []
    seen: set = set()
    for root in cand_roots:
        if not os.path.isdir(root):
            continue
        try:
            for entry in os.scandir(root):
                if not entry.is_dir():
                    continue
                direct_jar = os.path.join(entry.path, f"{entry.name}.jar")
                if os.path.isfile(direct_jar) and direct_jar not in seen:
                    if os.path.getsize(direct_jar) > 4_000_000:
                        seen.add(direct_jar)
                        jar_candidates.append((_parse_mc_version_tuple(direct_jar), os.path.getmtime(direct_jar), direct_jar))
                for sub_dir in (entry.path, os.path.join(entry.path, "versions")):
                    if not os.path.isdir(sub_dir):
                        continue
                    try:
                        for sub in os.scandir(sub_dir):
                            if sub.is_file() and sub.name.endswith(".jar") and sub.path not in seen:
                                if sub.stat().st_size > 4_000_000:
                                    seen.add(sub.path)
                                    jar_candidates.append((_parse_mc_version_tuple(sub.path), sub.stat().st_mtime, sub.path))
                            elif sub.is_dir():
                                gj = os.path.join(sub.path, f"{sub.name}.jar")
                                if os.path.isfile(gj) and gj not in seen and os.path.getsize(gj) > 4_000_000:
                                    seen.add(gj)
                                    jar_candidates.append((_parse_mc_version_tuple(gj), os.path.getmtime(gj), gj))
                    except Exception:
                        pass
        except Exception:
            pass

    # Prefer highest Minecraft version first (1.21.11 > 1.21.9 > 1.20 > 1.14), then newest mtime
    jar_candidates.sort(key=lambda item: (item[0], item[1]), reverse=True)
    for _ver, _mt, jp in jar_candidates[:10]:
        try:
            with zipfile.ZipFile(jp, "r") as zf:
                names = set(zf.namelist())
                if "assets/minecraft/textures/block/oak_planks.png" in names:
                    _CACHED_TEX_SOURCE = ("zip", jp)
                    return _CACHED_TEX_SOURCE
        except Exception:
            continue

    _CACHED_TEX_SOURCE = ("none", "")
    return _CACHED_TEX_SOURCE


def _decode_mc_png(raw_bytes: bytes) -> Optional[QImage]:
    img = QImage()
    if not raw_bytes or not img.loadFromData(raw_bytes):
        return None
    img = img.convertToFormat(QImage.Format.Format_RGBA8888)
    # Crop animated vertical texture strips (e.g. water_still.png 16x512) to frame 0
    if img.height() > img.width() and img.width() > 0:
        img = img.copy(0, 0, img.width(), img.width())
    return img


def _tint_multiply(img: QImage, rgb: Tuple[int, int, int], gain: float = 1.24) -> QImage:
    """Minecraft-accurate biome tint with luminance lift so grayscale Mojang textures stay bright & vibrant."""
    src = img.convertToFormat(QImage.Format.Format_RGBA8888)
    w, h = src.width(), src.height()
    tr, tg, tb = rgb
    out = QImage(w, h, QImage.Format.Format_RGBA8888)
    for y in range(h):
        for x in range(w):
            c = src.pixelColor(x, y)
            a = c.alpha()
            if a == 0:
                out.setPixelColor(x, y, QColor(0, 0, 0, 0))
                continue
            r = _clamp(int((c.red() * tr / 255.0) * gain))
            g = _clamp(int((c.green() * tg / 255.0) * gain))
            b = _clamp(int((c.blue() * tb / 255.0) * gain))
            out.setPixelColor(x, y, QColor(r, g, b, a))
    return out


def _compose_grass_side(base: QImage, overlay: Optional[QImage], rgb: Tuple[int, int, int]) -> QImage:
    out = base.convertToFormat(QImage.Format.Format_RGBA8888).copy()
    if overlay is not None and not overlay.isNull():
        tinted = _tint_multiply(overlay, rgb, gain=1.24)
        p = QPainter(out)
        p.drawImage(0, 0, tinted)
        p.end()
    return out


def _compose_interior_cutout(tex: QImage, night: bool, is_glass: bool = False) -> QImage:
    """Composites transparent glass/door-window cutouts over a realistic shaded house interior (or warm night glow)."""
    out = QImage(tex.size(), QImage.Format.Format_RGBA8888)
    w, h = out.width(), out.height()
    p = QPainter(out)
    if night:
        bg_grad = QLinearGradient(0, 0, 0, h)
        bg_grad.setColorAt(0.0, QColor(232, 162, 56, 255))
        bg_grad.setColorAt(0.55, QColor(255, 214, 118, 255))
        bg_grad.setColorAt(1.0, QColor(210, 134, 42, 255))
        p.fillRect(out.rect(), bg_grad)
    else:
        # Realistic dark shaded oak house interior with subtle cool sky reflection on glass!
        bg_grad = QLinearGradient(0, 0, w, h)
        if is_glass:
            bg_grad.setColorAt(0.0, QColor(74, 88, 102, 255))
            bg_grad.setColorAt(0.50, QColor(54, 62, 70, 255))
            bg_grad.setColorAt(1.0, QColor(42, 36, 32, 255))
        else:
            bg_grad.setColorAt(0.0, QColor(52, 42, 34, 255))
            bg_grad.setColorAt(1.0, QColor(34, 26, 20, 255))
        p.fillRect(out.rect(), bg_grad)
    p.drawImage(0, 0, tex)
    p.end()
    return out


def _overlay_real_minecraft_textures(biome: str, atlas: Dict[str, QImage], night: bool) -> Dict[str, QImage]:
    """Overlays genuine Minecraft 1.21 block PNGs from installed MC .jar or custom village_pack.zip (< 12ms)."""
    src_type, src_path = _find_texture_pack_source()
    if src_type == "none":
        return atlas

    zf_handle: Optional[zipfile.ZipFile] = None
    name_lookup: Dict[str, str] = {}
    try:
        if src_type == "zip":
            zf_handle = zipfile.ZipFile(src_path, "r")
            for n in zf_handle.namelist():
                idx = n.find("textures/block/")
                if idx >= 0 and n.endswith(".png"):
                    name_lookup[n[idx + len("textures/block/"):]] = n

        def _get(fname: str) -> Optional[QImage]:
            if src_type == "dir":
                fp = os.path.join(src_path, "assets", "minecraft", "textures", "block", fname)
                if not os.path.isfile(fp):
                    return None
                try:
                    with open(fp, "rb") as f:
                        return _decode_mc_png(f.read())
                except Exception:
                    return None
            elif zf_handle is not None:
                zn = name_lookup.get(fname)
                if not zn:
                    return None
                try:
                    return _decode_mc_png(zf_handle.read(zn))
                except Exception:
                    return None
            return None

        # Per-biome authentic Minecraft 1.21 wood/roof/door/leaves/wool mapping
        wood_map = {
            "plains": ("oak_planks.png", "oak_planks.png", "oak_log.png", "oak_log_top.png", "oak_door_top.png", "oak_door_bottom.png", "oak_leaves.png", (118, 178, 54), "yellow_wool.png", "white_wool.png"),
            "snowy": ("spruce_planks.png", "spruce_planks.png", "spruce_log.png", "spruce_log_top.png", "spruce_door_top.png", "spruce_door_bottom.png", "spruce_leaves.png", (96, 150, 126), "light_blue_wool.png", "white_wool.png"),
            "desert": ("smooth_sandstone.png", "orange_terracotta.png", "cut_sandstone.png", "sandstone_top.png", "oak_door_top.png", "oak_door_bottom.png", "oak_leaves.png", (116, 168, 66), "orange_wool.png", "white_wool.png"),
            "taiga": ("spruce_planks.png", "spruce_planks.png", "spruce_log.png", "spruce_log_top.png", "spruce_door_top.png", "spruce_door_bottom.png", "spruce_leaves.png", (86, 142, 92), "red_wool.png", "white_wool.png"),
            "savanna": ("acacia_planks.png", "acacia_planks.png", "acacia_log.png", "acacia_log_top.png", "acacia_door_top.png", "acacia_door_bottom.png", "acacia_leaves.png", (166, 176, 68), "orange_wool.png", "yellow_wool.png"),
            "cherry": ("cherry_planks.png", "cherry_planks.png", "cherry_log.png", "cherry_log_top.png", "cherry_door_top.png", "cherry_door_bottom.png", "cherry_leaves.png", None, "pink_wool.png", "white_wool.png"),
        }
        pl_f, rf_f, lg_f, lgt_f, drt_f, drb_f, lv_f, lv_tint, wa_f, wb_f = wood_map.get(biome, wood_map["plains"])

        direct = {
            "planks": pl_f,
            "roof": rf_f,
            "log_bark": lg_f,
            "log_end": lgt_f,
            "door_bottom": drb_f,
            "cobble": "cobblestone.png",
            "moss_cobble": "mossy_cobblestone.png",
            "dirt_path": "dirt_path_top.png",
            "snow": "snow.png",
            "snow_path": "snow.png",
            "snow_dirt": "grass_block_snow.png",
            "sand": "sand.png",
            "sandstone": "sandstone.png",
            "podzol": "podzol_top.png",
            "podzol_dirt": "podzol_side.png",
            "ice": "packed_ice.png",
            "farmland": "farmland_moist.png",
            "wheat_sprite": "wheat_stage7.png",
            "carrot_sprite": "carrots_stage3.png",
            "flower_red": "poppy.png",
            "flower_yellow": "dandelion.png",
            "hay": "hay_block_side.png",
            "wool_a": wa_f,
            "wool_b": wb_f,
            "bell_gold": "gold_block.png",
        }
        for key, fname in direct.items():
            im = _get(fname)
            if im is not None:
                atlas[key] = im

        # Upper door half has transparent window cutouts -> composite over cozy shaded interior!
        drt_img = _get(drt_f)
        if drt_img is not None:
            atlas["door_top"] = _compose_interior_cutout(drt_img, night, is_glass=False)

        # Biome-tinted grayscale Minecraft textures (grass, grass side, leaves, water, glass)
        g_top = _get("grass_block_top.png")
        g_side = _get("grass_block_side.png")
        g_over = _get("grass_block_side_overlay.png")
        if g_top is not None:
            atlas["grass"] = _tint_multiply(g_top, (145, 198, 86), gain=1.24)
            atlas["savanna_grass"] = _tint_multiply(g_top, (196, 186, 86), gain=1.22)
            atlas["cherry_grass"] = _tint_multiply(g_top, (182, 224, 98), gain=1.22)
        if g_side is not None:
            atlas["grass_dirt"] = _compose_grass_side(g_side, g_over, (145, 198, 86))
            atlas["savanna_dirt"] = _compose_grass_side(g_side, g_over, (196, 186, 86))

        lv_img = _get(lv_f)
        if lv_img is not None:
            bg_c = QColor(186, 98, 134, 255) if lv_tint is None else QColor(lv_tint[0] // 2, lv_tint[1] // 2, lv_tint[2] // 2, 255)
            filled = QImage(lv_img.size(), QImage.Format.Format_RGBA8888)
            filled.fill(bg_c)
            pp = QPainter(filled)
            pp.drawImage(0, 0, _tint_multiply(lv_img, lv_tint, gain=1.26) if lv_tint is not None else lv_img)
            pp.end()
            atlas["leaves"] = filled

        w_img = _get("water_still.png")
        if w_img is not None:
            atlas["water"] = _tint_multiply(w_img, (68, 148, 242), gain=1.18)

        gl_img = _get("glass.png")
        if gl_img is not None:
            atlas["window"] = _compose_interior_cutout(gl_img, night, is_glass=True)

    except Exception:
        pass
    finally:
        if zf_handle is not None:
            try:
                zf_handle.close()
            except Exception:
                pass
    return atlas


@lru_cache(maxsize=1)
def _build_biome_atlas(biome: str) -> Dict[str, QImage]:
    bkey = biome if biome in BIOME_THEMES else "plains"
    t = BIOME_THEMES[bkey]
    night = bool(t["is_night"])
    wa = t["wool_a"]
    wb = t["wool_b"]
    atlas = {
        "planks": _tex_planks(t["planks"], 101),
        "roof": _tex_planks(t["roof"], 102),
        "log_bark": _tex_log_bark(t["log_bark"], 103),
        "log_end": _tex_log_end(t["log_end"], 104),
        "grass": _tex_grass_modern((122, 178, 76), (102, 158, 60), (140, 196, 92), 105),
        "grass_dirt": _tex_grass_side((122, 178, 76), (102, 158, 60), (138, 102, 70), 108),
        "snow": _tex_grass_modern((238, 245, 252), (224, 234, 246), (250, 253, 255), 109),
        "snow_path": _tex_grass_modern((214, 226, 240), (198, 212, 230), (228, 238, 248), 110),
        "snow_dirt": _tex_grass_side((238, 245, 252), (222, 234, 246), (132, 98, 68), 111),
        "dirt_path": _tex_grass_modern((176, 148, 92), (158, 132, 80), (190, 164, 108), 112),
        "sand": _tex_grass_modern((228, 206, 152), (214, 190, 136), (240, 220, 170), 113),
        "sandstone": _tex_grass_modern((220, 198, 144), (204, 182, 128), (234, 214, 164), 114),
        "podzol": _tex_grass_modern((124, 92, 60), (106, 76, 48), (140, 106, 70), 115),
        "podzol_dirt": _tex_grass_side((124, 92, 60), (106, 76, 48), (112, 82, 54), 116),
        "savanna_grass": _tex_grass_modern((164, 154, 74), (146, 136, 62), (180, 170, 88), 117),
        "savanna_dirt": _tex_grass_side((164, 154, 74), (146, 136, 62), (134, 98, 68), 118),
        "cherry_grass": _tex_grass_modern((118, 178, 88), (98, 158, 70), (138, 198, 106), 119),
        "cobble": _tex_cobble(False, 120),
        "moss_cobble": _tex_cobble(True, 121),
        "water": _tex_water_modern(122),
        "ice": _tex_ice(),
        "farmland": _tex_farmland(123),
        "wheat_sprite": _tex_wheat_sprite(True, 131),
        "carrot_sprite": _tex_wheat_sprite(False, 132),
        "flower_red": _tex_flower_sprite((232, 56, 52), (48, 26, 22), 133),
        "flower_yellow": _tex_flower_sprite((248, 218, 52), (222, 174, 30), 134),
        "hay": _tex_hay_bale(124),
        "window": _tex_window(t["planks"][3], night),
        "door_top": _tex_door_top(t["planks"], night),
        "door_bottom": _tex_door_bottom(t["planks"]),
        "lantern": _tex_lantern(),
        "leaves": _tex_leaves(t["leaves"], 125),
        "wool_a": _tex_grass_modern(wa, (_clamp(wa[0] - 14), _clamp(wa[1] - 14), _clamp(wa[2] - 14)), (_clamp(wa[0] + 12), _clamp(wa[1] + 12), _clamp(wa[2] + 12)), 126),
        "wool_b": _tex_grass_modern(wb, (_clamp(wb[0] - 12), _clamp(wb[1] - 12), _clamp(wb[2] - 12)), (255, 255, 255), 127),
        "bell_gold": _tex_grass_modern((246, 208, 60), (222, 178, 38), (255, 236, 128), 128),
    }
    return _overlay_real_minecraft_textures(bkey, atlas, night)


# ---------------------------------------------------------------------------
# Shared World-Space 3D Camera (USED BY BOTH THE VILLAGE AND THE PLAYER!)
# ---------------------------------------------------------------------------

def _norm(v: Tuple[float, float, float]) -> Tuple[float, float, float]:
    l = math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
    return (0.0, 0.0, 1.0) if l < 1e-9 else (v[0] / l, v[1] / l, v[2] / l)


def _cross(a: Tuple[float, float, float], b: Tuple[float, float, float]) -> Tuple[float, float, float]:
    return (a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])


def _dot(a: Tuple[float, float, float], b: Tuple[float, float, float]) -> float:
    return a[0] * b[0] + a[1] * b[1] + a[2] * b[2]


class _VillageCamera:
    """Shared perspective camera (~22° pitch) looking across the central village square into rolling hills."""

    def __init__(self, w: float, h: float):
        self.w = w
        self.h = h
        self.cx = w * 0.40
        self.cy = h * 0.50
        self.focal = min(w * 0.90, h * 1.28)
        self.eye = (-1.45, 7.55, -10.35)
        target = (0.35, 2.35, 4.6)
        self.fwd = _norm((target[0] - self.eye[0], target[1] - self.eye[1], target[2] - self.eye[2]))
        self.right = _norm(_cross((0.0, 1.0, 0.0), self.fwd))
        self.up = _cross(self.fwd, self.right)

    def to_cam(self, x: float, y: float, z: float) -> Tuple[float, float, float]:
        dx = x - self.eye[0]
        dy = y - self.eye[1]
        dz = z - self.eye[2]
        return (
            dx * self.right[0] + dy * self.right[1] + dz * self.right[2],
            dx * self.up[0] + dy * self.up[1] + dz * self.up[2],
            dx * self.fwd[0] + dy * self.fwd[1] + dz * self.fwd[2],
        )

    def project(self, x: float, y: float, z: float) -> Optional[Tuple[float, float, float]]:
        xc, yc, zc = self.to_cam(x, y, z)
        if zc < 0.8:
            return None
        sc = self.focal / zc
        return (self.cx + xc * sc, self.cy - yc * sc, zc)


# Player stands physically ON TOP of the flat central dirt path block (top surface y = 0.94!)
_PLAYER_WORLD_X = -0.25
_PLAYER_WORLD_Y = 0.94
_PLAYER_WORLD_Z = -1.35
_PLAYER_HEIGHT_BLOCKS = 2.05  # Authentic heroic Minecraft player scale relative to 2-block doors & lantern!


def get_player_stage_rect(w: float, h: float) -> QRectF:
    """Returns exact screen bounding box around the world-space 3D player for mouse drag & dirty-rect repaints."""
    cam = _VillageCamera(float(max(640.0, w)), float(max(360.0, h)))
    p_feet = cam.project(_PLAYER_WORLD_X, _PLAYER_WORLD_Y, _PLAYER_WORLD_Z)
    p_head = cam.project(_PLAYER_WORLD_X, _PLAYER_WORLD_Y + _PLAYER_HEIGHT_BLOCKS, _PLAYER_WORLD_Z)
    if p_feet is None or p_head is None:
        return QRectF(w * 0.28, h * 0.56, 150.0, 220.0)
    fx, fy, _ = p_feet
    _hx, hy, _ = p_head
    char_h = max(130.0, min(260.0, (fy - hy) * 1.12))
    char_w = char_h * 0.78
    return QRectF(fx - char_w * 0.5, hy - 42.0, char_w, (fy - hy) + 64.0)


# ---------------------------------------------------------------------------
# True Integer 3D Voxel Village Builder (100% Loaded Rolling Horizon, ZERO Clipping!)
# ---------------------------------------------------------------------------

_NON_OPAQUE = frozenset({
    "fence", "lantern", "bell", "slab_snow", "steps", "path",
    "fountain_liq", "crop_wheat", "crop_carrot", "flower_red", "flower_yellow",
})


def _set_house(
    world: Dict[Tuple[int, int, int], str],
    x0: int,
    z0: int,
    w: int,
    d: int,
    wall_h: int,
    biome: str,
    door_side: str = "front",
    base_y: int = 0,
) -> None:
    """Places a clean, authentic Modern Minecraft village house on integer grid cells starting at base_y."""
    x1 = x0 + w - 1
    z1 = z0 + d - 1
    y1_floor = base_y + 1

    # Clear interior volume cleanly first
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            for y in range(y1_floor, base_y + wall_h + 6):
                world.pop((x, y, z), None)
            # Fill solid foundation skirt down to ground if sitting on a hillside terrace
            for fy in range(0, y1_floor):
                if (x, fy, z) not in world:
                    world[(x, fy, z)] = "foundation"

    # Layer y1_floor: Cobblestone / Sandstone foundation + corner logs
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            is_border = x in (x0, x1) or z in (z0, z1)
            is_corner = x in (x0, x1) and z in (z0, z1)
            if is_corner:
                world[(x, y1_floor, z)] = "log"
            elif is_border:
                world[(x, y1_floor, z)] = "foundation"
            else:
                world[(x, y1_floor, z)] = "planks"

    # Walls: Corner logs + warm horizontal plank walls + modern clear glass windows
    mid_x = (x0 + x1) // 2
    mid_z = (z0 + z1) // 2
    for dy in range(2, wall_h + 1):
        y = base_y + dy
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                is_border = x in (x0, x1) or z in (z0, z1)
                if not is_border:
                    continue
                is_corner = x in (x0, x1) and z in (z0, z1)
                if is_corner:
                    world[(x, y, z)] = "log"
                elif dy == 2 and (
                    (z == z0 and x in (x0 + 1, x1 - 1) and w >= 5)
                    or (z == z0 and x == mid_x and w < 5)
                    or (x == x0 and z == mid_z)
                    or (x == x1 and z == mid_z)
                ):
                    world[(x, y, z)] = "window"
                else:
                    world[(x, y, z)] = "planks"

    # Front door (PROPER lower solid panel + upper windowed half!) + low doorstep slab
    if door_side == "front":
        world[(mid_x, base_y + 1, z0)] = "door_bottom"
        world[(mid_x, base_y + 2, z0)] = "door_top"
        world[(mid_x, base_y + 1, z0 - 1)] = "steps"
    elif door_side == "left":
        world[(x0, base_y + 1, mid_z)] = "door_bottom"
        world[(x0, base_y + 2, mid_z)] = "door_top"
        world[(x0 - 1, base_y + 1, mid_z)] = "steps"

    # Clean pitched Minecraft gable roof (smooth wooden planks, zero chunky protruding stone cubes!)
    ry0 = base_y + wall_h + 1
    if biome == "desert":
        for x in range(x0, x1 + 1):
            for z in range(z0, z1 + 1):
                world[(x, ry0, z)] = "foundation"
        for x in (x0, x1):
            for z in (z0, z1):
                world[(x, ry0 + 1, z)] = "roof"
    else:
        levels = max(2, (w + 1) // 2)
        for lv in range(levels):
            rx0 = x0 - 1 + lv
            rx1 = x1 + 1 - lv
            if rx0 > rx1:
                break
            ry = ry0 + lv
            for x in range(rx0, rx1 + 1):
                for z in range(z0 - 1, z1 + 2):
                    if z in (z0, z1) and rx0 < x < rx1 and lv > 0:
                        world[(x, ry, z)] = "planks"
                    else:
                        world[(x, ry, z)] = "roof"
                    if biome == "snowy" and lv == levels - 1 and z0 <= z <= z1:
                        world[(x, ry + 1, z)] = "slab_snow"


def _set_tree(world: Dict[Tuple[int, int, int], str], tx: int, base_y: int, tz: int, biome: str) -> None:
    if biome == "desert":
        for dy in range(1, 4):
            world[(tx, base_y + dy, tz)] = "leaves"
        return
    th = 3 if biome in ("snowy", "taiga") else 2
    for dy in range(1, th + 1):
        world[(tx, base_y + dy, tz)] = "log"
    top = base_y + th
    if biome in ("snowy", "taiga"):
        for dx in range(-1, 2):
            for dz in range(-1, 2):
                world[(tx + dx, top, tz + dz)] = "leaves"
        for dx, dz in ((0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)):
            world[(tx + dx, top + 1, tz + dz)] = "leaves"
        world[(tx, top + 2, tz)] = "leaves"
    else:
        for dx in range(-1, 2):
            for dz in range(-1, 2):
                world[(tx + dx, top + 1, tz + dz)] = "leaves"
        for dx, dz in ((0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)):
            world[(tx + dx, top + 2, tz + dz)] = "leaves"


def _hill_height(x: int, z: int) -> int:
    """Continuous gentle Minecraft rolling hillside behind the village (z >= 12) so horizon is 100% loaded!"""
    if z < 12:
        return 0
    dz = z - 11
    ridge = (
        0.55 * dz
        + 1.65 * math.sin(x * 0.24 + 0.6)
        + 1.15 * math.cos(x * 0.14 - z * 0.18)
        + (0.28 * max(0, abs(x) - 5))
    )
    return max(1, min(9, int(round(ridge))))


def _build_village_world(biome: str) -> Tuple[Dict[Tuple[int, int, int], str], List[Tuple[float, float, float]]]:
    """Constructs a 100% loaded, non-overlapping integer-voxel Modern Minecraft village (NO villagers)."""
    world: Dict[Tuple[int, int, int], str] = {}
    lights: List[Tuple[float, float, float]] = []

    # 1. Wide Village Ground (z=-5..11) + Full Rolling Horizon Hills (z=12..25, x=-16..16) -> ZERO blue-void gap!
    for x in range(-16, 17):
        for z in range(-5, 26):
            if z < 12:
                on_main_path = (
                    (-2 <= x <= 2 and -5 <= z <= 4)
                    or (-5 <= x <= 5 and 2 <= z <= 4)
                    or (-3 <= x <= 3 and 8 <= z <= 11)
                )
                world[(x, 0, z)] = "path" if on_main_path else "ground"
                # Scatter authentic 3D Minecraft wildflowers on open Plains/Cherry lawn
                if not on_main_path and biome in ("plains", "cherry") and -10 <= x <= 10 and -4 <= z <= 11:
                    hv = _h2(x + 33, z + 33, 91)
                    if hv > 236 and not (-8 <= x <= -4 and -3 <= z <= 1):
                        world[(x, 1, z)] = "flower_red" if ((x + z) & 1) == 0 else "flower_yellow"
            else:
                hh = _hill_height(x, z)
                # Fill top 3 blocks of hillside so steep faces never show gaps (saves 60% hidden interior blocks!)
                y_start = max(0, hh - 3)
                for hy in range(y_start, hh + 1):
                    world[(x, hy, z)] = "ground"

    # 2. Central Village Symmetrical Cobblestone Water Fountain (x in [-2..2], z in [5..7])
    for fx in range(-2, 3):
        for fz in range(5, 8):
            is_edge = fx in (-2, 2) or fz in (5, 7)
            world[(fx, 1, fz)] = "foundation" if is_edge else "fountain_liq"
    # Centered cobblestone spout pillar inside the basin
    world[(0, 1, 6)] = "foundation"
    world[(0, 2, 6)] = "foundation"
    world[(-2, 2, 5)] = "lantern"
    world[(2, 2, 5)] = "lantern"
    lights.append((-1.5, 2.5, 5.5))
    lights.append((2.5, 2.5, 5.5))

    # 3. Left-Foreground Authentic Oak-Log Bordered Village Farm Plot with 3D Tall Wheat & Carrots!
    for x in range(-8, -3):
        for z in range(-3, 2):
            if x in (-8, -4) or z in (-3, 1):
                world[(x, 1, z)] = "log_top"
            elif z == -1:
                world[(x, 1, z)] = "fountain_liq"  # shimmering irrigation water channel!
            elif z < -1:
                world[(x, 1, z)] = "crop_wheat"   # 3D tall golden wheat stalks on moist farmland!
            else:
                world[(x, 1, z)] = "crop_carrot"  # 3D leafy carrots on moist farmland!
    # Hay bales + wooden fence pen beside farm
    world[(-7, 1, -4)] = "hay"
    world[(-6, 1, -4)] = "hay"
    world[(-7, 2, -4)] = "hay"
    world[(-5, 1, -4)] = "fence"
    world[(-4, 1, -4)] = "fence"

    # 4. Hero Right-Foreground Village House (footprint x=4..8, z=-1..3 — door faces left onto path!)
    _set_house(world, x0=4, z0=-1, w=5, d=5, wall_h=3, biome=biome, door_side="left")

    # 5. Glowing Iron Lantern on Wooden Fence Post on its own cell (2, 1..2, -2)
    world[(2, 1, -2)] = "fence"
    world[(2, 2, -2)] = "lantern"
    lights.append((2.5, 2.5, -1.5))

    # 6. Golden Village Bell & Meeting Post on left side of plaza at (-3, 1..2, 2)
    world[(-3, 1, 2)] = "planks"
    world[(-3, 2, 2)] = "bell"

    # 7. Mid-Left Village House (footprint x=-9..-5, z=4..8)
    _set_house(world, x0=-9, z0=4, w=5, d=5, wall_h=3, biome=biome, door_side="front")

    # 8. Back-Right Village House (footprint x=4..8, z=6..10)
    _set_house(world, x0=4, z0=6, w=5, d=5, wall_h=3, biome=biome, door_side="front")

    # 9. Village Market Stall with Striped Wool Canopy (x=-2..1, z=9..11)
    for sx in (-2, 1):
        for sz in (9, 11):
            world[(sx, 1, sz)] = "fence"
            world[(sx, 2, sz)] = "fence"
    for sx in range(-2, 2):
        for sz in range(9, 12):
            world[(sx, 3, sz)] = "wool_a" if (sx & 1) == 0 else "wool_b"
    world[(-1, 1, 10)] = "planks"
    world[(0, 1, 10)] = "planks"

    # 10. Cozy Distant Hillside Cottages nestled on the rolling green hills (fills the horizon naturally!)
    h_left = _hill_height(-6, 15)
    _set_house(world, x0=-8, z0=14, w=4, d=4, wall_h=2, biome=biome, door_side="front", base_y=h_left)
    h_mid = _hill_height(1, 17)
    _set_house(world, x0=-1, z0=16, w=4, d=4, wall_h=2, biome=biome, door_side="front", base_y=h_mid)
    h_right = _hill_height(9, 15)
    _set_house(world, x0=7, z0=14, w=4, d=4, wall_h=2, biome=biome, door_side="front", base_y=h_right)

    # 11. Lush Biome Trees crowning the village edges & rolling horizon ridges (zero overlap with houses!)
    tree_spots = (
        (-11, 0, -1),
        (11, 0, 5),
        (-13, _hill_height(-13, 14), 14),
        (-3, _hill_height(-3, 14), 14),
        (4, _hill_height(4, 15), 15),
        (-10, _hill_height(-10, 20), 20),
        (-5, _hill_height(-5, 22), 22),
        (1, _hill_height(1, 22), 22),
        (7, _hill_height(7, 21), 21),
        (12, _hill_height(12, 19), 19),
    )
    for tx, ty, tz in tree_spots:
        _set_tree(world, tx, ty, tz, biome)

    return world, lights


# ---------------------------------------------------------------------------
# Exact Back-to-Front Grid Renderer + 3D Crossed Crops & Atmospheric Distance Fog
# ---------------------------------------------------------------------------

def _resolve_block_textures(btype: str, theme: Dict[str, Any]) -> Tuple[str, str, str, Tuple[float, float, float, float, float, float]]:
    full = (0.0, 0.0, 0.0, 1.0, 1.0, 1.0)
    if btype == "ground":
        return (theme["ground"], theme["ground_side"], theme["ground_side"], full)
    if btype == "path":
        return (theme["path"], theme["ground_side"], theme["ground_side"], (0.0, 0.0, 0.0, 1.0, 0.94, 1.0))
    if btype == "foundation":
        f = theme["foundation"]
        return (f, f, f, full)
    if btype == "roof_trim":
        rt = theme.get("roof_trim", theme["foundation"])
        return (rt, rt, rt, full)
    if btype == "planks":
        return ("planks", "planks", "planks", full)
    if btype == "roof":
        return ("roof", "roof", "roof", full)
    if btype in ("log", "log_top"):
        return ("log_end", "log_bark", "log_bark", full)
    if btype == "window":
        return ("planks", "window", "window", full)
    if btype == "door_top":
        return ("planks", "door_top", "door_top", full)
    if btype == "door_bottom":
        return ("planks", "door_bottom", "door_bottom", full)
    if btype == "fountain_liq":
        liq = theme["fountain_liq"]
        return (liq, liq, liq, (0.0, 0.0, 0.0, 1.0, 0.86, 1.0))
    if btype in ("crop_wheat", "crop_carrot"):
        return ("farmland", theme["ground_side"], theme["ground_side"], (0.0, 0.0, 0.0, 1.0, 0.90, 1.0))
    if btype == "hay":
        return ("hay", "hay", "hay", full)
    if btype == "leaves":
        return ("leaves", "leaves", "leaves", full)
    if btype == "wool_a":
        return ("wool_a", "wool_a", "wool_a", full)
    if btype == "wool_b":
        return ("wool_b", "wool_b", "wool_b", full)
    if btype == "fence":
        return ("log_bark", "log_bark", "log_bark", (0.37, 0.0, 0.37, 0.63, 1.0, 0.63))
    if btype == "lantern":
        return ("cobble", "lantern", "lantern", (0.31, 0.0, 0.31, 0.69, 0.54, 0.69))
    if btype == "bell":
        return ("bell_gold", "bell_gold", "bell_gold", (0.28, 0.14, 0.28, 0.72, 0.72, 0.72))
    if btype == "steps":
        f = theme["foundation"]
        return (f, f, f, (0.0, 0.0, 0.0, 1.0, 0.34, 1.0))
    if btype == "slab_snow":
        return ("snow", "snow", "snow", (0.0, 0.0, 0.0, 1.0, 0.22, 1.0))
    return ("planks", "planks", "planks", full)


def _quad_to_quad(src: QPolygonF, dst: QPolygonF) -> Optional[QTransform]:
    """PyQt6-safe wrapper around QTransform.quadToQuad (returns (ok, transform) in PyQt6)."""
    try:
        res = QTransform.quadToQuad(src, dst)
        if isinstance(res, tuple):
            ok, tr = res
            return tr if ok else None
        if isinstance(res, QTransform):
            return res
    except TypeError:
        tr = QTransform()
        try:
            if QTransform.quadToQuad(src, dst, tr):
                return tr
        except Exception:
            return None
    except Exception:
        return None
    return None


def _draw_quad_fast(
    p: QPainter,
    tex: QImage,
    pts: List[QPointF],
    shade: float,
    fog_t: float = 0.0,
    fog_rgb: Tuple[int, int, int] = (196, 226, 252),
    is_sprite: bool = False,
) -> None:
    tw = max(1, tex.width())
    th = max(1, tex.height())
    src = QPolygonF([
        QPointF(0.0, 0.0),
        QPointF(float(tw), 0.0),
        QPointF(float(tw), float(th)),
        QPointF(0.0, float(th)),
    ])
    tr = _quad_to_quad(src, QPolygonF(pts))
    if tr is None:
        return
    p.save()
    p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, False)
    p.setTransform(tr, combine=True)
    p.drawImage(0, 0, tex)
    if not is_sprite:
        if shade < 0.99:
            alpha = int(max(0, min(175, (1.0 - shade) * 215.0)))
            p.fillRect(0, 0, tw, th, QColor(10, 15, 28, alpha))
        if fog_t > 0.02:
            fa = int(max(0, min(185, fog_t * 255.0)))
            p.fillRect(0, 0, tw, th, QColor(fog_rgb[0], fog_rgb[1], fog_rgb[2], fa))
    p.restore()


def _draw_3d_crop_hash(p: QPainter, cam: _VillageCamera, tex: QImage, bx: int, by: int, bz: int) -> None:
    """Draws Minecraft's signature 3D '#' hash-grid of 4 vertical crossed crop stalk planes rising above farmland!"""
    y0 = by + 0.88
    y1 = by + 1.68
    planes = (
        ((bx + 0.04, y1, bz + 0.74), (bx + 0.96, y1, bz + 0.74), (bx + 0.96, y0, bz + 0.74), (bx + 0.04, y0, bz + 0.74)),
        ((bx + 0.26, y1, bz + 0.04), (bx + 0.26, y1, bz + 0.96), (bx + 0.26, y0, bz + 0.96), (bx + 0.26, y0, bz + 0.04)),
        ((bx + 0.74, y1, bz + 0.04), (bx + 0.74, y1, bz + 0.96), (bx + 0.74, y0, bz + 0.96), (bx + 0.74, y0, bz + 0.04)),
        ((bx + 0.04, y1, bz + 0.26), (bx + 0.96, y1, bz + 0.26), (bx + 0.96, y0, bz + 0.26), (bx + 0.04, y0, bz + 0.26)),
    )
    for quad in planes:
        cpts = [cam.to_cam(*v) for v in quad]
        if any(c[2] < 0.75 for c in cpts):
            continue
        pts = [QPointF(cam.cx + (c[0] * cam.focal / c[2]), cam.cy - (c[1] * cam.focal / c[2])) for c in cpts]
        _draw_quad_fast(p, tex, pts, 1.0, is_sprite=True)


def _draw_3d_flower_cross(p: QPainter, cam: _VillageCamera, tex: QImage, bx: int, by: int, bz: int) -> None:
    """Draws a crisp 3D Minecraft X-crossed wildflower standing on the grass block."""
    y0 = float(by)
    y1 = by + 0.68
    planes = (
        ((bx + 0.18, y1, bz + 0.18), (bx + 0.82, y1, bz + 0.82), (bx + 0.82, y0, bz + 0.82), (bx + 0.18, y0, bz + 0.18)),
        ((bx + 0.18, y1, bz + 0.82), (bx + 0.82, y1, bz + 0.18), (bx + 0.82, y0, bz + 0.18), (bx + 0.18, y0, bz + 0.82)),
    )
    for quad in planes:
        cpts = [cam.to_cam(*v) for v in quad]
        if any(c[2] < 0.75 for c in cpts):
            continue
        pts = [QPointF(cam.cx + (c[0] * cam.focal / c[2]), cam.cy - (c[1] * cam.focal / c[2])) for c in cpts]
        _draw_quad_fast(p, tex, pts, 1.0, is_sprite=True)


def _find_custom_village_image(biome: str) -> str:
    base = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    for ext in (".png", ".jpg", ".jpeg", ".webp"):
        cand = os.path.join(base, "assets", "villages", f"{biome}{ext}")
        if os.path.isfile(cand):
            return cand
    return ""


def bake_village_image(
    biome: str,
    width: int,
    height: int,
    bg_hex: str = "#121316",
    dpr: float = 1.0,
) -> QImage:
    """Thread-safe Modern 1.21 3D voxel village baker returning QImage (~130-210ms off main thread!)."""
    bkey = biome if biome in BIOME_THEMES else "plains"
    theme = BIOME_THEMES[bkey]
    w = max(640, int(width))
    h = max(360, int(height))
    sc_dpr = 1.0  # 1.0x pixel-crisp bake cuts backdrop bitmap RAM by ~36% on HiDPI displays
    bw_px = w
    bh_px = h

    custom_path = _find_custom_village_image(bkey)
    if custom_path:
        raw = QImage(custom_path)
        if not raw.isNull():
            scaled = raw.scaled(bw_px, bh_px, Qt.AspectRatioMode.KeepAspectRatioByExpanding, Qt.TransformationMode.SmoothTransformation)
            sx = max(0, (scaled.width() - bw_px) // 2)
            sy = max(0, (scaled.height() - bh_px) // 2)
            out = scaled.copy(sx, sy, bw_px, bh_px)
            out.setDevicePixelRatio(sc_dpr)
            return out

    atlas = _build_biome_atlas(bkey)
    world, lights = _build_village_world(bkey)
    cam = _VillageCamera(float(w), float(h))
    ld = theme["light_dir"]
    amb = theme["ambient"]
    fog_rgb = theme["fog_rgb"]

    img = QImage(bw_px, bh_px, QImage.Format.Format_ARGB32_Premultiplied)
    img.setDevicePixelRatio(sc_dpr)
    p = QPainter(img)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)

    # 1. Luminous Minecraft Sky + Glowing Square Sun/Moon + Layered Blocky Clouds
    sky = QLinearGradient(0, 0, 0, h * 0.56)
    sky.setColorAt(0.0, _hex(theme["sky_top"]))
    sky.setColorAt(0.50, _hex(theme["sky_mid"]))
    sky.setColorAt(1.0, _hex(theme["sky_hor"]))
    p.fillRect(0, 0, w, h, sky)

    # Minecraft square sun / moon halo in upper sky
    sun_x, sun_y = w * 0.22, h * 0.10
    sun_r = max(46.0, w * 0.065)
    sg = QRadialGradient(QPointF(sun_x, sun_y), sun_r * 2.2)
    if theme["is_night"]:
        sg.setColorAt(0.0, QColor(224, 240, 255, 130))
        sg.setColorAt(0.45, QColor(148, 192, 242, 42))
        sg.setColorAt(1.0, QColor(148, 192, 242, 0))
    else:
        sg.setColorAt(0.0, QColor(255, 250, 224, 185))
        sg.setColorAt(0.45, QColor(255, 236, 178, 56))
        sg.setColorAt(1.0, QColor(255, 236, 178, 0))
    p.fillRect(QRectF(sun_x - sun_r * 2.2, sun_y - sun_r * 2.2, sun_r * 4.4, sun_r * 4.4), sg)
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(QColor(255, 253, 236, 235) if not theme["is_night"] else QColor(232, 244, 255, 225))
    sq = max(20.0, w * 0.022)
    p.drawRect(QRectF(sun_x - sq * 0.5, sun_y - sq * 0.5, sq, sq))

    # Crisp Minecraft 3D-shaded blocky clouds
    cloud_c = _hex(theme["cloud_col"], 224 if not theme["is_night"] else 130)
    cloud_sh = _hex(theme["cloud_col"], 145 if not theme["is_night"] else 74)
    for cx_f, cy_f, cw_f, ch_f in (
        (0.04, 0.07, 0.15, 0.026),
        (0.28, 0.04, 0.19, 0.030),
        (0.52, 0.09, 0.14, 0.024),
        (0.68, 0.05, 0.17, 0.028),
    ):
        cr = QRectF(w * cx_f, h * cy_f, w * cw_f, h * ch_f)
        p.setBrush(cloud_c)
        p.drawRect(cr)
        p.setBrush(cloud_sh)
        p.drawRect(QRectF(cr.left(), cr.bottom() - cr.height() * 0.30, cr.width(), cr.height() * 0.30))

    # 2. Exact Back-to-Front Integer Grid Traversal (ZERO Clipping + Atmospheric Distance Fog!)
    ex, ey, ez = cam.eye

    def _is_opaque(ix: int, iy: int, iz: int) -> bool:
        bt = world.get((ix, iy, iz))
        return bt is not None and bt not in _NON_OPAQUE

    zs = sorted({k[2] for k in world.keys()}, key=lambda z: abs(z + 0.5 - ez), reverse=True)
    xs_by_z: Dict[int, List[Tuple[int, int, str]]] = {}
    for (bx, by, bz), bt in world.items():
        xs_by_z.setdefault(bz, []).append((bx, by, bt))

    sh_top = min(1.0, (amb + (1.0 - amb) * max(0.0, ld[1])) * 1.04)
    sh_front = max(0.58, min(1.0, (amb + (1.0 - amb) * max(0.0, -ld[2])) * 0.96))
    sh_left = max(0.54, min(1.0, (amb + (1.0 - amb) * max(0.0, -ld[0])) * 0.90))
    sh_right = max(0.50, min(1.0, (amb + (1.0 - amb) * max(0.0, ld[0])) * 0.84))
    sh_back = max(0.48, min(1.0, (amb + (1.0 - amb) * max(0.0, ld[2])) * 0.82))

    for bz in zs:
        cells = xs_by_z[bz]
        cells.sort(key=lambda item: (-abs(item[0] + 0.5 - ex), item[1]))
        # Smooth Minecraft Fancy distance fog from z=12..25 (blends distant hills seamlessly into the sky!)
        fog_t = max(0.0, min(0.58, (bz - 11.5) / 24.0)) if bz > 11 else 0.0
        for bx, by, btype in cells:
            # 3D Crossed Wildflowers
            if btype in ("flower_red", "flower_yellow"):
                _draw_3d_flower_cross(p, cam, atlas[btype], bx, by, bz)
                continue

            top_k, side_k, front_k, (dx0, dy0, dz0, dx1, dy1, dz1) = _resolve_block_textures(btype, theme)
            x0, y0, z0 = bx + dx0, by + dy0, bz + dz0
            x1, y1, z1 = bx + dx1, by + dy1, bz + dz1
            is_full = btype not in _NON_OPAQUE

            vis_front = (ez < z0) and not (is_full and _is_opaque(bx, by, bz - 1))
            vis_back = (ez > z1) and not (is_full and _is_opaque(bx, by, bz + 1))
            vis_left = (ex < x0) and not (is_full and _is_opaque(bx - 1, by, bz))
            vis_right = (ex > x1) and not (is_full and _is_opaque(bx + 1, by, bz))
            vis_top = (ey > y1) and not (is_full and _is_opaque(bx, by + 1, bz))

            if vis_front or vis_back or vis_left or vis_right or vis_top:
                verts = (
                    (x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),
                    (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1),
                )
                cpts = [cam.to_cam(*v) for v in verts]
                if not any(c[2] < 0.75 for c in cpts):
                    pts = [QPointF(cam.cx + (c[0] * cam.focal / c[2]), cam.cy - (c[1] * cam.focal / c[2])) for c in cpts]
                    emissive = (btype == "lantern") or (btype == "window" and theme["is_night"])
                    ao = 0.88 if (by == 0 and (_is_opaque(bx + 1, 1, bz) or _is_opaque(bx, 1, bz + 1))) else 1.0

                    if vis_back:
                        _draw_quad_fast(p, atlas[front_k], [pts[6], pts[7], pts[4], pts[5]], 1.0 if emissive else sh_back * ao, fog_t, fog_rgb)
                    if vis_left:
                        _draw_quad_fast(p, atlas[side_k], [pts[7], pts[3], pts[0], pts[4]], 1.0 if emissive else sh_left * ao, fog_t, fog_rgb)
                    if vis_right:
                        _draw_quad_fast(p, atlas[side_k], [pts[2], pts[6], pts[5], pts[1]], 1.0 if emissive else sh_right * ao, fog_t, fog_rgb)
                    if vis_front:
                        _draw_quad_fast(p, atlas[front_k], [pts[3], pts[2], pts[1], pts[0]], 1.0 if emissive else sh_front * ao, fog_t, fog_rgb)
                    if vis_top:
                        _draw_quad_fast(p, atlas[top_k], [pts[7], pts[6], pts[2], pts[3]], 1.0 if emissive else sh_top * ao, fog_t, fog_rgb)

            # Render REAL 3D tall crossed wheat / carrot stalks rising straight out of the farmland block!
            if btype == "crop_wheat":
                _draw_3d_crop_hash(p, cam, atlas["wheat_sprite"], bx, by, bz)
            elif btype == "crop_carrot":
                _draw_3d_crop_hash(p, cam, atlas["carrot_sprite"], bx, by, bz)

    # 3. Warm Lantern Glows
    p.setCompositionMode(QPainter.CompositionMode.CompositionMode_Screen)
    for lx, ly, lz in lights:
        pr = cam.project(lx, ly, lz)
        if pr is None:
            continue
        sx, sy, sz = pr
        rad = max(50.0, (cam.focal / max(4.0, sz)) * 1.18)
        lg = QRadialGradient(QPointF(sx, sy), rad)
        lg.setColorAt(0.0, _hex(theme["lantern_glow"], 150 if theme["is_night"] else 92))
        lg.setColorAt(0.42, _hex(theme["lantern_glow"], 50 if theme["is_night"] else 26))
        lg.setColorAt(1.0, _hex(theme["lantern_glow"], 0))
        p.fillRect(QRectF(sx - rad, sy - rad, rad * 2, rad * 2), lg)
    p.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceOver)

    # 4. Balanced Readability Scrim (keeps Launch title & right Instances dock razor-legible while showing the village!)
    bg = _hex(bg_hex)
    right_scrim = QLinearGradient(w * 0.62, 0, w, 0)
    right_scrim.setColorAt(0.0, QColor(bg.red(), bg.green(), bg.blue(), 0))
    right_scrim.setColorAt(0.45, QColor(bg.red(), bg.green(), bg.blue(), 112))
    right_scrim.setColorAt(1.0, QColor(bg.red(), bg.green(), bg.blue(), 222))
    p.fillRect(0, 0, w, h, right_scrim)

    title_halo = QRadialGradient(QPointF(w * 0.39, h * 0.25), max(w, h) * 0.25)
    title_halo.setColorAt(0.0, QColor(10, 14, 22, 134))
    title_halo.setColorAt(0.58, QColor(10, 14, 22, 68))
    title_halo.setColorAt(1.0, QColor(10, 14, 22, 0))
    p.fillRect(0, 0, w, h, title_halo)

    top_bot = QLinearGradient(0, 0, 0, h)
    top_bot.setColorAt(0.0, QColor(bg.red(), bg.green(), bg.blue(), 88))
    top_bot.setColorAt(0.16, QColor(bg.red(), bg.green(), bg.blue(), 0))
    top_bot.setColorAt(0.88, QColor(bg.red(), bg.green(), bg.blue(), 0))
    top_bot.setColorAt(1.0, QColor(bg.red(), bg.green(), bg.blue(), 86))
    p.fillRect(0, 0, w, h, top_bot)

    p.end()
    return img


def bake_village_backdrop(
    biome: str,
    width: int,
    height: int,
    accent: str = "#E85A52",
    bg_hex: str = "#121316",
    dpr: float = 1.0,
) -> QPixmap:
    """Convenience wrapper returning QPixmap on the GUI thread."""
    return QPixmap.fromImage(bake_village_image(biome, width, height, bg_hex=bg_hex, dpr=dpr))


# ---------------------------------------------------------------------------
# World-Integrated 3D Standing Player Character (Projected via Shared _VillageCamera!)
# ---------------------------------------------------------------------------

def _crop_skin_face(img: QImage, x: int, y: int, w: int, h: int, flip_x: bool = False) -> QImage:
    if img.isNull() or x < 0 or y < 0 or x + w > img.width() or y + h > img.height():
        return QImage()
    sub = img.copy(x, y, w, h)
    if flip_x:
        sub = sub.mirrored(True, False)
    return sub


def _default_steve_skin() -> QImage:
    img = QImage(64, 64, QImage.Format.Format_ARGB32)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)
    p.fillRect(0, 0, 32, 16, QColor("#C69C6D"))
    p.fillRect(8, 0, 8, 8, QColor("#4A2F1D"))
    p.fillRect(0, 8, 32, 2, QColor("#4A2F1D"))
    p.fillRect(10, 11, 2, 1, QColor("#FFFFFF"))
    p.fillRect(11, 11, 1, 1, QColor("#3B4CCA"))
    p.fillRect(14, 11, 2, 1, QColor("#FFFFFF"))
    p.fillRect(14, 11, 1, 1, QColor("#3B4CCA"))
    p.fillRect(11, 13, 2, 1, QColor("#9C704C"))
    p.fillRect(16, 16, 24, 16, QColor("#1E88A8"))
    p.fillRect(40, 16, 16, 16, QColor("#C69C6D"))
    p.fillRect(40, 20, 16, 4, QColor("#1E88A8"))
    p.fillRect(32, 48, 16, 16, QColor("#C69C6D"))
    p.fillRect(32, 52, 16, 4, QColor("#1E88A8"))
    p.fillRect(0, 16, 16, 16, QColor("#2D4299"))
    p.fillRect(16, 48, 16, 16, QColor("#2D4299"))
    p.end()
    return img


@lru_cache(maxsize=8)
def _tag_font(pt: int, wt: int) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Inter", "Sans Serif"])
    f.setPointSize(pt)
    f.setWeight(QFont.Weight(wt))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    return f


class HomeStandingCharacterRenderer:
    """Renders the player BUILT DIRECTLY INSIDE the 3D village world using the shared `_VillageCamera`!"""

    def __init__(self) -> None:
        self._skin_img: QImage = _default_steve_skin()
        self._cape_img: Optional[QImage] = None
        self._variant: str = "classic"
        self._player_name: str = "Player"
        self._accent: str = "#E85A52"
        self._biome: str = "plains"
        self._yaw: float = -12.0   # Natural 3/4 Minecraft idle facing toward viewer
        self._phase: float = 0.0
        # Smooth real-time mouse-following head & subtle upper-body tracking state
        self._mouse_active: bool = False
        self._target_look_yaw: float = 0.0
        self._target_look_pitch: float = 0.0
        self._look_yaw: float = 0.0
        self._look_pitch: float = 0.0
        self._body_follow_yaw: float = 0.0
        self._skin_faces: Dict[str, QImage] = {}
        self._cape_faces: Dict[str, QImage] = {}
        self._cam_cache_key: Optional[Tuple[int, int]] = None
        self._cam_cache_obj: Optional[_VillageCamera] = None
        self._nametag_pm: Optional[QPixmap] = None
        self._nametag_key: Optional[Tuple[str, str]] = None
        self._rebuild_textures()

    def _get_camera(self, canvas_w: float, canvas_h: float) -> _VillageCamera:
        iw = int(max(640.0, canvas_w))
        ih = int(max(360.0, canvas_h))
        key = (iw, ih)
        if self._cam_cache_obj is None or self._cam_cache_key != key:
            self._cam_cache_obj = _VillageCamera(float(iw), float(ih))
            self._cam_cache_key = key
        return self._cam_cache_obj

    def set_biome(self, biome: str) -> None:
        self._biome = biome if biome in BIOME_THEMES else "plains"

    def set_player_identity(self, name: str, accent: str = "#E85A52") -> None:
        self._player_name = (name or "Player").strip()[:20]
        self._accent = accent or "#E85A52"

    def set_skin(self, img: Optional[QImage], variant: str = "classic") -> None:
        self._variant = "slim" if variant == "slim" else "classic"
        self._skin_img = img if (img is not None and not img.isNull()) else _default_steve_skin()
        self._rebuild_textures()

    def set_cape(self, img: Optional[QImage]) -> None:
        self._cape_img = img if (img is not None and not img.isNull()) else None
        self._rebuild_cape_textures()

    def add_yaw(self, delta_deg: float) -> None:
        self._yaw = (self._yaw + delta_deg) % 360.0

    def get_head_screen_pos(self, canvas_w: float, canvas_h: float) -> QPointF:
        """Exact projected 2D screen position of the player's eye level for accurate mouse-following."""
        cam = self._get_camera(canvas_w, canvas_h)
        pr = cam.project(_PLAYER_WORLD_X, _PLAYER_WORLD_Y + _PLAYER_HEIGHT_BLOCKS * 0.87, _PLAYER_WORLD_Z)
        if pr is None:
            return QPointF(canvas_w * 0.40, canvas_h * 0.64)
        return QPointF(pr[0], pr[1])

    def set_look_target(self, nx: Optional[float], ny: Optional[float]) -> None:
        """Set normalized cursor target in [-1..1] relative to player's eyes (None = gentle idle look)."""
        if nx is None or ny is None:
            self._mouse_active = False
            return
        self._mouse_active = True
        cx = max(-1.0, min(1.0, float(nx)))
        cy = max(-1.0, min(1.0, float(ny)))
        # Natural Minecraft head tracking limits: ±42° yaw, -26° (up) to +22° (down) pitch
        self._target_look_yaw = cx * 42.0
        self._target_look_pitch = cy * (22.0 if cy >= 0.0 else 26.0)

    def step_idle(self, dt_phase: float = 0.045) -> None:
        self._phase = (self._phase + dt_phase) % (math.tau * 8.0)
        if self._mouse_active:
            ty = self._target_look_yaw
            tp = self._target_look_pitch
            tb = max(-11.0, min(11.0, ty * 0.24))
            lerp_h = 0.26
            lerp_b = 0.14
        else:
            # Lively natural Minecraft idle curiosity look-around when mouse leaves launcher
            ty = 6.0 + math.sin(self._phase * 0.38) * 11.0
            tp = 1.5 + math.sin(self._phase * 0.56) * 3.5
            tb = math.sin(self._phase * 0.38) * 2.5
            lerp_h = 0.09
            lerp_b = 0.07
        self._look_yaw += (ty - self._look_yaw) * lerp_h
        self._look_pitch += (tp - self._look_pitch) * lerp_h
        self._body_follow_yaw += (tb - self._body_follow_yaw) * lerp_b

    def _rebuild_textures(self) -> None:
        img = self._skin_img
        is_modern = img.height() >= 64
        aw = 3 if (self._variant == "slim" and is_modern) else 4
        c = _crop_skin_face
        sf: Dict[str, QImage] = {
            # Head + Hat
            "head_front": c(img, 8, 8, 8, 8),
            "head_back": c(img, 24, 8, 8, 8),
            "head_right": c(img, 0, 8, 8, 8),
            "head_left": c(img, 16, 8, 8, 8),
            "head_top": c(img, 8, 0, 8, 8),
            "head_bottom": c(img, 16, 0, 8, 8),
            "hat_front": c(img, 40, 8, 8, 8),
            "hat_back": c(img, 56, 8, 8, 8),
            "hat_right": c(img, 32, 8, 8, 8),
            "hat_left": c(img, 48, 8, 8, 8),
            "hat_top": c(img, 40, 0, 8, 8),
            "hat_bottom": c(img, 48, 0, 8, 8),
            # Torso
            "body_front": c(img, 20, 20, 8, 12),
            "body_back": c(img, 32, 20, 8, 12),
            "body_right": c(img, 16, 20, 4, 12),
            "body_left": c(img, 28, 20, 4, 12),
            "body_top": c(img, 20, 16, 8, 4),
            "body_bottom": c(img, 28, 16, 8, 4),
            # Right Arm
            "rarm_front": c(img, 44, 20, aw, 12),
            "rarm_back": c(img, 48 + aw, 20, aw, 12),
            "rarm_right": c(img, 40, 20, 4, 12),
            "rarm_left": c(img, 44 + aw, 20, 4, 12),
            "rarm_top": c(img, 44, 16, aw, 4),
            "rarm_bottom": c(img, 44 + aw, 16, aw, 4),
            # Left Arm
            "larm_front": c(img, 36, 52, aw, 12) if is_modern else c(img, 44, 20, aw, 12, True),
            "larm_back": c(img, 40 + aw, 52, aw, 12) if is_modern else c(img, 48 + aw, 20, aw, 12, True),
            "larm_right": c(img, 32, 52, 4, 12) if is_modern else c(img, 44 + aw, 20, 4, 12, True),
            "larm_left": c(img, 36 + aw, 52, 4, 12) if is_modern else c(img, 40, 20, 4, 12, True),
            "larm_top": c(img, 36, 48, aw, 4) if is_modern else c(img, 44, 16, aw, 4, True),
            "larm_bottom": c(img, 36 + aw, 48, aw, 4) if is_modern else c(img, 44 + aw, 16, aw, 4, True),
            # Right Leg
            "rleg_front": c(img, 4, 20, 4, 12),
            "rleg_back": c(img, 12, 20, 4, 12),
            "rleg_right": c(img, 0, 20, 4, 12),
            "rleg_left": c(img, 8, 20, 4, 12),
            "rleg_top": c(img, 4, 16, 4, 4),
            "rleg_bottom": c(img, 8, 16, 4, 4),
            # Left Leg
            "lleg_front": c(img, 20, 52, 4, 12) if is_modern else c(img, 4, 20, 4, 12, True),
            "lleg_back": c(img, 28, 52, 4, 12) if is_modern else c(img, 12, 20, 4, 12, True),
            "lleg_right": c(img, 16, 52, 4, 12) if is_modern else c(img, 8, 20, 4, 12, True),
            "lleg_left": c(img, 24, 52, 4, 12) if is_modern else c(img, 0, 20, 4, 12, True),
            "lleg_top": c(img, 20, 48, 4, 4) if is_modern else c(img, 4, 16, 4, 4, True),
            "lleg_bottom": c(img, 24, 48, 4, 4) if is_modern else c(img, 8, 16, 4, 4, True),
        }
        if is_modern:
            # Full 64x64 3D outer skin layers: Jacket, Sleeves, Pant Legs!
            sf.update({
                "jacket_front": c(img, 20, 36, 8, 12),
                "jacket_back": c(img, 32, 36, 8, 12),
                "jacket_right": c(img, 16, 36, 4, 12),
                "jacket_left": c(img, 28, 36, 4, 12),
                "jacket_top": c(img, 20, 32, 8, 4),
                "jacket_bottom": c(img, 28, 32, 8, 4),
                "rsleeve_front": c(img, 44, 36, aw, 12),
                "rsleeve_back": c(img, 48 + aw, 36, aw, 12),
                "rsleeve_right": c(img, 40, 36, 4, 12),
                "rsleeve_left": c(img, 44 + aw, 36, 4, 12),
                "rsleeve_top": c(img, 44, 32, aw, 4),
                "rsleeve_bottom": c(img, 44 + aw, 32, aw, 4),
                "lsleeve_front": c(img, 52, 52, aw, 12),
                "lsleeve_back": c(img, 56 + aw, 52, aw, 12),
                "lsleeve_right": c(img, 48, 52, 4, 12),
                "lsleeve_left": c(img, 52 + aw, 52, 4, 12),
                "lsleeve_top": c(img, 52, 48, aw, 4),
                "lsleeve_bottom": c(img, 52 + aw, 48, aw, 4),
                "rpant_front": c(img, 4, 36, 4, 12),
                "rpant_back": c(img, 12, 36, 4, 12),
                "rpant_right": c(img, 0, 36, 4, 12),
                "rpant_left": c(img, 8, 36, 4, 12),
                "rpant_top": c(img, 4, 32, 4, 4),
                "rpant_bottom": c(img, 8, 32, 4, 4),
                "lpant_front": c(img, 4, 52, 4, 12),
                "lpant_back": c(img, 12, 52, 4, 12),
                "lpant_right": c(img, 0, 52, 4, 12),
                "lpant_left": c(img, 8, 52, 4, 12),
                "lpant_top": c(img, 4, 48, 4, 4),
                "lpant_bottom": c(img, 8, 48, 4, 4),
            })
        self._skin_faces = sf

    def _rebuild_cape_textures(self) -> None:
        self._cape_faces.clear()
        if self._cape_img is None or self._cape_img.isNull():
            return
        img = self._cape_img
        w, h = img.width(), img.height()
        if w >= 64 and h >= 32 and abs((w / float(h)) - 2.0) < 0.18:
            sc = max(1, w // 64)
            self._cape_faces["back"] = _crop_skin_face(img, 1 * sc, 1 * sc, 10 * sc, 16 * sc)
            self._cape_faces["front"] = _crop_skin_face(img, 12 * sc, 1 * sc, 10 * sc, 16 * sc)
            self._cape_faces["edge"] = _crop_skin_face(img, 0, 1 * sc, 1 * sc, 16 * sc)
        else:
            self._cape_faces["back"] = img
            self._cape_faces["front"] = img
            self._cape_faces["edge"] = img.copy(0, 0, max(1, w // 10), h)

    def _draw_quad(self, p: QPainter, img: QImage, pts: List[QPointF], shade: float) -> None:
        if img.isNull():
            return
        src = QPolygonF([
            QPointF(0.0, 0.0),
            QPointF(float(img.width()), 0.0),
            QPointF(float(img.width()), float(img.height())),
            QPointF(0.0, float(img.height())),
        ])
        tr = _quad_to_quad(src, QPolygonF(pts))
        if tr is None:
            return
        p.save()
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, False)
        p.setTransform(tr, combine=True)
        p.drawImage(0, 0, img)
        if shade < 0.99:
            alpha = int(max(0, min(140, (1.0 - shade) * 210.0)))
            p.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceAtop)
            p.fillRect(0, 0, img.width(), img.height(), QColor(10, 14, 24, alpha))
        p.restore()

    def _get_nametag_pixmap(self) -> QPixmap:
        name = self._player_name or "Player"
        key = (name, self._accent)
        if self._nametag_pm is not None and self._nametag_key == key:
            return self._nametag_pm
        f_name = _tag_font(9, 700)
        f_you = _tag_font(8, 600)
        nw = QFontMetricsF(f_name).horizontalAdvance(name)
        yw = QFontMetricsF(f_you).horizontalAdvance("You")
        pill_w = nw + yw + 28.0
        pill_h = 26.0
        pad = 4.0
        pm = QPixmap(int(math.ceil(pill_w + pad * 2.0)), int(math.ceil(pill_h + pad * 2.0)))
        pm.fill(Qt.GlobalColor.transparent)
        rect = QRectF(pad, pad, pill_w, pill_h)
        qp = QPainter(pm)
        qp.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        qp.setPen(Qt.PenStyle.NoPen)
        qp.setBrush(_hex(self._accent, 44))
        qp.drawRoundedRect(rect.adjusted(-2.5, -2.5, 2.5, 2.5), 11.0, 11.0)
        qp.setBrush(QColor(15, 17, 26, 226))
        qp.setPen(QPen(_hex(self._accent, 195), 1.4))
        qp.drawRoundedRect(rect, 9.0, 9.0)
        qp.setFont(f_name)
        qp.setPen(QColor("#F8FAFC"))
        qp.drawText(QRectF(pad + 11.0, pad, nw + 2.0, pill_h), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, name)
        qp.setFont(f_you)
        qp.setPen(QColor("#94A3B8"))
        qp.drawText(QRectF(pad + 11.0 + nw + 7.0, pad, yw + 4.0, pill_h), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, "You")
        qp.end()
        self._nametag_pm = pm
        self._nametag_key = key
        return pm

    def _paint_nametag_pill(self, p: QPainter, cx: float, top_y: float) -> None:
        pm = self._get_nametag_pixmap()
        px = int(round(cx - pm.width() * 0.5))
        py = int(round(top_y - pm.height() - 6.0))
        p.drawPixmap(px, py, pm)

    def paint_in_world(self, p: QPainter, canvas_w: float, canvas_h: float, biome: Optional[str] = None) -> None:
        """Projects and renders the 3D player BUILT DIRECTLY INTO THE VILLAGE WORLD using `_VillageCamera`!"""
        bkey = (biome or self._biome)
        if bkey not in BIOME_THEMES:
            bkey = "plains"
        theme = BIOME_THEMES[bkey]
        ld = theme["light_dir"]
        amb = theme["ambient"]

        cam = self._get_camera(canvas_w, canvas_h)
        # Convert player local pixels (0..32 tall, y=0 = exact boot sole) into Minecraft world blocks!
        px_to_blk = _PLAYER_HEIGHT_BLOCKS / 32.0

        # Local player forward faces TOWARD camera (-Z in world), so local +Z -> world -Z, local +X -> world +X
        yaw_r = math.radians(self._yaw + self._body_follow_yaw)
        cyaw, syaw = math.cos(yaw_r), math.sin(yaw_r)

        def _local_to_world(lx: float, ly: float, lz: float) -> Tuple[float, float, float]:
            # Rotate around player vertical Y axis by effective body yaw
            rx = lx * cyaw + lz * syaw
            rz = -lx * syaw + lz * cyaw
            # Map player-local (+Z = facing viewer = world -Z, +X = player-left = world +X) into world space
            wx = _PLAYER_WORLD_X + rx * px_to_blk
            wy = _PLAYER_WORLD_Y + ly * px_to_blk
            wz = _PLAYER_WORLD_Z - rz * px_to_blk
            return (wx, wy, wz)

        def _proj_world(wx: float, wy: float, wz: float) -> Tuple[QPointF, float]:
            xc, yc, zc = cam.to_cam(wx, wy, wz)
            zc_safe = max(0.8, zc)
            sc = cam.focal / zc_safe
            return (QPointF(cam.cx + xc * sc, cam.cy - yc * sc), zc)

        # 1. TRUE 3D WORLD-PLANE GROUND SHADOWS projected directly onto the dirt path surface y = _PLAYER_WORLD_Y!
        sh_y = _PLAYER_WORLD_Y + 0.004
        # Directional cast shadow stretching along opposite of sun light_dir onto the path
        sx_off = -ld[0] * 1.15
        sz_off = -ld[2] * 0.95
        cast_world = (
            (_PLAYER_WORLD_X - 0.34, sh_y, _PLAYER_WORLD_Z - 0.22),
            (_PLAYER_WORLD_X + 0.34, sh_y, _PLAYER_WORLD_Z - 0.22),
            (_PLAYER_WORLD_X + 0.42 + sx_off, sh_y, _PLAYER_WORLD_Z + 0.28 + sz_off),
            (_PLAYER_WORLD_X - 0.26 + sx_off, sh_y, _PLAYER_WORLD_Z + 0.28 + sz_off),
        )
        cast_pts = [_proj_world(*v)[0] for v in cast_world]
        p.save()
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(8, 12, 20, 62 if not theme["is_night"] else 78))
        p.drawPolygon(QPolygonF(cast_pts))

        # Crisp contact AO shadow ellipse directly under the player's planted boots on the path!
        ao_world = []
        for i in range(14):
            a = (math.tau * i) / 14.0
            ao_world.append((_PLAYER_WORLD_X + math.cos(a) * 0.42, sh_y, _PLAYER_WORLD_Z + math.sin(a) * 0.32))
        ao_pts = [_proj_world(*v)[0] for v in ao_world]
        center_pt = _proj_world(_PLAYER_WORLD_X, sh_y, _PLAYER_WORLD_Z)[0]
        ao_rad = max(24.0, abs(ao_pts[0].x() - center_pt.x()) * 1.25)
        ao_grad = QRadialGradient(center_pt, ao_rad)
        ao_grad.setColorAt(0.0, QColor(4, 6, 12, 168))
        ao_grad.setColorAt(0.62, QColor(4, 6, 12, 76))
        ao_grad.setColorAt(1.0, QColor(4, 6, 12, 0))
        p.setBrush(ao_grad)
        p.drawPolygon(QPolygonF(ao_pts))
        p.restore()

        # 2. Authentic Living Minecraft Idle Pose + Smooth Real-Time Mouse-Following Head!
        breath = math.sin(self._phase * 0.95) * 0.26
        idle_sway = math.sin(self._phase * 0.72)
        arm_float = math.cos(self._phase * 0.95)
        # Compensate head yaw by body follow so total gaze points cleanly at the mouse cursor!
        head_yaw = max(-48.0, min(48.0, self._look_yaw - self._body_follow_yaw * 0.85))
        head_nod = max(-28.0, min(26.0, self._look_pitch + math.sin(self._phase * 0.95) * 1.1))
        head_roll = max(-5.0, min(5.0, -head_yaw * 0.08 + idle_sway * 0.7))

        # Grounded relaxed Minecraft idle stance (natural subtle weight shift + gentle breathing arm drift)
        lleg_swing = 6.0 + idle_sway * 1.1
        rleg_swing = -4.5 - idle_sway * 1.1
        rarm_swing = 8.5 + idle_sway * 3.2
        larm_swing = -6.5 - idle_sway * 3.0
        rarm_flare = -(5.8 + arm_float * 1.6)
        larm_flare = 5.4 + arm_float * 1.5
        # Positive cape_wave rotates bottom of cape (dy < 0) into local -Z (cleanly BEHIND back!)
        cape_wave = 13.5 + math.sin(self._phase * 1.25) * 4.2

        aw = 3.0 if self._variant == "slim" else 4.0
        # Collect quads sorted by world camera depth zc DESCENDING (farthest from camera drawn FIRST!)
        quads: List[Tuple[float, int, QImage, List[QPointF], float]] = []

        def _add_part(
            x0: float, y0: float, z0: float,
            x1: float, y1: float, z1: float,
            face_imgs: Dict[str, QImage],
            is_overlay: bool = False,
            tilt_x: float = 0.0,
            tilt_y: float = 0.0,
            tilt_z: float = 0.0,
            pivot: Optional[Tuple[float, float, float]] = None,
            layer_bias: int = 0,
        ) -> None:
            pts = [
                (x0, y0, z0), (x1, y0, z0), (x1, y1, z0), (x0, y1, z0),
                (x0, y0, z1), (x1, y0, z1), (x1, y1, z1), (x0, y1, z1),
            ]
            if pivot is not None and (abs(tilt_x) > 0.01 or abs(tilt_y) > 0.01 or abs(tilt_z) > 0.01):
                px, py, pz = pivot
                tx, ty, tz = math.radians(tilt_x), math.radians(tilt_y), math.radians(tilt_z)
                ctx, stx = math.cos(tx), math.sin(tx)
                cty, sty = math.cos(ty), math.sin(ty)
                ctz, stz = math.cos(tz), math.sin(tz)
                rot_pts = []
                for vx, vy, vz in pts:
                    dx, dy, dz = vx - px, vy - py, vz - pz
                    if abs(tilt_z) > 0.01:
                        dx, dy = dx * ctz - dy * stz, dx * stz + dy * ctz
                    if abs(tilt_x) > 0.01:
                        dy, dz = dy * ctx - dz * stx, dy * stx + dz * ctx
                    if abs(tilt_y) > 0.01:
                        dx, dz = dx * cty + dz * sty, -dx * sty + dz * cty
                    rot_pts.append((px + dx, py + dy, pz + dz))
                pts = rot_pts

            wpts = [_local_to_world(*v) for v in pts]
            ppts = [_proj_world(*w) for w in wpts]
            # Face vertex winding chosen so outward-facing faces have POSITIVE 2D screen area!
            fdefs = (
                ("front", (7, 6, 5, 4)),
                ("back", (2, 3, 0, 1)),
                ("right", (3, 7, 4, 0)),
                ("left", (6, 2, 1, 5)),
                ("top", (3, 2, 6, 7)),
                ("bottom", (4, 5, 1, 0)),
            )
            for fname, (i0, i1, i2, i3) in fdefs:
                img = face_imgs.get(fname)
                if img is None or img.isNull():
                    continue
                p0, zc0 = ppts[i0]
                p1, zc1 = ppts[i1]
                p2, zc2 = ppts[i2]
                p3, zc3 = ppts[i3]
                area = (p1.x() - p0.x()) * (p2.y() - p0.y()) - (p1.y() - p0.y()) * (p2.x() - p0.x())
                if not is_overlay and area <= 0.0:
                    continue
                # True world-space surface normal lit by the EXACT biome sunlight direction!
                w0, w1, w3 = wpts[i0], wpts[i1], wpts[i3]
                ux, uy, uz = w1[0] - w0[0], w1[1] - w0[1], w1[2] - w0[2]
                vx, vy, vz = w3[0] - w0[0], w3[1] - w0[1], w3[2] - w0[2]
                nx, ny, nz = _norm((uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx))
                ndotl = max(0.0, nx * ld[0] + ny * ld[1] + nz * ld[2])
                shade = max(0.62, min(1.04, amb + (1.0 - amb) * ndotl + 0.05))
                zc_avg = (zc0 + zc1 + zc2 + zc3) * 0.25 - (0.015 if is_overlay else 0.0)
                quads.append((zc_avg, 1 if is_overlay else layer_bias, img, [p0, p1, p2, p3], shade))

        sf = self._skin_faces
        fkeys = ("front", "back", "right", "left", "top", "bottom")

        # Legs (y: 0..12, hip pivot at y=12 — planted grounded Minecraft idle stance!)
        _add_part(-4.0, 0.0, -2.0, 0.0, 12.0, 2.0, {k: sf[f"rleg_{k}"] for k in fkeys}, tilt_x=rleg_swing, tilt_z=-1.4, pivot=(-2.0, 12.0, 0.0))
        if "rpant_front" in sf:
            _add_part(-4.24, -0.20, -2.24, 0.24, 12.24, 2.24, {k: sf[f"rpant_{k}"] for k in fkeys}, is_overlay=True, tilt_x=rleg_swing, tilt_z=-1.4, pivot=(-2.0, 12.0, 0.0))

        _add_part(0.0, 0.0, -2.0, 4.0, 12.0, 2.0, {k: sf[f"lleg_{k}"] for k in fkeys}, tilt_x=lleg_swing, tilt_z=1.4, pivot=(2.0, 12.0, 0.0))
        if "lpant_front" in sf:
            _add_part(-0.24, -0.20, -2.24, 4.24, 12.24, 2.24, {k: sf[f"lpant_{k}"] for k in fkeys}, is_overlay=True, tilt_x=lleg_swing, tilt_z=1.4, pivot=(2.0, 12.0, 0.0))

        # Torso + Jacket (y: 12..24)
        _add_part(-4.0, 12.0 + breath * 0.35, -2.0, 4.0, 24.0 + breath, 2.0, {k: sf[f"body_{k}"] for k in fkeys})
        if "jacket_front" in sf:
            _add_part(-4.28, 11.72 + breath * 0.35, -2.28, 4.28, 24.28 + breath, 2.28, {k: sf[f"jacket_{k}"] for k in fkeys}, is_overlay=True)

        # Arms + Sleeves (authentic Minecraft breathing arm sway + natural outward shoulder flare!)
        r_piv = (-4.0 - aw * 0.5, 22.5 + breath, 0.0)
        _add_part(-4.0 - aw, 12.0 + breath, -2.0, -4.0, 24.0 + breath, 2.0, {k: sf[f"rarm_{k}"] for k in fkeys}, tilt_x=rarm_swing, tilt_z=rarm_flare, pivot=r_piv)
        if "rsleeve_front" in sf:
            _add_part(-4.24 - aw, 11.76 + breath, -2.24, -3.76, 24.24 + breath, 2.24, {k: sf[f"rsleeve_{k}"] for k in fkeys}, is_overlay=True, tilt_x=rarm_swing, tilt_z=rarm_flare, pivot=r_piv)

        l_piv = (4.0 + aw * 0.5, 22.5 + breath, 0.0)
        _add_part(4.0, 12.0 + breath, -2.0, 4.0 + aw, 24.0 + breath, 2.0, {k: sf[f"larm_{k}"] for k in fkeys}, tilt_x=larm_swing, tilt_z=larm_flare, pivot=l_piv)
        if "lsleeve_front" in sf:
            _add_part(3.76, 11.76 + breath, -2.24, 4.24 + aw, 24.24 + breath, 2.24, {k: sf[f"lsleeve_{k}"] for k in fkeys}, is_overlay=True, tilt_x=larm_swing, tilt_z=larm_flare, pivot=l_piv)

        # Head + Hat (y: 24..32 — smooth mouse-following yaw/pitch + subtle expressive neck tilt!)
        h_piv = (0.0, 24.0 + breath, 0.0)
        _add_part(-4.0, 24.0 + breath, -4.0, 4.0, 32.0 + breath, 4.0, {k: sf[f"head_{k}"] for k in fkeys}, tilt_x=head_nod, tilt_y=head_yaw, tilt_z=head_roll, pivot=h_piv)
        _add_part(-4.38, 23.62 + breath, -4.38, 4.38, 32.38 + breath, 4.38, {k: sf[f"hat_{k}"] for k in fkeys}, is_overlay=True, tilt_x=head_nod, tilt_y=head_yaw, tilt_z=head_roll, pivot=h_piv)

        # Cape cleanly BEHIND shoulders (tilt_x = +cape_wave swings bottom into local -Z away from body!)
        if self._cape_faces.get("back") is not None:
            cf = {
                "back": self._cape_faces["back"],
                "front": self._cape_faces["front"],
                "right": self._cape_faces["edge"],
                "left": self._cape_faces["edge"],
            }
            _add_part(
                -5.0, 8.0 + breath, -3.35,
                5.0, 23.8 + breath, -2.42,
                cf,
                tilt_x=+cape_wave,
                pivot=(0.0, 23.6 + breath, -2.42),
            )

        # Painter's sort: FARTHEST camera depth zc first, base layers before overlays
        quads.sort(key=lambda q: (-q[0], q[1]))
        for _zc, _lb, img, pts, sh in quads:
            self._draw_quad(p, img, pts, sh)

        # Crisp floating `[username  You]` nametag directly above the player's world-projected head!
        head_top_pt = _proj_world(*_local_to_world(0.0, 32.8 + breath, 0.0))[0]
        self._paint_nametag_pill(p, head_top_pt.x(), head_top_pt.y())

    def paint_in_rect(self, p: QPainter, target: QRectF) -> None:
        """Backwards-compatible entry point (delegates to world-space renderer when full viewport is available)."""
        dev = p.device()
        if dev is not None and dev.width() >= 400 and dev.height() >= 300:
            dpr = getattr(dev, "devicePixelRatioF", lambda: 1.0)()
            self.paint_in_world(p, dev.width() / max(1.0, dpr), dev.height() / max(1.0, dpr), self._biome)
            return
        self.paint_in_world(p, max(640.0, target.right() + 200.0), max(360.0, target.bottom() + 120.0), self._biome)

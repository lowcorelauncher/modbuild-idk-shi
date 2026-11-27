"""
LowCore Wardrobe — In-Launcher Minecraft Skins & Capes Studio (PyQt6)

Features:
- Pure-QPainter pixel-crisp Front & Back Minecraft character + cape preview
  (supports 64x64 modern & 64x32 legacy skins, Classic Steve & Slim Alex arms,
   outer hat/jacket/sleeve/pants layers, and live cape rendering).
- Change & upload your Minecraft skin directly from the launcher via Mojang API
  (POST https://api.minecraftservices.com/minecraft/profile/skins) without ever
  opening minecraft.net, with automatic Microsoft token refresh.
- Import any player's skin by Minecraft username + Local Saved Skins Library.
- Equip/Hide official Mojang unlocked capes directly from the launcher.
- Custom LowCore Capes: upload custom .png capes OR pick built-in LowCore
  designer presets (Obsidian Emerald, Crimson Core, Royal Gold, Void Cyan,
  Amethyst Pulse) and sync straight to your active instance config!
"""

from __future__ import annotations

import base64
import json
import os
import shutil
import time
from typing import Any, Callable, Dict, List, Optional, Tuple

import requests
from PyQt6.QtCore import (
    QEasingCurve,
    QPointF,
    QRect,
    QRectF,
    Qt,
    QThread,
    QVariantAnimation,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QColor,
    QFont,
    QImage,
    QLinearGradient,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
    QRadialGradient,
)
from PyQt6.QtWidgets import (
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

MOJANG_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"
MOJANG_SKINS_URL = "https://api.minecraftservices.com/minecraft/profile/skins"
MOJANG_CAPE_URL = "https://api.minecraftservices.com/minecraft/profile/capes/active"


def _wardrobe_dir() -> str:
    d = os.path.join(os.path.expanduser("~"), ".lowcorelauncher", "wardrobe")
    os.makedirs(os.path.join(d, "skins"), exist_ok=True)
    os.makedirs(os.path.join(d, "capes"), exist_ok=True)
    return d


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


def generate_preset_cape_image(key: str, bg_hex: str, accent_hex: str) -> QImage:
    """Create a crisp 64x32 Minecraft cape texture with a clean LowCore chevron emblem."""
    img = QImage(64, 32, QImage.Format.Format_ARGB32)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)
    bg = QColor(bg_hex)
    ac = QColor(accent_hex)
    ac_hi = ac.lighter(130)
    trim = QColor(bg).lighter(145)

    # Standard Minecraft cape back UV: x=1..10, y=1..16 (10x16), front UV: x=12..21, y=1..16
    for ox in (1, 12):
        p.fillRect(ox, 1, 10, 16, bg)
        # Border trim
        p.fillRect(ox, 1, 10, 1, trim)
        p.fillRect(ox, 16, 10, 1, ac)
        p.fillRect(ox, 1, 1, 16, trim)
        p.fillRect(ox + 9, 1, 1, 16, trim)
        # Subtle inner gradient stripe
        p.fillRect(ox + 1, 14, 8, 2, ac.darker(155))
        # Iconic LowCore geometric V-crest on back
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
    # Top/bottom/side edges
    p.fillRect(1, 0, 10, 1, trim)
    p.fillRect(0, 1, 1, 16, trim)
    p.fillRect(11, 1, 1, 16, trim)
    p.end()
    return img


def ensure_default_cape_presets() -> List[Dict[str, str]]:
    capes_dir = os.path.join(_wardrobe_dir(), "capes")
    out = []
    for key, label, bg, ac in CAPE_PRESETS:
        fp = os.path.join(capes_dir, f"preset_{key}.png")
        if not os.path.isfile(fp):
            generate_preset_cape_image(key, bg, ac).save(fp, "PNG")
        out.append({"id": key, "label": label, "path": fp, "accent": ac})
    return out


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


class WardrobeProfileWorker(QThread):
    """Fetches active Mojang skin texture, variant, and unlocked capes."""

    loaded = pyqtSignal(dict)
    failed = pyqtSignal(str)

    def __init__(self, account: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.account = dict(account)

    def run(self) -> None:
        try:
            acct = dict(self.account)
            atype = acct.get("type", "offline")
            result: Dict[str, Any] = {
                "variant": "classic",
                "skin_bytes": b"",
                "capes": [],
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
                        self.loaded.emit(result)
                        return

            # Fallback: fetch public skin by username from Mojang session server
            uname = str(acct.get("name") or "").strip()
            if uname:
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
            self.loaded.emit(result)
        except Exception as exc:
            self.failed.emit(str(exc))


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

            self.done.emit({"variant": self.variant, "refreshed_account": refreshed})
        except Exception as exc:
            self.failed.emit(str(exc))


class WardrobeUsernameLookupWorker(QThread):
    """Imports a skin PNG from any Minecraft username."""

    found = pyqtSignal(str, bytes, str)  # (username, png_bytes, variant)
    failed = pyqtSignal(str)

    def __init__(self, username: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.username = username.strip()

    def run(self) -> None:
        try:
            ur = requests.get(f"https://api.mojang.com/users/profiles/minecraft/{self.username}", timeout=8)
            if ur.status_code != 200:
                raise RuntimeError(f"Player '{self.username}' was not found on Mojang.")
            uid = ur.json().get("id")
            real_name = ur.json().get("name", self.username)
            pr = requests.get(f"https://sessionserver.mojang.com/session/minecraft/profile/{uid}", timeout=8)
            pr.raise_for_status()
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
            raise RuntimeError(f"No custom skin texture found for '{real_name}'.")
        except Exception as exc:
            self.failed.emit(str(exc))


class WardrobeCapeActionWorker(QThread):
    """Equips or hides an official Mojang cape via Mojang Services API."""

    done = pyqtSignal(str, object)  # (message, refreshed_account)
    failed = pyqtSignal(str)

    def __init__(self, account: Dict[str, Any], cape_id: Optional[str], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self.account = dict(account)
        self.cape_id = cape_id  # None means hide cape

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
# Pixel-Crisp Minecraft Character + Cape Preview Stage (Pure QPainter)
# ---------------------------------------------------------------------------

def render_skin_head_icon(skin_img: QImage, size: int = 38) -> QPixmap:
    out = QImage(size, size, QImage.Format.Format_ARGB32)
    out.fill(Qt.GlobalColor.transparent)
    if skin_img.isNull() or skin_img.width() < 64:
        return QPixmap.fromImage(out)
    p = QPainter(out)
    face = skin_img.copy(8, 8, 8, 8).scaled(size, size, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
    p.drawImage(0, 0, face)
    if skin_img.height() >= 32:
        hat = skin_img.copy(40, 8, 8, 8).scaled(size, size, Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
        p.drawImage(0, 0, hat)
    p.end()
    return QPixmap.fromImage(out)


def _extract_cape_rect(cape_img: QImage) -> QImage:
    if cape_img.isNull():
        return QImage()
    w, h = cape_img.width(), cape_img.height()
    # Standard 64x32 (or scaled 128x64, etc.) Minecraft cape texture
    if w >= 64 and h >= 32 and abs((w / float(h)) - 2.0) < 0.15:
        scale = w // 64
        return cape_img.copy(1 * scale, 1 * scale, 10 * scale, 16 * scale)
    # Otherwise treat the whole image as a banner cape
    return cape_img


class SkinStageWidget(QWidget):
    """Interactive Front/Back Minecraft character + cape preview stage with ambient floor light."""

    def __init__(self, accent: str = "#10B981", parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._accent = accent
        self._bg_hex = "#0D1117"
        self._border_hex = "#1F2937"
        self._skin = self._make_default_skin()
        self._cape: Optional[QImage] = None
        self._variant = "classic"
        self._show_back = False
        self._flip_t = 0.0
        self._anim = QVariantAnimation(self)
        self._anim.setDuration(220)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_flip)
        self.setMinimumSize(250, 340)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)

    def _make_default_skin(self) -> QImage:
        img = QImage(64, 64, QImage.Format.Format_ARGB32)
        img.fill(Qt.GlobalColor.transparent)
        p = QPainter(img)
        # Head
        p.fillRect(8, 8, 8, 8, QColor("#C69072"))
        p.fillRect(8, 8, 8, 2, QColor("#3D2817"))
        p.fillRect(8, 10, 1, 2, QColor("#3D2817"))
        p.fillRect(15, 10, 1, 2, QColor("#3D2817"))
        p.fillRect(9, 12, 2, 1, QColor("#FFFFFF"))
        p.fillRect(10, 12, 1, 1, QColor("#3B5998"))
        p.fillRect(13, 12, 2, 1, QColor("#FFFFFF"))
        p.fillRect(13, 12, 1, 1, QColor("#3B5998"))
        p.fillRect(11, 13, 2, 1, QColor("#A06A50"))
        p.fillRect(10, 14, 4, 1, QColor("#7C4E38"))
        # Back head
        p.fillRect(24, 8, 8, 8, QColor("#3D2817"))
        p.fillRect(24, 14, 8, 2, QColor("#B98366"))
        # Body (Obsidian Emerald hoodie)
        p.fillRect(20, 20, 8, 12, QColor("#162330"))
        p.fillRect(22, 22, 4, 4, QColor("#10B981"))
        p.fillRect(32, 20, 8, 12, QColor("#162330"))
        # Arms
        p.fillRect(44, 20, 4, 12, QColor("#1E2E3E"))
        p.fillRect(44, 29, 4, 3, QColor("#C69072"))
        p.fillRect(52, 20, 4, 12, QColor("#1E2E3E"))
        p.fillRect(36, 52, 4, 12, QColor("#1E2E3E"))
        p.fillRect(36, 61, 4, 3, QColor("#C69072"))
        p.fillRect(44, 52, 4, 12, QColor("#1E2E3E"))
        # Legs
        p.fillRect(4, 20, 4, 12, QColor("#1E293B"))
        p.fillRect(12, 20, 4, 12, QColor("#1E293B"))
        p.fillRect(20, 52, 4, 12, QColor("#1E293B"))
        p.fillRect(28, 52, 4, 12, QColor("#1E293B"))
        p.end()
        return img

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._accent = str(theme.get("accent", self._accent))
        self._bg_hex = str(theme.get("input_bg", "#0D1117"))
        self._border_hex = str(theme.get("border", "#1F2937"))
        self.update()

    def set_accent(self, accent: str) -> None:
        self._accent = accent
        self.update()

    def set_skin_image(self, img: QImage, variant: str = "classic") -> None:
        if not img.isNull():
            self._skin = img.convertToFormat(QImage.Format.Format_ARGB32)
        self._variant = "slim" if variant.lower() == "slim" else "classic"
        self.update()

    def set_variant(self, variant: str) -> None:
        self._variant = "slim" if variant.lower() == "slim" else "classic"
        self.update()

    def set_cape_image(self, img: Optional[QImage]) -> None:
        self._cape = img.convertToFormat(QImage.Format.Format_ARGB32) if (img and not img.isNull()) else None
        self.update()

    def set_show_back(self, back: bool) -> None:
        if self._show_back == back:
            return
        self._show_back = back
        self._anim.stop()
        self._anim.setStartValue(self._flip_t)
        self._anim.setEndValue(1.0 if back else 0.0)
        self._anim.start()

    def _on_flip(self, val: Any) -> None:
        self._flip_t = float(val)
        self.update()

    def _draw_part(self, p: QPainter, src: QRect, dst: QRect) -> None:
        scale = max(1, self._skin.width() // 64)
        s = QRect(src.x() * scale, src.y() * scale, src.width() * scale, src.height() * scale)
        if s.right() >= self._skin.width() or s.bottom() >= self._skin.height():
            return
        crop = self._skin.copy(s)
        scaled = crop.scaled(dst.width(), dst.height(), Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation)
        p.drawImage(dst.topLeft(), scaled)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect())

        # Rounded dark stage card using active theme
        path = QPainterPath()
        path.addRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 14.0, 14.0)
        p.fillPath(path, _hex_col(self._bg_hex))

        # Ambient studio light glow
        amb = QRadialGradient(QPointF(r.center().x(), r.center().y() * 0.92), max(r.width(), r.height()) * 0.56)
        amb.setColorAt(0.0, _hex_col(self._accent, 52))
        amb.setColorAt(0.55, _hex_col(self._accent, 14))
        amb.setColorAt(1.0, _hex_col(self._accent, 0))
        p.save()
        p.setClipPath(path)
        p.fillRect(r, amb)

        # Pedestal ellipse glow
        ped_y = r.bottom() - 36
        ped = QRadialGradient(QPointF(r.center().x(), ped_y), 76)
        ped.setColorAt(0.0, _hex_col(self._accent, 95))
        ped.setColorAt(1.0, _hex_col(self._accent, 0))
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(ped)
        p.drawEllipse(QPointF(r.center().x(), ped_y), 78, 14)

        # Pixel character geometry (total height = 32 skin px -> scale cleanly)
        px = max(5, min(9, int((self.height() - 78) / 32)))
        cx = int(r.center().x())
        top_y = int((self.height() - 32 * px) / 2) - 4

        # Subtle scale squash during flip transition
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

        # If facing front and cape equipped, draw subtle cape peeking behind shoulders/legs
        if not show_back_now and self._cape is not None:
            cape_tex = _extract_cape_rect(self._cape)
            if not cape_tex.isNull():
                cape_dst = QRect(cx - 5 * px, top_y + 9 * px, 10 * px, 16 * px)
                p.drawImage(
                    cape_dst.topLeft(),
                    cape_tex.scaled(cape_dst.width(), cape_dst.height(), Qt.AspectRatioMode.IgnoreAspectRatio, Qt.TransformationMode.FastTransformation),
                )

        if not show_back_now:
            # FRONT VIEW
            self._draw_part(p, QRect(8, 8, 8, 8), head_r)
            self._draw_part(p, QRect(40, 8, 8, 8), head_r)
            self._draw_part(p, QRect(20, 20, 8, 12), body_r)
            if is_modern:
                self._draw_part(p, QRect(20, 36, 8, 12), body_r)
            # Right arm (viewer left)
            self._draw_part(p, QRect(44, 20, arm_w, 12), l_arm_r)
            if is_modern:
                self._draw_part(p, QRect(44, 36, arm_w, 12), l_arm_r)
                self._draw_part(p, QRect(36, 52, arm_w, 12), r_arm_r)
                self._draw_part(p, QRect(52, 52, arm_w, 12), r_arm_r)
                self._draw_part(p, QRect(4, 20, 4, 12), l_leg_r)
                self._draw_part(p, QRect(4, 36, 4, 12), l_leg_r)
                self._draw_part(p, QRect(20, 52, 4, 12), r_leg_r)
                self._draw_part(p, QRect(4, 52, 4, 12), r_leg_r)
            else:
                self._draw_part(p, QRect(44, 20, arm_w, 12), r_arm_r)
                self._draw_part(p, QRect(4, 20, 4, 12), l_leg_r)
                self._draw_part(p, QRect(4, 20, 4, 12), r_leg_r)
        else:
            # BACK VIEW (Accurate 64x64 Minecraft UV coordinates!)
            self._draw_part(p, QRect(24, 8, 8, 8), head_r)
            self._draw_part(p, QRect(56, 8, 8, 8), head_r)
            self._draw_part(p, QRect(32, 20, 8, 12), body_r)
            if is_modern:
                self._draw_part(p, QRect(32, 36, 8, 12), body_r)
                # Viewer-left is player's LEFT ARM back (base x=40+arm_w, sleeve x=56+arm_w)
                self._draw_part(p, QRect(40 + arm_w, 52, arm_w, 12), l_arm_r)
                self._draw_part(p, QRect(56 + arm_w, 52, arm_w, 12), l_arm_r)
                # Viewer-right is player's RIGHT ARM back (base x=48+arm_w, sleeve x=48+arm_w)
                self._draw_part(p, QRect(48 + arm_w, 20, arm_w, 12), r_arm_r)
                self._draw_part(p, QRect(48 + arm_w, 36, arm_w, 12), r_arm_r)
                # Legs back
                self._draw_part(p, QRect(28, 52, 4, 12), l_leg_r)
                self._draw_part(p, QRect(12, 52, 4, 12), l_leg_r)
                self._draw_part(p, QRect(12, 20, 4, 12), r_leg_r)
                self._draw_part(p, QRect(12, 36, 4, 12), r_leg_r)
            else:
                self._draw_part(p, QRect(52, 20, arm_w, 12), l_arm_r)
                self._draw_part(p, QRect(52, 20, arm_w, 12), r_arm_r)
                self._draw_part(p, QRect(12, 20, 4, 12), l_leg_r)
                self._draw_part(p, QRect(12, 20, 4, 12), r_leg_r)

            # Cape rendered cleanly on character back!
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
        p.restore()

        p.setPen(QPen(_hex_col(self._border_hex, 210), 1.0))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), 14.0, 14.0)
        p.end()


# ---------------------------------------------------------------------------
# Main Wardrobe View (Skins & Capes Studio)
# ---------------------------------------------------------------------------

class WardrobeView(QWidget):
    toast_requested = pyqtSignal(str)
    account_refreshed = pyqtSignal(dict)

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
        self._workers: List[QThread] = []
        self._loaded_account_id: str = ""

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 18, 32, 22)
        root.setSpacing(14)

        hdr = QHBoxLayout()
        title_col = QVBoxLayout()
        title_col.setSpacing(2)
        self._title_lbl = QLabel("Wardrobe")
        self._title_lbl.setFont(_wfont(22, 800))
        self._sub_lbl = QLabel("Preview & change your Minecraft skin directly in LowCore, manage official Mojang capes, or equip custom LowCore capes.")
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

        # ---- Left Column: Character Stage ----
        left_card = QFrame()
        left_card.setObjectName("glassCard")
        left_card.setFixedWidth(310)
        ll = QVBoxLayout(left_card)
        ll.setContentsMargins(16, 16, 16, 16)
        ll.setSpacing(10)

        self.stage = SkinStageWidget(self._accent)
        ll.addWidget(self.stage, 1)

        # Front / Back + Classic / Slim controls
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
        self.btn_classic.clicked.connect(lambda: self._set_variant("classic"))
        self.btn_slim = QPushButton("Slim (Alex)")
        self.btn_slim.setObjectName("segBtn")
        self.btn_slim.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_slim.setFixedHeight(32)
        self.btn_slim.clicked.connect(lambda: self._set_variant("slim"))
        model_row.addWidget(self.btn_classic, 1)
        model_row.addWidget(self.btn_slim, 1)
        ll.addLayout(model_row)

        self.player_meta_lbl = QLabel("Not signed in")
        self.player_meta_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self.player_meta_lbl.setFont(_wfont(9, 600))
        ll.addWidget(self.player_meta_lbl)

        body.addWidget(left_card)

        # ---- Right Column: Skins & Capes Studio ----
        right_col = QVBoxLayout()
        right_col.setSpacing(12)

        sub_row = QHBoxLayout()
        sub_row.setSpacing(8)
        self.tab_skins_btn = QPushButton("Skins")
        self.tab_skins_btn.setObjectName("segBtnActive")
        self.tab_skins_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.tab_skins_btn.setFixedHeight(34)
        self.tab_skins_btn.clicked.connect(lambda: self._switch_sub(0))
        self.tab_capes_btn = QPushButton("Capes && Custom Capes")
        self.tab_capes_btn.setObjectName("segBtn")
        self.tab_capes_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.tab_capes_btn.setFixedHeight(34)
        self.tab_capes_btn.clicked.connect(lambda: self._switch_sub(1))
        sub_row.addWidget(self.tab_skins_btn)
        sub_row.addWidget(self.tab_capes_btn)
        sub_row.addStretch()

        self.status_lbl = QLabel("Ready")
        self.status_lbl.setFont(_wfont(9, 600))
        sub_row.addWidget(self.status_lbl)
        right_col.addLayout(sub_row)

        self.sub_stack = QStackedWidget()
        self.sub_stack.addWidget(self._build_skins_panel())
        self.sub_stack.addWidget(self._build_capes_panel())
        right_col.addWidget(self.sub_stack, 1)

        body.addLayout(right_col, 1)
        root.addLayout(body, 1)

        self.set_theme(self._theme)
        self._load_saved_custom_cape()
        self._reload_saved_skins_gallery()
        self._reload_cape_presets()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme.update(theme)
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
        self.setStyleSheet(
            f"QWidget#pageBg {{ background: transparent; }}"
            f"QFrame#glassCard {{ background: {t['card_bg']}; border: 1px solid {t['border']}; border-radius: 14px; }}"
            f"QFrame#subCard {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 11px; }}"
            f"QLabel {{ color: {t['text']}; background: transparent; }}"
            f"QLineEdit {{ background: {t['input_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 7px 12px; }}"
            f"QLineEdit:focus {{ border-color: {ac}; }}"
            f"QPushButton#accentBtn {{ background: {ac}; color: {ink}; border: none; border-radius: 9px; padding: 7px 15px; font-weight: 800; }}"
            f"QPushButton#accentBtn:hover {{ background: {ac_hov}; }}"
            f"QPushButton#secondaryBtn {{ background: {t['pill_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 7px 14px; font-weight: 700; }}"
            f"QPushButton#secondaryBtn:hover {{ background: {t['pill_hover']}; border-color: {_rgba_str(ac, 0.45)}; }}"
            f"QPushButton#segBtn {{ background: {t['pill_bg']}; color: {t['text_sub']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 6px 12px; font-weight: 600; }}"
            f"QPushButton#segBtn:hover {{ background: {t['pill_hover']}; color: {t['text']}; }}"
            f"QPushButton#segBtnActive {{ background: {_rgba_str(ac, 0.18)}; color: {ac}; border: 1px solid {_rgba_str(ac, 0.55)}; border-radius: 9px; padding: 6px 12px; font-weight: 800; }}"
        )
        self._reload_cape_presets()
        self._render_official_capes(self._official_capes)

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

    def _switch_sub(self, idx: int) -> None:
        self.sub_stack.setCurrentIndex(idx)
        self.tab_skins_btn.setObjectName("segBtnActive" if idx == 0 else "segBtn")
        self.tab_capes_btn.setObjectName("segBtnActive" if idx == 1 else "segBtn")
        self._repolish(self.tab_skins_btn, self.tab_capes_btn)
        if idx == 1:
            self._set_facing(True)

    @staticmethod
    def _repolish(*widgets: QWidget) -> None:
        for w in widgets:
            w.style().unpolish(w)
            w.style().polish(w)

    # ------------------------------------------------------------------ Skins Sub-Panel

    def _build_skins_panel(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 0, 0, 0)
        lay.setSpacing(12)

        # Direct Upload / Apply Card
        up_card = QFrame()
        up_card.setObjectName("glassCard")
        ul = QVBoxLayout(up_card)
        ul.setContentsMargins(16, 14, 16, 14)
        ul.setSpacing(10)

        uh = QLabel("Change Your Minecraft Skin Directly")
        uh.setFont(_wfont(11, 700))
        uh.setStyleSheet("color: #F8FAFC;")
        ul.addWidget(uh)

        u_row = QHBoxLayout()
        u_row.setSpacing(8)
        btn_pick = QPushButton("Upload .PNG Skin...")
        btn_pick.setObjectName("secondaryBtn")
        btn_pick.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_pick.clicked.connect(self._pick_local_skin)

        self.btn_apply_skin = QPushButton("Apply Skin to Minecraft Account")
        self.btn_apply_skin.setObjectName("accentBtn")
        self.btn_apply_skin.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_apply_skin.clicked.connect(self._apply_staged_skin)
        u_row.addWidget(btn_pick)
        u_row.addWidget(self.btn_apply_skin)
        u_row.addStretch()
        ul.addLayout(u_row)

        # Import by Username row
        imp_row = QHBoxLayout()
        imp_row.setSpacing(8)
        self.uname_in = QLineEdit()
        self.uname_in.setPlaceholderText("Import skin from any Minecraft username (e.g. Dream, Technoblade)...")
        self.uname_in.returnPressed.connect(self._lookup_username_skin)
        btn_fetch = QPushButton("Fetch Skin")
        btn_fetch.setObjectName("secondaryBtn")
        btn_fetch.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_fetch.clicked.connect(self._lookup_username_skin)
        imp_row.addWidget(self.uname_in, 1)
        imp_row.addWidget(btn_fetch)
        ul.addLayout(imp_row)
        lay.addWidget(up_card)

        # Saved Skins Library
        lib_hdr = QLabel("SAVED SKINS LIBRARY")
        lib_hdr.setFont(_wfont(8, 700))
        lib_hdr.setStyleSheet("color: #64748B;")
        lay.addWidget(lib_hdr)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setStyleSheet("background: transparent;")
        self.skins_host = QWidget()
        self.skins_host.setStyleSheet("background: transparent;")
        self.skins_grid = QGridLayout(self.skins_host)
        self.skins_grid.setContentsMargins(0, 0, 6, 0)
        self.skins_grid.setSpacing(10)
        scroll.setWidget(self.skins_host)
        lay.addWidget(scroll, 1)
        return w

    # ------------------------------------------------------------------ Capes Sub-Panel

    def _build_capes_panel(self) -> QWidget:
        w = QWidget()
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setStyleSheet("background: transparent;")

        inner = QWidget()
        inner.setStyleSheet("background: transparent;")
        lay = QVBoxLayout(inner)
        lay.setContentsMargins(0, 0, 8, 0)
        lay.setSpacing(14)

        # 1. Custom LowCore Capes (Works for Microsoft & Offline!)
        cust_card = QFrame()
        cust_card.setObjectName("glassCard")
        cl = QVBoxLayout(cust_card)
        cl.setContentsMargins(16, 14, 16, 14)
        cl.setSpacing(10)

        ch_row = QHBoxLayout()
        ch = QLabel("Custom LowCore Capes")
        ch.setFont(_wfont(11, 700))
        ch.setStyleSheet("color: #F8FAFC;")
        ch_row.addWidget(ch, 1)

        btn_up_cape = QPushButton("Upload Custom .PNG Cape...")
        btn_up_cape.setObjectName("accentBtn")
        btn_up_cape.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_up_cape.clicked.connect(self._upload_custom_cape)

        btn_clear_cape = QPushButton("Remove Custom Cape")
        btn_clear_cape.setObjectName("secondaryBtn")
        btn_clear_cape.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_clear_cape.clicked.connect(self._remove_custom_cape)

        ch_row.addWidget(btn_up_cape)
        ch_row.addWidget(btn_clear_cape)
        cl.addLayout(ch_row)

        csub = QLabel("Equip a custom .png cape (64×32 Minecraft cape or banner) — synced directly into your active LowCore instance config.")
        csub.setWordWrap(True)
        csub.setFont(_wfont(9, 500))
        csub.setStyleSheet("color: #94A3B8;")
        cl.addWidget(csub)

        self.preset_capes_grid = QGridLayout()
        self.preset_capes_grid.setSpacing(10)
        cl.addLayout(self.preset_capes_grid)
        lay.addWidget(cust_card)

        # 2. Official Minecraft Capes
        off_card = QFrame()
        off_card.setObjectName("glassCard")
        ol = QVBoxLayout(off_card)
        ol.setContentsMargins(16, 14, 16, 14)
        ol.setSpacing(10)

        oh_row = QHBoxLayout()
        oh = QLabel("Official Minecraft Capes (Mojang Account)")
        oh.setFont(_wfont(11, 700))
        oh.setStyleSheet("color: #F8FAFC;")
        oh_row.addWidget(oh, 1)

        btn_hide_off = QPushButton("Hide Official Cape")
        btn_hide_off.setObjectName("secondaryBtn")
        btn_hide_off.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_hide_off.clicked.connect(lambda: self._set_official_cape(None))
        oh_row.addWidget(btn_hide_off)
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

    # ------------------------------------------------------------------ Actions & Sync

    def refresh_profile(self, force: bool = False) -> None:
        acc = self._get_account()
        if not acc:
            self.player_meta_lbl.setText("Sign in via Settings → Accounts")
            self.status_lbl.setText("No active account")
            self._render_official_capes([])
            return

        aid = str(acc.get("id") or acc.get("name") or "")
        atype = "Microsoft" if acc.get("type") in ("ms", "microsoft") else "Offline"
        self.player_meta_lbl.setText(f"{acc.get('name', 'Player')}  ·  {atype}")
        if not force and aid == self._loaded_account_id:
            return
        self._loaded_account_id = aid
        self.status_lbl.setText("Syncing skin & capes from Mojang...")

        w = WardrobeProfileWorker(acc, self)
        w.loaded.connect(self._on_profile_loaded)
        w.failed.connect(lambda err: self.status_lbl.setText(f"Sync note: {err[:70]}"))
        w.finished.connect(w.deleteLater)
        self._workers.append(w)
        w.start()

    def _on_profile_loaded(self, data: dict) -> None:
        if data.get("refreshed_account"):
            self.account_refreshed.emit(data["refreshed_account"])
        variant = data.get("variant", "classic")
        self._set_variant(variant)
        sb = data.get("skin_bytes") or b""
        if sb:
            self._staged_skin_bytes = sb
            img = QImage.fromData(sb)
            if not img.isNull():
                self.stage.set_skin_image(img, variant)
        self._official_capes = list(data.get("capes") or [])
        self._official_cape_textures = dict(data.get("cape_textures") or {})
        self._render_official_capes(self._official_capes)
        # Only show Mojang cape if user hasn't equipped a custom LowCore cape
        if not self._cfg.data.get("custom_cape_path") and data.get("active_cape_bytes"):
            cimg = QImage.fromData(data["active_cape_bytes"])
            if not cimg.isNull():
                self.stage.set_cape_image(cimg)
        self.status_lbl.setText("Synced with Mojang")

    def _pick_local_skin(self) -> None:
        fp, _ = QFileDialog.getOpenFileName(self, "Choose Minecraft Skin (.PNG)", "", "PNG Skin (*.png)")
        if not fp:
            return
        img = QImage(fp)
        if img.isNull() or img.width() not in (64, 128) or img.height() not in (32, 64, 128):
            self.status_lbl.setText("Skin must be a valid 64×64 or 64×32 PNG file.")
            return
        with open(fp, "rb") as f:
            raw = f.read()
        self._staged_skin_bytes = raw
        self.stage.set_skin_image(img, self._variant)
        # Save into local Wardrobe Skins library
        base = os.path.basename(fp)
        dst = os.path.join(_wardrobe_dir(), "skins", base)
        try:
            shutil.copy2(fp, dst)
        except Exception:
            pass
        self._reload_saved_skins_gallery()
        self.status_lbl.setText(f"Loaded '{base}' — click Apply Skin to update Minecraft!")

    def _apply_staged_skin(self) -> None:
        if not self._staged_skin_bytes:
            self.status_lbl.setText("Upload or select a skin first.")
            return
        acc = self._get_account()
        if not acc or acc.get("type") not in ("ms", "microsoft"):
            # Save locally for offline preview & notify user cleanly
            dst = os.path.join(_wardrobe_dir(), "active_offline_skin.png")
            with open(dst, "wb") as f:
                f.write(self._staged_skin_bytes)
            self._cfg.data["offline_skin_path"] = dst
            self._save_cfg()
            self.status_lbl.setText("Saved local skin (Microsoft account required for Mojang servers).")
            self.toast_requested.emit("Skin saved locally for preview!")
            return

        self.btn_apply_skin.setEnabled(False)
        self.status_lbl.setText("Uploading skin to Mojang...")
        w = WardrobeSkinUploadWorker(acc, self._staged_skin_bytes, self._variant, self)
        w.done.connect(self._on_skin_uploaded)
        w.failed.connect(self._on_skin_upload_err)
        w.finished.connect(w.deleteLater)
        self._workers.append(w)
        w.start()

    def _on_skin_uploaded(self, res: dict) -> None:
        self.btn_apply_skin.setEnabled(True)
        if res.get("refreshed_account"):
            self.account_refreshed.emit(res["refreshed_account"])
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
        w.finished.connect(w.deleteLater)
        self._workers.append(w)
        w.start()

    def _on_username_skin_found(self, real_name: str, raw: bytes, variant: str) -> None:
        img = QImage.fromData(raw)
        if img.isNull():
            return
        self._staged_skin_bytes = raw
        self._set_variant(variant)
        self.stage.set_skin_image(img, variant)
        dst = os.path.join(_wardrobe_dir(), "skins", f"{real_name}.png")
        with open(dst, "wb") as f:
            f.write(raw)
        self._reload_saved_skins_gallery()
        self.status_lbl.setText(f"Imported '{real_name}' — click Apply Skin to equip!")
        self.toast_requested.emit(f"Imported skin for {real_name}")

    def _reload_saved_skins_gallery(self) -> None:
        while self.skins_grid.count():
            it = self.skins_grid.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        skins_dir = os.path.join(_wardrobe_dir(), "skins")
        files = sorted(f for f in os.listdir(skins_dir) if f.lower().endswith(".png")) if os.path.isdir(skins_dir) else []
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
            lbl.setStyleSheet("color: #F1F5F9;")
            tl.addWidget(lbl, 1)

            btn_use = QPushButton("Preview")
            btn_use.setObjectName("secondaryBtn")
            btn_use.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_use.clicked.connect(lambda _c=False, path=fp: self._preview_saved_skin(path))
            tl.addWidget(btn_use)
            self.skins_grid.addWidget(tile, idx // 2, idx % 2)

    def _preview_saved_skin(self, fp: str) -> None:
        try:
            with open(fp, "rb") as f:
                raw = f.read()
            img = QImage.fromData(raw)
            if not img.isNull():
                self._staged_skin_bytes = raw
                self.stage.set_skin_image(img, self._variant)
                self.status_lbl.setText(f"Previewing {os.path.basename(fp)} — click Apply Skin to equip.")
        except Exception:
            pass

    # ------------------------------------------------------------------ Capes Actions

    def _reload_cape_presets(self) -> None:
        while self.preset_capes_grid.count():
            it = self.preset_capes_grid.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        t = self._theme
        presets = ensure_default_cape_presets()
        # Also include any user-uploaded custom .png capes in wardrobe/capes/
        capes_dir = os.path.join(_wardrobe_dir(), "capes")
        if os.path.isdir(capes_dir):
            for fn in sorted(os.listdir(capes_dir)):
                if fn.lower().endswith(".png") and not fn.startswith("preset_"):
                    presets.append({
                        "id": fn,
                        "label": os.path.splitext(fn)[0].replace("custom_", "Custom "),
                        "path": os.path.join(capes_dir, fn),
                        "accent": self._accent,
                    })

        active_custom = str(self._cfg.data.get("custom_cape_path") or "")
        for idx, pr in enumerate(presets):
            card = QFrame()
            is_sel = os.path.abspath(pr["path"]) == os.path.abspath(active_custom) if active_custom else False
            card.setStyleSheet(
                f"background: {t['input_bg']}; border: 1.5px solid {pr['accent'] if is_sel else t['border']}; border-radius: 11px;"
            )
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
            sl = QLabel("Active" if is_sel else "LowCore Cape")
            sl.setFont(_wfont(8, 500))
            sl.setStyleSheet(f"color: {pr['accent'] if is_sel else t['text_sub']}; border: none; background: transparent;")
            col.addWidget(nl)
            col.addWidget(sl)
            cl.addLayout(col, 1)

            btn = QPushButton("Equipped" if is_sel else "Equip")
            btn.setObjectName("segBtnActive" if is_sel else "secondaryBtn")
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setFixedHeight(32)
            btn.clicked.connect(lambda _c=False, path=pr["path"], name=pr["label"]: self._equip_custom_cape(path, name))
            cl.addWidget(btn)
            self.preset_capes_grid.addWidget(card, idx // 2, idx % 2)

    def _upload_custom_cape(self) -> None:
        fp, _ = QFileDialog.getOpenFileName(self, "Choose Custom Cape (.PNG)", "", "PNG Image (*.png)")
        if not fp:
            return
        img = QImage(fp)
        if img.isNull():
            self.status_lbl.setText("Invalid PNG cape image.")
            return
        dst = os.path.join(_wardrobe_dir(), "capes", f"custom_{int(time.time())}.png")
        shutil.copy2(fp, dst)
        self._equip_custom_cape(dst, os.path.splitext(os.path.basename(fp))[0])

    def _equip_custom_cape(self, cape_path: str, label: str) -> None:
        img = QImage(cape_path)
        if img.isNull():
            return
        self.stage.set_cape_image(img)
        self._set_facing(True)

        global_active = os.path.join(_wardrobe_dir(), "custom_cape.png")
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
            cfg_dir = os.path.join(inst_path, "config")
            os.makedirs(cfg_dir, exist_ok=True)
            try:
                shutil.copy2(cape_path, os.path.join(cfg_dir, "lowcore_cape.png"))
                cosmetics_file = os.path.join(cfg_dir, "lowcore_cosmetics.json")
                data = {}
                if os.path.isfile(cosmetics_file):
                    with open(cosmetics_file, "r", encoding="utf-8") as f:
                        data = json.load(f)
                data["custom_cape_enabled"] = True
                data["custom_cape_file"] = "lowcore_cape.png"
                data["custom_cape_label"] = label
                with open(cosmetics_file, "w", encoding="utf-8") as f:
                    json.dump(data, f, indent=2)
            except Exception:
                pass

        self._reload_cape_presets()
        self.status_lbl.setText(f"Equipped custom cape '{label}' & synced to instance!")
        self.toast_requested.emit(f"Custom cape '{label}' equipped!")

    def _remove_custom_cape(self) -> None:
        self._cfg.data["custom_cape_path"] = ""
        self._cfg.data["custom_cape_enabled"] = False
        self._save_cfg()
        self.stage.set_cape_image(None)
        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        if inst_path:
            cp = os.path.join(inst_path, "config", "lowcore_cape.png")
            if os.path.isfile(cp):
                try:
                    os.remove(cp)
                except Exception:
                    pass
        self._reload_cape_presets()
        self.status_lbl.setText("Custom cape removed.")
        self.toast_requested.emit("Custom cape removed.")

    def _load_saved_custom_cape(self) -> None:
        cp = str(self._cfg.data.get("custom_cape_path") or "")
        if cp and os.path.isfile(cp):
            img = QImage(cp)
            if not img.isNull():
                self.stage.set_cape_image(img)

    def _preview_official_cape_bytes(self, cid: str, alias: str) -> None:
        raw = self._official_cape_textures.get(cid)
        if raw:
            img = QImage.fromData(raw)
            if not img.isNull():
                self.stage.set_cape_image(img)
                self._set_facing(True)
                self.status_lbl.setText(f"Previewing official cape: {alias}")

    def _render_official_capes(self, capes: List[dict]) -> None:
        while self.official_capes_box.count():
            it = self.official_capes_box.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        t = self._theme
        if not capes:
            msg = QLabel("No unlocked Mojang capes found for the active account (or using an Offline profile).")
            msg.setWordWrap(True)
            msg.setStyleSheet(f"color: {t['text_sub']}; font-size: 12px;")
            self.official_capes_box.addWidget(msg)
            return

        for cape in capes:
            cid = str(cape.get("id", ""))
            alias = str(cape.get("alias", "Official Cape"))
            is_act = cape.get("state") == "ACTIVE"
            row = QFrame()
            row.setStyleSheet(
                f"background: {t['input_bg']}; border: 1.5px solid {self._accent if is_act else t['border']}; border-radius: 11px;"
            )
            rl = QHBoxLayout(row)
            rl.setContentsMargins(12, 8, 12, 8)
            rl.setSpacing(12)

            # Real Official Mojang Cape Preview Thumbnail!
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
                btn_prev = QPushButton("Preview")
                btn_prev.setObjectName("secondaryBtn")
                btn_prev.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_prev.setFixedHeight(32)
                btn_prev.clicked.connect(lambda _c=False, c_id=cid, al=alias: self._preview_official_cape_bytes(c_id, al))
                rl.addWidget(btn_prev)

            btn = QPushButton("Equipped" if is_act else "Equip")
            btn.setObjectName("segBtnActive" if is_act else "accentBtn")
            btn.setEnabled(not is_act)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setFixedHeight(32)
            btn.clicked.connect(lambda _c=False, c_id=cid, al=alias: (self._preview_official_cape_bytes(c_id, al), self._set_official_cape(c_id)))
            rl.addWidget(btn)
            self.official_capes_box.addWidget(row)

    def _set_official_cape(self, cape_id: Optional[str]) -> None:
        acc = self._get_account()
        if not acc or acc.get("type") not in ("ms", "microsoft"):
            self.status_lbl.setText("Microsoft account required to manage official Mojang capes.")
            return
        self.status_lbl.setText("Updating official Mojang cape...")
        w = WardrobeCapeActionWorker(acc, cape_id, self)
        w.done.connect(self._on_official_cape_done)
        w.failed.connect(lambda err: self.status_lbl.setText(err))
        w.finished.connect(w.deleteLater)
        self._workers.append(w)
        w.start()

    def _on_official_cape_done(self, msg: str, refreshed: Any) -> None:
        if isinstance(refreshed, dict):
            self.account_refreshed.emit(refreshed)
        self._cfg.data["custom_cape_path"] = ""
        self._save_cfg()
        self.status_lbl.setText(msg)
        self.toast_requested.emit(msg)
        self.refresh_profile(force=True)

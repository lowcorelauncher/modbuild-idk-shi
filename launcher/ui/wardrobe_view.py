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
import time
from typing import Any, Callable, Dict, List, Optional, Tuple

import requests
from PyQt6.QtCore import (
    QEasingCurve,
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
        meta = {
            "variant": str(data.get("variant") or "classic").lower(),
            "capes": capes,
            "cached_at": time.time(),
        }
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
                _save_disk_wardrobe_cache(acct, result)
                return result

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
    if result.get("skin_bytes"):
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
        self._cape = img.convertToFormat(QImage.Format.Format_ARGB32) if (img and not img.isNull()) else None
        self._crop_cache.clear()
        self.update()

    def _get_cached_crop(self, tex_src: QImage, su: int, sv: int, sw: int, sh: int, uv_scale: int) -> Optional[QImage]:
        key = (id(tex_src), su * uv_scale, sv * uv_scale, sw * uv_scale, sh * uv_scale)
        crop = self._crop_cache.get(key)
        if crop is not None:
            return crop
        srect = QRect(key[1], key[2], key[3], key[4])
        if srect.right() >= tex_src.width() or srect.bottom() >= tex_src.height() or sw <= 0 or sh <= 0:
            return None
        crop = tex_src.copy(srect)
        if len(self._crop_cache) > 128:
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
            xform = QTransform()
            if QTransform.quadToQuad(src_poly, dst_poly, xform):
                p.save()
                p.setTransform(xform, True)
                p.drawImage(0, 0, crop)
                if shade < 0.99:
                    dark_a = int(min(95, (1.0 - shade) * 230))
                    if dark_a > 2:
                        p.setCompositionMode(QPainter.CompositionMode.CompositionMode_SourceAtop)
                        p.fillRect(0, 0, crop.width(), crop.height(), QColor(0, 0, 0, dark_a))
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
        # Immediately hydrate from disk cache if already cached!
        self._hydrate_from_disk_cache()
        self.apply_language()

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
        self.uname_in.setPlaceholderText("Import skin from any Minecraft username (e.g. Dream, Technoblade)...")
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

        # 2. Official Minecraft Capes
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
        self._sub_lbl.setText(_wt("ui_wardrobe_sub", "Preview your character in 3D or 2D, upload skins directly to Minecraft, and equip official Mojang capes."))
        self.btn_refresh.setText(_bt(_wt("ui_sync_mojang", "Sync from Mojang")))
        self.btn_front.setText(_bt(_wt("ui_front", "Front")))
        self.btn_back.setText(_bt(_wt("ui_back_cape", "Back (Cape)")))
        self.btn_classic.setText(_bt(_wt("ui_classic_steve", "Classic (Steve)")))
        self.btn_slim.setText(_bt(_wt("ui_slim_alex", "Slim (Alex)")))
        self._studio_hdr.setText(_wt("ui_studio_hdr", "Skins & Capes Studio"))
        self._skin_card_hdr.setText(_wt("ui_change_skin_hdr", "Change Your Minecraft Skin Directly"))
        self._btn_pick_skin.setText(_bt(_wt("ui_upload_skin", "Upload .PNG Skin...")))
        self.btn_apply_skin.setText(_bt(_wt("ui_apply_skin", "Apply Skin to Minecraft Account")))
        self.uname_in.setPlaceholderText(_wt("ui_fetch_skin_ph", "Import skin from any Minecraft username (e.g. Dream, Technoblade)..."))
        self._btn_fetch_skin.setText(_bt(_wt("ui_fetch_skin", "Fetch Skin")))
        self._saved_skins_hdr.setText(_wt("ui_saved_skins_hdr", "SAVED SKINS LIBRARY"))
        self._off_capes_hdr.setText(_wt("ui_official_capes_hdr", "Official Minecraft Capes (Mojang Account)"))
        self._btn_hide_off.setText(_bt(_wt("ui_hide_official_cape", "Hide Official Cape")))
        self._reload_saved_skins_gallery(force=True)
        self._render_official_capes(self._official_capes)
        self.stage.update()

    # ------------------------------------------------------------------ Instant Disk Cache & Sync

    def _hydrate_from_disk_cache(self) -> bool:
        acc = self._get_account()
        cached = _load_disk_wardrobe_cache(acc)
        if not cached:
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
            self._staged_skin_bytes = sb
            img = QImage.fromData(sb)
            if not img.isNull():
                self.stage.set_skin_image(img, variant)
        if data.get("capes") is not None:
            self._official_capes = list(data.get("capes") or [])
            self._official_cape_textures = dict(data.get("cape_textures") or {})
            self._render_official_capes(self._official_capes)
        if data.get("active_cape_bytes"):
            cimg = QImage.fromData(data["active_cape_bytes"])
            if not cimg.isNull():
                self.stage.set_cape_image(cimg)
        else:
            self.stage.set_cape_image(None)
        if not is_cache:
            self.stage.set_loading(False)
            self.status_lbl.setText("Synced with Mojang")
        self._emit_character_visuals()

    def refresh_profile(self, force: bool = False) -> None:
        acc = self._get_account()
        if not acc:
            self.player_meta_lbl.setText("Sign in via Settings → Accounts")
            self.status_lbl.setText("No active account")
            self.stage.set_loading(False)
            self._render_official_capes([])
            return

        aid = str(acc.get("id") or acc.get("name") or "")
        atype = _wt("ui_microsoft", "Microsoft") if acc.get("type") in ("ms", "microsoft") else _wt("ui_cracked", "Cracked")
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
        self.status_lbl.setText("Syncing with Mojang..." if not had_cache else "Refreshing in background...")

        w = WardrobeProfileWorker(acc, self)
        w.loaded.connect(lambda d: self._apply_profile_payload(d, is_cache=False))
        w.failed.connect(lambda err: (self.stage.set_loading(False), self.status_lbl.setText(f"Sync note: {err[:70]}")))
        self._track_worker(w)
        w.start()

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
        self._emit_character_visuals()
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
        self._track_worker(w)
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
        self._track_worker(w)
        w.start()

    def _on_username_skin_found(self, real_name: str, raw: bytes, variant: str) -> None:
        img = QImage.fromData(raw)
        if img.isNull():
            return
        self._staged_skin_bytes = raw
        self._set_variant(variant)
        self.stage.set_skin_image(img, variant)
        self._emit_character_visuals()
        dst = os.path.join(_wardrobe_dir(), "skins", f"{real_name}.png")
        with open(dst, "wb") as f:
            f.write(raw)
        self._reload_saved_skins_gallery()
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
                self.skins_grid.addWidget(tile, idx // 2, idx % 2)
        finally:
            self.skins_host.setUpdatesEnabled(True)

    def _preview_saved_skin(self, fp: str) -> None:
        try:
            with open(fp, "rb") as f:
                raw = f.read()
            img = QImage.fromData(raw)
            if not img.isNull():
                self._staged_skin_bytes = raw
                self.stage.set_skin_image(img, self._variant)
                self._emit_character_visuals()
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
            sl = QLabel("Active" if is_sel else "LowCore Cape")
            sl.setFont(_wfont(8, 500))
            sl.setStyleSheet(f"color: {pr['accent'] if is_sel else t['text_sub']}; border: none; background: transparent;")
            col.addWidget(nl)
            col.addWidget(sl)
            cl.addLayout(col, 1)

            btn = AnimatedEquipButton(is_equipped=is_sel, theme=t, accent_override=pr["accent"])
            if not is_sel:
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
        self._emit_character_visuals()
        self.status_lbl.setText(f"Equipped custom cape '{label}' & synced to instance!")
        self.toast_requested.emit(f"Custom cape '{label}' equipped!")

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
        # Preserve and restore the user's official Mojang cape instead of wiping it!
        official_img = self._get_active_official_cape_image()
        self.stage.set_cape_image(official_img)
        self._emit_character_visuals()
        inst = self._get_instance()
        inst_path = inst.get("path", "") if isinstance(inst, dict) else ""
        if inst_path:
            cfg_dir = os.path.join(inst_path, "config")
            cp = os.path.join(cfg_dir, "lowcore_cape.png")
            if os.path.isfile(cp):
                try:
                    os.remove(cp)
                except Exception:
                    pass
            cosmetics_file = os.path.join(cfg_dir, "lowcore_cosmetics.json")
            if os.path.isfile(cosmetics_file):
                try:
                    with open(cosmetics_file, "r", encoding="utf-8") as f:
                        data = json.load(f)
                    data["custom_cape_enabled"] = False
                    with open(cosmetics_file, "w", encoding="utf-8") as f:
                        json.dump(data, f, indent=2)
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
        if cp and os.path.isfile(cp):
            img = QImage(cp)
            if not img.isNull():
                self.stage.set_cape_image(img)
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

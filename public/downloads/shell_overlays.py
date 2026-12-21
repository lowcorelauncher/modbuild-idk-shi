"""
futurestic city say gex
"""

from __future__ import annotations

import ctypes
from functools import lru_cache
import math
import os
import random
import sys
import time
from typing import Any, Callable, Dict, List, Optional, Tuple

from PyQt6.QtCore import (
    QEasingCurve,
    QEvent,
    QParallelAnimationGroup,
    QPoint,
    QPointF,
    QPropertyAnimation,
    QRect,
    QRectF,
    QSize,
    Qt,
    QTimer,
    QVariantAnimation,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QColor,
    QCursor,
    QFont,
    QFontMetrics,
    QIcon,
    QLinearGradient,
    QMouseEvent,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
    QRadialGradient,
    QRegion,
)
from PyQt6.QtWidgets import (
    QApplication,
    QCheckBox,
    QDialog,
    QFileDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPlainTextEdit,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QStackedWidget,
    QVBoxLayout,
    QWidget,
)


@lru_cache(maxsize=64)
def _sfont(pt: int, wt: int = 500) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Arial", "Noto Sans"])
    f.setStyleHint(QFont.StyleHint.SansSerif)
    f.setPointSize(pt)
    f.setWeight(QFont.Weight(wt))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    return f


def _col(hex_str: str, alpha: int = 255) -> QColor:
    c = QColor(hex_str)
    if not c.isValid():
        c = QColor("#10B981")
    c.setAlpha(max(0, min(255, alpha)))
    return c


def _rgba(hex_str: str, alpha_f: float) -> str:
    c = _col(hex_str)
    return f"rgba({c.red()}, {c.green()}, {c.blue()}, {alpha_f:.3f})"


def _ink(hex_str: str) -> str:
    c = _col(hex_str)
    return "#06110E" if (0.299 * c.red() + 0.587 * c.green() + 0.114 * c.blue()) >= 148 else "#F8FAFC"


def _default_theme() -> Dict[str, Any]:
    return {
        "bg": "#121316",
        "card_bg": "#1A1B20",
        "border": "#282A30",
        "text": "#FFFFFF",
        "text_sub": "#8A909E",
        "accent": "#E85A52",
        "accent_hover": "#D14A43",
        "pill_bg": "#22242B",
        "pill_hover": "#2B2E37",
        "input_bg": "#141518",
        "dropdown_popup_bg": "#1A1B20",
        "item_hover": "#262833",
        "accent_text": "#FFFFFF",
        "is_light": False,
    }


def _merge_theme(theme: Optional[Dict[str, Any]], accent_override: str = "") -> Dict[str, Any]:
    out = _default_theme()
    if isinstance(theme, dict):
        out.update(theme)
    if accent_override:
        out["accent"] = accent_override
    if "accent_text" not in out or not out["accent_text"]:
        out["accent_text"] = _ink(out["accent"])
    return out


# ---------------------------------------------------------------------------
# Rounded Frameless Main Window Shell
# ---------------------------------------------------------------------------

class ShellBorderOverlay(QWidget):
    """Ultra-lightweight anti-aliased rounded outline (with zero-lag dirty-region RGB border mode)."""

    def __init__(self, parent: QWidget):
        super().__init__(parent)
        self._radius = 16
        self._border_col = QColor(255, 255, 255, 28)
        self._rgb_stops: List[str] = []
        self._rgb_phase: float = 0.0
        self._border_region = QRegion()
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_NoSystemBackground, True)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setEnabled(False)

    def _rebuild_border_region(self) -> None:
        w, h = self.width(), self.height()
        if w <= 0 or h <= 0:
            self._border_region = QRegion()
            return
        t = 12
        reg = QRegion(0, 0, w, t)
        reg = reg.united(QRegion(0, max(0, h - t), w, t))
        reg = reg.united(QRegion(0, 0, t, h))
        reg = reg.united(QRegion(max(0, w - t), 0, t, h))
        self._border_region = reg

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self._rebuild_border_region()

    def set_radius(self, r: int) -> None:
        self._radius = max(0, int(r))
        self.update()

    def set_border_color(self, hex_str: str) -> None:
        c = _col(hex_str, 165)
        self._border_col = c
        self.update()

    def set_rgb_stops(self, stops: Optional[List[str]]) -> None:
        self._rgb_stops = list(stops) if stops else []
        self.update()

    def set_rgb_phase(self, phase: float) -> None:
        self._rgb_phase = float(phase) % 1.0
        if self._rgb_stops:
            if not self._border_region.isEmpty():
                # Repaint ONLY the thin 12px perimeter strip — skips >96% of window pixels!
                self.update(self._border_region)
            else:
                self.update()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        rad = float(self._radius)

        if self._rgb_stops:
            r = QRectF(self.rect()).adjusted(1.2, 1.2, -1.2, -1.2)
            # Fast rotating linear gradient across the window perimeter (10x cheaper than dual QConicalGradient)
            ang = self._rgb_phase * math.tau
            cx, cy = r.center().x(), r.center().y()
            dx = math.cos(ang) * r.width() * 0.55
            dy = math.sin(ang) * r.height() * 0.55
            grad = QLinearGradient(QPointF(cx - dx, cy - dy), QPointF(cx + dx, cy + dy))
            n = len(self._rgb_stops)
            if n == 1:
                c0 = _col(self._rgb_stops[0], 235)
                grad.setColorAt(0.0, c0)
                grad.setColorAt(1.0, c0)
            else:
                for i, hx in enumerate(self._rgb_stops):
                    grad.setColorAt(i / float(n - 1), _col(hx, 235))

            p.setBrush(Qt.BrushStyle.NoBrush)
            p.setPen(QPen(grad, 2.2))
            if rad > 0:
                p.drawRoundedRect(r, rad, rad)
            else:
                p.drawRect(r)
            p.end()
            return

        if self._radius <= 0:
            p.end()
            return
        r = QRectF(self.rect()).adjusted(0.75, 0.75, -0.75, -0.75)
        p.setPen(QPen(self._border_col, 1.25))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawRoundedRect(r, rad, rad)
        p.end()


class ChristmasLightsOverlay(QWidget):
    """Click-through draped holiday string lights across the top edge of the launcher shell."""

    _BULB_HEX = ("#EF4444", "#FBBF24", "#22C55E", "#38BDF8", "#F472B6")

    def __init__(self, parent: QWidget):
        super().__init__(parent)
        self._radius: int = 16
        self._enabled: bool = False
        self._window_live: bool = True
        self._phase: float = 0.0
        self._band_h: int = 17
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_NoSystemBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setEnabled(False)
        self._timer = QTimer(self)
        self._timer.setInterval(180)
        self._timer.timeout.connect(self._on_tick)
        if parent is not None:
            parent.installEventFilter(self)
        self.hide()

    def eventFilter(self, watched: Any, event: Any) -> bool:
        try:
            if watched is self.parentWidget() and event.type() in (
                QEvent.Type.Resize,
                QEvent.Type.Show,
                QEvent.Type.LayoutRequest,
            ):
                if self._enabled or self.isVisible():
                    self.sync_bounds()
        except Exception:
            pass
        return False

    def _sync_timer(self) -> None:
        want = bool(self._enabled and self._window_live and self.isVisible())
        if want:
            if not self._timer.isActive():
                self._timer.start()
        else:
            if self._timer.isActive():
                self._timer.stop()

    def _on_tick(self) -> None:
        if not (self._enabled and self._window_live and self.isVisible()):
            self._timer.stop()
            return
        self._phase = (self._phase + 0.19) % math.tau
        self.update()

    def set_radius(self, r: int) -> None:
        self._radius = max(0, int(r))
        if self.isVisible():
            self.update()

    def set_active(self, enabled: bool, window_live: Optional[bool] = None) -> None:
        self._enabled = bool(enabled)
        if window_live is not None:
            self._window_live = bool(window_live)
        if self._enabled:
            self.sync_bounds()
            self.show()
            self.raise_()
            QTimer.singleShot(0, self.sync_bounds)
        else:
            self.hide()
        self._sync_timer()

    def set_window_active(self, window_live: bool) -> None:
        self._window_live = bool(window_live)
        self._sync_timer()
        if self._enabled and self._window_live and self.isVisible():
            self.sync_bounds()
            self.update()

    def sync_bounds(self) -> None:
        par = self.parentWidget()
        if par is None:
            return
        w = max(0, par.width())
        h = min(self._band_h, max(0, par.height()))
        if self.x() != 0 or self.y() != 0 or self.width() != w or self.height() != h:
            self.setGeometry(0, 0, w, h)
        self.raise_()

    def showEvent(self, event) -> None:
        super().showEvent(event)
        self.sync_bounds()
        QTimer.singleShot(0, self.sync_bounds)
        self._sync_timer()

    def hideEvent(self, event) -> None:
        super().hideEvent(event)
        self._sync_timer()

    def paintEvent(self, event) -> None:
        if not self._enabled:
            return
        w = float(self.width())
        h = float(self.height())
        if w < 120.0 or h <= 0.0:
            return

        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        if self._radius > 0:
            clip_path = QPainterPath()
            clip_path.addRoundedRect(QRectF(0.0, 0.0, w, max(h + self._radius, 64.0)), float(self._radius), float(self._radius))
            p.setClipPath(clip_path)

        # Leave room on the far right for min/max/close window controls
        usable_w = max(80.0, w - 116.0)
        start_x = 14.0
        span = usable_w - start_x
        swags = max(4, int(span // 115))
        swag_w = span / float(swags)

        wire_path = QPainterPath()
        wire_path.moveTo(start_x, 2.0)
        bulbs: List[Tuple[float, float, int]] = []
        idx = 0
        for s in range(swags):
            x0 = start_x + s * swag_w
            x1 = x0 + swag_w
            xm = (x0 + x1) * 0.5
            sag_y = 9.5 if (s % 2 == 0) else 7.5
            wire_path.quadTo(xm, sag_y, x1, 2.0)
            for t_pos in (0.28, 0.52, 0.76):
                mt = 1.0 - t_pos
                bx = (mt * mt * x0) + (2.0 * mt * t_pos * xm) + (t_pos * t_pos * x1)
                by = (mt * mt * 1.8) + (2.0 * mt * t_pos * sag_y) + (t_pos * t_pos * 2.0)
                bulbs.append((bx, by, idx))
                idx += 1

        p.setBrush(Qt.BrushStyle.NoBrush)
        p.setPen(QPen(QColor(22, 54, 34, 210), 1.5, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
        p.drawPath(wire_path)

        p.setPen(Qt.PenStyle.NoPen)
        for bx, by, bi in bulbs:
            hx = self._BULB_HEX[bi % len(self._BULB_HEX)]
            c = QColor(hx)
            pulse = 0.62 + 0.38 * math.sin(self._phase + bi * 1.15)
            glow_r = 5.5 + 2.2 * pulse
            g = QRadialGradient(QPointF(bx, by + 3.4), glow_r)
            g.setColorAt(0.0, QColor(c.red(), c.green(), c.blue(), int(155 * pulse)))
            g.setColorAt(0.50, QColor(c.red(), c.green(), c.blue(), int(55 * pulse)))
            g.setColorAt(1.0, QColor(c.red(), c.green(), c.blue(), 0))
            p.fillRect(QRectF(bx - glow_r, by + 4.2 - glow_r, glow_r * 2.0, glow_r * 2.0), g)

            # Socket cap
            p.setBrush(QColor(26, 36, 30, 235))
            p.drawRoundedRect(QRectF(bx - 1.5, by - 0.6, 3.0, 2.4), 0.7, 0.7)

            # Glowing bulb
            bc = QColor(
                min(255, int(c.red() * (0.78 + 0.22 * pulse) + 32 * pulse)),
                min(255, int(c.green() * (0.78 + 0.22 * pulse) + 28 * pulse)),
                min(255, int(c.blue() * (0.78 + 0.22 * pulse) + 24 * pulse)),
                245,
            )
            p.setBrush(bc)
            p.drawEllipse(QRectF(bx - 2.3, by + 1.5, 4.6, 5.8))

            # Crisp warm core highlight
            p.setBrush(QColor(255, 255, 255, int(195 * pulse)))
            p.drawEllipse(QRectF(bx - 0.9, by + 2.4, 1.8, 2.1))

        p.end()



class RoundedShellFrame(QWidget):
    """Paints the rounded frameless shell + ultra-light pre-baked ambient & flowing RGB aurora lighting across ALL tabs."""

    def __init__(self, parent: Optional[QWidget] = None, translucent: bool = True):
        super().__init__(parent)
        self._translucent = bool(translucent)
        self._radius = 16 if self._translucent else 0
        self._bg = QColor("#090C10")
        self._accent_hex = "#E85A52"
        self._companion_hex = "#B91C1C"
        self._is_light = False
        self._ambient_pm: Optional[QPixmap] = None
        self._rgb_stops: List[str] = []
        self._rgb_bg_frames: List[QPixmap] = []
        self._rgb_frame_idx: int = 0
        self._theme_sig: Optional[Tuple[str, str, str, bool]] = None
        self._border_overlay = ShellBorderOverlay(self)
        self.set_translucent(self._translucent)

    def set_translucent(self, enabled: bool) -> None:
        self._translucent = bool(enabled)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, self._translucent)
        self.setAutoFillBackground(not self._translucent)
        if not self._translucent:
            self._radius = 0
            self._border_overlay.set_radius(0)
        self.update()

    def _rebuild_ambient_pm(self) -> None:
        """Pre-bakes ambient theme blooms into a tiny 160x90 pixmap (~57 KB RAM, 0.05ms smooth stretch!)."""
        w, h = 160, 90
        pm = QPixmap(w, h)
        pm.fill(self._bg)
        p = QPainter(pm)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        a_top = 42 if self._is_light else 56
        a_bot = 36 if self._is_light else 48
        a_mid = 22 if self._is_light else 30

        g1 = QRadialGradient(QPointF(w * 0.14, h * 0.14), w * 0.62)
        g1.setColorAt(0.0, _col(self._accent_hex, a_top))
        g1.setColorAt(0.55, _col(self._accent_hex, int(a_top * 0.32)))
        g1.setColorAt(1.0, _col(self._accent_hex, 0))
        p.fillRect(0, 0, w, h, g1)

        g2 = QRadialGradient(QPointF(w * 0.88, h * 0.86), w * 0.64)
        g2.setColorAt(0.0, _col(self._companion_hex, a_bot))
        g2.setColorAt(0.55, _col(self._companion_hex, int(a_bot * 0.30)))
        g2.setColorAt(1.0, _col(self._companion_hex, 0))
        p.fillRect(0, 0, w, h, g2)

        g3 = QRadialGradient(QPointF(w * 0.52, h * 0.06), w * 0.48)
        g3.setColorAt(0.0, _col(self._accent_hex, a_mid))
        g3.setColorAt(1.0, _col(self._accent_hex, 0))
        p.fillRect(0, 0, w, h, g3)
        p.end()
        self._ambient_pm = pm

    @staticmethod
    def _sample_stops(stops: List[str], t: float) -> QColor:
        n = len(stops)
        if n == 0:
            return QColor("#E85A52")
        if n == 1:
            return _col(stops[0])
        u = (t % 1.0) * n
        i0 = int(u) % n
        i1 = (i0 + 1) % n
        f = u - int(u)
        c0 = _col(stops[i0])
        c1 = _col(stops[i1])
        return QColor(
            int(c0.red() + (c1.red() - c0.red()) * f),
            int(c0.green() + (c1.green() - c0.green()) * f),
            int(c0.blue() + (c1.blue() - c0.blue()) * f),
        )

    def _rebuild_rgb_bg_frames(self) -> None:
        """Pre-bakes 8 tiny 120x68 flowing RGB aurora frames (~260 KB total RAM, <0.10ms draw per tick!)."""
        self._rgb_bg_frames.clear()
        if not self._rgb_stops:
            return
        w, h = 120, 68
        n_frames = 8
        wash_a = 58 if self._is_light else 84
        orb1_a = 108 if self._is_light else 156
        orb2_a = 98 if self._is_light else 142
        orb3_a = 80 if self._is_light else 118

        for idx in range(n_frames):
            phase = idx / float(n_frames)
            ang = phase * math.tau
            pm = QPixmap(w, h)
            pm.fill(self._bg)
            p = QPainter(pm)
            p.setRenderHint(QPainter.RenderHint.Antialiasing, True)

            # 1. Full-canvas rotating multi-stop RGB diagonal wash
            cx, cy = w * 0.5, h * 0.5
            dx = math.cos(ang) * w * 0.62
            dy = math.sin(ang) * h * 0.62
            lg = QLinearGradient(QPointF(cx - dx, cy - dy), QPointF(cx + dx, cy + dy))
            for k in range(5):
                c = self._sample_stops(self._rgb_stops, phase + k * 0.22)
                c.setAlpha(wash_a)
                lg.setColorAt(k / 4.0, c)
            p.fillRect(0, 0, w, h, lg)

            # 2. Orbiting glowing RGB aurora orbs for rich depth & movement
            c1 = self._sample_stops(self._rgb_stops, phase)
            c2 = self._sample_stops(self._rgb_stops, phase + 0.34)
            c3 = self._sample_stops(self._rgb_stops, phase + 0.68)

            o1x = w * (0.24 + 0.16 * math.cos(ang))
            o1y = h * (0.24 + 0.16 * math.sin(ang))
            g1 = QRadialGradient(QPointF(o1x, o1y), w * 0.66)
            g1.setColorAt(0.0, QColor(c1.red(), c1.green(), c1.blue(), orb1_a))
            g1.setColorAt(0.55, QColor(c1.red(), c1.green(), c1.blue(), int(orb1_a * 0.34)))
            g1.setColorAt(1.0, QColor(c1.red(), c1.green(), c1.blue(), 0))
            p.fillRect(0, 0, w, h, g1)

            o2x = w * (0.78 - 0.16 * math.cos(ang + 0.8))
            o2y = h * (0.76 - 0.16 * math.sin(ang + 0.8))
            g2 = QRadialGradient(QPointF(o2x, o2y), w * 0.68)
            g2.setColorAt(0.0, QColor(c2.red(), c2.green(), c2.blue(), orb2_a))
            g2.setColorAt(0.55, QColor(c2.red(), c2.green(), c2.blue(), int(orb2_a * 0.32)))
            g2.setColorAt(1.0, QColor(c2.red(), c2.green(), c2.blue(), 0))
            p.fillRect(0, 0, w, h, g2)

            o3x = w * (0.54 + 0.22 * math.sin(ang))
            o3y = h * (0.14 + 0.14 * math.cos(ang))
            g3 = QRadialGradient(QPointF(o3x, o3y), w * 0.56)
            g3.setColorAt(0.0, QColor(c3.red(), c3.green(), c3.blue(), orb3_a))
            g3.setColorAt(0.55, QColor(c3.red(), c3.green(), c3.blue(), int(orb3_a * 0.28)))
            g3.setColorAt(1.0, QColor(c3.red(), c3.green(), c3.blue(), 0))
            p.fillRect(0, 0, w, h, g3)

            p.end()
            self._rgb_bg_frames.append(pm)

    def set_radius(self, radius: int) -> None:
        new_r = max(0, int(radius)) if self._translucent else 0
        if new_r == self._radius:
            return
        self._radius = new_r
        self._border_overlay.set_radius(self._radius)
        self.update()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        t = _merge_theme(theme)
        bg_hex = str(t["bg"])
        acc_hex = str(t.get("accent", "#E85A52"))
        comp_hex = str(t.get("companion") or t.get("accent_hover") or acc_hex)
        is_light = bool(t.get("is_light", False))
        sig = (bg_hex, acc_hex, comp_hex, is_light)
        self._border_overlay.set_border_color(t["border"])
        if sig == self._theme_sig and self._ambient_pm is not None:
            return
        self._theme_sig = sig
        self._bg = _col(bg_hex)
        self._accent_hex = acc_hex
        self._companion_hex = comp_hex
        self._is_light = is_light
        self._rebuild_ambient_pm()
        if self._rgb_stops:
            self._rebuild_rgb_bg_frames()
        self.update()

    def set_rgb_stops(self, stops: Optional[List[str]]) -> None:
        new_stops = list(stops) if stops else []
        changed = (new_stops != self._rgb_stops)
        self._rgb_stops = new_stops
        self._border_overlay.set_rgb_stops(stops)
        self._border_overlay.raise_()
        if changed:
            self._rgb_frame_idx = 0
            self._rebuild_rgb_bg_frames()
            self.update()

    def set_rgb_phase(self, phase: float) -> None:
        self._border_overlay.set_rgb_phase(phase)
        if self._rgb_bg_frames:
            new_idx = int(round((float(phase) % 1.0) * len(self._rgb_bg_frames))) % len(self._rgb_bg_frames)
            if new_idx != self._rgb_frame_idx:
                self._rgb_frame_idx = new_idx
                self.update()

    def set_bg(self, color: str) -> None:
        self._bg = _col(color)
        self._rebuild_ambient_pm()
        if self._rgb_stops:
            self._rebuild_rgb_bg_frames()
        self.update()

    def showEvent(self, event) -> None:
        super().showEvent(event)
        self._border_overlay.setGeometry(self.rect())
        self._border_overlay.raise_()

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self._border_overlay.setGeometry(self.rect())

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        r = QRectF(self.rect())
        if not self._translucent:
            p.fillRect(r, self._bg)
        path = QPainterPath()
        if self._translucent and self._radius > 0:
            path.addRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), float(self._radius), float(self._radius))
        else:
            path.addRect(r)
        p.setClipPath(path)
        if self._rgb_bg_frames:
            frame = self._rgb_bg_frames[self._rgb_frame_idx % len(self._rgb_bg_frames)]
            p.drawPixmap(r, frame, QRectF(frame.rect()))
        else:
            if self._ambient_pm is None:
                self._rebuild_ambient_pm()
            if self._ambient_pm is not None:
                p.drawPixmap(r, self._ambient_pm, QRectF(self._ambient_pm.rect()))
            else:
                p.fillPath(path, self._bg)
        p.end()


# ---------------------------------------------------------------------------
# Smooth Animated Stacked Widget (Silky 190ms Vertical Glide)
# ---------------------------------------------------------------------------

class SmoothAnimatedStack(QStackedWidget):
    """Zero-jank stacked container (instant switch avoids full-window translucent compositing spikes)."""

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._slide_anim: Optional[QPropertyAnimation] = None

    def setCurrentIndex(self, index: int, animate: bool = True) -> None:  # type: ignore[override]
        if index < 0 or index >= self.count():
            return
        if index == self.currentIndex():
            return
        super().setCurrentIndex(index)
        w = self.currentWidget()
        if w is not None and w.pos() != QPoint(0, 0):
            w.move(0, 0)

    def switch_to(self, index: int, animate: bool = True) -> None:
        self.setCurrentIndex(index, animate=animate)


# ---------------------------------------------------------------------------
# Sleek Animated Dropdown (Replaces Native QComboBox Everywhere)
# ---------------------------------------------------------------------------

_ACTIVE_DROPDOWN_POPUPS: List["_AnimatedDropdownPopup"] = []


def has_active_dropdown_popup() -> bool:
    for p in list(_ACTIVE_DROPDOWN_POPUPS):
        try:
            if p is not None and p.isVisible():
                return True
        except Exception:
            pass
    return False


def release_stuck_mouse_state(owner_win: Any = None, release_win32_capture: bool = False) -> None:
    """Release any leftover mouse grab, override cursor, or resize drag without hijacking normal clicks."""
    try:
        grabber = QWidget.mouseGrabber()
        if grabber is not None:
            grabber.releaseMouse()
    except Exception:
        pass
    try:
        while QApplication.overrideCursor() is not None:
            QApplication.restoreOverrideCursor()
    except Exception:
        pass
    if release_win32_capture and sys.platform == "win32":
        try:
            ctypes.windll.user32.ReleaseCapture()
        except Exception:
            pass
    for p in list(_ACTIVE_DROPDOWN_POPUPS):
        try:
            if p is None or not p.isVisible():
                p._remove_global_filter()
        except Exception:
            pass
    if owner_win is not None and hasattr(owner_win, "_cancel_window_resize_drag"):
        try:
            owner_win._cancel_window_resize_drag()
        except Exception:
            pass


class _AnimatedDropdownPopup(QFrame):
    """Frameless rounded translucent dropdown popup with smooth slide-down expansion."""

    item_selected = pyqtSignal(int)
    closed = pyqtSignal()

    def __init__(self, theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(
            parent,
            Qt.WindowType.Tool
            | Qt.WindowType.FramelessWindowHint
            | Qt.WindowType.NoDropShadowWindowHint
            | Qt.WindowType.WindowDoesNotAcceptFocus,
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_ShowWithoutActivating, True)
        self._owner = parent
        self._theme = _merge_theme(theme)
        self._open_anim: Optional[Any] = None
        self._buttons: List[QPushButton] = []
        self._filter_installed = False
        self._closed_emitted = False
        self._cleaned_up = False
        self._closed_via_pick = False

        root = QVBoxLayout(self)
        root.setContentsMargins(6, 6, 6, 6)
        root.setSpacing(0)

        self._scroll = QScrollArea()
        self._scroll.setWidgetResizable(True)
        self._scroll.setFrameShape(QFrame.Shape.NoFrame)
        self._scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self._scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self._scroll.viewport().setAutoFillBackground(False)

        self._inner = QWidget()
        self._inner.setObjectName("dropdownInner")
        self._inner.setStyleSheet("QWidget#dropdownInner { background: transparent; }")
        self._lay = QVBoxLayout(self._inner)
        self._lay.setContentsMargins(2, 2, 2, 2)
        self._lay.setSpacing(2)
        self._scroll.setWidget(self._inner)
        root.addWidget(self._scroll)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(1.5, 1.5, -1.5, -1.5)
        bg = _col(self._theme["dropdown_popup_bg"], 250)
        bd = _col(self._theme["border"], 220)
        p.setBrush(bg)
        p.setPen(QPen(bd, 1.2))
        p.drawRoundedRect(r, 11.0, 11.0)
        p.end()

    def populate(
        self,
        items: List[Tuple[str, Any, Optional[QPixmap]]],
        current_idx: int,
        theme: Dict[str, Any],
    ) -> int:
        self._theme = _merge_theme(theme)
        t = self._theme
        while self._lay.count():
            it = self._lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()
        self._buttons.clear()

        ac = t["accent"]
        text_col = t["text"]
        hover_col = t["item_hover"]
        row_h = 34
        for idx, (label, _data, pix) in enumerate(items):
            safe_lbl = str(label).replace("&", "&&")
            btn = QPushButton(safe_lbl)
            btn.setFocusPolicy(Qt.FocusPolicy.NoFocus)
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setFixedHeight(row_h)
            btn.setFont(_sfont(9, 700 if idx == current_idx else 500))
            if pix is not None and not pix.isNull():
                btn.setIcon(QIcon(pix))
                btn.setIconSize(QSize(18, 18))
            if idx == current_idx:
                btn.setStyleSheet(
                    f"QPushButton {{ background: {_rgba(ac, 0.18)}; color: {ac}; "
                    f"border: 1px solid {_rgba(ac, 0.42)}; border-radius: 8px; "
                    f"padding: 0 12px; text-align: left; }}"
                    f"QPushButton:hover {{ background: {_rgba(ac, 0.24)}; }}"
                )
            else:
                btn.setStyleSheet(
                    f"QPushButton {{ background: transparent; color: {text_col}; "
                    f"border: 1px solid transparent; border-radius: 8px; "
                    f"padding: 0 12px; text-align: left; }}"
                    f"QPushButton:hover {{ background: {hover_col}; color: {text_col}; }}"
                )
            btn.clicked.connect(lambda _c=False, i=idx: self._pick(i))
            self._lay.addWidget(btn)
            self._buttons.append(btn)

        # Style scrollbar nicely inside popup
        self._scroll.verticalScrollBar().setStyleSheet(
            f"QScrollBar:vertical {{ background: transparent; width: 6px; margin: 2px 0; }}"
            f"QScrollBar::handle:vertical {{ background: {_rgba(t['text_sub'], 0.35)}; border-radius: 3px; min-height: 24px; }}"
            f"QScrollBar::add-line:vertical, QScrollBar::sub-line:vertical {{ height: 0; }}"
        )

        visible_rows = min(max(1, len(items)), 8)
        target_h = visible_rows * (row_h + 2) + 16
        return target_h

    def _install_global_filter(self) -> None:
        if self._filter_installed:
            return
        app = QApplication.instance()
        if app is not None:
            app.installEventFilter(self)
            self._filter_installed = True
        if self not in _ACTIVE_DROPDOWN_POPUPS:
            _ACTIVE_DROPDOWN_POPUPS.append(self)

    def _remove_global_filter(self) -> None:
        if self in _ACTIVE_DROPDOWN_POPUPS:
            try:
                _ACTIVE_DROPDOWN_POPUPS.remove(self)
            except ValueError:
                pass
        if self._filter_installed:
            app = QApplication.instance()
            if app is not None:
                try:
                    app.removeEventFilter(self)
                except Exception:
                    pass
            self._filter_installed = False

    def _pick(self, idx: int) -> None:
        # Close popup and release any mouse grab BEFORE invoking callbacks that may switch tabs/views.
        # Mark _closed_via_pick so owner delays deleteLater() until after item_selected emits.
        self._closed_via_pick = True
        self._cleanup_popup_state()
        self.close()

        def _deliver(pop_ref=self, i=idx) -> None:
            try:
                pop_ref.item_selected.emit(i)
            except RuntimeError:
                pass

        QTimer.singleShot(0, _deliver)

    def _clear_host_resize_drag(self) -> None:
        try:
            owner_win = self._owner.window() if self._owner is not None else None
            if owner_win is not None and hasattr(owner_win, "_cancel_window_resize_drag"):
                owner_win._cancel_window_resize_drag()
        except Exception:
            pass

    @staticmethod
    def _resolve_target_cursor_shape(widget: Any) -> Qt.CursorShape:
        cur = widget
        depth = 0
        while cur is not None and depth < 8:
            try:
                shape = cur.cursor().shape()
                if shape != Qt.CursorShape.ArrowCursor:
                    return shape
                if isinstance(cur, QLineEdit):
                    return Qt.CursorShape.IBeamCursor
                if isinstance(cur, QPushButton):
                    return Qt.CursorShape.PointingHandCursor
            except Exception:
                pass
            try:
                cur = cur.parentWidget()
            except Exception:
                break
            depth += 1
        return Qt.CursorShape.ArrowCursor

    @classmethod
    def _restore_cursor_after_popup(cls, owner_win: Any = None) -> None:
        try:
            if QApplication.activePopupWidget() is not None or has_active_dropdown_popup():
                return
            try:
                while QApplication.overrideCursor() is not None:
                    QApplication.restoreOverrideCursor()
            except Exception:
                pass
            if owner_win is not None and hasattr(owner_win, "_refresh_cursor_after_popup"):
                owner_win._refresh_cursor_after_popup()
            elif owner_win is not None:
                try:
                    owner_win.setCursor(Qt.CursorShape.ArrowCursor)
                except Exception:
                    pass
            # Only force Win32 IDC_ARROW when cursor is NOT over an interactive child;
            # never call SetCursor(IDC_HAND) or overwrite owner_win's base cursor with Hand.
            if sys.platform == "win32":
                try:
                    hovered = QApplication.widgetAt(QCursor.pos())
                    target_shape = cls._resolve_target_cursor_shape(hovered)
                    if target_shape == Qt.CursorShape.ArrowCursor:
                        user32 = ctypes.windll.user32
                        hcur = user32.LoadCursorW(0, 32512)  # IDC_ARROW
                        if hcur:
                            user32.SetCursor(hcur)
                except Exception:
                    pass
        except Exception:
            pass

    def _cleanup_popup_state(self) -> None:
        self._remove_global_filter()
        if getattr(self, "_cleaned_up", False):
            return
        self._cleaned_up = True
        if self._open_anim is not None:
            try:
                self._open_anim.stop()
            except Exception:
                pass
            self._open_anim = None
        # Only release a mouse grab if it belongs to this popup so clicking another button isn't disrupted.
        try:
            grabber = QWidget.mouseGrabber()
            if grabber is not None and (grabber is self or self.isAncestorOf(grabber)):
                grabber.releaseMouse()
        except Exception:
            pass
        for b in self._buttons:
            try:
                b.setDown(False)
                b.unsetCursor()
            except Exception:
                pass
        try:
            self.unsetCursor()
        except Exception:
            pass
        if self._owner is not None:
            try:
                self._owner._last_close_ts = time.monotonic()
                if hasattr(self._owner, "setDown"):
                    self._owner.setDown(False)
                if hasattr(self._owner, "_pressed"):
                    self._owner._pressed = False
                if hasattr(self._owner, "_is_pressed"):
                    self._owner._is_pressed = False
                inside = self._owner.rect().contains(self._owner.mapFromGlobal(QCursor.pos()))
                if not inside and hasattr(self._owner, "_hover"):
                    if hasattr(self._owner, "_hover_anim"):
                        self._owner._hover_anim.stop()
                    self._owner._hover = 0.0
                if not inside and hasattr(self._owner, "_hover_val"):
                    if hasattr(self._owner, "_hover_anim"):
                        self._owner._hover_anim.stop()
                    self._owner._hover_val = 0.0
                self._owner.update()
            except Exception:
                pass
        self._clear_host_resize_drag()
        owner_win = None
        try:
            owner_win = self._owner.window() if self._owner is not None else None
        except Exception:
            owner_win = None
        self._restore_cursor_after_popup(owner_win)
        QTimer.singleShot(0, lambda ow=owner_win: self._restore_cursor_after_popup(ow))

    def open_animated(self, anchor_global: QPoint, width: int, target_h: int) -> None:
        self._closed_emitted = False
        self._cleaned_up = False
        self._closed_via_pick = False
        self._clear_host_resize_drag()
        screen = QApplication.screenAt(anchor_global) or QApplication.primaryScreen()
        avail = screen.availableGeometry() if screen else QRect(0, 0, 1920, 1080)
        w = max(140, width)
        h = min(target_h, max(120, avail.height() - 60))
        x = max(avail.left() + 8, min(anchor_global.x(), avail.right() - w - 8))
        y = anchor_global.y() + 4
        if y + h > avail.bottom() - 8:
            y = max(avail.top() + 8, anchor_global.y() - h - 42)

        end_rect = QRect(x, y, w, h)
        start_h = max(24, int(h * 0.72))
        start_rect = QRect(x, y, w, start_h)
        self.setGeometry(start_rect)
        self.setWindowOpacity(0.0)
        self._install_global_filter()
        self.show()
        self.raise_()

        if self._open_anim is not None:
            try:
                self._open_anim.stop()
            except Exception:
                pass
        grp = QParallelAnimationGroup(self)
        geom_anim = QPropertyAnimation(self, b"geometry", grp)
        geom_anim.setDuration(135)
        geom_anim.setStartValue(start_rect)
        geom_anim.setEndValue(end_rect)
        geom_anim.setEasingCurve(QEasingCurve.Type.OutCubic)

        op_anim = QPropertyAnimation(self, b"windowOpacity", grp)
        op_anim.setDuration(135)
        op_anim.setStartValue(0.0)
        op_anim.setEndValue(1.0)
        op_anim.setEasingCurve(QEasingCurve.Type.OutCubic)

        grp.addAnimation(geom_anim)
        grp.addAnimation(op_anim)
        self._open_anim = grp
        grp.start()

    def eventFilter(self, watched: Any, event: Any) -> bool:
        try:
            if not self.isVisible():
                self._remove_global_filter()
                return False
            et = event.type()
            if et in (QEvent.Type.MouseButtonPress, QEvent.Type.NonClientAreaMouseButtonPress):
                gpos = QCursor.pos()
                if self.geometry().contains(gpos):
                    return False
                if isinstance(watched, QWidget) and (watched is self or self.isAncestorOf(watched)):
                    return False
                if self._owner is not None:
                    try:
                        owner_tl = self._owner.mapToGlobal(QPoint(0, 0))
                        owner_rect = QRect(owner_tl, self._owner.size())
                        if owner_rect.contains(gpos):
                            self._owner._suppress_reopen_until = time.monotonic() + 0.35
                        self._owner._last_close_ts = time.monotonic()
                    except Exception:
                        pass
                self.close()
                return False
            if et == QEvent.Type.KeyPress and event.key() == Qt.Key.Key_Escape:
                self.close()
                return True
            if et == QEvent.Type.ApplicationStateChange:
                if QApplication.applicationState() != Qt.ApplicationState.ApplicationActive:
                    self.close()
                return False
            if et in (QEvent.Type.Move, QEvent.Type.Resize, QEvent.Type.Hide):
                owner_win = self._owner.window() if self._owner is not None else None
                if owner_win is not None and watched is owner_win:
                    self.close()
        except Exception:
            pass
        return False

    def hideEvent(self, event) -> None:
        self._cleanup_popup_state()
        if not self._closed_emitted:
            self._closed_emitted = True
            self.closed.emit()
        super().hideEvent(event)

    def showEvent(self, event) -> None:
        self._clear_host_resize_drag()
        super().showEvent(event)

    def closeEvent(self, event) -> None:
        self._cleanup_popup_state()
        if not self._closed_emitted:
            self._closed_emitted = True
            self.closed.emit()
        super().closeEvent(event)


AnimatedDropdownPopup = _AnimatedDropdownPopup


class AnimatedDropdown(QPushButton):
    """Drop-in QComboBox replacement with rounded animated popup and full theme support."""

    currentIndexChanged = pyqtSignal(int)
    currentTextChanged = pyqtSignal(str)

    def __init__(self, theme: Optional[Dict[str, Any]] = None, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._theme = _merge_theme(theme)
        self._items: List[Tuple[str, Any, Optional[QPixmap]]] = []
        self._idx = -1
        self._hover = 0.0
        self._chevron = 0.0
        self._is_open = False
        self._popup: Optional[_AnimatedDropdownPopup] = None
        self._suppress_reopen_until = 0.0
        self._last_close_ts = 0.0

        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFixedHeight(38)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        self.setFont(_sfont(9, 600))

        self._hover_anim = QVariantAnimation(self)
        self._hover_anim.setDuration(140)
        self._hover_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._hover_anim.valueChanged.connect(self._on_hover)

        self._chev_anim = QVariantAnimation(self)
        self._chev_anim.setDuration(150)
        self._chev_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._chev_anim.valueChanged.connect(self._on_chev)

        self.clicked.connect(self._toggle_popup)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        self.update()

    def _on_hover(self, v: Any) -> None:
        self._hover = float(v)
        self.update()

    def _on_chev(self, v: Any) -> None:
        self._chevron = float(v)
        self.update()

    def enterEvent(self, event) -> None:
        self._hover_anim.stop()
        self._hover_anim.setStartValue(self._hover)
        self._hover_anim.setEndValue(1.0)
        self._hover_anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._hover_anim.stop()
        self._hover_anim.setStartValue(self._hover)
        self._hover_anim.setEndValue(0.0)
        self._hover_anim.start()
        super().leaveEvent(event)

    def clear(self) -> None:
        self._items.clear()
        self._idx = -1
        self.update()

    def addItem(self, text: str, userData: Any = None, icon: Optional[QPixmap] = None) -> None:
        self._items.append((str(text), userData if userData is not None else str(text), icon))
        if self._idx == -1:
            self._idx = 0
        self.update()

    def addItems(self, texts: List[str]) -> None:
        for t in texts:
            self.addItem(str(t), str(t))

    def count(self) -> int:
        return len(self._items)

    def currentIndex(self) -> int:
        return self._idx

    def currentText(self) -> str:
        if 0 <= self._idx < len(self._items):
            return self._items[self._idx][0]
        return ""

    def currentData(self) -> Any:
        if 0 <= self._idx < len(self._items):
            return self._items[self._idx][1]
        return None

    def itemText(self, idx: int) -> str:
        if 0 <= idx < len(self._items):
            return self._items[idx][0]
        return ""

    def itemData(self, idx: int) -> Any:
        if 0 <= idx < len(self._items):
            return self._items[idx][1]
        return None

    def findText(self, text: str) -> int:
        for i, (lbl, _, _) in enumerate(self._items):
            if lbl == text:
                return i
        return -1

    def findData(self, data: Any) -> int:
        for i, (_, d, _) in enumerate(self._items):
            if d == data:
                return i
        return -1

    def setCurrentIndex(self, index: int) -> None:
        if not (0 <= index < len(self._items)):
            return
        changed = (index != self._idx)
        self._idx = index
        self.update()
        if changed and not self.signalsBlocked():
            self.currentIndexChanged.emit(index)
            self.currentTextChanged.emit(self._items[index][0])

    def setCurrentText(self, text: str) -> None:
        idx = self.findText(text)
        if idx >= 0:
            self.setCurrentIndex(idx)

    def _animate_chevron(self, opened: bool) -> None:
        self._is_open = opened
        self._chev_anim.stop()
        self._chev_anim.setStartValue(self._chevron)
        self._chev_anim.setEndValue(1.0 if opened else 0.0)
        self._chev_anim.start()

    def _clear_host_resize_drag(self) -> None:
        try:
            win = self.window()
            if win is not None and hasattr(win, "_cancel_window_resize_drag"):
                win._cancel_window_resize_drag()
        except Exception:
            pass

    def _on_popup_item_picked(self, idx: int, pop: Optional[_AnimatedDropdownPopup]) -> None:
        try:
            self.setCurrentIndex(idx)
        finally:
            if pop is not None:
                try:
                    pop.deleteLater()
                except RuntimeError:
                    pass

    def _on_popup_closed(self) -> None:
        self._animate_chevron(False)
        self.setDown(False)
        pop = self._popup
        self._popup = None
        if pop is not None and not getattr(pop, "_closed_via_pick", False):
            try:
                pop.deleteLater()
            except Exception:
                pass
        try:
            if not self.rect().contains(self.mapFromGlobal(QCursor.pos())):
                self._hover_anim.stop()
                self._hover = 0.0
        except Exception:
            pass
        self.update()

    def mousePressEvent(self, event: QMouseEvent) -> None:
        self._clear_host_resize_drag()
        if event.button() == Qt.MouseButton.LeftButton:
            if self._popup is not None and self._popup.isVisible():
                self._suppress_reopen_until = time.monotonic() + 0.35
                self.setDown(False)
                self._popup.close()
                event.accept()
                return
            now = time.monotonic()
            if now < max(self._suppress_reopen_until, self._last_close_ts + 0.12):
                self._suppress_reopen_until = 0.0
                self.setDown(False)
                event.accept()
                return
        super().mousePressEvent(event)

    def mouseReleaseEvent(self, event: QMouseEvent) -> None:
        super().mouseReleaseEvent(event)
        self.setDown(False)

    def _toggle_popup(self) -> None:
        self._clear_host_resize_drag()
        if not self._items:
            return
        if self._popup is not None and self._popup.isVisible():
            self._suppress_reopen_until = time.monotonic() + 0.35
            self.setDown(False)
            self._popup.close()
            return
        now = time.monotonic()
        if now < max(self._suppress_reopen_until, self._last_close_ts + 0.12):
            self._suppress_reopen_until = 0.0
            self.setDown(False)
            return
        pop = _AnimatedDropdownPopup(self._theme, self)
        pop.item_selected.connect(lambda i, p=pop: self._on_popup_item_picked(i, p))
        pop.closed.connect(self._on_popup_closed)
        target_h = pop.populate(self._items, self._idx, self._theme)
        self._popup = pop
        self._animate_chevron(True)
        anchor = self.mapToGlobal(QPoint(0, self.height()))
        pop.open_animated(anchor, self.width(), target_h)

    def paintEvent(self, event) -> None:
        t = self._theme
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(0.8, 0.8, -0.8, -0.8)

        bg_base = _col(t["input_bg"], 240)
        bg_hov = _col(t["pill_hover"], 245)
        mix = max(self._hover, 1.0 if self._is_open else 0.0)
        bg = QColor(
            int(bg_base.red() + (bg_hov.red() - bg_base.red()) * mix * 0.45),
            int(bg_base.green() + (bg_hov.green() - bg_base.green()) * mix * 0.45),
            int(bg_base.blue() + (bg_hov.blue() - bg_base.blue()) * mix * 0.45),
            245,
        )
        bd = _col(t["accent"], 200) if self._is_open else (
            _col(t["accent"], 120) if self._hover > 0.25 else _col(t["border"], 210)
        )
        p.setBrush(bg)
        p.setPen(QPen(bd, 1.3 if self._is_open else 1.1))
        p.drawRoundedRect(r, 9.0, 9.0)

        # Text + optional icon
        left_x = 12
        if 0 <= self._idx < len(self._items):
            lbl, _d, pix = self._items[self._idx]
            if pix is not None and not pix.isNull():
                p.drawPixmap(left_x, (self.height() - 18) // 2, pix.scaled(18, 18, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation))
                left_x += 24
            p.setPen(_col(t["text"]))
            p.setFont(self.font())
            avail_w = max(24, self.width() - left_x - 32)
            elided = QFontMetrics(self.font()).elidedText(lbl, Qt.TextElideMode.ElideRight, avail_w)
            p.drawText(QRect(left_x, 0, avail_w, self.height()), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, elided)

        # Animated chevron on right
        cx = self.width() - 18.0
        cy = self.height() / 2.0
        p.save()
        p.translate(cx, cy)
        p.rotate(180.0 * self._chevron)
        chev_col = _col(t["accent"]) if self._is_open else _col(t["text_sub"])
        p.setPen(QPen(chev_col, 1.8, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
        p.drawLine(QPointF(-4.2, -2.0), QPointF(0.0, 2.2))
        p.drawLine(QPointF(0.0, 2.2), QPointF(4.2, -2.0))
        p.restore()
        p.end()


# ---------------------------------------------------------------------------
# Classic LowCore Sliding Pill Toggle Switch (Replaces Square QCheckBox)
# ---------------------------------------------------------------------------

class AnimatedToggleSwitch(QCheckBox):
    """Sleek pill toggle switch whose circular thumb slides smoothly left <-> right."""

    def __init__(
        self,
        text: str = "",
        theme: Optional[Dict[str, Any]] = None,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(text.replace("&&", "&"), parent)
        self._label = text.replace("&&", "&")
        self._theme = _merge_theme(theme)
        self._pos = 1.0 if self.isChecked() else 0.0
        self._hover = 0.0
        self._locked = False

        self._pos_anim = QVariantAnimation(self)
        self._pos_anim.setDuration(175)
        self._pos_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._pos_anim.valueChanged.connect(self._on_pos)

        self._hov_anim = QVariantAnimation(self)
        self._hov_anim.setDuration(130)
        self._hov_anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._hov_anim.valueChanged.connect(self._on_hov)

        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFont(_sfont(10, 600))
        self.setFixedHeight(30)
        self.toggled.connect(self._animate_toggle)

    def set_locked(self, locked: bool) -> None:
        val = bool(locked)
        if self._locked != val:
            self._locked = val
            self.updateGeometry()
            self.update()

    def setText(self, text: str) -> None:
        self._label = str(text).replace("&&", "&")
        super().setText(self._label)
        self.updateGeometry()
        self.update()

    def setChecked(self, checked: bool) -> None:
        super().setChecked(checked)
        self._pos_anim.stop()
        self._pos = 1.0 if checked else 0.0
        self.update()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        self.update()

    def sizeHint(self) -> QSize:
        fm = QFontMetrics(self.font())
        tw = fm.horizontalAdvance(self._label) if self._label else 0
        lock_pad = 22 if self._locked else 0
        return QSize(44 + (12 + tw + lock_pad if tw else lock_pad), 30)

    def hitButton(self, pos: QPoint) -> bool:
        return self.rect().contains(pos)

    def _on_pos(self, val: Any) -> None:
        self._pos = float(val)
        self.update()

    def _on_hov(self, val: Any) -> None:
        self._hover = float(val)
        self.update()

    def _animate_toggle(self, checked: bool) -> None:
        self._pos_anim.stop()
        self._pos_anim.setStartValue(self._pos)
        self._pos_anim.setEndValue(1.0 if checked else 0.0)
        self._pos_anim.start()

    def enterEvent(self, event) -> None:
        self._hov_anim.stop()
        self._hov_anim.setStartValue(self._hover)
        self._hov_anim.setEndValue(1.0)
        self._hov_anim.start()
        super().enterEvent(event)

    def leaveEvent(self, event) -> None:
        self._hov_anim.stop()
        self._hov_anim.setStartValue(self._hover)
        self._hov_anim.setEndValue(0.0)
        self._hov_anim.start()
        super().leaveEvent(event)

    def paintEvent(self, event) -> None:
        t = self._theme
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)

        tw, th = 42.0, 22.0
        ty = (self.height() - th) / 2.0
        track_r = QRectF(1.0, ty, tw, th)

        off_bg = _col(t["pill_bg"], 240)
        on_bg = _col(t["accent"], 255)
        r_c = int(off_bg.red() + (on_bg.red() - off_bg.red()) * self._pos)
        g_c = int(off_bg.green() + (on_bg.green() - off_bg.green()) * self._pos)
        b_c = int(off_bg.blue() + (on_bg.blue() - off_bg.blue()) * self._pos)

        # Subtle outer glow when ON or hovered
        if self._pos > 0.1 or self._hover > 0.1:
            glow_a = int(55 * self._pos + 28 * self._hover)
            p.setPen(QPen(_col(t["accent"], glow_a), 2.6))
            p.setBrush(Qt.BrushStyle.NoBrush)
            p.drawRoundedRect(track_r.adjusted(-0.5, -0.5, 0.5, 0.5), th / 2.0 + 0.5, th / 2.0 + 0.5)

        bd_col = _col(t["accent"], 210) if self._pos > 0.5 else (
            _col(t["accent"], 120) if self._hover > 0.3 else _col(t["border"], 230)
        )
        p.setBrush(QColor(r_c, g_c, b_c, 250))
        p.setPen(QPen(bd_col, 1.15))
        p.drawRoundedRect(track_r, th / 2.0, th / 2.0)

        # Circular sliding knob
        knob_d = 16.0
        kx = track_r.left() + 3.0 + (tw - knob_d - 6.0) * self._pos
        ky = track_r.top() + (th - knob_d) / 2.0
        knob_col = QColor("#FFFFFF") if self._pos > 0.35 else _col(t["text_sub"], 230)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(knob_col)
        p.drawEllipse(QRectF(kx, ky, knob_d, knob_d))

        # Crisp label text on right (+ amber lock glyph when locked)
        if self._label:
            p.setPen(_col(t["text_sub"] if self._locked else t["text"]))
            p.setFont(self.font())
            tx = tw + 12.0
            avail_w = max(0.0, self.width() - tx - (24.0 if self._locked else 4.0))
            fm = QFontMetrics(self.font())
            shown_txt = fm.elidedText(self._label, Qt.TextElideMode.ElideRight, int(avail_w))
            p.drawText(
                QRectF(tx, 0.0, avail_w, float(self.height())),
                Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft,
                shown_txt,
            )
            if self._locked:
                lx = tx + min(avail_w, float(fm.horizontalAdvance(shown_txt))) + 7.0
                ly = self.height() / 2.0
                lc = QColor("#F59E0B")
                p.setBrush(Qt.BrushStyle.NoBrush)
                p.setPen(QPen(lc, 1.5, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
                p.drawArc(QRectF(lx + 1.8, ly - 6.2, 6.4, 5.6), 0 * 16, 180 * 16)
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(lc)
                p.drawRoundedRect(QRectF(lx + 0.5, ly - 1.4, 9.0, 6.8), 1.6, 1.6)
        p.end()


# ---------------------------------------------------------------------------
# In-App Rounded Modal Overlay (Replaces ALL native popups & OS dialogs)
# ---------------------------------------------------------------------------

class InAppModalOverlay(QWidget):
    """Dimmed backdrop + animated 16px-rounded glass card inside the main window."""

    def __init__(self, parent: QWidget, icon_fn: Callable[[str, str, int], QPixmap]):
        super().__init__(parent)
        self._icon_fn = icon_fn
        self._theme = _default_theme()
        self._dim_alpha = 0.0
        self._card_offset = 16.0
        self._closing = False
        self._block_outside_dismiss = False
        self._dismiss_cb: Optional[Callable[[], None]] = None
        self._active_workers: List[Any] = []

        self._anim = QVariantAnimation(self)
        self._anim.setDuration(145)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self._anim.finished.connect(self._on_anim_done)
        self._cached_card_w = 0
        self._cached_card_h = 0

        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()

        self._card = QFrame(self)
        self._card.setObjectName("inAppModalCard")
        self._card_lay = QVBoxLayout(self._card)
        self._card_lay.setContentsMargins(24, 22, 24, 22)
        self._card_lay.setSpacing(14)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        self._apply_card_style()

    def set_accent(self, accent: str) -> None:
        self._theme["accent"] = accent
        self._theme["accent_text"] = _ink(accent)
        self._apply_card_style()

    def _apply_card_style(self) -> None:
        t = self._theme
        ac = t["accent"]
        ink = t["accent_text"]
        self._card.setStyleSheet(
            f"QFrame#inAppModalCard {{ background: {t['card_bg']}; border: 1px solid {t['border']}; border-radius: 16px; }}"
            f"QLabel {{ color: {t['text']}; background: transparent; }}"
            f"QLineEdit {{ background: {t['input_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 8px 12px; }}"
            f"QLineEdit:focus {{ border-color: {ac}; }}"
            f"QPushButton {{ background: {t['pill_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 8px 16px; font-weight: 600; }}"
            f"QPushButton:hover {{ background: {t['pill_hover']}; border-color: {_rgba(ac, 0.45)}; }}"
            f"QPushButton#modalPrimary {{ background: {ac}; color: {ink}; border: none; font-weight: 800; }}"
            f"QPushButton#modalPrimary:hover {{ background: {t['accent_hover']}; }}"
            f"QPushButton#modalDanger {{ background: rgba(239,68,68,0.16); color: #FCA5A5; border: 1px solid rgba(239,68,68,0.45); font-weight: 700; }}"
            f"QPushButton#modalDanger:hover {{ background: rgba(239,68,68,0.28); }}"
            f"QCheckBox {{ color: {t['text']}; spacing: 8px; background: transparent; }}"
            f"QCheckBox::indicator {{ width: 17px; height: 17px; border-radius: 5px; border: 1px solid {t['border']}; background: {t['input_bg']}; }}"
            f"QCheckBox::indicator:checked {{ background: {ac}; border-color: {ac}; }}"
        )

    def _clear_card(self) -> None:
        self._block_outside_dismiss = False
        while self._card_lay.count():
            it = self._card_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()
            elif it.layout():
                self._clear_sublayout(it.layout())

    def _clear_sublayout(self, lay) -> None:
        while lay.count():
            it = lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()
            elif it.layout():
                self._clear_sublayout(it.layout())

    def _position_card(self) -> None:
        if not self.parent():
            return
        self.setGeometry(self.parent().rect())
        w = min(self._card.maximumWidth(), max(self._card.minimumWidth(), self.width() - 96))
        self._card.setFixedWidth(w)
        self._card.adjustSize()
        ch = min(self.height() - 72, max(160, self._card.sizeHint().height()))
        self._card.setFixedHeight(ch)
        self._cached_card_w = w
        self._cached_card_h = ch
        self._move_card()

    def _move_card(self) -> None:
        w = self._cached_card_w or self._card.width()
        ch = self._cached_card_h or self._card.height()
        cx = (self.width() - w) // 2
        cy = int((self.height() - ch) // 2 + self._card_offset)
        self._card.move(cx, max(24, cy))

    def sync_bounds(self) -> None:
        if self.isVisible():
            self._position_card()

    def _on_anim(self, val: Any) -> None:
        v = float(val)
        self._dim_alpha = v * 0.62
        self._card_offset = (1.0 - v) * 14.0
        self._move_card()
        self.update()

    def _on_anim_done(self) -> None:
        if self._closing:
            self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
            self.setEnabled(False)
            self.hide()
            self._closing = False
            self._clear_card()

    def _present(self, min_w: int = 440, max_w: int = 560) -> None:
        self._closing = False
        self._apply_card_style()
        self._card.setMinimumWidth(min_w)
        self._card.setMaximumWidth(max_w)
        self._position_card()
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        self.setEnabled(True)
        self.show()
        self.raise_()
        self._anim.stop()
        self._anim.setStartValue(0.0)
        self._anim.setEndValue(1.0)
        self._anim.start()

    def dismiss(self) -> None:
        if not self.isVisible() or self._closing:
            self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
            self.setEnabled(False)
            self.hide()
            return
        self._closing = True
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        release_stuck_mouse_state(self.window(), release_win32_capture=False)
        self._anim.stop()
        cb = self._dismiss_cb
        self._dismiss_cb = None
        if cb:
            try:
                cb()
            except Exception:
                pass
        # If the callback re-opened a new modal, do NOT fade out or hide the new modal
        if not self._closing:
            return
        if self._dim_alpha <= 0.01:
            self.hide()
            self._closing = False
            self._clear_card()
            return
        self._anim.setStartValue(self._dim_alpha / 0.62)
        self._anim.setEndValue(0.0)
        self._anim.start()

    def mousePressEvent(self, event: QMouseEvent) -> None:
        if not self._block_outside_dismiss and not self._card.geometry().contains(event.pos()):
            self.dismiss()
        super().mousePressEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect())
        path = QPainterPath()
        rad = 0.0 if (self.window() and self.window().isMaximized()) else 16.0
        if rad > 0:
            path.addRoundedRect(r, rad, rad)
        else:
            path.addRect(r)
        p.fillPath(path, QColor(4, 6, 10, int(255 * self._dim_alpha)))
        p.end()

    # ---------- High-Level Rounded In-App Dialog Builders ----------

    def show_message(
        self,
        title: str,
        body: str,
        icon_kind: str = "shield",
        tone: str = "accent",
        buttons: Optional[List[Tuple[str, str, Optional[Callable[[], None]]]]] = None,
        width: Optional[int] = None,
    ) -> None:
        self._clear_card()
        self._dismiss_cb = None
        t = self._theme
        tone_col = {
            "accent": t["accent"],
            "warn": "#F59E0B",
            "danger": "#EF4444",
            "info": "#06B6D4",
        }.get(tone, t["accent"])

        hdr = QHBoxLayout()
        hdr.setSpacing(12)
        badge = QLabel()
        badge.setFixedSize(36, 36)
        badge.setAlignment(Qt.AlignmentFlag.AlignCenter)
        badge.setStyleSheet(
            f"background: {_rgba(tone_col, 0.16)}; border: 1px solid {_rgba(tone_col, 0.42)}; border-radius: 10px;"
        )
        badge.setPixmap(self._icon_fn(icon_kind, tone_col, 18))
        hdr.addWidget(badge)

        ttl = QLabel(title)
        ttl.setFont(_sfont(13, 800))
        ttl.setWordWrap(True)
        hdr.addWidget(ttl, 1)

        btn_x = QPushButton()
        btn_x.setFixedSize(28, 28)
        btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_x.setIcon(QIcon(self._icon_fn("win_close", t["text_sub"], 13)))
        btn_x.setStyleSheet("QPushButton { background: transparent; border: none; border-radius: 7px; padding: 0; } QPushButton:hover { background: rgba(255,255,255,0.08); }")
        btn_x.clicked.connect(self.dismiss)
        hdr.addWidget(btn_x)
        self._card_lay.addLayout(hdr)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setMaximumHeight(320)
        scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        scroll.viewport().setAutoFillBackground(False)
        body_lbl = QLabel(body)
        body_lbl.setFont(_sfont(10, 500))
        body_lbl.setWordWrap(True)
        body_lbl.setStyleSheet(f"color: {t['text']}; line-height: 1.45;")
        body_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        scroll.setWidget(body_lbl)
        self._card_lay.addWidget(scroll)

        btn_row = QHBoxLayout()
        btn_row.addStretch()
        if not buttons:
            buttons = [("Got it", "primary", None)]
        for text, role, cb in buttons:
            b = QPushButton(text.replace("&", "&&"))
            b.setCursor(Qt.CursorShape.PointingHandCursor)
            b.setFixedHeight(36)
            if role == "primary":
                b.setObjectName("modalPrimary")
            elif role == "danger":
                b.setObjectName("modalDanger")

            def _fire(_chk=False, fn=cb):
                self.dismiss()
                if fn:
                    QTimer.singleShot(10, fn)

            b.clicked.connect(_fire)
            btn_row.addWidget(b)
        self._card_lay.addLayout(btn_row)
        w_min = max(440, int(width)) if width else 460
        w_max = max(w_min, 580)
        self._present(min_w=w_min, max_w=w_max)

    def show_tos_dialog(
        self,
        disclaimer_text: str,
        tos_text: str,
        already_accepted: bool = False,
        require_acceptance: bool = True,
        tr_fn: Optional[Callable[[str, str], str]] = None,
        on_accept: Optional[Callable[[], None]] = None,
        on_decline: Optional[Callable[[], None]] = None,
    ) -> None:
        """Themed rounded Terms of Service + lowcore.jar disclaimer modal."""
        self._clear_card()
        self._dismiss_cb = None
        self._block_outside_dismiss = bool(require_acceptance)
        t = self._theme
        ac = t["accent"]

        def _tr(k: str, fb: str) -> str:
            if tr_fn is not None:
                try:
                    val = tr_fn(k, fb)
                    if val:
                        return val
                except Exception:
                    pass
            return fb

        hdr = QHBoxLayout()
        hdr.setSpacing(12)
        badge = QLabel()
        badge.setFixedSize(38, 38)
        badge.setAlignment(Qt.AlignmentFlag.AlignCenter)
        badge.setStyleSheet(
            f"background: {_rgba(ac, 0.16)}; border: 1px solid {_rgba(ac, 0.45)}; border-radius: 10px;"
        )
        badge.setPixmap(self._icon_fn("shield", ac, 19))
        hdr.addWidget(badge)

        ttl_col = QVBoxLayout()
        ttl_col.setSpacing(2)
        ttl = QLabel(_tr("tos_dialog_hdr", "LOWCORE CLIENT TERMS OF SERVICE & DISCLAIMER"))
        ttl.setFont(_sfont(12, 800))
        ttl.setWordWrap(True)
        ttl_col.addWidget(ttl)
        sub = QLabel(
            _tr(
                "tos_dialog_sub",
                "Please review the Terms of Service and lowcore.jar disclaimer below before launching Minecraft.",
            )
        )
        sub.setFont(_sfont(9, 500))
        sub.setWordWrap(True)
        sub.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        ttl_col.addWidget(sub)
        hdr.addLayout(ttl_col, 1)

        if not require_acceptance:
            btn_x = QPushButton()
            btn_x.setFixedSize(28, 28)
            btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_x.setIcon(QIcon(self._icon_fn("win_close", t["text_sub"], 13)))
            btn_x.setStyleSheet(
                "QPushButton { background: transparent; border: none; border-radius: 7px; padding: 0; } "
                "QPushButton:hover { background: rgba(255,255,255,0.08); }"
            )
            btn_x.clicked.connect(self.dismiss)
            hdr.addWidget(btn_x, 0, Qt.AlignmentFlag.AlignTop)
        self._card_lay.addLayout(hdr)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        scroll.setMinimumHeight(250)
        scroll.setMaximumHeight(340)
        scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        scroll.viewport().setAutoFillBackground(False)

        body = QWidget()
        body.setObjectName("tosModalBody")
        body.setStyleSheet("QWidget#tosModalBody { background: transparent; }")
        bl = QVBoxLayout(body)
        bl.setContentsMargins(0, 0, 6, 0)
        bl.setSpacing(10)

        disc_card = QFrame()
        disc_card.setObjectName("tosDiscCard")
        disc_card.setStyleSheet(
            f"QFrame#tosDiscCard {{ background: {_rgba(ac, 0.11)}; border: 1px solid {_rgba(ac, 0.48)}; border-radius: 11px; }}"
        )
        dl = QVBoxLayout(disc_card)
        dl.setContentsMargins(14, 12, 14, 12)
        disc_lbl = QLabel(disclaimer_text)
        disc_lbl.setWordWrap(True)
        disc_lbl.setFont(_sfont(9, 600))
        disc_lbl.setStyleSheet(f"color: {t['text']}; background: transparent; line-height: 1.42;")
        disc_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        dl.addWidget(disc_lbl)
        bl.addWidget(disc_card)

        tos_card = QFrame()
        tos_card.setObjectName("tosTextCard")
        tos_card.setStyleSheet(
            f"QFrame#tosTextCard {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 11px; }}"
        )
        tl = QVBoxLayout(tos_card)
        tl.setContentsMargins(14, 12, 14, 12)
        tos_lbl = QLabel(tos_text)
        tos_lbl.setWordWrap(True)
        tos_lbl.setFont(_sfont(9, 500))
        tos_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent; line-height: 1.45;")
        tos_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        tl.addWidget(tos_lbl)
        bl.addWidget(tos_card)

        scroll.setWidget(body)
        self._card_lay.addWidget(scroll)

        chk = AnimatedToggleSwitch(
            _tr("tos_accept_chk", "I accept the Terms of Service & lowcore.jar disclaimer"),
            self._theme,
        )
        chk.setFont(_sfont(9, 700))
        chk.setChecked(bool(already_accepted))
        self._card_lay.addWidget(chk)

        btn_row = QHBoxLayout()
        btn_row.setSpacing(10)
        btn_row.addStretch()

        decline_txt = _tr("tos_decline_exit", "Decline & Exit") if require_acceptance else _tr("tos_close", "Close")
        btn_dec = QPushButton(decline_txt.replace("&", "&&"))
        btn_dec.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_dec.setFixedHeight(38)
        if require_acceptance:
            btn_dec.setObjectName("modalDanger")

        def _do_decline() -> None:
            self._block_outside_dismiss = False
            self.dismiss()
            if on_decline is not None:
                QTimer.singleShot(10, on_decline)

        btn_dec.clicked.connect(_do_decline)
        btn_row.addWidget(btn_dec)

        btn_acc = QPushButton(_tr("tos_accept_btn", "Accept & Continue").replace("&", "&&"))
        btn_acc.setObjectName("modalPrimary")
        btn_acc.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_acc.setFixedHeight(38)
        btn_acc.setEnabled(bool(already_accepted))
        chk.toggled.connect(btn_acc.setEnabled)

        def _do_accept() -> None:
            self._block_outside_dismiss = False
            self.dismiss()
            if on_accept is not None:
                QTimer.singleShot(10, on_accept)

        btn_acc.clicked.connect(_do_accept)
        btn_row.addWidget(btn_acc)
        self._card_lay.addLayout(btn_row)

        self._present(min_w=540, max_w=640)

    def show_mod_detail(
        self,
        title: str,
        author: str,
        summary: str,
        downloads: str,
        icon_pm: Optional[QPixmap],
        categories: List[str],
        is_installed: bool,
        on_install: Optional[Callable[[], None]] = None,
        on_open_web: Optional[Callable[[], None]] = None,
    ) -> Dict[str, QLabel]:
        """Opens a sleek scrollable Mod Hub 'Read More' details modal and returns live-updatable labels."""
        self._clear_card()
        self._dismiss_cb = None
        t = self._theme
        ac = t["accent"]

        # Header row: crisp icon + title/author + close button
        hdr = QHBoxLayout()
        hdr.setSpacing(14)
        ico = QLabel()
        ico.setFixedSize(56, 56)
        ico.setAlignment(Qt.AlignmentFlag.AlignCenter)
        ico.setStyleSheet(
            f"background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 12px;"
        )
        if icon_pm is not None and not icon_pm.isNull():
            ico.setPixmap(icon_pm.scaled(52, 52, Qt.AspectRatioMode.KeepAspectRatio, Qt.TransformationMode.SmoothTransformation))
        else:
            ico.setPixmap(self._icon_fn("modhub", t["text_sub"], 22))
        hdr.addWidget(ico)

        meta_col = QVBoxLayout()
        meta_col.setSpacing(3)
        ttl = QLabel(title)
        ttl.setFont(_sfont(15, 800))
        ttl.setWordWrap(True)
        meta_col.addWidget(ttl)

        sub = QLabel(f"by {author}  •  {downloads} downloads")
        sub.setFont(_sfont(9, 600))
        sub.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        meta_col.addWidget(sub)
        hdr.addLayout(meta_col, 1)

        btn_x = QPushButton()
        btn_x.setFixedSize(30, 30)
        btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_x.setIcon(QIcon(self._icon_fn("win_close", t["text_sub"], 14)))
        btn_x.setStyleSheet("QPushButton { background: transparent; border: none; border-radius: 7px; padding: 0; } QPushButton:hover { background: rgba(255,255,255,0.08); }")
        btn_x.clicked.connect(self.dismiss)
        hdr.addWidget(btn_x, 0, Qt.AlignmentFlag.AlignTop)
        self._card_lay.addLayout(hdr)

        # Tags / metadata strip
        tags_lbl = QLabel("  •  ".join([c.title() for c in categories[:6]]) if categories else "Modrinth Project")
        tags_lbl.setFont(_sfont(8, 700))
        tags_lbl.setWordWrap(True)
        tags_lbl.setStyleSheet(
            f"background: {_rgba(ac, 0.12)}; color: {ac}; border: 1px solid {_rgba(ac, 0.34)}; "
            f"border-radius: 8px; padding: 6px 10px;"
        )
        self._card_lay.addWidget(tags_lbl)

        # Scrollable full description / README box
        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setMinimumHeight(240)
        scroll.setMaximumHeight(360)
        scroll.setStyleSheet(
            f"QScrollArea {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 12px; }}"
        )
        scroll.viewport().setAutoFillBackground(False)

        inner = QWidget()
        inner.setObjectName("modalDetailInner")
        inner.setStyleSheet("QWidget#modalDetailInner { background: transparent; }")
        il = QVBoxLayout(inner)
        il.setContentsMargins(16, 14, 16, 14)
        il.setSpacing(8)

        body_lbl = QLabel(f"{summary}\n\nLoading full project overview from Modrinth...")
        body_lbl.setFont(_sfont(9, 500))
        body_lbl.setWordWrap(True)
        body_lbl.setTextFormat(Qt.TextFormat.PlainText)
        body_lbl.setStyleSheet(f"color: {t['text']}; background: transparent;")
        body_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        il.addWidget(body_lbl)
        il.addStretch(1)
        scroll.setWidget(inner)
        self._card_lay.addWidget(scroll)

        # Footer action buttons
        btn_row = QHBoxLayout()
        btn_row.setSpacing(8)
        if on_open_web is not None:
            btn_web = QPushButton(" Open on Modrinth")
            btn_web.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_web.setFixedHeight(36)
            btn_web.setIcon(QIcon(self._icon_fn("globe", t["text"], 16)))
            btn_web.setIconSize(QSize(16, 16))
            btn_web.clicked.connect(lambda _c=False, fn=on_open_web: fn())
            btn_row.addWidget(btn_web)
        btn_row.addStretch(1)

        btn_close = QPushButton("Close")
        btn_close.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_close.setFixedHeight(36)
        btn_close.clicked.connect(self.dismiss)
        btn_row.addWidget(btn_close)

        if on_install is not None:
            btn_inst = QPushButton("Installed" if is_installed else "+ Install")
            btn_inst.setEnabled(not is_installed)
            btn_inst.setCursor(Qt.CursorShape.ArrowCursor if is_installed else Qt.CursorShape.PointingHandCursor)
            btn_inst.setFixedHeight(36)
            btn_inst.setObjectName("modalPrimary")

            def _do_inst(_c=False, fn=on_install):
                self.dismiss()
                QTimer.singleShot(10, fn)

            btn_inst.clicked.connect(_do_inst)
            btn_row.addWidget(btn_inst)

        self._card_lay.addLayout(btn_row)
        self._present(min_w=600, max_w=680)
        return {"body": body_lbl, "tags": tags_lbl, "sub": sub, "icon": ico}

    def show_instance_editor(
        self,
        initial: Optional[Dict[str, Any]],
        version_worker_cls: Any,
        on_save: Callable[..., None],
    ) -> None:
        self._clear_card()
        self._dismiss_cb = None
        t = self._theme
        init = initial or {}
        title = "Edit Instance" if initial else "Create New Instance"

        hdr = QHBoxLayout()
        ttl = QLabel(title)
        ttl.setFont(_sfont(14, 800))
        hdr.addWidget(ttl, 1)
        btn_x = QPushButton()
        btn_x.setFixedSize(28, 28)
        btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_x.setIcon(QIcon(self._icon_fn("win_close", t["text_sub"], 13)))
        btn_x.setStyleSheet("QPushButton { background: transparent; border: none; border-radius: 7px; padding: 0; } QPushButton:hover { background: rgba(255,255,255,0.08); }")
        btn_x.clicked.connect(self.dismiss)
        hdr.addWidget(btn_x)
        self._card_lay.addLayout(hdr)

        lbl_name = QLabel("Instance Name")
        lbl_name.setFont(_sfont(9, 700))
        lbl_name.setStyleSheet(f"color: {t['text_sub']};")
        self._card_lay.addWidget(lbl_name)
        name_in = QLineEdit(str(init.get("name", "")))
        name_in.setPlaceholderText("e.g. 1.21.11 PvP Smooth")
        self._card_lay.addWidget(name_in)

        lbl_ldr = QLabel("Mod Loader")
        lbl_ldr.setFont(_sfont(9, 700))
        lbl_ldr.setStyleSheet(f"color: {t['text_sub']};")
        self._card_lay.addWidget(lbl_ldr)
        loader_cb = AnimatedDropdown(t)
        loader_cb.addItems(["Fabric", "NeoForge", "Forge", "Vanilla"])
        cur_loader = str(init.get("loader", "Fabric"))
        if loader_cb.findText(cur_loader) >= 0:
            loader_cb.setCurrentText(cur_loader)
        self._card_lay.addWidget(loader_cb)

        lbl_ver = QLabel("Minecraft Version")
        lbl_ver.setFont(_sfont(9, 700))
        lbl_ver.setStyleSheet(f"color: {t['text_sub']};")
        self._card_lay.addWidget(lbl_ver)
        ver_cb = AnimatedDropdown(t)
        fallback = ["1.21.11", "1.21.8", "1.21.5", "1.21.4", "1.21.1", "1.20.4", "1.20.1", "1.19.4", "1.18.2", "1.16.5", "1.12.2", "1.8.9"]
        cur_ver = str(init.get("version", "1.21.11"))
        if cur_ver and cur_ver not in fallback:
            fallback.insert(0, cur_ver)
        ver_cb.addItems(fallback)
        ver_cb.setCurrentText(cur_ver)
        self._card_lay.addWidget(ver_cb)

        snap_chk = AnimatedToggleSwitch("Include snapshots & beta versions", t)
        snap_chk.setFont(_sfont(9, 600))
        self._card_lay.addWidget(snap_chk)

        cache: Dict[str, List[str]] = {"releases": list(fallback), "all": list(fallback)}

        def _refill(_state=None):
            cur = ver_cb.currentText()
            src = cache["all"] if snap_chk.isChecked() else cache["releases"]
            ver_cb.blockSignals(True)
            ver_cb.clear()
            ver_cb.addItems(src)
            if cur and ver_cb.findText(cur) >= 0:
                ver_cb.setCurrentText(cur)
            ver_cb.blockSignals(False)

        snap_chk.stateChanged.connect(_refill)

        worker = version_worker_cls(self)

        def _on_vers(rels: List[str], all_v: List[str]):
            if rels:
                cache["releases"] = rels
            if all_v:
                cache["all"] = all_v
            _refill()

        worker.ready.connect(_on_vers)
        self._track_worker(worker)
        worker.start()

        # Optional Custom Instance Cover Image picker
        lbl_img = QLabel("Custom Instance Image (Optional)")
        lbl_img.setFont(_sfont(9, 700))
        lbl_img.setStyleSheet(f"color: {t['text_sub']};")
        self._card_lay.addWidget(lbl_img)

        img_state: Dict[str, Any] = {
            "path": str(init.get("custom_image") or ""),
            "changed": False,
        }
        img_row = QHBoxLayout()
        img_row.setSpacing(8)
        img_lbl = QLabel(
            os.path.basename(img_state["path"])
            if (img_state["path"] and os.path.isfile(img_state["path"]))
            else "Default Minecraft Artwork"
        )
        img_lbl.setFont(_sfont(9, 600))
        img_lbl.setStyleSheet(
            f"color: {t['text']}; background: {t['input_bg']}; border: 1px solid {t['border']}; "
            f"border-radius: 8px; padding: 6px 10px;"
        )
        img_row.addWidget(img_lbl, 1)

        btn_pick_img = QPushButton("Choose Image...")
        btn_pick_img.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_pick_img.setFixedHeight(34)

        btn_clear_img = QPushButton("Reset")
        btn_clear_img.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_clear_img.setFixedHeight(34)
        btn_clear_img.setVisible(bool(img_state["path"] and os.path.isfile(img_state["path"])))

        def _pick_img():
            p, _ = QFileDialog.getOpenFileName(
                self,
                "Choose Custom Instance Image",
                "",
                "Images (*.png *.jpg *.jpeg *.webp *.bmp *.gif)",
            )
            if p and os.path.isfile(p):
                img_state["path"] = p
                img_state["changed"] = True
                img_lbl.setText(os.path.basename(p))
                btn_clear_img.setVisible(True)

        def _clear_img():
            img_state["path"] = ""
            img_state["changed"] = True
            img_lbl.setText("Default Minecraft Artwork")
            btn_clear_img.setVisible(False)

        btn_pick_img.clicked.connect(_pick_img)
        btn_clear_img.clicked.connect(_clear_img)
        img_row.addWidget(btn_pick_img)
        img_row.addWidget(btn_clear_img)
        self._card_lay.addLayout(img_row)

        row = QHBoxLayout()
        row.addStretch()
        btn_cancel = QPushButton("Cancel")
        btn_cancel.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_cancel.setFixedHeight(36)
        btn_cancel.clicked.connect(self.dismiss)
        btn_save = QPushButton("Save Instance" if initial else "Create Instance")
        btn_save.setObjectName("modalPrimary")
        btn_save.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_save.setFixedHeight(36)

        def _commit():
            nm = name_in.text().strip() or f"LowCore {ver_cb.currentText()}"
            v = ver_cb.currentText().strip() or "1.21.11"
            ld = loader_cb.currentText().strip() or "Fabric"
            img_p = img_state["path"] if img_state["changed"] else None
            self.dismiss()
            QTimer.singleShot(10, lambda: on_save(nm, v, ld, img_p))

        btn_save.clicked.connect(_commit)
        row.addWidget(btn_cancel)
        row.addWidget(btn_save)
        self._card_lay.addLayout(row)
        self._present(min_w=450, max_w=500)

    def show_importer(
        self,
        instance_mgr: Any,
        core_importer_mod: Any,
        on_done: Callable[[list], None],
    ) -> None:
        self._clear_card()
        self._dismiss_cb = None
        t = self._theme

        hdr = QHBoxLayout()
        ttl = QLabel("Import Instances")
        ttl.setFont(_sfont(14, 800))
        hdr.addWidget(ttl, 1)
        btn_x = QPushButton()
        btn_x.setFixedSize(28, 28)
        btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_x.setIcon(QIcon(self._icon_fn("win_close", t["text_sub"], 13)))
        btn_x.setStyleSheet("QPushButton { background: transparent; border: none; border-radius: 7px; padding: 0; } QPushButton:hover { background: rgba(255,255,255,0.08); }")
        btn_x.clicked.connect(self.dismiss)
        hdr.addWidget(btn_x)
        self._card_lay.addLayout(hdr)

        status = QLabel("Scanning Modrinth, Prism, MultiMC, CurseForge & .minecraft...")
        status.setFont(_sfont(9, 600))
        status.setStyleSheet(f"color: {t['text_sub']};")
        self._card_lay.addWidget(status)

        scroll = QScrollArea()
        scroll.setWidgetResizable(True)
        scroll.setFrameShape(QFrame.Shape.NoFrame)
        scroll.setFixedHeight(260)
        scroll.setStyleSheet(f"QScrollArea {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 10px; }}")
        inner = QWidget()
        inner.setObjectName("modalImportInner")
        inner.setStyleSheet("QWidget#modalImportInner { background: transparent; }")
        inner_l = QVBoxLayout(inner)
        inner_l.setContentsMargins(12, 10, 12, 10)
        inner_l.setSpacing(8)
        scroll.setWidget(inner)
        self._card_lay.addWidget(scroll)

        checks: List[Tuple[QCheckBox, dict]] = []

        btn_row = QHBoxLayout()
        btn_row.addStretch()
        btn_cancel = QPushButton("Close")
        btn_cancel.setFixedHeight(36)
        btn_cancel.clicked.connect(self.dismiss)
        btn_imp = QPushButton("Import Selected")
        btn_imp.setObjectName("modalPrimary")
        btn_imp.setFixedHeight(36)
        btn_imp.setEnabled(False)
        btn_row.addWidget(btn_cancel)
        btn_row.addWidget(btn_imp)
        self._card_lay.addLayout(btn_row)

        def _populate(entries: List[dict]):
            if not entries:
                status.setText("No external launcher instances detected on this PC.")
                return
            status.setText(f"Found {len(entries)} external instances. Select which ones to import:")
            for e in entries:
                src = e.get("source", "External")
                nm = e.get("name", "Instance")
                ver = e.get("version", "?")
                ldr = e.get("loader", "Fabric")
                chk = AnimatedToggleSwitch(f"{nm}  ({ldr} {ver})  —  {src}", self._theme)
                chk.setFont(_sfont(9, 600))
                inner_l.addWidget(chk)
                checks.append((chk, e))
            inner_l.addStretch()
            btn_imp.setEnabled(True)

        def _run_import():
            chosen = [e for c, e in checks if c.isChecked()]
            if not chosen or core_importer_mod is None:
                return
            created: List[Any] = []
            for e in chosen:
                try:
                    res = core_importer_mod.import_entry(e, instance_mgr)
                    created.append(res)
                except Exception:
                    pass
            self.dismiss()
            QTimer.singleShot(10, lambda: on_done(created))

        btn_imp.clicked.connect(_run_import)
        if core_importer_mod is None:
            status.setText("Importer module unavailable.")
        else:
            from PyQt6.QtCore import QThread

            class _ScanThread(QThread):
                ready = pyqtSignal(list)

                def run(self_t):
                    try:
                        self_t.ready.emit(list(core_importer_mod.scan_default(with_sizes=False) or []))
                    except Exception:
                        self_t.ready.emit([])

            w = _ScanThread(self)
            w.ready.connect(_populate)
            self._track_worker(w)
            w.start()
        self._present(min_w=500, max_w=600)

    def _track_worker(self, worker: Any) -> None:
        self._active_workers.append(worker)

        def _cleanup():
            try:
                if worker in self._active_workers:
                    self._active_workers.remove(worker)
            except Exception:
                pass
            try:
                worker.deleteLater()
            except Exception:
                pass

        try:
            worker.finished.connect(_cleanup)
        except Exception:
            pass

    def shutdown_workers(self) -> None:
        for w in list(getattr(self, "_active_workers", []) or []):
            try:
                if hasattr(w, "cancel"):
                    w.cancel()
                w.requestInterruption()
                w.quit()
                if w.isRunning():
                    w.wait(500)
            except RuntimeError:
                pass
        self._active_workers.clear()


# ---------------------------------------------------------------------------
# In-App Animated Notifications Drawer (No Popup Window, No '!')
# ---------------------------------------------------------------------------

class NotificationsDrawer(QFrame):
    """Sleek rounded glass notifications popover anchored under the bell button."""

    scan_risky_clicked = pyqtSignal()
    open_updates_clicked = pyqtSignal()

    def __init__(self, parent: QWidget, icon_fn: Callable[[str, str, int], QPixmap]):
        super().__init__(parent)
        self._icon_fn = icon_fn
        self._theme = _default_theme()
        self._anim: Optional[QPropertyAnimation] = None
        self.setObjectName("notifDrawer")
        self.setFixedWidth(380)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()

        lay = QVBoxLayout(self)
        lay.setContentsMargins(18, 16, 18, 16)
        lay.setSpacing(12)

        hdr = QHBoxLayout()
        self._icon_lbl = QLabel()
        self._icon_lbl.setFixedSize(26, 26)
        self._icon_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        hdr.addWidget(self._icon_lbl)

        self._ttl = QLabel("Activity & Changelog")
        self._ttl.setFont(_sfont(11, 800))
        hdr.addWidget(self._ttl, 1)

        self._btn_x = QPushButton()
        self._btn_x.setFixedSize(26, 26)
        self._btn_x.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_x.setStyleSheet("QPushButton { background: transparent; border: none; border-radius: 6px; } QPushButton:hover { background: rgba(255,255,255,0.08); }")
        self._btn_x.clicked.connect(self.close_drawer)
        hdr.addWidget(self._btn_x)
        lay.addLayout(hdr)

        self._feed_box = QWidget()
        self._feed_box.setObjectName("notifFeedBox")
        self._feed_box.setStyleSheet("QWidget#notifFeedBox { background: transparent; }")
        self._feed_l = QVBoxLayout(self._feed_box)
        self._feed_l.setContentsMargins(0, 0, 0, 0)
        self._feed_l.setSpacing(6)
        lay.addWidget(self._feed_box)

        self._cl_frame = QFrame()
        self._cl_frame.setObjectName("notifClBox")
        cl_l = QVBoxLayout(self._cl_frame)
        cl_l.setContentsMargins(12, 10, 12, 10)
        cl_l.setSpacing(6)
        self._cl_hdr = QLabel("WHAT'S NEW IN LOWCORE")
        self._cl_hdr.setFont(_sfont(8, 800))
        cl_l.addWidget(self._cl_hdr)

        self._cl_scroll = QScrollArea()
        self._cl_scroll.setWidgetResizable(True)
        self._cl_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self._cl_scroll.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        self._cl_scroll.setMaximumHeight(240)
        self._cl_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self._cl_lbl = QLabel("")
        self._cl_lbl.setWordWrap(True)
        self._cl_lbl.setAlignment(Qt.AlignmentFlag.AlignTop | Qt.AlignmentFlag.AlignLeft)
        self._cl_lbl.setFont(_sfont(8, 500))
        self._cl_scroll.setWidget(self._cl_lbl)
        cl_l.addWidget(self._cl_scroll)
        lay.addWidget(self._cl_frame)

        act_row = QHBoxLayout()
        act_row.setSpacing(8)
        self._btn_scan = QPushButton("Scan Risky Mods")
        self._btn_scan.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_scan.setFixedHeight(32)
        self._btn_scan.clicked.connect(lambda: (self.close_drawer(), self.scan_risky_clicked.emit()))
        act_row.addWidget(self._btn_scan, 1)

        self._btn_upd = QPushButton("Check Updates")
        self._btn_upd.setObjectName("drawerPrimary")
        self._btn_upd.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_upd.setFixedHeight(32)
        self._btn_upd.clicked.connect(lambda: (self.close_drawer(), self.open_updates_clicked.emit()))
        act_row.addWidget(self._btn_upd, 1)
        lay.addLayout(act_row)

        self.set_theme(self._theme)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        t = self._theme
        ac = t["accent"]
        ink = t["accent_text"]
        self._icon_lbl.setPixmap(self._icon_fn("bell", ac, 15))
        self._icon_lbl.setStyleSheet(
            f"background: {_rgba(ac, 0.16)}; border: 1px solid {_rgba(ac, 0.4)}; border-radius: 7px;"
        )
        self._btn_x.setIcon(QIcon(self._icon_fn("win_close", t["text_sub"], 12)))
        self._ttl.setStyleSheet(f"color: {t['text']}; background: transparent;")
        self._cl_hdr.setStyleSheet(f"color: {ac}; background: transparent; letter-spacing: 0.7px;")
        self._cl_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        self.setStyleSheet(
            f"QFrame#notifDrawer {{ background: {t['card_bg']}; border: 1px solid {t['border']}; border-radius: 16px; }}"
            f"QFrame#notifClBox {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 10px; }}"
            f"QPushButton {{ background: {t['pill_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 8px; padding: 0 12px; font-weight: 600; }}"
            f"QPushButton:hover {{ background: {t['pill_hover']}; border-color: {_rgba(ac, 0.45)}; }}"
            f"QPushButton#drawerPrimary {{ background: {ac}; color: {ink}; border: none; font-weight: 800; }}"
            f"QPushButton#drawerPrimary:hover {{ background: {t['accent_hover']}; }}"
        )

    def set_accent(self, accent: str) -> None:
        self._theme["accent"] = accent
        self._theme["accent_text"] = _ink(accent)
        self.set_theme(self._theme)

    def toggle(self, notifications: List[str], changelog_text: str, anchor_right_x: int) -> None:
        if self.isVisible():
            self.close_drawer()
            return
        t = self._theme
        while self._feed_l.count():
            it = self._feed_l.takeAt(0)
            if it.widget():
                it.widget().deleteLater()
        for msg in (notifications[-4:] if notifications else ["All systems ready."]):
            row = QLabel(f"•  {msg}")
            row.setWordWrap(True)
            row.setFont(_sfont(9, 500))
            row.setStyleSheet(
                f"color: {t['text']}; background: {t['input_bg']}; border: 1px solid {t['border']}; "
                f"border-radius: 8px; padding: 7px 10px;"
            )
            self._feed_l.addWidget(row)

        self._cl_lbl.setText(changelog_text.strip())
        self.adjustSize()
        x = max(16, min(anchor_right_x - self.width(), self.parent().width() - self.width() - 16))
        end_pos = QPoint(x, 62)
        start_pos = QPoint(x, 48)
        self.move(start_pos)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        self.setEnabled(True)
        self.show()
        self.raise_()

        if self._anim is not None:
            try:
                self._anim.stop()
            except Exception:
                pass
        anim = QPropertyAnimation(self, b"pos", self)
        anim.setDuration(175)
        anim.setStartValue(start_pos)
        anim.setEndValue(end_pos)
        anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim = anim
        anim.start()

    def close_drawer(self) -> None:
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        if self.isVisible():
            self.hide()


# ---------------------------------------------------------------------------
# In-App Animated Toast Pill
# ---------------------------------------------------------------------------

class InAppToast(QFrame):
    """Compact rounded bottom-right status toast pill with slide-up animation."""

    def __init__(self, parent: QWidget):
        super().__init__(parent)
        self._theme = _default_theme()
        self._anim: Optional[QPropertyAnimation] = None
        self._timer = QTimer(self)
        self._timer.setSingleShot(True)
        self._timer.timeout.connect(self.hide)
        self.setObjectName("inAppToast")
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setEnabled(False)
        self.hide()

        lay = QHBoxLayout(self)
        lay.setContentsMargins(16, 10, 16, 10)
        lay.setSpacing(10)
        self._dot = QLabel()
        self._dot.setFixedSize(8, 8)
        lay.addWidget(self._dot)
        self._lbl = QLabel("")
        self._lbl.setFont(_sfont(9, 700))
        lay.addWidget(self._lbl)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)

    def show_toast(self, text: str, accent: str = "", duration_ms: int = 2800) -> None:
        t = self._theme
        ac = accent or t["accent"]
        self._dot.setStyleSheet(f"background: {ac}; border-radius: 4px;")
        self._lbl.setStyleSheet(f"color: {t['text']}; background: transparent;")
        self.setStyleSheet(
            f"QFrame#inAppToast {{ background: {t['card_bg']}; border: 1px solid {_rgba(ac, 0.55)}; border-radius: 12px; }}"
        )
        self._lbl.setText(text)
        self.adjustSize()
        if not self.parent():
            return
        pw, ph = self.parent().width(), self.parent().height()
        x = pw - self.width() - 22
        end_pos = QPoint(max(16, x), ph - self.height() - 22)
        start_pos = QPoint(max(16, x), ph - self.height() - 6)
        self.move(start_pos)
        self.show()
        self.raise_()
        if self._anim is not None:
            try:
                self._anim.stop()
            except Exception:
                pass
        anim = QPropertyAnimation(self, b"pos", self)
        anim.setDuration(190)
        anim.setStartValue(start_pos)
        anim.setEndValue(end_pos)
        anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim = anim
        anim.start()
        self._timer.start(duration_ms)


# ---------------------------------------------------------------------------
# LowCore Lag-Slayer Explosion Overlay (Launch & 1-Click Optimize Burst)
# ---------------------------------------------------------------------------

class LagSlayerOverlay(QWidget):
    """Compact, smooth inline Lag-Kill burst badge designed to sit beside the loading bar."""

    _BADGE_W = 96
    _BADGE_H = 30

    def __init__(self, parent: QWidget):
        super().__init__(parent)
        self._radius: int = 8
        self._mode: str = "launch"
        self._accent: QColor = QColor("#E85A52")
        self._accent_soft: QColor = QColor(232, 90, 82, 48)
        self._accent_ring: QColor = QColor(232, 90, 82, 190)
        self._accent_pen: QPen = QPen(QColor(232, 90, 82, 195), 1.2)
        self._bg_brush: QColor = QColor(14, 18, 26, 224)
        self._red_pen: QPen = QPen(QColor(248, 113, 113, 225), 1.1)
        self._red_bg: QColor = QColor(50, 14, 18, 226)
        self._red_txt: QColor = QColor("#FF5A5C")
        self._win_txt: QColor = QColor("#4ADE80")
        self._white: QColor = QColor("#FFFFFF")
        self._spark_cols: Tuple[QColor, QColor, QColor] = (
            QColor("#E85A52"),
            QColor("#FBBF24"),
            QColor("#38BDF8"),
        )
        self._red_cols: Tuple[QColor, QColor, QColor] = (
            QColor("#EF4444"),
            QColor("#DC2626"),
            QColor("#F87171"),
        )
        self._tag_font: QFont = _sfont(8, 900)
        self._lag_font: QFont = _sfont(9, 900)
        self._subtitle: str = "+FPS"
        self._logo_pm: Optional[QPixmap] = None
        self._t0: float = 0.0
        self._duration: float = 1.05
        self._prog: float = 0.0
        self._active: bool = False
        # Compact precomputed particle tuples: (vx, vy, size, is_shard, cidx)
        self._particles: List[Tuple[float, float, float, bool, int]] = []

        self.setFixedSize(self._BADGE_W, self._BADGE_H)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_NoSystemBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setFocusPolicy(Qt.FocusPolicy.NoFocus)
        self.setEnabled(False)
        sp = self.sizePolicy()
        sp.setRetainSizeWhenHidden(True)
        self.setSizePolicy(sp)

        self._timer = QTimer(self)
        self._timer.setInterval(33)  # ~30 FPS over a tiny 96x30 rect -> buttery smooth even on Intel HD 520
        self._timer.timeout.connect(self._on_tick)
        self.hide()

    def set_radius(self, r: int) -> None:
        self._radius = max(0, min(12, int(r)))

    def sync_bounds(self) -> None:
        # Layout-managed inline badge next to the loading bar; no full-window geometry hijack needed.
        return

    def shutdown(self) -> None:
        self._active = False
        if self._timer.isActive():
            self._timer.stop()
        self._particles.clear()
        self.hide()

    def hideEvent(self, event) -> None:
        super().hideEvent(event)
        if self._timer.isActive():
            self._timer.stop()

    def trigger(
        self,
        mode: str = "launch",
        logo_pm: Optional[QPixmap] = None,
        accent: str = "#E85A52",
        subtitle: str = "",
        radius: Optional[int] = None,
    ) -> None:
        if radius is not None:
            self._radius = max(0, min(12, int(radius)))
        self._mode = "optimize" if str(mode).lower() == "optimize" else "launch"
        ac = _col(accent)
        self._accent = ac
        self._accent_soft = QColor(ac.red(), ac.green(), ac.blue(), 46)
        self._accent_ring = QColor(ac.red(), ac.green(), ac.blue(), 200)
        self._accent_pen = QPen(QColor(ac.red(), ac.green(), ac.blue(), 195), 1.2)
        self._spark_cols = (ac, QColor("#FBBF24"), QColor("#38BDF8"))
        self._subtitle = "BOOST!" if self._mode == "optimize" else "0 LAG"
        if logo_pm is not None and not logo_pm.isNull():
            # Pre-scale once at 2x DPR so paintEvent never rescales a large logo
            self._logo_pm = logo_pm.scaled(
                40,
                40,
                Qt.AspectRatioMode.KeepAspectRatio,
                Qt.TransformationMode.SmoothTransformation,
            )
            self._logo_pm.setDevicePixelRatio(2.0)
        else:
            self._logo_pm = None
        self._duration = 1.05 if self._mode == "optimize" else 1.12
        self._prog = 0.0
        self._t0 = time.monotonic()
        self._active = True

        # Only 12 crisp precomputed particles inside the compact badge
        rng = random.Random()
        parts: List[Tuple[float, float, float, bool, int]] = []
        for i in range(12):
            ang = (i / 12.0) * math.tau + rng.uniform(-0.18, 0.18)
            is_shard = i < 6
            spd = rng.uniform(22.0, 48.0) if is_shard else rng.uniform(28.0, 62.0)
            sz = rng.uniform(3.0, 4.8) if is_shard else rng.uniform(2.2, 3.6)
            parts.append((math.cos(ang) * spd, math.sin(ang) * spd * 0.52, sz, is_shard, i % 3))
        self._particles = parts

        self.show()
        self.raise_()
        if not self._timer.isActive():
            self._timer.start()
        self.update()

    def _on_tick(self) -> None:
        if not self._active:
            self._timer.stop()
            self.hide()
            return
        elapsed = time.monotonic() - self._t0
        p = elapsed / max(0.3, self._duration)
        if p >= 1.0:
            self.shutdown()
            return
        self._prog = p
        self.update()

    def _draw_logo(self, p: QPainter, cx: float, cy: float, size: float) -> None:
        half = size * 0.5
        if self._logo_pm is not None:
            p.drawPixmap(QRectF(cx - half, cy - half, size, size), self._logo_pm, QRectF(self._logo_pm.rect()))
        else:
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(self._accent)
            p.drawEllipse(QPointF(cx, cy), half, half)

    def paintEvent(self, event) -> None:
        if not self._active or self._prog >= 1.0:
            return
        w = float(self.width())
        h = float(self.height())
        if w < 40.0 or h < 18.0:
            return

        t = self._prog
        impact_t = 0.28
        fade = 1.0 if t < 0.76 else max(0.0, (1.0 - t) / 0.24)
        if fade <= 0.01:
            return

        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
        p.setOpacity(fade)

        cy = h * 0.5
        bar_rect = QRectF(1.0, 2.0, w - 2.0, h - 4.0)

        # Compact frosted capsule frame matching the loading bar
        p.setBrush(self._bg_brush)
        p.setPen(self._accent_pen if t >= impact_t else self._red_pen)
        p.drawRoundedRect(bar_rect, 9.0, 9.0)

        if t < impact_t:
            u = t / impact_t
            strike = u * u * u
            jit_x = math.sin(t * 140.0) * (1.2 + 1.4 * u)
            lag_rect = QRectF(w * 0.52 - 18.0 + jit_x, cy - 9.0, 38.0, 18.0)

            p.setBrush(self._red_bg)
            p.setPen(self._red_pen)
            p.drawRoundedRect(lag_rect, 5.0, 5.0)
            p.setFont(self._lag_font)
            p.setPen(self._red_txt)
            p.drawText(lag_rect, Qt.AlignmentFlag.AlignCenter, "LAG")

            mx = 12.0 + (w * 0.44 - 12.0) * strike
            # Single clean speed echo
            if u > 0.14:
                p.setOpacity(fade * 0.32)
                self._draw_logo(p, max(10.0, mx - 11.0), cy, 15.0)
                p.setOpacity(fade)
            self._draw_logo(p, mx, cy, 17.5 + 2.0 * u)
        else:
            dt = (t - impact_t) / max(0.01, 1.0 - impact_t)
            elapsed_b = max(0.0, (t - impact_t) * self._duration)
            ix = 22.0

            # Quick expanding shock ring inside the capsule
            if dt < 0.55:
                rk = dt / 0.55
                rad = 6.0 + 26.0 * (1.0 - (1.0 - rk) ** 3)
                p.setBrush(Qt.BrushStyle.NoBrush)
                ring_c = self._accent_ring
                p.setPen(QPen(QColor(ring_c.red(), ring_c.green(), ring_c.blue(), int(190 * (1.0 - rk))), 1.4))
                p.drawEllipse(QPointF(ix, cy), rad, rad * 0.58)

            # Tiny flash pulse
            if dt < 0.20:
                fk = 1.0 - (dt / 0.20)
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(QColor(255, 255, 255, int(110 * fk)))
                p.drawRoundedRect(bar_rect, 9.0, 9.0)

            # 12 crisp flying sparks & red shards
            p.setPen(Qt.PenStyle.NoPen)
            for vx, vy, sz, is_shard, cidx in self._particles:
                life_a = max(0.0, 1.0 - (dt / 0.85))
                if life_a <= 0.04:
                    continue
                px = ix + vx * elapsed_b
                py = cy + vy * elapsed_b + (24.0 * elapsed_b * elapsed_b if is_shard else 0.0)
                if px < 3.0 or px > w - 3.0 or py < 3.0 or py > h - 3.0:
                    continue
                c = self._red_cols[cidx] if is_shard else self._spark_cols[cidx]
                p.setBrush(QColor(c.red(), c.green(), c.blue(), int(235 * life_a)))
                if is_shard:
                    hs = sz * 0.5
                    p.drawRect(QRectF(px - hs, py - hs, sz, sz))
                else:
                    p.drawEllipse(QPointF(px, py), sz * 0.5, sz * 0.5)

            # Bouncing mini LowCore crest on left of badge
            logo_sz = 19.0 + (2.4 * (1.0 - dt / 0.26) if dt < 0.26 else 0.0)
            self._draw_logo(p, 16.0, cy, logo_sz)

            # Crisp victory tag sliding into the right side of the badge
            tag_t = min(1.0, dt / 0.22)
            p.setOpacity(fade * tag_t)
            p.setFont(self._tag_font)
            p.setPen(self._win_txt if self._mode == "optimize" else self._white)
            txt_r = QRectF(28.0 + (1.0 - tag_t) * 5.0, 2.0, w - 34.0, h - 4.0)
            p.drawText(txt_r, Qt.AlignmentFlag.AlignCenter, self._subtitle)

        p.end()


# ---------------------------------------------------------------------------
# Contact Us Vector Speech-Bubble Callout (100% watermark-free QPainter)
# ---------------------------------------------------------------------------


class ContactUsCalloutBubble(QWidget):
    """Crisp dark-themed vector callout with TOP triangle pointer targeting Contact Us."""

    yes_clicked = pyqtSignal(bool)       # emits is_dev_test
    no_clicked = pyqtSignal(bool)        # emits is_dev_test
    dismissed = pyqtSignal(bool)         # emits is_dev_test

    _POINTER_H = 11
    _POINTER_HALF_W = 10
    _RADIUS = 13

    def __init__(self, theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._theme = _merge_theme(theme)
        self._pointer_x: int = 160
        self._is_dev_test: bool = False
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_NoSystemBackground, True)
        self.setFixedSize(318, 128)

        root = QVBoxLayout(self)
        root.setContentsMargins(16, self._POINTER_H + 12, 14, 14)
        root.setSpacing(8)

        top_row = QHBoxLayout()
        top_row.setContentsMargins(0, 0, 0, 0)
        top_row.setSpacing(8)

        self._arrow_holder = QWidget(self)
        self._arrow_holder.setFixedSize(26, 26)
        self._arrow_holder.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        top_row.addWidget(self._arrow_holder, 0, Qt.AlignmentFlag.AlignTop)

        self._msg_lbl = QLabel("Got an issue with LowCore? Ask for help here.", self)
        self._msg_lbl.setWordWrap(True)
        self._msg_lbl.setFont(_sfont(9, 700))
        self._msg_lbl.setStyleSheet("background: transparent;")
        top_row.addWidget(self._msg_lbl, 1, Qt.AlignmentFlag.AlignVCenter)

        self._close_btn = QPushButton("✕", self)
        self._close_btn.setFixedSize(24, 24)
        self._close_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._close_btn.setToolTip("Close")
        self._close_btn.clicked.connect(self._on_close)
        top_row.addWidget(self._close_btn, 0, Qt.AlignmentFlag.AlignTop)

        root.addLayout(top_row, 1)

        btn_row = QHBoxLayout()
        btn_row.setContentsMargins(34, 0, 0, 0)
        btn_row.setSpacing(8)

        self._yes_btn = QPushButton("Yes", self)
        self._yes_btn.setFixedHeight(30)
        self._yes_btn.setMinimumWidth(72)
        self._yes_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._yes_btn.clicked.connect(self._on_yes)
        btn_row.addWidget(self._yes_btn)

        self._no_btn = QPushButton("No", self)
        self._no_btn.setFixedHeight(30)
        self._no_btn.setMinimumWidth(64)
        self._no_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._no_btn.clicked.connect(self._on_no)
        btn_row.addWidget(self._no_btn)

        btn_row.addStretch(1)
        root.addLayout(btn_row)

        self.set_theme(self._theme)
        self.setEnabled(False)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.hide()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        t = self._theme
        ac = t["accent"]
        ink = _ink(ac)
        self._msg_lbl.setStyleSheet(f"color: {t['text']}; background: transparent;")
        self._close_btn.setStyleSheet(
            f"QPushButton {{ background: transparent; color: {t['text_sub']}; border: 1px solid transparent; "
            f"border-radius: 7px; font-weight: 800; font-size: 11px; padding: 0; }}"
            f"QPushButton:hover {{ background: {_rgba(t['text'], 0.10)}; color: {t['text']}; }}"
        )
        self._yes_btn.setStyleSheet(
            f"QPushButton {{ background: {ac}; color: {ink}; border: none; border-radius: 8px; "
            f"font-weight: 800; font-size: 11px; padding: 0 14px; }}"
            f"QPushButton:hover {{ background: {t['accent_hover']}; }}"
        )
        self._no_btn.setStyleSheet(
            f"QPushButton {{ background: {_rgba(t['pill_bg'], 0.90)}; color: {t['text_sub']}; "
            f"border: 1px solid {t['border']}; border-radius: 8px; font-weight: 700; font-size: 11px; padding: 0 12px; }}"
            f"QPushButton:hover {{ background: {t['pill_hover']}; color: {t['text']}; }}"
        )
        self.update()

    def show_anchored_below(self, anchor: QWidget, *, is_dev_test: bool = False) -> None:
        parent = self.parentWidget()
        if parent is None or anchor is None:
            return
        self._is_dev_test = bool(is_dev_test)
        center_global = anchor.mapToGlobal(QPoint(anchor.width() // 2, anchor.height()))
        target_local = parent.mapFromGlobal(center_global)
        w, h = self.width(), self.height()
        x = max(10, min(target_local.x() - int(w * 0.68), parent.width() - w - 10))
        y = max(6, min(target_local.y() + 6, parent.height() - h - 10))
        self._pointer_x = max(28, min(w - 28, target_local.x() - x))
        self.move(x, y)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, False)
        self.setEnabled(True)
        self.show()
        self.raise_()
        self.update()

    def reposition_to_anchor(self, anchor: QWidget) -> None:
        if not self.isVisible():
            return
        self.show_anchored_below(anchor, is_dev_test=self._is_dev_test)

    def dismiss_silent(self) -> None:
        release_stuck_mouse_state(self.window(), release_win32_capture=False)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()

    def _on_close(self) -> None:
        dev = self._is_dev_test
        self.dismiss_silent()
        self.dismissed.emit(dev)

    def _on_yes(self) -> None:
        dev = self._is_dev_test
        self.dismiss_silent()
        self.yes_clicked.emit(dev)

    def _on_no(self) -> None:
        dev = self._is_dev_test
        self.dismiss_silent()
        self.no_clicked.emit(dev)

    def paintEvent(self, _event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        w = float(self.width())
        h = float(self.height())
        ph = float(self._POINTER_H)
        pw = float(self._POINTER_HALF_W)
        px = float(max(24, min(self.width() - 24, self._pointer_x)))
        r = float(self._RADIUS)

        # Build unified speech-bubble path with TOP triangle pointer
        body_top = ph + 3.0
        body_bot = h - 6.0
        left = 4.0
        right = w - 4.0

        def _bubble_path(dy: float = 0.0) -> QPainterPath:
            bt = body_top + dy
            bb = body_bot + dy
            path = QPainterPath()
            path.moveTo(left + r, bt)
            path.lineTo(px - pw, bt)
            path.lineTo(px, 2.0 + dy)
            path.lineTo(px + pw, bt)
            path.lineTo(right - r, bt)
            path.quadTo(right, bt, right, bt + r)
            path.lineTo(right, bb - r)
            path.quadTo(right, bb, right - r, bb)
            path.lineTo(left + r, bb)
            path.quadTo(left, bb, left, bb - r)
            path.lineTo(left, bt + r)
            path.quadTo(left, bt, left + r, bt)
            path.closeSubpath()
            return path

        # Soft vector shadow (no QGraphicsDropShadowEffect)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(0, 0, 0, 75))
        p.drawPath(_bubble_path(3.0))
        p.setBrush(QColor(0, 0, 0, 42))
        p.drawPath(_bubble_path(5.0))

        # Main dark-themed bubble fill + crisp accent outline
        t = self._theme
        bg = QColor("#121721" if not t.get("is_light") else "#FFFFFF")
        bg.setAlpha(248)
        ac = QColor(t["accent"])
        border_c = QColor(ac.red(), ac.green(), ac.blue(), 195)
        p.setBrush(bg)
        p.setPen(QPen(border_c, 1.5))
        p.drawPath(_bubble_path(0.0))

        # Draw crisp curved right-pointing arrow vector icon inside top-left slot
        ar = self._arrow_holder.geometry()
        cx = float(ar.center().x())
        cy = float(ar.center().y())
        # Subtle tinted circle badge
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(ac.red(), ac.green(), ac.blue(), 40))
        p.drawEllipse(QPointF(cx, cy), 12.0, 12.0)

        # Curved right-pointing arrow
        ap = QPainterPath()
        ap.moveTo(cx - 6.0, cy + 4.5)
        ap.cubicTo(cx - 5.5, cy - 3.5, cx + 0.5, cy - 3.5, cx + 5.5, cy - 2.0)
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.setPen(QPen(ac, 2.0, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap, Qt.PenJoinStyle.RoundJoin))
        p.drawPath(ap)

        head = QPainterPath()
        head.moveTo(cx + 1.8, cy - 6.0)
        head.lineTo(cx + 6.4, cy - 1.8)
        head.lineTo(cx + 1.2, cy + 1.6)
        p.drawPath(head)
        p.end()


# ---------------------------------------------------------------------------
# Smart Mod Cleaner & Fixer Banner (Directly under Launch Buttons)
# ---------------------------------------------------------------------------


class ModHealthBanner(QFrame):
    """Compact alert banner shown under Launch buttons ONLY when active mod issues exist."""

    clean_clicked = pyqtSignal()
    details_clicked = pyqtSignal()

    def __init__(self, theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._theme = _merge_theme(theme)
        self.setObjectName("modHealthBanner")
        self.setMaximumWidth(620)
        self.setSizePolicy(QSizePolicy.Policy.Preferred, QSizePolicy.Policy.Fixed)

        row = QHBoxLayout(self)
        row.setContentsMargins(12, 8, 12, 8)
        row.setSpacing(10)

        self._dot_lbl = QLabel("!", self)
        self._dot_lbl.setFixedSize(22, 22)
        self._dot_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._dot_lbl.setFont(_sfont(10, 900))
        row.addWidget(self._dot_lbl, 0, Qt.AlignmentFlag.AlignVCenter)

        self._text_lbl = QLabel("", self)
        self._text_lbl.setFont(_sfont(9, 700))
        self._text_lbl.setWordWrap(True)
        row.addWidget(self._text_lbl, 1, Qt.AlignmentFlag.AlignVCenter)

        self._details_btn = QPushButton("Details", self)
        self._details_btn.setFixedHeight(28)
        self._details_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._details_btn.clicked.connect(self.details_clicked.emit)
        row.addWidget(self._details_btn, 0, Qt.AlignmentFlag.AlignVCenter)

        self._clean_btn = QPushButton("Clean && Fix Mods", self)
        self._clean_btn.setFixedHeight(28)
        self._clean_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._clean_btn.clicked.connect(self.clean_clicked.emit)
        row.addWidget(self._clean_btn, 0, Qt.AlignmentFlag.AlignVCenter)

        self.set_theme(self._theme)
        self.hide()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        t = self._theme
        self.setStyleSheet(
            f"QFrame#modHealthBanner {{ background: rgba(24, 16, 12, 0.90); "
            f"border: 1px solid rgba(245, 158, 11, 0.62); border-radius: 11px; }}"
        )
        self._dot_lbl.setStyleSheet(
            "background: rgba(245, 158, 11, 0.22); color: #FBBF24; "
            "border: 1px solid rgba(245, 158, 11, 0.55); border-radius: 11px;"
        )
        self._text_lbl.setStyleSheet("color: #FEF3C7; background: transparent;")
        self._details_btn.setStyleSheet(
            "QPushButton { background: rgba(255,255,255,0.08); color: #F8FAFC; "
            "border: 1px solid rgba(255,255,255,0.22); border-radius: 7px; padding: 0 11px; font-weight: 700; font-size: 11px; }"
            "QPushButton:hover { background: rgba(255,255,255,0.16); }"
        )
        self._clean_btn.setStyleSheet(
            "QPushButton { background: #F59E0B; color: #111827; border: none; "
            "border-radius: 7px; padding: 0 12px; font-weight: 800; font-size: 11px; }"
            "QPushButton:hover { background: #FBBF24; }"
        )

    def set_issues(self, issues: List[Dict[str, Any]]) -> None:
        if not issues:
            self.hide()
            return
        cnt = len(issues)
        unoff = sum(1 for i in issues if i.get("category") == "unofficial")
        crash = sum(1 for i in issues if i.get("category") in ("temp", "corrupt", "duplicate", "conflict"))
        parts: List[str] = []
        if crash:
            parts.append(f"{crash} crash risk{'s' if crash != 1 else ''}")
        if unoff:
            parts.append(f"{unoff} Unofficial / Unverified")
        detail = " • ".join(parts) if parts else f"{cnt} active mod issue{'s' if cnt != 1 else ''}"
        self._text_lbl.setText(f"Mod Health Alert: {detail}")
        self._clean_btn.setEnabled(True)
        self._clean_btn.setText("Clean && Fix Mods")
        self.show()

    def set_cleaning(self, busy: bool) -> None:
        self._clean_btn.setEnabled(not busy)
        self._details_btn.setEnabled(not busy)
        self._clean_btn.setText("Cleaning..." if busy else "Clean && Fix Mods")


# ---------------------------------------------------------------------------
# Smart LowCore Crash Detector Dialog (Non-modal, safe teardown)
# ---------------------------------------------------------------------------


class CrashDetectorDialog(QDialog):
    """Shows classified crash details, collapsible short snippet, and other-launcher check."""

    open_support_requested = pyqtSignal(str, str)  # (tested_other_launcher, summary)

    _OTHER_CHOICES = (
        "Yes — works normally there",
        "Yes — also crashes there",
        "No — haven't tested yet",
    )

    def __init__(self, analysis: Dict[str, Any], theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._analysis = dict(analysis or {})
        self._theme = _merge_theme(theme)
        self._classification = str(self._analysis.get("classification") or "EXTERNAL_OR_SYSTEM")
        self._selected_choice: str = ""

        self.setModal(False)
        self.setWindowModality(Qt.WindowModality.NonModal)
        self.setWindowTitle(str(self._analysis.get("title") or "Crash Detector"))
        self.setMinimumWidth(520)
        self.setMaximumWidth(620)
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose, True)

        t = self._theme
        ac = t["accent"]
        ink = _ink(ac)
        self.setStyleSheet(
            f"QDialog {{ background: {t['bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 14px; }}"
            f"QLabel {{ background: transparent; color: {t['text']}; }}"
            f"QPlainTextEdit {{ background: {t['input_bg']}; color: {t['text_sub']}; border: 1px solid {t['border']}; "
            f"border-radius: 9px; padding: 8px; font-family: 'Cascadia Mono', 'Consolas', monospace; font-size: 10px; }}"
        )

        root = QVBoxLayout(self)
        root.setContentsMargins(20, 18, 20, 18)
        root.setSpacing(12)

        hdr = QLabel(str(self._analysis.get("title") or "Minecraft Crashed"))
        hdr.setFont(_sfont(13, 800))
        root.addWidget(hdr)

        expl = QLabel(str(self._analysis.get("explanation") or ""))
        expl.setWordWrap(True)
        expl.setFont(_sfont(9, 500))
        expl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
        root.addWidget(expl)

        tips = list(self._analysis.get("tips") or [])
        if tips:
            tips_box = QFrame(self)
            tips_box.setStyleSheet(
                f"QFrame {{ background: {_rgba(t['card_bg'], 0.9)}; border: 1px solid {t['border']}; border-radius: 10px; }}"
            )
            tbl = QVBoxLayout(tips_box)
            tbl.setContentsMargins(12, 10, 12, 10)
            tbl.setSpacing(5)
            tips_hdr = QLabel("Recommended Self-Help Steps" if self._classification != "LOWCORE_SUSPECTED" else "Quick Checks")
            tips_hdr.setFont(_sfont(9, 800))
            tbl.addWidget(tips_hdr)
            for tip in tips[:4]:
                tl = QLabel(f"• {tip}")
                tl.setWordWrap(True)
                tl.setFont(_sfont(9, 500))
                tl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
                tbl.addWidget(tl)
            root.addWidget(tips_box)

        # Other-launcher question ONLY for LOWCORE_SUSPECTED
        self._choice_btns: List[QPushButton] = []
        self._guidance_lbl: Optional[QLabel] = None
        if self._classification == "LOWCORE_SUSPECTED":
            q_box = QFrame(self)
            q_box.setStyleSheet(
                f"QFrame {{ background: {_rgba(ac, 0.08)}; border: 1px solid {_rgba(ac, 0.35)}; border-radius: 10px; }}"
            )
            ql = QVBoxLayout(q_box)
            ql.setContentsMargins(12, 10, 12, 10)
            ql.setSpacing(8)
            q_lbl = QLabel("Did you test the exact same Minecraft version, mods, and settings on another launcher?")
            q_lbl.setWordWrap(True)
            q_lbl.setFont(_sfont(9, 700))
            ql.addWidget(q_lbl)
            for opt in self._OTHER_CHOICES:
                b = QPushButton(opt, q_box)
                b.setFixedHeight(32)
                b.setCursor(Qt.CursorShape.PointingHandCursor)
                b.clicked.connect(lambda _c=False, v=opt: self._select_other_launcher(v))
                ql.addWidget(b)
                self._choice_btns.append(b)
            self._guidance_lbl = QLabel("")
            self._guidance_lbl.setWordWrap(True)
            self._guidance_lbl.setFont(_sfont(8, 600))
            self._guidance_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
            self._guidance_lbl.hide()
            ql.addWidget(self._guidance_lbl)
            root.addWidget(q_box)

        # Collapsible concise log snippet (collapsed by default; never 25 KB dump)
        snippet = str(self._analysis.get("snippet") or "").strip()
        self._snippet_edit: Optional[QPlainTextEdit] = None
        if snippet:
            self._snip_toggle = QPushButton("Show Technical Snippet ▾", self)
            self._snip_toggle.setCursor(Qt.CursorShape.PointingHandCursor)
            self._snip_toggle.setStyleSheet(
                f"QPushButton {{ background: transparent; color: {ac}; border: none; text-align: left; font-weight: 700; font-size: 11px; padding: 2px 0; }}"
            )
            self._snip_toggle.clicked.connect(self._toggle_snippet)
            root.addWidget(self._snip_toggle)

            self._snippet_edit = QPlainTextEdit(self)
            self._snippet_edit.setReadOnly(True)
            self._snippet_edit.setPlainText(snippet)
            self._snippet_edit.setFixedHeight(125)
            self._snippet_edit.hide()
            root.addWidget(self._snippet_edit)

        # Footer action buttons
        foot = QHBoxLayout()
        foot.setSpacing(8)
        foot.addStretch(1)

        self._support_btn: Optional[QPushButton] = None
        if self._classification == "LOWCORE_SUSPECTED":
            self._support_btn = QPushButton("Contact Support", self)
            self._support_btn.setFixedHeight(34)
            self._support_btn.setCursor(Qt.CursorShape.PointingHandCursor)
            self._support_btn.clicked.connect(self._on_open_support)
            foot.addWidget(self._support_btn)

        self._close_btn = QPushButton("Close", self)
        self._close_btn.setFixedHeight(34)
        self._close_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self._close_btn.setStyleSheet(
            f"QPushButton {{ background: {t['pill_bg']}; color: {t['text']}; border: 1px solid {t['border']}; "
            f"border-radius: 8px; padding: 0 16px; font-weight: 700; }}"
            f"QPushButton:hover {{ background: {t['pill_hover']}; }}"
        )
        self._close_btn.clicked.connect(self.close)
        foot.addWidget(self._close_btn)

        root.addLayout(foot)
        self._refresh_choice_styles()

    def _toggle_snippet(self) -> None:
        if self._snippet_edit is None:
            return
        vis = not self._snippet_edit.isVisible()
        self._snippet_edit.setVisible(vis)
        self._snip_toggle.setText("Hide Technical Snippet ▴" if vis else "Show Technical Snippet ▾")
        self.adjustSize()

    def _select_other_launcher(self, choice: str) -> None:
        self._selected_choice = choice
        self._refresh_choice_styles()
        if self._guidance_lbl is not None:
            if choice == "Yes — works normally there":
                self._guidance_lbl.setText(
                    "Confirmed launcher-specific! Click 'Open Support Ticket' below — we'll pre-fill your crash summary."
                )
            elif choice == "Yes — also crashes there":
                self._guidance_lbl.setText(
                    "Since it also crashes on another launcher, it's likely a mod, Java, or GPU issue rather than LowCore."
                )
            else:
                self._guidance_lbl.setText(
                    "Try testing the exact same version & mods on another launcher first if possible, or contact support below."
                )
            self._guidance_lbl.show()
            self.adjustSize()

    def _refresh_choice_styles(self) -> None:
        t = self._theme
        ac = t["accent"]
        ink = _ink(ac)
        for b in self._choice_btns:
            active = b.text() == self._selected_choice
            if active:
                b.setStyleSheet(
                    f"QPushButton {{ background: {_rgba(ac, 0.22)}; color: {t['text']}; "
                    f"border: 1.5px solid {ac}; border-radius: 8px; padding: 0 12px; font-weight: 800; text-align: left; }}"
                )
            else:
                b.setStyleSheet(
                    f"QPushButton {{ background: {t['pill_bg']}; color: {t['text_sub']}; "
                    f"border: 1px solid {t['border']}; border-radius: 8px; padding: 0 12px; font-weight: 600; text-align: left; }}"
                    f"QPushButton:hover {{ background: {t['pill_hover']}; color: {t['text']}; }}"
                )
        if self._support_btn is not None:
            highlight = self._selected_choice == "Yes — works normally there"
            if highlight:
                self._support_btn.setText("Open Support Ticket")
                self._support_btn.setStyleSheet(
                    f"QPushButton {{ background: {ac}; color: {ink}; border: none; "
                    f"border-radius: 8px; padding: 0 18px; font-weight: 800; }}"
                    f"QPushButton:hover {{ background: {t['accent_hover']}; }}"
                )
            else:
                self._support_btn.setText("Contact Support")
                self._support_btn.setStyleSheet(
                    f"QPushButton {{ background: {t['pill_bg']}; color: {t['text']}; "
                    f"border: 1px solid {t['border']}; border-radius: 8px; padding: 0 16px; font-weight: 700; }}"
                    f"QPushButton:hover {{ background: {t['pill_hover']}; }}"
                )

    def _on_open_support(self) -> None:
        choice = self._selected_choice or "No — haven't tested yet"
        summary = str(self._analysis.get("summary") or "LowCore-related crash detected")
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()
        release_stuck_mouse_state(self.parentWidget().window() if self.parentWidget() else None, release_win32_capture=False)
        self.open_support_requested.emit(choice, summary)
        super().accept()

    def closeEvent(self, event) -> None:
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()
        release_stuck_mouse_state(self.parentWidget().window() if self.parentWidget() else None, release_win32_capture=False)
        super().closeEvent(event)




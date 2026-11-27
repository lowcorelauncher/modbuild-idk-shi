"""
LowCore Shell Overlays, Rounded Frameless Chrome & Animated Dropdowns (PyQt6)

Provides:
- RoundedShellFrame / ShellBorderOverlay: 16px rounded frameless window shell styled with full ThemeManager palette.
- SmoothAnimatedStack: silky 190ms vertical-glide page transition without heavy blur effects.
- AnimatedDropdown: sleek QComboBox replacement with smooth 150ms pop-down animation, rounded frameless
  popup menu, theme colors, active indicator, and zero ugly native Windows gray dropdowns.
- InAppModalOverlay: rounded glass in-app dialogs (confirmations, info, instance editor, importer)
  with zero native Windows titlebar and zero exclamation marks.
- NotificationsDrawer: animated rounded popover anchored under the bell icon.
- InAppToast: animated bottom-right toast pill.
"""

from __future__ import annotations

import os
from typing import Any, Callable, Dict, List, Optional, Tuple

from PyQt6.QtCore import (
    QEasingCurve,
    QEvent,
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
    QFont,
    QFontMetrics,
    QIcon,
    QMouseEvent,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
)
from PyQt6.QtWidgets import (
    QApplication,
    QCheckBox,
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


def _sfont(pt: int, wt: int = 500) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Sans Serif"])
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
        "bg": "#090C10",
        "card_bg": "#121721",
        "border": "#1F2937",
        "text": "#F8FAFC",
        "text_sub": "#94A3B8",
        "accent": "#10B981",
        "accent_hover": "#059669",
        "pill_bg": "#161D29",
        "pill_hover": "#1E293B",
        "input_bg": "#0D1117",
        "dropdown_popup_bg": "#121721",
        "item_hover": "#1B2433",
        "accent_text": "#04130D",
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
    """Anti-aliased 1px rounded outline painted on top of the main shell frame."""

    def __init__(self, parent: QWidget):
        super().__init__(parent)
        self._radius = 16
        self._border_col = QColor(255, 255, 255, 28)
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setAttribute(Qt.WidgetAttribute.WA_NoSystemBackground, True)

    def set_radius(self, r: int) -> None:
        self._radius = max(0, int(r))
        self.update()

    def set_border_color(self, hex_str: str) -> None:
        c = _col(hex_str, 165)
        self._border_col = c
        self.update()

    def paintEvent(self, event) -> None:
        if self._radius <= 0:
            return
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(0.75, 0.75, -0.75, -0.75)
        p.setPen(QPen(self._border_col, 1.25))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawRoundedRect(r, float(self._radius), float(self._radius))
        p.end()


class RoundedShellFrame(QWidget):
    """Paints the true rounded background of the frameless translucent window."""

    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._radius = 16
        self._bg = QColor("#090C10")
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._border_overlay = ShellBorderOverlay(self)

    def set_radius(self, radius: int) -> None:
        self._radius = max(0, int(radius))
        self._border_overlay.set_radius(self._radius)
        self.update()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        t = _merge_theme(theme)
        self._bg = _col(t["bg"])
        self._border_overlay.set_border_color(t["border"])
        self.update()

    def set_bg(self, color: str) -> None:
        self._bg = _col(color)
        self.update()

    def resizeEvent(self, event) -> None:
        super().resizeEvent(event)
        self._border_overlay.setGeometry(self.rect())
        self._border_overlay.raise_()

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect())
        path = QPainterPath()
        if self._radius > 0:
            path.addRoundedRect(r.adjusted(0.5, 0.5, -0.5, -0.5), float(self._radius), float(self._radius))
        else:
            path.addRect(r)
        p.fillPath(path, self._bg)
        p.end()


# ---------------------------------------------------------------------------
# Smooth Animated Stacked Widget (Silky 190ms Vertical Glide)
# ---------------------------------------------------------------------------

class SmoothAnimatedStack(QStackedWidget):
    def __init__(self, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._slide_anim: Optional[QPropertyAnimation] = None

    def setCurrentIndex(self, index: int, animate: bool = True) -> None:  # type: ignore[override]
        if index < 0 or index >= self.count():
            return
        if index == self.currentIndex():
            return
        super().setCurrentIndex(index)
        if not animate:
            return
        w = self.currentWidget()
        if w is None or w.width() <= 0 or w.height() <= 0:
            return
        if self._slide_anim is not None:
            try:
                self._slide_anim.stop()
            except Exception:
                pass
        end_pos = QPoint(0, 0)
        start_pos = QPoint(0, 12)
        w.move(start_pos)
        anim = QPropertyAnimation(w, b"pos", self)
        anim.setDuration(190)
        anim.setStartValue(start_pos)
        anim.setEndValue(end_pos)
        anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._slide_anim = anim
        anim.start()


# ---------------------------------------------------------------------------
# Sleek Animated Dropdown (Replaces Native QComboBox Everywhere)
# ---------------------------------------------------------------------------

class _AnimatedDropdownPopup(QFrame):
    """Frameless rounded translucent dropdown popup with smooth slide-down expansion."""

    item_selected = pyqtSignal(int)
    closed = pyqtSignal()

    def __init__(self, theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(
            parent,
            Qt.WindowType.Popup | Qt.WindowType.FramelessWindowHint | Qt.WindowType.NoDropShadowWindowHint,
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self._theme = _merge_theme(theme)
        self._open_anim: Optional[QPropertyAnimation] = None
        self._buttons: List[QPushButton] = []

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
        self._inner.setStyleSheet("background: transparent;")
        self._lay = QVBoxLayout(self._inner)
        self._lay.setContentsMargins(2, 2, 2, 2)
        self._lay.setSpacing(2)
        self._scroll.setWidget(self._inner)
        root.addWidget(self._scroll)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(0.75, 0.75, -0.75, -0.75)
        bg = _col(self._theme["dropdown_popup_bg"], 250)
        bd = _col(self._theme["border"], 220)
        p.setBrush(bg)
        p.setPen(QPen(bd, 1.2))
        p.drawRoundedRect(r, 12.0, 12.0)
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

    def _pick(self, idx: int) -> None:
        self.item_selected.emit(idx)
        self.close()

    def open_animated(self, anchor_global: QPoint, width: int, target_h: int) -> None:
        screen = QApplication.screenAt(anchor_global) or QApplication.primaryScreen()
        avail = screen.availableGeometry() if screen else QRect(0, 0, 1920, 1080)
        w = max(140, width)
        h = min(target_h, max(120, avail.height() - 60))
        x = max(avail.left() + 8, min(anchor_global.x(), avail.right() - w - 8))
        y = anchor_global.y() + 4
        if y + h > avail.bottom() - 8:
            # Flip upward if not enough room below
            y = max(avail.top() + 8, anchor_global.y() - h - 42)

        start_rect = QRect(x, y, w, max(24, min(42, h)))
        end_rect = QRect(x, y, w, h)
        self.setGeometry(start_rect)
        self.show()

        if self._open_anim is not None:
            try:
                self._open_anim.stop()
            except Exception:
                pass
        anim = QPropertyAnimation(self, b"geometry", self)
        anim.setDuration(145)
        anim.setStartValue(start_rect)
        anim.setEndValue(end_rect)
        anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._open_anim = anim
        anim.start()

    def closeEvent(self, event) -> None:
        self.closed.emit()
        super().closeEvent(event)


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

    def _toggle_popup(self) -> None:
        if not self._items:
            return
        if self._popup is not None and self._popup.isVisible():
            self._popup.close()
            return
        pop = _AnimatedDropdownPopup(self._theme, self)
        pop.item_selected.connect(self.setCurrentIndex)
        pop.closed.connect(lambda: self._animate_chevron(False))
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
        self._dismiss_cb: Optional[Callable[[], None]] = None
        self._active_workers: List[Any] = []

        self._anim = QVariantAnimation(self)
        self._anim.setDuration(190)
        self._anim.setEasingCurve(QEasingCurve.Type.OutCubic)
        self._anim.valueChanged.connect(self._on_anim)
        self._anim.finished.connect(self._on_anim_done)

        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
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
        cx = (self.width() - w) // 2
        cy = int((self.height() - ch) // 2 + self._card_offset)
        self._card.move(cx, max(24, cy))

    def sync_bounds(self) -> None:
        if self.isVisible():
            self._position_card()

    def _on_anim(self, val: Any) -> None:
        v = float(val)
        self._dim_alpha = v * 0.62
        self._card_offset = (1.0 - v) * 16.0
        self._position_card()
        self.update()

    def _on_anim_done(self) -> None:
        if self._closing:
            self.hide()
            self._closing = False
            self._clear_card()

    def _present(self, min_w: int = 440, max_w: int = 560) -> None:
        self._closing = False
        self._apply_card_style()
        self._card.setMinimumWidth(min_w)
        self._card.setMaximumWidth(max_w)
        self._position_card()
        self.show()
        self.raise_()
        self._anim.stop()
        self._anim.setStartValue(0.0)
        self._anim.setEndValue(1.0)
        self._anim.start()

    def dismiss(self) -> None:
        if not self.isVisible() or self._closing:
            return
        self._closing = True
        cb = self._dismiss_cb
        self._dismiss_cb = None
        if cb:
            try:
                cb()
            except Exception:
                pass
        self._anim.stop()
        self._anim.setStartValue(self._dim_alpha / 0.62 if self._dim_alpha > 0 else 1.0)
        self._anim.setEndValue(0.0)
        self._anim.start()

    def mousePressEvent(self, event: QMouseEvent) -> None:
        if not self._card.geometry().contains(event.pos()):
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

    def show_instance_editor(
        self,
        initial: Optional[Dict[str, Any]],
        version_worker_cls: Any,
        on_save: Callable[[str, str, str], None],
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

        snap_chk = QCheckBox("Include snapshots && beta versions")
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
        self._active_workers.append(worker)
        worker.start()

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
            self.dismiss()
            QTimer.singleShot(10, lambda: on_save(nm, v, ld))

        btn_save.clicked.connect(_commit)
        row.addWidget(btn_cancel)
        row.addWidget(btn_save)
        self._card_lay.addLayout(row)
        self._present(min_w=430, max_w=480)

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
        inner.setStyleSheet("background: transparent;")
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
                chk = QCheckBox(f"{nm}  ({ldr} {ver})  —  {src}".replace("&", "&&"))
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
            self._active_workers.append(w)
            w.start()
        self._present(min_w=500, max_w=600)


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
        self._feed_box.setStyleSheet("background: transparent;")
        self._feed_l = QVBoxLayout(self._feed_box)
        self._feed_l.setContentsMargins(0, 0, 0, 0)
        self._feed_l.setSpacing(6)
        lay.addWidget(self._feed_box)

        self._cl_frame = QFrame()
        self._cl_frame.setObjectName("notifClBox")
        cl_l = QVBoxLayout(self._cl_frame)
        cl_l.setContentsMargins(12, 10, 12, 10)
        cl_l.setSpacing(6)
        self._cl_hdr = QLabel("WHAT'S NEW IN v1.3.3")
        self._cl_hdr.setFont(_sfont(8, 800))
        cl_l.addWidget(self._cl_hdr)
        self._cl_lbl = QLabel("")
        self._cl_lbl.setWordWrap(True)
        self._cl_lbl.setFont(_sfont(8, 500))
        cl_l.addWidget(self._cl_lbl)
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

"""
LowCore Built-In Settings View — Classic Horizontal Icon-Tab Bar on Modern LowCore UI (PyQt6)

Features:
- Classic LowCore horizontal icon-tab bar (General, Performance, Accounts, Discord & Privacy, Proxy, Updates & Safety).
- Full ThemeManager palette propagation (Royal Gold, LowCore Obsidian, Catppuccin, RGB themes, etc.).
- Sleek AnimatedDropdown everywhere (Theme, Memory Release, Language, RAM Presets, GC Mode, Proxy Type).
- Modern Account Cards showing real Minecraft 2D skin heads via AvatarService (no clunky plain list).
- Zero Premium clutter inside Settings (Premium, Horizon, Console, and Donations are dedicated main top-level tabs).
"""

from __future__ import annotations

import os
from typing import Any, Callable, Dict, List, Optional

from PyQt6.QtCore import Qt, QSize, QTimer, pyqtSignal
from PyQt6.QtGui import QColor, QFont, QIcon, QPainter, QPainterPath, QPen, QPixmap
from PyQt6.QtWidgets import (
    QApplication,
    QCheckBox,
    QFileDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPushButton,
    QScrollArea,
    QSpinBox,
    QStackedWidget,
    QVBoxLayout,
    QWidget,
)

from core.avatar_service import AvatarService
from core.theme_manager import ThemeManager
from core.version import APP_VERSION
from ui.shell_overlays import AnimatedDropdown

RAM_PRESETS = [
    ("Auto-Detect (Recommended)", 0),
    ("2048 MB  (2 GB — Light)", 2048),
    ("4096 MB  (4 GB — Recommended)", 4096),
    ("6144 MB  (6 GB — Modded)", 6144),
    ("8192 MB  (8 GB — High-End)", 8192),
    ("12288 MB  (12 GB — Ultra)", 12288),
    ("16384 MB  (16 GB — Extreme)", 16384),
]

MEM_MODES = [
    ("Minimize to System Tray & Trim RAM (Recommended)", "tray"),
    ("Minimize to Taskbar & Trim RAM", "minimize"),
    ("Close Launcher & Relaunch After Exit", "close"),
    ("Keep Launcher Open", "keep"),
]

LANG_OPTIONS = [
    ("English", "en"),
    ("Español", "es"),
    ("Français", "fr"),
    ("Deutsch", "de"),
    ("Português", "pt"),
    ("Русский", "ru"),
    ("日本語", "ja"),
    ("中文", "zh"),
]


def _sfont(pt: int, wt: int = 500) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Sans Serif"])
    f.setPointSize(pt)
    f.setWeight(QFont.Weight(wt))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    return f


def _col(h: str, a: int = 255) -> QColor:
    c = QColor(h)
    if not c.isValid():
        c = QColor("#10B981")
    c.setAlpha(max(0, min(255, a)))
    return c


def _rgba(h: str, a: float) -> str:
    c = _col(h)
    return f"rgba({c.red()}, {c.green()}, {c.blue()}, {a:.3f})"


def _ink(h: str) -> str:
    c = _col(h)
    return "#06110E" if (0.299 * c.red() + 0.587 * c.green() + 0.114 * c.blue()) >= 148 else "#F8FAFC"


def _merge_theme(theme: Optional[Dict[str, Any]]) -> Dict[str, Any]:
    out = {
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
    if isinstance(theme, dict):
        out.update(theme)
    if not out.get("accent_text"):
        out["accent_text"] = _ink(out["accent"])
    return out


class _ClassicSettingsTabBtn(QPushButton):
    """Horizontal icon+label pill tab matching Classic LowCore Settings with glowing bottom bar."""

    def __init__(
        self,
        key: str,
        label: str,
        icon_kind: str,
        icon_fn: Callable[[str, str, int], QPixmap],
        parent: Optional[QWidget] = None,
    ):
        super().__init__(label.replace("&", "&&"), parent)
        self.key = key
        self._icon_kind = icon_kind
        self._icon_fn = icon_fn
        self._active = False
        self._theme = _merge_theme(None)
        self.setCursor(Qt.CursorShape.PointingHandCursor)
        self.setFixedHeight(38)
        self.setFont(_sfont(9, 700))
        self.setIconSize(QSize(15, 15))

    def set_state(self, active: bool, theme: Dict[str, Any]) -> None:
        self._active = active
        self._theme = _merge_theme(theme)
        t = self._theme
        ac = t["accent"]
        ic_col = ac if active else t["text_sub"]
        self.setIcon(QIcon(self._icon_fn(self._icon_kind, ic_col, 15)))
        if active:
            self.setStyleSheet(
                f"QPushButton {{ background: {_rgba(ac, 0.14)}; color: {t['text']}; "
                f"border: 1px solid {_rgba(ac, 0.55)}; border-radius: 10px; padding: 0 14px; font-weight: 800; }}"
            )
        else:
            self.setStyleSheet(
                f"QPushButton {{ background: transparent; color: {t['text_sub']}; "
                f"border: 1px solid transparent; border-radius: 10px; padding: 0 14px; font-weight: 600; }}"
                f"QPushButton:hover {{ background: {t['pill_hover']}; color: {t['text']}; }}"
            )
        self.update()

    def paintEvent(self, event) -> None:
        super().paintEvent(event)
        if self._active:
            p = QPainter(self)
            p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
            p.setPen(Qt.PenStyle.NoPen)
            p.setBrush(_col(self._theme["accent"]))
            bar_w = max(24, self.width() - 30)
            p.drawRoundedRect((self.width() - bar_w) // 2, self.height() - 4, bar_w, 3, 1.5, 1.5)
            p.end()


class BuiltInSettingsView(QWidget):
    """Built-in Settings page styled with Classic LowCore horizontal icon tabs & full theme support."""

    back_requested = pyqtSignal()
    settings_saved = pyqtSignal()
    accounts_changed = pyqtSignal()
    open_classic_requested = pyqtSignal()
    scan_risky_requested = pyqtSignal()
    toast_requested = pyqtSignal(str)
    _avatar_ready_sig = pyqtSignal()

    def __init__(
        self,
        cfg_mgr: Any,
        base_dir: str,
        theme: Dict[str, Any],
        changelog_text: str,
        icon_fn: Callable[[str, str, int], QPixmap],
        helpers: Dict[str, Callable],
        worker_classes: Dict[str, Any],
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self.cfg = cfg_mgr
        self.base_dir = base_dir
        self._theme = _merge_theme(theme)
        self._changelog = changelog_text
        self._icon_fn = icon_fn
        self._helpers = helpers
        self._workers = worker_classes
        self._current_section = "general"
        self._dropdowns: List[AnimatedDropdown] = []
        self._login_worker: Any = None
        self._upd_worker: Any = None
        self._apply_worker: Any = None
        self._avatar_ready_sig.connect(self._refresh_accounts_ui)

        self.setObjectName("settingsRoot")

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 20, 32, 22)
        root.setSpacing(14)

        # ---- Top Header Row ----
        hdr = QHBoxLayout()
        hdr.setSpacing(12)
        self.btn_back = QPushButton("  Back")
        self.btn_back.setObjectName("ghostBtn")
        self.btn_back.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_back.setFixedHeight(34)
        self.btn_back.setFont(_sfont(9, 700))
        self.btn_back.clicked.connect(self.back_requested.emit)
        hdr.addWidget(self.btn_back)

        self._title_lbl = QLabel("Settings")
        self._title_lbl.setFont(_mfont := _sfont(22, 800))
        hdr.addWidget(self._title_lbl)

        self._ver_pill = QLabel(f"v{APP_VERSION}")
        self._ver_pill.setFont(_sfont(8, 800))
        hdr.addWidget(self._ver_pill)
        hdr.addStretch(1)

        self.btn_classic = QPushButton("Open Classic UI")
        self.btn_classic.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_classic.setFixedHeight(36)
        self.btn_classic.clicked.connect(self.open_classic_requested.emit)
        hdr.addWidget(self.btn_classic)

        self.btn_save = QPushButton("Save Settings")
        self.btn_save.setObjectName("settingsPrimaryBtn")
        self.btn_save.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_save.setFixedHeight(36)
        self.btn_save.clicked.connect(self._save_all)
        hdr.addWidget(self.btn_save)
        root.addLayout(hdr)

        # ---- Classic LowCore Horizontal Icon-Tab Bar (Image 6!) ----
        self.tab_bar_card = QFrame()
        self.tab_bar_card.setObjectName("settingsTabBar")
        tb_l = QHBoxLayout(self.tab_bar_card)
        tb_l.setContentsMargins(8, 6, 8, 6)
        tb_l.setSpacing(6)

        self._nav_btns: Dict[str, _ClassicSettingsTabBtn] = {}
        self._section_order = [
            ("general", "General", "gear"),
            ("performance", "Performance", "sliders"),
            ("accounts", "Accounts", "user"),
            ("discord", "Discord & Privacy", "bell"),
            ("proxy", "Proxy", "shield"),
            ("updates", "Updates & Safety", "refresh"),
        ]
        for key, lbl, ico in self._section_order:
            btn = _ClassicSettingsTabBtn(key, lbl, ico, self._icon_fn)
            btn.clicked.connect(lambda _c=False, k=key: self.select_section(k))
            self._nav_btns[key] = btn
            tb_l.addWidget(btn)
        tb_l.addStretch(1)
        root.addWidget(self.tab_bar_card)

        # ---- Content Stack ----
        self.stack = QStackedWidget()
        self.stack.addWidget(self._wrap_scroll(self._build_general_page()))
        self.stack.addWidget(self._wrap_scroll(self._build_performance_page()))
        self.stack.addWidget(self._wrap_scroll(self._build_accounts_page()))
        self.stack.addWidget(self._wrap_scroll(self._build_discord_page()))
        self.stack.addWidget(self._wrap_scroll(self._build_proxy_page()))
        self.stack.addWidget(self._wrap_scroll(self._build_updates_page()))
        root.addWidget(self.stack, 1)

        self.set_theme(self._theme)
        self.sync_from_config()
        self.select_section("general")

    def _wrap_scroll(self, widget: QWidget) -> QScrollArea:
        sc = QScrollArea()
        sc.setWidgetResizable(True)
        sc.setFrameShape(QFrame.Shape.NoFrame)
        sc.setHorizontalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        sc.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        sc.viewport().setAutoFillBackground(False)
        widget.setStyleSheet("background: transparent;")
        sc.setWidget(widget)
        return sc

    def _make_card(self, title: str, subtitle: str = "") -> tuple[QFrame, QVBoxLayout]:
        card = QFrame()
        card.setObjectName("settingsCard")
        lay = QVBoxLayout(card)
        lay.setContentsMargins(22, 18, 22, 18)
        lay.setSpacing(12)
        t_lbl = QLabel(title)
        t_lbl.setFont(_sfont(13, 800))
        t_lbl.setObjectName("cardTitle")
        lay.addWidget(t_lbl)
        if subtitle:
            s_lbl = QLabel(subtitle)
            s_lbl.setFont(_sfont(9, 500))
            s_lbl.setObjectName("cardSub")
            s_lbl.setWordWrap(True)
            lay.addWidget(s_lbl)
        return card, lay

    def _make_dropdown(self) -> AnimatedDropdown:
        dd = AnimatedDropdown(self._theme)
        self._dropdowns.append(dd)
        return dd

    def _field_lbl(self, text: str) -> QLabel:
        l = QLabel(text)
        l.setFont(_sfont(9, 700))
        l.setObjectName("cardSub")
        return l

    # ---- 0. General ----
    def _build_general_page(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 4, 4, 16)
        lay.setSpacing(14)

        card, cl = self._make_card(
            "General Preferences",
            "Choose your theme, memory behavior, language, and Minecraft data directory.",
        )

        cl.addWidget(self._field_lbl("Color Theme"))
        self.theme_cb = self._make_dropdown()
        for name in ThemeManager.THEMES.keys():
            self.theme_cb.addItem(name, name)
        cl.addWidget(self.theme_cb)

        cl.addWidget(self._field_lbl("Memory Release on Game Launch"))
        self.mem_cb = self._make_dropdown()
        for lbl, key in MEM_MODES:
            self.mem_cb.addItem(lbl, key)
        cl.addWidget(self.mem_cb)

        cl.addWidget(self._field_lbl("Language"))
        self.lang_cb = self._make_dropdown()
        for lbl, code in LANG_OPTIONS:
            self.lang_cb.addItem(lbl, code)
        cl.addWidget(self.lang_cb)

        cl.addWidget(self._field_lbl("Minecraft Game Directory"))
        dir_row = QHBoxLayout()
        dir_row.setSpacing(8)
        self.dir_in = QLineEdit()
        self.dir_in.setFixedHeight(38)
        dir_row.addWidget(self.dir_in, 1)
        btn_br = QPushButton("Browse...")
        btn_br.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_br.setFixedHeight(38)
        btn_br.clicked.connect(self._browse_dir)
        dir_row.addWidget(btn_br)
        cl.addLayout(dir_row)

        lay.addWidget(card)
        lay.addStretch(1)
        return w

    # ---- 1. Performance (Clean, RAM Preset Dropdown — NO Premium Auto-Join!) ----
    def _build_performance_page(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 4, 4, 16)
        lay.setSpacing(14)

        card, cl = self._make_card(
            "Performance & JVM Tuning",
            "Configure allocated RAM presets, garbage collector, CPU threads, and launch resolution.",
        )

        cl.addWidget(self._field_lbl("Allocated Memory (RAM)"))
        self.ram_cb = self._make_dropdown()
        for lbl, mb in RAM_PRESETS:
            self.ram_cb.addItem(lbl, mb)
        cl.addWidget(self.ram_cb)

        self.chk_multicore = QCheckBox("Enable Multicore CPU Optimization")
        self.chk_multicore.setFont(_sfont(9, 700))
        cl.addWidget(self.chk_multicore)

        gc_row = QHBoxLayout()
        gc_row.setSpacing(14)
        gc_col = QVBoxLayout()
        gc_col.setSpacing(6)
        gc_col.addWidget(self._field_lbl("Garbage Collector (GC Mode)"))
        self.gc_cb = self._make_dropdown()
        for lbl, val in (
            ("Auto (Best for Java Version)", "auto"),
            ("G1GC (Balanced Low Pause)", "g1gc"),
            ("ZGC (Ultra-Low Latency — Java 21+)", "zgc"),
            ("Shenandoah (Low Pause)", "shenandoah"),
        ):
            self.gc_cb.addItem(lbl, val)
        gc_col.addWidget(self.gc_cb)
        gc_row.addLayout(gc_col, 2)

        core_col = QVBoxLayout()
        core_col.setSpacing(6)
        core_col.addWidget(self._field_lbl("CPU Threads (0 = Auto)"))
        self.cores_spin = QSpinBox()
        self.cores_spin.setRange(0, 64)
        self.cores_spin.setFixedHeight(38)
        core_col.addWidget(self.cores_spin)
        gc_row.addLayout(core_col, 1)
        cl.addLayout(gc_row)

        cl.addWidget(self._field_lbl("Custom Game Resolution"))
        res_row = QHBoxLayout()
        res_row.setSpacing(10)
        self.chk_res = QCheckBox("Override Window Size")
        self.chk_res.setFont(_sfont(9, 600))
        res_row.addWidget(self.chk_res)
        self.res_w = QSpinBox()
        self.res_w.setRange(640, 7680)
        self.res_w.setFixedHeight(36)
        self.res_w.setFixedWidth(110)
        res_row.addWidget(self.res_w)
        x_lbl = QLabel("×")
        x_lbl.setFont(_sfont(11, 700))
        res_row.addWidget(x_lbl)
        self.res_h = QSpinBox()
        self.res_h.setRange(480, 4320)
        self.res_h.setFixedHeight(36)
        self.res_h.setFixedWidth(110)
        res_row.addWidget(self.res_h)
        res_row.addStretch(1)
        cl.addLayout(res_row)

        lay.addWidget(card)
        lay.addStretch(1)
        return w

    # ---- 2. Accounts (Modern Cards with Real Minecraft 2D Skin Heads!) ----
    def _build_accounts_page(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 4, 4, 16)
        lay.setSpacing(14)

        # Saved Accounts Cards Container
        acc_card, acl = self._make_card(
            "Player Accounts",
            "Switch between Microsoft & Offline Minecraft accounts with live 2D skin avatars.",
        )
        self.acc_cards_box = QWidget()
        self.acc_cards_box.setStyleSheet("background: transparent;")
        self.acc_cards_lay = QVBoxLayout(self.acc_cards_box)
        self.acc_cards_lay.setContentsMargins(0, 0, 0, 0)
        self.acc_cards_lay.setSpacing(8)
        acl.addWidget(self.acc_cards_box)
        lay.addWidget(acc_card)

        # Add Microsoft & Offline Row
        add_row = QHBoxLayout()
        add_row.setSpacing(14)

        # Microsoft Card
        ms_card, msl = self._make_card(
            "Sign in with Microsoft",
            "Official Microsoft OAuth Device Code sign-in — code copies to clipboard automatically.",
        )
        self.btn_ms_login = QPushButton("Sign in with Microsoft")
        self.btn_ms_login.setObjectName("settingsPrimaryBtn")
        self.btn_ms_login.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_ms_login.setFixedHeight(40)
        self.btn_ms_login.clicked.connect(self._start_ms_login)
        msl.addWidget(self.btn_ms_login)

        self.ms_code_row = QFrame()
        self.ms_code_row.setObjectName("codePillBox")
        mcr = QHBoxLayout(self.ms_code_row)
        mcr.setContentsMargins(12, 8, 10, 8)
        self.ms_code_lbl = QLabel("")
        self.ms_code_lbl.setFont(_sfont(11, 800))
        self.ms_code_lbl.setTextInteractionFlags(Qt.TextInteractionFlag.TextSelectableByMouse)
        mcr.addWidget(self.ms_code_lbl, 1)
        btn_cp = QPushButton("Copy Code")
        btn_cp.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_cp.setFixedHeight(28)
        btn_cp.clicked.connect(lambda: (QApplication.clipboard().setText(self._last_ms_code), self.toast_requested.emit("Device code copied!")))
        mcr.addWidget(btn_cp)
        self.ms_code_row.hide()
        msl.addWidget(self.ms_code_row)

        self._last_ms_code = ""
        self.ms_status = QLabel("Ready to sign in.")
        self.ms_status.setFont(_sfont(8, 600))
        self.ms_status.setObjectName("cardSub")
        self.ms_status.setWordWrap(True)
        msl.addWidget(self.ms_status)
        msl.addStretch(1)
        add_row.addWidget(ms_card, 1)

        # Offline Card
        off_card, ofl = self._make_card(
            "Add Offline Profile",
            "Play singleplayer or offline LAN worlds without a Microsoft account.",
        )
        self.off_input = QLineEdit()
        self.off_input.setPlaceholderText("Offline username (3–16 characters)...")
        self.off_input.setFixedHeight(38)
        ofl.addWidget(self.off_input)
        btn_off = QPushButton("Add Offline Account")
        btn_off.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_off.setFixedHeight(38)
        btn_off.clicked.connect(self._add_offline)
        ofl.addWidget(btn_off)
        ofl.addStretch(1)
        add_row.addWidget(off_card, 1)

        lay.addLayout(add_row)
        lay.addStretch(1)
        return w

    # ---- 3. Discord & Privacy ----
    def _build_discord_page(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 4, 4, 16)
        lay.setSpacing(14)

        card, cl = self._make_card(
            "Discord Rich Presence & Privacy",
            "Control what LowCore displays on your Discord profile while browsing or playing.",
        )
        self.chk_rpc = QCheckBox("Enable Discord Rich Presence")
        self.chk_rpc.setFont(_sfont(10, 700))
        cl.addWidget(self.chk_rpc)
        self.chk_rpc_inst = QCheckBox("Show active instance && Minecraft version in status")
        self.chk_rpc_inst.setFont(_sfont(9, 600))
        cl.addWidget(self.chk_rpc_inst)
        lay.addWidget(card)
        lay.addStretch(1)
        return w

    # ---- 4. Proxy ----
    def _build_proxy_page(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 4, 4, 16)
        lay.setSpacing(14)

        card, cl = self._make_card(
            "Network Proxy",
            "Optional HTTP or SOCKS5 proxy for Modrinth downloads, skin sync, and Minecraft auth.",
        )
        self.chk_proxy = QCheckBox("Enable Custom Network Proxy")
        self.chk_proxy.setFont(_sfont(10, 700))
        cl.addWidget(self.chk_proxy)

        row = QHBoxLayout()
        row.setSpacing(10)
        self.proxy_type = self._make_dropdown()
        for pt in ("HTTP", "HTTPS", "SOCKS5"):
            self.proxy_type.addItem(pt, pt)
        self.proxy_type.setFixedWidth(130)
        row.addWidget(self.proxy_type)

        self.proxy_host = QLineEdit()
        self.proxy_host.setPlaceholderText("Proxy host (e.g. 127.0.0.1)")
        self.proxy_host.setFixedHeight(38)
        row.addWidget(self.proxy_host, 1)

        self.proxy_port = QSpinBox()
        self.proxy_port.setRange(1, 65535)
        self.proxy_port.setValue(8080)
        self.proxy_port.setFixedHeight(38)
        self.proxy_port.setFixedWidth(100)
        row.addWidget(self.proxy_port)
        cl.addLayout(row)

        lay.addWidget(card)
        lay.addStretch(1)
        return w

    # ---- 5. Updates & Safety ----
    def _build_updates_page(self) -> QWidget:
        w = QWidget()
        lay = QVBoxLayout(w)
        lay.setContentsMargins(0, 4, 4, 16)
        lay.setSpacing(14)

        upd_card, ucl = self._make_card(
            f"LowCore Updates (Current: v{APP_VERSION})",
            "Check for the latest LowCore Client release or review v1.3.3 changes.",
        )
        self.upd_status = QLabel("Click Check for Updates to query the latest release.")
        self.upd_status.setFont(_sfont(9, 600))
        self.upd_status.setObjectName("cardSub")
        self.upd_status.setWordWrap(True)
        ucl.addWidget(self.upd_status)

        u_btns = QHBoxLayout()
        u_btns.setSpacing(10)
        self.btn_chk_upd = QPushButton("Check for Updates")
        self.btn_chk_upd.setObjectName("settingsPrimaryBtn")
        self.btn_chk_upd.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_chk_upd.setFixedHeight(38)
        self.btn_chk_upd.clicked.connect(self._check_updates)
        u_btns.addWidget(self.btn_chk_upd)

        self.btn_apply_upd = QPushButton("Download && Install Update")
        self.btn_apply_upd.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_apply_upd.setFixedHeight(38)
        self.btn_apply_upd.hide()
        self.btn_apply_upd.clicked.connect(self._apply_update)
        u_btns.addWidget(self.btn_apply_upd)
        u_btns.addStretch(1)
        ucl.addLayout(u_btns)

        cl_lbl = QLabel(self._changelog.strip())
        cl_lbl.setWordWrap(True)
        cl_lbl.setFont(_sfont(9, 500))
        cl_lbl.setObjectName("codePillBox")
        ucl.addWidget(cl_lbl)
        lay.addWidget(upd_card)

        safe_card, scl = self._make_card(
            "Multiplayer Ban-Risk Mod Scanner",
            "Scan all LowCore instances for optimization mods (BadOptimizations, Debugify, Krypton, etc.) that strict anticheats may flag.",
        )
        btn_scan = QPushButton("Scan Instances for Risky Mods")
        btn_scan.setCursor(Qt.CursorShape.PointingHandCursor)
        btn_scan.setFixedHeight(38)
        btn_scan.clicked.connect(self.scan_risky_requested.emit)
        scl.addWidget(btn_scan, 0, Qt.AlignmentFlag.AlignLeft)
        lay.addWidget(safe_card)
        lay.addStretch(1)
        return w

    # ---- Navigation & Theming ----
    def select_section(self, key: str) -> None:
        idx_map = {k: i for i, (k, _, _) in enumerate(self._section_order)}
        if key not in idx_map:
            key = "general"
        self._current_section = key
        self.stack.setCurrentIndex(idx_map[key])
        for k, btn in self._nav_btns.items():
            btn.set_state(k == key, self._theme)
        if key == "accounts":
            self._refresh_accounts_ui()

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = _merge_theme(theme)
        t = self._theme
        ac = t["accent"]
        ink = t["accent_text"]

        self._title_lbl.setStyleSheet(f"color: {t['text']}; background: transparent;")
        self._ver_pill.setStyleSheet(
            f"background: {_rgba(ac, 0.16)}; color: {ac}; border: 1px solid {_rgba(ac, 0.45)}; "
            f"border-radius: 10px; padding: 3px 10px;"
        )
        self.btn_back.setIcon(QIcon(self._icon_fn("back", t["text_sub"], 14)))
        for dd in self._dropdowns:
            dd.set_theme(t)
        for k, btn in self._nav_btns.items():
            btn.set_state(k == self._current_section, t)

        self.setStyleSheet(
            f"QWidget#settingsRoot {{ background: transparent; }}"
            f"QFrame#settingsTabBar {{ background: {t['card_bg']}; border: 1px solid {t['border']}; border-radius: 14px; }}"
            f"QFrame#settingsCard {{ background: {t['card_bg']}; border: 1px solid {t['border']}; border-radius: 14px; }}"
            f"QFrame#accRowCard {{ background: {t['input_bg']}; border: 1px solid {t['border']}; border-radius: 12px; }}"
            f"QFrame#accRowCardActive {{ background: {_rgba(ac, 0.10)}; border: 1px solid {_rgba(ac, 0.55)}; border-radius: 12px; }}"
            f"QFrame#codePillBox, QLabel#codePillBox {{ background: {t['input_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 10px; padding: 10px 12px; }}"
            f"QLabel#cardTitle {{ color: {t['text']}; background: transparent; }}"
            f"QLabel#cardSub {{ color: {t['text_sub']}; background: transparent; }}"
            f"QLineEdit, QSpinBox {{ background: {t['input_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 6px 12px; }}"
            f"QLineEdit:focus, QSpinBox:focus {{ border-color: {ac}; }}"
            f"QPushButton {{ background: {t['pill_bg']}; color: {t['text']}; border: 1px solid {t['border']}; border-radius: 9px; padding: 0 15px; font-weight: 700; }}"
            f"QPushButton:hover {{ background: {t['pill_hover']}; border-color: {_rgba(ac, 0.45)}; }}"
            f"QPushButton#ghostBtn {{ background: transparent; color: {t['text_sub']}; border: none; padding: 0 8px; }}"
            f"QPushButton#ghostBtn:hover {{ color: {t['text']}; }}"
            f"QPushButton#settingsPrimaryBtn {{ background: {ac}; color: {ink}; border: none; font-weight: 800; padding: 0 18px; }}"
            f"QPushButton#settingsPrimaryBtn:hover {{ background: {t['accent_hover']}; }}"
            f"QPushButton#dangerBtn {{ background: rgba(239,68,68,0.14); color: #FCA5A5; border: 1px solid rgba(239,68,68,0.42); font-weight: 700; padding: 0 12px; }}"
            f"QPushButton#dangerBtn:hover {{ background: rgba(239,68,68,0.26); color: #FFFFFF; }}"
            f"QCheckBox {{ color: {t['text']}; spacing: 8px; background: transparent; }}"
            f"QCheckBox::indicator {{ width: 17px; height: 17px; border-radius: 5px; border: 1px solid {t['border']}; background: {t['input_bg']}; }}"
            f"QCheckBox::indicator:checked {{ background: {ac}; border-color: {ac}; }}"
        )
        self._refresh_accounts_ui()

    def set_accent(self, accent: str) -> None:
        self._theme["accent"] = accent
        self._theme["accent_text"] = _ink(accent)
        self.set_theme(self._theme)

    # ---- Sync & Save ----
    def sync_from_config(self) -> None:
        cur_theme = str(self.cfg.get("theme", "LowCore Obsidian"))
        if self.theme_cb.findText(cur_theme) >= 0:
            self.theme_cb.setCurrentText(cur_theme)

        mem_mode = str(self.cfg.get("launcher_behavior", "tray"))
        mi = self.mem_cb.findData(mem_mode)
        self.mem_cb.setCurrentIndex(mi if mi >= 0 else 0)

        lang = str(self.cfg.get("language", "en"))
        li = self.lang_cb.findData(lang)
        self.lang_cb.setCurrentIndex(li if li >= 0 else 0)

        self.dir_in.setText(str(self.cfg.get("game_dir") or self.base_dir))

        ram_val = int(self.cfg.get("allocated_ram_mb", 0) or 0)
        ri = self.ram_cb.findData(ram_val)
        if ri < 0:
            # Find nearest preset
            nearest_i = min(range(len(RAM_PRESETS)), key=lambda i: abs(RAM_PRESETS[i][1] - ram_val))
            ri = nearest_i
        self.ram_cb.setCurrentIndex(ri)

        self.chk_multicore.setChecked(bool(self.cfg.get("multicore_optimization", True)))
        gc_val = str(self.cfg.get("gc_mode", "auto")).lower()
        gi = self.gc_cb.findData(gc_val)
        self.gc_cb.setCurrentIndex(gi if gi >= 0 else 0)
        self.cores_spin.setValue(int(self.cfg.get("cpu_cores", 0) or 0))

        self.chk_res.setChecked(bool(self.cfg.get("custom_resolution_enabled", False)))
        self.res_w.setValue(int(self.cfg.get("custom_res_width", 1280) or 1280))
        self.res_h.setValue(int(self.cfg.get("custom_res_height", 720) or 720))

        self.chk_rpc.setChecked(bool(self.cfg.get("discord_rpc_enabled", True)))
        self.chk_rpc_inst.setChecked(bool(self.cfg.get("discord_rpc_show_instance", True)))

        self.chk_proxy.setChecked(bool(self.cfg.get("proxy_enabled", False)))
        pt = str(self.cfg.get("proxy_type", "HTTP")).upper()
        pi = self.proxy_type.findData(pt)
        self.proxy_type.setCurrentIndex(pi if pi >= 0 else 0)
        self.proxy_host.setText(str(self.cfg.get("proxy_host", "")))
        self.proxy_port.setValue(int(self.cfg.get("proxy_port", 8080) or 8080))

        self._refresh_accounts_ui()

    def _browse_dir(self) -> None:
        d = QFileDialog.getExistingDirectory(self, "Select Minecraft Directory", self.dir_in.text() or self.base_dir)
        if d:
            self.dir_in.setText(d)

    def _save_all(self) -> None:
        self.cfg.set("theme", self.theme_cb.currentText() or "LowCore Obsidian")
        self.cfg.set("launcher_behavior", self.mem_cb.currentData() or "tray")
        self.cfg.set("language", self.lang_cb.currentData() or "en")
        if self.dir_in.text().strip():
            self.cfg.set("game_dir", self.dir_in.text().strip())

        self.cfg.set("allocated_ram_mb", int(self.ram_cb.currentData() or 0))
        self.cfg.set("multicore_optimization", self.chk_multicore.isChecked())
        self.cfg.set("gc_mode", self.gc_cb.currentData() or "auto")
        self.cfg.set("cpu_cores", int(self.cores_spin.value()))

        self.cfg.set("custom_resolution_enabled", self.chk_res.isChecked())
        self.cfg.set("custom_res_width", int(self.res_w.value()))
        self.cfg.set("custom_res_height", int(self.res_h.value()))

        self.cfg.set("discord_rpc_enabled", self.chk_rpc.isChecked())
        self.cfg.set("discord_rpc_show_instance", self.chk_rpc_inst.isChecked())

        self.cfg.set("proxy_enabled", self.chk_proxy.isChecked())
        self.cfg.set("proxy_type", self.proxy_type.currentData() or "HTTP")
        self.cfg.set("proxy_host", self.proxy_host.text().strip())
        self.cfg.set("proxy_port", int(self.proxy_port.value()))

        self._helpers["save_cfg"](self.cfg)
        self._helpers["apply_proxy"](self.cfg)
        self.toast_requested.emit("Settings saved!")
        self.settings_saved.emit()

    # ---- Accounts Cards (With Live Minecraft 2D Skin Heads!) ----
    def _refresh_accounts_ui(self) -> None:
        while self.acc_cards_lay.count():
            it = self.acc_cards_lay.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        t = self._theme
        ac = t["accent"]
        accounts = self._helpers["get_accounts"](self.cfg)
        active = self._helpers["get_active"](self.cfg)
        active_name = (active or {}).get("name", "")

        if not accounts:
            empty = QLabel("No accounts added yet. Sign in with Microsoft or add an Offline profile below.")
            empty.setFont(_sfont(9, 600))
            empty.setObjectName("cardSub")
            self.acc_cards_lay.addWidget(empty)
            return

        for key, acc in accounts.items():
            name = str(acc.get("name", key))
            atype = "Microsoft" if acc.get("type") in ("ms", "microsoft") else "Offline"
            is_act = (name == active_name)

            row = QFrame()
            row.setObjectName("accRowCardActive" if is_act else "accRowCard")
            rl = QHBoxLayout(row)
            rl.setContentsMargins(14, 10, 14, 10)
            rl.setSpacing(12)

            # Crisp 36x36 Minecraft 2D Skin Head
            head_lbl = QLabel()
            head_lbl.setFixedSize(36, 36)
            head_lbl.setStyleSheet(f"border-radius: 8px; background: {t['pill_bg']};")
            pix = AvatarService.get_avatar(
                acc,
                size=36,
                blocking=False,
                on_ready=lambda: self._avatar_ready_sig.emit(),
            )
            if pix and not pix.isNull():
                head_lbl.setPixmap(pix)
            rl.addWidget(head_lbl)

            info = QVBoxLayout()
            info.setSpacing(2)
            name_row = QHBoxLayout()
            name_row.setSpacing(8)
            n_lbl = QLabel(name)
            n_lbl.setFont(_sfont(11, 800))
            n_lbl.setStyleSheet(f"color: {t['text']}; background: transparent;")
            name_row.addWidget(n_lbl)

            type_pill = QLabel(atype)
            type_pill.setFont(_sfont(8, 700))
            type_pill.setStyleSheet(
                f"background: {t['pill_bg']}; color: {t['text_sub']}; border: 1px solid {t['border']}; "
                f"border-radius: 6px; padding: 1px 8px;"
            )
            name_row.addWidget(type_pill)

            if is_act:
                act_pill = QLabel("ACTIVE")
                act_pill.setFont(_sfont(7, 800))
                act_pill.setStyleSheet(
                    f"background: {_rgba(ac, 0.2)}; color: {ac}; border: 1px solid {_rgba(ac, 0.5)}; "
                    f"border-radius: 6px; padding: 1px 8px;"
                )
                name_row.addWidget(act_pill)
            name_row.addStretch(1)
            info.addLayout(name_row)

            sub_lbl = QLabel("Authenticated Mojang / Xbox Live Profile" if atype == "Microsoft" else "Offline Local Minecraft Profile")
            sub_lbl.setFont(_sfont(8, 500))
            sub_lbl.setStyleSheet(f"color: {t['text_sub']}; background: transparent;")
            info.addWidget(sub_lbl)
            rl.addLayout(info, 1)

            if not is_act:
                btn_use = QPushButton("Use Account")
                btn_use.setObjectName("settingsPrimaryBtn")
                btn_use.setCursor(Qt.CursorShape.PointingHandCursor)
                btn_use.setFixedHeight(32)
                btn_use.clicked.connect(lambda _c=False, k=key: self._set_active_account(k))
                rl.addWidget(btn_use)

            btn_rm = QPushButton("Remove")
            btn_rm.setObjectName("dangerBtn")
            btn_rm.setCursor(Qt.CursorShape.PointingHandCursor)
            btn_rm.setFixedHeight(32)
            btn_rm.clicked.connect(lambda _c=False, k=key: self._remove_account(k))
            rl.addWidget(btn_rm)

            self.acc_cards_lay.addWidget(row)

    def _set_active_account(self, key: str) -> None:
        self.cfg.set("active_account", key)
        self._helpers["save_cfg"](self.cfg)
        self._refresh_accounts_ui()
        self.accounts_changed.emit()
        self.toast_requested.emit(f"Switched active account to {key}.")

    def _remove_account(self, key: str) -> None:
        self._helpers["remove_account"](self.cfg, key)
        self._refresh_accounts_ui()
        self.accounts_changed.emit()
        self.toast_requested.emit(f"Removed account {key}.")

    def _add_offline(self) -> None:
        name = self.off_input.text().strip()
        if len(name) < 3 or len(name) > 16:
            self.toast_requested.emit("Offline username must be 3–16 characters.")
            return
        import uuid
        acc = {
            "name": name,
            "type": "offline",
            "id": uuid.uuid3(uuid.NAMESPACE_DNS, f"OfflinePlayer:{name}").hex,
        }
        self._helpers["put_account"](self.cfg, acc, make_active=True)
        self.off_input.clear()
        self._refresh_accounts_ui()
        self.accounts_changed.emit()
        self.toast_requested.emit(f"Added offline account {name}.")

    def _start_ms_login(self) -> None:
        w_cls = self._workers.get("device_login")
        if not w_cls:
            return
        self.btn_ms_login.setEnabled(False)
        self.ms_status.setText("Contacting Microsoft OAuth...")
        self._login_worker = w_cls(self)
        self._login_worker.code_ready.connect(self._on_ms_code)
        self._login_worker.status_update.connect(lambda m: self.ms_status.setText(m))
        self._login_worker.finished_login.connect(self._on_ms_done)
        self._login_worker.failed.connect(self._on_ms_fail)
        self._login_worker.start()

    def _on_ms_code(self, code: str, url: str) -> None:
        self._last_ms_code = code
        QApplication.clipboard().setText(code)
        self.ms_code_lbl.setText(f"Code:  {code}")
        self.ms_code_row.show()
        self.ms_status.setText(f"Copied code {code} to clipboard! Paste it at {url} in your browser.")
        import webbrowser
        webbrowser.open(url)

    def _on_ms_done(self, acc: dict) -> None:
        self.btn_ms_login.setEnabled(True)
        self.ms_code_row.hide()
        self._helpers["put_account"](self.cfg, acc, make_active=True)
        self.ms_status.setText(f"Signed in as {acc.get('name', 'Player')}!")
        self._refresh_accounts_ui()
        self.accounts_changed.emit()
        self.toast_requested.emit(f"Signed in as {acc.get('name', 'Player')}!")

    def _on_ms_fail(self, err: str) -> None:
        self.btn_ms_login.setEnabled(True)
        self.ms_status.setText(f"Sign-in failed: {err}")
        self.toast_requested.emit("Microsoft sign-in failed.")

    # ---- Updates ----
    def _check_updates(self) -> None:
        w_cls = self._workers.get("update_check")
        if not w_cls:
            return
        self.btn_chk_upd.setEnabled(False)
        self.upd_status.setText("Checking GitHub releases...")
        self._upd_worker = w_cls(self)
        self._upd_worker.done.connect(self._on_upd_checked)
        self._upd_worker.start()

    def _on_upd_checked(self, info: dict) -> None:
        self.btn_chk_upd.setEnabled(True)
        self._pending_update = info
        if info.get("update_available"):
            ver = info.get("latest_version", "New")
            self.upd_status.setText(f"Update available: LowCore v{ver} is ready to install!")
            self.btn_apply_upd.show()
        else:
            self.upd_status.setText(f"You are on the latest release (LowCore v{APP_VERSION}).")
            self.btn_apply_upd.hide()

    def _apply_update(self) -> None:
        w_cls = self._workers.get("update_apply")
        info = getattr(self, "_pending_update", None)
        if not w_cls or not info:
            return
        self.btn_apply_upd.setEnabled(False)
        self.upd_status.setText("Downloading update...")
        self._apply_worker = w_cls(info, self)
        self._apply_worker.progress.connect(lambda m: self.upd_status.setText(m))
        self._apply_worker.done.connect(lambda ok, m: (self.btn_apply_upd.setEnabled(True), self.upd_status.setText(m), self.toast_requested.emit(m)))
        self._apply_worker.start()

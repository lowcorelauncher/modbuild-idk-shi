"""Christmas Update Limited Cosmetic Promo Modal & GitHub Star Verifier."""

from __future__ import annotations

import datetime
import os
import random
import re
import sys
import time
import webbrowser
from typing import Any, Callable, Dict, Optional

import requests
from PyQt6.QtCore import (
    QPointF,
    QRectF,
    Qt,
    QThread,
    pyqtSignal,
)
from PyQt6.QtGui import (
    QColor,
    QFont,
    QLinearGradient,
    QPainter,
    QPainterPath,
    QPen,
    QPixmap,
    QRadialGradient,
)
from PyQt6.QtWidgets import (
    QDialog,
    QFrame,
    QHBoxLayout,
    QLabel,
    QLineEdit,
    QPushButton,
    QSizePolicy,
    QVBoxLayout,
    QWidget,
)

GITHUB_REPO_URL = "https://github.com/lowcorelauncher/LowCore-Client"
GITHUB_REPO_FULL_NAME = "lowcorelauncher/lowcore-client"
GITHUB_API_USER_AGENT = "LowCore-Client"
PROMO_COOLDOWN_SECONDS = 259200  # 3 days
PROMO_RANDOM_CHANCE = 0.40       # 40% chance after cooldown
PROMO_STARTUP_DELAY_MS = 2500    # 2.5s after main window loads
MAX_STARRED_PAGES = 10           # Up to 1,000 starred repos
MAX_STARGAZER_PAGES = 5          # Fallback up to 500 stargazers
SANTA_HAT_OFFER_END_DATE = datetime.date(2027, 1, 23)  # Inclusive end date
SANTA_HAT_OFFER_END_LABEL = "January 23, 2027"
SANTA_HAT_OFFER_SHORT_LABEL = "Jan 23, 2027"

_GITHUB_USER_RE = re.compile(r"^[A-Za-z0-9](?:[A-Za-z0-9-]{0,37}[A-Za-z0-9])?$")
_LINK_NEXT_RE = re.compile(r'<([^>]+)>;\s*rel="next"')


def is_santa_hat_offer_active(now_date: Optional[datetime.date] = None) -> bool:
    """Return True if the 3D Santa Hat GitHub-star offer is active (inclusive through Jan 23, 2027)."""
    if now_date is None:
        today = datetime.date.today()
    elif isinstance(now_date, datetime.datetime):
        today = now_date.date()
    else:
        today = now_date
    return today <= SANTA_HAT_OFFER_END_DATE


def should_show_christmas_promo(cfg_data: Optional[Dict[str, Any]], now_ts: Optional[float] = None) -> bool:
    """Return True if the Christmas Hat promo popup should be shown on this startup.

    Rules:
    1. Never show after January 23, 2027 (offer expired).
    2. Never show if christmas_hat_unlocked or christmas_promo_dismissed_forever is True.
    3. Show on the 2nd launcher open (launcher_open_count == 2).
    4. After that, show at most once every 3 days with a 40% random chance.
    """
    check_date = datetime.date.fromtimestamp(float(now_ts)) if now_ts is not None else None
    if not is_santa_hat_offer_active(check_date):
        return False
    if not isinstance(cfg_data, dict):
        return False
    if bool(cfg_data.get("christmas_hat_unlocked", False)):
        return False
    if bool(cfg_data.get("christmas_promo_dismissed_forever", False)):
        return False

    try:
        open_count = int(cfg_data.get("launcher_open_count", 0) or 0)
    except Exception:
        open_count = 0

    if open_count <= 1:
        return False
    if open_count == 2:
        return True

    now_val = float(time.time() if now_ts is None else now_ts)
    try:
        last_shown = float(cfg_data.get("christmas_promo_last_shown", 0) or 0)
    except Exception:
        last_shown = 0.0

    if (now_val - last_shown) < PROMO_COOLDOWN_SECONDS:
        return False
    return random.random() < PROMO_RANDOM_CHANCE


def _find_asset_path(filename: str) -> Optional[str]:
    """Locate a launcher asset reliably across dev, Nuitka, and PyInstaller builds."""
    candidates = []
    if getattr(sys, "frozen", False):
        meipass = getattr(sys, "_MEIPASS", None)
        if meipass:
            candidates.append(os.path.join(meipass, "assets", filename))
        exe_dir = os.path.dirname(os.path.abspath(sys.executable))
        candidates.append(os.path.join(exe_dir, "assets", filename))
        candidates.append(os.path.join(exe_dir, "_internal", "assets", filename))

    here = os.path.dirname(os.path.abspath(__file__))
    candidates.extend([
        os.path.join(here, "..", "assets", filename),
        os.path.join(os.getcwd(), "assets", filename),
        os.path.join(os.getcwd(), "launcher", "assets", filename),
    ])
    for path in candidates:
        norm = os.path.abspath(path)
        if os.path.isfile(norm):
            return norm
    return None


def _ui_font(pt: int, weight: int = 500) -> QFont:
    f = QFont("Segoe UI")
    f.setPointSize(pt)
    if weight >= 800:
        f.setWeight(QFont.Weight.ExtraBold)
    elif weight >= 700:
        f.setWeight(QFont.Weight.Bold)
    elif weight >= 600:
        f.setWeight(QFont.Weight.DemiBold)
    else:
        f.setWeight(QFont.Weight.Medium if weight >= 500 else QFont.Weight.Normal)
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    return f


def build_santa_hat_preview_pixmap(size_px: int = 72) -> QPixmap:
    """Paint a crisp @2x anti-aliased 3D-shaded Santa/Christmas Hat preview."""
    dpr = 2
    canvas_px = max(32, int(size_px)) * dpr
    pm = QPixmap(canvas_px, canvas_px)
    pm.fill(Qt.GlobalColor.transparent)

    p = QPainter(pm)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
    p.scale(canvas_px / 100.0, canvas_px / 100.0)

    # Subtle festive radial backdrop glow
    glow = QRadialGradient(QPointF(50, 52), 46)
    glow.setColorAt(0.0, QColor(239, 68, 68, 70))
    glow.setColorAt(0.55, QColor(245, 158, 11, 28))
    glow.setColorAt(1.0, QColor(0, 0, 0, 0))
    p.setBrush(glow)
    p.setPen(Qt.PenStyle.NoPen)
    p.drawEllipse(QRectF(4, 6, 92, 90))

    # Ground shadow under brim
    shadow = QRadialGradient(QPointF(48, 74), 34)
    shadow.setColorAt(0.0, QColor(0, 0, 0, 95))
    shadow.setColorAt(1.0, QColor(0, 0, 0, 0))
    p.setBrush(shadow)
    p.drawEllipse(QRectF(14, 64, 68, 18))

    # Main crimson velvet cone drooping right
    hat_path = QPainterPath()
    hat_path.moveTo(19, 64)
    hat_path.cubicTo(20, 32, 34, 15, 58, 17)
    hat_path.cubicTo(71, 18, 82, 28, 85, 44)
    hat_path.cubicTo(79, 44, 73, 41, 69, 36)
    hat_path.cubicTo(65, 39, 65, 52, 68, 64)
    hat_path.closeSubpath()

    hat_grad = QLinearGradient(QPointF(24, 18), QPointF(78, 66))
    hat_grad.setColorAt(0.0, QColor("#F87171"))
    hat_grad.setColorAt(0.28, QColor("#DC2626"))
    hat_grad.setColorAt(0.75, QColor("#991B1B"))
    hat_grad.setColorAt(1.0, QColor("#7F1D1D"))
    p.setBrush(hat_grad)
    p.setPen(QPen(QColor(127, 29, 29, 180), 1.4))
    p.drawPath(hat_path)

    # Highlight sheen along velvet ridge
    sheen = QPainterPath()
    sheen.moveTo(28, 56)
    sheen.cubicTo(30, 36, 40, 24, 57, 23)
    sheen.cubicTo(45, 29, 38, 41, 37, 56)
    sheen.closeSubpath()
    p.setBrush(QColor(255, 255, 255, 34))
    p.setPen(Qt.PenStyle.NoPen)
    p.drawPath(sheen)

    # Crease shadow near drooping fold
    fold = QPainterPath()
    fold.moveTo(56, 30)
    fold.cubicTo(63, 31, 67, 36, 68, 46)
    fold.cubicTo(62, 42, 57, 37, 56, 30)
    fold.closeSubpath()
    p.setBrush(QColor(69, 10, 10, 95))
    p.drawPath(fold)

    # Plush white fur brim (layered puffs for crisp 3D depth)
    brim_grad = QLinearGradient(QPointF(16, 56), QPointF(76, 78))
    brim_grad.setColorAt(0.0, QColor("#FFFFFF"))
    brim_grad.setColorAt(0.6, QColor("#F1F5F9"))
    brim_grad.setColorAt(1.0, QColor("#CBD5E1"))
    p.setBrush(brim_grad)
    p.setPen(QPen(QColor(148, 163, 184, 150), 1.1))
    p.drawRoundedRect(QRectF(14, 57, 62, 16), 8, 8)

    # Subtle top fur highlight puffs
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(QColor(255, 255, 255, 215))
    for cx, cy, rx, ry in ((25, 62, 8, 5), (38, 60.5, 9.5, 5), (52, 61, 9, 5), (65, 62.5, 7, 4.5)):
        p.drawEllipse(QPointF(cx, cy), rx, ry)

    # Hanging fluffy white pom-pom
    pom_grad = QRadialGradient(QPointF(83, 45), 11, QPointF(80, 41))
    pom_grad.setColorAt(0.0, QColor("#FFFFFF"))
    pom_grad.setColorAt(0.7, QColor("#E2E8F0"))
    pom_grad.setColorAt(1.0, QColor("#94A3B8"))
    p.setBrush(pom_grad)
    p.setPen(QPen(QColor(148, 163, 184, 155), 1.0))
    p.drawEllipse(QPointF(83.5, 45.5), 9.2, 9.2)

    # Tiny gold sparkle accents
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(QColor("#FDE68A"))
    for sx, sy, sr in ((17, 27, 2.2), (76, 17, 2.0), (24, 15, 1.5)):
        star = QPainterPath()
        star.moveTo(sx, sy - sr * 1.9)
        star.lineTo(sx + sr * 0.55, sy - sr * 0.55)
        star.lineTo(sx + sr * 1.9, sy)
        star.lineTo(sx + sr * 0.55, sy + sr * 0.55)
        star.lineTo(sx, sy + sr * 1.9)
        star.lineTo(sx - sr * 0.55, sy + sr * 0.55)
        star.lineTo(sx - sr * 1.9, sy)
        star.lineTo(sx - sr * 0.55, sy - sr * 0.55)
        star.closeSubpath()
        p.drawPath(star)

    p.end()
    pm.setDevicePixelRatio(dpr)
    return pm


def _build_rounded_guide_pixmap(image_path: str, target_w: int, target_h: int, radius: int = 12) -> QPixmap:
    """Scale screenshot sharply at @2x DPR with clean rounded-corner clipping."""
    src = QPixmap(image_path)
    if src.isNull():
        return QPixmap()

    dpr = 2
    scaled = src.scaled(
        target_w * dpr,
        target_h * dpr,
        Qt.AspectRatioMode.KeepAspectRatio,
        Qt.TransformationMode.SmoothTransformation,
    )
    out = QPixmap(scaled.size())
    out.fill(Qt.GlobalColor.transparent)

    p = QPainter(out)
    p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
    p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)
    rect = QRectF(0, 0, scaled.width(), scaled.height())
    clip = QPainterPath()
    clip.addRoundedRect(rect, radius * dpr, radius * dpr)
    p.setClipPath(clip)
    p.drawPixmap(0, 0, scaled)
    p.end()

    out.setDevicePixelRatio(dpr)
    return out


class GitHubStarVerifyWorker(QThread):
    """Verify whether a GitHub username has starred lowcorelauncher/LowCore-Client."""

    finished_result = pyqtSignal(bool, str, str)  # (ok, status_code, message)

    def __init__(self, raw_username: str, parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._raw_username = raw_username

    @staticmethod
    def _next_page_url(link_header: str) -> Optional[str]:
        if not link_header:
            return None
        match = _LINK_NEXT_RE.search(link_header)
        return match.group(1) if match else None

    def run(self) -> None:
        if not is_santa_hat_offer_active():
            self.finished_result.emit(
                False,
                "expired",
                f"This limited-time 3D Santa Hat offer ended on {SANTA_HAT_OFFER_END_LABEL}.",
            )
            return
        username = (self._raw_username or "").strip().lstrip("@").strip()
        if not username:
            self.finished_result.emit(False, "invalid", "Please enter your GitHub username first.")
            return
        if not _GITHUB_USER_RE.match(username):
            self.finished_result.emit(
                False,
                "invalid",
                "That doesn't look like a valid GitHub username. Letters, numbers, and hyphens only.",
            )
            return

        headers = {
            "User-Agent": GITHUB_API_USER_AGENT,
            "Accept": "application/vnd.github+json",
        }
        target_repo = GITHUB_REPO_FULL_NAME.lower()
        target_user = username.lower()

        try:
            url: Optional[str] = f"https://api.github.com/users/{username}/starred?per_page=100"
            pages_checked = 0
            hit_page_cap = False

            while url and pages_checked < MAX_STARRED_PAGES:
                if self.isInterruptionRequested():
                    return
                resp = requests.get(url, headers=headers, timeout=12)
                if resp.status_code == 404:
                    self.finished_result.emit(
                        False,
                        "not_found",
                        f"GitHub user @{username} was not found. Double-check the spelling and try again.",
                    )
                    return
                if resp.status_code in (403, 429):
                    self.finished_result.emit(
                        False,
                        "rate_limited",
                        "GitHub temporarily rate-limited verification requests. Please wait a minute and try again.",
                    )
                    return
                if resp.status_code != 200:
                    self.finished_result.emit(
                        False,
                        "error",
                        f"GitHub returned an unexpected response (HTTP {resp.status_code}). Please try again shortly.",
                    )
                    return

                data = resp.json()
                if isinstance(data, list):
                    for repo in data:
                        if isinstance(repo, dict) and str(repo.get("full_name") or "").lower() == target_repo:
                            self.finished_result.emit(
                                True,
                                "unlocked",
                                "🎉 Unlocked! The 3D Christmas Hat has been added to your cosmetics.",
                            )
                            return

                pages_checked += 1
                next_url = self._next_page_url(resp.headers.get("Link", ""))
                if next_url and pages_checked >= MAX_STARRED_PAGES:
                    hit_page_cap = True
                    break
                url = next_url

            # Fallback for power-users who have >1,000 starred repos
            if hit_page_cap:
                sg_url: Optional[str] = "https://api.github.com/repos/lowcorelauncher/LowCore-Client/stargazers?per_page=100"
                sg_pages = 0
                while sg_url and sg_pages < MAX_STARGAZER_PAGES:
                    if self.isInterruptionRequested():
                        return
                    resp = requests.get(sg_url, headers=headers, timeout=12)
                    if resp.status_code in (403, 429):
                        self.finished_result.emit(
                            False,
                            "rate_limited",
                            "GitHub temporarily rate-limited verification requests. Please wait a minute and try again.",
                        )
                        return
                    if resp.status_code != 200:
                        break
                    stargazers = resp.json()
                    if isinstance(stargazers, list):
                        for user in stargazers:
                            if isinstance(user, dict) and str(user.get("login") or "").lower() == target_user:
                                self.finished_result.emit(
                                    True,
                                    "unlocked",
                                    "🎉 Unlocked! The 3D Christmas Hat has been added to your cosmetics.",
                                )
                                return
                    sg_pages += 1
                    sg_url = self._next_page_url(resp.headers.get("Link", ""))

            self.finished_result.emit(
                False,
                "not_starred",
                f"We couldn't find a star from @{username} yet—make sure you're logged into GitHub, clicked the Star button in the top-right, and try again!",
            )
        except requests.Timeout:
            self.finished_result.emit(
                False,
                "error",
                "Connection to GitHub timed out. Check your internet connection and try again.",
            )
        except requests.RequestException:
            self.finished_result.emit(
                False,
                "error",
                "Could not reach GitHub right now. Check your internet connection and try again.",
            )
        except Exception:
            self.finished_result.emit(
                False,
                "error",
                "Something went wrong while checking GitHub. Please try again in a moment.",
            )


class ChristmasHatPromoDialog(QDialog):
    """Frameless themed promo modal guiding users to star LowCore on GitHub."""

    hat_unlocked = pyqtSignal(str)  # verified github username

    def __init__(
        self,
        theme: Optional[Dict[str, Any]] = None,
        on_maybe_later: Optional[Callable[[], None]] = None,
        on_dont_show_again: Optional[Callable[[], None]] = None,
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._theme: Dict[str, Any] = dict(theme or {})
        self._on_maybe_later = on_maybe_later
        self._on_dont_show_again = on_dont_show_again
        self._worker: Optional[GitHubStarVerifyWorker] = None
        self._drag_pos = None
        self._unlocked = False
        self._dismiss_handled = False

        self.setWindowFlags(
            Qt.WindowType.Dialog
            | Qt.WindowType.FramelessWindowHint
        )
        self.setAttribute(Qt.WidgetAttribute.WA_TranslucentBackground, True)
        self.setAttribute(Qt.WidgetAttribute.WA_DeleteOnClose, True)
        self.setModal(False)
        self.setWindowModality(Qt.WindowModality.NonModal)
        self.setMinimumWidth(560)
        self.setMaximumWidth(620)

        self._build_ui()
        self._apply_theme()

    def _c(self, key: str, fallback: str) -> str:
        val = self._theme.get(key)
        return str(val) if val else fallback

    def _is_dark(self) -> bool:
        if "is_light" in self._theme:
            return not bool(self._theme["is_light"])
        if "is_dark" in self._theme:
            return bool(self._theme["is_dark"])
        bg = self._c("bg", "#0B0F17").lstrip("#")
        if len(bg) == 6:
            try:
                r, g, b = int(bg[0:2], 16), int(bg[2:4], 16), int(bg[4:6], 16)
                return (0.299 * r + 0.587 * g + 0.114 * b) < 140
            except Exception:
                pass
        return True

    def _build_ui(self) -> None:
        outer = QVBoxLayout(self)
        outer.setContentsMargins(12, 12, 12, 12)

        self._card = QFrame(self)
        self._card.setObjectName("promoCard")
        card_lay = QVBoxLayout(self._card)
        card_lay.setContentsMargins(24, 20, 24, 20)
        card_lay.setSpacing(14)

        # Top row: badge + close button
        offer_active = is_santa_hat_offer_active()
        top_row = QHBoxLayout()
        top_row.setSpacing(8)
        badge_txt = (
            f"🎄 Limited Cosmetic  •  Offer Ends {SANTA_HAT_OFFER_END_LABEL}"
            if offer_active
            else f"🎄 Offer Ended ({SANTA_HAT_OFFER_END_LABEL})"
        )
        self._badge = QLabel(badge_txt)
        self._badge.setObjectName("festiveBadge")
        self._badge.setFont(_ui_font(9, 700))
        top_row.addWidget(self._badge)
        top_row.addStretch()

        self._btn_close = QPushButton("✕")
        self._btn_close.setObjectName("closeIconBtn")
        self._btn_close.setFixedSize(28, 28)
        self._btn_close.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_close.clicked.connect(self._handle_maybe_later)
        top_row.addWidget(self._btn_close)
        card_lay.addLayout(top_row)

        # Hero row: 3D Santa Hat preview + Title + Subtitle
        hero_row = QHBoxLayout()
        hero_row.setSpacing(14)

        self._hat_preview = QLabel()
        self._hat_preview.setFixedSize(76, 76)
        self._hat_preview.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._hat_preview.setObjectName("hatPreviewBox")
        self._hat_preview.setPixmap(build_santa_hat_preview_pixmap(64))
        hero_row.addWidget(self._hat_preview, 0, Qt.AlignmentFlag.AlignVCenter)

        title_col = QVBoxLayout()
        title_col.setSpacing(4)
        self._title_lbl = QLabel("Claim the 3D Christmas Hat — Free!")
        self._title_lbl.setFont(_ui_font(15, 800))
        self._title_lbl.setWordWrap(True)
        title_col.addWidget(self._title_lbl)

        sub_txt = (
            f"Support LowCore Client by starring our GitHub repository before {SANTA_HAT_OFFER_END_LABEL} to unlock the limited-time 3D Christmas Hat for both the Launcher and in-game."
            if offer_active
            else f"The limited-time 3D Christmas Hat GitHub star offer ended on {SANTA_HAT_OFFER_END_LABEL}. Players who already unlocked it keep it forever."
        )
        self._sub_lbl = QLabel(sub_txt)
        self._sub_lbl.setFont(_ui_font(9, 500))
        self._sub_lbl.setWordWrap(True)
        title_col.addWidget(self._sub_lbl)
        hero_row.addLayout(title_col, 1)
        card_lay.addLayout(hero_row)

        # Main stack container (swaps cleanly between guide state and unlocked celebration state)
        self._guide_container = QWidget()
        guide_lay = QVBoxLayout(self._guide_container)
        guide_lay.setContentsMargins(0, 0, 0, 0)
        guide_lay.setSpacing(12)

        # Embedded visual guide screenshot
        guide_frame = QFrame()
        guide_frame.setObjectName("guideImgFrame")
        gf_lay = QVBoxLayout(guide_frame)
        gf_lay.setContentsMargins(6, 6, 6, 6)
        gf_lay.setSpacing(4)

        self._guide_img_lbl = QLabel()
        self._guide_img_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._guide_img_lbl.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Fixed)
        guide_path = _find_asset_path("github_star_guide.png")
        if guide_path:
            pm = _build_rounded_guide_pixmap(guide_path, 526, 200, radius=10)
            if not pm.isNull():
                self._guide_img_lbl.setPixmap(pm)
                self._guide_img_lbl.setFixedHeight(int(pm.height() / pm.devicePixelRatio()) + 2)
        else:
            self._guide_img_lbl.setText("Click the ⭐ Star button in the top-right corner of the GitHub page.")
            self._guide_img_lbl.setWordWrap(True)
            self._guide_img_lbl.setFixedHeight(44)
        gf_lay.addWidget(self._guide_img_lbl)
        guide_lay.addWidget(guide_frame)

        # 3-Step visual guide
        steps_frame = QFrame()
        steps_frame.setObjectName("stepsFrame")
        steps_lay = QVBoxLayout(steps_frame)
        steps_lay.setContentsMargins(14, 10, 14, 10)
        steps_lay.setSpacing(7)

        steps = (
            ("1", "Sign in to GitHub (or create a free account in about 30 seconds)."),
            ("2", 'Click "⭐ Open GitHub Repo", then click Star in the top-right corner until it turns yellow/gold (Starred).'),
            ("3", 'Enter your GitHub username below and click "Claim 3D Hat" to unlock instantly.'),
        )
        for num, text in steps:
            s_row = QHBoxLayout()
            s_row.setSpacing(10)
            n_lbl = QLabel(num)
            n_lbl.setObjectName("stepNum")
            n_lbl.setAlignment(Qt.AlignmentFlag.AlignCenter)
            n_lbl.setFixedSize(20, 20)
            n_lbl.setFont(_ui_font(8, 800))
            s_row.addWidget(n_lbl, 0, Qt.AlignmentFlag.AlignTop)

            t_lbl = QLabel(text)
            t_lbl.setObjectName("stepText")
            t_lbl.setWordWrap(True)
            t_lbl.setFont(_ui_font(9, 500))
            s_row.addWidget(t_lbl, 1)
            steps_lay.addLayout(s_row)
        guide_lay.addWidget(steps_frame)

        # Open GitHub button
        self._btn_open_repo = QPushButton("⭐ Open GitHub Repo")
        self._btn_open_repo.setObjectName("openRepoBtn")
        self._btn_open_repo.setFixedHeight(38)
        self._btn_open_repo.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_open_repo.setFont(_ui_font(10, 700))
        self._btn_open_repo.clicked.connect(lambda: webbrowser.open(GITHUB_REPO_URL))
        guide_lay.addWidget(self._btn_open_repo)

        # Username input + Claim button
        claim_row = QHBoxLayout()
        claim_row.setSpacing(8)
        self._username_in = QLineEdit()
        self._username_in.setObjectName("usernameInput")
        self._username_in.setFixedHeight(38)
        self._username_in.setFont(_ui_font(9, 600))
        self._username_in.setPlaceholderText("Enter your GitHub username (e.g., Notch)")
        self._username_in.returnPressed.connect(self._start_verify)
        claim_row.addWidget(self._username_in, 1)

        self._btn_claim = QPushButton("Claim 3D Hat")
        self._btn_claim.setObjectName("claimBtn")
        self._btn_claim.setFixedHeight(38)
        self._btn_claim.setMinimumWidth(132)
        self._btn_claim.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_claim.setFont(_ui_font(9, 800))
        self._btn_claim.clicked.connect(self._start_verify)
        claim_row.addWidget(self._btn_claim)
        guide_lay.addLayout(claim_row)

        # Inline status / feedback label
        self._status_lbl = QLabel("")
        self._status_lbl.setObjectName("statusLbl")
        self._status_lbl.setWordWrap(True)
        self._status_lbl.setFont(_ui_font(9, 600))
        self._status_lbl.setVisible(False)
        guide_lay.addWidget(self._status_lbl)

        if not offer_active:
            self._username_in.setEnabled(False)
            self._btn_claim.setEnabled(False)
            self._btn_claim.setText("Offer Ended")
            self._set_status(
                f"This offer expired on {SANTA_HAT_OFFER_END_LABEL}. New unlocks are closed.",
                "error",
            )

        # Dismiss row
        dismiss_row = QHBoxLayout()
        dismiss_row.setSpacing(10)
        self._btn_dont_show = QPushButton("Don't show again")
        self._btn_dont_show.setObjectName("subtleLinkBtn")
        self._btn_dont_show.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_dont_show.setFont(_ui_font(8, 600))
        self._btn_dont_show.clicked.connect(self._handle_dont_show_again)
        dismiss_row.addWidget(self._btn_dont_show)
        dismiss_row.addStretch()

        self._btn_later = QPushButton("Maybe Later")
        self._btn_later.setObjectName("secondaryBtn")
        self._btn_later.setFixedHeight(34)
        self._btn_later.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_later.setFont(_ui_font(9, 600))
        self._btn_later.clicked.connect(self._handle_maybe_later)
        dismiss_row.addWidget(self._btn_later)
        guide_lay.addLayout(dismiss_row)

        card_lay.addWidget(self._guide_container)

        # Celebratory unlocked state (hidden until verified)
        self._success_container = QWidget()
        self._success_container.setVisible(False)
        succ_lay = QVBoxLayout(self._success_container)
        succ_lay.setContentsMargins(6, 8, 6, 4)
        succ_lay.setSpacing(12)

        succ_card = QFrame()
        succ_card.setObjectName("successCard")
        sc_lay = QVBoxLayout(succ_card)
        sc_lay.setContentsMargins(18, 18, 18, 18)
        sc_lay.setSpacing(8)
        self._succ_title = QLabel("🎉 Unlocked! The 3D Christmas Hat has been added to your cosmetics.")
        self._succ_title.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._succ_title.setWordWrap(True)
        self._succ_title.setFont(_ui_font(12, 800))
        sc_lay.addWidget(self._succ_title)

        self._succ_sub = QLabel(
            "It has been equipped automatically and synced across your Minecraft instances. Thank you for starring LowCore Client!"
        )
        self._succ_sub.setAlignment(Qt.AlignmentFlag.AlignCenter)
        self._succ_sub.setWordWrap(True)
        self._succ_sub.setFont(_ui_font(9, 500))
        sc_lay.addWidget(self._succ_sub)
        succ_lay.addWidget(succ_card)

        btn_row = QHBoxLayout()
        btn_row.addStretch()
        self._btn_done = QPushButton("Awesome, Done!")
        self._btn_done.setObjectName("openRepoBtn")
        self._btn_done.setFixedHeight(38)
        self._btn_done.setMinimumWidth(160)
        self._btn_done.setCursor(Qt.CursorShape.PointingHandCursor)
        self._btn_done.setFont(_ui_font(10, 700))
        self._btn_done.clicked.connect(self.accept)
        btn_row.addWidget(self._btn_done)
        btn_row.addStretch()
        succ_lay.addLayout(btn_row)

        card_lay.addWidget(self._success_container)
        outer.addWidget(self._card)

    def _apply_theme(self) -> None:
        is_dark = self._is_dark()
        bg = "#0F141F" if is_dark else "#FFFFFF"
        border = "rgba(255, 255, 255, 0.14)" if is_dark else "rgba(15, 23, 42, 0.14)"
        surface = "rgba(255, 255, 255, 0.045)" if is_dark else "rgba(15, 23, 42, 0.04)"
        text = self._c("text", "#F8FAFC" if is_dark else "#0F172A")
        muted = self._c("muted", "#94A3B8" if is_dark else "#475569")
        input_bg = "rgba(15, 23, 42, 0.65)" if is_dark else "#F8FAFC"
        sec_bg = "rgba(255, 255, 255, 0.06)" if is_dark else "rgba(15, 23, 42, 0.06)"
        sec_hover = "rgba(255, 255, 255, 0.12)" if is_dark else "rgba(15, 23, 42, 0.11)"

        self.setStyleSheet(f"""
            QFrame#promoCard {{
                background: {bg};
                border: 1px solid {border};
                border-radius: 18px;
            }}
            QLabel {{
                color: {text};
                background: transparent;
            }}
            QLabel#festiveBadge {{
                color: #FDE68A;
                background: rgba(220, 38, 38, 0.22);
                border: 1px solid rgba(248, 113, 113, 0.45);
                border-radius: 9px;
                padding: 4px 10px;
            }}
            QLabel#hatPreviewBox {{
                background: rgba(220, 38, 38, 0.12);
                border: 1px solid rgba(248, 113, 113, 0.35);
                border-radius: 16px;
            }}
            QFrame#guideImgFrame {{
                background: {surface};
                border: 1px solid {border};
                border-radius: 14px;
            }}
            QFrame#stepsFrame {{
                background: {surface};
                border: 1px solid {border};
                border-radius: 12px;
            }}
            QLabel#stepNum {{
                color: #0F172A;
                background: #F59E0B;
                border-radius: 10px;
            }}
            QLabel#stepText {{
                color: {text};
            }}
            QPushButton#openRepoBtn {{
                background: #F59E0B;
                color: #0F172A;
                border: none;
                border-radius: 10px;
                padding: 0px 18px;
            }}
            QPushButton#openRepoBtn:hover {{
                background: #FBBF24;
            }}
            QLineEdit#usernameInput {{
                background: {input_bg};
                color: {text};
                border: 1px solid {border};
                border-radius: 10px;
                padding: 0px 12px;
            }}
            QLineEdit#usernameInput:focus {{
                border: 1px solid #F59E0B;
            }}
            QPushButton#claimBtn {{
                background: #DC2626;
                color: #FFFFFF;
                border: 1px solid rgba(248, 113, 113, 0.55);
                border-radius: 10px;
                padding: 0px 16px;
            }}
            QPushButton#claimBtn:hover {{
                background: #EF4444;
            }}
            QPushButton#claimBtn:disabled {{
                background: rgba(220, 38, 38, 0.42);
                color: rgba(255, 255, 255, 0.72);
            }}
            QPushButton#secondaryBtn {{
                background: {sec_bg};
                color: {text};
                border: 1px solid {border};
                border-radius: 9px;
                padding: 0px 14px;
            }}
            QPushButton#secondaryBtn:hover {{
                background: {sec_hover};
            }}
            QPushButton#subtleLinkBtn {{
                background: transparent;
                color: {muted};
                border: none;
                padding: 4px 2px;
            }}
            QPushButton#subtleLinkBtn:hover {{
                color: {text};
            }}
            QPushButton#closeIconBtn {{
                background: transparent;
                color: {muted};
                border: 1px solid transparent;
                border-radius: 14px;
                font-size: 13px;
                font-weight: 700;
            }}
            QPushButton#closeIconBtn:hover {{
                background: {sec_hover};
                color: {text};
            }}
            QFrame#successCard {{
                background: rgba(16, 185, 129, 0.14);
                border: 1px solid rgba(16, 185, 129, 0.45);
                border-radius: 14px;
            }}
        """)
        self._sub_lbl.setStyleSheet(f"color: {muted}; background: transparent;")
        self._succ_title.setStyleSheet("color: #10B981; background: transparent;")
        self._succ_sub.setStyleSheet(f"color: {muted}; background: transparent;")

    def _set_status(self, message: str, kind: str = "warn") -> None:
        self._status_lbl.setText(message)
        if kind == "error":
            color = "#FCA5A5" if self._is_dark() else "#B91C1C"
            bg = "rgba(220, 38, 38, 0.16)"
            bd = "rgba(248, 113, 113, 0.45)"
        elif kind == "info":
            color = "#FDE68A" if self._is_dark() else "#92400E"
            bg = "rgba(245, 158, 11, 0.14)"
            bd = "rgba(245, 158, 11, 0.40)"
        else:
            color = "#6EE7B7" if self._is_dark() else "#047857"
            bg = "rgba(16, 185, 129, 0.14)"
            bd = "rgba(16, 185, 129, 0.40)"
        self._status_lbl.setStyleSheet(
            f"color: {color}; background: {bg}; border: 1px solid {bd}; border-radius: 9px; padding: 8px 12px;"
        )
        self._status_lbl.setVisible(bool(message))

    def _start_verify(self) -> None:
        if not is_santa_hat_offer_active():
            self._btn_claim.setEnabled(False)
            self._btn_claim.setText("Offer Ended")
            self._username_in.setEnabled(False)
            self._set_status(f"This limited-time offer ended on {SANTA_HAT_OFFER_END_LABEL}.", "error")
            return
        if self._worker is not None and self._worker.isRunning():
            return
        raw_user = self._username_in.text().strip()
        if not raw_user:
            self._set_status("Please enter your GitHub username first.", "info")
            self._username_in.setFocus()
            return

        self._btn_claim.setEnabled(False)
        self._btn_claim.setText("Checking...")
        self._username_in.setEnabled(False)
        self._set_status("Checking GitHub for your star...", "info")

        self._worker = GitHubStarVerifyWorker(raw_user, self)
        self._worker.finished_result.connect(self._on_verify_finished)
        self._worker.finished.connect(self._cleanup_worker)
        self._worker.start()

    def _cleanup_worker(self) -> None:
        w = self._worker
        self._worker = None
        if w is not None:
            try:
                w.deleteLater()
            except Exception:
                pass

    def _on_verify_finished(self, ok: bool, status_code: str, message: str) -> None:
        self._btn_claim.setEnabled(True)
        self._btn_claim.setText("Claim 3D Hat")
        self._username_in.setEnabled(True)

        if ok:
            self._unlocked = True
            self._dismiss_handled = True
            clean_user = self._username_in.text().strip().lstrip("@").strip()
            self._guide_container.setVisible(False)
            self._success_container.setVisible(True)
            self.adjustSize()
            self.hat_unlocked.emit(clean_user)
            return

        kind = "info" if status_code in ("not_starred", "invalid") else "error"
        self._set_status(message, kind)

    def _handle_maybe_later(self) -> None:
        if not self._unlocked and not self._dismiss_handled:
            self._dismiss_handled = True
            if self._on_maybe_later is not None:
                try:
                    self._on_maybe_later()
                except Exception:
                    pass
        self.reject()

    def _handle_dont_show_again(self) -> None:
        if not self._unlocked and not self._dismiss_handled:
            self._dismiss_handled = True
            if self._on_dont_show_again is not None:
                try:
                    self._on_dont_show_again()
                except Exception:
                    pass
        self.reject()

    def shutdown_workers(self) -> None:
        w = self._worker
        if w is not None:
            try:
                w.requestInterruption()
                w.quit()
                if w.isRunning():
                    w.wait(600)
            except Exception:
                pass
            self._worker = None

    def reject(self) -> None:
        self.shutdown_workers()
        if not self._unlocked and not self._dismiss_handled:
            self._dismiss_handled = True
            if self._on_maybe_later is not None:
                try:
                    self._on_maybe_later()
                except Exception:
                    pass
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()
        super().reject()

    def closeEvent(self, event) -> None:
        self.shutdown_workers()
        self.setAttribute(Qt.WidgetAttribute.WA_TransparentForMouseEvents, True)
        self.setEnabled(False)
        self.hide()
        super().closeEvent(event)

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton and event.position().y() <= 64:
            self._drag_pos = event.globalPosition().toPoint() - self.frameGeometry().topLeft()
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:
        if self._drag_pos is not None and (event.buttons() & Qt.MouseButton.LeftButton):
            self.move(event.globalPosition().toPoint() - self._drag_pos)
            event.accept()
            return
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        self._drag_pos = None
        super().mouseReleaseEvent(event)

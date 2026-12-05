"""
LowCore Free Zero-Lag Replay Vault & Telemetry Viewer (PyQt6)

100% FREE for all LowCore users (never license-gated).
Decodes GZIP binary .lcr (LCR1) files + .meta.json summaries written by dev.lowcore.replay.ReplayEngine.
"""

from __future__ import annotations

import datetime
import gzip
import json
import math
import os
import struct
import subprocess
import sys
from functools import lru_cache
from typing import Any, Callable, Dict, List, Optional, Tuple

from PyQt6.QtCore import QPointF, QRectF, Qt, QTimer, pyqtSignal
from PyQt6.QtGui import QColor, QFont, QLinearGradient, QPainter, QPainterPath, QPen, QPolygonF
from PyQt6.QtWidgets import (
    QFrame,
    QHBoxLayout,
    QLabel,
    QPushButton,
    QScrollArea,
    QSizePolicy,
    QSlider,
    QVBoxLayout,
    QWidget,
)

from ui.shell_overlays import AnimatedDropdown

KIND_SELF = 0
KIND_PLAYER = 1
KIND_HOSTILE = 2
KIND_PASSIVE = 3
KIND_CRYSTAL = 4

FLAG_SNEAKING = 1 << 0
FLAG_SPRINTING = 1 << 1
FLAG_SWINGING = 1 << 2
FLAG_HURT = 1 << 3
FLAG_ELYTRA = 1 << 4
FLAG_ON_FIRE = 1 << 5

EV_LABELS = {
    1: "HIT",
    2: "TOTEM_POP",
    3: "KILL",
    4: "DEATH",
    5: "BOOKMARK",
}

EV_COLORS = {
    1: "#F97316",
    2: "#FACC15",
    3: "#EF4444",
    4: "#DC2626",
    5: "#38BDF8",
}


@lru_cache(maxsize=48)
def _rfont(pt: int, wt: int = 500) -> QFont:
    f = QFont()
    f.setFamilies(["Segoe UI Variable Display", "Segoe UI", "Plus Jakarta Sans", "Inter", "Arial", "Noto Sans"])
    f.setStyleHint(QFont.StyleHint.SansSerif)
    f.setPointSize(pt)
    f.setWeight(QFont.Weight(wt))
    f.setStyleStrategy(QFont.StyleStrategy.PreferAntialias)
    return f


def _hcol(h: str, a: int = 255) -> QColor:
    c = QColor(h)
    if not c.isValid():
        c = QColor("#10B981")
    c.setAlpha(max(0, min(255, a)))
    return c


def _rgba_css(h: str, a: float) -> str:
    c = _hcol(h)
    return f"rgba({c.red()}, {c.green()}, {c.blue()}, {a:.3f})"


def _fmt_dur(ms: int) -> str:
    s = max(0, int(ms) // 1000)
    return f"{s // 60:02d}:{s % 60:02d}"


def _fmt_bytes(n: int) -> str:
    if n < 1024:
        return f"{n} B"
    if n < 1024 * 1024:
        return f"{n / 1024.0:.1f} KB"
    return f"{n / (1024.0 * 1024.0):.2f} MB"


def _read_exact(stream, size: int) -> bytes:
    buf = stream.read(size)
    if len(buf) < size:
        raise EOFError("Truncated LCR1 record")
    return buf


def _read_utf(stream) -> str:
    (ln,) = struct.unpack(">H", _read_exact(stream, 2))
    if ln == 0:
        return ""
    return _read_exact(stream, ln).decode("utf-8", errors="replace")


def decode_lcr_replay(path: str) -> Dict[str, Any]:
    """Decode an LCR1 GZIP binary replay file into frames + events for interactive playback."""
    frames: List[Dict[str, Any]] = []
    events: List[Dict[str, Any]] = []
    name_cache: Dict[int, str] = {}
    peak_entities = 0
    hz = 20
    started_at = 0
    world = "World"
    player = "Player"

    with gzip.open(path, "rb") as gz:
        magic = _read_exact(gz, 4)
        if magic != b"LCR1":
            raise ValueError(f"Unsupported replay magic: {magic!r}")
        fmt_ver, hz = struct.unpack(">BB", _read_exact(gz, 2))
        if fmt_ver != 1:
            raise ValueError(f"Unsupported replay version: {fmt_ver}")
        (started_at,) = struct.unpack(">q", _read_exact(gz, 8))
        world = _read_utf(gz) or "World"
        player = _read_utf(gz) or "Player"

        while True:
            rec_b = gz.read(1)
            if not rec_b:
                break
            rtype = rec_b[0]
            if rtype == 1:
                dt_ms, count = struct.unpack(">iH", _read_exact(gz, 6))
                ents: List[Dict[str, Any]] = []
                for _ in range(count):
                    eid, kind, qx, qy, qz, yaw_b, pitch_b, flags, hp_fixed = struct.unpack(
                        ">iBiiiBbBh", _read_exact(gz, 22)
                    )
                    raw_name = _read_utf(gz)
                    if raw_name:
                        name_cache[eid] = raw_name
                    ents.append(
                        {
                            "id": eid,
                            "kind": kind,
                            "x": qx / 32.0,
                            "y": qy / 32.0,
                            "z": qz / 32.0,
                            "yaw": (yaw_b / 255.0) * 360.0,
                            "pitch": (pitch_b / 127.0) * 90.0,
                            "flags": flags,
                            "hp": hp_fixed / 10.0,
                            "name": name_cache.get(eid, raw_name or ("Crystal" if kind == KIND_CRYSTAL else "")),
                        }
                    )
                if len(ents) > peak_entities:
                    peak_entities = len(ents)
                frames.append({"t": max(0, dt_ms), "entities": ents})
            elif rtype == 2:
                dt_ms, ev_type, eid, qx, qy, qz = struct.unpack(">iBiiii", _read_exact(gz, 21))
                label = _read_utf(gz)
                events.append(
                    {
                        "t": max(0, dt_ms),
                        "type": ev_type,
                        "kind": EV_LABELS.get(ev_type, "EVENT"),
                        "entity_id": eid,
                        "x": qx / 32.0,
                        "y": qy / 32.0,
                        "z": qz / 32.0,
                        "label": label or EV_LABELS.get(ev_type, "Event"),
                    }
                )
            else:
                break

    duration_ms = 0
    if frames:
        duration_ms = max(duration_ms, frames[-1]["t"])
    if events:
        duration_ms = max(duration_ms, events[-1]["t"])

    return {
        "file": os.path.basename(path),
        "world": world,
        "player": player,
        "started_at": started_at,
        "hz": hz,
        "duration_ms": duration_ms,
        "peak_entities": peak_entities,
        "frames": frames,
        "events": events,
    }


def list_instance_replays(instance_dir: str) -> List[Dict[str, Any]]:
    rdir = os.path.join(instance_dir, "lowcore_replays")
    if not os.path.isdir(rdir):
        return []
    out: List[Dict[str, Any]] = []
    for fn in os.listdir(rdir):
        if not fn.endswith(".lcr"):
            continue
        fp = os.path.join(rdir, fn)
        if not os.path.isfile(fp):
            continue
        stem = fn[:-4]
        meta_fp = os.path.join(rdir, f"{stem}.meta.json")
        try:
            st = os.stat(fp)
            size_bytes = st.st_size
            mtime_ms = int(st.st_mtime * 1000)
        except OSError:
            size_bytes = 0
            mtime_ms = 0
        meta: Dict[str, Any] = {}
        if os.path.isfile(meta_fp):
            try:
                with open(meta_fp, "r", encoding="utf-8") as f:
                    loaded = json.load(f)
                if isinstance(loaded, dict):
                    meta = loaded
            except Exception:
                meta = {}
        out.append(
            {
                "file": fn,
                "path": fp,
                "meta_path": meta_fp,
                "world": str(meta.get("world") or "World"),
                "player": str(meta.get("player") or "Player"),
                "startedAt": int(meta.get("startedAt") or mtime_ms),
                "durationMs": int(meta.get("durationMs") or 0),
                "hz": int(meta.get("hz") or 20),
                "frames": int(meta.get("frames") or 0),
                "peakEntities": int(meta.get("peakEntities") or 0),
                "hits": int(meta.get("hits") or 0),
                "pops": int(meta.get("pops") or 0),
                "kills": int(meta.get("kills") or 0),
                "deaths": int(meta.get("deaths") or 0),
                "bookmarks": int(meta.get("bookmarks") or 0),
                "sizeBytes": int(meta.get("sizeBytes") or size_bytes),
                "overheadUs": int(meta.get("overheadUs") or 0),
                "droppedFrames": int(meta.get("droppedFrames") or 0),
            }
        )
    out.sort(key=lambda x: x["startedAt"], reverse=True)
    return out


class ReplayCanvasWidget(QWidget):
    """Smooth top-down 2D tactical replay canvas with interpolated positions, FOV cones & combat rings."""

    def __init__(self, theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._theme = dict(theme)
        self._replay: Optional[Dict[str, Any]] = None
        self._time_ms: int = 0
        self._follow_self: bool = True
        self._zoom: float = 11.0  # pixels per world block
        self._cam_x: float = 0.0
        self._cam_z: float = 0.0
        self._dragging: bool = False
        self._drag_last = QPointF()
        self.setMinimumHeight(270)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self.setCursor(Qt.CursorShape.OpenHandCursor)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = dict(theme)
        self.update()

    def set_follow_self(self, follow: bool) -> None:
        self._follow_self = bool(follow)
        self.update()

    def set_replay(self, replay: Optional[Dict[str, Any]]) -> None:
        self._replay = replay
        self._time_ms = 0
        self._cam_x = 0.0
        self._cam_z = 0.0
        if replay and replay.get("frames"):
            f0 = replay["frames"][0]["entities"]
            self_ent = next((e for e in f0 if e["kind"] == KIND_SELF), f0[0] if f0 else None)
            if self_ent:
                self._cam_x = self_ent["x"]
                self._cam_z = self_ent["z"]
        self.update()

    def set_time_ms(self, t_ms: int) -> None:
        self._time_ms = max(0, int(t_ms))
        self.update()

    def mousePressEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self._dragging = True
            self._drag_last = event.position()
            self._follow_self = False
            self.setCursor(Qt.CursorShape.ClosedHandCursor)
            event.accept()
            return
        super().mousePressEvent(event)

    def mouseMoveEvent(self, event) -> None:
        if self._dragging:
            dx = event.position().x() - self._drag_last.x()
            dy = event.position().y() - self._drag_last.y()
            self._drag_last = event.position()
            self._cam_x -= dx / max(2.0, self._zoom)
            self._cam_z -= dy / max(2.0, self._zoom)
            self.update()
            event.accept()
            return
        super().mouseMoveEvent(event)

    def mouseReleaseEvent(self, event) -> None:
        if self._dragging:
            self._dragging = False
            self.setCursor(Qt.CursorShape.OpenHandCursor)
        super().mouseReleaseEvent(event)

    def wheelEvent(self, event) -> None:
        delta = event.angleDelta().y()
        if delta:
            factor = 1.14 if delta > 0 else (1.0 / 1.14)
            self._zoom = max(3.5, min(36.0, self._zoom * factor))
            self.update()
            event.accept()
            return
        super().wheelEvent(event)

    def _sample_entities(self) -> List[Dict[str, Any]]:
        if not self._replay or not self._replay.get("frames"):
            return []
        frames = self._replay["frames"]
        t = self._time_ms
        # Binary search for bracketing frames
        lo, hi = 0, len(frames) - 1
        while lo < hi:
            mid = (lo + hi + 1) // 2
            if frames[mid]["t"] <= t:
                lo = mid
            else:
                hi = mid - 1
        f0 = frames[lo]
        if lo + 1 >= len(frames) or frames[lo + 1]["t"] <= f0["t"]:
            return f0["entities"]
        f1 = frames[lo + 1]
        alpha = max(0.0, min(1.0, (t - f0["t"]) / float(f1["t"] - f0["t"])))
        next_by_id = {e["id"]: e for e in f1["entities"]}
        out: List[Dict[str, Any]] = []
        for e0 in f0["entities"]:
            e1 = next_by_id.get(e0["id"])
            if e1 is None:
                out.append(e0)
                continue
            dyaw = ((e1["yaw"] - e0["yaw"] + 180.0) % 360.0) - 180.0
            merged = dict(e0)
            merged["x"] = e0["x"] + (e1["x"] - e0["x"]) * alpha
            merged["y"] = e0["y"] + (e1["y"] - e0["y"]) * alpha
            merged["z"] = e0["z"] + (e1["z"] - e0["z"]) * alpha
            merged["yaw"] = (e0["yaw"] + dyaw * alpha) % 360.0
            merged["hp"] = e0["hp"] + (e1["hp"] - e0["hp"]) * alpha
            out.append(merged)
        return out

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        r = QRectF(self.rect()).adjusted(0.5, 0.5, -0.5, -0.5)
        ac = str(self._theme.get("accent", "#10B981"))
        bg = str(self._theme.get("input_bg", "#0D1117"))
        bd = str(self._theme.get("border", "#1F2937"))
        txt = str(self._theme.get("text", "#F8FAFC"))
        sub = str(self._theme.get("text_sub", "#94A3B8"))

        path = QPainterPath()
        path.addRoundedRect(r, 12.0, 12.0)
        p.fillPath(path, _hcol(bg))
        p.save()
        p.setClipPath(path)

        ents = self._sample_entities()
        if not self._replay or not ents:
            p.setPen(_hcol(sub, 185))
            p.setFont(_rfont(10, 600))
            p.drawText(
                r,
                Qt.AlignmentFlag.AlignCenter,
                "Select a .lcr replay clip to inspect paths, combat pops & telemetry.\n"
                "Record clips for free in-game via the Replays tab or Utility -> Zero-Lag Replay.",
            )
            p.restore()
            p.setPen(QPen(_hcol(bd), 1.0))
            p.drawPath(path)
            p.end()
            return

        if self._follow_self:
            self_ent = next((e for e in ents if e["kind"] == KIND_SELF), ents[0])
            self._cam_x = self_ent["x"]
            self._cam_z = self_ent["z"]

        cx_screen = r.center().x()
        cy_screen = r.center().y()
        zoom = self._zoom

        def _to_px(wx: float, wz: float) -> QPointF:
            return QPointF(cx_screen + (wx - self._cam_x) * zoom, cy_screen + (wz - self._cam_z) * zoom)

        # World coordinate grid (every 8 blocks + chunk lines every 16)
        half_w_blocks = (r.width() * 0.5) / zoom + 2.0
        half_h_blocks = (r.height() * 0.5) / zoom + 2.0
        gx0 = int(math.floor((self._cam_x - half_w_blocks) / 8.0) * 8)
        gx1 = int(math.ceil((self._cam_x + half_w_blocks) / 8.0) * 8)
        gz0 = int(math.floor((self._cam_z - half_h_blocks) / 8.0) * 8)
        gz1 = int(math.ceil((self._cam_z + half_h_blocks) / 8.0) * 8)

        for wx in range(gx0, gx1 + 1, 8):
            sx = cx_screen + (wx - self._cam_x) * zoom
            is_chunk = (wx % 16) == 0
            p.setPen(QPen(QColor(255, 255, 255, 26 if is_chunk else 11), 1.0))
            p.drawLine(QPointF(sx, r.top()), QPointF(sx, r.bottom()))
        for wz in range(gz0, gz1 + 1, 8):
            sy = cy_screen + (wz - self._cam_z) * zoom
            is_chunk = (wz % 16) == 0
            p.setPen(QPen(QColor(255, 255, 255, 26 if is_chunk else 11), 1.0))
            p.drawLine(QPointF(r.left(), sy), QPointF(r.right(), sy))

        # Active motion trail for Self player over recent 1.8 seconds
        frames = self._replay["frames"]
        trail_pts: List[QPointF] = []
        for fr in frames:
            dt_diff = self._time_ms - fr["t"]
            if 0 <= dt_diff <= 1800:
                se = next((e for e in fr["entities"] if e["kind"] == KIND_SELF), None)
                if se:
                    trail_pts.append(_to_px(se["x"], se["z"]))
        if len(trail_pts) >= 2:
            p.setPen(QPen(_hcol(ac, 140), 2.2, Qt.PenStyle.SolidLine, Qt.PenCapStyle.RoundCap))
            for i in range(1, len(trail_pts)):
                p.drawLine(trail_pts[i - 1], trail_pts[i])

        # Active combat / bookmark rings (+/- 1.5s around playhead)
        for ev in self._replay.get("events", []):
            age = self._time_ms - ev["t"]
            if 0 <= age <= 1500:
                frac = age / 1500.0
                pt = _to_px(ev["x"], ev["z"])
                ecol = _hcol(EV_COLORS.get(ev["type"], ac), int(230 * (1.0 - frac)))
                rad = 8.0 + frac * 28.0
                p.setBrush(Qt.BrushStyle.NoBrush)
                p.setPen(QPen(ecol, 2.2))
                p.drawEllipse(pt, rad, rad)
                p.setFont(_rfont(8, 800))
                p.setPen(ecol)
                p.drawText(QPointF(pt.x() + 10.0, pt.y() - 8.0), ev["label"])

        # Entities
        for e in ents:
            pt = _to_px(e["x"], e["z"])
            if not r.adjusted(-40, -40, 40, 40).contains(pt):
                continue
            kind = e["kind"]
            flags = e["flags"]
            hurt = bool(flags & FLAG_HURT)
            elytra = bool(flags & FLAG_ELYTRA)

            if kind == KIND_CRYSTAL:
                sz = 6.5
                poly = QPolygonF([
                    QPointF(pt.x(), pt.y() - sz),
                    QPointF(pt.x() + sz, pt.y()),
                    QPointF(pt.x(), pt.y() + sz),
                    QPointF(pt.x() - sz, pt.y()),
                ])
                p.setBrush(_hcol("#C084FC", 210))
                p.setPen(QPen(QColor("#F5D0FE"), 1.2))
                p.drawPolygon(poly)
                continue

            if kind == KIND_SELF:
                col = _hcol("#EF4444" if hurt else ac)
                rad = 7.5
            elif kind == KIND_PLAYER:
                col = _hcol("#EF4444" if hurt else "#38BDF8")
                rad = 6.5
            elif kind == KIND_HOSTILE:
                col = _hcol("#F97316")
                rad = 5.0
            else:
                col = _hcol("#94A3B8")
                rad = 4.2

            # Player FOV cone
            if kind in (KIND_SELF, KIND_PLAYER):
                yaw_rad = math.radians(e["yaw"] + 90.0)
                cone_len = 26.0 if kind == KIND_SELF else 20.0
                grad = QLinearGradient(pt, QPointF(pt.x() + math.cos(yaw_rad) * cone_len, pt.y() + math.sin(yaw_rad) * cone_len))
                grad.setColorAt(0.0, _hcol(col.name(), 95))
                grad.setColorAt(1.0, _hcol(col.name(), 0))
                p.setPen(Qt.PenStyle.NoPen)
                p.setBrush(grad)
                a1 = yaw_rad - 0.42
                a2 = yaw_rad + 0.42
                cone = QPolygonF([
                    pt,
                    QPointF(pt.x() + math.cos(a1) * cone_len, pt.y() + math.sin(a1) * cone_len),
                    QPointF(pt.x() + math.cos(a2) * cone_len, pt.y() + math.sin(a2) * cone_len),
                ])
                p.drawPolygon(cone)

            if elytra:
                p.setPen(QPen(_hcol("#FACC15", 200), 1.6))
                p.setBrush(Qt.BrushStyle.NoBrush)
                p.drawEllipse(pt, rad + 3.5, rad + 3.5)

            p.setBrush(col)
            p.setPen(QPen(QColor("#FFFFFF" if kind == KIND_SELF else "#0B111A"), 1.5))
            p.drawEllipse(pt, rad, rad)

            if kind in (KIND_SELF, KIND_PLAYER):
                lbl = e.get("name") or ("You" if kind == KIND_SELF else "Player")
                hp_txt = f"{lbl} ({e['hp']:.0f}hp)"
                p.setFont(_rfont(8, 700 if kind == KIND_SELF else 600))
                p.setPen(_hcol(txt, 235))
                p.drawText(QPointF(pt.x() + rad + 5.0, pt.y() + 3.0), hp_txt)

        # HUD overlay on canvas
        p.setPen(_hcol(sub, 195))
        p.setFont(_rfont(8, 600))
        hud_str = f"Camera: ({self._cam_x:.1f}, {self._cam_z:.1f})  ·  Zoom {self._zoom:.1f}x  ·  Drag to pan, Scroll to zoom"
        p.drawText(QPointF(r.left() + 12.0, r.bottom() - 10.0), hud_str)

        p.restore()
        p.setPen(QPen(_hcol(bd), 1.0))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawPath(path)
        p.end()


class ReplayVaultView(QWidget):
    """Free Zero-Lag Replay Vault & Tactical Telemetry Viewer."""

    toast_requested = pyqtSignal(str)

    def __init__(
        self,
        get_instances: Callable[[], List[Dict[str, Any]]],
        get_active_instance: Callable[[], Dict[str, Any]],
        theme: Dict[str, Any],
        icon_fn: Callable[[str, str, int], QPixmap],
        parent: Optional[QWidget] = None,
    ):
        super().__init__(parent)
        self._get_instances = get_instances
        self._get_active_instance = get_active_instance
        self._theme = dict(theme)
        self._icon_fn = icon_fn
        self._current_instance_dir: str = ""
        self._clips: List[Dict[str, Any]] = []
        self._selected_clip: Optional[Dict[str, Any]] = None
        self._decoded_replay: Optional[Dict[str, Any]] = None
        self._playing: bool = False
        self._speed: float = 1.0
        self._playhead_ms: int = 0
        self._scrubbing: bool = False
        self.setObjectName("replayVaultRoot")

        self._play_timer = QTimer(self)
        self._play_timer.setInterval(33)
        self._play_timer.timeout.connect(self._on_play_tick)

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 20, 32, 24)
        root.setSpacing(14)

        # Header
        hdr = QHBoxLayout()
        hdr.setSpacing(12)
        t_col = QVBoxLayout()
        t_col.setSpacing(2)
        t_row = QHBoxLayout()
        t_row.setSpacing(10)
        self._title_lbl = QLabel("Zero-Lag Replay Vault")
        self._title_lbl.setFont(_rfont(22, 800))
        t_row.addWidget(self._title_lbl)

        self._free_badge = QLabel("FREE FOR ALL")
        self._free_badge.setFont(_rfont(8, 800))
        t_row.addWidget(self._free_badge)
        t_row.addStretch(1)
        t_col.addLayout(t_row)

        self._sub_lbl = QLabel(
            "Lock-free binary .lcr captures with zero frame drops — inspect paths, PvP hits, totem pops & bookmarks."
        )
        self._sub_lbl.setWordWrap(True)
        self._sub_lbl.setFont(_rfont(9, 500))
        t_col.addWidget(self._sub_lbl)
        hdr.addLayout(t_col, 1)

        self.inst_cb = AnimatedDropdown(self._theme)
        self.inst_cb.setMinimumWidth(190)
        self.inst_cb.setFixedHeight(36)
        self.inst_cb.currentIndexChanged.connect(self._on_instance_picked)
        hdr.addWidget(self.inst_cb)

        self.btn_refresh = QPushButton("Refresh")
        self.btn_refresh.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_refresh.setFixedHeight(36)
        self.btn_refresh.clicked.connect(lambda: self.refresh(reload_instances=True))
        hdr.addWidget(self.btn_refresh)

        self.btn_open_dir = QPushButton("Open Replays Folder")
        self.btn_open_dir.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_open_dir.setFixedHeight(36)
        self.btn_open_dir.clicked.connect(self._open_replays_folder)
        hdr.addWidget(self.btn_open_dir)
        root.addLayout(hdr)

        # Body Split: Clips Sidebar + Viewer & Telemetry
        body = QHBoxLayout()
        body.setSpacing(14)

        # Left Clips List
        left_card = QFrame()
        left_card.setObjectName("replayCard")
        left_card.setFixedWidth(308)
        ll = QVBoxLayout(left_card)
        ll.setContentsMargins(14, 14, 14, 14)
        ll.setSpacing(10)

        lhdr = QHBoxLayout()
        self._clips_hdr = QLabel("SAVED CLIPS (0)")
        self._clips_hdr.setFont(_rfont(9, 800))
        lhdr.addWidget(self._clips_hdr, 1)
        ll.addLayout(lhdr)

        self._clips_scroll = QScrollArea()
        self._clips_scroll.setWidgetResizable(True)
        self._clips_scroll.setFrameShape(QFrame.Shape.NoFrame)
        self._clips_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        self._clips_scroll.viewport().setAutoFillBackground(False)

        self._clips_host = QWidget()
        self._clips_host.setStyleSheet("background: transparent;")
        self._clips_box = QVBoxLayout(self._clips_host)
        self._clips_box.setContentsMargins(2, 4, 6, 4)
        self._clips_box.setSpacing(8)
        self._clips_scroll.setWidget(self._clips_host)
        ll.addWidget(self._clips_scroll, 1)
        body.addWidget(left_card)

        # Right Viewer Stage + Telemetry + Transport + Events
        right_col = QVBoxLayout()
        right_col.setSpacing(12)

        # Telemetry metrics row
        metrics_row = QHBoxLayout()
        metrics_row.setSpacing(10)
        self._metric_vals: Dict[str, QLabel] = {}
        self._metric_keys: Dict[str, QLabel] = {}
        for mk, title in (
            ("dur", "DURATION & RATE"),
            ("ents", "PEAK ENTITIES"),
            ("combat", "KILLS / POPS / HITS"),
            ("overhead", "CPU OVERHEAD"),
        ):
            mc = QFrame()
            mc.setObjectName("replayMetricCard")
            ml = QVBoxLayout(mc)
            ml.setContentsMargins(12, 9, 12, 9)
            ml.setSpacing(2)
            kl = QLabel(title)
            kl.setFont(_rfont(7, 800))
            vl = QLabel("--")
            vl.setFont(_rfont(11, 800))
            ml.addWidget(kl)
            ml.addWidget(vl)
            self._metric_keys[mk] = kl
            self._metric_vals[mk] = vl
            metrics_row.addWidget(mc, 1)
        right_col.addLayout(metrics_row)

        # Canvas
        self.canvas = ReplayCanvasWidget(self._theme)
        right_col.addWidget(self.canvas, 1)

        # Transport & Timeline Card
        trans_card = QFrame()
        trans_card.setObjectName("replayCard")
        tl = QVBoxLayout(trans_card)
        tl.setContentsMargins(14, 12, 14, 12)
        tl.setSpacing(10)

        ctrl_row = QHBoxLayout()
        ctrl_row.setSpacing(8)
        self.btn_play = QPushButton("Play")
        self.btn_play.setObjectName("replayPrimaryBtn")
        self.btn_play.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_play.setFixedHeight(32)
        self.btn_play.setFixedWidth(84)
        self.btn_play.clicked.connect(self._toggle_play)
        ctrl_row.addWidget(self.btn_play)

        self.btn_speed = QPushButton("1.0x")
        self.btn_speed.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_speed.setFixedHeight(32)
        self.btn_speed.clicked.connect(self._cycle_speed)
        ctrl_row.addWidget(self.btn_speed)

        self.btn_follow = QPushButton("Follow Self: ON")
        self.btn_follow.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_follow.setFixedHeight(32)
        self.btn_follow.clicked.connect(self._toggle_follow)
        ctrl_row.addWidget(self.btn_follow)

        self.scrub = QSlider(Qt.Orientation.Horizontal)
        self.scrub.setRange(0, 1000)
        self.scrub.sliderPressed.connect(self._on_scrub_start)
        self.scrub.sliderMoved.connect(self._on_scrub_moved)
        self.scrub.sliderReleased.connect(self._on_scrub_end)
        ctrl_row.addWidget(self.scrub, 1)

        self.time_lbl = QLabel("00:00 / 00:00")
        self.time_lbl.setFont(_rfont(9, 700))
        ctrl_row.addWidget(self.time_lbl)

        self.btn_delete = QPushButton("Delete Clip")
        self.btn_delete.setObjectName("replayDangerBtn")
        self.btn_delete.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_delete.setFixedHeight(32)
        self.btn_delete.clicked.connect(self._delete_selected_clip)
        ctrl_row.addWidget(self.btn_delete)
        tl.addLayout(ctrl_row)

        # Clickable Combat & Bookmark Events Strip
        ev_hdr_row = QHBoxLayout()
        self._ev_hdr = QLabel("TIMELINE MARKERS (CLICK TO JUMP)")
        self._ev_hdr.setFont(_rfont(7, 800))
        ev_hdr_row.addWidget(self._ev_hdr)
        tl.addLayout(ev_hdr_row)

        ev_scroll = QScrollArea()
        ev_scroll.setFixedHeight(44)
        ev_scroll.setWidgetResizable(True)
        ev_scroll.setFrameShape(QFrame.Shape.NoFrame)
        ev_scroll.setVerticalScrollBarPolicy(Qt.ScrollBarPolicy.ScrollBarAlwaysOff)
        ev_scroll.setStyleSheet("QScrollArea { background: transparent; border: none; }")
        ev_scroll.viewport().setAutoFillBackground(False)

        self._ev_host = QWidget()
        self._ev_host.setStyleSheet("background: transparent;")
        self._ev_row = QHBoxLayout(self._ev_host)
        self._ev_row.setContentsMargins(0, 0, 0, 2)
        self._ev_row.setSpacing(6)
        self._ev_row.setAlignment(Qt.AlignmentFlag.AlignLeft)
        ev_scroll.setWidget(self._ev_host)
        tl.addWidget(ev_scroll)

        right_col.addWidget(trans_card)
        body.addLayout(right_col, 1)
        root.addLayout(body, 1)

        self._follow = True
        self.set_theme(self._theme)
        self.refresh(reload_instances=True)

    def apply_language(self) -> None:
        # Keep clean labels readable across themes
        pass

    def hideEvent(self, event) -> None:
        super().hideEvent(event)
        if self._playing:
            self._playing = False
            self._play_timer.stop()
            self.btn_play.setText("Play")

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = dict(theme)
        t = self._theme
        ac = str(t.get("accent", "#10B981"))
        ink = str(t.get("accent_text") or "#04130D")
        bg_card = str(t.get("card_bg", "#121721"))
        in_bg = str(t.get("input_bg", "#0D1117"))
        bd = str(t.get("border", "#1F2937"))
        txt = str(t.get("text", "#F8FAFC"))
        sub = str(t.get("text_sub", "#94A3B8"))
        pill = str(t.get("pill_bg", "#161D29"))
        pill_h = str(t.get("pill_hover", "#1E293B"))

        self._title_lbl.setStyleSheet(f"color: {txt}; background: transparent;")
        self._sub_lbl.setStyleSheet(f"color: {sub}; background: transparent;")
        self._clips_hdr.setStyleSheet(f"color: {sub}; background: transparent; letter-spacing: 0.6px;")
        self._ev_hdr.setStyleSheet(f"color: {sub}; background: transparent; letter-spacing: 0.6px;")
        self.time_lbl.setStyleSheet(f"color: {txt}; background: transparent;")
        self._free_badge.setStyleSheet(
            f"color: {ac}; background: {_rgba_css(ac, 0.16)}; border: 1px solid {_rgba_css(ac, 0.48)}; "
            f"border-radius: 8px; padding: 3px 10px;"
        )
        for kl in self._metric_keys.values():
            kl.setStyleSheet(f"color: {sub}; background: transparent; letter-spacing: 0.5px;")
        for vl in self._metric_vals.values():
            vl.setStyleSheet(f"color: {txt}; background: transparent;")
        self.inst_cb.set_theme(t)
        self.canvas.set_theme(t)

        self.setStyleSheet(
            f"QWidget#replayVaultRoot {{ background: transparent; }}"
            f"QFrame#replayCard {{ background: {bg_card}; border: 1px solid {bd}; border-radius: 14px; }}"
            f"QFrame#replayMetricCard {{ background: {bg_card}; border: 1px solid {bd}; border-radius: 11px; }}"
            f"QFrame#clipItem {{ background: {in_bg}; border: 1px solid {bd}; border-radius: 10px; }}"
            f"QFrame#clipItemActive {{ background: {_rgba_css(ac, 0.12)}; border: 1.5px solid {_rgba_css(ac, 0.72)}; border-radius: 10px; }}"
            f"QPushButton {{ background: {pill}; color: {txt}; border: 1px solid {bd}; border-radius: 9px; padding: 0 13px; font-weight: 700; }}"
            f"QPushButton:hover {{ background: {pill_h}; border-color: {_rgba_css(ac, 0.45)}; }}"
            f"QPushButton#replayPrimaryBtn {{ background: {ac}; color: {ink}; border: none; font-weight: 800; }}"
            f"QPushButton#replayDangerBtn {{ background: rgba(239,68,68,0.14); color: #FCA5A5; border: 1px solid rgba(239,68,68,0.42); font-weight: 700; }}"
            f"QPushButton#replayDangerBtn:hover {{ background: rgba(239,68,68,0.28); color: #FFFFFF; }}"
        )
        self._render_clip_list()

    def refresh(self, reload_instances: bool = True) -> None:
        if reload_instances:
            instances = self._get_instances() or []
            active = self._get_active_instance() or {}
            active_path = str(active.get("path") or "")
            self.inst_cb.blockSignals(True)
            self.inst_cb.clear()
            sel_idx = 0
            for i, inst in enumerate(instances):
                name = str(inst.get("name") or f"Instance {i + 1}")
                ver = str(inst.get("version") or "")
                ip = str(inst.get("path") or "")
                self.inst_cb.addItem(f"{name} ({ver})" if ver else name, ip)
                if active_path and ip == active_path:
                    sel_idx = i
            if self.inst_cb.count() > 0:
                self.inst_cb.setCurrentIndex(sel_idx)
                self._current_instance_dir = str(self.inst_cb.currentData() or "")
            else:
                self._current_instance_dir = active_path
            self.inst_cb.blockSignals(False)

        self._clips = list_instance_replays(self._current_instance_dir) if self._current_instance_dir else []
        self._clips_hdr.setText(f"SAVED CLIPS ({len(self._clips)})")
        if self._selected_clip:
            still = next((c for c in self._clips if c["path"] == self._selected_clip["path"]), None)
            self._selected_clip = still
        if not self._selected_clip and self._clips:
            self._select_clip(self._clips[0])
        elif not self._clips:
            self._selected_clip = None
            self._decoded_replay = None
            self.canvas.set_replay(None)
            self._clear_playback_ui()
        self._render_clip_list()

    def _on_instance_picked(self, idx: int) -> None:
        self._current_instance_dir = str(self.inst_cb.itemData(idx) or "")
        self._selected_clip = None
        self.refresh(reload_instances=False)

    def _clear_playback_ui(self) -> None:
        self._playing = False
        self._play_timer.stop()
        self.btn_play.setText("Play")
        self._playhead_ms = 0
        self.scrub.setValue(0)
        self.time_lbl.setText("00:00 / 00:00")
        for vl in self._metric_vals.values():
            vl.setText("--")
        while self._ev_row.count():
            it = self._ev_row.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

    def _render_clip_list(self) -> None:
        t = self._theme
        ac = str(t.get("accent", "#10B981"))
        txt = str(t.get("text", "#F8FAFC"))
        sub = str(t.get("text_sub", "#94A3B8"))
        while self._clips_box.count():
            it = self._clips_box.takeAt(0)
            if it.widget():
                it.widget().deleteLater()

        if not self._clips:
            bd = str(t.get("border", "#243044"))
            empty_card = QFrame()
            empty_card.setStyleSheet(
                f"QFrame {{ background: rgba(255,255,255,0.025); border: 1px dashed {bd}; border-radius: 10px; }}"
            )
            empty_card.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
            el = QVBoxLayout(empty_card)
            el.setContentsMargins(14, 14, 14, 16)
            el.setSpacing(8)

            e_title = QLabel("No replays saved in this instance yet.")
            e_title.setWordWrap(True)
            e_title.setFont(_rfont(9, 700))
            e_title.setStyleSheet(f"color: {txt}; background: transparent; border: none;")
            e_title.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
            e_title.setMinimumHeight(max(20, e_title.heightForWidth(228) + 4))
            el.addWidget(e_title)

            e_body = QLabel(
                "Open LowCore in-game (Right Shift) -> Replays -> Start REC, "
                "or enable Zero-Lag Replay in Utility."
            )
            e_body.setWordWrap(True)
            e_body.setFont(_rfont(9, 500))
            e_body.setStyleSheet(f"color: {sub}; background: transparent; border: none;")
            e_body.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
            e_body.setMinimumHeight(max(44, e_body.heightForWidth(228) + 8))
            el.addWidget(e_body)

            self._clips_box.addWidget(empty_card)
            self._clips_box.addStretch(1)
            return

        sel_path = self._selected_clip["path"] if self._selected_clip else ""
        for clip in self._clips:
            is_sel = clip["path"] == sel_path
            card = QFrame()
            card.setObjectName("clipItemActive" if is_sel else "clipItem")
            card.setCursor(Qt.CursorShape.PointingHandCursor)
            cl = QVBoxLayout(card)
            cl.setContentsMargins(11, 9, 11, 9)
            cl.setSpacing(4)

            top = QHBoxLayout()
            title = QLabel(f"{clip['world']} · {_fmt_dur(clip['durationMs'])}")
            title.setFont(_rfont(9, 800))
            title.setStyleSheet(f"color: {txt}; background: transparent; border: none;")
            top.addWidget(title, 1)

            sz = QLabel(_fmt_bytes(clip["sizeBytes"]))
            sz.setFont(_rfont(8, 700))
            sz.setStyleSheet(f"color: {ac if is_sel else sub}; background: transparent; border: none;")
            top.addWidget(sz)
            cl.addLayout(top)

            dt_str = ""
            if clip["startedAt"] > 0:
                try:
                    dt_str = datetime.datetime.fromtimestamp(clip["startedAt"] / 1000.0).strftime("%b %d, %H:%M")
                except Exception:
                    dt_str = ""
            line2 = QLabel(
                f"{dt_str + ' · ' if dt_str else ''}{clip['frames']}f · {clip['kills']}K · {clip['pops']}P · {clip['overheadUs']}us"
            )
            line2.setFont(_rfont(8, 500))
            line2.setStyleSheet(f"color: {sub}; background: transparent; border: none;")
            cl.addWidget(line2)

            card.mousePressEvent = lambda _e, c=clip: self._select_clip(c)
            self._clips_box.addWidget(card)
        self._clips_box.addStretch(1)

    def _select_clip(self, clip: Dict[str, Any]) -> None:
        self._selected_clip = clip
        self._playing = False
        self._play_timer.stop()
        self.btn_play.setText("Play")
        self._render_clip_list()

        try:
            decoded = decode_lcr_replay(clip["path"])
        except Exception as exc:
            self._decoded_replay = None
            self.canvas.set_replay(None)
            self._clear_playback_ui()
            self.toast_requested.emit(f"Could not decode replay: {exc}")
            return

        self._decoded_replay = decoded
        self._playhead_ms = 0
        dur = max(1, int(decoded.get("duration_ms") or clip.get("durationMs") or 1))
        self.scrub.setRange(0, dur)
        self.scrub.setValue(0)
        self.time_lbl.setText(f"00:00 / {_fmt_dur(dur)}")

        self._metric_vals["dur"].setText(f"{_fmt_dur(dur)} @ {decoded.get('hz', 20)} Hz")
        self._metric_vals["ents"].setText(f"{max(clip['peakEntities'], decoded.get('peak_entities', 0))} entities")
        hits = clip.get("hits", sum(1 for e in decoded["events"] if e["type"] == 1))
        pops = clip.get("pops", sum(1 for e in decoded["events"] if e["type"] == 2))
        kills = clip.get("kills", sum(1 for e in decoded["events"] if e["type"] == 3))
        self._metric_vals["combat"].setText(f"{kills} Kills · {pops} Pops · {hits} Hits")
        self._metric_vals["overhead"].setText(f"{clip.get('overheadUs', 0)} µs/tick ({clip.get('droppedFrames', 0)} drop)")

        self._populate_event_markers(decoded.get("events", []))
        self.canvas.set_replay(decoded)

    def _populate_event_markers(self, events: List[Dict[str, Any]]) -> None:
        while self._ev_row.count():
            it = self._ev_row.takeAt(0)
            if it.widget():
                it.widget().deleteLater()
        if not events:
            lbl = QLabel("No combat events or bookmarks recorded in this clip.")
            lbl.setFont(_rfont(8, 500))
            lbl.setStyleSheet(f"color: {self._theme.get('text_sub', '#94A3B8')}; background: transparent;")
            self._ev_row.addWidget(lbl)
            return
        for ev in events[:40]:
            col = EV_COLORS.get(ev["type"], "#38BDF8")
            btn = QPushButton(f"{_fmt_dur(ev['t'])} · {ev['label'][:20]}")
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setFixedHeight(28)
            btn.setStyleSheet(
                f"QPushButton {{ background: {_rgba_css(col, 0.14)}; color: {col}; "
                f"border: 1px solid {_rgba_css(col, 0.42)}; border-radius: 7px; padding: 0 10px; font-size: 11px; font-weight: 700; }}"
                f"QPushButton:hover {{ background: {_rgba_css(col, 0.25)}; }}"
            )
            btn.clicked.connect(lambda _c=False, t_ms=int(ev["t"]): self._jump_to(t_ms))
            self._ev_row.addWidget(btn)

    def _jump_to(self, t_ms: int) -> None:
        if not self._decoded_replay:
            return
        dur = max(1, int(self._decoded_replay.get("duration_ms") or 1))
        self._playhead_ms = max(0, min(dur, t_ms))
        self.scrub.blockSignals(True)
        self.scrub.setValue(self._playhead_ms)
        self.scrub.blockSignals(False)
        self.time_lbl.setText(f"{_fmt_dur(self._playhead_ms)} / {_fmt_dur(dur)}")
        self.canvas.set_time_ms(self._playhead_ms)

    def _toggle_play(self) -> None:
        if not self._decoded_replay:
            return
        dur = max(1, int(self._decoded_replay.get("duration_ms") or 1))
        if not self._playing and self._playhead_ms >= dur:
            self._playhead_ms = 0
        self._playing = not self._playing
        if self._playing:
            self.btn_play.setText("Pause")
            self._play_timer.start()
        else:
            self.btn_play.setText("Play")
            self._play_timer.stop()

    def _on_play_tick(self) -> None:
        if not self._playing or not self._decoded_replay or self._scrubbing:
            return
        dur = max(1, int(self._decoded_replay.get("duration_ms") or 1))
        step = int(round(33 * self._speed))
        self._playhead_ms = min(dur, self._playhead_ms + max(1, step))
        self.scrub.blockSignals(True)
        self.scrub.setValue(self._playhead_ms)
        self.scrub.blockSignals(False)
        self.time_lbl.setText(f"{_fmt_dur(self._playhead_ms)} / {_fmt_dur(dur)}")
        self.canvas.set_time_ms(self._playhead_ms)
        if self._playhead_ms >= dur:
            self._playing = False
            self._play_timer.stop()
            self.btn_play.setText("Play")

    def _cycle_speed(self) -> None:
        speeds = (0.5, 1.0, 2.0, 4.0)
        idx = speeds.index(self._speed) if self._speed in speeds else 1
        self._speed = speeds[(idx + 1) % len(speeds)]
        self.btn_speed.setText(f"{self._speed:.1f}x")

    def _toggle_follow(self) -> None:
        self._follow = not self._follow
        self.canvas.set_follow_self(self._follow)
        self.btn_follow.setText(f"Follow Self: {'ON' if self._follow else 'OFF'}")

    def _on_scrub_start(self) -> None:
        self._scrubbing = True

    def _on_scrub_moved(self, val: int) -> None:
        self._playhead_ms = max(0, int(val))
        dur = max(1, int((self._decoded_replay or {}).get("duration_ms") or 1))
        self.time_lbl.setText(f"{_fmt_dur(self._playhead_ms)} / {_fmt_dur(dur)}")
        self.canvas.set_time_ms(self._playhead_ms)

    def _on_scrub_end(self) -> None:
        self._scrubbing = False

    def _open_replays_folder(self) -> None:
        if not self._current_instance_dir:
            self.toast_requested.emit("Select an instance first.")
            return
        rdir = os.path.join(self._current_instance_dir, "lowcore_replays")
        os.makedirs(rdir, exist_ok=True)
        try:
            if sys.platform == "win32":
                os.startfile(rdir)
            elif sys.platform == "darwin":
                subprocess.Popen(["open", rdir])
            else:
                subprocess.Popen(["xdg-open", rdir])
        except Exception as exc:
            self.toast_requested.emit(f"Could not open folder: {exc}")

    def _delete_selected_clip(self) -> None:
        if not self._selected_clip:
            return
        fp = self._selected_clip["path"]
        mp = self._selected_clip["meta_path"]
        fname = self._selected_clip["file"]
        for p_rm in (fp, mp):
            if p_rm and os.path.isfile(p_rm):
                try:
                    os.remove(p_rm)
                except OSError:
                    pass
        self._selected_clip = None
        self.refresh(reload_instances=False)
        self.toast_requested.emit(f"Deleted replay {fname}")

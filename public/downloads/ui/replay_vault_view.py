"""
LowCore Screen Replay Vault & Built-In Screen Video Recorder (PyQt6)

100% FREE for all LowCore users (never license-gated).
- Plays real gameplay screen recordings (.avi Motion-JPEG written by ReplayEngine, plus .mp4/.mkv/.webm via OpenCV/external player).
- Includes a built-in low-overhead Desktop/Game Screen Recorder (writes standard RIFF Motion-JPEG .avi + .meta.json)
  so users can capture screen video straight from the launcher or in-game (Right Shift -> Replays).
- Preserves clickable PvP Kill / Totem Pop / Bookmark timeline markers synced to the video timestamp.
"""

from __future__ import annotations

import datetime
import json
import os
import queue
import struct
import subprocess
import sys
import threading
import time
from collections import OrderedDict
from functools import lru_cache
from typing import Any, Callable, Dict, List, Optional, Tuple

from PyQt6.QtCore import QBuffer, QIODevice, QPointF, QRectF, Qt, QTimer, pyqtSignal
from PyQt6.QtGui import QColor, QFont, QImage, QPainter, QPainterPath, QPen, QPixmap
from PyQt6.QtWidgets import (
    QApplication,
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

VIDEO_EXTS = (".avi", ".mp4", ".mkv", ".webm")
ALL_REPLAY_EXTS = VIDEO_EXTS + (".lcr",)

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


def _build_avi_header(width: int, height: int, fps: int) -> bytes:
    us_per_frame = max(16_667, 1_000_000 // max(1, fps))
    avih = struct.pack(
        "<IIIIIIIIIIIIII",
        us_per_frame,
        fps * 120_000,
        0,
        0x00000810,
        0,
        0,
        1,
        1_048_576,
        width,
        height,
        0, 0, 0, 0,
    )
    strh = struct.pack(
        "<4s4sIHHIIIIIIIIhhhh",
        b"vids",
        b"MJPG",
        0,
        0,
        0,
        0,
        1000,
        fps * 1000,
        0,
        0,
        1_048_576,
        0xFFFFFFFF,
        0,
        0, 0, width, height,
    )
    strf = struct.pack(
        "<IiiHH4sIiiii",
        40,
        width,
        height,
        1,
        24,
        b"MJPG",
        width * height * 3,
        0, 0, 0, 0,
    )
    strl_payload = b"strl" + b"strh" + struct.pack("<I", len(strh)) + strh + b"strf" + struct.pack("<I", len(strf)) + strf
    strl_list = b"LIST" + struct.pack("<I", len(strl_payload)) + strl_payload
    hdrl_payload = b"hdrl" + b"avih" + struct.pack("<I", len(avih)) + avih + strl_list
    hdrl_list = b"LIST" + struct.pack("<I", len(hdrl_payload)) + hdrl_payload
    riff_hdr = b"RIFF" + struct.pack("<I", 0) + b"AVI "
    movi_hdr = b"LIST" + struct.pack("<I", 0) + b"movi"
    return riff_hdr + hdrl_list + movi_hdr


class AviMjpegVideo:
    """Random-access indexed Motion-JPEG .avi reader using zero external dependencies."""

    def __init__(self, path: str):
        self.path = path
        self.width = 0
        self.height = 0
        self.fps = 20.0
        self.duration_ms = 0
        self.frames: List[Tuple[int, int]] = []  # (abs_offset, size)
        self._fp = None
        self._cache: OrderedDict[int, QImage] = OrderedDict()
        self._parse()

    def _parse(self) -> None:
        file_size = os.path.getsize(self.path)
        if file_size < 64:
            raise ValueError("Video file is empty or incomplete.")
        f = open(self.path, "rb")
        self._fp = f

        riff_hdr = f.read(12)
        if len(riff_hdr) < 12 or riff_hdr[0:4] != b"RIFF" or riff_hdr[8:12] != b"AVI ":
            raise ValueError("Not a valid RIFF AVI file.")

        us_per_frame = 50_000
        strh_scale = 0
        strh_rate = 0
        movi_list_type_pos = -1
        movi_end = file_size
        idx1_entries: List[Tuple[int, int]] = []
        scanned_chunks: List[Tuple[int, int]] = []

        # Walk top-level RIFF chunks / LISTs cleanly
        pos = 12
        while pos + 8 <= file_size:
            f.seek(pos)
            ch = f.read(8)
            if len(ch) < 8:
                break
            cid = ch[0:4]
            csize = struct.unpack("<I", ch[4:8])[0]
            data_start = pos + 8

            if cid == b"LIST":
                ltype = f.read(4)
                if len(ltype) < 4:
                    break
                list_end = min(file_size, data_start + csize) if csize > 0 else file_size
                if ltype == b"hdrl":
                    self._parse_hdrl(f, data_start + 4, list_end)
                    us_per_frame = self._parsed_us_per_frame or us_per_frame
                    strh_scale = self._parsed_scale
                    strh_rate = self._parsed_rate
                elif ltype == b"movi":
                    movi_list_type_pos = data_start  # position of b"movi"
                    movi_end = list_end
                if csize == 0:
                    # Unfinalized LIST (e.g., if game force-killed mid-write): stop at movi_end = file_size
                    break
                pos = data_start + csize + (csize & 1)
            elif cid == b"idx1":
                idx_bytes = f.read(min(csize, file_size - data_start))
                for off in range(0, len(idx_bytes) - 15, 16):
                    ckid = idx_bytes[off:off + 4]
                    _flags, ck_off, ck_sz = struct.unpack("<III", idx_bytes[off + 4:off + 16])
                    if ckid in (b"00dc", b"00db") and ck_sz > 0:
                        idx1_entries.append((ck_off, ck_sz))
                pos = data_start + csize + (csize & 1)
            else:
                pos = data_start + csize + (csize & 1)

        if movi_list_type_pos >= 0 and idx1_entries:
            # Determine whether idx1 offsets are relative to b"movi" (+movi_list_type_pos) or relative to start-of-chunk (+movi_list_type_pos+4)
            valid: List[Tuple[int, int]] = []
            first_rel, _ = idx1_entries[0]
            probe_base = movi_list_type_pos
            f.seek(probe_base + first_rel)
            if f.read(4) not in (b"00dc", b"00db"):
                # Some writers store absolute offsets
                if first_rel >= 12:
                    f.seek(first_rel)
                    if f.read(4) in (b"00dc", b"00db"):
                        probe_base = 0
            for rel_off, sz in idx1_entries:
                abs_data = probe_base + rel_off + 8
                if 0 < abs_data < file_size and sz > 0:
                    valid.append((abs_data, sz))
            if valid:
                self.frames = valid

        if not self.frames and movi_list_type_pos >= 0:
            # Fallback: sequentially scan movi chunks cleanly (works even on crash-truncated AVI!)
            p = movi_list_type_pos + 4
            limit = min(file_size, movi_end)
            while p + 8 <= limit:
                f.seek(p)
                hdr = f.read(8)
                if len(hdr) < 8:
                    break
                cid = hdr[0:4]
                sz = struct.unpack("<I", hdr[4:8])[0]
                if cid == b"idx1":
                    break
                if cid in (b"00dc", b"00db") and 0 < sz <= (limit - p - 8):
                    scanned_chunks.append((p + 8, sz))
                step = 8 + sz + (sz & 1)
                if step <= 8:
                    break
                p += step
            self.frames = scanned_chunks

        if not self.frames:
            # Ultimate recovery scan for pre-fix or misaligned AVI headers: locate b"00dc" followed by JPEG SOI (0xFF 0xD8)
            f.seek(0)
            head_probe = f.read(min(file_size, 65536))
            anchor = head_probe.find(b"00dc")
            while anchor >= 0 and anchor + 10 <= len(head_probe):
                sz = struct.unpack("<I", head_probe[anchor + 4:anchor + 8])[0]
                if 32 <= sz <= file_size and head_probe[anchor + 8:anchor + 10] == b"\xff\xd8":
                    p = anchor
                    recovered: List[Tuple[int, int]] = []
                    while p + 8 <= file_size:
                        f.seek(p)
                        hdr = f.read(8)
                        if len(hdr) < 8:
                            break
                        cid = hdr[0:4]
                        csz = struct.unpack("<I", hdr[4:8])[0]
                        if cid == b"idx1":
                            break
                        if cid in (b"00dc", b"00db") and 0 < csz <= (file_size - p - 8):
                            recovered.append((p + 8, csz))
                        step = 8 + csz + (csz & 1)
                        if step <= 8:
                            break
                        p += step
                    self.frames = recovered
                    break
                anchor = head_probe.find(b"00dc", anchor + 1)

        if strh_scale > 0 and strh_rate > 0:
            self.fps = max(1.0, min(120.0, strh_rate / float(strh_scale)))
        elif us_per_frame > 0:
            self.fps = max(1.0, min(120.0, 1_000_000.0 / float(us_per_frame)))

        if self.frames:
            self.duration_ms = max(100, int(round((len(self.frames) / self.fps) * 1000.0)))

    def _parse_hdrl(self, f, start: int, end: int) -> None:
        self._parsed_us_per_frame = 0
        self._parsed_scale = 0
        self._parsed_rate = 0
        p = start
        while p + 8 <= end:
            f.seek(p)
            ch = f.read(8)
            if len(ch) < 8:
                break
            cid = ch[0:4]
            sz = struct.unpack("<I", ch[4:8])[0]
            dstart = p + 8
            if cid == b"avih" and sz >= 40:
                avih = f.read(40)
                uspf, _, _, _, _, _, _, _, w, h = struct.unpack("<IIIIIIIIII", avih)
                self._parsed_us_per_frame = uspf
                if w > 0 and h > 0:
                    self.width = w
                    self.height = h
            elif cid == b"LIST":
                ltype = f.read(4)
                if ltype == b"strl":
                    self._parse_strl(f, dstart + 4, min(end, dstart + sz))
            p = dstart + sz + (sz & 1)

    def _parse_strl(self, f, start: int, end: int) -> None:
        p = start
        while p + 8 <= end:
            f.seek(p)
            ch = f.read(8)
            if len(ch) < 8:
                break
            cid = ch[0:4]
            sz = struct.unpack("<I", ch[4:8])[0]
            dstart = p + 8
            if cid == b"strh" and sz >= 48:
                raw = f.read(48)
                fcc_type, _, _, _, _, _, scale, rate = struct.unpack("<4s4sIHHIII", raw[:28])
                if fcc_type == b"vids":
                    self._parsed_scale = scale
                    self._parsed_rate = rate
            elif cid == b"strf" and sz >= 16 and (self.width == 0 or self.height == 0):
                raw = f.read(16)
                _, w, h, _, _ = struct.unpack("<IiiHH", raw)
                if w > 0 and abs(h) > 0:
                    self.width = w
                    self.height = abs(h)
            p = dstart + sz + (sz & 1)

    def frame_index_for_ms(self, t_ms: int) -> int:
        if not self.frames:
            return 0
        idx = int(round((max(0, t_ms) / 1000.0) * self.fps))
        return max(0, min(len(self.frames) - 1, idx))

    def get_frame(self, idx: int) -> Optional[QImage]:
        if not self.frames or self._fp is None:
            return None
        idx = max(0, min(len(self.frames) - 1, idx))
        cached = self._cache.get(idx)
        if cached is not None:
            self._cache.move_to_end(idx)
            return cached
        offset, size = self.frames[idx]
        try:
            self._fp.seek(offset)
            jpg = self._fp.read(size)
            img = QImage.fromData(jpg, "JPG")
            if img.isNull():
                return None
            if self.width <= 0 or self.height <= 0:
                self.width = img.width()
                self.height = img.height()
            self._cache[idx] = img
            while len(self._cache) > 36:
                self._cache.popitem(last=False)
            return img
        except Exception:
            return None

    def close(self) -> None:
        if self._fp is not None:
            try:
                self._fp.close()
            except Exception:
                pass
            self._fp = None
        self._cache.clear()


class OpenCvVideoReader:
    """Optional reader for .mp4/.mkv/.webm files if OpenCV is installed."""

    def __init__(self, path: str):
        import cv2  # type: ignore

        self._cv2 = cv2
        self.path = path
        self._cap = cv2.VideoCapture(path)
        if not self._cap.isOpened():
            raise RuntimeError("OpenCV failed to open video stream")
        self.fps = max(1.0, float(self._cap.get(cv2.CAP_PROP_FPS) or 20.0))
        self.total_frames = max(0, int(self._cap.get(cv2.CAP_PROP_FRAME_COUNT) or 0))
        self.width = int(self._cap.get(cv2.CAP_PROP_FRAME_WIDTH) or 0)
        self.height = int(self._cap.get(cv2.CAP_PROP_FRAME_HEIGHT) or 0)
        self.duration_ms = int(round((self.total_frames / self.fps) * 1000.0)) if self.total_frames > 0 else 0
        self._cache: OrderedDict[int, QImage] = OrderedDict()
        self._last_idx = -1

    @property
    def frames(self) -> int:
        return self.total_frames

    def frame_index_for_ms(self, t_ms: int) -> int:
        if self.total_frames <= 0:
            return 0
        idx = int(round((max(0, t_ms) / 1000.0) * self.fps))
        return max(0, min(self.total_frames - 1, idx))

    def get_frame(self, idx: int) -> Optional[QImage]:
        if self.total_frames <= 0 or self._cap is None:
            return None
        idx = max(0, min(self.total_frames - 1, idx))
        if idx in self._cache:
            self._cache.move_to_end(idx)
            return self._cache[idx]
        if idx != self._last_idx + 1:
            self._cap.set(self._cv2.CAP_PROP_POS_FRAMES, idx)
        ok, frame = self._cap.read()
        self._last_idx = idx
        if not ok or frame is None:
            return None
        rgb = self._cv2.cvtColor(frame, self._cv2.COLOR_BGR2RGB)
        h, w, ch = rgb.shape
        qimg = QImage(rgb.data, w, h, ch * w, QImage.Format.Format_RGB888).copy()
        self._cache[idx] = qimg
        while len(self._cache) > 24:
            self._cache.popitem(last=False)
        return qimg

    def close(self) -> None:
        if self._cap is not None:
            try:
                self._cap.release()
            except Exception:
                pass
            self._cap = None
        self._cache.clear()


class LauncherScreenRecorder:
    """Lightweight off-thread Motion-JPEG .avi screen recorder driven by Qt QScreen.grabWindow(0)."""

    def __init__(self, replay_dir: str, instance_label: str = "Launcher Screen", fps: int = 20, max_height: int = 720):
        self.replay_dir = replay_dir
        self.instance_label = instance_label
        self.fps = max(10, min(30, fps))
        self.max_height = max_height
        os.makedirs(self.replay_dir, exist_ok=True)
        stamp = datetime.datetime.now().strftime("%Y%m%d_%H%M%S")
        fname = f"screen_{stamp}.avi"
        suf = 1
        while os.path.exists(os.path.join(self.replay_dir, fname)):
            fname = f"screen_{stamp}_{suf}.avi"
            suf += 1
        self.file_name = fname
        self.final_path = os.path.join(self.replay_dir, fname)
        self.tmp_path = self.final_path + ".tmp"
        self.width = 0
        self.height = 0
        self.frame_count = 0
        self.started_ms = int(time.time() * 1000)
        self._t0 = time.monotonic()
        self._q: "queue.Queue[Optional[bytes]]" = queue.Queue(maxsize=24)
        self._stop = False
        self._thread = threading.Thread(target=self._writer_loop, name="LowCore-LauncherRec", daemon=True)
        self._thread.start()

    def push_qimage(self, img: QImage) -> None:
        if self._stop or img.isNull():
            return
        if self.width == 0 or self.height == 0:
            iw, ih = img.width(), img.height()
            if ih > self.max_height:
                scale = self.max_height / float(ih)
                w = max(16, int(round(iw * scale)) & ~1)
                h = max(16, self.max_height & ~1)
            else:
                w = max(16, iw & ~1)
                h = max(16, ih & ~1)
            self.width, self.height = w, h

        if img.width() != self.width or img.height() != self.height:
            img = img.scaled(
                self.width,
                self.height,
                Qt.AspectRatioMode.IgnoreAspectRatio,
                Qt.TransformationMode.SmoothTransformation,
            )

        qbuf = QBuffer()
        qbuf.open(QIODevice.OpenModeFlag.WriteOnly)
        img.save(qbuf, "JPG", 82)
        jpg = bytes(qbuf.data())
        qbuf.close()
        if not jpg:
            return
        try:
            self._q.put_nowait(jpg)
        except queue.Full:
            pass

    def elapsed_ms(self) -> int:
        return max(0, int((time.monotonic() - self._t0) * 1000.0))

    def stop(self) -> Optional[str]:
        if self._stop:
            return self.final_path if os.path.isfile(self.final_path) else None
        self._stop = True
        try:
            self._q.put(None, timeout=1.0)
        except queue.Full:
            pass
        self._thread.join(timeout=4.0)
        return self.final_path if os.path.isfile(self.final_path) else None

    def _writer_loop(self) -> None:
        hdr = b""
        index: List[Tuple[int, int]] = []
        frames = 0
        bytes_written = 0
        movi_size_pos = 0
        movi_type_pos = 0
        try:
            with open(self.tmp_path, "wb") as fp:
                while True:
                    jpg = self._q.get()
                    if jpg is None:
                        break
                    if not hdr:
                        w = max(16, self.width)
                        h = max(16, self.height)
                        hdr = _build_avi_header(w, h, self.fps)
                        movi_size_pos = len(hdr) - 8
                        movi_type_pos = len(hdr) - 4
                        fp.write(hdr)
                        bytes_written = len(hdr)
                    off_rel = bytes_written - movi_type_pos
                    fp.write(b"00dc" + struct.pack("<I", len(jpg)))
                    fp.write(jpg)
                    bytes_written += 8 + len(jpg)
                    if len(jpg) & 1:
                        fp.write(b"\x00")
                        bytes_written += 1
                    index.append((off_rel, len(jpg)))
                    frames += 1
                    self.frame_count = frames

                if frames > 0:
                    movi_end = bytes_written
                    idx_hdr = b"idx1" + struct.pack("<I", len(index) * 16)
                    fp.write(idx_hdr)
                    bytes_written += 8
                    for off_rel, sz in index:
                        fp.write(struct.pack("<4sIII", b"00dc", 0x00000010, off_rel, sz))
                        bytes_written += 16
                    fp.flush()

            if frames > 0:
                dur_ms = max(100, self.elapsed_ms())
                us_per_frame = max(16_667, min(250_000, (dur_ms * 1000) // frames))
                eff_rate = max(1000, min(60000, int(round((frames * 1_000_000.0) / dur_ms))))
                with open(self.tmp_path, "r+b") as raf:
                    raf.seek(4)
                    raf.write(struct.pack("<I", bytes_written - 8))
                    # avih starts at offset 32
                    raf.seek(32)
                    raf.write(struct.pack("<I", us_per_frame))
                    raf.seek(32 + 16)
                    raf.write(struct.pack("<I", frames))
                    # strh starts at offset 108
                    raf.seek(108 + 24)
                    raf.write(struct.pack("<I", eff_rate))
                    raf.seek(108 + 32)
                    raf.write(struct.pack("<I", frames))
                    raf.seek(movi_size_pos)
                    raf.write(struct.pack("<I", movi_end - movi_type_pos))
                os.replace(self.tmp_path, self.final_path)
                meta = {
                    "format": "avi",
                    "file": self.file_name,
                    "world": self.instance_label,
                    "player": "Desktop Screen",
                    "startedAt": self.started_ms,
                    "durationMs": dur_ms,
                    "hz": self.fps,
                    "fps": self.fps,
                    "width": self.width,
                    "height": self.height,
                    "frames": frames,
                    "events": 0,
                    "hits": 0,
                    "pops": 0,
                    "kills": 0,
                    "deaths": 0,
                    "bookmarks": 0,
                    "sizeBytes": os.path.getsize(self.final_path),
                    "overheadUs": 0,
                    "droppedFrames": 0,
                    "eventsList": [],
                }
                stem = os.path.splitext(self.file_name)[0]
                with open(os.path.join(self.replay_dir, f"{stem}.meta.json"), "w", encoding="utf-8") as mf:
                    json.dump(meta, mf, indent=2)
            elif os.path.isfile(self.tmp_path):
                os.remove(self.tmp_path)
        except Exception:
            if os.path.isfile(self.tmp_path):
                try:
                    os.remove(self.tmp_path)
                except OSError:
                    pass


def _probe_avi_quick(path: str) -> Tuple[int, int, int, int, int]:
    """Quickly reads width, height, fps, frames, durationMs from AVI header without decoding frames."""
    try:
        with open(path, "rb") as f:
            hdr = f.read(160)
        if len(hdr) >= 148 and hdr[0:4] == b"RIFF" and hdr[8:12] == b"AVI ":
            uspf = struct.unpack("<I", hdr[32:36])[0]
            total_f = struct.unpack("<I", hdr[32 + 16:32 + 20])[0]
            w = struct.unpack("<I", hdr[32 + 32:32 + 36])[0]
            h = struct.unpack("<I", hdr[32 + 36:32 + 40])[0]
            fps = int(round(1_000_000.0 / uspf)) if uspf > 0 else 20
            dur_ms = int(round((total_f * uspf) / 1000.0)) if (total_f > 0 and uspf > 0) else 0
            return int(w), int(h), max(1, fps), int(total_f), int(dur_ms)
    except Exception:
        pass
    return 0, 0, 20, 0, 0


def list_instance_replays(instance_dir: str) -> List[Dict[str, Any]]:
    rdir = os.path.join(instance_dir, "lowcore_replays")
    if not os.path.isdir(rdir):
        return []
    out: List[Dict[str, Any]] = []
    for fn in os.listdir(rdir):
        lower = fn.lower()
        if not any(lower.endswith(ext) for ext in ALL_REPLAY_EXTS):
            continue
        fp = os.path.join(rdir, fn)
        if not os.path.isfile(fp):
            continue
        stem = os.path.splitext(fn)[0]
        ext = os.path.splitext(lower)[1].lstrip(".")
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

        w = int(meta.get("width") or 0)
        h = int(meta.get("height") or 0)
        fps = int(meta.get("fps") or meta.get("hz") or 20)
        frames = int(meta.get("frames") or 0)
        dur_ms = int(meta.get("durationMs") or 0)
        if ext == "avi" and (frames == 0 or w == 0):
            pw, ph, pfps, pframes, pdur = _probe_avi_quick(fp)
            w = w or pw
            h = h or ph
            fps = pfps or fps
            frames = frames or pframes
            dur_ms = dur_ms or pdur

        out.append(
            {
                "file": fn,
                "ext": ext,
                "is_video": ext in ("avi", "mp4", "mkv", "webm"),
                "path": fp,
                "meta_path": meta_fp,
                "world": str(meta.get("world") or ("Screen Capture" if ext != "lcr" else "Legacy Telemetry")),
                "player": str(meta.get("player") or "Player"),
                "startedAt": int(meta.get("startedAt") or mtime_ms),
                "durationMs": dur_ms,
                "fps": fps,
                "width": w,
                "height": h,
                "frames": frames,
                "hits": int(meta.get("hits") or 0),
                "pops": int(meta.get("pops") or 0),
                "kills": int(meta.get("kills") or 0),
                "deaths": int(meta.get("deaths") or 0),
                "bookmarks": int(meta.get("bookmarks") or 0),
                "sizeBytes": int(meta.get("sizeBytes") or size_bytes),
                "overheadUs": int(meta.get("overheadUs") or 0),
                "droppedFrames": int(meta.get("droppedFrames") or 0),
                "eventsList": meta.get("eventsList") if isinstance(meta.get("eventsList"), list) else [],
            }
        )
    out.sort(key=lambda x: x["startedAt"], reverse=True)
    return out


class ReplayVideoPlayerWidget(QWidget):
    """Real video viewport displaying decoded screen recording frames, recording preview, and event overlays."""

    toggle_play_requested = pyqtSignal()

    def __init__(self, theme: Dict[str, Any], parent: Optional[QWidget] = None):
        super().__init__(parent)
        self._theme = dict(theme)
        self._frame_img: Optional[QImage] = None
        self._clip_meta: Optional[Dict[str, Any]] = None
        self._events: List[Dict[str, Any]] = []
        self._time_ms: int = 0
        self._status_msg: str = ""
        self._is_recording: bool = False
        self._rec_elapsed_ms: int = 0
        self._rec_frames: int = 0
        self.setMinimumHeight(290)
        self.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Expanding)
        self.setCursor(Qt.CursorShape.PointingHandCursor)

    def set_theme(self, theme: Dict[str, Any]) -> None:
        self._theme = dict(theme)
        self.update()

    def set_clip(self, clip: Optional[Dict[str, Any]], events: Optional[List[Dict[str, Any]]] = None, status_msg: str = "") -> None:
        self._clip_meta = clip
        self._events = list(events or [])
        self._status_msg = status_msg
        if clip is None:
            self._frame_img = None
        self.update()

    def set_frame(self, img: Optional[QImage], t_ms: int = 0) -> None:
        self._frame_img = img
        self._time_ms = max(0, int(t_ms))
        self.update()

    def set_live_recording(self, active: bool, elapsed_ms: int = 0, frames: int = 0, preview: Optional[QImage] = None) -> None:
        self._is_recording = bool(active)
        self._rec_elapsed_ms = max(0, int(elapsed_ms))
        self._rec_frames = max(0, int(frames))
        if active and preview is not None and not preview.isNull():
            self._frame_img = preview
        elif not active and self._clip_meta is None:
            self._frame_img = None
        self.update()

    def mouseDoubleClickEvent(self, event) -> None:
        if event.button() == Qt.MouseButton.LeftButton:
            self.toggle_play_requested.emit()
            event.accept()
            return
        super().mouseDoubleClickEvent(event)

    def paintEvent(self, event) -> None:
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing, True)
        p.setRenderHint(QPainter.RenderHint.SmoothPixmapTransform, True)

        r = QRectF(self.rect()).adjusted(0.5, 0.5, -0.5, -0.5)
        ac = str(self._theme.get("accent", "#10B981"))
        bd = str(self._theme.get("border", "#1F2937"))
        sub = str(self._theme.get("text_sub", "#94A3B8"))

        path = QPainterPath()
        path.addRoundedRect(r, 12.0, 12.0)
        p.fillPath(path, QColor("#070A0F"))
        p.save()
        p.setClipPath(path)

        if self._frame_img is not None and not self._frame_img.isNull():
            iw = self._frame_img.width()
            ih = self._frame_img.height()
            if iw > 0 and ih > 0:
                scale = min(r.width() / float(iw), r.height() / float(ih))
                dw = iw * scale
                dh = ih * scale
                dx = r.left() + (r.width() - dw) * 0.5
                dy = r.top() + (r.height() - dh) * 0.5
                p.drawImage(QRectF(dx, dy, dw, dh), self._frame_img)

            # Active combat/bookmark badge near current playhead (+/- 1.6s)
            if not self._is_recording:
                active_evs = [
                    ev for ev in self._events
                    if 0 <= (self._time_ms - int(ev.get("t", 0))) <= 1600
                ]
                if active_evs:
                    ev = active_evs[-1]
                    ecol = _hcol(EV_COLORS.get(int(ev.get("type", 5)), ac), 235)
                    lbl_txt = f"{ev.get('kind', 'EVENT')} · {ev.get('label', '')}"
                    p.setFont(_rfont(9, 800))
                    fm = p.fontMetrics()
                    bw = min(r.width() - 32.0, fm.horizontalAdvance(lbl_txt) + 22.0)
                    brect = QRectF(r.left() + 14.0, r.top() + 14.0, bw, 28.0)
                    p.setBrush(QColor(10, 14, 22, 205))
                    p.setPen(QPen(ecol, 1.4))
                    p.drawRoundedRect(brect, 8.0, 8.0)
                    p.setPen(ecol)
                    p.drawText(brect.adjusted(10, 0, -10, 0), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, lbl_txt)

            # Bottom subtle metadata pill
            if self._clip_meta and not self._is_recording:
                w = self._clip_meta.get("width") or self._frame_img.width()
                h = self._clip_meta.get("height") or self._frame_img.height()
                fps = self._clip_meta.get("fps", 20)
                info_txt = f"{self._clip_meta.get('file', '')} · {w}x{h} · {fps} FPS · Double-click to Play/Pause"
                p.setFont(_rfont(8, 600))
                p.setPen(QColor(226, 232, 240, 190))
                p.drawText(QPointF(r.left() + 14.0, r.bottom() - 10.0), info_txt)
        else:
            p.setPen(_hcol(sub, 205))
            p.setFont(_rfont(10, 600))
            msg = self._status_msg or (
                "No video clip loaded yet.\n\n"
                "Click 'Record Screen' at top-right to capture your screen right now,\n"
                "or press Right Shift inside Minecraft -> Replays -> Start REC to record gameplay video."
            )
            p.drawText(r.adjusted(28, 20, -28, -20), Qt.AlignmentFlag.AlignCenter | Qt.TextFlag.TextWordWrap, msg)

        if self._is_recording:
            badge_txt = f"REC  {_fmt_dur(self._rec_elapsed_ms)}  ·  {self._rec_frames} frames  ·  Saving .avi"
            p.setFont(_rfont(9, 800))
            bw = p.fontMetrics().horizontalAdvance(badge_txt) + 34.0
            brect = QRectF(r.left() + 14.0, r.top() + 14.0, bw, 30.0)
            p.setBrush(QColor(15, 20, 30, 225))
            p.setPen(QPen(QColor("#EF4444"), 1.5))
            p.drawRoundedRect(brect, 9.0, 9.0)
            p.setBrush(QColor("#EF4444"))
            p.setPen(Qt.PenStyle.NoPen)
            p.drawEllipse(QPointF(brect.left() + 14.0, brect.center().y()), 4.5, 4.5)
            p.setPen(QColor("#F8FAFC"))
            p.drawText(brect.adjusted(24, 0, -10, 0), Qt.AlignmentFlag.AlignVCenter | Qt.AlignmentFlag.AlignLeft, badge_txt)

        p.restore()
        p.setPen(QPen(_hcol("#EF4444" if self._is_recording else bd), 1.4 if self._is_recording else 1.0))
        p.setBrush(Qt.BrushStyle.NoBrush)
        p.drawPath(path)
        p.end()


class ReplayVaultView(QWidget):
    """Free Screen Replay Vault — Record screen video & play back gameplay recordings."""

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
        self._reader: Any = None
        self._playing: bool = False
        self._speed: float = 1.0
        self._playhead_ms: int = 0
        self._duration_ms: int = 0
        self._last_drawn_frame: int = -1
        self._scrubbing: bool = False
        self._recorder: Optional[LauncherScreenRecorder] = None
        self.setObjectName("replayVaultRoot")

        self._play_timer = QTimer(self)
        self._play_timer.setInterval(33)
        self._play_timer.timeout.connect(self._on_play_tick)

        self._rec_timer = QTimer(self)
        self._rec_timer.setInterval(50)  # 20 FPS screen capture
        self._rec_timer.timeout.connect(self._on_rec_tick)

        root = QVBoxLayout(self)
        root.setContentsMargins(32, 20, 32, 24)
        root.setSpacing(14)

        # Header
        hdr = QHBoxLayout()
        hdr.setSpacing(10)
        t_col = QVBoxLayout()
        t_col.setSpacing(2)
        t_row = QHBoxLayout()
        t_row.setSpacing(10)
        self._title_lbl = QLabel("Screen Replay Vault")
        self._title_lbl.setFont(_rfont(22, 800))
        t_row.addWidget(self._title_lbl)

        self._free_badge = QLabel("FREE FOR ALL")
        self._free_badge.setFont(_rfont(8, 800))
        t_row.addWidget(self._free_badge)
        t_row.addStretch(1)
        t_col.addLayout(t_row)

        self._sub_lbl = QLabel(
            "Record real screen video (.avi) directly or in-game (Right Shift -> Replays) and play back with combat timestamps."
        )
        self._sub_lbl.setWordWrap(True)
        self._sub_lbl.setFont(_rfont(9, 500))
        t_col.addWidget(self._sub_lbl)
        hdr.addLayout(t_col, 1)

        self.inst_cb = AnimatedDropdown(self._theme)
        self.inst_cb.setMinimumWidth(180)
        self.inst_cb.setFixedHeight(36)
        self.inst_cb.currentIndexChanged.connect(self._on_instance_picked)
        hdr.addWidget(self.inst_cb)

        self.btn_record = QPushButton("Record Screen")
        self.btn_record.setObjectName("replayPrimaryBtn")
        self.btn_record.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_record.setFixedHeight(36)
        self.btn_record.clicked.connect(self._toggle_screen_recording)
        hdr.addWidget(self.btn_record)

        self.btn_refresh = QPushButton("Refresh")
        self.btn_refresh.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_refresh.setFixedHeight(36)
        self.btn_refresh.clicked.connect(lambda: self.refresh(reload_instances=True))
        hdr.addWidget(self.btn_refresh)

        self.btn_open_dir = QPushButton("Open Folder")
        self.btn_open_dir.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_open_dir.setFixedHeight(36)
        self.btn_open_dir.clicked.connect(self._open_replays_folder)
        hdr.addWidget(self.btn_open_dir)
        root.addLayout(hdr)

        # Body Split: Clips Sidebar + Video Stage & Controls
        body = QHBoxLayout()
        body.setSpacing(14)

        left_card = QFrame()
        left_card.setObjectName("replayCard")
        left_card.setFixedWidth(308)
        ll = QVBoxLayout(left_card)
        ll.setContentsMargins(14, 14, 14, 14)
        ll.setSpacing(10)

        lhdr = QHBoxLayout()
        self._clips_hdr = QLabel("SAVED VIDEOS (0)")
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

        # Right Video Stage + Metrics + Transport + Markers
        right_col = QVBoxLayout()
        right_col.setSpacing(12)

        metrics_row = QHBoxLayout()
        metrics_row.setSpacing(10)
        self._metric_vals: Dict[str, QLabel] = {}
        self._metric_keys: Dict[str, QLabel] = {}
        for mk, title in (
            ("dur", "DURATION & FPS"),
            ("res", "RESOLUTION & FRAMES"),
            ("combat", "KILLS / POPS / HITS"),
            ("overhead", "CAPTURE OVERHEAD"),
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

        self.player = ReplayVideoPlayerWidget(self._theme)
        self.player.toggle_play_requested.connect(self._toggle_play)
        right_col.addWidget(self.player, 1)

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

        self.scrub = QSlider(Qt.Orientation.Horizontal)
        self.scrub.setRange(0, 1000)
        self.scrub.sliderPressed.connect(self._on_scrub_start)
        self.scrub.sliderMoved.connect(self._on_scrub_moved)
        self.scrub.sliderReleased.connect(self._on_scrub_end)
        ctrl_row.addWidget(self.scrub, 1)

        self.time_lbl = QLabel("00:00 / 00:00")
        self.time_lbl.setFont(_rfont(9, 700))
        ctrl_row.addWidget(self.time_lbl)

        self.btn_open_video = QPushButton("Open Video")
        self.btn_open_video.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_open_video.setFixedHeight(32)
        self.btn_open_video.clicked.connect(self._open_selected_video)
        ctrl_row.addWidget(self.btn_open_video)

        self.btn_delete = QPushButton("Delete")
        self.btn_delete.setObjectName("replayDangerBtn")
        self.btn_delete.setCursor(Qt.CursorShape.PointingHandCursor)
        self.btn_delete.setFixedHeight(32)
        self.btn_delete.clicked.connect(self._delete_selected_clip)
        ctrl_row.addWidget(self.btn_delete)
        tl.addLayout(ctrl_row)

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

        self.set_theme(self._theme)
        self.refresh(reload_instances=True)

    def apply_language(self) -> None:
        pass

    def hideEvent(self, event) -> None:
        super().hideEvent(event)
        if self._playing:
            self._playing = False
            self._play_timer.stop()
            self.btn_play.setText("Play")
        # Keep screen recorder running cleanly if user minimized or keep only on close?
        # Stopping on hide ensures file flushes reliably when leaving the tab.
        if self._recorder is not None:
            self._stop_screen_recording(silent=False)

    def _close_reader(self) -> None:
        if self._reader is not None:
            try:
                self._reader.close()
            except Exception:
                pass
            self._reader = None
        self._last_drawn_frame = -1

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
        self.player.set_theme(t)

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

    def refresh(self, reload_instances: bool = True, select_file: str = "") -> None:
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
        self._clips_hdr.setText(f"SAVED VIDEOS ({len(self._clips)})")

        if select_file:
            found = next((c for c in self._clips if c["path"] == select_file or c["file"] == select_file), None)
            if found:
                self._select_clip(found)
                self._render_clip_list()
                return

        if self._selected_clip:
            still = next((c for c in self._clips if c["path"] == self._selected_clip["path"]), None)
            self._selected_clip = still

        if not self._selected_clip and self._clips:
            first_vid = next((c for c in self._clips if c.get("is_video")), self._clips[0])
            self._select_clip(first_vid)
        elif not self._clips:
            self._selected_clip = None
            self._close_reader()
            self.player.set_clip(None)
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
        self._duration_ms = 0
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

            e_title = QLabel("No recorded videos yet.")
            e_title.setWordWrap(True)
            e_title.setFont(_rfont(9, 700))
            e_title.setStyleSheet(f"color: {txt}; background: transparent; border: none;")
            e_title.setSizePolicy(QSizePolicy.Policy.Expanding, QSizePolicy.Policy.Minimum)
            e_title.setMinimumHeight(max(20, e_title.heightForWidth(228) + 4))
            el.addWidget(e_title)

            e_body = QLabel(
                "Click 'Record Screen' at top-right to record your screen now, "
                "or open LowCore in-game (Right Shift) -> Replays -> Start REC."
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
            fmt_tag = "AVI" if clip["ext"] == "avi" else ("LEGACY" if clip["ext"] == "lcr" else clip["ext"].upper())
            title = QLabel(f"[{fmt_tag}] {clip['world']} · {_fmt_dur(clip['durationMs'])}")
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
            res_txt = f"{clip['width']}x{clip['height']}" if clip["width"] > 0 else f"{clip['frames']}f"
            line2 = QLabel(
                f"{dt_str + ' · ' if dt_str else ''}{res_txt} · {clip['fps']}fps · {clip['kills']}K · {clip['pops']}P"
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
        self._close_reader()
        self._render_clip_list()

        ext = clip.get("ext", "")
        events = clip.get("eventsList") or []
        self._populate_event_markers(events)

        if ext == "lcr":
            self._clear_playback_ui()
            self._populate_event_markers(events)
            self.player.set_clip(
                clip,
                events,
                status_msg=(
                    f"{clip['file']} is an old telemetry-only (.lcr) capture from an earlier build.\n\n"
                    "LowCore now records real screen video (.avi) instead! Record a new clip with 'Record Screen' above "
                    "or in-game (Right Shift -> Replays -> Start REC)."
                ),
            )
            return

        reader = None
        err_msg = ""
        if ext == "avi":
            try:
                reader = AviMjpegVideo(clip["path"])
            except Exception as exc:
                err_msg = f"Could not read AVI frames ({exc}). Click 'Open Video' below to launch it in your media player."
        elif ext in ("mp4", "mkv", "webm"):
            try:
                reader = OpenCvVideoReader(clip["path"])
            except Exception:
                err_msg = f"Click 'Open Video' below to watch {clip['file']} in your system media player."

        self._reader = reader
        dur = int((reader.duration_ms if reader and reader.duration_ms > 0 else clip.get("durationMs") or 1000))
        dur = max(100, dur)
        self._duration_ms = dur
        self._playhead_ms = 0
        self.scrub.setRange(0, dur)
        self.scrub.setValue(0)
        self.time_lbl.setText(f"00:00 / {_fmt_dur(dur)}")

        fps = int(round(reader.fps)) if reader else int(clip.get("fps") or 20)
        w = (reader.width if reader and reader.width > 0 else clip.get("width") or 0)
        h = (reader.height if reader and reader.height > 0 else clip.get("height") or 0)
        fcount = (len(reader.frames) if isinstance(reader, AviMjpegVideo) else (reader.frames if reader else clip.get("frames") or 0))

        self._metric_vals["dur"].setText(f"{_fmt_dur(dur)} @ {fps} FPS")
        self._metric_vals["res"].setText(f"{w}x{h} · {fcount}f" if w > 0 else f"{fcount} frames")
        self._metric_vals["combat"].setText(f"{clip.get('kills', 0)} Kills · {clip.get('pops', 0)} Pops · {clip.get('hits', 0)} Hits")
        oh = clip.get("overheadUs", 0)
        self._metric_vals["overhead"].setText(f"{oh} µs/frame" if oh > 0 else "Desktop Screen")

        self.player.set_clip(clip, events, status_msg=err_msg)
        if self._reader is not None:
            self._draw_frame_at_ms(0)
        else:
            self.player.set_frame(None, 0)

    def _draw_frame_at_ms(self, t_ms: int) -> None:
        if self._reader is None:
            return
        idx = self._reader.frame_index_for_ms(t_ms)
        if idx == self._last_drawn_frame:
            self.player._time_ms = t_ms
            self.player.update()
            return
        img = self._reader.get_frame(idx)
        if img is not None:
            self._last_drawn_frame = idx
            self.player.set_frame(img, t_ms)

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
            ev_t = int(ev.get("type", 5))
            t_ms = int(ev.get("t", 0))
            col = EV_COLORS.get(ev_t, "#38BDF8")
            btn = QPushButton(f"{_fmt_dur(t_ms)} · {str(ev.get('label') or 'Mark')[:20]}")
            btn.setCursor(Qt.CursorShape.PointingHandCursor)
            btn.setFixedHeight(28)
            btn.setStyleSheet(
                f"QPushButton {{ background: {_rgba_css(col, 0.14)}; color: {col}; "
                f"border: 1px solid {_rgba_css(col, 0.42)}; border-radius: 7px; padding: 0 10px; font-size: 11px; font-weight: 700; }}"
                f"QPushButton:hover {{ background: {_rgba_css(col, 0.25)}; }}"
            )
            btn.clicked.connect(lambda _c=False, ms=t_ms: self._jump_to(ms))
            self._ev_row.addWidget(btn)

    def _jump_to(self, t_ms: int) -> None:
        if self._reader is None:
            return
        dur = max(1, self._duration_ms)
        self._playhead_ms = max(0, min(dur, t_ms))
        self.scrub.blockSignals(True)
        self.scrub.setValue(self._playhead_ms)
        self.scrub.blockSignals(False)
        self.time_lbl.setText(f"{_fmt_dur(self._playhead_ms)} / {_fmt_dur(dur)}")
        self._draw_frame_at_ms(self._playhead_ms)

    def _toggle_play(self) -> None:
        if self._reader is None:
            return
        dur = max(1, self._duration_ms)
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
        if not self._playing or self._reader is None or self._scrubbing:
            return
        dur = max(1, self._duration_ms)
        step = int(round(33 * self._speed))
        self._playhead_ms = min(dur, self._playhead_ms + max(1, step))
        self.scrub.blockSignals(True)
        self.scrub.setValue(self._playhead_ms)
        self.scrub.blockSignals(False)
        self.time_lbl.setText(f"{_fmt_dur(self._playhead_ms)} / {_fmt_dur(dur)}")
        self._draw_frame_at_ms(self._playhead_ms)
        if self._playhead_ms >= dur:
            self._playing = False
            self._play_timer.stop()
            self.btn_play.setText("Play")

    def _cycle_speed(self) -> None:
        speeds = (0.5, 1.0, 2.0, 4.0)
        idx = speeds.index(self._speed) if self._speed in speeds else 1
        self._speed = speeds[(idx + 1) % len(speeds)]
        self.btn_speed.setText(f"{self._speed:.1f}x")

    def _on_scrub_start(self) -> None:
        self._scrubbing = True

    def _on_scrub_moved(self, val: int) -> None:
        self._playhead_ms = max(0, int(val))
        dur = max(1, self._duration_ms)
        self.time_lbl.setText(f"{_fmt_dur(self._playhead_ms)} / {_fmt_dur(dur)}")
        self._draw_frame_at_ms(self._playhead_ms)

    def _on_scrub_end(self) -> None:
        self._scrubbing = False

    def _toggle_screen_recording(self) -> None:
        if self._recorder is not None:
            self._stop_screen_recording(silent=False)
            return
        target_dir = self._current_instance_dir
        if not target_dir:
            active = self._get_active_instance() or {}
            target_dir = str(active.get("path") or "")
        if not target_dir:
            self.toast_requested.emit("Select an instance first to store the screen recording.")
            return
        rdir = os.path.join(target_dir, "lowcore_replays")
        if self._playing:
            self._playing = False
            self._play_timer.stop()
            self.btn_play.setText("Play")
        self._close_reader()
        self._selected_clip = None
        inst_lbl = self.inst_cb.currentText() or "Screen Video"
        self._recorder = LauncherScreenRecorder(rdir, instance_label=inst_lbl, fps=20, max_height=720)
        self.btn_record.setObjectName("replayDangerBtn")
        self.btn_record.setText("Stop REC (00:00)")
        self.set_theme(self._theme)
        self._rec_timer.start()
        self.toast_requested.emit("Screen recording started! Click 'Stop REC' when finished.")

    def _on_rec_tick(self) -> None:
        if self._recorder is None:
            self._rec_timer.stop()
            return
        screen = QApplication.primaryScreen()
        if screen is None:
            return
        pm = screen.grabWindow(0)
        if not pm.isNull():
            img = pm.toImage()
            self._recorder.push_qimage(img)
            el_ms = self._recorder.elapsed_ms()
            self.btn_record.setText(f"Stop REC ({_fmt_dur(el_ms)})")
            self.player.set_live_recording(True, el_ms, self._recorder.frame_count, img)

    def _stop_screen_recording(self, silent: bool = False) -> None:
        self._rec_timer.stop()
        rec = self._recorder
        self._recorder = None
        saved_path = rec.stop() if rec is not None else None
        self.player.set_live_recording(False)
        self.btn_record.setObjectName("replayPrimaryBtn")
        self.btn_record.setText("Record Screen")
        self.set_theme(self._theme)
        if saved_path:
            self.refresh(reload_instances=False, select_file=saved_path)
            if not silent:
                self.toast_requested.emit(f"Saved screen video: {os.path.basename(saved_path)}")

    def _open_selected_video(self) -> None:
        if not self._selected_clip:
            self.toast_requested.emit("Select a recorded video first.")
            return
        fp = self._selected_clip["path"]
        if not os.path.isfile(fp):
            return
        try:
            if sys.platform == "win32":
                os.startfile(fp)
            elif sys.platform == "darwin":
                subprocess.Popen(["open", fp])
            else:
                subprocess.Popen(["xdg-open", fp])
        except Exception as exc:
            self.toast_requested.emit(f"Could not open video: {exc}")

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
        self._close_reader()
        for p_rm in (fp, mp):
            if p_rm and os.path.isfile(p_rm):
                try:
                    os.remove(p_rm)
                except OSError:
                    pass
        self._selected_clip = None
        self.refresh(reload_instances=False)
        self.toast_requested.emit(f"Deleted {fname}")

"""Background-safe active mod health scanner, quarantine cleaner, and crash classifier.

All functions in this module are pure filesystem/ZIP/text helpers intended to run on
worker threads (QThread / QRunnable) — NEVER call them from the PyQt6 UI thread or paintEvent.
"""

from __future__ import annotations

import os
import re
import shutil
import time
import zipfile
from typing import Any, Dict, List, Optional, Set, Tuple

from core.modinfo import read_mod_info

# Leftover / incomplete download suffixes that break loaders or clutter mods/
TEMP_EXTENSIONS = (".temp", ".tmp", ".part", ".download", ".crdownload", ".jar.tmp", ".jar.part")

# Known incompatible active mod pairs: (id_a, id_b, id_to_quarantine, reason)
INCOMPATIBLE_PAIRS: Tuple[Tuple[str, str, str, str], ...] = (
    ("optifabric", "sodium", "optifabric", "OptiFabric conflicts with Sodium and causes render crashes."),
    ("optifabric", "iris", "optifabric", "OptiFabric conflicts with Iris Shaders."),
    ("optifabric", "lithium", "optifabric", "OptiFabric conflicts with Lithium."),
    ("optifabric", "indium", "optifabric", "OptiFabric conflicts with Indium."),
    ("vulkanmod", "sodium", "vulkanmod", "VulkanMod cannot run alongside Sodium (GL vs Vulkan)."),
    ("vulkanmod", "iris", "vulkanmod", "VulkanMod cannot run alongside Iris Shaders."),
    ("vulkanmod", "immediatelyfast", "immediatelyfast", "ImmediatelyFast conflicts with VulkanMod."),
    ("vulkanmod", "enhancedblockentities", "enhancedblockentities", "Enhanced Block Entities conflicts with VulkanMod."),
    ("rubidium", "sodium", "rubidium", "Rubidium is a Sodium fork and conflicts with Sodium."),
    ("embeddium", "sodium", "embeddium", "Embeddium is a Sodium fork and conflicts with Sodium."),
    ("phosphor", "starlight", "phosphor", "Phosphor and Starlight both replace the lighting engine."),
    ("dashloader", "immediatelyfast", "dashloader", "DashLoader can crash with ImmediatelyFast."),
    ("modernfix", "memoryleakfix", "memoryleakfix", "MemoryLeakFix overlaps with ModernFix and may conflict."),
)

# Suspicious filename tokens for unverified / unofficial jars
_SUSPICIOUS_NAME_RE = re.compile(
    r"(?:^|[^a-z0-9])(crack(?:ed)?|leaked|bypass|unofficial|unverified|warez|keygen|stealer)(?:$|[^a-z0-9])",
    re.IGNORECASE,
)

# LowCore-specific crash markers (mixins, cosmetics, LauncherGuard, bundled jar)
_LOWCORE_CRASH_MARKERS = (
    "dev.lowcore",
    "dev/lowcore",
    "lowcore.mixins",
    "lowcoreclient",
    "lowcoremixin",
    "lowcorepresence",
    "lowcoreguard",
    "launcherguard",
    "santahat",
    "lowcore-mc",
    "lowcore.jar",
    "cosmetic3d",
    "lowcore_replay",
    "videoscreencapture",
    "from mod lowcore",
    "mod 'lowcore'",
    "modid: lowcore",
)

# External / system crash patterns -> (key, title, tips)
_EXTERNAL_PATTERNS: Tuple[Tuple[str, Tuple[str, ...], str, List[str]], ...] = (
    (
        "oom",
        ("outofmemoryerror", "java heap space", "gc overhead limit exceeded", "cannot allocate memory", "metaspace"),
        "Out of Memory (RAM Exhausted)",
        [
            "Increase allocated RAM slightly in Instance Settings (leave 2–4 GB free for your OS).",
            "Close background browsers or recording apps before launching.",
            "Remove heavy shader packs or high-resolution resource packs if RAM is limited.",
        ],
    ),
    (
        "gpu_driver",
        (
            "nvoglv64", "nvoglv32", "atio6axx", "atioglxx", "igxelpicd64", "ig9icd64",
            "ig75icd64", "amdocl", "glfw error 65542", "glfw error 65543",
            "wgl: the driver does not appear to support opengl", "failed to create window",
            "opengl", "vulkan", "dxgi_error",
        ),
        "GPU Driver / Graphics Context Crash",
        [
            "Update your NVIDIA, AMD, or Intel graphics driver directly from the manufacturer.",
            "Lower render distance or temporarily disable shaders to test stability.",
            "Ensure Minecraft is using your dedicated GPU (Windows Graphics Settings).",
        ],
    ),
    (
        "corrupt_save",
        ("corruptnbt", "failed to read chunk", "regionfile", "level.dat", "zipexception: not in gzip format", "mca"),
        "Corrupted World / Save Data",
        [
            "Back up your world folder before trying to repair it.",
            "Test launching a brand-new singleplayer world to confirm the issue is save-specific.",
            "Restore level.dat_old or a recent world backup if available.",
        ],
    ),
    (
        "java_mismatch",
        ("unsupportedclassversionerror", "class file version", "has been compiled by a more recent version of the java runtime"),
        "Java Runtime Version Mismatch",
        [
            "MC 1.20.5–1.21+ requires Java 21; MC 1.18–1.20.4 uses Java 17; older versions use Java 8.",
            "Open Settings → Java and let LowCore auto-select the recommended runtime.",
        ],
    ),
    (
        "mod_resolution",
        ("modresolutionexception", "incompatible mod set", "requires any version of", "missing mandatory dependencies"),
        "Missing or Incompatible Mod Dependency",
        [
            "Install the missing dependency mentioned in the crash log (e.g. Fabric API).",
            "Remove or update mods built for a different Minecraft version.",
            "Use the Smart Mod Cleaner under the Launch button to quarantine conflicting mods.",
        ],
    ),
)

_MAX_CRASH_FILE_BYTES = 64 * 1024
_MAX_SNIPPET_CHARS = 1200


def is_dev_mode(cfg_data: Optional[Dict[str, Any]] = None) -> bool:
    """Return True only when explicit developer mode is enabled (off by default)."""
    if os.environ.get("LOWCORE_DEV_MODE", "").strip() == "1":
        return True
    if isinstance(cfg_data, dict) and bool(cfg_data.get("dev_mode", False)):
        return True
    return False


def _load_disabled_names_from_manifests(instance_dir: str, mods_dir: str) -> Set[str]:
    """Read optional instance/mod manifests to find explicitly disabled mod filenames/IDs."""
    disabled: Set[str] = set()
    import json

    candidates = [
        os.path.join(instance_dir, "instance.json"),
        os.path.join(instance_dir, "mods_manifest.json"),
        os.path.join(instance_dir, "mod_config.json"),
        os.path.join(mods_dir, "disabled_mods.json"),
        os.path.join(mods_dir, "manifest.json"),
    ]
    for path in candidates:
        if not os.path.isfile(path):
            continue
        try:
            with open(path, "r", encoding="utf-8", errors="replace") as fh:
                data = json.load(fh)
        except Exception:
            continue
        if isinstance(data, dict):
            raw_list = data.get("disabled_mods") or data.get("disabledMods") or []
            if isinstance(raw_list, list):
                for item in raw_list:
                    if isinstance(item, str) and item.strip():
                        disabled.add(item.strip().lower())
            mods_map = data.get("mods")
            if isinstance(mods_map, dict):
                for k, v in mods_map.items():
                    if isinstance(v, dict) and v.get("enabled") is False:
                        disabled.add(str(k).strip().lower())
                        fn = v.get("file") or v.get("filename")
                        if fn:
                            disabled.add(str(fn).strip().lower())
            elif isinstance(mods_map, list):
                for v in mods_map:
                    if isinstance(v, dict) and v.get("enabled") is False:
                        for key in ("file", "filename", "id", "name"):
                            if v.get(key):
                                disabled.add(str(v[key]).strip().lower())
    return disabled


def _is_disabled_filename(name: str, disabled_set: Set[str]) -> bool:
    low = (name or "").strip().lower()
    if not low:
        return True
    if low == "disabled" or low.endswith(".disabled"):
        return True
    if low in disabled_set:
        return True
    base_no_jar = low[:-4] if low.endswith(".jar") else low
    if base_no_jar in disabled_set:
        return True
    return False


def _validate_jar_zip(jar_path: str) -> Tuple[bool, str]:
    """Validate that a jar is non-empty and a readable ZIP archive."""
    try:
        sz = os.path.getsize(jar_path)
    except OSError as exc:
        return False, f"Unreadable file ({exc})"
    if sz == 0:
        return False, "File is 0 bytes (empty/corrupt download)."
    try:
        with zipfile.ZipFile(jar_path, "r") as zf:
            names = zf.namelist()
            if not names:
                return False, "Archive contains no files."
            # Validate archive entry CRC quickly without inflating huge assets
            bad = zf.testzip()
            if bad is not None:
                return False, f"Corrupted archive entry: {bad}"
    except (zipfile.BadZipFile, zipfile.LargeZipFile, OSError, ValueError) as exc:
        return False, f"Invalid or corrupted JAR ({exc.__class__.__name__})."
    return True, ""


def _is_official_lowcore_jar(jar_path: str, mod_id: str) -> bool:
    mid = (mod_id or "").strip().lower()
    if mid == "lowcore":
        return True
    try:
        with zipfile.ZipFile(jar_path, "r") as zf:
            return any(n.startswith("dev/lowcore/") for n in zf.namelist())
    except Exception:
        return False


def scan_active_mods(
    instance_dir: str,
    mc_version: str = "",
    loader: str = "",
) -> List[Dict[str, Any]]:
    """Scan ONLY active entries in <instance_dir>/mods/ and return flagged issue dicts.

    Disabled mods (*.disabled, disabled/ folder, or disabled in manifest) are strictly ignored.
    """
    issues: List[Dict[str, Any]] = []
    if not instance_dir:
        return issues
    mods_dir = os.path.join(instance_dir, "mods")
    if not os.path.isdir(mods_dir):
        return issues

    disabled_set = _load_disabled_names_from_manifests(instance_dir, mods_dir)
    try:
        entries = sorted(os.listdir(mods_dir))
    except OSError:
        return issues

    active_by_id: Dict[str, List[Dict[str, Any]]] = {}

    for name in entries:
        full_path = os.path.join(mods_dir, name)
        low = name.lower()

        # Strictly skip disabled folder and any disabled mod files
        if os.path.isdir(full_path):
            continue
        if _is_disabled_filename(name, disabled_set):
            continue

        # 1. Leftover / temp / incomplete files
        if any(low.endswith(ext) for ext in TEMP_EXTENSIONS):
            issues.append({
                "category": "temp",
                "label": "Leftover / Temp File",
                "severity": "crash_risk",
                "filename": name,
                "path": full_path,
                "mod_id": "",
                "action": "remove",
                "reason": "Incomplete download or temp file left in mods/.",
            })
            continue

        if not low.endswith(".jar"):
            continue

        # 2. Corrupt / 0-byte active .jar
        ok, err_reason = _validate_jar_zip(full_path)
        if not ok:
            issues.append({
                "category": "corrupt",
                "label": "Corrupt / Empty JAR",
                "severity": "crash_risk",
                "filename": name,
                "path": full_path,
                "mod_id": "",
                "action": "quarantine",
                "reason": err_reason,
            })
            continue

        info = read_mod_info(full_path)
        mod_id = str((info or {}).get("id") or "").strip().lower()

        # Skip mods explicitly marked disabled by mod_id in manifest
        if mod_id and mod_id in disabled_set:
            continue

        # 3. Unofficial / Unverified active .jar checks
        unofficial_reason = ""
        if info is None or not mod_id:
            unofficial_reason = "Missing valid Fabric/Quilt/Forge/NeoForge mod metadata."
        elif "lowcore" in low and not _is_official_lowcore_jar(full_path, mod_id):
            unofficial_reason = "Filename claims LowCore but lacks valid LowCore mod package."
        elif _SUSPICIOUS_NAME_RE.search(name):
            unofficial_reason = "Filename matches an unofficial or modified release pattern."

        if unofficial_reason:
            issues.append({
                "category": "unofficial",
                "label": "Unofficial / Unverified",
                "severity": "warn",
                "filename": name,
                "path": full_path,
                "mod_id": mod_id,
                "action": "quarantine",
                "reason": unofficial_reason,
            })

        if mod_id:
            try:
                mtime = os.path.getmtime(full_path)
            except OSError:
                mtime = 0.0
            active_by_id.setdefault(mod_id, []).append({
                "filename": name,
                "path": full_path,
                "mod_id": mod_id,
                "mtime": mtime,
                "loader": str((info or {}).get("loader") or ""),
            })

    # 4. Duplicate active mods (same mod_id across multiple active JARs)
    already_flagged_paths: Set[str] = {it["path"] for it in issues if it.get("category") in ("corrupt", "temp")}
    for mod_id, items in active_by_id.items():
        if len(items) < 2:
            continue
        items_sorted = sorted(items, key=lambda x: x["mtime"], reverse=True)
        keeper = items_sorted[0]["filename"]
        for dup in items_sorted[1:]:
            if dup["path"] in already_flagged_paths:
                continue
            already_flagged_paths.add(dup["path"])
            issues.append({
                "category": "duplicate",
                "label": "Duplicate Active Mod",
                "severity": "crash_risk",
                "filename": dup["filename"],
                "path": dup["path"],
                "mod_id": mod_id,
                "action": "quarantine",
                "reason": f"Duplicate mod ID '{mod_id}' (keeping newer '{keeper}').",
            })

    # 5. Known incompatible active mod pairs
    active_ids = set(active_by_id.keys())
    for id_a, id_b, bad_id, reason in INCOMPATIBLE_PAIRS:
        if id_a in active_ids and id_b in active_ids:
            for item in active_by_id.get(bad_id, []):
                if item["path"] in already_flagged_paths:
                    continue
                already_flagged_paths.add(item["path"])
                issues.append({
                    "category": "conflict",
                    "label": "Conflicting Active Mod",
                    "severity": "crash_risk",
                    "filename": item["filename"],
                    "path": item["path"],
                    "mod_id": bad_id,
                    "action": "quarantine",
                    "reason": reason,
                })

    return issues


def clean_and_fix_mods(instance_dir: str, issues: List[Dict[str, Any]]) -> Dict[str, Any]:
    """Remove temp leftovers and move corrupt/duplicate/conflict/unofficial active jars to lowcore_quarantine/."""
    removed: List[str] = []
    quarantined: List[str] = []
    errors: List[str] = []
    if not instance_dir or not issues:
        return {"removed": removed, "quarantined": quarantined, "errors": errors, "quarantine_dir": ""}

    stamp = time.strftime("%Y%m%d_%H%M%S")
    q_dir = os.path.join(instance_dir, "lowcore_quarantine", stamp)
    seen_paths: Set[str] = set()

    for issue in issues:
        path = str(issue.get("path") or "")
        name = str(issue.get("filename") or os.path.basename(path))
        if not path or path in seen_paths or not os.path.exists(path):
            continue
        # Double-safety: never touch disabled files
        if name.lower().endswith(".disabled"):
            continue
        seen_paths.add(path)
        action = str(issue.get("action") or "quarantine")
        try:
            if action == "remove":
                os.remove(path)
                removed.append(name)
            else:
                os.makedirs(q_dir, exist_ok=True)
                dst = os.path.join(q_dir, name)
                if os.path.exists(dst):
                    base, ext = os.path.splitext(name)
                    dst = os.path.join(q_dir, f"{base}_{int(time.time())}{ext}")
                shutil.move(path, dst)
                quarantined.append(name)
        except Exception as exc:
            errors.append(f"{name}: {exc}")

    return {
        "removed": removed,
        "quarantined": quarantined,
        "errors": errors,
        "quarantine_dir": q_dir if quarantined else "",
    }


def _find_recent_crash_report(instance_dir: str, max_age_sec: float = 600.0) -> Tuple[str, str]:
    """Return (filename, text_capped_to_64kb) for the newest crash report within max_age_sec."""
    if not instance_dir:
        return "", ""
    cdir = os.path.join(instance_dir, "crash-reports")
    if not os.path.isdir(cdir):
        return "", ""
    now = time.time()
    newest_path = ""
    newest_mtime = 0.0
    try:
        for fn in os.listdir(cdir):
            if not fn.lower().endswith((".txt", ".log")):
                continue
            fp = os.path.join(cdir, fn)
            try:
                mt = os.path.getmtime(fp)
            except OSError:
                continue
            if mt > newest_mtime and (now - mt) <= max_age_sec:
                newest_mtime = mt
                newest_path = fp
    except OSError:
        return "", ""
    if not newest_path:
        return "", ""
    try:
        with open(newest_path, "r", encoding="utf-8", errors="replace") as fh:
            text = fh.read(_MAX_CRASH_FILE_BYTES)
        return os.path.basename(newest_path), text
    except OSError:
        return "", ""


def _read_latest_log_tail(instance_dir: str, max_lines: int = 120) -> str:
    if not instance_dir:
        return ""
    lp = os.path.join(instance_dir, "logs", "latest.log")
    if not os.path.isfile(lp):
        return ""
    try:
        sz = os.path.getsize(lp)
        with open(lp, "rb") as fh:
            if sz > 32768:
                fh.seek(sz - 32768)
            raw = fh.read().decode("utf-8", errors="replace")
        lines = raw.splitlines()[-max_lines:]
        return "\n".join(lines)
    except OSError:
        return ""


def _extract_concise_snippet(text: str, focus_terms: Tuple[str, ...] = ()) -> str:
    """Extract a concise, readable stacktrace snippet capped to ~1,200 chars (never a raw 25 KB dump)."""
    lines = [ln.rstrip() for ln in (text or "").splitlines() if ln.strip()]
    if not lines:
        return ""
    chosen: List[str] = []
    hit_idx = -1
    low_terms = [t.lower() for t in focus_terms if t]
    if low_terms:
        for i, ln in enumerate(lines):
            ll = ln.lower()
            if any(t in ll for t in low_terms):
                hit_idx = i
                break
    if hit_idx < 0:
        for i, ln in enumerate(lines):
            ll = ln.lower()
            if any(k in ll for k in ("exception", "error:", "crash", "fatal", "caused by:", "description:")):
                hit_idx = i
                break
    if hit_idx >= 0:
        start = max(0, hit_idx - 2)
        chosen = lines[start : start + 18]
    else:
        chosen = lines[-18:]
    snippet = "\n".join(chosen).strip()
    if len(snippet) > _MAX_SNIPPET_CHARS:
        snippet = snippet[: _MAX_SNIPPET_CHARS - 3].rstrip() + "..."
    return snippet


def analyze_crash(
    instance_dir: str,
    exit_code: int,
    recent_log_lines: Optional[List[str]] = None,
    session_start_ts: float = 0.0,
) -> Optional[Dict[str, Any]]:
    """Classify a Minecraft exit/crash off the UI thread.

    Returns None for normal exits with no fresh crash report.
    """
    max_age = max(120.0, (time.time() - session_start_ts) + 30.0) if session_start_ts > 0 else 600.0
    crash_file, crash_text = _find_recent_crash_report(instance_dir, max_age_sec=max_age)
    if exit_code == 0 and not crash_file:
        return None

    log_tail = _read_latest_log_tail(instance_dir, max_lines=120)
    live_tail = "\n".join((recent_log_lines or [])[-100:])
    combined = "\n".join(p for p in (crash_text, log_tail, live_tail) if p)
    comb_low = combined.lower()

    # Check active mods quickly (excluding disabled) for summary context
    active_issues = scan_active_mods(instance_dir)
    flagged_names = [i["filename"] for i in active_issues[:4]]

    # 1. Check for LOWCORE_SUSPECTED indicators first (mixins, cosmetics, LauncherGuard, lowcore.jar)
    lc_hits = [m for m in _LOWCORE_CRASH_MARKERS if m in comb_low]
    # Avoid false positives when the only mention is a benign "[CLIENT] Bundled lowcore.jar..." startup line
    meaningful_lc_hit = False
    if lc_hits:
        for ln in combined.splitlines():
            ll = ln.lower()
            if any(m in ll for m in lc_hits) and any(
                err in ll
                for err in (
                    "exception", "error", "crash", "fatal", "caused by", "mixin",
                    "at dev.lowcore", "injection", "nosuchmethod", "noclassdef", "verifyerror",
                    "failed", "transform",
                )
            ):
                meaningful_lc_hit = True
                break
        if not meaningful_lc_hit and crash_text and any(m in crash_text.lower() for m in lc_hits):
            # Inside a real crash-report stacktrace header / details section
            if "at dev.lowcore" in crash_text.lower() or "mixin" in crash_text.lower():
                meaningful_lc_hit = True

    if meaningful_lc_hit:
        snippet = _extract_concise_snippet(crash_text or combined, _LOWCORE_CRASH_MARKERS)
        first_err = snippet.splitlines()[0][:140] if snippet else f"Exit code {exit_code}"
        summary = f"Crash suspected in LowCore mod/hooks (exit code {exit_code}): {first_err}"
        return {
            "classification": "LOWCORE_SUSPECTED",
            "exit_code": int(exit_code),
            "crash_file": crash_file,
            "title": "LowCore-Related Crash Detected",
            "explanation": (
                "The crash trace points to a LowCore module, mixin, or cosmetic hook. "
                "Checking whether this also happens on another launcher helps staff fix it fast."
            ),
            "tips": [
                "Try disabling custom 3D cosmetics or recently added mods and re-launching.",
                "Run 'Clean & Fix Mods' under the Launch button if any active mod conflicts were flagged.",
                "Compare with the exact same Minecraft version, mods, and settings on another launcher.",
            ],
            "snippet": snippet,
            "summary": summary,
            "flagged_mods": flagged_names,
        }

    # 2. Classify as EXTERNAL_OR_SYSTEM
    for _key, patterns, title, tips in _EXTERNAL_PATTERNS:
        if any(p in comb_low for p in patterns):
            snippet = _extract_concise_snippet(crash_text or combined, patterns)
            return {
                "classification": "EXTERNAL_OR_SYSTEM",
                "exit_code": int(exit_code),
                "crash_file": crash_file,
                "title": title,
                "explanation": (
                    f"Minecraft exited unexpectedly (code {exit_code}). "
                    "The log points to a system, memory, driver, save, or third-party mod issue rather than LowCore itself."
                ),
                "tips": tips,
                "snippet": snippet,
                "summary": f"{title} (exit code {exit_code})",
                "flagged_mods": flagged_names,
            }

    # 3. Unknown non-zero exit (still classified EXTERNAL_OR_SYSTEM unless LowCore appeared)
    if exit_code == -805306369:
        title = "Out of Memory / Process Killed by OS"
        tips = [
            "Allocate slightly more RAM in Instance Settings (without starving Windows).",
            "Close heavy background apps and disable shaders temporarily.",
        ]
    else:
        title = f"Minecraft Crashed (Exit Code {exit_code})"
        tips = [
            "Check if any active mods are flagged by the Smart Mod Cleaner under the Launch button.",
            "Make sure your Java version and graphics drivers are up to date.",
            "Test removing your most recently added third-party mod and re-launching.",
        ]
    if flagged_names:
        tips.insert(0, f"Flagged active mods detected: {', '.join(flagged_names)}. Try 'Clean & Fix Mods'.")

    return {
        "classification": "EXTERNAL_OR_SYSTEM",
        "exit_code": int(exit_code),
        "crash_file": crash_file,
        "title": title,
        "explanation": (
            "No LowCore-specific mixin or hook error was found in the crash trace. "
            "Try the troubleshooting steps below first."
        ),
        "tips": tips,
        "snippet": _extract_concise_snippet(crash_text or combined),
        "summary": f"{title}" + (f" ({crash_file})" if crash_file else ""),
        "flagged_mods": flagged_names,
    }


def _has_disabled_segment(path: str) -> bool:
    parts = [p.lower() for p in os.path.normpath(path).split(os.sep)]
    return "disabled" in parts


def sweep_temp_cache_files(instance_dir: str, base_dir: str = "") -> Dict[str, Any]:
    """Safely clear leftover .temp/.tmp/.part files and 0-byte cache files.

    Strictly leaves .disabled mods and any disabled/ folder untouched.
    """
    cleared_files: List[str] = []
    cleared_bytes = 0
    errors: List[str] = []
    if not instance_dir or not os.path.isdir(instance_dir):
        return {
            "cleared_count": 0,
            "cleared_files": cleared_files,
            "cleared_bytes": 0,
            "errors": errors,
        }

    # 1. Top-level leftover temp files in mods/ and logs/ (never 0-byte jars or disabled files)
    for sub in ("mods", "logs"):
        folder = os.path.join(instance_dir, sub)
        if not os.path.isdir(folder):
            continue
        try:
            entries = os.listdir(folder)
        except OSError:
            continue
        for name in entries:
            low = name.lower()
            if low == "disabled" or low.endswith(".disabled"):
                continue
            full_path = os.path.join(folder, name)
            if os.path.isdir(full_path):
                continue
            if any(low.endswith(ext) for ext in TEMP_EXTENSIONS):
                try:
                    sz = os.path.getsize(full_path)
                    os.remove(full_path)
                    cleared_files.append(os.path.join(sub, name))
                    cleared_bytes += max(0, int(sz))
                except OSError as exc:
                    errors.append(f"{name}: {exc}")

    # 2. Dedicated cache/temp folders: leftover temp files AND 0-byte cache files
    cache_roots = [
        os.path.join(instance_dir, "cache"),
        os.path.join(instance_dir, ".cache"),
        os.path.join(instance_dir, "lowcore_cache"),
        os.path.join(instance_dir, "tmp"),
    ]
    if base_dir and os.path.isdir(base_dir):
        cache_roots.append(os.path.join(base_dir, "tmp"))

    seen_dirs: Set[str] = set()
    for c_root in cache_roots:
        norm = os.path.normcase(os.path.abspath(c_root))
        if norm in seen_dirs or not os.path.isdir(c_root):
            continue
        seen_dirs.add(norm)
        for cur_root, dirs, files in os.walk(c_root):
            dirs[:] = [d for d in dirs if d.lower() != "disabled"]
            if _has_disabled_segment(cur_root):
                continue
            for name in files:
                low = name.lower()
                if low.endswith(".disabled"):
                    continue
                full_path = os.path.join(cur_root, name)
                try:
                    sz = os.path.getsize(full_path)
                except OSError:
                    continue
                is_temp = any(low.endswith(ext) for ext in TEMP_EXTENSIONS)
                is_zero_cache = (sz == 0)
                if is_temp or is_zero_cache:
                    try:
                        os.remove(full_path)
                        cleared_files.append(name)
                        cleared_bytes += max(0, int(sz))
                    except OSError as exc:
                        errors.append(f"{name}: {exc}")

    return {
        "cleared_count": len(cleared_files),
        "cleared_files": cleared_files[:20],
        "cleared_bytes": cleared_bytes,
        "errors": errors,
    }


def count_active_and_quarantined_mods(instance_dir: str) -> Dict[str, int]:
    """Count active .jar mods (ignoring disabled) and quarantined .jar files honestly."""
    active_mods = 0
    quarantined_mods = 0
    if not instance_dir or not os.path.isdir(instance_dir):
        return {"active_mods": 0, "quarantined_mods": 0}

    mods_dir = os.path.join(instance_dir, "mods")
    if os.path.isdir(mods_dir):
        disabled_set = _load_disabled_names_from_manifests(instance_dir, mods_dir)
        try:
            for name in os.listdir(mods_dir):
                full_path = os.path.join(mods_dir, name)
                if os.path.isdir(full_path):
                    continue
                low = name.lower()
                if _is_disabled_filename(name, disabled_set):
                    continue
                if low.endswith(".jar"):
                    active_mods += 1
        except OSError:
            pass

    q_root = os.path.join(instance_dir, "lowcore_quarantine")
    if os.path.isdir(q_root):
        for cur_root, _dirs, files in os.walk(q_root):
            for name in files:
                if name.lower().endswith(".jar"):
                    quarantined_mods += 1

    return {"active_mods": active_mods, "quarantined_mods": quarantined_mods}


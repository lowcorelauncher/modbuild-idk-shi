import copy
import json
import os
import platform
import tempfile
import threading
from typing import Any, Dict

_KEYRING_MOD = None
_KEYRING_TRIED = False


def _get_keyring():
    global _KEYRING_MOD, _KEYRING_TRIED
    if not _KEYRING_TRIED:
        _KEYRING_TRIED = True
        try:
            import keyring as _kr
            _KEYRING_MOD = _kr
        except Exception:
            _KEYRING_MOD = None
    return _KEYRING_MOD


def _call_with_timeout(fn, timeout_sec: float = 1.5, default=None):
    """Run an OS credential vault call in a daemon thread so a hung backend never freezes startup."""
    box = {"done": False, "val": default}

    def _runner():
        try:
            box["val"] = fn()
        except Exception:
            box["val"] = default
        finally:
            box["done"] = True

    t = threading.Thread(target=_runner, daemon=True)
    t.start()
    t.join(timeout=timeout_sec)
    if not box["done"]:
        return default
    return box["val"]


def _is_writable_dir(path: str) -> bool:
    if not path:
        return False
    try:
        os.makedirs(path, exist_ok=True)
        probe = os.path.join(path, f".write_test_{os.getpid()}_{threading.get_ident()}")
        with open(probe, "w", encoding="utf-8") as f:
            f.write("ok")
        os.remove(probe)
        return True
    except Exception:
        return False


def _resolve_config_dir() -> str:
    candidates = []
    try:
        home = os.path.expanduser("~")
        if home and home != "~":
            candidates.append(os.path.join(home, ".lowcorelauncher"))
    except Exception:
        pass
    if platform.system() == "Windows":
        for env_k in ("LOCALAPPDATA", "APPDATA", "USERPROFILE"):
            val = str(os.environ.get(env_k) or "").strip()
            if val:
                candidates.append(os.path.join(val, "LowCoreLauncher"))
    else:
        xdg_cfg = str(os.environ.get("XDG_CONFIG_HOME") or "").strip()
        if xdg_cfg:
            candidates.append(os.path.join(xdg_cfg, "lowcorelauncher"))
    candidates.append(os.path.join(tempfile.gettempdir(), "lowcorelauncher"))

    for cand in candidates:
        cfg_fp = os.path.join(cand, "launcher_config.json")
        if os.path.isfile(cfg_fp) and os.access(cand, os.W_OK):
            return cand
        if _is_writable_dir(cand):
            return cand
    return candidates[-1]


def _resolve_default_game_dir() -> str:
    candidates = []
    try:
        home = os.path.expanduser("~")
        if home and home != "~":
            candidates.append(os.path.join(home, ".lowcoreclient"))
    except Exception:
        pass
    if platform.system() == "Windows":
        for env_k in ("LOCALAPPDATA", "APPDATA", "USERPROFILE"):
            val = str(os.environ.get(env_k) or "").strip()
            if val:
                candidates.append(os.path.join(val, "LowCoreClient"))
    else:
        xdg_data = str(os.environ.get("XDG_DATA_HOME") or "").strip()
        if xdg_data:
            candidates.append(os.path.join(xdg_data, "lowcoreclient"))
    candidates.append(os.path.join(tempfile.gettempdir(), "lowcoreclient"))

    for cand in candidates:
        if _is_writable_dir(cand):
            return cand
    return candidates[-1]


def _recommend_default_ram_mb() -> int:
    total_mb = None
    try:
        from core.optimization import OptimizationEngine
        total_mb, _ = OptimizationEngine._memory_info()
    except Exception:
        total_mb = None
    if not total_mb or total_mb <= 0:
        return 2048
    if total_mb <= 2560:
        return 1024
    if total_mb <= 3584:
        return 1536
    if total_mb <= 5800:
        return 2048
    if total_mb <= 7800:
        return 3072
    return 4096


class ConfigManager:
    KEYRING_SERVICE = "LowCoreLauncher"
    SECRET_FIELDS = ("access_token", "refresh_token")

    def __init__(self):
        self.config_dir = _resolve_config_dir()
        self.config_file = os.path.join(self.config_dir, "launcher_config.json")
        try:
            os.makedirs(self.config_dir, exist_ok=True)
        except Exception:
            pass
        self._save_lock = threading.Lock()
        self._secrets_lock = threading.Lock()
        self._secrets_hydrated = False
        self._kr_cache: Dict[str, str] = {}
        self._known_accounts = set()
        self.data = self._load()
        self._known_accounts = set((self.data.get("accounts") or {}).keys())
        self._start_background_secret_hydration()

    @staticmethod
    def resolve_default_game_dir() -> str:
        return _resolve_default_game_dir()

    def _default_config(self) -> Dict[str, Any]:
        default_theme = "Dark Mode"
        try:
            from core.theme_manager import ThemeManager
            if ThemeManager.is_christmas_free_window():
                default_theme = "Christmas"
        except Exception:
            pass
        return {
            "game_dir": _resolve_default_game_dir(),
            "allocated_ram_mb": _recommend_default_ram_mb(),
            "custom_jvm_args": "",
            "theme_name": default_theme,
            "theme": default_theme,
            "theme_user_selected": False,
            "on_launch_behavior": "minimize_to_tray",
            "close_button_behavior": "tray",
            "show_launch_boost_pass": True,
            "active_account": "",
            "accounts": {},
            "christmas_hat_unlocked": False,
            "christmas_promo_dismissed_forever": False,
            "christmas_promo_last_shown": 0,
            "launcher_open_count": 0,
        }

    # ------------------------------------------------------------------ keyring helpers

    def _kr_store(self, acc_id: str, field: str, value: str) -> bool:
        key = f"{acc_id}:{field}"
        if self._kr_cache.get(key) == value:
            return True
        kr = _get_keyring()
        if kr is None:
            return False

        def _do():
            kr.set_password(self.KEYRING_SERVICE, key, value)
            return True

        ok = bool(_call_with_timeout(_do, timeout_sec=1.5, default=False))
        if ok:
            self._kr_cache[key] = value
        return ok  # if vault fails or times out, keep secret in the local config JSON

    def _kr_fetch(self, acc_id: str, field: str):
        kr = _get_keyring()
        if kr is None:
            return None
        key = f"{acc_id}:{field}"
        value = _call_with_timeout(lambda: kr.get_password(self.KEYRING_SERVICE, key), timeout_sec=1.5, default=None)
        if value:
            self._kr_cache[key] = value
        return value

    def _kr_forget(self, acc_id: str):
        kr = _get_keyring()
        if kr is None:
            return
        for field in self.SECRET_FIELDS:
            key = f"{acc_id}:{field}"
            _call_with_timeout(lambda k=key: kr.delete_password(self.KEYRING_SERVICE, k), timeout_sec=1.0, default=None)
            self._kr_cache.pop(key, None)

    def _accounts_need_vault(self, data: Dict[str, Any]) -> bool:
        accounts = data.get("accounts") or {}
        if not isinstance(accounts, dict):
            return False
        return any(
            isinstance(acc, dict)
            and acc.get("type") in ("ms", "microsoft")
            and any(not acc.get(f) for f in self.SECRET_FIELDS)
            for acc in accounts.values()
        )

    def _hydrate_secrets(self, data: Dict[str, Any]):
        accounts = data.get("accounts") or {}
        if not isinstance(accounts, dict) or not self._accounts_need_vault(data):
            self._secrets_hydrated = True
            return
        with self._secrets_lock:
            if self._secrets_hydrated:
                return
            if _get_keyring() is None:
                self._secrets_hydrated = True
                return
            for acc_id, acc in accounts.items():
                if not isinstance(acc, dict) or acc.get("type") not in ("ms", "microsoft"):
                    continue
                for field in self.SECRET_FIELDS:
                    if not acc.get(field):
                        value = self._kr_fetch(acc_id, field)
                        if value:
                            acc[field] = value
            self._secrets_hydrated = True

    def _start_background_secret_hydration(self) -> None:
        if not self._accounts_need_vault(self.data):
            self._secrets_hydrated = True
            return
        t = threading.Thread(target=self._hydrate_secrets, args=(self.data,), daemon=True, name="LowCore-KeyringHydrate")
        t.start()

    def ensure_secrets_hydrated(self) -> None:
        if not self._secrets_hydrated:
            self._hydrate_secrets(self.data)

    # ------------------------------------------------------------------ load / save

    def _load(self) -> Dict[str, Any]:
        if not os.path.exists(self.config_file):
            default = self._default_config()
            self._save(default)
            return default
        try:
            with open(self.config_file, "r", encoding="utf-8") as f:
                loaded = json.load(f)
            if not isinstance(loaded, dict):
                raise ValueError("Config root must be a JSON object")
            _static_defaults = {
                "custom_jvm_args": "",
                "theme_name": "Dark Mode",
                "theme": "Dark Mode",
                "theme_user_selected": False,
                "on_launch_behavior": "minimize_to_tray",
                "close_button_behavior": "tray",
                "show_launch_boost_pass": True,
                "active_account": "",
                "accounts": {},
            }
            had_theme_flag = "theme_user_selected" in loaded
            for k, v in _static_defaults.items():
                if k not in loaded:
                    loaded[k] = v
            if not isinstance(loaded.get("accounts"), dict):
                loaded["accounts"] = {}
            if not isinstance(loaded.get("unlocked_themes"), list) and "unlocked_themes" in loaded:
                loaded["unlocked_themes"] = []
            if not isinstance(loaded.get("game_dir"), str) or not str(loaded.get("game_dir") or "").strip():
                loaded["game_dir"] = _resolve_default_game_dir()
            try:
                ram_val = int(loaded.get("allocated_ram_mb"))
                if ram_val < 512:
                    ram_val = _recommend_default_ram_mb()
                loaded["allocated_ram_mb"] = ram_val
            except Exception:
                loaded["allocated_ram_mb"] = _recommend_default_ram_mb()
            if not had_theme_flag:
                loaded["theme_user_selected"] = True
            if loaded.get("theme_name") == "LowCore Obsidian":
                loaded["theme_name"] = "Dark Mode"
            if loaded.get("theme") == "LowCore Obsidian":
                loaded["theme"] = "Dark Mode"
            return loaded
        except Exception:
            # Keep the unreadable file instead of silently overwriting the user's accounts/settings.
            try:
                os.replace(self.config_file, self.config_file + ".corrupt")
            except OSError:
                pass
            return self._default_config()

    def _atomic_write(self, payload: Dict[str, Any]):
        tmp_path = f"{self.config_file}.{threading.get_ident()}.tmp"
        try:
            with open(tmp_path, "w", encoding="utf-8") as f:
                json.dump(payload, f, indent=4)
                f.flush()
                os.fsync(f.fileno())
            os.replace(tmp_path, self.config_file)
        finally:
            if os.path.exists(tmp_path):
                try:
                    os.remove(tmp_path)
                except OSError:
                    pass

    def _save(self, data: Dict[str, Any]) -> None:
        with self._save_lock:
            try:
                payload = copy.deepcopy(data)
                accounts = payload.get("accounts") or {}
                if not isinstance(accounts, dict):
                    accounts = {}
                    payload["accounts"] = accounts
                has_ms = any(isinstance(a, dict) and a.get("type") in ("ms", "microsoft") for a in accounts.values())
                removed_accs = self._known_accounts - set(accounts.keys())

                if (has_ms or removed_accs) and _get_keyring() is not None:
                    for acc_id, acc in accounts.items():
                        if not isinstance(acc, dict) or acc.get("type") not in ("ms", "microsoft"):
                            continue
                        for field in self.SECRET_FIELDS:
                            value = acc.get(field)
                            if value and self._kr_store(acc_id, field, value) and self._kr_fetch(acc_id, field) == value:
                                acc[field] = ""  # secret verified in OS vault before blanking JSON copy
                    for removed in removed_accs:
                        self._kr_forget(removed)
                    self._known_accounts = set(accounts.keys())

                self._atomic_write(payload)
            except Exception as e:
                print(f"[Config Save Error] {e}")

    def get(self, key: str, default: Any = None) -> Any:
        return self.data.get(key, default)

    def set(self, key: str, value: Any) -> None:
        self.data[key] = value
        self._save(self.data)
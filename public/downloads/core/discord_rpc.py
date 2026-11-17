import os
import time
import threading

from core.spotify_presence import get_spotify_now_playing, format_spotify_rpc_state


DEFAULT_CLIENT_ID = os.environ.get("LOWCORE_DISCORD_CLIENT_ID", "1565068642587123922").strip()


class DiscordRPCManager:
    _instance = None
    _lock = threading.Lock()

    def __init__(self, client_id: str = None):
        self.client_id = (client_id or DEFAULT_CLIENT_ID).strip()
        self.enabled = self.client_id.isdigit()
        self.rpc = None
        self.connected = False
        self.start_time = None
        self.custom_state = ""
        self.is_premium = False
        self.spotify_enabled = False
        self.current_spotify_song = ""

        self._rpc_lock = threading.Lock()
        self._mode = "menu"
        self._version = ""
        self._loader = ""
        self._instance_name = ""
        self._last_spotify_obj = None
        self._poller_started = False

        if self.enabled:
            self._init_connection()

    @classmethod
    def get_instance(cls):
        with cls._lock:
            if cls._instance is None:
                cls._instance = DiscordRPCManager()
            return cls._instance

    def _init_connection(self):
        def connect():
            try:
                from pypresence import Presence
                self.rpc = Presence(self.client_id)
                self.rpc.connect()
                self.connected = True
                self._start_spotify_poller()
                self._push_presence()
            except Exception:
                self.connected = False

        t = threading.Thread(target=connect, daemon=True)
        t.start()

    def _start_spotify_poller(self):
        if self._poller_started:
            return
        self._poller_started = True

        def poll():
            while True:
                time.sleep(6.0)
                if not (self.enabled and self.connected and self.rpc):
                    continue
                if not (self.is_premium and self.spotify_enabled):
                    if self.current_spotify_song:
                        self._last_spotify_obj = None
                        self.current_spotify_song = ""
                        self._push_presence()
                    continue
                try:
                    track = get_spotify_now_playing()
                    new_song = track["song"] if track else ""
                    if new_song != self.current_spotify_song:
                        self._last_spotify_obj = track
                        self.current_spotify_song = new_song
                        self._push_presence()
                except Exception:
                    pass

        t = threading.Thread(target=poll, daemon=True)
        t.start()

    def _refresh_spotify_now(self):
        if not (self.is_premium and self.spotify_enabled):
            self._last_spotify_obj = None
            self.current_spotify_song = ""
            return
        track = get_spotify_now_playing()
        self._last_spotify_obj = track
        self.current_spotify_song = track["song"] if track else ""

    def _push_presence(self):
        if not self.enabled or not self.connected or not self.rpc:
            return
        with self._rpc_lock:
            try:
                prem = self.is_premium
                c_state = self.custom_state if (prem and self.custom_state) else ""
                spotify_track = self._last_spotify_obj if (prem and self.spotify_enabled) else None
                large_txt = "LowCore Client PRO" if prem else "LowCore Client"

                if self._mode == "game":
                    spotify_line = format_spotify_rpc_state(spotify_track, playing_mc=True)
                    state_txt = spotify_line or c_state or f"Playing {self._instance_name}"
                    if spotify_line:
                        details_txt = f"Minecraft {self._version} ({self._loader}) · LowCore PRO"
                    elif c_state:
                        details_txt = f"Minecraft {self._version} ({self._loader}) · {self._instance_name}"
                    else:
                        details_txt = f"Minecraft {self._version} ({self._loader})"
                    self.rpc.update(
                        state=state_txt,
                        details=details_txt,
                        start=self.start_time or int(time.time()),
                        large_image="logo",
                        large_text=large_txt,
                    )
                else:
                    spotify_line = format_spotify_rpc_state(spotify_track, playing_mc=False)
                    state_txt = spotify_line or c_state or "Browsing Instances"
                    details_txt = "Main Menu · LowCore PRO" if prem else "Main Menu"
                    self.rpc.update(
                        state=state_txt,
                        details=details_txt,
                        large_image="logo",
                        large_text=large_txt,
                    )
            except Exception:
                pass

    def set_menu_presence(
        self,
        custom_state: str = None,
        is_premium: bool = None,
        spotify_enabled: bool = None,
    ):
        if custom_state is not None:
            self.custom_state = str(custom_state).strip()[:128]
        if is_premium is not None:
            self.is_premium = bool(is_premium)
        if spotify_enabled is not None:
            self.spotify_enabled = bool(spotify_enabled)
        self._mode = "menu"
        self.start_time = None
        self._refresh_spotify_now()
        self._push_presence()

    def set_game_presence(
        self,
        version: str,
        loader: str,
        instance_name: str,
        custom_state: str = None,
        is_premium: bool = None,
        spotify_enabled: bool = None,
    ):
        if custom_state is not None:
            self.custom_state = str(custom_state).strip()[:128]
        if is_premium is not None:
            self.is_premium = bool(is_premium)
        if spotify_enabled is not None:
            self.spotify_enabled = bool(spotify_enabled)
        self._mode = "game"
        self._version = str(version or "")
        self._loader = str(loader or "")
        self._instance_name = str(instance_name or "")
        self.start_time = int(time.time())
        self._refresh_spotify_now()
        self._push_presence()

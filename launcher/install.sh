#!/usr/bin/env bash
set -euo pipefail

APP_NAME="LowCore Client"
INSTALL_DIR="$HOME/.local/share/lowcoreclient"
BIN_DIR="$HOME/.local/bin"
DESKTOP_DIR="$HOME/.local/share/applications"
SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"

echo "=========================================="
echo "  LowCore Client — Linux Installer"
echo "=========================================="

# Locate the compiled executable inside the extracted folder
SRC_BIN=""
for candidate in "LowCoreClient" "LowCoreClient.bin" "main.bin" "main"; do
  if [ -f "$SCRIPT_DIR/$candidate" ]; then
    SRC_BIN="$candidate"
    break
  fi
done

if [ -z "$SRC_BIN" ]; then
  echo "Error: Could not find LowCoreClient executable in $SCRIPT_DIR."
  echo "Make sure you extracted the entire LowCoreClient-Linux.zip before running install.sh."
  exit 1
fi

_lowcore_run_root() {
  if [ "$(id -u)" -eq 0 ]; then
    "$@"
    return $?
  fi
  if command -v sudo >/dev/null 2>&1; then
    if sudo -n true >/dev/null 2>&1 || [ -t 0 ]; then
      sudo "$@"
      return $?
    fi
  fi
  if command -v pkexec >/dev/null 2>&1 && [ -n "${DISPLAY:-}${WAYLAND_DISPLAY:-}" ]; then
    pkexec "$@"
    return $?
  fi
  if command -v sudo >/dev/null 2>&1; then
    sudo "$@"
    return $?
  fi
  return 1
}

# Install required Qt6 XCB runtime libraries (important for Linux Mint XFCE, Xubuntu 24.04 & minimal distros)
if command -v apt-get >/dev/null 2>&1; then
  APT_PKGS=(
    libxcb-cursor0
    libxcb-xinerama0
    libxcb-icccm4
    libxcb-image0
    libxcb-keysyms1
    libxcb-render-util0
    libxcb-shape0
    libxcb-util1
    libxcb-xkb1
    libxcb-randr0
    libxcb-xfixes0
    libxcb-sync1
    libxkbcommon-x11-0
    libegl1
    libgl1
    libdbus-1-3
  )
  MISSING_PKGS=()
  for pkg in "${APT_PKGS[@]}"; do
    if ! dpkg -s "$pkg" >/dev/null 2>&1; then
      MISSING_PKGS+=("$pkg")
    fi
  done
  if [ "${#MISSING_PKGS[@]}" -gt 0 ]; then
    echo "Installing required Qt6 libraries (${MISSING_PKGS[*]})..."
    # Install directly first so broken 3rd-party repos (e.g. unsigned PPAs/Spotify) in 'apt update' do not block Qt libs.
    if ! _lowcore_run_root apt-get install -y "${MISSING_PKGS[@]}"; then
      echo "Refreshing package cache and retrying Qt6 library install..."
      _lowcore_run_root bash -c 'apt-get update || true; apt-get install -y "$@"' _ "${MISSING_PKGS[@]}" || {
        for pkg in "${MISSING_PKGS[@]}"; do
          _lowcore_run_root apt-get install -y "$pkg" >/dev/null 2>&1 || true
        done
      }
    fi
  fi
elif command -v dnf >/dev/null 2>&1; then
  DNF_PKGS=(xcb-util xcb-util-cursor xcb-util-wm xcb-util-image xcb-util-keysyms xcb-util-renderutil libxkbcommon-x11 mesa-libEGL mesa-libGL)
  echo "Ensuring required Qt6 libraries are installed..."
  _lowcore_run_root dnf install -y "${DNF_PKGS[@]}" || true
elif command -v pacman >/dev/null 2>&1; then
  PAC_PKGS=(xcb-util xcb-util-cursor xcb-util-wm xcb-util-image xcb-util-keysyms xcb-util-renderutil libxkbcommon-x11 libglvnd)
  echo "Ensuring required Qt6 libraries are installed..."
  _lowcore_run_root pacman -S --needed --noconfirm "${PAC_PKGS[@]}" || true
fi

echo "Installing files to $INSTALL_DIR ..."
rm -rf "$INSTALL_DIR"
mkdir -p "$INSTALL_DIR" "$BIN_DIR" "$DESKTOP_DIR"
cp -a "$SCRIPT_DIR/." "$INSTALL_DIR/"

chmod +x "$INSTALL_DIR/$SRC_BIN"
if [ -f "$INSTALL_DIR/install.sh" ]; then
  chmod +x "$INSTALL_DIR/install.sh"
fi
if [ -f "$INSTALL_DIR/Launch-LowCore.sh" ]; then
  chmod +x "$INSTALL_DIR/Launch-LowCore.sh"
fi

# Create wrapper command in ~/.local/bin/lowcoreclient with safe legacy-GPU Qt defaults + visible error reporting
cat > "$BIN_DIR/lowcoreclient" <<EOF
#!/usr/bin/env bash
LOG_DIR="\$HOME/.lowcorelauncher"
LOG_FILE="\$LOG_DIR/linux_launch.log"
mkdir -p "\$LOG_DIR"

# Preserve original environment so Java / Minecraft / xdg-open stay completely clean
if [ -z "\${LOWCORE_HAD_LD_LIBRARY_PATH:-}" ]; then
  if [ "\${LD_LIBRARY_PATH+set}" = "set" ]; then
    export LOWCORE_HAD_LD_LIBRARY_PATH="1"
    export LOWCORE_ORIG_LD_LIBRARY_PATH="\$LD_LIBRARY_PATH"
  else
    export LOWCORE_HAD_LD_LIBRARY_PATH="0"
  fi
fi

# Safe Qt6 GUI defaults for legacy GPUs (Intel HD 2000/3000/4000, old AMD) on X11/Wayland.
# Note: Only affects the Qt launcher UI — Minecraft itself keeps full hardware OpenGL!
_LOWCORE_QT_DEFAULTS=""
if [ -z "\${QT_XCB_GL_INTEGRATION:-}" ]; then
  export QT_XCB_GL_INTEGRATION="none"
  _LOWCORE_QT_DEFAULTS="\${_LOWCORE_QT_DEFAULTS:+\$_LOWCORE_QT_DEFAULTS,}QT_XCB_GL_INTEGRATION"
fi
if [ -z "\${QT_OPENGL:-}" ]; then
  export QT_OPENGL="software"
  _LOWCORE_QT_DEFAULTS="\${_LOWCORE_QT_DEFAULTS:+\$_LOWCORE_QT_DEFAULTS,}QT_OPENGL"
fi
if [ -z "\${QT_QUICK_BACKEND:-}" ]; then
  export QT_QUICK_BACKEND="software"
  _LOWCORE_QT_DEFAULTS="\${_LOWCORE_QT_DEFAULTS:+\$_LOWCORE_QT_DEFAULTS,}QT_QUICK_BACKEND"
fi
if [ -z "\${QT_QPA_PLATFORM:-}" ]; then
  if [ -n "\${WAYLAND_DISPLAY:-}" ] && [ -z "\${DISPLAY:-}" ]; then
    export QT_QPA_PLATFORM="wayland;xcb"
    _LOWCORE_QT_DEFAULTS="\${_LOWCORE_QT_DEFAULTS:+\$_LOWCORE_QT_DEFAULTS,}QT_QPA_PLATFORM"
  elif [ -n "\${DISPLAY:-}" ]; then
    export QT_QPA_PLATFORM="xcb;wayland"
    _LOWCORE_QT_DEFAULTS="\${_LOWCORE_QT_DEFAULTS:+\$_LOWCORE_QT_DEFAULTS,}QT_QPA_PLATFORM"
  elif [ -n "\${WAYLAND_DISPLAY:-}" ]; then
    export QT_QPA_PLATFORM="wayland;xcb"
    _LOWCORE_QT_DEFAULTS="\${_LOWCORE_QT_DEFAULTS:+\$_LOWCORE_QT_DEFAULTS,}QT_QPA_PLATFORM"
  fi
fi
if [ -n "\$_LOWCORE_QT_DEFAULTS" ]; then
  export LOWCORE_DEFAULTED_QT_ENV="\${LOWCORE_DEFAULTED_QT_ENV:+\$LOWCORE_DEFAULTED_QT_ENV,}\$_LOWCORE_QT_DEFAULTS"
fi

_lowcore_has_lib() {
  local lib="\$1"
  local d
  for d in /usr/lib/x86_64-linux-gnu /lib/x86_64-linux-gnu /usr/lib64 /lib64 /usr/lib /lib; do
    if [ -e "\$d/\$lib" ]; then
      return 0
    fi
  done
  if command -v ldconfig >/dev/null 2>&1 && ldconfig -p 2>/dev/null | grep -Fq "\$lib"; then
    return 0
  fi
  return 1
}

if [ -d "$INSTALL_DIR/xcb_fallback_libs" ]; then
  _NEED_XCB_FALLBACK=0
  for _req_lib in libxcb-cursor.so.0 libxcb-icccm.so.4 libxcb-image.so.0 libxcb-keysyms.so.1 libxcb-render-util.so.0 libxcb-xinerama.so.0 libxcb-shape.so.0 libxcb-util.so.1 libxcb-xkb.so.1 libxcb-randr.so.0 libxcb-xfixes.so.0 libxcb-sync.so.1 libxcb-render.so.0 libxcb-shm.so.0 libxkbcommon-x11.so.0 libxkbcommon.so.0; do
    if ! _lowcore_has_lib "\$_req_lib"; then
      _NEED_XCB_FALLBACK=1
      break
    fi
  done
  if [ "\$_NEED_XCB_FALLBACK" -eq 1 ]; then
    export LD_LIBRARY_PATH="\${LD_LIBRARY_PATH:+\$LD_LIBRARY_PATH:}$INSTALL_DIR/xcb_fallback_libs"
    export LOWCORE_XCB_FALLBACK_ACTIVE="1"
  fi
fi

cd "$INSTALL_DIR"
if [ -t 1 ]; then
  "$INSTALL_DIR/$SRC_BIN" "\$@" 2>&1 | tee "\$LOG_FILE"
  RC=\${PIPESTATUS[0]}
else
  "$INSTALL_DIR/$SRC_BIN" "\$@" >"\$LOG_FILE" 2>&1
  RC=\$?
fi

if [ "\$RC" -ne 0 ]; then
  ERR_TAIL="\$(tail -n 12 "\$LOG_FILE" 2>/dev/null || true)"
  if grep -qiE 'xcb-cursor0|Could not load the Qt platform plugin "xcb"' "\$LOG_FILE" 2>/dev/null; then
    _APT_CMD="sudo apt install -y libxcb-cursor0 libxcb-xinerama0 libxcb-icccm4 libxcb-image0 libxcb-keysyms1 libxcb-render-util0 libxcb-shape0 libxcb-util1 libxkbcommon-x11-0 libegl1 libgl1"
    if command -v apt-get >/dev/null 2>&1 && command -v pkexec >/dev/null 2>&1 && command -v zenity >/dev/null 2>&1 && [ "\${LOWCORE_XCB_FIX_TRIED:-0}" != "1" ]; then
      if zenity --question --title="LowCore Client — Missing Qt6 XCB Libraries" --width=560 --ok-label="Install Missing Libraries &amp; Retry" --cancel-label="Close" --text="LowCore Client needs Qt6 XCB system libraries (such as libxcb-cursor0) to open its window.\n\nClick 'Install Missing Libraries &amp; Retry' to install them now, or run in Terminal (Ctrl+Alt+T):\n  \$_APT_CMD\n\n(Note: Do NOT chain 'sudo apt update &amp;&amp;' if a 3rd-party repo fails.)"; then
        export LOWCORE_XCB_FIX_TRIED="1"
        if pkexec bash -c 'apt-get install -y libxcb-cursor0 libxcb-xinerama0 libxcb-icccm4 libxcb-image0 libxcb-keysyms1 libxcb-render-util0 libxcb-shape0 libxcb-util1 libxcb-xkb1 libxcb-randr0 libxcb-xfixes0 libxcb-sync1 libxkbcommon-x11-0 libegl1 libgl1 libdbus-1-3 || { apt-get update || true; apt-get install -y libxcb-cursor0 libxcb-xinerama0 libxcb-icccm4 libxcb-image0 libxcb-keysyms1 libxcb-render-util0 libxcb-shape0 libxcb-util1 libxkbcommon-x11-0 libegl1 libgl1 libdbus-1-3; }' >/dev/null 2>&1; then
          exec "\$0" "\$@"
        fi
      fi
    fi
    MSG="LowCore Client could not load the Qt 'xcb' display plugin (exit code \$RC).\n\nOpen Terminal (Ctrl+Alt+T) and run:\n  \$_APT_CMD\n\n(Note: Do NOT run 'sudo apt update &&' first — a broken 3rd-party repo will block the install.)\n\nLog file: \$LOG_FILE\n\n\$ERR_TAIL"
  else
    MSG="LowCore Client failed to start (exit code \$RC).\n\nLog file: \$LOG_FILE\n\n\$ERR_TAIL"
  fi
  if command -v zenity >/dev/null 2>&1; then
    zenity --error --title="LowCore Client — Launch Error" --width=540 --text="\$MSG" || true
  elif command -v kdialog >/dev/null 2>&1; then
    kdialog --title "LowCore Client — Launch Error" --error "\$MSG" || true
  elif command -v notify-send >/dev/null 2>&1; then
    notify-send "LowCore Client failed to start" "See \$LOG_FILE for details." || true
  fi
fi
exit "\$RC"
EOF
chmod +x "$BIN_DIR/lowcoreclient"

# Pick icon if present
ICON_PATH=""
for icon in "$INSTALL_DIR/assets/logo.png" "$INSTALL_DIR/assets/logo.ico"; do
  if [ -f "$icon" ]; then
    ICON_PATH="$icon"
    break
  fi
done

# Create desktop shortcut for application menus
cat > "$DESKTOP_DIR/lowcoreclient.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=$APP_NAME
Comment=Minimalist High-FPS Minecraft Client
Exec=$BIN_DIR/lowcoreclient
Path=$INSTALL_DIR
Terminal=false
Categories=Game;
EOF

if [ -n "$ICON_PATH" ]; then
  echo "Icon=$ICON_PATH" >> "$DESKTOP_DIR/lowcoreclient.desktop"
fi

if command -v update-desktop-database >/dev/null 2>&1; then
  update-desktop-database "$DESKTOP_DIR" >/dev/null 2>&1 || true
fi

echo ""
echo "Installed successfully!"
echo "  Run from menu:   LowCore Client"
echo "  Run in terminal: $BIN_DIR/lowcoreclient"
echo "  Launch log:      $HOME/.lowcorelauncher/linux_launch.log"
echo ""
echo "Troubleshooting: If Qt says 'xcb' or 'xcb-cursor0' failed to load on Mint/Ubuntu/Xubuntu/Debian, run:"
echo "  sudo apt install -y libxcb-cursor0 libxcb-xinerama0 libxcb-icccm4 libxcb-image0 libxcb-keysyms1 libxcb-render-util0 libxcb-shape0 libxcb-util1 libxkbcommon-x11-0 libegl1 libgl1"
echo "(Do NOT put 'sudo apt update &&' before it — an unsigned 3rd-party repo can block apt install.)"

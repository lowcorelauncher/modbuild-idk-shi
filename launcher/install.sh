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

# Install required Qt6 XCB runtime libraries (important for Linux Mint XFCE & minimal distros)
if command -v apt-get >/dev/null 2>&1; then
  APT_PKGS=(
    libxcb-cursor0
    libxcb-xinerama0
    libxcb-icccm4
    libxcb-image0
    libxcb-keysyms1
    libxcb-render-util0
    libxcb-shape0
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
    sudo apt-get update && sudo apt-get install -y "${MISSING_PKGS[@]}" || true
  fi
elif command -v dnf >/dev/null 2>&1; then
  DNF_PKGS=(xcb-util-cursor xcb-util-wm xcb-util-image xcb-util-keysyms xcb-util-renderutil libxkbcommon-x11 mesa-libEGL mesa-libGL)
  echo "Ensuring required Qt6 libraries are installed..."
  sudo dnf install -y "${DNF_PKGS[@]}" || true
elif command -v pacman >/dev/null 2>&1; then
  PAC_PKGS=(xcb-util-cursor xcb-util-wm xcb-util-image xcb-util-keysyms xcb-util-renderutil libxkbcommon-x11 libglvnd)
  echo "Ensuring required Qt6 libraries are installed..."
  sudo pacman -S --needed --noconfirm "${PAC_PKGS[@]}" || true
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

# Safe Qt6 GUI defaults for legacy GPUs (Intel HD 2000/3000/4000, old AMD) on X11/XFCE.
# Note: Only affects the Qt launcher UI — Minecraft itself keeps full hardware OpenGL!
export QT_XCB_GL_INTEGRATION="\${QT_XCB_GL_INTEGRATION:-none}"
export QT_OPENGL="\${QT_OPENGL:-software}"
export QT_QUICK_BACKEND="\${QT_QUICK_BACKEND:-software}"
if [ -n "\${DISPLAY:-}" ] && [ -z "\${QT_QPA_PLATFORM:-}" ]; then
  export QT_QPA_PLATFORM="xcb;wayland"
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
  MSG="LowCore Client failed to start (exit code \$RC).\n\nLog file: \$LOG_FILE\n\n\$ERR_TAIL"
  if command -v zenity >/dev/null 2>&1; then
    zenity --error --title="LowCore Client — Launch Error" --width=520 --text="\$MSG" || true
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
echo "Troubleshooting: If Qt says 'xcb' failed to load on Mint/Ubuntu/Debian, run:"
echo "  sudo apt update && sudo apt install -y libxcb-cursor0 libxcb-xinerama0 libxcb-icccm4 libxcb-image0 libxcb-keysyms1 libxcb-render-util0 libxcb-shape0 libxkbcommon-x11-0 libegl1 libgl1"

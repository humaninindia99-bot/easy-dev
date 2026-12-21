#!/usr/bin/env bash
set -euo pipefail
# Easy Dev installer: downloads the single binary for your platform.
REPO="humaninindia99-bot/easy-dev"
OS="$(uname -s | tr '[:upper:]' '[:lower:]')"; ARCH="$(uname -m)"
case "$ARCH" in x86_64) ARCH=x64;; aarch64|arm64) ARCH=arm64;; esac
URL="https://github.com/$REPO/releases/latest/download/easydev-$OS-$ARCH"
DEST="${EASYDEV_INSTALL_DIR:-$HOME/.local/bin}"; mkdir -p "$DEST"
echo "Downloading $URL"
curl -fsSL "$URL" -o "$DEST/easydev" && chmod +x "$DEST/easydev"
ln -sf "$DEST/easydev" "$DEST/ed"
echo "Installed: $DEST/easydev (ensure $DEST is on PATH)"

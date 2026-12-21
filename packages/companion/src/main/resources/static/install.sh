#!/usr/bin/env bash
# Easy Dev CLI installer — https://easy-dev.aivern.online/install.sh
#
#   curl -fsSL https://easy-dev.aivern.online/install.sh | bash
#
# Installs Bun (if missing), downloads the Easy Dev source tarball from
# GitHub into ~/.easydev/app, installs its dependencies, and creates
# `easydev` / `ed` shims in ~/.local/bin. Linux & macOS.
# Re-run any time to update. Overrides: EASYDEV_REF, EASYDEV_REPO,
# EASYDEV_HOME, EASYDEV_INSTALL_DIR.
set -euo pipefail

REPO="${EASYDEV_REPO:-humaninindia99-bot/easy-dev}"
REF="${EASYDEV_REF:-master}"
APP_HOME="${EASYDEV_HOME:-$HOME/.easydev}"
APP_DIR="$APP_HOME/app"
BIN_DIR="${EASYDEV_INSTALL_DIR:-$HOME/.local/bin}"

say() { printf '%s\n' "$*"; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }

command -v curl >/dev/null 2>&1 || die "curl is required (e.g. sudo apt install curl / brew install curl)"
command -v tar >/dev/null 2>&1 || die "tar is required"

# ---- 1. Bun -----------------------------------------------------------------
export BUN_INSTALL="${BUN_INSTALL:-$HOME/.bun}"
if command -v bun >/dev/null 2>&1; then
  BUN_BIN="$(command -v bun)"
elif [ -x "$BUN_INSTALL/bin/bun" ]; then
  BUN_BIN="$BUN_INSTALL/bin/bun"
else
  command -v unzip >/dev/null 2>&1 \
    || die "unzip is required to install Bun (e.g. sudo apt install unzip)"
  say "Installing Bun..."
  curl -fsSL https://bun.sh/install | bash
  BUN_BIN="$BUN_INSTALL/bin/bun"
  [ -x "$BUN_BIN" ] || die "Bun install failed (no $BUN_BIN)"
fi
say "Bun $("$BUN_BIN" --version) ($BUN_BIN)"

# ---- 2. Easy Dev source tarball from GitHub ---------------------------------
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
URL="https://github.com/$REPO/archive/refs/heads/$REF.tar.gz"
say "Downloading Easy Dev ($REPO@$REF)..."
curl -fsSL "$URL" -o "$TMP/easy-dev.tar.gz" || die "download failed: $URL"
mkdir -p "$TMP/src" "$APP_HOME" "$BIN_DIR"
tar -xzf "$TMP/easy-dev.tar.gz" -C "$TMP/src" --strip-components=1
[ -f "$TMP/src/packages/core/src/cli.ts" ] \
  || die "unexpected tarball layout (packages/core/src/cli.ts missing)"

say "Installing dependencies..."
(cd "$TMP/src" && "$BUN_BIN" install --production >/dev/null)
# The CLI needs none of the Android app trees (most of the tarball's size).
rm -rf "$TMP/src/packages/mobile-native" "$TMP/src/packages/mobile"

# Swap the fresh tree in (keeps ~/.easydev data outside app/ untouched).
rm -rf "$APP_DIR.old"
if [ -d "$APP_DIR" ]; then mv "$APP_DIR" "$APP_DIR.old"; fi
mv "$TMP/src" "$APP_DIR"
rm -rf "$APP_DIR.old"

# ---- 3. Shims in ~/.local/bin -----------------------------------------------
for name in easydev ed; do
  cat > "$BIN_DIR/$name" <<EOF
#!/usr/bin/env bash
# Easy Dev CLI shim (installed by https://easy-dev.aivern.online/install.sh)
BUN_BIN="$BUN_BIN"
[ -x "\$BUN_BIN" ] || BUN_BIN="\$HOME/.bun/bin/bun"
[ -x "\$BUN_BIN" ] || BUN_BIN="\$(command -v bun || true)"
[ -n "\$BUN_BIN" ] || { echo "error: bun not found; re-run: curl -fsSL https://easy-dev.aivern.online/install.sh | bash" >&2; exit 1; }
exec "\$BUN_BIN" "$APP_DIR/packages/core/src/cli.ts" "\$@"
EOF
  chmod +x "$BIN_DIR/$name"
done

# ---- 4. PATH ------------------------------------------------------------------
case ":$PATH:" in
  *":$BIN_DIR:"*) ;;
  *)
    say ""
    say "Note: $BIN_DIR is not on your PATH. Add it:"
    say "  export PATH=\"$BIN_DIR:\$PATH\""
    for rc in "$HOME/.bashrc" "$HOME/.zshrc"; do
      if [ -f "$rc" ] && ! grep -qs 'easydev installer' "$rc"; then
        printf '\n# easydev installer\nexport PATH="%s:$PATH"\n' "$BIN_DIR" >> "$rc"
        say "  (added to $rc — open a new terminal to pick it up)"
      fi
    done
    ;;
esac

say ""
say "Installed: $BIN_DIR/easydev and $BIN_DIR/ed"
VERSION="$("$BIN_DIR/easydev" --version)" \
  || die "installed CLI failed its --version check"
say "easydev $VERSION — try: easydev --help"

#!/usr/bin/env bash
# Easy Dev CLI installer — https://easy-dev.aivern.online/install.sh
#   curl -fsSL https://easy-dev.aivern.online/install.sh | bash
# Works on Ubuntu/Debian, other Linux, macOS and Termux (Android).
# The CLI is a single bundled JS file run by Node >= 22.5 (Bun's binary
# cannot run on Android/Termux). Re-run any time to update.
set -euo pipefail

BASE="${EASYDEV_BASE:-https://easy-dev.aivern.online}"
REPO="${EASYDEV_REPO:-humaninindia99-bot/easy-dev}"
REF="${EASYDEV_REF:-main}"
APP_HOME="${EASYDEV_HOME:-$HOME/.easydev}"
NODE_VERSION="${EASYDEV_NODE_VERSION:-v22.14.0}"

say() { printf '%s\n' "$*"; }
die() { printf 'error: %s\n' "$*" >&2; exit 1; }

IS_TERMUX=0
case "${PREFIX:-}" in *com.termux*) IS_TERMUX=1 ;; esac
[ -n "${TERMUX_VERSION:-}" ] && IS_TERMUX=1

if [ "$IS_TERMUX" = 1 ]; then BIN_DIR="${EASYDEV_INSTALL_DIR:-$PREFIX/bin}"
else BIN_DIR="${EASYDEV_INSTALL_DIR:-$HOME/.local/bin}"; fi

command -v curl >/dev/null 2>&1 || {
  if [ "$IS_TERMUX" = 1 ]; then pkg install -y curl; else die "curl is required"; fi
}

node_ok() { # node >= 22.5 (node:sqlite)
  [ -n "${1:-}" ] && [ -x "$1" ] || return 1
  "$1" -e 'const[a,b]=process.versions.node.split(".").map(Number);process.exit(a>22||(a===22&&b>=5)?0:1)' 2>/dev/null
}

# ---- 1. Node -----------------------------------------------------------------
NODE_BIN=""
if node_ok "$(command -v node || true)"; then NODE_BIN="$(command -v node)"
elif node_ok "$APP_HOME/node/bin/node"; then NODE_BIN="$APP_HOME/node/bin/node"
elif [ "$IS_TERMUX" = 1 ]; then
  say "Installing Node.js via pkg (Termux)..."
  pkg install -y nodejs
  NODE_BIN="$(command -v node || true)"
  node_ok "$NODE_BIN" || die "Termux nodejs too old/missing; run: pkg update && pkg install nodejs"
else
  OS="$(uname -s)"; ARCH="$(uname -m)"
  case "$OS" in Linux) OS=linux ;; Darwin) OS=darwin ;; *) die "unsupported OS: $OS" ;; esac
  case "$ARCH" in x86_64|amd64) ARCH=x64 ;; aarch64|arm64) ARCH=arm64 ;; *) die "unsupported arch: $ARCH" ;; esac
  say "Installing Node.js $NODE_VERSION ($OS-$ARCH) into $APP_HOME/node ..."
  TMP="$(mktemp -d)"; trap 'rm -rf "$TMP"' EXIT
  curl -fsSL "https://nodejs.org/dist/$NODE_VERSION/node-$NODE_VERSION-$OS-$ARCH.tar.gz" -o "$TMP/node.tar.gz" \
    || die "Node download failed"
  mkdir -p "$APP_HOME/node"
  tar -xzf "$TMP/node.tar.gz" -C "$APP_HOME/node" --strip-components=1
  NODE_BIN="$APP_HOME/node/bin/node"
  node_ok "$NODE_BIN" || die "installed Node failed check"
fi
say "Node $("$NODE_BIN" --version) ($NODE_BIN)"

# ---- 2. Easy Dev bundle --------------------------------------------------------
mkdir -p "$APP_HOME" "$BIN_DIR"
say "Downloading Easy Dev CLI..."
curl -fsSL "$BASE/easydev.mjs" -o "$APP_HOME/easydev.mjs.tmp" \
  || curl -fsSL "https://raw.githubusercontent.com/$REPO/$REF/dist/easydev.mjs" -o "$APP_HOME/easydev.mjs.tmp" \
  || die "CLI download failed"
grep -q "easydev" "$APP_HOME/easydev.mjs.tmp" \
  || die "downloaded CLI bundle looks wrong"
mv "$APP_HOME/easydev.mjs.tmp" "$APP_HOME/easydev.mjs"

# ---- 3. Wrappers ----------------------------------------------------------------
for name in easydev ed; do
  cat > "$BIN_DIR/$name" <<EOF
#!/usr/bin/env bash
# Easy Dev CLI (installed by $BASE/install.sh)
NODE_BIN="$NODE_BIN"
[ -x "\$NODE_BIN" ] || NODE_BIN="\$(command -v node || true)"
[ -n "\$NODE_BIN" ] || { echo "error: node not found; re-run: curl -fsSL $BASE/install.sh | bash" >&2; exit 1; }
exec "\$NODE_BIN" --no-warnings "$APP_HOME/easydev.mjs" "\$@"
EOF
  chmod +x "$BIN_DIR/$name"
done

# ---- 4. PATH ---------------------------------------------------------------------
case ":$PATH:" in
  *":$BIN_DIR:"*) ;;
  *)
    say "Note: $BIN_DIR is not on your PATH. Add it:"
    say "  export PATH=\"$BIN_DIR:\$PATH\""
    for rc in "$HOME/.bashrc" "$HOME/.zshrc"; do
      if [ -f "$rc" ] && ! grep -qs 'easydev installer' "$rc"; then
        printf '\n# easydev installer\nexport PATH="%s:$PATH"\n' "$BIN_DIR" >> "$rc"
        say "  (added to $rc — open a new terminal)"
      fi
    done
    ;;
esac

VERSION="$("$BIN_DIR/easydev" --version)" || die "installed CLI failed its --version check"
say ""
say "Installed easydev $VERSION — try: easydev --help   or just: easydev"

#!/usr/bin/env bash
# The AI helper as a login service on this Mac (a LaunchAgent): asks the Pewceps server for AI jobs, runs the signed-in
# Claude CLI, and sends the answer back. See "AI helper" in README.md.
#   ai-helper.sh install     write the LaunchAgent and start it (running it again replaces it)
#   ai-helper.sh uninstall   stop it and remove it
#   ai-helper.sh status      is it loaded, and the end of its log
# Settings read at install time: PEWCEPS_URL (default http://127.0.0.1:8787) and PEWCEPS_CLAUDE (default: claude on PATH).
# PEWCEPS_AGENT_DIR writes the plist there and only checks it with plutil, without touching launchd (for trying it out).
set -euo pipefail

LABEL=com.pewceps.ai-helper
UID_NUM=$(id -u)
DIR="${PEWCEPS_AGENT_DIR:-$HOME/Library/LaunchAgents}"
PLIST="$DIR/$LABEL.plist"
LOG="$HOME/Library/Logs/pewceps-ai-helper.log"
DRY=${PEWCEPS_AGENT_DIR:+yes}
SERVER_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd -P)

die() { echo "ai-helper: $*" >&2; exit 1; }
xml() { sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g' <<<"$1"; }

install() {
  # A worktree is deleted when its branch is merged, and the service would then fail every 30 seconds.
  # Both sides are real paths, so a symlinked home cannot slip past.
  case "$SERVER_DIR" in
    "$(cd "$HOME" && pwd -P)"/.t3/worktrees/*) die "run this from the main checkout, not from a worktree ($SERVER_DIR)" ;;
  esac
  local node claude major
  node=$(command -v node) || die "node was not found. Install Node 24 or newer."
  major=$("$node" -p 'process.versions.node.split(".")[0]')
  [ "$major" -ge 24 ] || die "Node 24 or newer is needed (found $major at $node)."
  claude=${PEWCEPS_CLAUDE:-$(command -v claude || true)}
  [ -n "$claude" ] && [ -x "$claude" ] || die "claude was not found. Install Claude Code and sign in, or set PEWCEPS_CLAUDE."
  # The CLI may be a script that needs node, so the node folder comes first in the service's PATH.
  local path="$(dirname "$node"):$(dirname "$claude"):/usr/local/bin:/opt/homebrew/bin:/usr/bin:/bin"

  mkdir -p "$DIR" "$(dirname "$LOG")"
  cat > "$PLIST" <<PLIST
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key>
  <array>
    <string>$(xml "$node")</string>
    <string>$(xml "$SERVER_DIR/helper/main.ts")</string>
  </array>
  <key>WorkingDirectory</key><string>$(xml "$SERVER_DIR")</string>
  <key>EnvironmentVariables</key>
  <dict>
    <key>HOME</key><string>$(xml "$HOME")</string>
    <key>PATH</key><string>$(xml "$path")</string>
    <key>PEWCEPS_CLAUDE</key><string>$(xml "$claude")</string>
    <key>PEWCEPS_URL</key><string>$(xml "${PEWCEPS_URL:-http://127.0.0.1:8787}")</string>
  </dict>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>ThrottleInterval</key><integer>30</integer>
  <key>StandardOutPath</key><string>$(xml "$LOG")</string>
  <key>StandardErrorPath</key><string>$(xml "$LOG")</string>
</dict>
</plist>
PLIST
  plutil -lint "$PLIST" > /dev/null || die "the plist it wrote is not valid: $PLIST"
  if [ -n "$DRY" ]; then
    echo "Wrote $PLIST (not loaded)."
    return
  fi
  # Replacing: take the old one out first, without minding that it may not be there.
  launchctl bootout "gui/$UID_NUM/$LABEL" 2> /dev/null || true
  launchctl bootstrap "gui/$UID_NUM" "$PLIST"
  echo "Installed and started. Log: $LOG"
}

uninstall() {
  if [ -z "$DRY" ]; then launchctl bootout "gui/$UID_NUM/$LABEL" 2> /dev/null || true; fi
  rm -f "$PLIST"
  echo "Removed."
}

status() {
  if [ -f "$PLIST" ]; then echo "Installed: $PLIST"; else echo "Not installed."; fi
  if [ -z "$DRY" ] && launchctl print "gui/$UID_NUM/$LABEL" > /dev/null 2>&1; then echo "Loaded: yes"; else echo "Loaded: no"; fi
  if [ -f "$LOG" ]; then
    echo "Last lines of $LOG:"
    tail -n 5 "$LOG"
  fi
}

case "${1:-}" in
  install) install ;;
  uninstall) uninstall ;;
  status) status ;;
  *) die "usage: ai-helper.sh install|uninstall|status" ;;
esac

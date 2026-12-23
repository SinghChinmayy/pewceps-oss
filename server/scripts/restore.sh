#!/usr/bin/env bash
# Replace the database with a dump: scripts/restore.sh backups/<file>.dump
set -euo pipefail
file=$(cd "$(dirname "${1:?usage: restore.sh <dump file>}")" && pwd)/$(basename "$1")
cd "$(dirname "$0")/.."
[ -s "$file" ] || { echo "No such dump: $file" >&2; exit 1; }
docker compose exec -T postgres pg_restore --list < "$file" > /dev/null
read -r -p "Replace the current pewceps_web database with $file? [y/N] " answer
[ "$answer" = y ] || exit 1
docker compose stop app
docker compose exec -T postgres pg_restore -U pewceps -d pewceps_web --clean --if-exists --single-transaction < "$file"
docker compose start app

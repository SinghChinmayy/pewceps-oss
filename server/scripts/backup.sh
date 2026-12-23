#!/usr/bin/env bash
# Dump the database to BACKUP_DIR (default server/backups) and keep the newest BACKUP_KEEP (14).
# Dumps contain the API keys: keep them private.
set -euo pipefail
cd "$(dirname "$0")/.."
dir=${BACKUP_DIR:-backups}
keep=${BACKUP_KEEP:-14}
umask 077
mkdir -p "$dir"
file="$dir/pewceps_web-$(date +%Y%m%d-%H%M%S).dump"
trap 'rm -f "$file.partial"' EXIT
docker compose exec -T postgres pg_dump -U pewceps -d pewceps_web -Fc > "$file.partial"
# A dump that pg_restore cannot list is not a backup; old ones are only pruned after a good one.
docker compose exec -T postgres pg_restore --list < "$file.partial" > /dev/null
mv "$file.partial" "$file"
echo "$file"
ls -1t "$dir"/pewceps_web-*.dump | tail -n "+$((keep + 1))" | while read -r old; do rm -- "$old"; done

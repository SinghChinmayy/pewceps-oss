#!/usr/bin/env bash
# Build and start. On first run, records this machine's time zone in .env.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ ! -f .env ]; then
  tz=$(readlink /etc/localtime | sed 's|.*zoneinfo/||' || true)
  echo "TZ=${tz:-UTC}" > .env
fi
docker compose up -d --build --wait --remove-orphans

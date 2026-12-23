#!/usr/bin/env bash
# Runs the tests (all of test/*.test.ts) against TEST_DATABASE_URL, or a throwaway Postgres container.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${TEST_DATABASE_URL:-}" ]; then
  name="pewceps-web-test-$$"
  docker run -d --rm --name "$name" -e POSTGRES_PASSWORD=test --tmpfs /var/lib/postgresql/data -p 127.0.0.1::5432 postgres:17-alpine > /dev/null
  trap 'docker rm -f "$name" > /dev/null' EXIT
  # -h: the temporary server used during first-time setup listens on the socket only.
  until docker exec "$name" pg_isready -h 127.0.0.1 -U postgres > /dev/null 2>&1; do sleep 0.5; done
  export TEST_DATABASE_URL="postgres://postgres:test@$(docker port "$name" 5432/tcp | head -1)/postgres"
fi
# Extra arguments go to node, e.g. the coverage flags of `npm run test:coverage`.
node --import tsx --test "$@" test/*.test.ts

#!/usr/bin/env bash
# Builds what is missing and starts CloudArc in local mode. Pass --rebuild after changing code.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -f .env ]; then set -a; . ./.env; set +a; fi

JAR=backend/local/target/cloudarc-local.jar
if [ "${1:-}" = "--rebuild" ] || [ ! -f "$JAR" ]; then
  mvn -q -f backend/pom.xml -pl local -am package -DskipTests
fi
if [ "${1:-}" = "--rebuild" ] || [ ! -f frontend/dist/index.html ]; then
  (cd frontend && npm ci && npm run build)
fi
exec java -jar "$JAR" serve

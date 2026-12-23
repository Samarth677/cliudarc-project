#!/usr/bin/env bash
# Runs the same checks as CI.
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -f backend/pom.xml verify
(cd frontend && npm ci && npm run check && npm test && npm run build)
if command -v cfn-lint >/dev/null; then cfn-lint infrastructure/template.yaml; else echo "cfn-lint is not installed, so the template was not checked."; fi

#!/usr/bin/env bash
# Measures local processing of every sample PDF and rewrites docs/benchmark/.
set -euo pipefail
cd "$(dirname "$0")/.."
mvn -q -f backend/pom.xml -pl local -am package -DskipTests
java -jar backend/local/target/cloudarc-local.jar benchmark samples docs/benchmark

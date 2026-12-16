#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ $# -eq 0 ]]; then
  set -- --archive build/distributions/projections-idea-0.7.1.zip
fi
exec python3 scripts/smoke-zip.py "$@"

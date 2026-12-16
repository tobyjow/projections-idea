#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ $# -eq 0 ]]; then
  case "$(uname -s):$(uname -m)" in
    Darwin:arm64) set -- darwin-arm64 ;;
    Darwin:x86_64) set -- darwin-amd64 ;;
    Linux:aarch64|Linux:arm64) set -- linux-arm64 ;;
    Linux:x86_64) set -- linux-amd64 ;;
    *) printf 'Specify the desktop target.\n' >&2; exit 2 ;;
  esac
fi
exec python3 scripts/smoke-zip.py "$@"

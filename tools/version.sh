#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
get() { grep -E "^$1=" release.properties | head -1 | cut -d= -f2- | tr -d '[:space:]'; }
VERSION=$(get version)
CHANNEL=$(get channel)
BUILD=$(get build)
case "$CHANNEL" in
  release) FULL="$VERSION" ;;
  alpha|beta|rc) FULL="$VERSION-$CHANNEL.${BUILD:-1}" ;;
  *) echo "channel must be alpha, beta, rc or release" >&2; exit 1 ;;
esac
case "${1:-full}" in
  full) echo "$FULL" ;;
  channel) echo "$CHANNEL" ;;
  version) echo "$VERSION" ;;
  minecraft) get minecraft ;;
  targets) echo "$(get minecraft) $(get minecraft-compat | tr ',' ' ')" | xargs ;;
esac

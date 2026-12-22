#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
ROOT=$PWD
targets=$(sed -n 's/^minecraft-compat=//p' release.properties | tr ',' ' ')

build() {
  local mc=$1 server="$ROOT/ci/server-$1" tree="$ROOT/ci/tree-$1" log="$ROOT/ci/$1.log"
  if [ ! -d "$server/versions" ]; then
    mkdir -p "$server"
    curl -fsSL -o "$server/server.jar" "https://api.purpurmc.org/v2/purpur/$mc/latest/download"
    (cd "$server" && java -Dpaperclip.patchonly=true -jar server.jar > /dev/null)
  fi
  mkdir -p "$tree/target/release"
  rsync -a --delete --exclude /target --exclude /test --exclude /ci --exclude .git --exclude /bench --exclude /dist --exclude /build ./ "$tree/"
  cp target/release/librphys.so target/release/librphys_engine.so "$tree/target/release/"
  if (cd "$tree" && SERVER="$server" SKIP_NATIVE=1 SKIP_CREATE=1 ./build.sh > "$log" 2>&1); then
    echo "$mc OK"
  else
    echo "$mc FAILED"
    grep -A3 'error:' "$log" || tail -20 "$log"
    return 1
  fi
}

pids=()
for mc in $targets; do
  build "$mc" &
  pids+=($!)
done
code=0
for p in "${pids[@]}"; do
  wait "$p" || code=1
done
exit $code

#!/usr/bin/env bash
set -euo pipefail
shopt -s nullglob
cd "$(dirname "$0")"

API="ParallaxMCAPI"
ENGINE="ParallaxMCEngine"
RENDER="ParallaxMCRender"
VERTEX="ParallaxMCVertex"
CORE="ParallaxMC"

VERSION=$(tools/version.sh)
python3 tools/check_arch.py

SERVER=${SERVER:-test/server}
CP="$(unzip -p "$SERVER/server.jar" META-INF/versions.list | awk -v s="$SERVER" '{print s"/versions/"$3}'):$(unzip -p "$SERVER/server.jar" META-INF/libraries.list | awk -v s="$SERVER" '{printf "%s/libraries/%s:", s, $3}')"

MCJAR="$(unzip -p "$SERVER/server.jar" META-INF/versions.list | awk -v s="$SERVER" '{print s"/versions/"$3}' | head -1)"
MODERN=0
if unzip -l "$MCJAR" net/minecraft/network/protocol/game/VecDelta.class >/dev/null 2>&1; then
  MODERN=1
fi
MC="$(unzip -p "$SERVER/server.jar" META-INF/versions.list | awk '{print $2}' | head -1)"

OUT=build/out
JAVAC=(javac --release 25 -encoding UTF-8 -nowarn -Xlint:none)

compile() {
  local out=$1 classpath=$2
  shift 2
  local files=()
  while IFS= read -r -d '' f; do
    if [ "$MODERN" = 0 ] && [[ "$f" == *Modern.java ]]; then
      continue
    fi
    files+=("$f")
  done < <(find "$@" -name '*.java' -print0)
  rm -rf "$out"
  mkdir -p "$out"
  "${JAVAC[@]}" -cp "$classpath" -d "$out" "${files[@]}"
}

plugin_name() {
  sed -n 's/^name: //p' "$1" | head -1
}

fill_resources() {
  local dest=$1
  shift
  for folder in "$@"; do
    if [ -d "$folder/resources" ]; then
      cp -r "$folder/resources/." "$dest/"
    fi
  done
}

natives() {
  local dest=$1 variant=$2
  if [ -n "${NATIVES_DIR:-}" ]; then
    local dir platform f name
    for dir in "$NATIVES_DIR"/*/; do
      platform=$(basename "$dir")
      mkdir -p "$dest/natives/$platform"
      for f in "$dir"*; do
        name=$(basename "$f")
        case "$variant:$name" in
          full:*rphys_engine*) ;;
          full:*) cp "$f" "$dest/natives/$platform/$name" ;;
          engine:*rphys_engine*) cp "$f" "$dest/natives/$platform/${name/rphys_engine/rphys}" ;;
        esac
      done
    done
  else
    mkdir -p "$dest/natives/linux-x86_64"
    if [ "$variant" = engine ]; then
      cp target/release/librphys_engine.so "$dest/natives/linux-x86_64/librphys.so"
    else
      cp target/release/librphys.so "$dest/natives/linux-x86_64/librphys.so"
    fi
  fi
}

pack() {
  local dest=$1 yml=$2 variant=$3
  shift 3
  local name
  name=$(basename "$dest" .jar)
  local dir="$OUT/jar-$name"
  mkdir -p "$dir"
  local part
  for part in "$@"; do
    cp -r "$OUT/$part/." "$dir/"
  done
  cp "$yml" "$dir/plugin.yml"
  if [ "$variant" != none ]; then
    natives "$dir" "$variant"
  fi
  jar cf "$dest" -C "$dir" .
}

if [ -z "${SKIP_NATIVE:-}" ]; then
  cargo build --release --quiet -p rphys -p rphys-engine
fi

rm -rf dist "$OUT"
mkdir -p dist/private dist/extensions

compile "$OUT/api" "$CP" "$API/src"
compile "$OUT/engine" "$CP:$OUT/api" "$ENGINE/src"
compile "$OUT/render" "$CP:$OUT/api:$OUT/engine" "$RENDER/src"
compile "$OUT/vertex" "$CP:$OUT/api:$OUT/engine" "$VERTEX/src"
compile "$OUT/core" "$CP:$OUT/api:$OUT/engine:$OUT/render:$OUT/vertex" "$CORE/src"
plugin_cp="$CP:$OUT/api:$OUT/engine:$OUT/render:$OUT/vertex:$OUT/core"

mkdir -p "$OUT/yml"
sed "s/@VERSION@/$VERSION/" "$CORE/plugin.yml" > "$OUT/yml/core.yml"
sed -e "s/@VERSION@/$VERSION/" -e "s/^main: .*/main: com.parallaxmc.engine.EnginePlugin/" -e "s/^description: .*/description: ParallaxMC Engine - server-side physics engine (Rapier\/Rust) for moving structures, vanilla clients/" "$CORE/plugin.yml" > "$OUT/yml/engine.yml"
sed "s/@VERSION@/$VERSION/" "$RENDER/plugin.yml" > "$OUT/yml/render.yml"
sed "s/@VERSION@/$VERSION/" "$VERTEX/plugin.yml" > "$OUT/yml/vertex.yml"

for part in api engine render vertex core; do
  mkdir -p "$OUT/res-$part"
done
fill_resources "$OUT/res-api" "$API"
fill_resources "$OUT/res-engine" "$ENGINE"
fill_resources "$OUT/res-render" "$RENDER"
fill_resources "$OUT/res-vertex" "$VERTEX"
fill_resources "$OUT/res-core" "$CORE"

pack dist/ParallaxMC.jar "$OUT/yml/core.yml" full api engine render vertex core res-api res-engine res-render res-vertex res-core
pack dist/ParallaxMC-Engine.jar "$OUT/yml/engine.yml" engine api engine res-api res-engine
pack dist/ParallaxMC-Render.jar "$OUT/yml/render.yml" none render res-render
pack dist/ParallaxMC-Vertex.jar "$OUT/yml/vertex.yml" full vertex res-vertex

jar cf dist/parallaxmc-api.jar -C "$OUT/api" com/parallaxmc/api

for ext in extensions/*/; do
  ext=${ext%/}
  [ -f "$ext/plugin.yml" ] || continue
  id=$(basename "$ext")
  name=$(plugin_name "$ext/plugin.yml")
  if [ -f "$ext/private" ]; then
    [ -n "${SKIP_CREATE:-}" ] && continue
    dest="dist/private/$name.jar"
    classpath="$plugin_cp"
  else
    dest="dist/extensions/$name.jar"
    classpath="$CP:dist/parallaxmc-api.jar"
  fi
  if [ -f "$ext/native/Cargo.toml" ] && [ -z "${SKIP_NATIVE:-}" ]; then
    (cd "$ext/native" && cargo build --release --quiet)
  fi
  classes="$OUT/ext-$id"
  compile "$classes" "$classpath" "$ext/src"
  dir="$OUT/jar-ext-$id"
  mkdir -p "$dir"
  cp -r "$classes/." "$dir/"
  fill_resources "$dir" "$ext"
  sed "s/@VERSION@/$VERSION/" "$ext/plugin.yml" > "$dir/plugin.yml"
  libs=("$ext"/native/target/release/lib*.so)
  if [ ${#libs[@]} -gt 0 ]; then
    mkdir -p "$dir/natives/linux-x86_64"
    cp "${libs[@]}" "$dir/natives/linux-x86_64/"
  fi
  jar cf "$dest" -C "$dir" .
done

rm -rf "$OUT"
for j in dist/*.jar dist/private/*.jar dist/extensions/*.jar; do
  [ -f "$j" ] || continue
  echo "$(basename "$j") $(du -h "$j" | cut -f1)"
done

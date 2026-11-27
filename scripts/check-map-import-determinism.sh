#!/usr/bin/env bash
# Require that importing one staged map twice produces byte-identical output.
#
# An unchanged scene must export the same map every time. An import that samples
# a native spawn table, or that writes a YAML map in an unspecified key order,
# would otherwise silently rewrite actors.yml, native/bindings.json and the pinned
# native/metadata.properties fingerprint between runs.
#
# Usage: scripts/check-map-import-determinism.sh [map-name] [game-dir]
#
# The map must be staged under map-sources/<map-name>/ (scene.dat plus map.yml).
# game-dir defaults to $SPIRAL_KNIGHTS_DIR or the Linux Steam library path.
# Set TORTODRONE_SKIP_BUILD=1 to reuse the current deployment JAR.
#
# The run writes into dist/ like any compileMapsFromSource and removes the
# regenerated deployment map at the end, which is what a later prepareContent
# needs before it will copy content/ back over the deployment again.
set -euo pipefail

cd "$(dirname "$0")/.."
name=${1:-ancient_generator}
game=${2:-${SPIRAL_KNIGHTS_DIR:-$HOME/.local/share/Steam/steamapps/common/Spiral Knights}}

if [ ! -f "map-sources/$name/scene.dat" ] || [ ! -f "map-sources/$name/map.yml" ]; then
    echo "FAIL: map-sources/$name needs scene.dat and map.yml" >&2
    exit 1
fi

work=$(mktemp -d "${TMPDIR:-/tmp}/tortodrone-determinism-XXXXXX")
regenerated=$(echo dist/content/maps/*/"$name")
cleanup() { rm -rf "$regenerated"; }
trap cleanup EXIT

staged() {
    # The compiled map lands under dist/content/maps/<type>/<name>.
    local found
    found=$(echo dist/content/maps/*/"$name")
    for path in $found; do
        [ -d "$path" ] || continue
        rm -rf "$work/$1"
        cp -a "$path" "$work/$1"
        return 0
    done
    echo "FAIL: $name was not compiled into dist/content/maps" >&2
    exit 1
}

build=()
if [ "${TORTODRONE_SKIP_BUILD:-0}" = "1" ]; then build=(--offline -x buildServer -x prepareContent); fi

for run in 1 2; do
    rm -rf "$regenerated"
    ./gradlew compileMapsFromSource \
        -PgameDir="$game" -Ponly="$name" -PreplaceMaps "${build[@]}" > "$work/import-$run.log" 2>&1 ||
        { echo "FAIL: import $run failed; see $work/import-$run.log" >&2; exit 1; }
    staged "run$run"
done

if diff -r "$work/run1" "$work/run2" > "$work/diff.txt" 2>&1; then
    echo "PASS: two consecutive imports of $name are byte-identical"
    exit 0
fi
echo "FAIL: two consecutive imports of $name differ:" >&2
head -40 "$work/diff.txt" >&2
echo "Full diff kept in $work/diff.txt" >&2
exit 1

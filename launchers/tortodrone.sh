#!/bin/sh
# Start Tortodrone with ZGC. Generational ZGC keeps memory-cleanup pauses below a
# millisecond, so scene ticks are not frozen mid-combat.
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
exec java -XX:+UseZGC -jar "$here/tortodrone.jar" "$@"

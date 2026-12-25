#!/usr/bin/env bash
# Isolated stock-client graphical acceptance, for AI agents and the owner.
#
# Every run creates a disposable account, server, home/prefs and temporary
# directory and launches the unmodified installed client in a window. Only the
# interactive manual scenario starts fullscreen. Nothing touches the owner's
# deployment, saves or preferences.
#
# Usage: scripts/graphical-test.sh <scenario> [scene-id] [game-dir] [output-dir] [--flags]
#
# Scenarios:
#   tutorial        fresh account: private Crash Site tutorial to Haven, reconnect
#   crash           Ready Room -> Haven -> original Crash Site 398 entry
#   ready-room      client-local Ready Room and return to Haven
#   mail-campaign   stock Ready Room mail list with a seeded campaign and direct letter
#   mail            Ready Room mail window
#   forge           Ready Room forge window
#   haven           Haven station dialogs
#   training        Advanced Training Hall movement/combat scenario
#   camp            Rescue Camp story
#   preview         seeded knight, GM preview combat to Haven
#   mission         seeded knight, native Shadow Beast start into lobby 351 with
#                   MissionPartyObject gate/floor and the o.shadow_beast mission bar
#   playability     fast single-client smoke: Haven -> /training native actors,
#                   movement, conversation, vial use, sword/gun/bomb -> /haven
#   rapid           fastest single-client combat burst: login-scene jump, seeded
#                   GM knight, every weapon family, shield/bash/dodge, sprites,
#                   armor/shield equips and a real shield bump
#   admin-tools     GM client opens the stock F3 dashboard, creates the derived
#                   Drakon, Divine sprite and spawns a supported catalogue monster
#   party-hud       the owner's client forms a party with seven headless
#                   in-process players in Haven, follows them into Training and
#                   keeps the populated party HUD on screen to watch
#   explore <id>    load a scene by native scene id, drive free stock movement
#   explore-interact <id>  same, then walk to the scene's imported native prop
#                   interaction, press interact and require the native dialog
#   explore-exit <id>  same, then walk the imported collision route from the
#                   arrival point into the scene's native exit portal and require
#                   the client to enter the destination scene
#   explore-break <id>  same, then walk to the scene's nearest breakable block,
#                   swing and require the stock client to drop it from the world
#   explore-rocket <id>  same, then stand beside the scene's nearest rocket block
#                   and require its own cycle to launch a rocket into the client
#   explore-shell <id>  same, then throw the floor's Bomb Shell and require its
#                   authored landing to spawn the shell's Bullet part
#   vortex          stock knight stages a Graviton Vortex on the training arena floor
#                   and requires native implode/explode stages plus a real monster
#                   pull on the client (no fixture shortcut)
#   gftest          fast graphical regression: disposable knight drives stations in
#                   the committed test scene and Haven, reporting per-case
#                   PASS/FAIL/SKIP to report.json (--full for every monster, attack
#                   tier, weapon charge and service; --only=<text> reruns matches)
#   party-mission   headless party knights join the real client until the party is
#                   full (--party-bots, seven by default), a further invitation must
#                   hit the admission cap, a solo start must answer with the
#                   solo-party refusal, and a private start must open the shared
#                   Shadow Beast lobby
#   party-lobby-invite  the real client opens a public Shadow Beast party alone, enters
#                   the shared lobby and fills it with a native invitation
#   manual          disposable server + fullscreen interactive client, auto-logged
#                   in; only for the owner, close the game window to end the session
#   list            print the scenarios
#
# Every client this script starts, automated or manual, runs through the owner's
# sk-nopad launch wrapper (override the path with SK_NOPAD).
#
# game-dir defaults to $SPIRAL_KNIGHTS_DIR or the Linux Steam library path.
# Extra --flags are appended to CheckCombatRendering for other checked-in modes.
# Set TORTODRONE_SKIP_BUILD=1 to reuse the current deployment JAR.
# The client window defaults to whatever the stock client opens (its own 1024x600 windowed mode).
# Set TORTODRONE_GFX_WINDOW=left|right|center|half|<w>x<h>[+<x>+<y>] to size and dock it instead,
# e.g. left for one run and right for a second on the same desktop
# (see docs/development.md, "Window size and position").
# The deployment defaults to dist/; set TORTODRONE_DEPLOYMENT to override it.
#
# Output layout (one directory per run, never reused):
#   run.log              this script plus the full fixture output
#   session/captures/    screenshots
#   session/client.log   stock client log
#   session/server.log   disposable server log
# Success prints a final line: RESULT PASS scenario=... session=...
set -euo pipefail

usage() {
    sed -n '2,30p' "$0" | sed 's/^# \{0,1\}//'
}

scenarios() {
    sed -n '/^# Scenarios:/,/^# game-dir/p' "$0" | sed 's/^# \{0,1\}//' | sed '$d'
}

root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$root"

scenario=
scene=
game=${SPIRAL_KNIGHTS_DIR:-}
out=
declare -a extra=()

for arg in "$@"; do
    case $arg in
        -h|--help)
            usage
            exit 0
            ;;
        list)
            scenarios
            exit 0
            ;;
        tutorial|crash|ready-room|mail-campaign|mail|forge|haven|training|vortex|camp|preview|mission|playability|rapid|admin-tools|gftest|party-hud|party-mission|party-lobby-invite|explore|explore-interact|explore-exit|explore-break|explore-rocket|explore-shell|manual)
            scenario=$arg
            ;;
        --*)
            extra+=("$arg")
            ;;
        *)
            if { [ "$scenario" = explore ] || [ "$scenario" = explore-interact ] || [ "$scenario" = explore-exit ] || [ "$scenario" = explore-break ] || [ "$scenario" = explore-rocket ] || [ "$scenario" = explore-shell ]; } && [ -z "$scene" ] && [[ $arg =~ ^[0-9]+$ ]]; then
                scene=$arg
            elif [ -z "$game" ]; then
                game=$arg
            elif [ -z "$out" ]; then
                out=$arg
            else
                echo "graphical-test: unexpected argument: $arg" >&2
                exit 2
            fi
            ;;
    esac
done

if [ -z "$scenario" ]; then
    scenario=tutorial
fi
declare -a scenario_flags=()
case $scenario in
    tutorial) scenario_flags=(--opening-tutorial-only) ;;
    crash) scenario_flags=(--tutorial-entry-only) ;;
    ready-room) scenario_flags=(--ready-room-only) ;;
    mail-campaign) scenario_flags=(--mail-campaign-only) ;;
    mail) scenario_flags=(--ready-room-mail-only) ;;
    forge) scenario_flags=(--ready-room-forge-only) ;;
    haven) scenario_flags=(--town-dialogs-only) ;;
    training) scenario_flags=(--training-only) ;;
    vortex) scenario_flags=(--vortex-shield-only) ;;
    camp) scenario_flags=(--camp-story-only) ;;
    preview) scenario_flags=(--tutorial-only) ;;
    mission) scenario_flags=(--mission-only) ;;
    playability) scenario_flags=(--playability-only) ;;
    rapid) scenario_flags=(--rapid-only) ;;
    admin-tools) scenario_flags=(--admin-tools-only) ;;
    gftest) scenario_flags=(--gftest-only) ;;
    party-hud) scenario_flags=(--party-hud-only --party-bots=7) ;;
    explore|explore-interact|explore-exit|explore-break|explore-rocket|explore-shell)
        if [ -z "$scene" ]; then
            echo "graphical-test: $scenario needs a numeric scene id, e.g. scripts/graphical-test.sh explore 398" >&2
            exit 2
        fi
        scenario_flags=(--explore-only "--scene=$scene")
        [ "$scenario" = explore-interact ] && scenario_flags+=(--explore-interact)
        [ "$scenario" = explore-exit ] && scenario_flags+=(--explore-exit)
        [ "$scenario" = explore-break ] && scenario_flags+=(--explore-break)
        [ "$scenario" = explore-rocket ] && scenario_flags+=(--explore-rocket)
        [ "$scenario" = explore-shell ] && scenario_flags+=(--explore-shell)
        ;;
    party-mission) scenario_flags=(--party-mission-only --party-bots=7) ;;
    party-lobby-invite) scenario_flags=(--party-mission-only --party-bots=1 --party-lobby-invite) ;;
    manual) scenario_flags=(--manual) ;;
esac

if [ -z "$game" ]; then
    game="${HOME:-/root}/.local/share/Steam/steamapps/common/Spiral Knights"
fi
if [ -z "${DISPLAY:-}" ] && [ -z "${WAYLAND_DISPLAY:-}" ]; then
    echo "graphical-test: a display is required; the fixture runs the stock client windowed" >&2
    exit 2
fi
for required in full.dat code/projectx-pcode.jar; do
    if [ ! -f "$game/$required" ]; then
        echo "graphical-test: $game/$required is missing; pass the Spiral Knights install directory" >&2
        exit 2
    fi
done
if [ -z "$out" ]; then
    out=${TMPDIR:-/tmp}/tortodrone-graphical-$scenario-$(date +%Y%m%d-%H%M%S)
fi
if [ -e "$out" ]; then
    echo "graphical-test: output directory already exists: $out" >&2
    exit 2
fi
mkdir -p "$out"
runlog="$out/run.log"
session="$out/session"

log() {
    printf '[%s] graphical-test: %s\n' "$(date -Is)" "$*" | tee -a "$runlog"
}

log "START scenario=$scenario${scene:+ scene=$scene} game=$game"
log "FLAGS ${scenario_flags[*]:-}"
log "EXTRA ${extra[*]:-}"
log "OUTPUT $out"

deployment="${TORTODRONE_DEPLOYMENT:-dist}"
if [ "${TORTODRONE_SKIP_BUILD:-0}" != 1 ]; then
    log "BUILD $deployment/tortodrone.jar"
    ./gradlew buildServer >>"$runlog" 2>&1 || {
        status=$?
        log "RESULT FAIL scenario=$scenario stage=build exit=$status"
        exit "$status"
    }
fi
if [ ! -f "$deployment/tortodrone.jar" ]; then
    log "RESULT FAIL scenario=$scenario stage=build reason=missing-jar"
    echo "graphical-test: $deployment/tortodrone.jar is missing; run ./gradlew buildServer" >&2
    exit 2
fi

# shellcheck source=scripts/postgres-fixture.sh
if ! source scripts/postgres-fixture.sh || ! tortodrone_postgres_ensure; then
    log "RESULT FAIL scenario=$scenario${scene:+ scene=$scene} stage=postgres"
    exit 2
fi
log "STORAGE ${TORTODRONE_STORAGE_URL}"

command=(java -cp "$deployment/tortodrone.jar" scripts/compat/CheckCombatRendering.java
    "$game" "$session" "${scenario_flags[@]}" "${extra[@]}")
log "COMMAND $(printf '%q ' "${command[@]}")"

set +e
"${command[@]}" 2>&1 | tee -a "$runlog"
status=${PIPESTATUS[0]}
set -e

if [ "$status" -eq 0 ]; then
    log "RESULT PASS scenario=$scenario${scene:+ scene=$scene} exit=0"
    log "ARTIFACTS run=$runlog captures=$session/captures client=$session/client.log server=$session/server.log"
    printf '\nScreenshots and logs: %s\n' "$out"
else
    log "RESULT FAIL scenario=$scenario${scene:+ scene=$scene} exit=$status"
    log "ARTIFACTS run=$runlog captures=$session/captures client=$session/client.log server=$session/server.log"
    echo "graphical-test: scenario failed (exit $status); inspect $runlog" >&2
    exit "$status"
fi

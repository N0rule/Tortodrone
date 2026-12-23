#!/usr/bin/env bash
# Sourced helper: a disposable PostgreSQL server for isolated runs.
#
# Tortodrone keeps account, world and WebUI state in PostgreSQL. Test and
# graphical runs use their own container so no owner data is touched:
#   container  tortodrone-test-postgres
#   image      postgres:17
#   port       127.0.0.1:55432
#   login      tortodrone / tortodrone, database tortodrone
#
# Each run still uses its own schema (derived from its data directory), so
# concurrent runs never share rows. Set TORTODRONE_STORAGE_URL to skip the
# container and use an existing server instead.

TORTODRONE_PG_CONTAINER=${TORTODRONE_PG_CONTAINER:-tortodrone-test-postgres}
TORTODRONE_PG_PORT=${TORTODRONE_PG_PORT:-55432}
TORTODRONE_PG_IMAGE=${TORTODRONE_PG_IMAGE:-postgres:17}

tortodrone_postgres_ensure() {
    if [ -n "${TORTODRONE_STORAGE_URL:-}" ]; then
        return 0
    fi
    if ! command -v docker >/dev/null 2>&1; then
        echo "postgres: Docker is required for an isolated PostgreSQL server; install it or set TORTODRONE_STORAGE_URL" >&2
        return 1
    fi
    if ! docker inspect -f '{{.State.Running}}' "$TORTODRONE_PG_CONTAINER" 2>/dev/null | grep -qx true; then
        if docker inspect "$TORTODRONE_PG_CONTAINER" >/dev/null 2>&1; then
            docker start "$TORTODRONE_PG_CONTAINER" >/dev/null || return 1
        else
            docker run -d --name "$TORTODRONE_PG_CONTAINER" \
                -e POSTGRES_USER=tortodrone \
                -e POSTGRES_PASSWORD=tortodrone \
                -e POSTGRES_DB=tortodrone \
                -p "127.0.0.1:$TORTODRONE_PG_PORT:5432" \
                "$TORTODRONE_PG_IMAGE" >/dev/null || return 1
        fi
    fi
    for _ in $(seq 1 240); do
        if docker exec "$TORTODRONE_PG_CONTAINER" pg_isready -U tortodrone -d tortodrone >/dev/null 2>&1; then
            export TORTODRONE_STORAGE_URL="jdbc:postgresql://127.0.0.1:$TORTODRONE_PG_PORT/tortodrone"
            export TORTODRONE_STORAGE_USERNAME=tortodrone
            export TORTODRONE_STORAGE_PASSWORD=tortodrone
            return 0
        fi
        sleep 0.5
    done
    echo "postgres: container $TORTODRONE_PG_CONTAINER did not become ready" >&2
    return 1
}

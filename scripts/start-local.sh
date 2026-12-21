#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="${URBANFIX_ENV_FILE:-$ROOT_DIR/.env}"
PROJECT="${URBANFIX_COMPOSE_PROJECT:-urbanfix-delivery}"
BUILD_IMAGES=true
LIGHTWEIGHT=false
BUILD_EXPLICIT=false

for argument in "$@"; do
    case "$argument" in
        --build) BUILD_IMAGES=true; BUILD_EXPLICIT=true ;;
        --no-build) BUILD_IMAGES=false; BUILD_EXPLICIT=true ;;
        --lite|--lightweight) LIGHTWEIGHT=true ;;
        *) echo "Usage: $0 [--build|--no-build] [--lightweight]" >&2; exit 2 ;;
    esac
done
if [[ "$LIGHTWEIGHT" == true && "$BUILD_EXPLICIT" == false ]]; then
    BUILD_IMAGES=false
fi

if [[ "$ENV_FILE" != /* ]]; then
    ENV_FILE="$ROOT_DIR/$ENV_FILE"
fi

if [[ ! -f "$ENV_FILE" ]]; then
    cp "$ROOT_DIR/.env.example" "$ENV_FILE"
    chmod 600 "$ENV_FILE"
    echo "Created $ENV_FILE with owner-only permissions. Fill in the local secrets and rerun this command." >&2
    exit 2
fi

compose=(docker compose --env-file "$ENV_FILE" -p "$PROJECT")
if [[ "$LIGHTWEIGHT" == true ]]; then
    export URBANFIX_TRACING_SAMPLING=0
    export URBANFIX_TRACING_EXPORT_ENABLED=false
    export URBANFIX_ASSETS_REPLICAS=1
    export URBANFIX_PROMETHEUS_URL=
    export URBANFIX_GRAFANA_URL=
else
    compose+=(--profile observability)
fi

if [[ "$BUILD_IMAGES" == true ]]; then
    for service in discovery gateway frontend identity assets incidents photos; do
        echo "Building $service"
        "${compose[@]}" build "$service"
    done
fi

start_service() {
    local service="$1"
    echo "Starting $service"
    if [[ "$LIGHTWEIGHT" == true && "$service" =~ ^(assets|frontend|gateway)$ ]]; then
        # Every dependent-service `up` may also reconcile Assets to the Compose
        # file's full-mode replica count, so carry the override on every call.
        "${compose[@]}" up -d --no-build --wait --wait-timeout 240 --scale assets=1 "$service"
    else
        "${compose[@]}" up -d --no-build --wait --wait-timeout 240 "$service"
    fi
}

if [[ "$LIGHTWEIGHT" == true ]]; then
    "${compose[@]}" --profile observability stop grafana prometheus zipkin
fi

start_service postgres
if [[ "$LIGHTWEIGHT" == false ]]; then start_service zipkin; fi
start_service discovery

if [[ -z "$("${compose[@]}" ps --all --quiet assets)" ]]; then
    echo "Starting first Assets replica"
    "${compose[@]}" up -d --no-build --wait --wait-timeout 240 --scale assets=1 assets
fi
start_service assets

for service in identity incidents photos frontend gateway; do
    start_service "$service"
done

if [[ "$LIGHTWEIGHT" == false ]]; then
    for service in prometheus grafana; do start_service "$service"; done
fi

echo "Checking requests through the Gateway"
if ! URBANFIX_ENV_FILE="$ENV_FILE" python3 "$ROOT_DIR/scripts/check-ready.py"; then
    echo "The containers are still running for diagnosis. Inspect them with: docker compose -p $PROJECT logs" >&2
    exit 1
fi

echo "UrbanFix is ready at http://127.0.0.1:${URBANFIX_PORT:-8080}"
if [[ "$LIGHTWEIGHT" == true ]]; then
    echo "Lightweight mode: one Assets replica, no monitoring services, tracing export disabled."
else
    echo "Prometheus: http://127.0.0.1:9090  Grafana: http://127.0.0.1:3000  Zipkin: http://127.0.0.1:9411"
fi

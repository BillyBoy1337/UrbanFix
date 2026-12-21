#!/usr/bin/env bash
set -Eeuo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ENV_FILE="${URBANFIX_ENV_FILE:-$ROOT_DIR/.env}"
PROJECT="${URBANFIX_COMPOSE_PROJECT:-urbanfix-delivery}"

if [[ "$ENV_FILE" != /* ]]; then
    ENV_FILE="$ROOT_DIR/$ENV_FILE"
fi
if [[ ! -f "$ENV_FILE" ]]; then
    echo "Local environment file not found: $ENV_FILE" >&2
    exit 2
fi

docker compose --env-file "$ENV_FILE" -p "$PROJECT" --profile observability stop
echo "UrbanFix stopped. Named database and monitoring volumes were preserved."

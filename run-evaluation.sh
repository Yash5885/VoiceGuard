#!/bin/sh
set -eu
cd "$(dirname "$0")"
case "${1:-}" in
  '') docker compose -f compose.release.yaml up --build -d app ;;
  --rebuild)
    docker compose -f compose.release.yaml build --no-cache app
    docker compose -f compose.release.yaml up --no-build -d app ;;
  *) echo 'Usage: sh run-evaluation.sh [--rebuild]' >&2; exit 2 ;;
esac
docker compose -f compose.release.yaml run --rm evaluation

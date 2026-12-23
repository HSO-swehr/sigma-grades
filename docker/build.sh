#!/usr/bin/env bash
# Baut das Image notenverwaltung-ci oder notenverwaltung-dev mit den Versionen aus versions.env.
#
#   docker/build.sh [ci|dev] [weitere Optionen für docker build]
#
# Beispiel: docker/build.sh ci --platform linux/amd64 -t notenverwaltung-ci:amd64
set -euo pipefail

target="${1:-dev}"
[ $# -gt 0 ] && shift
case "$target" in
    ci|dev) ;;
    *) echo "Aufruf: $0 [ci|dev] [Optionen für docker build]" >&2; exit 2 ;;
esac

dir="$(cd "$(dirname "$0")" && pwd)"

args=()
while IFS='=' read -r name value || [ -n "$name" ]; do
    case "$name" in ''|'#'*) continue ;; esac
    [ -n "$value" ] || { echo "$dir/versions.env: $name hat keinen Wert" >&2; exit 1; }
    args+=(--build-arg "$name=$value")
done < "$dir/versions.env"

# Eigener Name mit -t: dann bleibt notenverwaltung-$target unberührt (wichtig bei --platform).
tag=(--tag "notenverwaltung-$target")
for opt in "$@"; do
    case "$opt" in -t|--tag|--tag=*) tag=() ;; esac
done

exec docker build \
    --file "$dir/Dockerfile" \
    --target "$target" \
    ${tag[@]+"${tag[@]}"} \
    "${args[@]}" \
    "$@" \
    "$dir"

#!/usr/bin/env bash
# Builds the image notenverwaltung-ci or notenverwaltung-dev with the versions from versions.env.
#
#   docker/build.sh [ci|dev] [further options for docker build]
#
# Example: docker/build.sh ci --platform linux/amd64 -t notenverwaltung-ci:amd64
set -euo pipefail

target="${1:-dev}"
[ $# -gt 0 ] && shift
case "$target" in
    ci|dev) ;;
    *) echo "Usage: $0 [ci|dev] [options for docker build]" >&2; exit 2 ;;
esac

dir="$(cd "$(dirname "$0")" && pwd)"

args=()
while IFS='=' read -r name value || [ -n "$name" ]; do
    case "$name" in ''|'#'*) continue ;; esac
    [ -n "$value" ] || { echo "$dir/versions.env: $name has no value" >&2; exit 1; }
    args+=(--build-arg "$name=$value")
done < "$dir/versions.env"

# Custom name via -t: leave notenverwaltung-$target untouched (important with --platform).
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

#!/usr/bin/env bash
# Builds the image sigma-ci, sigma-dev or sigma (target app) with the versions from versions.env.
#
#   docker/build.sh [ci|dev|app] [further options for docker build]
#
# Example: docker/build.sh ci --platform linux/amd64 -t sigma-ci:amd64
# The target app needs the jar: run `./gradlew bootJar` before.
set -euo pipefail

target="${1:-dev}"
[ $# -gt 0 ] && shift
dir="$(cd "$(dirname "$0")" && pwd)"

args=()
case "$target" in
    ci|dev)
        name="sigma-$target"
        context="$dir"
        args+=(--file "$dir/Dockerfile" --target "$target")
        ;;
    app)
        name="sigma"
        context="$dir/.."
        # The commit comes from the jar, so the label always matches what the application shows.
        commit="$(unzip -p "$context/build/libs/sigma.jar" \
            BOOT-INF/classes/sigma/build.properties | sed -n 's/^commit=//p')"
        args+=(--file "$dir/app.Dockerfile" --build-arg "COMMIT=$commit")
        ;;
    *) echo "Usage: $0 [ci|dev|app] [options for docker build]" >&2; exit 2 ;;
esac

while IFS='=' read -r key value || [ -n "$key" ]; do
    case "$key" in ''|'#'*) continue ;; esac
    [ -n "$value" ] || { echo "$dir/versions.env: $key has no value" >&2; exit 1; }
    args+=(--build-arg "$key=$value")
done < "$dir/versions.env"

# Custom name via -t: leave the image $name untouched (important with --platform).
tag=(--tag "$name")
for opt in "$@"; do
    case "$opt" in -t|--tag|--tag=*) tag=() ;; esac
done

exec docker build ${tag[@]+"${tag[@]}"} "${args[@]}" "$@" "$context"

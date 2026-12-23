#!/usr/bin/env bash
# Runs on the host before each start of the devcontainer (initializeCommand).
# Creates missing mount sources and builds the image. See README.md.
set -euo pipefail
cd "$(dirname "$0")/.."

# Compose would create a missing source as a directory, even the file .gitconfig. So create them
# here, with the same paths that Compose derives from .devcontainer/.env and compose.yaml.
docker compose -f .devcontainer/compose.yaml config \
| awk '/^ *- type:/  { type = $3 }
       /^ *source:/  { sub(/^ *source: /, ""); source = $0 }
       /^ *target:/  { sub(/^ *target: /, ""); if (type == "bind") print source "\t" $0 }' \
| while IFS="$(printf '\t')" read -r source target; do
    [ -e "$source" ] && continue
    case "$target" in
        /home/dev/.gitconfig) mkdir -p "$(dirname "$source")" && touch "$source" ;;
        *) mkdir -p "$source" ;;
    esac
    echo "created: $source"
done

# Without network access the build fails. An existing image is sufficient then.
if ! docker/build.sh dev; then
    docker image inspect notenverwaltung-dev > /dev/null
    echo "WARNING: build failed, using the existing image notenverwaltung-dev." >&2
fi

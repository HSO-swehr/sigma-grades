#!/usr/bin/env bash
# Läuft auf dem Host vor jedem Start des Devcontainers (initializeCommand).
# Legt fehlende Quellen der Einbindungen an und baut das Image. Siehe README.md.
set -euo pipefail
cd "$(dirname "$0")/.."

# Compose würde eine fehlende Quelle als Verzeichnis anlegen, auch die Datei .gitconfig. Deshalb
# hier anlegen, mit denselben Pfaden, die Compose aus .devcontainer/.env und compose.yaml bestimmt.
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
    echo "angelegt: $source"
done

# Ohne Netz schlägt der Bau fehl. Ein vorhandenes Image genügt dann.
if ! docker/build.sh dev; then
    docker image inspect notenverwaltung-dev > /dev/null
    echo "WARNUNG: Bau fehlgeschlagen, das vorhandene Image notenverwaltung-dev wird benutzt." >&2
fi

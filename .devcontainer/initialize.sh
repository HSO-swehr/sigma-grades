#!/usr/bin/env bash
# Läuft auf dem Host vor jedem Start des Devcontainers (initializeCommand).
# Legt fest, was vom Host eingebunden wird, und baut das Image. Siehe README.md.
set -euo pipefail
cd "$(dirname "$0")/.."

# devcontainer.json kann keine Variablen mit einem Standardwert unter $HOME auswerten. Deshalb
# bindet es feste Pfade unter .devcontainer/mounts ein, und das sind Verweise auf die Quellen, die
# hier aus den Umgebungsvariablen oder den Standardwerten bestimmt werden.
mounts=.devcontainer/mounts
mkdir -p "$mounts"

link() {  # link <Name> <Art: dir|file> <Quelle>
    case "$3" in
        /*) ;;
        *) echo "$0: Quelle für $1 muss ein absoluter Pfad sein: $3" >&2; exit 1 ;;
    esac
    # Fehlende Quellen leer anlegen, sonst startet der Container nicht.
    if [ "$2" = dir ]; then
        mkdir -p "$3"
    elif [ ! -e "$3" ]; then
        mkdir -p "$(dirname "$3")" && touch "$3"
    fi
    ln -sfn "$3" "$mounts/$1"
}

link claude    dir  "${NOTEN_DEV_CLAUDE_DIR:-$HOME/.claude}"
link gitconfig file "${NOTEN_DEV_GITCONFIG:-$HOME/.gitconfig}"
link ssh       dir  "${NOTEN_DEV_SSH_DIR:-$HOME/.ssh-devcontainer}"
link gh        dir  "${NOTEN_DEV_GH_DIR:-$HOME/.config/gh-devcontainer}"

# Ohne Netz schlägt der Bau fehl. Ein vorhandenes Image genügt dann.
if ! docker/build.sh dev; then
    docker image inspect notenverwaltung-dev > /dev/null
    echo "WARNUNG: Bau fehlgeschlagen, das vorhandene Image notenverwaltung-dev wird benutzt." >&2
fi

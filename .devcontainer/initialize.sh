#!/usr/bin/env bash
# Läuft auf dem Host vor jedem Start des Devcontainers (initializeCommand).
# Legt fehlende Quellen der Einbindungen an (sonst startet der Container nicht) und baut das Image.
set -euo pipefail
cd "$(dirname "$0")/.."

mkdir -p "$HOME/.claude" "$HOME/.ssh-devcontainer" "$HOME/.config/gh-devcontainer"
[ -e "$HOME/.gitconfig" ] || touch "$HOME/.gitconfig"

# Ohne Netz schlägt der Bau fehl. Ein vorhandenes Image genügt dann.
if ! docker/build.sh dev; then
    docker image inspect notenverwaltung-dev > /dev/null
    echo "WARNUNG: Bau fehlgeschlagen, das vorhandene Image notenverwaltung-dev wird benutzt." >&2
fi

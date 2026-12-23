#!/usr/bin/env bash
# Läuft auf dem Host vor jedem Start des Devcontainers (initializeCommand).
# Legt das Verzeichnis an, aus dem der Container seine Zugangsdaten und Einstellungen bekommt, und
# baut das Image. Siehe README.md in diesem Verzeichnis.
set -euo pipefail
cd "$(dirname "$0")/.."

# Alles, was der Container vom Host sieht, liegt hier und gilt nur für dieses Projekt.
host="$HOME/.notenverwaltung-devcontainer"
mkdir -p "$host/claude" "$host/gh" "$host/git"
chmod 700 "$host"

# Globale Anweisungen für Claude Code: Kopie vom Host, bei jedem Start erneuert. Änderungen im
# Container kommen nicht zurück auf den Host.
if [ -f "$HOME/.claude/CLAUDE.md" ]; then
    cp "$HOME/.claude/CLAUDE.md" "$host/claude/CLAUDE.md"
fi

# Eigene Git-Konfiguration statt ~/.gitconfig des Hosts. Die leere Zeile `helper =` verwirft alle
# Helfer aus /etc/gitconfig, auch den, den VS Code dort einträgt und der zum Host durchreicht.
if [ ! -f "$host/git/config" ]; then
    cat > "$host/git/config" <<GITCONFIG
[user]
	name = $(git config --global user.name || echo dev)
	email = $(git config --global user.email || echo dev@localhost)
[credential]
	helper =
	helper = !gh auth git-credential
[init]
	defaultBranch = main
[pull]
	ff = only
GITCONFIG
fi

# Ohne Netz schlägt der Bau fehl. Ein vorhandenes Image genügt dann.
if ! docker/build.sh dev; then
    docker image inspect notenverwaltung-dev > /dev/null
    echo "WARNUNG: Bau fehlgeschlagen, das vorhandene Image notenverwaltung-dev wird benutzt." >&2
fi

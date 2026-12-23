# Devcontainer der Notenverwaltung

Im Container arbeiten Coding Agenten ohne Rückfragen. Er bekommt deshalb vom Host nur das
Repository und das Verzeichnis `~/.notenverwaltung-devcontainer`, das
[initialize.sh](initialize.sh) beim ersten Start anlegt:

| Verzeichnis | im Container | Inhalt |
|---|---|---|
| `claude/` | `~/.claude` | Anmeldung, Einstellungen und Notizen von Claude Code, nur für dieses Projekt. `CLAUDE.md` wird bei jedem Start vom Host kopiert |
| `gh/` | `~/.config/gh` | Token für `gh` und `git push` |
| `git/` | `~/.config/git` | Name, E-Mail, `gh` als einziger Helfer für Zugangsdaten |

`~/.ssh`, `~/.claude`, `~/.gitconfig` und `~/.config/gh` des Hosts werden nicht eingebunden.

## Einmal einrichten

1. **VS Code auf dem Host**, in den Benutzereinstellungen:
   `"dev.containers.gitCredentialHelperConfigLocation": "none"`. Sonst trägt VS Code im Container
   einen Helfer ein, der Git-Zugangsdaten aus dem Schlüsselbund des Hosts holt. Die Git-Konfiguration
   des Containers verwirft diesen Helfer zwar, er bleibt aber von Hand aufrufbar.
2. **Token für GitHub:** ein Fine-grained Token nur für `HSO-swehr/notenverwaltung` mit Contents,
   Pull Requests und Issues (lesen und schreiben) und Actions (lesen). Ohne `workflow` und ohne
   Packages: Workflows pusht der Entwickler vom Host, Images legt nur die CI ab. Im Container:
   `gh auth login --with-token`.
3. **Claude Code und Codex** im Container einmal anmelden.

## SSH

VS Code reicht den SSH-Agenten des Hosts in jeden Devcontainer, das lässt sich hier nicht
abschalten. Jeder Schlüssel, der im Agenten geladen ist, ist für Prozesse im Container benutzbar.
Deshalb:

- Für Test- und Produktiv-VM gibt es einen eigenen Schlüssel mit Passphrase, der nie per `ssh-add`
  geladen wird (`IdentitiesOnly yes` und `AddKeysToAgent no` für diese Hosts in `~/.ssh/config`),
  oder einen Hardware-Schlüssel, der jede Nutzung bestätigen lässt.
- Zugriff auf die VMs nur aus einem Terminal außerhalb des Devcontainers.

## Image

`docker/build.sh dev` baut das Image, die Versionen stehen in `docker/versions.env`. Im Container
gibt es kein `sudo`. Fehlt ein Werkzeug, kommt es ins Dockerfile.

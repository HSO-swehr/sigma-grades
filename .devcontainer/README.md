# Devcontainer der Notenverwaltung

Im Container arbeiten Coding Agenten ohne Rückfragen. Eingebunden werden vom Host
(siehe [spec/docker-plan.md](../spec/docker-plan.md), Abschnitt 3.3):

| Host (Standard) | Umgebungsvariable | im Container | Hinweis |
|---|---|---|---|
| Repository | | `/work` | |
| `~/.claude` | `NOTEN_DEV_CLAUDE_DIR` | `~/.claude` | schreibbar, mit `CLAUDE_CONFIG_DIR` liegt dort auch `.claude.json` |
| `~/.gitconfig` | `NOTEN_DEV_GITCONFIG` | `~/.gitconfig` | Datei, nur lesend |
| `~/.ssh-devcontainer` | `NOTEN_DEV_SSH_DIR` | `~/.ssh` | nur lesend |
| `~/.config/gh-devcontainer` | `NOTEN_DEV_GH_DIR` | `~/.config/gh` | schreibbar, Token für `gh` |

Jeder Entwickler kann die Quellen mit den Umgebungsvariablen auf eigene Pfade legen (absolut,
ohne `~`). [initialize.sh](initialize.sh) liest sie bei jedem Start, legt fehlende Quellen leer an
und setzt die Verweise unter `.devcontainer/mounts`, die `devcontainer.json` einbindet. Die
Variablen müssen in der Umgebung stehen, aus der VS Code startet, und wirken nach einem Rebuild
des Containers.

## Zugangsdaten

Alles, was in diesen Verzeichnissen liegt, können die Agenten im Container benutzen. Dazu reicht
VS Code von sich aus zwei Dinge hinein:

- **Git-Zugangsdaten des Hosts.** Abschalten in den Benutzereinstellungen von VS Code auf dem Host:
  `"dev.containers.gitCredentialHelperConfigLocation": "none"`.
- **Den SSH-Agenten des Hosts.** `devcontainer.json` leert nur `SSH_AUTH_SOCK`, der Socket bleibt
  unter `/tmp` erreichbar.

Deshalb:

- Für Test- und Produktiv-VM gibt es einen eigenen Schlüssel mit Passphrase, der nicht in
  `~/.ssh-devcontainer` liegt und nie per `ssh-add` geladen wird (`IdentitiesOnly yes` und
  `AddKeysToAgent no` für diese Hosts in `~/.ssh/config`), oder einen Hardware-Schlüssel, der jede
  Nutzung bestätigen lässt.
- Zugriff auf die VMs nur aus einem Terminal außerhalb des Devcontainers.
- Das Token in `gh-devcontainer` hat weder `workflow` noch `write:packages`: Workflows pusht der
  Entwickler vom Host, Images legt nur die CI ab.

## Image

`docker/build.sh dev` baut das Image, die Versionen stehen in `docker/versions.env`. Im Container
gibt es kein `sudo`. Fehlt ein Werkzeug, kommt es ins Dockerfile.

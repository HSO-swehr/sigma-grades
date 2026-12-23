# Devcontainer der Notenverwaltung

Im Container arbeiten Coding Agenten ohne Rückfragen. Eingebunden werden vom Host
(siehe [spec/docker-plan.md](../spec/docker-plan.md), Abschnitt 3.3):

| Host (Standard)             | Variable          | im Container   | Hinweis                    |
|-----------------------------|-------------------|----------------|----------------------------|
| Repository                  |                   | `/work`        |                            |
| `~/.claude`                 | `HOST_CLAUDE_DIR` | `~/.claude`    | schreibbar                 |
| `~/.gitconfig`              | `HOST_GITCONFIG`  | `~/.gitconfig` | Datei, nur lesend          |
| `~/.ssh-devcontainer`       | `HOST_SSH_DIR`    | `~/.ssh`       | nur lesend                 |
| `~/.config/gh-devcontainer` | `HOST_GH_DIR`     | `~/.config/gh` | schreibbar, Token für `gh` |

Mit `CLAUDE_CONFIG_DIR` liegt in `~/.claude` auch `.claude.json`.

Der Container ist in [compose.yaml](compose.yaml) beschrieben. Wer andere Quellen will, kopiert
[env.example](env.example) nach `.devcontainer/.env` (nicht versioniert) und trägt dort absolute
Pfade ein. Die Änderung wirkt nach einem Rebuild des Containers. Fehlende Quellen legt
[initialize.sh](initialize.sh) leer an.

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

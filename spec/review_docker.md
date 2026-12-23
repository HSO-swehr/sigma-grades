# Review: Docker-Setup und Devcontainer

> **Hinweis vom 23.12.2026:** Die Architektur ist inzwischen nach arc42 gegliedert,
> `technical_summary.md` ist darin aufgegangen. Abschnittsnummern und Links in diesem Review beziehen
> sich auf die alten Fassungen, zuletzt in Commit `0890c41` enthalten.

Stand: 23.12.2026. Geprüft wurden [docker/Dockerfile](../docker/Dockerfile),
[docker/build.sh](../docker/build.sh), [docker/versions.env](../docker/versions.env) und
[.devcontainer/devcontainer.json](../.devcontainer/devcontainer.json) gegen
[docker-plan.md](docker-plan.md) (Stufe 1) und [technical_summary.md](technical_summary.md). Das
Review lief im neuen Devcontainer selbst (arm64).

## Ergebnis

Die Images sind sauber gebaut und entsprechen dem Plan. Am Dockerfile gibt es nur Kleinigkeiten.

Das Problem liegt im Devcontainer: Er reicht deutlich mehr Zugangsdaten des Entwicklers in den
Container, als das Projekt braucht. Coding Agenten laufen dort ohne Rückfragen
(`bypassPermissions` in `.claude/settings.local.json`). Die Vorgabe "Coding Agenten haben keinen
Zugriff auf das Produktivsystem, dessen Daten und Zugangsdaten" ist damit nicht haltbar, sobald es
Zugangsdaten für die VMs gibt. Daraus ergeben sich ein must-change und drei should-change.

Kennzeichnung wie in [review_spec.md](review_spec.md).

| Nr. | Stufe | Thema |
|---|---|---|
| D1 | must-change | SSH-Agent und Git-Zugangsdaten des Hosts sind im Container nutzbar |
| D2 | should-change | `~/.ssh-devcontainer` enthält alle Schlüssel und wird nicht gebraucht |
| D3 | should-change | `~/.claude` des Hosts ist schreibbar eingebunden |
| D4 | should-change | Das Token für `gh` gilt für alle Repositories des Entwicklers |
| D5 | should-change | Keine `.gitignore`, verwaiste `.mcp.json` |
| D6–D14 | nice-to-have | Kleinigkeiten an Image, Skript und Devcontainer |

## Was geprüft wurde

| Prüfung | Ergebnis |
|---|---|
| Benutzer im Container | `dev`, UID 1000, kein `sudo` |
| `java -version` | Temurin 25.0.5.1 |
| `initdb`, `pg_ctl start`, `psql`, `pg_ctl stop` in `/tmp` | gelingt, Postgres 18.7 |
| Chromium unter `/opt/playwright` | vorhanden (Chromium und Headless Shell, Build 1260) |
| `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD`, `DISABLE_AUTOUPDATER` | gesetzt |
| `claude`, `codex`, `gh`, `git`, `node` | laufen, Versionen wie in `versions.env` |
| `/dev/shm` | 1 GB |
| `/work`, `~/.gradle` | für `dev` schreibbar |
| Einbindungen | wie in `devcontainer.json`, `~/.ssh` und `~/.gitconfig` nur lesend |

Nicht geprüft: der Bau selbst (im Container gibt es kein Docker), das Ziel für amd64 und ein
Screenshot mit Chromium. Das steht im Bericht zur Abnahme von Stufe 1.

## must-change

### D1: SSH-Agent und Git-Zugangsdaten des Hosts sind im Container nutzbar

VS Code reicht beim Start eines Devcontainers von sich aus zwei Dinge hinein, die in
`devcontainer.json` nicht stehen:

- **Den SSH-Agenten des Hosts.** Im Container ist `SSH_AUTH_SOCK` gesetzt, und `ssh-add -l` zeigt
  zwei Schlüssel des Entwicklers, darunter den Hauptschlüssel. Jeder Prozess im Container kann sich
  damit auf allen Rechnern anmelden, die diese Schlüssel akzeptieren. Die eingebundene
  `~/.ssh/config` nennt die Rechner gleich mit, darunter Server mit root-Zugang und Rechner der
  Hochschule. Die Passphrase des Schlüssels schützt hier nicht, weil der Agent ihn schon entsperrt
  hat.
- **Die Git-Zugangsdaten des Hosts.** `/etc/gitconfig` im Container enthält einen
  `credential.helper`, der Anfragen an den Host weiterleitet. `git push` über HTTPS läuft also mit
  den Zugangsdaten aus dem Schlüsselbund des Mac, nicht mit dem Token aus `gh-devcontainer`.

Folge für das Projekt: Sobald der Entwickler mit einem dieser Schlüssel auf die Produktiv-VM kommt,
kommt jeder Coding Agent im Container auch dorthin. Schon heute gilt das für alle anderen Rechner,
die die Schlüssel akzeptieren. Die Trennung über `~/.ssh-devcontainer` und `gh-devcontainer` wirkt
dadurch nicht.

Vorschlag:

- Git-Zugangsdaten: in den VS-Code-Einstellungen des Hosts
  `"dev.containers.gitCredentialHelperConfigLocation": "none"`. Der Container nutzt dann nur noch
  das Token aus `gh-devcontainer` (`gh auth setup-git`, siehe D4 und D9).
- SSH-Agent: Eine Einstellung zum Abschalten kenne ich nicht (aus dem Gedächtnis, nicht
  nachgeschlagen). `"remoteEnv": { "SSH_AUTH_SOCK": "" }` in `devcontainer.json` nimmt nur die
  Variable weg, der Socket liegt weiter unter `/tmp`. Verlässlich ist nur, dass der Schlüssel für
  die VMs nie in diesem Agenten liegt:
  - ein eigener Schlüssel nur für Test- und Produktiv-VM, mit Passphrase,
  - der nicht per `ssh-add` geladen wird (in `~/.ssh/config` für diese Hosts `IdentitiesOnly yes`
    und `AddKeysToAgent no`), oder ein Hardware-Schlüssel, der jede Nutzung bestätigen lässt.
- In die Betriebsanleitung: Zugriff auf die VMs nur von einem Terminal außerhalb des Devcontainers
  und nur mit diesem Schlüssel.

## should-change

### D2: `~/.ssh-devcontainer` enthält alle Schlüssel und wird nicht gebraucht

Das Verzeichnis ist dem Inhalt nach eine Kopie des ganzen `~/.ssh`: Hauptschlüssel, ein
GitHub-Schlüssel ohne Passphrase, `config` mit allen Hosts, `known_hosts` mit 381 Einträgen. Der
GitHub-Schlüssel ohne Passphrase gibt jedem Prozess im Container Schreibzugriff auf alle
Repositories des Kontos.

Das Projekt braucht davon nichts: `origin` ist eine HTTPS-Adresse, und auf die VMs sollen Agenten
gerade nicht kommen.

Vorschlag: Die Einbindung von `~/.ssh` aus `devcontainer.json` entfernen. Falls SSH zu GitHub
gewünscht ist: ein eigenes Verzeichnis nur für dieses Projekt mit einem Deploy Key für dieses eine
Repository.

### D3: `~/.claude` des Hosts ist schreibbar eingebunden

Im Container liegt damit die gesamte Claude-Konfiguration des Hosts: `settings.json`, `CLAUDE.md`,
Skills, Plugins, Anmeldedaten, Verlauf und Notizen aller Projekte.

- **Weg aus dem Container heraus:** Ein Agent im Container kann in `~/.claude/settings.json` einen
  Hook eintragen oder einen Skill ändern. Der läuft beim nächsten Start von Claude Code auf dem
  Host, mit allen Rechten des Entwicklers. Laut docker-plan.md arbeitet auf dem Host ein Agent mit
  Zugriff auf `docker`.
- **Fremde Daten:** Verlauf und Notizen aller anderen Projekte sind lesbar.

Vorschlag: ein eigenes Verzeichnis für Devcontainer einbinden, etwa `~/.claude-devcontainer`, wie
es für `ssh` und `gh` schon gedacht ist. Was der Entwickler aus der Host-Konfiguration braucht
(`CLAUDE.md`, Notizen zu diesem Projekt), wird einzeln und nur lesend eingebunden oder kopiert.
Die Anmeldung muss dann einmal im Container wiederholt werden.

Das ist eine Abwägung: Der gemeinsame Ordner ist bequem und in den anderen Projekten des
Entwicklers offenbar üblich. Für ein System mit Prüfungsnoten halte ich die Trennung für
angemessen.

### D4: Das Token für `gh` gilt für alle Repositories des Entwicklers

`gh auth status` zeigt ein Token des persönlichen Kontos mit den Rechten `repo`, `gist` und
`read:org`. `repo` heißt: lesen und schreiben in allen privaten Repositories des Kontos,
Einstellungen und Secrets eingeschlossen. Das Verzeichnis `gh-devcontainer` ist schreibbar
eingebunden.

Vorschlag: ein Fine-grained Token nur für `HSO-swehr/notenverwaltung` mit Contents, Pull Requests
und Issues (lesen und schreiben) und Actions (lesen).

Zwei Dinge sind schon jetzt gut und sollten so bleiben:

- Das Token hat kein `write:packages`. Aus dem Container kann niemand ein Image in die Registry
  legen, wie es der Plan verlangt.
- Das Token hat kein `workflow`. Agenten können damit keine Dateien unter `.github/workflows`
  ändern. Für N2 heißt das: Den Workflow muss der Entwickler selbst pushen. Solange D1 offen ist,
  gilt diese Sperre für `git push` nicht, weil dort die Zugangsdaten des Hosts greifen.

### D5: Keine `.gitignore`, verwaiste `.mcp.json`

- `.claude/` (mit `settings.local.json` und `prompts.txt`, dem Protokoll aller Eingaben) und
  `.mcp.json` sind nicht versioniert, aber auch nicht ausgeschlossen. Ein `git add -A` eines
  Agenten nimmt sie mit. Eine `.gitignore` sollte `.claude/settings.local.json` und
  `.claude/prompts.txt` ausschließen, später kommen `build/` und `.gradle/` dazu.
- `.mcp.json` stammt aus dem alten allgemeinen Image und startet `uvx lean-lsp-mcp`. Im neuen Image
  gibt es `uvx` nicht, jede Sitzung meldet deshalb einen fehlgeschlagenen MCP-Server. Die Datei
  gehört gelöscht.

## nice-to-have

- **D6: Start ohne Netz.** `initializeCommand` baut bei jedem Start. Die Zeilen `ADD https://...`
  prüft Docker dabei jedes Mal gegen Maven Central. Ohne Netz schlägt der Bau vermutlich fehl, und
  der Container öffnet sich nicht, obwohl das Image vorhanden ist (nicht getestet). Abhilfe:
  `docker/build.sh dev || docker image inspect notenverwaltung-dev > /dev/null`.
- **D7: Nur die Headless Shell installieren.** Unter `/opt/playwright` liegen Chromium (417 MB) und
  die Headless Shell (288 MB). Tests ohne Fenster brauchen nur die zweite. `install --only-shell
  chromium` spart die 417 MB in `ci`, also auch bei jedem Laden in GitHub Actions. Voraussetzung:
  Kein Test startet Chromium mit Fenster, und die Java-Bibliothek unterstützt die Option in dieser
  Version (bitte prüfen).
- **D8: Fehlende Verzeichnisse auf dem Host.** Fehlt eine der eingebundenen Quellen
  (`~/.config/gh-devcontainer`, `~/.gitconfig`), startet der Container nicht. Für einen zweiten
  Rechner oder die Campus IT gehört das in die Anleitung, oder `initializeCommand` legt sie an.
- **D9: `~/.gitconfig` vom Mac.** Die Datei verweist auf Pfade unter `/Users/...`
  (`core.hooksPath`, `core.excludesFile`) und auf Programme des Mac. Git läuft trotzdem, aber:
  Globale Hooks des Hosts laufen im Container nicht, und weil `core.hooksPath` gesetzt ist, auch
  keine Hooks aus dem Repository. Außerdem ist die Datei nur lesbar, `gh auth setup-git` kann sich
  dort nicht eintragen. Einfacher ist eine kleine eigene Datei mit Name, E-Mail und
  `credential.helper` für `gh`.
- **D10: Werkzeuge, die Agenten oft nutzen.** Es fehlen `jq`, `unzip`, `zip`, `file` und `make`.
  Ohne `sudo` lässt sich nichts nachinstallieren. Das ist als Schutz richtig, deshalb gehören
  `jq` und `unzip` gleich ins Ziel `dev`.
- **D11: Erweiterungen.** `fwcd.kotlin` ist die alte Kotlin-Erweiterung aus der Community. Soweit
  ich weiß, wird sie nicht mehr gepflegt, und JetBrains bietet eine eigene an (aus dem Gedächtnis,
  bitte prüfen). `ms-azuretools.vscode-docker` nützt ohne Docker im Container nur für die Syntax.
  Die Erweiterung von Claude Code bringt ihr eigenes Programm mit und aktualisiert sich selbst, die
  Version in `versions.env` gilt nur für `claude` im Terminal.
- **D12: `build.sh` und leere Versionen.** Endet `versions.env` ohne Zeilenumbruch, übergeht die
  Schleife die letzte Zeile. Ein leeres `CODEX_VERSION` oder `CLAUDE_CODE_VERSION` installiert dann
  still die neueste Version. Abhilfe: `while ... || [ -n "$name" ]` und im Dockerfile
  `"${CODEX_VERSION:?}"`.
- **D13: Kommentare, die mehr versprechen.** "Offizielles Archiv mit geprüfter Prüfsumme" bei Node:
  Die Prüfsumme kommt vom selben Server wie das Archiv, das schützt vor Übertragungsfehlern, nicht
  vor einem manipulierten Server. Entweder die Prüfsumme in `versions.env` festschreiben oder den
  Kommentar anpassen. `consistency=cached` in `workspaceMount` hat keine Wirkung mehr.
- **D14: Für N1 vormerken.**
  - Das Datenverzeichnis von Postgres in den Tests gehört nach `/tmp`, nicht unter `/work`. `/work`
    ist vom Mac eingebunden, dort sind viele kleine Dateien langsam, und `initdb` kann an den
    Dateirechten scheitern.
  - `initdb` nimmt ohne Angabe die Sortierung `en_US.UTF-8` aus der C-Bibliothek. Namen mit
    Umlauten sortiert das brauchbar (getestet). Das Image `postgres:18` auf den VMs beruht aber auf
    Debian mit einer anderen Version dieser Bibliothek. Damit Tests und Produktion gleich
    sortieren, sollten beide die Sortierung ausdrücklich festlegen, am besten über ICU.
  - Der Container läuft in UTC. Die Anwendung muss "heute" und angezeigte Zeiten ausdrücklich in
    Europe/Berlin rechnen und darf sich nicht auf die Zeitzone des Rechners verlassen.
  - Basis-Images sind per Digest festgeschrieben. Sicherheitsupdates kommen deshalb nur, wenn
    jemand den Digest anhebt. Für `ci` und `dev` ist das unkritisch. Für das Image der Anwendung
    (Stufe 2) braucht es einen festen Anlass, etwa bei jedem Update der Produktion.

# Plan: Docker-Images und Container der Notenverwaltung

Stand: 22.12.2026. Dieser Plan ist ein Auftrag an einen Coding Agenten, der **auf dem Host** arbeitet
(außerhalb des Devcontainers, mit `docker`). Im Devcontainer gibt es kein Docker.

Hintergrund steht in [technical_summary.md](technical_summary.md) (Abschnitte Entwicklung und
Betrieb), [architecture.md](architecture.md) (Abschnitt 11) und [user-stories.md](user-stories.md)
(N1, N2, N23, N24). Bei Widersprüchen gelten diese Dokumente; den Widerspruch bitte melden.

## 1. Ausgangslage

- Das Repository enthält bisher nur `spec/`. Die Anwendung (Kotlin, Spring Boot, Gradle) entsteht erst
  mit N1. Der Devcontainer muss vorher fertig sein, denn N1 verlangt: "Im neu gebauten Devcontainer
  läuft `./gradlew check` ohne weitere Einrichtung durch."
- `.devcontainer/devcontainer.json` verweist zurzeit auf ein allgemeines Image des Entwicklers
  (`skogsbaer-devimage`). Es wird durch einen eigenen Devcontainer nur für dieses Projekt ersetzt.
- Entwicklungsrechner: Mac mit arm64. CI (GitHub Actions) und beide VMs: x86.
- Tests starten Postgres selbst (`initdb`, `pg_ctl`), ohne Docker. Postgres muss deshalb im Image für
  Entwicklung und CI installiert sein.

## 2. Images und wie sie aufeinander aufbauen

```
eclipse-temurin:<JAVA>-jdk-noble
└── notenverwaltung-ci      JDK, Postgres-Programme, Chromium für Playwright, Benutzer dev
    └── notenverwaltung-dev   git, gh, Node, Claude Code, Codex, Shell-Komfort

eclipse-temurin:<JAVA>-jre-noble
└── notenverwaltung         die Anwendung mit Wartungsbefehlen (CI baut es pro Commit)

postgres:<PG>               unverändert als Datenbank auf den VMs
└── notenverwaltung-backup    zusätzlich age und das Backup-Skript (erst mit N24)

caddy:2                     unverändert als Webserver, Konfiguration wird eingebunden
```

Begründung:

- **`dev` baut auf `ci` auf.** Was `./gradlew check` braucht, steht genau einmal, und lokal läuft
  dieselbe Umgebung wie in der CI. Auf dem Entwicklungsrechner kommen für `dev` nur die Schichten mit
  den Werkzeugen dazu.
- **Die Anwendung baut nicht auf `ci` auf.** Sie braucht weder JDK noch Postgres noch Browser. Beide
  Temurin-Images beruhen auf demselben Ubuntu 24.04.
- **Das Backup baut auf `postgres` auf.** `pg_dump` hat damit sicher dieselbe Version wie der Server,
  und auf der VM liegen alle Schichten schon vor.
- Für Postgres und Webserver gibt es keine eigenen Images. Konfiguration kommt über eingebundene
  Dateien und Umgebungsvariablen.

### Versionen

Alle Versionen stehen in einer Datei `docker/versions.env`. Dockerfiles bekommen sie als `ARG`,
`compose.yaml` und später Gradle lesen dieselbe Datei.

| Variable | Wert | Hinweis |
|---|---|---|
| `JAVA_VERSION` | 25 | aktuelle LTS (Temurin 25.0.5, Updates bis 2033). Unterstützt von Spring Boot 4.2, Gradle ab 9.1 und Kotlin 2.5. Java 27 ist keine LTS |
| `POSTGRES_MAJOR` | 18 | in `ci` und auf den VMs dieselbe Hauptversion. 18.7, Updates bis November 2030. Postgres 19 gibt es erst seit dem 19.11.2026 als 19.0, das ist für den Produktivstart am 20.01.2027 zu frisch |
| `PLAYWRIGHT_VERSION` | neueste stabile | muss zur Playwright-Bibliothek in Gradle passen, siehe 3.1 |

Geprüft am 22.12.2026. Basis-Images werden mit Tag und Digest festgeschrieben.

## 3. Stufe 1: `ci` und `dev` (jetzt umsetzen)

Ein `docker/Dockerfile` mit zwei Zielen (`--target ci`, `--target dev`) und ein Skript
`docker/build.sh [ci|dev]`, das `versions.env` liest und baut. `.dockerignore` hält den Build-Kontext
klein (Kontext ist nur `docker/`).

### 3.1 Ziel `ci`

Reihenfolge der Schichten von selten zu häufig geändert:

1. **Postgres** aus dem PGDG-Repository (`postgresql-<PG>`), ohne dass bei der Installation ein
   Cluster entsteht (`create_main_cluster = false` in `/etc/postgresql-common/createcluster.conf`
   vor der Installation). `/usr/lib/postgresql/<PG>/bin` kommt in den `PATH`. Es läuft kein Dienst.
2. **Benutzer `dev`** mit UID 1000 und Home `/home/dev`, als `USER` gesetzt. Ohne ihn geht es nicht:
   `initdb` verweigert root und braucht einen Eintrag in `/etc/passwd`, Chromium läuft als root nur
   ohne Sandbox, und Claude Code verweigert als root den Modus ohne Rückfragen.
3. **Systembibliotheken für Chromium**, dann **Chromium** selbst nach `/opt/playwright`
   (`PLAYWRIGHT_BROWSERS_PATH`), installiert mit der CLI der Java-Bibliothek von Playwright in genau
   `PLAYWRIGHT_VERSION` (`com.microsoft.playwright.CLI install chromium`, die Jars dafür aus Maven
   Central). Nur Chromium, kein Firefox und kein WebKit.
   `PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1` ist gesetzt: Passt die Bibliothek in Gradle nicht zur Version
   im Image, schlägt der Test sofort fehl, statt still einen zweiten Browser zu laden.

Nicht ins Image gehören: Gradle selbst (kommt über den Wrapper), Abhängigkeiten des Projekts,
Zugangsdaten.

### 3.2 Ziel `dev`

`FROM ci`, dazu: git, gh, openssh-client, curl, less, ripgrep, fish, Node (nur für die Agenten),
Claude Code und Codex CLI (für den Review durch einen zweiten Agenten). Die Agenten stehen in der
letzten Schicht, weil sie sich am häufigsten ändern.

### 3.3 `.devcontainer/devcontainer.json`

- `"image": "notenverwaltung-dev"` und `"initializeCommand": "docker/build.sh dev"`. So gibt es nur
  einen Weg, das Image zu bauen, und VS Code baut es bei Bedarf selbst.
- `workspaceFolder` bleibt `/work` (die Notizen von Claude Code hängen an diesem Pfad),
  `remoteUser` ist `dev`.
- Einbindungen vom Host: `~/.claude` → `/home/dev/.claude`, `~/.ssh-devcontainer` →
  `/home/dev/.ssh` (nur lesend), `~/.config/gh-devcontainer` → `/home/dev/.config/gh`. Mehr nicht.
- Ein benanntes Volume für `/home/dev/.gradle`, damit ein neu gebauter Container nicht alles neu
  lädt. Das Verzeichnis muss im Image existieren und `dev` gehören.
- `runArgs`: `--init`, `--shm-size=1g` (Chromium).
- `containerEnv` aus der bisherigen Datei übernehmen. Erweiterungen: nur Claude Code, Kotlin, Java,
  Gradle, YAML, Docker.
- Die bisherige Datei wird ersetzt. **Den laufenden Devcontainer nicht neu bauen oder stoppen**, das
  macht der Entwickler selbst.

### 3.4 Abnahme Stufe 1

Alle Befehle laufen als `dev` in einem frischen Container, ohne Netz, wo es nicht nötig ist:

- `docker/build.sh dev` läuft auf arm64 durch. Ein zweiter Aufruf ohne Änderung dauert Sekunden.
- `docker build --platform linux/amd64 --target ci` läuft durch (emuliert, langsam, einmal genügt).
- `java -version` zeigt `JAVA_VERSION`, `postgres --version` zeigt `POSTGRES_MAJOR`.
- `initdb` in ein temporäres Verzeichnis, `pg_ctl start`, `psql -c 'select version()'`,
  `pg_ctl stop` gelingen.
- Die Playwright-CLI erzeugt mit Chromium einen Screenshot von `about:blank`, ohne etwas
  herunterzuladen (`--network none`).
- `claude --version`, `codex --version`, `gh --version`, `git --version` laufen in `dev`.
- `/work` eingebunden: `dev` kann dort Dateien anlegen.
- Bericht: Größe von `ci` und `dev` und die größten Schichten (`docker history`).

## 4. Stufe 2: Image der Anwendung und CI (mit N1 und N2)

Erst prüfbar, wenn das Projektgerüst existiert. Der Aufbau steht aber fest:

- **`docker/app.Dockerfile`** baut nichts selbst. `./gradlew check bootJar` läuft vorher im
  `ci`-Image, das Dockerfile kopiert nur das Ergebnis. So wird nicht zweimal gebaut.
- Das Jar wird mit den Schichten von Spring Boot zerlegt (`java -Djarmode=tools extract --layers`)
  und in dieser Reihenfolge kopiert: Abhängigkeiten, Spring-Boot-Loader, Snapshot-Abhängigkeiten,
  Anwendung. **Das ist die wichtigste Ersparnis:** Jeder Commit erzeugt ein Image, aber nur die
  letzte Schicht mit wenigen MB ist neu. Die Test-VM lädt alle 15 Minuten nur diese.
- Läuft als eigener Benutzer ohne root, Dateisystem nur lesbar, Commit als `ARG` und Label.
- Dasselbe Image führt die Wartungsbefehle aus (Migration, Neuberechnung, Vergleich, ...), gewählt
  über das Argument beim Start.
- Name: `ghcr.io/hso-swehr/notenverwaltung:<commit>`, nur `linux/amd64`.

**Ablauf in GitHub Actions:**

1. Tag für `ci` ist ein Hash über `docker/Dockerfile` und `docker/versions.env`. Gibt es
   `ghcr.io/hso-swehr/notenverwaltung-ci:<hash>` schon, wird es geladen, sonst gebaut und abgelegt.
   Im Normalfall wird also nichts gebaut.
2. `./gradlew check bootJar` läuft per `docker run` in diesem Image, nicht als `container:`-Job.
   Derselbe Aufruf funktioniert damit auch lokal. Vorher gehört der Arbeitsbereich per `chown` der
   UID 1000, danach wieder dem Runner. Der Gradle-Cache wird eingebunden und mit `actions/cache`
   aufbewahrt. `--shm-size=1g` wie im Devcontainer.
3. Nur auf `main` und nur nach Erfolg: Image der Anwendung bauen und ablegen.

Abgelegt wird ausschließlich aus der CI mit deren `GITHUB_TOKEN`. Lokal wird nichts in die Registry
geschoben.

## 5. Stufe 3: Container auf den VMs (mit N2, N23, N24)

Ein `deploy/compose.yaml` für Testsystem und Produktion. Sie unterscheiden sich nur durch eine
`.env`-Datei auf der VM, die nicht im Repository liegt.

| Dienst | Image | Erreichbar | Hinweis |
|---|---|---|---|
| `web` | `caddy:2` | 443 von außen | HTTPS, Wartungsseite, einziger Dienst mit veröffentlichtem Port |
| `app` | `notenverwaltung:<commit>` | nur intern | Datenbankbenutzer der Anwendung |
| `db` | `postgres:<PG>` | nur intern | Daten in einem benannten Volume |
| `wartung` | `notenverwaltung:<commit>` | nicht | läuft nur auf Aufruf (`docker compose run --rm`), Datenbankbenutzer für Migrationen, den `app` nicht kennt |
| `backup` | `notenverwaltung-backup` | nicht | erst mit N24 |

- Die Skripte für Deployment und Update liegen in `deploy/` und sind für beide Systeme dieselben.
- Auf der VM bleiben nur die letzten Images liegen, ältere räumt das Deployment-Skript ab. Das
  Image der vorigen Version bleibt für die Rückkehr erhalten.
- Bis die Test-VM bereitsteht, muss alles auf einem anderen x86-Rechner mit Docker laufen.

## 6. Regeln für die Umsetzung

- Jetzt wird nur Stufe 1 umgesetzt und abgenommen. Stufe 2 und 3 folgen mit den genannten Stories.
- Keine Zugangsdaten in Images, Dockerfiles oder im Repository.
- Direkt auf `main` committen, keine Branches, nicht pushen.
- Die Dokumente in `spec/` werden nicht geändert. Abweichungen vom Plan kommen in den Bericht.
- Am Ende ein kurzer Bericht: was gebaut wurde, Ergebnis jeder Abnahmeprüfung mit Ausgabe, Größen,
  Abweichungen und offene Fragen.

## 7. Festlegungen (vom Entwickler bestätigt am 22.12.2026)

- Java 25 und Postgres 18.
- Caddy als Webserver.
- Der Devcontainer läuft als `dev`, nicht als root.
- Codex ist im Devcontainer installiert.
- Nur Chromium für die UI-Tests.

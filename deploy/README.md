# Test system

These files run sigma on a VM with Docker: [compose.yaml](compose.yaml) defines the containers, the
scripts deploy new versions. They are part of the image of the application under `/app/deploy`, so
they always match the version, and the VM needs no checkout of the repository.

## Requirements

- Linux on x86 with Docker and Docker Compose 2.24 or later, and `flock` (package `util-linux`)
- systemd for the timer. Without it, new versions are deployed by hand
- Port 443 is free, or another port is set with `SIGMA_PORT` (see [Settings](#settings))
- Outgoing access to `ghcr.io` and Docker Hub (images of Postgres and Caddy)

## Setup

Run as root. `/opt/sigma` is an example, the path must not contain spaces. The image
is available once you push the main and the build action has finished.

```
docker pull ghcr.io/hso-swehr/sigma:main
docker create --name sigma-setup ghcr.io/hso-swehr/sigma:main
docker cp sigma-setup:/app/deploy /opt/sigma
docker rm sigma-setup
/opt/sigma/setup
```

`setup` asks for the host name, creates `settings.env` with random passwords, installs the timer and
deploys the newest version. With `--no-timer` it installs no timer.

It can be repeated: existing settings are kept and only missing ones are added. Run it again if

- `/deployment` says that a setting is missing,
- the commit message of a version says so, for example because the timer has changed,
- you have changed `settings.env`. This restarts the application.

## Everyday use

- **New version:** push to `main`, nothing else. The timer looks for a new image every 15 minutes.
  `/opt/sigma/update` does the same immediately.
- **Result:** the page `/deployment` shows version, time and result of the last deployment. If a
  deployment fails after the application was stopped, every URL shows this page. The next run tries
  again. There is no automatic return to the previous version.
- **Reason of a failure:** `journalctl -u sigma-update`, or the output of `update`
- **Logs of the containers:** `docker compose -p sigma logs`
- **Reset the test data:** `/opt/sigma/reset-test-data` deletes **all** data, runs the migrations
  again and loads the invented people from
  [testdaten.csv](../src/main/resources/sigma/testdaten.csv). The version stays the same. A
  deployment never loads test data, so run this once after the setup.
- **Add or update people:** put a CSV file in the format of
  [user story U3](../spec/user-stories.md#u3-benutzerdatenbank-aus-datei-füllen) at the path of the
  setting `SIGMA_BENUTZERDATENBANK_FILE` and run `/opt/sigma/update-benutzerdatenbank`. The
  application keeps running.
  - People who are missing in the file stay unchanged.
  - After success, the file is deleted. If there is an error, nothing changes, the file stays and
    the output lists all errors with their line numbers.

## Settings

`settings.env` contains one `NAME=value` per line, without quotes. It is never overwritten.

- **`SIGMA_HOST`:** host name under which browsers reach the VM
- **`SIGMA_DB_ADMIN_PASSWORD`, `SIGMA_DB_MIGRATION_PASSWORD`, `SIGMA_DB_APP_PASSWORD`:** passwords
  of the database users. Every deployment sets them in the database. To renew one, delete its line
  and run `setup`
- **`SIGMA_TLS`** (optional): certificate and key. Put both files into `certs/` and enter
  `SIGMA_TLS=/certs/FILE.pem /certs/KEY.pem`. Without this setting, Caddy creates a certificate of
  its own, and browsers show a warning
- **`SIGMA_PORT`** (optional): port under which browsers reach the VM, 443 by default. To use
  another one from the start, create `settings.env` with this line before the first run of `setup`
- **`SIGMA_BENUTZERDATENBANK_FILE`** (optional): absolute path of the CSV file for
  `update-benutzerdatenbank`. Only this script reads it, so `setup` is not necessary afterwards
- **`SIGMA_IMAGE`** (optional): a different image, only used by `tools/smoke-test`

## Repair

If a faulty version breaks `update` itself, fetch the scripts again. Settings and data are kept.

```
docker pull ghcr.io/hso-swehr/sigma:main
docker create --name sigma-setup ghcr.io/hso-swehr/sigma:main
docker cp sigma-setup:/app/deploy/. /opt/sigma
docker rm sigma-setup
/opt/sigma/setup
```

# Production

Only the test system can be set up so far. Production needs more steps, for example a maintenance
page and a backup, which follow with user story U23.

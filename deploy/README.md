# Docker Setup for the test system

These files run sigma on a VM with Docker: [compose.yaml](compose.yaml) defines the containers, the
scripts deploy new versions. The VM needs a checkout of this repository, at any place. The image of
the application comes from Docker Hub (`skogsbaer/sigma`).

1. Build the image: `deploy/publish-image`
2. On the VM, in the checkout: `deploy/update`

**Note:** `deploy/update` runs the latest image from docker hub, not the version of the checkout.
The checkout is only needed for the contents of the `deploy` directory.

## Publish a version

`deploy/publish-image` builds the last commit and publishes it as the newest version. Uncommitted
changes are not included. The script needs Docker and does not run in the devcontainer. Run 
`docker login` once before.

## Update the test system

```
deploy/update
deploy/update --reset-test-data
```

Both download the latest image and start it, also if it is already running. The first one keeps the
data. The second one deletes **all** data and loads the invented people from
[test_users.csv](../src/main/resources/sigma/test_users.csv) and the Prüfungsblöcke from
[test_pruefungsbloecke.csv](../src/main/resources/sigma/test_pruefungsbloecke.csv). It refuses if
the login or the marking of the database is not the one for tests.

`update` does not change the checkout. If a version changes `deploy/` or `docker/versions.env`, run
`git pull` before and look at what has changed in them: these files control Docker on the VM
([ADR 14](../spec/ADR/0014-ein-image-fuer-test-und-produktion.md)).

After a failure, the output names the failed step. Correct the cause and run the same command again.
There is no automatic return to the previous version.

## Requirements

- Linux on x86 with `git`
- A user with access to Docker, for example root. Always use the same one, because `settings.env`
  and `state/` belong to whoever ran `setup` first. Nobody with fewer rights may be able to change
  the checkout
- Docker 28.0 or later: older versions cannot create networks from which the VM is unreachable
  (`gateway_mode_ipv4: isolated` in [compose.yaml](compose.yaml))
- Docker Compose 2.24 or later
- 900 MB of memory, that is the sum of the limits in [compose.yaml](compose.yaml). While
  `update-benutzerdatenbank` runs, up to 512 MB more
- 1.6 GB of disk space for the access log, besides the images and the database
- Port 443 is free, or another port is set with `SIGMA_PORT` (see [Settings](#settings))
- Outgoing access to GitHub and Docker Hub

## Initial Setup

A version has to be published before.

```
git clone https://github.com/HSO-swehr/sigma-grades.git
cd sigma-grades
deploy/setup
deploy/update --reset-test-data
```

`setup` asks for the host name, the mode (`test` on the test system) and the current semester,
creates `settings.env` with random passwords and runs `update`. It also marks the database as test
or production, which cannot be changed afterwards. The last command loads the test data.

`setup` can be repeated: existing settings are kept and only missing ones are added. Run it again if
`update` says that a setting is missing.

## Everyday use

- **State:** the page `/deployment` shows version, time and result of the last deployment. While the
  application is not running, every URL shows this page.
  `deploy/state` is where the deployment scripts keep what they need to remember between runs on 
  a server.
- **Logs of the containers:** `docker compose -p sigma logs`
- **Access log:** shows who has opened which page during the last week. It is empty until somebody
  logs in. While the application is running, open a shell in its container:

  ```
  docker compose -p sigma exec app bash
  ls /var/log/sigma
  less /var/log/sigma/access.2026-12-29.1.log
  ```

- **Log in:** with a Kennung from
  [test_users.csv](../src/main/resources/sigma/test_users.csv) or an imported file. The password is
  the same for everyone, see `SIGMA_TEST_PASSWORD`.
- **Add or update people:** put a CSV file in the format of
  [user story U3](../spec/user-stories.md#u3-benutzerdatenbank-aus-datei-füllen) at the path of the
  setting `SIGMA_BENUTZERDATENBANK_FILE` and run `deploy/update-benutzerdatenbank`. The
  application keeps running. People who are missing in the file stay unchanged.

## Settings

`settings.env` contains one `NAME=value` per line, without quotes. It is never overwritten. After a
change, run `update`.

- **`SIGMA_HOST`:** host name under which browsers reach the VM
- **`SIGMA_MODE`:** `test` or `production`. The application does not start if the database is marked
  differently
  - **`test`:** login with test users, all pages are labelled "TESTSYSTEM", the data can be reset
  - **`production`:** login with the LDAP of the university, which follows with user story U12
- **`SIGMA_TEST_PASSWORD`:** password of all test users, only with `SIGMA_MODE=test`. Pass it on to
  those who test. To renew it, delete its line and run `setup`
- **`SIGMA_SEMESTER`:** the current semester, written `2026-WS` or `2027-SS`. A winter semester has
  the year in which it begins. At the start of each semester, change the line and run `update`
- **`SIGMA_PRUEFUNGSAMT`** (optional): Kennungen separated by commas that get the Rolle Prüfungsamt
  if the Benutzerverzeichnis supplies no Rolle for them. Run `update` after a change. The log of the
  application names entries without effect
- **`SIGMA_DB_ADMIN_PASSWORD`, `SIGMA_DB_MIGRATION_PASSWORD`, `SIGMA_DB_APP_PASSWORD`:** passwords
  of the database users. Every deployment sets them in the database. To renew one, delete its line
  and run `setup`
- **`SIGMA_TLS`** (optional): certificate and key. Put both files into `certs/` and enter
  `SIGMA_TLS=/certs/FILE.pem /certs/KEY.pem`. Without this setting, Caddy creates a certificate of
  its own, and browsers show a warning
- **`SIGMA_PORT`** (optional): port under which browsers reach the VM, 443 by default. To use
  another one from the start, create `settings.env` with this line before the first run of `setup`
- **`SIGMA_BENUTZERDATENBANK_FILE`** (optional): absolute path of the CSV file for
  `update-benutzerdatenbank`, not in `state/`. Only this script reads it, so `update` is
  not necessary afterwards

# Production

Only the test system can be set up so far. Production needs more steps, for example a maintenance
page and a backup, which follow with user story U23.

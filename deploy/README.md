# Test system

These files run sigma on a VM with Docker: [compose.yaml](compose.yaml) defines the containers, the
scripts deploy new versions. They are part of the image of the application under `/app/deploy`, so
the VM needs no checkout of the repository. If a new version changes them, it needs an
[approval](#approval).

## Requirements

- Linux on x86 with `flock` (package `util-linux`)
- Docker 28.0 or later: older versions cannot create networks from which the VM is unreachable
  (`gateway_mode_ipv4: isolated` in [compose.yaml](compose.yaml))
- Docker Compose 2.24 or later
- 900 MB of memory, that is the sum of the limits in [compose.yaml](compose.yaml). While
  `update-benutzerdatenbank` runs, up to 512 MB more
- systemd for the timer. Without it, new versions are deployed by hand
- Port 443 is free, or another port is set with `SIGMA_PORT` (see [Settings](#settings))
- Outgoing access to `ghcr.io` and Docker Hub (images of Postgres and Caddy)

## Setup

Run as root. `/opt/sigma` is an example, the path must not contain spaces. The image
is available once you push the main and the build action has finished. These commands trust the
image that `main` names at this moment.

```
docker pull ghcr.io/hso-swehr/sigma:main
docker create --name sigma-setup ghcr.io/hso-swehr/sigma:main
docker cp sigma-setup:/app/deploy /opt/sigma
docker rm sigma-setup
/opt/sigma/setup
```

`setup` asks for the host name, the kind of login (`test` on the test system) and the current
semester, creates `settings.env` with random passwords, installs the timer and deploys the newest
version. It also marks the database as test or production, which cannot be changed afterwards. With
`--no-timer` it installs no timer.

It can be repeated: existing settings are kept and only missing ones are added. Run it again if

- `/deployment` says that a setting is missing,
- the commit message of a version says so, for example because the timer has changed,
- you have changed `settings.env`. This restarts the application.

At the end, `setup` runs `update --again`. If the newest version needs an [approval](#approval),
this deploys the last version again, so that the settings take effect, and the newest one keeps
waiting. If there is no last version yet, run `update --approve` afterwards.

## Everyday use

- **New version:** push to `main`. The timer looks for a new image every 15 minutes.
  `/opt/sigma/update` does the same immediately. If the version changes no file in `deploy/` and not
  `docker/versions.env`, nothing else is necessary. Otherwise it needs an [approval](#approval).
- **Result:** the page `/deployment` shows version, time and result of the last deployment, or that
  a version waits for an approval. If a deployment fails after the application was stopped, every
  URL shows this page. The next run tries again. There is no automatic return to the previous
  version.
- **Reason of a failure:** `journalctl -u sigma-update`, or the output of `update`
- **Logs of the containers:** `docker compose -p sigma logs`
- **Log in:** with a Kennung from
  [test_users.csv](../src/main/resources/sigma/test_users.csv) or an imported file. The password is
  the same for everyone, see `SIGMA_TEST_PASSWORD`.
- **Reset the test data:** `/opt/sigma/reset-test-data` deletes **all** data, runs the migrations
  again and loads the invented people from
  [test_users.csv](../src/main/resources/sigma/test_users.csv) and the Prüfungsblöcke from
  [test_pruefungsbloecke.csv](../src/main/resources/sigma/test_pruefungsbloecke.csv). The version
  stays the same. A deployment never loads test data, so run this once after the setup. It refuses
  if the login or the marking of the database is not the one for tests. It also refuses after a
  failed deployment or an interrupted reset. Then run `setup` first.
- **Add or update people:** put a CSV file in the format of
  [user story U3](../spec/user-stories.md#u3-benutzerdatenbank-aus-datei-füllen) at the path of the
  setting `SIGMA_BENUTZERDATENBANK_FILE` and run `/opt/sigma/update-benutzerdatenbank`. The
  application keeps running.
  - People who are missing in the file stay unchanged.
  - **Success:** the output says "Added or updated ... people", and the file is deleted.
  - **The file was rejected:** the output says so. The database is unchanged, and the file stays.
    - Errors in single lines are listed all at once, with their line numbers.
    - Errors of the whole file have no line number, for example a wrong encoding or a missing
      column. The lines are only checked after these errors are corrected.
    - After invalid quotes, the rest of the file is not checked. The output says after which line.
    - If a Matrikelnummer already belongs to somebody who is not in the file, the output names both
      Kennungen.
  - **An error after the import:** the output says "Added or updated ... people" and "The people
    were imported, but ...". The database **has changed**, only deleting the file has failed. Follow
    the message, otherwise the data of all people stays on the VM.
  - **Any other error,** for example an interrupted run: if the output does not say "Added or
    updated ... people", it is not certain whether the database has changed. Repeating the import
    is safe.
  - During the import, the file has the additional suffix `.importing`. If it still exists
    afterwards, there are two cases:
    - **There is no file under the original name:** the run was interrupted. The next run repeats
      the import with the same file.
    - **There is also a file under the original name:** a new one has arrived in the meantime. The
      next run changes nothing and asks you to delete one of the two.
  - Write a new file under a different name first and then rename it, so that no incomplete file is
    imported.

## Approval

The files in this directory run as root or control the containers. So a new version that changes
them, in content or permissions, is neither installed nor deployed on its own
([ADR 14](../spec/ADR/0014-ein-image-fuer-test-und-produktion.md)). The old version keeps running,
and `/deployment` shows "Freigabe nötig". Your own files `settings.env`, `certs/` and `state/` do
not count. To approve the version, run in a terminal:

```
/opt/sigma/update --approve
```

- It shows all changes, then the commit and the digest of the image, and asks for a confirmation.
  With `yes`, it installs exactly these files and deploys exactly this image, even if there is a
  newer one in the meantime. With any other answer, nothing changes.
- Compare the changes with those in the repository since the last approval. Do not approve anything
  that you do not find there: then somebody else has published the image.
- Control characters are printed visibly, for example `^[` for escape. Umlauts look like `M-CM-<`.
- As long as the question is open, the timer waits.
- If the version needs a new setting, the deployment fails afterwards, and `/deployment` says so.
  Run `setup` then.

If `/deployment` says that the image was rejected ("abgelehnt"), it contains something other than
plain files, for example a symbolic link. This cannot be approved. The repository does not contain
anything like this, so find out who has published the image.

## Settings

`settings.env` contains one `NAME=value` per line, without quotes. It is never overwritten.

- **`SIGMA_HOST`:** host name under which browsers reach the VM
- **`SIGMA_LOGIN`:** `test` for test users and the label "TESTSYSTEM", `ldap` for the LDAP of the
  university, whose login follows with user story U12. The application does not start if the
  database is marked differently
- **`SIGMA_TEST_PASSWORD`:** password of all test users, only with `SIGMA_LOGIN=test`. Pass it on to
  those who test. To renew it, delete its line and run `setup`
- **`SIGMA_SEMESTER`:** the current semester, written `2026-WS` or `2027-SS`. A winter semester has
  the year in which it begins. At the start of each semester, change the line and run `setup`
- **`SIGMA_PRUEFUNGSAMT`** (optional): Kennungen separated by commas that get the Rolle Prüfungsamt
  if the Benutzerverzeichnis supplies no Rolle for them. Run `setup` after a change. The log of the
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
  `update-benutzerdatenbank`, not in `state/`. Only this script reads it, so `setup` is
  not necessary afterwards
- **`SIGMA_IMAGE`** (optional): a different image, only used by `tools/smoke-test`

## Repair

If a faulty version breaks `update` itself, fetch the scripts again. Settings and data are kept.
Here, you are the one who checks the files. First look at the changes:

```
mkdir -m 700 /root/sigma-new
docker pull ghcr.io/hso-swehr/sigma:main
docker create --name sigma-setup ghcr.io/hso-swehr/sigma:main
docker cp sigma-setup:/app/deploy /root/sigma-new
docker rm sigma-setup
diff --recursive --no-dereference --text --unified /opt/sigma /root/sigma-new/deploy | cat -v
ls -l /opt/sigma /root/sigma-new/deploy
```

It is normal that `settings.env`, `certs` and `state` exist only in `/opt/sigma`. If all other
changes are in the repository as well, install them:

```
cp --no-dereference --preserve=mode /root/sigma-new/deploy/* /opt/sigma
rm -r /root/sigma-new
/opt/sigma/setup
```

# Production

Only the test system can be set up so far. Production needs more steps, for example a maintenance
page and a backup, which follow with user story U23.

# shellcheck shell=bash
# Shared by the scripts in this directory, which set $dir to this directory.
#
# Files in state/:
#   current       last commit that was deployed successfully
#   digest        of its image
#   previous      the commit before, its image is kept
#   incomplete    exists from stopping the application until the new version runs
#   pending       exists from the start of a deployment, or a change of the settings, until a
#                 deployment has succeeded: the next update must not skip it. Contains commit and
#                 digest of the version that was being deployed, or nothing for the current one
#   files         names of the installed files that come from the image
#   approval      commit whose files wait for an approval with "update --approve"
#   new/          files of the newest image while update checks them, only root can access them
#   mark          exists from running setup until the database has been marked as test or
#                 production. Only setup leads to it, so that a missing marking is noticed later
#   status        running, ok, failed or waiting (for an approval): what the page shows
#   deployment/   the page that the web server shows at /deployment

state="$dir/state"
settings="$dir/settings.env"
page="$state/deployment/index.html"
semester_format='^20[0-9]{2}-(SS|WS)$'  # the application accepts the same years
digest_format='^sha256:[0-9a-f]{64}$'

commit=""  # that is being deployed
digest=""  # of its image
step=""    # current step, in German for the page
hint=""    # what to do about a failure, in German for the page
started=false

# Runs the script again while holding a lock, so that only one script changes the system at a time.
# The others wait. Scripts started by the script keep the lock.
lock() {
    [ "${SIGMA_LOCK:-}" != "$dir" ] || return 0
    mkdir -p "$state"
    SIGMA_LOCK="$dir" exec flock --wait 1800 "$state/lock" "$dir/$(basename "$0")" "$@"
}

# Prints the value of a setting, nothing if it is missing.
setting() {
    [ ! -f "$settings" ] || sed -n "s/^$1=//p" "$settings" | tail -n 1
}

image() {
    local name
    name="$(setting SIGMA_IMAGE)"
    echo "${name:-ghcr.io/hso-swehr/sigma}"
}

read_state() {
    cat "$state/$1" 2> /dev/null || true
}

# Downloads the image to which a tag points at this moment and sets $commit and $digest. From then
# on, only "$image@$digest" may be used: whoever publishes images can move a tag at any time.
pin() {
    local reference label
    docker pull --quiet "$image:$1"
    digest=""
    while read -r reference; do
        [ "${reference%@*}" != "$image" ] || digest="${reference#*@}"
    done < <(docker image inspect --format '{{range .RepoDigests}}{{println .}}{{end}}' \
        "$image:$1")
    [[ "$digest" =~ $digest_format ]] || { echo "$image:$1 has no digest" >&2; exit 1; }
    label="$(docker image inspect \
        --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' "$image@$digest")"
    [[ "$label" =~ ^[0-9a-f]{40}$ ]] || {
        printf 'Invalid commit in the image: %q\n' "$label" >&2
        exit 1
    }
    if [ -n "$commit" ] && [ "$label" != "$commit" ]; then
        echo "The image $image:$1 contains the commit $label" >&2
        exit 1
    fi
    commit="$label"
    # Only on this computer: deploy finds old images by this tag and removes them.
    docker tag "$image@$digest" "$image:$commit"
}

# Selects the deployed version, for scripts that do not change it.
select_current() {
    commit="$(read_state current)"
    digest="$(read_state digest)"
    [ -n "$commit" ] && [ -n "$digest" ] || {
        echo "No version has been deployed yet, run $dir/setup" >&2
        exit 1
    }
}

compose() {
    SIGMA_DIGEST="$digest" docker compose --project-directory "$dir" \
        --file "$dir/compose.yaml" --env-file "$dir/versions.env" --env-file "$settings" "$@"
}

# Starts a step: name for the page, message for the log.
begin() {
    step="$1"
    echo "$2"
}

# Writes the page. It is visible to everyone who reaches the server, so it contains neither output
# of commands nor values of settings.
write_page() {
    local title text current approval time version="${commit:0:7}"
    current="$(read_state current)"
    approval="$(read_state approval)"
    time="$(TZ=Europe/Berlin date '+%d.%m.%Y, %H:%M Uhr (%Z)')"
    case "$1" in
        running)
            title="Deployment läuft"
            text="<p>Die Anwendung ist gleich wieder erreichbar.</p>"
            ;;
        ok)
            title="Deployment erfolgreich"
            text=""
            ;;
        failed)
            title="Deployment fehlgeschlagen"
            text="<p>Fehlgeschlagener Schritt: $step</p>"
            [ -z "$hint" ] || text="$text
    <p>$hint</p>"
            ;;
        waiting)
            title="Freigabe nötig"
            text="<p>Diese Version ändert Dateien, die den Server steuern.</p>"
            ;;
    esac
    case "$1" in failed|waiting)
        if [ -n "$current" ] && [ ! -e "$state/incomplete" ]; then
            text="$text
    <p>Die bisherige Version ${current:0:7} läuft weiter.</p>"
        else
            text="$text
    <p>Die Anwendung ist nicht erreichbar, bis ein Deployment gelingt.</p>"
        fi
        [ -z "$approval" ] || text="$text
    <p>Die Version ${approval:0:7} wird erst nach einer Freigabe installiert. Dafür auf dem Server
    ausführen: <code>update --approve</code></p>"
        ;;
    esac
    mkdir -p "$state/deployment"
    cat > "$page.new" <<END
<!doctype html>
<html lang="de">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>$title – sigma</title>
</head>
<body>
<main>
    <h1>$title</h1>
    <p>Version: ${version:-unbekannt}</p>
    <p>Zeitpunkt: $time</p>
    $text
</main>
</body>
</html>
END
    mv -f "$page.new" "$page"
    echo "$1" > "$state/status"
}

# From here on, the page shows every failure, also if the script is interrupted.
report_failures() {
    trap finish EXIT
    trap 'exit 143' TERM
    trap 'exit 130' INT
}

finish() {
    local code=$?
    trap - EXIT
    [ "$code" -ne 0 ] || return 0
    set +e
    echo "Failed: $step" >&2
    if [ "$started" = true ]; then
        compose logs --tail 100 app >&2
        # Otherwise a version that was not checked would stay reachable.
        compose stop app
    fi
    write_page failed
    exit "$code"
}

stop_app() {
    begin "Anwendung anhalten" "Stopping the application"
    touch "$state/incomplete"
    compose stop app
}

# Runs a maintenance command.
wartung() {
    compose run --rm --no-deps -T wartung "$@" < /dev/null
}

# Starts the application and waits until it shows the expected commit.
start_app() {
    local html
    begin "Neue Version starten" "Starting the application"
    started=true
    compose up --detach --no-deps app
    for _ in $(seq "${SIGMA_START_ATTEMPTS:-60}"); do
        # The limits protect this computer from an application that sends an endless page.
        html="$(compose exec -T web timeout 10 wget -q -T 5 -O - http://app:8080/login \
            2> /dev/null < /dev/null | head -c 100000)" || html=""
        case "$html" in
            *"Version: ${commit:0:7}<"*)
                rm -f "$state/incomplete"
                return
                ;;
        esac
        sleep 2
    done
    echo "The application does not show the commit $commit" >&2
    exit 1
}

# shellcheck shell=bash
# Shared by the scripts in this directory, which set $dir to this directory.
#
# Files in state/:
#   current       last commit that was deployed successfully
#   mark          exists from running setup until the database has been marked as test or
#                 production. Only setup leads to it, so that a missing marking is noticed later
#   deployment/   the page that the web server shows at /deployment

image=skogsbaer/sigma  # on Docker Hub, also in compose.yaml and publish-image
state="$dir/state"
settings="$dir/settings.env"
page="$state/deployment/index.html"
semester_format='^20[0-9]{2}-(SS|WS)$'  # the application accepts the same years

commit=""  # that is being deployed
step=""    # current step
started=false

# Prints the value of a setting, nothing if it is missing.
setting() {
    [ ! -f "$settings" ] || sed -n "s/^$1=//p" "$settings" | tail -n 1
}

read_state() {
    cat "$state/$1" 2> /dev/null || true
}

compose() {
    SIGMA_COMMIT="$commit" docker compose --project-directory "$dir" \
        --file "$dir/compose.yaml" --env-file "$dir/../docker/versions.env" \
        --env-file "$settings" "$@"
}

# Starts a step.
begin() {
    step="$1"
    echo "$1"
}

# Writes the page with the given title. It is visible to everyone who reaches the server, so it
# contains neither output of commands nor values of settings.
write_page() {
    local time version="${commit:0:7}"
    time="$(TZ=Europe/Berlin date '+%d.%m.%Y, %H:%M Uhr (%Z)')"
    mkdir -p "$state/deployment"
    cat > "$page.new" <<END
<!doctype html>
<html lang="de">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>$1 – sigma</title>
</head>
<body>
<main>
    <h1>$1</h1>
    <p>Version: ${version:-unbekannt}</p>
    <p>Zeitpunkt: $time</p>
</main>
</body>
</html>
END
    mv -f "$page.new" "$page"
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
    write_page "Deployment fehlgeschlagen"
    exit "$code"
}

# Runs a maintenance command.
wartung() {
    compose run --rm --no-deps -T wartung "$@" < /dev/null
}

# Starts the application and waits until it shows the expected commit.
start_app() {
    local html
    begin "Starting the application"
    started=true
    compose up --detach --no-deps app
    for _ in $(seq "${SIGMA_START_ATTEMPTS:-60}"); do
        # The limits protect this computer from an application that sends an endless page.
        html="$(compose exec -T web timeout 10 wget -q -T 5 -O - http://app:8080/login \
            2> /dev/null < /dev/null | head -c 100000)" || html=""
        case "$html" in
            *"Version: ${commit:0:7}<"*) return ;;
        esac
        sleep 2
    done
    echo "The application does not show the commit $commit" >&2
    exit 1
}

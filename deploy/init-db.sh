#!/usr/bin/env bash
# Creates the database and its two users (ADR 13), the same ones as tools/temp-postgres. Run by the
# image of Postgres when it creates an empty volume.
set -euo pipefail

psql --quiet --no-psqlrc --set ON_ERROR_STOP=1 --username postgres --dbname postgres <<'END'
\getenv app_password SIGMA_DB_APP_PASSWORD
\getenv migration_password SIGMA_DB_MIGRATION_PASSWORD
CREATE ROLE sigma_migration LOGIN PASSWORD :'migration_password';
CREATE ROLE sigma_app LOGIN PASSWORD :'app_password';
CREATE DATABASE sigma OWNER sigma_migration;
END

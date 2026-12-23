#!/usr/bin/env bash
# Creates the database and its two users (ADR 13), the same ones as tools/temp-postgres. Run by the
# image of Postgres when it creates an empty volume. passwords.sql sets the passwords afterwards.
set -euo pipefail

psql --quiet --no-psqlrc --set ON_ERROR_STOP=1 --username postgres --dbname postgres <<'END'
CREATE ROLE sigma_migration LOGIN;
CREATE ROLE sigma_app LOGIN;
CREATE DATABASE sigma OWNER sigma_migration;
END

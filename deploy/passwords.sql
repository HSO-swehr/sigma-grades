-- Sets the passwords of the database users to those in settings.env. Run by the script deploy at
-- every deployment, as superuser over the socket in the container, which needs no password. So the
-- settings can be changed or created again for an existing database.
\getenv admin_password POSTGRES_PASSWORD
\getenv migration_password SIGMA_DB_MIGRATION_PASSWORD
\getenv app_password SIGMA_DB_APP_PASSWORD
ALTER ROLE postgres PASSWORD :'admin_password';
ALTER ROLE sigma_migration PASSWORD :'migration_password';
ALTER ROLE sigma_app PASSWORD :'app_password';

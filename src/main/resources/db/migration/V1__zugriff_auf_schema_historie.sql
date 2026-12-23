-- The application checks at startup that all migrations have been applied (see SchemaCheck).
-- It has no other rights yet. In particular it must not change the schema (ADR 13).
GRANT SELECT ON flyway_schema_history TO sigma_app;

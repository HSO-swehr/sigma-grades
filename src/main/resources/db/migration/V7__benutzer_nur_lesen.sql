-- The running application only reads the Benutzerdatenbank. The table decides who has which Rolle,
-- so only the maintenance commands may change it (ADR 13).
REVOKE INSERT, UPDATE, DELETE ON benutzer FROM sigma_app;

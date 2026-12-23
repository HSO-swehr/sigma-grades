-- Inactive people are missing in the source of the Benutzerdatenbank. They keep the Rolle Student
-- and lose every other one (user story U21).
ALTER TABLE benutzer
    ADD COLUMN aktiv boolean NOT NULL DEFAULT true,
    ADD CONSTRAINT benutzer_aktiv_check CHECK (aktiv OR rolle IS NULL OR rolle = 'student');

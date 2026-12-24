-- The Fachsemester of a student, if the source contains it (user story U3). From now on,
-- "studiengang" contains the ID of the Studiengang.
ALTER TABLE benutzer
    ADD COLUMN fachsemester integer CHECK (fachsemester > 0),
    ADD CONSTRAINT benutzer_fachsemester_studiengang_check
        CHECK (fachsemester IS NULL OR studiengang IS NOT NULL);

-- The Benutzerdatenbank. The names of the Rollen are the same as in the CSV file of user story U3.
CREATE TABLE benutzer (
    kennung        text PRIMARY KEY CHECK (kennung <> '' AND kennung = lower(kennung)),
    vorname        text NOT NULL CHECK (vorname <> ''),
    nachname       text NOT NULL CHECK (nachname <> ''),
    rollen         text[] NOT NULL CHECK (rollen <@ ARRAY['student', 'pruefer', 'pruefungsamt']),
    matrikelnummer text CHECK (matrikelnummer ~ '^[1-9][0-9]*$'),
    studiengang    text CHECK (studiengang <> ''),
    -- Deferrable, so that two people can swap their numbers in one transaction.
    CONSTRAINT benutzer_matrikelnummer_key UNIQUE (matrikelnummer) DEFERRABLE,
    CONSTRAINT benutzer_student_check
        CHECK (('student' = ANY (rollen)) = (matrikelnummer IS NOT NULL))
);

GRANT SELECT, INSERT, UPDATE, DELETE ON benutzer TO sigma_app;

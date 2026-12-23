-- The Benutzerdatenbank. The names of the Rollen are the same as in the CSV file of user story U3.
CREATE TABLE benutzer (
    kennung        text PRIMARY KEY CHECK (kennung <> '' AND kennung = lower(kennung)),
    vorname        text NOT NULL CHECK (vorname <> ''),
    nachname       text NOT NULL CHECK (nachname <> ''),
    rolle          text CHECK (rolle IN ('student', 'pruefer', 'pruefungsamt')),
    matrikelnummer text CHECK (matrikelnummer ~ '^[1-9][0-9]*$'),
    studiengang    text CHECK (studiengang <> ''),
    -- Deferrable, so that two Benutzer can swap their numbers in one transaction.
    CONSTRAINT benutzer_matrikelnummer_key UNIQUE (matrikelnummer) DEFERRABLE,
    -- Not "=", because its result is NULL without a Rolle, and a check accepts NULL.
    CONSTRAINT benutzer_matrikelnummer_student_check
        CHECK ((rolle IS NOT DISTINCT FROM 'student') = (matrikelnummer IS NOT NULL)),
    CONSTRAINT benutzer_studiengang_student_check
        CHECK (rolle IS NOT DISTINCT FROM 'student' OR studiengang IS NULL)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON benutzer TO sigma_app;

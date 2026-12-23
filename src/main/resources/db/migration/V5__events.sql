-- The Eventlog. Each Pruefung is a stream, identified by Semester and Pruefungsnummer (ADR 6).
CREATE TABLE events (
    id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    semester        text NOT NULL CHECK (semester ~ '^[1-9][0-9]{3}-(SS|WS)$'),
    pruefungsnummer text NOT NULL CHECK (pruefungsnummer <> ''),
    -- The number within the stream.
    nr              integer NOT NULL CHECK (nr > 0),
    typ             text NOT NULL CHECK (typ <> ''),
    -- The version of the format of "daten".
    version         integer NOT NULL CHECK (version > 0),
    zeitpunkt       timestamptz NOT NULL,
    kennung         text NOT NULL CHECK (kennung <> ''),
    -- Students cannot change anything.
    rolle           text NOT NULL CHECK (rolle IN ('pruefer', 'pruefungsamt')),
    begruendung     text NOT NULL CHECK (begruendung <> ''),
    vorgang_id      uuid NOT NULL,
    daten           jsonb NOT NULL CHECK (jsonb_typeof(daten) = 'object'),
    CONSTRAINT events_stream_key UNIQUE (semester, pruefungsnummer, nr)
);

-- Events can never be changed or deleted by the application (ADR 13).
GRANT SELECT, INSERT ON events TO sigma_app;

-- The derived tables with the current state. There are no references to "benutzer", because the
-- Benutzerdatenbank is only a copy of data from elsewhere.
CREATE TABLE pruefung (
    semester        text NOT NULL,
    pruefungsnummer text NOT NULL,
    datum           date NOT NULL,
    name            text NOT NULL,
    art             text NOT NULL CHECK (art IN ('benotet', 'unbenotet')),
    abgeschlossen   boolean NOT NULL,
    -- The number of the last event.
    version         integer NOT NULL,
    PRIMARY KEY (semester, pruefungsnummer)
);

CREATE TABLE pruefung_pruefer (
    semester        text NOT NULL,
    pruefungsnummer text NOT NULL,
    kennung         text NOT NULL,
    PRIMARY KEY (semester, pruefungsnummer, kennung),
    FOREIGN KEY (semester, pruefungsnummer) REFERENCES pruefung
);

CREATE TABLE pruefung_studiengang (
    semester        text NOT NULL,
    pruefungsnummer text NOT NULL,
    studiengang     text NOT NULL,
    PRIMARY KEY (semester, pruefungsnummer, studiengang),
    FOREIGN KEY (semester, pruefungsnummer) REFERENCES pruefung
);

CREATE TABLE bewertung (
    semester        text NOT NULL,
    pruefungsnummer text NOT NULL,
    matrikelnummer  text NOT NULL,
    -- The last value if the Bewertung has been deleted.
    bewertung       text NOT NULL,
    geloescht       boolean NOT NULL,
    -- The number of the last event that has set or deleted the Bewertung.
    last_event      integer NOT NULL,
    PRIMARY KEY (semester, pruefungsnummer, matrikelnummer),
    FOREIGN KEY (semester, pruefungsnummer) REFERENCES pruefung
);

GRANT SELECT, INSERT, UPDATE, DELETE
    ON pruefung, pruefung_pruefer, pruefung_studiengang, bewertung TO sigma_app;

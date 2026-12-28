-- The Pruefungsblock replaces the Pruefung (ADR 6). Its ID is a UUID that sigma creates, and the
-- Semester is a normal field of the Stammdaten. No event has been written in production yet, so
-- all rows are dropped with their tables. The test data is loaded again afterwards.
DROP TABLE bewertung, pruefung_studiengang, pruefung_pruefer, pruefung, events;

-- The Eventlog. Every event belongs to exactly one Pruefungsblock.
CREATE TABLE pruefungsblock_events (
    id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    pruefungsblock_id uuid NOT NULL,
    -- The number within the events of the Pruefungsblock.
    nummer            integer NOT NULL CHECK (nummer > 0),
    typ               text NOT NULL CHECK (typ IN (
        'PruefungsblockAngelegt',
        'PruefungsblockStammdatenGeaendert',
        'PruefungsblockEntfernt',
        'BewertungEingetragen',
        'BewertungGeaendert',
        'BewertungGeloescht',
        'AbweichenderNameBestaetigt',
        'PruefungsblockAbgeschlossen',
        'PruefungsblockAbschlussAufgehoben'
    )),
    -- The version of the format of "daten".
    daten_version     integer NOT NULL CHECK (daten_version > 0),
    zeitpunkt         timestamptz NOT NULL,
    kennung           text NOT NULL CHECK (kennung <> ''),
    -- Students cannot change anything.
    rolle             text NOT NULL CHECK (rolle IN ('pruefer', 'pruefungsamt')),
    begruendung       text NOT NULL CHECK (begruendung <> ''),
    vorgang_id        uuid NOT NULL,
    daten             jsonb NOT NULL CHECK (jsonb_typeof(daten) = 'object'),
    CONSTRAINT pruefungsblock_events_nummer_key UNIQUE (pruefungsblock_id, nummer)
);

-- Events can never be changed or deleted by the application (ADR 13).
GRANT SELECT, INSERT ON pruefungsblock_events TO sigma_app;

-- The derived tables with the current state. There are no references to "benutzer", because the
-- Benutzerdatenbank is only a copy of data from elsewhere. A removed Pruefungsblock has no rows.
CREATE TABLE pruefungsblock (
    id                  uuid PRIMARY KEY,
    semester            text NOT NULL,
    datum               date NOT NULL,
    beginn              time NOT NULL,
    -- In the order of the input, at least one.
    namen               text[] NOT NULL,
    art                 text NOT NULL CHECK (art IN ('benotet', 'unbenotet')),
    abgeschlossen       boolean NOT NULL,
    -- The number of the last event.
    letzte_event_nummer integer NOT NULL
);

CREATE TABLE pruefungsblock_pruefer (
    pruefungsblock_id uuid NOT NULL REFERENCES pruefungsblock,
    kennung           text NOT NULL,
    PRIMARY KEY (pruefungsblock_id, kennung)
);

CREATE TABLE pruefungsblock_studiengang (
    pruefungsblock_id uuid NOT NULL REFERENCES pruefungsblock,
    studiengang       text NOT NULL,
    PRIMARY KEY (pruefungsblock_id, studiengang)
);

CREATE TABLE bewertung (
    pruefungsblock_id   uuid NOT NULL REFERENCES pruefungsblock,
    matrikelnummer      text NOT NULL,
    -- The last value if the Bewertung has been deleted.
    bewertung           text NOT NULL,
    geloescht           boolean NOT NULL,
    -- The number of the last event that has set or deleted the Bewertung.
    letzte_event_nummer integer NOT NULL,
    PRIMARY KEY (pruefungsblock_id, matrikelnummer)
);

GRANT SELECT, INSERT, UPDATE, DELETE
    ON pruefungsblock, pruefungsblock_pruefer, pruefungsblock_studiengang, bewertung TO sigma_app;

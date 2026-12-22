-- B5: the Memory Engine (target architecture §7, ADR 0016, D-39 to D-41, D-45). Every note has one
-- row in memory_note, wherever its content is kept: in this database (INTERNAL), in the DocGen/
-- namespace of the connected vault (VAULT), or in a vault folder the user opted into, read-only
-- (FOLDER). The lexical index (BM25, D-41) lives in memory_index_term. V1–V6 are never edited.

-- The connected vault and the folders of it the user opted into (D-40). At most one vault:
-- MemoryService enforces it while it holds its lock.
CREATE TABLE memory_source (
    id           UUID                        NOT NULL PRIMARY KEY,
    kind         VARCHAR(10)                 NOT NULL,
    -- VAULT: the real absolute path of the vault. FOLDER: a path inside the vault, '/'-separated.
    location     VARCHAR(4000)               NOT NULL,
    -- FOLDER: the vault it belongs to. Disconnecting the vault removes its folders.
    vault_id     UUID,
    connected_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    -- End of the last complete scan.
    synced_at    TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT ck_memory_source_kind CHECK (
        (kind = 'VAULT' AND vault_id IS NULL) OR (kind = 'FOLDER' AND vault_id IS NOT NULL)),
    CONSTRAINT fk_memory_source_vault FOREIGN KEY (vault_id)
        REFERENCES memory_source (id) ON DELETE CASCADE
);

CREATE TABLE memory_note (
    id            UUID                        NOT NULL PRIMARY KEY,
    store         VARCHAR(10)                 NOT NULL,
    -- VAULT and FOLDER: the source and the file's path relative to the vault root, '/'-separated.
    source_id     UUID,
    path          VARCHAR(1000),
    -- PROPOSED notes wait for the user's approval and are not searched (D-45).
    state         VARCHAR(10)                 NOT NULL,
    -- Null only for a note DocGen does not manage: found in the vault without DocGen's frontmatter.
    category      VARCHAR(20),
    project_id    UUID,
    title         VARCHAR(200)                NOT NULL,
    -- The title folded for comparison: with category and project, the key against duplicates.
    title_key     VARCHAR(200)                NOT NULL,
    -- Untrusted text: data for the agents, never an instruction to the system (target §7.3).
    body          CHARACTER LARGE OBJECT      NOT NULL,
    -- USER, AGENT, TASK, or EXTERNAL for a note found in the vault that DocGen did not write.
    origin        VARCHAR(10)                 NOT NULL,
    task_id       UUID,
    managed       BOOLEAN                     NOT NULL,
    -- SHA-256 of the body as DocGen last wrote it (docgen_hash in the frontmatter). When it differs
    -- from body_hash, the user edited the note outside DocGen.
    written_hash  VARCHAR(64),
    body_hash     VARCHAR(64)                 NOT NULL,
    -- VAULT and FOLDER: the whole file at the last scan or write, to notice a change without
    -- reading it (size and modification time first, then the hash).
    file_hash     VARCHAR(64),
    file_size     BIGINT,
    file_modified TIMESTAMP(6) WITH TIME ZONE,
    -- A PROPOSED revision: the note it would change, and that note's body_hash when it was made.
    revision_of   UUID,
    base_hash     VARCHAR(64),
    -- Length of the indexed text in terms (BM25's document length).
    term_count    INTEGER                     NOT NULL,
    created_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version       BIGINT                      NOT NULL,
    CONSTRAINT ck_memory_note_store CHECK (store IN ('INTERNAL', 'VAULT', 'FOLDER')),
    CONSTRAINT ck_memory_note_state CHECK (state IN ('ACTIVE', 'PROPOSED')),
    CONSTRAINT ck_memory_note_origin CHECK (origin IN ('USER', 'AGENT', 'TASK', 'EXTERNAL')),
    CONSTRAINT ck_memory_note_location CHECK (
        (store = 'INTERNAL' AND source_id IS NULL AND path IS NULL AND file_hash IS NULL)
        OR (store IN ('VAULT', 'FOLDER') AND source_id IS NOT NULL AND path IS NOT NULL
            AND file_hash IS NOT NULL AND file_size IS NOT NULL AND file_modified IS NOT NULL)),
    -- A proposal lives in this database until it is approved.
    CONSTRAINT ck_memory_note_proposal CHECK (state = 'ACTIVE' OR store = 'INTERNAL'),
    CONSTRAINT ck_memory_note_revision CHECK (
        revision_of IS NULL OR (state = 'PROPOSED' AND base_hash IS NOT NULL)),
    CONSTRAINT ck_memory_note_managed CHECK (
        (managed AND category IS NOT NULL AND written_hash IS NOT NULL AND origin <> 'EXTERNAL')
        OR (NOT managed AND store <> 'INTERNAL' AND origin = 'EXTERNAL')),
    CONSTRAINT ck_memory_note_terms CHECK (term_count >= 0),
    CONSTRAINT uk_memory_note_file UNIQUE (source_id, path),
    CONSTRAINT fk_memory_note_source FOREIGN KEY (source_id)
        REFERENCES memory_source (id) ON DELETE CASCADE,
    -- Removing a project removes its notes from DocGen; files in the vault stay where they are.
    CONSTRAINT fk_memory_note_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE,
    CONSTRAINT fk_memory_note_revision FOREIGN KEY (revision_of)
        REFERENCES memory_note (id) ON DELETE CASCADE,
    CONSTRAINT fk_memory_note_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE SET NULL
);

-- Keyset pagination of the list, newest change first.
CREATE INDEX ix_memory_note_updated ON memory_note (updated_at, id);
CREATE INDEX ix_memory_note_project ON memory_note (project_id);
CREATE INDEX ix_memory_note_key ON memory_note (title_key, category);
CREATE INDEX ix_memory_note_revision ON memory_note (revision_of);

-- The inverted index: how often each term occurs in each note. Document frequency, collection size
-- and average length are aggregates over these rows and memory_note.term_count, so an update only
-- touches the rows of the note that changed.
CREATE TABLE memory_index_term (
    term      VARCHAR(64) NOT NULL,
    note_id   UUID        NOT NULL,
    frequency INTEGER     NOT NULL,
    CONSTRAINT pk_memory_index_term PRIMARY KEY (term, note_id),
    CONSTRAINT ck_memory_index_term_frequency CHECK (frequency > 0),
    CONSTRAINT fk_memory_index_term_note FOREIGN KEY (note_id)
        REFERENCES memory_note (id) ON DELETE CASCADE
);

CREATE INDEX ix_memory_index_term_note ON memory_index_term (note_id);

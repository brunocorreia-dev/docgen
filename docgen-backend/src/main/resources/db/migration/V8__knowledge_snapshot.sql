-- B6: the Knowledge Engine (target architecture §8, D-46). Only the latest map of each project is
-- kept: it can always be computed again from the repository, so a history would add nothing.
-- Snippets have no table: their index lives in memory (D-46, item 6). V1–V7 are never edited.
CREATE TABLE knowledge_snapshot (
    project_id   UUID                        NOT NULL PRIMARY KEY,
    -- Version of the JSON in content. A map written by another version is computed again.
    format       INTEGER                     NOT NULL,
    -- SHA-256 of the path, size and modification time of every file DocGen may read: while it is
    -- the same, the map is current and no file has to be read.
    fingerprint  VARCHAR(64)                 NOT NULL,
    generated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    -- ProjectMap as JSON. Names and titles come from the repository: untrusted text.
    content      CHARACTER LARGE OBJECT      NOT NULL,
    CONSTRAINT fk_knowledge_snapshot_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

-- v0.2 (EP-13): requirements engineering. Lives in the encrypted database (ADR 0008).

CREATE TABLE requirement (
    id          UUID                        NOT NULL PRIMARY KEY,
    project_id  UUID                        NOT NULL,
    -- REQ-001, REQ-002, ... in the order they were created; never reused within a project.
    code        VARCHAR(20)                 NOT NULL,
    number      INTEGER                     NOT NULL,
    title       VARCHAR(200)                NOT NULL,
    description CHARACTER LARGE OBJECT      NOT NULL,
    category    VARCHAR(20)                 NOT NULL,
    priority    VARCHAR(10)                 NOT NULL,
    status      VARCHAR(10)                 NOT NULL,
    created_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version     BIGINT                      NOT NULL,
    CONSTRAINT ck_requirement_category
        CHECK (category IN ('FUNCTIONAL', 'NON_FUNCTIONAL', 'CONSTRAINT', 'BUSINESS_RULE')),
    CONSTRAINT ck_requirement_priority CHECK (priority IN ('MUST', 'SHOULD', 'COULD', 'WONT')),
    CONSTRAINT ck_requirement_status CHECK (status IN ('DRAFT', 'APPROVED')),
    CONSTRAINT uk_requirement_project_code UNIQUE (project_id, code),
    CONSTRAINT uk_requirement_project_number UNIQUE (project_id, number),
    CONSTRAINT fk_requirement_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

CREATE TABLE requirement_review (
    id             UUID                        NOT NULL PRIMARY KEY,
    project_id     UUID                        NOT NULL,
    operation_id   UUID                        NOT NULL,
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    model          VARCHAR(200)                NOT NULL,
    prompt_version VARCHAR(100)                NOT NULL,
    -- RequirementsReviewResult of contract engine-api 1.3, as JSON.
    result         CHARACTER LARGE OBJECT      NOT NULL,
    CONSTRAINT fk_requirement_review_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE,
    CONSTRAINT fk_requirement_review_operation FOREIGN KEY (operation_id)
        REFERENCES operation (id) ON DELETE CASCADE
);

CREATE INDEX ix_requirement_review_project_created
    ON requirement_review (project_id, created_at);

-- REQUIREMENTS.md is a document like the others, rendered from the table without a model.
ALTER TABLE document DROP CONSTRAINT ck_document_kind;
ALTER TABLE document ADD CONSTRAINT ck_document_kind
    CHECK (kind IN ('README', 'ARCHITECTURE', 'REQUIREMENTS'));

ALTER TABLE document_version DROP CONSTRAINT ck_document_version_source;
ALTER TABLE document_version ADD CONSTRAINT ck_document_version_source
    CHECK (source IN ('GENERATED', 'EDITED', 'IMPORTED', 'RENDERED'));

-- Last requirement number given per project, so a deleted requirement's code is never reused.
CREATE TABLE requirement_sequence (
    project_id  UUID    NOT NULL PRIMARY KEY,
    last_number INTEGER NOT NULL,
    CONSTRAINT fk_requirement_sequence_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

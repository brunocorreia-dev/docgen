-- Phase 05: results of AI operations. Contents live in the database, which is itself in DocGen's
-- data directory (D-19); the user's repository only receives files through an authorized write.

CREATE TABLE analysis_report (
    id             UUID                        NOT NULL PRIMARY KEY,
    project_id     UUID                        NOT NULL,
    operation_id   UUID                        NOT NULL,
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    model          VARCHAR(200)                NOT NULL,
    prompt_version VARCHAR(100)                NOT NULL,
    -- CodeAnalysisResult of contract engine-api 1.2, as JSON.
    result         CHARACTER LARGE OBJECT      NOT NULL,
    -- Files sent and left out (ContextPackage.Report), as JSON.
    context_report CHARACTER LARGE OBJECT      NOT NULL,
    CONSTRAINT fk_analysis_report_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE,
    CONSTRAINT fk_analysis_report_operation FOREIGN KEY (operation_id)
        REFERENCES operation (id) ON DELETE CASCADE
);

CREATE INDEX ix_analysis_report_project_created ON analysis_report (project_id, created_at);

CREATE TABLE document (
    id          UUID                        NOT NULL PRIMARY KEY,
    project_id  UUID                        NOT NULL,
    kind        VARCHAR(20)                 NOT NULL,
    -- Where the document goes in the repository, relative to its root, e.g. README.md.
    target_path VARCHAR(1000)               NOT NULL,
    created_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version     BIGINT                      NOT NULL,
    CONSTRAINT ck_document_kind CHECK (kind IN ('README', 'ARCHITECTURE')),
    CONSTRAINT uk_document_project_target UNIQUE (project_id, target_path),
    CONSTRAINT fk_document_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

CREATE TABLE document_version (
    id             UUID                        NOT NULL PRIMARY KEY,
    document_id    UUID                        NOT NULL,
    number         INTEGER                     NOT NULL,
    source         VARCHAR(20)                 NOT NULL,
    content        CHARACTER LARGE OBJECT      NOT NULL,
    sha256         VARCHAR(64)                 NOT NULL,
    -- Set for generated versions.
    operation_id   UUID,
    model          VARCHAR(200),
    prompt_version VARCHAR(100),
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    -- When this version was written into the repository, if it was.
    applied_at     TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT ck_document_version_source CHECK (source IN ('GENERATED', 'EDITED', 'IMPORTED')),
    CONSTRAINT uk_document_version_number UNIQUE (document_id, number),
    CONSTRAINT fk_document_version_document FOREIGN KEY (document_id)
        REFERENCES document (id) ON DELETE CASCADE
);

CREATE TABLE conversation (
    id         UUID                        NOT NULL PRIMARY KEY,
    project_id UUID                        NOT NULL,
    title      VARCHAR(200)                NOT NULL,
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version    BIGINT                      NOT NULL,
    CONSTRAINT fk_conversation_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

CREATE INDEX ix_conversation_project_updated ON conversation (project_id, updated_at);

CREATE TABLE chat_message (
    id              UUID                        NOT NULL PRIMARY KEY,
    conversation_id UUID                        NOT NULL,
    seq             INTEGER                     NOT NULL,
    role            VARCHAR(20)                 NOT NULL,
    content         CHARACTER LARGE OBJECT      NOT NULL,
    -- Set for assistant messages: the model that wrote it and the operation that ran it.
    model           VARCHAR(200),
    operation_id    UUID,
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_chat_message_role CHECK (role IN ('USER', 'ASSISTANT')),
    CONSTRAINT uk_chat_message_seq UNIQUE (conversation_id, seq),
    CONSTRAINT fk_chat_message_conversation FOREIGN KEY (conversation_id)
        REFERENCES conversation (id) ON DELETE CASCADE
);

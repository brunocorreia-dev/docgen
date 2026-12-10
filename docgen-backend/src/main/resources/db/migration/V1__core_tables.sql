-- Phase 03 core model (ADR 0003): projects, their settings, global settings and operations.
-- Later modules add their own tables in their own migrations. Never edit an applied migration.

CREATE TABLE project (
    id                       UUID                        NOT NULL PRIMARY KEY,
    name                     VARCHAR(100)                NOT NULL,
    -- Real path (symbolic links resolved) of the user's repository; DocGen never owns it.
    repository_path          VARCHAR(4096)               NOT NULL,
    repository_write_allowed BOOLEAN       DEFAULT FALSE NOT NULL,
    created_at               TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at               TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version                  BIGINT                      NOT NULL,
    CONSTRAINT uk_project_repository_path UNIQUE (repository_path)
);

CREATE TABLE project_setting (
    project_id    UUID          NOT NULL,
    setting_key   VARCHAR(100)  NOT NULL,
    setting_value VARCHAR(4000) NOT NULL,
    PRIMARY KEY (project_id, setting_key),
    CONSTRAINT fk_project_setting_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

CREATE TABLE app_setting (
    setting_key   VARCHAR(100)  NOT NULL PRIMARY KEY,
    setting_value VARCHAR(4000) NOT NULL
);

CREATE TABLE operation (
    id             UUID                        NOT NULL PRIMARY KEY,
    -- Null for operations that belong to no project (e.g. a model download).
    project_id     UUID,
    operation_type VARCHAR(50)                 NOT NULL,
    state          VARCHAR(20)                 NOT NULL,
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    started_at     TIMESTAMP(6) WITH TIME ZONE,
    finished_at    TIMESTAMP(6) WITH TIME ZONE,
    model          VARCHAR(200),
    parameters     VARCHAR(10000),
    error_code     VARCHAR(50),
    error_message  VARCHAR(2000),
    version        BIGINT                      NOT NULL,
    CONSTRAINT ck_operation_state
        CHECK (state IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT fk_operation_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

CREATE INDEX ix_operation_project_created ON operation (project_id, created_at);
CREATE INDEX ix_operation_state ON operation (state);

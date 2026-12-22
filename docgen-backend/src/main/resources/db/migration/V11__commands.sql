-- B7.2: the commands a project lets DocGen run (D-35, ADR 0015, D-48). Only the user declares one;
-- a model can ask for it by name and nothing else.

-- Whether commands may run at all in a project. No row means no: it is off until the user says so.
CREATE TABLE project_command_policy (
    project_id UUID                        NOT NULL PRIMARY KEY,
    enabled    BOOLEAN                     NOT NULL,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT fk_project_command_policy_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

CREATE TABLE project_command (
    id              UUID                        NOT NULL PRIMARY KEY,
    project_id      UUID                        NOT NULL,
    name            VARCHAR(40)                 NOT NULL,
    -- JSON array: the program and its arguments, one by one. Never a line for a shell to split.
    command_line    CHARACTER LARGE OBJECT      NOT NULL,
    timeout_seconds INTEGER                     NOT NULL,
    -- Runs after the last step of an execution, to tell whether the result works.
    verification    BOOLEAN                     NOT NULL,
    -- Runs without asking each time.
    preapproved     BOOLEAN                     NOT NULL,
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_project_command_timeout CHECK (timeout_seconds BETWEEN 1 AND 3600),
    CONSTRAINT uk_project_command_name UNIQUE (project_id, name),
    CONSTRAINT fk_project_command_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

-- What a COMMAND operation runs, copied from the declaration when it was proposed: what the user
-- approved is what runs. The result is filled in at the end.
CREATE TABLE execution_command (
    operation_id    UUID                   NOT NULL PRIMARY KEY,
    name            VARCHAR(40)            NOT NULL,
    command_line    CHARACTER LARGE OBJECT NOT NULL,
    timeout_seconds INTEGER                NOT NULL,
    preapproved     BOOLEAN                NOT NULL,
    outcome         VARCHAR(20),
    exit_code       INTEGER,
    -- The end of what it printed, with secrets masked.
    output          CHARACTER LARGE OBJECT,
    output_cut      BOOLEAN,
    duration_ms     BIGINT,
    CONSTRAINT ck_execution_command_outcome
        CHECK (outcome IN ('EXITED', 'TIMED_OUT', 'STOPPED', 'NOT_STARTED')),
    CONSTRAINT ck_execution_command_exit CHECK ((outcome = 'EXITED') = (exit_code IS NOT NULL)),
    CONSTRAINT fk_execution_command_operation FOREIGN KEY (operation_id)
        REFERENCES execution_operation (id) ON DELETE CASCADE
);

-- Number of the first operation of the current round of verifications; null before the round is
-- prepared. A resume starts a new round, because the user may have changed files in between.
ALTER TABLE execution ADD COLUMN verification_from INTEGER;

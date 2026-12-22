-- B7.2: how approved plans are executed (D-48). What the Executor proposes is an operation the user
-- decides on; the text of each file is kept so that the diff the user approved is what is written,
-- and an interrupted write can be finished or undone.

-- One run of an approved plan. A resumed task goes on with its execution; a new plan gets a new one.
CREATE TABLE execution (
    id           UUID                        NOT NULL PRIMARY KEY,
    task_id      UUID                        NOT NULL,
    -- Order within the task, from 1.
    number       INTEGER                     NOT NULL,
    plan_version INTEGER                     NOT NULL,
    state        VARCHAR(20)                 NOT NULL,
    started_at   TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    finished_at  TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT ck_execution_number CHECK (number >= 1 AND plan_version >= 1),
    CONSTRAINT ck_execution_state CHECK (state IN ('RUNNING', 'SUCCEEDED', 'FAILED', 'CANCELLED')),
    CONSTRAINT ck_execution_finished CHECK ((state = 'RUNNING') = (finished_at IS NULL)),
    CONSTRAINT uk_execution_number UNIQUE (task_id, number),
    CONSTRAINT fk_execution_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

CREATE TABLE execution_step (
    id           UUID                        NOT NULL PRIMARY KEY,
    execution_id UUID                        NOT NULL,
    -- Position in the plan, from 1.
    step_index   INTEGER                     NOT NULL,
    title        VARCHAR(200)                NOT NULL,
    state        VARCHAR(20)                 NOT NULL,
    -- Whether the Executor gave its answer for the step and that answer still stands. A rejected or
    -- outdated change set clears it, and the step is proposed again.
    answered     BOOLEAN                     NOT NULL,
    -- What the Executor said it did. Written by a model.
    summary      VARCHAR(4000),
    started_at   TIMESTAMP(6) WITH TIME ZONE,
    finished_at  TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT ck_execution_step_index CHECK (step_index >= 1),
    CONSTRAINT ck_execution_step_state
        CHECK (state IN ('PENDING', 'RUNNING', 'SUCCEEDED', 'FAILED', 'SKIPPED')),
    CONSTRAINT uk_execution_step_index UNIQUE (execution_id, step_index),
    CONSTRAINT fk_execution_step_execution FOREIGN KEY (execution_id)
        REFERENCES execution (id) ON DELETE CASCADE
);

-- Something that changes the world outside the database, and the user's decision on it. Not to be
-- confused with the table "operation" of V1, which records the analyses of version 0.1.
CREATE TABLE execution_operation (
    id           UUID                        NOT NULL PRIMARY KEY,
    execution_id UUID                        NOT NULL,
    task_id      UUID                        NOT NULL,
    -- Order within the task, from 1: what the user names to approve it. It is the subject_version
    -- of its approval row, when it has one.
    number       INTEGER                     NOT NULL,
    -- Null for what belongs to no step: the verifications after the last one.
    step_index   INTEGER,
    kind         VARCHAR(20)                 NOT NULL,
    state        VARCHAR(20)                 NOT NULL,
    summary      VARCHAR(4000)               NOT NULL,
    -- JSON array of strings, computed by DocGen, never by the model.
    warnings     CHARACTER LARGE OBJECT      NOT NULL,
    -- The user's words on a rejection, or why it could not be carried out.
    comment      VARCHAR(4000),
    created_at   TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    decided_at   TIMESTAMP(6) WITH TIME ZONE,
    finished_at  TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT ck_execution_operation_number CHECK (number >= 1),
    CONSTRAINT ck_execution_operation_kind CHECK (kind IN ('CHANGE_SET', 'DELETION', 'COMMAND')),
    CONSTRAINT ck_execution_operation_state CHECK (state IN ('PROPOSED', 'WAITING_APPROVAL',
        'APPROVED', 'RUNNING', 'DONE', 'REJECTED', 'WITHDRAWN', 'OUTDATED', 'FAILED')),
    CONSTRAINT uk_execution_operation_number UNIQUE (task_id, number),
    CONSTRAINT fk_execution_operation_execution FOREIGN KEY (execution_id)
        REFERENCES execution (id) ON DELETE CASCADE,
    CONSTRAINT fk_execution_operation_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

CREATE INDEX ix_execution_operation_execution ON execution_operation (execution_id, number);

-- A file of a CHANGE_SET or a DELETION: its whole text before and after, with the hashes that tell
-- which of the two is on disk.
CREATE TABLE execution_file (
    id            UUID          NOT NULL PRIMARY KEY,
    operation_id  UUID          NOT NULL,
    position      INTEGER       NOT NULL,
    action        VARCHAR(10)   NOT NULL,
    -- Relative to the repository, with '/'.
    path          VARCHAR(1000) NOT NULL,
    before_text   CHARACTER LARGE OBJECT,
    before_sha256 VARCHAR(64),
    after_text    CHARACTER LARGE OBJECT,
    after_sha256  VARCHAR(64),
    lines_added   INTEGER       NOT NULL,
    lines_removed INTEGER       NOT NULL,
    CONSTRAINT ck_execution_file_action CHECK (
        (action = 'CREATE' AND before_sha256 IS NULL AND after_sha256 IS NOT NULL)
        OR (action = 'MODIFY' AND before_sha256 IS NOT NULL AND after_sha256 IS NOT NULL)
        OR (action = 'DELETE' AND before_sha256 IS NOT NULL AND after_sha256 IS NULL)),
    CONSTRAINT ck_execution_file_before CHECK ((before_text IS NULL) = (before_sha256 IS NULL)),
    CONSTRAINT ck_execution_file_after CHECK ((after_text IS NULL) = (after_sha256 IS NULL)),
    CONSTRAINT uk_execution_file_path UNIQUE (operation_id, path),
    CONSTRAINT fk_execution_file_operation FOREIGN KEY (operation_id)
        REFERENCES execution_operation (id) ON DELETE CASCADE
);

-- What happened during an execution, one line per event, for a reader that arrives later.
CREATE TABLE execution_log (
    id           UUID                        NOT NULL PRIMARY KEY,
    execution_id UUID                        NOT NULL,
    sequence     INTEGER                     NOT NULL,
    level        VARCHAR(10)                 NOT NULL,
    message      VARCHAR(2000)               NOT NULL,
    occurred_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_execution_log_level CHECK (level IN ('INFO', 'WARN', 'ERROR')),
    CONSTRAINT uk_execution_log_sequence UNIQUE (execution_id, sequence),
    CONSTRAINT fk_execution_log_execution FOREIGN KEY (execution_id)
        REFERENCES execution (id) ON DELETE CASCADE
);

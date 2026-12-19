-- B3: engineering tasks (target architecture §5, D-42), their plans and approvals, and the audit
-- trail. The state machine itself lives in code (TaskState); the CHECK constraints below only keep
-- values the code knows. V1–V4 are never edited: every change to these tables is a new migration.

CREATE TABLE task (
    id                  UUID                        NOT NULL PRIMARY KEY,
    project_id          UUID                        NOT NULL,
    -- What the user asked for, in natural language. Untrusted text: data for the agents, never
    -- an instruction to the system.
    request             VARCHAR(8000)               NOT NULL,
    state               VARCHAR(20)                 NOT NULL,
    -- Progress, as the contract's TaskProgress. total_steps is null until a plan exists.
    completed_steps     INTEGER                     NOT NULL,
    total_steps         INTEGER,
    current_step        VARCHAR(200),
    -- VALIDATING → EXECUTING and REVIEWING → EXECUTING; above the limit the task fails.
    correction_count    INTEGER                     NOT NULL,
    -- Set exactly when the task is FAILED (a resume clears them).
    failure_code        VARCHAR(50),
    failure_message     VARCHAR(2000),
    failure_recoverable BOOLEAN,
    created_at          TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    version             BIGINT                      NOT NULL,
    CONSTRAINT ck_task_state CHECK (state IN ('CREATED', 'ANALYZING', 'PLANNING',
        'WAITING_APPROVAL', 'APPROVED', 'EXECUTING', 'VALIDATING', 'REVIEWING', 'COMPLETED',
        'FAILED', 'CANCELLED')),
    CONSTRAINT ck_task_failure CHECK (
        (state = 'FAILED' AND failure_code IS NOT NULL AND failure_recoverable IS NOT NULL)
        OR (state <> 'FAILED' AND failure_code IS NULL AND failure_message IS NULL
            AND failure_recoverable IS NULL)),
    CONSTRAINT ck_task_counters CHECK (completed_steps >= 0 AND correction_count >= 0
        AND (total_steps IS NULL OR total_steps >= 0)),
    CONSTRAINT fk_task_project FOREIGN KEY (project_id)
        REFERENCES project (id) ON DELETE CASCADE
);

-- Keyset pagination: (sort column, id), for both sort orders of the contract.
CREATE INDEX ix_task_created ON task (created_at, id);
CREATE INDEX ix_task_updated ON task (updated_at, id);
CREATE INDEX ix_task_project_created ON task (project_id, created_at);
CREATE INDEX ix_task_state ON task (state);

-- State history of a task: one row per transition, never updated.
CREATE TABLE task_transition (
    id          UUID                        NOT NULL PRIMARY KEY,
    task_id     UUID                        NOT NULL,
    -- Order within the task; instants can be equal.
    sequence    INTEGER                     NOT NULL,
    -- Null for the creation of the task.
    from_state  VARCHAR(20),
    to_state    VARCHAR(20)                 NOT NULL,
    reason      VARCHAR(4000),
    actor       VARCHAR(10)                 NOT NULL,
    occurred_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_task_transition_actor CHECK (actor IN ('USER', 'SYSTEM', 'AGENT')),
    CONSTRAINT uk_task_transition_sequence UNIQUE (task_id, sequence),
    CONSTRAINT fk_task_transition_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

-- What a finished step left behind, so an interrupted task can resume from there (D-42).
CREATE TABLE task_checkpoint (
    id              UUID                        NOT NULL PRIMARY KEY,
    task_id         UUID                        NOT NULL,
    sequence        INTEGER                     NOT NULL,
    -- The working state the task returns to when it resumes from this checkpoint.
    state           VARCHAR(20)                 NOT NULL,
    -- Identifier of the finished step, chosen by the Orchestrator (e.g. plan, step-3).
    step_key        VARCHAR(200)                NOT NULL,
    completed_steps INTEGER                     NOT NULL,
    -- Structured result of the step, as a JSON object.
    result          CHARACTER LARGE OBJECT      NOT NULL,
    -- Files the step wrote or deleted, as a JSON object: repository-relative path → SHA-256 of
    -- the content it left, or null when it deleted the file. A resume checks them first.
    touched_files   CHARACTER LARGE OBJECT      NOT NULL,
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_task_checkpoint_state
        CHECK (state IN ('ANALYZING', 'PLANNING', 'EXECUTING', 'VALIDATING', 'REVIEWING')),
    CONSTRAINT ck_task_checkpoint_steps CHECK (completed_steps >= 0),
    CONSTRAINT uk_task_checkpoint_sequence UNIQUE (task_id, sequence),
    CONSTRAINT fk_task_checkpoint_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

-- Plans proposed for a task. A rejected plan stays; the next one gets the next version.
CREATE TABLE plan (
    id                  UUID                        NOT NULL PRIMARY KEY,
    task_id             UUID                        NOT NULL,
    version             INTEGER                     NOT NULL,
    summary             VARCHAR(4000)               NOT NULL,
    -- JSON arrays of strings.
    risks               CHARACTER LARGE OBJECT      NOT NULL,
    acceptance_criteria CHARACTER LARGE OBJECT      NOT NULL,
    created_at          TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_plan_version CHECK (version >= 1),
    CONSTRAINT uk_plan_task_version UNIQUE (task_id, version),
    CONSTRAINT fk_plan_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

CREATE TABLE plan_step (
    id          UUID                   NOT NULL PRIMARY KEY,
    plan_id     UUID                   NOT NULL,
    step_index  INTEGER                NOT NULL,
    title       VARCHAR(200)           NOT NULL,
    description VARCHAR(4000)          NOT NULL,
    -- JSON array of the repository-relative paths the step expects to touch.
    files       CHARACTER LARGE OBJECT NOT NULL,
    CONSTRAINT ck_plan_step_index CHECK (step_index >= 1),
    CONSTRAINT uk_plan_step_index UNIQUE (plan_id, step_index),
    CONSTRAINT fk_plan_step_plan FOREIGN KEY (plan_id)
        REFERENCES plan (id) ON DELETE CASCADE
);

-- What a task in WAITING_APPROVAL waits for, and every decision taken. At most one PENDING row
-- per task; the service keeps that rule (H2 has no partial unique index).
CREATE TABLE approval (
    id              UUID                        NOT NULL PRIMARY KEY,
    task_id         UUID                        NOT NULL,
    kind            VARCHAR(20)                 NOT NULL,
    -- Version of the plan (PLAN) or of the change set (OPERATION) shown to the user.
    subject_version INTEGER                     NOT NULL,
    state           VARCHAR(20)                 NOT NULL,
    -- The user's comment on a rejection.
    comment         VARCHAR(4000),
    requested_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    decided_at      TIMESTAMP(6) WITH TIME ZONE,
    decided_by      VARCHAR(10),
    CONSTRAINT ck_approval_kind CHECK (kind IN ('PLAN', 'OPERATION')),
    CONSTRAINT ck_approval_state CHECK (state IN ('PENDING', 'APPROVED', 'REJECTED', 'WITHDRAWN')),
    CONSTRAINT ck_approval_version CHECK (subject_version >= 1),
    CONSTRAINT ck_approval_decided_by CHECK (decided_by IN ('USER', 'SYSTEM', 'AGENT')),
    CONSTRAINT ck_approval_decision CHECK (
        (state = 'PENDING' AND decided_at IS NULL AND decided_by IS NULL)
        OR (state <> 'PENDING' AND decided_at IS NOT NULL AND decided_by IS NOT NULL)),
    CONSTRAINT fk_approval_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

CREATE INDEX ix_approval_task_state ON approval (task_id, state);

-- Who did what, when: decisions, cancellations, resumes and writes outside the database. The
-- state history stays in task_transition. No foreign keys on purpose: the record of an action
-- outlives the project or task it was about. detail never holds file contents or secrets, only
-- identifiers, versions, paths and hashes.
CREATE TABLE audit_event (
    id          UUID                        NOT NULL PRIMARY KEY,
    occurred_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    actor       VARCHAR(10)                 NOT NULL,
    action      VARCHAR(50)                 NOT NULL,
    project_id  UUID,
    task_id     UUID,
    -- JSON object.
    detail      CHARACTER LARGE OBJECT,
    CONSTRAINT ck_audit_event_actor CHECK (actor IN ('USER', 'SYSTEM', 'AGENT'))
);

CREATE INDEX ix_audit_event_occurred ON audit_event (occurred_at);
CREATE INDEX ix_audit_event_task ON audit_event (task_id, occurred_at);
CREATE INDEX ix_audit_event_project ON audit_event (project_id, occurred_at);

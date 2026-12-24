-- B7.3: what happens after the last step of a plan (D-49). An execution may gain steps the plan did
-- not have, each accepted by the user, and is reviewed.

-- PLAN: a step of the approved plan, whose text is in plan_step.
-- DOCUMENTATION: added by DocGen after the last step of the plan.
-- CORRECTION: added after the user accepted a correction.
ALTER TABLE execution_step ADD COLUMN origin VARCHAR(20) DEFAULT 'PLAN' NOT NULL;
ALTER TABLE execution_step ALTER COLUMN origin DROP DEFAULT;
-- What to do in an added step, and its files as a JSON array. Null for a step of the plan.
ALTER TABLE execution_step ADD COLUMN description VARCHAR(4000);
ALTER TABLE execution_step ADD COLUMN files CHARACTER LARGE OBJECT;
ALTER TABLE execution_step ADD CONSTRAINT ck_execution_step_origin
    CHECK (origin IN ('PLAN', 'DOCUMENTATION', 'CORRECTION'));
ALTER TABLE execution_step ADD CONSTRAINT ck_execution_step_added
    CHECK ((origin = 'PLAN') = (description IS NULL) AND (origin = 'PLAN') = (files IS NULL));

ALTER TABLE execution_operation DROP CONSTRAINT ck_execution_operation_kind;
ALTER TABLE execution_operation ADD CONSTRAINT ck_execution_operation_kind
    CHECK (kind IN ('CHANGE_SET', 'DELETION', 'COMMAND', 'CORRECTION'));

-- What a CORRECTION operation asks the user to accept as a new step. Written by a model, or built
-- from the findings of a review.
CREATE TABLE execution_correction (
    operation_id UUID                   NOT NULL PRIMARY KEY,
    source       VARCHAR(20)            NOT NULL,
    cause        VARCHAR(4000)          NOT NULL,
    title        VARCHAR(200)           NOT NULL,
    description  VARCHAR(4000)          NOT NULL,
    files        CHARACTER LARGE OBJECT NOT NULL,
    CONSTRAINT ck_execution_correction_source CHECK (source IN ('VERIFICATION', 'REVIEW')),
    CONSTRAINT fk_execution_correction_operation FOREIGN KEY (operation_id)
        REFERENCES execution_operation (id) ON DELETE CASCADE
);

-- A review of what an execution changed: one per round of an execution, plus the ones the user asks
-- for later. RUNNING from the moment it is wanted, so that a request survives until it is answered.
CREATE TABLE review (
    id              UUID                        NOT NULL PRIMARY KEY,
    task_id         UUID                        NOT NULL,
    execution_id    UUID                        NOT NULL,
    -- Order within the task, from 1.
    number          INTEGER                     NOT NULL,
    -- Whether the user asked for it, instead of being part of the execution.
    requested       BOOLEAN                     NOT NULL,
    model           VARCHAR(200)                NOT NULL,
    state           VARCHAR(20)                 NOT NULL,
    -- Computed by DocGen from the findings, never written by the model.
    verdict         VARCHAR(20),
    summary         VARCHAR(4000),
    failure_code    VARCHAR(50),
    failure_message VARCHAR(2000),
    started_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    finished_at     TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT ck_review_number CHECK (number >= 1),
    CONSTRAINT ck_review_state CHECK (state IN ('RUNNING', 'DONE', 'FAILED')),
    CONSTRAINT ck_review_verdict CHECK (verdict IN ('APPROVED', 'CHANGES_REQUESTED')),
    CONSTRAINT ck_review_done
        CHECK ((state = 'DONE') = (verdict IS NOT NULL) AND (state = 'DONE') = (summary IS NOT NULL)),
    CONSTRAINT ck_review_failed CHECK ((state = 'FAILED') = (failure_code IS NOT NULL)),
    CONSTRAINT ck_review_finished CHECK ((state = 'RUNNING') = (finished_at IS NULL)),
    CONSTRAINT uk_review_number UNIQUE (task_id, number),
    CONSTRAINT fk_review_task FOREIGN KEY (task_id) REFERENCES task (id) ON DELETE CASCADE,
    CONSTRAINT fk_review_execution FOREIGN KEY (execution_id)
        REFERENCES execution (id) ON DELETE CASCADE
);

CREATE TABLE review_finding (
    id         UUID        NOT NULL PRIMARY KEY,
    review_id  UUID        NOT NULL,
    position   INTEGER     NOT NULL,
    -- DOCGEN: found by a rule. MODEL: written by a model.
    source     VARCHAR(20) NOT NULL,
    category   VARCHAR(20) NOT NULL,
    severity   VARCHAR(20) NOT NULL,
    path       VARCHAR(1024),
    message    VARCHAR(2000) NOT NULL,
    suggestion VARCHAR(2000),
    CONSTRAINT ck_review_finding_source CHECK (source IN ('DOCGEN', 'MODEL')),
    CONSTRAINT ck_review_finding_category
        CHECK (category IN ('SECURITY', 'QUALITY', 'ARCHITECTURE', 'TESTS')),
    CONSTRAINT ck_review_finding_severity CHECK (severity IN ('HIGH', 'MEDIUM', 'LOW')),
    CONSTRAINT uk_review_finding_position UNIQUE (review_id, position),
    CONSTRAINT fk_review_finding_review FOREIGN KEY (review_id)
        REFERENCES review (id) ON DELETE CASCADE
);

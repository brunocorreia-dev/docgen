-- Local-only usability, AI reliability and performance metrics (P1/P2: never leaves the machine;
-- P5: stores only codes, counts, timings and model names -- never source code, paths or prompts).

CREATE TABLE operation_metric (
    operation_id           UUID             NOT NULL PRIMARY KEY,
    queue_wait_ms          BIGINT,
    ttft_ms                BIGINT,
    duration_ms            BIGINT,
    last_stage             VARCHAR(60),
    retry_count            INTEGER          DEFAULT 0 NOT NULL,
    chunks                 INTEGER,
    context_files_included INTEGER,
    context_files_excluded INTEGER,
    context_bytes          BIGINT,
    context_truncated      BOOLEAN,
    secrets_redacted       INTEGER,
    prompt_tokens          INTEGER,
    completion_tokens      INTEGER,
    load_duration_ms       BIGINT,
    tokens_per_second      DOUBLE PRECISION,
    CONSTRAINT fk_operation_metric_operation FOREIGN KEY (operation_id)
        REFERENCES operation (id) ON DELETE CASCADE
);

CREATE TABLE usage_event (
    id              UUID                        NOT NULL PRIMARY KEY,
    occurred_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    category        VARCHAR(20)                 NOT NULL,
    event_type      VARCHAR(40)                 NOT NULL,
    code            VARCHAR(60),
    model           VARCHAR(200),
    numeric_value   BIGINT,
    secondary_value BIGINT,
    CONSTRAINT ck_usage_event_category
        CHECK (category IN ('ONBOARDING', 'QUALITY', 'FRICTION', 'SYSTEM')),
    CONSTRAINT ck_usage_event_type
        CHECK (event_type IN (
            'APP_STARTED',
            'ENGINE_READY',
            'ENGINE_RESTARTED',
            'MILESTONE_REACHED',
            'DOC_GENERATED',
            'DOC_EDITED',
            'DOC_APPLIED',
            'DOC_EXPORTED',
            'REQ_REVIEW_DONE',
            'REQ_SUGGESTION_ACCEPTED',
            'REQ_DOC_RENDERED',
            'USER_FRICTION'
        ))
);

CREATE INDEX ix_usage_event_occurred_at ON usage_event (occurred_at);
CREATE INDEX ix_usage_event_type_code ON usage_event (event_type, code);

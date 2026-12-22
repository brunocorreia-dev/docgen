-- B7.1: the model a task works with, and what the agents did on it (D-47).

-- Chosen when the task is created, so that a resumed task goes on with the model it started with.
-- Null only for a task older than this migration.
ALTER TABLE task ADD COLUMN model VARCHAR(200);

-- What an agent did, in the order it happened. The SSE events agent.activity and tool.result tell
-- the same story live, but only the most recent events are kept: this table is where a client that
-- arrives later reads it. It holds one line per action, never the text a tool returned.
CREATE TABLE agent_activity (
    id          UUID                        NOT NULL PRIMARY KEY,
    task_id     UUID                        NOT NULL,
    sequence    INTEGER                     NOT NULL,
    -- Id of an AgentDefinition. No CHECK: a new agent is code, not a migration.
    agent_id    VARCHAR(40)                 NOT NULL,
    kind        VARCHAR(20)                 NOT NULL,
    -- Set exactly for a tool call. The name is as the model wrote it, so it may name no real tool.
    tool        VARCHAR(40),
    outcome     VARCHAR(20),
    summary     VARCHAR(500)                NOT NULL,
    occurred_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_agent_activity_sequence UNIQUE (task_id, sequence),
    CONSTRAINT ck_agent_activity_kind CHECK (kind IN ('STARTED', 'FINISHED', 'TOOL')),
    CONSTRAINT ck_agent_activity_outcome CHECK (outcome IN ('SUCCEEDED', 'REFUSED', 'FAILED')),
    CONSTRAINT ck_agent_activity_tool CHECK (
        (kind = 'TOOL' AND tool IS NOT NULL AND outcome IS NOT NULL)
        OR (kind <> 'TOOL' AND tool IS NULL AND outcome IS NULL)),
    CONSTRAINT fk_agent_activity_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

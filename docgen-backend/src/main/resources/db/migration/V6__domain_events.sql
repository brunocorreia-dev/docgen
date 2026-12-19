-- B4: the domain events the API streams over SSE (D-34, contract GET /events). Each row is one
-- event envelope; the id is the SSE id the client sends back in Last-Event-ID to replay what it
-- missed. EventLog keeps only the most recent events: a client that falls further behind gets a
-- stream.reset and reloads through the REST endpoints.

-- Ids come from a sequence, never from MAX(id): a sequence does not go back after a restart, so an
-- id is never handed out twice. EventLog takes the next value while it holds the commit lock, which
-- makes the order of ids the order of commits. A rolled-back transaction leaves a gap, and gaps are
-- harmless: readers ask for "after id N", not for "id N + 1".
CREATE SEQUENCE domain_event_seq START WITH 1 INCREMENT BY 1;

CREATE TABLE domain_event (
    id           BIGINT                      NOT NULL PRIMARY KEY,
    -- Wire name of the contract's EventType (task.created, task.state_changed, ...). No CHECK: a new
    -- type needs a contract change, not a migration.
    type         VARCHAR(40)                 NOT NULL,
    occurred_at  TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    task_id      UUID,
    -- Set from B7, when an agent run exists.
    execution_id UUID,
    -- The payload as JSON text. It can hold untrusted text (requests, failure messages): the GUI
    -- shows it as text only (frontend-integration, section 5.1).
    payload      VARCHAR(65536)              NOT NULL,
    -- Removing a project removes its tasks and, with them, the events that describe them.
    CONSTRAINT fk_domain_event_task FOREIGN KEY (task_id)
        REFERENCES task (id) ON DELETE CASCADE
);

-- A stream filtered by task reads (task_id, id > cursor) in id order.
CREATE INDEX ix_domain_event_task ON domain_event (task_id, id);

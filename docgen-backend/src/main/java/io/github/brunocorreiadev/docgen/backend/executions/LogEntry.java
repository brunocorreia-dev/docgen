package io.github.brunocorreiadev.docgen.backend.executions;

import java.time.Instant;

/** A line of an execution's log. */
public record LogEntry(int sequence, LogLevel level, String message, Instant occurredAt) {}

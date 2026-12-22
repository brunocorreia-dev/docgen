package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.executions.LogEntry;

/** The {@code ExecutionLogLine} schema. */
public record ExecutionLogLineView(int sequence, String level, String message, String at) {

  public static ExecutionLogLineView of(LogEntry line) {
    return new ExecutionLogLineView(
        line.sequence(), line.level().name(), line.message(), line.occurredAt().toString());
  }
}

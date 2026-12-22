package io.github.brunocorreiadev.docgen.backend.commands;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/** A declared command; see {@link CommandDraft} for its parts. */
public record CommandInfo(
    String name,
    List<String> line,
    Duration timeout,
    boolean verification,
    boolean preapproved,
    Instant updatedAt) {

  public CommandInfo {
    line = List.copyOf(line);
  }
}

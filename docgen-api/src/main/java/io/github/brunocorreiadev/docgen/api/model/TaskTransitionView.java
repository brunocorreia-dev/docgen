package io.github.brunocorreiadev.docgen.api.model;

import io.github.brunocorreiadev.docgen.backend.tasks.TaskTransitionInfo;

/** The {@code TaskTransition} schema; {@code from} is null for the first one. */
public record TaskTransitionView(String from, String to, String reason, String actor, String at) {

  public static TaskTransitionView of(TaskTransitionInfo transition) {
    return new TaskTransitionView(
        transition.from() == null ? null : transition.from().name(),
        transition.to().name(),
        transition.reason(),
        transition.actor().name(),
        transition.at().toString());
  }
}

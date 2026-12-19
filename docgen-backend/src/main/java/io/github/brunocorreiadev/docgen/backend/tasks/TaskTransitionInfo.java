package io.github.brunocorreiadev.docgen.backend.tasks;

import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import java.time.Instant;

/**
 * One entry of a task's state history (the contract's {@code TaskTransition}).
 *
 * @param from null for the creation of the task
 * @param reason why, in a sentence; for a rejected plan, the user's comment
 */
public record TaskTransitionInfo(
    TaskState from, TaskState to, String reason, Actor actor, Instant at) {}

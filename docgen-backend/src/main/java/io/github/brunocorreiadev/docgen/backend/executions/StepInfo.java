package io.github.brunocorreiadev.docgen.backend.executions;

import java.time.Instant;

/**
 * A step of an execution.
 *
 * @param index position in the plan, from 1
 * @param summary what the Executor said it did, written by the model; null before its answer
 */
public record StepInfo(
    int index,
    String title,
    StepState state,
    String summary,
    Instant startedAt,
    Instant finishedAt) {}

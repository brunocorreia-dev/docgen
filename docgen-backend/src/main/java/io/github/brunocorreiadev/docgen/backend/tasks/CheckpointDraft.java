package io.github.brunocorreiadev.docgen.backend.tasks;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What a finished step leaves behind (D-42).
 *
 * @param stepKey identifier of the step, chosen by the Orchestrator, e.g. {@code plan}, {@code
 *     step-3}
 * @param completedSteps steps of the plan done once this one is
 * @param result structured result of the step: values of simple types, lists and maps of them
 * @param touchedFiles files the step wrote or deleted: repository-relative path to the SHA-256 of
 *     the content it left, or to null when it deleted the file
 */
public record CheckpointDraft(
    String stepKey,
    int completedSteps,
    Map<String, Object> result,
    Map<String, String> touchedFiles) {

  public CheckpointDraft {
    Objects.requireNonNull(stepKey, "stepKey");
    result = result == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(result));
    // A null value means "deleted", so Map.copyOf (which refuses nulls) cannot be used here.
    touchedFiles =
        touchedFiles == null
            ? Map.of()
            : Collections.unmodifiableMap(new LinkedHashMap<>(touchedFiles));
  }
}

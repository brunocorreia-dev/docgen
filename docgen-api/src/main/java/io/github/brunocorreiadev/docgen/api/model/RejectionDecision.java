package io.github.brunocorreiadev.docgen.api.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * The {@code RejectionDecision} schema. The comment is required: a rejected plan goes back to the
 * Planner with it as input. Control characters are refused by the Core.
 */
public record RejectionDecision(
    @NotNull @Pattern(regexp = "PLAN|OPERATION", message = "must be PLAN or OPERATION") String kind,
    @NotNull @Min(1) Integer version,
    @NotNull @Size(min = 1, max = 4000) String comment) {}

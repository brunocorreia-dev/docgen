package io.github.brunocorreiadev.docgen.api.model;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/**
 * The {@code ApprovalDecision} schema: what the user approves, named by kind and version so the
 * Core can refuse a decision about something the user did not read ({@code APPROVAL_OUTDATED}).
 *
 * <p>{@code kind} is a string checked against the enum, not a Java enum, so a wrong value is a
 * field error on {@code kind} instead of an unreadable body.
 */
public record ApprovalDecision(
    @NotNull @Pattern(regexp = "PLAN|OPERATION", message = "must be PLAN or OPERATION") String kind,
    @NotNull @Min(1) Integer version) {}

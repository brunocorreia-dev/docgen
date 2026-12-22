package io.github.brunocorreiadev.docgen.api.model;

import jakarta.validation.constraints.NotNull;

/** The {@code CommandPolicyUpdate} schema. */
public record CommandPolicyUpdate(@NotNull Boolean enabled) {}

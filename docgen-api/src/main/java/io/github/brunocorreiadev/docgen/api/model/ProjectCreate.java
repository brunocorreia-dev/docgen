package io.github.brunocorreiadev.docgen.api.model;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The {@code ProjectCreate} schema. The limits here are the contract's; what the path must be
 * (absolute, an existing readable directory, not a system or DocGen folder) is checked by the Core.
 *
 * @param name null for the name of the repository's directory
 */
public record ProjectCreate(
    @NotNull @Size(min = 1, max = 4096) String path, @Size(min = 1, max = 100) String name) {}

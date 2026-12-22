package io.github.brunocorreiadev.docgen.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The {@code ProjectCreate} schema. The limits here are the contract's; what the path must be
 * (absolute, an existing readable directory, not a system or DocGen folder) is checked by the Core.
 *
 * <p>An absent field is left out of the JSON this record writes: the schema has no null for it, and
 * the CLI sends this record to the server in client mode.
 *
 * @param name null for the name of the repository's directory
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProjectCreate(
    @NotNull @Size(min = 1, max = 4096) String path, @Size(min = 1, max = 100) String name) {}

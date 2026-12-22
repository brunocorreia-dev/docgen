package io.github.brunocorreiadev.docgen.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * The {@code TaskCreate} schema.
 *
 * <p>An absent model is left out of the JSON this record writes: the schema has no null for it, and
 * the CLI sends this record to the server in client mode.
 *
 * @param model null for the model of the settings
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record TaskCreate(
    @NotNull UUID projectId,
    @NotNull @Size(min = 1, max = 8000) String request,
    @Size(min = 1, max = 200) String model) {}

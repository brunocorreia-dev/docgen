package io.github.brunocorreiadev.docgen.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.constraints.Size;

/**
 * The {@code AnalysisCreate} schema. An absent model is left out of the JSON, as in {@link
 * TaskCreate}.
 *
 * @param model null for the model of the settings
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record AnalysisCreate(@Size(min = 1, max = 200) String model) {}

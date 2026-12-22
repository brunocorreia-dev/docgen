package io.github.brunocorreiadev.docgen.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.brunocorreiadev.docgen.backend.commands.CommandDraft;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;

/**
 * The {@code CommandDeclaration} schema. The Core checks the rest: no control characters and
 * nothing that looks like a secret in the arguments.
 *
 * <p>An absent field is left out of the JSON this record writes: the schema has no null for it, and
 * the CLI sends this record to the server in client mode.
 *
 * @param line the program and its arguments, one by one; no shell splits or expands them
 * @param timeoutSeconds null for the default, 10 minutes
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CommandDeclaration(
    @NotNull @Size(min = 1, max = CommandService.MAX_ARGUMENTS)
        List<@NotNull @Size(max = CommandService.MAX_ARGUMENT_LENGTH) String> line,
    @Min(1) @Max(CommandService.MAX_TIMEOUT_SECONDS) Integer timeoutSeconds,
    Boolean verification,
    Boolean preapproved) {

  public CommandDraft draft(String name) {
    return new CommandDraft(
        name,
        line,
        timeoutSeconds == null ? CommandDraft.DEFAULT_TIMEOUT_SECONDS : timeoutSeconds,
        Boolean.TRUE.equals(verification),
        Boolean.TRUE.equals(preapproved));
  }
}

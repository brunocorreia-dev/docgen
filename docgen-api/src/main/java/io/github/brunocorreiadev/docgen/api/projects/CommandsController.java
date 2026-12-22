package io.github.brunocorreiadev.docgen.api.projects;

import io.github.brunocorreiadev.docgen.api.model.CommandDeclaration;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyUpdate;
import io.github.brunocorreiadev.docgen.api.model.CommandPolicyView;
import io.github.brunocorreiadev.docgen.api.security.ApiPrincipal;
import io.github.brunocorreiadev.docgen.backend.commands.CommandService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The commands a project lets DocGen run (ADR 0015).
 *
 * <p>Anyone authenticated may read them, because they are part of what an approval means. Changing
 * them needs the server token, which only the CLI has: a stolen browser session must not be able to
 * choose what runs on the computer (T-51). The check comes before anything else, so a session does
 * not learn which projects or commands exist from the answer.
 */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/commands")
class CommandsController {

  private final CommandService commands;

  CommandsController(CommandService commands) {
    this.commands = commands;
  }

  @GetMapping
  CommandPolicyView get(@PathVariable UUID projectId) {
    return CommandPolicyView.of(commands.policy(projectId));
  }

  @PatchMapping
  CommandPolicyView update(
      @PathVariable UUID projectId,
      @Valid @RequestBody CommandPolicyUpdate body,
      HttpServletRequest request) {
    ApiPrincipal.requireCommandLine(request);
    return CommandPolicyView.of(commands.setEnabled(projectId, body.enabled()));
  }

  /** Declares the command, or replaces the whole declaration with this name. */
  @PutMapping("/{name}")
  CommandPolicyView.CommandView declare(
      @PathVariable UUID projectId,
      @PathVariable String name,
      @Valid @RequestBody CommandDeclaration body,
      HttpServletRequest request) {
    ApiPrincipal.requireCommandLine(request);
    return CommandPolicyView.CommandView.of(commands.declare(projectId, body.draft(name)));
  }

  @DeleteMapping("/{name}")
  ResponseEntity<Void> remove(
      @PathVariable UUID projectId, @PathVariable String name, HttpServletRequest request) {
    ApiPrincipal.requireCommandLine(request);
    commands.remove(projectId, name);
    return ResponseEntity.noContent().build();
  }
}

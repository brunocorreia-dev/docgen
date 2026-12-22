package io.github.brunocorreiadev.docgen.backend.commands;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.audit.Actor;
import io.github.brunocorreiadev.docgen.backend.audit.AuditEventInfo;
import io.github.brunocorreiadev.docgen.backend.audit.AuditService;
import io.github.brunocorreiadev.docgen.backend.commands.CommandException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.ProjectService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** What the user declares, and what the declaration refuses. */
class CommandServiceTest {

  @TempDir static Path temp;

  private static BackendContext backend;
  private static CommandService commands;

  private UUID project;

  @BeforeAll
  static void start() throws IOException {
    backend = BackendContext.start(temp.resolve("data"));
    commands = backend.bean(CommandService.class);
  }

  @AfterAll
  static void stop() {
    backend.close();
  }

  @BeforeEach
  void project() throws IOException {
    Path repository = Files.createTempDirectory(temp, "repo");
    project = backend.bean(ProjectService.class).create("app", repository.toString()).id();
  }

  @Test
  void nothingIsAllowedUntilTheUserTurnsItOn() {
    commands.declare(project, draft("test", "./mvnw", "-q", "test"));
    assertThat(commands.policy(project).enabled()).isFalse();
    assertThat(commands.policy(project).commands()).hasSize(1);
    assertThat(commands.policy(project).allowed("test")).isEmpty();

    assertThat(commands.setEnabled(project, true).allowed("test"))
        .hasValueSatisfying(
            command -> assertThat(command.line()).containsExactly("./mvnw", "-q", "test"));
    assertThat(commands.policy(project).allowed("test --quiet")).as("only the name").isEmpty();

    commands.declare(project, new CommandDraft("test", List.of("make"), 5, true, true));
    assertThat(commands.policy(project).commands())
        .singleElement()
        .satisfies(command -> {
          assertThat(command.line()).containsExactly("make");
          assertThat(command.verification()).isTrue();
          assertThat(command.preapproved()).isTrue();
        });
    commands.setEnabled(project, false);
    commands.remove(project, "test");
    assertThat(refusal(() -> commands.remove(project, "test"))).isEqualTo(Reason.COMMAND_NOT_FOUND);
    assertThat(backend.bean(AuditService.class).forProject(project))
        .allMatch(event -> event.actor() == Actor.USER)
        .extracting(AuditEventInfo::action)
        .containsExactlyInAnyOrder(
            "COMMAND_DECLARED",
            "COMMANDS_ENABLED",
            "COMMAND_DECLARED",
            "COMMANDS_DISABLED",
            "COMMAND_REMOVED");
  }

  @Test
  void refusesNamesLinesAndTimeoutsThatAreNotValid() {
    for (String name : List.of("", "Test", "a b", "-x", "x".repeat(41), "../x")) {
      assertThat(refusal(() -> commands.declare(project, draft(name, "make"))))
          .as(name)
          .isEqualTo(Reason.INVALID_COMMAND);
    }
    for (List<String> line :
        List.of(
            List.<String>of(),
            List.of(" "),
            List.of("make", "a\nb"),
            List.of("make", "a\u202Eb"),
            List.of("make", "x".repeat(1001)),
            List.of("deploy", "password=aaaa-bbbb-cccc"))) {
      assertThat(
              refusal(
                  () -> commands.declare(project, new CommandDraft("x", line, 5, false, false))))
          .as(String.valueOf(line))
          .isEqualTo(Reason.INVALID_COMMAND);
    }
    for (int timeout : new int[] {0, 3601}) {
      assertThat(
              refusal(() ->
                  commands.declare(
                      project, new CommandDraft("x", List.of("make"), timeout, false, false))))
          .isEqualTo(Reason.INVALID_COMMAND);
    }
    for (int i = 0; i < CommandService.MAX_COMMANDS; i++) {
      commands.declare(project, draft("c" + i, "make"));
    }
    assertThat(refusal(() -> commands.declare(project, draft("one-more", "make"))))
        .isEqualTo(Reason.TOO_MANY_COMMANDS);
  }

  @Test
  void aLineIsShownSoThatItsArgumentsCanBeToldApart() {
    assertThat(CommandText.of(List.of("npm", "run", "a b", "", "say \"hi\"")))
        .isEqualTo("npm run \"a b\" \"\" \"say \\\"hi\\\"\"");
  }

  private static CommandDraft draft(String name, String... line) {
    return new CommandDraft(
        name, List.of(line), CommandDraft.DEFAULT_TIMEOUT_SECONDS, false, false);
  }

  private static Reason refusal(Runnable action) {
    try {
      action.run();
    } catch (CommandException e) {
      return e.reason();
    }
    throw new AssertionError("not refused");
  }
}

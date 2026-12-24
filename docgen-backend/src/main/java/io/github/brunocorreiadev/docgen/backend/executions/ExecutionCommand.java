package io.github.brunocorreiadev.docgen.backend.executions;

import io.github.brunocorreiadev.docgen.backend.commands.CommandInfo;
import io.github.brunocorreiadev.docgen.backend.commands.CommandResult;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** A row of {@code execution_command}: what a COMMAND operation runs, and how it ended. */
@Entity
@Table(name = "execution_command")
class ExecutionCommand {

  private static final JsonMapper JSON = JsonMapper.builder().build();
  private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {};

  @Id
  @Column(name = "operation_id")
  private UUID operationId;

  @Column(nullable = false, updatable = false, length = 40)
  private String name;

  @Lob
  @Column(name = "command_line", nullable = false, updatable = false)
  private String line;

  @Column(name = "timeout_seconds", nullable = false)
  private int timeoutSeconds;

  @Column(nullable = false, updatable = false)
  private boolean preapproved;

  @Enumerated(EnumType.STRING)
  @Column(length = 20)
  private CommandResult.Outcome outcome;

  @Column(name = "exit_code")
  private Integer exitCode;

  @Lob private String output;

  @Column(name = "output_cut")
  private Boolean outputCut;

  @Column(name = "duration_ms")
  private Long durationMillis;

  @Column(name = "content_sha256", length = 64)
  private String contentSha256;

  protected ExecutionCommand() {}

  ExecutionCommand(UUID operationId, CommandInfo command) {
    this.operationId = operationId;
    this.name = command.name();
    this.line = JSON.writeValueAsString(command.line());
    this.timeoutSeconds = Math.toIntExact(command.timeout().toSeconds());
    this.preapproved = command.preapproved();
  }

  /**
   * Why this copy may no longer run, when {@code now} is how the command is declared; empty when it
   * may.
   *
   * <p>An approval the user gave for this very operation needs only the same line. One that came
   * from the pre-approval has nothing else behind it, so it ends when the pre-approval does.
   */
  Optional<String> voidedBy(CommandInfo now) {
    if (!now.line().equals(line())) {
      return Optional.of("The command was changed since the proposal");
    }
    if (preapproved && !now.preapproved()) {
      return Optional.of("The command is no longer pre-approved, and nobody approved this run");
    }
    return Optional.empty();
  }

  /** Lowers the time limit to {@code timeout}; a higher one is not what was approved. */
  void limitTo(Duration timeout) {
    timeoutSeconds = Math.min(timeoutSeconds, Math.toIntExact(timeout.toSeconds()));
  }

  /**
   * @param contentSha256 the content of the project it ran on, or null
   */
  void finish(CommandResult result, String contentSha256) {
    this.contentSha256 = contentSha256;
    outcome = result.outcome();
    exitCode = result.exitCode();
    output = result.output();
    outputCut = result.cut();
    durationMillis = result.duration().toMillis();
  }

  UUID operationId() {
    return operationId;
  }

  String name() {
    return name;
  }

  List<String> line() {
    return JSON.readValue(line, STRINGS);
  }

  CommandRun toRun() {
    return new CommandRun(
        name,
        line(),
        Duration.ofSeconds(timeoutSeconds),
        preapproved,
        outcome,
        exitCode,
        output,
        Boolean.TRUE.equals(outputCut),
        durationMillis == null ? null : Duration.ofMillis(durationMillis),
        contentSha256);
  }
}

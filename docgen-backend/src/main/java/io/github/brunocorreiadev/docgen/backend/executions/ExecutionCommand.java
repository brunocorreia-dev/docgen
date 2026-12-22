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

  @Column(name = "timeout_seconds", nullable = false, updatable = false)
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

  protected ExecutionCommand() {}

  ExecutionCommand(UUID operationId, CommandInfo command) {
    this.operationId = operationId;
    this.name = command.name();
    this.line = JSON.writeValueAsString(command.line());
    this.timeoutSeconds = Math.toIntExact(command.timeout().toSeconds());
    this.preapproved = command.preapproved();
  }

  void finish(CommandResult result) {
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
        durationMillis == null ? null : Duration.ofMillis(durationMillis));
  }
}

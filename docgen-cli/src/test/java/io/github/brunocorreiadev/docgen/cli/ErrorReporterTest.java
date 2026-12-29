package io.github.brunocorreiadev.docgen.cli;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.ai.ConfirmationRequiredException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException.Problem;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryExceptions;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyException;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException.Reason;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceExceptions;
import io.github.brunocorreiadev.docgen.cli.ErrorReporter.Failure;
import io.github.brunocorreiadev.docgen.cli.core.MemoryHints;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Mixin;

/** Every expected Core failure gets an exit code, a stable code and a sentence; bugs get exit 1. */
class ErrorReporterTest {

  @TempDir Path workingDirectory;

  private final StringWriter out = new StringWriter();
  private final StringWriter err = new StringWriter();
  private CliContext context;
  private ErrorReporter reporter;

  @BeforeEach
  void setUp() {
    context = new CliRunner(workingDirectory).context(new PrintWriter(out), new PrintWriter(err));
    reporter = new ErrorReporter(context);
  }

  @Test
  void anUnknownProjectIsNotFound() {
    Failure failure = reporter.classify(WorkspaceExceptions.of(Reason.PROJECT_NOT_FOUND, "x"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(failure.code()).isEqualTo("NOT_FOUND");
  }

  @Test
  void aRepositoryRegisteredTwiceIsAConflictThatNamesThePath() {
    Failure failure =
        reporter.classify(
            WorkspaceExceptions.of(Reason.REPOSITORY_ALREADY_REGISTERED, "/work/repo"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(failure.code()).isEqualTo("PROJECT_EXISTS");
    assertThat(failure.message()).endsWith("/work/repo");
  }

  @Test
  void anInvalidNameIsAUsageError() {
    Failure failure = reporter.classify(WorkspaceExceptions.of(Reason.INVALID_NAME, ""));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(failure.hint()).contains("--name");
  }

  @Test
  void anInputTheCoreRefusesLeadsToTheHelpOfTheCommand() {
    Failure failure =
        reporter.classify(
            MemoryExceptions.of(MemoryException.Reason.INVALID_INPUT, "title has a control"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(failure.hint()).contains("--help");
  }

  @ParameterizedTest
  @EnumSource(Problem.class)
  void everyRefusedRepositoryPathIsAUsageErrorWithItsOwnMessage(Problem problem) {
    Failure failure = reporter.classify(new RepositoryPathException(problem, "/some/where"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.USAGE);
    assertThat(failure.code()).isEqualTo("VALIDATION_FAILED");
    assertThat(failure.message()).isNotBlank().doesNotContain(problem.name());
  }

  @ParameterizedTest
  @EnumSource(MemoryException.Reason.class)
  void everyMemoryFailureHasTheApisCodeAndASentence(MemoryException.Reason reason) {
    Failure failure = reporter.classify(MemoryExceptions.of(reason, "the detail"));

    // The same codes the API answers with (CoreProblemHandler), so a script reads one answer.
    String expected =
        switch (reason) {
          case NOTE_NOT_FOUND -> "NOT_FOUND";
          case INVALID_INPUT, INVALID_VAULT_PATH -> "VALIDATION_FAILED";
          default -> reason.name();
        };
    assertThat(failure.code()).isEqualTo(expected);
    assertThat(failure.exitCode()).isNotEqualTo(ExitCodes.FAILURE);
    assertThat(failure.message()).isNotBlank().doesNotContain(reason.name());
  }

  @Test
  void anExistingNoteIsNamedWithTheWayToChangeIt() {
    UUID existing = UUID.randomUUID();
    Failure failure = reporter.classify(MemoryExceptions.exists(existing));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(failure.message()).contains(existing.toString());
    assertThat(failure.hint()).isEqualTo(MemoryHints.NOTE_EXISTS);
  }

  @Test
  void anUnreachableVaultIsAConflictThatSaysWhatToDo() {
    Failure failure =
        reporter.classify(
            MemoryExceptions.of(MemoryException.Reason.VAULT_UNAVAILABLE, "the folder is gone"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.CONFLICT);
    assertThat(failure.message()).isEqualTo("The vault cannot be used now: the folder is gone.");
    assertThat(failure.hint()).isEqualTo(MemoryHints.VAULT_UNAVAILABLE);
  }

  @Test
  void anUnavailableEngineOrProviderIsADependencyFailure() {
    assertThat(reporter.classify(new EngineUnavailableException("down")).exitCode())
        .isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(
            reporter
                .classify(new EngineException(ErrorCode.PROVIDER_UNAVAILABLE, "no ollama"))
                .exitCode())
        .isEqualTo(ExitCodes.UNAVAILABLE);
    assertThat(reporter.classify(new EngineException(ErrorCode.TIMEOUT, "slow")).exitCode())
        .isEqualTo(ExitCodes.UNAVAILABLE);
  }

  /** 'docgen doctor' is the one command that works when the rest does not. */
  @Test
  void whatIsWrongWithTheEnvironmentLeadsToTheDiagnosis() {
    assertThat(
            List.of(
                reporter.classify(new EngineUnavailableException("down")),
                reporter.classify(new DatabaseKeyException("sealed")),
                reporter.classify(new EngineException(ErrorCode.OUTPUT_INVALID, "bad json"))))
        .allSatisfy(failure -> assertThat(failure.hint()).contains("'docgen doctor'"));
    assertThat(reporter.classify(new EngineException(ErrorCode.TIMEOUT, "slow")).hint())
        .contains("--model");
  }

  @Test
  void aMissingModelIsNotFoundAndACancelledOperationIsAnInterruption() {
    assertThat(reporter.classify(new EngineException(ErrorCode.MODEL_NOT_FOUND, "m")).exitCode())
        .isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(reporter.classify(new EngineException(ErrorCode.CANCELLED, "c")).exitCode())
        .isEqualTo(ExitCodes.INTERRUPTED);
  }

  @Test
  void otherEngineErrorsAreFailuresThatNameTheCode() {
    Failure failure = reporter.classify(new EngineException(ErrorCode.OUTPUT_INVALID, "bad json"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.FAILURE);
    assertThat(failure.message()).contains("OUTPUT_INVALID");
  }

  @Test
  void anUnconfirmedActionNeedsApproval() {
    assertThat(reporter.classify(new ConfirmationRequiredException("start Ollama")).exitCode())
        .isEqualTo(ExitCodes.APPROVAL_REQUIRED);
  }

  @Test
  void anUnreadableDatabaseKeyIsADependencyFailure() {
    assertThat(reporter.classify(new DatabaseKeyException("sealed")).exitCode())
        .isEqualTo(ExitCodes.UNAVAILABLE);
  }

  @Test
  void aCliExceptionKeepsItsOwnCodeAndHint() {
    Failure failure = reporter.classify(CliException.notFound("No such task.", "List them."));

    assertThat(failure).isEqualTo(new Failure(3, "NOT_FOUND", "No such task.", "List them."));
  }

  @Test
  void aBugIsAFailureWithoutTheExceptionMessage() {
    Failure failure = reporter.classify(new IllegalStateException("secret internal detail"));

    assertThat(failure.exitCode()).isEqualTo(ExitCodes.FAILURE);
    assertThat(failure.code()).isEqualTo("INTERNAL_ERROR");
    assertThat(failure.message())
        .contains("IllegalStateException")
        .doesNotContain("secret internal detail");
    assertThat(failure.hint()).contains("--debug");
  }

  @Test
  void aFailingCommandPrintsOnlyTheMessageWithoutDebug() {
    int exitCode = execute(new IllegalStateException("boom"));

    assertThat(exitCode).isEqualTo(ExitCodes.FAILURE);
    assertThat(err.toString())
        .contains("error: Unexpected error (IllegalStateException).")
        .doesNotContain("at io.github");
    assertThat(out.toString()).isEmpty();
  }

  @Test
  void debugAddsTheStackTrace() {
    int exitCode = execute(new IllegalStateException("boom"), "--debug");

    assertThat(exitCode).isEqualTo(ExitCodes.FAILURE);
    assertThat(err.toString()).contains("java.lang.IllegalStateException: boom", "\tat ");
  }

  @Test
  void anExpectedFailureNeverPrintsAStackTraceEvenWithDebug() {
    int exitCode = execute(WorkspaceExceptions.of(Reason.PROJECT_NOT_FOUND, "abc"), "--debug");

    assertThat(exitCode).isEqualTo(ExitCodes.NOT_FOUND);
    assertThat(err.toString()).contains("error: No such project.").doesNotContain("\tat ");
  }

  /** Runs a one-off command that throws, wired like the real tree. */
  private int execute(RuntimeException failure, String... args) {
    return new CommandLine(new Failing(failure), new CliFactory(context))
        .setOut(new PrintWriter(out))
        .setErr(new PrintWriter(err))
        .setExecutionExceptionHandler(reporter)
        .setParameterExceptionHandler(reporter)
        .execute(args);
  }

  @Command(name = "failing")
  static final class Failing implements Callable<Integer> {

    @Mixin GlobalOptions options;

    private final RuntimeException failure;

    Failing(RuntimeException failure) {
      this.failure = failure;
    }

    @Override
    public Integer call() {
      throw failure;
    }
  }
}

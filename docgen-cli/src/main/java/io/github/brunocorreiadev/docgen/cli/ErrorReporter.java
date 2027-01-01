package io.github.brunocorreiadev.docgen.cli;

import io.github.brunocorreiadev.docgen.backend.agents.AgentException;
import io.github.brunocorreiadev.docgen.backend.ai.ConfirmationRequiredException;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisException;
import io.github.brunocorreiadev.docgen.backend.commands.CommandException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyException;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import io.github.brunocorreiadev.docgen.cli.core.AgentHints;
import io.github.brunocorreiadev.docgen.cli.core.MemoryHints;
import io.github.brunocorreiadev.docgen.cli.output.Output;
import java.io.PrintWriter;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;
import picocli.CommandLine.IExecutionExceptionHandler;
import picocli.CommandLine.IParameterExceptionHandler;
import picocli.CommandLine.ParameterException;
import picocli.CommandLine.ParseResult;
import picocli.CommandLine.UnmatchedArgumentException;

/**
 * Turns every failure into a message on standard error and an exit code (B2-T4).
 *
 * <p>Expected failures of the Core (unknown project, refused path, engine down) become a sentence
 * and a hint, never a stack trace. Anything else is a bug: the user gets a short message and the
 * stack trace goes to the log file, or to standard error with {@code --debug}.
 */
final class ErrorReporter implements IExecutionExceptionHandler, IParameterExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(ErrorReporter.class);

  private final CliContext context;

  ErrorReporter(CliContext context) {
    this.context = Objects.requireNonNull(context, "context");
  }

  /** Invalid arguments: a one-line reason and where to find the usage, not the whole help. */
  @Override
  public int handleParseException(ParameterException ex, String[] args) {
    CommandLine command = ex.getCommandLine();
    Output output = context.output();
    if (UndecodedArguments.in(Arrays.asList(args))) {
      // Whatever Picocli found wrong (a path it cannot convert, say) follows from this.
      output.error(
          "VALIDATION_FAILED",
          UndecodedArguments.MESSAGE,
          UndecodedArguments.HINT,
          ExitCodes.USAGE);
      return ExitCodes.USAGE;
    }
    String hint = "Run '" + command.getCommandSpec().qualifiedName() + " --help' for the usage.";
    if (ex instanceof UnmatchedArgumentException unmatched
        && !unmatched.getSuggestions().isEmpty()) {
      hint = "Did you mean: " + String.join(", ", unmatched.getSuggestions()) + "?";
    } else if (ex.getArgSpec() != null
        && ex.getArgSpec().type() == Path.class
        && ex.getValue() != null) {
      hint = TypedPath.hint(ex.getValue()).orElse(hint);
    }
    output.error("VALIDATION_FAILED", ex.getMessage(), hint, ExitCodes.USAGE);
    return ExitCodes.USAGE;
  }

  @Override
  public int handleExecutionException(Exception ex, CommandLine command, ParseResult parseResult) {
    if (context.interrupted()) {
      // After Ctrl+C every failure is a consequence of the cancellation (the operation was
      // stopped, or the Core closed under the command): report the cancellation, not the symptom.
      log.info(
          "Command '{}' cancelled ({})", command.getCommandSpec().qualifiedName(), ex.toString());
      context.reportCancelled();
      return ExitCodes.INTERRUPTED;
    }
    Failure failure = classify(ex);
    if (failure.exitCode() == ExitCodes.FAILURE) {
      // Only the log file gets the stack trace; it is masked like every other log line.
      log.error("Command '{}' failed", command.getCommandSpec().qualifiedName(), ex);
      if (context.options().debug()) {
        PrintWriter err = context.output().errorStream();
        ex.printStackTrace(err);
        err.flush();
      }
    }
    context.output().error(failure.code(), failure.message(), failure.hint(), failure.exitCode());
    return failure.exitCode();
  }

  /** What the user sees for a failure. */
  record Failure(int exitCode, String code, String message, String hint) {}

  Failure classify(Throwable ex) {
    return switch (ex) {
      case CliException e -> new Failure(e.exitCode(), e.code(), e.getMessage(), e.hint());
      case WorkspaceException e -> workspace(e);
      case TaskException e -> task(e);
      case MemoryException e -> memory(e);
      case KnowledgeException e -> knowledge(e);
      case AgentException e -> agent(e);
      case ExecutionException e -> execution(e);
      case ReviewException e -> review(e);
      case AnalysisException refused -> analysis(refused);
      case CommandException e -> command(e);
      case RepositoryPathException e -> repositoryPath(e);
      case EngineUnavailableException e ->
          new Failure(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "The DocGen engine is not available.",
              AgentHints.DOCTOR);
      case EngineException e -> engine(e);
      case ConfirmationRequiredException e ->
          new Failure(
              ExitCodes.APPROVAL_REQUIRED,
              "APPROVAL_REQUIRED",
              e.getMessage(),
              "Run it in a terminal, or add --yes to confirm in advance.");
      case DatabaseKeyException e ->
          new Failure(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "The database key could not be opened: " + e.getMessage(),
              AgentHints.DOCTOR);
      default -> unexpected(ex);
    };
  }

  private Failure unexpected(Throwable ex) {
    if (context.coreFailed()) {
      return new Failure(
          ExitCodes.FAILURE,
          "INTERNAL_ERROR",
          "DocGen could not start (" + ex.getClass().getSimpleName() + ").",
          AgentHints.DOCTOR);
    }
    String hint =
        context.coreOpened()
            ? "Details are in the log file: " + context.core().dataDirectory().logFile()
            : "Run again with --debug to see the details.";
    return new Failure(
        ExitCodes.FAILURE,
        "INTERNAL_ERROR",
        "Unexpected error (" + ex.getClass().getSimpleName() + ").",
        hint);
  }

  private static Failure workspace(WorkspaceException e) {
    return switch (e.reason()) {
      case PROJECT_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND,
              "NOT_FOUND",
              "No such project.",
              "Run 'docgen project list' to see the registered projects.");
      case INVALID_NAME ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "Invalid project name: use 1 to 100 characters, without control characters.",
              "Choose another name with --name.");
      case REPOSITORY_ALREADY_REGISTERED ->
          new Failure(
              ExitCodes.CONFLICT,
              "PROJECT_EXISTS",
              "This repository is already a project: " + detail(e),
              "Run 'docgen project list' to find it.");
      case INVALID_QUERY ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "Invalid input: " + detail(e) + ".",
              AgentHints.INVALID_INPUT);
      case PROJECT_HAS_ACTIVE_TASKS ->
          new Failure(
              ExitCodes.CONFLICT,
              "TASK_ACTIVE",
              "The project has a task that is not over.",
              "Cancel it with 'docgen task cancel <task>' first.");
    };
  }

  /**
   * Task refusals keep the contract's codes (404 NOT_FOUND, 409 INVALID_STATE, ...) so a script
   * reads the same code from the CLI and from the API.
   */
  private static Failure task(TaskException e) {
    return switch (e.reason()) {
      case TASK_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND,
              "NOT_FOUND",
              "No such task.",
              "Run 'docgen task list' to see the tasks.");
      case PLAN_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND,
              "NOT_FOUND",
              "The task has no plan yet.",
              "Run 'docgen task show <task>' to see its state.");
      case INVALID_STATE ->
          new Failure(
              ExitCodes.CONFLICT,
              "INVALID_STATE",
              "Not allowed in the task's current state: " + detail(e) + ".",
              "Run 'docgen task show <task>' to see its state.");
      case APPROVAL_OUTDATED ->
          new Failure(
              ExitCodes.CONFLICT,
              "APPROVAL_OUTDATED",
              "That is not the version waiting for a decision: " + detail(e) + ".",
              AgentHints.APPROVAL_OUTDATED);
      case RESUME_CONFLICT ->
          new Failure(
              ExitCodes.CONFLICT,
              "RESUME_CONFLICT",
              "Files changed since the task stopped, so it was not resumed: "
                  + conflictPaths(e.paths())
                  + ".",
              AgentHints.RESUME_CONFLICT);
      case REPOSITORY_UNAVAILABLE ->
          new Failure(
              ExitCodes.CONFLICT,
              "REPOSITORY_UNAVAILABLE",
              "The project's repository is not available: " + detail(e) + ".",
              "Put the repository back where it was registered and run the command again.");
      case INVALID_INPUT ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "Invalid input: " + detail(e) + ".",
              AgentHints.INVALID_INPUT);
    };
  }

  /** The sentences are the API's (its {@code CoreProblemHandler}), as for the memory. */
  private static Failure agent(AgentException e) {
    return switch (e.reason()) {
      case MODEL_NOT_CHOSEN ->
          new Failure(
              ExitCodes.USAGE,
              "MODEL_NOT_CHOSEN",
              "No model was chosen for the task.",
              AgentHints.MODEL_NOT_CHOSEN);
      case INVALID_MODEL ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "One or more fields are invalid: model is not a valid model name.",
              AgentHints.INVALID_INPUT);
    };
  }

  private static Failure analysis(AnalysisException e) {
    return switch (e.reason()) {
      case MODEL_NOT_CHOSEN ->
          new Failure(
              ExitCodes.USAGE,
              "MODEL_NOT_CHOSEN",
              "No model chosen for the analysis.",
              AgentHints.MODEL_NOT_CHOSEN);
      case INVALID_MODEL ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "One or more fields are invalid: model is not a valid model name.",
              AgentHints.INVALID_INPUT);
      case REPOSITORY_UNAVAILABLE ->
          new Failure(
              ExitCodes.CONFLICT,
              "REPOSITORY_UNAVAILABLE",
              "The project's repository is not available.",
              "Put the repository back where it was registered and run the command again.");
      case ANALYSIS_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND, "NOT_FOUND", "The project has no analysis with this id.", null);
      case ANALYSIS_RUNNING ->
          new Failure(
              ExitCodes.CONFLICT,
              "INVALID_STATE",
              "The project is being analyzed already.",
              AgentHints.ANALYSIS_RUNNING);
      case ANALYSIS_OVER ->
          new Failure(ExitCodes.CONFLICT, "INVALID_STATE", "The analysis is already over.", null);
    };
  }

  private static Failure review(ReviewException e) {
    if (e.reason() == ReviewException.Reason.REVIEW_NOT_FOUND) {
      return new Failure(
          ExitCodes.NOT_FOUND,
          "NOT_FOUND",
          "The task has no review with this number.",
          "Run 'docgen task report <task>' to see its reviews.");
    }
    String why =
        switch (e.reason()) {
          case TASK_NOT_OVER -> "The task is not over: it is reviewed at its end.";
          case NOTHING_TO_REVIEW -> "The task changed no file.";
          default -> "A review of the task is already running.";
        };
    return new Failure(
        ExitCodes.CONFLICT,
        "INVALID_STATE",
        why,
        "Run 'docgen task show <task>' to see its state.");
  }

  private static Failure execution(ExecutionException e) {
    return switch (e.reason()) {
      case EXECUTION_NOT_FOUND ->
          new Failure(ExitCodes.NOT_FOUND, "NOT_FOUND", "No such execution.", null);
      case OPERATION_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND,
              "NOT_FOUND",
              "The task has no operation with this number.",
              AgentHints.OPERATION_NOT_FOUND);
      case WRITE_NOT_ALLOWED ->
          new Failure(
              ExitCodes.CONFLICT,
              "WRITE_NOT_ALLOWED",
              "The project does not allow DocGen to write into its repository.",
              AgentHints.WRITE_NOT_ALLOWED);
    };
  }

  private static Failure command(CommandException e) {
    return switch (e.reason()) {
      case COMMAND_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND, "NOT_FOUND", "No such command.", AgentHints.COMMAND_NOT_FOUND);
      case INVALID_COMMAND, TOO_MANY_COMMANDS ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "Invalid input: " + e.detail() + ".",
              AgentHints.INVALID_INPUT);
    };
  }

  private static Failure knowledge(KnowledgeException e) {
    return switch (e.reason()) {
      case MODULE_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND,
              "NOT_FOUND",
              "No such module.",
              "Run 'docgen architecture' to see the modules.");
      case INVALID_QUERY ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "Invalid input: " + detail(e) + ".",
              AgentHints.INVALID_INPUT);
      case REPOSITORY_UNAVAILABLE ->
          new Failure(
              ExitCodes.CONFLICT,
              "REPOSITORY_UNAVAILABLE",
              "The project's repository is not available: " + detail(e) + ".",
              "Put the repository back where it was registered and run the command again.");
    };
  }

  /**
   * Memory refusals use the API's codes and sentences (the API's {@code CoreProblemHandler}) and
   * the hints of {@link MemoryHints}, so a script reads the same answer in process and through
   * {@code docgen serve}; {@code ClientModeTest} compares the two.
   */
  private static Failure memory(MemoryException e) {
    return switch (e.reason()) {
      case NOTE_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND, "NOT_FOUND", "No such note.", MemoryHints.NOTE_NOT_FOUND);
      case INVALID_INPUT ->
          new Failure(
              ExitCodes.USAGE,
              "VALIDATION_FAILED",
              "Invalid input: " + detail(e) + ".",
              AgentHints.INVALID_INPUT);
      case NOTE_EXISTS ->
          new Failure(
              ExitCodes.CONFLICT,
              "NOTE_EXISTS",
              "A note with this category, project and title exists: "
                  + e.noteIds().stream().map(Object::toString).findFirst().orElse("unknown")
                  + ".",
              MemoryHints.NOTE_EXISTS);
      case NOTE_CONFLICT ->
          new Failure(
              ExitCodes.CONFLICT,
              "NOTE_CONFLICT",
              "Not applied: " + detail(e) + ". Read the note again before changing it.",
              MemoryHints.NOTE_CONFLICT);
      case NOTE_READ_ONLY ->
          new Failure(
              ExitCodes.CONFLICT,
              "NOTE_READ_ONLY",
              "DocGen does not change this note: " + detail(e) + ".",
              MemoryHints.NOTE_READ_ONLY);
      case INVALID_STATE ->
          new Failure(
              ExitCodes.CONFLICT, "INVALID_STATE", "Not allowed now: " + detail(e) + ".", null);
      case VAULT_NOT_CONNECTED ->
          new Failure(
              ExitCodes.CONFLICT,
              "VAULT_NOT_CONNECTED",
              "No vault is connected.",
              MemoryHints.VAULT_NOT_CONNECTED);
      case VAULT_UNAVAILABLE ->
          new Failure(
              ExitCodes.CONFLICT,
              "VAULT_UNAVAILABLE",
              "The vault cannot be used now: " + detail(e) + ".",
              MemoryHints.VAULT_UNAVAILABLE);
      case INVALID_VAULT_PATH -> invalidVaultPath(e);
    };
  }

  /**
   * The API answers a refused vault path with a field error, and the CLI client prints it as
   * "detail: field message."; in process the same sentence is built here.
   */
  private static Failure invalidVaultPath(MemoryException e) {
    String field = e.field() == MemoryException.Field.INCLUDED_FOLDERS ? "includedFolders" : "path";
    String message =
        e.getCause() instanceof RepositoryPathException refused ? pathMessage(refused) : detail(e);
    return new Failure(
        ExitCodes.USAGE,
        "VALIDATION_FAILED",
        "One or more fields are invalid: " + field + " " + message + ".",
        MemoryHints.INVALID_VAULT_PATH);
  }

  /** The API's wording of a refused path as a field error (its {@code CoreProblemHandler}). */
  private static String pathMessage(RepositoryPathException e) {
    return switch (e.problem()) {
      case EMPTY -> "must not be empty";
      case INVALID -> "is not a valid path";
      case RELATIVE -> "must be absolute";
      case PARENT_SEGMENT -> "must not contain '..'";
      case NOT_FOUND -> "must be an existing directory";
      case NOT_A_DIRECTORY -> "must be a directory";
      case NOT_READABLE -> "must be a readable directory";
      case SENSITIVE_LOCATION -> "must not be a system or personal folder";
      case OVERLAPS_DATA_DIRECTORY -> "must not contain or be inside the DocGen data directory";
    };
  }

  /** A conflict can list up to a thousand files; ten tell the user where to look. */
  private static String conflictPaths(List<String> paths) {
    int shown = Math.min(paths.size(), 10);
    String list = String.join(", ", paths.subList(0, shown));
    return paths.size() > shown ? list + " and " + (paths.size() - shown) + " more" : list;
  }

  private static Failure repositoryPath(RepositoryPathException e) {
    String path = detail(e);
    String message =
        switch (e.problem()) {
          case EMPTY -> "The repository path is empty.";
          case INVALID -> "The repository path is not valid: " + path;
          case RELATIVE -> "The repository path must be absolute: " + path;
          case PARENT_SEGMENT -> "The repository path must not contain '..': " + path;
          case NOT_FOUND -> "No directory at " + path;
          case NOT_A_DIRECTORY -> "Not a directory: " + path;
          case NOT_READABLE -> "The directory cannot be read: " + path;
          case SENSITIVE_LOCATION ->
              "This location cannot be a project (system or personal folder): " + path;
          case OVERLAPS_DATA_DIRECTORY ->
              "This location contains or is inside the DocGen data directory: " + path;
        };
    return new Failure(
        ExitCodes.USAGE, "VALIDATION_FAILED", message, "Choose the folder of a code repository.");
  }

  private static Failure engine(EngineException e) {
    ErrorCode code = e.code();
    return switch (code) {
      case PROVIDER_UNAVAILABLE ->
          new Failure(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "Ollama is not answering: " + e.getMessage(),
              "Start Ollama (https://ollama.com) and run the command again.");
      case MODEL_NOT_FOUND ->
          new Failure(
              ExitCodes.NOT_FOUND,
              "NOT_FOUND",
              "Model not found: " + e.getMessage(),
              "Pull the model with Ollama, or choose another one with --model.");
      case CANCELLED ->
          new Failure(ExitCodes.INTERRUPTED, "CANCELLED", "The operation was cancelled.", null);
      case TIMEOUT ->
          new Failure(
              ExitCodes.UNAVAILABLE,
              "DEPENDENCY_UNAVAILABLE",
              "The engine did not answer in time: " + e.getMessage(),
              "Try again. If it goes on, choose a smaller model with --model.");
      default ->
          new Failure(
              ExitCodes.FAILURE,
              "INTERNAL_ERROR",
              "The engine reported an error (" + code + "): " + e.getMessage(),
              "Run 'docgen doctor' to check the engine; its output is in the log file.");
    };
  }

  /** The part of a Core exception message after "REASON: ", which is the offending value. */
  private static String detail(RuntimeException e) {
    String message = String.valueOf(e.getMessage());
    int separator = message.indexOf(": ");
    return separator < 0 ? message : message.substring(separator + 2);
  }
}

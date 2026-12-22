package io.github.brunocorreiadev.docgen.api.web;

import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import io.github.brunocorreiadev.docgen.api.error.Problem;
import io.github.brunocorreiadev.docgen.api.error.Problem.FieldError;
import io.github.brunocorreiadev.docgen.backend.agents.AgentException;
import io.github.brunocorreiadev.docgen.backend.analysis.AnalysisException;
import io.github.brunocorreiadev.docgen.backend.commands.CommandException;
import io.github.brunocorreiadev.docgen.backend.engine.EngineUnavailableException;
import io.github.brunocorreiadev.docgen.backend.executions.ExecutionException;
import io.github.brunocorreiadev.docgen.backend.files.RepositoryPathException;
import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.persistence.DatabaseKeyException;
import io.github.brunocorreiadev.docgen.backend.reviews.ReviewException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import io.github.brunocorreiadev.docgen.backend.workspace.WorkspaceException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Turns the Core's refusals into the contract's codes.
 *
 * <p>The CLI maps the same exceptions to the same codes ({@code ErrorReporter}), so a script reads
 * {@code INVALID_STATE} whether it ran the command in process or against the server. Runs before
 * {@link ProblemExceptionHandler}, whose catch-all would otherwise turn these into 500s.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
class CoreProblemHandler {

  private static final Logger log = LoggerFactory.getLogger(CoreProblemHandler.class);

  @ExceptionHandler(WorkspaceException.class)
  ResponseEntity<Problem> workspace(WorkspaceException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case PROJECT_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "No such project.", request);
      case INVALID_NAME ->
          ProblemExceptionHandler.problem(
              ErrorCode.VALIDATION_FAILED,
              "One or more fields are invalid.",
              List.of(
                  new FieldError(
                      "name", "must be 1 to 100 characters, without control characters")),
              request);
      case REPOSITORY_ALREADY_REGISTERED ->
          problem(
              ErrorCode.PROJECT_EXISTS,
              "This repository is already a project: " + detail(e),
              request);
      case INVALID_QUERY ->
          problem(ErrorCode.VALIDATION_FAILED, "Invalid input: " + detail(e) + ".", request);
      case PROJECT_HAS_ACTIVE_TASKS ->
          problem(
              ErrorCode.TASK_ACTIVE,
              "The project has a task that is not over; cancel it before removing the project.",
              request);
    };
  }

  @ExceptionHandler(TaskException.class)
  ResponseEntity<Problem> task(TaskException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case TASK_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "No such task.", request);
      case PLAN_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "The task has no plan yet.", request);
      case INVALID_STATE ->
          problem(
              ErrorCode.INVALID_STATE,
              "Not allowed in the task's current state: " + detail(e) + ".",
              request);
      case APPROVAL_OUTDATED ->
          problem(
              ErrorCode.APPROVAL_OUTDATED,
              "That is not the version waiting for a decision: " + detail(e) + ".",
              request);
      case RESUME_CONFLICT ->
          problem(
              ErrorCode.RESUME_CONFLICT,
              "Files changed since the task stopped, so it was not resumed: "
                  + conflictPaths(e.paths())
                  + ".",
              request);
      case REPOSITORY_UNAVAILABLE ->
          problem(
              ErrorCode.REPOSITORY_UNAVAILABLE,
              "The project's repository is not available: " + detail(e) + ".",
              request);
      case INVALID_INPUT ->
          problem(ErrorCode.VALIDATION_FAILED, "Invalid input: " + detail(e) + ".", request);
    };
  }

  @ExceptionHandler(AgentException.class)
  ResponseEntity<Problem> agent(AgentException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case MODEL_NOT_CHOSEN ->
          problem(ErrorCode.MODEL_NOT_CHOSEN, "No model was chosen for the task.", request);
      case INVALID_MODEL ->
          ProblemExceptionHandler.problem(
              ErrorCode.VALIDATION_FAILED,
              "One or more fields are invalid.",
              List.of(new FieldError("model", "is not a valid model name")),
              request);
    };
  }

  @ExceptionHandler(AnalysisException.class)
  ResponseEntity<Problem> analysis(AnalysisException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case ANALYSIS_NOT_FOUND ->
          problem(ErrorCode.NOT_FOUND, "The project has no analysis with this id.", request);
      case MODEL_NOT_CHOSEN ->
          problem(ErrorCode.MODEL_NOT_CHOSEN, "No model chosen for the analysis.", request);
      case INVALID_MODEL ->
          ProblemExceptionHandler.problem(
              ErrorCode.VALIDATION_FAILED,
              "One or more fields are invalid.",
              List.of(new FieldError("model", "is not a valid model name")),
              request);
      case REPOSITORY_UNAVAILABLE ->
          problem(
              ErrorCode.REPOSITORY_UNAVAILABLE,
              "The project's repository is not available.",
              request);
      case ANALYSIS_RUNNING ->
          problem(ErrorCode.INVALID_STATE, "The project is being analyzed already.", request);
      case ANALYSIS_OVER ->
          problem(ErrorCode.INVALID_STATE, "The analysis is already over.", request);
    };
  }

  @ExceptionHandler(ReviewException.class)
  ResponseEntity<Problem> review(ReviewException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case REVIEW_NOT_FOUND ->
          problem(ErrorCode.NOT_FOUND, "The task has no review with this number.", request);
      case TASK_NOT_OVER ->
          problem(
              ErrorCode.INVALID_STATE, "The task is not over: it is reviewed at its end.", request);
      case NOTHING_TO_REVIEW ->
          problem(ErrorCode.INVALID_STATE, "The task changed no file.", request);
      case REVIEW_RUNNING ->
          problem(ErrorCode.INVALID_STATE, "A review of the task is already running.", request);
    };
  }

  @ExceptionHandler(ExecutionException.class)
  ResponseEntity<Problem> execution(ExecutionException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case EXECUTION_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "No such execution.", request);
      case OPERATION_NOT_FOUND ->
          problem(ErrorCode.NOT_FOUND, "The task has no operation with this number.", request);
      case WRITE_NOT_ALLOWED ->
          problem(
              ErrorCode.WRITE_NOT_ALLOWED,
              "The project does not allow DocGen to write into its repository.",
              request);
    };
  }

  @ExceptionHandler(CommandException.class)
  ResponseEntity<Problem> command(CommandException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case COMMAND_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "No such command.", request);
      case INVALID_COMMAND, TOO_MANY_COMMANDS ->
          problem(ErrorCode.VALIDATION_FAILED, "Invalid input: " + e.detail() + ".", request);
    };
  }

  @ExceptionHandler(KnowledgeException.class)
  ResponseEntity<Problem> knowledge(KnowledgeException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case MODULE_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "No such module.", request);
      case INVALID_QUERY ->
          problem(ErrorCode.VALIDATION_FAILED, "Invalid input: " + detail(e) + ".", request);
      case REPOSITORY_UNAVAILABLE ->
          problem(
              ErrorCode.REPOSITORY_UNAVAILABLE,
              "The project's repository is not available: " + detail(e) + ".",
              request);
    };
  }

  @ExceptionHandler(MemoryException.class)
  ResponseEntity<Problem> memory(MemoryException e, HttpServletRequest request) {
    return switch (e.reason()) {
      case NOTE_NOT_FOUND -> problem(ErrorCode.NOT_FOUND, "No such note.", request);
      case INVALID_INPUT ->
          problem(ErrorCode.VALIDATION_FAILED, "Invalid input: " + detail(e) + ".", request);
      // The existing note's id is in the detail: the client can open it instead of a copy.
      case NOTE_EXISTS ->
          problem(
              ErrorCode.NOTE_EXISTS,
              "A note with this category, project and title exists: "
                  + e.noteIds().stream().map(Object::toString).findFirst().orElse("unknown")
                  + ".",
              request);
      case NOTE_CONFLICT ->
          problem(
              ErrorCode.NOTE_CONFLICT,
              "Not applied: " + detail(e) + ". Read the note again before changing it.",
              request);
      case NOTE_READ_ONLY ->
          problem(
              ErrorCode.NOTE_READ_ONLY,
              "DocGen does not change this note: " + detail(e) + ".",
              request);
      case INVALID_STATE ->
          problem(ErrorCode.INVALID_STATE, "Not allowed now: " + detail(e) + ".", request);
      case VAULT_NOT_CONNECTED ->
          problem(ErrorCode.VAULT_NOT_CONNECTED, "No vault is connected.", request);
      case VAULT_UNAVAILABLE ->
          problem(
              ErrorCode.VAULT_UNAVAILABLE,
              "The vault cannot be used now: " + detail(e) + ".",
              request);
      case INVALID_VAULT_PATH -> invalidVaultPath(e, request);
    };
  }

  /**
   * A refused vault path is worded as a refused repository path; a refused included folder keeps
   * the Core's detail, which names the folder the user sent.
   */
  private static ResponseEntity<Problem> invalidVaultPath(
      MemoryException e, HttpServletRequest request) {
    String field = e.field() == MemoryException.Field.INCLUDED_FOLDERS ? "includedFolders" : "path";
    String message =
        e.getCause() instanceof RepositoryPathException refused ? pathMessage(refused) : detail(e);
    return ProblemExceptionHandler.problem(
        ErrorCode.VALIDATION_FAILED,
        "One or more fields are invalid.",
        List.of(new FieldError(field, message)),
        request);
  }

  /** Only project registration takes a path, so the field is always {@code path}. */
  @ExceptionHandler(RepositoryPathException.class)
  ResponseEntity<Problem> repositoryPath(RepositoryPathException e, HttpServletRequest request) {
    return ProblemExceptionHandler.problem(
        ErrorCode.VALIDATION_FAILED,
        "One or more fields are invalid.",
        List.of(new FieldError("path", pathMessage(e))),
        request);
  }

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

  @ExceptionHandler(EngineUnavailableException.class)
  ResponseEntity<Problem> engineUnavailable(
      EngineUnavailableException e, HttpServletRequest request) {
    return problem(
        ErrorCode.DEPENDENCY_UNAVAILABLE, "The DocGen engine is not available.", request);
  }

  @ExceptionHandler(DatabaseKeyException.class)
  ResponseEntity<Problem> databaseKey(DatabaseKeyException e, HttpServletRequest request) {
    // The message names files of the data directory: the log keeps it, the client does not.
    log.error("Database key unavailable", e);
    return problem(
        ErrorCode.DEPENDENCY_UNAVAILABLE, "The database key could not be opened.", request);
  }

  /** A conflict can list up to a thousand files; ten tell the user where to look. */
  static String conflictPaths(List<String> paths) {
    int shown = Math.min(paths.size(), 10);
    String list = String.join(", ", paths.subList(0, shown));
    return paths.size() > shown ? list + " and " + (paths.size() - shown) + " more" : list;
  }

  private static ResponseEntity<Problem> problem(
      ErrorCode code, String detail, HttpServletRequest request) {
    return ProblemExceptionHandler.problem(code, detail, List.of(), request);
  }

  /** The Core's messages are {@code REASON: detail}; the reason is already in the code. */
  private static String detail(RuntimeException e) {
    String message = String.valueOf(e.getMessage());
    int separator = message.indexOf(": ");
    return separator < 0 ? message : message.substring(separator + 2);
  }
}

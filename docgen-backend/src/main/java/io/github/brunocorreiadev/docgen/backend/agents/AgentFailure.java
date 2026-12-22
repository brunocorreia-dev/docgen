package io.github.brunocorreiadev.docgen.backend.agents;

import io.github.brunocorreiadev.docgen.backend.knowledge.KnowledgeException;
import io.github.brunocorreiadev.docgen.backend.memory.MemoryException;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Why an agent could not finish, with the stable code the task fails with (D-47). Every one of them
 * is recoverable. A plan writes nothing, and an execution records what it wrote as it goes, so
 * trying again after fixing the cause is safe.
 */
final class AgentFailure extends RuntimeException {

  /** The model kept asking for tools until its steps ran out. */
  static final String STEP_LIMIT = "STEP_LIMIT";

  /** The request alone does not fit the model's context window. */
  static final String CONTEXT_TOO_SMALL = "CONTEXT_TOO_SMALL";

  /** The model's answers did not become a valid outcome. The engine uses the same code. */
  static final String OUTPUT_INVALID = "OUTPUT_INVALID";

  static final String REPOSITORY_UNAVAILABLE = "REPOSITORY_UNAVAILABLE";

  /** A defect of DocGen; the log has the details. */
  static final String INTERNAL_ERROR = "INTERNAL_ERROR";

  private static final Logger log = LoggerFactory.getLogger(AgentFailure.class);

  private final String code;

  AgentFailure(String code, String message) {
    this(code, message, null);
  }

  AgentFailure(String code, String message, Throwable cause) {
    super(message, cause);
    this.code = code;
  }

  String code() {
    return code;
  }

  /**
   * Why a piece of work that only helps did not get done, so that the task can go on without it
   * (D-49).
   *
   * @throws RuntimeException {@code e} itself when it ends the task, not only the piece of work
   */
  static AgentFailure of(RuntimeException e) {
    return switch (e) {
      case AgentFailure failure -> failure;
      case AgentRun.Stopped stopped -> throw stopped;
      case TaskException refused -> throw refused; // Cancelled, or removed with its project.
      case KnowledgeException unread ->
          new AgentFailure(
              REPOSITORY_UNAVAILABLE, "the project's repository cannot be read", unread);
      // The message starts with the reason, which is the code here.
      case MemoryException memory ->
          new AgentFailure(
              memory.reason().name(),
              memory.getMessage().substring(memory.reason().name().length() + 2),
              memory);
      default -> {
        log.error("An agent failed unexpectedly", e);
        yield new AgentFailure(INTERNAL_ERROR, "unexpected error; see the log", e);
      }
    };
  }
}

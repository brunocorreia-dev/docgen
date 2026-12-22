package io.github.brunocorreiadev.docgen.backend.agents;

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
}

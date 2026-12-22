package io.github.brunocorreiadev.docgen.api.error;

import java.util.Locale;

/**
 * Stable error codes of the API (docs/api/api-conventions.md, section 3).
 *
 * <p>Clients branch on the code, never on {@code title} or {@code detail}. A new code is a
 * compatible change recorded in docs/api/CHANGELOG.md; renaming or removing one is a breaking
 * change.
 */
public enum ErrorCode {
  VALIDATION_FAILED(400, "Invalid request"),
  UNAUTHENTICATED(401, "Authentication required"),
  FORBIDDEN_ORIGIN(403, "Request origin not allowed"),
  TOKEN_REQUIRED(403, "Not allowed from a browser session"),
  NOT_FOUND(404, "Resource not found"),
  METHOD_NOT_ALLOWED(405, "Method not allowed"),
  NOT_ACCEPTABLE(406, "Response format not available"),
  INVALID_STATE(409, "Transition not allowed"),
  APPROVAL_OUTDATED(409, "Approval outdated"),
  RESUME_CONFLICT(409, "Task cannot be resumed"),
  PROJECT_EXISTS(409, "Project already registered"),
  REPOSITORY_UNAVAILABLE(409, "Repository unavailable"),
  TASK_ACTIVE(409, "Project has an active task"),
  MODEL_NOT_CHOSEN(409, "No model chosen"),
  WRITE_NOT_ALLOWED(409, "Project does not allow writes"),
  NOTE_EXISTS(409, "Note already exists"),
  NOTE_CONFLICT(409, "Note changed since it was read"),
  NOTE_READ_ONLY(409, "Note is read-only"),
  VAULT_NOT_CONNECTED(409, "No vault connected"),
  VAULT_UNAVAILABLE(409, "Vault unavailable"),
  PAYLOAD_TOO_LARGE(413, "Request body too large"),
  UNSUPPORTED_MEDIA_TYPE(415, "Unsupported content type"),
  RATE_LIMITED(429, "Too many requests"),
  DEPENDENCY_UNAVAILABLE(503, "Dependency unavailable"),
  INTERNAL_ERROR(500, "Internal error");

  /** Prefix of the {@code type} URI; it is an identifier and does not need to resolve. */
  public static final String TYPE_PREFIX = "https://docgen.local/problems/";

  private final int status;
  private final String title;

  ErrorCode(int status, String title) {
    this.status = status;
    this.title = title;
  }

  public int status() {
    return status;
  }

  public String title() {
    return title;
  }

  /** {@code https://docgen.local/problems/validation-failed} for {@link #VALIDATION_FAILED}. */
  public String type() {
    return TYPE_PREFIX + name().toLowerCase(Locale.ROOT).replace('_', '-');
  }
}

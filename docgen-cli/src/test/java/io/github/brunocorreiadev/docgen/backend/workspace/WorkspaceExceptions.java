package io.github.brunocorreiadev.docgen.backend.workspace;

/**
 * Test access to the package-private constructor: only ProjectService throws WorkspaceException,
 * and the CLI tests need each reason without a database.
 */
public final class WorkspaceExceptions {

  private WorkspaceExceptions() {}

  public static WorkspaceException of(WorkspaceException.Reason reason, String detail) {
    return new WorkspaceException(reason, detail);
  }
}

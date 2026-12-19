package io.github.brunocorreiadev.docgen.api.error;

/**
 * An error the API reports with a given {@link ErrorCode}; the exception handler turns it into a
 * Problem Details response.
 *
 * <p>The message becomes the problem's {@code detail}, so it must be safe to show: no stack trace,
 * internal path or file content.
 */
public class ApiException extends RuntimeException {

  private final ErrorCode code;

  public ApiException(ErrorCode code, String detail) {
    super(detail);
    this.code = code;
  }

  public ErrorCode code() {
    return code;
  }
}

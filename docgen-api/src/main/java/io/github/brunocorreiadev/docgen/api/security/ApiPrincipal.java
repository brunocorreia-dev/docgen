package io.github.brunocorreiadev.docgen.api.security;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Who made an authenticated request, as the security filter resolved it.
 *
 * @param kind how the request authenticated
 * @param key stable, non-secret key for per-client limits: {@code token} for the CLI, {@code
 *     session:<hash prefix>} for a GUI session; never the secret itself
 */
public record ApiPrincipal(Kind kind, String key) {

  /** Request attribute under which the filter stores the principal. */
  public static final String ATTRIBUTE = ApiPrincipal.class.getName();

  public enum Kind {
    /** {@code Authorization: Bearer} with the server token (CLI in client mode). */
    TOKEN,
    /** The {@code docgen_session} cookie (Web GUI). */
    SESSION
  }

  /**
   * Refuses a request that did not come with the server token.
   *
   * @throws ApiException {@code TOKEN_REQUIRED}
   */
  public static void requireToken(HttpServletRequest request) {
    if (!(request.getAttribute(ATTRIBUTE) instanceof ApiPrincipal principal)
        || principal.kind() != Kind.TOKEN) {
      throw new ApiException(
          ErrorCode.TOKEN_REQUIRED, "Only the docgen command line may change this.");
    }
  }
}

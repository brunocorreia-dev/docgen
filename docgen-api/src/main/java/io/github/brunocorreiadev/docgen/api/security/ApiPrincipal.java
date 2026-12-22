package io.github.brunocorreiadev.docgen.api.security;

import io.github.brunocorreiadev.docgen.api.error.ApiException;
import io.github.brunocorreiadev.docgen.api.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;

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
    /**
     * {@code Authorization: Bearer} with the server token: the CLI in client mode, or a page behind
     * the GUI's development proxy.
     */
    TOKEN,
    /** The {@code docgen_session} cookie (Web GUI). */
    SESSION
  }

  /**
   * What a browser adds to a request on its own. The Fetch standard forbids a page to set or remove
   * these headers, and every browser sends at least {@code Origin} with a request that changes
   * something. The command line sends none of them.
   */
  private static final List<String> BROWSER_HEADERS =
      List.of("Origin", "Sec-Fetch-Site", "Sec-Fetch-Mode", "Sec-Fetch-Dest");

  /**
   * Refuses a request that is not from the command line: one without the server token, or one with
   * the token that a browser sent.
   *
   * <p>The token alone does not tell them apart. The GUI's development proxy adds it to whatever
   * the page sends (docs/api/frontend-integration.md, section 2.1), and a page must not choose what
   * runs on the computer, there or anywhere else (D-48, T-51).
   *
   * @throws ApiException {@code TOKEN_REQUIRED}
   */
  public static void requireCommandLine(HttpServletRequest request) {
    boolean token =
        request.getAttribute(ATTRIBUTE) instanceof ApiPrincipal principal
            && principal.kind() == Kind.TOKEN;
    if (!token || BROWSER_HEADERS.stream().anyMatch(name -> request.getHeader(name) != null)) {
      throw new ApiException(
          ErrorCode.TOKEN_REQUIRED, "Only the docgen command line may change this.");
    }
  }
}

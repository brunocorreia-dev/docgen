package io.github.brunocorreiadev.docgen.api.security;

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
}

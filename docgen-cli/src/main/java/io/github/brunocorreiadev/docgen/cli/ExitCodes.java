package io.github.brunocorreiadev.docgen.cli;

/**
 * Exit codes of the {@code docgen} command (backend roadmap, B2-T4).
 *
 * <p>Scripts branch on these values, so they are part of the CLI contract: a value never changes
 * meaning once released. Messages go to standard error; standard output only carries results.
 */
public final class ExitCodes {

  /** The command did what was asked. */
  public static final int OK = 0;

  /** Unexpected error; the details are in the log file. */
  public static final int FAILURE = 1;

  /** Invalid arguments or options (also Picocli's own value for usage errors). */
  public static final int USAGE = 2;

  /** A project, task or note that does not exist. */
  public static final int NOT_FOUND = 3;

  /** Invalid state or conflict: forbidden transition, another DocGen instance, duplicate. */
  public static final int CONFLICT = 4;

  /** A dependency is unavailable: engine, Ollama or vault. */
  public static final int UNAVAILABLE = 5;

  /**
   * The command needs a confirmation and runs non-interactively without {@code --yes}, or the
   * person at the terminal answered no. Nothing changed in either case.
   */
  public static final int APPROVAL_REQUIRED = 6;

  /** Interrupted by the user (Ctrl+C): 128 + SIGINT, as shells report it. */
  public static final int INTERRUPTED = 130;

  private ExitCodes() {}
}

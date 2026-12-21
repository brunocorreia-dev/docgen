package io.github.brunocorreiadev.docgen.cli.core;

/**
 * The advice the CLI gives after a memory refusal. In process the refusal is a {@code
 * MemoryException}, through {@code docgen serve} it is a Problem: both sides read these constants,
 * so the hint is the same whichever side did the work.
 */
public final class MemoryHints {

  public static final String NOTE_NOT_FOUND = "Run 'docgen memory list' to see the notes.";

  public static final String NOTE_EXISTS =
      "Change that note with 'docgen memory edit <note>' instead.";

  public static final String NOTE_CONFLICT =
      "Read it with 'docgen memory show <note>' and make the change again.";

  public static final String NOTE_READ_ONLY =
      "Change it in the vault itself (in Obsidian, for example): DocGen changes only its own notes.";

  public static final String VAULT_NOT_CONNECTED =
      "Connect one with 'docgen memory connect <vault-path>'.";

  public static final String VAULT_UNAVAILABLE =
      "Make the vault's folder reachable again, or run 'docgen memory disconnect'.";

  public static final String INVALID_VAULT_PATH =
      "Choose the folder of your vault, and folders inside it with --include-folder.";

  private MemoryHints() {}
}

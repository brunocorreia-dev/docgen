package io.github.brunocorreiadev.docgen.cli.command;

import io.github.brunocorreiadev.docgen.api.model.NoteDetailView;
import io.github.brunocorreiadev.docgen.api.model.NoteView;
import io.github.brunocorreiadev.docgen.cli.CliException;
import io.github.brunocorreiadev.docgen.cli.core.Gateway;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Finds the note a command refers to: a full id, or its start as {@code docgen memory list} and
 * {@code docgen memory search} show it (at least {@value #MIN_PREFIX} characters).
 *
 * <p>The same rules as {@link TaskResolver}: a start that fits several notes is refused rather than
 * guessed, since the next command may change or delete that note. Proposals are found too: they are
 * what {@code approve} and {@code reject} are about.
 */
final class NoteResolver {

  static final int MIN_PREFIX = 4;

  private static final Pattern ID_PREFIX = Pattern.compile("[0-9a-fA-F-]{" + MIN_PREFIX + ",36}");

  /** Enough to name the candidates when a short id is ambiguous. */
  private static final int MAX_CANDIDATES = 5;

  private final Gateway gateway;

  NoteResolver(Gateway gateway) {
    this.gateway = gateway;
  }

  /**
   * The note with its body, read now: its {@code contentHash} is the version a change is made
   * against.
   *
   * @throws CliException NOT_FOUND when no note matches, VALIDATION_FAILED for text that is not an
   *     id or for a start that matches several notes
   */
  NoteDetailView resolve(String reference) {
    String text = reference == null ? "" : reference.strip();
    Optional<UUID> id = uuid(text);
    if (id.isPresent()) {
      // An unknown id is NOT_FOUND from either side of the gateway, which becomes exit code 3.
      return gateway.note(id.get());
    }
    if (!ID_PREFIX.matcher(text).matches()) {
      throw CliException.usage(
          "Not a note id: '" + text + "'.",
          "Use the id, or its first " + MIN_PREFIX + "+ characters, from 'docgen memory list'.");
    }
    List<NoteView> matches = gateway.notesByIdPrefix(text, MAX_CANDIDATES);
    if (matches.isEmpty()) {
      throw CliException.notFound(
          "No note id starts with '" + text + "'.", "See the notes with 'docgen memory list'.");
    }
    if (matches.size() > 1) {
      String candidates = matches.stream().map(NoteView::id).collect(Collectors.joining(", "));
      throw CliException.usage(
          "'" + text + "' is the start of several note ids: " + candidates + ".",
          "Type more of the id.");
    }
    return gateway.note(UUID.fromString(matches.getFirst().id()));
  }

  private static Optional<UUID> uuid(String text) {
    if (text.length() != 36) {
      return Optional.empty();
    }
    try {
      return Optional.of(UUID.fromString(text));
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }
}

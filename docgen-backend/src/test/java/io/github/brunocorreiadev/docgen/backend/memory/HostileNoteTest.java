package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.time.Duration;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Files made to be slow to read. A vault holds files from anywhere (threat model T-38), and a scan
 * works under the memory's lock: work that grows with the square of a file's size would let one
 * file of the allowed size stop every memory command for minutes.
 */
class HostileNoteTest {

  /** The default {@code docgen.memory.max-file-bytes}. */
  private static final int SIZE = 512 * 1024;

  /** Linear work on this size takes well under a second; quadratic work takes minutes. */
  private static final Duration LIMIT = Duration.ofSeconds(10);

  static Stream<Arguments> texts() {
    return Stream.of(
        Arguments.of("blank lines", "\n".repeat(SIZE) + "x"),
        Arguments.of("spaces", " ".repeat(SIZE) + "x"),
        Arguments.of("punctuation", "-/. ".repeat(SIZE / 4) + "x"),
        Arguments.of("one long word", "x".repeat(SIZE)),
        Arguments.of("combining marks", "a" + "\u0301\u0316".repeat(SIZE / 4)),
        Arguments.of("frontmatter that never ends", "---\n" + "a: b\n".repeat(SIZE / 5)),
        Arguments.of("many fences", "---\n".repeat(SIZE / 4)),
        Arguments.of("comments", "---\ntitle: x" + " #".repeat(SIZE / 2) + "\n---\nx"),
        Arguments.of("escapes", "---\ntitle: \"" + "\\".repeat(SIZE) + "\n---\nx"));
  }

  @ParameterizedTest(name = "{0}")
  @MethodSource("texts")
  void aFileOfTheLargestSizeIsReadInLinearTime(String name, String text) {
    assertTimeoutPreemptively(
        LIMIT,
        () -> {
          Frontmatter note = Frontmatter.parse(text);
          note.managed();
          assertThat(NoteText.bodyHash(note.body())).hasSize(64);
          IndexedText.of(NoteText.shown(text), note.body());
          Snippets.of(note.body(), Set.of("absent"));
        });
  }

  @Test
  void onlyTheCharactersAtTheEndAreRemoved() {
    assertThat(NoteText.withoutTrailing("a\n\nb\n\n", '\n')).isEqualTo("a\n\nb");
    assertThat(NoteText.withoutTrailing("Journal//", '/')).isEqualTo("Journal");
    assertThat(NoteText.withoutTrailing("///", '/')).isEmpty();
    assertThat(NoteText.withoutTrailing("", '/')).isEmpty();
  }
}

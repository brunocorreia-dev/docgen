package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

class NoteTextTest {

  @Test
  void aTitleIsOneStrippedLine() {
    assertThat(NoteText.title("  Autenticação  ")).isEqualTo("Autenticação");
    invalid(() -> NoteText.title(" "));
    invalid(() -> NoteText.title(null));
    invalid(() -> NoteText.title("one\ntwo"));
    invalid(() -> NoteText.title("x".repeat(NoteText.MAX_TITLE_LENGTH + 1)));
  }

  @Test
  void invisibleCharactersThatChangeHowTextReadsAreRefused() {
    invalid(() -> NoteText.title("admin\u202Etxt.exe")); // right-to-left override
    invalid(() -> NoteText.body("ok\u200Bhidden")); // zero-width space
    invalid(() -> NoteText.body("bell\u0007"));
    // The zero-width joiner builds emoji; it stays.
    assertThat(NoteText.title("Equipe 👩\u200D💻")).isEqualTo("Equipe 👩\u200D💻");
  }

  @Test
  void aBodyKeepsTabsAndGetsUnixLineBreaks() {
    assertThat(NoteText.body("a\r\n\tb\rc")).isEqualTo("a\n\tb\nc");
    invalid(() -> NoteText.body("x".repeat(NoteText.MAX_BODY_LENGTH + 1)));
  }

  @Test
  void theHashOfABodyDoesNotDependOnItsLineBreaks() {
    assertThat(NoteText.bodyHash("a\r\nb")).isEqualTo(NoteText.bodyHash("a\nb")).hasSize(64);
    assertThat(NoteText.bodyHash("a\nb")).isNotEqualTo(NoteText.bodyHash("a\n b"));
  }

  @Test
  void titlesThatOnlyDifferInCaseAccentsOrPunctuationShareAKey() {
    assertThat(NoteText.titleKey("Autenticação JWT"))
        .isEqualTo(NoteText.titleKey("autenticacao   jwt!"))
        .isEqualTo("autenticacao jwt");
  }

  @Test
  void truncationNeverSplitsASurrogatePair() {
    assertThat(NoteText.truncate("ab😀", 3)).isEqualTo("ab");
    assertThat(NoteText.truncate("abc", 3)).isEqualTo("abc");
  }

  private static void invalid(ThrowingCallable call) {
    assertThatThrownBy(call)
        .isInstanceOfSatisfying(
            MemoryException.class,
            e -> assertThat(e.reason()).isEqualTo(MemoryException.Reason.INVALID_INPUT));
  }
}

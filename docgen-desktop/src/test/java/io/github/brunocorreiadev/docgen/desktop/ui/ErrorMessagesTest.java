package io.github.brunocorreiadev.docgen.desktop.ui;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.engine.EngineContract.ErrorCode;
import io.github.brunocorreiadev.docgen.backend.engine.EngineException;
import io.github.brunocorreiadev.docgen.backend.files.WriteRefusedException;
import io.github.brunocorreiadev.docgen.desktop.i18n.Messages;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class ErrorMessagesTest {

  private final ErrorMessages errors = new ErrorMessages(Messages.forLocale(Locale.ENGLISH));

  @Test
  void knownFailuresHaveTheirOwnSentence() {
    assertThat(errors.describe(new EngineException(ErrorCode.MODEL_NOT_FOUND, "x")))
        .startsWith("The model is not installed");
    assertThat(errors.describe(new EngineException(ErrorCode.CONTRACT_MISMATCH, "x")))
        .isEqualTo(
            "The engine refused the operation (CONTRACT_MISMATCH). Details are in the log file.");
    assertThat(
            errors.describe(
                new WriteRefusedException(WriteRefusedException.Problem.CONFLICT, "README.md")))
        .startsWith("The file changed after you reviewed it");
  }

  @Test
  void unknownFailuresNeverShowTheirMessage() {
    String text = errors.describe(new IllegalStateException("/home/user/secret/path"));

    assertThat(text).contains("IllegalStateException").doesNotContain("/home/user");
  }

  @Test
  void onlyACancellationIsACancellation() {
    assertThat(ErrorMessages.isCancellation(new EngineException(ErrorCode.CANCELLED, "x")))
        .isTrue();
    assertThat(ErrorMessages.isCancellation(new EngineException(ErrorCode.TIMEOUT, "x"))).isFalse();
  }
}

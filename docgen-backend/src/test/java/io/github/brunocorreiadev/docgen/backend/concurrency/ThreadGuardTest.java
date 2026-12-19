package io.github.brunocorreiadev.docgen.backend.concurrency;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ThreadGuardTest {

  @AfterEach
  void reset() {
    ThreadGuard.clearUiThreadDetector();
  }

  @Test
  void allowsBlockingWorkWhenNoUiThreadIsRegistered() {
    assertThatCode(() -> ThreadGuard.requireNotUiThread("read file")).doesNotThrowAnyException();
  }

  @Test
  void rejectsBlockingWorkOnTheUiThread() {
    ThreadGuard.registerUiThreadDetector(() -> true);

    assertThatThrownBy(() -> ThreadGuard.requireNotUiThread("read file"))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("read file");
  }

  @Test
  void allowsBlockingWorkOffTheUiThread() {
    ThreadGuard.registerUiThreadDetector(() -> false);

    assertThatCode(() -> ThreadGuard.requireNotUiThread("read file")).doesNotThrowAnyException();
  }
}

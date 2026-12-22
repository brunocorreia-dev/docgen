package io.github.brunocorreiadev.docgen.backend.memory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class NoteCursorTest {

  @Test
  void aCursorKeepsTheInstantToTheNanosecondAndTheId() {
    Instant at = Instant.parse("2026-12-21T10:15:30.123456789Z");
    UUID id = UUID.randomUUID();

    assertThat(NoteCursor.decode(NoteCursor.encode(at, id)))
        .isEqualTo(new NoteCursor.Position(at, id));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"", "!!", "n1|1.0", "t1|1.0|00000000-0000-0000-0000-000000000000", "n1|x|y"})
  void aCursorDocGenDidNotWriteIsInvalid(String plain) {
    String cursor =
        Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(plain.getBytes(StandardCharsets.US_ASCII));

    assertThatThrownBy(() -> NoteCursor.decode(cursor))
        .isInstanceOfSatisfying(
            MemoryException.class,
            e -> assertThat(e.reason()).isEqualTo(MemoryException.Reason.INVALID_INPUT));
  }

  @Test
  void aCursorThatIsNotBase64IsInvalid() {
    assertThatThrownBy(() -> NoteCursor.decode("not base64 *")).isInstanceOf(MemoryException.class);
    assertThatThrownBy(() -> NoteCursor.decode("a".repeat(NoteCursor.MAX_LENGTH + 1)))
        .isInstanceOf(MemoryException.class);
  }
}

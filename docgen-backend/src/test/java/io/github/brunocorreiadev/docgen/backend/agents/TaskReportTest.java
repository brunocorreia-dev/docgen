package io.github.brunocorreiadev.docgen.backend.agents;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.files.SecretRedactor;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskInfo;
import io.github.brunocorreiadev.docgen.backend.tasks.TaskState;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * The title of a task's report comes from the user's own request, and is also the name of its file
 * in the vault: secrets are taken out of the whole request, before anything else is done to it.
 */
class TaskReportTest {

  private static final UUID ID = UUID.fromString("0a1b2c3d-0000-4000-8000-000000000000");
  private static final String PREFIX = "Task 0a1b2c3d: ";
  private static final String VALUE = "aaaa-bbbb-cccc";
  private static final int MAX = 120;

  @Test
  void anOrdinaryRequestIsTheTitle() {
    assertThat(title("Add rate limiting\n\n  to the   gateway"))
        .isEqualTo(PREFIX + "Add rate limiting to the gateway");
    assertThat(title("The token expires too soon: fix it"))
        .as("a word is no secret")
        .isEqualTo(PREFIX + "The token expires too soon: fix it");
    assertThat(title("x".repeat(300))).isEqualTo(PREFIX + "x".repeat(MAX - PREFIX.length()));
  }

  @Test
  void aSecretAtTheStartIsReplaced() {
    assertThat(title("password=" + VALUE + " is refused by the login"))
        .isEqualTo(PREFIX + "password=[REDACTED] is refused by the login");
  }

  @Test
  void aSecretTheCutWouldSplitIsReplacedWhole() {
    // Every place the limit can fall in: before the value, at each of its characters, after it.
    for (int before = 60; before <= 110; before++) {
      String title = title("x".repeat(before) + " password=" + VALUE + " and more words");

      assertThat(title).as("with %s before", before).hasSizeLessThanOrEqualTo(MAX);
      assertThat(title).as("with %s before", before).doesNotContain("aa");
      assertThat(title.replace(SecretRedactor.PLACEHOLDER, ""))
          .as("no half of a placeholder either, with %s before", before)
          .doesNotContain("[");
    }
  }

  @Test
  void aSecretOverSeveralLinesIsReplaced() {
    assertThat(title("Fix the login\npassword:\n  " + VALUE + "\nIt is refused"))
        .isEqualTo(PREFIX + "Fix the login password: [REDACTED] It is refused");
    // Built from parts, so that no scanner takes the test for a leak.
    String label = "PRIVATE" + " KEY-----";
    assertThat(title("-----BEGIN " + label + "\nabcd\nefgh\n-----END " + label + "\nUse this"))
        .isEqualTo(PREFIX + "[REDACTED] Use this");
  }

  private static String title(String request) {
    return TaskReport.title(
        new TaskInfo(
            ID,
            ID,
            request,
            "model",
            TaskState.REVIEWING,
            null,
            new TaskInfo.Progress(1, 1, null),
            null,
            Instant.EPOCH,
            Instant.EPOCH));
  }
}

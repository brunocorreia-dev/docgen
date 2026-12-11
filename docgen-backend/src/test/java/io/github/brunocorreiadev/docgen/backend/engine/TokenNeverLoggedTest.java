package io.github.brunocorreiadev.docgen.backend.engine;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.brunocorreiadev.docgen.backend.BackendContext;
import io.github.brunocorreiadev.docgen.backend.engine.EngineStatus.State;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Threat T-09: the engine token never reaches the log file or the status shown to the user, even
 * when the engine itself repeats it on stderr and in its failure message.
 */
class TokenNeverLoggedTest {

  @TempDir Path temp;

  @Test
  void aTokenRepeatedByTheEngineIsMaskedInTheLogAndTheStatus() throws IOException {
    Path leaked = temp.resolve("token.txt");
    List<String> command = new ArrayList<>(TestEngines.stub("leak-token"));
    command.add(leaked.toString());
    Path data = temp.resolve("data");
    EngineStatus status;
    try (BackendContext backend =
        BackendContext.start(
            data,
            "--docgen.engine.command=" + String.join(",", command),
            "--docgen.engine.max-restarts=0")) {
      status = backend.bean(EngineProcessManager.class).start();
    }

    String token = Files.readString(leaked);
    assertThat(token).matches("[0-9a-f]{64}");
    assertThat(status.state()).isEqualTo(State.FAILED);
    assertThat(status.detail()).contains("cannot start with token").doesNotContain(token);
    String log = Files.readString(data.resolve("logs").resolve("docgen.log"));
    assertThat(log).contains("received token").doesNotContain(token);
  }
}

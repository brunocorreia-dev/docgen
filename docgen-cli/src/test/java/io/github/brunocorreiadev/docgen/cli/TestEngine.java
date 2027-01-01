package io.github.brunocorreiadev.docgen.cli;

import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;

/** The real Python engine, from {@code docgen-ai}, for the tests that need one. */
final class TestEngine {

  /** System property with the engine's command, read when a Core opens. */
  static final String COMMAND = "docgen.engine.command";

  /** System property with the address the engine asks Ollama at. */
  static final String OLLAMA = "docgen.engine.ollama-url";

  private TestEngine() {}

  /**
   * The Python of {@code docgen-ai/.venv}. The test is skipped without it, unless CI requires the
   * engine (the same rule as the backend's engine tests).
   */
  static Path python() {
    Path venv = Path.of("").toAbsolutePath().getParent().resolve("docgen-ai").resolve(".venv");
    Path python =
        Files.isDirectory(venv.resolve("Scripts"))
            ? venv.resolve("Scripts").resolve("python.exe")
            : venv.resolve("bin").resolve("python");
    if (!Files.isRegularFile(python)) {
      String reason = "no engine environment at " + venv + " (run: cd docgen-ai && uv sync)";
      if ("true".equals(System.getenv("DOCGEN_REQUIRE_ENGINE"))) {
        fail(reason);
      }
      assumeTrue(false, reason);
    }
    return python;
  }

  /** Every Core opened from now on uses the engine, and the engine asks {@code ollama}. */
  static void use(String ollama) {
    System.setProperty(COMMAND, python() + ",-m,docgen_ai");
    System.setProperty(OLLAMA, ollama);
  }

  static void forget() {
    System.clearProperty(COMMAND);
    System.clearProperty(OLLAMA);
  }
}
